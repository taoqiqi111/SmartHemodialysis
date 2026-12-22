package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class PatientDatabaseLayoutTest {
    @Test fun splitAndReassemblePreservesFields(){
        val p=Patient(code="TEST-1",name="合成患者",archived=true,
            clinical=ClinicalMemory(allergies="合成记录"),reviews=listOf(DialysisReview(date="2026-01-01",dryKg="60")))
        val r=Record(owner=p.id,kind="化验",title="测试",rows=listOf(ResultRow("Hb","100","g/L")),photo="test-image")
        val m=Record(owner=p.id,kind="用药",title="测试药",medication=MedicationPlan(dose="1",frequency="测试"))
        val k=Record(owner="",kind="资料",title="测试文档",pdfFile="test.pdf",richHtml="<p>test</p>")
        val original=Desk(people=listOf(p),records=listOf(k,r,m),activeChannel="test")
        validateDatabaseLayout(original)
        val restored=settingsHeader(original).copy(
            people=original.people.map{patientHeader(it).copy(reviews=it.reviews)},
            records=original.records.map{recordHeader(it).copy(rows=it.rows,medication=it.medication)})
        assertEquals(original,restored)
        assertEquals(original,Json.decodeFromString<Desk>(Json.encodeToString(restored)))
    }
    @Test fun foreignOwnerRejected(){
        val bad=Desk(records=listOf(Record(owner="missing",kind="化验",title="测试")))
        assertTrue(runCatching{validateDatabaseLayout(bad)}.isFailure)
    }
    @Test fun duplicateIdsRejected(){
        val p=Patient(code="TEST-1",name="合成患者")
        val r=Record(owner=p.id,kind="症状",title="测试")
        assertTrue(runCatching{validateDatabaseLayout(Desk(people=listOf(p,p)))}.isFailure)
        assertTrue(runCatching{validateDatabaseLayout(Desk(people=listOf(p),records=listOf(r,r)))}.isFailure)
    }
    @Test fun archivedPatientAndKnowledgeRemainValid(){
        val p=Patient(code="TEST-1",name="合成患者",archived=true)
        validateDatabaseLayout(Desk(people=listOf(p),records=listOf(
            Record(owner=p.id,kind="症状",title="历史"),Record(owner="",kind="资料",title="文档"))))
        assertTrue(runCatching{validateDatabaseLayout(Desk(people=listOf(p),records=listOf(
            Record(owner=p.id,kind="资料",title="错误归属"))))}.isFailure)
    }
}
