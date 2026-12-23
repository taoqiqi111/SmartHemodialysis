package cn.hemo.desk
import kotlin.math.abs

data class LabOcrBox(val text:String,val left:Int,val top:Int,val right:Int,val bottom:Int){
    val x get()=(left+right)/2.0
    val y get()=(top+bottom)/2.0
    val height get()=(bottom-top).coerceAtLeast(1)
}
internal fun visualRows(cells:List<LabOcrBox>):List<List<LabOcrBox>>{
    val rows=mutableListOf<MutableList<LabOcrBox>>()
    val median=cells.map{it.height}.sorted().let{it.getOrNull(it.size/2)?:1}
    for(c in cells.sortedBy{it.y}){
        val last=rows.lastOrNull()
        if(last!=null&&abs(last.map{it.y}.average()-c.y)<=maxOf(2.0,median*0.48))last.add(c)
        else rows.add(mutableListOf(c))
    }
    return rows.map{it.sortedBy{c->c.left}}
}
private fun joined(row:List<LabOcrBox>)=row.joinToString(" "){it.text.trim()}
private fun compact(s:String)=s.replace(Regex("\\s+"),"")
fun reconstructLabTable(cells:List<LabOcrBox>,width:Int):String{
    val usable=cells.filter{it.text.isNotBlank()&&it.right>it.left&&it.bottom>it.top}
    val rows=visualRows(usable)
    val header=rows.firstOrNull{row->
        val s=compact(joined(row))
        Regex("检验结果|检测结果|测定结果").findAll(s).count()>=2||
            Regex("项目名称|检验项目|检测项目").findAll(s).count()>=2||
            Regex("参考区间|参考范围|参考值").findAll(s).count()>=2
    }?:return rows.joinToString("\n",transform=::joined)
    if(width<=0)return rows.joinToString("\n",transform=::joined)
    val split=width/2.0
    val bottom=header.maxOf{it.bottom}
    val footer=rows.firstOrNull{row->row.minOf{it.top}>bottom&&
        Regex("采样时间|采集时间|采血时间|收样时间|报告时间|本报告|检验者|审核者|备注[:：]").containsMatchIn(compact(joined(row)))}
    val footerTop=footer?.minOf{it.top}?:Int.MAX_VALUE
    val body=usable.filter{it.y>bottom&&it.y<footerTop}
    // A single element may cross the column boundary: keep the complete visual row intact.
    val crossing=visualRows(body).filter{row->row.any{it.left<split&&it.right>split}}
    val crossCells=crossing.flatten().toSet()
    val separate=body.filterNot{it in crossCells}
    return (visualRows(usable.filter{it.y<=bottom})+
        visualRows(separate.filter{it.x<split})+visualRows(separate.filter{it.x>=split})+
        crossing+visualRows(usable.filter{it.y>=footerTop})).joinToString("\n",transform=::joined)
}
