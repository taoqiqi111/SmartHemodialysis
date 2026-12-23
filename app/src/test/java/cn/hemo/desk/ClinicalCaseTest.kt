package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ClinicalCaseTest{
    private val p=Patient(id="patient-a",code="SYN-A",name="合成甲",clinical=ClinicalMemory(primaryDisease="合成病史"))
    private val b=Patient(id="patient-b",code="SYN-B",name="合成乙")
    private val date=LocalDate.parse("2026-01-10")
    private val source=P1Source("E1","合成文献","https://pubmed.ncbi.nlm.nih.gov/123/","2026-01-01","This is a synthetic public evidence passage.")
    private val fact=CaseFact("C1","症状","合成腹痛")
    @Test fun excludesOtherPatientsUnverifiedFutureAndAiDrafts(){
        val lab=Record(id="lab",owner=p.id,kind="化验",title="合成",date="2026-01-09",rows=listOf(ResultRow("Hb","100","g/L")),labMetadata=LabMetadata(verified=true))
        val symptom=Record(id="sym",owner=p.id,kind="症状",title="合成腹痛",date="2026-01-09")
        val all=listOf(lab,symptom,lab.copy(id="unverified",labMetadata=LabMetadata()),lab.copy(id="other",owner=b.id),lab.copy(id="future",date="2026-01-11"),Record(id="ai",owner=p.id,kind=CASE_RECORD,title="AI",notes="不应进入事实",date="2026-01-09"))
        val snapshot=buildCaseSnapshot(Desk(listOf(p,b),all),p,date)
        assertEquals(1,snapshot.excludedUnverified)
        assertEquals(setOf("lab","sym"),snapshot.facts.map{it.recordId}.filter{it.isNotBlank()}.toSet())
        assertFalse(snapshot.facts.any{it.text.contains("不应进入事实")})
    }
    @Test fun identifierGuardAndPromptDoNotUseLocalRecordIds(){
        assertTrue(caseIdentifierHits(p,"患者 合成甲").isNotEmpty())
        assertTrue(caseIdentifierHits(p,"联系方式 test@example.com").isNotEmpty())
        val prompt=casePrompt("症状与鉴别","合成问题",listOf(fact.copy(recordId="secret-record")),listOf(source))
        assertFalse(prompt.contains("secret-record"))
        assertFalse(prompt.contains(p.id))
    }
    @Test fun strictFactAndEvidenceValidation(){
        fun raw(id:String,quote:String)="""{"findings":[{"category":"病因与鉴别方向","statement":"合成方向","facts":["$id"],"citations":[{"sourceId":"E1","quote":"$quote"}]}],"missing":[],"limitations":[]}"""
        assertEquals(1,caseValidateDraft(raw("C1","synthetic public evidence"),listOf(fact),listOf(source)).findings.size)
        assertTrue(runCatching{caseValidateDraft(raw("C2","synthetic public evidence"),listOf(fact),listOf(source))}.isFailure)
        assertTrue(runCatching{caseValidateDraft(raw("C1","fabricated evidence"),listOf(fact),listOf(source))}.isFailure)
    }
    @Test fun archiveAndReviewArePatientScopedAndCannotOverwriteMedication(){
        val a=CaseDraft(listOf(CaseFinding("病因与鉴别方向","合成方向",listOf("C1"),listOf(P1Citation("E1","synthetic public evidence")))),emptyList(),emptyList())
        val r=caseArchive(p,"症状与鉴别","合成问题",listOf(fact),listOf(source),a,"合成模型",on="2026-01-10")
        assertEquals(p.id,r.owner);assertEquals(CASE_PENDING,r.group)
        assertTrue(runCatching{caseReviewRecord(r,b.id,"审核员","合成意见",true)}.isFailure)
        val reviewed=caseReviewRecord(r,p.id,"审核员","合成意见",true)
        assertEquals(CASE_REVIEWED,reviewed.group);assertTrue(reviewed.done)
        val med=Record(owner=p.id,kind="用药",title="合成药物",date="2026-01-09")
        val d=Desk(listOf(p,b),listOf(med)).save(r).save(reviewed)
        assertEquals(med,d.records.first{it.id==med.id})
        assertTrue(runCatching{caseReviewRecord(reviewed,p.id,"审核员","重复复核",true)}.isFailure)
    }
    @Test fun caseRoutingRejectsHttpAndPrefersConfiguredClinicalTask(){
        val good=Channel(base="https://example.org/v1",model="test")
        val d=Desk(connections=mapOf("Claude" to good,"PG Gemini" to good.copy(model="gem"),"自定义" to good.copy(base="http://example.org")),studyRoutes=mapOf("症状与鉴别" to StudyRoute("PG Gemini","deep")))
        assertEquals("deep",clinicalRoute(d,"症状与鉴别")?.channel?.model)
        assertNull(clinicalRoute(d.copy(studyRoutes=mapOf("症状与鉴别" to StudyRoute("自定义",""))),"症状与鉴别"))
    }
}
