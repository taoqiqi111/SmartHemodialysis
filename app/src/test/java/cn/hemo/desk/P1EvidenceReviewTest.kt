package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class P1EvidenceReviewTest {
    private val src=P1Source("L1","测试来源","https://example.org","2026-01-01","This is a synthetic evidence passage for validation.")
    @Test fun verifiesExactCitation(){
        val raw="""{"claims":[{"statement":"合成摘要","citations":[{"sourceId":"L1","quote":"synthetic evidence passage"}]}],"limitations":["合成测试"]}"""
        assertEquals("L1",p1ValidateAnswer(raw,listOf(src)).claims.single().citations.single().sourceId)
    }
    @Test fun rejectsFabricatedQuoteOrSource(){
        listOf("L2" to "synthetic evidence passage","L1" to "fabricated citation text").forEach{(id,q)->
            val raw="""{"claims":[{"statement":"测试","citations":[{"sourceId":"$id","quote":"$q"}]}],"limitations":[]}"""
            assertTrue(runCatching{p1ValidateAnswer(raw,listOf(src))}.isFailure)
        }
    }
    @Test fun refusesUncitedClaims(){
        val raw="""{"claims":[{"statement":"测试","citations":[]}],"limitations":[]}"""
        assertTrue(runCatching{p1ValidateAnswer(raw,listOf(src))}.isFailure)
    }
    @Test fun patientIsolationAndVerification(){
        val p=Patient(code="A",name="合成甲")
        val other=Patient(code="B",name="合成乙")
        fun lab(owner:String,date:String,verified:Boolean,value:String,unit:String="g/L")=Record(owner=owner,kind="化验",title="合成化验",date=date,group="透析前",rows=listOf(ResultRow("Hb",value,unit)),labMetadata=LabMetadata(verified=verified,specimen="血液",method="合成方法",institution="合成机构"))
        val d=Desk(listOf(p,other),listOf(lab(p.id,"2026-01-01",true,"100"),lab(p.id,"2026-01-02",true,"105"),lab(p.id,"2026-01-03",false,"999"),lab(other.id,"2026-01-04",true,"999"),lab(p.id,"2026-01-05",true,"10","g/dL")))
        val r=p1PatientReview(d,p,LocalDate.parse("2026-01-06"))
        assertEquals(1,r.unverifiedCount)
        assertEquals(2,r.labs.size)
        assertEquals(5.0,r.labs.first{it.points.first().row.unit=="g/L"}.delta!!,0.001)
        assertTrue(r.labs.all{g->g.points.all{it.record.owner==p.id&&it.record.labMetadata.verified}})
    }
    @Test fun noDeltaWhenMetadataMissing(){
        val p=Patient(code="A",name="合成甲")
        val a=Record(owner=p.id,kind="化验",title="合成",date="2026-01-01",rows=listOf(ResultRow("Hb","100","g/L")),labMetadata=LabMetadata(verified=true))
        val b=a.copy(id="B",date="2026-01-02",rows=listOf(ResultRow("Hb","105","g/L")))
        assertNull(p1PatientReview(Desk(listOf(p),listOf(a,b)),p,LocalDate.parse("2026-01-03")).labs.single().delta)
    }
    @Test fun localRetrievalNeverIncludesPatientOrArchivedRecords(){
        val p=Record(owner="patient",kind="症状",title="腹痛",notes="腹痛")
        val public=Record(owner="",kind="资料",title="腹痛",notes="腹痛研究合成原文")
        val archived=public.copy(id="archived",done=true)
        assertEquals(listOf(public.id),p1LocalSources(listOf(p,public,archived),"腹痛").map{it.recordId}.distinct())
    }

    @Test fun rejectsProductIdentifierConflict(){
        val med=Record(owner="A",kind="用药",title="合成",medication=MedicationPlan(approvalNumber="TEST-01"))
        val doc=Record(owner="",kind="资料",title="合成说明书",documentInfo=DocumentInfo(approvalNumber="TEST-02"))
        assertTrue(p1LabelMatch(med,doc).contains("冲突"))
        assertTrue(p1LabelMatch(med,doc.copy(documentInfo=DocumentInfo(approvalNumber="TEST-01"))).contains("相符"))
    }
    @Test fun fingerprintChangesWithVersionOrText(){
        assertNotEquals(p1EvidenceFingerprint(src),p1EvidenceFingerprint(src.copy(version="2")))
        assertNotEquals(p1EvidenceFingerprint(src),p1EvidenceFingerprint(src.copy(text=src.text+" updated")))
    }
    @Test fun temporalAssociationIsPatientScoped(){
        val symptom=Record(owner="A",kind="症状",title="合成",date="2026-01-10")
        val same=Record(owner="A",kind="化验",title="合成",date="2026-01-12",labMetadata=LabMetadata(verified=true))
        val other=same.copy(id="other",owner="B")
        val stale=same.copy(id="stale",date="2025-12-01")
        val unverified=same.copy(id="unverified",labMetadata=LabMetadata(verified=false))
        assertEquals(listOf(same.id),p1TemporalContext(listOf(same,other,stale,unverified),symptom).nearbyLabs.map{it.id})
    }

    @Test fun generatedSummaryNeverEntersEvidenceRetrieval(){
        val answer=P1Answer(listOf(P1Claim("合成摘要",listOf(P1Citation("L1","synthetic evidence passage")))),emptyList())
        val r=p1BuildArchive("synthetic evidence",listOf(src),answer,emptyMap(),"2026-01-01")
        assertEquals(P1_SUMMARY_GROUP,r.group)
        assertTrue(r.notes.contains(p1EvidenceFingerprint(src)))
        assertTrue(p1LocalSources(listOf(r),"synthetic evidence").isEmpty())
    }
    @Test fun manualCertaintyRequiresReviewerAndReason(){
        val a=P1Answer(emptyList(),listOf("证据不足"))
        assertTrue(runCatching{p1BuildArchive("synthetic",listOf(src),a,mapOf("L1" to P1EvidenceAssessment(certainty="高")))}.isFailure)
    }
}
