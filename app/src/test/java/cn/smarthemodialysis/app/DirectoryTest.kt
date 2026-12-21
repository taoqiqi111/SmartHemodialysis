package cn.smarthemodialysis.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import cn.smarthemodialysis.domain.Summary
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DirectoryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun filterAndOpenSameNameByStableId() {
        val patient = Summary("SYNTH-A", "SYNTH-01", "SYNTH-甲", "SYNTH-X", "早班", false)
        val other = patient.copy(id = "SYNTH-B", facility = "SYNTH-Y", archived = true)
        var opened: String? = null
        compose.setContent { Directory(listOf(patient, other), {}) { opened = it.id } }
        compose.onNodeWithText(patient.name).performClick()
        assertEquals(patient.id, opened)
        val search = compose.onNode(hasSetTextAction())
        search.performTextReplacement("synth-y")
        compose.onNodeWithText("没有符合条件的档案").assertExists()
        compose.onNodeWithText("归档").performClick()
        compose.onNodeWithText(patient.name).performClick()
        assertEquals(other.id, opened)
        search.performTextReplacement("晚班")
        compose.onNodeWithText(patient.name).assertDoesNotExist()
    }
}
