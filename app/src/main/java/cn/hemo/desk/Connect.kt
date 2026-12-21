package cn.hemo.desk

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

private class RequestState(private val scope:CoroutineScope){
    var job by mutableStateOf<Job?>(null)
    var message by mutableStateOf("")
    fun run(task:suspend ()->Unit){
        if(job!=null)return
        message=""
        job=scope.launch(start=CoroutineStart.LAZY){
            try{task()}catch(e:CancellationException){message="已取消";throw e}
            catch(e:Exception){message=explain(e)}
            finally{job=null}
        }
        job?.start()
    }
}
@Composable private fun RequestState.StatusView(){
    if(job!=null){
        LinearProgressIndicator(Modifier.fillMaxWidth())
        TextButton({job?.cancel()}){Text("取消请求")}
    }
    if(message.isNotEmpty())Label(message,14,Ocean)
}
@Composable fun ChannelSetup(d:Desk,save:(Desk)->Unit){
    val ctx=LocalContext.current
    val permission="android.permission.ACCESS_LOCAL_NETWORK"
    var lanHint by remember{mutableStateOf("")}
    val lan=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        lanHint=if(granted)"已允许访问局域网" else "未授权。如系统不再提示，请到应用设置中允许访问本地网络。"
    }
    var name by remember{mutableStateOf(d.activeChannel)}
    val scope=rememberCoroutineScope()
    val req=remember{RequestState(scope)}
    var cfg by remember{mutableStateOf(d.connections[name]?:defaults(name))}
    var ids by remember{mutableStateOf(emptyList<String>())}
    val ready=req.job==null
    Banner("支持 HTTPS 和 HTTP。密钥在本机加密保存。请使用获授权的接口，测试可能计费。")
    Choices(channels,name){if(ready&&it!=name){name=it;cfg=d.connections[name]?:defaults(name);ids=emptyList();req.message=""}}
    CardArea{
        Label("接口协议",16,bold=true)
        Choices(protocols,cfg.protocol){if(ready && cfg.protocol!=it){cfg=Channel(protocol=it);ids=emptyList();req.message=""}}
        Label(when(cfg.protocol){
            protocols[1]->"填写以 /v1beta 结尾的地址，使用 x-goog-api-key"
            protocols[2]->"填写以 /v1 结尾的地址，使用 x-api-key"
            else->"兼容接口填到 /v1，无需附加 /chat/completions"
        },13,Muted)
        if(cfg.base.startsWith("http://",true)) Banner("HTTP 会明文传输密钥和内容，请仅在可信网络使用测试数据，优先选择 HTTPS。")
        Field("Base URL",cfg.base){if(ready){cfg=cfg.copy(base=it.trim(),key="");ids=emptyList();req.message=""}}
        OutlinedTextField(cfg.key,{if(ready){cfg=cfg.copy(key=it.trim());ids=emptyList();req.message=""}},
            label={Text("API Key")},singleLine=true,modifier=Modifier.fillMaxWidth(),visualTransformation=PasswordVisualTransformation())
        Field("模型 ID",cfg.model){if(ready){cfg=cfg.copy(model=it.trim());req.message=""}}
        if(ids.isNotEmpty())Choices(ids.take(120),cfg.model){if(ready){cfg=cfg.copy(model=it);req.message=""}}
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton(onClick={req.run{
                ids=cfg.models()
                req.message=if(ids.isEmpty())"未提供模型列表，可手填 ID" else "找到 ${ids.size} 个模型，可横滑选择或手填"
            }},enabled=ready){Text("获取模型")}
            OutlinedButton(onClick={req.run{
                cfg.request("",true)
                req.message="已收到模型文本响应"
            }},enabled=ready){Text("测试对话")}
        }
        req.StatusView()
    }
    if(ready){
        ButtonBar("保存并使用 $name",Icons.Outlined.Check){
            try{
                endpoint(cfg.base);cfg.headers()
                if(cfg.model.isBlank())throw OnlineError("请填写模型 ID")
                save(d.copy(connections=d.connections+(name to cfg),activeChannel=name))
            }catch(e:Exception){req.message=explain(e)}
        }
        TextButton({
            if(ctx.checkSelfPermission(permission)==android.content.pm.PackageManager.PERMISSION_GRANTED)
                lanHint="已允许访问局域网"
            else lan.launch(permission)
        }){Text("授权访问局域网接口（可选）")}
        if(lanHint.isNotEmpty())Label(lanHint,13,Muted)
        if(name in d.connections)TextButton({
            val remaining=d.connections-name
            save(d.copy(connections=remaining,activeChannel=if(d.activeChannel==name)remaining.keys.firstOrNull()?:channels.first() else d.activeChannel))
        }){Text("移除该渠道及密钥")}
    }
}

@Composable fun OnlinePage(d:Desk,setup:()->Unit,collect:(Record)->Unit){
    val scope=rememberCoroutineScope()
    val req=remember{RequestState(scope)}
    val ctx=LocalContext.current
    var mode by remember{mutableStateOf("医学检索")}
    var query by remember{mutableStateOf("")}
    var oaOnly by remember{mutableStateOf(true)}
    var question by remember{mutableStateOf("")}
    var results by remember{mutableStateOf(emptyList<PaperEntry>())}
    var activePaper by remember{mutableStateOf<PaperEntry?>(null)}
    var activeFullText by remember{mutableStateOf<PaperFullText?>(null)}
    var response by remember{mutableStateOf("")}
    var approval by remember{mutableStateOf(false)}
    val cfg=d.connections[d.activeChannel]
    val ready=req.job==null
    fun openUrl(url:String){
        if(url.isBlank())return
        runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.onFailure{req.message="未找到浏览器"}
    }
    fun buildRecord(item:PaperEntry,fullText:PaperFullText?=null):Record{
        val tags=listOfNotNull(
            item.pmcid.takeIf{it.isNotBlank()},
            item.pmid.takeIf{it.isNotBlank()}?.let{"PMID $it"},
            item.doi.takeIf{it.isNotBlank()}?.let{"DOI $it"},
            "Europe PMC"
        ).joinToString(" · ")
        val header=listOf(item.authors,item.journal,item.date).filter{it.isNotBlank()}.joinToString(" · ")
        val body=if(fullText!=null) fullText.toPlainText()
            else item.abstractText.ifBlank{"仅收藏题录，未获取全文。"}
        return Record(
            owner="",
            kind="资料",
            title=item.title,
            group="文献",
            source=item.link,
            tags=tags,
            notes=if(header.isNotBlank()) header+"\n\n"+body else body
        )
    }
    Choices(listOf("医学检索","在线问答"),mode){if(ready){mode=it;req.message=""}}
    if(mode=="医学检索"){
        CardArea{
            Label("Europe PMC 文献检索",18,bold=true)
            Label("无需密钥。默认仅检索开放获取文献（含 medRxiv 预印本），支持应用内直接阅读全文。请勿输入个人病历。",14,Muted)
            Field("例如 hemodialysis anemia",query){if(ready){query=it;results=emptyList();req.message=""}}
            Choices(listOf("hemodialysis","CKD-MBD","dialysis hypotension"),query){if(ready){query=it;results=emptyList();req.message=""}}
            FilterChip(
                selected=oaOnly,
                onClick={if(ready)oaOnly=!oaOnly},
                label={Text(if(oaOnly)"仅看免费全文（OA）" else "显示全部文献（含收费题录）")},
                leadingIcon={Icon(if(oaOnly)Icons.Outlined.LockOpen else Icons.Outlined.FilterList,null,Modifier.size(18.dp))},
                shape=RoundedCornerShape(14.dp),
                colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Teal,selectedLabelColor=White)
            )
            if(ready)ButtonBar("检索 Europe PMC",Icons.Outlined.Search){
                if(query.isBlank())req.message="请填写检索词" else req.run{
                    results=emptyList()
                    results=papers(query,oaOnly)
                    val oaCount=results.count{it.canReadFullText}
                    req.message=if(results.isEmpty())"暂无匹配结果" else "已获取 ${results.size} 条文献，其中 $oaCount 篇可直接阅读原文"
                }
            }
            req.StatusView()
        }
        results.forEach{item->
            CardArea{
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                    Pill(item.badge)
                    if(item.canReadFullText) Pill("开放全文",Teal)
                    else if(item.pdfUrl.isNotBlank()) Pill("可看 PDF",Ocean)
                }
                SelectionContainer{Label(item.title,16,bold=true)}
                val meta=listOf(item.authors,item.journal,item.date).filter{it.isNotBlank()}.joinToString("  ·  ")
                if(meta.isNotBlank()) Label(meta,13,Muted,lines=2)
                if(item.abstractText.isNotBlank()){
                    SelectionContainer{Label(item.abstractText,14,Ink,lines=4)}
                }
                val saved=d.records.any{it.kind=="资料" && it.source==item.link}
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    if(item.canReadFullText){
                        TextButton(onClick={
                            if(ready)req.run{
                                val doc=fetchFullText(item.pmcid)
                                activePaper=item
                                activeFullText=doc
                            }
                        },enabled=ready){Text("阅读原文")}
                    }
                    if(item.pdfUrl.isNotBlank()){
                        TextButton({openUrl(item.pdfUrl)}){Text("打开 PDF")}
                    }
                    TextButton({openUrl(item.link)}){Text("打开网页")}
                    TextButton(onClick={collect(buildRecord(item))},enabled=!saved){Text(if(saved)"已收藏" else "收藏摘要")}
                }
            }
        }
        if(activePaper!=null && activeFullText!=null){
            val paper=activePaper!!
            val doc=activeFullText!!
            val saved=d.records.any{it.kind=="资料" && it.source==paper.link}
            Dialog(
                onDismissRequest={activePaper=null;activeFullText=null},
                properties=DialogProperties(usePlatformDefaultWidth=false)
            ){
                Surface(Modifier.fillMaxSize().padding(top=16.dp),color=Paper){
                    Column(Modifier.fillMaxSize()){
                        Row(
                            Modifier.fillMaxWidth().background(White).padding(horizontal=8.dp,vertical=8.dp),
                            verticalAlignment=Alignment.CenterVertically
                        ){
                            IconButton({activePaper=null;activeFullText=null}){Icon(Icons.Outlined.Close,"关闭",tint=Ink)}
                            Label(paper.badge+" · 全文阅读",16,Ink,true,Modifier.weight(1f),lines=1)
                            if(paper.pdfUrl.isNotBlank()) TextButton({openUrl(paper.pdfUrl)}){Text("PDF")}
                            TextButton({openUrl(paper.link)}){Text("网页")}
                        }
                        HorizontalDivider(color=Edge)
                        SelectionContainer(Modifier.weight(1f).fillMaxWidth()){
                            Column(
                                Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                                verticalArrangement=Arrangement.spacedBy(12.dp)
                            ){
                                Label(doc.title.ifBlank{paper.title},20,Ink,true)
                                val meta=listOf(paper.authors,paper.journal,paper.date).filter{it.isNotBlank()}.joinToString(" · ")
                                if(meta.isNotBlank()) Label(meta,13,Muted)
                                doc.sections.forEach{sec->
                                    if(sec.heading.isNotBlank()){
                                        Spacer(Modifier.height(4.dp))
                                        Label(sec.heading,17,Ocean,true)
                                    }
                                    sec.paragraphs.forEach{para->
                                        Label(para,15,Ink)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Label("来源：Europe PMC（${paper.pmcid}）· 图表与参考文献请点右上角网页或 PDF 查看",12,Muted)
                            }
                        }
                        HorizontalDivider(color=Edge)
                        Row(
                            Modifier.fillMaxWidth().background(White).padding(horizontal=16.dp,vertical=10.dp),
                            horizontalArrangement=Arrangement.spacedBy(10.dp)
                        ){
                            Button(
                                onClick={collect(buildRecord(paper,doc))},
                                enabled=!saved,
                                modifier=Modifier.weight(1f),
                                shape=RoundedCornerShape(12.dp)
                            ){Text(if(saved)"已收藏到知识库" else "收藏全文到知识库")}
                        }
                    }
                }
            }
        }
    }else{
        CardArea{
            Item(if(cfg==null)"配置 AI 接口" else d.activeChannel+" · "+cfg.model,"切换或测试 API",Icons.Outlined.Settings){if(ready)setup()}
            Banner("仅限公开知识学习。只发送本次输入及固定学习提示，不读取患者档案、图片、知识库或检索记录。")
            Field("输入公开医学知识问题",question,true){if(ready){question=it.take(3000);response="";req.message=""}}
            if(cfg!=null&&ready)ButtonBar("预览并发送",Icons.Outlined.Send){
                if(question.isBlank())req.message="请输入问题" else approval=true
            }
            req.StatusView()
        }
        if(approval&&cfg!=null)AlertDialog(onDismissRequest={approval=false},title={Text("确认联网问答")},text={
            Text("发送至 ${cfg.base}\n模型 ${cfg.model}\n\n${question.take(260)}${if(question.length>260)"…" else ""}\n\n将发送完整输入。请确认不含任何个人资料，调用可能计费。")
        },confirmButton={TextButton({approval=false;req.run{response="";response=cfg.request(question)}}){Text("确认发送")}},dismissButton={TextButton({approval=false}){Text("取消")}})
        if(response.isNotEmpty())CardArea{
            Pill("模型回答 · 证据未核验",Peach)
            SelectionContainer{Label(response,15)}
            Label("不用于诊疗、处方或剂量判断。",13,Muted)
        }
    }
}
