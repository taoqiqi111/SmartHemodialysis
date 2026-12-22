package cn.hemo.desk
import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
class ManufacturerLabelTest{
    @Test fun dailyMedShape(){
        val root=Json.parseToJsonElement("""{"metadata":{"current_page":"1","total_pages":"2"},"data":[{"setid":"fdbfe194-b845-42c5-bb87-a48118bc72e7","title":"Synthetic Label","spl_version":"25","published_date":"Nov 01, 2013"}]}""").jsonObject
        val p=parseDailyLabelPage(root)
        assertEquals(2,p.totalPages)
        assertEquals("25",p.hits.single().version)
        assertTrue(p.hits.single().pdf.contains("downloadpdffile"))
    }
    @Test fun selectedVersionMustMatch(){
        val hit=DailyLabelHit("fdbfe194-b845-42c5-bb87-a48118bc72e7","synthetic","25","")
        val label=PublicDrugLabel("test-id1",hit.setId,"25","","synthetic","","","","","",listOf("test" to "text"))
        assertEquals(label,selectSameLabel(hit,listOf(label)))
        assertNull(selectSameLabel(hit,listOf(label.copy(version="24"))))
        assertNull(selectSameLabel(hit,listOf(label,label)))
    }
    @Test fun queryEncodingAndChunkIntegrity(){
        assertTrue(dailyLabelSearchUrl("atorvastatin","A & B",2).contains("manufacturer=A+%26+B"))
        val s=("abc 1.25 mg / L 😊\n").repeat(500)
        val chunks=labelTranslationChunks(s)
        assertEquals(s,chunks.joinToString(""))
        assertTrue(chunks.all{it.length<=1800})
    }
}
