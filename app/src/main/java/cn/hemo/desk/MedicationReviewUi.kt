package cn.hemo.desk

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

@Composable fun SourceReference(s:LabelSource){
    val ctx=LocalContext.current
    TextButton({runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(s.url)))}.onFailure{
        android.widget.Toast.makeText(ctx,"无法打开原文浏览器",android.widget.Toast.LENGTH_SHORT).show()
    }}){Text(s.name+" §"+s.section)}
    Label("美国参考资料 · 2026-12-22 检索 · 尚未完成本地制剂及临床规则审核",12,Muted)
}
@Composable fun PairReview(records:List<Record>,candidate:Record?=null){
    val pairs=remember(records,candidate){pairFindings(records,candidate)}
    val meds=remember(records,candidate){activeMedicationList(records,candidate)}
    val matched=pairs.count{it.rules.isNotEmpty()||it.duplicate}
    val unknown=meds.filter{!resolveIngredients(it).complete}
    var expand by remember{mutableStateOf(false)}
    Label("联合用药逐对审核",17,Ink,true)
    Label("当前 "+meds.size+" 条有效用药；"+pairs.size+" 个同患者组合，"+matched+" 个命中规则。未命中不代表无相互作用。",13,Muted)
    if(unknown.isNotEmpty())Label("成分待核对："+unknown.joinToString("、"){it.title},13,Peach)
    if(pairs.isEmpty())Label("没有可比较的药物组合；仍需核对完整用药清单、临时药、透析抗凝及补充剂。",13,Muted)
    pairs.filter{it.rules.isNotEmpty()||it.duplicate}.forEach{pair->
        HorizontalDivider()
        Label(pair.first.title+" + "+pair.second.title,15,Ink,true)
        if(pair.duplicate)Label("重复有效成分："+pair.sharedIngredients.joinToString("、")+"，核对实际用量。",13,Peach)
        pair.rules.forEach{rule->
            Label(rule.level.label+" · "+rule.code+"（美国参考）",13,Peach,true)
            Label(rule.mechanism,13)
            Label(rule.action,13,Muted)
            if(rule.dailyLimitMg!=null){
                val target=listOf(pair.first,pair.second).firstOrNull{resolveIngredients(it).ids.singleOrNull()==rule.limitedDrug&&resolveIngredients(it).complete}
                val dose=target?.medication?.let(::mgPerDay)
                Label(when{dose==null->"联用剂量未能核查";dose>rule.dailyLimitMg->"录入每日总量超过美国参考联用限制";else->"未超过该参考限制，不代表联用安全"},13,Peach)
            }
            SourceReference(rule.source)
        }
    }
    if(pairs.any{it.rules.isEmpty()&&!it.duplicate}){
        TextButton({expand=!expand}){Text(if(expand)"收起未覆盖组合" else "展开未覆盖/未识别组合")}
        if(expand)pairs.filter{it.rules.isEmpty()&&!it.duplicate}.forEach{p->Label(p.first.title+" + "+p.second.title+"： "+p.status,13,Muted)}
    }
}
@Composable fun CandidateReview(p:Patient?,records:List<Record>,library:List<Record>,onPick:((DrugIdentity,TreatmentGoal)->Unit)?=null){
    var goalName by remember{mutableStateOf(treatmentGoals.first().name)}
    Choices(treatmentGoals.map{it.name},goalName){goalName=it}
    val goal=treatmentGoals.first{it.name==goalName}
    Label("治疗目标： "+goal.name,16,Ink,true)
    Label(goal.checks,13,Muted)
    goal.labs.forEach{key->labReviewLines(records,key).forEach{Label(it,13,Muted)}}
    p?.clinical?.let{m->
        Label("过敏史："+m.allergies.ifBlank{"未知"}+" · 不耐受："+m.intolerance.ifBlank{"未知"},13,Muted)
    }
    goal.drugIds.forEach{id->
        val drug=reviewDrugs.first{it.id==id}
        HorizontalDivider()
        Label(drug.name,16,Ink,true)
        val profile=doseProfiles.firstOrNull{it.id==id}
        if(profile!=null){Label(profile.dialysisNote,13,Muted);SourceReference(profile.source)}
        else Label("剂量依据需核查具体说明书及透析指南，暂无结构化参考。",13,Muted)
        val active=activeMedicationList(records).filter{identifyMedication(it)?.id==id}
        if(active.isNotEmpty())Label("患者已有同成分记录，请先核查原方案。",13,Peach)
        if(active.isEmpty()&&p!=null){
            val candidate=Record(id="candidate-"+id,owner=p.id,kind="用药",title=drug.name)
            val alerts=interactionAlerts(records,candidate).filter{it.drug.startsWith(drug.name+" + ")}
            alerts.forEach{Label(it.title+"："+it.trigger,13,Peach)}
        }
        val docs=matchingLeaflets(library,drug)
        if(docs.isEmpty())Label("本地无已匹配说明书",12,Muted)
        docs.take(4).forEach{doc->
            Label("本地候选说明书："+doc.title+" · "+doc.documentInfo.version.ifBlank{"版本未知"}+" · "+doc.documentInfo.manufacturer.ifBlank{"厂家未知"},13,Ocean)
            var show by remember(doc.id){mutableStateOf(false)}
            TextButton({show=!show}){Text(if(show)"收起原文章节" else "查看原文章节")}
            if(show)extractCards(doc).filter{it.title in listOf("适应证","用法用量","禁忌","药物相互作用","注意事项","药代动力学")}.forEach{card->
                Label(card.title+" · 字符 "+(card.start+1)+"–"+card.end,12,Muted)
                SelectionContainer{Label(card.excerpt,13)}
            }
        }
        if(onPick!=null)OutlinedButton({onPick(drug,goal)}){Text("选作待审核药物")}
    }
    Label("候选清单是治疗类别检索，不是优先级排名或处方。缺资料、剂型或证据时不生成个体化剂量。",13,Muted)
}
@Composable fun MedicationPlanFields(p:Patient?,r:Record,records:List<Record>,library:List<Record>,mappings:List<DrugComposition> = emptyList(),change:(Record)->Unit){
    var candidates by remember{mutableStateOf(false)}
    TextButton({candidates=!candidates}){Text(if(candidates)"收起候选药物" else "按治疗目的比较候选药物")}
    if(candidates)CandidateReview(p,records,library){drug,goal->
        change(r.copy(title=drug.name,medication=MedicationPlan(ingredient=drug.id,indication=goal.name),notes=""))
        candidates=false
    }
    val plan=r.medication
    Label("结构化剂量审核（仅演示）",16,Ink,true)
    Label("当前版本 v"+plan.version+" · 历史版本 "+plan.history.size+" 条",12,Muted)
    CompositionPicker(r,mappings,change)
    if(plan.composition==null&&exactComposition(r.title)==null)Field("有效成分（单方通用名）",plan.ingredient){change(r.copy(medication=plan.copy(ingredient=it)))}
    Field("实际厂家、剂型与规格",plan.product){change(r.copy(medication=plan.copy(product=it,composition=if(it==plan.product)plan.composition else plan.composition?.copy(confirmed=false))))}
    Field("药品批准文号",plan.approvalNumber){change(r.copy(medication=plan.copy(approvalNumber=it)))}
    Field("包装条码（GTIN）",plan.barcode){change(r.copy(medication=plan.copy(barcode=it)))}
    Choices(treatmentGoals.map{it.name}+listOf("其他"),plan.indication){change(r.copy(medication=plan.copy(indication=it)))}
    Choices(listOf("起始","维持","调量"),plan.phase){change(r.copy(medication=plan.copy(phase=it)))}
    Field("每次剂量（医生已拟定的数值）",plan.dose){change(r.copy(medication=plan.copy(dose=it)))}
    Choices(listOf("mg","g","μg","IU","U","片","mg/kg"),plan.unit){change(r.copy(medication=plan.copy(unit=it)))}
    Choices(listOf("每日1次","每日2次","每日3次","每日4次","每周3次","透析日","自定义"),plan.frequency){change(r.copy(medication=plan.copy(frequency=it)))}
    Choices(listOf("口服","静脉","皮下","其他"),plan.route){change(r.copy(medication=plan.copy(route=it)))}
    Field("服药时间、餐前后或透析相对时间",plan.timing){change(r.copy(medication=plan.copy(timing=it)))}
    val dose=remember(p,r,records){reviewDose(p,r,records)}
    dose.dailyMg?.let{Label("数学换算：每日 "+it+" mg",14,Ocean,true)}
    dose.messages.forEach{Label(it,13,if(it.startsWith("高风险"))Peach else Muted)}
    dose.source?.let{SourceReference(it)}
    Field("审核备注（仅记录，非正式医嘱）",plan.reviewNote,true){change(r.copy(medication=plan.copy(reviewNote=it)))}
    Field("本次修改原因（用于版本历史）",plan.changeReason,true){change(r.copy(medication=plan.copy(changeReason=it)))}
    HorizontalDivider()
    PairReview(records,r)
    ImportedDdiReview(records,r)
}
@Composable fun MedicationReviewPage(p:Patient,records:List<Record>,library:List<Record>){
    CardArea{CandidateReview(p,records,library)}
    CardArea{PairReview(records)}
    CardArea{ImportedDdiReview(records)}
    activeMedicationList(records).forEach{r->CardArea{
        Label(r.title,16,Ink,true)
        val review=reviewDose(p,r,records)
        review.messages.forEach{Label(it,13,Muted)}
        review.source?.let{SourceReference(it)}
    }}
}

@Composable fun MedicationHistoryView(r:Record){
    val history=r.medication.history.sortedByDescending{it.version}
    CardArea{
        Label("用药版本历史 · 当前 v"+r.medication.version,15,Ink,true)
        if(history.isEmpty())Label("尚无历史版本；后续修改剂量、规格、频次或备注时会自动保留旧版本。",12,Muted)
        history.forEach{v->
            HorizontalDivider()
            Label("v"+v.version+" · "+v.savedAt.take(19).replace("T"," "),13,Ocean,true)
            Label(v.title+" · "+v.date+" · "+v.group,13,Ink)
            Label("旧方案："+listOf(v.plan.dose,v.plan.unit,v.plan.frequency,v.plan.route,v.plan.timing).filter{it.isNotBlank()}.joinToString(" · "),12,Muted)
            if(v.plan.approvalNumber.isNotBlank())Label("批准文号："+v.plan.approvalNumber,12,Muted)
            if(v.plan.barcode.isNotBlank())Label("条码："+v.plan.barcode,12,Muted)
            Label("变更原因："+v.reason,12,Muted)
        }
    }
}
