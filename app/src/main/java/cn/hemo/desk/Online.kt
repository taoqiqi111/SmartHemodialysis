package cn.hemo.desk

import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.net.URI
import java.net.URLEncoder
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.net.HttpURLConnection
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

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
private suspend fun httpText(
    url:String,
    body:JsonObject?=null,
    headers:Map<String,String> = emptyMap(),
    accept:String="application/json",
    maxBytes:Int=2_000_000
):String=withContext(Dispatchers.IO){
    for(attempt in 0..1){
        ensureActive()
        val c=URI(url).toURL().openConnection() as HttpURLConnection
        try{
            c.connectTimeout=15000
            c.readTimeout=70000
            c.instanceFollowRedirects=false
            c.useCaches=false
            c.setRequestProperty("Accept",accept)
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
                    if(bytes.size()+n>maxBytes)throw OnlineError("响应过大，请缩小查询范围或打开网页版原文")
                    bytes.write(buf,0,n)
                }
            }
            return@withContext bytes.toString("UTF-8")
        }catch(e:Status){
            val wait=e.retry?.toLongOrNull()?:if(e.retry==null)2L else 60L
            if(e.code in listOf(429,503)&&attempt==0&&wait in 0L..10L){c.disconnect();delay(wait*1000);continue}
            throw OnlineError("HTTP "+e.code+" · "+when(e.code){
                401,403->"密钥或访问权限无效"
                429->"达到调用上限，请稍后重试"
                404,400,422->"请检查请求地址、参数或原文是否开放"
                in 300..399->"已阻止重定向，请填写最终接口地址"
                else->"服务暂不可用"
            })
        }finally{c.disconnect()}
    }
    throw OnlineError("请稍后再试")
}
private suspend fun http(url:String,body:JsonObject?=null,headers:Map<String,String> = emptyMap()):JsonObject=
    Json.parseToJsonElement(httpText(url,body,headers)).jsonObject
private fun JsonObject.str(key:String)=get(key)?.jsonPrimitive?.contentOrNull.orEmpty()
private fun JsonObject.arr(key:String)=get(key)?.jsonArray.orEmpty().map{it.jsonObject}
private fun cleanMarkup(text:String)=text
    .replace(Regex("<[^>]+>")," ")
    .replace("&lt;","<")
    .replace("&gt;",">")
    .replace("&amp;","&")
    .replace("&quot;","\"")
    .replace("&#39;","'")
    .replace(Regex("\\s+")," ")
    .trim()
data class PaperEntry(
    val id:String,
    val source:String,
    val title:String,
    val authors:String,
    val journal:String,
    val date:String,
    val abstractText:String="",
    val pmid:String="",
    val pmcid:String="",
    val doi:String="",
    val openAccess:Boolean=false,
    val inEpmc:Boolean=false,
    val htmlUrl:String="",
    val pdfUrl:String=""
){
    val badge get()=when{
        pmcid.isNotBlank()->pmcid
        pmid.isNotBlank()->"PMID $pmid"
        source.isNotBlank()&&id.isNotBlank()->"$source $id"
        else->id
    }
    val canReadFullText get()=pmcid.matches(Regex("PMC[0-9]+"))&&(openAccess||inEpmc)
    val link get()=when{
        htmlUrl.isNotBlank()->htmlUrl
        pmcid.matches(Regex("PMC[0-9]+"))->"https://europepmc.org/articles/$pmcid"
        pmid.matches(Regex("[0-9]+"))->"https://europepmc.org/article/MED/$pmid"
        source.isNotBlank()&&id.isNotBlank()->"https://europepmc.org/article/$source/$id"
        doi.isNotBlank()->"https://doi.org/$doi"
        else->"https://europepmc.org/"
    }
}
data class PaperSection(val heading:String,val paragraphs:List<String>)
data class PaperFullText(val title:String,val sections:List<PaperSection>){
    fun toPlainText(maxChars:Int=45000):String{
        val raw=buildString{
            if(title.isNotBlank()){append(title);append("\n\n")}
            sections.forEach{sec->
                if(sec.heading.isNotBlank()){append("## ");append(sec.heading);append("\n")}
                sec.paragraphs.forEach{append(it);append("\n\n")}
            }
        }.trim()
        return if(raw.length>maxChars) raw.take(maxChars)+"\n\n（已截断，完整原文请打开网页或 PDF）" else raw
    }
}
private fun safeUrl(url:String):String=url.trim().takeIf{it.startsWith("https://")||it.startsWith("http://")}.orEmpty()
fun parsePapers(data:JsonObject):List<PaperEntry>{
    val items=data["resultList"]?.jsonObject?.get("result")?.jsonArray.orEmpty()
    return items.mapNotNull{el->
        val item=el as? JsonObject?:return@mapNotNull null
        val title=cleanMarkup(item.str("title"))
        if(title.isBlank())return@mapNotNull null
        val journalInfo=item["journalInfo"]?.jsonObject
        val journal=journalInfo?.get("journal")?.jsonObject?.str("title")?.takeIf{it.isNotBlank()}
            ?:item.str("bookOrReportDetails").ifBlank{item.str("source")}
        val date=journalInfo?.str("dateOfPublication")?.takeIf{it.isNotBlank()}
            ?:item.str("firstPublicationDate").ifBlank{item.str("pubYear")}
        val urls=item["fullTextUrlList"]?.jsonObject?.get("fullTextUrl")?.jsonArray.orEmpty().mapNotNull{it as? JsonObject}
        val oaUrls=urls.filter{it.str("availabilityCode").equals("OA",true)}
        val htmlUrl=(oaUrls+urls).firstOrNull{it.str("documentStyle").equals("html",true)}?.str("url").orEmpty()
        val pdfUrl=(oaUrls+urls).firstOrNull{it.str("documentStyle").equals("pdf",true)}?.str("url").orEmpty()
        PaperEntry(
            id=item.str("id"),
            source=item.str("source"),
            title=title,
            authors=item.str("authorString"),
            journal=cleanMarkup(journal),
            date=date,
            abstractText=cleanMarkup(item.str("abstractText")),
            pmid=item.str("pmid"),
            pmcid=item.str("pmcid"),
            doi=item.str("doi"),
            openAccess=item.str("isOpenAccess").equals("Y",true),
            inEpmc=item.str("inEPMC").equals("Y",true),
            htmlUrl=safeUrl(htmlUrl),
            pdfUrl=safeUrl(pdfUrl)
        )
    }
}
fun parseFullTextXml(xml:String):PaperFullText{
    val factory=SAXParserFactory.newInstance()
    factory.isNamespaceAware=false
    runCatching{factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true)}
    runCatching{factory.setFeature("http://xml.org/sax/features/external-general-entities",false)}
    runCatching{factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false)}
    runCatching{factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd",false)}
    val parser=factory.newSAXParser()
    var articleTitle=""
    val sections=mutableListOf<PaperSection>()
    val stack=mutableListOf<String>()
    val titleBuf=StringBuilder()
    var inArticleTitle=false
    var inAbstract=false
    var inBody=false
    var inSecTitle=false
    var inParagraph=false
    var skipDepth=0
    val secTitleBuf=StringBuilder()
    val paraBuf=StringBuilder()
    var currentHeading=""
    val currentParas=mutableListOf<String>()
    fun flushSection(){
        if(currentParas.isNotEmpty()){
            sections+=PaperSection(currentHeading,currentParas.toList())
            currentParas.clear()
        }
        currentHeading=""
    }
    val handler=object:DefaultHandler(){
        override fun startElement(uri:String?,localName:String?,qName:String,attributes:Attributes?){
            stack+=qName
            if(qName in setOf("ref-list","table-wrap","fig","fn-group","ack","glossary")) skipDepth++
            when(qName){
                "article-title"->if(stack.contains("article-meta")&&articleTitle.isBlank()){inArticleTitle=true;titleBuf.setLength(0)}
                "abstract"->if(skipDepth==0){flushSection();inAbstract=true;currentHeading="Abstract"}
                "body"->if(skipDepth==0){flushSection();inBody=true}
                "sec"->if(inBody&&skipDepth==0){flushSection()}
                "title"->if((inBody||inAbstract)&&skipDepth==0&&!inParagraph&&stack.size>=2&&stack[stack.size-2] in setOf("sec","abstract")){
                    inSecTitle=true;secTitleBuf.setLength(0)
                }
                "p"->if((inBody||inAbstract)&&skipDepth==0&&!inParagraph){
                    inParagraph=true;paraBuf.setLength(0)
                }
            }
        }
        override fun characters(ch:CharArray,start:Int,length:Int){
            if(skipDepth>0)return
            if(inArticleTitle) titleBuf.append(ch,start,length)
            if(inSecTitle) secTitleBuf.append(ch,start,length)
            if(inParagraph) paraBuf.append(ch,start,length)
        }
        override fun endElement(uri:String?,localName:String?,qName:String){
            when(qName){
                "article-title"->if(inArticleTitle){
                    articleTitle=cleanMarkup(titleBuf.toString());inArticleTitle=false
                }
                "title"->if(inSecTitle){
                    val heading=cleanMarkup(secTitleBuf.toString())
                    if(heading.isNotBlank()) currentHeading=if(inAbstract&&currentHeading=="Abstract")"Abstract · $heading" else heading
                    inSecTitle=false
                }
                "p"->if(inParagraph){
                    val text=cleanMarkup(paraBuf.toString())
                    if(text.isNotBlank()) currentParas+=text
                    inParagraph=false
                }
                "sec"->if(inBody&&skipDepth==0){flushSection()}
                "abstract"->if(inAbstract&&skipDepth==0){flushSection();inAbstract=false}
                "body"->if(inBody&&skipDepth==0){flushSection();inBody=false}
            }
            if(qName in setOf("ref-list","table-wrap","fig","fn-group","ack","glossary")&&skipDepth>0) skipDepth--
            if(stack.isNotEmpty()) stack.removeAt(stack.size-1)
        }
    }
    parser.parse(InputSource(StringReader(xml)),handler)
    flushSection()
    val deduped=mutableListOf<PaperSection>()
    val seenSec=mutableSetOf<String>()
    for(sec in sections){
        val sig=sec.heading.trim().lowercase()+"||"+sec.paragraphs.joinToString("\n").trim()
        if(seenSec.add(sig)) deduped+=sec
    }
    if(deduped.isEmpty())throw OnlineError("未解析出开放全文正文，请尝试打开网页或 PDF 原文")
    return PaperFullText(articleTitle,deduped)
}
suspend fun papers(query:String,openAccessOnly:Boolean=true):List<PaperEntry>{
    val q=query.trim()
    val fullQuery=if(openAccessOnly)"($q) AND OPEN_ACCESS:y" else q
    val encoded=URLEncoder.encode(fullQuery,"UTF-8")
    val url="https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=$encoded&format=json&pageSize=8&resultType=core"
    return parsePapers(http(url))
}
suspend fun fetchFullText(pmcid:String):PaperFullText{
    val cleanId=pmcid.trim().uppercase()
    if(!cleanId.matches(Regex("PMC[0-9]+")))throw OnlineError("该文献暂无有效的 PMC 编号，无法直接读取全文")
    val url="https://www.ebi.ac.uk/europepmc/webservices/rest/$cleanId/fullTextXML"
    return parseFullTextXml(httpText(url,accept="application/xml",maxBytes=5_000_000))
}
data class DrugLabelEntry(
    val id:String,
    val brandName:String,
    val genericName:String,
    val route:String,
    val indications:String,
    val dosage:String,
    val warnings:String,
    val contraindications:String,
    val adverseReactions:String,
    val interactions:String
){
    val title get()=listOf(brandName,genericName).filter{it.isNotBlank()}.distinct().joinToString(" · ").ifBlank{"FDA Label"}
    val sourceUrl get()="https://api.fda.gov/drug/label.json?search=id:${URLEncoder.encode(id,"UTF-8")}"
    fun toPlainText(maxChars:Int=30000):String{
        val parts=listOf(
            "适应证 / Indications" to indications,
            "用法用量 / Dosage" to dosage,
            "警告与注意 / Warnings" to warnings,
            "禁忌 / Contraindications" to contraindications,
            "不良反应 / Adverse Reactions" to adverseReactions,
            "药物相互作用 / Interactions" to interactions
        ).filter{it.second.isNotBlank()}
        val raw=buildString{
            append(title)
            if(route.isNotBlank()){append("\n给药途径：");append(route)}
            append("\n\n")
            parts.forEach{(k,v)->append("## ");append(k);append("\n");append(v);append("\n\n")}
        }.trim()
        return if(raw.length>maxChars) raw.take(maxChars)+"\n\n（已截断）" else raw
    }
}
private fun JsonObject.strArr(key:String)=get(key)?.jsonArray.orEmpty()
    .mapNotNull{it.jsonPrimitive.contentOrNull?.trim()?.takeIf{s->s.isNotBlank()}}
    .joinToString("\n")
fun parseOpenFdaLabels(data:JsonObject):List<DrugLabelEntry>{
    val results=data["results"]?.jsonArray.orEmpty()
    return results.mapNotNull{el->
        val item=el as? JsonObject?:return@mapNotNull null
        val openfda=item["openfda"]?.jsonObject
        val brand=openfda?.strArr("brand_name").orEmpty().replace("\n",", ")
        val generic=openfda?.strArr("generic_name").orEmpty().replace("\n",", ")
        val route=openfda?.strArr("route").orEmpty().replace("\n",", ")
        if(brand.isBlank()&&generic.isBlank())return@mapNotNull null
        DrugLabelEntry(
            id=item.str("id").ifBlank{brand.ifBlank{generic}},
            brandName=brand,
            genericName=generic,
            route=route,
            indications=item.strArr("indications_and_usage"),
            dosage=item.strArr("dosage_and_administration"),
            warnings=item.strArr("warnings_and_cautions").ifBlank{item.strArr("warnings")},
            contraindications=item.strArr("contraindications"),
            adverseReactions=item.strArr("adverse_reactions"),
            interactions=item.strArr("drug_interactions")
        )
    }
}
suspend fun searchDrugLabels(query:String):List<DrugLabelEntry>{
    val clean=query.trim().replace("\"","")
    if(clean.isBlank())throw OnlineError("请输入英文药名")
    val term=URLEncoder.encode(clean,"UTF-8")
    val url="https://api.fda.gov/drug/label.json?search=openfda.generic_name:%22$term%22+OR+openfda.brand_name:%22$term%22&limit=6"
    return try{
        parseOpenFdaLabels(http(url))
    }catch(e:OnlineError){
        if(e.message?.startsWith("HTTP 404")==true) emptyList() else throw e
    }
}

fun parseGoogleTranslate(raw:String):String{
    val root=Json.parseToJsonElement(raw).jsonArray
    val sentences=root.firstOrNull()?.jsonArray?:throw OnlineError("翻译返回格式异常")
    val result=buildString{
        sentences.forEach{el->
            val part=el.jsonArray.firstOrNull()?.jsonPrimitive?.contentOrNull.orEmpty()
            append(part)
        }
    }.trim()
    if(result.isBlank()) throw OnlineError("未获取到有效译文")
    return result
}

private suspend fun googleTranslatePost(text:String,sourceLang:String="auto",targetLang:String="zh-CN"):String=withContext(Dispatchers.IO){
    val trimmed=text.trim()
    if(trimmed.isEmpty()) return@withContext ""
    val body="q="+URLEncoder.encode(trimmed,"UTF-8")
    val url="https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sourceLang&tl=$targetLang&dt=t"
    val c=URI(url).toURL().openConnection() as HttpURLConnection
    try{
        c.connectTimeout=15000
        c.readTimeout=45000
        c.instanceFollowRedirects=false
        c.useCaches=false
        c.doOutput=true
        c.requestMethod="POST"
        c.setRequestProperty("Accept","application/json")
        c.setRequestProperty("Content-Type","application/x-www-form-urlencoded; charset=utf-8")
        c.setRequestProperty("User-Agent","Mozilla/5.0")
        c.outputStream.use{it.write(body.toByteArray(Charsets.UTF_8))}
        val status=c.responseCode
        if(status !in 200..299) throw OnlineError("Google 翻译暂不可用（HTTP $status），请检查网络")
        val bytes=ByteArrayOutputStream()
        c.inputStream.use{input->
            val buf=ByteArray(8192)
            while(true){
                ensureActive()
                val n=input.read(buf)
                if(n<0) break
                if(bytes.size()+n>2_000_000) throw OnlineError("译文响应过大")
                bytes.write(buf,0,n)
            }
        }
        val raw=bytes.toString("UTF-8")
        if(!raw.trimStart().startsWith("[")) throw OnlineError("Google 翻译暂不可达或触发验证，请稍后重试")
        parseGoogleTranslate(raw)
    }catch(e:OnlineError){
        throw e
    }catch(e:CancellationException){
        throw e
    }catch(e:Exception){
        throw OnlineError("Google 翻译连接失败：${explain(e)}")
    }finally{
        c.disconnect()
    }
}

suspend fun translateText(text:String):String{
    val clean=text.trim()
    if(clean.isEmpty()) return ""
    if(clean.length<=1800) return googleTranslatePost(clean)
    val chunks=mutableListOf<String>()
    var cur=StringBuilder()
    clean.split(Regex("\\n+")).forEach{para->
        if(cur.isNotEmpty()&&cur.length+para.length+2>1800){
            chunks+=cur.toString()
            cur=StringBuilder()
        }
        if(cur.isNotEmpty()) cur.append("\n\n")
        if(para.length>1800){
            var idx=0
            while(idx<para.length){
                val end=(idx+1800).coerceAtMost(para.length)
                chunks+=para.substring(idx,end)
                idx=end
            }
        }else{
            cur.append(para)
        }
    }
    if(cur.isNotEmpty()) chunks+=cur.toString()
    return chunks.map{chunk->
        currentCoroutineContext().ensureActive()
        googleTranslatePost(chunk)
    }.joinToString("\n\n")
}

suspend fun translateTitles(entries:List<PaperEntry>):Map<String,String>{
    if(entries.isEmpty()) return emptyMap()
    val joined=entries.joinToString("\n"){it.title.replace("\n"," ").trim()}
    val translated=googleTranslatePost(joined)
    val lines=translated.lines().map{it.trim()}.filter{it.isNotEmpty()}
    if(lines.size==entries.size){
        return entries.mapIndexed{i,e->e.link to lines[i]}.toMap()
    }
    val out=mutableMapOf<String,String>()
    entries.forEach{e->
        currentCoroutineContext().ensureActive()
        out[e.link]=googleTranslatePost(e.title)
    }
    return out
}

suspend fun translateFullText(
    doc:PaperFullText,
    onProgress:(String)->Unit={}
):PaperFullText{
    val titleZh=if(doc.title.isNotBlank()){
        onProgress("正在翻译标题…")
        googleTranslatePost(doc.title)
    } else ""
    val translatedSections=mutableListOf<PaperSection>()
    val total=doc.sections.size
    doc.sections.forEachIndexed{i,sec->
        currentCoroutineContext().ensureActive()
        onProgress("正在翻译章节 ${i+1} / $total")
        val headingZh=if(sec.heading.isNotBlank()) googleTranslatePost(sec.heading) else ""
        val parasJoined=sec.paragraphs.joinToString("\n\n")
        val parasZh=if(parasJoined.isBlank()) emptyList()
        else translateText(parasJoined).split(Regex("\\n\\s*\\n")).map{it.trim()}.filter{it.isNotEmpty()}
        translatedSections+=PaperSection(headingZh,parasZh)
    }
    return PaperFullText(titleZh,translatedSections)
}

data class WeChatArticle(
    val title:String,
    val account:String,
    val text:String,
    val imageUrls:List<String>,
    val images:List<Page> = emptyList()
)

private fun unescapeHtmlEntities(s:String):String=s
    .replace("&nbsp;"," ")
    .replace("&lt;","<")
    .replace("&gt;",">")
    .replace("&quot;","\"")
    .replace("&#39;","'")
    .replace("&amp;","&")

fun parseWeChatHtml(html:String):WeChatArticle{
    if(html.contains("wappoc_appmsgcaptcha")||html.contains("secitptpage/verify")||html.contains("环境异常，请完成验证")){
        throw OnlineError("微信页面触发访问验证，请改用「长截图识别」或「分享文字」导入")
    }
    fun metaContent(prop:String)=Regex("""<meta[^>]+(?:property|name)=["']$prop["'][^>]+content=["']([^"']+)["']""",RegexOption.IGNORE_CASE)
        .find(html)?.groupValues?.get(1)?.let(::unescapeHtmlEntities)?.trim().orEmpty()
    val title=Regex("""id=["']activity-name["'][^>]*>(.*?)</h""",setOf(RegexOption.DOT_MATCHES_ALL,RegexOption.IGNORE_CASE))
        .find(html)?.groupValues?.get(1)?.let{cleanMarkup(unescapeHtmlEntities(it))}.orEmpty()
        .ifBlank{metaContent("og:title")}
        .ifBlank{Regex("""var\s+msg_title\s*=\s*['"]([^'"]+)['"]""").find(html)?.groupValues?.get(1).orEmpty()}
    val account=Regex("""id=["']js_name["'][^>]*>(.*?)</a""",setOf(RegexOption.DOT_MATCHES_ALL,RegexOption.IGNORE_CASE))
        .find(html)?.groupValues?.get(1)?.let{cleanMarkup(unescapeHtmlEntities(it))}.orEmpty()
        .ifBlank{metaContent("og:author")}
        .ifBlank{Regex("""var\s+nickname\s*=\s*htmlDecode\(["']([^"']+)["']\)""").find(html)?.groupValues?.get(1).orEmpty()}
    val startIdx=html.indexOf("id=\"js_content\"").takeIf{it>=0}?:html.indexOf("id='js_content'")
    val rawContent=if(startIdx>=0){
        val after=html.substring(startIdx)
        val bodyStart=after.indexOf('>').let{if(it>=0) after.substring(it+1) else after}
        val endMarkers=listOf("id=\"js_pc_qr_code\"","id=\"js_tags\"","id=\"content_bottom_area\"","<script")
        val endIdx=endMarkers.map{bodyStart.indexOf(it)}.filter{it>0}.minOrNull()?:minOf(bodyStart.length,120000)
        bodyStart.substring(0,endIdx)
    }else html
    val imgUrls=Regex("""(?:data-src|src)=["'](https?://mmbiz\.qpic\.cn/[^"']+|//mmbiz\.qpic\.cn/[^"']+)["']""",RegexOption.IGNORE_CASE)
        .findAll(rawContent)
        .map{m->val u=m.groupValues[1];if(u.startsWith("//"))"https:$u" else u}
        .map{unescapeHtmlEntities(it)}
        .distinct()
        .take(6)
        .toList()
    val text=rawContent
        .replace(Regex("(?is)<script[^>]*>.*?</script>")," ")
        .replace(Regex("(?is)<style[^>]*>.*?</style>")," ")
        .replace(Regex("(?i)<(?:br|/p|/div|/section|/h[1-6]|/li)[^>]*>"),"\n")
        .replace(Regex("<[^>]+>")," ")
        .let(::unescapeHtmlEntities)
        .lines().map{it.replace(Regex("\\s+")," ").trim()}.filter{it.length>1}.joinToString("\n")
    if(text.isBlank() && imgUrls.isEmpty()) throw OnlineError("未从该链接提取到正文，可能需登录或已删稿，请改用截图识别")
    return WeChatArticle(title.ifBlank{"微信公众号文章"},account,text,imgUrls)
}

suspend fun fetchWeChatArticle(rawUrl:String):WeChatArticle=withContext(Dispatchers.IO){
    val url=endpoint(rawUrl)
    val host=URI(url).host?.lowercase().orEmpty()
    if(!host.endsWith("mp.weixin.qq.com")) throw OnlineError("请输入微信公众号文章链接（mp.weixin.qq.com）")
    val c=URI(url).toURL().openConnection() as HttpURLConnection
    val html=try{
        c.connectTimeout=15000
        c.readTimeout=30000
        c.instanceFollowRedirects=true
        c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
        c.setRequestProperty("Accept","text/html,application/xhtml+xml")
        c.setRequestProperty("Accept-Language","zh-CN,zh;q=0.9")
        val status=c.responseCode
        if(status !in 200..299) throw OnlineError("公众号页面返回 HTTP $status")
        val bytes=ByteArrayOutputStream()
        c.inputStream.use{input->
            val buf=ByteArray(8192)
            while(true){
                ensureActive()
                val n=input.read(buf)
                if(n<0) break
                if(bytes.size()+n>3_000_000) break
                bytes.write(buf,0,n)
            }
        }
        bytes.toString("UTF-8")
    }finally{c.disconnect()}
    val article=parseWeChatHtml(html)
    val pages=mutableListOf<Page>()
    for(imgUrl in article.imageUrls){
        ensureActive()
        runCatching{
            val ic=URI(imgUrl).toURL().openConnection() as HttpURLConnection
            try{
                ic.connectTimeout=10000
                ic.readTimeout=15000
                ic.setRequestProperty("Referer","https://mp.weixin.qq.com/")
                ic.setRequestProperty("User-Agent","Mozilla/5.0")
                if(ic.responseCode in 200..299){
                    val out=ByteArrayOutputStream()
                    ic.inputStream.use{inp->
                        val buf=ByteArray(8192)
                        while(true){
                            ensureActive()
                            val n=inp.read(buf)
                            if(n<0) break
                            if(out.size()+n>4_000_000) error("img too large")
                            out.write(buf,0,n)
                        }
                    }
                    val b=out.toByteArray()
                    if(b.size>1024) pages+=Page(bytes=b,raw="")
                }
            }finally{ic.disconnect()}
        }
    }
    article.copy(images=pages)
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
