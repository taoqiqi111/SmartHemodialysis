package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test

class P0SafetyTest{
    @Test fun leadingZeroAndBatchDuplicate(){
        val rows=parseRoster("合成甲|001|女|48|上午\n合成乙|002|男|61|下午")
        val d=appendRoster(Desk(),"合成医院",rows)
        assertEquals("001",d.people.first().hospitalIdentities.first().patientNumber)
        assertEquals(2,d.people.size)
        assertTrue(runCatching{appendRoster(d,"合成医院",rows)}.isFailure)
        assertTrue(runCatching{parseRoster("合成甲|001|女|999")}.isFailure)
    }
    @Test fun mixedReports(){
        val a=LabMetadata(reportedName="合成甲",reportedId="001",sampleDate="2026-01-01")
        assertFalse(mixedLabIdentity(listOf(a,LabMetadata())))
        assertTrue(mixedLabIdentity(listOf(a,a.copy(reportedId="002"))))
        assertTrue(mixedLabIdentity(listOf(a,a.copy(sampleDate="2026-01-02"))))
    }
    @Test fun translationCacheNamespace(){
        val a=translationKey("engine-a","test")
        assertEquals(64,a.length)
        assertNotEquals(a,translationKey("engine-b","test"))
        assertEquals(mapOf(a to "译文"),validateTranslationSnapshot(mapOf(a to "译文")))
        assertTrue(runCatching{validateTranslationSnapshot(mapOf("../bad" to "test"))}.isFailure)
    }
    @Test fun httpRequiresExplicitOptIn(){
        assertTrue(runCatching{endpoint("http://127.0.0.1:8080/v1")}.isFailure)
        assertEquals("http://127.0.0.1:8080/v1",endpoint("http://127.0.0.1:8080/v1",true))
    }
    @Test fun auditHistoryValidation(){
        val event=LocalAuditEvent(at="2026-12-22T00:00:00Z",action="保存",changedPatientIds=listOf("p1"),patientFieldChanges=mapOf("p1" to listOf("档案基本资料")))
        assertEquals(listOf(event),validateAuditSnapshot(listOf(event)))
        assertTrue(runCatching{validateAuditSnapshot(listOf(event.copy(at="invalid")))}.isFailure)
        assertTrue(runCatching{validateAuditSnapshot(listOf(event.copy(patientFieldChanges=mapOf("other" to listOf("档案基本资料")))))}.isFailure)
    }
    @Test fun paddleModelDownloadManifest(){
        assertEquals("约31.2 MB（首次下载一次）",PaddleOcrModels.sizeLabel())
    }
    @Test fun rosterGeometry(){
        fun b(t:String,x:Int,y:Int)=LabOcrBox(t,x,y,x+40,y+15)
        val boxes=listOf(b("姓名",10,10),b("患者ID",120,10),b("性别",220,10),b("年龄",300,10),
            b("合成甲",10,35),b("001",120,35),b("女",220,35),b("48",300,35))
        assertEquals("001",parseRoster(reconstructRoster(boxes)).single().number)
        assertEquals("",reconstructRoster(boxes.drop(1)))
    }
}
