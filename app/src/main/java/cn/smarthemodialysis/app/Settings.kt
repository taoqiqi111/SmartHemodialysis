package cn.smarthemodialysis.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.smarthemodialysis.data.Workspace
import cn.smarthemodialysis.domain.*
import kotlinx.coroutines.*

import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.flow.catch

private val channels = mapOf(
    Channel.GEMINI_4N to "PG Gemini 4N", Channel.GEMINI_4H to "PG Gemini 4H",
    Channel.GEMINI_HE to "PG Gemini HE", Channel.CLAUDE to "Kiro Claude",
    Channel.SILICON_FLOW to "硅基流动", Channel.OPENAI to "OpenAI（可选）", Channel.CUSTOM to "自定义",
)
private val tasks = mapOf(
    KnowledgeTask.PARSE_TEXT to "正文解析", KnowledgeTask.CLASSIFY to "分类与翻译",
    KnowledgeTask.INTERPRET_FIGURES to "图表解读", KnowledgeTask.EMBED to "向量化",
    KnowledgeTask.RERANK to "检索重排",
)

@Composable
internal fun ModelPreferences(ws: Workspace, knowledge: Boolean, models: () -> Unit) {
    val repo = ws.settings
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val config by remember(retry) {
        repo.configuration.catch { message = "读取失败，请重试" }
    }.collectAsStateWithLifecycle(null)
    var channel by remember { mutableStateOf(Channel.GEMINI_4N) }
    var id by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf<LocalModel?>(null) }
    fun change(action: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            message = try { action() } catch (_: Exception) { "保存失败，请重试" }
            busy = false
        }
    }
    Page {
        Heading(if (knowledge) "知识库任务分配" else "模型管理")
        Text("仅允许明确确认的 OpenAI 合成连接测试；患者资料外发仍禁止。其他模型仅保存本机偏好。", color = palette.onSurfaceVariant)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it, color = palette.primary) }
        val c = config
        if (c == null) {
            if (message != null) Button({ message = null; retry++ }) { Text("重试") }
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (knowledge) {
            Text("文章导入和检索尚未启用。可先为各任务选择候选模型。")
            if (c.models.isEmpty()) Button(models) { Text("添加候选模型") }
            else for ((task, label) in tasks) {
                Panel {
                    Heading(label)
                    var expanded by remember { mutableStateOf(false) }
                    val selected = c.assignments[task]
                    Box {
                        OutlinedButton({ expanded = true }, enabled = !busy) {
                            Text(selected?.let { "${channels[it.spec.channel]} · ${it.spec.modelId}" } ?: "选择模型")
                        }
                        DropdownMenu(expanded, { expanded = false }) {
                            for (option in c.models + listOf(null)) {
                                DropdownMenuItem(text = {
                                    Text(option?.let { "${channels[it.spec.channel]} · ${it.spec.modelId}" } ?: "取消分配")
                                }, onClick = {
                                    expanded = false
                                    change { repo.assign(task, option); "分配已保存" }
                                })
                            }
                        }
                    }
                }
            }
        } else {
            OpenAiProbePanel()
            Panel {
                Heading("添加候选模型")
                var expanded by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton({ expanded = true }) {
                        Text(channels.getValue(channel))
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded, { expanded = false }) {
                        channels.forEach { (key, label) ->
                            DropdownMenuItem({ Text(label) }, { channel = key; expanded = false })
                        }
                    }
                }
                OutlinedTextField(id, { id = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("模型 ID，禁止输入密钥") }, isError = id.isNotEmpty() && !ModelSpec.isValid(id))
                Button({
                    val spec = ModelSpec(channel, id)
                    change { if (repo.add(spec)) { id = ""; "已保存，可在知识库分配任务" } else "模型已存在" }
                }, enabled = !busy && ModelSpec.isValid(id)) { Text("保存模型") }
            }
            if (c.models.isEmpty()) Text("暂无候选模型")
            c.models.forEach { item ->
                Panel {
                    Heading(channels.getValue(item.spec.channel))
                    Text(item.spec.modelId)
                    TextButton({ remove = item }) { Text("删除模型") }
                }
            }
        }
    }
    remove?.let { item ->
        Confirm("删除模型？", "${item.spec.modelId} 的关联任务将同时解除分配。", "删除", { remove = null }) {
            remove = null
            change { repo.remove(item); "模型已删除" }
        }
    }
}

@Composable
internal fun Settings(transfer: (Boolean) -> Unit, lock: () -> Unit) {
    Page {
        Panel {
            Heading("隐私与安全")
            Text("应用退到后台或 5 分钟无操作时锁定。请先保存正在编辑的档案。")
            Text("合成数据专用库 · 禁止患者资料外发 · HTTPS 合成接口测试")
            Button(lock) { Text("立即锁定") }
        }
        Panel {
            Heading("加密备份与恢复")
            Text("仅选择受信任的本地位置。选择文件后需重新解锁，再输入独立备份口令。恢复将替换本机所有合成档案和模型设置，建议先备份。")
            OutlinedButton({ transfer(false) }) { Text("创建加密备份") }
            OutlinedButton({ transfer(true) }) { Text("从备份恢复") }
        }
        Text("智慧血透  ${BuildConfig.VERSION_NAME}   ·   P0-1", color = palette.onSurfaceVariant)
    }
}

private fun InputStream.readArchive(): ByteArray {
    val buffer = ByteArray(8192)
    val bytes = ByteArrayOutputStream()
    while (true) {
        val count = read(buffer)
        if (count == -1) return bytes.toByteArray()
        require(count > 0 && bytes.size() + count <= ArchiveCipher.LIMIT)
        bytes.write(buffer, 0, count)
    }
}

@Composable
internal fun TransferDialog(ws: Workspace, transfer: Transfer, dismiss: () -> Unit) {
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val read = transfer.restore
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    AlertDialog(
        onDismissRequest = { if (!busy) dismiss() },
        title = { Text(if (read) "恢复合成工作区" else "导出加密备份") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    done -> Text(if (read) "工作区已恢复" else "已写入并校验备份")
                    busy -> LinearProgressIndicator()
                    else -> {
                        if (read) Text("将替换全部现有档案和模型设置，不合并。", color = palette.error)
                        Text("独立口令 12–128 位，至少 6 种不同字符。请勿与 PIN 共用。")
                        Secret("备份口令", pass) { pass = it }
                        if (!read) Secret("再次输入口令", again) { again = it }
                        if (error) Text(if (read) "恢复失败，请检查口令、格式和文件完整性。"
                            else "写入或校验失败，请检查文件权限与空间。", color = palette.error)
                    }
                }
            }
        },
        dismissButton = { if (!busy && !done) TextButton(dismiss) { Text("取消") } },
        confirmButton = {
            if (done) TextButton(dismiss) { Text("完成") }
            else TextButton(
                enabled = !busy && pass.length >= 12 && pass.toSet().size >= 6 && (read || pass == again),
                onClick = {
                    busy = true
                    val key = pass.toCharArray()
                    pass = ""
                    again = ""
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                val uri = transfer.uri
                                require(uri.scheme == "content")
                                fun load() = checkNotNull(resolver.openInputStream(uri)).use { it.readArchive() }
                                if (read) ws.restore(load(), key)
                                else {
                                    val blob = ws.backup(key)
                                    var success = false
                                    try {
                                        checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(blob) }
                                        check(load().contentEquals(blob))
                                        success = true
                                    } finally { ws.recordExport(success) }
                                }
                            }
                            done = true
                        } catch (_: Exception) { error = true }
                        finally { key.fill(' '); busy = false }
                    }
                },
            ) { Text(if (read) "确认替换" else "确认导出") }
        },
    )
}
