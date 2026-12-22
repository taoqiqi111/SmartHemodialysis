package cn.hemo.desk

import kotlinx.serialization.Serializable

@Serializable data class DialysisSession(
    val modality:String="",val durationMinutes:String="",val preWeightKg:String="",val postWeightKg:String="",
    val dryWeightKg:String="",val actualUfMl:String="",val preBp:String="",val postBp:String="",
    val lowestBp:String="",val bloodFlowMlMin:String="",val dialyzer:String="",val anticoagulant:String="",
    val access:String="",val events:String=""
)
@Serializable data class AccessObservation(
    val accessType:String="",val site:String="",val status:String="",val examination:String="",
    val intervention:String="",val followUp:String=""
)
@Serializable data class SymptomObservation(
    val onset:String="",val phase:String="",val duration:String="",val intensity:String="",
    val associatedSigns:String="",val measures:String="",val outcome:String=""
)
@Serializable data class RecheckPlan(
    val reason:String="",val responsible:String="",val result:String="",val reviewedDate:String=""
)
@Serializable data class SpecialtyFields(
    val dialysis:DialysisSession=DialysisSession(),val access:AccessObservation=AccessObservation(),
    val symptom:SymptomObservation=SymptomObservation(),val recheck:RecheckPlan=RecheckPlan()
)
@Serializable internal data class SpecialtyPayload(
    val notes:String="",val richHtml:String="",val pdfFile:String="",val documentInfo:DocumentInfo=DocumentInfo(),
    val specialty:SpecialtyFields=SpecialtyFields()
)
internal val specialtyKinds=setOf("透析","血管通路","症状","复查","资料")
internal fun specialtyPayload(r:Record)=SpecialtyPayload(r.notes,r.richHtml,r.pdfFile,r.documentInfo,r.specialty)
internal fun specialtyHeader(r:Record)=if(r.kind in specialtyKinds)
    r.copy(notes="",richHtml="",pdfFile="",documentInfo=DocumentInfo(),specialty=SpecialtyFields()) else r
internal fun restoreSpecialty(r:Record,p:SpecialtyPayload)=r.copy(
    notes=p.notes,richHtml=p.richHtml,pdfFile=p.pdfFile,documentInfo=p.documentInfo,specialty=p.specialty)
internal fun validateSpecialty(r:Record){
    fun numeric(s:String,positive:Boolean=false){
        if(s.isBlank())return
        val value=s.trim().toDoubleOrNull()
        require(value!=null&&value.isFinite()&&(if(positive)value>0 else value>=0)){"请核对治疗参数的数字和单位"}
    }
    if(r.kind=="透析"){
        val s=r.specialty.dialysis
        numeric(s.durationMinutes,true);numeric(s.preWeightKg,true);numeric(s.postWeightKg,true)
        numeric(s.dryWeightKg,true);numeric(s.actualUfMl);numeric(s.bloodFlowMlMin,true)
        require(s.durationMinutes.isBlank()||s.durationMinutes.trim().toIntOrNull()!=null){"治疗时长请填写整数分钟"}
        for(bp in listOf(s.preBp,s.postBp,s.lowestBp))if(bp.isNotBlank()){
            val parts=bp.trim().split("/")
            require(parts.size==2&&parts.all{(it.trim().toIntOrNull()?:0)>0}){"血压按收缩压/舒张压填写（mmHg）"}
        }
    }
    if(r.kind=="症状"){
        val intensity=r.specialty.symptom.intensity
        require(intensity.isBlank()||(intensity.toIntOrNull()?:-1) in 0..10){"症状评分须为0至10整数"}
    }
    if(r.kind=="复查"){
        val date=r.specialty.recheck.reviewedDate
        require(date.isBlank()||runCatching{java.time.LocalDate.parse(date)}.isSuccess){"请核对复查实际日期"}
    }
}
fun specialtySummary(r:Record):List<Pair<String,String>>{
    val s=r.specialty
    val values=when(r.kind){
        "透析"->with(s.dialysis){listOf("治疗方式" to modality,"时长（分钟）" to durationMinutes,"透前体重（kg）" to preWeightKg,
            "透后体重（kg）" to postWeightKg,"干体重（kg）" to dryWeightKg,"实际超滤（mL）" to actualUfMl,
            "透前血压（mmHg）" to preBp,"透后血压（mmHg）" to postBp,"最低血压（mmHg）" to lowestBp,
            "血流量（mL/min）" to bloodFlowMlMin,"透析器" to dialyzer,"抗凝记录" to anticoagulant,"通路" to access,"治疗事件" to events)}
        "血管通路"->with(s.access){listOf("通路类型" to accessType,"部位" to site,"状态" to status,"检查记录" to examination,"处理记录" to intervention,"随访计划" to followUp)}
        "症状"->with(s.symptom){listOf("发作时间" to onset,"透析阶段" to phase,"持续时间" to duration,"自述评分（0–10）" to intensity,"伴随表现" to associatedSigns,"已采取措施" to measures,"结果" to outcome)}
        "复查"->with(s.recheck){listOf("复查原因" to reason,"责任人" to responsible,"实际日期" to reviewedDate,"结果记录" to result)}
        else->emptyList()
    }
    return values.filter{it.second.isNotBlank()}
}
