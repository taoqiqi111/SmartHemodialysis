package cn.hemo.desk

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

@Serializable data class ArchiveBlob(val chunks:List<String>,val length:Int,val sha256:String)
@Serializable data class ArticleArchive(
    val source:String,val title:String,val account:String="",val author:String="",val published:String="",val captured:String="",
    val snapshot:ArchiveBlob,val html:ArchiveBlob,val images:Map<String,ArchiveBlob>,val pdf:ArchiveBlob,
    val expectedImages:Int,val missing:List<String>,val limitations:List<String>
){
    fun blobs()=listOf(snapshot,html,pdf)+images.values
    fun complete()=missing.isEmpty()&&limitations.isEmpty()&&images.size==expectedImages
}
private const val CHUNK=384*1024
fun archiveHash(b:ByteArray)=MessageDigest.getInstance("SHA-256").digest(b).joinToString(""){"%02x".format(it.toInt() and 255)}
fun archiveBlob(b:ByteArray,out:MutableMap<String,ByteArray>):ArchiveBlob{
    require(b.isNotEmpty()&&b.size<=24*1024*1024){"归档附件过大"}
    val ids=b.asList().indices.step(CHUNK).map{i->uid().also{out[it]=b.copyOfRange(i,minOf(i+CHUNK,b.size))}}
    return ArchiveBlob(ids,b.size,archiveHash(b))
}
fun validateArchive(a:ArticleArchive){
    require(runCatching{URI(a.source).let{it.scheme=="https"&&it.host=="mp.weixin.qq.com"&&it.rawUserInfo==null&&(it.port==-1||it.port==443)&&it.rawFragment==null}}.getOrDefault(false)&&a.expectedImages in 0..2000&&a.images.size<=a.expectedImages&&a.images.size<=120){"公众号归档索引无效"}
    require(a.images.keys.all{allowedReaderImage(it)==it})
    val blobs=a.blobs();val ids=blobs.flatMap{it.chunks}
    require(ids.distinct().size==ids.size&&blobs.sumOf{it.length.toLong()}<=36L*1024*1024)
    require(blobs.all{it.length in 1..24*1024*1024&&it.chunks.size==(it.length+CHUNK-1)/CHUNK&&it.sha256.matches(Regex("[0-9a-f]{64}"))&&it.chunks.all{c->c.matches(Regex("[a-zA-Z0-9-]{1,80}"))&&c!="state"}})
}
fun archiveIds(r:Record):List<String> = r.articleArchive?.blobs()?.flatMap{it.chunks}.orEmpty()
suspend fun readArchiveBlob(blob:ArchiveBlob,read:suspend (String)->ByteArray?):ByteArray{
    require(blob.length in 1..24*1024*1024&&blob.chunks.size==(blob.length+CHUNK-1)/CHUNK)
    val out=ByteArrayOutputStream(blob.length)
    for(id in blob.chunks){
        val bytes=read(id)?:error("归档附件缺失")
        require(bytes.isNotEmpty()&&bytes.size<=CHUNK&&out.size()+bytes.size<=blob.length)
        out.write(bytes)
    }
    return out.toByteArray().also{require(it.size==blob.length&&archiveHash(it)==blob.sha256){"归档附件校验失败"}}
}
data class ArchiveDraft(val archive:ArticleArchive,val files:Map<String,ByteArray>,val text:String)
data class WechatSource(val title:String,val account:String,val author:String,val published:String,val fragment:String,val text:String,val imageUrls:List<String>,val unsupported:Int,val limitations:List<String>)
fun parseWechatArchiveSource(html:String):WechatSource{
    require(html.length<=8_000_000)
    val d=Jsoup.parse(html)
    if(d.selectFirst("#js_content")==null||html.contains("环境异常，请完成验证")||html.contains("wappoc_appmsgcaptcha"))error("无法访问完整正文，请在微信核对或使用截图导入")
    val root=d.selectFirst("#js_content")!!.clone()
    fun meta(p:String)=d.selectFirst("meta[property="+p+"]")?.attr("content").orEmpty()
    val title=d.selectFirst("#activity-name")?.text().orEmpty().ifBlank{meta("og:title")}.ifBlank{"微信公众号文章"}
    val account=d.selectFirst("#js_name")?.text().orEmpty().ifBlank{meta("og:author")}
    val author=d.selectFirst("#js_author_name,#author")?.text().orEmpty()
    val published=d.selectFirst("#publish_time")?.text().orEmpty()
    val limitations=mutableListOf<String>()
    if(root.select("video,audio,iframe,mpvideo,mpvoice,mp-common-profile,svg,canvas,math").isNotEmpty())limitations+="含视频、音频、动态组件或矢量公式，仅保留静态图文及网页快照"
    if(root.select("[style]").any{e->e.attr("style").lowercase(java.util.Locale.ROOT).let{it.contains("background-image")||it.contains("url(")}})limitations+="存在背景图片或外部样式资源，未承诺还原"
    var unsupported=0
    val urls=linkedSetOf<String>()
    root.select("img").forEach{e->
        val url=allowedReaderImage(e.attr("data-src").ifBlank{e.attr("src")})
        e.removeAttr("src");e.removeAttr("srcset");e.removeAttr("data-src");e.removeAttr("data-reader-url");e.removeAttr("data-reader-figure")
        if(url==null){unsupported++;e.attr("alt","原文图片地址不受支持")}
        else{urls+=url;e.attr("data-reader-url",url);e.attr("alt","原文图片")}
    }
    val text=root.wholeText().trim().ifBlank{root.text()}
    require(text.isNotBlank()||urls.isNotEmpty()){"正文为空"}
    val header="<h1>"+readerEscape(title)+"</h1><p><small>"+readerEscape(listOf(account,author,published).filter{it.isNotBlank()}.joinToString(" · "))+"</small></p>"
    return WechatSource(title,account,author,published,cleanReaderFragment(header+root.html()),text,urls.toList(),unsupported,limitations)
}
private fun publicWechatBytes(url:String,max:Int,article:Boolean):ByteArray{
    val u=URI(url)
    require(u.scheme=="https"&&u.rawUserInfo==null&&(u.port==-1||u.port==443)&&u.rawFragment==null)
    require(if(article)u.host=="mp.weixin.qq.com" else allowedReaderImage(url)==url)
    val c=u.toURL().openConnection() as HttpURLConnection
    try{
        c.connectTimeout=15000;c.readTimeout=30000;c.instanceFollowRedirects=false;c.useCaches=false
        c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 17) AppleWebKit/537.36 Mobile Safari/537.36")
        if(!article)c.setRequestProperty("Referer","https://mp.weixin.qq.com/")
        require(c.responseCode==200){"公开资源返回 HTTP "+c.responseCode+"；不绕过访问限制"}
        val out=ByteArrayOutputStream()
        c.inputStream.use{input->val buf=ByteArray(8192);while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=max){"资源超过大小上限"};out.write(buf,0,n)}}
        return out.toByteArray()
    }finally{c.disconnect()}
}
fun archiveImageData(b:ByteArray):String?{
    if(b.size !in 12..4_000_000)return null
    val mime=when{
        (b[0].toInt() and 255)==137&&b.copyOfRange(1,4).contentEquals(byteArrayOf(80,78,71))->"png"
        (b[0].toInt() and 255)==255&&(b[1].toInt() and 255)==216->"jpeg"
        String(b,0,6,Charsets.US_ASCII) in setOf("GIF87a","GIF89a")->"gif"
        String(b,0,4,Charsets.US_ASCII)=="RIFF"&&String(b,8,4,Charsets.US_ASCII)=="WEBP"->"webp"
        else->return null
    }
    val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    BitmapFactory.decodeByteArray(b,0,b.size,opts)
    if(opts.outWidth<=0||opts.outHeight<=0||opts.outWidth.toLong()*opts.outHeight>12_000_000)return null
    return "data:image/"+mime+";base64,"+Base64.getEncoder().encodeToString(b)
}
/** A4 derived reading copy. Text is drawn using native text layout, not page screenshots. Original HTML and raster assets are retained independently. */
private suspend fun archivePdf(fragment:String,images:Map<String,ByteArray>,source:String,partial:Boolean):ByteArray{
    val doc=PdfDocument();val width=595;val height=842;val margin=38;val usable=width-2*margin
    var number=0;var page:PdfDocument.Page?=null;var y=margin.toFloat()
    val footer=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.DKGRAY;textSize=9f}
    fun finish(){page?.let{it.canvas.drawText("SmartHemodialysis · "+number,margin.toFloat(),height-18f,footer);doc.finishPage(it)};page=null}
    fun next(){finish();require(++number<=250){"PDF 超过250页"};page=doc.startPage(PdfDocument.PageInfo.Builder(width,height,number).create());y=margin.toFloat()}
    fun text(s:String,size:Float=12f,bold:Boolean=false){
        if(s.isBlank())return
        val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.BLACK;textSize=size;typeface=Typeface.create("sans-serif",if(bold)Typeface.BOLD else Typeface.NORMAL)}
        val layout=StaticLayout.Builder.obtain(s,0,s.length,paint,usable).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(3f,1.1f).build()
        var line=0
        while(line<layout.lineCount){
            if(page==null)next()
            val top=layout.getLineTop(line)
            var end=line
            while(end<layout.lineCount&&layout.getLineTop(end+1)-top<=height-margin-y-12)end++
            if(end==line){next();continue}
            val h=layout.getLineTop(end)-top
            val c=page!!.canvas;c.save();c.clipRect(margin.toFloat(),y,(width-margin).toFloat(),y+h);c.translate(margin.toFloat(),y-top);layout.draw(c);c.restore()
            y+=h+5;line=end
            if(line<layout.lineCount)next()
        }
    }
    fun picture(url:String,alt:String){
        val b=images[url]
        if(b==null){text("〔图片缺失："+alt+"〕");return}
        val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeByteArray(b,0,b.size,opts)
        var sample=1
        while(maxOf(opts.outWidth,opts.outHeight)/sample>1800)sample*=2
        val bitmap=BitmapFactory.decodeByteArray(b,0,b.size,BitmapFactory.Options().apply{inSampleSize=sample})
        if(bitmap==null){text("〔图片解码失败，请核对HTML原件〕");return}
        try{
            val scale=minOf(usable.toFloat()/bitmap.width,(height-2*margin-24f)/bitmap.height,1f)
            val w=bitmap.width*scale;val h=bitmap.height*scale
            if(page==null||y+h>height-margin-12)next()
            val x=(width-w)/2f
            page!!.canvas.drawBitmap(bitmap,null,RectF(x,y,x+w,y+h),Paint(Paint.FILTER_BITMAP_FLAG))
            y+=h+10
        }finally{bitmap.recycle()}
    }
    suspend fun walk(node:Node,depth:Int){
        currentCoroutineContext().ensureActive();require(depth<=90)
        if(node is TextNode){text(node.wholeText.trim());return}
        if(node !is Element)return
        val tag=node.tagName()
        if(tag=="img"){picture(node.attr("data-reader-url"),node.attr("alt"));return}
        if(tag=="table"){
            text("〔原文表格：逐行排版；完整表格见HTML〕",11f,true)
            node.select("tr").forEach{row->
                text(row.children().joinToString("  |  "){it.text()})
                row.select("img").forEach{picture(it.attr("data-reader-url"),it.attr("alt"))}
            };return
        }
        val block=tag in setOf("p","li","h1","h2","h3","h4","h5","h6","blockquote","figcaption","pre")
        if(block&&node.select("img,table,p,div,section,ul,ol").isEmpty()){
            text(node.wholeText().trim(),if(tag=="h1")20f else if(tag.startsWith("h"))15f else 12f,tag.startsWith("h"));return
        }
        // Keep inline text on either side of embedded images in source order.
        val buffer=StringBuilder()
        fun flush(){if(buffer.isNotBlank()){text(buffer.toString().trim());buffer.setLength(0)}}
        for(child in node.childNodes()){
            if(child is TextNode)buffer.append(child.wholeText)
            else if(child is Element&&child.tagName() in setOf("span","strong","b","em","i","u","sup","sub","a","small","br")&&child.select("img,table,p,div").isEmpty()){
                if(child.tagName()=="br")buffer.append('\n') else buffer.append(child.wholeText())
            }else{flush();walk(child,depth+1)}
        }
        flush()
    }
    try{
        next();text("公众号归档 · 手机适配PDF（派生版）",10f,true)
        text(source,9f)
        if(partial)text("部分归档：存在未下载或不支持的资源，请核对原网页。",11f,true)
        walk(Jsoup.parseBodyFragment(fragment).body(),0)
        finish()
        return ByteArrayOutputStream().use{out->doc.writeTo(out);out.toByteArray().also{require(it.size in 1..24*1024*1024){"PDF 超过24MB"}}}
    }finally{finish();doc.close()}
}
suspend fun fetchWechatArchive(rawUrl:String,progress:suspend (String)->Unit):ArchiveDraft=withContext(Dispatchers.IO){
    val uri=URI(rawUrl.trim())
    require(uri.scheme=="https"&&uri.host=="mp.weixin.qq.com"&&uri.rawUserInfo==null&&(uri.port==-1||uri.port==443)&&uri.rawFragment==null){"请输入 HTTPS 公众号文章链接"}
    val url=uri.toASCIIString()
    progress("读取公开文章原始网页")
    val snapshot=publicWechatBytes(url,5_000_000,true)
    val art=parseWechatArchiveSource(snapshot.toString(Charsets.UTF_8))
    val images=linkedMapOf<String,ByteArray>();val missing=mutableListOf<String>()
    val limits=art.limitations.toMutableList()
    if(art.unsupported>0)limits+="有 "+art.unsupported+" 个图片位置无法识别或不在允许域名"
    var total=0
    for((i,u) in art.imageUrls.withIndex()){
        ensureActive()
        progress("归档图片 "+(i+1)+"/"+art.imageUrls.size)
        if(i>=120||total>=16_000_000){missing+=u;continue}
        try{
            val b=publicWechatBytes(u,minOf(4_000_000,16_000_000-total),false)
            require(archiveImageData(b)!=null){"不支持的图像"}
            images[u]=b;total+=b.size
        }catch(e:CancellationException){throw e}catch(e:Exception){missing+=u}
    }
    progress("在本机生成PDF并计算附件校验值")
    val pdf=archivePdf(art.fragment,images,url,missing.isNotEmpty()||limits.isNotEmpty())
    val files=linkedMapOf<String,ByteArray>()
    val a=ArticleArchive(url,art.title,art.account,art.author,art.published,java.time.Instant.now().toString(),
        archiveBlob(snapshot,files),archiveBlob(art.fragment.toByteArray(),files),images.mapValues{archiveBlob(it.value,files)},archiveBlob(pdf,files),
        art.imageUrls.size,missing,limits)
    validateArchive(a)
    ArchiveDraft(a,files,art.text)
}
