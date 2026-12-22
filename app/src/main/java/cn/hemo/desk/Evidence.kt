package cn.hemo.desk

import java.util.Locale

data class EvidencePassage(val record:Record,val start:Int,val end:Int,val text:String,val score:Int)
private val termsByTopic=listOf(
    listOf("腹痛","abdominal pain","肠系膜缺血","mesenteric ischemia","NOMI"),
    listOf("低血压","hypotension","内脏低灌注","hypoperfusion","超滤","ultrafiltration"),
    listOf("贫血","anemia","血红蛋白","hemoglobin","Hb","促红素","ESA"),
    listOf("高磷","血磷","phosphate","hyperphosphatemia","磷结合剂"),
    listOf("甲旁亢","甲状旁腺","iPTH","parathyroid","西那卡塞","cinacalcet"),
    listOf("肝损伤","肝功能","ALT","AST","liver injury","他汀","statin"),
    listOf("灌流","吸附","hemoperfusion","adsorption"),
    listOf("高钾","血钾","hyperkalemia","potassium")
)
private fun fold(s:String)=s.lowercase(Locale.ROOT)
fun findEvidence(records:List<Record>,query:String,limit:Int=12):List<EvidencePassage>{
    val q=fold(query.trim().take(500))
    if(q.isBlank()||limit<=0)return emptyList()
    val terms=Regex("[a-z0-9]+|[\\u4e00-\\u9fff]+").findAll(q).flatMap{
        val t=it.value
        if(t.length>2&&t.any{c->c in '\u4e00'..'\u9fff'}) (listOf(t)+t.windowed(2)).asSequence() else sequenceOf(t)
    }.filter{it.length>=2}.toMutableSet()
    termsByTopic.filter{g->g.any{q.contains(fold(it))}}.flatten().forEach{terms.add(fold(it))}
    val selected=terms.take(100)
    return records.asSequence().filter{it.kind=="资料"&&it.owner.isBlank()&&it.notes.isNotBlank()&&!it.done}.flatMap{r->
        (0 until r.notes.length step 420).asSequence().take(500).mapNotNull{start->
            val end=minOf(start+560,r.notes.length)
            val passage=r.notes.substring(start,end)
            val matched=selected.count{fold(passage).contains(it)}
            if(matched==0)null else EvidencePassage(r,start,end,passage,matched*3+selected.count{fold(r.title+" "+r.tags).contains(it)})
        }
    }.sortedWith(compareByDescending<EvidencePassage>{it.score}.thenByDescending{it.record.date}.thenBy{it.record.id}.thenBy{it.start}).take(limit.coerceAtMost(30)).toList()
}
data class PatientContext(val patient:Patient,val records:List<Record>){
    val labs get()=records.filter{it.kind=="化验"}
    val meds get()=records.filter{it.kind=="用药"&&!it.done}
    val symptoms get()=records.filter{it.kind=="症状"}
    val dialysis get()=records.filter{it.kind=="透析"}
    val rechecks get()=records.filter{it.kind=="复查"&&!it.done}
}
fun patientContext(d:Desk,id:String):PatientContext?{
    val p=d.people.firstOrNull{it.id==id&&!it.archived}?:return null
    return PatientContext(p,d.forPerson(id))
}
fun contextSummary(c:PatientContext):String=buildString{
    appendLine("病史："+c.patient.history.ifBlank{"未录入"})
    val m=c.patient.clinical
    listOf("原发病" to m.primaryDisease,"合并症" to m.comorbidities,"过敏史" to m.allergies,"不耐受" to m.intolerance,"既往治疗" to m.priorTreatment,"住院史" to m.hospitalHistory,"残余尿量" to m.residualUrine,"已确认事实" to m.confirmedNotes).forEach{(k,v)->appendLine(k+"："+v.ifBlank{"未录入"})}
    c.patient.reviews.firstOrNull()?.let{r->appendLine("透析："+r.date+" · "+r.access+" · HD "+r.hd+" · HDF "+r.hdf+" · HP "+r.hp+" · 干体重 "+r.dryKg)}
    appendLine("化验（最多最近12份，原单位）：")
    c.labs.take(12).forEach{r->appendLine(r.date+" "+r.group+" "+r.rows.take(80).joinToString("；"){it.key+" "+it.value+" "+it.unit})}
    if(c.labs.isEmpty())appendLine("未录入")
    appendLine("现用药："+c.meds.joinToString("；"){it.title+" "+medicationSummary(it)+" · 成分 "+resolveIngredients(it).ids.joinToString(" + ")}.ifBlank{"未录入"})
    appendLine("近期症状："+c.symptoms.take(8).joinToString("；"){it.date+" "+it.title+" "+it.notes}.ifBlank{"未录入"})
    appendLine("近期透析："+c.dialysis.take(8).joinToString("；"){it.date+" "+it.notes}.ifBlank{"未录入"})
    appendLine("待复查："+c.rechecks.joinToString("；"){it.date+" "+it.title}.ifBlank{"未录入"})
}
fun syntheticStudyPrompt()="程序生成的虚拟教学场景：维持性血液透析，反复在透析约2小时后腹痛。发作时血压、超滤量、腹痛性质、基础疾病和用药均未知。请整理危险病因、鉴别诊断、机制、待补充信息及证据检索词。不得编造文献、生成实际处方或声称完成联网检索。"
