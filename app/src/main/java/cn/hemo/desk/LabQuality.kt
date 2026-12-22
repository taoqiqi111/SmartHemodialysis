package cn.hemo.desk

import java.time.LocalDate
import java.util.Locale

data class LabDraft(val rows:List<ResultRow>,val metadata:LabMetadata,val unmatched:Int)
private val rangePattern=Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*[-–—~～至]\s*([+-]?\d+(?:\.\d+)?)\s*$""")
private val datePattern=Regex("""(19\d{2}|20\d{2})\s*[-./年]\s*(\d{1,2})\s*[-./月]\s*(\d{1,2})日?""")
fun referenceBounds(raw:String):Pair<Double,Double>?{
    val m=rangePattern.matchEntire(raw)?:return null
    val a=m.groupValues[1].toDoubleOrNull()?:return null
    val b=m.groupValues[2].toDoubleOrNull()?:return null
    return if(a.isFinite()&&b.isFinite()&&a<=b)a to b else null
}
fun referenceStatus(row:ResultRow):String{
    val v=row.value.toDoubleOrNull()?.takeIf{it.isFinite()}?:return "待核对"
    val (low,high)=referenceBounds(row.reference)?:return "参考范围未解析"
    return when{v<low->"↓";v>high->"↑";else->"范围内"}
}
private fun explicitDate(s:String):String?{
    val m=datePattern.find(s)?:return null
    return runCatching{LocalDate.of(m.groupValues[1].toInt(),m.groupValues[2].toInt(),m.groupValues[3].toInt()).toString()}.getOrNull()
}
fun labDraft(raw:String):LabDraft{
    val lines=raw.lineSequence().map{line->
        line.trim().replace(Regex("""姓\s*名\s*[:：]"""),"姓名：")
            .replace(Regex("""\bID\s*号\s*[:：]""",RegexOption.IGNORE_CASE),"ID：")
    }.filter{it.isNotBlank()}.toList()
    fun field(vararg names:String):String{
        for(line in lines)for(name in names){
            val match=Regex("""(?:^|\s)"""+Regex.escape(name)+"""\s*[:：]\s*(.+)$""").find(line)?:continue
            return match.groupValues[1].split(Regex("""\s+(?:性别|年龄|ID|编号|样本编号|样本类型|标本类型|病区|病床号|床号|临床诊断|条码号|送检机构|送检医生|报告时间|收样时间|采样时间|采集时间)\s*[:：]""")).first().trim().take(120)
        }
        return ""
    }
    val sample=field("采样时间","采集时间","采血时间","采样日期","采集日期")
    val meta=LabMetadata(
        reportedName=field("患者姓名","姓名"),
        reportedId=field("患者编号","患者ID","病人ID","ID"),
        sampleDate=explicitDate(sample).orEmpty(),
        sampleTime=Regex("""\b(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d)?\b""").find(sample)?.value.orEmpty(),
        institution=field("检验机构","送检机构","报告机构"),
        specimen=field("标本类型","样本类型","标本"),
        method=field("检测方法","检验方法")
    )
    val rows=mutableListOf<ResultRow>()
    val seen=mutableSetOf<String>()
    var unmatched=0
    for(line in lines)for(segment in splitReportRows(line)){
        val parsed=parseReportRow(segment)
        if(parsed!=null){
            if(seen.add(parsed.key))rows+=parsed else unmatched++
        }else if(reportRowCandidate(segment))unmatched++
    }
    return LabDraft(rows,extractReportIdentity(raw,meta),unmatched)
}

enum class IdentityCheck { MISSING, MATCH, CONFLICT, AMBIGUOUS, EXTERNAL_ID_UNLINKED }
fun checkLabIdentity(meta:LabMetadata,selected:Patient?,people:List<Patient>):IdentityCheck{
    if(selected==null)return IdentityCheck.MISSING
    val name=meta.reportedName.trim()
    val id=meta.reportedId.trim()
    if(demographicsConflict(meta,selected))return IdentityCheck.CONFLICT
    val linked=hospitalIdentityMatches(meta,people)
    if(linked.size>1)return IdentityCheck.AMBIGUOUS
    if(linked.any{it.id!=selected.id})return IdentityCheck.CONFLICT
    if(linked.singleOrNull()?.id==selected.id)return IdentityCheck.MATCH
    if(id.isNotBlank()&&reportHospitalIdentity(meta)!=null)return IdentityCheck.EXTERNAL_ID_UNLINKED
    if(name.isBlank()&&id.isBlank())return IdentityCheck.MISSING
    // Legacy ID checks are retained only when no hospital namespace is available;
    // they never trigger automatic patient selection.
    val byId=people.filter{id.isNotBlank()&&it.code.equals(id,true)}
    if(byId.any{it.id!=selected.id})return IdentityCheck.CONFLICT
    if(id.isNotBlank()&&byId.isEmpty())return IdentityCheck.EXTERNAL_ID_UNLINKED
    if(name.isNotBlank()&&people.count{hospitalKey(it.name)==hospitalKey(name)}>1&&byId.none{it.id==selected.id})return IdentityCheck.AMBIGUOUS
    return IdentityCheck.MATCH
}
fun comparableRow(row:ResultRow):ResultRow{
    val canonical=canonicalLab(row.key)
    val unit=row.unit.trim().lowercase(Locale.ROOT)
    if(canonical=="Hb"&&unit=="g/dl"){
        val v=row.value.toBigDecimalOrNull()?:return row
        val bounds=referenceBounds(row.reference)
        val ref=if(bounds==null)"" else (bounds.first*10).toString()+"–"+(bounds.second*10)
        return row.copy(key="Hb",unit="g/L",value=v.multiply(java.math.BigDecimal.TEN).stripTrailingZeros().toPlainString(),reference=ref)
    }
    val normalized=when{
        canonical=="Hb"&&unit=="g/l"->"g/L"
        canonical in listOf("K","Ca","P")&&unit=="mmol/l"->"mmol/L"
        canonical in listOf("ALT","AST")&&unit=="u/l"->"U/L"
        else->return row
    }
    return row.copy(key=canonical,unit=normalized)
}
fun comparisonRows(r:Record):List<ResultRow>{
    val proposed=r.rows.map(::comparableRow)
    return if(proposed.groupingBy{it.key to it.unit}.eachCount().any{it.value>1})r.rows else proposed
}
fun comparisonPartition(r:Record):String = listOf(r.group.ifBlank{"未标明"},r.labMetadata.specimen.ifBlank{"标本未知"},r.labMetadata.method.ifBlank{"方法未知"}).joinToString(" · ")
