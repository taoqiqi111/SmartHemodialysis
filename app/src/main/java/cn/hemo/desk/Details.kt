package cn.hemo.desk

import android.app.Activity
import android.content.Context
import android.print.*
import android.webkit.WebView
import android.webkit.WebViewClient
import android.text.TextUtils.htmlEncode
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalContext

@Composable fun Details(p:Patient,all:List<Record>,add:(String)->Unit,open:(Record)->Unit){
    var tab by remember{mutableStateOf("化验")}
    val ctx=LocalContext.current
    CardArea{
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Glyph(Icons.Outlined.Person,Teal,48)
            Column(Modifier.weight(1f)){
                Label(p.name,21,bold=true)
                Label(p.summary(),13,Muted)
            }
            IconButton({add("编辑档案")}){Icon(Icons.Outlined.Edit,"编辑档案",tint=Ocean)}
        }
        if(p.firstDate.isNotBlank())Label("首次透析  "+p.firstDate,14,Muted)
        if(p.history.isNotBlank())Label(p.history,14,Muted)
        if(p.reviews.isNotEmpty()){
            var date by remember(p.reviews){mutableStateOf(p.reviews.first().date)}
            Choices(p.reviews.map{it.date},date){date=it}
            val r=p.reviews.first{it.date==date}
            fun show(v:String)=v.ifBlank{"—"}
            Label("血管通路  "+show(r.access),14)
            Label("临床表现/体征  "+show(r.signs),14)
            Label("实际透析频率  HD "+show(r.hd)+" · HDF "+show(r.hdf)+" · HP "+show(r.hp),14)
            Label("透析器型号  HD "+show(r.hdModel)+" · HDF "+show(r.hdfModel),14)
            Label("抗凝剂  "+show(r.anticoagulant)+"    干体重  "+show(r.dryKg)+" kg",14)
        }
    }
    Choices(kinds+listOf("时间轴"),tab){tab=it}
    val list=all.filter{it.kind==tab||tab=="时间轴"}
    if(tab!="时间轴")ButtonBar(if(tab=="化验")"识别或录入化验单" else "新增"+tab,Icons.Outlined.Add){add(tab)}
    if(tab=="化验")Comparison(list,open)
    if(tab=="用药"){
        Banner("仅用于试排分类清单，记录不会生成医嘱。")
        if(list.any{!it.done}){
            var large by remember{mutableStateOf(true)}
            var show by remember{mutableStateOf(false)}
            OutlinedButton({show=true}){Text("分类清单 · 打印预览")}
            if(show)AlertDialog(onDismissRequest={show=false},title={Text("演示用药清单")},text={
                Column(Modifier.verticalScroll(rememberScrollState())){
                    Label("合成记录，禁止用于诊疗",14,Peach)
                    Row(verticalAlignment=Alignment.CenterVertically){Checkbox(large,{large=it});Text("大字版")}
                    list.filterNot{it.done}.groupBy{it.group}.forEach{(g,rs)->
                        Label(g,16,Ocean,true)
                        rs.forEach{Label(it.title+"  "+it.notes,if(large)18 else 14)}
                    }
                }
            },confirmButton={TextButton({show=false;printDemo(ctx,p,list.filterNot{it.done},large)}){Text("系统打印 / PDF")}},
                dismissButton={TextButton({show=false}){Text("取消")}})
        }
    }
    if(list.isNotEmpty()){
        Group("记录明细")
        list.forEach{r->CardArea{
            Item(r.title, listOf(r.date,r.kind,r.group,if(r.done)if(r.kind=="用药")"已停用" else "已完成" else "").filter{it.isNotBlank()}.joinToString(" · "),Icons.Outlined.Description){open(r)}
        }}
    }else if(tab!="化验")Empty("暂无记录")
}
fun printDemo(ctx:Context,p:Patient,rows:List<Record>,large:Boolean){
    val html=buildString {
        append("<html><meta charset='utf-8'><style>body{font-family:sans-serif;font-size:${if(large)18 else 14}pt}table{width:100%;border-collapse:collapse;table-layout:fixed}th,td{padding:9px;border:1px solid #888;word-break:break-all;white-space:pre-wrap}tr{break-inside:avoid}</style>")
        append("<h2>用药清单 · 演示</h2><p>合成记录，禁止用于诊疗<br>编号 ${htmlEncode(p.code)}　${today()}</p><table><thead><tr><th>分类 / 药品</th><th>模拟记录 · 不得执行</th></tr></thead>")
        rows.sortedBy{it.group}.forEach{append("<tr><td>${htmlEncode(it.group)}<br>${htmlEncode(it.title)}</td><td>${htmlEncode(it.notes)}</td></tr>")}
        append("</table></html>")
    }
    val printer=ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
    val web=WebView(ctx)
    web.webViewClient=object:WebViewClient(){
        override fun onPageFinished(view:WebView,url:String){
            printer.print("模拟用药清单",view.createPrintDocumentAdapter("演示清单"),PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())
        }
    }
    web.loadDataWithBaseURL(null,html,"text/html","utf-8",null)
}
@Composable fun RecordDetail(vm:DeskModel,r:Record,edit:()->Unit,save:(Record)->Unit){
    CardArea{
        Pill(r.group.ifBlank{r.kind})
        Label(r.title,21,bold=true)
        Label(r.date,14,Muted)
        if(r.tags.isNotEmpty())Label(r.tags,14,Teal)
        r.rows.forEach{v->Row{Label(v.key,15,modifier=Modifier.weight(1f));Label(v.value+" "+v.unit,15,Ocean,true)}}
        if(r.notes.isNotBlank())androidx.compose.foundation.text.selection.SelectionContainer{Label(r.notes,16)}
        if(r.kind=="资料")Label(r.source,13,Muted) else Selection(r.source)
    }
    if(r.photo.isNotBlank()) r.photo.split(",").forEach{id->
        val bytes by produceState<ByteArray?>(null,id){value=runCatching{vm.image(id)}.getOrNull()}
        bytes?.let{Picture(it)}
    }
    if(r.kind=="复查"||r.kind=="用药")ButtonBar(if(r.kind=="用药")if(r.done)"恢复记录" else "标为停用" else if(r.done)"重新打开复查" else "标为已完成",Icons.Outlined.CheckCircle){save(r.copy(done=!r.done))}
    OutlinedButton(edit,modifier=Modifier.fillMaxWidth()){Text("编辑记录")}
}
