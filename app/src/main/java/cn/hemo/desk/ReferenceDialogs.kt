package cn.hemo.desk

import android.content.Intent
import android.net.Uri
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

private class KnowledgeTextToolbar(
    private val view:View,
    private val onSaveSelection:()->Unit
):TextToolbar{
    private var actionMode:ActionMode?=null
    override var status:TextToolbarStatus=TextToolbarStatus.Hidden
        private set

    override fun showMenu(
        rect:Rect,
        onCopyRequested:(()->Unit)?,
        onPasteRequested:(()->Unit)?,
        onCutRequested:(()->Unit)?,
        onSelectAllRequested:(()->Unit)?
    ){
        val callback=object:ActionMode.Callback2(){
            override fun onCreateActionMode(mode:ActionMode,menu:Menu):Boolean{
                if(onCopyRequested!=null){
                    menu.add(0,1,0,"复制").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                    menu.add(0,2,1,"加入知识库").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                }
                if(onSelectAllRequested!=null){
                    menu.add(0,3,2,"全选").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                }
                return true
            }
            override fun onPrepareActionMode(mode:ActionMode,menu:Menu):Boolean=false
            override fun onActionItemClicked(mode:ActionMode,item:MenuItem):Boolean{
                return when(item.itemId){
                    1->{onCopyRequested?.invoke();mode.finish();true}
                    2->{
                        onCopyRequested?.invoke()
                        view.post{onSaveSelection()}
                        mode.finish()
                        true
                    }
                    3->{onSelectAllRequested?.invoke();true}
                    else->false
                }
            }
            override fun onDestroyActionMode(mode:ActionMode){
                status=TextToolbarStatus.Hidden
                actionMode=null
            }
            override fun onGetContentRect(mode:ActionMode,view:View,outRect:android.graphics.Rect){
                outRect.set(rect.left.toInt(),rect.top.toInt(),rect.right.toInt(),rect.bottom.toInt())
            }
        }
        if(actionMode==null){
            status=TextToolbarStatus.Shown
            actionMode=view.startActionMode(callback,ActionMode.TYPE_FLOATING)
        }else{
            actionMode?.invalidate()
        }
    }

    override fun hide(){
        status=TextToolbarStatus.Hidden
        actionMode?.finish()
        actionMode=null
    }
}

@Composable
fun PaperReaderDialog(
    paper:PaperEntry,
    doc:PaperFullText,
    alreadySaved:Boolean=false,
    onDismiss:()->Unit,
    onCollect:((Record)->Unit)?=null
){
    val ctx=LocalContext.current
    val view=LocalView.current
    val clipboard=LocalClipboardManager.current
    val scope=rememberCoroutineScope()
    var translatedDoc by remember(paper.pmcid){mutableStateOf<PaperFullText?>(null)}
    var displayMode by remember(paper.pmcid){mutableStateOf("原文")}
    var transJob by remember{mutableStateOf<Job?>(null)}
    var transStatus by remember{mutableStateOf("")}
    var enhancedReader by remember(paper.pmcid){mutableStateOf(true)}
    var immersive by remember(paper.pmcid){mutableStateOf(false)}
    LaunchedEffect(doc){ReaderTranslationCache.read(ctx,paperTranslationBlocks(doc))?.let{if(transJob==null)translatedDoc=rebuildPaperTranslation(doc,it)}}

    var snippetText by remember{mutableStateOf<String?>(null)}
    var snippetTitle by remember{mutableStateOf("")}
    var snippetGroup by remember{mutableStateOf("文献")}
    var snippetTags by remember{mutableStateOf("")}
    var snippetZh by remember{mutableStateOf("")}
    var snippetBusy by remember{mutableStateOf(false)}

    fun openUrl(url:String){
        if(url.isBlank())return
        runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.onFailure{
            Toast.makeText(ctx,"未找到浏览器",Toast.LENGTH_SHORT).show()
        }
    }
    fun startTranslate(){
        if(transJob!=null)return
        if(translatedDoc!=null){
            displayMode=when(displayMode){"原文"->"双语对照";"双语对照"->"中文";else->"原文"}
            return
        }
        transStatus="正在调用 Google 翻译…"
        transJob=scope.launch{
            try{
                val zh=cachedPaperTranslation(ctx,doc){msg->transStatus=msg}
                translatedDoc=zh
                displayMode="双语对照"
                transStatus="翻译完成"
            }catch(e:CancellationException){transStatus="已取消翻译";throw e}
            catch(e:Exception){transStatus=explain(e)}
            finally{transJob=null}
        }
    }
    fun openSnippetSaver(){
        val clip=clipboard.getText()?.text?.trim().orEmpty()
        if(clip.isBlank()){
            Toast.makeText(ctx,"请先长按选中或复制一段文字",Toast.LENGTH_SHORT).show()
            return
        }
        snippetText=clip
        snippetTitle=clip.lineSequence().firstOrNull().orEmpty().take(40).ifBlank{paper.title.take(40)}
        snippetGroup="文献"
        snippetTags=listOf(paper.badge,"知识点摘录").filter{it.isNotBlank()}.joinToString(" · ")
        snippetZh=""
    }

    val toolbar=remember(view,onCollect){
        if(onCollect!=null) KnowledgeTextToolbar(view){openSnippetSaver()} else null
    }

    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize(),color=Paper){
            // Apply the dialog window's safe insets once, before measuring header, body and footer.
            Column(Modifier.fillMaxSize().safeDrawingPadding().clipToBounds()){
                if(!immersive)Row(
                    Modifier.fillMaxWidth().background(White).padding(horizontal=6.dp,vertical=6.dp),
                    verticalAlignment=Alignment.CenterVertically
                ){
                    IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭",tint=Ink)}
                    Label(paper.badge.ifBlank{"全文"},15,Ink,true,Modifier.weight(1f),lines=1)
                    TextButton(
                        onClick={startTranslate()},
                        enabled=transJob==null,
                        contentPadding=PaddingValues(horizontal=8.dp,vertical=4.dp)
                    ){
                        Text(when{
                            transJob!=null->"翻译中"
                            translatedDoc!=null->displayMode
                            else->"翻译"
                        })
                    }
                    if(paper.pdfUrl.isNotBlank()) TextButton({openUrl(paper.pdfUrl)},contentPadding=PaddingValues(horizontal=8.dp,vertical=4.dp)){Text("PDF")}
                    TextButton({openUrl(paper.link)},contentPadding=PaddingValues(horizontal=8.dp,vertical=4.dp)){Text("网页")}
                }
                if(!immersive&&transJob!=null){
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth().background(White).padding(horizontal=16.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                        Label(transStatus,12,Ocean,modifier=Modifier.weight(1f))
                        TextButton({transJob?.cancel()},contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){Text("取消")}
                    }
                }else if(!immersive&&(translatedDoc!=null || transStatus.isNotBlank())){
                    Row(
                        Modifier.fillMaxWidth().background(White).padding(horizontal=12.dp,vertical=4.dp),
                        verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(8.dp)
                    ){
                        if(translatedDoc!=null){
                            Choices(listOf("原文","双语对照","中文"),displayMode){displayMode=it}
                        }else{
                            Label(transStatus,12,if(transStatus.contains("失败")||transStatus.contains("不可"))Peach else Ocean,modifier=Modifier.weight(1f))
                        }
                    }
                }
                HorizontalDivider(color=Edge)
                val bodyContent:@Composable ()->Unit={
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start=18.dp,end=18.dp,top=18.dp,bottom=28.dp),
                        verticalArrangement=Arrangement.spacedBy(12.dp)
                    ){
                        val zh=translatedDoc
                        val titleEn=doc.title.ifBlank{paper.title}
                        val titleZh=zh?.title.orEmpty()
                        when{
                            displayMode=="中文" && titleZh.isNotBlank()->Label(titleZh,20,Ink,true)
                            displayMode=="双语对照" && titleZh.isNotBlank()->{
                                Label(titleEn,18,Ink,true)
                                Label(titleZh,17,Ocean,true)
                            }
                            else->Label(titleEn,20,Ink,true)
                        }
                        val meta=listOf(paper.authors,paper.journal,paper.date).filter{it.isNotBlank()}.joinToString(" · ")
                        if(meta.isNotBlank()) Label(meta,13,Muted)
                        doc.sections.forEachIndexed{si,sec->
                            val secZh=zh?.sections?.getOrNull(si)
                            if(sec.heading.isNotBlank()){
                                Spacer(Modifier.height(4.dp))
                                when{
                                    displayMode=="中文" && !secZh?.heading.isNullOrBlank()->Label(secZh!!.heading,17,Ocean,true)
                                    displayMode=="双语对照" && !secZh?.heading.isNullOrBlank()->{
                                        Label(sec.heading,16,Ocean,true)
                                        Label(secZh!!.heading,15,Teal,true)
                                    }
                                    else->Label(sec.heading,17,Ocean,true)
                                }
                            }
                            sec.paragraphs.forEachIndexed{pi,para->
                                val paraZh=secZh?.paragraphs?.getOrNull(pi).orEmpty()
                                when{
                                    displayMode=="中文" && paraZh.isNotBlank()->Label(paraZh,15,Ink)
                                    displayMode=="双语对照" && paraZh.isNotBlank()->{
                                        Label(para,14,Ink)
                                        Label(paraZh,14,Ocean)
                                    }
                                    else->Label(para,15,Ink)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Label("来源：Europe PMC（${paper.pmcid}）· 长按选中关键句子可直接点「加入知识库」",12,Muted)
                    }
                }
                if(!immersive)Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
                    TextButton({enhancedReader=!enhancedReader}){Text(if(enhancedReader)"切换旧版文字摘录" else "打开自适应阅读器")}
                    if(enhancedReader)Label("长按复制后可剪贴板入库",12,Muted)
                }
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()){
                    if(enhancedReader){
                        val meta=listOf(paper.authors,paper.journal,paper.date).filter{it.isNotBlank()}.joinToString(" · ")
                        ReaderPanel(paperReaderFragment(doc,translatedDoc,displayMode,meta),"paper:"+paper.pmcid+":"+displayMode,Modifier.fillMaxSize(),paper.pmcid,onImmersiveChange={immersive=it})
                    }else if(toolbar!=null){
                        CompositionLocalProvider(LocalTextToolbar provides toolbar){
                            SelectionContainer(Modifier.fillMaxSize(),content=bodyContent)
                        }
                    }else{
                        SelectionContainer(Modifier.fillMaxSize(),content=bodyContent)
                    }
                }
                if(onCollect!=null&&!immersive){
                    HorizontalDivider(color=Edge)
                    Row(
                        Modifier.fillMaxWidth().background(White).padding(horizontal=12.dp,vertical=8.dp),
                        horizontalArrangement=Arrangement.spacedBy(8.dp)
                    ){
                        OutlinedButton(
                            onClick={openSnippetSaver()},
                            modifier=Modifier.weight(1f).heightIn(min=48.dp),
                            shape=RoundedCornerShape(12.dp),
                            contentPadding=PaddingValues(horizontal=8.dp,vertical=8.dp)
                        ){
                            Icon(Icons.Outlined.BookmarkAdd,null,Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("剪贴板入库")
                        }
                        Button(
                            onClick={
                                val tags=listOfNotNull(
                                    paper.pmcid.takeIf{it.isNotBlank()},
                                    paper.pmid.takeIf{it.isNotBlank()}?.let{"PMID $it"},
                                    "Europe PMC"
                                ).joinToString(" · ")
                                val header=listOf(paper.authors,paper.journal,paper.date).filter{it.isNotBlank()}.joinToString(" · ")
                                val body=doc.toPlainText()
                                val rich=doc.richHtml.takeIf{it.length<=250000}.orEmpty()
                                onCollect(Record(
                                    owner="",kind="资料",title=paper.title,group="文献",
                                    source=paper.link,tags=tags,
                                    notes=if(header.isNotBlank()) header+"\n\n"+body else body,
                                    richHtml=rich,documentInfo=DocumentInfo(format="Europe PMC / JATS",completeness="原文提取版；图表、截断及许可需核验")
                                ))
                            },
                            enabled=!alreadySaved,
                            modifier=Modifier.weight(1f).heightIn(min=48.dp),
                            contentPadding=PaddingValues(horizontal=8.dp,vertical=8.dp),
                            shape=RoundedCornerShape(12.dp)
                        ){Text(if(alreadySaved)"已收藏到知识库" else "收藏全文")}
                    }
                }
            }
        }
    }

    if(snippetText!=null && onCollect!=null){
        AlertDialog(
            onDismissRequest={if(!snippetBusy)snippetText=null},
            title={Text("加入关键知识点到知识库")},
            text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Field("标题",snippetTitle){snippetTitle=it}
                    Choices(bookGroups,snippetGroup){snippetGroup=it}
                    Field("标签",snippetTags){snippetTags=it}
                    Label("选中原文：",12,Muted)
                    SelectionContainer{Label(snippetText!!.take(1200),13,Ink)}
                    if(snippetZh.isNotBlank()){
                        Label("中文译文：",12,Teal,true)
                        SelectionContainer{Label(snippetZh,13,Ocean)}
                    }
                    OutlinedButton(
                        onClick={
                            if(!snippetBusy){
                                snippetBusy=true
                                scope.launch{
                                    try{
                                        snippetZh=cachedLabelTranslation(ctx,snippetText!!.take(2000),true){}
                                    }catch(e:CancellationException){throw e}
                                    catch(e:Exception){Toast.makeText(ctx,explain(e),Toast.LENGTH_SHORT).show()}
                                    finally{snippetBusy=false}
                                }
                            }
                        },
                        enabled=!snippetBusy,
                        shape=RoundedCornerShape(10.dp)
                    ){Text(if(snippetBusy)"翻译中…" else "Google 翻译这段")}
                }
            },
            confirmButton={
                TextButton(onClick={
                    val textBody=buildString{
                        append(snippetText)
                        if(snippetZh.isNotBlank()){append("\n\n【中文译文】\n");append(snippetZh)}
                        append("\n\n来源：${paper.title}")
                    }
                    onCollect(Record(
                        owner="",kind="资料",
                        title=snippetTitle.ifBlank{paper.title.take(40)},
                        group=snippetGroup,source=paper.link,
                        tags=snippetTags,notes=textBody
                    ))
                    snippetText=null
                },enabled=!snippetBusy){Text("保存到知识库")}
            },
            dismissButton={TextButton({snippetText=null},enabled=!snippetBusy){Text("取消")}}
        )
    }
}

@Composable
fun VascularAccessGuideDialog(
    onDismiss:()->Unit,
    onSelect:(String)->Unit,
    onSearchLit:(String)->Unit
){
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize(),color=Paper){
            // Apply the dialog window's safe insets once, before measuring header, body and footer.
            Column(Modifier.fillMaxSize().safeDrawingPadding().clipToBounds()){
                Row(
                    Modifier.fillMaxWidth().background(White).padding(horizontal=8.dp,vertical=8.dp),
                    verticalAlignment=Alignment.CenterVertically
                ){
                    IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭",tint=Ink)}
                    Label("主流血管通路选择指南",17,Ink,true,Modifier.weight(1f))
                }
                HorizontalDivider(color=Edge)
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)
                ){
                    CardArea{
                        Label("推荐优先顺序（KDOQI / 中国血液净化 SOP）",14,Ocean,true)
                        Label("AVF（自体内瘘）→ AVG（人工血管）→ TCC（长期导管）→ NCC（临时导管）",14,Ink,true)
                        Label("建立前建议常规血管超声评估；保护非惯用侧上肢静脉，避免不必要的穿刺与 PICC。",13,Muted)
                    }
                    vascularAccessOptions.forEach{opt->
                        CardArea{
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                                Pill(opt.code,Ocean)
                                Pill(opt.priority,if(opt.code=="AVF")Teal else Muted)
                            }
                            Label(opt.name,16,Ink,true)
                            Label(opt.summary,14,Ink)
                            Label("适用人群："+opt.indications,13,Muted)
                            Label(opt.prosAndCons,13,Ink)
                            Label("监测与护理："+opt.monitoring,13,Muted)
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                OutlinedButton({onSelect(opt.quickValue);onDismiss()}){Text("填入该通路")}
                                TextButton({onSearchLit(opt.searchQuery)}){Text("检索相关文献")}
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LiteratureSearchDialog(
    title:String,
    initialQuery:String,
    onDismiss:()->Unit,
    onCollect:((Record)->Unit)?=null
){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var query by remember(initialQuery){mutableStateOf(initialQuery)}
    var oaOnly by remember{mutableStateOf(true)}
    var results by remember{mutableStateOf(emptyList<PaperEntry>())}
    var translatedTitles by remember{mutableStateOf(emptyMap<String,String>())}
    var status by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    var activePaper by remember{mutableStateOf<PaperEntry?>(null)}
    var activeFullText by remember{mutableStateOf<PaperFullText?>(null)}
    fun openUrl(url:String){
        if(url.isBlank())return
        runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.onFailure{status="未找到浏览器"}
    }
    fun runSearch(){
        if(query.isBlank()||job!=null)return
        status=""
        results=emptyList()
        translatedTitles=emptyMap()
        job=scope.launch{
            try{
                val list=papers(query,oaOnly)
                results=list
                status=if(list.isEmpty())"暂无匹配文献" else "找到 ${list.size} 篇，其中 ${list.count{it.canReadFullText}} 篇可直接阅读原文"
            }catch(e:CancellationException){throw e}
            catch(e:Exception){status=explain(e)}
            finally{job=null}
        }
    }
    LaunchedEffect(initialQuery){
        if(initialQuery.isNotBlank()) runSearch()
    }
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize(),color=Paper){
            // Apply the dialog window's safe insets once, before measuring header, body and footer.
            Column(Modifier.fillMaxSize().safeDrawingPadding().clipToBounds()){
                Row(
                    Modifier.fillMaxWidth().background(White).padding(horizontal=8.dp,vertical=8.dp),
                    verticalAlignment=Alignment.CenterVertically
                ){
                    IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭",tint=Ink)}
                    Label(title,17,Ink,true,Modifier.weight(1f),lines=1)
                }
                HorizontalDivider(color=Edge)
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)
                ){
                    CardArea{
                        Field("英文检索词",query){query=it}
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            FilterChip(
                                selected=oaOnly,
                                onClick={if(job==null)oaOnly=!oaOnly},
                                label={Text(if(oaOnly)"仅看免费全文（OA）" else "全部文献")},
                                shape=RoundedCornerShape(14.dp),
                                colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Teal,selectedLabelColor=White)
                            )
                            if(results.isNotEmpty()&&job==null){
                                OutlinedButton(
                                    onClick={
                                        job=scope.launch{
                                            try{
                                                status="正在翻译全部标题…"
                                                translatedTitles=translateTitles(results)
                                                status="标题已翻译（Google 翻译）"
                                            }catch(e:CancellationException){throw e}
                                            catch(e:Exception){status=explain(e)}
                                            finally{job=null}
                                        }
                                    },
                                    shape=RoundedCornerShape(14.dp),
                                    contentPadding=PaddingValues(horizontal=12.dp,vertical=4.dp)
                                ){Text("翻译全部标题")}
                            }
                        }
                        if(job==null) ButtonBar("检索 Europe PMC",Icons.Outlined.Search){runSearch()}
                        else{
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            TextButton({job?.cancel()}){Text("取消请求")}
                        }
                        if(status.isNotBlank()) Label(status,13,Ocean)
                    }
                    results.forEach{item->
                        val titleZh=translatedTitles[item.link]
                        CardArea{
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Pill(item.badge)
                                if(item.canReadFullText) Pill("开放全文",Teal)
                            }
                            SelectionContainer{Label(item.title,15,Ink,true)}
                            if(!titleZh.isNullOrBlank()) SelectionContainer{Label(titleZh,14,Ocean,true)}
                            val meta=listOf(item.authors,item.journal,item.date).filter{it.isNotBlank()}.joinToString(" · ")
                            if(meta.isNotBlank()) Label(meta,12,Muted,lines=2)
                            if(item.abstractText.isNotBlank()) Label(item.abstractText,13,Ink,lines=4)
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(2.dp)){
                                if(item.canReadFullText) TextButton(onClick={
                                    if(job==null)job=scope.launch{
                                        try{
                                            val doc=fetchFullText(item.pmcid)
                                            activePaper=item;activeFullText=doc
                                        }catch(e:CancellationException){throw e}
                                        catch(e:Exception){status=explain(e)}
                                        finally{job=null}
                                    }
                                },enabled=job==null,contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){Text("阅读原文")}
                                TextButton(onClick={
                                    if(job==null)job=scope.launch{
                                        try{
                                            val zh=translateText(item.title)
                                            translatedTitles=translatedTitles+(item.link to zh)
                                        }catch(e:CancellationException){throw e}
                                        catch(e:Exception){status=explain(e)}
                                        finally{job=null}
                                    }
                                },enabled=job==null,contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){Text(if(titleZh.isNullOrBlank())"翻译" else "重译")}
                                if(item.pdfUrl.isNotBlank()) TextButton({openUrl(item.pdfUrl)},contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){Text("PDF")}
                                TextButton({openUrl(item.link)},contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){Text("网页")}
                            }
                        }
                    }
                }
            }
        }
    }
    if(activePaper!=null && activeFullText!=null){
        PaperReaderDialog(
            paper=activePaper!!,
            doc=activeFullText!!,
            onDismiss={activePaper=null;activeFullText=null},
            onCollect=onCollect
        )
    }
}

@Composable
fun DrugReferenceDialog(
    initialTab:String="内置说明书",
    initialGroup:String="全部",
    initialQuery:String="",
    onDismiss:()->Unit,
    onApply:(DrugInfo)->Unit,
    onApplyTitle:(String)->Unit,
    onCollect:((Record)->Unit)?=null
){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var tab by remember{mutableStateOf(initialTab)}
    var filterGroup by remember{mutableStateOf(initialGroup)}
    var localQuery by remember{mutableStateOf("")}
    var expandedDrug by remember{mutableStateOf<String?>(null)}

    var onlineQuery by remember{mutableStateOf(initialQuery)}
    var onlineMode by remember{mutableStateOf("FDA 说明书")}
    var labels by remember{mutableStateOf(emptyList<DrugLabelEntry>())}
    var papersList by remember{mutableStateOf(emptyList<PaperEntry>())}
    var translatedTitles by remember{mutableStateOf(emptyMap<String,String>())}
    var status by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    var expandedLabel by remember{mutableStateOf<String?>(null)}
    var activePaper by remember{mutableStateOf<PaperEntry?>(null)}
    var activeFullText by remember{mutableStateOf<PaperFullText?>(null)}

    fun openUrl(url:String){
        if(url.isBlank())return
        runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}.onFailure{status="未找到浏览器"}
    }
    fun runOnline(q:String,mode:String=onlineMode){
        if(q.isBlank()||job!=null)return
        onlineQuery=q
        onlineMode=mode
        status=""
        labels=emptyList()
        papersList=emptyList()
        translatedTitles=emptyMap()
        job=scope.launch{
            try{
                if(mode=="FDA 说明书"){
                    val res=searchDrugLabels(q)
                    labels=res
                    status=if(res.isEmpty())"未找到匹配的 FDA 说明书，可尝试英文通用名或切换查文献" else "找到 ${res.size} 份药品说明书"
                }else{
                    val res=papers("$q hemodialysis",true)
                    papersList=res
                    status=if(res.isEmpty())"暂无匹配开放文献" else "找到 ${res.size} 篇，其中 ${res.count{it.canReadFullText}} 篇可直读原文"
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){status=explain(e)}
            finally{job=null}
        }
    }

    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize(),color=Paper){
            // Apply the dialog window's safe insets once, before measuring header, body and footer.
            Column(Modifier.fillMaxSize().safeDrawingPadding().clipToBounds()){
                Row(
                    Modifier.fillMaxWidth().background(White).padding(horizontal=8.dp,vertical=8.dp),
                    verticalAlignment=Alignment.CenterVertically
                ){
                    IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭",tint=Ink)}
                    Label("常用药说明书与在线检索",17,Ink,true,Modifier.weight(1f),lines=1)
                }
                HorizontalDivider(color=Edge)
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)
                ){
                    Choices(listOf("内置说明书","在线检索"),tab){tab=it;status=""}
                    if(tab=="内置说明书"){
                        Field("筛选药名或适应证",localQuery){localQuery=it}
                        Choices(listOf("全部")+medGroups,filterGroup){filterGroup=it}
                        val shown=commonDrugs.filter{d->
                            (filterGroup=="全部"||d.group==filterGroup)&&
                            (localQuery.isBlank()||listOf(d.name,d.enName,d.indication,d.usage,d.group).any{it.contains(localQuery.trim(),true)})
                        }
                        if(shown.isEmpty()) Empty("未找到匹配的内置常用药，可切到「在线检索」。")
                        shown.forEach{drug->
                            val open=expandedDrug==drug.name
                            CardArea{
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    Pill(drug.group,Ocean)
                                    Label(drug.enName,12,Muted)
                                }
                                Label(drug.name,16,Ink,true)
                                Label("规格："+drug.spec,13,Muted)
                                Label("适应证："+drug.indication,14,Ink)
                                if(open){
                                    HorizontalDivider(color=Edge)
                                    Label("常规用法："+drug.usage,13,Ink)
                                    Label("禁忌："+drug.contraindications,13,Peach)
                                    Label("不良反应："+drug.adverse,13,Ink)
                                    Label("监测与注意："+drug.monitoring,13,Muted)
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                    TextButton({expandedDrug=if(open)null else drug.name}){Text(if(open)"收起说明书" else "查看说明书")}
                                    TextButton({onApply(drug);onDismiss()}){Text("选用并填入")}
                                    TextButton({tab="在线检索";runOnline(drug.enName,"FDA 说明书")}){Text("查 FDA")}
                                    TextButton({tab="在线检索";runOnline(drug.enName,"Europe PMC 文献")}){Text("查文献")}
                                }
                            }
                        }
                    }else{
                        CardArea{
                            Choices(listOf("FDA 说明书","Europe PMC 文献"),onlineMode){if(job==null){onlineMode=it;status=""}}
                            Field("输入英文通用名（如 heparin / sevelamer）",onlineQuery){onlineQuery=it}
                            Choices(listOf("heparin","enoxaparin","sevelamer","cinacalcet","calcitriol","iron sucrose","roxadustat","amlodipine"),onlineQuery){
                                if(job==null){onlineQuery=it}
                            }
                            if(job==null) ButtonBar("在线检索",Icons.Outlined.Search){runOnline(onlineQuery,onlineMode)}
                            else{
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                TextButton({job?.cancel()}){Text("取消请求")}
                            }
                            if(status.isNotBlank()) Label(status,13,Ocean)
                        }
                        if(onlineMode=="FDA 说明书"){
                            labels.forEach{lbl->
                                val open=expandedLabel==lbl.id
                                CardArea{
                                    Pill("openFDA",Teal)
                                    SelectionContainer{Label(lbl.title,16,Ink,true)}
                                    if(lbl.route.isNotBlank()) Label("途径："+lbl.route,12,Muted)
                                    if(lbl.indications.isNotBlank()) SelectionContainer{Label(lbl.indications,13,Ink,lines=if(open)Int.MAX_VALUE else 4)}
                                    if(open){
                                        if(lbl.dosage.isNotBlank()){Label("用法用量 / Dosage",14,Ocean,true);SelectionContainer{Label(lbl.dosage,13,Ink)}}
                                        if(lbl.warnings.isNotBlank()){Label("警告与注意 / Warnings",14,Peach,true);SelectionContainer{Label(lbl.warnings,13,Ink)}}
                                        if(lbl.contraindications.isNotBlank()){Label("禁忌 / Contraindications",14,Peach,true);SelectionContainer{Label(lbl.contraindications,13,Ink)}}
                                        if(lbl.adverseReactions.isNotBlank()){Label("不良反应 / Adverse Reactions",14,Ocean,true);SelectionContainer{Label(lbl.adverseReactions,13,Ink)}}
                                        if(lbl.interactions.isNotBlank()){Label("药物相互作用 / Interactions",14,Ocean,true);SelectionContainer{Label(lbl.interactions,13,Ink)}}
                                    }
                                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                        TextButton({expandedLabel=if(open)null else lbl.id}){Text(if(open)"收起" else "展开完整说明书")}
                                        TextButton({onApplyTitle(lbl.title);onDismiss()}){Text("填入药名")}
                                    }
                                }
                            }
                        }else{
                            papersList.forEach{item->
                                val titleZh=translatedTitles[item.link]
                                CardArea{
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                        Pill(item.badge)
                                        if(item.canReadFullText) Pill("开放全文",Teal)
                                    }
                                    SelectionContainer{Label(item.title,15,Ink,true)}
                                    if(!titleZh.isNullOrBlank()) SelectionContainer{Label(titleZh,14,Ocean,true)}
                                    if(item.abstractText.isNotBlank()) Label(item.abstractText,13,Ink,lines=4)
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(2.dp)){
                                        if(item.canReadFullText) TextButton(onClick={
                                            if(job==null)job=scope.launch{
                                                try{
                                                    val doc=fetchFullText(item.pmcid)
                                                    activePaper=item;activeFullText=doc
                                                }catch(e:CancellationException){throw e}
                                                catch(e:Exception){status=explain(e)}
                                                finally{job=null}
                                            }
                                        },enabled=job==null,contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){Text("阅读原文")}
                                        TextButton(onClick={
                                            if(job==null)job=scope.launch{
                                                try{
                                                    val zh=translateText(item.title)
                                                    translatedTitles=translatedTitles+(item.link to zh)
                                                }catch(e:CancellationException){throw e}
                                                catch(e:Exception){status=explain(e)}
                                                finally{job=null}
                                            }
                                        },enabled=job==null,contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){Text(if(titleZh.isNullOrBlank())"翻译" else "重译")}
                                        if(item.pdfUrl.isNotBlank()) TextButton({openUrl(item.pdfUrl)},contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){Text("PDF")}
                                        TextButton({openUrl(item.link)},contentPadding=PaddingValues(horizontal=8.dp,vertical=2.dp)){Text("网页")}
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if(activePaper!=null && activeFullText!=null){
        PaperReaderDialog(
            paper=activePaper!!,
            doc=activeFullText!!,
            onDismiss={activePaper=null;activeFullText=null},
            onCollect=onCollect
        )
    }
}

@Composable
fun LabGuideDialog(
    initialQuery:String="",
    onDismiss:()->Unit
){
    var query by remember(initialQuery){mutableStateOf(initialQuery)}
    var category by remember{mutableStateOf("全部")}
    val cats=listOf("全部","血常规","电解质","钙磷代谢","营养炎症","铁代谢","充分性","肾功能","肝功能")
    val filtered=labReferenceList.filter{info->
        (category=="全部"||info.category==category)&&
        (query.isBlank()||listOf(info.name,info.category,info.normalRange,info.highCauses,info.lowCauses,info.management).plus(info.aliases).any{it.contains(query.trim(),true)})
    }
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize(),color=Paper){
            // Apply the dialog window's safe insets once, before measuring header, body and footer.
            Column(Modifier.fillMaxSize().safeDrawingPadding().clipToBounds()){
                Row(
                    Modifier.fillMaxWidth().background(White).padding(horizontal=8.dp,vertical=8.dp),
                    verticalAlignment=Alignment.CenterVertically
                ){
                    IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭",tint=Ink)}
                    Label("化验指标参考与异常解读",17,Ink,true,Modifier.weight(1f),lines=1)
                }
                HorizontalDivider(color=Edge)
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)
                ){
                    Field("搜索指标名（如 血小板 / 血钾 / Hb）",query){query=it}
                    Choices(cats,category){category=it}
                    if(filtered.isEmpty()) Empty("未找到匹配的指标说明。")
                    filtered.forEach{info->
                        CardArea{
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                                Pill(info.category,Ocean)
                                if(info.aliases.isNotEmpty()) Label(info.aliases.take(3).joinToString(" / "),12,Muted)
                            }
                            Label(info.name,16,Ink,true)
                            Label("参考值："+info.normalRange,13,Teal,true)
                            Label("偏高常见原因："+info.highCauses,13,Peach)
                            Label("偏低常见原因："+info.lowCauses,13,Ocean)
                            Label("排查与处理："+info.management,13,Ink)
                        }
                    }
                }
            }
        }
    }
}
