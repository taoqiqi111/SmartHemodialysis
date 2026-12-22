package cn.hemo.desk
import org.junit.Assert.*
import org.junit.Test

class TextbookLabRefTest{
    @Test fun factsAndSource(){
        assertTrue(textbookLabRefs.size>200)
        assertTrue(textbookLabRefs.all{it.page in 233..515&&it.name.isNotBlank()&&it.condition.isNotBlank()})
        assertEquals("3.5–5.3",exactTextbookLabRefs("K").single().range)
        assertEquals(4,exactTextbookLabRefs("Scr").size)
        assertEquals(4,exactTextbookLabRefs("ALT").size)
    }
    @Test fun ambiguousTermsRemainSeparate(){
        assertEquals(2,exactTextbookLabRefs("PCT").map{it.name}.distinct().size)
        assertEquals("总钙",exactTextbookLabRefs("Ca").single().name)
        assertEquals("离子钙",exactTextbookLabRefs("iCa").single().name)
        assertEquals("待核验",exactTextbookLabRefs("BUN").single().kind)
        assertEquals("待核验",exactTextbookLabRefs("iPTH").single().kind)
    }
    @Test fun reportIsNotOverridden(){
        val row=ResultRow("K","5.4","mmol/L","3.5–5.5")
        assertEquals("范围内",referenceStatus(row))
        assertTrue(textbookLookupMessage(row).contains("报告范围优先"))
        assertTrue(textbookLookupMessage(row.copy(reference="")).contains("不自动补填"))
        assertTrue(textbookLookupMessage(ResultRow("PCT","0.2","%")).contains("歧义"))
    }
    @Test fun searchAndCategory(){
        assertTrue(searchTextbookLabs("hgb","血液学").all{it.name=="血红蛋白"})
        assertEquals(3,searchTextbookLabs("hgb","血液学").size)
        assertTrue(searchTextbookLabs("hgb","凝血").isEmpty())
    }
}
