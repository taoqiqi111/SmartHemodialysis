package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import java.util.Base64

class SpecialtyRecordsTest{
    @Test fun legacyRecordAndBodyRoundTrip(){
        val r=Record(owner="P",kind="透析",title="合成治疗",notes="原有自由文本",specialty=SpecialtyFields(dialysis=DialysisSession(actualUfMl="2000")))
        val header=specialtyHeader(r)
        assertTrue(header.notes.isEmpty())
        assertEquals(r,restoreSpecialty(header,Json.decodeFromString<SpecialtyPayload>(Json.encodeToString(specialtyPayload(r)))))
    }
    @Test fun documentBodyPreserved(){
        val r=Record(owner="",kind="资料",title="合成文献",notes="正文",richHtml="<p>原文</p>",pdfFile="x.pdf",documentInfo=DocumentInfo(version="v1"))
        assertEquals(r,restoreSpecialty(specialtyHeader(r),specialtyPayload(r)))
    }
    @Test fun invalidNumbersRejected(){
        val r=Record(owner="P",kind="透析",title="合成治疗",specialty=SpecialtyFields(dialysis=DialysisSession(actualUfMl="-1")))
        assertTrue(runCatching{validateSpecialty(r)}.isFailure)
        assertTrue(runCatching{validateSpecialty(r.copy(specialty=SpecialtyFields(dialysis=DialysisSession(preBp="120"))))}.isFailure)
    }
    @Test fun auditCounts(){
        val p=Patient(code="TEST",name="合成甲")
        val old=Desk(people=listOf(p))
        val new=old.copy(people=listOf(p.copy(name="合成乙")),records=listOf(Record(owner=p.id,kind="症状",title="合成")))
        val a=auditChange(old,new,"保存")
        assertEquals(1,a.patientsChanged);assertEquals(1,a.recordsAdded);assertEquals(0,a.patientsAdded)
    }
    @Test fun pdfBackupIndexAndLegacy(){
        val r=Record(owner="",kind="资料",title="合成",pdfFile="x.pdf")
        val desk=Desk(records=listOf(r))
        val payload=BackupPayload(schema=2,desk=desk,images=emptyMap(),pdfs=mapOf("x.pdf" to Base64.getEncoder().encodeToString("%PDF-test".toByteArray())))
        assertEquals(1,validateBackupPdfs(payload).size)
        assertTrue(runCatching{validateBackupPdfs(payload.copy(pdfs=emptyMap()))}.isFailure)
        assertTrue(runCatching{validateBackupPdfs(payload.copy(pdfs=mapOf("x.pdf" to "AAAA")))}.isFailure)
        assertTrue(validateBackupPdfs(BackupPayload(desk=desk,images=emptyMap())).isEmpty())
    }
}
