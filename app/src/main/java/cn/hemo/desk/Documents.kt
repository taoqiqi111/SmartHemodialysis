package cn.hemo.desk

import android.content.Context
import android.net.Uri
import android.graphics.pdf.PdfRenderer
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

data class ImportedMedicalDocument(val name:String,val format:String,val text:String,val completeness:String,val warning:String)
private fun boundedRead(input:InputStream,limit:Int):ByteArray{
    val out=ByteArrayOutputStream()
    val buf=ByteArray(8192)
    while(true){
        val n=input.read(buf)
        if(n<0)break
        require(out.size()+n<=limit){"文件或解压内容过大"}
        out.write(buf,0,n)
    }
    return out.toByteArray()
}
fun docxText(bytes:ByteArray):String{
    require(bytes.size<=20*1024*1024){"DOCX 过大"}
    var xml:ByteArray?=null
    ZipInputStream(ByteArrayInputStream(bytes)).use{zip->
        var count=0
        var total=0
        while(true){
            val item=zip.nextEntry?:break
            require(++count<=500){"DOCX 条目过多"}
            val data=boundedRead(zip,20*1024*1024-total)
            total+=data.size
            if(item.name=="word/document.xml"){
                require(xml==null){"重复正文条目"}
                xml=data
            }
            zip.closeEntry()
        }
    }
    val source=xml?:error("未找到 DOCX 正文")
    val str=source.toString(Charsets.UTF_8)
    require(!str.contains("<!DOCTYPE",true)&&!str.contains("<!ENTITY",true)&&!str.contains('\u0000')){"禁止外部实体或未知编码"}
    val factory=SAXParserFactory.newInstance().apply{
        isNamespaceAware=true
        setFeature("http://xml.org/sax/features/external-general-entities",false)
        setFeature("http://xml.org/sax/features/external-parameter-entities",false)
    }
    val out=StringBuilder()
    factory.newSAXParser().parse(ByteArrayInputStream(source),object:DefaultHandler(){
        var inText=false
        override fun startElement(uri:String?,localName:String?,qName:String?,attributes:Attributes?){
            if(uri=="http://schemas.openxmlformats.org/wordprocessingml/2006/main"){
                if(localName=="t")inText=true
                if(localName=="tab")out.append('\t')
                if(localName=="br")out.append('\n')
            }
        }
        override fun characters(ch:CharArray,start:Int,length:Int){
            if(inText){require(out.length+length<=400000){"正文过长，请拆分导入"};out.append(ch,start,length)}
        }
        override fun endElement(uri:String?,localName:String?,qName:String?){
            if(uri=="http://schemas.openxmlformats.org/wordprocessingml/2006/main"){
                if(localName=="t")inText=false
                if(localName in listOf("p","tr"))out.append('\n')
                if(localName=="tc")out.append('\t')
            }
        }
    })
    return out.toString().trim()
}
suspend fun importMedicalDocument(ctx:Context,uri:Uri):ImportedMedicalDocument=withContext(Dispatchers.IO){
    require(uri.scheme=="content"){"请选择系统文件"}
    val resolver=ctx.contentResolver
    val name=resolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}?:"导入文档"
    val mime=resolver.getType(uri).orEmpty()
    if(mime=="application/pdf"||name.endsWith(".pdf",true)){
        val fd=resolver.openFileDescriptor(uri,"r")?:error("无法打开 PDF")
        val pages=mutableListOf<String>();var empty=0;var chars=0
        val pdf=try{PdfRenderer(fd)}catch(e:Exception){fd.close();throw e}
        val count=pdf.use{renderer->
            require(renderer.pageCount<=500){"PDF 超过500页，请拆分"}
            for(i in 0 until renderer.pageCount){
                ensureActive()
                val page=renderer.openPage(i).use{p->p.textContents.joinToString("\n"){it.text}}
                if(page.isBlank())empty++
                chars+=page.length
                require(chars<=400000){"正文超过40万字符，请拆分"}
                pages.add("【PDF 第 "+(i+1)+" 页】\n"+page.ifBlank{"（无可提取文字，请补充截图 OCR）"})
            }
            renderer.pageCount
        }
        require(count>empty){"此 PDF 无文字层，请使用截图 OCR"}
        ImportedMedicalDocument(name,"PDF",pages.joinToString("\n\n"),if(empty==0)"文字层已提取，图表待核验" else "部分正文","共 "+count+" 页，"+empty+" 页无文字。原 PDF 请自行保留，表格和阅读顺序需核验。")
    }else{
        val bytes=resolver.openInputStream(uri)?.use{boundedRead(it,20*1024*1024)}?:error("无法打开文档")
        val docx=name.endsWith(".docx",true)||mime=="application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        require(docx||mime=="text/plain"||name.endsWith(".txt",true)){"仅支持 PDF、DOCX、TXT"}
        val result=if(docx)docxText(bytes) else bytes.toString(Charsets.UTF_8)
        require(result.isNotBlank()&&result.length<=400000&&!result.contains('\u0000')){"正文为空或格式不支持"}
        ImportedMedicalDocument(name,if(docx)"DOCX" else "TXT",result,"正文提取，待核验","已本机提取正文。原文件请自行保留，图片、公式、页眉及复杂表格布局未完整解析。")
    }
}
data class ExtractedCard(val title:String,val excerpt:String,val start:Int,val end:Int)
private val sections=listOf("适应证","用法用量","不良反应","禁忌","注意事项","药物相互作用","特殊人群","药理毒理","药代动力学","贮藏")
fun labelCards(text:String):List<ExtractedCard>{
    val matches=Regex("(?m)^\\s*(?:【|\\[)?("+sections.joinToString("|")+")(?:】|\\])?\\s*[:：]?").findAll(text).toList()
    return matches.mapIndexedNotNull{i,m->
        val start=m.range.first
        val end=minOf(matches.getOrNull(i+1)?.range?.first?:text.length,start+6000)
        if(end<=start)null else ExtractedCard(m.groupValues[1],text.substring(start,end),start,end)
    }
}
private val tagGroups=linkedMapOf("血液净化原理" to listOf("弥散","吸附","灌流","对流"),"贫血" to listOf("贫血","血红蛋白","促红素"),"钙磷代谢" to listOf("甲状旁腺","血磷","西那卡塞"),"透析并发症" to listOf("腹痛","低血压","肌肉痉挛"),"血管通路" to listOf("内瘘","导管","血管通路"),"临床药学" to listOf("药代动力学","用法用量","药物相互作用"))
fun localDocumentTags(text:String):List<String> = tagGroups.filterValues{terms->terms.any{text.contains(it,true)}}.keys.toList()
fun extractCards(r:Record):List<ExtractedCard>{
    if(r.group=="说明书")return labelCards(r.notes)
    return localDocumentTags(r.notes).flatMap{tag->
        tagGroups.getValue(tag).flatMap{q->findEvidence(listOf(r),q,1)}.map{ExtractedCard(tag,it.text,it.start,it.end)}
    }.distinctBy{it.start to it.end}.take(12)
}
