package cn.hemo.desk

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalTime

@Serializable data class TreatmentPrescription(
    val modality:String="",val minutes:String="",val bloodFlow:String="",val dialysateFlow:String="",
    val dialyzer:String="",val access:String="",val sodium:String="",val potassium:String="",val calcium:String="",
    val bicarbonate:String="",val temperature:String="",val targetWeight:String="",val plannedUfMl:String="",
    val replacementL:String="",val anticoagulant:String="",val anticoagulantDose:String="",val changeReason:String=""
)
@Serializable data class VitalPoint(val minute:String="",val sbp:String="",val dbp:String="",val pulse:String="",val symptoms:String="",val intervention:String="",val response:String="")
@Serializable data class TreatmentSession(
    val prescriptionId:String="",val prescription:TreatmentPrescription=TreatmentPrescription(),
    val startTime:String="",val actualMinutes:String="",val preKg:String="",val postKg:String="",val machineUfMl:String="",
    val actualBloodFlow:String="",val actualAnticoagulation:String="",val replacementL:String="",
    val preBun:String="",val postBun:String="",val bunUnit:String="mmol/L",
    val endedEarly:Boolean=false,val endReason:String="",val vitals:List<VitalPoint> = emptyList()
)
@Serializable data class AccessEvent(
    val accessId:String="",val type:String="",val side:String="",val site:String="",val event:String="",
    val thrill:String="",val bruit:String="",val skin:String="",val puncture:String="",val arterialPressure:String="",
    val venousPressure:String="",val ultrasound:String="",val intervention:String="",val outcome:String="",val nextReview:String="",
    val accessStatus:String="",val establishedDate:String="",val lastCannulationDate:String="",val flowMlMin:String="",
    val stenosisPercent:String="",val recirculationPercent:String="",val infectionAssessment:String="",
    val reviewer:String="",val reviewedAt:String=""
)
@Serializable data class FollowupLink(
    val baselineId:String="",val resultId:String="",val reviewedOn:String="",val outcome:String="",val rescheduleReason:String=""
)
@Serializable data class EducationEntry(
    val topic:String="",val adherence:String="",val barriers:String="",val agreedPlan:String="",val teachBack:String="",val nextReview:String=""
)
private fun number(s:String)=s.trim().toDoubleOrNull()?.takeIf{it.isFinite()}
private fun optionalNumber(s:String,label:String,positive:Boolean=false){
    require(s.isBlank()||number(s)?.let{if(positive)it>0 else it>=0}==true){label+"必须为有效"+if(positive)"正数" else "非负数"}
}
private fun optionalDate(s:String){require(s.isBlank()||runCatching{LocalDate.parse(s)}.isSuccess){"日期格式应为 yyyy-MM-dd"}}
fun validatePrescription(p:TreatmentPrescription){
    listOf("计划时长" to p.minutes,"血流量" to p.bloodFlow,"透析液流量" to p.dialysateFlow,"目标体重" to p.targetWeight).forEach{(k,v)->optionalNumber(v,k,true)}
    listOf("钠" to p.sodium,"钾" to p.potassium,"钙" to p.calcium,"碳酸氢盐" to p.bicarbonate,"温度" to p.temperature,"计划超滤" to p.plannedUfMl,"置换液" to p.replacementL).forEach{(k,v)->optionalNumber(v,k)}
}
fun validateSession(s:TreatmentSession){
    validatePrescription(s.prescription)
    require(s.startTime.isBlank()||runCatching{LocalTime.parse(s.startTime)}.isSuccess){"开始时间格式 HH:mm"}
    listOf("实际时长" to s.actualMinutes,"透析前体重" to s.preKg,"透析后体重" to s.postKg,"实际血流量" to s.actualBloodFlow).forEach{(k,v)->optionalNumber(v,k,true)}
    optionalNumber(s.machineUfMl,"机器超滤量");optionalNumber(s.replacementL,"实际置换液")
    optionalNumber(s.preBun,"透前尿素",true);optionalNumber(s.postBun,"透后尿素",true)
    require(s.bunUnit in listOf("mmol/L","mg/dL")){"尿素单位请选择 mmol/L 或 mg/dL"}
    if(s.preBun.isNotBlank()&&s.postBun.isNotBlank())require(number(s.postBun)!!<number(s.preBun)!!){"透后尿素应低于透前尿素，请核对采血时机和单位"}
    require(!s.endedEarly||s.endReason.isNotBlank()){"请填写提前结束原因"}
    require(s.vitals.size<=96){"最多96个监测时间点"}
    val duration=number(s.actualMinutes)
    val seen=mutableSetOf<Int>()
    s.vitals.forEach{v->
        val minute=v.minute.toIntOrNull()
        require(minute!=null&&minute>=0&&seen.add(minute)&&(duration==null||minute<=duration)){"生命体征分钟数重复、无效或超出实际治疗时长"}
        optionalNumber(v.sbp,"收缩压",true);optionalNumber(v.dbp,"舒张压",true);optionalNumber(v.pulse,"脉搏",true)
        val sbp=number(v.sbp);val dbp=number(v.dbp)
        require(sbp==null||dbp==null||sbp>=dbp){"收缩压低于舒张压，请核对录入"}
    }
}
data class SessionMath(val weightLossKg:Double?,val weightBasedUfr:Double?,val machineUfr:Double?)
data class AdequacyMath(val urrPercent:Double?,val spKtV:Double?)
fun sessionMath(s:TreatmentSession):SessionMath{
    val pre=number(s.preKg)?.takeIf{it>0};val post=number(s.postKg)?.takeIf{it>0}
    val hours=number(s.actualMinutes)?.takeIf{it>0}?.div(60)
    val loss=if(pre!=null&&post!=null)pre-post else null
    val weight=if(loss!=null&&loss>=0&&hours!=null&&post!=null)(loss*1000/hours/post).takeIf{it.isFinite()} else null
    val machine=if(post!=null&&hours!=null)number(s.machineUfMl)?.takeIf{it>=0}?.let{(it/hours/post).takeIf{n->n.isFinite()}} else null
    return SessionMath(loss,weight,machine)
}
fun dialysisAdequacy(s:TreatmentSession):AdequacyMath{
    val pre=number(s.preBun)?.takeIf{it>0};val post=number(s.postBun)?.takeIf{it>=0}
    if(pre==null||post==null||post>=pre)return AdequacyMath(null,null)
    val ratio=post/pre
    val urr=((pre-post)/pre*100.0).takeIf{it.isFinite()}
    val hours=number(s.actualMinutes)?.takeIf{it>0}?.div(60.0)
    val uf=number(s.machineUfMl)?.takeIf{it>=0}?.div(1000.0)
    val weight=number(s.postKg)?.takeIf{it>0}
    val ktv=if(hours!=null&&uf!=null&&weight!=null&&ratio>0&&ratio<1){
        val argument=ratio-0.008*hours
        if(argument>0&&argument<1){(-kotlin.math.ln(argument)+(4.0-3.5*ratio)*(uf/weight)).takeIf{it.isFinite()&&it>0}}else null
    }else null
    return AdequacyMath(urr,ktv)
}
fun eligibleFollowupLabs(records:List<Record>,owner:String)=records.filter{it.owner==owner&&it.kind=="化验"&&it.labMetadata.verified&&it.rows.isNotEmpty()}.sortedByDescending{it.date}
data class FollowupDelta(val name:String,val before:String,val after:String,val delta:String)
fun followupDeltas(before:Record?,after:Record?):List<FollowupDelta>{
    if(before==null||after==null||before.owner!=after.owner||before.kind!="化验"||after.kind!="化验"||
        !before.labMetadata.verified||!after.labMetadata.verified||before.date>=after.date)return emptyList()
    if(before.group.isBlank()||before.group=="未标明"||before.group!=after.group)return emptyList()
    val a=before.labMetadata;val b=after.labMetadata
    if(a.specimen.isBlank()||a.method.isBlank()||a.specimen!=b.specimen||a.method!=b.method)return emptyList()
    return before.rows.mapNotNull{x->
        val y=after.rows.singleOrNull{it.key==x.key&&it.unit==x.unit}?:return@mapNotNull null
        val v=number(x.value)?:return@mapNotNull null
        val w=number(y.value)?:return@mapNotNull null
        val diff=(w-v).takeIf{it.isFinite()}?:return@mapNotNull null
        FollowupDelta(x.key,x.value+" "+x.unit,y.value+" "+y.unit,java.math.BigDecimal.valueOf(diff).setScale(6,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()+" "+x.unit)
    }
}
data class FollowupMatch(val baseline:Record?,val result:Record?)
fun autoMatchFollowup(records:List<Record>,owner:String,title:String,plannedDate:String):FollowupMatch{
    val labs=eligibleFollowupLabs(records,owner)
    if(labs.isEmpty()||runCatching{LocalDate.parse(plannedDate)}.isFailure)return FollowupMatch(null,null)
    val q=title.lowercase()
    val relevant=labs.filter{lab->lab.rows.any{row->q.contains(row.key.lowercase())||q.contains(canonicalLab(row.key).lowercase())} || (lab.group.isNotBlank()&&q.contains(lab.group.lowercase()))}
        .filter{it.labMetadata.specimen.isNotBlank()&&it.labMetadata.method.isNotBlank()}
    if(relevant.isEmpty())return FollowupMatch(null,null)
    return FollowupMatch(relevant.filter{it.date<plannedDate}.maxByOrNull{it.date},relevant.filter{it.date>plannedDate}.minByOrNull{it.date})
}
fun validateCareRecord(r:Record,records:List<Record>){
    r.treatmentPrescription?.let{require(r.kind=="透析处方");validatePrescription(it)}
    r.treatmentSession?.let{s->
        require(r.kind=="透析");validateSession(s)
        if(s.prescriptionId.isNotBlank())require(records.any{it.id==s.prescriptionId&&it.owner==r.owner&&it.kind=="透析处方"&&it.treatmentPrescription!=null&&it.date<=r.date}){"处方归属或日期不符"}
    }
    r.accessEvent?.let{a->
        require(r.kind=="通路");require(a.accessId.isNotBlank()&&a.type.isNotBlank()&&a.event.isNotBlank()){"请填写通路编号、类型和事件"}
        listOf("计划复查日期" to a.nextReview,"建立日期" to a.establishedDate,"最近穿刺日期" to a.lastCannulationDate,"检查日期" to a.reviewedAt).forEach{(label,value)->optionalDate(value)}
        optionalNumber(a.flowMlMin,"通路血流量",true)
        listOf("狭窄率" to a.stenosisPercent,"再循环率" to a.recirculationPercent).forEach{(label,value)->
            if(value.isNotBlank())require(number(value)?.let{it in 0.0..100.0}==true){label+"应为 0–100 的百分数"}
        }
        require(a.accessStatus.isBlank()||a.accessStatus in listOf("使用中","成熟待评估","暂未使用","功能异常待评估","已失功","已拔除")){"通路状态选项无效"}
        val sameId=records.filter{it.id!=r.id&&it.owner==r.owner&&it.kind=="通路"&&it.accessEvent?.accessId==a.accessId}.mapNotNull{it.accessEvent}
        require(sameId.all{it.type.isBlank()||it.type==a.type}){"同一通路编号不能对应不同通路类型，请核对编号"}
        require(sameId.all{it.side.isBlank()||it.side==a.side}){"同一通路编号不能对应不同侧别，请核对编号"}
        require(a.reviewer.length<=80&&a.infectionAssessment.length<=1000){"检查人员或感染评估内容过长"}
    }
    r.education?.let{e->require(r.kind=="宣教");require(e.topic.isNotBlank()){"请填写宣教主题"};optionalDate(e.nextReview)}
    r.followup?.let{f->
        require(r.kind=="复查");optionalDate(f.reviewedOn)
        val labs=eligibleFollowupLabs(records,r.owner)
        val before=labs.firstOrNull{it.id==f.baselineId};val after=labs.firstOrNull{it.id==f.resultId}
        require(f.baselineId.isBlank()||before!=null){"基线化验无效或未核验"}
        require(f.resultId.isBlank()||after!=null){"复查化验无效或未核验"}
        require(before==null||after==null||before.date<after.date){"复查化验日期必须晚于基线"}
        if(r.done)require(f.reviewedOn.isNotBlank()&&f.outcome.isNotBlank()){"完成复查前请填写审核日期与结论"}
    }
}
data class CohortRow(val patient:Patient,val sessions:Int,val access:Int,val pending:Int,val overdue:Int,val unverifiedLabs:Int,val education:Int,val highRiskAlerts:Int=0,val cautionAlerts:Int=0)
fun cohortRows(d:Desk,start:String,end:String):List<CohortRow>{
    val a=LocalDate.parse(start);val b=LocalDate.parse(end);require(a<=b){"开始日期不能晚于结束日期"}
    return d.people.filterNot{it.archived}.map{p->
        val records=d.forPerson(p.id);val period=records.filter{it.date>=start&&it.date<=end}
        val pending=records.filter{it.kind=="复查"&&!it.done}
        val alerts=evaluateMedicationSafety(records)
        CohortRow(p,period.count{it.kind=="透析"&&it.treatmentSession!=null},period.count{it.kind=="通路"},
            pending.size,pending.count{it.date<today()},period.count{it.kind=="化验"&&!it.labMetadata.verified},period.count{it.kind=="宣教"},alerts.count{it.level==AlertLevel.CONTRA||it.level==AlertLevel.HIGH},alerts.count{it.level==AlertLevel.CAUTION})
    }
}
