package cn.hemo.desk

import org.junit.Test
import org.junit.Assert.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

class DeskTest {
    @Test fun uniqueNumber(){
        val d=example()
        assertTrue(runCatching{d.upsert(d.people[0].copy(id=uid()))}.isFailure)
    }
    @Test fun ownerScope(){
        val d=example()
        val r=d.records.first()
        assertFalse(d.forPerson(d.people[1].id).contains(r))
        assertTrue(runCatching{d.save(r.copy(owner=d.people[1].id))}.isFailure)
    }
    @Test fun invalidRow(){
        assertTrue(runCatching{parseLabs("Hb 100")}.isFailure)
        assertTrue(runCatching{parseLabs("Hb 10..0 g/L")}.isFailure)
        assertEquals("<0.10",parseLabs("K <0.10 mmol/L").single().value)
    }
    @Test fun recognize(){
        assertEquals("Hb 102 g/L",suggestions("text\nHb 102 g/L\n12"))
    }
    @Test fun dedup(){
        val d=example()
        val r=d.records.last()
        assertTrue(runCatching{d.save(r.copy(id=uid()))}.isFailure)
        assertEquals(d.records.size+1,d.save(r.copy(id=uid(),group="透析后")).records.size)
    }
    @Test fun pages(){
        assertEquals("a\nb\nc\nd",combinePages(listOf("a\nb\nc","b\nc\nd")))
    }
    @Test fun roundTrip(){
        val d=example()
        assertEquals(d,Json.decodeFromString<Desk>(Json.encodeToString(d)))
    }
    @Test fun searchScope(){
        val d=example()
        assertTrue(excerpts(d.records,"透析").isEmpty())
    }
    @Test fun separateUnits(){
        val set=listOf("g/L","g/dL").map{Record(owner="A",kind="化验",title="T",rows=listOf(ResultRow("Hb","100",it)))}
        val csv=asCsv(set)
        assertEquals(2,csv.lines().count{it.contains("Hb")})
    }
    @Test fun escapeCsv(){
        val csv=asCsv(listOf(Record(owner="A",kind="化验",title="T",rows=listOf(ResultRow("=cmd","100","unit")))))
        assertTrue(csv.contains("'=cmd"))
    }
}
