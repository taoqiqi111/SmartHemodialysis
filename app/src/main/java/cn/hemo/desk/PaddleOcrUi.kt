package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable fun PaddleOcrSettings(){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var installed by remember{mutableStateOf(false)}
    var working by remember{mutableStateOf(false)}
    var progress by remember{mutableStateOf("")}
    var status by remember{mutableStateOf("正在检查模型…")}
    var selfTest by remember{mutableStateOf("")}
    LaunchedEffect(Unit){
        installed=withContext(Dispatchers.IO){PaddleOcrModels.isInstalled(ctx)}
        status=if(installed)"PP-OCRv6-small 模型已安装并通过 SHA-256 校验" else "尚未下载 OCR 模型"
    }
    CardArea{
        Label("PaddleOCR PP-OCRv6-small",18,bold=true)
        Label("ONNX Runtime Android + OpenCV；中文检测与识别在本机运行。",14,Muted)
        Label("模型体积约31.2MB，首次下载一次。下载后无需联网即可进行图片 OCR。",13,Muted)
        Label("患者图片和识别文字不会上传到模型下载服务器。模型来源为 PaddlePaddle 官方 Hugging Face 仓库，下载后逐文件校验 SHA-256。",13,Muted)
        Label(if(installed)"模型状态：已安装" else "模型状态：未安装",14,if(installed)Ocean else Peach,true)
        if(progress.isNotBlank())Label(progress,13,Ocean)
        if(working)LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(onClick={
            working=true;progress="";status="";selfTest=""
            scope.launch{
                try{
                    PaddleOcrRuntime.preload(ctx){progress=it}
                    installed=true;status="OCR 模型下载、完整性校验及运行时初始化成功"
                }catch(e:Exception){status="模型准备失败："+(e.message?:e.javaClass.simpleName)}
                finally{working=false}
            }
        },enabled=!working,modifier=Modifier.fillMaxWidth()){Text(if(installed)"重新校验并加载模型" else "下载并安装 OCR 模型")}
        OutlinedButton(onClick={
            working=true;progress="";selfTest=""
            scope.launch{
                try{
                    selfTest=PaddleOcrRuntime.syntheticSelfTest(ctx){progress=it}
                    installed=true;status="PaddleOCR 自检通过"
                }catch(e:Exception){status="自检失败："+(e.message?:e.javaClass.simpleName)}
                finally{working=false}
            }
        },enabled=!working,modifier=Modifier.fillMaxWidth()){Text("运行本机合成 OCR 自检")}
        if(selfTest.isNotBlank())Selection(selfTest)
        if(status.isNotBlank())Label(status,14,Ocean)
        OutlinedButton(onClick={
            working=true;progress="正在清除模型…"
            scope.launch{
                try{PaddleOcrRuntime.clear(ctx);installed=false;status="模型已清除"}
                catch(e:Exception){status="清除失败："+(e.message?:e.javaClass.simpleName)}
                finally{working=false;progress=""}
            }
        },enabled=!working&&installed,modifier=Modifier.fillMaxWidth()){Text("清除已下载模型")}
    }
}
