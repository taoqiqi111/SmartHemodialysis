package cn.hemo.desk

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*

private tailrec fun Context.activityOrNull():Activity?=when(this){
    is Activity->this
    is ContextWrapper->baseContext.activityOrNull()
    else->null
}

class MainActivity:ComponentActivity(){
    private val model by viewModels<DeskModel>()
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        SecureDocuments.initialize(applicationContext)
        TranslationArchive.initialize(applicationContext)
        runCatching{android.webkit.WebView.enableSlowWholeDocumentDraw()}
        enableEdgeToEdge()
        // Camera capture uses an app-private temporary file until the result comes back.
        java.io.File(cacheDir,"camera").listFiles()?.filter {
            it.lastModified()<System.currentTimeMillis()-3600000L
        }?.forEach { it.delete() }
        val share=intent.action==Intent.ACTION_SEND
        val incoming=if(share) intent.getStringExtra(Intent.EXTRA_TEXT)?.take(50000).orEmpty() else ""
        @Suppress("DEPRECATION")
        val uri=if(share && intent.type?.startsWith("image/")==true)
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.takeIf{it.scheme=="content" && it.authority!=packageName+".files"} else null
        setContent{
            MaterialTheme(colorScheme=lightColorScheme(primary=Ocean,onPrimary=White,background=Paper,surface=White,onSurface=Ink)){
                val d=model.data
                if(d==null)Box(Modifier.fillMaxSize().background(Paper),contentAlignment=Alignment.Center){
                    if(model.error.isEmpty())CircularProgressIndicator() else Label(model.error)
                }else DeskApp(model,d,incoming,uri)
            }
        }
    }
}
data class Screen(val page:String,val pid:String="",val rid:String="",val mode:String="")
val tabs=listOf("首页","患者","AI 助手","知识库","设置")
val navIcons=listOf(Icons.Outlined.Home,Icons.Outlined.PeopleOutline,Icons.Outlined.AutoAwesome,Icons.Outlined.MenuBook,Icons.Outlined.Settings)
val taskFilters=listOf("复查中心","今日复查","七天内","已逾期","已完成")
@Composable fun DeskApp(vm:DeskModel,d:Desk,share:String,uri:Uri?){
    val ctx=LocalContext.current
    val hostActivity=remember(ctx){ctx.activityOrNull()}
    SideEffect{
        hostActivity?.window?.let{window->
            if(d.appLockEnabled)window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
    var stack by remember{mutableStateOf(if(share.isNotEmpty()||uri!=null)listOf(Screen("知识库"),Screen("资料",mode="分享"))else listOf(Screen("首页")))}
    val s=stack.last()
    val p=d.people.find{it.id==s.pid}
    val rec=d.records.find{it.id==s.rid&&it.owner==s.pid}
    val active=d.people.filterNot{it.archived}
    fun push(page:String,pid:String="",rid:String="",mode:String=""){stack=stack+Screen(page,pid,rid,mode)}
    fun root(page:String){stack=listOf(Screen(page))}
    fun back(){if(stack.size>1)stack=stack.dropLast(1) else root("首页")}
    fun select(person:Patient){push("患者详情",person.id)}
    fun open(r:Record){push("记录详情",r.owner,r.id)}
    fun notify(msg:String){Toast.makeText(ctx,msg,Toast.LENGTH_LONG).show()}
    val reminderPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted)vm.write(d.copy(remindersEnabled=true)){notify("复查通知已启用；通知不显示患者姓名或病情。")}
        else notify("未授予通知权限，复查提醒仍可在应用内查看。")
    }
    fun nav(page:String){
        when(page){
            in tabs->root(page)
            "拍照","相册","用药","复查","症状"->push("选择患者",mode=page)
            else->push(page)
        }
    }
    BackHandler(stack.size>1||s.page!="首页"){if(!vm.busy)back()}
    var reset by remember{mutableStateOf(false)}
    if(vm.error.isNotEmpty())AlertDialog(onDismissRequest={vm.error=""},text={Text(vm.error)},confirmButton={TextButton({vm.error=""}){Text("关闭")}})
    if(reset)AlertDialog(onDismissRequest={reset=false},title={Text("清空全部演示记录？")},text={Text("本机档案、图片、API 配置与知识库将一并清空，无法撤销。")},confirmButton={TextButton({reset=false;vm.write(Desk(),reset=true){root("首页")}}){Text("清空")}},dismissButton={TextButton({reset=false}){Text("取消")}})
    val overlayState=remember{FullScreenOverlayState()}
    CompositionLocalProvider(LocalFullScreenOverlay provides overlayState){
    Box(Modifier.fillMaxSize()){
    Scaffold(containerColor=Paper,topBar={
        if(stack.size==1 && s.page!="首页"){
            Spacer(Modifier.fillMaxWidth().background(Paper).statusBarsPadding())
        }else{
            Row(Modifier.fillMaxWidth().background(Paper).statusBarsPadding().padding(start=if(stack.size==1)20.dp else 4.dp,end=18.dp).heightIn(min=54.dp),
                verticalAlignment=Alignment.CenterVertically){
                if(stack.size>1)IconButton({back()}){Icon(Icons.Outlined.ChevronLeft,"返回",tint=Ink)}
                else{Icon(Icons.Outlined.WaterDrop,null,tint=Teal);Spacer(Modifier.width(6.dp))}
                Label(when(s.page){"首页"->"SmartHemodialysis";"记录详情"->rec?.kind?:"详情";else->s.page},if(s.page=="首页")17 else 19,Ink,true,Modifier.weight(1f))
            }
        }
    },bottomBar={
        if(stack.size==1)NavigationBar(containerColor=White,tonalElevation=0.dp){
            tabs.forEachIndexed{i,t->NavigationBarItem(selected=s.page==t,onClick={root(t)},icon={Icon(navIcons[i],null)},
                label={Text(t,fontSize=12.sp,maxLines=1)},colors=NavigationBarItemDefaults.colors(selectedIconColor=Ocean,indicatorColor=Color(0xFFE0EDF6),selectedTextColor=Ocean,unselectedIconColor=Muted))}
        }
    }){insets->
        key(s){
            Column(Modifier.padding(insets).imePadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=8.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)){
                if(p!=null&&s.page!="患者详情")Label(p.name+"   ·   "+p.code,15,Ocean,true)
                when(s.page){
                    "首页"->Dashboard(d,::nav,::select,::open){
                        if(d.people.isEmpty()){val sample=example();vm.write(sample.copy(records=sample.records+d.records))}
                        else root("患者")
                    }
                    "患者","选择患者"->{
                        var search by remember{mutableStateOf("")}
                        var archive by remember{mutableStateOf(false)}
                        if(s.mode.isNotEmpty())Label("选择档案后继续"+s.mode,16,bold=true)
                        Field("搜索姓名、编号或班次",search){search=it}
                        if(s.page=="患者")Choices(listOf("使用中","已归档"),if(archive)"已归档" else "使用中"){archive=it=="已归档"}
                        ButtonBar("新建档案",Icons.Outlined.PersonAdd){push("新建档案")}
                        if(s.page=="患者"&&!archive){
                            OutlinedButton({push("批量导入患者")}){Text("批量导入患者")}
                            OutlinedButton({push("随访表导入")}){Text("导入随访表（前8行、全部日期）")}
                            OutlinedButton({push("化验",mode="自动匹配")}){Text("识别化验单并匹配患者")}
                        }
                        val found=d.people.filter{it.archived==archive&&(it.name+it.code+it.schedule+it.hospitalIdentities.joinToString(" "){h->h.hospital+" "+h.patientNumber}).contains(search,true)}
                        var visible by remember(search,archive){mutableIntStateOf(40)}
                        if(found.isEmpty())Empty("未找到对应档案。")
                        else CardArea{found.take(visible).forEach{a->PersonRow(a){
                            if(archive)push("编辑档案",a.id)
                            else if(s.mode.isEmpty())select(a)
                            else push(if(s.mode=="拍照"||s.mode=="相册")"化验" else s.mode,a.id,mode=s.mode)
                        }}}
                        if(found.size>visible)OutlinedButton({visible+=40}){Text("加载更多（"+visible+" / "+found.size+"）")}
                    }
                    "批量导入患者"->BatchPatientImport(d){next->vm.write(next){notify("选中患者已建档");root("患者")}}
                    "随访表导入"->FollowUpTableImport(d){next->vm.write(next){notify("已保存所选患者及全部日期随访");root("患者")}}
                    "新建档案","编辑档案"->PatientForm(p,collect={recItem->vm.write(d.save(recItem)){notify("已加入知识库")}}){a->
                        runCatching{d.upsert(a)}.onSuccess{vm.write(it){
                            if(a.archived)root("患者")else if(stack.dropLast(1).last().page=="选择患者")back()
                            else stack=listOf(Screen("患者"),Screen("患者详情",a.id))
                        }}.onFailure{notify(it.message.orEmpty())}
                    }
                    "患者详情"->if(p!=null)Details(p,d.forPerson(p.id),{page->push(page,p.id)},::open)
                    "患者循证工作台"->if(p!=null)ClinicalReview(d,p,::open,{push("接口配置")},{r->runCatching{d.save(r)}.onSuccess{vm.write(it){notify("患者分析/审核记录已保存")}}.onFailure{notify(it.message.orEmpty())}},{push("任务模型配置")})
                    "智能用药审核"->if(p!=null){
                        ButtonBar("公共药品数据中心",Icons.Outlined.Medication){push("公共药品数据库")}
                        P1PatientPanel(d,p,::open)
                        MedicationReviewPage(p,d.forPerson(p.id),d.records.filter{it.kind=="资料"&&it.owner.isBlank()})
                    }
                    "药品名称映射"->MappingCenter(d.drugMappings){rows->vm.write(d.copy(drugMappings=rows)){notify("药品映射已保存")}}
                    "公共药品数据库"->{P1RuleRegistry(d,::open){r->runCatching{d.save(r)}.onSuccess{next->vm.write(next){notify("人工审核规则已归档")}}.onFailure{notify(it.message.orEmpty())}};DrugDatabaseScreen{r->runCatching{d.save(r)}.onSuccess{new->vm.write(new){notify("已收藏待审核标签")}}.onFailure{notify(it.message.orEmpty())}}}
                    "记录详情"->if(rec!=null)RecordDetail(vm,rec,{push(rec.kind,rec.owner,rec.id)},{change->
                        runCatching{d.save(change)}.onSuccess{vm.write(it){back()}}.onFailure{notify(it.message.orEmpty())}
                    })
                    in kinds,"资料"->RecordForm(s.page,s.pid,rec,s.mode,if(s.mode=="分享")share else "",uri,
                        patientRecords=if(s.pid.isNotBlank()) d.forPerson(s.pid) else emptyList(),
                        selectedPatient=p,allPatients=d.people,libraryRecords=d.records.filter{it.kind=="资料"&&it.owner.isBlank()},drugMappings=d.drugMappings,
                        collect={recItem->vm.write(d.save(recItem)){notify("已加入知识库")}}
                    ){r,pics,extras->
                        runCatching{
                            var updated=d.save(r)
                            extras.forEach{extra->updated=updated.save(extra)}
                            updated
                        }.onSuccess{new->vm.write(new,pics){
                            notify(if(extras.isNotEmpty())"已保存并添加 ${extras.size} 项复查" else "已保存在本机")
                            stack=if(r.kind=="资料")listOf(Screen("知识库"),Screen("记录详情","",r.id))
                                else listOf(Screen("患者"),Screen("患者详情",r.owner))
                        }}.onFailure{notify(it.message?:"核对记录后重试")}
                    }
                    "临床计算器"->CalculatorScreen()
                    "透析质量与随访"->CareCohort(d,::select)
                    "风险筛查"->RiskScreeningScreen(d,::select)
                    in taskFilters->{
                        var filter by remember{mutableStateOf(s.page)}
                        Choices(taskFilters,filter){filter=it}
                        val records=d.records.filter{r->r.kind=="复查"&&active.any{it.id==r.owner}&&when(filter){
                            "已完成"->r.done
                            "今日复查"->!r.done&&r.date==today()
                            "七天内"->!r.done&&r.date>=today()&&r.date<=java.time.LocalDate.now().plusDays(6).toString()
                            "已逾期"->!r.done&&r.date<today()
                            else->!r.done
                        }}.sortedBy{it.date}
                        if(records.isEmpty())Empty("该范围内暂无复查记录。")
                        else CardArea{records.forEach{r->TaskRow(d,r){open(r)}}}
                        ButtonBar("添加复查",Icons.Outlined.Add){nav("复查")}
                    }
                    "AI 助手"->OnlinePage(d,vm.onlineSession,{push("接口配置")}){record->vm.write(d.save(record)){notify("已收藏到知识库")}}
                    "接口配置"->ChannelSetup(d){new->vm.write(new){notify("配置已更新");back()}}
                    "任务模型配置"->StudyTasks(d){new->vm.write(new){notify("任务配置已保存")}}
                    "公开文献语义检索"->{P1RagPanel(d,::open,{push("接口配置")}){r->runCatching{d.save(r)}.onSuccess{vm.write(it){notify("循证学习记录已归档")}}.onFailure{notify(it.message.orEmpty())}};PublicRetrieval(d,::open)}
                    "加密备份"->BackupScreen(vm,d)
                    "OCR 模型"->PaddleOcrSettings()
                    "本机操作记录"->{
                        val history by produceState<List<LocalAuditEvent>?>(null,d){value=runCatching{vm.auditHistory()}.getOrNull()}
                        Label("最近50条本机变更摘要；完整历史随加密备份保存。不是正式临床审计。",13,Muted)
                        history?.let{events->
                            if(events.isEmpty())Empty("暂无操作记录")
                            events.forEach{event->CardArea{
                                Label(event.action+" · "+event.at,14,bold=true)
                                Label("档案 新增 "+event.patientsAdded+" / 修改 "+event.patientsChanged+" / 移除 "+event.patientsRemoved,13,Muted)
                                Label("记录 新增 "+event.recordsAdded+" / 修改 "+event.recordsChanged+" / 移除 "+event.recordsRemoved,13,Muted)
                                val pf=event.patientFieldChanges.values.flatten().distinct().joinToString("、")
                                val rf=event.recordFieldChanges.values.flatten().distinct().joinToString("、")
                                if(pf.isNotBlank())Label("档案变更："+pf,12,Muted)
                                if(rf.isNotBlank())Label("记录变更："+rf,12,Muted)
                                if(event.configurationChanged)Label("接口或应用配置发生变更",12,Muted)
                            }}
                        }?:Label("正在读取或无法读取操作记录",13,Muted)
                    }
                    "化验指标数据库"->TextbookLabCatalog()
                    "知识库"->{
                        val kbTools=listOf(
                            Triple("化验参考库","化验指标数据库",Icons.Outlined.Biotech to Ocean),
                            Triple("公共药品库","公共药品数据库",Icons.Outlined.Medication to Teal),
                            Triple("药品名映射","药品名称映射",Icons.Outlined.SwapHoriz to Peach),
                            Triple("文献语义检索","公开文献语义检索",Icons.Outlined.Search to Ocean)
                        )
                        CardArea{
                            kbTools.chunked(2).forEach{pair->
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    pair.forEach{(label,dest,style)->
                                        Row(
                                            Modifier.weight(1f).background(Paper,androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).clickable{push(dest)}.padding(horizontal=10.dp,vertical=10.dp),
                                            verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(8.dp)
                                        ){
                                            Glyph(style.first,style.second,34)
                                            Label(label,13,Ink,true,Modifier.weight(1f),lines=1)
                                        }
                                    }
                                }
                            }
                        }
                        ButtonBar("导入截图、PDF、Word 或文字",Icons.Outlined.Add){push("资料")}
                        var q by remember{mutableStateOf("")}
                        Field("搜索原文、标题与标签，空格分词",q){q=it}
                        var group by remember{mutableStateOf("全部")}
                        Choices(listOf("全部")+bookGroups,group){group=it}
                        val books=excerpts(d.records,q).filter{group=="全部"||it.group==group}
                        if(q.isNotBlank()){
                            Group("相关原文片段")
                            EvidenceResults(remember(d.records,q,group){findEvidence(d.records.filter{group=="全部"||it.group==group},q,6)},::open)
                            Group("匹配资料")
                        }
                        if(books.isEmpty())Empty("暂无匹配资料。支持通过系统分享导入单张图片或文字。")
                        books.forEach{r->CardArea{
                            Pill(r.group)
                            Item(r.title,if(r.pdfFile.isNotBlank())"PDF · ${r.documentInfo.completeness.ifBlank{"点击打开阅读"}}" else r.notes.ifBlank{r.source},if(r.pdfFile.isNotBlank())Icons.Outlined.PictureAsPdf else Icons.Outlined.Article){open(r)}
                            if(r.tags.isNotBlank())Label(r.tags,13,Ocean)
                        }}
                    }
                    "设置"->{
                        CardArea{
                            Item("AI 接口配置",d.connections[d.activeChannel]?.let{d.activeChannel+" · "+it.model}?:"尚未配置 · 可使用 Europe PMC",Icons.Outlined.Settings){push("接口配置")}
                            Item("任务模型配置","任务独立渠道及模型 · 合成资料测试",Icons.Outlined.Settings){push("任务模型配置")}
                        }
                        CardArea{
                            Label("本机数据",17,bold=true)
                            Label("${d.people.size} 份档案  ·  ${d.records.size} 条记录")
                            Label("本地保存，设备密钥加密。支持手动密码加密备份，无云同步。",14,Muted)
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                                Column(Modifier.weight(1f)){Label("应用访问锁",15,Ink,true);Label("使用系统锁屏凭据；离开应用后重新验证。",12,Muted)}
                                val keyguard=ctx.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                                Switch(checked=d.appLockEnabled,onCheckedChange={enabled->
                                    if(enabled&&!keyguard.isDeviceSecure)notify("请先在 Android 系统设置中设置 PIN、密码或图案锁屏。")
                                    else vm.write(d.copy(appLockEnabled=enabled)){notify(if(enabled)"应用访问锁已启用" else "应用访问锁已关闭")}
                                })
                            }
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                                Column(Modifier.weight(1f)){Label("复查通知提醒",15,Ink,true);Label("每日提醒有待处理项目；通知不含患者姓名和具体项目。",12,Muted)}
                                Switch(checked=d.remindersEnabled,onCheckedChange={enabled->
                                    if(enabled)reminderPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    else vm.write(d.copy(remindersEnabled=false)){notify("复查通知已关闭")}
                                })
                            }
                            Item("加密备份与恢复","密码保护 · 不包含API密钥",Icons.Outlined.FolderOpen){push("加密备份")}
                            Item("本机操作记录","最近50条摘要；完整历史随备份保存",Icons.Outlined.Description){push("本机操作记录")}
                            Item("清空全部演示数据","包括 API 密钥和知识资料",Icons.Outlined.DeleteOutline,Peach){reset=true}
                        }
                        CardArea{
                            Label("功能状态",17,bold=true)
                            Item("PaddleOCR 模型管理","PP-OCRv6-small · 首次下载约31MB",Icons.Outlined.DocumentScanner){push("OCR 模型")}
                            Label("中文图片识别 · PaddleOCR / ONNX Runtime / OpenCV；ML Kit 备用")
                            Label("Europe PMC 可联网检索并阅读开放获取全文。配置 API 后可在线问答。自动审方、危急值监测与系统通知尚未启用。",14,Muted)
                        }
                    }
                }
            }
        }
    }
    overlayState.entries.forEach{entry->
        key(entry.id){
            BackHandler{entry.onDismiss()}
            Surface(Modifier.fillMaxSize(),color=entry.color()){
                Column(Modifier.fillMaxSize().safeDrawingPadding().clipToBounds()){
                    entry.content()
                }
            }
        }
    }
    }
    DeviceCredentialGate(d.appLockEnabled){vm.write(d.copy(appLockEnabled=false)){notify("系统锁屏凭据不可用，应用访问锁已关闭。")}}
    }
    if(vm.busy)androidx.compose.ui.window.Dialog(onDismissRequest={}){CircularProgressIndicator()}
}
