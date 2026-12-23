package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable fun P1RagPanel(d:Desk,open:(Record)->Unit,setup:()->Unit,archive:((Record)->Unit)?=null){
    var query by remember{mutableStateOf("")}
    var snapshot by remember{mutableStateOf("")}
    var sources by remember{mutableStateOf(emptyList<P1Source>())}
    var entries by remember{mutableStateOf(emptyList<PaperEntry>())}
    var selected by remember{mutableStateOf(emptySet<String>())}
    var consent by remember{mutableStateOf(false)}
    var answer by remember{mutableStateOf<P1Answer?>(null)}
    var embedding by remember{mutableStateOf("BAAI/bge-m3")}
    var rerank by remember{mutableStateOf("BAAI/bge-reranker-v2-m3")}
    var ranking by remember{mutableStateOf(emptyList<P1RankedSource>())}
    var independent by remember{mutableStateOf<P1IndependentReview?>(null)}
    var reviewerChannel by remember{mutableStateOf("")}
    var reviewerConsent by remember{mutableStateOf(false)}
    var answerSources by remember{mutableStateOf(emptyList<P1Source>())}
    var assessments by remember{mutableStateOf(emptyMap<String,P1EvidenceAssessment>())}
    var status by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    val cfg=d.connections[d.activeChannel]
    val chosen=sources.filter{it.id in selected}
    val vectorCfg=d.connections["硅基流动"]
    var indexCount by remember{mutableStateOf<Int?>(null)}
    LaunchedEffect(d.records){indexCount=runCatching{P1VectorIndex.count(ctx,d.records)}.getOrNull()}
    fun reset(){sources=emptyList();entries=emptyList();selected=emptySet();consent=false;answer=null;ranking=emptyList();answerSources=emptyList();assessments=emptyMap();independent=null;reviewerConsent=false;status=""}
    CardArea{
        Label("公开医学循证 RAG",18,Ink,true)
        Label("独立公开问题；不自动读取或外发患者档案。文献类型、证据等级与适用性需人工核验。",13,Muted)
        Field("公开检索问题（禁止输入病历）",query){if(!busy){query=it;reset()}}
        Button(onClick={
            reset();snapshot=query.trim().take(500);sources=p1LocalSources(d.records,snapshot)
            status=if(sources.isEmpty())"未匹配本地原文；不能据此认定无证据" else "本地候选已生成，请逐项选择"
        },enabled=!busy&&query.isNotBlank()){Text("检索本地知识库")}
        Row{Checkbox(consent,{if(!busy)consent=it});Label("确认检索词及所选片段是公开获准外发资料，不含患者信息",13)}
        Button(onClick={
            val q=query.trim().take(500);busy=true;reset();snapshot=q
            scope.launch{
                try{entries=papers(q);sources=p1PaperSources(entries);status="已检索 Europe PMC 开放获取题录；摘要非全文"}
                catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}
                finally{busy=false;consent=false}
            }
        },enabled=!busy&&consent&&query.isNotBlank()){Text("检索 Europe PMC")}
        Label("本机加密向量索引："+(indexCount?.toString()?:"未读取")+" 条有效快照（可重建，不纳入备份）",13,Muted)
        Field("索引向量模型",embedding){if(!busy){embedding=it;ranking=emptyList();consent=false}}
        Label("索引查询目标："+(vectorCfg?.base?:"未配置"),12,Muted)
        OutlinedButton(onClick={
            val target=vectorCfg?:return@OutlinedButton
            val q=query.trim().take(500);reset();snapshot=q;busy=true
            scope.launch{
                try{sources=P1VectorIndex.search(ctx,target,q,d.records,embedding.trim());status=if(sources.isEmpty())"当前模型暂无可用索引" else "已从本机索引匹配原文；只向接口发送查询词"}
                catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}finally{busy=false;consent=false}
            }
        },enabled=!busy&&consent&&query.isNotBlank()&&vectorCfg?.base?.startsWith("https://",true)==true&&embedding.isNotBlank()){Text("搜索已建立的本机向量索引")}
        TextButton(onClick={busy=true;scope.launch{try{P1VectorIndex.clearAsync(ctx);indexCount=0;status="已清理可重建索引"}catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}finally{busy=false}}},enabled=!busy){Text("清理本机向量索引")}
        if(cfg==null||cfg.model.isBlank())OutlinedButton(setup){Text("配置生成模型")}
        else Label("生成接口："+cfg.base+" · "+cfg.model,13,Muted)
    }
    entries.filter{it.pmcid.matches(Regex("PMC[0-9]+"))}.forEach{p->
        CardArea{
            Label(p.title,14,Ink,true)
            OutlinedButton(onClick={
                busy=true;selected=emptySet();consent=false;answer=null;ranking=emptyList()
                scope.launch{
                    try{
                        val full=p1FullTextSources(p,fetchFullText(p.pmcid))
                        sources=p1RankSources(full,snapshot,12)
                        status=if(sources.isEmpty())"全文未找到匹配片段" else "已检索全文候选片段，须核对原文"
                    }catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}
                    finally{busy=false}
                }
            },enabled=!busy){Text("读取开放全文并检索片段")}
        }
    }
    sources.forEach{s->CardArea{
        Row{Checkbox(s.id in selected,{on->
            if(!busy&&(s.id in selected||selected.size<12)){selected=if(on)selected+s.id else selected-s.id;consent=false;answer=null;ranking=emptyList()}
        },enabled=!busy);Label(s.id+" · "+s.title,14,Ink,true)}
        Label(s.date+" · "+s.source+" · 版本 "+s.version.ifBlank{"未记录"},12,Muted)
        SelectionContainer{Label(s.text,13)}
        Label("原文快照 SHA-256："+p1EvidenceFingerprint(s),12,Muted)
        val record=d.records.firstOrNull{it.id==s.recordId&&it.owner.isBlank()&&it.kind=="资料"}
        if(record!=null)OutlinedButton({open(record)}){Text("打开本地原文")}
        else if(s.source.startsWith("https://pubmed.ncbi.nlm.nih.gov/")||s.source.startsWith("https://europepmc.org/articles/"))
            OutlinedButton({runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(s.source)))}}){Text("打开文献来源")}
    }}
    if(chosen.isNotEmpty())CardArea{
        Label("发送前核对："+chosen.size+" 个片段（最多12）",14,Ink,true)
        Row{Checkbox(consent,{if(!busy)consent=it});Label("已复核全部发送内容、目标接口及费用；无患者信息",13)}
        Field("向量模型",embedding){if(!busy){embedding=it;ranking=emptyList();consent=false}}
        Field("重排序模型（可空）",rerank){if(!busy){rerank=it;ranking=emptyList();consent=false}}
        Label("向量检索目标："+(vectorCfg?.base?:"未配置"),12,Muted)
        OutlinedButton(onClick={
            val target=vectorCfg?:return@OutlinedButton
            val frozen=chosen.toList();val q=snapshot
            busy=true;answer=null;ranking=emptyList()
            scope.launch{
                try{val result=P1VectorIndex.rank(ctx,target,q,frozen,d.records,embedding.trim(),rerank.trim());ranking=result.ranked;indexCount=P1VectorIndex.count(ctx,d.records);status="排序完成：复用 "+result.reused+"，新增 "+result.added+"；相关性不是证据等级"}
                catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}
                finally{busy=false;consent=false}
            }
        },enabled=!busy&&consent&&vectorCfg!=null&&vectorCfg.base.startsWith("https://",true)&&embedding.isNotBlank()){Text("向量检索并重排序所选片段")}
        ranking.forEach{r->Label(r.source.id+" · 相关性 "+r.score,12,Muted)}
        Button(onClick={
            val target=cfg?:return@Button
            val frozen=ranking.takeIf{it.isNotEmpty()}?.map{it.source}?:chosen.toList();val q=snapshot
            busy=true;answer=null;status=""
            scope.launch{
                try{answer=p1ValidateAnswer(target.request(p1RagPrompt(q,frozen)),frozen);answerSources=frozen;assessments=emptyMap();independent=null;reviewerConsent=false;status="引用 ID 与逐字引文已校验；不代表医学推论已核验"}
                catch(e:CancellationException){throw e}catch(e:Exception){status="未通过生成或引用校验："+explain(e)}
                finally{busy=false;consent=false}
            }
        },enabled=!busy&&consent&&cfg!=null&&cfg.base.startsWith("https://",true)&&cfg.model.isNotBlank()){Text("生成带可追溯引用的学习摘要")}
    }
    if(status.isNotBlank())Label(status,14,Ocean)
    answer?.let{a->CardArea{
        Label("模型学习摘要（未临床审核）",17,Ink,true)
        if(a.claims.isEmpty())Label("证据不足，未形成摘要",14)
        a.claims.forEach{claim->
            Label(claim.statement,14)
            claim.citations.forEach{c->Label("["+c.sourceId+"] "+c.quote,13,Muted)}
        }
        a.limitations.forEach{Label("局限："+it,13,Muted)}
        Label("已验证引文存在，尚未验证概括是否被证据支持。不能用于处方、诊断或治疗调整。",13,Peach)
        Label("独立模型语义与证据质量复核（辅助筛查）",15,Ink,true)
        val reviewers=d.connections.filter{(name,channel)->name!=d.activeChannel&&(channel.base!=cfg?.base||channel.model!=cfg?.model)&&channel.base.startsWith("https://",true)&&channel.model.isNotBlank()}
        if(reviewers.isEmpty())Label("请配置另一 HTTPS 模型通道；当前没有独立复核通道。",13,Muted)
        else{
            Choices(reviewers.keys.toList(),reviewerChannel){if(!busy){reviewerChannel=it;reviewerConsent=false;independent=null}}
            Row{Checkbox(reviewerConsent,{if(!busy)reviewerConsent=it});Label("确认向独立模型发送公开摘要及原文，可能计费",13)}
            Button(onClick={
                val target=reviewers[reviewerChannel]?:return@Button
                val frozen=answerSources.toList();busy=true;independent=null
                scope.launch{
                    try{independent=p1ParseIndependentReview(target.request(p1IndependentPrompt(a,frozen)),a,frozen);status="独立模型筛查完成，仍需人工复核"}
                    catch(e:CancellationException){throw e}catch(e:Exception){status=explain(e)}finally{busy=false;reviewerConsent=false}
                }
            },enabled=!busy&&reviewerConsent&&reviewerChannel in reviewers){Text("独立复核概括与来源")}
        }
        independent?.let{r->
            r.claims.forEach{v->Label("概括 "+v.claimIndex+" · "+v.verdict+" · "+v.reason,13,Muted)}
            r.sources.forEach{v->Label(v.sourceId+" · 质量疑点 "+v.flags.joinToString().ifBlank{"模型未标记，不代表高质量"},13,Muted)}
        }
        if(archive!=null){
            Label("人工证据分类与确定性（可选）",15,Ink,true)
            answerSources.forEach{s->
                val assessment=assessments[s.id]?:P1EvidenceAssessment()
                fun edit(value:P1EvidenceAssessment){assessments=assessments+(s.id to value)}
                Label(s.id+" · "+s.title,13,Ink,true)
                Choices(p1EvidenceTypes,assessment.type){edit(assessment.copy(type=it))}
                Choices(p1Certainties,assessment.certainty){edit(assessment.copy(certainty=it))}
                if(assessment.certainty!="未评定"){
                    Field("人工审核人",assessment.reviewer){edit(assessment.copy(reviewer=it.take(80)))}
                    Field("评级理由及适用性局限",assessment.rationale,true){edit(assessment.copy(rationale=it.take(500)))}
                }
            }
            OutlinedButton(onClick={
                runCatching{p1BuildArchive(snapshot,answerSources,a,assessments).let{r->r.copy(notes=r.notes+"\n独立模型筛查（非人工审核）：\n"+(independent?.let{v->v.claims.joinToString("\n"){it.claimIndex.toString()+" "+it.verdict+" "+it.reason}+"\n"+v.sources.joinToString("\n"){it.sourceId+" "+it.flags.joinToString()}}?:"未运行"))}}.onSuccess{archive(it)}.onFailure{status=it.message?:"学习记录未保存"}
            },enabled=!busy){Text("保存本机循证学习记录")}
            Label("归档保留原文快照及引用，不纳入后续原始证据检索。",12,Muted)
        }
    }}
}

@Composable fun P1PatientPanel(d:Desk,p:Patient,open:(Record)->Unit){
    val review=remember(d,p){p1PatientReview(d,p)}
    var expanded by remember(p.id){mutableStateOf(false)}
    CardArea{
        Label("患者综合复核（本机）",18,Ink,true)
        Label("已核验化验分组 "+review.labs.size+" · 未核验报告 "+review.unverifiedCount+" · 现用药 "+review.meds.size+" · 症状 "+review.symptoms.size+" · 待复查 "+review.followups.size,13,Ocean)
        Label("只显示记录事实与复核缺口，不自动诊断或修改处方。",13,Muted)
        review.gaps.forEach{Label("待补充："+it,13,Peach)}
        OutlinedButton({expanded=!expanded}){Text(if(expanded)"收起综合复核" else "展开综合复核")}
    }
    if(expanded){
        CardArea{
            Label("化验趋势及原报告范围",16,Ink,true)
            review.labs.take(40).forEach{t->
                val v=t.points.first()
                Label(v.row.key+" · "+v.row.value+" "+v.row.unit+" · "+v.status+" · "+v.record.date,14,Ink,true)
                Label("参考 "+v.row.reference.ifBlank{"未记录"}+" · "+comparisonPartition(v.record),12,Muted)
                Label(t.delta?.let{"同条件最近两次差值 "+String.format(java.util.Locale.US,"%.3f",it)+" "+v.row.unit}?: "比较条件或数值不足",12,Muted)
                OutlinedButton({open(v.record)}){Text("查看已核验报告")}
            }
        }
        review.meds.forEach{m->CardArea{
            Label(m.record.title,16,Ink,true)
            Label(medicationSummary(m.record),13)
            m.gaps.forEach{Label("待复核："+it,13,Peach)}
            m.dose.messages.forEach{Label(it,13,Muted)}
            m.dose.source?.let{Label("剂量对照来源："+it.name+" · "+it.section+" · "+it.url,12,Muted)}
            m.labels.take(5).forEach{r->
                Label("说明书："+r.title+" · 版本 "+r.documentInfo.version.ifBlank{"未记录"}+" · "+r.documentInfo.completeness,13)
                Label(p1LabelMatch(m.record,r),12,Muted)
                OutlinedButton({open(r)}){Text("核对原说明书")}
            }
            OutlinedButton({open(m.record)}){Text("查看用药记录")}
        }}
        CardArea{
            Label("药品规则覆盖缺口",16,Ink,true)
            p1RuleCoverage(d.forPerson(p.id),d.records).forEach{v->Label(v.ingredient+" · 交互规则 "+v.pairRuleCodes.size+" · 剂量资料 "+(if(v.doseCovered)"有参考" else "缺失")+" · 候选说明书 "+v.labelCount,13,Muted)}
        }
        CardArea{ImportedDdiReview(d.forPerson(p.id))}
        CardArea{
            Label("用药配对与规则覆盖",16,Ink,true)
            review.pairs.take(50).forEach{pair->
                Label(pair.first.title+" / "+pair.second.title+" · "+pair.status,13,Ink,true)
                pair.rules.forEach{rule->Label(rule.code+" · "+rule.mechanism+" · "+rule.source.name+" · "+rule.source.section+" · "+rule.source.url,12,Muted)}
            }
            Label("规则未覆盖不代表无相互作用。未自动开立、停用或调整任何药物。",13,Muted)
        }
        review.symptoms.take(12).forEach{symptom->
            val t=p1TemporalContext(d.forPerson(p.id),symptom)
            CardArea{
                Label("事件关联："+symptom.title+" · "+symptom.date,15,Ink,true)
                Label("时间邻近仅供复核，不代表药物不良反应或病因。",12,Muted)
                (t.sameDaySessions+t.nearbyLabs+t.nearbyMedChanges+t.pending).distinctBy{it.id}.forEach{r->
                    Label(r.date+" · "+r.kind+" · "+r.title,13)
                    OutlinedButton({open(r)}){Text("查看关联原始记录")}
                }
            }
        }
        CardArea{
            Label("症状、透析事件与复查时间线",16,Ink,true)
            (review.symptoms+review.dialysis+review.followups).distinctBy{it.id}.sortedByDescending{it.date}.take(40).forEach{r->
                Label(r.date+" · "+r.kind+" · "+r.title,14)
                if(r.notes.isNotBlank())Label(r.notes.take(300),13,Muted)
                OutlinedButton({open(r)}){Text("查看原始记录")}
            }
        }
    }
}
