package cn.smarthemodialysis.app
import cn.smarthemodialysis.domain.Summary
import org.junit.Assert.assertEquals
import org.junit.Test

class DirectoryFilterTest {
    @Test fun archivedAndSearchNeverMix() {
        val a = Summary("SYNTH-A", "SYNTH-01", "SYNTH-甲", "SYNTH-X", null, false)
        val b = a.copy(id = "SYNTH-B", facility = "SYNTH-Y", archived = true)
        assertEquals(listOf(a), filterDirectory(listOf(a,b), "  synth-x ", false))
        assertEquals(emptyList<Summary>(), filterDirectory(listOf(a,b), "synth-y", false))
        assertEquals(listOf(b), filterDirectory(listOf(a,b), "synth-y", true))
        assertEquals(emptyList<Summary>(), filterDirectory(listOf(a,b), "晚班", true))
    }
}
