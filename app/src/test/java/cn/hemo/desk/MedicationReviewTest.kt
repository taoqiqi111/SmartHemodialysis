package cn.hemo.desk
import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json

class MedicationReviewTest{
    private fun med(name:String,owner:String="P",done:Boolean=false,plan:MedicationPlan=MedicationPlan())=Record(owner=owner,kind="用药",title=name,done=done,medication=plan)
    @Test fun aliasesAndDuplicate(){
        assertEquals("atorvastatin",identifyDrug("立普妥")?.id)
        assertEquals("atorvastatin",identifyDrug("阿托伐他汀钙片 20mg")?.id)
        assertNull(identifyDrug("阿托伐他汀与其他药物"))
        assertTrue(pairFindings(listOf(med("立普妥"),med("阿托伐他汀钙片"))).single().duplicate)
    }
    @Test fun pairOrderAndOwner(){
        val a=med("克拉霉素");val b=med("阿托伐他汀")
        assertEquals("INT-01",pairFindings(listOf(a,b)).single().rules.single().code)
        assertEquals("INT-01",pairFindings(listOf(b,a)).single().rules.single().code)
        assertTrue(pairFindings(listOf(a,b.copy(owner="Q"))).isEmpty())
        assertTrue(pairFindings(listOf(a,b.copy(done=true))).isEmpty())
        assertTrue(pairFindings(listOf(a,b),b.copy(title="未知药物")).single().rules.isEmpty())
    }
    @Test fun coverageNotSafety(){
        assertEquals("当前规则库未覆盖",pairFindings(listOf(med("氨氯地平"),med("利格列汀"))).single().status)
        assertFalse(pairFindings(listOf(med("未知药"),med("利格列汀"))).single().identified)
        assertNull(identifyMedication(med("立普妥",plan=MedicationPlan(ingredient="cinacalcet"))))
        assertNull(identifyDrug("低分子肝素 (LMWH)"))
    }
    @Test fun doseAndCombination(){
        val a=med("立普妥",plan=MedicationPlan(dose="0.04",unit="g",frequency="每日1次",route="口服",indication="调脂"))
        val p=Patient(code="P",name="合成测试",age="65")
        assertEquals(40.0,mgPerDay(a.medication)!!,0.001)
        assertNull(mgPerDay(a.medication.copy(unit="IU")))
        assertNull(mgPerDay(a.medication.copy(frequency="透析日")))
        assertTrue(reviewDose(p,a,listOf(med("克拉霉素"))).messages.any{it.contains("INT-01")&&it.contains("超过")})
        assertFalse(reviewDose(p,a,listOf(med("克拉霉素",done=true))).messages.any{it.contains("INT-01")})
    }
    @Test fun missingDataAndPriorRecords(){
        val a=med("西那卡塞")
        assertTrue(reviewDose(null,a,emptyList()).messages.any{it.contains("不满足")})
        assertTrue(labReviewLines(emptyList(),"Ca").single().contains("未录入"))
        val old=Json.decodeFromString<Record>("""{"owner":"P","kind":"用药","title":"立普妥"}""")
        assertEquals(MedicationPlan(),old.medication)
    }
    @Test fun allPairsAndSources(){
        val rows=listOf(med("辛伐他汀"),med("克拉霉素"),med("氨氯地平"))
        assertEquals(3,pairFindings(rows).size)
        assertEquals(2,pairFindings(rows).count{it.rules.isNotEmpty()})
        assertTrue(interactionRules.all{it.source.url.startsWith("https://dailymed.nlm.nih.gov/")})
        assertEquals(interactionRules.size,interactionRules.map{it.code}.distinct().size)
        assertTrue(evaluateMedicationSafety(rows).any{it.title.contains("INT-04")})
    }
}
