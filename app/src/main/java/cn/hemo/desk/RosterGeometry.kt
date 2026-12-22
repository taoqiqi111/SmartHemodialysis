package cn.hemo.desk

// Header anchors determine columns; no guessed names or identifiers from an unlabelled table.
internal fun reconstructRoster(cells:List<LabOcrBox>):String{
    val rows=visualRows(cells.filter{it.text.isNotBlank()&&it.right>it.left&&it.bottom>it.top})
    fun type(s:String)=when(s.replace(Regex("\\s+"),"")){
        "姓名","患者姓名"->0
        "患者ID","患者编号","病人ID","医院ID"->1
        "性别"->2
        "年龄"->3
        "班次","透析班次"->4
        else->-1
    }
    val index=rows.indexOfFirst{row->row.any{type(it.text)==0}&&row.any{type(it.text)==1}}
    if(index<0)return ""
    val headers=rows[index].filter{type(it.text)>=0}.sortedBy{it.x}
    if(headers.map{type(it.text)}.distinct().size!=headers.size)return ""
    return rows.drop(index+1).mapNotNull{row->
        val columns=Array(5){mutableListOf<String>()}
        for(cell in row){
            val h=headers.minByOrNull{kotlin.math.abs(it.x-cell.x)}?:continue
            columns[type(h.text)]+=cell.text.trim()
        }
        val v=columns.map{it.joinToString(" ")}
        if(v[0].isBlank()||v[1].isBlank())null else v.joinToString("|")
    }.joinToString("\n")
}
