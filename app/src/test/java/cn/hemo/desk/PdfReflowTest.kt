package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test

class PdfReflowTest {
    @Test
    fun twoColumnJournalReflowAndLineMerge() {
        val boxes = listOf(
            PdfTextBox("中华现代护理杂志2026年6月第32卷", 40f, 18f, 540f, 32f),
            PdfTextBox("血液透析用中心静脉导管护理专家共识", 60f, 70f, 530f, 100f),
            // Left column (3 blocks)
            PdfTextBox("【摘要】为规范中心静脉导管在护理及管理", 40f, 140f, 280f, 160f),
            PdfTextBox("中的操作流程，组织专家充分讨论形成共识。", 40f, 165f, 280f, 185f),
            PdfTextBox("推荐意见1：优先选择右侧颈内静脉。", 40f, 210f, 280f, 230f),
            // Right column (3 blocks)
            PdfTextBox("右栏第一段说明导管维护要点", 310f, 140f, 550f, 160f),
            PdfTextBox("并强调无菌操作与封管策略。", 310f, 165f, 550f, 185f),
            PdfTextBox("右栏第二段说明感染预防措施。", 310f, 210f, 550f, 230f),
            // Footer page number
            PdfTextBox("12", 290f, 815f, 305f, 830f)
        )
        val blocks = reflowPdfBoxes(boxes, 595f, 842f)
        assertTrue(blocks.any { it.text.contains("专家共识") })
        assertFalse(blocks.any { it.text.contains("中华现代护理杂志") })
        assertFalse(blocks.any { it.text == "12" })

        val mergedAbstract = blocks.indexOfFirst { it.text.contains("在护理及管理中的操作流程") }
        val leftRec = blocks.indexOfFirst { it.text.contains("推荐意见1") }
        val rightFirst = blocks.indexOfFirst { it.text.contains("右栏第一段说明导管维护要点并强调") }
        assertTrue("Expected left abstract merged", mergedAbstract >= 0)
        assertTrue("Expected right paragraph merged", rightFirst >= 0)
        assertTrue("Expected left column before right column", leftRec in (mergedAbstract + 1) until rightFirst)
    }

    @Test
    fun englishHyphenJoin() {
        val boxes = listOf(
            PdfTextBox("Maintenance hemo-", 40f, 120f, 520f, 138f),
            PdfTextBox("dialysis patients require monitoring.", 40f, 142f, 520f, 160f)
        )
        val blocks = reflowPdfBoxes(boxes, 595f, 842f)
        assertEquals(1, blocks.size)
        assertEquals("Maintenance hemodialysis patients require monitoring.", blocks[0].text)
    }
}
