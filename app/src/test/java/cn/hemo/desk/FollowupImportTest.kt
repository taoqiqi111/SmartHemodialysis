package cn.hemo.desk
import org.junit.Assert.*
import org.junit.Test
class FollowupImportTest{
    @Test fun separateDatesAndFields(){
        val a=FollowupColumn(listOf("2025.2.3","AVF","-","3/w 2/m 1/m","HD-A HDF-B","示例抗凝记录","52.4","1800"))
        val b=FollowupColumn(listOf("2025.4.9","AVG","","3/w 2/m 1/m","型号C","","53","2200"))
        val p=mergeFollowupDraft(Patient(code="SYNTH-X",name=""),FollowupHeader("模拟甲","女","60","2020-01-01"),listOf(a,b))
        assertEquals(2,p.reviews.size)
        assertEquals("2025-04-09",p.reviews.first().date)
        assertEquals("2200",p.reviews.first().ultrafiltrationMl)
        assertEquals("3 次/周",p.reviews.last().hd)
        assertEquals("HD-A HDF-B",p.reviews.last().modelRaw)
    }
    @Test fun dittoMustBeConfirmedAndBlankNotCopied(){
        val a=FollowupColumn(listOf("2025.1.1","AVF","","","","","51","1500"))
        val b=FollowupColumn(listOf("2025.2.1","〃","","","","","",""))
        assertEquals("AVF",resolveFollowupDitto(listOf(a,b),1,1))
        assertNull(resolveFollowupDitto(listOf(a,b),1,6))
        assertTrue(runCatching{checkedFollowup(b)}.isFailure)
        assertEquals("",checkedFollowup(b.edit(1,"AVF")).dryKg)
    }
    @Test fun invalidDatesAndPatientConflict(){
        assertNull(followupDate("2025.2.30"))
        val a=FollowupColumn(listOf("2025.1.1","AVF","","","","","",""))
        val p=Patient(code="SYNTH-X",name="模拟甲",reviews=listOf(checkedFollowup(a)))
        assertTrue(runCatching{mergeFollowupDraft(p,FollowupHeader("模拟甲"),listOf(a))}.isFailure)
        assertTrue(runCatching{mergeFollowupDraft(p,FollowupHeader("模拟乙"),listOf(a.edit(0,"2025.2.1")))}.isFailure)
    }
    @Test fun gridAndHeader(){
        assertTrue(validFollowupCorners(listOf(GridPoint(.2f,.1f),GridPoint(.8f,.1f),GridPoint(.8f,.7f),GridPoint(.2f,.7f))))
        assertEquals("2020-01-02",followupHeader("姓名：模拟甲 性别：男 年龄：60岁 首次透析时间：2020.1.2").firstDate)
    }
    @Test fun firstColumnProfileAndHistoryAreIndependentViews(){
        val a=FollowupColumn(listOf("2025.3.2","AVF","","3/w 2/m 1/m","A","","52","1400"))
        val b=FollowupColumn(listOf("2025.6.2","AVG","","","B","","55","2100"))
        val p=mergeFollowupDraft(Patient(code="SYNTH",name=""),FollowupHeader("模拟甲","女","60","2020.1.1"),listOf(a,b))
        assertEquals("2025-03-02",p.profileReviewDate)
        assertEquals("52",p.profileReview()?.dryKg)
        assertEquals("55",p.reviews.first().dryKg)
        assertEquals(2,p.reviews.size)
        assertEquals("1400",p.profileReview()?.ultrafiltrationMl)
        val next=mergeFollowupDraft(p,FollowupHeader("模拟甲"),listOf(b.edit(0,"2025.7.1")))
        assertEquals(p.profileReviewDate,next.profileReviewDate)
        assertEquals(3,next.reviews.size)
    }
    @Test fun firstColumnMustBeSelectedWhenUsedAsProfile(){
        val a=FollowupColumn(listOf("2025.1.1","AVF","","","","","",""),include=false)
        val b=a.copy(include=true).edit(0,"2025.2.1")
        val p=Patient(code="SYNTH",name="")
        assertTrue(runCatching{mergeFollowupDraft(p,FollowupHeader("模拟甲"),listOf(a,b),true)}.isFailure)
        assertEquals("",mergeFollowupDraft(p,FollowupHeader("模拟甲"),listOf(a,b),false).profileReviewDate)
    }
}
