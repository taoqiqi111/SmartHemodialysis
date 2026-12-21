package cn.smarthemodialysis.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

@Composable
internal fun OpenAiProbePanel() {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var approved by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val busy = job != null
    Panel {
        Heading("OpenAI 连接测试")
        Text("仅发送固定合成测试，不读取患者资料。请先部署本人控制、已批准的 HTTPS 后端；不要填写 OpenAI API Key。")
        OutlinedTextField(url, { url = it.take(512); approved = false; message = null },
            Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
            label = { Text("自有后端 HTTPS /openai/probe") },
            isError = url.isNotEmpty() && OpenAiProbe.endpoint(url) == null)
        if (!busy) Secret("后端独立探测令牌（非 OpenAI Key）", token) { token = it; message = null }
        Row {
            Checkbox(checked = approved, onCheckedChange = { approved = it }, enabled = !busy)
            Text("我确认该端点已获批准，仅发送合成测试，可能产生 API 费用。")
        }
        message?.let { Text(it) }
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton({ job?.cancel(); message = "已取消等待；已发出的请求可能仍在服务端执行。" }) { Text("取消") }
        } else Button({
            val target = url
            val credential = token
            token = ""
            approved = false
            message = null
            job = scope.launch {
                try { message = OpenAiProbe.run(target, credential) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "请求未完成，请核查配置。" }
                finally { job = null }
            }
        }, enabled = approved && OpenAiProbe.endpoint(url) != null && OpenAiProbe.validToken(token)) {
            Text("测试 OpenAI 连接")
        }
        Text("配置仅保存在当前页面内存；退出后需重新输入。未开启真实患者分析。")
    }
}
