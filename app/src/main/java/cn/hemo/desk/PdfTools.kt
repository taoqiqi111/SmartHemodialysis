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
import android.os.SystemClock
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val safePdfName = Regex("[a-zA-Z0-9_.-]+\\.pdf")

data class PdfTextBox(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

data class ReflowBlock(val text: String, val isHeading: Boolean = false)

private fun isCjkChar(c: Char): Boolean {
    val code = c.code
    return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0x3000..0x303F || code in 0xFF00..0xFFEF
}

private fun looksLikeHeading(line: String): Boolean {
    val s = line.trim()
    if (s.isEmpty() || s.length > 48) return false
    return (s.startsWith("【") && s.endsWith("】") && s.length <= 14) ||
        Regex("""^(?:第[一二三四五六七八九十百]+[章节部分条]|[一二三四五六七八九十]+、|\d{1,2}\.\d{1,2}(?:\.\d{1,2})?\s+|Abstract$|Keywords$|Conclusions?$)""", RegexOption.IGNORE_CASE).containsMatchIn(s)
}

private fun startsNewParagraph(line: String): Boolean {
    val s = line.trim()
    if (s.isEmpty()) return false
    return looksLikeHeading(s) ||
        Regex("""^(?:【|[一二三四五六七八九十]+、|\d{1,2}[、.]\s+|\(\d{1,2}\)|（\d{1,2}）|[•·\-]\s+|图\s*\d|表\s*\d|注\s*[:：]|推荐意见\s*\d+|通信作者|DOI\s*[:：]|Abstract\b|Keywords\b)""", RegexOption.IGNORE_CASE).containsMatchIn(s)
}

private fun mergeReflowLines(lines: List<String>): List<ReflowBlock> {
    val blocks = mutableListOf<ReflowBlock>()
    val buf = StringBuilder()
    var currentHeading = false

    fun flush() {
        val text = buf.toString().trim()
        if (text.isNotEmpty()) blocks += ReflowBlock(text, currentHeading)
        buf.setLength(0)
        currentHeading = false
    }

    for (raw in lines) {
        val line = raw.replace(Regex("""[ \t]+"""), " ").trim()
        if (line.isEmpty()) {
            flush()
            continue
        }
        if (looksLikeHeading(line) && line.length <= 36) {
            flush()
            blocks += ReflowBlock(line, isHeading = true)
            continue
        }
        if (buf.isEmpty()) {
            buf.append(line)
            currentHeading = false
            continue
        }
        val prev = buf.toString()
        val lastChar = prev.last()
        val endsSentence = lastChar in "。！？；…!?;：" || (lastChar == '.' && prev.length > 20)
        if (startsNewParagraph(line) || endsSentence) {
            flush()
            buf.append(line)
        } else if (lastChar == '-' && line.first().isLetter()) {
            buf.deleteCharAt(buf.length - 1)
            buf.append(line)
        } else if (isCjkChar(lastChar) || isCjkChar(line.first())) {
            buf.append(line)
        } else {
            buf.append(' ').append(line)
        }
    }
    flush()
    return blocks
}

fun reflowPdfBoxes(boxes: List<PdfTextBox>, pageWidth: Float, pageHeight: Float): List<ReflowBlock> {
    if (boxes.isEmpty()) return emptyList()
    val w = pageWidth.coerceAtLeast(1f)
    val h = pageHeight.coerceAtLeast(1f)

    // Filter out thin page headers / footers / standalone page numbers.
    val cleaned = boxes.mapNotNull { b ->
        val txt = b.text.trim()
        if (txt.isEmpty()) return@mapNotNull null
        val isMargin = b.bottom < h * 0.065f || b.top > h * 0.935f
        val isPageNum = Regex("""^[-–—·\s]*\d{1,4}[-–—·\s]*$""").matches(txt)
        if (isMargin && (txt.length <= 80 || isPageNum)) null
        else if (isPageNum && (b.top < h * 0.10f || b.top > h * 0.89f)) null
        else b.copy(text = txt)
    }.ifEmpty { boxes.filter { it.text.isNotBlank() } }

    // Separate full-width spanning blocks from narrow column blocks (classic 2-column medical journal layout).
    val fullThreshold = w * 0.62f
    val leftCol = cleaned.filter { (it.right - it.left) <= fullThreshold && (it.left + it.right) * 0.5f < w * 0.5f }
    val rightCol = cleaned.filter { (it.right - it.left) <= fullThreshold && (it.left + it.right) * 0.5f >= w * 0.5f }
    val isTwoColumn = leftCol.size >= 3 && rightCol.size >= 3 &&
        leftCol.count { it.right <= w * 0.56f } >= (leftCol.size * 0.65f).toInt() &&
        rightCol.count { it.left >= w * 0.44f } >= (rightCol.size * 0.65f).toInt()

    val ordered: List<PdfTextBox> = if (isTwoColumn) {
        val colTop = minOf(leftCol.minOf { it.top }, rightCol.minOf { it.top })
        val colBottom = maxOf(leftCol.maxOf { it.bottom }, rightCol.maxOf { it.bottom })
        val spanning = cleaned.filter { (it.right - it.left) > fullThreshold }
        val topSpan = spanning.filter { it.bottom <= colTop + h * 0.03f }.sortedBy { it.top }
        val bottomSpan = spanning.filter { it.top >= colBottom - h * 0.03f }.sortedBy { it.top }
        val midSpan = spanning.filter { it !in topSpan && it !in bottomSpan }.sortedBy { it.top }
        buildList {
            addAll(topSpan)
            val left=leftCol.sortedBy{it.top};val right=rightCol.sortedBy{it.top}
            var li=0;var ri=0
            midSpan.forEach{span->
                while(li<left.size&&left[li].top<span.top)add(left[li++])
                while(ri<right.size&&right[ri].top<span.top)add(right[ri++])
                add(span)
            }
            while(li<left.size)add(left[li++])
            while(ri<right.size)add(right[ri++])
            addAll(bottomSpan)
        }
    } else {
        cleaned.sortedWith(compareBy({ (it.top / 6f).toInt() }, { it.left }))
    }

    val rawLines = ordered.flatMap { it.text.lines() }.map { it.trim() }.filter { it.isNotEmpty() }
    return mergeReflowLines(rawLines)
}

private fun autoCropWhiteMargins(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    if (w < 60 || h < 60) return src
    val step = 4
    var minX = w
    var minY = h
    var maxX = 0
    var maxY = 0
    var found = false
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val px = src.getPixel(x, y)
            val r = Color.red(px)
            val g = Color.green(px)
            val b = Color.blue(px)
            if (r < 238 || g < 238 || b < 238) {
                found = true
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            x += step
        }
        y += step
    }
    if (!found) return src
    val pad = 16
    val left = (minX - pad).coerceAtLeast(0)
    val top = (minY - pad).coerceAtLeast(0)
    val right = (maxX + pad).coerceAtMost(w)
    val bottom = (maxY + pad).coerceAtMost(h)
    val cropW = right - left
    val cropH = bottom - top
    if (cropW < w * 0.25f || cropH < h * 0.25f || (cropW >= w - 16 && cropH >= h - 16)) return src
    return runCatching { Bitmap.createBitmap(src, left, top, cropW, cropH) }.getOrDefault(src)
}

fun pdfDir(ctx: Context): File = File(ctx.filesDir, "docs").apply { mkdirs() }

fun resolvePdfFile(ctx: Context, name: String): File? {
    if (name.isBlank() || !safePdfName.matches(name)) return null
    return SecureDocuments.reader(ctx,name)
}

fun savePdfBytes(ctx: Context, data: ByteArray, prefix: String = "doc"): Pair<String, Int> {
    require(data.size >= 4) { "PDF 文件内容为空或已损坏" }
    val hasMagic = data[0] == '%'.code.toByte() && data[1] == 'P'.code.toByte() &&
        data[2] == 'D'.code.toByte() && data[3] == 'F'.code.toByte()
    require(hasMagic) { "不是有效的 PDF 文件" }
    val fileName = "${prefix}_${uid()}.pdf"
    val target = File.createTempFile("validate_",".pdf",File(ctx.cacheDir,"pdf-reader").apply{mkdirs()})
    target.writeBytes(data)
    return try {
        val count = ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                require(r.pageCount > 0) { "PDF 没有可阅读的页面" }
                r.pageCount
            }
        }
        SecureDocuments.store(ctx,fileName,data)
        fileName to count
    } catch (e: Exception) {
        throw OnlineError("无法读取 PDF：${e.message ?: "文件可能已加密或损坏"}")
    } finally {target.delete()}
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
            if(totalH>sliceH*maxPages){fail(OnlineError("文章超过60页，已保留原始HTML但未生成截断PDF"));return}
            val safeTotalH = totalH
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
                target = File.createTempFile("render_",".pdf",File(ctx.cacheDir,"pdf-reader").apply{mkdirs()})
                FileOutputStream(target).use { out -> pdfDoc.writeTo(out) }
                require(target.length()<=30L*1024*1024){"PDF 超过30MB备份限制，请保留原始HTML并减少图片"}
                SecureDocuments.store(ctx,fileName,target.readBytes())

                finished = true
                cleanup()
                if (cont.isActive) cont.resume(fileName to pageCount)
            } catch (e: Exception) {
                target?.let { runCatching { it.delete() } }
                fail(OnlineError("生成 PDF 失败：${e.message?.take(60) ?: "请重试"}"))
            } finally {
                target?.delete()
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
                        view.postVisualStateCallback(SystemClock.uptimeMillis(),object:WebView.VisualStateCallback(){
                            override fun onComplete(requestId:Long){mainHandler.postDelayed({capture(view,0)},900L)}
                        })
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
    var externalConfirm by remember(file.absolutePath){mutableStateOf(false)}
    if(externalConfirm)AlertDialog(
        onDismissRequest={externalConfirm=false},
        title={Text("向外部阅读器提供 PDF？")},
        text={Text("将向所选外部应用提供一份临时明文 PDF。外部应用可能保存、复制或同步该文件；仅在可信阅读器中继续。")},
        confirmButton={TextButton({externalConfirm=false;openPdfExternally(ctx,file)}){Text("继续打开")}},
        dismissButton={TextButton({externalConfirm=false}){Text("取消")}}
    )
    val handle = remember(file.absolutePath, file.lastModified()) {
        runCatching { PdfHandle(file) }.getOrNull()
    }
    DisposableEffect(handle) {
        onDispose { handle?.close() }
    }
    if (handle == null || handle.pageCount <= 0) {
        CardArea {
            Label("无法打开此 PDF 文件（可能已损坏或已被移除）。", 14, Peach)
            OutlinedButton({ externalConfirm=true }) { Text("尝试外部打开") }
        }
        return
    }

    var mode by remember(file.absolutePath) { mutableStateOf("自适应") }
    var fontSizeSp by remember(file.absolutePath) { mutableStateOf(16) }
    var theme by remember(file.absolutePath) { mutableStateOf("白底") }
    var autoCrop by remember(file.absolutePath) { mutableStateOf(true) }
    var zoom by remember(file.absolutePath) { mutableStateOf(1f) }
    val pageCount = handle.pageCount

    val bgColor = when (theme) {
        "护眼" -> androidx.compose.ui.graphics.Color(0xFFF4ECD8)
        "夜间" -> androidx.compose.ui.graphics.Color(0xFF1A2229)
        else -> White
    }
    val fgColor = when (theme) {
        "护眼" -> androidx.compose.ui.graphics.Color(0xFF2D2518)
        "夜间" -> androidx.compose.ui.graphics.Color(0xFFDDE5EC)
        else -> Ink
    }
    val headingColor = when (theme) {
        "护眼" -> androidx.compose.ui.graphics.Color(0xFF1B4F5C)
        "夜间" -> androidx.compose.ui.graphics.Color(0xFF79C2D0)
        else -> Ocean
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Primary toolbar: mode switch + external / fullscreen
        Row(
            Modifier.fillMaxWidth().background(Paper, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Choices(listOf("自适应", "原版面"), mode) { mode = it }
            Spacer(Modifier.weight(1f))
            TextButton({ externalConfirm=true }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                Text("外部打开")
            }
            if (onFullScreen != null) {
                TextButton(onFullScreen, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                    Text("全屏")
                }
            }
        }

        // Secondary toolbar: adaptive typography OR page auto-crop & zoom
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Label("共 $pageCount 页", 12, Muted)
            if (mode == "自适应") {
                OutlinedButton(
                    onClick = { fontSizeSp = (fontSizeSp - 1).coerceAtLeast(13) },
                    enabled = fontSizeSp > 13,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(32.dp),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("A-", fontSize = 12.sp) }
                Label("${fontSizeSp}sp", 12, Ink)
                OutlinedButton(
                    onClick = { fontSizeSp = (fontSizeSp + 1).coerceAtMost(24) },
                    enabled = fontSizeSp < 24,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(32.dp),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("A+", fontSize = 12.sp) }
                Choices(listOf("白底", "护眼", "夜间"), theme) { theme = it }
            } else {
                FilterChip(
                    selected = autoCrop,
                    onClick = { autoCrop = !autoCrop },
                    label = { Text("切白边", fontSize = 12.sp) },
                    shape = RoundedCornerShape(10.dp),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Teal, selectedLabelColor = White)
                )
                OutlinedButton(
                    onClick = { zoom = (zoom - 0.5f).coerceAtLeast(1f) },
                    enabled = zoom > 1f,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(32.dp),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("-", fontSize = 14.sp) }
                Label("${(zoom * 100).toInt()}%", 12, Ink)
                OutlinedButton(
                    onClick = { zoom = (zoom + 0.5f).coerceAtMost(2.5f) },
                    enabled = zoom < 2.5f,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(32.dp),
                    shape = RoundedCornerShape(10.dp)
                ) { Text("+", fontSize = 14.sp) }
            }
        }

        if (mode == "自适应") {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(bgColor),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(pageCount) { index ->
                    val blocks by produceState<List<ReflowBlock>?>(null, handle, index) {
                        value = withContext(Dispatchers.Default) {
                            handle.mutex.withLock {
                                runCatching {
                                    handle.renderer.openPage(index).use { p ->
                                        val boxes = p.textContents.mapNotNull { tc ->
                                            val t = tc.text.trim()
                                            if (t.isEmpty()) null else {
                                                val rects = tc.bounds
                                                val l = rects.minOfOrNull { it.left } ?: 0f
                                                val top = rects.minOfOrNull { it.top } ?: 0f
                                                val r = rects.maxOfOrNull { it.right } ?: p.width.toFloat()
                                                val b = rects.maxOfOrNull { it.bottom } ?: p.height.toFloat()
                                                PdfTextBox(t, l, top, r, b)
                                            }
                                        }
                                        reflowPdfBoxes(boxes, p.width.toFloat(), p.height.toFloat())
                                    }
                                }.getOrDefault(emptyList())
                            }
                        }
                    }
                    val pageBlocks = blocks
                    if (pageBlocks == null) {
                        Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(20.dp))
                        }
                    } else if (pageBlocks.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Label("第 ${index + 1} 页为扫描图片/无文字层，可切换「原版面」查看。", 13, Muted)
                        }
                    } else {
                        SelectionContainer {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Label("第 ${index + 1} / $pageCount 页", 11, Muted)
                                pageBlocks.forEach { block ->
                                    Text(
                                        text = block.text,
                                        color = if (block.isHeading) headingColor else fgColor,
                                        fontSize = if (block.isHeading) (fontSizeSp + 1).sp else fontSizeSp.sp,
                                        lineHeight = ((if (block.isHeading) fontSizeSp + 1 else fontSizeSp) * 1.62f).sp,
                                        fontWeight = if (block.isHeading) FontWeight.Bold else FontWeight.Normal,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                HorizontalDivider(color = Edge.copy(alpha = if (theme == "夜间") 0.25f else 0.7f))
                            }
                        }
                    }
                }
            }
        } else {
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
                            val bitmap by produceState<ImageBitmap?>(null, handle, index, zoom, autoCrop) {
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
                                                val outBmp = if (autoCrop) autoCropWhiteMargins(bmp) else bmp
                                                outBmp.asImageBitmap()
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
}

internal fun paginateReflowBlocks(blocks:List<ReflowBlock>,maxChars:Int):List<List<ReflowBlock>>{
    require(maxChars>=100)
    val pages=mutableListOf<List<ReflowBlock>>();var current=mutableListOf<ReflowBlock>();var count=0
    fun flush(){if(current.isNotEmpty()){pages+=current.toList();current=mutableListOf();count=0}}
    blocks.forEach{block->
        val text=block.text.trim();if(text.isBlank())return@forEach
        if(block.isHeading&&count>maxChars*0.72f)flush()
        var offset=0
        while(offset<text.length){
            if(count>=maxChars)flush()
            val capacity=(maxChars-count).coerceAtLeast(1)
            var end=minOf(text.length,offset+capacity)
            if(end<text.length){
                val split=text.lastIndexOfAny(charArrayOf('。','！','？','；','，',' ','\n'),end-1)
                if(split>offset+capacity/2)end=split+1
            }
            val piece=text.substring(offset,end).trim()
            if(piece.isNotBlank()){current+=ReflowBlock(piece,block.isHeading&&offset==0);count+=piece.length}
            offset=end;if(count>=maxChars)flush()
        }
    }
    flush();return pages
}
@Serializable private data class CachedPdfTextBox(val text:String,val left:Float,val top:Float,val right:Float,val bottom:Float)
private suspend fun extractPdfPageBlocks(ctx:Context,handle:PdfHandle,file:File,index:Int,onProgress:suspend(String)->Unit):List<ReflowBlock> = handle.mutex.withLock{
    handle.renderer.openPage(index).use{page->
        val native=runCatching{page.textContents.mapNotNull{tc->
            val text=tc.text.trim();if(text.isBlank())null else{
                val rects=tc.bounds
                val l=rects.minOfOrNull{it.left}?:0f;val top=rects.minOfOrNull{it.top}?:0f
                val right=rects.maxOfOrNull{it.right}?:page.width.toFloat();val bottom=rects.maxOfOrNull{it.bottom}?:page.height.toFloat()
                PdfTextBox(text,l,top,right,bottom)
            }
        }}.getOrDefault(emptyList())
        if(native.isNotEmpty())return@withLock reflowPdfBoxes(native,page.width.toFloat(),page.height.toFloat())
        onProgress("扫描 PDF 第 "+(index+1)+" / "+handle.pageCount+" 页，正在 OCR")
        val identity=file.name+"|"+file.length()+"|page="+index
        val encoded=TranslationArchive.cached("pdf-ocr-v1",identity){
            val scale=minOf(2.4f,2400f/maxOf(page.width,page.height).toFloat())
            val bitmap=Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),(page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
            try{
                page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val paddle=try{PaddleOcrRuntime.recognize(ctx,bitmap,onProgress)}catch(e:CancellationException){throw e}catch(_:Exception){null}
                val boxes=if(paddle!=null&&paddle.results.isNotEmpty()){
                    paddle.results.mapNotNull{line->
                        if(line.text.isBlank()||line.box.points.isEmpty())null else{
                            val sx=page.width.toFloat()/bitmap.width;val sy=page.height.toFloat()/bitmap.height
                            val xs=line.box.points.map{it.x};val ys=line.box.points.map{it.y}
                            CachedPdfTextBox(line.text,xs.minOrNull()!!*sx,ys.minOrNull()!!*sy,xs.maxOrNull()!!*sx,ys.maxOrNull()!!*sy)
                        }
                    }
                }else{
                    onProgress("PaddleOCR不可用，正在切换 ML Kit 备用识别")
                    var fallback=emptyList<LabOcrBox>()
                    recognizeWithMlKit(bitmap,false,false,{}, {fallback=it})
                    fallback.map{cell->
                        val sx=page.width.toFloat()/bitmap.width;val sy=page.height.toFloat()/bitmap.height
                        CachedPdfTextBox(cell.text,cell.left*sx,cell.top*sy,cell.right*sx,cell.bottom*sy)
                    }
                }
                Json.encodeToString(boxes)
            }finally{bitmap.recycle()}
        }
        val boxes=Json.decodeFromString<List<CachedPdfTextBox>>(encoded)
        if(boxes.isEmpty())listOf(ReflowBlock("第 "+(index+1)+" 页扫描图未识别到文字，可切换原版面查看。"))
        else reflowPdfBoxes(boxes.map{PdfTextBox(it.text,it.left,it.top,it.right,it.bottom)},page.width.toFloat(),page.height.toFloat())
    }
}
@Composable private fun PdfEbookReader(file:File,title:String,onDismiss:()->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    val handle=remember(file.absolutePath,file.lastModified()){runCatching{PdfHandle(file)}.getOrNull()}
    DisposableEffect(handle){onDispose{handle?.close()}}
    var mode by remember(file.absolutePath){mutableStateOf("文字翻页")}
    var fontSize by remember(file.absolutePath){mutableIntStateOf(17)}
    var theme by remember(file.absolutePath){mutableStateOf("白底")}
    var autoCrop by remember(file.absolutePath){mutableStateOf(true)}
    var progress by remember(file.absolutePath){mutableStateOf("")}
    var error by remember(file.absolutePath){mutableStateOf("")}
    if(handle==null||handle.pageCount<=0){CardArea{Label("无法打开 PDF 文件。",14,Peach)};return}
    val bg=when(theme){"护眼"->androidx.compose.ui.graphics.Color(0xFFF4ECD8);"夜间"->androidx.compose.ui.graphics.Color(0xFF1A2229);else->White}
    val fg=when(theme){"护眼"->androidx.compose.ui.graphics.Color(0xFF2D2518);"夜间"->androidx.compose.ui.graphics.Color(0xFFDDE5EC);else->Ink}
    val heading=when(theme){"护眼"->androidx.compose.ui.graphics.Color(0xFF1B4F5C);"夜间"->androidx.compose.ui.graphics.Color(0xFF79C2D0);else->Ocean}
    Column(Modifier.fillMaxSize().background(Paper)){
        Row(Modifier.fillMaxWidth().background(White).padding(horizontal=6.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
            IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭",tint=Ink)}
            Column(Modifier.weight(1f)){Label(title,15,Ink,true);Label("左右滑动翻页 · 扫描PDF可本机OCR",11,Muted)}
        }
        HorizontalDivider(color=Edge)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
            Choices(listOf("文字翻页","原版翻页"),mode){mode=it;error=""}
            if(mode=="文字翻页"){
                OutlinedButton({fontSize=(fontSize-1).coerceAtLeast(13)},enabled=fontSize>13,contentPadding=PaddingValues(horizontal=9.dp,vertical=2.dp)){Text("A-")}
                Label(fontSize.toString()+"sp",12,Ink)
                OutlinedButton({fontSize=(fontSize+1).coerceAtMost(24)},enabled=fontSize<24,contentPadding=PaddingValues(horizontal=9.dp,vertical=2.dp)){Text("A+")}
                Choices(listOf("白底","护眼","夜间"),theme){theme=it}
            }else FilterChip(selected=autoCrop,onClick={autoCrop=!autoCrop},label={Text("自动裁边")})
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()){
            if(mode=="文字翻页"){
                val chars=(maxWidth.value/fontSize.coerceAtLeast(13)).toInt().coerceAtLeast(16)
                val lines=(maxHeight.value/(fontSize*1.72f)).toInt().coerceAtLeast(8)
                val maxChars=(chars*lines).coerceIn(450,1800)
                var textPages by remember(file.absolutePath,maxChars){mutableStateOf<List<List<ReflowBlock>>?>(null)}
                LaunchedEffect(file.absolutePath,maxChars,handle){
                    textPages=null;error="";progress="正在提取 PDF 正文"
                    try{
                        val all=mutableListOf<ReflowBlock>()
                        withContext(Dispatchers.IO){
                            for(i in 0 until handle.pageCount){
                                withContext(Dispatchers.Main){progress="正在处理第 "+(i+1)+" / "+handle.pageCount+" 页"}
                                val blocks=try{extractPdfPageBlocks(ctx,handle,file,i){msg->withContext(Dispatchers.Main){progress=msg}}}
                                catch(e:CancellationException){throw e}
                                catch(e:Exception){listOf(ReflowBlock("第 "+(i+1)+" 页处理失败："+(e.message?:"请切换原版面阅读")))}
                                all+=blocks
                            }
                        }
                        textPages=paginateReflowBlocks(all,maxChars)
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){error=e.message?:"PDF 重排失败"}
                    finally{progress=""}
                }
                val ready=textPages
                if(ready==null)Column(Modifier.fillMaxSize().background(bg).padding(20.dp),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally){
                    CircularProgressIndicator();Spacer(Modifier.height(12.dp));Label(progress.ifBlank{"正在准备阅读内容"},14,Ocean)
                    if(error.isNotBlank())Label(error,13,Peach)
                }else if(ready.isEmpty())Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Label("没有可阅读的文字，请切换原版翻页。",14,Muted)}
                else{
                    val pager=rememberPagerState(pageCount={ready.size})
                    HorizontalPager(state=pager,modifier=Modifier.fillMaxSize()){pageIndex->
                        Column(Modifier.fillMaxSize().background(bg).verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=18.dp)){
                            SelectionContainer{Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                                ready[pageIndex].forEach{block->Text(block.text,color=if(block.isHeading)heading else fg,fontSize=if(block.isHeading)(fontSize+1).sp else fontSize.sp,
                                    lineHeight=((if(block.isHeading)fontSize+1 else fontSize)*1.62f).sp,
                                    fontWeight=if(block.isHeading)FontWeight.Bold else FontWeight.Normal,modifier=Modifier.fillMaxWidth())}
                            }}
                        }
                    }
                    Row(Modifier.fillMaxWidth().background(White).padding(horizontal=12.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
                        TextButton(enabled=pager.currentPage>0,onClick={scope.launch{pager.animateScrollToPage(pager.currentPage-1)}}){Text("上一页")}
                        Label("第 "+(pager.currentPage+1)+" / "+ready.size+" 页",12,Muted)
                        TextButton(enabled=pager.currentPage<ready.lastIndex,onClick={scope.launch{pager.animateScrollToPage(pager.currentPage+1)}}){Text("下一页")}
                    }
                }
            }else{
                val pager=rememberPagerState(pageCount={handle.pageCount})
                HorizontalPager(state=pager,modifier=Modifier.fillMaxSize()){index->
                    val bitmap by produceState<ImageBitmap?>(null,handle,index,autoCrop){
                        value=withContext(Dispatchers.IO){handle.mutex.withLock{runCatching{
                            handle.renderer.openPage(index).use{page->
                                val scale=minOf(2.0f,2200f/maxOf(page.width,page.height).toFloat())
                                val bmp=Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),(page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                                bmp.eraseColor(Color.WHITE);page.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val cropped=if(autoCrop)autoCropWhiteMargins(bmp)else bmp
                                if(cropped!==bmp)bmp.recycle()
                                cropped.asImageBitmap()
                            }
                        }.getOrNull()}}
                    }
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFFDCE5EC)).padding(8.dp),contentAlignment=Alignment.Center){
                        if(bitmap!=null)Image(bitmap!!,contentDescription=title+" 第 "+(index+1)+" 页",contentScale=ContentScale.Fit,modifier=Modifier.fillMaxSize())
                        else CircularProgressIndicator()
                    }
                }
                Row(Modifier.fillMaxWidth().background(White).padding(horizontal=12.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
                    TextButton(enabled=pager.currentPage>0,onClick={scope.launch{pager.animateScrollToPage(pager.currentPage-1)}}){Text("上一页")}
                    Label("第 "+(pager.currentPage+1)+" / "+handle.pageCount+" 页",12,Muted)
                    TextButton(enabled=pager.currentPage<handle.pageCount-1,onClick={scope.launch{pager.animateScrollToPage(pager.currentPage+1)}}){Text("下一页")}
                }
            }
        }
    }
}
@Composable
fun PdfReaderOverlay(file:File,title:String,onDismiss:()->Unit){
    FullScreenReaderHost(onDismiss=onDismiss,color=Paper){PdfEbookReader(file,title,onDismiss)}
}
