package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class StudyRequest(val data:PreparedClinical,val channel:Channel)
@Composable fun ClinicalTurnView(t:ClinicalTurn,library:List<Record>,open:(Record)->Unit){
    var expanded by remember(t.id){mutableStateOf(false)}
    val audit=remember(t){checkStudyCitations(t.answer,t.evidence)}
    Label(t.mode+" · "+t.at.take(16)+" · "+t.model,13,Muted)
    Label(t.question,16,Ink,true)
    SelectionContainer{Label(t.answer,14)}
    Label("引用编号匹配 "+audit.recognized.size+" 个；未知编号 "+audit.unknown.joinToString("、").ifBlank{"无"},13,if(audit.unknown.isEmpty())Muted else Peach)
    Label("仅核查编号是否存在，不证明结论受到原文支持。无引用时不得声称已循证核验。",12,Muted)
    t.evidence.forEach{e->
        var show by remember(t.id,e.ref){mutableStateOf(false)}
        TextButton({show=!show}){Text(e.ref+" · "+e.title)}
        if(show){
            Label("版本 "+e.version.ifBlank{"未知"}+" · 原文字符 "+(e.start+1)+"–"+e.end,12,Muted)
            SelectionContainer{Label(e.excerpt,13)}
            val original=library.firstOrNull{r->r.id==e.recordId&&r.kind=="资料"&&r.owner.isBlank()&&e.end<=r.notes.length&&e.start>=0&&e.start<e.end&&r.notes.substring(e.start,e.end)==e.excerpt}
            if(original!=null)OutlinedButton({open(original)}){Text("查看匹配原文")}
            else Label("原记录缺失或已更新，以上为当轮保存的原文快照。",12,Peach)
        }
    }
    TextButton({expanded=!expanded}){Text(if(expanded)"收起请求快照" else "查看当轮请求快照")}
    if(expanded)SelectionContainer{Label(t.prompt,12)}
}
@Composable fun PatientAiPage(d:Desk,p:Patient,vm:DeskModel,open:(Record)->Unit,setup:()->Unit){
    val c=patientContext(d,p.id)?:return
    val history=d.clinicalTurns.filter{it.owner==p.id}.sortedBy{it.at}
    var mode by remember(p.id){mutableStateOf(clinicalModes.first())}
    var q by remember(p.id){mutableStateOf("")}
    var includeNotes by remember(p.id){mutableStateOf(false)}
    var follow by remember(p.id){mutableStateOf(false)}
    var hits by remember(p.id){mutableStateOf(emptyList<EvidencePassage>())}
    var chosen by remember(p.id){mutableStateOf(emptySet<String>())}
    var prepared by remember(p.id){mutableStateOf<StudyRequest?>(null)}
    var approved by remember(p.id){mutableStateOf(false)}
    var result by remember(p.id){mutableStateOf<ClinicalTurn?>(null)}
    var status by remember(p.id){mutableStateOf("")}
    var busy by remember(p.id){mutableStateOf(false)}
    var delete by remember(p.id){mutableStateOf<ClinicalTurn?>(null)}
    var job by remember(p.id){mutableStateOf<kotlinx.coroutines.Job?>(null)}
    val scope=rememberCoroutineScope()
    val channel=taskChannel(d,clinicalTask(mode))
    fun key(h:EvidencePassage)=h.record.id+":"+h.start
    fun invalidate(){prepared=null;approved=false}
    Banner("患者专属 AI 教学工作台。可本地整理当前档案；联网仅限虚构合成病例与有权使用的公开证据。真实患者资料不得发送。AI 回答不是医嘱，不自动改动用药。")
    CardArea{
        Label("分析模式",17,Ink,true)
        Choices(clinicalModes,mode){if(!busy){mode=it;invalidate();hits=emptyList();chosen=emptySet()}}
        Field("问题（最多1200字符）",q,true){if(!busy){q=it.take(1200);invalidate();hits=emptyList();chosen=emptySet()}}
        OutlinedButton(onClick={q=when(mode){
            "综合化验分析"->"请按各专科指标整理历史变化、数据缺失与需要复核的风险"
            "症状鉴别与机制"->"请分析已记录症状的鉴别、机制和需补充的资料"
            "用药风险复核"->"请结合当前药物、化验和说明书复核风险与证据缺口"
            "复查与疗效"->"请比较治疗前后指标，列出疗效及安全监测资料缺口"
            "独立复核"->"请独立复核已保存的前轮回答，指出遗漏和依据不足"
            else->"请比较与本病例问题有关的证据原文与局限"
        };invalidate();hits=emptyList();chosen=emptySet()},enabled=!busy){Text("使用本模式问题模板")}
        Row{Checkbox(includeNotes,{if(!busy){includeNotes=it;invalidate()}});Label("纳入病史、症状、透析和用药自由文本（仅合成资料）",13)}
        Row{Checkbox(follow,{if(!busy){follow=it;invalidate()}});Label("带入本档案最近3轮已保存问答",13)}
        var showContext by remember(p.id){mutableStateOf(false)}
        TextButton({showContext=!showContext}){Text(if(showContext)"收起本地资料预览" else "查看本地结构化资料")}
        if(showContext)SelectionContainer{Label(remember(c,includeNotes){structuredClinicalSnapshot(c,includeNotes)},13)}
    }
    CardArea{
        Label("自动检索本地证据",17,Ink,true)
        Button(onClick={
            invalidate();chosen=emptySet();hits=emptyList();busy=true
            val question=q
            job=scope.launch{
                try{hits=withContext(Dispatchers.Default){findEvidence(d.records,question,8)};status=if(hits.isEmpty())"未找到正文片段，可不带证据继续教学分析" else "请核对并选择获准使用的公开片段"}
                catch(e:CancellationException){throw e}catch(e:Exception){status="本地检索失败"}
                finally{busy=false}
            }
        },enabled=!busy&&q.isNotBlank()){Text("检索相关原文")}
        hits.forEach{h->
            val k=key(h)
            Row{Checkbox(k in chosen,{on->if(!busy){chosen=if(on)chosen+k else chosen-k;invalidate()}});Label(h.record.title,14,Ink,true)}
            Label("原文字符 "+(h.start+1)+"–"+h.end,12,Muted)
            SelectionContainer{Label(h.text,13)}
        }
        Label("当前采用本地词法检索；未自动调用外部向量服务。只发送勾选片段。",12,Muted)
    }
    CardArea{
        Label("请求准备与发送",17,Ink,true)
        Label("任务："+clinicalTask(mode)+" · "+(channel?.model?:"未配置"),13,Ocean)
        if(channel==null||!studyEndpointAllowed(channel)){
            Label("请配置有效 HTTPS 模型接口；此工作台不允许 HTTP。",13,Peach)
            OutlinedButton(setup){Text("配置 AI 接口")}
        }
        Button(onClick={
            val cfg=channel?:return@Button
            try{
                prepared=StudyRequest(prepareClinical(c,mode,q,hits.filter{key(it) in chosen},if(follow)history else emptyList(),includeNotes),cfg)
                approved=false;status="已生成待审核请求"
            }catch(e:Exception){status=e.message?:"无法准备请求"}
        },enabled=!busy&&q.isNotBlank()&&channel!=null&&studyEndpointAllowed(channel)){Text("生成完整请求预览")}
        prepared?.let{req->
            Label("目标："+endpoint(req.channel.base)+" · "+req.channel.model,13,Ink,true)
            Label("以下是本轮实际发送的用户消息全文；请逐项检查。固定系统提示词仍由原有接口添加。",12,Muted)
            SelectionContainer{Label(req.data.prompt,12)}
            Row{Checkbox(approved,{if(!busy)approved=it});Label("确认全是虚构资料及获准使用的公开原文，不含真实患者或其他个人信息；授权发往上述接口，可能计费",13)}
            Button(onClick={
                approved=false;busy=true;result=null;status=""
                job=scope.launch{
                    try{
                        val answer=req.channel.request(req.data.prompt)
                        require(answer.length<=24000){"模型返回超过2.4万字符，请缩短问题"}
                        result=ClinicalTurn(owner=req.data.owner,mode=req.data.mode,question=req.data.question,prompt=req.data.prompt,answer=answer,model=req.channel.model,evidence=req.data.evidence)
                        status="分析完成，需人工复核；可选择保存本轮"
                    }catch(e:CancellationException){status="已取消";throw e}
                    catch(e:Exception){status=explain(e)}
                    finally{busy=false;prepared=null}
                }
            },enabled=!busy&&approved&&studyEndpointAllowed(req.channel)){Text("确认发送并分析")}
        }
        if(busy){LinearProgressIndicator(Modifier.fillMaxWidth());TextButton({job?.cancel()}){Text("取消任务")}}
        if(status.isNotBlank())Label(status,13,Ocean)
    }
    result?.let{t->CardArea{
        Label("本轮 AI 回答（未审核）",17,Ink,true)
        ClinicalTurnView(t,d.records,open)
        Button(onClick={
            val current=vm.data?:return@Button
            runCatching{saveClinicalTurn(current,t)}.onSuccess{next->vm.write(next){status="本轮已加密保存";result=null;invalidate()}}.onFailure{status=it.message.orEmpty()}
        },enabled=!busy&&!vm.busy){Text("保存本轮到当前档案")}
        TextButton({result=null}){Text("丢弃未保存回答")}
    }}
    CardArea{
        Label("本档案问答历史（"+history.size+"/40）",17,Ink,true)
        if(history.isEmpty())Label("尚未保存问答",13,Muted)
        history.asReversed().forEach{t->
            key(t.id){
                var show by remember{mutableStateOf(false)}
                HorizontalDivider()
                Label(t.at.take(16)+" · "+t.mode,13,Muted)
                Label(t.question,14,Ink,true)
                Row{
                    TextButton({show=!show}){Text(if(show)"收起" else "展开问答")}
                    TextButton({delete=t}){Text("删除")}
                }
                if(show)ClinicalTurnView(t,d.records,open)
            }
        }
    }
    delete?.let{t->AlertDialog(onDismissRequest={delete=null},title={Text("删除这一轮问答？")},text={Text("仅删除本地 AI 问答及其快照，不修改原档案；不撤回已发往外部服务的信息。")},confirmButton={TextButton({
        val current=vm.data
        if(current!=null&&!vm.busy)vm.write(current.copy(clinicalTurns=current.clinicalTurns.filterNot{it.owner==p.id&&it.id==t.id})){invalidate();delete=null}
    }){Text("删除")}},dismissButton={TextButton({delete=null}){Text("取消")}})}
}
