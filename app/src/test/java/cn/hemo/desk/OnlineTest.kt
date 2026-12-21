package cn.hemo.desk
import kotlinx.serialization.json.*
import org.junit.Test
import org.junit.Assert.*

class OnlineTest {
    private fun obj(text:String)=Json.parseToJsonElement(text).jsonObject
    @Test fun validateBase(){
        assertEquals("http://127.0.0.1:8080/v1",endpoint("http://127.0.0.1:8080/v1/"))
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
    @Test fun paperIds(){
        val input=obj("""{"result":{"1":{"title":"A"},"2":{"title":"B"}}}""")
        assertEquals("https://pubmed.ncbi.nlm.nih.gov/1/",parsePapers(input,listOf("1","3","bad")).single().link)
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
