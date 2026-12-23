package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test

class DialysisCareTest{
    @Test fun rateUsesActualTimeAndPostWeight(){
        val m=sessionMath(TreatmentSession(actualMinutes="240",preKg="62",postKg="60",machineUfMl="2400"))
        assertEquals(2.0,m.weightLossKg!!,0.001)
        assertEquals(2000.0/240.0,m.weightBasedUfr!!,0.001)
        assertEquals(10.0,m.machineUfr!!,0.001)
        assertNull(sessionMath(TreatmentSession(actualMinutes="0",preKg="62",postKg="60")).weightBasedUfr)
    }
    @Test fun invalidVitalsRejected(){
        assertTrue(runCatching{validateSession(TreatmentSession(actualMinutes="120",vitals=listOf(VitalPoint("121"))))}.isFailure)
        assertTrue(runCatching{validateSession(TreatmentSession(vitals=listOf(VitalPoint("10"),VitalPoint("10"))))}.isFailure)
        assertTrue(runCatching{validateSession(TreatmentSession(endedEarly=true))}.isFailure)
    }
    @Test fun followupOnlyComparableAndVerified(){
        val a=Record(owner="P",kind="化验",title="baseline",date="2026-12-01",group="透析前",rows=listOf(ResultRow("Hb","100","g/L")),labMetadata=LabMetadata(verified=true,specimen="全血",method="A"))
        val b=a.copy(id=uid(),date="2026-12-20",rows=listOf(ResultRow("Hb","105","g/L")))
        assertEquals("5 g/L",followupDeltas(a,b).single().delta)
        assertTrue(followupDeltas(a,b.copy(owner="Q")).isEmpty())
        assertTrue(followupDeltas(a,b.copy(labMetadata=b.labMetadata.copy(method=""))).isEmpty())
        assertTrue(followupDeltas(a,b.copy(labMetadata=b.labMetadata.copy(verified=false))).isEmpty())
        assertTrue(followupDeltas(a,b.copy(rows=listOf(ResultRow("Hb",">105","g/L")))).isEmpty())
    }
    @Test fun linksCannotCrossPatients(){
        val a=Record(owner="P",kind="透析处方",title="plan",treatmentPrescription=TreatmentPrescription())
        val b=Record(owner="Q",kind="透析",title="session",treatmentSession=TreatmentSession(prescriptionId=a.id))
        assertTrue(runCatching{validateCareRecord(b,listOf(a))}.isFailure)
        assertTrue(runCatching{validateCareRecord(b.copy(owner="P"),listOf(a))}.isSuccess)
    }
    @Test fun adequacyRequiresCompleteInputs(){
        val s=TreatmentSession(actualMinutes="240",preKg="60",postKg="58",machineUfMl="2000",preBun="24",postBun="8",bunUnit="mmol/L")
        val a=dialysisAdequacy(s)
        assertEquals(66.666,a.urrPercent!!,0.01)
        assertTrue(a.spKtV!!>1.0)
        assertNull(dialysisAdequacy(s.copy(machineUfMl="")).spKtV)
        assertNull(dialysisAdequacy(s.copy(postBun="30")).urrPercent)
    }
    @Test fun followupAutoMatchRequiresVerifiedComparableLab(){
        val before=Record(owner="P",kind="化验",title="baseline",date="2026-11-01",group="透析前",rows=listOf(ResultRow("血钾","4.5","mmol/L")),labMetadata=LabMetadata(verified=true,specimen="血清",method="ISE"))
        val after=before.copy(id=uid(),title="follow-up",date="2026-12-01")
        val found=autoMatchFollowup(listOf(before,after),"P","复查血钾","2026-11-15")
        assertEquals(before.id,found.baseline?.id);assertEquals(after.id,found.result?.id)
        assertNull(autoMatchFollowup(listOf(before,after.copy(labMetadata=after.labMetadata.copy(method=""))),"P","复查血钾","2026-11-15").result)
    }
    @Test fun cohortCountsDoNotIncludeArchived(){
        val p=Patient(code="P",name="Synthetic")
        val q=Patient(code="Q",name="Archived",archived=true)
        val d=Desk(people=listOf(p,q),records=listOf(Record(owner=p.id,kind="透析",title="session",treatmentSession=TreatmentSession()),Record(owner=q.id,kind="透析",title="session",treatmentSession=TreatmentSession())))
        val rows=cohortRows(d,today(),today())
        assertEquals(1,rows.size)
        assertEquals(1,rows.single().sessions)
    }
}
