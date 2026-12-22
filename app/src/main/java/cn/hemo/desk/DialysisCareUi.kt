package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import java.util.Locale

@Composable fun PrescriptionFields(p:TreatmentPrescription,change:(TreatmentPrescription)->Unit){
    Choices(listOf("HD","HDF","HD+HP","HP","其他"),p.modality){change(p.copy(modality=it))}
    Field("计划时长（min）",p.minutes){change(p.copy(minutes=it))}
    Field("计划血流量（mL/min）",p.bloodFlow){change(p.copy(bloodFlow=it))}
    Field("透析液流量（mL/min）",p.dialysateFlow){change(p.copy(dialysateFlow=it))}
    Field("透析器 / 灌流器",p.dialyzer){change(p.copy(dialyzer=it))}
    Field("通路及穿刺方案",p.access){change(p.copy(access=it))}
    Field("透析液钠（mmol/L）",p.sodium){change(p.copy(sodium=it))}
    Field("透析液钾（mmol/L）",p.potassium){change(p.copy(potassium=it))}
    Field("透析液钙（mmol/L）",p.calcium){change(p.copy(calcium=it))}
    Field("碳酸氢盐（mmol/L）",p.bicarbonate){change(p.copy(bicarbonate=it))}
    Field("透析液温度（℃）",p.temperature){change(p.copy(temperature=it))}
    Field("目标体重（kg）",p.targetWeight){change(p.copy(targetWeight=it))}
    Field("计划超滤量（mL）",p.plannedUfMl){change(p.copy(plannedUfMl=it))}
    Field("计划置换液（L）",p.replacementL){change(p.copy(replacementL=it))}
    Field("抗凝剂及方案",p.anticoagulant){change(p.copy(anticoagulant=it))}
    Field("抗凝剂量（保留原单位）",p.anticoagulantDose){change(p.copy(anticoagulantDose=it))}
    Field("处方版本 / 变更理由",p.changeReason,true){change(p.copy(changeReason=it))}
}
private fun displayNum(x:Double?)=x?.let{String.format(Locale.US,"%.2f",it)}?:"资料不足"
@Composable fun SessionMathView(s:TreatmentSession){
    val m=sessionMath(s)
    Label("体重减少量："+displayNum(m.weightLossKg)+" kg",14,Ocean)
    Label("体重法平均UFR："+displayNum(m.weightBasedUfr)+" mL/kg/h",14,Ocean)
    Label("机器记录UF换算："+displayNum(m.machineUfr)+" mL/kg/h",14,Ocean)
    Label("两种算法分列，以实际时长和透析后体重计算；机器记录与体重变化可能因摄入、补液和其他因素不同。不是安全阈值或超滤处方。",12,Muted)
    val adequacy=dialysisAdequacy(s)
    Label("URR： "+(adequacy.urrPercent?.let{String.format(Locale.US,"%.1f%%",it)}?:"资料不足"),14,Ocean)
    Label("单室 Kt/V（Daugirdas II）： "+(adequacy.spKtV?.let{String.format(Locale.US,"%.2f",it)}?:"资料不足"),14,Ocean)
    Label("需使用同单位、规范采集的透前/透后尿素；Kt/V 还要求实际治疗时长、机器 UF 和透后体重。仅作计算核对，不代表透析充分性结论。",12,Muted)
}
@Composable fun SessionFields(r:Record,records:List<Record>,change:(TreatmentSession)->Unit){
    val s=r.treatmentSession?:TreatmentSession()
    Label("处方快照",17,Ink,true)
    val prescriptions=records.filter{it.owner==r.owner&&it.kind=="透析处方"&&it.date<=r.date&&it.treatmentPrescription!=null}
    var pick by remember{mutableStateOf(false)}
    TextButton({pick=!pick}){Text(if(pick)"收起可用处方" else "选择已记录处方")}
    if(pick)prescriptions.take(30).forEach{p->OutlinedButton({
        change(s.copy(prescriptionId=p.id,prescription=p.treatmentPrescription!!));pick=false
    }){Text(p.date+" · "+p.title)}}
    if(s.prescriptionId.isNotBlank())Label("已关联处方，保留下方计划参数快照。修改计划时将解除关联。",13,Muted)
    var show by remember{mutableStateOf(false)}
    TextButton({show=!show}){Text(if(show)"收起计划参数" else "查看 / 手工录入计划参数")}
    if(show)PrescriptionFields(s.prescription){change(s.copy(prescriptionId="",prescription=it))}
    Field("开始时刻（HH:mm）",s.startTime){change(s.copy(startTime=it))}
    Field("实际治疗时长（min）",s.actualMinutes){change(s.copy(actualMinutes=it))}
    Field("透析前体重（kg）",s.preKg){change(s.copy(preKg=it))}
    Field("透析后体重（kg）",s.postKg){change(s.copy(postKg=it))}
    Field("机器记录实际超滤量（mL）",s.machineUfMl){change(s.copy(machineUfMl=it))}
    Field("实际血流量（mL/min）",s.actualBloodFlow){change(s.copy(actualBloodFlow=it))}
    Field("实际抗凝剂及剂量（保留单位）",s.actualAnticoagulation){change(s.copy(actualAnticoagulation=it))}
    Field("实际置换液（L）",s.replacementL){change(s.copy(replacementL=it))}
    Label("透析充分性采血（两次采样使用相同单位和规范流程）",15,Ink,true)
    Field("透前尿素 / BUN",s.preBun){change(s.copy(preBun=it))}
    Field("透后尿素 / BUN",s.postBun){change(s.copy(postBun=it))}
    Choices(listOf("mmol/L","mg/dL"),s.bunUnit){change(s.copy(bunUnit=it))}
    Row{Checkbox(s.endedEarly,{change(s.copy(endedEarly=it))});Label("提前结束治疗")}
    if(s.endedEarly)Field("提前结束原因",s.endReason,true){change(s.copy(endReason=it))}
    SessionMathView(s)
    Label("分时生命体征及并发症",17,Ink,true)
    s.vitals.forEachIndexed{i,v->
        fun update(n:VitalPoint)=change(s.copy(vitals=s.vitals.mapIndexed{j,x->if(i==j)n else x}))
        HorizontalDivider()
        Field("距开始分钟数（0为开始时）",v.minute){update(v.copy(minute=it))}
        Field("收缩压（mmHg）",v.sbp){update(v.copy(sbp=it))}
        Field("舒张压（mmHg）",v.dbp){update(v.copy(dbp=it))}
        Field("心率（次/min）",v.pulse){update(v.copy(pulse=it))}
        Field("症状 / 并发症",v.symptoms,true){update(v.copy(symptoms=it))}
        Field("实际处置",v.intervention,true){update(v.copy(intervention=it))}
        Field("处置后反应",v.response,true){update(v.copy(response=it))}
        TextButton({change(s.copy(vitals=s.vitals.filterIndexed{j,_->i!=j}))}){Text("移除此时间点")}
    }
    OutlinedButton({change(s.copy(vitals=s.vitals+VitalPoint()))},enabled=s.vitals.size<96){Text("增加监测时间点")}
}
@Composable fun AccessFields(a:AccessEvent,change:(AccessEvent)->Unit){
    Field("通路编号（同一通路保持一致）",a.accessId){change(a.copy(accessId=it))}
    Choices(listOf("AVF","AVG","CVC","其他"),a.type){change(a.copy(type=it))}
    Choices(listOf("左侧","右侧","其他"),a.side){change(a.copy(side=it))}
    Field("部位",a.site){change(a.copy(site=it))}
    Choices(listOf("未记录","使用中","成熟待评估","暂未使用","功能异常待评估","已失功","已拔除"),a.accessStatus.ifBlank{"未记录"}){change(a.copy(accessStatus=if(it=="未记录")"" else it))}
    Field("建立日期（yyyy-MM-dd）",a.establishedDate){change(a.copy(establishedDate=it))}
    Choices(listOf("建立","日常检查","穿刺","超声","狭窄/血栓记录","PTA","手术","感染评估","拔除/废弃","其他"),a.event){change(a.copy(event=it))}
    Field("震颤检查",a.thrill){change(a.copy(thrill=it))}
    Field("杂音检查",a.bruit){change(a.copy(bruit=it))}
    Field("皮肤及感染表现",a.skin,true){change(a.copy(skin=it))}
    Field("穿刺情况",a.puncture,true){change(a.copy(puncture=it))}
    Field("最近穿刺日期（yyyy-MM-dd）",a.lastCannulationDate){change(a.copy(lastCannulationDate=it))}
    Field("通路血流量（mL/min，按原报告）",a.flowMlMin){change(a.copy(flowMlMin=it))}
    Field("狭窄率（%，按影像报告）",a.stenosisPercent){change(a.copy(stenosisPercent=it))}
    Field("再循环率（%，按检查报告）",a.recirculationPercent){change(a.copy(recirculationPercent=it))}
    Field("动脉压（注明血流量和单位）",a.arterialPressure){change(a.copy(arterialPressure=it))}
    Field("静脉压（注明血流量和单位）",a.venousPressure){change(a.copy(venousPressure=it))}
    Field("感染/出口处评估",a.infectionAssessment,true){change(a.copy(infectionAssessment=it))}
    Field("超声结果及原始测量",a.ultrasound,true){change(a.copy(ultrasound=it))}
    Field("检查人员",a.reviewer){change(a.copy(reviewer=it))}
    Field("检查日期（yyyy-MM-dd）",a.reviewedAt){change(a.copy(reviewedAt=it))}
    Field("实际干预 / 手术",a.intervention,true){change(a.copy(intervention=it))}
    Field("结果及后续计划",a.outcome,true){change(a.copy(outcome=it))}
    Field("计划复查日期（yyyy-MM-dd，可空）",a.nextReview){change(a.copy(nextReview=it))}
}
@Composable fun FollowupFields(r:Record,records:List<Record>,change:(Record)->Unit){
    val f=r.followup?:FollowupLink()
    val labs=eligibleFollowupLabs(records,r.owner)
    val auto=remember(records,r.owner,r.title,r.date){autoMatchFollowup(records,r.owner,r.title,r.date)}
    OutlinedButton(onClick={change(r.copy(followup=f.copy(baselineId=auto.baseline?.id.orEmpty(),resultId=auto.result?.id.orEmpty()),done=false))},enabled=auto.baseline!=null||auto.result!=null){Text("自动匹配同类已核验化验（需人工确认）")}
    if(auto.baseline==null&&auto.result==null)Label("暂未找到标题项目、日期及标本/方法均可匹配的化验；可手动选择。",12,Muted)
    var pick by remember{mutableStateOf("")}
    Label("关联已经核对的原始化验",17,Ink,true)
    listOf("基线化验" to f.baselineId,"复查化验" to f.resultId).forEach{(label,id)->
        val selected=labs.firstOrNull{it.id==id}
        Label(label+"："+(selected?.let{it.date+" · "+it.title+" · "+it.group}?:if(id.isBlank())"未选择" else "记录需重新核验"),13,Muted)
        Row{
            TextButton({pick=if(pick==label)"" else label}){Text("选择"+label)}
            TextButton({change(r.copy(followup=if(label=="基线化验")f.copy(baselineId="")else f.copy(resultId=""),done=false))}){Text("清除")}
        }
        if(pick==label)labs.take(50).forEach{lab->
            OutlinedButton({change(r.copy(followup=if(label=="基线化验")f.copy(baselineId=lab.id)else f.copy(resultId=lab.id),done=false));pick=""}){
                Text(lab.date+" · "+lab.title+" · "+lab.group)
            }
        }
    }
    val before=labs.firstOrNull{it.id==f.baselineId};val after=labs.firstOrNull{it.id==f.resultId}
    if(before!=null&&after!=null){
        val changes=followupDeltas(before,after)
        if(changes.isEmpty())Label("没有可直接比较的数值。须同名同单位、先后日期明确、采样阶段及标本/方法明确一致。",13,Peach)
        changes.forEach{Label(it.name+"："+it.before+" → "+it.after+"；差值 "+it.delta,13,Ocean)}
    }
    Field("实际审核日期（yyyy-MM-dd）",f.reviewedOn){change(r.copy(followup=f.copy(reviewedOn=it),done=false))}
    Field("审核结论 / 未完成项目（人工填写）",f.outcome,true){change(r.copy(followup=f.copy(outcome=it),done=false))}
    Field("改期理由",f.rescheduleReason,true){change(r.copy(followup=f.copy(rescheduleReason=it),done=false))}
    Row{Checkbox(r.done,{change(r.copy(followup=f,done=it))});Label("人工确认复查已完成")}
    Label("不自动判定疗效或更改用药；可记录无化验的人工复查结论。",12,Muted)
}
@Composable fun EducationFields(e:EducationEntry,change:(EducationEntry)->Unit){
    Choices(listOf("用药","饮食","容量与体重","血管通路","透析出勤","其他"),e.topic){change(e.copy(topic=it))}
    Choices(listOf("未评估","自述按计划","部分执行","执行困难"),e.adherence){change(e.copy(adherence=it))}
    Field("患者自述及困难",e.barriers,true){change(e.copy(barriers=it))}
    Field("医患共同确认的宣教与执行计划",e.agreedPlan,true){change(e.copy(agreedPlan=it))}
    Field("复述理解与执行反馈",e.teachBack,true){change(e.copy(teachBack=it))}
    Field("计划回访日期（yyyy-MM-dd）",e.nextReview){change(e.copy(nextReview=it))}
}
@Composable fun CareRecordSummary(r:Record,records:List<Record>){
    r.treatmentPrescription?.let{p->
        Label("处方快照："+p.modality+" · "+p.minutes+" min · Qb "+p.bloodFlow+" · Qd "+p.dialysateFlow,14,Ink,true)
        Label("目标体重 "+p.targetWeight+" kg · UF "+p.plannedUfMl+" mL · "+p.dialyzer,13,Muted)
        Label("Na "+p.sodium+" · K "+p.potassium+" · Ca "+p.calcium+" · HCO3 "+p.bicarbonate+" mmol/L · "+p.temperature+" ℃",13)
        Label("通路 "+p.access+" · "+p.anticoagulant+" "+p.anticoagulantDose+" · "+p.changeReason,13)
    }
    r.treatmentSession?.let{s->
        Label("实际治疗："+s.startTime+" · "+s.actualMinutes+" min · "+s.preKg+" → "+s.postKg+" kg",14,Ink,true)
        Label("计划 "+s.prescription.modality+" "+s.prescription.minutes+" min · Qb "+s.prescription.bloodFlow+" · 计划UF "+s.prescription.plannedUfMl+" mL；实际UF "+s.machineUfMl+" mL",13,Muted)
        Label("实际血流 "+s.actualBloodFlow+" · 抗凝 "+s.actualAnticoagulation+" · 置换液 "+s.replacementL+" L",13)
        if(s.endedEarly)Label("提前结束："+s.endReason,13,Peach)
        SessionMathView(s)
        s.vitals.sortedBy{it.minute.toIntOrNull()?:Int.MAX_VALUE}.forEach{v->
            HorizontalDivider();Label(v.minute+" min · BP "+v.sbp+"/"+v.dbp+" · HR "+v.pulse,14,Ocean)
            if(v.symptoms.isNotBlank()||v.intervention.isNotBlank()||v.response.isNotBlank())Label(v.symptoms+" · "+v.intervention+" · "+v.response,13)
        }
    }
    r.accessEvent?.let{a->
        Label(a.accessId+" · "+a.type+" · "+a.side+a.site+" · "+a.event,14,Ink,true)
        Label("震颤 "+a.thrill+"；杂音 "+a.bruit+"；皮肤 "+a.skin+"；穿刺 "+a.puncture,13)
        Label("动脉压 "+a.arterialPressure+"；静脉压 "+a.venousPressure+"；超声 "+a.ultrasound,13)
        Label("干预 "+a.intervention+"；结果 "+a.outcome+"；下次复查 "+a.nextReview,13,Muted)
    }
    r.followup?.let{f->
        val labs=eligibleFollowupLabs(records,r.owner)
        val a=labs.firstOrNull{it.id==f.baselineId};val b=labs.firstOrNull{it.id==f.resultId}
        Label("基线："+(a?.date?:"未关联或需核验")+" · 复查："+(b?.date?:"未关联或需核验"),13,Muted)
        followupDeltas(a,b).forEach{Label(it.name+"："+it.before+" → "+it.after+"；差值 "+it.delta,13,Ocean)}
        Label("审核 "+f.reviewedOn+" · "+f.outcome+" · 改期 "+f.rescheduleReason,13)
    }
    r.education?.let{e->Label(e.topic+" · "+e.adherence,14,Ink,true);Label("困难："+e.barriers+"\n计划："+e.agreedPlan+"\n反馈："+e.teachBack+"\n回访："+e.nextReview,13)}
}
@Composable fun CareCohort(d:Desk,select:(Patient)->Unit){
    var start by remember{mutableStateOf(java.time.LocalDate.now().minusDays(29).toString())}
    var end by remember{mutableStateOf(today())}
    var filter by remember{mutableStateOf("全部")}
    Banner("本地记录质量与随访工作台 · 不使用AI。仅统计录入情况，不作为诊疗质量评级或风险诊断。")
    DateField("统计开始",start){start=it}
    DateField("统计结束",end){end=it}
    val rows=remember(d,start,end){runCatching{cohortRows(d,start,end)}}
    val all=rows.getOrNull()
    if(all==null){Label(rows.exceptionOrNull()?.message?:"日期无效",13,Peach);return}
    CardArea{
        Label("活动患者 "+all.size+" 人",17,Ink,true)
        Label("时段内结构化治疗记录 "+all.sumOf{it.sessions}+" 条 · 通路 "+all.sumOf{it.access}+" 条 · 宣教 "+all.sumOf{it.education}+" 条",14)
        Label("全时段待复查 "+all.sumOf{it.pending}+" 条 · 逾期 "+all.sumOf{it.overdue}+" 条 · 选定时段未核验化验 "+all.sumOf{it.unverifiedLabs}+" 条",14)
        Label("已知规则高风险提示 "+all.sumOf{it.highRiskAlerts}+" 条 · 谨慎提示 "+all.sumOf{it.cautionAlerts}+" 条",14,Peach)
        Label("无录入不等于未治疗；规则未命中不代表无风险。分母为未归档患者，未包含外院数据。",12,Muted)
    }
    Choices(listOf("全部","复查逾期","无治疗记录","化验待核验","无宣教记录"),filter){filter=it}
    val found=all.filter{when(filter){"复查逾期"->it.overdue>0;"无治疗记录"->it.sessions==0;"化验待核验"->it.unverifiedLabs>0;"无宣教记录"->it.education==0;else->true}}
    Label("符合筛选 "+found.size+" / "+all.size,13,Muted)
    found.forEach{r->CardArea{
        Label(r.patient.name+" · "+r.patient.code,16,Ink,true)
        Label("治疗 "+r.sessions+" · 通路 "+r.access+" · 宣教 "+r.education+" · 待复查 "+r.pending+" · 逾期 "+r.overdue+" · 未核验化验 "+r.unverifiedLabs,13,Muted)
        OutlinedButton({select(r.patient)}){Text("查看档案")}
    }}
}

@Composable fun DialysisTrendCard(records:List<Record>){
    val rows=records.filter{it.kind=="透析"&&it.treatmentSession!=null}.sortedBy{it.date}.takeLast(24)
    if(rows.isEmpty())return
    fun parseBp(s:String)=s.trim().toDoubleOrNull()?.takeIf{it.isFinite()}
    fun pressure(s:TreatmentSession?,first:Boolean):Double?{
        val v=if(first)s?.vitals?.minByOrNull{it.minute.toIntOrNull()?:Int.MAX_VALUE} else s?.vitals?.maxByOrNull{it.minute.toIntOrNull()?:Int.MIN_VALUE}
        return v?.sbp?.let(::parseBp)
    }
    val series=listOf(
        "透前收缩压（mmHg）" to rows.mapNotNull{r->pressure(r.treatmentSession,true)?.let{r.date to it}},
        "透后收缩压（mmHg）" to rows.mapNotNull{r->pressure(r.treatmentSession,false)?.let{r.date to it}},
        "透后体重（kg）" to rows.mapNotNull{r->r.treatmentSession?.postKg?.toDoubleOrNull()?.takeIf{it.isFinite()}?.let{r.date to it}},
        "实际超滤量（mL）" to rows.mapNotNull{r->r.treatmentSession?.machineUfMl?.toDoubleOrNull()?.takeIf{it.isFinite()}?.let{r.date to it}}
    )
    CardArea{
        Label("透析长期趋势（最近24次）",16,Ink,true)
        Label("只绘制实际录入的数值；缺失点不补值，不推算或评价安全性。",12,Muted)
        series.forEach{(name,points)->
            if(points.size>=2){
                val values=points.map{it.second};val low=values.minOrNull()!!;val high=values.maxOrNull()!!
                Label(name+" · "+String.format(Locale.US,"%.1f",values.last())+"（范围 "+String.format(Locale.US,"%.1f",low)+"–"+String.format(Locale.US,"%.1f",high)+"）",13,Ink,true)
                Canvas(Modifier.fillMaxWidth().height(66.dp).padding(horizontal=4.dp,vertical=4.dp)){
                    val span=(high-low).takeIf{it>0}?:1.0
                    val coords=values.mapIndexed{i,v->Offset(if(values.size==1)0f else size.width*i/(values.size-1),size.height*(1-(v-low)/span).toFloat())}
                    for(i in 1 until coords.size)drawLine(Color(0xFF258A87),coords[i-1],coords[i],2.5.dp.toPx(),cap=androidx.compose.ui.graphics.StrokeCap.Round)
                    coords.forEach{drawCircle(Color(0xFF258A87),3.5.dp.toPx(),it)}
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Label(points.first().first,10,Muted);Label(points.last().first,10,Muted)}
            }else Label(name+"：至少需要两个不同治疗日的数值。",12,Muted)
        }
    }
}
