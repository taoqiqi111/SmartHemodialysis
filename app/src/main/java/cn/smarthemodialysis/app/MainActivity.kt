package cn.smarthemodialysis.app

import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import cn.smarthemodialysis.data.EncryptedStore
import cn.smarthemodialysis.data.Workspace
import kotlinx.coroutines.*

internal data class Transfer(val uri: Uri, val restore: Boolean)

class MainActivity : ComponentActivity() {
    private var session by mutableStateOf<Workspace?>(null)
    private var pending by mutableStateOf<Transfer?>(null)
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        pending = it?.let { uri -> Transfer(uri, false) }
    }
    private val restore = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        pending = it?.let { uri -> Transfer(uri, true) }
    }
    private val timer = Handler(Looper.getMainLooper())
    private val timeout = Runnable { lock() }
    private var generation = 0
    private var opening by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var attempts = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setContent {
            MaterialTheme(colorScheme = palette) {
                val workspace = session
                if (workspace == null) {
                    Unlock(EncryptedStore.exists(this), opening, error, ::open)
                } else {
                    key(workspace) {
                        Workbench(workspace, ::lock) { read ->
                            if (read) restore.launch(arrayOf("*/*"))
                            else export.launch("SYNTH-workspace.shd")
                        }
                        pending?.let { TransferDialog(workspace, it) { pending = null } }
                    }
                }
            }
        }
    }

    private fun open(pin: CharArray, create: Boolean) {
        if (opening) return
        opening = true
        error = null
        val request = generation
        lifecycleScope.launch {
            try {
                if (attempts >= 3) delay(5_000)
                if (generation != request) return@launch
                val result = withContext(Dispatchers.IO + NonCancellable) {
                    EncryptedStore.open(applicationContext, pin, create)
                }
                if (request == generation && !isDestroyed) {
                    attempts = 0
                    session = result
                    onUserInteraction()
                } else withContext(Dispatchers.IO + NonCancellable) { result.close() }
            } catch (e: Exception) {
                attempts++
                error = "解锁失败，请核对 PIN 和设备密钥后重试。原库未被重置。"
            } finally {
                pin.fill(' ')
                opening = false
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        timer.removeCallbacks(timeout)
        if (session != null) timer.postDelayed(timeout, 5 * 60_000L)
    }

    private fun lock() {
        generation++
        timer.removeCallbacks(timeout)
        val old = session ?: return
        old.revoke()
        session = null
        lifecycleScope.launch(Dispatchers.IO + NonCancellable) { old.close() }
    }

    override fun onStop() {
        lock()
        super.onStop()
    }
}

internal val palette = lightColorScheme(
    primary = Color(0xFF005C76), onPrimary = Color.White,
    primaryContainer = Color(0xFFD7EEF3), onPrimaryContainer = Color(0xFF003544), secondary = Color(0xFF006B60),
    secondaryContainer = Color(0xFFD7EEF3), onSecondaryContainer = Color(0xFF004D63),
    background = Color(0xFFF5F7FA), surface = Color.White, onSurface = Color(0xFF132E47),
    onBackground = Color(0xFF132E47), onSurfaceVariant = Color(0xFF496176),
    outline = Color(0xFF71879C), outlineVariant = Color(0xFFDCE6EF),
)

@Composable
internal fun Secret(label: String, value: String, pin: Boolean = false, update: (String) -> Unit) {
    OutlinedTextField(
        value, { if (it.length <= (if (pin) 16 else 128)) update(it) },
        label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = if (pin) KeyboardType.NumberPassword else KeyboardType.Password),
    )
}

@Composable
private fun Unlock(createDisabled: Boolean, busy: Boolean, error: String?, submit: (CharArray, Boolean) -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val create = !createDisabled
    Surface(color = palette.background, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Image(painterResource(R.drawable.ic_drop), null, Modifier.size(64.dp))
            Spacer(Modifier.height(16.dp))
            Text("智慧血透", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("SmartHemodialysis  ·  ${BuildConfig.VERSION_NAME}", color = palette.onSurfaceVariant)
            Spacer(Modifier.height(32.dp))
            Card(Modifier.widthIn(max = 440.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (create) "创建加密工作区" else "解锁工作区", style = MaterialTheme.typography.titleLarge)
                    Text("仅限合成数据测试，禁止用于真实诊疗", color = palette.error)
                    if (create) Text("设置 6–16 位数字 PIN，至少包含 3 种数字。遗忘后只能依靠独立加密备份恢复。")
                    Secret("应用 PIN", pin, true) { pin = it }
                    if (create) Secret("再次输入 PIN", confirm, true) { confirm = it }
                    if (error != null) Text(error, color = palette.error)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Button(
                        onClick = {
                            submit(pin.toCharArray(), create)
                            pin = ""
                            confirm = ""
                        },
                        enabled = !busy && pin.matches(Regex("[0-9]{6,16}")) && pin.toSet().size >= 3 &&
                            (!create || pin == confirm),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(if (create) "创建并进入" else "解锁") }
                }
            }
        }
    }
}
