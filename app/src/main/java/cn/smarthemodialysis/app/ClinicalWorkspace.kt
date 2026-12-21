package cn.smarthemodialysis.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.smarthemodialysis.data.Workspace
import cn.smarthemodialysis.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

private enum class Destination(val label: String, val icon: ImageVector) {
    HOME("首页", Icons.Default.Home), PATIENTS("患者", Icons.Default.Person),
    AI("AI 助手", Icons.Default.Star), KNOWLEDGE("知识库", Icons.Default.Info),
    SETTINGS("设置", Icons.Default.Settings)
}

@Composable
internal fun Heading(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
}

@Composable
internal fun Confirm(title: String, body: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },
        text = { Text(body, Modifier.verticalScroll(rememberScrollState())) },
        dismissButton = { TextButton(dismiss) { Text("取消") } },
        confirmButton = { TextButton(confirm) { Text(action) } })
}

@Composable
internal fun Workbench(ws: Workspace, lock: () -> Unit, transfer: (Boolean) -> Unit) {
    var destination by remember { mutableStateOf(Destination.HOME) }
    var selected by remember { mutableStateOf<Patient?>(null) }
    var editing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var preferences by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val rows by remember(retry) { ws.directory.catch { failure = true } }.collectAsStateWithLifecycle(null)
    val root = !editing && selected == null && preferences == null
    fun back() {
        when {
            preferences != null -> preferences = null
            selected != null -> { selected = null; destination = Destination.PATIENTS }
            else -> destination = Destination.HOME
        }
    }
    fun create() { destination = Destination.PATIENTS; selected = null; editing = true }
    fun open(row: Summary) {
        if (loading) return
        loading = true
        scope.launch {
            try { selected = ws.load(row.id); destination = Destination.PATIENTS }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failure = true }
            finally { loading = false }
        }
    }
    BackHandler(!editing && !loading && (!root || destination != Destination.HOME)) { back() }
    Scaffold(topBar = {
        Column(Modifier.background(MaterialTheme.colorScheme.surface).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (!root && !editing) IconButton({ back() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
                Column(Modifier.weight(1f)) {
                    Text(when {
                        editing -> if (selected == null) "新建患者" else "编辑档案"
                        selected != null -> selected!!.profile.name
                        preferences == true -> "知识库任务分配"
                        preferences == false -> "模型管理"
                        destination == Destination.HOME -> "智慧血透"
                        else -> destination.label
                    }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(selected?.let { "${it.profile.facility} · ${it.profile.number}" } ?: "成人维持性血透 · 专科工作站",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(lock) { Icon(Icons.Default.Lock, "立即锁定") }
            }
            Surface(color = Color(0xFFFFE8C2)) {
                Text("开发测试版 · 仅限合成数据 · 禁止用于真实诊疗",
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    color = Color(0xFF713D00), style = MaterialTheme.typography.labelMedium)
            }
        }
    }, bottomBar = {
        if (root) NavigationBar {
            Destination.entries.forEach { item ->
                NavigationBarItem(destination == item, { destination = item },
                    { Icon(item.icon, null) }, enabled = !loading, label = { Text(item.label) })
            }
        }
    }) { insets ->
        Box(Modifier.padding(insets).imePadding().fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                val data = rows
                val patient = selected
                val pref = preferences
                when {
                    failure -> Page {
                        Heading("无法读取工作区")
                        Text("请重试或重新解锁，原档案未被清除。")
                        Button({ failure = false; retry++ }) { Text("重试") }
                    }
                    loading || data == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    editing -> Editor(ws, patient, { editing = false }) { selected = it; editing = false }
                    patient != null -> Details(ws, patient, { editing = true }) { selected = it }
                    pref != null -> ModelPreferences(ws, pref) { preferences = false }
                    destination == Destination.HOME -> Home(data, { destination = Destination.PATIENTS }, { create() }, ::open)
                    destination == Destination.PATIENTS -> Directory(data, { create() }, ::open)
                    destination == Destination.AI -> AssistantLanding { preferences = false }
                    destination == Destination.KNOWLEDGE -> KnowledgeLanding { preferences = true }
                    destination == Destination.SETTINGS -> Settings(transfer, lock)
                }
            }
        }
    }
}

@Composable
private fun Home(rows: List<Summary>, list: () -> Unit, create: () -> Unit, open: (Summary) -> Unit) {
    val active = rows.filterNot { it.archived }
    Page {
        Text("临床工作台", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("患者与待办集中管理", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CountCard("在管患者", active.size, Modifier.weight(1f))
            CountCard("已归档", rows.size - active.size, Modifier.weight(1f))
        }
        Button(create, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("新建档案")
        }
        OutlinedButton(list, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("全部患者") }
        Heading("近期档案")
        if (active.isEmpty()) Panel { Text("暂无在管患者。请建立全合成测试档案。") }
        else active.take(5).forEach { record -> Panel { PatientRow(record, open) } }
        Heading("业务模块")
        Status("资料核验", "P0-2 · 未启用", "化验照片、OCR、报告匹配及横向趋势待实现。")
        Status("风险与用药审核", "P0-3 / P0-4 · 未启用", "无已审核临床规则，当前不能评估患者风险。")
        Status("复查与打印", "P0-7 · 未启用", "尚无复查计划或生效用药指导单。")
    }
}

@Composable
private fun CountCard(label: String, count: Int, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(count.toString(), style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
private fun Status(title: String, stage: String, detail: String) {
    Panel {
        Heading(title)
        Text(stage, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(detail)
    }
}

@Composable
private fun AssistantLanding(configure: () -> Unit) {
    Page {
        Text("临床辅助与医学研究", style = MaterialTheme.typography.headlineSmall)
        Status("综合分析 / 症状鉴别 / 患者问答", "未启用 · P0-6",
            "当前没有可用的循证检索、模型能力验证或患者分析接口。不会生成诊断、剂量或处方。")
        Status("API 渠道", "OpenAI 合成测试 · P0-5 部分实现",
            "可管理候选模型 ID，并通过自有 HTTPS 服务测试 OpenAI；不上传患者资料。")
        Button(configure, Modifier.fillMaxWidth()) { Text("管理候选模型") }
        Text("紧急症状应依照临床急救流程处理，不等待 AI。")
    }
}

@Composable
private fun KnowledgeLanding(configure: () -> Unit) {
    Page {
        Text("医学知识库", style = MaterialTheme.typography.headlineSmall)
        Status("文献与指南", "未启用 · P0-5", "PDF、Word、原文索引和检索功能尚未实现。")
        Status("公众号文章与知识卡", "未启用 · W01–W09", "分享、多截图、OCR、分类、原文溯源和审核均保留在需求中。")
        Button(configure, Modifier.fillMaxWidth()) { Text("配置知识库任务偏好") }
    }
}

@Composable
private fun PatientRow(row: Summary, open: (Summary) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { open(row) }.heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Heading(row.name)
            Text("${row.number} · ${row.facility}", style = MaterialTheme.typography.bodySmall)
            Text(row.shift ?: "班次未知", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(if (row.archived) "已归档" else "在管", color = MaterialTheme.colorScheme.primary)
    }
}

internal fun filterDirectory(rows: List<Summary>, query: String, archived: Boolean): List<Summary> =
    rows.filter { it.archived == archived && listOfNotNull(it.name, it.number, it.facility, it.shift)
        .any { value -> value.contains(query.trim(), ignoreCase = true) } }

@Composable
internal fun Directory(rows: List<Summary>, create: () -> Unit, open: (Summary) -> Unit) {
    var query by remember { mutableStateOf("") }
    var archived by remember { mutableStateOf(false) }
    val visible = filterDirectory(rows, query, archived)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) }, label = { Text("搜索编号、姓名、机构或班次") })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!archived, { archived = false }, { Text("在管") })
                FilterChip(archived, { archived = true }, { Text("归档") })
                Spacer(Modifier.weight(1f))
                TextButton(create) { Text("新建档案") }
            }
            Text("结果 ${visible.size} 条", style = MaterialTheme.typography.labelMedium)
        }
        if (visible.isEmpty()) item { Panel { Text("没有符合条件的档案") } }
        items(visible, key = { it.id }) { row -> Panel { PatientRow(row, open) } }
    }
}
