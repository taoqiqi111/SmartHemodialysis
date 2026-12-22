package cn.hemo.desk

import android.content.Context
import android.view.MotionEvent
import kotlin.math.abs
import android.print.PrintManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.security.MessageDigest
import org.jsoup.Jsoup

private const val READER_ORIGIN="https://reader.invalid/"
private fun readerKey(s:String)=MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}
private fun readerPrefs(c:Context)=c.getSharedPreferences("public_reader_preferences",Context.MODE_PRIVATE)
private fun loadStyle(c:Context):ReaderStyle=readerPrefs(c).let{p->ReaderStyle(p.getInt("size",18).coerceIn(12,28),p.getString("theme","浅蓝")?:"浅蓝",p.getString("font","默认")?:"默认",p.getString("spacing","舒适")?:"舒适",p.getInt("margin",16).coerceIn(6,32))}
private fun saveStyle(c:Context,s:ReaderStyle){readerPrefs(c).edit().putInt("size",s.size).putString("theme",s.theme).putString("font",s.font).putString("spacing",s.spacing).putInt("margin",s.margin).apply()}
@Suppress("DEPRECATION")
private fun readerFraction(w:WebView):Float{
    val extent=w.contentHeight*w.scale-w.height
    return if(extent>0)(w.scrollY/extent).coerceIn(0f,1f) else 0f
}
@Suppress("DEPRECATION")
private fun restoreReaderFraction(w:WebView,f:Float){
    val extent=w.contentHeight*w.scale-w.height
    if(extent>0)w.scrollTo(0,(extent*f.coerceIn(0f,1f)).toInt())
}
private fun safeReaderView(ctx:Context)=WebView(ctx).apply{
    settings.javaScriptEnabled=false
    settings.domStorageEnabled=false
    settings.allowFileAccess=false
    settings.allowContentAccess=false
    settings.blockNetworkLoads=true
    settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
    settings.setSupportZoom(true)
    settings.builtInZoomControls=true
    settings.displayZoomControls=false
    settings.textZoom=100
    settings.useWideViewPort=true
    settings.loadWithOverviewMode=false
}
@Composable fun ReaderPanel(fragment:String,documentKey:String,modifier:Modifier=Modifier,pmcid:String="",archivedImages:Map<String,String>?=null,onImmersiveChange:(Boolean)->Unit={}){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val prefs=remember(ctx){readerPrefs(ctx)}
    val docHash=remember(documentKey){readerKey(documentKey)}
    var style by remember{mutableStateOf(loadStyle(ctx))}
    var settingsOpen by remember{mutableStateOf(false)}
    var findOpen by remember{mutableStateOf(false)}
    var query by remember{mutableStateOf("")}
    var matches by remember{mutableStateOf("")}
    var progress by remember(docHash){mutableStateOf(prefs.getFloat("pos-"+docHash,0f).coerceIn(0f,1f))}
    var images by remember(fragment,archivedImages){mutableStateOf(archivedImages.orEmpty())}
    var immersive by remember{mutableStateOf(false)}
    var paging by remember{mutableStateOf(prefs.getBoolean("screen-paging",false))}
    val latestPaging by rememberUpdatedState(paging)
    var status by remember{mutableStateOf("")}
    var imageJob by remember{mutableStateOf<kotlinx.coroutines.Job?>(null)}
    val web=remember(ctx,docHash){safeReaderView(ctx)}
    val content=remember(fragment,style,images){runCatching{readerPage(fragment,style,images)}.getOrElse{readerPage(plainReaderFragment("阅读内容无法解析","请返回原文或 PDF 核对。"),style)}}
    val hasImages=remember(fragment){Jsoup.parseBodyFragment(fragment).select("img[data-reader-figure],img[data-reader-url],img[src],img[data-src]").isNotEmpty()}
    var ready by remember(web){mutableStateOf(false)}
    DisposableEffect(web){
        var startX=0f;var startY=0f;var multi=false
        web.setOnTouchListener{v,event->
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->{startX=event.x;startY=event.y;multi=false}
                MotionEvent.ACTION_POINTER_DOWN->multi=true
                MotionEvent.ACTION_UP->{
                    val dx=event.x-startX;val dy=event.y-startY
                    if(latestPaging&&!multi&&abs(dx)>72*ctx.resources.displayMetrics.density&&abs(dx)>abs(dy)*1.8f){
                        val cancel=MotionEvent.obtain(event);cancel.action=MotionEvent.ACTION_CANCEL;v.onTouchEvent(cancel);cancel.recycle()
                        web.smoothScreenStep(if(dx<0)1 else -1);return@setOnTouchListener true
                    }
                }
            };false
        }
        web.setOnScrollChangeListener{_,_,_,_,_->
            if(ready){progress=readerFraction(web);prefs.edit().putFloat("pos-"+docHash,progress).apply()}
        }
        web.setFindListener{active,count,done->if(done)matches=if(count==0)"无匹配" else (active+1).toString()+"/"+count}
        onDispose{
            if(ready)prefs.edit().putFloat("pos-"+docHash,readerFraction(web)).apply()
            web.setOnTouchListener(null);web.setOnScrollChangeListener(null);web.setFindListener(null);web.stopLoading();web.destroy()
        }
    }
    LaunchedEffect(web,content){
        val saved=progress;ready=false
        web.webViewClient=object:WebViewClient(){
            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean{
                val u=request.url
                return !(u.scheme=="https"&&u.host=="reader.invalid"&&u.path=="/"&&!u.fragment.isNullOrBlank())
            }
            override fun onPageFinished(view:WebView,url:String){
                view.postDelayed({if(view.isAttachedToWindow){restoreReaderFraction(view,saved);ready=true}},140)
            }
        }
        web.loadDataWithBaseURL(READER_ORIGIN,content,"text/html","UTF-8",null)
    }
    fun change(next:ReaderStyle){style=next;saveStyle(ctx,next)}
    fun immersiveToggle(){immersive=!immersive;settingsOpen=false;findOpen=false;onImmersiveChange(immersive)}
    Column(modifier){
        if(!immersive)Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.CenterVertically){
            TextButton({settingsOpen=!settingsOpen}){Text("Aa 设置")}
            TextButton({findOpen=!findOpen}){Text("搜索")}
            TextButton({
                runCatching{(ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager).print("SmartHemodialysis 文献",web.createPrintDocumentAdapter("医学资料"),null)}
                    .onFailure{status="无法打开系统打印；请检查打印服务"}
            },enabled=ready){Text("导出PDF")}
            Label((progress*100).toInt().toString()+"%",12,Muted,modifier=Modifier.weight(1f))
        }
        if(!immersive)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            TextButton({paging=!paging;prefs.edit().putBoolean("screen-paging",paging).apply()}){Text(if(paging)"左右按屏翻页" else "上下滚动")}
            TextButton({immersiveToggle()}){Text("沉浸阅读")}
        }
        if(!immersive&&settingsOpen){
            Column(Modifier.fillMaxWidth().heightIn(max=260.dp).verticalScroll(rememberScrollState()).padding(12.dp)){
                Label("字号 "+style.size,14,Ink,true)
                Slider(style.size.toFloat(),{change(style.copy(size=it.toInt()))},valueRange=12f..28f,steps=15)
                Choices(listOf("白色","浅蓝","护眼","米黄","夜间"),style.theme){change(style.copy(theme=it))}
                Choices(listOf("默认","衬线","等宽"),style.font){change(style.copy(font=it))}
                Choices(listOf("紧凑","舒适","宽松"),style.spacing){change(style.copy(spacing=it))}
                Label("页边距",13,Muted)
                Slider(style.margin.toFloat(),{change(style.copy(margin=it.toInt()))},valueRange=6f..32f)
            }
        }
        if(!immersive&&findOpen){
            Field("正文关键词",query){query=it;web.findAllAsync(it)}
            Row(verticalAlignment=Alignment.CenterVertically){
                TextButton({web.findNext(false)}){Text("上一个")}
                TextButton({web.findNext(true)}){Text("下一个")}
                Label(matches,12,Muted)
                TextButton({query="";web.clearMatches();findOpen=false}){Text("关闭")}
            }
        }
        if(!immersive&&hasImages&&archivedImages==null){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={
                    val original=fragment
                    imageJob=scope.launch{
                        try{status="下载公开图像资源";images=loadReaderImages(original,pmcid);status="已加载 "+images.size+" 张；其余图像请核对原网页/PDF"}
                        catch(e:CancellationException){throw e}
                        catch(e:Exception){status="图片未能完整加载，请查看原文"}
                        finally{imageJob=null}
                    }
                },enabled=imageJob==null){Text("加载原文图片")}
                if(imageJob!=null)TextButton({imageJob?.cancel()}){Text("取消")}
            }
        }
        if(!immersive&&status.isNotBlank())Label(status,12,Muted)
        Box(Modifier.fillMaxWidth().weight(1f)){
            key(web){AndroidView(factory={web},modifier=Modifier.fillMaxSize())}
            if(immersive)SmallFloatingActionButton(onClick={immersiveToggle()},modifier=Modifier.align(Alignment.TopEnd).padding(8.dp)){Text("退出")}
        }
        if(paging)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
            TextButton({web.smoothScreenStep(-1)}){Text("上一屏")};Label((progress*100).toInt().toString()+"%",12,Muted);TextButton({web.smoothScreenStep(1)}){Text("下一屏")}
        }
        if(!immersive)Slider(progress,{f->progress=f;restoreReaderFraction(web,f)},modifier=Modifier.fillMaxWidth().padding(horizontal=12.dp))
    }
}
@Composable fun UnifiedReaderDialog(title:String,fragment:String,documentKey:String,onDismiss:()->Unit,pmcid:String="",archivedImages:Map<String,String>?=null){
    var immersive by remember{mutableStateOf(false)}
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize(),color=Paper){
            Column(Modifier.fillMaxSize().safeDrawingPadding()){
                if(!immersive)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭")}
                    Label(title,15,Ink,true,Modifier.weight(1f),lines=1)
                }
                HorizontalDivider()
                ReaderPanel(fragment,documentKey,Modifier.weight(1f).fillMaxWidth(),pmcid,archivedImages){immersive=it}
            }
        }
    }
}

/** Horizontal gestures advance one readable screen with a small overlap, without rewriting medical tables. */
private fun WebView.smoothScreenStep(direction:Int){
    val overlap=(resources.displayMetrics.density*32).toInt()
    scrollBy(0,direction*(height-overlap).coerceAtLeast(1))
}
