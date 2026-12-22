package cn.hemo.desk

import org.junit.Test
import org.junit.Assert.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

class DeskTest {
    @Test fun uniqueNumber(){
        val d=example()
        assertTrue(runCatching{d.upsert(d.people[0].copy(id=uid()))}.isFailure)
    }
    @Test fun ownerScope(){
        val d=example()
        val r=d.records.first()
        assertFalse(d.forPerson(d.people[1].id).contains(r))
        assertTrue(runCatching{d.save(r.copy(owner=d.people[1].id))}.isFailure)
    }
    @Test fun invalidRow(){
        assertTrue(runCatching{parseLabs("Hb 100")}.isFailure)
        assertTrue(runCatching{parseLabs("Hb 10..0 g/L")}.isFailure)
        assertEquals("<0.10",parseLabs("K <0.10 mmol/L").single().value)
    }
    @Test fun recognize(){
        assertEquals("Hb 102 g/L",suggestions("text\nHb 102 g/L\n12"))
    }
    @Test fun dedup(){
        val d=example()
        val r=d.records.last()
        assertTrue(runCatching{d.save(r.copy(id=uid()))}.isFailure)
        assertEquals(d.records.size+1,d.save(r.copy(id=uid(),group="透析后")).records.size)
    }
    @Test fun pages(){
        assertEquals("a\nb\nc\nd",combinePages(listOf("a\nb\nc","b\nc\nd")))
    }
    @Test fun roundTrip(){
        val d=example()
        assertEquals(d,Json.decodeFromString<Desk>(Json.encodeToString(d)))
    }
    @Test fun searchScope(){
        val d=example()
        assertTrue(excerpts(d.records,"透析").isEmpty())
    }
    @Test fun separateUnits(){
        val set=listOf("g/L","g/dL").map{Record(owner="A",kind="化验",title="T",rows=listOf(ResultRow("Hb","100",it)))}
        val csv=asCsv(set)
        assertEquals(2,csv.lines().count{it.contains("Hb")})
    }
    @Test fun escapeCsv(){
        val csv=asCsv(listOf(Record(owner="A",kind="化验",title="T",rows=listOf(ResultRow("=cmd","100","unit")))))
        assertTrue(csv.contains("'=cmd"))
    }
    @Test fun parseProfileOcr(){
        val raw="""
            姓名：张三 性别：男
            年龄：58岁
            首次透析时间：2023年05月12日
            日期：2026-12-21
            血管通路：左前臂动静脉内瘘
            临床表现：双下肢轻度水肿
            HD频率：2次/周
            HDF频率：1次/周
            HD型号：FX80
            抗凝剂：低分子肝素
            干体重：62.5 kg
        """.trimIndent()
        val res=parsePatientInfo(raw,Patient(code="HD-TEST",name=""),DialysisReview())
        assertEquals("张三",res.patient.name)
        assertEquals("男",res.patient.sex)
        assertEquals("58",res.patient.age)
        assertEquals("2023-05-12",res.patient.firstDate)
        assertEquals("2026-12-21",res.review.date)
        assertEquals("左前臂动静脉内瘘",res.review.access)
        assertEquals("双下肢轻度水肿",res.review.signs)
        assertEquals("2次/周",res.review.hd)
        assertEquals("1次/周",res.review.hdf)
        assertEquals("FX80",res.review.hdModel)
        assertEquals("低分子肝素",res.review.anticoagulant)
        assertEquals("62.5",res.review.dryKg)
        assertTrue(res.matchedCount>=10)
    }
    @Test fun catalogIntegrity(){
        assertEquals(listOf("AVF","AVG","TCC","NCC"),vascularAccessOptions.map{it.code})
        assertTrue(commonDrugs.size>=15)
        assertTrue(commonDrugs.all{it.group in medGroups && it.enName.isNotBlank() && it.indication.isNotBlank()})
    }
    @Test fun safetyEngineAndCoreMetrics(){
        val labs=Record(owner="P",kind="化验",title="L",date="2026-12-20",rows=listOf(
            ResultRow("HGB","102","g/L"),
            ResultRow("ALT","168","U/L"),
            ResultRow("血钾","6.1","mmol/L"),
            ResultRow("血钙","1.80","mmol/L")
        ))
        val statin=Record(owner="P",kind="用药",title="阿托伐他汀钙",group="心血管")
        val cina=Record(owner="P",kind="用药",title="盐酸西那卡塞",group="钙磷")
        val rasi=Record(owner="P",kind="用药",title="缬沙坦",group="血压")
        val alerts=evaluateMedicationSafety(listOf(labs,statin,cina,rasi))
        assertTrue(alerts.any{it.level==AlertLevel.CONTRA && it.drug.contains("西那卡塞")})
        assertTrue(alerts.any{it.level==AlertLevel.CONTRA && it.drug.contains("缬沙坦")})
        assertTrue(alerts.any{it.level==AlertLevel.HIGH && it.drug.contains("他汀")})
        val grid=coreMetricsGrid(listOf(labs))
        assertEquals("low",grid.first{it.key=="Hb"}.status)
        assertEquals("high",grid.first{it.key=="K"}.status)
        assertEquals("low",grid.first{it.key=="Ca"}.status)
        assertTrue(suggestRechecksForMed("盐酸西那卡塞").size>=2)
        assertEquals("Hb",canonicalLab("HGB"))
    }
    @Test fun hospitalTwoColumnLabReport(){
        val raw="""
            江苏省苏北人民医院医学检验科报告单
            1 红细胞* 3.92 3.8-5.1 10^12/L 13 嗜酸细胞百分比 2.5 0.4-8.0 %
            2 血红蛋白* 115 115-150 g/L
            20 血小板* 377 ↑ 125-350 10^9/L
            采样时间：2026-08-04 08:18
        """.trimIndent()
        val draft=labDraft(raw)
        assertEquals("2026-08-04",draft.metadata.sampleDate)
        val keys=draft.rows.map{it.key}
        assertTrue(keys.contains("红细胞"))
        assertTrue(keys.contains("嗜酸细胞百分比"))
        assertTrue(keys.contains("血红蛋白"))
        assertTrue(keys.contains("血小板"))
        assertEquals("↑",draft.rows.first{it.key=="血小板"}.flag)
        assertNotNull(findLabReference("血小板"))
        assertTrue(labReferenceList.size>=34)
    }
}
