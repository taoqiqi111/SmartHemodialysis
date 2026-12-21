package cn.hemo.desk

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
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
    val week=tasks.count{it.date>=today()&&it.date<=now.plusDays(6).toString()}
    Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth()){
        Column(Modifier.weight(1f)){
            Label(now.format(DateTimeFormatter.ofPattern("M 月 d 日   EEEE",Locale.CHINA)),14,Muted)
            Label("今日工作台",27,Ink,true)
        }
        IconButton({nav("复查中心")}){BadgedBox(badge={if(late+due>0) Badge{Text((late+due).toString())}}){
            Icon(Icons.Outlined.Notifications,"复查中心",tint=Ink)
        }}
    }
    Row(Modifier.fillMaxWidth().background(White,soft).border(1.dp,Edge,soft).padding(vertical=14.dp)){
        listOf("管理患者","今日复查","七天内","已逾期").forEachIndexed{i,n->
            Column(Modifier.weight(1f).clickable{nav(listOf("患者","今日复查","七天内","已逾期")[i])},horizontalAlignment=Alignment.CenterHorizontally){
                Label(listOf(active.size,due,week,late)[i].toString(),24,listOf(Ink,Ocean,Teal,if(late>0) Peach else Ink)[i],true)
                Label(n,12,Muted)
            }
        }
    }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFF163F5D),Color(0xFF236784),Color(0xFF258584)))).clickable{nav("拍照")}){
        Canvas(Modifier.matchParentSize()){
            for(i in 0..12) {
                val path=Path().apply{
                    moveTo(size.width*.39f,size.height+i*7.dp.toPx())
                    cubicTo(size.width*.67f,size.height*.45f,size.width*.75f,size.height*(.9f-i*.036f),size.width*1.06f,size.height*(.10f-i*.019f))
                }
                drawPath(path,Color(0xFF96F3DC).copy(alpha=.29f),style=Stroke(width=1.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(20.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Label("拍照录入化验单",21,White,true)
                Label("本机识别  ·  核对后归档",13,Color(0xFFCAEBF5))
                Spacer(Modifier.height(6.dp))
                Label("开始拍摄   →",14,White,true)
            }
            Box(Modifier.size(64.dp).background(Color.White.copy(alpha=.16f),CircleShape).border(1.dp,Color.White.copy(alpha=.3f),CircleShape),contentAlignment=Alignment.Center){
                Icon(Icons.Outlined.PhotoCamera,null,tint=White,modifier=Modifier.size(33.dp))
            }
        }
    }
    Row(Modifier.fillMaxWidth().background(White,soft).padding(vertical=12.dp)){
        val icons=listOf(Icons.Outlined.PhotoLibrary,Icons.Outlined.Medication,Icons.Outlined.EventNote,Icons.Outlined.PersonAdd)
        listOf("相册导入","新增用药","复查安排","新建档案").forEachIndexed{i,n->
            Column(Modifier.weight(1f).clickable{nav(listOf("相册","用药","复查","新建档案")[i])}.padding(vertical=3.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(7.dp)){
                Glyph(icons[i],listOf(Ocean,Teal,Color(0xFF7764AA),Ocean)[i],40)
                Label(n,13)
            }
        }
    }
    Group("复查待办","查看全部"){nav("复查中心")}
    if(active.isEmpty())CardArea{
        Label(if(d.people.isEmpty())"从第一份演示档案开始" else "档案已全部归档",17,bold=true)
        Label(if(d.people.isEmpty())"新建测试档案，或载入两位虚拟患者，体验跨月化验对比和复查安排。" else "可在患者列表的已归档分组内恢复记录。",14,Muted)
        OutlinedButton(seed,modifier=Modifier.fillMaxWidth()){Text(if(d.people.isEmpty())"载入合成示例" else "管理档案")}
    } else if(tasks.isEmpty())Empty("暂无待办。点击「复查安排」添加项目。")
    else CardArea{tasks.take(4).forEach{r->TaskRow(d,r){open(r)}}}
    if(active.isNotEmpty()){
        Group("最近的档案","患者列表"){nav("患者")}
        CardArea{active.sortedByDescending{p->d.forPerson(p.id).firstOrNull()?.date}.take(4).forEach{p->PersonRow(p){select(p)}}}
    }
}
@Composable fun PersonRow(p:Patient,go:()->Unit)=Item(p.name,p.code+"   "+p.schedule,Icons.Outlined.PersonOutline,Ocean,go)
@Composable fun TaskRow(d:Desk,r:Record,go:()->Unit){
    val tag=when{r.done->"已完成";r.date<today()->"逾期";r.date==today()->"今天";else->"待复查"}
    Item((d.people.find{it.id==r.owner}?.name?:"")+"   "+r.title,"$tag  ·  "+r.date,if(r.done) Icons.Outlined.CheckCircle else Icons.Outlined.EventNote,
        if(!r.done&&r.date<today()) Peach else Teal,go)
}
