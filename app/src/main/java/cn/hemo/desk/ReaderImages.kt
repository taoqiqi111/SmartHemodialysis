package cn.hemo.desk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.net.HttpURLConnection
import java.util.Base64
import java.util.zip.ZipInputStream
import org.jsoup.Jsoup

private fun boundedReaderBytes(input:InputStream,max:Int):ByteArray{
    require(max>=0)
    val out=ByteArrayOutputStream();val buf=ByteArray(8192)
    while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=max){"图片或资源包超过大小限制"};out.write(buf,0,n)}
    return out.toByteArray()
}
private fun rasterData(b:ByteArray):String?{
    if(b.size<12)return null
    val mime=when{
        (b[0].toInt() and 255)==137&&b.copyOfRange(1,4).contentEquals(byteArrayOf(80,78,71))->"png"
        (b[0].toInt() and 255)==255&&(b[1].toInt() and 255)==216->"jpeg"
        String(b,0,6,Charsets.US_ASCII) in setOf("GIF87a","GIF89a")->"gif"
        String(b,0,4,Charsets.US_ASCII)=="RIFF"&&String(b,8,4,Charsets.US_ASCII)=="WEBP"->"webp"
        else->return null
    }
    val opts=android.graphics.BitmapFactory.Options().apply{inJustDecodeBounds=true}
    android.graphics.BitmapFactory.decodeByteArray(b,0,b.size,opts)
    if(opts.outWidth<=0||opts.outHeight<=0||opts.outWidth.toLong()*opts.outHeight>12_000_000)return null
    return "data:image/"+mime+";base64,"+Base64.getEncoder().encodeToString(b)
}
private fun readerGet(url:String,max:Int):ByteArray{
    val c=URI(url).toURL().openConnection() as HttpURLConnection
    try{
        c.connectTimeout=12000;c.readTimeout=25000;c.instanceFollowRedirects=false;c.useCaches=false
        require(c.responseCode==200){"公开资源 HTTP "+c.responseCode}
        return c.inputStream.use{boundedReaderBytes(it,max)}
    }finally{c.disconnect()}
}
/** User-initiated public resources only; no cookies, API keys, redirects or remote WebView requests. */
suspend fun loadReaderImages(fragment:String,pmcid:String):Map<String,String> = withContext(Dispatchers.IO){
    val dom=Jsoup.parseBodyFragment(cleanReaderFragment(fragment))
    val names=dom.select("img[data-reader-figure]").map{it.attr("data-reader-figure")}.distinct().take(40).toSet()
    val urls=dom.select("img[data-reader-url]").mapNotNull{allowedReaderImage(it.attr("data-reader-url"))}.distinct().take(20)
    val out=linkedMapOf<String,String>();var total=0
    if(names.isNotEmpty()&&pmcid.matches(Regex("PMC[0-9]+"))){
        val zip=readerGet("https://www.ebi.ac.uk/europepmc/webservices/rest/"+pmcid+"/supplementaryFiles",24_000_000)
        val seen=mutableSetOf<String>();var expanded=0;var count=0
        ZipInputStream(zip.inputStream()).use{z->
            while(true){
                ensureActive();val entry=z.nextEntry?:break
                require(++count<=500){"资源包条目过多"}
                val name=entry.name.substringAfterLast('/').substringAfterLast('\\')
                val bytes=boundedReaderBytes(z,minOf(8_000_000,40_000_000-expanded))
                expanded+=bytes.size
                if(!entry.isDirectory&&name in names){
                    if(!seen.add(name))out.remove(name)
                    else if(bytes.size<=3_000_000&&total+bytes.size<=12_000_000){
                        rasterData(bytes)?.let{out[name]=it;total+=bytes.size}
                    }
                }
                z.closeEntry()
            }
        }
    }
    for(url in urls){
        ensureActive()
        if(total>=12_000_000)break
        try{
            val b=readerGet(url,minOf(3_000_000,12_000_000-total))
            rasterData(b)?.let{out[url]=it;total+=b.size}
        }catch(e:Exception){if(e is kotlinx.coroutines.CancellationException)throw e}
    }
    out
}
