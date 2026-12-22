package cn.hemo.desk

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

internal data class PaddleModelPaths(val det:String,val rec:String,val config:String)
private data class PaddleModelFile(val name:String,val url:String,val bytes:Long,val sha256:String)

internal object PaddleOcrModels {
    private const val relativeDir="ocr-models/ppocrv6-small"
    private const val detSha="d73e0058b7a8086bbd57f3d10b8bcd4ff95363f67e06e2762b5e814fe9c9410e"
    private const val recSha="5435fd747c9e0efe15a96d0b378d5bd157e9492ed8fd80edf08f30d02fa24634"
    private const val configSha="ab078671bb49f06228eadccd34f1bb501e157f7a047095ffb943ba81512c77d1"
    private val verified=mutableMapOf<String,Long>()
    private val files=listOf(
        PaddleModelFile("det.onnx","https://huggingface.co/PaddlePaddle/PP-OCRv6_small_det_onnx/resolve/28fe5895c24fd108c19eb3e8479f4ab385fbfc62/inference.onnx",9_880_512,detSha),
        PaddleModelFile("rec.onnx","https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/b8f84f0b80c529de40b4fbb3544b84fa7233a513/inference.onnx",21_159_378,recSha),
        PaddleModelFile("rec.yml","https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/b8f84f0b80c529de40b4fbb3544b84fa7233a513/inference.yml",150_579,configSha)
    )
    private fun dir(c:Context)=File(c.filesDir,relativeDir).apply{mkdirs()}
    private fun digest(file:File):String{
        val md=MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use{input->
            val buf=ByteArray(32*1024)
            while(true){val n=input.read(buf);if(n<0)break;md.update(buf,0,n)}
        }
        return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    @Synchronized private fun valid(file:File,spec:PaddleModelFile):Boolean{
        if(!file.isFile||file.length()!=spec.bytes){verified.remove(spec.name);return false}
        val modified=file.lastModified()
        if(verified[spec.name]==modified)return true
        val ok=runCatching{digest(file)==spec.sha256}.getOrDefault(false)
        if(ok)verified[spec.name]=modified else verified.remove(spec.name)
        return ok
    }
    fun isInstalled(c:Context):Boolean{
        val d=dir(c)
        return files.all{valid(File(d,it.name),it)}
    }
    fun installedBytes(c:Context):Long=files.sumOf{spec->File(dir(c),spec.name).takeIf{valid(it,spec)}?.length()?:0L}
    suspend fun ensure(c:Context,progress:suspend(String)->Unit):PaddleModelPaths=withContext(Dispatchers.IO){
        val d=dir(c)
        files.forEachIndexed{index,spec->
            coroutineContext.ensureActive()
            val target=File(d,spec.name)
            if(!valid(target,spec))download(spec,target){done,_->progress("下载 PaddleOCR 模型 "+(index+1)+"/3 · "+spec.name+" · "+(done*100L/spec.bytes.coerceAtLeast(1))+"%")}
            require(valid(target,spec)){"模型 SHA-256 校验失败："+spec.name}
        }
        PaddleModelPaths("$relativeDir/det.onnx","$relativeDir/rec.onnx","$relativeDir/rec.yml")
    }
    private suspend fun download(spec:PaddleModelFile,target:File,onProgress:suspend(Long,Long)->Unit)=withContext(Dispatchers.IO){
        val temp=File(target.parentFile,target.name+".part")
        temp.delete()
        val connection=(URL(spec.url).openConnection() as HttpsURLConnection).apply{
            connectTimeout=20000;readTimeout=120000;instanceFollowRedirects=true;useCaches=false
            setRequestProperty("Accept-Encoding","identity")
            setRequestProperty("User-Agent","SmartHemodialysis/0.3")
        }
        try{
            val code=connection.responseCode
            require(code in 200..299){"模型下载失败 HTTP "+code}
            require(connection.url.protocol.equals("https",true)){"模型下载发生不安全跳转"}
            val length=connection.contentLengthLong
            require(length<0||length==spec.bytes){"模型文件大小与清单不符"}
            val md=MessageDigest.getInstance("SHA-256")
            var count=0L
            var lastProgress=0L
            FileOutputStream(temp).use{out->
                connection.inputStream.use{input->
                    val buf=ByteArray(32*1024)
                    while(true){
                        coroutineContext.ensureActive()
                        val n=input.read(buf);if(n<0)break
                        count+=n
                        require(count<=spec.bytes){"模型文件超过预期大小"}
                        md.update(buf,0,n);out.write(buf,0,n)
                        if(count-lastProgress>=512*1024||count==spec.bytes){onProgress(count,spec.bytes);lastProgress=count}
                    }
                }
                out.flush();out.fd.sync()
            }
            require(count==spec.bytes){"模型下载不完整："+count+"/"+spec.bytes}
            val hash=md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
            require(hash==spec.sha256){"模型 SHA-256 不匹配，已拒绝安装"}
            if(target.exists())check(target.delete()){"无法替换旧模型"}
            check(temp.renameTo(target)){"无法安装已校验模型"}
        }catch(t:Throwable){temp.delete();throw t}
        finally{connection.disconnect()}
    }
    @Synchronized fun clear(c:Context){val d=File(c.filesDir,relativeDir);check(!d.exists()||d.deleteRecursively()){"无法清除 OCR 模型"};verified.clear()}
    fun sizeLabel()="约31.2 MB（首次下载一次）"
}
