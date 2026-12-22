package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test

class PatientAiTest{
    private val p=Patient(code="SECRET-CODE-TEST",name="SECRET-NAME-TEST",age="60",clinical=ClinicalMemory(allergies="合成过敏"))
    private val other=Patient(code="OTHER-CODE",name="OTHER-NAME")
    private val med=Record(owner=p.id,kind="用药",title="倍博特",medication=MedicationPlan(dose="1",unit="片",frequency="每日1次"))
    private val lab=Record(owner=p.id,kind="化验",title="报告",rows=listOf(ResultRow("Hb","105","g/L","115–150","↓")),labMetadata=LabMetadata(reportedName=p.name,reportedId=p.code))
    private val doc=Record(owner="",kind="资料",title="合成公开资料",notes="血液透析与贫血。")
    private val d=Desk(people=listOf(p,other),records=listOf(med,lab,doc,Record(owner=other.id,kind="症状",title="OTHER-RECORD")))
    @Test fun scopedContextIncludesStructuredMedication(){
        val ctx=patientContext(d,p.id)!!
        val body=structuredClinicalSnapshot(ctx)
        assertTrue(body.contains("valsartan"))
        assertTrue(body.contains("amlodipine"))
        assertTrue(body.contains("每日1次"))
        assertTrue(body.contains("115–150"))
        assertFalse(body.contains(p.name))
        assertFalse(body.contains(p.code))
        assertFalse(body.contains("OTHER-RECORD"))
        assertFalse(body.contains("合成过敏"))
        assertTrue(structuredClinicalSnapshot(ctx,true).contains("合成过敏"))
    }
    @Test fun evidenceAndHistoryScoped(){
        val e=EvidencePassage(doc,0,doc.notes.length,doc.notes,1)
        val own=ClinicalTurn(owner=p.id,mode=clinicalModes.first(),question="OWN-QUESTION",prompt="OLD-PROMPT",answer="OWN-ANSWER",model="test")
        val foreign=own.copy(id=uid(),owner=other.id,question="OTHER-QUESTION")
        val req=prepareClinical(patientContext(d,p.id)!!,clinicalModes.first(),"贫血",listOf(e),listOf(foreign,own),false)
        assertTrue(req.prompt.contains("OWN-ANSWER"))
        assertFalse(req.prompt.contains("OTHER-QUESTION"))
        assertFalse(req.prompt.contains("OLD-PROMPT"))
        assertEquals("E1",req.evidence.single().ref)
        val audit=checkStudyCitations("相关 [E1] 及 [E99]",req.evidence)
        assertEquals(listOf("E1"),audit.recognized)
        assertEquals(listOf("E99"),audit.unknown)
    }
    @Test fun rejectsPrivateEvidenceAndHttp(){
        val e=EvidencePassage(doc.copy(owner=p.id),0,doc.notes.length,doc.notes,1)
        assertTrue(runCatching{prepareClinical(patientContext(d,p.id)!!,clinicalModes.first(),"问题",listOf(e),emptyList(),false)}.isFailure)
        assertFalse(studyEndpointAllowed(Channel(base="http://example.org/v1",model="test")))
        assertTrue(studyEndpointAllowed(Channel(base="https://example.org/v1",model="test")))
    }
    @Test fun savedOnlyToCurrentPatient(){
        val t=ClinicalTurn(owner=p.id,mode=clinicalModes.first(),question="Q",prompt="P",answer="A",model="test")
        assertEquals(listOf(t),saveClinicalTurn(d,t).clinicalTurns)
        assertTrue(runCatching{saveClinicalTurn(d,t.copy(owner="missing"))}.isFailure)
        assertTrue(saveClinicalTurn(d,t).records==d.records)
    }
}
