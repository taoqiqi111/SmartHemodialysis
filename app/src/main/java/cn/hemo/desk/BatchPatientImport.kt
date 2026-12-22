package cn.hemo.desk

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class RosterRow(val name:String,val number:String,val sex:String="",val age:String="",val schedule:String="")
internal fun parseRoster(text:String):List<RosterRow>{
    val lines=text.lines().filter{it.isNotBlank()}
    require(lines.size<=201){"每批最多200行，防止超大表格占用内存"}
    val parsed=lines.filterNot{it.split(Regex("[\\t|]")).firstOrNull()?.trim() in listOf("姓名","患者姓名")}.mapIndexed{i,line->
        val c=line.split(Regex("[\\t|]")).map{it.trim()}
        require(c.size in 2..5&&c[0].isNotBlank()&&c[1].isNotBlank()){"第 "+(i+1)+" 行：请按姓名|患者ID|性别|年龄|班次填写"}
        val sex=c.getOrNull(2).orEmpty();val age=c.getOrNull(3).orEmpty().removeSuffix("岁")
        require(sex in listOf("","男","女")&&(age.isBlank()||(age.toIntOrNull()?:-1) in 0..150)){"第 "+(i+1)+" 行性别或年龄待核对"}
        RosterRow(c[0],c[1],sex,age,c.getOrNull(4).orEmpty())
    }
    return parsed.take(8).also{require(it.isNotEmpty()){"无候选患者"}}
}
internal fun appendRoster(d:Desk,hospital:String,rows:List<RosterRow>):Desk{
    require(hospital.isNotBlank()&&rows.isNotEmpty()&&rows.size<=8){"每批只允许导入表格前8行，请重新选择"}
    var out=d
    for(r in rows){
        val link=HospitalIdentity(hospital.trim(),r.number)
        require(out.people.none{p->p.hospitalIdentities.any{it.key()==link.key()}}){"医院患者ID已存在；请取消该行并核对原档案"}
        require(out.people.none{it.name.trim().equals(r.name.trim(),true)}){"存在同名档案，请人工核对后单独建档或关联"}
        out=out.upsert(Patient(code="HD-"+uid().take(12).uppercase(),name=r.name,sex=r.sex,age=r.age,schedule=r.schedule,hospitalIdentities=listOf(link)))
    }
    return out
}
@Composable fun BatchPatientImport(d:Desk,save:(Desk)->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var hospital by remember{mutableStateOf("")}
    var raw by remember{mutableStateOf("")}
    var rows by remember{mutableStateOf(emptyList<RosterRow>())}
    var selected by remember{mutableStateOf(emptySet<Int>())}
    var verified by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var progressText by remember{mutableStateOf("")}
    var pages by remember{mutableStateOf(emptyList<Page>())}
    val album=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(uris.isNotEmpty()){
            if(uris.size>6){status="每批最多6张表格图片"}
            else{busy=true;scope.launch{
                try{
                    pages=uris.map{scan(ctx,it,rosterTable=true,onProgress={progressText=it})}
                    raw=pages.joinToString("\n"){it.raw.ifBlank{it.originalRaw}}
                    rows=emptyList();selected=emptySet();verified=false
                    status=pages.map{it.error}.filter{it.isNotBlank()}.joinToString("；").ifBlank{"请逐行核对并修正 OCR 文本后解析"}
                    progressText=""
                }catch(e:CancellationException){throw e}
                catch(e:Exception){status=e.message.orEmpty()}
                finally{busy=false}
            }}
        }
    }
    CardArea{
        Label("批量患者导入",18,bold=true)
        Label("首次使用自动下载约31MB OCR 模型；图片只在本机识别，不上传 OCR 服务。保存前必须逐行核对。",13,Muted)
        Field("患者 ID 所属医院（含院区）",hospital){hospital=it;verified=false;selected=emptySet()}
        Label("支持有姓名、患者 ID 表头的表格图片，或粘贴每行 姓名|患者ID|性别|年龄|班次。只导入前8行；不能使用样本号。",13,Muted)
        OutlinedButton({album.launch(arrayOf("image/*"))},enabled=!busy){Text("选择患者表格图片")}
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(progressText.isNotBlank())Label(progressText,13,Ocean)
        pages.forEach{Picture(it.bytes);Selection(it.originalRaw)}
        Field("待核对文本（可修改）",raw,true){raw=it;rows=emptyList();selected=emptySet();verified=false}
        OutlinedButton({
            runCatching{parseRoster(raw)}.onSuccess{rows=it;selected=emptySet();verified=false;status="已解析前 "+it.size+" 行；超过8行的内容不会导入，请逐项核对"}
                .onFailure{rows=emptyList();selected=emptySet();status=it.message.orEmpty()}
        },enabled=!busy){Text("解析并预览")}
        if(status.isNotBlank())Label(status,13,Ocean)
    }
    rows.forEachIndexed{i,r->
        val link=HospitalIdentity(hospital,r.number)
        val duplicate=d.people.any{p->p.hospitalIdentities.any{it.key()==link.key()}||p.name.trim().equals(r.name.trim(),true)}||
            rows.count{it.number==r.number}>1||rows.count{it.name==r.name}>1
        CardArea{
            Row(verticalAlignment=Alignment.CenterVertically){
                Checkbox(i in selected,{on->selected=if(on)selected+i else selected-i;verified=false},enabled=!duplicate)
                Label(r.name+" · "+r.number,14,bold=true)
            }
            Label(listOf(r.sex,r.age,r.schedule).filter{it.isNotBlank()}.joinToString(" · "),13,Muted)
            if(duplicate)Label("重复编号或同名，禁止批量创建；请人工核对",13,Peach)
        }
    }
    if(rows.isNotEmpty()){
        Row(verticalAlignment=Alignment.CenterVertically){
            Checkbox(verified,{verified=it})
            Text("已逐行核对原图、医院、姓名及患者 ID")
        }
        Button(onClick={
            runCatching{appendRoster(d,hospital,rows.filterIndexed{i,_->i in selected})}.onSuccess(save).onFailure{status=it.message.orEmpty()}
        },enabled=verified&&selected.isNotEmpty()&&hospital.isNotBlank()&&!busy,modifier=Modifier.fillMaxWidth()){Text("保存选中的 "+selected.size+" 份档案")}
    }
}
