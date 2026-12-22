package cn.hemo.desk

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.*
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringReader
import java.nio.ByteBuffer
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Page(val id:String=uid(),val bytes:ByteArray,val raw:String,val error:String="",val originalRaw:String="",val cells:List<LabOcrBox> = emptyList())
data class ImportedDocument(val title:String,val format:String,val text:String,val pages:List<Page> = emptyList(),val error:String="",val pdfFile:String="",val pageCount:Int=0)

private fun readUriBytes(c:Context,uri:Uri,maxBytes:Int=50*1024*1024):ByteArray{
    val resolver=c.contentResolver
    val stream=resolver.openInputStream(uri)?:error("无法打开文件流")
    return stream.use{input->
        val out=ByteArrayOutputStream()
        val buf=ByteArray(16384)
        while(true){
            val n=input.read(buf)
            if(n<0)break
            if(out.size()+n>maxBytes) error("文件过大（超过 50 MB），请压缩或拆分后重试")
            out.write(buf,0,n)
        }
        val data=out.toByteArray()
        require(data.isNotEmpty()){"文件内容为空"}
        data
    }
}

private fun queryDisplayName(c:Context,uri:Uri):String=runCatching{
    c.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{cur->
        if(cur.moveToFirst()) cur.getString(0) else ""
    }.orEmpty()
}.getOrDefault("")

private fun decodeWithImageDecoder(data:ByteArray):Bitmap{
    val source=ImageDecoder.createSource(ByteBuffer.wrap(data))
    return ImageDecoder.decodeBitmap(source){decoder,info,_->
        decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.isMutableRequired=false
        val w=info.size.width
        val h=info.size.height
        val longest=maxOf(w,h)
        if(longest>3200){
            val scale=3200f/longest
            decoder.setTargetSize(maxOf(1,(w*scale).toInt()),maxOf(1,(h*scale).toInt()))
        }
    }
}

private fun decodeWithBitmapFactory(data:ByteArray):Bitmap{
    val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    BitmapFactory.decodeByteArray(data,0,data.size,bounds)
    require(bounds.outWidth>0 && bounds.outHeight>0){"无法解析图片尺寸"}
    var sample=1
    while(maxOf(bounds.outWidth,bounds.outHeight)/sample>3200) sample*=2
    val opts=BitmapFactory.Options().apply{
        inSampleSize=sample
        inPreferredConfig=Bitmap.Config.ARGB_8888
    }
    val raw=BitmapFactory.decodeByteArray(data,0,data.size,opts)?:error("无法解码图片")
    val angle=runCatching{ExifInterface(ByteArrayInputStream(data)).rotationDegrees}.getOrNull()?:0
    return if(angle==0) raw else{
        val rotated=Bitmap.createBitmap(raw,0,0,raw.width,raw.height,Matrix().apply{postRotate(angle.toFloat())},true)
        if(rotated!==raw) raw.recycle()
        rotated
    }
}

private fun ensureSoftwareArgb(src:Bitmap):Bitmap{
    if(src.config==Bitmap.Config.ARGB_8888) return src
    return src.copy(Bitmap.Config.ARGB_8888,false)?:src
}

// Reconstruct table reading order using ML Kit bounding boxes so two-column lab reports keep rows aligned.
private fun extractStructuredText(visionText:Text,imageWidth:Int):String{
    val lines=visionText.textBlocks.flatMap{it.lines}.filter{it.boundingBox!=null&&it.text.isNotBlank()}
    if(lines.isEmpty()) return visionText.text
    val isTwoColumnTable=lines.count{it.text.contains("检验项目")||it.text.contains("项目名称")} >= 2 ||
        (imageWidth>0 && lines.count{it.boundingBox!!.centerX()<imageWidth*0.48}>=8 && lines.count{it.boundingBox!!.centerX()>imageWidth*0.52}>=8)
    fun groupIntoRows(subset:List<Text.Line>):List<String>{
        val sorted=subset.sortedBy{it.boundingBox!!.centerY()}
        val rows=mutableListOf<MutableList<Text.Line>>()
        for(line in sorted){
            val cy=line.boundingBox!!.centerY()
            val h=maxOf(16,line.boundingBox!!.height())
            val bucket=rows.lastOrNull()
            if(bucket!=null && kotlin.math.abs(bucket.map{it.boundingBox!!.centerY()}.average()-cy) <= h*0.65){
                bucket+=line
            }else{
                rows+=mutableListOf(line)
            }
        }
        return rows.map{row->row.sortedBy{it.boundingBox!!.left}.joinToString(" "){it.text.trim()}}
    }
    return if(isTwoColumnTable && imageWidth>0){
        val mid=imageWidth/2
        val headerLines=lines.filter{it.boundingBox!!.width()>imageWidth*0.42 || it.text.contains("医院") || it.text.contains("采样时间") || it.text.contains("报告时间")}
        val bodyLines=lines.filterNot{it in headerLines}
        val left=bodyLines.filter{it.boundingBox!!.centerX()<mid}
        val right=bodyLines.filter{it.boundingBox!!.centerX()>=mid}
        (groupIntoRows(headerLines)+groupIntoRows(left)+groupIntoRows(right)).joinToString("\n")
    }else{
        groupIntoRows(lines).joinToString("\n")
    }
}

private fun labOcrText(vision:com.google.mlkit.vision.text.Text,width:Int):String{
    val boxes=vision.textBlocks.flatMap{it.lines}.flatMap{line->
        val parts=line.elements.mapNotNull{e->e.boundingBox?.let{b->LabOcrBox(e.text,b.left,b.top,b.right,b.bottom)}}
        if(parts.isNotEmpty())parts else listOfNotNull(line.boundingBox?.let{b->LabOcrBox(line.text,b.left,b.top,b.right,b.bottom)})
    }
    return reconstructLabTable(boxes,width).ifBlank{vision.text}
}


internal suspend fun recognizeWithMlKit(
    bitmap:Bitmap,labTable:Boolean,rosterTable:Boolean,onRaw:(String)->Unit,onCells:(List<LabOcrBox>)->Unit
):String{
    val reader=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    try{
        val vision=suspendCancellableCoroutine<Text>{co->
            reader.process(InputImage.fromBitmap(bitmap,0))
                .addOnSuccessListener{if(co.isActive)co.resume(it)}
                .addOnFailureListener{if(co.isActive)co.resumeWithException(it)}
                .addOnCanceledListener{co.cancel()}
        }
        onRaw(vision.text)
        val cells=vision.textBlocks.flatMap{it.lines}.flatMap{line->
            val parts=line.elements.mapNotNull{e->e.boundingBox?.let{b->LabOcrBox(e.text,b.left,b.top,b.right,b.bottom)}}
            if(parts.isNotEmpty())parts else listOfNotNull(line.boundingBox?.let{b->LabOcrBox(line.text,b.left,b.top,b.right,b.bottom)})
        }
        onCells(cells)
        return if(rosterTable)reconstructRoster(cells) else if(labTable)labOcrText(vision,bitmap.width) else extractStructuredText(vision,bitmap.width)
    }finally{reader.close()}
}

private suspend fun recognizeBitmap(
    context:Context,bitmap:Bitmap,labTable:Boolean=false,rosterTable:Boolean=false,
    onRaw:(String)->Unit={},onCells:(List<LabOcrBox>)->Unit={},onWarning:(String)->Unit={},onProgress:suspend(String)->Unit={}
):Result<String>{
    val primary=runCatching{
        onProgress("准备 PaddleOCR PP-OCRv6-small 模型")
        val result=PaddleOcrRuntime.recognize(context,bitmap,onProgress)
        val cells=result.results.mapNotNull{line->
            if(line.text.isBlank()||line.box.points.isEmpty())null else{
                val xs=line.box.points.map{it.x};val ys=line.box.points.map{it.y}
                val left=xs.minOrNull()!!.toInt().coerceIn(0,bitmap.width-1)
                val top=ys.minOrNull()!!.toInt().coerceIn(0,bitmap.height-1)
                val right=xs.maxOrNull()!!.toInt().coerceIn(left+1,bitmap.width)
                val bottom=ys.maxOrNull()!!.toInt().coerceIn(top+1,bitmap.height)
                LabOcrBox(line.text,left,top,right,bottom)
            }
        }
        val raw=result.results.joinToString("\n"){it.text}.trim()
        onRaw(raw)
        onCells(cells)
        val low=result.results.count{it.confidence<0.75f}
        if(low>0)onWarning("PaddleOCR 有 "+low+" 行置信度低于0.75，请重点核对小数点、单位和患者身份。")
        onProgress("PaddleOCR 本机识别完成，正在整理表格")
        val structured=when{
            rosterTable->reconstructRoster(cells)
            labTable->reconstructLabTable(cells,bitmap.width)
            else->raw
        }
        require(structured.isNotBlank()){"PaddleOCR 未识别到可用文字"}
        structured
    }
    if(primary.isSuccess)return primary
    val reason=primary.exceptionOrNull()?.message?.take(80)?:"模型加载失败"
    onWarning("PaddleOCR 未成功（"+reason+"），已回退至 Google ML Kit 本机识别。")
    onProgress("正在使用 ML Kit 备用识别")
    val fallback=runCatching{recognizeWithMlKit(bitmap,labTable,rosterTable,onRaw,onCells)}
    return if(fallback.isSuccess)fallback else Result.failure(
        IllegalStateException("PaddleOCR："+reason+"；ML Kit："+(fallback.exceptionOrNull()?.message?: "识别失败"))
    )
}

suspend fun scan(
    c:Context,uri:Uri,labTable:Boolean=false,rosterTable:Boolean=false,onProgress:(String)->Unit={}
):Page=withContext(Dispatchers.IO){
    require(uri.scheme=="content"||uri.scheme=="file"){"仅允许选中的本机文件"}
    val rawBytes=readUriBytes(c,uri)
    val decoded=runCatching{decodeWithImageDecoder(rawBytes)}.getOrElse{decodeWithBitmapFactory(rawBytes)}
    val bitmap=ensureSoftwareArgb(decoded)
    val width=bitmap.width;val height=bitmap.height
    val bytes=ByteArrayOutputStream().use{
        bitmap.compress(Bitmap.CompressFormat.JPEG,90,it)
        it.toByteArray()
    }
    var original=""
    var engineWarning=""
    var ocrCells=emptyList<LabOcrBox>()
    val job=try{
        recognizeBitmap(c,bitmap,labTable,rosterTable,{original=it},{ocrCells=it},{engineWarning=it},{message->
            withContext(Dispatchers.Main){onProgress(message)}
        })
    }finally{
        if(!bitmap.isRecycled)bitmap.recycle()
        if(decoded!==bitmap&&!decoded.isRecycled)decoded.recycle()
    }
    ensureActive()
    val err=when{
        job.isFailure->"识别失败："+(job.exceptionOrNull()?.message?.take(100)?:"请查看图片后手录")
        job.getOrNull().isNullOrBlank()->if(rosterTable)"未识别到明确的姓名及患者ID表头，请手工整理文本" else "未识别到文字，请查看图片后手录"
        else->""
    }
    val quality=if(minOf(width,height)<600)"图片分辨率偏低，请核对小数点、单位及身份字段" else ""
    Page(bytes=bytes,raw=job.getOrDefault(""),error=listOf(err,quality,engineWarning).filter{it.isNotBlank()}.joinToString("；"),originalRaw=original,cells=ocrCells)
}

private fun parseDocxText(data:ByteArray):String{
    var xml=""
    ZipInputStream(ByteArrayInputStream(data)).use{zis->
        var entry=zis.nextEntry
        while(entry!=null){
            if(entry.name.equals("word/document.xml",true)){
                val out=ByteArrayOutputStream()
                val buf=ByteArray(8192)
                while(true){
                    val n=zis.read(buf)
                    if(n<0) break
                    out.write(buf,0,n)
                }
                xml=out.toString("UTF-8")
                break
            }
            entry=zis.nextEntry
        }
    }
    if(xml.isBlank()) throw IllegalArgumentException("未在 DOCX 中找到正文")
    val factory=SAXParserFactory.newInstance()
    runCatching{factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true)}
    runCatching{factory.setFeature("http://xml.org/sax/features/external-general-entities",false)}
    val parser=factory.newSAXParser()
    val sb=StringBuilder()
    var inText=false
    parser.parse(InputSource(StringReader(xml)),object:DefaultHandler(){
        override fun startElement(uri:String?,localName:String?,qName:String,attributes:Attributes?){
            if(qName=="w:t"||qName.endsWith(":t")) inText=true
        }
        override fun characters(ch:CharArray,start:Int,length:Int){
            if(inText) sb.append(ch,start,length)
        }
        override fun endElement(uri:String?,localName:String?,qName:String){
            if(qName=="w:t"||qName.endsWith(":t")) inText=false
            if(qName=="w:p"||qName.endsWith(":p")) sb.append('\n')
        }
    })
    return sb.toString().lines().map{it.trim()}.filter{it.isNotBlank()}.joinToString("\n")
}

private fun stripHtmlTags(raw:String):String=raw
    .replace(Regex("(?is)<script[^>]*>.*?</script>")," ")
    .replace(Regex("(?is)<style[^>]*>.*?</style>")," ")
    .replace(Regex("(?i)<(?:br|/p|/div|/h[1-6]|/li)[^>]*>"),"\n")
    .replace(Regex("<[^>]+>")," ")
    .replace("&nbsp;"," ")
    .replace("&lt;","<")
    .replace("&gt;",">")
    .replace("&amp;","&")
    .lines().map{it.replace(Regex("\\s+")," ").trim()}.filter{it.isNotBlank()}.joinToString("\n")

private suspend fun importPdf(c:Context,data:ByteArray,title:String):ImportedDocument{
    val (fileName,pageCount)=savePdfBytes(c,data,"pdf")
    return ImportedDocument(title=title,format="PDF",text="",pages=emptyList(),pdfFile=fileName,pageCount=pageCount)
}

suspend fun importDocument(c:Context,uri:Uri):ImportedDocument=withContext(Dispatchers.IO){
    val name=queryDisplayName(c,uri)
    val mime=c.contentResolver.getType(uri).orEmpty().lowercase()
    val ext=name.substringAfterLast('.'," ").lowercase().trim()
    val data=readUriBytes(c,uri)
    val title=name.substringBeforeLast('.').ifBlank{"导入资料"}
    val isPdf=ext=="pdf"||mime.contains("pdf")||(data.size>=4 && data[0]=='%'.code.toByte() && data[1]=='P'.code.toByte() && data[2]=='D'.code.toByte() && data[3]=='F'.code.toByte())
    val isImage=mime.startsWith("image/")||ext in setOf("jpg","jpeg","png","webp","heic","heif","bmp")
    val isDocx=ext=="docx"||mime.contains("wordprocessingml")||(data.size>=2 && data[0]=='P'.code.toByte() && data[1]=='K'.code.toByte())
    when{
        isPdf->importPdf(c,data,title)
        isImage->{
            val pg=scan(c,uri)
            ImportedDocument(title,"图片 OCR",pg.raw,listOf(pg),pg.error)
        }
        isDocx->{
            val txt=runCatching{parseDocxText(data)}.getOrElse{throw IllegalArgumentException("无法解析 DOCX：${it.message}")}
            ImportedDocument(title,"DOCX",txt)
        }
        ext in setOf("html","htm")||mime.contains("html")->ImportedDocument(title,"HTML",stripHtmlTags(data.toString(Charsets.UTF_8)))
        ext=="md"->ImportedDocument(title,"Markdown",data.toString(Charsets.UTF_8))
        ext=="csv"->ImportedDocument(title,"CSV",data.toString(Charsets.UTF_8))
        ext=="json"->ImportedDocument(title,"JSON",data.toString(Charsets.UTF_8))
        ext=="xml"->ImportedDocument(title,"XML",data.toString(Charsets.UTF_8))
        else->ImportedDocument(title,ext.uppercase().ifBlank{"TXT"},data.toString(Charsets.UTF_8))
    }
}
