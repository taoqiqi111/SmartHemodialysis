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

import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.testTag
import cn.smarthemodialysis.domain.Field.*

private val sections = listOf(
    "身份与体格" to Field.entries.take(7),
    "透析资料" to Field.entries.subList(7, 14),
    "病史与用药" to Field.entries.drop(14),
)

@Composable
internal fun Editor(repo: PatientRepository, previous: Patient?, cancel: () -> Unit, saved: (Patient) -> Unit) {
    val scope = rememberCoroutineScope()
    val input = remember {
        mutableStateMapOf<Field, String>().apply {
            putAll(previous?.profile?.values ?: mapOf(NAME to "SYNTH-", NUMBER to "SYNTH-", FACILITY to "SYNTH-"))
        }
    }
    var error by remember { mutableStateOf<String?>(null) }
    var matches by remember { mutableStateOf<List<Summary>>(emptyList()) }
    var discard by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    fun save(confirmed: Set<String> = emptySet()) {
        if (saving) return
        val profile = Profile(input.mapValues { it.value.trim() }.filterValues { it.isNotEmpty() })
        matches = emptyList()
        saving = true
        scope.launch {
            try {
                saved(repo.save(previous, profile, confirmed))
            } catch (e: SameName) {
                matches = e.matches
            } catch (e: Conflict) {
                error = e.reason
            } catch (_: Exception) {
                error = "保存失败，请检查存储空间并重试"
            } finally { saving = false }
        }
    }
    BackHandler { if (!saving) discard = true }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("仅填写虚构资料。编号、姓名和机构必须以 SYNTH- 开头。未知请留空，锁定后未保存内容会清除。") }
            for ((title, fields) in sections) {
                item { Heading(title) }
                items(fields, key = { it.name }) { field ->
                    OutlinedTextField(input[field].orEmpty(), { if (it.length <= 300) input[field] = it },
                        Modifier.fillMaxWidth().testTag(field.name), label = { Text(field.title) },
                        singleLine = true, enabled = !saving)
                }
            }
        }
        Surface(shadowElevation = 4.dp) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ discard = true }, enabled = !saving) { Text("取消") }
                Button({ save() }, enabled = !saving) { Text(if (saving) "保存中…" else "保存档案") }
            }
        }
    }
    if (discard) Confirm("放弃修改？", "返回后本次填写的内容将被清除。", "放弃", { discard = false }, cancel)
    error?.let {
        AlertDialog({ error = null }, title = { Text("未保存") }, text = { Text(it) },
            confirmButton = { TextButton({ error = null }) { Text("返回检查") } })
    }
    if (matches.isNotEmpty()) {
        Confirm("发现同名档案", matches.joinToString("\n") {
            "${it.facility} · ${it.number} · " + if (it.archived) "已归档" else "在管"
        } + "\n核对机构和编号。确认是不同患者后才可单独保存，系统不会合并。",
            "确为不同患者", { matches = emptyList() }) { save(matches.map { it.id }.toSet()) }
    }
}

@Composable
internal fun Details(repo: PatientRepository, patient: Patient, edit: () -> Unit, changed: (Patient) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val action = if (patient.archived) "恢复档案" else "归档"
    val p = patient.profile
    Page {
        Panel {
            Heading(if (patient.archived) "已归档" else "在管患者")
            Text("透析龄  ${p.dialysisDuration()}    ·    年龄  ${p.approximateAge()?.let { "约 $it 岁" } ?: "未知"}")
            Text("版本 ${patient.version}  ·  用药与处方仅为病史摘要，不能执行", color = palette.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!patient.archived) Button(edit, enabled = !saving) { Text("编辑档案") }
                OutlinedButton({ confirm = true }, enabled = !saving) { Text(action) }
            }
            if (error != null) Text(error!!, color = palette.error)
        }
        sections.forEach { (title, fields) ->
            Panel {
                Heading(title)
                fields.forEach { field ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(field.title.substringBefore(" · YYYY").removeSuffix(" *"),
                            Modifier.weight(0.42f), color = palette.onSurfaceVariant)
                        Text(p.values[field] ?: "未知", Modifier.weight(0.58f))
                    }
                }
            }
        }
    }
    if (confirm) Confirm("确认$action？", "${p.name} · ${p.facility} · ${p.number}\n历史版本会保留。",
        action, { confirm = false }) {
        confirm = false
        saving = true
        scope.launch {
            try { changed(repo.archive(patient, !patient.archived)); error = null }
            catch (_: Exception) { error = "操作失败，请重新打开档案后重试" }
            finally { saving = false }
        }
    }
}
