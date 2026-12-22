package cn.hemo.desk

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

private data class PdfFrame(val bitmap:Bitmap?,val count:Int,val error:String="")
@Composable fun LocalPdfEntry(){
    var uri by remember{mutableStateOf<Uri?>(null)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){u->uri=u?.takeIf{it.scheme=="content"}}
    OutlinedButton({picker.launch(arrayOf("application/pdf"))},modifier=Modifier.fillMaxWidth()){Text("内置 PDF 阅读器 · 打开本机文件")}
    uri?.let{LocalPdfDialog(it){uri=null}}
}
@Composable fun LocalPdfDialog(uri:Uri,onDismiss:()->Unit){
    val ctx=LocalContext.current
    PdfReaderContent(uri.toString(),{require(uri.scheme=="content");ctx.contentResolver.openFileDescriptor(uri,"r")?:error("无法打开文件")},onDismiss)
}
@Composable fun ArchivedPdfDialog(id:String,bytes:ByteArray,onDismiss:()->Unit){
    val ctx=LocalContext.current
    PdfReaderContent(id,{
        val file=java.io.File.createTempFile("reader-pdf-",".tmp",ctx.cacheDir)
        try{file.writeBytes(bytes);android.os.ParcelFileDescriptor.open(file,android.os.ParcelFileDescriptor.MODE_READ_ONLY)}finally{file.delete()}
    },onDismiss)
}
@Composable private fun PdfReaderContent(id:String,open:()->android.os.ParcelFileDescriptor,onDismiss:()->Unit){
    val ctx=LocalContext.current
    var page by remember(id){mutableStateOf(0)}
    var zoom by remember(id){mutableStateOf(1f)}
    val frame by produceState<PdfFrame?>(null,id,page){
        value=null
        value=withContext(Dispatchers.IO){
            try{
                val fd=open()
                val renderer=try{PdfRenderer(fd)}catch(e:Exception){fd.close();throw e}
                renderer.use{r->
                    val count=r.pageCount
                    require(page in 0 until count){"页码超出范围"}
                    r.openPage(page).use{p->
                        val scale=minOf(2200f/p.width,2800f/p.height,3f)
                        val bitmap=Bitmap.createBitmap((p.width*scale).toInt().coerceAtLeast(1),(p.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        p.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        PdfFrame(bitmap,count)
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){PdfFrame(null,0,"无法渲染 PDF（可能加密、损坏或文件源不支持随机访问）。请使用外部阅读器核对。")}
        }
    }
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize(),color=Paper){
            Column(Modifier.fillMaxSize().safeDrawingPadding()){
                Row(verticalAlignment=Alignment.CenterVertically){
                    IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭")}
                    Label("PDF 原版阅读",16,Ink,true,Modifier.weight(1f))
                    TextButton({zoom=1f}){Text("适应宽度")}
                }
                Label("保留原排版，整体缩放而非单独修改字体。逐页渲染，暂不重排。",12,Muted)
                Slider(zoom,{zoom=it},valueRange=1f..3f,modifier=Modifier.padding(horizontal=12.dp))
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)){
                    val width=maxWidth
                    val f=frame
                    if(f==null)CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else if(f.bitmap==null)Label(f.error,14,Peach)
                    else key(page){
                        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).verticalScroll(rememberScrollState())){
                            val ratio=f.bitmap.height.toFloat()/f.bitmap.width
                            Image(f.bitmap.asImageBitmap(),contentDescription="第 "+(page+1)+" 页",modifier=Modifier.width(width*zoom).height(width*zoom*ratio),contentScale=ContentScale.FillBounds)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                    OutlinedButton({page--},enabled=page>0&&frame?.bitmap!=null){Text("上一页")}
                    Label((page+1).toString()+" / "+(frame?.count?:0),14,Muted)
                    OutlinedButton({page++},enabled=frame?.let{page+1<it.count}==true){Text("下一页")}
                }
            }
        }
    }
}
