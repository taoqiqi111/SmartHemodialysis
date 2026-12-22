package cn.hemo.desk
import org.junit.Assert.*
import org.junit.Test
class DualOcrTest {
    @Test fun missingNumberCandidateAndConflict(){
        val ml="1 Hb 110 g/L\n3 PLT 200 10^9/L"
        val paddle="1 Hb 115 g/L\n2 WBC 6.2 10^9/L\n3 PLT 200 10^9/L"
        val r=compareLocalLabEngines(ml,paddle)
        assertEquals("110",numberedLabAudit(r.raw).candidates.first{it.number==1}.result?.value)
        assertTrue(r.notice.contains("冲突编号：1"))
        assertTrue(r.notice.contains("补充候选编号：2"))
        assertEquals(listOf(1,2,3),numberedLabAudit(r.raw).candidates.map{it.number})
    }
    @Test fun inconsistentIdentityStopsMerging(){
        val a="姓名：模拟甲\n患者ID：0001\n1 Hb 110 g/L"
        val b="姓名：模拟乙\n患者ID：0002\n2 PLT 200 10^9/L"
        val r=compareLocalLabEngines(a,b)
        assertTrue(r.identityDisagreement)
        assertEquals(a,r.raw)
    }
}
