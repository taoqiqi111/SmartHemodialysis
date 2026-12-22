package cn.hemo.desk

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

internal fun translationKey(engine:String,text:String):String=
    MessageDigest.getInstance("SHA-256").digest((engine+"\u0000"+text).toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}

internal object TranslationArchive{
    private lateinit var app:Context
    private val valid=Regex("[0-9a-f]{64}")
    @Synchronized fun initialize(c:Context){app=c.applicationContext}
    private fun dir()=File(app.filesDir,"sealed-translations").apply{mkdirs()}
    private fun file(key:String):File{require(valid.matches(key));return File(dir(),key+".enc")}
    @Synchronized fun read(key:String):String?{
        val f=file(key)
        if(!f.exists())return null
        require(f.length() in 29L..2_000_028L){"译文缓存损坏"}
        return SecureDocuments.decrypt("translation/"+key,AtomicFile(f).readFully()).decodeToString()
    }
    @Synchronized fun store(key:String,value:String):Boolean{
        val bytes=value.toByteArray()
        require(value.isNotBlank()&&bytes.size<=2_000_000){"译文为空或过长"}
        if(file(key).exists())return false
        SecureDocuments.atomicWrite(file(key),SecureDocuments.encrypt("translation/"+key,bytes))
        return true
    }
    @Synchronized fun snapshot(maxBytes:Long):Map<String,String>{
        var total=0L
        return dir().listFiles().orEmpty().filter{it.isFile&&it.name.endsWith(".enc")}.associate{f->
            val key=f.name.removeSuffix(".enc")
            val value=read(key)?:error("译文缓存缺失")
            total+=value.toByteArray().size
            require(total<=maxBytes){"译文缓存超过备份限制，请勿认为备份已完成"}
            key to value
        }
    }
    @Synchronized fun remove(key:String){AtomicFile(file(key)).delete()}
    @Synchronized fun clear(){check(dir().deleteRecursively()){"译文缓存未完全清除"}}
    suspend fun cached(engine:String,text:String,translate:suspend ()->String):String{
        if(text.isBlank())return ""
        val key=translationKey(engine,text)
        val existing=withContext(Dispatchers.IO){if(::app.isInitialized)read(key) else null}
        if(existing!=null)return existing
        val value=translate()
        withContext(Dispatchers.IO){if(::app.isInitialized)store(key,value)}
        return value
    }
}
internal fun validateTranslationSnapshot(values:Map<String,String>):Map<String,String>{
    require(values.size<=20000&&values.all{(k,v)->k.matches(Regex("[0-9a-f]{64}"))&&v.isNotBlank()&&v.toByteArray().size<=2_000_000}){"译文缓存索引无效"}
    require(values.values.sumOf{it.toByteArray().size.toLong()}<=40L*1024*1024){"译文缓存过大"}
    return values
}
