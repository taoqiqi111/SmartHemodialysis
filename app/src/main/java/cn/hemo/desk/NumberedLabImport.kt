package cn.hemo.desk

import java.text.Normalizer

data class NumberedLabCandidate(val number:Int,val raw:String,val result:ResultRow?)
data class NumberedLabAudit(val candidates:List<NumberedLabCandidate>,val missing:List<Int>,val duplicate:List<Int>,val failed:List<Int>,val expected:Int){
    val active get()=candidates.isNotEmpty()
    val complete get()=active&&missing.isEmpty()&&duplicate.isEmpty()&&failed.isEmpty()
}
private val printedNumber=Regex("""^\s*(\d{1,3})[.)、]?\s+(?=[\p{L}])""")
fun reportNumber(raw:String):Int?=printedNumber.find(Normalizer.normalize(raw,Normalizer.Form.NFKC))?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it in 1..500}
/** Keep printed row numbers even when a result cannot be parsed. Do not infer any values from the dictionary. */
fun numberedLabAudit(raw:String,expectedCount:Int=0):NumberedLabAudit{
    val candidates=raw.lineSequence().flatMap{splitReportRows(it).asSequence()}.mapNotNull{segment->
        val n=reportNumber(segment)?:return@mapNotNull null
        NumberedLabCandidate(n,segment,parseReportRow(segment))
    }.toList().sortedBy{it.number}
    val maxSeen=candidates.maxOfOrNull{it.number}?:0
    val expected=if(expectedCount in 1..500)maxOf(expectedCount,maxSeen) else maxSeen
    val counts=candidates.groupingBy{it.number}.eachCount()
    return NumberedLabAudit(candidates,(1..expected).filter{it !in counts},counts.filterValues{it>1}.keys.sorted(),
        candidates.filter{it.result==null}.map{it.number}.distinct(),expected)
}
fun numberedRows(a:NumberedLabAudit,page:Int):List<ResultRow> =
    a.candidates.filter{it.number !in a.duplicate}.mapNotNull{c->c.result?.copy(reportNumber=c.number,reportPage=page)}
fun unresolvedNumberedRows(a:NumberedLabAudit,rows:List<ResultRow>,page:Int,expected:Int):List<Int>{
    val numbers=rows.filter{it.reportPage==page}.map{it.reportNumber}
    return (1..maxOf(a.expected,expected)).filter{n->numbers.count{it==n}!=1}
}
