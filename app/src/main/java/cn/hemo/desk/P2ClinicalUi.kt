package cn.hemo.desk

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebSettings
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.util.Locale

@Composable fun LongitudinalSummaryCard(patient:Patient,records:List<Record>){
    val summary=remember(patient,records){longitudinalSummary(patient,records)}
    CardArea{
        Label("长期病情概览 · 基于已录入记录",17,Ink,true)
        Label("记录覆盖："+summary.firstRecordDate.ifBlank{"—"}+" 至 "+summary.lastRecordDate.ifBlank{"—"}+" · 共 "+summary.recordCount+" 条",13,Muted)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            SummaryMetric("有效用药",summary.activeMedicationCount.toString(),Modifier.weight(1f))
            SummaryMetric("已核验化验",summary.verifiedLabCount.toString(),Modifier.weight(1f))
            SummaryMetric("透析治疗",summary.dialysisSessionCount.toString(),Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            SummaryMetric("待复查",summary.pendingFollowups.toString(),Modifier.weight(1f))
            SummaryMetric("逾期复查",summary.overdueFollowups.toString(),Modifier.weight(1f))
            SummaryMetric("使用中通路",summary.accessCount.toString(),Modifier.weight(1f))
        }
        Label("最近一次透析："+summary.lastDialysisDate.ifBlank{"未记录"},14,Ink,true)
        Label("已录入治疗的 URR 均值："+(summary.meanUrr?.let{String.format(Locale.US,"%.1f%%",it)}?:"资料不足")+"；单室 Kt/V 均值："+(summary.meanKtV?.let{String.format(Locale.US,"%.2f",it)}?:"资料不足"),13,Muted)
        Label("通路逾期复查："+summary.accessReviewOverdue+" 项 · 症状记录："+summary.symptomCount+" 条 · 宣教记录："+summary.educationCount+" 条",13,Muted)
        if(summary.latestLabs.isNotEmpty()){
            HorizontalDivider();Label("最近已核验化验结果（同项目、同单位分别展示）",15,Ink,true)
            summary.latestLabs.forEach{v->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Column(Modifier.weight(1f)){Label(v.name,14,Ink,true);Label(v.date+" · "+v.group,11,Muted)}
                    Label(v.value+" "+v.unit+" "+v.flag,14,Ocean,true)
                }
                if(v.reference.isNotBlank())Label("原报告参考范围："+v.reference,11,Muted)
            }
        }else Label("暂无已人工核验的化验记录。",13,Muted)
        Label("这是数据汇总，不推断诊断、病情稳定性或治疗达标情况；缺失资料不会补猜。",12,Muted)
    }
}
@Composable private fun SummaryMetric(title:String,value:String,modifier:Modifier=Modifier){
    Column(modifier.background(Paper,androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(9.dp)){
        Label(value,20,Ocean,true);Label(title,11,Muted)
    }
}
@Composable fun AccessManagementCard(records:List<Record>,open:(Record)->Unit,add:()->Unit){
    val overviews=remember(records){accessOverviews(records)};val today=LocalDate.now()
    val reviewable=listOf("使用中","成熟待评估","暂未使用","功能异常待评估")
    val overdue=overviews.count{it.status in reviewable&&it.reviewState(today)=="已逾期"}
    CardArea{
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Column(Modifier.weight(1f)){Label("血管通路专病管理",17,Ink,true);Label("共 "+overviews.size+" 条独立通路 · "+overviews.sumOf{it.eventCount}+" 次事件",12,Muted)}
            OutlinedButton(onClick=add){Icon(Icons.Outlined.Add,null);Text("新增事件")}
        }
        if(overviews.isEmpty())Label("尚无结构化通路事件。",13,Muted)
        if(overdue>0)Pill("有 "+overdue+" 项通路复查逾期",Peach)
        overviews.forEach{item->
            HorizontalDivider()
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    Column(Modifier.weight(1f)){Label(item.accessId,15,Ink,true);Label(item.type+" · "+item.side+" · "+item.site,12,Muted)}
                    Pill(item.status,if(item.status=="功能异常待评估"||item.status=="已失功")Peach else Teal)
                }
                val a=item.latest.accessEvent!!
                Label("建立："+item.establishedDate.ifBlank{"未记录"}+" · 最近事件："+item.lastEventDate+" · "+a.event,12,Muted)
                Label("最近穿刺："+a.lastCannulationDate.ifBlank{"未记录"}+" · 检查日期："+a.reviewedAt.ifBlank{"未记录"},12,Muted)
                Label("震颤 "+a.thrill.ifBlank{"未记录"}+" · 杂音 "+a.bruit.ifBlank{"未记录"}+" · 血流 "+a.flowMlMin.ifBlank{"未记录"}+" mL/min",13)
                Label("狭窄 "+a.stenosisPercent.ifBlank{"未记录"}+"% · 再循环 "+a.recirculationPercent.ifBlank{"未记录"}+"% · 感染评估 "+a.infectionAssessment.ifBlank{"未记录"},12,Muted)
                val state=item.reviewState(today)
                Label("下次复查："+item.nextReview.ifBlank{"未安排"}+" · "+state,13,if(state=="已逾期")Peach else Muted)
                TextButton(onClick={open(item.latest)}){Text("查看最近事件")}
                val history=item.events.drop(1)
                var showAll by remember(item.accessId,item.events.size){mutableStateOf(false)}
                history.take(if(showAll)history.size else 4).forEach{event->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Label("· "+event.date+"  "+event.accessEvent?.event.orEmpty()+" · "+event.title,12,Muted)
                            if(event.accessEvent?.outcome.orEmpty().isNotBlank())Label(event.accessEvent?.outcome.orEmpty(),11,Muted)
                        }
                        TextButton(onClick={open(event)}){Text("查看")}
                    }
                }
                if(history.size>4)TextButton(onClick={showAll=!showAll}){Text(if(showAll)"收起历史" else "展开全部事件（"+(history.size-4)+"）")}
            }
        }
        Label("血流量、狭窄率和再循环率仅展示原始录入/报告数值；不自动套用阈值或诊断狭窄、血栓及感染。",12,Muted)
    }
}
@Composable fun ClinicalReportCenter(patient:Patient,records:List<Record>){
    val ctx=LocalContext.current
    var start by remember(patient.id){mutableStateOf(patient.firstDate.ifBlank{LocalDate.now().minusYears(1).toString()})}
    var end by remember(patient.id){mutableStateOf(today())}
    var profile by remember{mutableStateOf(true)}
    var medication by remember{mutableStateOf(true)}
    var labs by remember{mutableStateOf(true)}
    var dialysis by remember{mutableStateOf(true)}
    var followups by remember{mutableStateOf(true)}
    var access by remember{mutableStateOf(true)}
    var symptoms by remember{mutableStateOf(true)}
    var education by remember{mutableStateOf(true)}
    val options=ClinicalReportOptions(start,end,profile,medication,labs,dialysis,followups,access,symptoms,education)
    val filtered=runCatching{reportRecords(records,options)}
    CardArea{
        Label("医学工作报告与打印中心",17,Ink,true)
        Label("本机生成，可通过 Android 系统打印服务保存为 PDF。报告不会上传。",13,Muted)
        DateField("报告开始日期",start){start=it}
        DateField("报告结束日期",end){end=it}
        filtered.onSuccess{Label("当前范围包含 "+it.size+" 条记录",13,Ocean,true)}.onFailure{Label(it.message?: "日期范围无效",13,Peach)}
        Label("报告内容",15,Ink,true)
        listOf(
            "患者资料与长期临床记忆" to (profile to {v:Boolean->profile=v}),
            "用药记录与版本" to (medication to {v:Boolean->medication=v}),
            "化验及原始参考范围" to (labs to {v:Boolean->labs=v}),
            "透析处方与治疗" to (dialysis to {v:Boolean->dialysis=v}),
            "复查计划与结论" to (followups to {v:Boolean->followups=v}),
            "血管通路全事件" to (access to {v:Boolean->access=v}),
            "症状及并发事件" to (symptoms to {v:Boolean->symptoms=v}),
            "患者宣教与共同计划" to (education to {v:Boolean->education=v})
        ).forEach{(label,pair)->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(checked=pair.first,onCheckedChange=pair.second);Label(label,13)}}
        ButtonBar("生成报告 / 打印 PDF",Icons.Outlined.Print){
            runCatching{buildClinicalReportHtml(patient,records,options);printClinicalSummary(ctx,patient,records,options)}
                .onFailure{android.widget.Toast.makeText(ctx,it.message?:"报告生成失败",android.widget.Toast.LENGTH_LONG).show()}
        }
    }
}
fun printClinicalHtml(ctx:Context,code:String,html:String){
    val printer=ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
    val web=WebView(ctx)
    web.settings.apply{
        javaScriptEnabled=false
        domStorageEnabled=false
        loadsImagesAutomatically=true
        defaultTextEncodingName="UTF-8"
        mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
        useWideViewPort=true
        loadWithOverviewMode=true
    }
    web.setBackgroundColor(android.graphics.Color.WHITE)
    web.webViewClient=object:WebViewClient(){
        override fun onPageFinished(view:WebView,url:String){
            view.post{
                printer.print("临床报告-"+code,view.createPrintDocumentAdapter("患者临床工作报告"),PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
            }
        }
    }
    web.loadDataWithBaseURL(null,html,"text/html","utf-8",null)
}
