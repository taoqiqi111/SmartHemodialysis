package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json

class LabQualityTest{
    @Test fun reportWithRangesAndMetadata(){
        val draft=labDraft("姓名：示例甲\nID：SYNTH-01\n采样时间：2026-12-21 08:18\n标本类型：全血\nHb 115 g/L 115–150\nPLT 377 ↑ 125–350 10^9/L")
        assertEquals("2026-12-21",draft.metadata.sampleDate)
        assertEquals("08:18",draft.metadata.sampleTime)
        assertEquals("全血",draft.metadata.specimen)
        assertEquals(2,draft.rows.size)
        assertEquals("↑",draft.rows.last().flag)
        assertEquals("↑",referenceStatus(draft.rows.last()))
        assertEquals(draft.rows,parseLabs(draft.rows.joinToString("\n",transform=::labLine)))
    }
    @Test fun wrongPatientAndAmbiguousIdentity(){
        val a=Patient(code="SYNTH-01",name="示例甲",hospitalIdentities=listOf(HospitalIdentity("合成医院甲","001")))
        val b=Patient(code="SYNTH-02",name="示例甲",hospitalIdentities=listOf(HospitalIdentity("合成医院乙","001")))
        assertEquals(IdentityCheck.CONFLICT,checkLabIdentity(LabMetadata(reportedId="001",idIssuer="合成医院乙"),a,listOf(a,b)))
        assertEquals(IdentityCheck.AMBIGUOUS,checkLabIdentity(LabMetadata(reportedName=a.name),a,listOf(a,b)))
        assertEquals(IdentityCheck.MATCH,checkLabIdentity(LabMetadata(reportedName=a.name,reportedId="001",idIssuer="合成医院甲"),a,listOf(a,b)))
        assertEquals(IdentityCheck.AMBIGUOUS,checkLabIdentity(LabMetadata(reportedName=a.name,reportedId="HOSP-1"),a,listOf(a,b)))
    }
    @Test fun oldRowsDecodeWithoutNewFields(){
        assertEquals(ResultRow("Hb","100","g/L"),Json.decodeFromString<ResultRow>("""{"key":"Hb","value":"100","unit":"g/L"}"""))
    }
    @Test fun conservativeComparison(){
        val row=comparableRow(ResultRow("HGB","10.5","g/dL","11.5–15","↓"))
        assertEquals("Hb",row.key)
        assertEquals("105",row.value)
        assertEquals("g/L",row.unit)
        assertEquals("↓",referenceStatus(row))
        val r=Record(owner="P",kind="化验",title="L",rows=listOf(ResultRow("Hb","100","g/L"),ResultRow("HGB","10","g/dL")))
        assertEquals(r.rows,comparisonRows(r))
        assertNotEquals(comparisonPartition(r),comparisonPartition(r.copy(labMetadata=LabMetadata(specimen="血清"))))
    }
    @Test fun sampleDateNeverTakenFromReportDate(){
        assertEquals("",labDraft("报告时间：2026-12-21 08:54").metadata.sampleDate)
        assertEquals("待核对",referenceStatus(ResultRow("K",">6","mmol/L","3.5–5.5")))
    }
}
