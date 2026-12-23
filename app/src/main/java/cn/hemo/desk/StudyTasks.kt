package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

val studyTasks=listOf("图片识别测试","文献整理测试","鉴别诊断测试","用药审核测试","复查计划测试","独立复核测试")
fun studyPrompt(task:String)=when(task){
    "文献整理测试"->"合成测试材料：文章讨论血液净化中的弥散、对流与吸附。只提取明确出现的主题，列出资料缺口，不生成文献或治疗效果。"
    "用药审核测试"->"虚拟教学场景：血液透析患者拟新增阿托伐他汀，报告ALT升高，其他资料未知。列出应核查的说明书章节、病史、单位和资料缺口，不开处方。"
    "复查计划测试"->"虚拟教学场景：医生决定评估降PTH药物。列出需核查的疗效和安全监测指标、说明书来源和缺失资料。不要编造时间或处方。"
    "独立复核测试"->"独立审核虚拟透析腹痛教学场景，列出可能遗漏的危险病因、关键资料和证据核验步骤。"
    else->syntheticStudyPrompt()
}
fun taskChannel(d:Desk,task:String):Channel?{
    val route=d.studyRoutes[task]?:return d.connections[d.activeChannel]
    val cfg=d.connections[route.channel]?:return null
    return cfg.copy(model=route.model.ifBlank{cfg.model})
}
@Composable fun StudyTasks(d:Desk,save:(Desk)->Unit){
    var routes by remember(d.studyRoutes){mutableStateOf(d.studyRoutes)}
    var task by remember{mutableStateOf(studyTasks.first())}
    var result by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var approved by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    (clinicalRouteTasks+studyTasks).forEach{t->
        CardArea{
            Label(t,16,Ink,true)
            val route=routes[t]?:if(t in clinicalRouteTasks)clinicalRoute(d,t)?.let{StudyRoute(it.name,it.channel.model)}?:StudyRoute(d.activeChannel,"") else StudyRoute(d.activeChannel,"")
            Choices(d.connections.keys.toList().ifEmpty{listOf("未配置")},route.channel){if(!busy){routes=routes+(t to StudyRoute(it,""));approved=false}}
            Field("模型 ID（留空用渠道默认值）",route.model){if(!busy){routes=routes+(t to route.copy(model=it));approved=false}}
        }
    }
    Button(onClick={save(d.copy(studyRoutes=routes))},enabled=!busy){Text("保存任务分配")}
    CardArea{
        Label("接口能力测试",16,Ink,true)
        Choices(studyTasks,task){if(!busy){task=it;approved=false;result=""}}
        val cfg=taskChannel(d.copy(studyRoutes=routes),task)
        Label("目标："+(cfg?.base?:"未配置")+" · "+(cfg?.model?:""),13,Muted)
        if(task=="图片识别测试")Label("发送程序生成的合成化验图片，仅测试多模态能力。",13,Muted)
        else SelectionContainer{Label(studyPrompt(task),13)}
        Row{Checkbox(approved,{if(!busy)approved=it});Label("确认发送合成资料，可能产生费用",13)}
        Button(onClick={
            val target=cfg?:return@Button
            busy=true;result=""
            scope.launch{
                try{result=if(task=="图片识别测试")target.syntheticVisionProbe() else target.request(studyPrompt(task))}
                catch(e:CancellationException){throw e}
                catch(e:Exception){result=explain(e)}
                finally{busy=false;approved=false}
            }
        },enabled=!busy&&approved&&cfg!=null&&cfg.base.startsWith("https://",true)&&cfg.model.isNotBlank()){Text(if(busy)"测试中" else "执行测试")}
        if(result.isNotBlank())SelectionContainer{Label(result,14)}
    }
}
