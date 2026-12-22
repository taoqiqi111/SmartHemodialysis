package cn.hemo.desk

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Only the on-device Google model is used here. No undocumented web translate endpoint.
private suspend fun <T> Task<T>.awaitLabelTask():T=suspendCancellableCoroutine{cont->
    addOnSuccessListener{v->if(cont.isActive)cont.resume(v)}
    addOnFailureListener{e->if(cont.isActive)cont.resumeWithException(e)}
    addOnCanceledListener{cont.cancel()}
}
fun labelTranslationChunks(text:String,max:Int=1800):List<String>{
    require(max in 32..4000)
    val out=mutableListOf<String>()
    var start=0
    while(start<text.length){
        var end=minOf(start+max,text.length)
        if(end<text.length){
            val split=(end-1 downTo start+max/2).firstOrNull{ text[it].isWhitespace() }
            if(split!=null)end=split+1
            if(end<text.length&&Character.isHighSurrogate(text[end-1])&&Character.isLowSurrogate(text[end]))end--
        }
        out+=text.substring(start,end);start=end
    }
    return out
}
suspend fun googleLabelTranslation(body:String,wifiOnly:Boolean,progress:(String)->Unit):String=
    TranslationArchive.cached("mlkit-en-zh-v1",body){googleLabelTranslationUncached(body,wifiOnly,progress)}

private suspend fun googleLabelTranslationUncached(body:String,wifiOnly:Boolean,progress:(String)->Unit):String{
    require(body.isNotBlank()&&body.length<=120000){"单章节超过12万字符，请查看原文PDF"}
    val options=TranslatorOptions.Builder().setSourceLanguage(TranslateLanguage.ENGLISH).setTargetLanguage(TranslateLanguage.CHINESE).build()
    val client=Translation.getClient(options)
    try{
        progress("检查或下载谷歌英译中语言模型")
        val conditions=DownloadConditions.Builder().apply{if(wifiOnly)requireWifi()}.build()
        client.downloadModelIfNeeded(conditions).awaitLabelTask()
        val chunks=labelTranslationChunks(body)
        val out=mutableListOf<String>()
        chunks.forEachIndexed{i,chunk->
            currentCoroutineContext().ensureActive()
            progress("翻译 "+(i+1)+"/"+chunks.size)
            out+=if(chunk.isBlank())chunk else client.translate(chunk).awaitLabelTask().also{require(it.isNotBlank()){"译文为空"}}
        }
        return out.joinToString("\n")
    }finally{client.close()}
}
