package cn.hemo.desk

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable fun LabelReader(r:PublicDrugLabel,onDismiss:()->Unit,collect:(Record)->Unit){
    val scope=rememberCoroutineScope()
    var section by remember(r.id){mutableStateOf(0)}
    var mode by remember(r.id){mutableStateOf("原文")}
    var translations by remember(r.id){mutableStateOf(emptyMap<Int,String>())}
    var wifi by remember{mutableStateOf(true)}
    var status by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    val current=r.sections.getOrNull(section)
    FullScreenReaderHost(onDismiss=onDismiss,color=Paper){
        Column(Modifier.fillMaxSize()){
            Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭")}
                Label("厂家说明书阅读",17,Ink,true,Modifier.weight(1f))
            }
            HorizontalDivider()
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Label(r.title,18,Ink,true)
                Label(r.manufacturer.ifBlank{"厂家未提供"}+" · 版本 "+r.version+" · "+r.effective,13,Muted)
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
                                    val zh=googleLabelTranslation(body,wifi){status=it}
                                    translations=translations+(index to zh);mode="双语对照";status="当前章节翻译完成"
                                }catch(e:CancellationException){status="已取消";throw e}
                                catch(e:Exception){status="翻译失败："+explain(e)}
                                finally{job=null}
                            }
                        },enabled=job==null){Text(if(translations.containsKey(section))"重新翻译本章节" else "Google 翻译本章节")}
                        if(job!=null){LinearProgressIndicator(Modifier.fillMaxWidth());TextButton({job?.cancel()}){Text("取消")}}
                        if(status.isNotBlank())Label(status,13,Muted)
                        if(translations.containsKey(section))Choices(listOf("原文","双语对照","中文"),mode){mode=it}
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
@Composable fun DailyManufacturerScreen(collect:(Record)->Unit){
    val scope=rememberCoroutineScope()
    val ctx=LocalContext.current
    var drug by remember{mutableStateOf("")}
    var manufacturer by remember{mutableStateOf("")}
    var approval by remember{mutableStateOf("")}
    var barcode by remember{mutableStateOf("")}
    var barcodeFormat by remember{mutableStateOf("")}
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
    val barcodePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)run{
            val found=scanBarcodeImage(ctx,uri)
            val match=found.firstOrNull()
            if(match==null)status="未识别到有效商品条码，请换清晰的包装照片或手动核对"
            else{barcode=match.value;barcodeFormat=match.format;status="识别到 "+match.format+"："+match.value+"；请再核对包装和药品批准文号"}
        }
    }
    fun search(n:Int){run{
        status="检索 DailyMed 公开标签"
        val found=searchDailyLabels(drug,manufacturer,n);page=found
        status="第 "+found.page+" / "+found.totalPages+" 页 · "+found.hits.size+" 条"
    }}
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
        Field("包装商品条码（GTIN）",barcode){barcode=it;barcodeFormat="手动录入"}
        OutlinedButton({barcodePicker.launch(arrayOf("image/*"))},enabled=!busy){Text("从包装照片识别条码")}
        if(barcodeFormat.isNotBlank())Label("条码来源："+barcodeFormat,12,Muted)
        PublicSourceLink("国家药监局核验","https://datasearch.nmpa.gov.cn/")
        if(drug.isNotBlank())runCatching{publicManufacturerSearchUrl(drug,manufacturer,approval)}.getOrNull()?.let{url->PublicSourceLink("搜索厂家官网及说明书PDF",url)}
    }
    active?.let{r->LabelReader(r,{active=null}){record->collect(record.copy(documentInfo=record.documentInfo.copy(approvalNumber=approval.trim(),barcode=barcode,barcodeFormat=barcodeFormat)))}}
}
