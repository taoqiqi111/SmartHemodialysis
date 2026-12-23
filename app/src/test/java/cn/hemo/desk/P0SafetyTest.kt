package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test

class P0SafetyTest{
    @Test fun leadingZeroAndBatchDuplicate(){
        val rows=parseRoster("合成甲|001|女|48|上午\n合成乙|002|男|61|下午")
        val d=appendRoster(Desk(),"合成医院",rows)
        assertEquals("001",d.people.first().hospitalIdentities.first().patientNumber)
        assertEquals(2,d.people.size)
        assertTrue(runCatching{appendRoster(d,"合成医院",rows)}.isFailure)
        assertTrue(runCatching{parseRoster("合成甲|001|女|999")}.isFailure)
    }
    @Test fun mixedReports(){
        val a=LabMetadata(reportedName="合成甲",reportedId="001",sampleDate="2026-01-01")
        assertFalse(mixedLabIdentity(listOf(a,LabMetadata())))
        assertTrue(mixedLabIdentity(listOf(a,a.copy(reportedId="002"))))
        assertTrue(mixedLabIdentity(listOf(a,a.copy(sampleDate="2026-01-02"))))
    }
    @Test fun translationCacheNamespace(){
        val a=translationKey("engine-a","test")
        assertEquals(64,a.length)
        assertNotEquals(a,translationKey("engine-b","test"))
        assertEquals(mapOf(a to "译文"),validateTranslationSnapshot(mapOf(a to "译文")))
        assertTrue(runCatching{validateTranslationSnapshot(mapOf("../bad" to "test"))}.isFailure)
    }
    @Test fun httpRequiresExplicitOptIn(){
        assertTrue(runCatching{endpoint("http://127.0.0.1:8080/v1")}.isFailure)
        assertEquals("http://127.0.0.1:8080/v1",endpoint("http://127.0.0.1:8080/v1",true))
    }
    @Test fun auditHistoryValidation(){
        val event=LocalAuditEvent(at="2026-12-22T00:00:00Z",action="保存",changedPatientIds=listOf("p1"),patientFieldChanges=mapOf("p1" to listOf("档案基本资料")))
        assertEquals(listOf(event),validateAuditSnapshot(listOf(event)))
        assertTrue(runCatching{validateAuditSnapshot(listOf(event.copy(at="invalid")))}.isFailure)
        assertTrue(runCatching{validateAuditSnapshot(listOf(event.copy(patientFieldChanges=mapOf("other" to listOf("档案基本资料")))))}.isFailure)
    }
    @Test fun paddleModelDownloadManifest(){
        assertEquals("约31.2 MB（首次下载一次）",PaddleOcrModels.sizeLabel())
    }
    @Test fun patientRosterImportIsLimitedToFirstEightRows(){
        val raw=(0..9).joinToString("\n"){"合成"+it+"|"+it.toString().padStart(3,'0')+"|女|48|上午"}
        val parsed=parseRoster(raw)
        assertEquals(8,parsed.size)
        assertEquals("000",parsed.first().number)
        assertEquals("007",parsed.last().number)
    }
    @Test fun followUpGridKeepsEightRowsAndAllDates(){
        fun cell(t:String,x:Int,y:Int)=LabOcrBox(t,x,y,x+150,y+18)
        val cells=mutableListOf(cell("患者信息",10,10),cell("2026年1月1日",220,10),cell("2026年2月1日",430,10))
        repeat(10){i->val y=40+i*30;cells+=cell("姓名：合成"+i+" 患者ID：00"+i+" 性别：女 年龄：48",10,y);cells+=cell("HD频率：3次",220,y);cells+=cell("干体重：55kg",430,y)}
        val grid=parseFollowUpGrid(cells)
        assertEquals(listOf("2026-01-01","2026-02-01"),grid.dates);assertEquals(8,grid.rows.size)
        assertTrue(grid.rows.first().firstColumn.contains("合成0"));assertTrue(grid.rows.first().values.getValue("2026-02-01").contains("干体重"))
    }
    @Test fun followUpImportStoresBaselineAndEveryDate(){
        val row=FollowUpGridRow("姓名：合成甲 患者ID：001 性别：女 年龄：48 首次透析：2024-01-01 HD频率：3次 干体重：55kg",mapOf("2026-01-01" to "HD频率：3次 干体重：55kg","2026-02-01" to "HD频率：2次 干体重：54kg"))
        val candidate=buildFollowUpCandidate(row,listOf("2026-01-01","2026-02-01"),"合成医院",emptyList())
        assertTrue(candidate.warning,candidate.warning.isBlank());val p=candidate.patient!!
        assertEquals("合成甲",p.name);assertEquals("001",p.hospitalIdentities.single().patientNumber)
        assertEquals(setOf("2024-01-01","2026-01-01","2026-02-01"),p.reviews.map{it.date}.toSet())
    }
    @Test fun followUpIdentityConflictBlocksAutoMerge(){
        val existing=Patient(code="P1",name="另一人",sex="女",age="48",hospitalIdentities=listOf(HospitalIdentity("合成医院","001")))
        val row=FollowUpGridRow("姓名：合成甲 患者ID：001 性别：女 年龄：48",mapOf("2026-01-01" to "HD频率：3次"))
        val candidate=buildFollowUpCandidate(row,listOf("2026-01-01"),"合成医院",listOf(existing))
        assertNull(candidate.patient);assertTrue(candidate.warning.contains("姓名"))
    }
    @Test fun labCategoryInferenceAndNumericRowOrder(){
        val blood=listOf(ResultRow("白细胞计数","5.0","10^9/L","",""),ResultRow("血红蛋白","120","g/L","",""))
        assertEquals("血常规",inferLabCategory(blood))
        assertEquals("铁代谢",inferLabCategory(listOf(ResultRow("铁蛋白","100","ng/mL","",""))))
        assertEquals("电解质",inferLabCategory(listOf(ResultRow("K","4.5","mmol/L","",""))))
        assertEquals("凝血",inferLabCategory(listOf(ResultRow("PT","12","s","",""))))
        val raw="1 白细胞计数 5.0 10^9/L 2 红细胞计数 4.2 10^12/L 3 血红蛋白 120 g/L"
        assertEquals(listOf("白细胞计数","红细胞计数","血红蛋白"),splitReportRows(raw).mapNotNull{parseReportRow(it)}.map{it.key})
    }
    @Test fun ebookPaginationAndTwoColumnOrder(){
        val pages=paginateReflowBlocks(listOf(ReflowBlock("甲".repeat(250)),ReflowBlock("乙".repeat(250))),300)
        assertEquals(2,pages.size)
        val boxes=listOf(PdfTextBox("左一",10f,100f,200f,120f),PdfTextBox("左二",10f,200f,200f,220f),PdfTextBox("左三",10f,500f,200f,520f),PdfTextBox("右一",400f,100f,590f,120f),PdfTextBox("右二",400f,200f,590f,220f),PdfTextBox("右三",400f,500f,590f,520f),PdfTextBox("跨栏",10f,350f,590f,380f))
        val text=reflowPdfBoxes(boxes,600f,800f).joinToString(" "){it.text}
        assertTrue(text.indexOf("左二")<text.indexOf("右一"));assertTrue(text.indexOf("右二")<text.indexOf("跨栏"));assertTrue(text.indexOf("跨栏")<text.indexOf("左三"))
    }
    @Test fun wechatHtmlPreservesStylesAndCapsImages(){
        val imgs=(0..124).joinToString(""){ "<img src=\"https://mmbiz.qpic.cn/p/"+it+"\">" }
        val article=parseWeChatHtml("<html><head><style>.wx-test{color:red}</style></head><body><div id=\"js_content\"><p>正文</p>"+imgs+"</div></body></html>")
        assertTrue(article.rawHtml.contains(".wx-test{color:red}"));assertEquals(120,article.imageUrls.size);assertTrue(article.archiveWarnings.isNotEmpty())
    }
    @Test fun rosterGeometry(){
        fun b(t:String,x:Int,y:Int)=LabOcrBox(t,x,y,x+40,y+15)
        val boxes=listOf(b("姓名",10,10),b("患者ID",120,10),b("性别",220,10),b("年龄",300,10),
            b("合成甲",10,35),b("001",120,35),b("女",220,35),b("48",300,35))
        assertEquals("001",parseRoster(reconstructRoster(boxes)).single().number)
        assertEquals("",reconstructRoster(boxes.drop(1)))
    }
}
