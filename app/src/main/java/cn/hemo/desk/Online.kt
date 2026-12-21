package cn.hemo.desk

import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.net.URI
import java.net.URLEncoder
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection

val channels=listOf("硅基流动","PG Gemini","Claude","OpenAI","自定义")
val protocols=listOf("Chat Completions","Gemini 原生","Claude 原生")
@Serializable data class Channel(val base:String="",val key:String="",val model:String="",val protocol:String=protocols.first())
fun defaults(name:String)=Channel(base=when(name){
    "硅基流动"->"https://api.siliconflow.cn/v1"
    "OpenAI"->"https://api.openai.com/v1"
    else->""
})
class OnlineError(message:String):IOException(message)
fun endpoint(base:String):String{
    val url=runCatching{URI(base.trim())}.getOrNull()
    if(url==null || url.scheme?.lowercase() !in setOf("http","https") || url.host.isNullOrBlank() || url.rawUserInfo!=null || url.rawQuery!=null || url.rawFragment!=null)
        throw OnlineError("请输入完整 HTTP 或 HTTPS 接口地址，不含密钥、参数或用户信息")
    return url.toASCIIString().trimEnd('/')
}
fun explain(e:Throwable):String=when(e){
    is OnlineError->e.message.orEmpty()
    is java.net.SocketTimeoutException->"请求超时，请稍后重试"
    is javax.net.ssl.SSLException->"证书校验失败，请核对服务地址"
    is IOException->"无法连接，请检查网络和接口地址"
    else->"返回格式不匹配，请核对接口协议和模型"
}
private class Status(val code:Int,val retry:String?):IOException()
private suspend fun http(url:String,body:JsonObject?=null,headers:Map<String,String> = emptyMap()):JsonObject=withContext(Dispatchers.IO){
    for(attempt in 0..1){
        ensureActive()
        val c=URI(url).toURL().openConnection() as HttpURLConnection
        try{
            c.connectTimeout=15000
            c.readTimeout=70000
            c.instanceFollowRedirects=false
            c.useCaches=false
            c.setRequestProperty("Accept","application/json")
            headers.forEach{(k,v)->c.setRequestProperty(k,v)}
            if(body!=null){
                c.doOutput=true
                c.requestMethod="POST"
                c.setRequestProperty("Content-Type","application/json; charset=utf-8")
                c.outputStream.use{it.write(body.toString().toByteArray())}
            }
            val status=c.responseCode
            if(status !in 200..299) throw Status(status,c.getHeaderField("Retry-After"))
            val bytes=ByteArrayOutputStream()
            c.inputStream.use{input->
                val buf=ByteArray(8192)
                while(true){
                    ensureActive()
                    val n=input.read(buf)
                    if(n<0)break
                    if(bytes.size()+n>2_000_000)throw OnlineError("响应过大，请缩小查询范围")
                    bytes.write(buf,0,n)
                }
            }
            return@withContext Json.parseToJsonElement(bytes.toString("UTF-8")).jsonObject
        }catch(e:Status){
            val wait=e.retry?.toLongOrNull()?:if(e.retry==null)2L else 60L
            if(e.code in listOf(429,503)&&attempt==0&&wait in 0L..10L){c.disconnect();delay(wait*1000);continue}
            throw OnlineError("HTTP "+e.code+" · "+when(e.code){
                401,403->"密钥或访问权限无效"
                429->"达到调用上限，请稍后重试"
                404,400,422->"请检查模型 ID、地址和协议"
                in 300..399->"已阻止重定向，请填写最终接口地址"
                else->"服务暂不可用"
            })
        }finally{c.disconnect()}
    }
    throw OnlineError("请稍后再试")
}
private fun JsonObject.str(key:String)=get(key)?.jsonPrimitive?.contentOrNull.orEmpty()
private fun JsonObject.arr(key:String)=get(key)?.jsonArray.orEmpty().map{it.jsonObject}
data class PubMedEntry(val id:String,val title:String,val journal:String,val date:String){
    val link get()="https://pubmed.ncbi.nlm.nih.gov/$id/"
}
fun parsePapers(data:JsonObject,ids:List<String>)=ids.mapNotNull{id->
    if(!id.matches(Regex("[0-9]+")))return@mapNotNull null
    val item=data["result"]?.jsonObject?.get(id)?.jsonObject?:return@mapNotNull null
    item.str("title").takeIf{it.isNotBlank()}?.let{PubMedEntry(id,it,item.str("source"),item.str("pubdate"))}
}
suspend fun papers(query:String):List<PubMedEntry>{
    val base="https://eutils.ncbi.nlm.nih.gov/entrez/eutils/"
    val term=URLEncoder.encode(query.trim(),"UTF-8")
    val search=http(base+"esearch.fcgi?db=pubmed&retmode=json&retmax=8&sort=relevance&term="+term)
    val ids=search["esearchresult"]?.jsonObject?.get("idlist")?.jsonArray?.map{it.jsonPrimitive.content}?.filter{it.matches(Regex("[0-9]+"))}?:throw OnlineError("PubMed 暂未返回有效结果")
    if(ids.isEmpty())return emptyList()
    delay(500)
    return parsePapers(http(base+"esummary.fcgi?db=pubmed&retmode=json&id="+ids.joinToString(",")),ids)
}
fun Channel.headers():Map<String,String>{
    if(key.isBlank()||key.any{it.code !in 33..126})throw OnlineError("请填写有效的 API Key")
    return when(protocol){
        protocols[1]->mapOf("x-goog-api-key" to key)
        protocols[2]->mapOf("x-api-key" to key,"anthropic-version" to "2023-06-01")
        else->mapOf("Authorization" to "Bearer $key")
    }
}
suspend fun Channel.models():List<String>{
    val res=http(endpoint(base)+"/models",headers=headers())
    val ids=if(protocol==protocols[1])res.arr("models").map{it.str("name").removePrefix("models/")} else res.arr("data").map{it.str("id")}
    return ids.filter{it.isNotBlank()}.distinct().sorted()
}
fun answerText(res:JsonObject,protocol:String):String{
    val answer=when(protocol){
        protocols[1]->res.arr("candidates").firstOrNull()?.get("content")?.jsonObject?.arr("parts")?.filterNot{it.str("thought")=="true"}?.joinToString("\n"){it.str("text")}
        protocols[2]->res.arr("content").filter{it.str("type")=="text"}.joinToString("\n"){it.str("text")}
        else->res.arr("choices").firstOrNull()?.get("message")?.jsonObject?.str("content")
    }
    return answer?.trim()?.takeIf{it.isNotEmpty()}?:throw OnlineError("未收到文本，请核对协议、模型或服务端限制")
}
suspend fun Channel.request(question:String,probe:Boolean=false):String{
    val root=endpoint(base)
    if(model.isBlank())throw OnlineError("请选择或填写模型 ID")
    val system=if(probe)"Return OK." else "仅用于公开医学知识学习。用中文解释概念、机制和证据局限。不得提供个体化诊疗、处方或剂量。不要编造文献或声称已联网查证。急症应提示立即寻求现场医疗帮助。"
    val prompt=if(probe)"OK" else question
    val nativeGem=protocol==protocols[1]
    val nativeClaude=protocol==protocols[2]
    val path=when{
        nativeGem->{
            if(!model.matches(Regex("[a-zA-Z0-9_.-]+")))throw OnlineError("Gemini 模型 ID 格式错误")
            "/models/$model:generateContent"
        }
        nativeClaude->"/messages"
        else->"/chat/completions"
    }
    fun parts(txt:String)=buildJsonObject{putJsonArray("parts"){addJsonObject{put("text",txt)}}}
    val body=buildJsonObject{
        if(nativeGem){
            put("system_instruction",parts(system))
            putJsonArray("contents"){add(parts(prompt))}
        }else{
            put("model",model)
            if(nativeClaude){put("max_tokens",2048);put("system",system)}
            putJsonArray("messages"){
                if(!nativeClaude)addJsonObject{put("role","system");put("content",system)}
                addJsonObject{put("role","user");put("content",prompt)}
            }
        }
    }
    return answerText(http(root+path,body,headers()),protocol)
}
