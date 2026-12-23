package cn.hemo.desk
import kotlinx.serialization.json.*
import org.junit.Test
import org.junit.Assert.*

class OnlineTest {
    private fun obj(text:String)=Json.parseToJsonElement(text).jsonObject
    @Test fun validateBase(){
        assertTrue(runCatching{endpoint("http://127.0.0.1:8080/v1/")}.isFailure)
        assertEquals("http://127.0.0.1:8080/v1",endpoint("http://127.0.0.1:8080/v1/",true))
        for(url in listOf("ftp://example.org","http://user@example.org","https://example.org/a?k=a","https://a@example.org","file:///tmp/abc"))
            assertTrue(runCatching{endpoint(url)}.isFailure)
        assertEquals("https://example.org/v1",endpoint("https://example.org/v1/"))
    }
    @Test fun datedReviews(){
        val old=Json.decodeFromString(Patient.serializer(),"""{"name":"A","code":"A1","schedule":"AM"}""")
        assertTrue(old.reviews.isEmpty())
        val a=DialysisReview("2026-01-01",dryKg="50")
        val b=a.copy(date="2026-01-02",dryKg="51")
        val patient=old.withReview(a).withReview(b).withReview(a.copy(dryKg="49.5"))
        assertEquals(listOf("51","49.5"),Desk().upsert(patient).people.single().reviews.map{it.dryKg})
        assertEquals("AM",patient.schedule)
        assertTrue(runCatching{Desk().upsert(patient.withReview(a.copy(dryKg="-1")))}.isFailure)
    }
    @Test fun europePmcPapers(){
        val input=obj("""{"resultList":{"result":[{"id":"43175566","source":"MED","pmid":"43175566","pmcid":"PMC13860034","doi":"10.3390/jcm15239614","title":"<b>Hemodialysis</b> Review","authorString":"Doe J.","journalInfo":{"dateOfPublication":"2026 Dec","journal":{"title":"Journal of Clinical Medicine"}},"abstractText":"<p>Short abstract.</p>","isOpenAccess":"Y","inEPMC":"Y","fullTextUrlList":{"fullTextUrl":[{"availabilityCode":"OA","documentStyle":"html","url":"https://europepmc.org/articles/PMC13860034"},{"availabilityCode":"OA","documentStyle":"pdf","url":"https://europepmc.org/articles/PMC13860034?pdf=render"}]}},{"id":"1","source":"MED","title":""}]}}""")
        val list=parsePapers(input)
        assertEquals(1,list.size)
        val item=list.single()
        assertEquals("Hemodialysis Review",item.title)
        assertEquals("Short abstract.",item.abstractText)
        assertEquals("PMC13860034",item.badge)
        assertTrue(item.canReadFullText)
        assertEquals("https://europepmc.org/articles/PMC13860034",item.link)
        assertEquals("https://europepmc.org/articles/PMC13860034?pdf=render",item.pdfUrl)
    }
    @Test fun fullTextXml(){
        val xml="""<article><front><article-meta><title-group><article-title>Sample <i>Title</i></article-title></title-group><abstract><p>Summary line.</p></abstract></article-meta></front><body><sec><title>Introduction</title><p>First paragraph.</p><fig><caption><p>Skip figure.</p></caption></fig></sec></body></article>"""
        val doc=parseFullTextXml(xml)
        assertEquals("Sample Title",doc.title)
        assertEquals(2,doc.sections.size)
        assertEquals("Abstract",doc.sections[0].heading)
        assertEquals("Introduction",doc.sections[1].heading)
        assertEquals(listOf("First paragraph."),doc.sections[1].paragraphs)
        assertTrue(doc.toPlainText().contains("Summary line."))
        assertFalse(doc.toPlainText().contains("Skip figure."))
    }
    @Test fun openFdaLabels(){
        val input=obj("""{"results":[{"id":"abc-123","openfda":{"brand_name":["Venofer"],"generic_name":["IRON SUCROSE"],"route":["INTRAVENOUS"]},"indications_and_usage":["Treatment of iron deficiency anemia."],"dosage_and_administration":["Administer IV."],"contraindications":["Hypersensitivity."],"warnings_and_cautions":["Allergic reactions."],"adverse_reactions":["Hypotension."]}]}""")
        val list=parseOpenFdaLabels(input)
        assertEquals(1,list.size)
        val item=list.single()
        assertEquals("Venofer · IRON SUCROSE",item.title)
        assertEquals("INTRAVENOUS",item.route)
        assertTrue(item.toPlainText().contains("Treatment of iron deficiency anemia."))
        assertTrue(item.toPlainText().contains("Hypersensitivity."))
    }
    @Test fun googleTranslateParse(){
        val raw="""[[["关于卡博替尼单药治疗","Editorial Comments to Cabozantinib Monotherapy ",null,null,3],["的编者按。","editorial.",null,null,3]],null,"en"]"""
        assertEquals("关于卡博替尼单药治疗的编者按。",parseGoogleTranslate(raw))
        assertTrue(runCatching{parseGoogleTranslate("""[[]]""")}.isFailure)
    }
    @Test fun weChatHtmlParse(){
        val html="""<html><body><h1 id="activity-name">血透钙磷管理要点</h1><a id="js_name">肾内研习社</a><div id="js_content" style="visibility:hidden;opacity:0;"><p style="color:#ab1942;">高磷饮食需控制。</p><script>alert(1)</script><img data-src="https://mmbiz.qpic.cn/mmbiz_png/demo/0?wx_fmt=png" /></div><div id="js_pc_qr_code"></div></body></html>"""
        val art=parseWeChatHtml(html)
        assertEquals("血透钙磷管理要点",art.title)
        assertEquals("肾内研习社",art.account)
        assertTrue(art.text.contains("高磷饮食需控制。"))
        assertEquals(1,art.imageUrls.size)
        assertTrue(art.rawHtml.contains("color:#ab1942"))
        assertTrue(art.rawHtml.contains("""src="https://mmbiz.qpic.cn/mmbiz_png/demo/0?wx_fmt=png""""))
        assertFalse(art.rawHtml.contains("alert(1)"))
    }
    @Test fun chatResponse(){
        assertEquals("A",answerText(obj("""{"choices":[{"message":{"content":"A"}}]}"""),protocols[0]))
        assertEquals("B",answerText(obj("""{"candidates":[{"content":{"parts":[{"text":"B"}]}}]}"""),protocols[1]))
        assertEquals("C",answerText(obj("""{"content":[{"type":"text","text":"C"}]}"""),protocols[2]))
    }
    @Test fun auth(){
        assertEquals("Bearer test",Channel(key="test").headers()["Authorization"])
        assertTrue(runCatching{Channel(key="x\ny").headers()}.isFailure)
    }
}
