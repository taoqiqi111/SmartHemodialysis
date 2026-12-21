package cn.hemo.desk
import kotlinx.serialization.json.*
import org.junit.Test
import org.junit.Assert.*

class OnlineTest {
    private fun obj(text:String)=Json.parseToJsonElement(text).jsonObject
    @Test fun requireSecureBase(){
        for(url in listOf("http://example.org","https://example.org/a?k=a","https://a@example.org","file:///tmp/abc"))
            assertTrue(runCatching{endpoint(url)}.isFailure)
        assertEquals("https://example.org/v1",endpoint("https://example.org/v1/"))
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
