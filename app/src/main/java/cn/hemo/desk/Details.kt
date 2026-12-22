package cn.hemo.desk

import android.content.Context
import android.print.*
import android.text.TextUtils.htmlEncode
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable fun Details(p:Patient,all:List<Record>,add:(String)->Unit,open:(Record)->Unit){
    var tab by remember{mutableStateOf("化验")}
    val ctx=LocalContext.current
    val alerts=remember(all){evaluateMedicationSafety(all.filter{it.kind!="化验"||it.labMetadata.verified})}
    CardArea{
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Glyph(Icons.Outlined.Person,Teal,50)
            Column(Modifier.weight(1f)){
                Label(p.name,21,bold=true)
                Label(p.summary(),13,Muted)
            }
            IconButton({add("编辑档案")}){Icon(Icons.Outlined.Edit,"编辑档案",tint=Ocean)}
        }
        if(p.firstDate.isNotBlank())Label("首次透析  "+p.firstDate,13,Muted)
        if(p.history.isNotBlank())Label(p.history,13,Muted)
        val memory=p.clinical
        val memoryItems=listOf("主要疾病" to memory.primaryDisease,"合并症" to memory.comorbidities,"过敏史" to memory.allergies,"药物不耐受" to memory.intolerance,"既往治疗" to memory.priorTreatment,"住院史" to memory.hospitalHistory,"残余尿" to memory.residualUrine,"已确认备注" to memory.confirmedNotes).filter{it.second.isNotBlank()}
        if(memoryItems.isNotEmpty())CardArea{Label("长期临床记忆（人工确认）",16,Ink,true);memoryItems.forEach{(k,v)->Label(k+"： "+v,13,Muted)}}
        if(p.reviews.isNotEmpty()){
            var date by remember(p.reviews){mutableStateOf(p.reviews.first().date)}
            Choices(p.reviews.map{it.date},date){date=it}
            val r=p.reviews.first{it.date==date}
            fun show(v:String)=v.ifBlank{"—"}
            HorizontalDivider(color=Edge)
            Label("血管通路  "+show(r.access),14,Ink,true)
            if(r.signs.isNotBlank()) Label("临床表现/体征  "+r.signs,13,Ink)
            Label("透析频率  HD "+show(r.hd)+" · HDF "+show(r.hdf)+" · HP "+show(r.hp),13,Muted)
            Label("透析器  HD "+show(r.hdModel)+" · HDF "+show(r.hdfModel),13,Muted)
            Label("抗凝剂  "+show(r.anticoagulant)+"    干体重  "+show(r.dryKg)+" kg",13,Muted)
        }
    }
    if(alerts.isNotEmpty()){
        CardArea{
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Glyph(Icons.Outlined.HealthAndSafety,Peach,34)
                Label("用药安全审查（${alerts.size} 项需复核）",15,Peach,true)
            }
            alerts.forEach{alert->
                val c=if(alert.level==AlertLevel.CONTRA||alert.level==AlertLevel.HIGH)Peach else Ocean
                Column(Modifier.fillMaxWidth().background(c.copy(alpha=.07f),RoundedCornerShape(10.dp)).padding(10.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                        Pill(alert.level.label,c)
                        Label(alert.drug,13,Ink,true,lines=1)
                    }
                    Label(alert.title+" · "+alert.trigger,13,c)
                    Label(alert.advice,12,Muted)
                }
            }
        }
    }
    ButtonBar("患者循证工作台",Icons.Outlined.AutoAwesome){add("患者循证工作台")}
    ButtonBar("打印临床管理摘要",Icons.Outlined.Print){printClinicalSummary(ctx,p,all)}
    Choices(listOf("长期总结","通路管理","报告中心","时间轴",CASE_RECORD)+kinds,tab){tab=it}
    val list=all.filter{it.kind==tab||tab=="时间轴"}
    var visibleCount by remember(tab,p.id){mutableIntStateOf(40)}
    if(tab !in listOf("时间轴","长期总结","通路管理","报告中心",CASE_RECORD))ButtonBar(if(tab=="化验")"识别或录入化验单" else "新增"+tab,Icons.Outlined.Add){add(tab)}
    if(tab=="透析"){
        DialysisTrendCard(list)
        val sessions=list.filter{it.treatmentSession!=null}
        Label("结构化治疗记录 "+sessions.size+" 条；以下为最近10次",13,Muted)
        sessions.take(10).forEach{r->CardArea{Label(r.date,15,Ink,true);SessionMathView(r.treatmentSession!!);TextButton({open(r)}){Text("查看分时记录")}}}
    }
    if(tab=="长期总结")LongitudinalSummaryCard(p,all)
    if(tab=="通路管理")AccessManagementCard(all,open){add("通路")}
    if(tab=="报告中心")ClinicalReportCenter(p,all)
    if(tab=="通路")list.groupBy{it.accessEvent?.accessId?: "旧记录"}.forEach{(id,events)->Label("通路 "+id+" · "+events.size+" 次事件",13,Ocean)}
    if(tab=="化验")Comparison(list,open)
    if(tab=="用药"){
        ButtonBar("智能选药与联合用药审核",Icons.Outlined.Medication){add("智能用药审核")}
        if(list.isNotEmpty()){
            var large by remember{mutableStateOf(true)}
            var tpl by remember{mutableStateOf("分类版")}
            var show by remember{mutableStateOf(false)}
            OutlinedButton({show=true},shape=RoundedCornerShape(12.dp)){
                Icon(Icons.Outlined.Print,null,Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("打印用药清单 / PDF")
            }
            if(show)AlertDialog(onDismissRequest={show=false},title={Text("用药清单 · 打印预览")},text={
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Choices(listOf("分类版","时间版","含已停用"),tpl){tpl=it}
                    Row(verticalAlignment=Alignment.CenterVertically){Checkbox(large,{large=it});Text("大字版（长辈友好）")}
                    val shownRows=if(tpl=="含已停用") list else list.filterNot{it.done}
                    if(tpl=="时间版"){
                        val buckets=listOf("晨起/早餐","午餐/随餐","晚餐/睡前","透析期间","其他/未标明")
                        fun slot(r:Record)=when{
                            r.notes.contains("透析")->"透析期间"
                            r.notes.contains("早")||r.notes.contains("晨")->"晨起/早餐"
                            r.notes.contains("午")->"午餐/随餐"
                            r.notes.contains("晚")||r.notes.contains("睡")->"晚餐/睡前"
                            else->"其他/未标明"
                        }
                        buckets.forEach{b->
                            val rows=shownRows.filter{slot(it)==b}
                            if(rows.isNotEmpty()){
                                Label(b,15,Ocean,true)
                                rows.forEach{Label(it.title+"  "+medicationSummary(it),if(large)17 else 14)}
                            }
                        }
                    }else{
                        shownRows.groupBy{it.group}.forEach{(g,rs)->
                            Label(g,15,Ocean,true)
                            rs.forEach{Label((if(it.done)"[已停用] " else "")+it.title+"  "+medicationSummary(it),if(large)17 else 14)}
                        }
                    }
                }
            },confirmButton={
                val shownRows=if(tpl=="含已停用") list else list.filterNot{it.done}
                TextButton({show=false;printDemo(ctx,p,shownRows,large,tpl)}){Text("系统打印 / PDF")}
            },dismissButton={TextButton({show=false}){Text("取消")}})
        }
    }
    if(list.isNotEmpty()){
        Group("记录明细")
        list.take(visibleCount).forEach{r->CardArea{
            Item(r.title, listOf(r.date,r.kind,r.group,if(r.done)if(r.kind=="用药")"已停用" else "已完成" else "").filter{it.isNotBlank()}.joinToString(" · "),Icons.Outlined.Description){open(r)}
        }}
        if(list.size>visibleCount)OutlinedButton({visibleCount+=40}){Text("加载更多（已显示 "+visibleCount+" / "+list.size+"）")}
    }else if(tab !in listOf("化验","长期总结","通路管理","报告中心"))Empty("暂无记录")
}
fun printDemo(ctx:Context,p:Patient,rows:List<Record>,large:Boolean,template:String="分类版"){
    val html=buildString {
        append("<html><meta charset='utf-8'><style>body{font-family:sans-serif;font-size:${if(large)17 else 13}pt;color:#111}h2{margin-bottom:4px}.meta{color:#444;margin-bottom:12px}table{width:100%;border-collapse:collapse;table-layout:fixed}th,td{padding:9px;border:1px solid #666;word-break:break-word;white-space:pre-wrap;vertical-align:top}th{background:#f0f4f7;text-align:left}tr{break-inside:avoid}.sign{margin-top:18px;font-size:12pt;color:#444}</style>")
        append("<h2>患者用药清单（${htmlEncode(template)} · 仅供核对）</h2><p class='meta'>编号：${htmlEncode(p.code)}　姓名：${htmlEncode(p.name)}　班次：${htmlEncode(p.schedule.ifBlank{"—"})}　日期：${today()}</p><table><thead><tr><th style='width:34%'>分类 / 药品</th><th>用法、频次、时间与备注</th></tr></thead>")
        rows.sortedBy{it.group}.forEach{
            val status=if(it.done)" [已停用]" else ""
            append("<tr><td><b>${htmlEncode(it.group)}</b><br>${htmlEncode(it.title+status)}</td><td>${htmlEncode(medicationSummary(it))}</td></tr>")
        }
        append("</table><p class='sign'>请以医生当面确认的正式处方为准。　医生签字：____________　下次复查：____________</p></html>")
    }
    val printer=ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
    val web=WebView(ctx)
    web.webViewClient=object:WebViewClient(){
        override fun onPageFinished(view:WebView,url:String){
            printer.print("用药清单-$template",view.createPrintDocumentAdapter("用药清单"),PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
        }
    }
    web.loadDataWithBaseURL(null,html,"text/html","utf-8",null)
}
@Composable fun RecordDetail(vm:DeskModel,r:Record,edit:()->Unit,save:(Record)->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val savedPdf=remember(r.pdfFile){resolvePdfFile(ctx,r.pdfFile)}
    var viewMode by remember(r.id,savedPdf?.name){
        mutableStateOf(when{
            savedPdf!=null->"PDF"
            r.richHtml.isNotBlank()->"原排版"
            else->"纯文本"
        })
    }
    var fullRich by remember(r.id){mutableStateOf(false)}
    var fullPdf by remember(r.id){mutableStateOf(false)}
    var converting by remember(r.id){mutableStateOf(false)}
    var convertErr by remember(r.id){mutableStateOf("")}
    CardArea{
        Pill(r.group.ifBlank{r.kind})
        Label(r.title,21,bold=true)
        Label(r.date,14,Muted)
        if(r.tags.isNotEmpty())Label(r.tags,14,Teal)
        if(r.kind=="化验"){
            val meta=r.labMetadata
            Label("来源："+listOf(meta.institution,meta.specimen,meta.method,meta.sampleDate,meta.sampleTime).filter{it.isNotBlank()}.joinToString(" · ").ifBlank{"未记录"},13,Muted)
        }
        specialtySummary(r).forEach{(label,value)->Label(label+"："+value,14,Ink)}
        CareRecordSummary(r,vm.data?.forPerson(r.owner).orEmpty())
        r.rows.forEach{v->
            Row{Label(v.key,15,modifier=Modifier.weight(1f));Label(v.value+" "+v.unit+" "+v.flag,15,Ocean,true)}
            if(v.reference.isNotBlank())Label("原报告参考范围："+v.reference+" · "+referenceStatus(v),12,Muted)
        }
        if(r.kind=="用药"){
            Label(medicationSummary(r),16)
            MedicationHistoryView(r)
        }else if(savedPdf!=null){
            if(r.notes.isNotBlank()){
                Choices(listOf("PDF","文本摘录"),viewMode){viewMode=it}
            }
            if(viewMode=="PDF"){
                PdfViewer(
                    file=savedPdf,
                    title=r.title,
                    modifier=Modifier.fillMaxWidth().height(540.dp),
                    onFullScreen={fullPdf=true}
                )
            }else if(r.notes.isNotBlank()){
                androidx.compose.foundation.text.selection.SelectionContainer{Label(r.notes,16)}
            }
        }else if(r.richHtml.isNotBlank()){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                Choices(listOf("原排版","纯文本"),viewMode){viewMode=it}
                Row{
                    TextButton(
                        enabled=!converting,
                        onClick={
                            converting=true;convertErr=""
                            scope.launch{
                                try{
                                    val (name,count)=renderHtmlToPdf(ctx,r.richHtml,"https://mp.weixin.qq.com/","wx")
                                    save(r.copy(
                                        pdfFile=name,
                                        tags=listOf(r.tags,"PDF").filter{it.isNotBlank()}.distinct().joinToString(" · "),
                                        documentInfo=r.documentInfo.copy(format="公众号 PDF",completeness="共 $count 页 · 含原排版与图片")
                                    ))
                                }catch(e:CancellationException){throw e}
                                catch(e:Exception){convertErr=e.message?:"转换失败"}
                                finally{converting=false}
                            }
                        }
                    ){Text(if(converting)"转换中…" else "转为 PDF")}
                    TextButton({fullRich=true}){Text("全屏")}
                }
            }
            if(convertErr.isNotBlank())Label(convertErr,13,Peach)
            if(viewMode=="原排版"){
                AndroidView(
                    factory={c->
                        WebView(c).apply{
                            settings.javaScriptEnabled=false
                            settings.domStorageEnabled=false
                            settings.loadsImagesAutomatically=true
                            settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            settings.useWideViewPort=true
                            settings.loadWithOverviewMode=true
                            tag=r.id
                            loadDataWithBaseURL("https://mp.weixin.qq.com/",r.richHtml,"text/html","UTF-8",null)
                        }
                    },
                    update={wv->
                        if(wv.tag!=r.id){
                            wv.tag=r.id
                            wv.loadDataWithBaseURL("https://mp.weixin.qq.com/",r.richHtml,"text/html","UTF-8",null)
                        }
                    },
                    modifier=Modifier.fillMaxWidth().height(540.dp)
                )
            }else if(r.notes.isNotBlank()){
                androidx.compose.foundation.text.selection.SelectionContainer{Label(r.notes,16)}
            }
        }else if(r.notes.isNotBlank()){
            androidx.compose.foundation.text.selection.SelectionContainer{Label(r.notes,16)}
        }
        if(r.kind=="资料"){
            Label(r.source,13,Muted)
            val info=r.documentInfo
            Label(listOf(info.format,info.completeness,info.version,info.product,info.manufacturer,info.approvalNumber).filter{it.isNotBlank()}.joinToString(" · "),13,Muted)
            val cards=remember(r){extractCards(r)}
            if(cards.isNotEmpty()){
                var expanded by remember(r.id){mutableStateOf(false)}
                TextButton({expanded=!expanded}){Text(if(expanded)"收起原文知识卡" else "展开原文知识卡（"+cards.size+"）")}
                if(expanded)cards.forEach{card->
                    HorizontalDivider()
                    Label(card.title,16,Ocean,true)
                    Label("原文字符 "+(card.start+1)+"–"+card.end+" · 未审核",12,Muted)
                    androidx.compose.foundation.text.selection.SelectionContainer{Label(card.excerpt,14)}
                }
            }
        } else Selection(r.source)
    }
    if(fullPdf && savedPdf!=null){
        PdfReaderOverlay(savedPdf,r.title){fullPdf=false}
    }
    if(fullRich && r.richHtml.isNotBlank()){
        FullScreenReaderHost(onDismiss={fullRich=false},color=White){
            Column(Modifier.fillMaxSize()){
                Row(Modifier.fillMaxWidth().background(White).padding(horizontal=6.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
                    IconButton({fullRich=false}){Icon(Icons.Outlined.Close,"关闭",tint=Ink)}
                    Label(r.title,15,Ink,true,Modifier.weight(1f),lines=1)
                }
                HorizontalDivider(color=Edge)
                AndroidView(
                    factory={ctx->
                        WebView(ctx).apply{
                            settings.javaScriptEnabled=false
                            settings.domStorageEnabled=false
                            settings.loadsImagesAutomatically=true
                            settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            settings.useWideViewPort=true
                            settings.loadWithOverviewMode=true
                            loadDataWithBaseURL("https://mp.weixin.qq.com/",r.richHtml,"text/html","UTF-8",null)
                        }
                    },
                    modifier=Modifier.weight(1f).fillMaxWidth()
                )
            }
        }
    }
    if(r.photo.isNotBlank() && savedPdf==null && (r.richHtml.isBlank() || viewMode=="纯文本")) r.photo.split(",").forEach{id->
        val bytes by produceState<ByteArray?>(null,id){value=runCatching{vm.image(id)}.getOrNull()}
        bytes?.let{Picture(it)}
    }
    if(r.kind==CASE_RECORD&&r.group==CASE_PENDING)CaseReviewControls(r,r.owner,save)
    if(r.kind=="复查"||r.kind=="用药")ButtonBar(if(r.kind=="用药")if(r.done)"恢复记录" else "标为停用" else if(r.done)"重新打开复查" else "标为已完成",Icons.Outlined.CheckCircle){save(r.copy(done=!r.done))}
    OutlinedButton(edit,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp)){Text("编辑记录")}
}
