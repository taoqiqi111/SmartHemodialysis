package cn.hemo.desk

import java.time.LocalDate
import kotlin.math.abs

data class FollowUpGridRow(
    val firstColumn:String,
    val values:Map<String,String>,
    val nameOverride:String="",
    val numberOverride:String=""
)
data class FollowUpGrid(val dates:List<String>,val rows:List<FollowUpGridRow>,val warnings:List<String> = emptyList())

private fun followUpDate(text:String):String?{
    val match=Regex("""(19\d{2}|20\d{2})\s*[年./-]\s*(\d{1,2})\s*[月./-]\s*(\d{1,2})\s*日?""").find(text)?:return null
    val (y,m,d)=match.destructured
    return runCatching{LocalDate.of(y.toInt(),m.toInt(),d.toInt()).toString()}.getOrNull()
}
private fun median(values:List<Double>):Double?{
    val sorted=values.sorted()
    if(sorted.isEmpty())return null
    return sorted[sorted.size/2]
}
private fun cellText(cells:List<LabOcrBox>)=cells.sortedBy{it.left}.joinToString(" "){it.text.trim()}.trim()

internal fun parseFollowUpGrid(cells:List<LabOcrBox>,maxRows:Int=8):FollowUpGrid{
    require(maxRows in 1..8){"随访表最多导入前8行"}
    val visual=visualRows(cells.filter{it.text.isNotBlank()&&it.right>it.left&&it.bottom>it.top})
    if(visual.isEmpty())return FollowUpGrid(emptyList(),emptyList(),listOf("没有识别到表格文字"))
    val dateCounts=visual.map{row->row.count{followUpDate(it.text)!=null}}
    val count=dateCounts.maxOrNull()?:0
    if(count==0)return FollowUpGrid(emptyList(),emptyList(),listOf("未识别到完整年月日表头；请确认日期列标题清晰"))
    val headerIndex=dateCounts.indexOf(count)
    val header=visual[headerIndex]
    val dateHeaders=header.mapNotNull{cell->followUpDate(cell.text)?.let{it to cell.x}}
        .distinctBy{it.first}.sortedBy{it.second}
    if(dateHeaders.isEmpty())return FollowUpGrid(emptyList(),emptyList(),listOf("无法解析随访日期表头"))
    val nonDateHeader=header.filter{followUpDate(it.text)==null}.minByOrNull{it.left}
    val dataRows=visual.drop(headerIndex+1).filterNot{row->row.any{followUpDate(it.text)!=null}}
    val firstCenter=nonDateHeader?.x?:median(dataRows.mapNotNull{row->row.minByOrNull{it.left}?.x})?:0.0
    val centers=listOf(minOf(firstCenter,dateHeaders.first().second-1.0))+dateHeaders.map{it.second}
    val result=mutableListOf<FollowUpGridRow>()
    for(row in dataRows){
        val columns=Array(dateHeaders.size+1){mutableListOf<LabOcrBox>()}
        row.forEach{cell->
            val index=centers.indices.minByOrNull{abs(centers[it]-cell.x)}?:0
            columns[index]+=cell
        }
        val first=cellText(columns[0])
        val values=dateHeaders.indices.associate{dateHeaders[it].first to cellText(columns[it+1])}
        if(first.isBlank()&&values.values.all{it.isBlank()})continue
        if(first.isBlank()&&result.isNotEmpty()){
            val previous=result.last()
            val merged=previous.values.mapValues{(date,value)->
                listOf(value,values[date].orEmpty()).filter{it.isNotBlank()}.joinToString(" ")
            }
            result[result.lastIndex]=previous.copy(values=merged)
        }else if(first.isNotBlank()){
            result+=FollowUpGridRow(first,values)
        }
        if(result.size>=maxRows)break
    }
    val warnings=mutableListOf<String>()
    if(dataRows.size>maxRows)warnings+="只处理表头后的前8行患者，后续行未导入"
    if(result.isEmpty())warnings+="未找到包含第一列患者资料的数据行"
    if(dateHeaders.size==1)warnings+="仅识别到1个日期列，请核对原表是否还有其他日期"
    return FollowUpGrid(dateHeaders.map{it.first},result,warnings)
}

internal fun combineFollowUpGrids(grids:List<FollowUpGrid>,maxRows:Int=8):FollowUpGrid{
    val valid=grids.filter{it.dates.isNotEmpty()}
    val dates=valid.flatMap{it.dates}.distinct().sorted()
    val warnings=grids.flatMap{it.warnings}.distinct().toMutableList()
    if(valid.map{it.dates.toSet()}.distinct().size>1)warnings+="不同图片识别到的日期列不完全一致，请核对每页表头"
    val rows=valid.flatMap{it.rows}.take(maxRows)
    if(rows.size>=maxRows&&valid.sumOf{it.rows.size}>maxRows)warnings+="多张图片合并后只保留前8行"
    return FollowUpGrid(dates,rows,warnings)
}
