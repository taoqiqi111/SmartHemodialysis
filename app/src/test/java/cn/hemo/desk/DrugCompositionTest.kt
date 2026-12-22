package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class DrugCompositionTest{
    private fun med(name:String,plan:MedicationPlan=MedicationPlan())=Record(owner="P",kind="用药",title=name,medication=plan)
    @Test fun exactChineseCombo(){
        val c=exactComposition("倍博特")!!
        assertEquals(setOf("valsartan","amlodipine"),c.ingredients.map{it.english}.toSet())
        assertNull(exactComposition("倍博特其他药"))
        assertFalse(resolveIngredients(med("倍博特")).complete)
        assertTrue(resolveIngredients(med("倍博特",MedicationPlan(composition=c.copy(name="倍博特",confirmed=true)))).complete)
    }
    @Test fun compoundDuplicateAndInteraction(){
        val a=med("倍博特")
        val b=med("氨氯地平")
        val c=med("辛伐他汀")
        assertEquals(listOf("amlodipine"),pairFindings(listOf(a,b)).single().sharedIngredients)
        assertTrue(pairFindings(listOf(a,c)).single().rules.any{it.code=="INT-05"})
        assertNull(reviewDose(null,a.copy(medication=MedicationPlan(dose="10",frequency="每日1次")),emptyList()).dailyMg)
    }
    @Test fun conflictIsNotResolved(){
        assertTrue(resolveIngredients(med("倍博特",MedicationPlan(ingredient="amlodipine"))).ids.isEmpty())
        assertNull(reviewDose(null,med("倍博特",MedicationPlan(ingredient="amlodipine",dose="10",frequency="每日1次")),emptyList()).dailyMg)
        val c=exactComposition("倍博特")!!.copy(name="立普妥",confirmed=true)
        assertTrue(resolveIngredients(med("立普妥",MedicationPlan(composition=c))).ids.isEmpty())
    }
    @Test fun csvAndAmbiguity(){
        val header="product_name,aliases,ingredient_en,ingredient_zh,source_url,version,product_id,manufacturer\n"
        val csv=header+"合成产品,别名,amlodipine,氨氯地平,https://example.org,v1,1,测试\n合成产品,别名,valsartan,缬沙坦,https://example.org,v1,1,测试\n"
        val c=parseMappingCsv(csv.toByteArray()).single()
        assertEquals(2,c.ingredients.size)
        assertNull(exactComposition("别名",listOf(c,c.copy(ingredients=listOf(ActiveIngredient("losartan"))))))
        assertTrue(runCatching{parseMappingCsv("invalid".toByteArray())}.isFailure)
    }
    @Test fun rxIngredientsOnlyIN(){
        val j=Json.parseToJsonElement("""{"relatedGroup":{"conceptGroup":[{"tty":"IN","conceptProperties":[{"rxcui":"1","name":"amlodipine"},{"rxcui":"2","name":"valsartan"}]},{"tty":"MIN","conceptProperties":[{"rxcui":"3","name":"amlodipine / valsartan"}]}]}}""").jsonObject
        assertEquals(listOf("amlodipine","valsartan"),parseRxIngredients(j).map{it.english})
    }
}
