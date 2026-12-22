package cn.hemo.desk
import org.junit.Assert.*
import org.junit.Test
class LabTableOcrTest{
    private val samples=listOf(
        "红细胞* 4.12 3.8-5.1 10¹²/L","血红蛋白* 121 115-150 g/L",
        "红细胞压积 36.2 35-45 %","红细胞平均体积 88.1 82-100 fL",
        "平均血红蛋白量 29.2 27-34 pg","平均血红蛋白浓度 332 316-354 g/L",
        "红细胞分布宽度CV 12.1 11.7-15.3 %","红细胞分布宽度SD 44.1 38.4-47.8 fl",
        "白细胞* 6.8 3.5-9.5 10⁹/L","中性粒细胞百分比 60.1 40-75 %",
        "淋巴细胞百分比 28.1 20-50 %","单核细胞百分比 8.1 3-10 %",
        "嗜酸细胞百分比 2.2 0.4-8.0 %","嗜碱细胞百分比 0.7 0-1 %",
        "中性粒细胞 4.1 1.8-6.3 10^9/L","淋巴细胞 1.9 1.1-3.2 10^9/L",
        "单核细胞 0.51 0.1-0.6 10^9/L","嗜酸细胞 0.14 0.02-0.52 10^9/L",
        "嗜碱细胞 0.04 0-0.06 10^9/L","血小板* 365 ↑ 125-350 10^9/L",
        "平均血小板体积 9.8 8.4-12.7 fL","血小板压积 0.321 0.169-0.374 %",
        "血小板分布宽度 15.9 15.5-16.8 %","大型血小板比率 24.1 14.6-45 %")
    @Test fun twentyFourRowsFromTwoColumnText(){
        val raw=(0 until 12).joinToString("\n"){i->(i+1).toString()+" "+samples[i]+" "+(i+13)+" "+samples[i+12]}
        val d=labDraft(raw)
        assertEquals(24,d.rows.size)
        assertEquals("↑",d.rows.first{it.key=="血小板"}.flag)
        assertEquals("10^12/L",d.rows.first{it.key=="红细胞"}.unit)
        assertEquals("0.169–0.374",d.rows.first{it.key=="血小板压积"}.reference)
    }
    @Test fun coordinateCellsReassemble(){
        val cells=mutableListOf<LabOcrBox>()
        fun add(s:String,x:Int,y:Int,w:Int=100){cells+=LabOcrBox(s,x,y,x+w,y+13)}
        add("项目名称",50,100);add("检验结果",260,100);add("参考区间",390,100)
        add("检验项目",550,100);add("检验结果",760,100);add("参考区间",890,100)
        (0 until 24).forEach{i->
            val x=if(i<12)0 else 500
            val y=130+(i%12)*24
            val parts=samples[i].split(" ",limit=3)
            add((i+1).toString(),x+20,y,18);add(parts[0],x+50,y,170)
            add(parts[1],x+260,y+1,60);add(parts[2],x+360,y-1,125)
        }
        add("采样时间：2026-01-02 09:00",30,450,300)
        val d=labDraft(reconstructLabTable(cells.reversed(),1000))
        assertEquals(24,d.rows.size)
        assertEquals("2026-01-02",d.metadata.sampleDate)
        assertEquals("09:00",d.metadata.sampleTime)
    }
    @Test fun noInventedUnit(){
        assertNull(parseReportRow("红细胞 4.12 3.8-5.1"))
        assertNull(parseReportRow("白细胞 6.8 3.5-9.5 10°/L"))
        assertEquals("8",parseReportRow("Hb 8 g/L")?.value)
        assertEquals("g/L",parseReportRow("Hb 8 g / L")?.unit)
        assertEquals("0.321",parseReportRow("22 血 小 板 压 积 0 . 321 0.169 - 0.374 %")?.value)
        assertEquals("115–150",parseReportRow("Hb 121 g/L 115-150")?.reference)
    }
}
