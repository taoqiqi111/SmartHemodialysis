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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import android.app.DatePickerDialog
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate

val Ink=Color(0xFF183449)
val Muted=Color(0xFF587084)
val Ocean=Color(0xFF24658A)
val Teal=Color(0xFF00786C)
val Peach=Color(0xFFAB562C)
val Paper=Color(0xFFEEF4F8)
val White=Color.White
val Edge=Color(0xFFDAE6EE)
val soft=RoundedCornerShape(20.dp)
@Composable fun Label(s:String,size:Int=14,color:Color=Ink,bold:Boolean=false,modifier:Modifier=Modifier,lines:Int=Int.MAX_VALUE){
    Text(s,modifier,color=color,fontSize=size.sp,lineHeight=(size*1.43).sp,
        fontWeight=if(bold) FontWeight.Bold else FontWeight.Normal,maxLines=lines,overflow=TextOverflow.Ellipsis)
}
@Composable fun CardArea(modifier:Modifier=Modifier,body:@Composable ColumnScope.()->Unit){
    Column(modifier.fillMaxWidth().clip(soft).background(White).border(1.dp,Edge,soft).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp),content=body)
}
@Composable fun Group(title:String,action:String="",go:()->Unit={}){
    Row(Modifier.fillMaxWidth().heightIn(min=36.dp),verticalAlignment=Alignment.CenterVertically){
        Label(title,18,bold=true,modifier=Modifier.weight(1f))
        if(action.isNotEmpty())TextButton(onClick=go){Label(action,14,Ocean,true)}
    }
}
@Composable fun Pill(name:String,color:Color=Teal){
    Label(name,12,color,true,Modifier.background(color.copy(alpha=.09f),RoundedCornerShape(9.dp)).padding(horizontal=9.dp,vertical=4.dp))
}
@Composable fun ButtonBar(title:String,icon:ImageVector,click:()->Unit){
    Button(onClick=click,modifier=Modifier.fillMaxWidth().heightIn(min=54.dp),shape=RoundedCornerShape(15.dp)){
        Icon(icon,null,Modifier.size(20.dp));Spacer(Modifier.width(9.dp));Label(title,16,White,true)
    }
}
@Composable fun Glyph(icon:ImageVector,tint:Color=Ocean,size:Int=42){
    Box(Modifier.size(size.dp).background(tint.copy(alpha=.085f),RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center){
        Icon(icon,null,Modifier.size((size*.54).dp),tint=tint)
    }
}
@Composable fun Item(title:String,sub:String,icon:ImageVector,tint:Color=Ocean,click:()->Unit){
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick=click).padding(vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        Glyph(icon,tint)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
            Label(title,16,bold=true,lines=2)
            if(sub.isNotBlank())Label(sub,13,Muted,lines=2)
        }
        Icon(Icons.Outlined.ChevronRight,null,tint=Muted,modifier=Modifier.size(19.dp))
    }
}
@Composable fun Choices(items:List<String>,selected:String,onPick:(String)->Unit){
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        items.forEach{t->FilterChip(t==selected,{onPick(t)},{Text(t)},shape=RoundedCornerShape(14.dp),
            colors=FilterChipDefaults.filterChipColors(selectedContainerColor=Ocean,selectedLabelColor=White))}
    }
}
@Composable fun Field(name:String,value:String,multi:Boolean=false,change:(String)->Unit){
    OutlinedTextField(value,{change(it.take(if(multi)50000 else 150))},label={Text(name)},minLines=if(multi)4 else 1,
        singleLine=!multi,modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp))
}
@Composable fun DateField(name:String,value:String,change:(String)->Unit){
    val c=LocalContext.current
    val day=LocalDate.parse(value.ifBlank{today()})
    Item(value.ifBlank{"选择日期"},name,Icons.Outlined.DateRange){
        DatePickerDialog(c,{_,y,m,d->change(LocalDate.of(y,m+1,d).toString())},day.year,day.monthValue-1,day.dayOfMonth).show()
    }
}
@Composable fun Banner(text:String){
    Row(Modifier.fillMaxWidth().background(Color(0xFFE5F0F6),RoundedCornerShape(14.dp)).padding(14.dp),
        horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Icon(Icons.Outlined.Info,null,tint=Ocean,modifier=Modifier.size(19.dp))
        Label(text,13,Ocean)
    }
}
@Composable fun Empty(message:String){
    CardArea { Label(message,14,Muted) }
}
