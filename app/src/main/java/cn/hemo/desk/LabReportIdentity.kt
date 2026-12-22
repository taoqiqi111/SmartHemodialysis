package cn.hemo.desk

import java.text.Normalizer
import kotlinx.serialization.Serializable

@Serializable data class HospitalPatientId(val hospital:String,val patientId:String)
fun hospitalKey(s:String):String=Normalizer.normalize(s,Normalizer.Form.NFKC).replace(Regex("\\s+"),"").trim()
fun hospitalIdKey(s:String):String=Normalizer.normalize(s,Normalizer.Form.NFKC).trim()
fun hospitalIdentityKey(h:HospitalPatientId)=hospitalKey(h.hospital) to hospitalIdKey(h.patientId)
fun validHospitalIdentity(h:HospitalPatientId):Boolean=
    hospitalKey(h.hospital).length in 2..120&&hospitalIdKey(h.patientId).matches(Regex("[A-Za-z0-9][A-Za-z0-9._/-]{0,79}"))
fun reportHospitalIdentity(m:LabMetadata):HospitalPatientId?=
    HospitalPatientId(m.institution,m.reportedId).takeIf(::validHospitalIdentity)
fun hospitalIdentityMatches(m:LabMetadata,people:List<Patient>):List<Patient>{
    val id=reportHospitalIdentity(m)?:return emptyList()
    return people.filter{p->p.hospitalIds.any{hospitalIdentityKey(it)==hospitalIdentityKey(id)}}
}
fun demographicsConflict(m:LabMetadata,p:Patient):Boolean=
    (m.reportedName.isNotBlank()&&hospitalKey(m.reportedName)!=hospitalKey(p.name))||
        (m.reportedSex.isNotBlank()&&p.sex.isNotBlank()&&m.reportedSex!=p.sex)
fun ageDifference(m:LabMetadata,p:Patient):Boolean=
    m.reportedAge.isNotBlank()&&p.age.isNotBlank()&&m.reportedAge!=p.age
fun autoLabPatient(m:LabMetadata,people:List<Patient>):Patient?=
    hospitalIdentityMatches(m,people).singleOrNull()?.takeUnless{it.archived||demographicsConflict(m,it)}
fun labPatientCandidates(m:LabMetadata,people:List<Patient>):List<Patient>{
    val linked=hospitalIdentityMatches(m,people)
    if(linked.isNotEmpty())return linked
    return people.filter{!it.archived&&m.reportedName.isNotBlank()&&hospitalKey(it.name)==hospitalKey(m.reportedName)}
}
fun addHospitalIdentity(p:Patient,m:LabMetadata,people:List<Patient>):Patient{
    val id=reportHospitalIdentity(m)?:error("请填写有效医院名称及患者ID")
    require(m.reportedName.isNotBlank()&&!demographicsConflict(m,p)){"报告姓名或性别与档案不一致"}
    require(hospitalIdentityMatches(m,people).none{it.id!=p.id}){"此医院患者ID已绑定其他档案"}
    return p.copy(hospitalIds=(p.hospitalIds+id).distinctBy(::hospitalIdentityKey))
}
private val reportFields=listOf("患者姓名","病人姓名","姓名","患者编号","患者ID","病人ID","病历号","门诊号","住院号","ID号","ID","性别","年龄","样本编号","标本编号","样本类型","标本类型","条码号","病床号","床号","病区","临床诊断","送检医生","送检机构","检验机构","报告机构","采样时间","采集时间","采血时间","采样日期","采集日期","收样时间","报告时间","检测方法","检验方法")
private fun spacedLabel(s:String)=s.map{Regex.escape(it.toString())}.joinToString("\\s*")
private val fieldPattern=Regex("("+reportFields.sortedByDescending{it.length}.joinToString("|"){spacedLabel(it)}+")\\s*[:：]",RegexOption.IGNORE_CASE)
/** Extract only explicit labelled fields. Sample/barcode identifiers never become patient identifiers. */
fun reportFieldsFromText(raw:String):Map<String,String>{
    val out=linkedMapOf<String,String>()
    val conflicts=mutableSetOf<String>()
    for(line in raw.lineSequence()){
        val hits=fieldPattern.findAll(line).toList()
        hits.forEachIndexed{i,h->
            val label=h.groupValues[1].replace(Regex("\\s+"),"").uppercase()
            val v=line.substring(h.range.last+1,hits.getOrNull(i+1)?.range?.first?:line.length).trim().take(120)
            if(v.isNotBlank()){
                val previous=out[label]
                if(previous!=null&&previous!=v)conflicts+=label
                else out[label]=v
            }
        }
    }
    conflicts.forEach{out.remove(it)}
    return out
}
fun extractReportIdentity(raw:String,base:LabMetadata):LabMetadata{
    val fields=reportFieldsFromText(raw)
    fun one(vararg labels:String):String=labels.mapNotNull{fields[it.uppercase()]}.distinct().singleOrNull().orEmpty()
    val name=one("患者姓名","病人姓名","姓名").replace(Regex("\\s+"),"").takeIf{it.matches(Regex("[\\p{IsHan}·]{2,20}"))||it.matches(Regex("[A-Za-z][A-Za-z .'-]{1,79}"))}.orEmpty()
    val id=one("患者编号","患者ID","病人ID","病历号","门诊号","住院号","ID号","ID").let(::hospitalIdKey).takeIf{it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._/-]{0,79}"))}.orEmpty()
    val sex=one("性别").takeIf{it in setOf("男","女")}.orEmpty()
    val age=Regex("""^(\d{1,3})\s*岁?$""").matchEntire(one("年龄"))?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it in 0..150}?.toString().orEmpty()
    val titleHospital=raw.lineSequence().take(15).map{it.replace(Regex("\\s+"),"")}
        .mapNotNull{Regex("""^([\p{IsHan}A-Za-z0-9（）()·]{2,80}(?:医院|医学中心|检验中心))(?:医学检验科|检验科|实验室)?(?:检验|检测|化验)?报告(?:单|书)?$""").matchEntire(it)?.groupValues?.get(1)}
        .distinct().toList().singleOrNull().orEmpty()
    // The sending institution need not be the institution issuing the patient ID.
    val institution=titleHospital.ifBlank{one("检验机构","报告机构")}
    return base.copy(reportedName=name,reportedId=id,reportedSex=sex,reportedAge=age,institution=institution,
        sendingInstitution=one("送检机构"),verified=false)
}

val labReportTypes=listOf("未确定","血常规","生化","肾功能","肝功能","电解质","凝血功能","尿常规","血气分析","甲状腺功能","铁代谢","糖代谢","血脂","免疫/感染","透析充分性","混合检验")
data class LabTypeGuess(val type:String,val reason:String)
private val typeTerms=linkedMapOf(
    "血常规" to listOf("红细胞","血红蛋白","白细胞","血小板","中性粒细胞","红细胞压积","RBC","HGB","Hb","WBC","PLT","MCV","MCH","MCHC"),
    "肾功能" to listOf("肌酐","尿素","尿素氮","胱抑素C","Scr","CREA","BUN","eGFR"),
    "肝功能" to listOf("丙氨酸氨基转移酶","天门冬氨酸氨基转移酶","总胆红素","直接胆红素","ALT","AST","TBIL","DBIL","GGT"),
    "电解质" to listOf("钾","钠","氯","钙","磷","血钾","血钠","血氯","血磷","K","Na","Cl","Ca","P"),
    "凝血功能" to listOf("凝血酶原时间","活化部分凝血活酶时间","纤维蛋白原","D-二聚体","PT","APTT","INR","FIB"),
    "尿常规" to listOf("尿蛋白","尿糖","尿比重","尿潜血","尿胆原","尿酮体"),
    "血气分析" to listOf("pH","PaO2","PaCO2","HCO3","碱剩余","血氧饱和度"),
    "甲状腺功能" to listOf("TSH","FT3","FT4","促甲状腺激素","游离三碘甲状腺原氨酸","游离甲状腺素"),
    "铁代谢" to listOf("铁蛋白","转铁蛋白","转铁蛋白饱和度","血清铁","总铁结合力","Ferritin","TSAT"),
    "糖代谢" to listOf("血糖","糖化血红蛋白","糖化白蛋白","GLU","HbA1c"),
    "血脂" to listOf("总胆固醇","甘油三酯","高密度脂蛋白胆固醇","低密度脂蛋白胆固醇","TC","TG","HDL-C","LDL-C"),
    "免疫/感染" to listOf("乙肝表面抗原","丙肝抗体","HIV抗体","HBsAg","HCV-Ab","CRP","C反应蛋白"),
    "透析充分性" to listOf("Kt/V","spKt/V","URR","尿素下降率"))
fun guessLabType(raw:String,rows:List<ResultRow>):LabTypeGuess{
    val header=raw.lineSequence().take(12).joinToString(" ").replace(Regex("\\s+"),"")
    val keys=rows.map{hospitalKey(it.key)}.distinct()
    val scores=typeTerms.mapValues{(_,terms)->keys.count{k->terms.any{t->k.equals(t,true)||(t.length>=3&&t.any{ch->ch in '\u4e00'..'\u9fff'}&&k.startsWith(t))}}}
    val explicit=labReportTypes.filter{it !in setOf("未确定","混合检验")&&Regex(Regex.escape(it)+"(?:检验|检测|检查|报告|分析|全套|组合)").containsMatchIn(header)}
    val strong=scores.filterValues{it>=2}
    if(explicit.size==1&&strong.keys.all{it==explicit.single()})return LabTypeGuess(explicit.single(),"报告标题")
    if(strong.keys.count{it in setOf("肝功能","肾功能","电解质","血脂","糖代谢")}>=2&&strong.keys.all{it in setOf("肝功能","肾功能","电解质","血脂","糖代谢")})return LabTypeGuess("生化","多类生化指标组合")
    if(strong.size==1)return LabTypeGuess(strong.keys.single(),"匹配 "+strong.values.single()+" 项特征指标")
    if(strong.size>1)return LabTypeGuess("混合检验","检测到多类指标，请核对")
    return LabTypeGuess("未确定","特征指标不足，请人工选择")
}
