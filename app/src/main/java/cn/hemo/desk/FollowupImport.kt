package cn.hemo.desk

import java.time.LocalDate
import java.text.Normalizer

val followupLabels=listOf("日期","血管通路","临床表现/体征","HD/HDF/HP频率","透析器型号","抗凝剂","干体重（kg）","超滤量（mL）")
data class FollowupHeader(val name:String="",val sex:String="",val age:String="",val firstDate:String="")
data class FollowupColumn(val cells:List<String> = List(8){""},val include:Boolean=true){
    init{require(cells.size==8)}
    fun edit(i:Int,value:String)=copy(cells=cells.mapIndexed{j,s->if(j==i)value else s})
}
fun followupDate(raw:String):String?{
    val s=Normalizer.normalize(raw,Normalizer.Form.NFKC).trim().replace(Regex("\\s+"),"")
    val m=Regex("""^((?:19|20)\d{2})[-./年](\d{1,2})[-./月](\d{1,2})日?$""").matchEntire(s)?:return null
    return runCatching{LocalDate.of(m.groupValues[1].toInt(),m.groupValues[2].toInt(),m.groupValues[3].toInt()).toString()}.getOrNull()
}
fun followupHeader(raw:String):FollowupHeader{
    val s=Normalizer.normalize(raw,Normalizer.Form.NFKC).replace(Regex("""\s+""")," ")
        .replace(Regex("""姓\s*名"""),"姓名").replace(Regex("""性\s*别"""),"性别").replace(Regex("""年\s*龄"""),"年龄")
    fun field(label:String)=Regex(label+"""[:：]?\s*(.*?)(?=姓名|性别|年龄|首次透析|日期|$)""").find(s)?.groupValues?.get(1)?.trim().orEmpty()
    val name=field("姓名").takeIf{it.matches(Regex("""[\p{IsHan}·]{2,12}"""))}.orEmpty()
    val sex=field("性别").takeIf{it in listOf("男","女")}.orEmpty()
    val age=Regex("""^(\d{1,3})\s*岁?$""").matchEntire(field("年龄"))?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it in 0..150}?.toString().orEmpty()
    val first=Regex("""首次透析(?:时间|日期)?[:：]?\s*((?:19|20)\d{2}\s*[-./年]\s*\d{1,2}\s*[-./月]\s*\d{1,2}日?)""").find(s)?.groupValues?.get(1)?.let(::followupDate).orEmpty()
    return FollowupHeader(name,sex,age,first)
}
fun isFollowupDitto(s:String)=s.trim() in setOf("〃","同上","”","\"","″","··","..","、、")
/** Resolve only explicitly selected ditto cells; do not copy blanks, slashes or dates. */
fun resolveFollowupDitto(columns:List<FollowupColumn>,index:Int,field:Int):String?{
    if(index<=0||field !in 1..7||!isFollowupDitto(columns[index].cells[field]))return null
    val prior=columns[index-1].cells[field]
    return prior.takeIf{it.isNotBlank()&&!isFollowupDitto(it)&&it.trim() !in setOf("/","／","-","—")}
}
private fun strictNumber(raw:String,positive:Boolean):String?{
    val s=Normalizer.normalize(raw,Normalizer.Form.NFKC).trim()
    if(!s.matches(Regex("""\d+(?:\.\d+)?""")))return null
    val n=s.toDoubleOrNull()?:return null
    return s.takeIf{n.isFinite()&&(if(positive)n>0 else n>=0)}
}
private fun frequencyParts(s:String):List<String>?{
    val compact=Normalizer.normalize(s,Normalizer.Form.NFKC).lowercase().replace(Regex("\\s+"),"")
    val rx=Regex("""(\d+(?:\.\d+)?)(?:次)?/(w|m|周|月)""")
    val hits=rx.findAll(compact).toList()
    if(hits.size!=3||rx.replace(compact,"").trim(',', '，','、',';','；').any{it !in ",，、;；"})return null
    return hits.map{it.groupValues[1]+" 次/"+if(it.groupValues[2] in setOf("w","周"))"周" else "月"}
}
fun checkedFollowup(column:FollowupColumn):DialysisReview{
    val c=column.cells.map{it.trim()}
    val date=followupDate(c[0])?:error("日期无效：请填写真实年月日")
    require(c.drop(1).none(::isFollowupDitto)){"请核对并处理同上符号"}
    require(c.drop(1).any{it.isNotBlank()}){"随访记录不能只有日期"}
    val dry=if(c[6].isBlank())"" else strictNumber(c[6],true)?:error("干体重必须为数字，单位kg；不清楚请留空")
    val uf=if(c[7].isBlank())"" else strictNumber(c[7],false)?:error("超滤量必须为非负数字，单位mL；不清楚请留空")
    val freq=frequencyParts(c[3])
    // Preserve original composite cells, never assign uncertain model names to HD/HDF/HP.
    return DialysisReview(date=date,access=c[1],signs=c[2],hd=freq?.get(0).orEmpty(),hdf=freq?.get(1).orEmpty(),hp=freq?.get(2).orEmpty(),
        anticoagulant=c[5],dryKg=dry,ultrafiltrationMl=uf,frequencyRaw=c[3],modelRaw=c[4])
}
fun mergeFollowupDraft(patient:Patient,header:FollowupHeader,columns:List<FollowupColumn>,useFirstAsProfile:Boolean=patient.profileReviewDate.isBlank()):Patient{
    require(header.name.isNotBlank()){"请核对姓名"}
    require(patient.name.isBlank()||patient.name.trim()==header.name.trim()){"识别姓名与当前档案不符，请返回核对患者"}
    require(header.sex.isBlank()||header.sex in setOf("男","女")){"请核对性别"}
    require(header.age.isBlank()||header.age.matches(Regex("\\d{1,3}"))&&header.age.toInt() in 0..150){"请核对年龄"}
    require(header.firstDate.isBlank()||followupDate(header.firstDate)!=null){"首次透析日期无效"}
    val first=header.firstDate.takeIf{it.isNotBlank()}?.let(::followupDate)?:patient.firstDate
    val profileDate=if(useFirstAsProfile){
        val firstColumn=columns.firstOrNull()?:error("缺少第一列资料")
        require(firstColumn.include){"要导入第一列个人资料，请同时勾选第一列随访记录"}
        checkedFollowup(firstColumn).date
    }else patient.profileReviewDate
    val incoming=columns.filter{it.include}.map(::checkedFollowup)
    require(incoming.isNotEmpty()){"至少选择一列"}
    require(incoming.map{it.date}.distinct().size==incoming.size){"随访日期重复，请核对"}
    require(incoming.none{row->patient.reviews.any{it.date==row.date}}){"存在同日历史记录，请取消该列，避免覆盖；如需更正请单独编辑"}
    require(first.isBlank()||(patient.reviews+incoming).all{it.date>=first}){"随访日期不能早于首次透析日期"}
    require(patient.sex.isBlank()||header.sex.isBlank()||patient.sex==header.sex){"性别与档案冲突"}
    require(patient.firstDate.isBlank()||first==patient.firstDate){"首次透析日期与档案冲突"}
    return patient.copy(name=header.name.trim(),sex=header.sex.ifBlank{patient.sex},age=patient.age.ifBlank{header.age},firstDate=first,
        reviews=(patient.reviews+incoming).sortedByDescending{it.date},profileReviewDate=profileDate)
}
