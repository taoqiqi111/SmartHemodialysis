package cn.hemo.desk

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.text.TextUtils.htmlEncode

fun printClinicalSummary(ctx:Context,p:Patient,records:List<Record>){
    fun esc(v:String)=htmlEncode(v.ifBlank{"—"})
    val rows=records.sortedBy{it.date}
    val html=buildString{
        append("<html><meta charset='utf-8'><style>body{font-family:sans-serif;color:#18222b;font-size:11pt;margin:24px}h1{font-size:20pt}h2{font-size:15pt;margin-top:22px;border-bottom:1px solid #aaa;padding-bottom:4px}table{width:100%;border-collapse:collapse;table-layout:fixed}td,th{border:1px solid #bbb;padding:6px;vertical-align:top;word-break:break-word}th{background:#edf3f6;text-align:left}.warning{margin-top:24px;border-top:1px solid #aaa;padding-top:10px}</style>")
        append("<h1>SmartHemodialysis 患者临床管理摘要</h1><p>生成日期："+esc(today())+" · 患者："+esc(p.name)+" · 档案编号："+esc(p.code)+"</p>")
        append("<h2>患者长期临床记忆（人工确认）</h2><table>")
        val m=p.clinical
        listOf("性别/年龄" to listOf(p.sex,p.age).filter{it.isNotBlank()}.joinToString(" / "),"首次透析" to p.firstDate,"班次" to p.schedule,"主要疾病" to m.primaryDisease,"合并症" to m.comorbidities,"过敏史" to m.allergies,"药物不耐受" to m.intolerance,"既往治疗" to m.priorTreatment,"住院史" to m.hospitalHistory,"残余尿" to m.residualUrine,"确认备注" to m.confirmedNotes).forEach{(k,v)->append("<tr><th>"+esc(k)+"</th><td>"+esc(v)+"</td></tr>")}
        append("</table>")
        val meds=rows.filter{it.kind=="用药"}
        append("<h2>用药记录（"+meds.size+"）</h2><table><tr><th>日期/状态</th><th>药品与规格</th><th>剂量与用法</th><th>版本</th></tr>")
        meds.forEach{r->append("<tr><td>"+esc(r.date+(if(r.done)" · 已停用" else " · 有效"))+"</td><td>"+esc(r.title)+"<br>"+esc(r.medication.product)+"</td><td>"+esc(medicationSummary(r))+"</td><td>v"+r.medication.version+"</td></tr>")}
        append("</table>")
        val labs=rows.filter{it.kind=="化验"}
        append("<h2>化验记录（"+labs.size+"）</h2>")
        labs.forEach{r->
            append("<h3>"+esc(r.date+" · "+r.group+" · "+r.title)+"</h3><table><tr><th>项目</th><th>结果</th><th>单位</th><th>原报告参考范围</th></tr>")
            r.rows.forEach{v->append("<tr><td>"+esc(v.key)+"</td><td>"+esc(v.value+" "+v.flag)+"</td><td>"+esc(v.unit)+"</td><td>"+esc(v.reference)+"</td></tr>")}
            append("</table>")
        }
        val sessions=rows.filter{it.treatmentSession!=null}
        append("<h2>透析治疗记录（"+sessions.size+"）</h2><table><tr><th>日期</th><th>模式/时长</th><th>体重</th><th>超滤</th><th>URR / Kt/V</th></tr>")
        sessions.forEach{r->
            val s=r.treatmentSession!!;val a=dialysisAdequacy(s)
            append("<tr><td>"+esc(r.date)+"</td><td>"+esc(s.prescription.modality+" / "+s.actualMinutes+" min")+"</td><td>"+esc(s.preKg+" → "+s.postKg+" kg")+"</td><td>"+esc(s.machineUfMl+" mL")+"</td><td>"+esc(a.urrPercent?.let{String.format(java.util.Locale.US,"%.1f%%",it)}?:"—")+" / "+esc(a.spKtV?.let{String.format(java.util.Locale.US,"%.2f",it)}?:"—")+"</td></tr>")
        }
        append("</table>")
        val follow=rows.filter{it.kind=="复查"}
        append("<h2>复查计划（"+follow.size+"）</h2><table><tr><th>计划日期</th><th>项目</th><th>状态</th><th>备注</th></tr>")
        follow.forEach{r->append("<tr><td>"+esc(r.date)+"</td><td>"+esc(r.title)+"</td><td>"+esc(if(r.done)"已完成" else if(r.date<today())"逾期" else "待办")+"</td><td>"+esc(r.notes)+"</td></tr>")}
        append("</table>")
        val access=rows.filter{it.accessEvent!=null}
        append("<h2>血管通路事件（"+access.size+"）</h2><table><tr><th>日期</th><th>通路</th><th>事件</th><th>处理/结果</th></tr>")
        access.forEach{r->val a=r.accessEvent!!;append("<tr><td>"+esc(r.date)+"</td><td>"+esc(a.type+" · "+a.side+" · "+a.site)+"</td><td>"+esc(a.event)+"</td><td>"+esc(a.intervention+" · "+a.outcome)+"</td></tr>")}
        append("</table><p class='warning'>本报告为本机录入资料汇总，不是正式医嘱或医疗证明。请以原始报告、正式病历及主管医师核对为准。</p></html>")
    }
    val printer=ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
    val web=WebView(ctx)
    web.settings.javaScriptEnabled=false
    web.webViewClient=object:WebViewClient(){
        override fun onPageFinished(view:WebView,url:String){
            printer.print("临床摘要-"+p.code,view.createPrintDocumentAdapter("患者临床管理摘要"),PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
        }
    }
    web.loadDataWithBaseURL(null,html,"text/html","utf-8",null)
}
