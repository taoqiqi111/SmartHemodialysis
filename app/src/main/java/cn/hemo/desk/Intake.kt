package cn.hemo.desk

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Page(val id:String=uid(),val bytes:ByteArray,val raw:String,val error:String="")
suspend fun scan(c:Context,uri:Uri):Page=withContext(Dispatchers.IO) {
    require(uri.scheme=="content"){"仅允许选中的本机文件"}
    val resolver=c.contentResolver
    val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    resolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,opts)}
    require(opts.outWidth>0 && opts.outHeight>0){"无法打开图片"}
    opts.inJustDecodeBounds=false
    while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>3600) opts.inSampleSize*=2
    val img=resolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,opts)}?:error("无法解码图片")
    val angle=runCatching{resolver.openInputStream(uri)?.use{ExifInterface(it).rotationDegrees}}.getOrNull()?:0
    val bitmap=if(angle==0)img else Bitmap.createBitmap(img,0,0,img.width,img.height,Matrix().apply{postRotate(angle.toFloat())},true)
    val bytes=ByteArrayOutputStream().use{bitmap.compress(Bitmap.CompressFormat.JPEG,90,it);it.toByteArray()}
    val job=runCatching {
        val reader=TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try{
            suspendCancellableCoroutine<String>{co->
                reader.process(InputImage.fromBitmap(bitmap,0))
                    .addOnSuccessListener{if(co.isActive)co.resume(it.text)}
                    .addOnFailureListener{if(co.isActive)co.resumeWithException(it)}
                    .addOnCanceledListener{co.cancel()}
            }
        } finally {reader.close()}
    }
    ensureActive()
    Page(bytes=bytes,raw=job.getOrDefault(""),error=if(job.isFailure)"识别失败，请查看图片后手录" else if(job.getOrNull().isNullOrBlank()) "未识别到文字，请手录" else "")
}
