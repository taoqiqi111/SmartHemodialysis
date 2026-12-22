package cn.hemo.desk

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val safePdfName = Regex("[a-zA-Z0-9_.-]+\\.pdf")

fun pdfDir(ctx: Context): File = File(ctx.filesDir, "docs").apply { mkdirs() }

fun resolvePdfFile(ctx: Context, name: String): File? {
    if (name.isBlank() || !safePdfName.matches(name)) return null
    return File(pdfDir(ctx), name).takeIf { it.exists() && it.length() > 0L }
}

fun savePdfBytes(ctx: Context, data: ByteArray, prefix: String = "doc"): Pair<String, Int> {
    require(data.size >= 4) { "PDF 文件内容为空或已损坏" }
    val hasMagic = data[0] == '%'.code.toByte() && data[1] == 'P'.code.toByte() &&
        data[2] == 'D'.code.toByte() && data[3] == 'F'.code.toByte()
    require(hasMagic) { "不是有效的 PDF 文件" }
    val fileName = "${prefix}_${uid()}.pdf"
    val target = File(pdfDir(ctx), fileName)
    target.writeBytes(data)
    return try {
        val count = ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                require(r.pageCount > 0) { "PDF 没有可阅读的页面" }
                r.pageCount
            }
        }
        fileName to count
    } catch (e: Exception) {
        runCatching { target.delete() }
        throw OnlineError("无法读取 PDF：${e.message ?: "文件可能已加密或损坏"}")
    }
}

fun openPdfExternally(ctx: Context, file: File) {
    runCatching {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (findActivity(ctx) == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(Intent.createChooser(intent, "选择 PDF 阅读器"))
    }.onFailure {
        Toast.makeText(ctx, "未找到可用的外部 PDF 阅读器", Toast.LENGTH_SHORT).show()
    }
}

private fun findActivity(ctx: Context): Activity? {
    var cur: Context? = ctx
    while (cur is ContextWrapper) {
        if (cur is Activity) return cur
        cur = cur.baseContext
    }
    return null
}

suspend fun renderHtmlToPdf(
    ctx: Context,
    html: String,
    baseUrl: String = "https://mp.weixin.qq.com/",
    prefix: String = "wx"
): Pair<String, Int> = withContext(Dispatchers.Main.immediate) {
    val activity = findActivity(ctx) ?: throw OnlineError("当前界面无法生成 PDF")
    val root = activity.window?.decorView?.findViewById<ViewGroup>(android.R.id.content)
        ?: throw OnlineError("无法初始化 PDF 渲染容器")
    val renderWidth = 1080
    val pdfW = 595
    val pdfH = 842
    val sliceH = (renderWidth * (pdfH.toFloat() / pdfW.toFloat())).toInt()
    val maxPages = 60

    suspendCancellableCoroutine { cont ->
        val mainHandler = Handler(Looper.getMainLooper())
        var finished = false
        var webView: WebView? = null

        fun cleanup() {
            mainHandler.removeCallbacksAndMessages(null)
            webView?.let { wv ->
                runCatching { root.removeView(wv) }
                runCatching { wv.stopLoading() }
                runCatching { wv.destroy() }
            }
            webView = null
        }

        fun fail(err: Throwable) {
            if (finished) return
            finished = true
            cleanup()
            if (cont.isActive) cont.resumeWithException(err)
        }

        fun capture(wv: WebView, attempt: Int) {
            if (finished || !cont.isActive) return
            val scale = if (wv.scale > 0f) wv.scale else wv.resources.displayMetrics.density.coerceAtLeast(1f)
            val measuredCss = wv.contentHeight
            val totalH = (measuredCss * scale).toInt()
            if (totalH < 120 && attempt < 4) {
                mainHandler.postDelayed({ capture(wv, attempt + 1) }, 500L)
                return
            }
            if (totalH < 40) {
                fail(OnlineError("文章排版渲染为空，请重试"))
                return
            }
            val safeTotalH = minOf(totalH, sliceH * maxPages)
            var pdfDoc: PdfDocument? = null
            var target: File? = null
            try {
                wv.measure(
                    View.MeasureSpec.makeMeasureSpec(renderWidth, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(safeTotalH, View.MeasureSpec.EXACTLY)
                )
                wv.layout(0, 0, renderWidth, safeTotalH)

                val pageCount = ((safeTotalH + sliceH - 1) / sliceH).coerceIn(1, maxPages)
                pdfDoc = PdfDocument()
                val bmp = Bitmap.createBitmap(renderWidth, sliceH, Bitmap.Config.RGB_565)
                val bmpCanvas = Canvas(bmp)
                val dstRect = Rect(0, 0, pdfW, pdfH)

                for (i in 0 until pageCount) {
                    val yOffset = i * sliceH
                    bmpCanvas.drawColor(Color.WHITE)
                    bmpCanvas.save()
                    bmpCanvas.translate(0f, -yOffset.toFloat())
                    wv.draw(bmpCanvas)
                    bmpCanvas.restore()

                    val info = PdfDocument.PageInfo.Builder(pdfW, pdfH, i + 1).create()
                    val page = pdfDoc.startPage(info)
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawBitmap(bmp, null, dstRect, null)
                    pdfDoc.finishPage(page)
                }

                val fileName = "${prefix}_${uid()}.pdf"
                target = File(pdfDir(ctx), fileName)
                FileOutputStream(target).use { out -> pdfDoc.writeTo(out) }

                finished = true
                cleanup()
                if (cont.isActive) cont.resume(fileName to pageCount)
            } catch (e: Exception) {
                target?.let { runCatching { it.delete() } }
                fail(OnlineError("生成 PDF 失败：${e.message?.take(60) ?: "请重试"}"))
            } finally {
                runCatching { pdfDoc?.close() }
            }
        }

        val timeoutRunnable = Runnable {
            val wv = webView
            if (wv != null && wv.contentHeight > 40) {
                capture(wv, 4)
            } else {
                fail(OnlineError("文章转 PDF 超时，请检查网络后重试"))
            }
        }
        mainHandler.postDelayed(timeoutRunnable, 20000L)

        try {
            runCatching { WebView.enableSlowWholeDocumentDraw() }
            val wv = WebView(activity).apply {
                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                setBackgroundColor(Color.WHITE)
                settings.javaScriptEnabled = false
                settings.domStorageEnabled = false
                settings.loadsImagesAutomatically = true
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                settings.useWideViewPort = false
                settings.loadWithOverviewMode = false
                settings.textZoom = 100
                translationX = -20000f
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        mainHandler.postDelayed({ capture(view, 0) }, 650L)
                    }
                }
            }
            webView = wv
            root.addView(wv, ViewGroup.LayoutParams(renderWidth, sliceH))
            wv.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null)
        } catch (e: Exception) {
            fail(OnlineError("无法启动 WebView 生成 PDF：${e.message?.take(60) ?: "未知错误"}"))
        }

        cont.invokeOnCancellation {
            mainHandler.post {
                finished = true
                cleanup()
            }
        }
    }
}

private class PdfHandle(file: File) : AutoCloseable {
    val pfd: ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    val renderer: PdfRenderer = PdfRenderer(pfd)
    val mutex = Mutex()
    val pageCount: Int get() = renderer.pageCount
    override fun close() {
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }
}

@Composable
fun PdfViewer(
    file: File,
    title: String,
    modifier: Modifier = Modifier,
    onFullScreen: (() -> Unit)? = null
) {
    val ctx = LocalContext.current
    val handle = remember(file.absolutePath, file.lastModified()) {
        runCatching { PdfHandle(file) }.getOrNull()
    }
    DisposableEffect(handle) {
        onDispose { handle?.close() }
    }
    if (handle == null || handle.pageCount <= 0) {
        CardArea {
            Label("无法打开此 PDF 文件（可能已损坏或已被移除）。", 14, Peach)
            OutlinedButton({ openPdfExternally(ctx, file) }) { Text("尝试外部打开") }
        }
        return
    }

    var zoom by remember(file.absolutePath) { mutableStateOf(1f) }
    val pageCount = handle.pageCount

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().background(Paper, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Label("共 $pageCount 页", 12, Ocean, true, Modifier.weight(1f), lines = 1)
            IconButton(onClick = { zoom = (zoom - 0.5f).coerceAtLeast(1f) }, enabled = zoom > 1f) {
                Icon(Icons.Outlined.ZoomOut, "缩小", tint = if (zoom > 1f) Ink else Muted, modifier = Modifier.size(18.dp))
            }
            Label("${(zoom * 100).toInt()}%", 12, Ink, lines = 1)
            IconButton(onClick = { zoom = (zoom + 0.5f).coerceAtMost(2.5f) }, enabled = zoom < 2.5f) {
                Icon(Icons.Outlined.ZoomIn, "放大", tint = if (zoom < 2.5f) Ink else Muted, modifier = Modifier.size(18.dp))
            }
            TextButton({ openPdfExternally(ctx, file) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                Text("外部打开")
            }
            if (onFullScreen != null) {
                TextButton(onFullScreen, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                    Text("全屏")
                }
            }
        }

        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(androidx.compose.ui.graphics.Color(0xFFDCE5EC))
        ) {
            val baseWidth = maxWidth
            val hScroll = rememberScrollState()
            val innerBoxModifier = if (zoom > 1f) {
                Modifier.fillMaxSize().horizontalScroll(hScroll)
            } else {
                Modifier.fillMaxSize()
            }
            val listModifier = if (zoom > 1f) {
                Modifier.width(baseWidth * zoom).fillMaxHeight()
            } else {
                Modifier.fillMaxSize()
            }
            Box(innerBoxModifier) {
                LazyColumn(
                    modifier = listModifier,
                    contentPadding = PaddingValues(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                items(pageCount) { index ->
                    val renderScale = (1.6f * zoom).coerceAtMost(3.0f)
                    val bitmap by produceState<ImageBitmap?>(null, handle, index, zoom) {
                        value = withContext(Dispatchers.Default) {
                            handle.mutex.withLock {
                                runCatching {
                                    handle.renderer.openPage(index).use { p ->
                                        val maxPx = 2200
                                        val rawW = (p.width * renderScale).toInt().coerceAtLeast(1)
                                        val rawH = (p.height * renderScale).toInt().coerceAtLeast(1)
                                        val ratio = minOf(1f, maxPx.toFloat() / maxOf(rawW, rawH))
                                        val w = (rawW * ratio).toInt().coerceAtLeast(1)
                                        val h = (rawH * ratio).toInt().coerceAtLeast(1)
                                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                        bmp.eraseColor(Color.WHITE)
                                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                        bmp.asImageBitmap()
                                    }
                                }.getOrNull()
                            }
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(White, RoundedCornerShape(8.dp))
                            .border(1.dp, Edge, RoundedCornerShape(8.dp))
                    ) {
                        val img = bitmap
                        if (img != null) {
                            Image(
                                bitmap = img,
                                contentDescription = "$title 第 ${index + 1} 页",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Box(
                                Modifier.fillMaxWidth().height(260.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(Modifier.size(24.dp))
                            }
                        }
                        Box(
                            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Label("${index + 1} / $pageCount", 11, Muted)
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
fun PdfReaderOverlay(
    file: File,
    title: String,
    onDismiss: () -> Unit
) {
    FullScreenReaderHost(onDismiss = onDismiss, color = Paper) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().background(White).padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onDismiss) { Icon(Icons.Outlined.Close, "关闭", tint = Ink) }
                Label(title, 15, Ink, true, Modifier.weight(1f), lines = 1)
            }
            HorizontalDivider(color = Edge)
            PdfViewer(
                file = file,
                title = title,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(8.dp)
            )
        }
    }
}
