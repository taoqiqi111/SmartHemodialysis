package cn.hemo.desk

import org.junit.Assert.*
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class PublicDrugDataTest{
    @Test fun csvQuotedAndCanonicalPair(){
        val body="DDInterID_A,Drug_A,DDInterID_B,Drug_B,Level\nDDInter20,\"Synthetic, A\",DDInter10,Synthetic B,Major\n"
        val rows=mutableListOf<DdiRow>()
        assertEquals(1,readDdiRows(body.toByteArray()){rows.add(it)})
        assertEquals("DDINTER10",rows.single().idA)
        assertEquals("Synthetic, A",rows.single().nameB)
        assertEquals("major",rows.single().level)
    }
    @Test fun malformedDataRejected(){
        assertTrue(runCatching{readDdiRows("x,y\n1,2".toByteArray()){} }.isFailure)
        assertTrue(runCatching{readDdiRows("DDInterID_A,Drug_A,DDInterID_B,Drug_B,Level\nDDInter1,A,DDInter2,B,safe".toByteArray()){} }.isFailure)
        assertEquals(listOf("a","b\"c"),csvCells("a,\"b\"\"c\""))
    }
    @Test fun rxProductsRetainIdentity(){
        val data=Json.parseToJsonElement("""{"drugGroup":{"conceptGroup":[{"tty":"SCD","conceptProperties":[{"rxcui":"123","name":"synthetic product","tty":"SCD"}]},{"tty":"SBD"}]}}""").jsonObject
        assertEquals(listOf(RxProduct("123","synthetic product","SCD")),parseRxProducts(data))
    }
    @Test fun labelVersionAndSections(){
        val data=Json.parseToJsonElement("""{"results":[{"id":"test-12345","set_id":"set-a","version":"4","effective_time":"20261201","openfda":{"generic_name":["TEST"],"manufacturer_name":["SYNTHETIC"]},"drug_interactions":["test text"],"pharmacokinetics":["test PK"]}]}""").jsonObject
        val x=parsePublicDrugLabels(data).single()
        assertEquals("4",x.version)
        assertEquals("SYNTHETIC",x.manufacturer)
        assertEquals(2,x.sections.size)
        assertTrue(x.toRecord().notes.contains("药物相互作用"))
        assertEquals("fda-test-12345",x.toRecord().id)
    }
    @Test fun conservativeMapping(){
        val x=Record(owner="P",kind="用药",title="立普妥")
        assertEquals("atorvastatin",ddiLookupName(x))
        assertEquals("",ddiLookupName(x.copy(title="不明商品名")))
        assertEquals("",ddiLookupName(x.copy(medication=MedicationPlan(ingredient="cinacalcet"))))
        assertEquals("example",ddiLookupName(x.copy(title="不明商品名",medication=MedicationPlan(ingredient="example"))))
    }
}
