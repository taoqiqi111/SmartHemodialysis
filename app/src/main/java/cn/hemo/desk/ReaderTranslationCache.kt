package cn.hemo.desk

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

fun translationCacheKey(blocks:List<String>):String=archiveHash(Json.encodeToString(listOf("google-mlkit-en-zh-17.0.3-paragraph-v1")+blocks).toByteArray())
object ReaderTranslationCache{
    private fun dir(c:Context)=File(c.noBackupFilesDir,"reader-translations-v1").apply{mkdirs()}
    private fun key():SecretKey{
        val alias="desk.reader.translation.v1"
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        return ks.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());generateKey()
        }
    }
    @Synchronized fun clear(c:Context){require(dir(c).deleteRecursively()){"无法清除全部译文缓存"}}
    @Synchronized private fun get(c:Context,id:String,blocks:List<String>):List<String>?{
        return runCatching{
            val file=AtomicFile(File(dir(c),id))
            val b=file.readFully();require(b.size in 29..4_000_000)
            val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,b,0,12));cipher.updateAAD(id.toByteArray())
            val result=Json.decodeFromString<List<String>>(cipher.doFinal(b,12,b.size-12).decodeToString())
            require(result.size==blocks.size&&result.indices.all{blocks[it].isBlank()==result[it].isBlank()})
            result
        }.getOrNull()
    }
    @Synchronized private fun put(c:Context,id:String,values:List<String>){
        val plain=Json.encodeToString(values).toByteArray();require(plain.size<=3_900_000)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());cipher.updateAAD(id.toByteArray())
        val b=cipher.iv+cipher.doFinal(plain)
        val f=AtomicFile(File(dir(c),id));val stream=f.startWrite()
        try{stream.write(b);f.finishWrite(stream)}catch(e:Exception){f.failWrite(stream);throw e}
    }
    suspend fun read(c:Context,blocks:List<String>):List<String>?=withContext(Dispatchers.IO){get(c,translationCacheKey(blocks),blocks)}
    suspend fun store(c:Context,blocks:List<String>,values:List<String>)=withContext(Dispatchers.IO){
        require(values.size==blocks.size&&values.indices.all{blocks[it].isBlank()==values[it].isBlank()})
        put(c,translationCacheKey(blocks),values)
    }
}
fun paperTranslationBlocks(doc:PaperFullText)=listOf(doc.title)+doc.sections.flatMap{listOf(it.heading)+it.paragraphs}
fun rebuildPaperTranslation(doc:PaperFullText,values:List<String>):PaperFullText{
    require(values.size==paperTranslationBlocks(doc).size)
    var offset=1
    return PaperFullText(values.first(),doc.sections.map{s->val h=values[offset++];PaperSection(h,List(s.paragraphs.size){values[offset++]})})
}
suspend fun cachedPaperTranslation(c:Context,doc:PaperFullText,progress:(String)->Unit):PaperFullText{
    val blocks=paperTranslationBlocks(doc)
    ReaderTranslationCache.read(c,blocks)?.let{progress("已读取本机加密译文");return rebuildPaperTranslation(doc,it)}
    val translated=translateReaderBlocks(blocks,progress)
    ReaderTranslationCache.store(c,blocks,translated)
    return rebuildPaperTranslation(doc,translated)
}
suspend fun cachedLabelTranslation(c:Context,body:String,wifi:Boolean,progress:(String)->Unit):String{
    val blocks=listOf(body)
    ReaderTranslationCache.read(c,blocks)?.let{progress("已读取本机加密译文");return it.single()}
    val zh=googleLabelTranslation(body,wifi,progress)
    ReaderTranslationCache.store(c,blocks,listOf(zh));return zh
}
