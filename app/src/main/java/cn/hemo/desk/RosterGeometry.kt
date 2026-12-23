package cn.hemo.desk

// Header anchors determine columns; no guessed names or identifiers from an unlabelled table.
internal fun reconstructRoster(cells:List<LabOcrBox>):String{
    val rows=visualRows(cells.filter{it.text.isNotBlank()&&it.right>it.left&&it.bottom>it.top})
    fun type(s:String):Int{
        val n=s.replace(Regex("[\\s:：()（）_·-]+"),"").uppercase()
        return when{
            n in setOf("姓名","患者姓名","病人姓名")||n.contains("姓名")->0
            n in setOf("患者ID","患者编号","病人ID","病人编号","医院ID","住院号","病案号","就诊卡号")||n.contains("患者ID")||n.contains("患者编号")->1
            n=="性别"||n.contains("性别")->2
            n=="年龄"||n.startsWith("年龄")->3
            n in setOf("班次","透析班次","透析时段")->4
            else->-1
        }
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
