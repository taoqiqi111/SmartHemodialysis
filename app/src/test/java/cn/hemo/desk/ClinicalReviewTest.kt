package cn.hemo.desk
import org.junit.Test
import org.junit.Assert.*

class ClinicalReviewTest{
    @Test fun evidenceUsesOnlyLibraryAndExactOffsets(){
        val r=Record(owner="",kind="资料",title="透析文献",notes="透析中低血压。腹痛需要鉴别。")
        val hits=findEvidence(listOf(r.copy(id=uid(),owner="private",kind="症状"),r,r.copy(id=uid(),done=true)),"abdominal pain")
        assertTrue(hits.isNotEmpty())
        assertTrue(hits.all{it.record.id==r.id&&it.record.notes.substring(it.start,it.end)==it.text})
    }
    @Test fun patientScope(){
        val d=example()
        val ctx=patientContext(d,d.people.first().id)!!
        assertTrue(ctx.records.all{it.owner==ctx.patient.id})
        assertNull(patientContext(d,"missing"))
    }
    @Test fun wrongUnitsAndBoundedValuesAreNotAccepted(){
        val med=Record(owner="P",kind="用药",title="阿托伐他汀")
        val lab=Record(owner="P",kind="化验",title="L",rows=listOf(ResultRow("ALT","168","mg/dL"),ResultRow("AST",">120","U/L")))
        val alerts=evaluateMedicationSafety(listOf(med,lab))
        assertTrue(alerts.any{it.level==AlertLevel.INFO})
        assertFalse(alerts.any{it.level==AlertLevel.HIGH})
    }
    @Test fun editedMedicationReplacesOldValue(){
        val med=Record(owner="P",kind="用药",title="阿托伐他汀")
        val lab=Record(owner="P",kind="化验",title="L",rows=listOf(ResultRow("ALT","168","U/L")))
        assertFalse(evaluateMedicationSafety(listOf(med,lab),med.copy(title="其他药")).any{it.drug.contains("他汀")})
    }
    @Test fun recheckUsesMedicationDate(){
        assertEquals("2026-12-28",targetDateAfter(7,"2026-12-21"))
    }
}
