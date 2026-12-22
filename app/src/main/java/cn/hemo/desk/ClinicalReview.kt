package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable fun EvidenceResults(hits:List<EvidencePassage>,open:(Record)->Unit){
    if(hits.isEmpty())Empty("未找到相关正文片段。请换关键词或导入原文；不能据此判断没有医学证据。")
    hits.forEach{h->CardArea{
        Label(h.record.title,16,Ink,true)
        Label("原文字符 "+(h.start+1)+"–"+h.end+" · "+h.record.date,12,Muted)
        if(h.record.source.isNotBlank())Label(h.record.source,12,Muted)
        SelectionContainer{Label(h.text,14)}
        Label("本地匹配片段，未经循证审核。",12,Muted)
        OutlinedButton({open(h.record)}){Text("查看原文记录")}
    }}
}
@Composable fun ClinicalReview(d:Desk,p:Patient,open:(Record)->Unit,setup:()->Unit,archive:((Record)->Unit)?=null){
    val c=patientContext(d,p.id)?:return
    var q by remember(p.id){mutableStateOf("")}
    var queried by remember(p.id){mutableStateOf("")}
    var response by remember(p.id){mutableStateOf("")}
    var sending by remember{mutableStateOf(false)}
    var confirm by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val channel=d.connections[d.activeChannel]
    P1PatientPanel(d,p,open)
    P1RagPanel(d,open,setup,archive)
    CardArea{
        Label("患者临床上下文",18,Ink,true)
        Label("化验 "+c.labs.size+" · 现用药 "+c.meds.size+" · 症状 "+c.symptoms.size+" · 待复查 "+c.rechecks.size,13,Ocean)
        SelectionContainer{Label(contextSummary(c),14)}
    }
    CardArea{
        Label("本地用药规则复核",17,Ink,true)
        val alerts=evaluateMedicationSafety(c.records.filter{it.kind!="化验"||it.labMetadata.verified})
        if(alerts.isEmpty())Label("演示规则未命中；未完成全面安全检查。",14,Muted)
        alerts.forEach{a->Label(a.level.label+" · "+a.drug+" · "+a.title,14,Peach,true);Label(a.trigger+"；"+a.advice,13,Muted)}
    }
    CardArea{
        Label("关联问题检索本地证据",17,Ink,true)
        Field("症状、药物或医学问题（仅本地）",q,true){q=it}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton({q=c.symptoms.firstOrNull()?.title.orEmpty()}){Text("近期症状")}
            OutlinedButton({q=c.meds.firstOrNull()?.title.orEmpty()}){Text("现用药")}
        }
        ButtonBar("检索原文片段",Icons.Outlined.Search){queried=q.trim()}
        Label("中英文术语扩展和片段检索；完整公开证据学习入口见上方。",12,Muted)
    }
    if(queried.isNotBlank())EvidenceResults(remember(d.records,queried){findEvidence(d.records,queried)},open)
    CardArea{
        Label("AI 循证分析流程演示",17,Ink,true)
        Label("只发送程序内置虚拟腹痛病例，不发送当前患者或导入文献。",13,Muted)
        if(channel==null||channel.model.isBlank()){
            OutlinedButton(setup){Text("配置 AI 接口")}
        }else{
            Label(d.activeChannel+" · "+channel.model,13,Ocean)
            Button(onClick={confirm=true},enabled=!sending&&channel.base.startsWith("https://",true)){Text(if(sending)"正在请求" else "运行固定虚拟病例")}
            if(!channel.base.startsWith("https://",true))Label("此演示仅允许 HTTPS。",12,Peach)
        }
        if(response.isNotBlank())SelectionContainer{Label(response,14)}
    }
    if(confirm&&channel!=null)AlertDialog(onDismissRequest={confirm=false},title={Text("确认发送固定虚拟病例")},text={
        Text("发送至 "+channel.base+"\n"+syntheticStudyPrompt()+"\n可能计费，回答未经证据核验。")
    },confirmButton={TextButton({
        confirm=false
        sending=true
        response=""
        scope.launch{
            try{response=channel.request(syntheticStudyPrompt())}
            catch(e:CancellationException){throw e}
            catch(e:Exception){response=explain(e)}
            finally{sending=false}
        }
    }){Text("确认发送")}},dismissButton={TextButton({confirm=false}){Text("取消")}})
}

