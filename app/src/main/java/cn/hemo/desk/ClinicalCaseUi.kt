package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable fun PatientCaseWorkspace(d:Desk,p:Patient,open:(Record)->Unit,setup:()->Unit,save:(Record)->Unit,configureRoutes:()->Unit){
    val context=remember(d,p){buildCaseSnapshot(d,p)}
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var task by remember(p.id){mutableStateOf("综合分析")}
    var question by remember(p.id){mutableStateOf("")}
    var publicQuery by remember(p.id){mutableStateOf("")}
    var evidence by remember(p.id){mutableStateOf(emptyList<P1Source>())}
    var paperEntries by remember(p.id){mutableStateOf(emptyList<PaperEntry>())}
    var pickedFacts by remember(p.id){mutableStateOf(emptySet<String>())}
    var pickedEvidence by remember(p.id){mutableStateOf(emptySet<String>())}
    var prepared by remember(p.id){mutableStateOf("")}
    var authorization by remember(p.id){mutableStateOf(false)}
    var publicConsent by remember(p.id){mutableStateOf(false)}
    var independentConsent by remember(p.id){mutableStateOf(false)}
    var busy by remember(p.id){mutableStateOf(false)}
    var status by remember(p.id){mutableStateOf("")}
    var draft by remember(p.id){mutableStateOf<CaseDraft?>(null)}
    var independent by remember(p.id){mutableStateOf<P1IndependentReview?>(null)}
    var frozenFacts by remember(p.id){mutableStateOf(emptyList<CaseFact>())}
    var frozenEvidence by remember(p.id){mutableStateOf(emptyList<P1Source>())}
    var frozenQuestion by remember(p.id){mutableStateOf("")}
    var frozenModel by remember(p.id){mutableStateOf("")}
    var showContext by remember(p.id){mutableStateOf(false)}
    var showEvidence by remember(p.id){mutableStateOf(false)}
    var historyExpanded by remember(p.id){mutableStateOf(false)}
    val route=clinicalRoute(d,task)
    val reviewerRoute=clinicalRoute(d,CASE_REVIEW_TASK)
    val embedRoute=clinicalRoute(d,CASE_EMBED_TASK)
    val facts=context.facts.filter{it.id in pickedFacts}
    val sources=evidence.filter{it.id in pickedEvidence}
    fun invalidate(){prepared="";authorization=false;draft=null;independent=null;independentConsent=false;frozenFacts=emptyList();frozenEvidence=emptyList();status=""}
    fun combine(extra:List<P1Source>){
        evidence=(evidence+extra).distinctBy{p1EvidenceFingerprint(it)}.take(30).mapIndexed{i,s->s.copy(id="E"+(i+1))}
        pickedEvidence=emptySet();invalidate();showEvidence=true
    }
    LaunchedEffect(context,route){pickedFacts=emptySet();invalidate()}
    CardArea{
        Label("患者专属临床辅助工作台",20,Ink,true)
        Label("当前档案 · 从临床资料与医学证据出发，生成待医生复核的分析草稿",13,Muted)
        Choices(caseTasks,task){if(!busy){task=it;invalidate()}}
        Field("当前医学问题（勿填写姓名、身份证、联系方式）",question,true){if(!busy){question=it.take(500);invalidate()}}
        val recent=d.forPerson(p.id).filter{it.kind=="症状"}.take(3)
        recent.forEach{r->OutlinedButton({question=r.title.take(500);task="症状与鉴别";invalidate()},enabled=!busy){Text("分析症状："+r.title.take(45))}}
        Label("分析接口："+(route?.let{it.name+" · "+it.channel.model+" · "+it.channel.base}?:"未配置可用 HTTPS 通道"),12,Muted)
        OutlinedButton(configureRoutes,enabled=!busy){Text("配置临床任务模型")}
        if(route==null)TextButton(setup){Text("配置 AI 接口")}
    }
    CardArea{
        Label("1. 患者临床资料",17,Ink,true)
        Label("已核验化验、历史用药、症状、实际透析、处方、复查及人工长期记忆。自动排除未核验化验与既往 AI 草稿。",13,Muted)
        context.gaps.forEach{Label("缺失："+it,12,Peach)}
        Label("可选 "+context.facts.size+" 条；已选 "+pickedFacts.size+" 条",13,Ocean)
        OutlinedButton({showContext=!showContext},enabled=!busy){Text(if(showContext)"收起患者资料" else "选择患者资料")}
        if(showContext){
            context.facts.groupBy{it.category}.forEach{(category,items)->
                val all=items.all{it.id in pickedFacts}
                Row{Checkbox(all,{on->if(!busy){pickedFacts=if(on)(pickedFacts+items.map{it.id}).take(45).toSet() else pickedFacts-items.map{it.id}.toSet();invalidate()}},enabled=!busy);Label(category,15,Ink,true)}
                items.forEach{f->
                    Row{Checkbox(f.id in pickedFacts,{on->if(!busy){pickedFacts=if(on)(pickedFacts+f.id).take(45).toSet() else pickedFacts-f.id;invalidate()}},enabled=!busy);Label(f.id+" "+f.text,13)}
                    d.records.firstOrNull{it.id==f.recordId&&it.owner==p.id}?.let{r->TextButton({open(r)},enabled=!busy){Text("查看原始患者记录")}}
                }
            }
        }
    }
    CardArea{
        Label("2. 病情驱动的循证检索",17,Ink,true)
        Label("根据当前问题、症状、用药及化验检索个人知识库；外部文献只使用单独确认的公开检索词。",13,Muted)
        Button(onClick={evidence=caseLocalEvidence(d,p,question,task);pickedEvidence=emptySet();paperEntries=emptyList();invalidate();showEvidence=true;status=if(evidence.isEmpty())"未找到本地证据，建议导入指南或检索公开文献" else "已匹配 "+evidence.size+" 条候选原文"},enabled=!busy){Text("检索个人医学知识库")}
        Field("公开文献检索词（不含患者资料）",publicQuery){if(!busy){publicQuery=it.take(500);publicConsent=false}}
        Row{Checkbox(publicConsent,{publicConsent=it},enabled=!busy);Label("确认公开检索词不含患者信息",13)}
        Button(onClick={
            if(caseIdentifierHits(p,publicQuery).isNotEmpty()){status="公开检索词含疑似身份信息";publicConsent=false;return@Button}
            val q=publicQuery.trim();busy=true;publicConsent=false
            scope.launch{
                try{paperEntries=papers(q);combine(p1PaperSources(paperEntries));status="公开摘要已加入候选；摘要不是全文"}
                catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}finally{busy=false}
            }
        },enabled=!busy&&publicConsent&&publicQuery.isNotBlank()){Text("联合检索 Europe PMC")}
        paperEntries.filter{it.pmcid.matches(Regex("PMC[0-9]+"))}.forEach{paper->
            OutlinedButton(onClick={busy=true;scope.launch{
                try{combine(p1RankSources(p1FullTextSources(paper,fetchFullText(paper.pmcid)),publicQuery,6));status="已加入全文片段候选"}
                catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}finally{busy=false}
            }},enabled=!busy){Text("读取全文："+paper.title.take(48))}
        }
        if(embedRoute!=null)OutlinedButton(onClick={
            if(caseIdentifierHits(p,publicQuery).isNotEmpty()){status="公开检索词含疑似身份信息";publicConsent=false;return@OutlinedButton}
            val q=publicQuery.trim();busy=true;publicConsent=false
            scope.launch{
                try{combine(P1VectorIndex.search(ctx,embedRoute.channel,q,d.records,embedRoute.channel.model));status="已检索既有公开文献向量索引"}
                catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}finally{busy=false}
            }
        },enabled=!busy&&publicConsent&&publicQuery.isNotBlank()){Text("检索本机语义索引")}
        Label("候选 "+evidence.size+" 条 · 已选 "+pickedEvidence.size+" 条",13,Ocean)
        OutlinedButton({showEvidence=!showEvidence},enabled=!busy){Text(if(showEvidence)"收起证据" else "核对并选择证据")}
        if(showEvidence)evidence.forEach{s->
            Row{Checkbox(s.id in pickedEvidence,{on->if(!busy){pickedEvidence=if(on)(pickedEvidence+s.id).take(12).toSet() else pickedEvidence-s.id;invalidate()}},enabled=!busy);Label(s.id+" "+s.title,14,Ink,true)}
            Label(s.source+" · "+s.date+" · "+s.version.ifBlank{"版本未记录"},12,Muted)
            SelectionContainer{Label(s.text,13)}
            d.records.firstOrNull{it.id==s.recordId&&it.owner.isBlank()&&it.kind=="资料"}?.let{r->TextButton({open(r)},enabled=!busy){Text("查看知识库原文")}}
        }
    }
    CardArea{
        Label("3. 综合分析与授权",17,Ink,true)
        Label("默认仅本机选材。HTTPS 不等同合规，真实病历不得发送未获机构批准的服务；未完成合规验收前仅使用合成资料。",13,Peach)
        OutlinedButton(onClick={
            runCatching{
                val current=p.id
                require(context.owner==current)
                require(sources.all{p1CurrentIndexedSource(it,d.records)}){"来源已变更，请重新检索"}
                casePrompt(task,question.trim(),facts,sources)
            }.onSuccess{payload->
                val hits=caseIdentifierHits(p,payload)
                if(hits.isNotEmpty()){status="发现疑似直接身份信息，禁止外发；请修订问题或取消包含身份信息的资料";prepared="";authorization=false}
                else{prepared=payload;authorization=false;status="请逐字核对实际发送内容"}
            }.onFailure{status=it.message?:"无法构建分析请求"}
        },enabled=!busy&&route!=null&&facts.isNotEmpty()&&sources.isNotEmpty()&&question.isNotBlank()){Text("预览本次实际发送内容")}
        if(prepared.isNotBlank()){
            SelectionContainer{Label(prepared,13)}
            Row{Checkbox(authorization,{authorization=it},enabled=!busy);Label("已核对全部内容，无直接身份信息；仅合成资料或已获机构明确授权的数据及服务，确认本次发送",13)}
            Button(onClick={
                val target=route?:return@Button
                val f=facts.toList();val s=sources.toList();val q=question.trim()
                if(caseIdentifierHits(p,prepared).isNotEmpty()){status="身份检查失败";authorization=false;return@Button}
                val payload=casePrompt(task,q,f,s)
                if(payload!=prepared){invalidate();status="资料已变化，必须重新预览";return@Button}
                busy=true;authorization=false;draft=null;independent=null;independentConsent=false
                scope.launch{
                    try{
                        draft=caseValidateDraft(target.channel.clinicalDraftRequest(payload),f,s)
                        frozenFacts=f;frozenEvidence=s;frozenQuestion=q;frozenModel=target.name+" / "+target.channel.model
                        status="已生成草稿；引用与事实编号校验通过，内容仍需人工核对"
                    }catch(e:CancellationException){throw e}catch(e:Exception){status="分析未通过："+explain(e)}finally{busy=false}
                }
            },enabled=!busy&&authorization&&route!=null){Text(if(busy)"分析中" else "生成患者临床辅助分析")}
        }
    }
    if(status.isNotBlank())Label(status,13,Ocean)
    draft?.let{a->CardArea{
        Label("4. 患者分析草稿 · 待医师审核",18,Ink,true)
        if(a.findings.isEmpty())Label("证据不足，未形成有依据的分析方向。",14,Muted)
        a.findings.forEach{f->
            Label(f.category,15,Ink,true);SelectionContainer{Label(f.statement,14)}
            f.facts.forEach{id->frozenFacts.firstOrNull{it.id==id}?.let{v->Label("["+id+"] "+v.text.take(300),12,Muted);d.records.firstOrNull{it.id==v.recordId&&it.owner==p.id}?.let{r->TextButton({open(r)}){Text("追溯患者记录")}}}}
            f.citations.forEach{c->Label("["+c.sourceId+"] "+c.quote,13,Muted)}
        }
        a.missing.forEach{Label("待补充："+it,13,Peach)}
        a.limitations.forEach{Label("局限："+it,13,Muted)}
        val independentRoute=reviewerRoute?.takeIf{it.channel.base!=route?.channel?.base||it.channel.model!=route?.channel?.model}
        if(independentRoute!=null){
            Label("独立证据复核："+independentRoute.name+" · "+independentRoute.channel.model,13,Muted)
            Row{Checkbox(independentConsent,{independentConsent=it},enabled=!busy);Label("确认向第二个已批准模型发送本次草稿与证据（草稿可能含患者资料）",13)}
            OutlinedButton(onClick={
                val prompt=p1IndependentPrompt(caseAsAnswer(a),frozenEvidence)
                if(caseIdentifierHits(p,prompt).isNotEmpty()){status="复核内容含疑似身份信息";independentConsent=false;return@OutlinedButton}
                busy=true;independentConsent=false;independent=null
                scope.launch{try{independent=p1ParseIndependentReview(independentRoute.channel.clinicalDraftRequest(prompt),caseAsAnswer(a),frozenEvidence);status="独立筛查完成；仍需医师复核"}
                    catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}finally{busy=false}}
            },enabled=!busy&&independentConsent){Text("执行独立证据复核")}
        }else Label("未配置不同的独立复核模型。",12,Muted)
        independent?.claims?.forEach{Label("概括 "+it.claimIndex+" "+it.verdict+" · "+it.reason,13,Muted)}
        independent?.sources?.forEach{Label("证据 "+it.sourceId+" · "+it.flags.joinToString(),12,Muted)}
        Button(onClick={runCatching{caseArchive(p,task,frozenQuestion,frozenFacts,frozenEvidence,a,frozenModel,independent)}.onSuccess{save(it);status="已提交保存草稿，以系统保存提示为准"}.onFailure{status=it.message?:"草稿保存失败"}},enabled=!busy){Text("保存患者专属分析草稿")}
        Label("不写入正式用药、透析处方或复查计划。",13,Peach)
    }}
    CardArea{
        val previous=d.forPerson(p.id).filter{it.kind==CASE_RECORD}
        Label("5. 历次分析及医师复核",17,Ink,true)
        Label("已保存 "+previous.size+" 条；既往 AI 草稿不会自动作为医学事实输入模型。",13,Muted)
        OutlinedButton({historyExpanded=!historyExpanded}){Text(if(historyExpanded)"收起历史" else "查看历史与审核")}
        if(historyExpanded)previous.take(30).forEach{r->
            Label(r.date+" · "+r.title+" · "+r.group,14,Ink,true)
            TextButton({open(r)}){Text("查看草稿与证据快照")}
            if(r.group==CASE_PENDING)CaseReviewControls(r,p.id,save)
        }
    }
}
@Composable fun CaseReviewControls(r:Record,owner:String,save:(Record)->Unit){
    var reviewer by remember(r.id){mutableStateOf("")}
    var note by remember(r.id){mutableStateOf("")}
    var status by remember(r.id){mutableStateOf("")}
    Field("医师审核人",reviewer){reviewer=it.take(80)}
    Field("人工核对意见及后续安排",note,true){note=it.take(1500)}
    fun review(accepted:Boolean){runCatching{caseReviewRecord(r,owner,reviewer,note,accepted)}.onSuccess{save(it)}.onFailure{status=it.message?:"审核记录不完整"}}
    OutlinedButton({review(true)}){Text("保存已复核意见（不执行医嘱）")}
    TextButton({review(false)}){Text("退回草稿")}
    if(status.isNotBlank())Label(status,12,Peach)
}
