package cn.hemo.desk

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable fun DeviceCredentialGate(enabled:Boolean,onDisable:()->Unit){
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    var unlocked by remember(enabled){mutableStateOf(!enabled)}
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        if(result.resultCode==Activity.RESULT_OK)unlocked=true
    }
    DisposableEffect(owner,enabled){
        val observer=LifecycleEventObserver{_,event->
            if(enabled&&event==Lifecycle.Event.ON_STOP)unlocked=false
        }
        owner.lifecycle.addObserver(observer)
        onDispose{owner.lifecycle.removeObserver(observer)}
    }
    if(!enabled||unlocked)return
    val keyguard=context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    Box(Modifier.fillMaxSize().zIndex(1000f).background(Paper),contentAlignment=Alignment.Center){
        Column(Modifier.fillMaxWidth().padding(28.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
            Label("SmartHemodialysis 已锁定",22,Ink,true)
            Label("请使用本机系统 PIN、密码或图案验证后继续。",14,Muted)
            Button(onClick={
                if(!keyguard.isDeviceSecure){
                    Toast.makeText(context,"设备系统锁屏凭据已取消，应用访问锁将关闭。",Toast.LENGTH_LONG).show()
                    onDisable();unlocked=true
                }else{
                    val intent:Intent?=keyguard.createConfirmDeviceCredentialIntent("解锁 SmartHemodialysis","请验证系统锁屏凭据")
                    if(intent==null){onDisable();unlocked=true}
                    else launcher.launch(intent)
                }
            }){Label("使用系统锁屏解锁",15,androidx.compose.ui.graphics.Color.White,true)}
        }
    }
}
