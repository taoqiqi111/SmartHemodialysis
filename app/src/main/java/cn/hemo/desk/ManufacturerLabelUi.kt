package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable fun LabelReader(r:PublicDrugLabel,onDismiss:()->Unit,collect:(Record)->Unit){
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    var section by remember(r.id){mutableStateOf(0)}
    var openEnhanced by remember(r.id){mutableStateOf(false)}
    var mode by remember(r.id){mutableStateOf("原文")}
    var translations by remember(r.id){mutableStateOf(emptyMap<Int,String>())}
    var wifi by remember{mutableStateOf(true)}
    var status by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    val current=r.sections.getOrNull(section)
    LaunchedEffect(r.id,section){
        val selected=section
        current?.let{ReaderTranslationCache.read(ctx,listOf(it.second))?.singleOrNull()?.let{zh->if(section==selected)translations=translations+(selected to zh)}}
    }
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize(),color=Paper){
            Column(Modifier.fillMaxSize().safeDrawingPadding()){
                Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                    IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭")}
                    Label("厂家说明书阅读",17,Ink,true,Modifier.weight(1f))
                }
                HorizontalDivider()
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Label(r.title,18,Ink,true)
                    Label(r.manufacturer.ifBlank{"厂家未提供"}+" · 版本 "+r.version+" · "+r.effective,13,Muted)
                    Banner("美国企业提交标签的 API 返回章节；可能缺少表格、图片或其他段落。机器译文仅供阅读，剂量、单位、禁忌和数字必须核对英文。不是国内批准说明书。")
                    PublicSourceLink("openFDA 原记录",r.source)
                    if(r.setId.matches(Regex("[0-9a-fA-F-]{36}"))){
                        PublicSourceLink("DailyMed 原始说明书（当前版本）","https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid="+r.setId)
                        PublicSourceLink("DailyMed PDF（当前版本）","https://dailymed.nlm.nih.gov/dailymed/downloadpdffile.cfm?setId="+r.setId)
                    }
                    if(current==null)Label("该标签没有返回可阅读章节，请打开原始说明书。",14,Peach)
                    else{
                        Choices(r.sections.map{it.first},current.first){name->if(job==null){section=r.sections.indexOfFirst{it.first==name}.coerceAtLeast(0);mode="原文";status=""}}
                        Row{Checkbox(wifi,{if(job==null)wifi=it});Label("仅在 Wi-Fi 下载首次所需语言模型",13)}
                        OutlinedButton(onClick={
                            val index=section;val body=current.second
                            job=scope.launch{
                                try{
                                    val zh=cachedLabelTranslation(ctx,body,wifi){status=it}
                                    translations=translations+(index to zh);mode="双语对照";status="当前章节翻译完成"
                                }catch(e:CancellationException){status="已取消";throw e}
                                catch(e:Exception){status="翻译失败："+explain(e)}
                                finally{job=null}
                            }
                        },enabled=job==null){Text(if(translations.containsKey(section))"读取已缓存译文" else "Google 翻译本章节")}
                        if(job!=null){LinearProgressIndicator(Modifier.fillMaxWidth());TextButton({job?.cancel()}){Text("取消")}}
                        if(status.isNotBlank())Label(status,13,Muted)
                        if(translations.containsKey(section))Choices(listOf("原文","双语对照","中文"),mode){mode=it}
                        OutlinedButton({openEnhanced=true}){Text("自适应阅读 / PDF导出")}
                        Label(current.first,16,Ink,true)
                        if(mode!="中文"||translations[section]==null)SelectionContainer{Label(current.second,14)}
                        if(mode!="原文"&&translations[section]!=null){
                            HorizontalDivider()
                            Label("Translated by Google · 机器译文（未审核）",13,Ocean,true)
                            SelectionContainer{Label(translations.getValue(section),14)}
                        }
                    }
                }
                HorizontalDivider()
                Button(onClick={collect(r.toRecord())},modifier=Modifier.fillMaxWidth().padding(12.dp)){Text("收藏英文原始章节（待审核）")}
            }
        }
    }
    if(openEnhanced&&current!=null){
        val body=buildString{
            append("美国企业提交标签 · 版本 "+r.version+" · "+r.manufacturer+"\n\n")
            if(mode!="中文"||translations[section]==null)append(current.second)
            if(mode!="原文"&&translations[section]!=null)append("\n\nTranslated by Google · 未审核译文\n\n"+translations.getValue(section))
        }
        UnifiedReaderDialog(current.first,plainReaderFragment(r.title,body),"label:"+r.id+":"+section+":"+mode,{openEnhanced=false})
    }
}
@Composable fun DailyManufacturerScreen(collect:(Record)->Unit){
    val scope=rememberCoroutineScope()
    var drug by remember{mutableStateOf("")}
    var manufacturer by remember{mutableStateOf("")}
    var approval by remember{mutableStateOf("")}
    var page by remember{mutableStateOf<DailyLabelPage?>(null)}
    var active by remember{mutableStateOf<PublicDrugLabel?>(null)}
    var status by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    val busy=job!=null
    fun run(task:suspend ()->Unit){
        if(job!=null)return
        job=scope.launch{
            try{task()}catch(e:CancellationException){status="已取消";throw e}
            catch(e:Exception){status=explain(e)}
            finally{job=null}
        }
    }
    fun search(n:Int){run{
        status="检索 DailyMed 公开标签"
        val found=searchDailyLabels(drug,manufacturer,n);page=found
        status="第 "+found.page+" / "+found.totalPages+" 页 · "+found.hits.size+" 条"
    }}
    Banner("按公开药品名称及厂家检索，不输入患者资料。DailyMed 标题可能列出标签提交方而非实际生产厂家；需以具体产品标签核实。")
    Field("药品通用名 / 商品名（已知中文别名或英文）",drug){if(!busy){drug=it;page=null}}
    Field("英文厂家（可选）",manufacturer){if(!busy){manufacturer=it;page=null}}
    Button(onClick={search(1)},enabled=!busy&&drug.isNotBlank()){Text("免费查询 DailyMed")}
    page?.let{p->
        p.hits.forEach{h->CardArea{
            Label(h.title,15,Ink,true)
            Label("SPL "+h.version+" · "+h.published,13,Muted)
            Label("SETID "+h.setId,12,Muted)
            PublicSourceLink("原网页",h.webpage)
            PublicSourceLink("原PDF",h.pdf)
            OutlinedButton(onClick={run{status="核对同一 SETID 及版本";active=readSameDailyLabel(h);status="已读取同版本 API 章节"}},enabled=!busy){Text("App内阅读 / 中文翻译")}
        }}
        Row{
            OutlinedButton(onClick={search(p.page-1)},enabled=!busy&&p.page>1){Text("上一页")}
            OutlinedButton(onClick={search(p.page+1)},enabled=!busy&&p.page<p.totalPages&&p.page<1000){Text("下一页")}
        }
    }
    if(busy){LinearProgressIndicator(Modifier.fillMaxWidth());TextButton({job?.cancel()}){Text("取消")}}
    if(status.isNotBlank())Label(status,13,Ocean)
    CardArea{
        Label("国内厂家说明书检索",16,Ink,true)
        Label("可填写中文药名、厂家及国药准字，打开公开网页搜索后人工选择官方来源。不会自动抓取受限网页或把第三方转载当作厂家原文。",13,Muted)
        Field("批准文号（可选）",approval){approval=it}
        PublicSourceLink("国家药监局核验","https://datasearch.nmpa.gov.cn/")
        if(drug.isNotBlank())runCatching{publicManufacturerSearchUrl(drug,manufacturer,approval)}.getOrNull()?.let{url->PublicSourceLink("搜索厂家官网及说明书PDF",url)}
    }
    active?.let{r->LabelReader(r,{active=null},collect)}
}
