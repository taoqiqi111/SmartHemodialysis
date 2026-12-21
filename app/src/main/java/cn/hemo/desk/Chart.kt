package cn.hemo.desk

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable fun Comparison(records:List<Record>,open:(Record)->Unit){
    if(records.isEmpty()){Empty("尚无化验记录。可拍照识别，也可直接录入。");return}
    val groups=records.map{it.group}.distinct()
    var phase by remember(groups){mutableStateOf(groups.first())}
    if(groups.size>1)Choices(groups,phase){phase=it}
    val set=records.filter{it.group==phase}
    val names=set.flatMap{it.rows}.map{it.key to it.unit}.distinct()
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
        Label("横滑查看日期，点项目看趋势，点日期查原记录。",13,Muted)
        Row{
            Column(Modifier.width(100.dp)){
                Box(Modifier.height(54.dp),contentAlignment=Alignment.CenterStart){Label("项目 / 单位",12,Muted)}
                names.forEach{n->
                    Column(Modifier.fillMaxWidth().heightIn(min=54.dp).clickable{current=n}.padding(vertical=6.dp)){
                        Label(n.first,14,if(n==current) Ocean else Ink,true,lines=1)
                        Label(n.second,12,Muted,lines=1)
                    }
                }
            }
            Row(Modifier.horizontalScroll(scroll)){
                set.forEach{r->
                    Column(Modifier.width(96.dp).clickable{open(r)},horizontalAlignment=Alignment.CenterHorizontally){
                        Box(Modifier.height(54.dp),contentAlignment=Alignment.Center){Label(r.date,13,Muted)}
                        names.forEach{n->
                            Box(Modifier.fillMaxWidth().height(54.dp).background(if(n==current) Paper else White),contentAlignment=Alignment.Center){
                                Label(r.rows.firstOrNull{it.key==n.first && it.unit==n.second}?.value?:"—",15,Ocean,true)
                            }
                        }
                    }
                }
            }
        }
    }
    val points=set.reversed().map{r->LocalDate.parse(r.date) to r.rows.find{it.key==current.first && it.unit==current.second}?.value?.toDoubleOrNull()?.takeIf{it.isFinite()}}
    val ys=points.mapNotNull{it.second}
    CardArea{
        Label(current.first+"   ·   "+current.second,17,bold=true)
        if(ys.size<2 || points.first().first==points.last().first)Label("需要不同日期的数值才能查看趋势。",14,Muted) else{
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Label("最低 "+ys.min(),14,Muted);Label("最高 "+ys.max(),14,Muted)
            }
            Canvas(Modifier.fillMaxWidth().height(136.dp).padding(8.dp)){
                repeat(4){drawLine(Edge,Offset(0f,size.height*it/3),Offset(size.width,size.height*it/3),1.dp.toPx())}
                var last:Offset?=null
                points.forEach{(date,v)->
                    if(v==null)last=null else{
                        val x=size.width*ChronoUnit.DAYS.between(points.first().first,date)/ChronoUnit.DAYS.between(points.first().first,points.last().first)
                        val y=if(ys.max()==ys.min())size.height/2 else size.height*(1-(v-ys.min())/(ys.max()-ys.min())).toFloat()
                        val pt=Offset(x,y)
                        last?.let{drawLine(Teal,it,pt,2.5.dp.toPx())}
                        drawCircle(Teal,5.dp.toPx(),pt);drawCircle(White,2.dp.toPx(),pt)
                        last=pt
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                Label(points.first().first.toString(),12,Muted);Label(points.last().first.toString(),12,Muted)
            }
        }
    }
}
