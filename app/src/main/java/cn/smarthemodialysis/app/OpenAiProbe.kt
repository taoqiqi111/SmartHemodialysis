package cn.smarthemodialysis.app

import java.net.URI
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.io.IOException

/** Deliberately no workspace, patient, document, or free-form prompt input. */
internal object OpenAiProbe {
    fun endpoint(value: String): URI? = try {
        URI(value).takeIf {
            it.scheme == "https" && !it.host.isNullOrBlank() &&
                it.rawUserInfo == null && it.rawQuery == null && it.rawFragment == null &&
                it.rawPath == "/openai/probe" && (it.port == -1 || it.port == 443)
        }
    } catch (_: IllegalArgumentException) { null }
      catch (_: java.net.URISyntaxException) { null }

    fun validToken(value: String) = value.matches(Regex("[A-Za-z0-9_-]{32,128}")) &&
        !value.startsWith("sk-")

    fun status(code: Int): String = when (code) {
        401, 403 -> "认证或授权失败：检查探测令牌及服务端权限。"
        400, 404, 422 -> "端点或模型配置错误，请检查服务端配置。"
        429 -> "接口限流或额度不足，请遵循服务端 Retry-After 后手动重试。"
        in 300..399 -> "拒绝重定向，请填写最终 HTTPS 地址。"
        in 500..599 -> "后端或 OpenAI 暂不可用，请稍后手动重试。"
        else -> "接口未返回成功状态（HTTP $code）。"
    }

    suspend fun run(url: String, token: String): String = withContext(Dispatchers.IO) {
        val uri = requireNotNull(endpoint(url))
        require(validToken(token))
        val connection = uri.toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 40_000
            connection.useCaches = false
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json")
            val body = """{"probe":"synthetic"}""".toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            if (code != 200) status(code)
            else {
                val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    val chars = CharArray(257)
                    var count = 0
                    while (count < chars.size) {
                        val n = reader.read(chars, count, chars.size - count)
                        if (n <= 0) break
                        count += n
                    }
                    require(count < chars.size)
                    String(chars, 0, count)
                }
                if (JSONObject(text).optBoolean("ok", false))
                    "OpenAI 合成文本测试成功（仅此项，不代表临床或其他能力已验证）。"
                else "服务端没有确认 OpenAI 测试成功。"
            }
        } catch (e: CancellationException) { throw e }
          catch (_: SocketTimeoutException) { "连接超时，请检查网络和服务端。" }
          catch (_: IOException) { "无法连接，请检查网络、HTTPS 证书及服务端。" }
          catch (_: Exception) { "响应无效，未确认连接成功。" }
        finally { connection.disconnect() }
    }
}
