package cn.smarthemodialysis.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.smarthemodialysis.data.EncryptedStore
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Run on a clean, disposable emulator. Does not clear any installed workspaces. */
@RunWith(AndroidJUnit4::class)
class OfflineFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun awaitText(text: String) {
        compose.waitUntil(120_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun encryptedOfflineLifecycle() {
        val app = compose.activity.applicationContext
        assertFalse("Requires clean test installation", EncryptedStore.exists(app))
        assertEquals(PackageManager.PERMISSION_DENIED, app.checkSelfPermission(Manifest.permission.INTERNET))
        val pin = "29813746"
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement(pin)
        fields[1].performTextReplacement(pin)
        compose.onNodeWithText("创建并进入").performClick()
        awaitText("新建档案")
        compose.onNodeWithText("新建档案").performClick()
        for ((key, value) in mapOf("NUMBER" to "SYNTH-01", "NAME" to "SYNTH-ALPHA", "FACILITY" to "SYNTH-X")) {
            compose.onNodeWithTag(key).performTextReplacement(value)
        }
        compose.onNodeWithText("保存档案").performClick()
        awaitText("编辑档案")
        compose.onNodeWithText("归档").performClick()
        compose.onNodeWithText("确认归档？").assertExists()
        compose.onAllNodesWithText("归档").onLast().performClick()
        awaitText("恢复档案")
        compose.onNodeWithContentDescription("立即锁定").performClick()
        awaitText("解锁")
        val db = app.getDatabasePath(EncryptedStore.DATABASE)
        assertTrue(db.length() > 0)
        db.parentFile!!.listFiles()!!.filter { it.name.startsWith(db.name) }.forEach {
            val contents = it.readBytes().decodeToString()
            assertFalse(contents.startsWith("SQLite format 3"))
            assertFalse(contents.contains("SYNTH-ALPHA"))
        }
        fields[0].performTextReplacement(pin)
        compose.onNodeWithText("解锁").performClick()
        awaitText("全部患者")
        compose.onNodeWithText("全部患者").performClick()
        compose.onNodeWithText("归档").performClick()
        compose.onNodeWithText("SYNTH-ALPHA").performClick()
        awaitText("恢复档案")
        compose.onNodeWithText("恢复档案").performClick()
        compose.onAllNodesWithText("恢复档案").onLast().performClick()
        awaitText("编辑档案")
    }
}
