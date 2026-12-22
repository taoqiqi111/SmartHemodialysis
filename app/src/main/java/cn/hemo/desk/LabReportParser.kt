package cn.hemo.desk

import java.text.Normalizer
import java.util.Locale

private const val num="[+-]?\\d+(?:\\.\\d+)?"
private val rowStart=Regex("""^\s*(?:\d{1,3}[.)、]?\s*(?=[\p{L}]))?([\p{L}][\p{L}0-9()（）.\-+%#*★※\s]{0,65}?)\s+([<>≤≥]?$num)\s*(.*)$""")
private val reportRange=Regex("""^($num)\s*[-–—~～至]\s*($num)\s*(.*)$""")
private val trailingRange=Regex("""^(.+?)\s+($num)\s*[-–—~～至]\s*($num)$""")
private val flagAtStart=Regex("""^(↑{1,2}|↓{1,2}|H|L)(?=\s|[0-9<>≤≥+\-]|$)\s*""")
private val flagAtEnd=Regex("""\s*(↑{1,2}|↓{1,2})$|\s+([HL])$""")
private val numberMarker=Regex("""\s+(?=\d{1,3}[.)、]?\s+[\p{IsHan}A-Za-z][\p{L}0-9()%#.*★※\-]*(?:\s+[\p{IsHan}]+)*\s+[<>≤≥]?$num(?:\s|$))""")
private fun normalizedReportText(raw:String):String=
    Normalizer.normalize(raw.replace("¹²","^12").replace("⁹","^9"),Normalizer.Form.NFKC)
        .replace('−','-').replace('－','-').replace('﹣','-')
        .replace(Regex("""(?<=\d)\s*\.\s*(?=\d)"""),".")
        .replace(Regex("""(?<=\d)\s*[-–—~～至]\s*(?=\d)"""),"-")
        .replace(Regex("""\s*/\s*"""),"/")
        .replace(Regex("""\s+""")," ").trim()
private fun cleanReportUnit(raw:String):String?{
    val u=raw.trim().replace(Regex("""\s+"""),"").replace('μ','µ')
    val count=Regex("""^(?:[×xX*])?10[\^*·]?(9|12)/[lL]$""").matchEntire(u)
    if(count!=null)return "10^"+count.groupValues[1]+"/L"
    val exact=mapOf("fl" to "fL","f1" to "fL","pg" to "pg","g/l" to "g/L","g/dl" to "g/dL",
        "mmol/l" to "mmol/L","µmol/l" to "μmol/L","umol/l" to "μmol/L","mg/l" to "mg/L",
        "mg/dl" to "mg/dL","u/l" to "U/L","iu/l" to "IU/L","ng/ml" to "ng/mL","pg/ml" to "pg/mL",
        "µg/l" to "μg/L","µg/ml" to "μg/mL","miu/ml" to "mIU/mL","miu/l" to "mIU/L",
        "mmhg" to "mmHg","mmol" to "mmol","ml/min" to "mL/min","l/l" to "L/L","%" to "%","‰" to "‰",
        "s" to "s","sec" to "s","mm/h" to "mm/h","iu/ml" to "IU/mL","ng/l" to "ng/L",
        "mg/24h" to "mg/24h","mmol/24h" to "mmol/24h","pmol/l" to "pmol/L","nmol/l" to "nmol/L",
        "kpa" to "kPa","mu/l" to "mU/L","mosm/kg" to "mOsm/kg","ku/l" to "kU/L","ml" to "mL")
    return exact[u.lowercase(Locale.ROOT)]?:u.takeIf{
        it.matches(Regex("""[A-Za-zµ]{1,12}/[A-Za-zµ0-9]{1,12}(?:/[A-Za-z0-9]{1,12})?"""))
    }
}
private fun cleanReportName(raw:String):String{
    val s=raw.replace(Regex("[*★※]+"),"").trim()
    return if(s.any{Character.UnicodeScript.of(it.code)==Character.UnicodeScript.HAN})s.replace(" ","")else s
}
private val nonLabNames=setOf("姓名","患者姓名","性别","年龄","编号","样本编号","条码号","病区","床号","病床号","ID","ID号","号","采样时间","报告时间","收样时间","检验者","审核者","男","女","备注")
fun parseReportRow(line:String):ResultRow?{
    val m=rowStart.matchEntire(normalizedReportText(line))?:return null
    val key=cleanReportName(m.groupValues[1]);val value=m.groupValues[2]
    if(key.isBlank()||key in nonLabNames||key.contains("时间")||key.contains("编号"))return null
    var tail=m.groupValues[3].trim()
    var flag=""
    flagAtStart.find(tail)?.let{f->flag=f.groupValues[1].take(1);tail=tail.substring(f.range.last+1).trim()}
    flagAtEnd.find(tail)?.let{f->
        val endFlag=(f.groupValues[1]+f.groupValues[2]).take(1)
        if(flag.isNotBlank()&&flag!=endFlag)return null
        flag=endFlag;tail=tail.substring(0,f.range.first).trim()
    }
    val first=reportRange.matchEntire(tail)
    val last=trailingRange.matchEntire(tail)
    val unit:String?
    val ref:String
    if(first!=null){unit=cleanReportUnit(first.groupValues[3]);ref=first.groupValues[1]+"–"+first.groupValues[2]}
    else if(last!=null){unit=cleanReportUnit(last.groupValues[1]);ref=last.groupValues[2]+"–"+last.groupValues[3]}
    else{unit=cleanReportUnit(tail);ref=""}
    if(unit==null||ref.isNotBlank()&&referenceBounds(ref)==null)return null
    return ResultRow(key,value,unit,ref,flag)
}
fun splitReportRows(line:String):List<String>{
    val s=normalizedReportText(line)
    if(parseReportRow(s)!=null)return listOf(s)
    val cuts=numberMarker.findAll(s).map{it.range.last+1}.toList()
    val result=mutableListOf<String>();var start=0
    for(cut in cuts){
        val candidate=s.substring(start,cut).trim()
        if(parseReportRow(candidate)!=null){result+=candidate;start=cut}
    }
    val tail=s.substring(start).trim()
    if(tail.isNotBlank())result+=tail
    return result
}
fun reportRowCandidate(line:String):Boolean{
    val s=normalizedReportText(line)
    return rowStart.matchEntire(s)?.let{m->
        val key=cleanReportName(m.groupValues[1])
        key !in nonLabNames&&!key.contains("时间")&&!key.contains("编号")
    }==true
}
