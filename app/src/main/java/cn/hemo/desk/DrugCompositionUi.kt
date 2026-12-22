package cn.hemo.desk

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

@Composable fun CompositionPicker(r:Record,mappings:List<DrugComposition>,change:(Record)->Unit){
    val plan=r.medication
    val known=remember(r.title,mappings){mappingCandidates(r.title,mappings)}
    val resolved=resolveIngredients(r)
    Label("有效成分识别 / 复方拆解",16,Ink,true)
    Label(resolved.reason+"："+resolved.ids.joinToString(" / ").ifBlank{"待核对"},13,Muted)
    known.take(10).forEach{c->
        Label(c.name+" · "+c.ingredients.joinToString(" + "){it.chinese.ifBlank{it.english}},13,Ocean)
        if(c.manufacturer.isNotBlank())Label(c.manufacturer+" · "+c.productId,12,Muted)
        if(c.approvalNumber.isNotBlank())Label("批准文号："+c.approvalNumber,12,Muted)
        if(c.barcode.isNotBlank())Label("包装条码："+c.barcode,12,Muted)
        PublicSourceLink("名称映射来源",c.source)
        OutlinedButton({change(r.copy(medication=plan.copy(ingredient="",composition=c.copy(name=r.title,confirmed=true),approvalNumber=c.approvalNumber,barcode=c.barcode)))}){Text("核对实际药盒后确认此成分组合")}
    }
    if(known.size>10)Label("匹配产品超过10项，请到药品映射中心按产品核验",12,Peach)
    plan.composition?.let{c->
        Label("已选产品："+c.name+" · "+c.dosageForm.ifBlank{"剂型未记录"}+" · "+c.packageSpec.ifBlank{"包装规格未记录"},13,Ink)
        PublicSourceLink("已选成分来源",c.source)
        Field("产品批准文号",c.approvalNumber){change(r.copy(medication=plan.copy(approvalNumber=it,composition=c.copy(approvalNumber=it))))}
        Field("包装条码（GTIN）",c.barcode){change(r.copy(medication=plan.copy(barcode=it,composition=c.copy(barcode=it))))}
        Field("剂型",c.dosageForm){change(r.copy(medication=plan.copy(composition=c.copy(dosageForm=it))))}
        Field("包装规格",c.packageSpec){change(r.copy(medication=plan.copy(composition=c.copy(packageSpec=it))))}
        c.ingredients.forEachIndexed{i,ingredient->
            CardArea{
                Label("成分 "+(i+1)+" · "+ingredient.chinese.ifBlank{ingredient.english},14,Ink,true)
                Field("单成分含量（数字）",ingredient.strength){v->val rows=c.ingredients.toMutableList();rows[i]=rows[i].copy(strength=v);change(r.copy(medication=plan.copy(composition=c.copy(ingredients=rows))))}
                Choices(listOf("mg","g","μg","mg/mL","mg/片","mg/粒","IU","U"),ingredient.unit){v->val rows=c.ingredients.toMutableList();rows[i]=rows[i].copy(unit=v);change(r.copy(medication=plan.copy(composition=c.copy(ingredients=rows))))}
                Field("含量基准（每片/粒/支/mL）",ingredient.basis){v->val rows=c.ingredients.toMutableList();rows[i]=rows[i].copy(basis=v);change(r.copy(medication=plan.copy(composition=c.copy(ingredients=rows))))}
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(ingredient.verified,{v->val rows=c.ingredients.toMutableList();rows[i]=rows[i].copy(verified=v);change(r.copy(medication=plan.copy(composition=c.copy(ingredients=rows))))});Label("已对照实际包装/说明书核实",12,Muted)}
            }
        }
        if(c.ingredients.any{!it.verified})Label("至少一项成分含量未核实；不用于成分剂量换算。内置产品候选不预填含量。",12,Peach)
        TextButton({change(r.copy(medication=plan.copy(composition=null,ingredient="")))}){Text("清除成分映射")}
    }
}
@Composable fun MappingCenter(mappings:List<DrugComposition>,save:(List<DrugComposition>)->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var query by remember{mutableStateOf("")}
    var english by remember{mutableStateOf("")}
    var products by remember{mutableStateOf(emptyList<RxProduct>())}
    var selected by remember{mutableStateOf<DrugComposition?>(null)}
    var alias by remember{mutableStateOf("")}
    var status by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var license by remember{mutableStateOf(false)}
    var pending by remember{mutableStateOf<List<DrugComposition>?>(null)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null&&license){
            busy=true
            scope.launch{
                try{pending=withContext(Dispatchers.IO){
                    val bytes=ctx.contentResolver.openInputStream(uri)?.use{input->
                        val out=ByteArrayOutputStream();val buf=ByteArray(8192)
                        while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=6*1024*1024){"词典过大"};out.write(buf,0,n)}
                        out.toByteArray()
                    }?:error("无法读取文件")
                    parseMappingCsv(bytes)
                };status="解析成功，请确认替换词典"}
                catch(e:CancellationException){throw e}catch(e:Exception){status=e.message?:"导入失败"}
                finally{busy=false}
            }
        }
    }
    Label("内置复方 "+builtInCombinations.size+" · 自建/导入产品 "+mappings.size,15,Ink,true)
    Field("中文通用名或商品名（本地精确匹配）",query){query=it}
    if(query.isNotBlank()){
        val found=mappingCandidates(query,mappings)
        val single=identifyDrug(query)
        if(single!=null)Label(single.name+" · "+single.id,14,Ocean)
        found.take(30).forEach{c->CardArea{
            Label(c.name,15,Ink,true)
            Label(c.ingredients.joinToString(" + "){it.chinese.ifBlank{it.english}+" / "+it.english},13)
            Label(c.manufacturer+" · "+c.productId+" · "+c.version,12,Muted)
            PublicSourceLink("原始来源",c.source)
        }}
        if(found.isEmpty()&&single==null)Label("暂无精确映射，请核验来源或导入词典。",13,Muted)
        if(found.size>1&&exactComposition(query,mappings)==null)Label("同名产品成分不一致，请按批准文号/厂家核对。",13,Peach)
    }
    CardArea{
        Label("RxNorm 产品级自动拆解",17,Ink,true)
        Field("英文药名（仅公开名称）",english){if(!busy){english=it;products=emptyList();selected=null}}
        Button(onClick={busy=true;scope.launch{
            try{products=rxProducts(english).filter{it.type in listOf("SCD","SBD","MIN","IN")};status="请选择准确产品概念"}
            catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}finally{busy=false}
        }},enabled=!busy&&english.isNotBlank()){Text("联网查找产品")}
        products.take(40).forEach{p->OutlinedButton(onClick={busy=true;scope.launch{
            try{selected=rxComposition(p);alias="";status="已返回成分，需匹配国内实际产品"}
            catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}finally{busy=false}
        }},enabled=!busy){Text(p.name+" · "+p.type+" · "+p.id)}}
        selected?.let{c->
            Label(c.name,15,Ink,true)
            c.ingredients.forEach{Label(it.chinese.ifBlank{"中文名待核验"}+" · "+it.english+" · RxCUI "+it.rxcui,13)}
            PublicSourceLink("RxNorm 成分关系原文",c.source)
            Field("已核验的对应中文产品名/商品名",alias){alias=it}
            OutlinedButton(onClick={
                val new=c.copy(name=alias.trim(),aliases=listOf(c.name),confirmed=false)
                if(validComposition(new)&&mappings.size<20000){save((mappings.filterNot{it.name==new.name&&it.productId==new.productId}+new));selected=null;status="已提交映射保存；用药时仍需核对实际产品"}
                else status="映射无效或已达上限"
            },enabled=!busy&&alias.isNotBlank()){Text("保存核验后的名称映射")}
        }
    }
    CardArea{
        Label("授权中文词典批量导入",17,Ink,true)
        PublicSourceLink("WHODrug Global Chinese（订阅授权）","https://who-umc.org/whodrug-global-chinese/")
        PublicSourceLink("国家药监局核验","https://datasearch.nmpa.gov.cn/")
        Label("支持 UTF-8 CSV，首行：product_name,aliases,ingredient_en,ingredient_zh,source_url,version,product_id,manufacturer。每种成分一行，同一产品字段一致，别名以 | 分隔。最多2万行；需自行将授权数据转换为此格式，不直接解析 WHODrug 原始文件。",12,Muted)
        Row{Checkbox(license,{license=it});Label("我拥有数据使用授权，确认不含患者信息",13)}
        OutlinedButton(onClick={picker.launch(arrayOf("text/*","application/csv","application/octet-stream"))},enabled=license&&!busy){Text("导入词典 CSV")}
        pending?.let{rows->
            Label("已解析 "+rows.size+" 个产品；确认将替换自建/导入词典，不改变现有患者记录。",13,Peach)
            Row{
                TextButton({save(rows);pending=null;status="已提交词典保存"}){Text("确认替换")}
                TextButton({pending=null}){Text("取消")}
            }
        }
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(status.isNotBlank())Label(status,13,Ocean)
}
