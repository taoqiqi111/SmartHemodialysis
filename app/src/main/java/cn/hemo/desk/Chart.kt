package cn.hemo.desk

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable fun Comparison(records:List<Record>,open:(Record)->Unit){
    if(records.isEmpty()){Empty("尚无化验记录。可拍照识别，也可直接录入。");return}
    val metrics=coreMetricsGrid(records)
    var guideKey by remember{mutableStateOf<String?>(null)}
    if(guideKey!=null) LabGuideDialog(initialQuery=guideKey!!,onDismiss={guideKey=null})
    CardArea{
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Label("核心指标概览",16,Ink,true,Modifier.weight(1f))
            TextButton({guideKey=""},contentPadding=PaddingValues(horizontal=6.dp,vertical=2.dp)){Label("指标解读",12,Ocean,true)}
        }
        metrics.chunked(3).forEach{rowItems->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                rowItems.forEach{m->
                    val accent=when(m.status){
                        "high"->Peach
                        "low"->Color(0xFFC27C1A)
                        "normal"->Teal
                        else->Muted
                    }
                    val bg=when(m.status){
                        "high"->Color(0xFFFDF2EC)
                        "low"->Color(0xFFFDF8EE)
                        "normal"->Color(0xFFEDF7F5)
                        else->Paper
                    }
                    val flag=when(m.status){"high"->"↑ 偏高";"low"->"↓ 偏低";"normal"->"达标";else->"待录"}
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).background(bg).border(1.dp,accent.copy(alpha=.18f),RoundedCornerShape(13.dp)).clickable{guideKey=m.display}.padding(horizontal=10.dp,vertical=9.dp),
                        verticalArrangement=Arrangement.spacedBy(2.dp)
                    ){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Label(m.display,11,Muted,modifier=Modifier.weight(1f),lines=1)
                            Label(flag,10,accent,true)
                        }
                        Label(m.value,17,if(m.status=="empty")Muted else Ink,true,lines=1)
                        Label(m.unit.ifBlank{m.targetText},10,Muted,lines=1)
                    }
                }
            }
        }
    }
    val groups=records.map(::comparisonPartition).distinct()
    var phase by remember(groups){mutableStateOf(groups.first())}
    if(groups.size>1)Choices(groups,phase){phase=it}
    val original=records.filter{comparisonPartition(it)==phase}
    val set=original.map{it.copy(rows=comparisonRows(it))}
    val allNames=set.flatMap{it.rows}.map{it.key to it.unit}.distinct()
    var filterMode by remember{mutableStateOf("全部指标")}
    val names=remember(allNames,filterMode,set){
        if(filterMode=="全部指标") allNames
        else allNames.filter{n->
            val canon=canonicalLab(n.first)
            val m=metrics.firstOrNull{it.key.equals(canon,true)}
            m!=null && (m.status=="high"||m.status=="low")
        }.ifEmpty{allNames}
    }
    var current by remember(names){mutableStateOf(names.first())}
    val scroll=rememberScrollState()
    val ctx=LocalContext.current
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")){uri->
        if(uri!=null) {
            val result=runCatching{
                requireNotNull(ctx.contentResolver.openOutputStream(uri)).bufferedWriter().use {it.write(asCsv(set))}
            }
            Toast.makeText(ctx,if(result.isSuccess)"对比表已导出" else "未能导出表格",Toast.LENGTH_LONG).show()
        }
    }
    CardArea {
        Group("化验对比","导出 CSV"){export.launch("demo-labs-"+today()+".csv")}
        Choices(listOf("全部指标","仅看异常"),filterMode){filterMode=it}
        Label("按采样阶段、标本与方法分组；支持已明确的名称和 Hb 单位换算，点日期查看原记录。未知方法不保证可比。",12,Muted)
        Row{
            Column(Modifier.width(104.dp)){
                Box(Modifier.height(50.dp),contentAlignment=Alignment.CenterStart){Label("项目 / 单位",12,Muted)}
                names.forEach{n->
                    val sel=n==current
                    Column(
                        Modifier.fillMaxWidth().heightIn(min=52.dp).clip(RoundedCornerShape(8.dp))
                            .background(if(sel)Color(0xFFEAF3F8) else White)
                            .clickable{current=n}.padding(horizontal=6.dp,vertical=6.dp),
                        verticalArrangement=Arrangement.Center
                    ){
                        Label(n.first,13,if(sel) Ocean else Ink,true,lines=1)
                        Label(n.second,11,Muted,lines=1)
                    }
                }
            }
            Row(Modifier.horizontalScroll(scroll)){
                set.forEach{r->
                    Column(Modifier.width(96.dp).clickable{original.firstOrNull{it.id==r.id}?.let(open)},horizontalAlignment=Alignment.CenterHorizontally){
                        Box(Modifier.height(50.dp),contentAlignment=Alignment.Center){Label(r.date,12,Ocean,true)}
                        names.forEach{n->
                            Box(Modifier.fillMaxWidth().height(52.dp).background(if(n==current) Paper else White),contentAlignment=Alignment.Center){
                                val result=r.rows.firstOrNull{it.key==n.first && it.unit==n.second}
                                val flag=result?.flag.orEmpty().ifBlank{result?.let{referenceStatus(it).takeIf{f->f=="↑"||f=="↓"}}.orEmpty()}
                                Label((result?.value?:"—")+" "+flag,15,if(flag=="↑"||flag=="↓")Peach else if(n==current)Ocean else Ink,true)
                            }
                        }
                    }
                }
            }
        }
    }
    val points=set.reversed().map{r->LocalDate.parse(r.date) to r.rows.find{it.key==current.first && it.unit==current.second}?.value?.toDoubleOrNull()?.takeIf{it.isFinite()}}
    val numericPoints=points.filter{it.second!=null}
    val ys=numericPoints.mapNotNull{it.second}
    CardArea{
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Label(current.first+"  ·  "+current.second,16,Ink,true)
                if(ys.isNotEmpty()){
                    val delta=if(ys.size>=2) deltaSummary(ys[ys.size-2],ys.last()) else ""
                    Label("最新 ${ys.last()}"+(if(delta.isNotBlank())"   $delta" else ""),13,Teal,true)
                }
            }
            if(ys.size>=2) Pill("${ys.min()} ~ ${ys.max()}",Ocean)
        }
        if(ys.size<2 || points.first().first==points.last().first) Label("需要不同日期的数值才能查看趋势。",14,Muted) else{
            Canvas(Modifier.fillMaxWidth().height(152.dp).padding(vertical=8.dp,horizontal=6.dp)){
                repeat(4){drawLine(Edge,Offset(0f,size.height*it/3),Offset(size.width,size.height*it/3),1.dp.toPx())}
                val span=ChronoUnit.DAYS.between(points.first().first,points.last().first).coerceAtLeast(1)
                val range=(ys.max()-ys.min()).takeIf{it>0}?:1.0
                val coords=points.mapNotNull{(date,v)->
                    if(v==null) null else{
                        val x=size.width*ChronoUnit.DAYS.between(points.first().first,date)/span
                        val y=if(ys.max()==ys.min())size.height/2 else size.height*(1-(v-ys.min())/range).toFloat()
                        Offset(x,y)
                    }
                }
                if(coords.size>=2){
                    val linePath=Path().apply{
                        moveTo(coords.first().x,coords.first().y)
                        coords.drop(1).forEach{lineTo(it.x,it.y)}
                    }
                    val fillPath=Path().apply{
                        addPath(linePath)
                        lineTo(coords.last().x,size.height)
                        lineTo(coords.first().x,size.height)
                        close()
                    }
                    drawPath(fillPath,Brush.verticalGradient(listOf(Teal.copy(alpha=.24f),Teal.copy(alpha=.02f))))
                    drawPath(linePath,Teal,style=Stroke(width=2.8.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
                }
                coords.forEach{pt->
                    drawCircle(Teal,5.5.dp.toPx(),pt)
                    drawCircle(White,2.5.dp.toPx(),pt)
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Label(points.first().first.toString(),12,Muted)
                Label(points.last().first.toString(),12,Muted)
            }
        }
    }
}
