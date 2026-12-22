package cn.hemo.desk

import java.time.LocalDate
import java.util.Locale

data class LabDraft(val rows:List<ResultRow>,val metadata:LabMetadata,val unmatched:Int)
private val rowPrefix=Regex("""^\s*(?:\d+[.)、]?\s+)?([\p{L}][\p{L}0-9()（）.\-+%*★※]{0,40})\s+([<>≤≥]?[+-]?\d+(?:\.\d+)?)\s*(↑|↓|H|L)?\s*(.*)$""")
private val unitPattern=Regex("""^([a-zA-Zμµ×%‰/0-9^·⁹¹²°\-]+)(?:\s+(.*))?$""")
private val rangePattern=Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*[-–—~～至]\s*([+-]?\d+(?:\.\d+)?)\s*$""")
private val rangeWithUnit=Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*[-–—~～至]\s*([+-]?\d+(?:\.\d+)?)\s+([a-zA-Zμµ×%‰/0-9^·⁹¹²°\-]+)\s*(↑|↓|H|L)?\s*$""")
private fun normLabUnit(u:String):String=u
    .replace("10-9/L","10^9/L",true)
    .replace("10-12/L","10^12/L",true)
    .replace("10⁹/L","10^9/L",true)
    .replace("10¹²/L","10^12/L",true)
    .replace("10°/L","10^9/L",true)
    .replace("fl","fL")
    .replace("f1","fL")
    .replace("g/l","g/L")
    .replace("mmol/l","mmol/L")
    .replace("u/l","U/L")
    .trim()
private fun cleanKey(raw:String)=raw.replace(Regex("[*★※]+"),"").trim()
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
    val lines=raw.lineSequence().map{it.trim()}.filter{it.isNotBlank()}.toList()
    fun field(vararg names:String):String{
        for(line in lines)for(name in names){
            val match=Regex("""(?:^|\s)"""+Regex.escape(name)+"""\s*[:：]\s*(.+)$""").find(line)?:continue
            return match.groupValues[1].split(Regex("""\s+(?:性别|年龄|ID|编号|样本编号|样本类型|标本类型|病区|报告时间|收样时间|采样时间|采集时间)\s*[:：]""")).first().trim().take(120)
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
    fun addRow(row:ResultRow){
        if(row.key.isNotBlank()&&seen.add(row.key)) rows+=row
    }
    var unmatched=0
    for(line in lines){
        val segments=line.split(Regex("""\s+(?=\d{1,2}\s+[\p{L}])"""))
        var hitAny=false
        for(seg in segments){
            val m=rowPrefix.matchEntire(seg.trim())?:continue
            val key=cleanKey(m.groupValues[1])
            val value=m.groupValues[2]
            val flag=m.groupValues[3]
            val rest=m.groupValues[4].trim()
            if(key.isBlank()||key in listOf("男","女","ID","号","姓名","性别","年龄")) continue
            val refFirst=rangeWithUnit.matchEntire(rest)
            if(refFirst!=null){
                val unit=normLabUnit(refFirst.groupValues[3])
                if(unit.any{it.isLetter()||it=='%'}){
                    addRow(ResultRow(key,value,unit,refFirst.groupValues[1]+"–"+refFirst.groupValues[2],flag.ifBlank{refFirst.groupValues[4]}))
                    hitAny=true;continue
                }
            }
            if(rest.isNotBlank()){
                val unitFirst=unitPattern.matchEntire(rest)
                if(unitFirst!=null){
                    val unit=normLabUnit(unitFirst.groupValues[1])
                    if(unit.any{it.isLetter()||it=='%'}){
                        val tail=unitFirst.groupValues[2].trim()
                        val ref=tail.removeSuffix("↑").removeSuffix("↓").trim()
                        if(ref.isBlank()||referenceBounds(ref)!=null){
                            addRow(ResultRow(key,value,unit,ref,flag.ifBlank{tail.lastOrNull()?.takeIf{it=='↑'||it=='↓'}?.toString().orEmpty()}))
                            hitAny=true;continue
                        }
                    }
                }
            }
            val fallback=findLabReference(key)
            if(fallback!=null && fallback.defaultUnit.isNotBlank()){
                val cleanRef=rest.replace(Regex("[↑↓HLhl]"),"").trim()
                val ref=if(referenceBounds(cleanRef)!=null) cleanRef else ""
                addRow(ResultRow(key,value,fallback.defaultUnit,ref,flag))
                hitAny=true
            }
        }
        if(!hitAny) unmatched++
    }
    return LabDraft(rows,meta,unmatched)
}
enum class IdentityCheck { MISSING, MATCH, CONFLICT, AMBIGUOUS, EXTERNAL_ID_UNLINKED }
fun checkLabIdentity(meta:LabMetadata,selected:Patient?,people:List<Patient>):IdentityCheck{
    if(selected==null)return IdentityCheck.MISSING
    val name=meta.reportedName.trim()
    val id=meta.reportedId.trim()
    if(name.isBlank()&&id.isBlank())return IdentityCheck.MISSING
    if(name.isNotBlank()&&!name.equals(selected.name.trim(),true))return IdentityCheck.CONFLICT
    val byId=people.filter{id.isNotBlank()&&it.code.equals(id,true)}
    if(byId.any{it.id!=selected.id})return IdentityCheck.CONFLICT
    if(id.isNotBlank()&&byId.isEmpty())return IdentityCheck.EXTERNAL_ID_UNLINKED
    if(name.isNotBlank()&&people.count{it.name.trim().equals(name,true)}>1&&byId.none{it.id==selected.id})return IdentityCheck.AMBIGUOUS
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
