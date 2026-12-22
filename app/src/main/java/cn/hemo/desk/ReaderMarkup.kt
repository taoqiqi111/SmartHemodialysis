package cn.hemo.desk

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.jsoup.safety.Safelist
import java.net.URI
import java.util.Locale

fun readerEscape(s:String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;")
private val anchorPattern=Regex("[A-Za-z0-9_.:-]{1,150}")
private fun readerAnchor(s:String)=s.takeIf{anchorPattern.matches(it)}.orEmpty()
private fun rasterName(raw:String):String{
    val name=raw.substringAfterLast('/').substringAfterLast('\\')
    return name.takeIf{it.length in 1..180&&it.matches(Regex("[A-Za-z0-9_.() -]+"))&&it.substringAfterLast('.').lowercase(Locale.ROOT) in setOf("jpg","jpeg","png","gif","webp")}.orEmpty()
}
fun allowedReaderImage(raw:String):String?=runCatching{
    val u=URI(if(raw.startsWith("//"))"https:"+raw else raw)
    require(u.scheme=="https"&&u.host in setOf("mmbiz.qpic.cn","mmbiz.qlogo.cn")&&u.rawUserInfo==null&&(u.port==-1||u.port==443)&&u.rawFragment==null&&raw.length<=2000)
    u.toASCIIString()
}.getOrNull()
private fun readerSafelist()=Safelist.none()
    .addTags("article","section","div","span","p","br","hr","h1","h2","h3","h4","h5","h6","strong","b","em","i","u","s","sup","sub","blockquote","pre","code","ul","ol","li","dl","dt","dd","table","caption","thead","tbody","tfoot","tr","th","td","figure","figcaption","img","a","small")
    .addAttributes(":all","id").addAttributes("a","href").addProtocols("a","href","#").preserveRelativeLinks(true)
    .addAttributes("td","colspan","rowspan").addAttributes("th","colspan","rowspan","scope")
    .addAttributes("img","alt","data-reader-figure","data-reader-url")
/** No source script, style, navigation or resource URL is executed in the reader. */
fun cleanReaderFragment(raw:String):String{
    require(raw.length<=5_000_000){"文章结构超过上限"}
    val source=Jsoup.parseBodyFragment(raw)
    source.select("script,style,iframe,object,embed,form,svg,math,video,audio,link,meta").remove()
    source.select("img").forEach{e->
        val url=allowedReaderImage(e.attr("data-reader-url").ifBlank{e.attr("data-src").ifBlank{e.attr("src")}})
        val fig=rasterName(e.attr("data-reader-figure"))
        e.removeAttr("src");e.removeAttr("srcset");e.removeAttr("data-src")
        e.removeAttr("data-reader-url");e.removeAttr("data-reader-figure")
        if(url!=null)e.attr("data-reader-url",url)
        if(fig.isNotBlank())e.attr("data-reader-figure",fig)
        if(e.attr("alt").isBlank())e.attr("alt","原文图片（未加载时请核对原网页/PDF）")
    }
    val clean=Jsoup.parseBodyFragment(Jsoup.clean(source.body().html(),"",readerSafelist()))
    clean.select("[id]").forEach{if(readerAnchor(it.id()).isBlank())it.removeAttr("id")}
    clean.select("a[href]").forEach{e->
        if(!e.attr("href").startsWith("#")||readerAnchor(e.attr("href").drop(1)).isBlank())e.removeAttr("href")
    }
    clean.select("td,th").forEach{e->listOf("rowspan","colspan").forEach{k->
        if(e.hasAttr(k)&&e.attr(k).toIntOrNull()?.let{it in 1..40}!=true)e.removeAttr(k)
    }}
    return clean.body().html()
}
private fun nodeTag(e:Element)=e.tagName().substringAfter(':').lowercase(Locale.ROOT)
fun jatsReaderFragment(xml:String):String{
    require(xml.length<=5_000_000){"XML 超过上限"}
    // Jsoup XML parser treats the source as data; it does not fetch external DTDs.
    val d=Jsoup.parse(xml,"",Parser.xmlParser())
    val out=StringBuilder()
    fun append(s:String){require(out.length+s.length<=4_000_000){"结构化文章过长"};out.append(s)}
    fun render(n:Node,depth:Int,level:Int){
        require(depth<=80){"文献嵌套过深"}
        if(n is TextNode){append(readerEscape(n.wholeText));return}
        if(n !is Element)return
        val t=nodeTag(n)
        if(t in setOf("script","style","object","iframe","media","supplementary-material","permissions","article-meta","front","alt-title"))return
        val id=readerAnchor(n.id()).let{if(it.isBlank())"" else " id=\""+readerEscape(it)+"\""}
        fun children(){n.childNodes().forEach{render(it,depth+1,if(t=="sec")level+1 else level)}}
        fun wrap(tag:String,attrs:String=""){append("<"+tag+id+attrs+">");children();append("</"+tag+">")}
        when(t){
            "sec","abstract","body","back","ref-list","ack","fn-group"->wrap("section")
            "title"->wrap("h"+level.coerceIn(2,6))
            "p"->wrap("p")
            "bold"->wrap("strong")
            "italic"->wrap("em")
            "underline"->wrap("u")
            "sup","sub","table","thead","tbody","tfoot","tr","blockquote","code"->wrap(t)
            "caption"->wrap(if((n.parent() as? Element)?.tagName()=="table")"caption" else "figcaption")
            "th","td"->{
                val attrs=listOf("rowspan","colspan").mapNotNull{k->n.attr(k).toIntOrNull()?.takeIf{it in 1..40}?.let{" "+k+"=\""+it+"\""}}.joinToString("")
                wrap(t,attrs)
            }
            "list"->wrap(if(n.attr("list-type") in setOf("order","ordered","alpha-lower","alpha-upper","roman-lower","roman-upper"))"ol" else "ul")
            "list-item"->wrap("li")
            "fig","table-wrap"->wrap("figure")
            "label"->wrap("strong")
            "graphic","inline-graphic"->{
                val name=rasterName(n.attr("xlink:href").ifBlank{n.attr("href")})
                if(name.isNotBlank())append("<img data-reader-figure=\""+readerEscape(name)+"\" alt=\"原文图像 "+readerEscape(name)+"（尚未加载）\">")
                else append("<p>〔图像格式或地址未支持，请查看原文〕</p>")
            }
            "xref"->{
                val rid=readerAnchor(n.attr("rid").substringBefore(' '))
                if(rid.isNotBlank())wrap("a"," href=\"#"+readerEscape(rid)+"\"") else children()
            }
            "ref"->wrap("p")
            "element-citation","mixed-citation","person-group","name","surname","given-names","year","source","volume","issue","fpage","lpage","pub-id","article-title"->{children();append(" ")}
            "disp-formula","inline-formula","math"->{
                val alt=n.selectFirst("alt-text")?.text().orEmpty()
                append("<span>〔公式："+readerEscape(alt.ifBlank{"请在原始PDF核对"})+"〕</span>")
            }
            "break"->append("<br>")
            else->children()
        }
    }
    val title=d.selectFirst("article-meta > title-group > article-title")?.text().orEmpty()
    if(title.isNotBlank())append("<h1>"+readerEscape(title)+"</h1>")
    d.select("article-meta > abstract").forEach{a->append("<h2>Abstract</h2>");render(a,0,2)}
    d.select("article > body, article > back").forEach{render(it,0,2)}
    require(out.isNotBlank()){"没有可渲染的 JATS 内容"}
    return cleanReaderFragment(out.toString())
}
fun plainReaderFragment(title:String,body:String):String=buildString{
    append("<h1>"+readerEscape(title)+"</h1>")
    body.split(Regex("\\n\\s*\\n")).forEach{p->
        if(p.isNotBlank()){
            if(p.startsWith("## "))append("<h2>"+readerEscape(p.removePrefix("## "))+"</h2>")
            else append("<p>"+readerEscape(p).replace("\n","<br>")+"</p>")
        }
    }
}
fun paperReaderFragment(doc:PaperFullText,zh:PaperFullText?,mode:String,meta:String):String{
    if(mode=="原文"&&doc.richHtml.isNotBlank())return "<p><small>"+readerEscape(meta)+"</small></p>"+doc.richHtml
    return buildString{
        fun block(tag:String,en:String,cn:String){
            if(en.isNotBlank()&&(mode!="中文"||cn.isBlank()))append("<"+tag+">"+readerEscape(en)+"</"+tag+">")
            if(mode!="原文"&&cn.isNotBlank())append("<"+tag+">"+readerEscape(cn)+"</"+tag+">")
        }
        block("h1",doc.title,zh?.title.orEmpty())
        append("<p><small>"+readerEscape(meta)+"</small></p>")
        if(mode!="原文")append("<p><small>Translated by Google · 机器译文未审核。图表、引用及公式请切回原文图文版核对。</small></p>")
        else if(doc.richHtml.isBlank())append("<p><small>当前为文字提取版，图表可能未包含，请核对官方原文。</small></p>")
        doc.sections.forEachIndexed{i,s->
            val z=zh?.sections?.getOrNull(i)
            block("h2",s.heading,z?.heading.orEmpty())
            s.paragraphs.forEachIndexed{j,p->block("p",p,z?.paragraphs?.getOrNull(j).orEmpty())}
        }
    }
}
data class ReaderStyle(val size:Int=18,val theme:String="浅蓝",val font:String="默认",val spacing:String="舒适",val margin:Int=16)
fun readerPage(fragment:String,style:ReaderStyle,images:Map<String,String> = emptyMap()):String{
    val body=Jsoup.parseBodyFragment(cleanReaderFragment(fragment))
    body.select("img").forEach{e->
        val k=e.attr("data-reader-figure").ifBlank{e.attr("data-reader-url")}
        val image=images[k]
        if(image!=null&&image.startsWith("data:image/")&&image.substringBefore(";base64,") in setOf("data:image/png","data:image/jpeg","data:image/gif","data:image/webp")&&image.contains(";base64,"))e.attr("src",image)
        else e.replaceWith(Element("p").text("〔"+e.attr("alt")+"〕"))
    }
    val (bg,fg)=when(style.theme){
        "白色"->"#ffffff" to "#202a30";"护眼"->"#e5eddc" to "#233729";"米黄"->"#f6eedc" to "#3c3227";"夜间"->"#222729" to "#e0e6e9";else->"#eaf2f8" to "#193746"
    }
    val family=when(style.font){"衬线"->"serif";"等宽"->"monospace";else->"sans-serif"}
    val line=when(style.spacing){"紧凑"->"1.4";"宽松"->"2.05";else->"1.7"}
    return """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'">
<style>html,body{margin:0;background:"""+bg+";color:"+fg+";font-family:"+family+";font-size:"+style.size.coerceIn(12,28)+"px;line-height:"+line+";overflow-wrap:anywhere}body{padding:"+style.margin.coerceIn(6,32)+"""px;box-sizing:border-box}h1{font-size:1.45em;line-height:1.35}h2{font-size:1.24em}h3{font-size:1.12em}p{margin:0 0 .95em}img{display:block;max-width:100%;height:auto;margin:.5em auto}figure{margin:1em 0}table{display:block;max-width:100%;overflow-x:auto;border-collapse:collapse;font-size:.88em}th,td{border:1px solid #86939a;padding:.45em;vertical-align:top;min-width:3em}a{color:inherit;text-decoration:underline}pre{white-space:pre-wrap}small{opacity:.8} @media print{body{background:white;color:black}table{display:table;max-width:100%}tr,figure{break-inside:avoid}}</style></head><body>"""+body.body().html()+"</body></html>"
}
