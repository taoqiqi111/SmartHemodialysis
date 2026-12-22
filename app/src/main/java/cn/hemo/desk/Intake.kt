package cn.hemo.desk

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Page(val id:String=uid(),val bytes:ByteArray,val raw:String,val error:String="",val originalRaw:String="")

private fun readUriBytes(c:Context,uri:Uri,maxBytes:Int=30*1024*1024):ByteArray{
    val resolver=c.contentResolver
    val stream=resolver.openInputStream(uri)?:error("无法打开图片流")
    return stream.use{input->
        val out=ByteArrayOutputStream()
        val buf=ByteArray(16384)
        while(true){
            val n=input.read(buf)
            if(n<0)break
            if(out.size()+n>maxBytes) error("图片过大（超过 30 MB），请压缩或截屏后重试")
            out.write(buf,0,n)
        }
        val data=out.toByteArray()
        require(data.isNotEmpty()){"图片内容为空"}
        data
    }
}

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

private fun labOcrText(vision:com.google.mlkit.vision.text.Text,width:Int):String{
    val boxes=vision.textBlocks.flatMap{it.lines}.flatMap{line->
        val parts=line.elements.mapNotNull{e->e.boundingBox?.let{b->LabOcrBox(e.text,b.left,b.top,b.right,b.bottom)}}
        if(parts.isNotEmpty())parts else listOfNotNull(line.boundingBox?.let{b->LabOcrBox(line.text,b.left,b.top,b.right,b.bottom)})
    }
    return reconstructLabTable(boxes,width).ifBlank{vision.text}
}

suspend fun scan(c:Context,uri:Uri,labTable:Boolean=false):Page=withContext(Dispatchers.IO) {
    require(uri.scheme=="content"||uri.scheme=="file"){"仅允许选中的本机文件"}
    val rawBytes=readUriBytes(c,uri)
    val decoded=runCatching{decodeWithImageDecoder(rawBytes)}.getOrElse{decodeWithBitmapFactory(rawBytes)}
    val bitmap=ensureSoftwareArgb(decoded)
    val bytes=ByteArrayOutputStream().use{
        bitmap.compress(Bitmap.CompressFormat.JPEG,90,it)
        it.toByteArray()
    }
    var original=""
    val job=runCatching {
        val reader=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try{
            suspendCancellableCoroutine<com.google.mlkit.vision.text.Text>{co->
                reader.process(InputImage.fromBitmap(bitmap,0))
                    .addOnSuccessListener{if(co.isActive)co.resume(it)}
                    .addOnFailureListener{if(co.isActive)co.resumeWithException(it)}
                    .addOnCanceledListener{co.cancel()}
            }.let{original=it.text;if(labTable)labOcrText(it,bitmap.width) else it.text}
        } finally {reader.close()}
    }
    ensureActive()
    val err=when{
        job.isFailure->"识别失败：${job.exceptionOrNull()?.message?.take(60)?:"请查看图片后手录"}"
        job.getOrNull().isNullOrBlank()->"未识别到文字，请查看图片后手录"
        else->""
    }
    Page(bytes=bytes,raw=job.getOrDefault(""),error=err,originalRaw=original)
}
