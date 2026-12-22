package cn.hemo.desk
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking
class ArchiveReaderTest{
    @Test fun allImagePositionsAndDuplicateUrls(){
        val src=parseWechatArchiveSource("""<html><h1 id="activity-name">Synthetic</h1><div id="js_content"><p>One</p><img data-src="https://mmbiz.qpic.cn/a"><p>Two</p><img src="https://mmbiz.qpic.cn/b"><img src="https://mmbiz.qpic.cn/a"><img src="https://evil.invalid/x"></div></html>""")
        assertEquals(2,src.imageUrls.size);assertEquals(1,src.unsupported)
        assertEquals(3,Regex("data-reader-url=").findAll(src.fragment).count())
        assertFalse(src.fragment.contains("evil.invalid"))
    }
    @Test fun archiveChunksRoundTrip()=runBlocking{
        val input=ByteArray(900000){(it%251).toByte()};val files=mutableMapOf<String,ByteArray>()
        val blob=archiveBlob(input,files)
        assertEquals(3,blob.chunks.size)
        assertArrayEquals(input,readArchiveBlob(blob){files[it]})
        files[blob.chunks[0]]!![0]=99
        assertTrue(runCatching{readArchiveBlob(blob){files[it]}}.isFailure)
    }
    @Test fun cacheKeyIncludesOrderAndSource(){
        assertNotEquals(translationCacheKey(listOf("a","b")),translationCacheKey(listOf("b","a")))
        assertNotEquals(translationCacheKey(listOf("ab")),translationCacheKey(listOf("a","b")))
        val doc=PaperFullText("Title",listOf(PaperSection("H",listOf("A","B"))))
        assertEquals(listOf("甲","乙"),rebuildPaperTranslation(doc,listOf("题","章","甲","乙")).sections.single().paragraphs)
    }
}
