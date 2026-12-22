package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import kotlinx.serialization.json.Json

class DocumentStudyTest{
    private fun fixture(xml:String):ByteArray{
        val bytes=ByteArrayOutputStream()
        ZipOutputStream(bytes).use{zip->zip.putNextEntry(ZipEntry("word/document.xml"));zip.write(xml.toByteArray());zip.closeEntry()}
        return bytes.toByteArray()
    }
    @Test fun docxExtract(){
        val xml="""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>合成测试正文</w:t></w:r></w:p></w:body></w:document>"""
        assertEquals("合成测试正文",docxText(fixture(xml)))
    }
    @Test(expected=IllegalArgumentException::class) fun blocksEntities(){
        docxText(fixture("""<!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><x>&e;</x>"""))
    }
    @Test fun exactCardOffsets(){
        val body="【适应证】\n示例文字\n【用法用量】\n待审核\n【不良反应】\n示例"
        val cards=labelCards(body)
        assertEquals(3,cards.size)
        assertTrue(cards.all{body.substring(it.start,it.end)==it.excerpt})
    }
    @Test fun taskRouting(){
        val a=Channel(base="https://example.org/v1",model="default")
        val d=Desk(connections=mapOf("PG Gemini" to a),studyRoutes=mapOf("图片识别测试" to StudyRoute("PG Gemini","custom")))
        assertEquals("custom",taskChannel(d,"图片识别测试")?.model)
        assertNull(taskChannel(d.copy(studyRoutes=mapOf("图片识别测试" to StudyRoute("missing","x"))),"图片识别测试"))
    }
    @Test fun oldDeskStillDecodes(){
        val d=Json.decodeFromString<Desk>("{}")
        assertTrue(d.studyRoutes.isEmpty())
        assertTrue(d.people.isEmpty())
    }
}
