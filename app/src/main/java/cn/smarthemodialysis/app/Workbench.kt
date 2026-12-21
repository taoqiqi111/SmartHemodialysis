package cn.smarthemodialysis.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.catch

private enum class Tab(val title: String, val icon: ImageVector) {
    Home("首页", Icons.Default.Home), Patients("患者", Icons.Default.Person),
    AI("AI 助手", Icons.Default.Star), Knowledge("知识库", Icons.AutoMirrored.Filled.List),
    Settings("设置", Icons.Default.Settings),
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = Color.White) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun Page(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
    )
}

@Composable
internal fun Heading(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
internal fun Confirm(title: String, body: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        Text(body, Modifier.verticalScroll(rememberScrollState()))
    }, dismissButton = { TextButton(dismiss) { Text("取消") } },
        confirmButton = { TextButton(confirm) { Text(action) } })
}

@Composable
internal fun Workbench(ws: Workspace, lock: () -> Unit, transfer: (Boolean) -> Unit) {
    var tab by remember { mutableStateOf(Tab.Home) }
    var patient by remember { mutableStateOf<Patient?>(null) }
    var editing by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val directory by remember(retry) { ws.directory.catch { failed = true } }.collectAsStateWithLifecycle(null)
    val showTabs = !editing && patient == null
    val back = {
        if (patient != null) patient = null else tab = Tab.Home
    }
    BackHandler(!editing && !loading && (tab != Tab.Home || patient != null)) { back() }
    val open: (Summary) -> Unit = { row ->
        if (!loading) {
            loading = true
            scope.launch {
                try { patient = ws.load(row.id) }
                catch (_: Exception) { failed = true }
                finally { loading = false }
            }
        }
    }
    Scaffold(
        topBar = {
            Column(Modifier.background(Color.White).statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (patient != null && !editing) {
                        IconButton({ back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回列表") }
                    } else {
                        Image(painterResource(R.drawable.ic_drop), null, Modifier.size(34.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Heading(patient?.profile?.name ?: when {
                            editing -> "新建患者"
                            tab == Tab.Home -> "智慧血透"
                            else -> tab.title
                        })
                        Text(patient?.let { "${it.profile.facility} · ${it.profile.number}" } ?: "离线工作区",
                            style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
                    }
                    IconButton(lock) { Icon(Icons.Default.Lock, "立即锁定", tint = palette.primary) }
                }
                Text("开发版  ·  仅限合成数据，禁止用于真实诊疗",
                    Modifier.fillMaxWidth().background(Color(0xFFFFF1D9)).padding(horizontal = 16.dp, vertical = 6.dp),
                    color = Color(0xFF834814), style = MaterialTheme.typography.labelMedium)
            }
        },
        bottomBar = {
            if (showTabs) NavigationBar(containerColor = Color.White) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(tab == t, { tab = t }, { Icon(t.icon, null) },
                        enabled = !loading, label = { Text(t.title) })
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).imePadding().fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                val selected = patient
                val rows = directory
                when {
                    failed -> Page {
                        Text("无法读取工作区，请重试或重新解锁。")
                        Button({ retry++; failed = false }) { Text("重试") }
                    }
                    loading || rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    editing -> Editor(ws, selected, { editing = false }) { patient = it; editing = false }
                    selected != null -> Details(ws, selected, { editing = true }) { patient = it }
                    tab == Tab.Home -> Dashboard(rows, { tab = Tab.Patients }, { editing = true }, open)
                    tab == Tab.Patients -> Directory(rows, { editing = true }, open)
                    tab == Tab.Settings -> Settings(transfer, lock)
                    else -> ModelPreferences(ws, tab == Tab.Knowledge) { tab = Tab.AI }
                }
            }
        }
    }
}

@Composable
private fun Dashboard(rows: List<Summary>, showList: () -> Unit, create: () -> Unit, open: (Summary) -> Unit) {
    val active = rows.filterNot { it.archived }
    Page {
        Box(Modifier.fillMaxWidth().background(
            Brush.linearGradient(listOf(Color(0xFF123958), Color(0xFF176E89))), RoundedCornerShape(22.dp))) {
            Canvas(Modifier.matchParentSize()) {
                repeat(4) { n ->
                    drawCircle(Color.White.copy(alpha = 0.09f), size.minDimension * (0.15f + n * 0.07f),
                        center = Offset(size.width * 0.76f, size.height * 0.45f), style = Stroke(2.dp.toPx()))
                }
            }
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("患者工作台", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(active.size.toString(), style = MaterialTheme.typography.displayMedium, color = Color.White)
                    Text("  在管     ·     ${rows.size - active.size} 已归档", color = Color.White)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(create, colors = ButtonDefaults.buttonColors(Color.White, palette.primary)) {
                        Icon(Icons.Default.Add, null)
                        Text("新建档案")
                    }
                    TextButton(showList) { Text("全部患者", color = Color.White) }
                }
            }
        }
        Panel {
            Heading("最近更新")
            if (active.isEmpty()) Text("暂无在管档案。请新建仅用于测试的合成患者。", color = palette.onSurfaceVariant)
            active.take(4).forEach { PatientItem(it, open) }
        }
        Panel {
            Heading("临床功能状态")
            Text("规则库未完成临床审核", color = palette.error)
            Text("告警与复查尚未启用，无法判断风险或到期情况。")
            Text("化验导入待 P0-2 开发。当前可手动建立患者档案。", color = palette.onSurfaceVariant)
        }
    }
}

@Composable
private fun PatientItem(row: Summary, open: (Summary) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { open(row) }.heightIn(min = 64.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Heading(row.name)
            Text("${row.number}  ·  ${row.facility}", color = palette.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
        Text(if (row.archived) "已归档" else row.shift ?: "班次未知",
            Modifier.widthIn(max = 110.dp), color = palette.primary, maxLines = 2)
    }
}

@Composable
internal fun Directory(rows: List<Summary>, create: () -> Unit, open: (Summary) -> Unit) {
    var query by remember { mutableStateOf("") }
    var archived by remember { mutableStateOf(false) }
    val visible = rows.filter { r ->
        r.archived == archived && listOfNotNull(r.number, r.name, r.facility, r.shift).any {
            it.contains(query.trim(), ignoreCase = true)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, null) }, label = { Text("搜索编号、姓名、机构或班次") })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!archived, { archived = false }, { Text("在管") })
                FilterChip(archived, { archived = true }, { Text("归档") })
                Spacer(Modifier.weight(1f))
                TextButton(create) { Text("新建档案") }
            }
        }
        if (visible.isEmpty()) item { Panel { Text("没有符合条件的档案") } }
        items(visible, key = { it.id }) { row -> Panel { PatientItem(row, open) } }
    }
}
