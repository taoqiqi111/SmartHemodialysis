package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test

class ReaderMarkupTest{
    @Test fun preservesStructuredMedicalContent(){
        val xml="""<article><front><article-meta><title-group><article-title>Sample</article-title></title-group></article-meta></front><body><sec><title>Results</title><p>Ca<sup>2+</sup> <xref rid="r1">[1]</xref></p><table-wrap><table><tbody><tr><td rowspan="2">42</td></tr></tbody></table></table-wrap><fig><label>Fig. 1</label><graphic xlink:href="fig1.png"/><caption><p>Caption</p></caption></fig></sec></body><back><ref-list><ref id="r1"><mixed-citation>Source</mixed-citation></ref></ref-list></back></article>"""
        val h=jatsReaderFragment(xml)
        assertTrue(h.contains("<sup>2+</sup>"))
        assertTrue(h.contains("rowspan=\"2\""))
        assertTrue(h.contains("data-reader-figure=\"fig1.png\""))
        assertTrue(h.contains("href=\"#r1\""))
        assertTrue(h.contains("id=\"r1\""))
    }
    @Test fun blocksActiveMarkupAndExternalLinks(){
        val h=cleanReaderFragment("""<p onclick="x()">text<script>alert(1)</script><a href="javascript:alert(1)">x</a><iframe src="file:///secret"/><img src="https://evil.invalid/a.png"><img data-src="https://mmbiz.qpic.cn/a.png"></p>""")
        assertFalse(h.contains("onclick"));assertFalse(h.contains("javascript:"));assertFalse(h.contains("iframe"));assertFalse(h.contains("evil.invalid"))
        assertTrue(h.contains("data-reader-url=\"https://mmbiz.qpic.cn/a.png\""))
        assertNull(allowedReaderImage("https://mmbiz.qpic.cn.evil.invalid/a"))
        assertTrue(readerPage(h,ReaderStyle()).contains("default-src 'none'"))
    }
    @Test fun alignedBilingualAndEscaping(){
        val a=PaperFullText("A",listOf(PaperSection("H",listOf("first <second>","third"))))
        val b=PaperFullText("B",listOf(PaperSection("中",listOf("一","二"))))
        val h=paperReaderFragment(a,b,"双语对照","meta")
        assertTrue(h.contains("first &lt;second&gt;"))
        assertTrue(h.indexOf("first")<h.indexOf("一")&&h.indexOf("一")<h.indexOf("third"))
    }
}
