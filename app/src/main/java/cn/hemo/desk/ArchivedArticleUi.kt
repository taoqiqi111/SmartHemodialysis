package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.*
import androidx.compose.ui.unit.dp

@Composable fun ArchivedArticleActions(vm:DeskModel,r:Record){
    val a=r.articleArchive?:return
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var status by remember(r.id){mutableStateOf("")}
    var busy by remember(r.id){mutableStateOf(false)}
    var html by remember(r.id){mutableStateOf<String?>(null)}
    var images by remember(r.id){mutableStateOf<Map<String,String>>(emptyMap())}
    var pdf by remember(r.id){mutableStateOf<ByteArray?>(null)}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->
        if(uri!=null){busy=true;scope.launch{
            try{withContext(Dispatchers.IO){
                val bytes=readArchiveBlob(a.pdf,vm::image)
                ctx.contentResolver.openOutputStream(uri,"w")?.use{it.write(bytes)}?:error("输出文件不可访问")
            };status="PDF已导出（外部文件不再受App加密保护）"}
            catch(e:CancellationException){throw e}catch(e:Exception){status="导出失败："+e.message.orEmpty()}finally{busy=false}
        }}
    }
    Label("公众号归档 · 图片 "+a.images.size+"/"+a.expectedImages,16,Ocean,true)
    Label(if(a.complete())"已保存可访问静态图文，仍需核对原件" else "部分归档 · 原始快照及缺失提示已保存",13,if(a.complete())Muted else Peach)
    Label(listOf(a.account,a.author,a.published,a.captured).filter{it.isNotBlank()}.joinToString(" · "),12,Muted)
    a.limitations.forEach{Label(it,12,Peach)}
    if(a.missing.isNotEmpty())Label("缺失 "+a.missing.size+" 张图像",13,Peach)
    OutlinedButton(onClick={busy=true;scope.launch{
        try{
            val result=withContext(Dispatchers.IO){
                val h=readArchiveBlob(a.html,vm::image).decodeToString()
                val imgs=a.images.mapValues{(_,blob)->archiveImageData(readArchiveBlob(blob,vm::image))?:error("本机图片无法解码")}
                h to imgs
            }
            images=result.second;html=result.first
        }catch(e:CancellationException){throw e}catch(e:Exception){status="归档读取失败："+e.message.orEmpty()}finally{busy=false}
    }},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("离线图文阅读")}
    OutlinedButton(onClick={busy=true;scope.launch{
        try{pdf=withContext(Dispatchers.IO){readArchiveBlob(a.pdf,vm::image)}}catch(e:CancellationException){throw e}catch(e:Exception){status="PDF读取失败："+e.message.orEmpty()}finally{busy=false}
    }},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text("阅读已入库PDF")}
    OutlinedButton({export.launch("公众号-"+r.id.take(8)+".pdf")},enabled=!busy){Text("另存PDF")}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(status.isNotBlank())Label(status,13,Muted)
    html?.let{UnifiedReaderDialog(a.title,it,"archive:"+r.id,{html=null;images=emptyMap()},archivedImages=images)}
    pdf?.let{ArchivedPdfDialog("archive-pdf:"+r.id,it){pdf=null}}
}
