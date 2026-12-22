package cn.hemo.desk
import org.junit.Assert.*
import org.junit.Test

class NumberedLabIdentityTest{
    @Test fun reportFieldsAndLeadingZero(){
        val raw="示例第一医院医学检验科报告单\n姓 名：模拟甲 ID 号：000123 样本编号：9999\n性 别：女 年 龄：63岁 送检机构：示例转诊医院"
        val m=labDraft(raw).metadata
        assertEquals("模拟甲",m.reportedName);assertEquals("000123",m.reportedId)
        assertEquals("女",m.reportedSex);assertEquals("63",m.reportedAge)
        assertEquals("示例第一医院",m.institution);assertEquals("示例转诊医院",m.sendingInstitution)
        assertEquals("",labDraft("样本编号：9999\n条码号：123").metadata.reportedId)
    }
    @Test fun hospitalScopedMatching(){
        val a=Patient(code="A",name="模拟甲",sex="女",hospitalIds=listOf(HospitalPatientId("医院甲","0001")))
        val b=Patient(code="B",name="模拟甲",sex="女",hospitalIds=listOf(HospitalPatientId("医院乙","0001")))
        val m=LabMetadata(reportedName="模拟甲",reportedId="0001",institution="医院乙",reportedSex="女")
        assertEquals(b.id,autoLabPatient(m,listOf(a,b))?.id)
        assertNull(autoLabPatient(m.copy(institution="医院丙"),listOf(a,b)))
        assertNull(autoLabPatient(m.copy(reportedSex="男"),listOf(a,b)))
        assertEquals(IdentityCheck.CONFLICT,checkLabIdentity(m,a,listOf(a,b)))
        assertTrue(runCatching{addHospitalIdentity(a,m,listOf(a,b))}.isFailure)
    }
    @Test fun numberedOrderAndMissing(){
        val a=numberedLabAudit("3 PLT 201 125-350 10^9/L\n1 Hb 120 115-150 g/L\n4 WBC 未识别",5)
        assertEquals(listOf(1,3,4),a.candidates.map{it.number})
        assertEquals(listOf(2,5),a.missing);assertEquals(listOf(4),a.failed)
        val rows=numberedRows(a,1)
        assertEquals(listOf(1,3),rows.map{it.reportNumber})
        assertEquals(rows,parseLabs(rows.joinToString("\n",transform=::labLine)))
        assertEquals(listOf(2,4,5),unresolvedNumberedRows(a,rows,1,5))
    }
    @Test fun classificationAndDuplicate(){
        val a=numberedLabAudit("1 Hb 120 g/L\n1 Hb 121 g/L\n2 PLT 210 10^9/L\n3 WBC 5.9 10^9/L")
        assertEquals(listOf(1),a.duplicate)
        assertEquals("血常规",guessLabType("",numberedRows(a,1)).type)
        assertEquals("未确定",guessLabType("",listOf(ResultRow("Hb","120","g/L"))).type)
    }
}
