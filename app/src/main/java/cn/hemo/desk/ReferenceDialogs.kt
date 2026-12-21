package cn.hemo.desk

import android.content.Intent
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

@Composable
fun VascularAccessGuideDialog(
    onDismiss:()->Unit,
    onSelect:(String)->Unit,
    onSearchLit:(String)->Unit
){
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize().padding(top=16.dp),color=Paper){
            Column(Modifier.fillMaxSize()){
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
    onDismiss:()->Unit
){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var query by remember(initialQuery){mutableStateOf(initialQuery)}
    var oaOnly by remember{mutableStateOf(true)}
    var results by remember{mutableStateOf(emptyList<PaperEntry>())}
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
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize().padding(top=16.dp),color=Paper){
            Column(Modifier.fillMaxSize()){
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
                        FilterChip(
                            selected=oaOnly,
                            onClick={if(job==null)oaOnly=!oaOnly},
                            label={Text(if(oaOnly)"仅看免费全文（OA）" else "全部文献")},
                            shape=RoundedCornerShape(14.dp),
                            colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Teal,selectedLabelColor=White)
                        )
                        if(job==null) ButtonBar("检索 Europe PMC",Icons.Outlined.Search){runSearch()}
                        else{
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            TextButton({job?.cancel()}){Text("取消请求")}
                        }
                        if(status.isNotBlank()) Label(status,13,Ocean)
                    }
                    results.forEach{item->
                        CardArea{
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Pill(item.badge)
                                if(item.canReadFullText) Pill("开放全文",Teal)
                            }
                            SelectionContainer{Label(item.title,15,Ink,true)}
                            val meta=listOf(item.authors,item.journal,item.date).filter{it.isNotBlank()}.joinToString(" · ")
                            if(meta.isNotBlank()) Label(meta,12,Muted,lines=2)
                            if(item.abstractText.isNotBlank()) Label(item.abstractText,13,Ink,lines=4)
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                if(item.canReadFullText) TextButton(onClick={
                                    if(job==null)job=scope.launch{
                                        try{
                                            val doc=fetchFullText(item.pmcid)
                                            activePaper=item;activeFullText=doc
                                        }catch(e:CancellationException){throw e}
                                        catch(e:Exception){status=explain(e)}
                                        finally{job=null}
                                    }
                                },enabled=job==null){Text("阅读原文")}
                                if(item.pdfUrl.isNotBlank()) TextButton({openUrl(item.pdfUrl)}){Text("PDF")}
                                TextButton({openUrl(item.link)}){Text("网页")}
                            }
                        }
                    }
                }
            }
        }
    }
    if(activePaper!=null && activeFullText!=null){
        val paper=activePaper!!
        val doc=activeFullText!!
        Dialog(onDismissRequest={activePaper=null;activeFullText=null},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize().padding(top=16.dp),color=Paper){
                Column(Modifier.fillMaxSize()){
                    Row(
                        Modifier.fillMaxWidth().background(White).padding(horizontal=8.dp,vertical=8.dp),
                        verticalAlignment=Alignment.CenterVertically
                    ){
                        IconButton({activePaper=null;activeFullText=null}){Icon(Icons.Outlined.Close,"关闭",tint=Ink)}
                        Label(paper.badge+" · 全文",16,Ink,true,Modifier.weight(1f),lines=1)
                        if(paper.pdfUrl.isNotBlank()) TextButton({openUrl(paper.pdfUrl)}){Text("PDF")}
                        TextButton({openUrl(paper.link)}){Text("网页")}
                    }
                    HorizontalDivider(color=Edge)
                    SelectionContainer(Modifier.weight(1f).fillMaxWidth()){
                        Column(
                            Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                            verticalArrangement=Arrangement.spacedBy(12.dp)
                        ){
                            Label(doc.title.ifBlank{paper.title},19,Ink,true)
                            doc.sections.forEach{sec->
                                if(sec.heading.isNotBlank()){Spacer(Modifier.height(4.dp));Label(sec.heading,16,Ocean,true)}
                                sec.paragraphs.forEach{para->Label(para,15,Ink)}
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DrugReferenceDialog(
    initialTab:String="内置说明书",
    initialGroup:String="全部",
    initialQuery:String="",
    onDismiss:()->Unit,
    onApply:(DrugInfo)->Unit,
    onApplyTitle:(String)->Unit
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

    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize().padding(top=16.dp),color=Paper){
            Column(Modifier.fillMaxSize()){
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
                                CardArea{
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                        Pill(item.badge)
                                        if(item.canReadFullText) Pill("开放全文",Teal)
                                    }
                                    SelectionContainer{Label(item.title,15,Ink,true)}
                                    if(item.abstractText.isNotBlank()) Label(item.abstractText,13,Ink,lines=4)
                                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                        if(item.canReadFullText) TextButton(onClick={
                                            if(job==null)job=scope.launch{
                                                try{
                                                    val doc=fetchFullText(item.pmcid)
                                                    activePaper=item;activeFullText=doc
                                                }catch(e:CancellationException){throw e}
                                                catch(e:Exception){status=explain(e)}
                                                finally{job=null}
                                            }
                                        },enabled=job==null){Text("阅读原文")}
                                        if(item.pdfUrl.isNotBlank()) TextButton({openUrl(item.pdfUrl)}){Text("PDF")}
                                        TextButton({openUrl(item.link)}){Text("网页")}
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
        val paper=activePaper!!
        val doc=activeFullText!!
        Dialog(onDismissRequest={activePaper=null;activeFullText=null},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize().padding(top=16.dp),color=Paper){
                Column(Modifier.fillMaxSize()){
                    Row(
                        Modifier.fillMaxWidth().background(White).padding(horizontal=8.dp,vertical=8.dp),
                        verticalAlignment=Alignment.CenterVertically
                    ){
                        IconButton({activePaper=null;activeFullText=null}){Icon(Icons.Outlined.Close,"关闭",tint=Ink)}
                        Label(paper.badge+" · 全文",16,Ink,true,Modifier.weight(1f),lines=1)
                        if(paper.pdfUrl.isNotBlank()) TextButton({openUrl(paper.pdfUrl)}){Text("PDF")}
                        TextButton({openUrl(paper.link)}){Text("网页")}
                    }
                    HorizontalDivider(color=Edge)
                    SelectionContainer(Modifier.weight(1f).fillMaxWidth()){
                        Column(
                            Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
                            verticalArrangement=Arrangement.spacedBy(12.dp)
                        ){
                            Label(doc.title.ifBlank{paper.title},19,Ink,true)
                            doc.sections.forEach{sec->
                                if(sec.heading.isNotBlank()){Spacer(Modifier.height(4.dp));Label(sec.heading,16,Ocean,true)}
                                sec.paragraphs.forEach{para->Label(para,15,Ink)}
                            }
                        }
                    }
                }
            }
        }
    }
}
