package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test

class P1MedicationTest{
    @Test fun gtinCheckDigitValidation(){
        assertEquals("4006381333931",normalizeDrugBarcode("4006381333931"))
        assertEquals("036000291452",normalizeDrugBarcode("036000291452"))
        assertEquals("09506000134352",normalizeDrugBarcode("(01)09506000134352"))
        assertNull(normalizeDrugBarcode("4006381333932"))
        assertNull(normalizeDrugBarcode("not-a-barcode"))
    }
    @Test fun medicationEditCreatesSnapshotOnlyForContentChanges(){
        val p=Patient(code="P-1",name="合成患者")
        val initial=Desk(people=listOf(p)).save(Record(owner=p.id,kind="用药",title="合成药",date="2026-01-01",medication=MedicationPlan(dose="10",unit="mg",frequency="每日1次")))
        val old=initial.records.single()
        val changed=initial.save(old.copy(medication=old.medication.copy(dose="20",changeReason="模拟调量")))
        val current=changed.records.single()
        assertEquals(2,current.medication.version)
        assertEquals(1,current.medication.history.size)
        assertEquals("10",current.medication.history.single().plan.dose)
        val stopped=changed.save(current.copy(done=true))
        assertEquals(2,stopped.records.single().medication.version)
        assertEquals(1,stopped.records.single().medication.history.size)
    }
    @Test fun compoundStrengthRequiresExplicitVerification(){
        val source="https://example.org/label"
        val unverified=DrugComposition("合成复方",listOf(ActiveIngredient("ingredient-a","成分甲",strength="10",unit="mg",basis="每片")),source)
        assertTrue(validComposition(unverified))
        assertFalse(unverified.ingredients.single().verified)
        val verified=unverified.copy(ingredients=listOf(unverified.ingredients.single().copy(verified=true)))
        assertTrue(validComposition(verified))
        assertFalse(validComposition(verified.copy(ingredients=listOf(verified.ingredients.single().copy(strength="10mg")))))
    }
}
