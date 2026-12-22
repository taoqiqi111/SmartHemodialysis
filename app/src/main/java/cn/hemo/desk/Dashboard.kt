package cn.hemo.desk

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable fun Dashboard(d:Desk,nav:(String)->Unit,select:(Patient)->Unit,open:(Record)->Unit,seed:()->Unit){
    val now=LocalDate.now()
    val active=d.people.filterNot{it.archived}
    val tasks=d.records.filter{r->r.kind=="复查"&&!r.done&&active.any{it.id==r.owner}}.sortedBy{it.date}
    val due=tasks.count{it.date==today()}
    val late=tasks.count{it.date<today()}
    val riskCount=active.count{p->evaluateMedicationSafety(d.forPerson(p.id)).any{it.level==AlertLevel.CONTRA||it.level==AlertLevel.HIGH||it.level==AlertLevel.CAUTION}}
    Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth()){
        Column(Modifier.weight(1f)){
            Label(now.format(DateTimeFormatter.ofPattern("M 月 d 日   EEEE",Locale.CHINA)),13,Muted)
            Label("今日工作台",27,Ink,true)
        }
        IconButton({nav("风险筛查")}){BadgedBox(badge={if(riskCount>0) Badge(containerColor=Peach){Text(riskCount.toString())}}){
            Icon(Icons.Outlined.HealthAndSafety,"风险筛查",tint=if(riskCount>0)Peach else Ink)
        }}
        IconButton({nav("复查中心")}){BadgedBox(badge={if(late+due>0) Badge{Text((late+due).toString())}}){
            Icon(Icons.Outlined.Notifications,"复查中心",tint=Ink)
        }}
    }
    Row(Modifier.fillMaxWidth().background(White,soft).border(1.dp,Edge,soft).padding(vertical=14.dp,horizontal=6.dp)){
        val stats=listOf(
            Triple("管理患者",active.size,Ink),
            Triple("待处理风险",riskCount,if(riskCount>0)Peach else Teal),
            Triple("今日复查",due,Ocean),
            Triple("已逾期",late,if(late>0)Peach else Ink)
        )
        val targets=listOf("患者","风险筛查","今日复查","已逾期")
        stats.forEachIndexed{i,(n,v,c)->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable{nav(targets[i])}.padding(vertical=4.dp),
                horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(2.dp)
            ){
                Label(v.toString(),24,c,true)
                Label(n,11,Muted)
            }
        }
    }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF133A56),Color(0xFF1E6485),Color(0xFF1F8A87)))).clickable{nav("拍照")}){
        Canvas(Modifier.matchParentSize()){
            for(i in 0..12) {
                val path=Path().apply{
                    moveTo(size.width*.39f,size.height+i*7.dp.toPx())
                    cubicTo(size.width*.67f,size.height*.45f,size.width*.75f,size.height*(.9f-i*.036f),size.width*1.06f,size.height*(.10f-i*.019f))
                }
                drawPath(path,Color(0xFF96F3DC).copy(alpha=.29f),style=Stroke(width=1.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=16.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Label("拍照录入化验单",20,White,true)
                Label("本机离线识别  ·  自动归档对比",13,Color(0xFFCAEBF5))
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.background(Color.White.copy(alpha=.18f),RoundedCornerShape(10.dp)).padding(horizontal=10.dp,vertical=4.dp),
                    verticalAlignment=Alignment.CenterVertically
                ){
                    Label("开始拍摄  →",13,White,true)
                }
            }
            Box(Modifier.size(58.dp).background(Color.White.copy(alpha=.16f),CircleShape).border(1.dp,Color.White.copy(alpha=.3f),CircleShape),contentAlignment=Alignment.Center){
                Icon(Icons.Outlined.PhotoCamera,null,tint=White,modifier=Modifier.size(29.dp))
            }
        }
    }
    ButtonBar("透析质量与随访",Icons.Outlined.EventNote){nav("透析质量与随访")}
    val actions=listOf(
        Triple("相册导入","相册",Icons.Outlined.PhotoLibrary to Ocean),
        Triple("新增用药","用药",Icons.Outlined.Medication to Teal),
        Triple("复查安排","复查",Icons.Outlined.EventNote to Color(0xFF6B5BA7)),
        Triple("临床计算器","临床计算器",Icons.Outlined.Calculate to Ocean),
        Triple("风险筛查","风险筛查",Icons.Outlined.VerifiedUser to Peach),
        Triple("新建档案","新建档案",Icons.Outlined.PersonAdd to Teal)
    )
    Column(Modifier.fillMaxWidth().background(White,soft).border(1.dp,Edge,soft).padding(vertical=10.dp,horizontal=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        actions.chunked(3).forEach{rowItems->
            Row(Modifier.fillMaxWidth()){
                rowItems.forEach{(label,dest,style)->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable{nav(dest)}.padding(vertical=4.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(4.dp)
                    ){
                        Glyph(style.first,style.second,38)
                        Label(label,12,Ink,true)
                    }
                }
            }
        }
    }
    Group("复查待办","查看全部"){nav("复查中心")}
    if(active.isEmpty())CardArea{
        Label(if(d.people.isEmpty())"从第一份演示档案开始" else "档案已全部归档",17,bold=true)
        Label(if(d.people.isEmpty())"新建测试档案，或载入两位虚拟患者，体验跨月化验对比、安全筛查和复查安排。" else "可在患者列表的已归档分组内恢复记录。",14,Muted)
        OutlinedButton(seed,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp)){Text(if(d.people.isEmpty())"载入合成示例" else "管理档案")}
    } else if(tasks.isEmpty())Empty("暂无待办。点击「复查安排」添加项目。")
    else CardArea{tasks.take(4).forEach{r->TaskRow(d,r){open(r)}}}
    if(active.isNotEmpty()){
        Group("最近的档案","患者列表"){nav("患者")}
        CardArea{active.sortedByDescending{p->d.forPerson(p.id).firstOrNull()?.date}.take(4).forEach{p->
            val alerts=evaluateMedicationSafety(d.forPerson(p.id))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable{select(p)}.padding(vertical=6.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Glyph(Icons.Outlined.PersonOutline,if(alerts.any{it.level==AlertLevel.CONTRA||it.level==AlertLevel.HIGH})Peach else Ocean)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        Label(p.name,16,bold=true,lines=1)
                        if(alerts.isNotEmpty()) Pill("${alerts.size} 预警",if(alerts.any{it.level==AlertLevel.CONTRA||it.level==AlertLevel.HIGH})Peach else Ocean)
                    }
                    if(p.summary().isNotBlank())Label(p.summary(),13,Muted,lines=1)
                }
                Icon(Icons.Outlined.ChevronRight,null,tint=Muted,modifier=Modifier.size(19.dp))
            }
        }}
    }
}
@Composable fun PersonRow(p:Patient,go:()->Unit)=Item(p.name,p.summary(),Icons.Outlined.PersonOutline,Ocean,go)
@Composable fun TaskRow(d:Desk,r:Record,go:()->Unit){
    val tag=when{r.done->"已完成";r.date<today()->"逾期";r.date==today()->"今天";else->"待复查"}
    Item((d.people.find{it.id==r.owner}?.name?:"")+"   "+r.title,"$tag  ·  "+r.date,if(r.done) Icons.Outlined.CheckCircle else Icons.Outlined.EventNote,
        if(!r.done&&r.date<today()) Peach else Teal,go)
}
