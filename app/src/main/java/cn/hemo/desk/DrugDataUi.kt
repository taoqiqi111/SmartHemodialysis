package cn.hemo.desk

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job

@Composable fun PublicSourceLink(title:String,url:String){
    val ctx=LocalContext.current
    TextButton({runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.onFailure{
        android.widget.Toast.makeText(ctx,"无法打开浏览器",android.widget.Toast.LENGTH_SHORT).show()
    }}){Text(title)}
}
@Composable fun ImportedDdiReview(records:List<Record>,candidate:Record?=null){
    val ctx=LocalContext.current
    var expanded by remember{mutableStateOf(false)}
    val state by produceState<Pair<List<DdiPairResult>,String>?>(null,records,candidate){
        try{value=lookupDdi(ctx,records,candidate) to ""}
        catch(e:CancellationException){throw e}
        catch(e:Exception){value=emptyList<DdiPairResult>() to "公开库读取失败，请重新核验或导入"}
    }
    Label("DDInter 扩展相互作用库",16,Ink,true)
    val result=state
    if(result==null){LinearProgressIndicator(Modifier.fillMaxWidth());return}
    if(result.second.isNotBlank()){Label(result.second,13,Peach);return}
    val rows=result.first
    if(rows.isEmpty()){Label("暂无两药组合。",13,Muted);return}
    Label("公开库命中 "+rows.count{it.matches.isNotEmpty()}+" / "+rows.size+" 组。只作为研究线索，未纳入自动禁忌规则。",13,Muted)
    rows.filter{it.matches.isNotEmpty()}.forEach{r->
        Label(r.first+" + "+r.second,14,Ink,true)
        r.matches.forEach{m->Label("来源等级："+m.level+" · "+m.a+" / "+m.b+" · "+m.idA+" / "+m.idB,13,Peach)}
    }
    if(rows.any{it.matches.isNotEmpty()})PublicSourceLink("打开 DDInter 查询机制与管理建议",DDI_HOME)
    TextButton({expanded=!expanded}){Text(if(expanded)"收起未覆盖组合" else "显示未覆盖组合")}
    if(expanded)rows.filter{it.matches.isEmpty()}.forEach{Label(it.first+" + "+it.second+"："+it.status,12,Muted)}
}
@Composable fun DrugDatabaseScreen(collect:(Record)->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var tab by remember{mutableStateOf("厂家说明书")}
    var reader by remember{mutableStateOf<PublicDrugLabel?>(null)}
    var input by remember{mutableStateOf("")}
    var kind by remember{mutableStateOf("药名")}
    var offset by remember{mutableStateOf(0)}
    var results by remember{mutableStateOf(emptyList<PublicDrugLabel>())}
    var concepts by remember{mutableStateOf(emptyList<RxProduct>())}
    var status by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    var accepted by remember{mutableStateOf(false)}
    var confirm by remember{mutableStateOf(false)}
    var stats by remember{mutableStateOf<DdiStats?>(null)}
    val busy=job!=null
    LaunchedEffect(Unit){try{stats=ddiStats(ctx)}catch(e:CancellationException){throw e}catch(e:Exception){status="无法读取公开库"}}
    fun run(task:suspend ()->Unit){
        if(job!=null)return
        job=scope.launch{
            status=""
            try{task()}catch(e:CancellationException){status="已取消，未完成导入不生效";throw e}
            catch(e:Exception){status=e.message?.take(160)?: "请求失败"}
            finally{job=null}
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(uris.isNotEmpty()&&accepted)run{stats=importDdi(ctx,uris);status="导入完成，以下为实际数据量"}
    }
    Banner("公共药品数据中心 · 仅供研究和合成病例验证。美国上市标签不等于中国批准制剂；所有网络检索只允许输入公开药品标识。")
    Choices(listOf("厂家说明书","联网药品库","相互作用数据库","国内药品核验"),tab){if(!busy){tab=it;status=""}}
    if(tab=="厂家说明书"){
        DailyManufacturerScreen(collect)
    }else if(tab=="联网药品库"){
        CardArea{
            Choices(listOf("药名","NDC","RxCUI"),kind){if(!busy){kind=it;offset=0;results=emptyList();concepts=emptyList()}}
            Field("通用名、商品名或产品编号（支持已知中文别名）",input){if(!busy){input=it;offset=0;results=emptyList();concepts=emptyList()}}
            Label("仅检索美国公开药品标识，禁止输入姓名或病历。",12,Muted)
            Button(onClick={run{offset=0;results=publicDrugLabels(input,kind,offset);status=if(results.isEmpty())"没有匹配标签" else "已读取 "+results.size+" 条标签"}},enabled=!busy&&input.isNotBlank()){Text("查询 openFDA 标签")}
            if(kind=="药名")OutlinedButton(onClick={run{concepts=rxProducts(input);status="RxNorm 返回 "+concepts.size+" 条产品概念"}},enabled=!busy&&input.isNotBlank()){Text("查询 RxNorm 产品及复方")}
        }
        concepts.forEach{c->CardArea{
            Label(c.name,15,Ink,true);Label("RxCUI "+c.id+" · "+c.type,12,Muted)
            OutlinedButton(onClick={if(!busy){kind="RxCUI";input=c.id;concepts=emptyList();results=emptyList();run{offset=0;results=publicDrugLabels(input,kind,0);status="已读取 "+results.size+" 条标签"}}},enabled=!busy){Text("查该产品标签")}
        }}
        results.forEach{r->CardArea{
            Label(r.title,16,Ink,true)
            Label(r.manufacturer.ifBlank{"厂家未提供"}+" · "+r.effective.ifBlank{"生效日期未知"},13,Muted)
            Label("产品 NDC："+r.ndc.ifBlank{"未提供"}+" · RxCUI "+r.rxcui.ifBlank{"未提供"},12,Muted)
            Label("标签版本："+r.version.ifBlank{"未知"}+" · "+r.marketing.ifBlank{"营销类别未知"},12,Muted)
            var show by remember(r.id){mutableStateOf(false)}
            TextButton({show=!show}){Text(if(show)"收起标签" else "展开全部返回章节")}
            OutlinedButton({reader=r},enabled=!busy){Text("阅读 / Google 中文翻译")}
            if(show)r.sections.forEach{(name,body)->Label(name,15,Ink,true);SelectionContainer{Label(body,13)}}
            PublicSourceLink("openFDA 原始记录",r.source)
            if(r.setId.matches(Regex("[0-9a-fA-F-]{36}")))PublicSourceLink("DailyMed 原始标签与历史", "https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid="+r.setId)
            OutlinedButton(onClick={collect(r.toRecord());status="已提交收藏请求；在知识库检查保存结果"},enabled=!busy){Text("保存为待审核说明书")}
        }}
        Row{
            OutlinedButton(onClick={run{val page=(offset-10).coerceAtLeast(0);val found=publicDrugLabels(input,kind,page);results=found;offset=page}},enabled=!busy&&offset>0){Text("上一页")}
            OutlinedButton(onClick={run{val page=offset+10;val found=publicDrugLabels(input,kind,page);if(found.isEmpty())status="没有更多结果" else {results=found;offset=page}}},enabled=!busy&&results.size==10&&offset<990){Text("下一页")}
        }
    }else if(tab=="相互作用数据库"){
        CardArea{
            Label("DDInter 公开 CSV 索引",18,Ink,true)
            Label("数据许可 CC BY-NC-SA 4.0；仅限符合许可的个人非商业信息或研究用途。公开文件的实际覆盖与论文统计可能不同。",13,Muted)
            PublicSourceLink("许可及免责声明",DDI_LICENSE)
            PublicSourceLink("官方 CSV 下载页面",DDI_HOME+"download/")
            PublicSourceLink("数据来源论文（2025）","https://doi.org/10.1093/nar/gkae726")
            stats?.let{s->
                Label("实际入库："+s.drugs+" 个药物 ID · "+s.pairs+" 个去重配对 · "+s.findings+" 条配对等级",14,Ocean,true)
                Label("来源文件 "+s.files.size+"/8",13,Muted)
                s.files.forEach{f->Label(f.name+" · "+f.rows+" 行 · "+f.imported+"\nSHA256 "+f.sha256,11,Muted)}
            }
            Row{Checkbox(accepted,{if(!busy)accepted=it});Label("确认数据来源、许可及非商业研究用途；理解替换现有公开索引",13)}
            Button(onClick={confirm=true},enabled=!busy&&accepted){Text("从官网下载全部8份 CSV")}
            OutlinedButton(onClick={picker.launch(arrayOf("text/*","application/csv","application/octet-stream"))},enabled=!busy&&accepted){Text("手动选择官方 CSV（替换索引）")}
            Label("完整下载或选择的文件全部通过校验后才替换索引。下载失败、格式错误或取消不会覆盖旧索引。公开索引不含患者数据；备份不包含该索引，可重新下载。",12,Muted)
        }
    }else{
        CardArea{
            Label("中国批准药品与说明书",18,Ink,true)
            Label("国家药监局公开查询用于核对批准文号、上市产品与企业。暂未确认可合法批量接入且涵盖完整国内说明书的公开 API，不模拟接口。",13,Muted)
            PublicSourceLink("国家药监局药品数据查询","https://datasearch.nmpa.gov.cn/")
            Label("核实批准文号、厂家、规格和修订日期后，将对应纸质或电子说明书通过知识库的 PDF、DOCX、截图导入。本地保存的原文仍需审核。",13,Muted)
            PublicSourceLink("DrugBank 专业相互作用 API（需授权）","https://go.drugbank.com/clinical/drug_drug_interaction_checker/")
        }
    }
    if(busy){LinearProgressIndicator(Modifier.fillMaxWidth());TextButton({job?.cancel()}){Text("取消")}}
    if(status.isNotBlank())Label(status,13,Ocean)
    reader?.let{r->LabelReader(r,{reader=null},collect)}
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("下载并替换公开索引？")},text={Text("将从 DDInter 官网下载8份公开 CSV。只发送文件请求，不发送患者或用药清单。请确认符合非商业许可。")},confirmButton={TextButton({confirm=false;run{stats=downloadDdi(ctx){status=it};status="官方文件导入完成，实际数量见上方"}}){Text("下载")}},dismissButton={TextButton({confirm=false}){Text("取消")}})
}
