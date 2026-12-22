package cn.hemo.desk

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

@Composable fun FollowupImportDialog(page:Page,patient:Patient,onDismiss:()->Unit,onApply:(Patient)->Unit){
    val scope=rememberCoroutineScope()
    val bitmap=remember(page.id){BitmapFactory.decodeByteArray(page.bytes,0,page.bytes.size)}
    var corners by remember{mutableStateOf(emptyList<GridPoint>())}
    var count by remember{mutableStateOf(4)}
    var columns by remember{mutableStateOf<List<FollowupColumn>>(emptyList())}
    var header by remember{mutableStateOf(FollowupHeader())}
    var rawHeader by remember{mutableStateOf("")}
    var confirmed by remember{mutableStateOf(false)}
    var firstAsProfile by remember(patient.id){mutableStateOf(patient.profileReviewDate.isBlank())}
    var status by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    fun changed(){confirmed=false}
    DisposableEffect(Unit){onDispose{job?.cancel()}}
    Dialog(onDismissRequest={if(job==null)onDismiss()},properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize(),color=Paper){
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(14.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Label("个人信息＋随访表 · 一次导入",20,Ink,true)
                Banner("仅本机识别。按左上、右上、右下、左下点击数据区四角：日期行顶部至超滤量行底部，不含左侧项目名称及右侧充分性标准。列数按实际日期填写。手写识别结果须逐格核对。")
                bitmap?.let{b->
                    Box(Modifier.fillMaxWidth().aspectRatio(b.width.toFloat()/b.height)
                        .pointerInput(corners,job){detectTapGestures{pt->
                            if(job==null){val point=GridPoint((pt.x/size.width).coerceIn(0f,1f),(pt.y/size.height).coerceIn(0f,1f))
                                corners=if(corners.size==4)listOf(point)else corners+point;columns=emptyList();changed()}
                        }}){
                        Image(b.asImageBitmap(),"随访表原图",Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
                        Canvas(Modifier.fillMaxSize()){
                            val pts=corners.map{Offset(it.x*size.width,it.y*size.height)}
                            pts.zipWithNext().forEach{(a,b)->drawLine(Color(0xff00b5e2),a,b,2.dp.toPx())}
                            if(pts.size==4)drawLine(Color(0xff00b5e2),pts[3],pts[0],2.dp.toPx())
                            pts.forEach{drawCircle(Color(0xffff7b00),5.dp.toPx(),it)}
                        }
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton({corners=emptyList();columns=emptyList();changed()},enabled=job==null){Text("重选四角 "+corners.size+"/4")}
                    OutlinedButton({count=(count-1).coerceAtLeast(1);columns=emptyList();changed()},enabled=job==null){Text("−")}
                    Label(count.toString()+" 列",14)
                    OutlinedButton({count=(count+1).coerceAtMost(8);columns=emptyList();changed()},enabled=job==null){Text("+")}
                }
                Button(onClick={
                    columns=emptyList();changed()
                    job=scope.launch{
                        try{val result=scanFollowupImage(page.bytes,corners,count){msg->withContext(Dispatchers.Main){status=msg}}
                            header=result.header;rawHeader=result.rawHeader;columns=result.columns
                            status="识别完成，请核对表头及每一列。空白或错误项请手工修正。"
                        }catch(e:CancellationException){status="已取消";throw e}
                        catch(e:Exception){status="识别失败："+(e.message?.take(100)?:"请重新拍摄")}
                        finally{job=null}
                    }
                },enabled=job==null&&validFollowupCorners(corners),modifier=Modifier.fillMaxWidth()){Text("校正并逐格识别")}
                if(job!=null){LinearProgressIndicator(Modifier.fillMaxWidth());TextButton({job?.cancel()}){Text("取消识别")}}
                if(status.isNotBlank())Label(status,13,Ocean)
                OutlinedButton({header=FollowupHeader(patient.name,patient.sex,patient.age,patient.firstDate);columns=List(count){FollowupColumn()};changed()},enabled=job==null){Text("识别不清时手动录入")}
                if(columns.isNotEmpty()){
                    CardArea{
                        Label("核对患者基本信息",17,Ink,true)
                        Field("姓名",header.name){header=header.copy(name=it);changed()}
                        Field("性别",header.sex){header=header.copy(sex=it);changed()}
                        Field("年龄",header.age){header=header.copy(age=it);changed()}
                        Field("首次透析日期",header.firstDate){header=header.copy(firstDate=it);changed()}
                        if(patient.name.isNotBlank())Label("当前档案："+patient.name+" · "+patient.code,13,Muted)
                        if(rawHeader.isNotBlank())Selection(rawHeader)
                    }
                    CardArea{
                        Label("导入到患者个人档案",16,Ink,true)
                        Row{Checkbox(firstAsProfile,{firstAsProfile=it;changed()});Label("将第一列透析资料关联到个人档案",14)}
                        Label("表头基本信息及选中日期随访记录同时导入。第一列作为有日期的个人档案基线，不替代最新随访。",13,Muted)
                        if(patient.profileReviewDate.isNotBlank())Label("现有档案基线："+patient.profileReviewDate+"；勾选才更换",13,Muted)
                        if(firstAsProfile&&!columns.first().include)Label("请勾选第一列以同时保留该日随访。",13,Peach)
                    }
                    columns.forEachIndexed{i,c->
                        CardArea{
                            Row{Checkbox(c.include,{v->columns=columns.mapIndexed{j,old->if(i==j)old.copy(include=v) else old};changed()});Label(if(i==0)"第一列 · 个人资料与随访" else "第 "+(i+1)+" 列随访",16,Ink,true)}
                            if(c.include){
                                c.cells.forEachIndexed{j,v->
                                    Field(followupLabels[j],v){value->columns=columns.mapIndexed{k,old->if(k==i)old.edit(j,value)else old};changed()}
                                    val prior=resolveFollowupDitto(columns,i,j)
                                    if(prior!=null)TextButton({columns=columns.mapIndexed{k,old->if(k==i)old.edit(j,prior)else old};changed()}){Text("核对同上 → "+prior)}
                                }
                                if(c.cells[0].isNotBlank()&&followupDate(c.cells[0])==null)Label("日期未确认",13,Peach)
                            }
                        }
                    }
                    Row{Checkbox(confirmed,{confirmed=it});Label("已逐格对照原图，确认患者归属和选中随访记录",14)}
                    Button(onClick={runCatching{mergeFollowupDraft(patient,header,columns,firstAsProfile)}.onSuccess(onApply).onFailure{status=it.message.orEmpty()}},enabled=confirmed&&job==null,modifier=Modifier.fillMaxWidth()){Text("导入个人信息及选中随访")}
                }
                OutlinedButton(onDismiss,enabled=job==null,modifier=Modifier.fillMaxWidth()){Text("返回，不保存")}
            }
        }
    }
}
