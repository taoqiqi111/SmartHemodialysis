package cn.hemo.desk

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File

val kinds=listOf("化验","用药","复查","症状","透析","血管通路","透析处方","通路","宣教")
val medGroups=listOf("贫血","钙磷","血压","心血管","血糖","透析相关","其他")
val bookGroups=listOf("公众号","文献","指南","说明书","临床经验","笔记")
@Composable fun PatientForm(p:Patient?,collect:((Record)->Unit)?=null,save:(Patient)->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var draft by remember(p?.id){mutableStateOf(p?:Patient(code="HD-"+uid().take(8).uppercase(),name=""))}
    var row by remember(p?.id){mutableStateOf(p?.reviews?.firstOrNull()?:DialysisReview())}
    var pages by remember(p?.id){mutableStateOf(emptyList<Page>())}
    var progress by remember(p?.id){mutableStateOf("")}
    var notice by remember(p?.id){mutableStateOf("")}
    var filePath by rememberSaveable(p?.id){mutableStateOf("")}
    var worker by remember{mutableStateOf<Job?>(null)}
    var linkHospital by remember(p?.id){mutableStateOf("")}
    var linkNumber by remember(p?.id){mutableStateOf("")}
    var linkConfirmed by remember(p?.id){mutableStateOf(false)}
    var showAccessGuide by remember{mutableStateOf(false)}
    var accessLitQuery by remember{mutableStateOf<String?>(null)}
    fun load(uris:List<Uri>){
        if(uris.isEmpty())return
        if(uris.size>6){notice="每次最多选择 6 张图片";return}
        worker=scope.launch{
            notice=""
            try{
                val result=uris.mapIndexed{i,u->
                    progress="正在本机识别  ${i+1} / ${uris.size}"
                    scan(ctx,u,onProgress={message->progress=message})
                }
                pages=result
                val raw=combinePages(pages.map{it.raw})
                val parsed=parsePatientInfo(raw,draft,row)
                draft=parsed.patient
                row=parsed.review
                val err=result.map{it.error}.filter{it.isNotEmpty()}.distinct().joinToString("。")
                notice=when{
                    err.isNotBlank()&&parsed.matchedCount==0->err
                    parsed.matchedCount>0->"已识别并填入 ${parsed.matchedCount} 项，请核对后保存"
                    else->"未匹配到档案字段，可展开识别文字对照录入"
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){notice="图片读取失败：${e.message?.take(60)?:"请重新选择可访问的图片"}"}
            finally{
                progress=""
                if(filePath.isNotBlank()){runCatching{File(filePath).delete()};filePath=""}
            }
        }
    }
    val cam=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        if(filePath.isNotBlank()){
            val f=File(filePath)
            if(ok&&f.exists()) load(listOf(FileProvider.getUriForFile(ctx,ctx.packageName+".files",f)))
            else {runCatching{f.delete()};filePath=""}
        }
    }
    val album=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){load(it)}
    fun shoot(){
        runCatching{
            val f=File.createTempFile("profile_scan",".jpg",File(ctx.cacheDir,"camera").apply{mkdirs()})
            filePath=f.absolutePath
            cam.launch(FileProvider.getUriForFile(ctx,ctx.packageName+".files",f))
        }.onFailure{notice="无法打开相机：${it.message?.take(40)?:"可从相册选择"}"}
    }
    CardArea{
        Label("拍照识别导入",16,bold=true)
        if(progress.isEmpty()){
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                OutlinedButton({shoot()}){
                    Icon(Icons.Outlined.PhotoCamera,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("拍照识别")
                }
                OutlinedButton({album.launch(arrayOf("image/*"))}){
                    Icon(Icons.Outlined.PhotoLibrary,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("相册导入")
                }
            }
        }else{
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton({worker?.cancel()}){Text("$progress  ·  取消")}
        }
        if(notice.isNotBlank())Label(notice,13,Ocean)
        pages.forEach{pg->
            Picture(pg.bytes)
            Selection(pg.raw)
        }
    }
    CardArea{
        Label("基本信息",18,bold=true)
        Field("姓名",draft.name){draft=draft.copy(name=it)}
        Label("本机档案编号："+draft.code,13,Muted)
        Label("性别",14,Muted)
        Choices(listOf("男","女","未填"),draft.sex.ifBlank{"未填"}){draft=draft.copy(sex=if(it=="未填") "" else it)}
        Field("年龄（岁）",draft.age){draft=draft.copy(age=it.trim())}
        DateField("首次透析时间",draft.firstDate){draft=draft.copy(firstDate=it)}
        if(draft.firstDate.isNotBlank()) TextButton({draft=draft.copy(firstDate="")}){Text("清除首次透析时间")}
        if(draft.schedule.isNotBlank()||!p?.schedule.isNullOrBlank()) Field("透析班次",draft.schedule){draft=draft.copy(schedule=it)}
        Field("背景与备注",draft.history,true){draft=draft.copy(history=it)}
    }
    CardArea{
        Label("医院患者标识",18,bold=true)
        Label("同一患者可登记多个医院编号。医院需填写完整名称及院区，不能使用样本编号。",13,Muted)
        draft.hospitalIdentities.forEachIndexed{i,link->
            Label(link.hospital+" · "+link.patientNumber,14,Ocean)
            TextButton({draft=draft.copy(hospitalIdentities=draft.hospitalIdentities.filterIndexed{j,_->j!=i})}){Text("移除此关联（保存后生效）")}
        }
        Field("医院完整名称（含院区）",linkHospital){linkHospital=it;linkConfirmed=false}
        Field("医院患者 ID",linkNumber){linkNumber=it;linkConfirmed=false}
        Row(verticalAlignment=Alignment.CenterVertically){
            Checkbox(linkConfirmed,{linkConfirmed=it})
            Text("已核对医院及患者 ID 原始凭证")
        }
        OutlinedButton({
            val link=HospitalIdentity(linkHospital.trim(),linkNumber.trim())
            val next=draft.copy(hospitalIdentities=draft.hospitalIdentities+link)
            runCatching{validateHospitalIdentities(listOf(next))}.onSuccess{
                draft=next;linkHospital="";linkNumber="";linkConfirmed=false
            }.onFailure{notice=it.message.orEmpty()}
        },enabled=linkConfirmed&&linkHospital.isNotBlank()&&linkNumber.isNotBlank()){Text("添加医院关联")}
        Label("添加后请保存档案；重复医院编号会在保存时拦截。",13,Muted)
    }
    CardArea{
        Label("长期临床记忆（人工核对）",18,bold=true)
        val c=draft.clinical
        Field("原发病",c.primaryDisease,true){draft=draft.copy(clinical=c.copy(primaryDisease=it))}
        Field("合并症",c.comorbidities,true){draft=draft.copy(clinical=c.copy(comorbidities=it))}
        Field("过敏史",c.allergies,true){draft=draft.copy(clinical=c.copy(allergies=it))}
        Field("药物不耐受",c.intolerance,true){draft=draft.copy(clinical=c.copy(intolerance=it))}
        Field("既往治疗反应",c.priorTreatment,true){draft=draft.copy(clinical=c.copy(priorTreatment=it))}
        Field("住院及重要病史",c.hospitalHistory,true){draft=draft.copy(clinical=c.copy(hospitalHistory=it))}
        Field("残余尿量（注明时间、单位）",c.residualUrine){draft=draft.copy(clinical=c.copy(residualUrine=it))}
        Field("已确认临床事实（注明来源日期）",c.confirmedNotes,true){draft=draft.copy(clinical=c.copy(confirmedNotes=it))}
    }
    CardArea{
        Label("透析记录",18,bold=true)
        DateField("日期",row.date){date->
            row=draft.reviews.find{it.date==date}?:row.copy(date=date)
        }
        Label(if(draft.reviews.any{it.date==row.date}) "保存将更新这一天的记录。选择新日期可沿用当前内容。" else "保存将新增这一天的记录。",13,Muted)
        Field("血管通路",row.access){row=row.copy(access=it)}
        Choices(vascularAccessQuickChoices,row.access){row=row.copy(access=it)}
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton({showAccessGuide=true}){
                Icon(Icons.Outlined.MenuBook,null,Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("主流通路指南")
            }
            OutlinedButton({
                val q=when{
                    row.access.contains("AVG",true)||row.access.contains("人工血管")->"arteriovenous graft hemodialysis"
                    row.access.contains("TCC",true)||row.access.contains("长期导管")->"tunneled cuffed hemodialysis catheter"
                    row.access.contains("NCC",true)||row.access.contains("临时导管")->"non-tunneled central venous catheter hemodialysis"
                    else->"hemodialysis vascular access arteriovenous fistula"
                }
                accessLitQuery=q
            }){
                Icon(Icons.Outlined.Search,null,Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("检索通路文献")
            }
        }
        Field("临床表现/体征（水肿、积液）",row.signs,true){row=row.copy(signs=it)}
    }
    if(showAccessGuide) VascularAccessGuideDialog(
        onDismiss={showAccessGuide=false},
        onSelect={row=row.copy(access=it)},
        onSearchLit={showAccessGuide=false;accessLitQuery=it}
    )
    if(accessLitQuery!=null) LiteratureSearchDialog(
        title="血管通路文献（Europe PMC）",
        initialQuery=accessLitQuery!!,
        onDismiss={accessLitQuery=null},
        onCollect=collect
    )
    CardArea{
        Label("实际透析频率",18,bold=true)
        Label("请注明周期，例如 2 次/周",13,Muted)
        Field("HD 频率",row.hd){row=row.copy(hd=it)}
        Field("HDF 频率",row.hdf){row=row.copy(hdf=it)}
        Field("HP 频率",row.hp){row=row.copy(hp=it)}
        Label("透析器型号",18,bold=true)
        Field("HD 型号",row.hdModel){row=row.copy(hdModel=it)}
        Field("HDF 型号",row.hdfModel){row=row.copy(hdfModel=it)}
        Field("抗凝剂",row.anticoagulant){row=row.copy(anticoagulant=it)}
        Field("干体重（kg）",row.dryKg){row=row.copy(dryKg=it.trim())}
    }
    ButtonBar("保存档案",Icons.Outlined.Check){
        if(linkHospital.isNotBlank()||linkNumber.isNotBlank())android.widget.Toast.makeText(ctx,"请先添加或清空尚未登记的医院关联",android.widget.Toast.LENGTH_LONG).show()
        else save(draft.copy(name=draft.name.trim()).withReview(row))
    }
    if(p!=null)OutlinedButton({save(p.copy(archived=!p.archived))}){Text(if(p.archived)"恢复档案" else "归档，保留历史记录")}
}
@Composable fun Picture(bytes:ByteArray){
    val bitmap by produceState<android.graphics.Bitmap?>(null,bytes){
        value=withContext(Dispatchers.Default){BitmapFactory.decodeByteArray(bytes,0,bytes.size)}
    }
    var large by remember{mutableStateOf(false)}
    bitmap?.let{b->
        Label(if(large)"点图片缩小，可横向拖动" else "点图片放大核对",13,Ocean)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
            Image(b.asImageBitmap(),"来源图片",Modifier.width(if(large)720.dp else 290.dp).aspectRatio(b.width.toFloat()/b.height).clickable{large=!large})
        }
    }
}
@Composable fun RecordForm(
    kind:String,owner:String,existing:Record?,mode:String,sharedText:String,sharedUri:Uri?,
    patientRecords:List<Record> = emptyList(),
    selectedPatient:Patient?=null,
    allPatients:List<Patient> = emptyList(),
    libraryRecords:List<Record> = emptyList(),
    drugMappings:List<DrugComposition> = emptyList(),
    collect:((Record)->Unit)?=null,
    submit:(Record,Map<String,ByteArray>,List<Record>)->Unit
){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val lab=kind=="化验"
    val doc=kind=="资料"
    var r by remember{mutableStateOf(existing?:Record(owner=owner,kind=kind,title=when(kind){"化验"->"化验报告";"透析"->"单次透析记录";"透析处方"->"透析处方记录";"通路"->"血管通路事件";"宣教"->"患者宣教记录";else->""},
        group=when(kind){"化验"->"未标明";"用药"->medGroups.first();"资料"->bookGroups.first();else->""},
        notes=sharedText.takeIf{doc}.orEmpty(),treatmentPrescription=if(kind=="透析处方")TreatmentPrescription() else null,treatmentSession=if(kind=="透析")TreatmentSession() else null,accessEvent=if(kind=="通路")AccessEvent() else null,education=if(kind=="宣教")EducationEntry() else null))}
    var input by remember{mutableStateOf(r.rows.joinToString("\n",transform=::labLine))}
    var pages by remember{mutableStateOf(emptyList<Page>())}
    var progress by remember{mutableStateOf("")}
    var warning by remember{mutableStateOf("")}
    var confirm by remember{mutableStateOf(false)}
    var mixedReport by remember{mutableStateOf(false)}
    val targetPatient=if(lab)allPatients.firstOrNull{it.id==r.owner} else selectedPatient
    var filePath by rememberSaveable{mutableStateOf("")}
    var worker by remember{mutableStateOf<Job?>(null)}
    var drugDialogTab by remember{mutableStateOf<String?>(null)}
    var symptomLitQuery by remember{mutableStateOf<String?>(null)}
    var pendingRecheckOut by remember{mutableStateOf<Pair<Record,Map<String,ByteArray>>?>(null)}
    var pendingRechecks by remember{mutableStateOf<List<RecheckSuggestion>>(emptyList())}
    var wechatUrl by remember{mutableStateOf("")}
    var showLabGuide by remember{mutableStateOf(false)}
    var previewPdf by remember{mutableStateOf(false)}
    fun load(uris:List<Uri>){
        if(uris.isEmpty())return
        if(uris.size>6){warning="每次最多选择 6 张同一份资料的图片";return}
        worker=scope.launch{
            warning=""
            try{
                val result=uris.mapIndexed{i,u->
                    progress="正在本机识别  ${i+1} / ${uris.size}"
                    scan(ctx,u,labTable=lab,onProgress={message->progress=message})
                }
                pages=result
                val raw=combinePages(pages.map{it.raw})
                warning=result.map{it.error}.filter{it.isNotEmpty()}.distinct().joinToString("。")
                if(lab){
                    val parsed=labDraft(raw)
                    mixedReport=mixedLabIdentity(result.map{labDraft(it.originalRaw.ifBlank{it.raw}).metadata})
                    if(mixedReport)warning+=" 多张图片身份或采样日期冲突，禁止保存，请重新选择同一报告。"
                    input=parsed.rows.joinToString("\n",transform=::labLine)
                    val inferred=parsed.category
                    r=r.copy(group=if(r.group.isBlank()||r.group=="未标明"||r.group=="未分类")inferred else r.group,labMetadata=parsed.metadata,date=parsed.metadata.sampleDate.ifBlank{r.date})
                    if(inferred=="待人工确认"||inferred=="未分类")warning+=" 化验类型未能可靠判断，请人工选择。"
                    else warning+=" 自动识别化验类型："+inferred+"。"
                    warning+=" 已提取 "+parsed.rows.size+" 项，"+parsed.unmatched+" 个疑似项目未解析或重复；请核对原图全部项目。"
                    if(parsed.rows.size<labDraft(combinePages(pages.map{it.originalRaw})).rows.size)warning+=" 原始识别顺序另有候选项，请查看识别文字核对，未自动合并。"
                    if(parsed.metadata.sampleDate.isBlank())warning+=" 未确认采样日期，请手动核对。"
                    if(input.isBlank())warning+=" 未提取到完整行，请对照图片补录数值和单位。"
                }else{
                    r=r.copy(notes=raw,title=r.title.ifBlank{raw.lineSequence().firstOrNull().orEmpty().take(50)})
                }
                confirm=false
            }catch(e:CancellationException){throw e}
            catch(e:Exception){warning="图片读取失败：${e.message?.take(60)?:"请重新选择可访问的图片"}"}
            finally{
                progress=""
                if(filePath.isNotBlank()){runCatching{File(filePath).delete()};filePath=""}
            }
        }
    }
    val cam=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ok->
        if(filePath.isNotBlank()){
            val f=File(filePath)
            if(ok&&f.exists()) load(listOf(FileProvider.getUriForFile(ctx,ctx.packageName+".files",f)))
            else {runCatching{f.delete()};filePath=""}
        }
    }
    val album=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){load(it)}
    val documentPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null){
            worker=scope.launch{
                progress="正在本机提取文档"
                warning=""
                try{
                    val result=importDocument(ctx,uri)
                    if(result.pdfFile.isNotBlank()){
                        pages=emptyList()
                        r=r.copy(
                            title=r.title.ifBlank{result.title.take(60)},
                            tags=listOf(r.tags,"PDF").filter{it.isNotBlank()}.distinct().joinToString(" · "),
                            pdfFile=result.pdfFile,
                            richHtml="",
                            documentInfo=r.documentInfo.copy(format="PDF",completeness="共 ${result.pageCount} 页（原文件）")
                        )
                        warning="已直接导入 PDF（共 ${result.pageCount} 页），不进行文字识别"
                    }else{
                        if(result.pages.isNotEmpty()) pages=result.pages
                        r=r.copy(
                            title=r.title.ifBlank{result.title.take(60)},
                            tags=listOf(r.tags,result.format).filter{it.isNotBlank()}.distinct().joinToString(" · "),
                            notes=if(result.text.isNotBlank())result.text.take(400000) else r.notes,
                            documentInfo=r.documentInfo.copy(format=result.format,completeness=if(result.error.isBlank())"已自动提取" else "部分提取")
                        )
                        warning=result.error.ifBlank{"已识别格式：${result.format}"+(if(result.pages.isNotEmpty())"（${result.pages.size} 页）" else "")}
                    }
                    confirm=false
                }catch(e:CancellationException){throw e}
                catch(e:Exception){warning="文档导入失败："+(e.message?.take(120)?:"请检查格式")}
                finally{progress=""}
            }
        }
    }
    fun fetchWechat(){
        if(wechatUrl.isBlank()){warning="请粘贴微信公众号文章链接";return}
        worker=scope.launch{
            warning=""
            try{
                progress="正在读取公众号文章…"
                val art=fetchWeChatArticle(wechatUrl)
                progress="正在转为 PDF（含原排版与图片）…"
                val pdfRes=runCatching{
                    renderHtmlToPdf(ctx,art.pdfHtml.ifBlank{art.rawHtml},"https://mp.weixin.qq.com/","wx")
                }
                val pdfPair=pdfRes.getOrNull()
                pages=emptyList()
                r=r.copy(
                    title=art.title.take(80),
                    group="公众号",
                    source=wechatUrl.trim(),
                    tags=listOf("公众号",art.account,"PDF").plus(if(art.archiveWarnings.isNotEmpty())listOf("部分归档")else emptyList()).filter{it.isNotBlank()}.distinct().joinToString(" · "),
                    notes=art.text.take(200000),
                    richHtml=art.pdfHtml.ifBlank{art.rawHtml}.take(30_000_000),
                    pdfFile=pdfPair?.first.orEmpty(),
                    documentInfo=r.documentInfo.copy(
                        format=if(pdfPair!=null)"公众号 PDF" else "公众号原排版",
                        completeness=(if(pdfPair!=null)"共 ${pdfPair.second} 页" else "已保留原排版")+" · 已归档图片 "+art.downloadedImageCount+" 张 / "+(art.downloadedImageBytes/1024)+" KB"+if(art.archiveWarnings.isNotEmpty())" · 部分图片未归档" else " · 图片归档完成"
                    )
                )
                warning=(if(pdfPair!=null)"已转为 PDF（共 ${pdfPair.second} 页）" else "文章原排版已保存，PDF 转换失败："+(pdfRes.exceptionOrNull()?.message?.take(40)?:"") )+
                    "；图片已归档 "+art.downloadedImageCount+" 张 / "+(art.downloadedImageBytes/1024)+" KB"+
                    if(art.archiveWarnings.isNotEmpty())"；注意："+art.archiveWarnings.distinct().joinToString("；") else "；图片归档完成"
                confirm=false
            }catch(e:CancellationException){throw e}
            catch(e:Exception){warning=explain(e)}
            finally{progress=""}
        }
    }
    fun shoot(){
        runCatching{
            val f=File.createTempFile("scan",".jpg",File(ctx.cacheDir,"camera").apply{mkdirs()})
            filePath=f.absolutePath
            cam.launch(FileProvider.getUriForFile(ctx,ctx.packageName+".files",f))
        }.onFailure{warning="无法打开相机：${it.message?.take(40)?:"可从相册选择"}"}
    }
    LaunchedEffect(Unit){
        when(mode){"拍照"->shoot();"相册"->album.launch(arrayOf("image/*"));"分享"->sharedUri?.let{load(listOf(it))}}
    }
    if((lab||doc)&&existing==null){
        if(progress.isEmpty()){
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedButton({shoot()}){Text("拍照")}
                OutlinedButton({album.launch(arrayOf("image/*"))}){Text("选择图片")}
                if(doc)OutlinedButton({documentPicker.launch(arrayOf("*/*"))}){Text("上传文件")}
                if(lab)OutlinedButton({showLabGuide=true}){Text("指标参考解读")}
            }
            if(doc){
                CardArea{
                    Label("读取微信公众号文章",14,Ocean,true)
                    Field("粘贴 mp.weixin.qq.com 链接",wechatUrl){wechatUrl=it.trim()}
                    OutlinedButton({fetchWechat()}){Text("抓取并转为 PDF")}
                }
            }
        }else {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton({worker?.cancel()}){Text("$progress  ·  取消")}
            return
        }
        if(warning.isNotBlank())Label(warning,14,if(r.pdfFile.isNotBlank())Teal else Peach)
        val stagedPdf=remember(r.pdfFile){resolvePdfFile(ctx,r.pdfFile)}
        if(doc && stagedPdf!=null){
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedButton({previewPdf=true}){
                    Icon(Icons.Outlined.PictureAsPdf,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("预览 PDF")
                }
                OutlinedButton({openPdfExternally(ctx,stagedPdf)}){Text("外部阅读器打开")}
            }
            if(previewPdf){
                PdfReaderOverlay(stagedPdf,r.title.ifBlank{"PDF 预览"}){previewPdf=false}
            }
        }
        pages.forEach{pg->
            Picture(pg.bytes)
            if(lab)Selection(if(pg.originalRaw.isNotBlank()&&pg.originalRaw!=pg.raw)"【原始识别文字】\n"+pg.originalRaw+"\n\n【坐标重建文字】\n"+pg.raw else pg.raw)
        }
    }
    CardArea{
        DateField(when(kind){"化验"->"采样日期";"复查"->"计划日期";"资料"->"收藏日期";else->"记录日期"},r.date){r=r.copy(date=it);confirm=false}
        Field(when(kind){"用药"->"药名与规格";"复查"->"复查项目";"症状"->"症状";else->"标题"},r.title){r=r.copy(title=it,medication=if(kind=="用药"&&it!=r.title)MedicationPlan() else r.medication);confirm=false}
        when(kind){
            "化验"->{
                Choices(listOf("未标明","透析前","透析中","透析后"),r.group){r=r.copy(group=it);confirm=false}
                Label("每行一项：项目 数值 单位 | 参考范围 | 异常标记。例 Hb 100 g/L | 115–150 | ↓",13,Muted)
                Field("项目 数值 单位（附加字段可省略）",input,true){input=it;confirm=false}
                Label("化验单来源核对",15,Ink,true)
                Field("报告姓名（识别结果）",r.labMetadata.reportedName){r=r.copy(labMetadata=r.labMetadata.copy(reportedName=it));confirm=false}
                Field("报告患者 ID（不是样本编号）",r.labMetadata.reportedId){r=r.copy(labMetadata=r.labMetadata.copy(reportedId=it));confirm=false}
                Field("患者 ID 所属医院（人工核对完整名称）",r.labMetadata.idIssuer){r=r.copy(labMetadata=r.labMetadata.copy(idIssuer=it));confirm=false}
                Label("发号医院与检验机构可能不同，不会自动混用。",13,Muted)
                Field("报告性别",r.labMetadata.reportedSex){r=r.copy(labMetadata=r.labMetadata.copy(reportedSex=it));confirm=false}
                Field("报告年龄（仅核对）",r.labMetadata.reportedAge){r=r.copy(labMetadata=r.labMetadata.copy(reportedAge=it));confirm=false}
                Field("原报告采样日期",r.labMetadata.sampleDate){r=r.copy(labMetadata=r.labMetadata.copy(sampleDate=it));confirm=false}
                Field("采样时刻",r.labMetadata.sampleTime){r=r.copy(labMetadata=r.labMetadata.copy(sampleTime=it));confirm=false}
                Field("检验机构",r.labMetadata.institution){r=r.copy(labMetadata=r.labMetadata.copy(institution=it));confirm=false}
                Field("标本类型",r.labMetadata.specimen){r=r.copy(labMetadata=r.labMetadata.copy(specimen=it));confirm=false}
                Field("检测方法",r.labMetadata.method){r=r.copy(labMetadata=r.labMetadata.copy(method=it));confirm=false}
                val identity=checkLabIdentity(r.labMetadata,targetPatient,allPatients)
                val suggested=suggestLabPatient(r.labMetadata,allPatients).patient
                if(suggested!=null){
                    Label("匹配档案："+suggested.name+" · "+suggested.code+"（仅推荐，不自动转存）",13,Ocean)
                    if(existing==null&&suggested.id!=r.owner)OutlinedButton({r=r.copy(owner=suggested.id);confirm=false}){Text("选用匹配档案")}
                }
                if(mode=="自动匹配"&&r.owner.isBlank())Label("请核对发号医院与患者ID，再选择系统推荐档案。未匹配请从患者详情手动录入。",13,Muted)
                Label("当前档案："+(targetPatient?.name?:"未选")+" · "+(targetPatient?.code?:""),13,Ocean)
                Label(when(identity){
                    IdentityCheck.MATCH->"报告标识与所选档案初步一致，仍需人工确认。"
                    IdentityCheck.MISSING->"报告身份信息缺失，请核对原图；不自动匹配。"
                    IdentityCheck.CONFLICT->"报告标识与所选患者冲突，禁止保存。请返回选择正确档案。"
                    IdentityCheck.AMBIGUOUS->"同名患者，不能自动匹配。请核对患者编号。"
                    IdentityCheck.EXTERNAL_ID_UNLINKED->"医院与患者 ID 尚未登记或不完整，请人工核对；不会自动合并。"
                },13,if(identity==IdentityCheck.CONFLICT||identity==IdentityCheck.AMBIGUOUS)Peach else Muted)
                if(r.labMetadata.sampleDate.isNotBlank()&&r.labMetadata.sampleDate!=r.date)Label("采样日期与归档日期不同，请核对。",13,Peach)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(confirm,{confirm=it},enabled=identity!=IdentityCheck.CONFLICT&&identity!=IdentityCheck.AMBIGUOUS)
                    Text("已核对原始报告、患者身份及全部化验项")
                }
            }
            "资料"->{
                Choices(bookGroups,r.group){r=r.copy(group=it)}
                Field("作者、公众号或链接",r.source){r=r.copy(source=it)}
                Field("标签",r.tags){r=r.copy(tags=it);confirm=false}
                Field("版本 / 修订日期",r.documentInfo.version){r=r.copy(documentInfo=r.documentInfo.copy(version=it));confirm=false}
                Label("文档格式："+r.documentInfo.format.ifBlank{"图片或文本"}+" · "+r.documentInfo.completeness,13,Muted)
                if(r.group=="说明书"){
                    Field("药品通用名及规格",r.documentInfo.product){r=r.copy(documentInfo=r.documentInfo.copy(product=it));confirm=false}
                    Field("生产厂家",r.documentInfo.manufacturer){r=r.copy(documentInfo=r.documentInfo.copy(manufacturer=it));confirm=false}
                    Field("批准文号",r.documentInfo.approvalNumber){r=r.copy(documentInfo=r.documentInfo.copy(approvalNumber=it));confirm=false}
                    Field("包装条码（GTIN）",r.documentInfo.barcode){r=r.copy(documentInfo=r.documentInfo.copy(barcode=it));confirm=false}
                    Field("条码格式/来源",r.documentInfo.barcodeFormat){r=r.copy(documentInfo=r.documentInfo.copy(barcodeFormat=it));confirm=false}
                }
                TextButton({
                    r=r.copy(tags=(r.tags.split(" · ")+localDocumentTags(r.notes)).filter{it.isNotBlank()}.distinct().joinToString(" · "))
                    confirm=false
                }){Text("本地提取主题标签")}
                if(warning.isNotBlank())Label(warning,13,Peach)
            }
            "用药"->{
                Choices(medGroups,r.group){r=r.copy(group=it)}
                val groupDrugs=commonDrugs.filter{it.group==r.group}
                if(groupDrugs.isNotEmpty()){
                    Label("常用药快选",13,Muted)
                    Choices(groupDrugs.map{it.name},r.title){picked->
                        r=r.copy(title=picked,notes=if(r.title==picked)r.notes else "",medication=if(r.title==picked)r.medication else MedicationPlan());confirm=false
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton({drugDialogTab="内置说明书"}){
                        Icon(Icons.Outlined.Medication,null,Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("常用药说明书")
                    }
                    OutlinedButton({drugDialogTab="在线检索"}){
                        Icon(Icons.Outlined.Search,null,Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("在线查说明书")
                    }
                }
                MedicationPlanFields(selectedPatient,r,patientRecords,libraryRecords,drugMappings){updated->r=updated;confirm=false}
                if(r.title.isNotBlank()){
                    val liveAlerts=remember(r,patientRecords){evaluateMedicationSafety(patientRecords,r)}
                    if(liveAlerts.isNotEmpty()){
                        HorizontalDivider(color=Edge)
                        liveAlerts.forEach{alert->
                            val c=if(alert.level==AlertLevel.CONTRA||alert.level==AlertLevel.HIGH)Peach else Ocean
                            Row(Modifier.fillMaxWidth().background(c.copy(alpha=.08f),androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(10.dp),
                                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.Top){
                                Pill(alert.level.label,c)
                                Column(Modifier.weight(1f)){
                                    Label(alert.title+" · "+alert.trigger,12,c,true)
                                    Label(alert.advice,12,Muted)
                                }
                            }
                        }
                    }
                }
            }
            "症状"->{
                Label("常见透析症状快选",13,Muted)
                Choices(symptomQuickChips,r.title){r=r.copy(title=it)}
                OutlinedButton({symptomLitQuery=symptomSearchQuery(r.title)}){
                    Icon(Icons.Outlined.Search,null,Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("查病因机制与文献")
                }
            }
        }
        when(kind){
            "透析处方"->PrescriptionFields(r.treatmentPrescription?:TreatmentPrescription()){r=r.copy(treatmentPrescription=it)}
            "透析"->SessionFields(r,patientRecords){r=r.copy(treatmentSession=it)}
            "通路"->AccessFields(r.accessEvent?:AccessEvent()){r=r.copy(accessEvent=it)}
            "复查"->FollowupFields(r,patientRecords){r=it}
            "宣教"->EducationFields(r.education?:EducationEntry()){r=r.copy(education=it)}
        }
        SpecialtyFieldsEditor(r){updated->r=updated;confirm=false}
        if(symptomLitQuery!=null){
            LiteratureSearchDialog(
                title="症状鉴别与文献（Europe PMC）",
                initialQuery=symptomLitQuery!!,
                onDismiss={symptomLitQuery=null},
                onCollect=collect
            )
        }
        if(drugDialogTab!=null){
            val matchedEn=commonDrugs.find{r.title.contains(it.name.take(3))||r.title.contains(it.enName,true)}?.enName.orEmpty()
            DrugReferenceDialog(
                initialTab=drugDialogTab!!,
                initialGroup=if(drugDialogTab=="内置说明书") r.group else "全部",
                initialQuery=matchedEn,
                onDismiss={drugDialogTab=null},
                onApply={d->r=r.copy(title=d.name,group=d.group,notes="",medication=MedicationPlan());confirm=false},
                onApplyTitle={t->r=r.copy(title=t,notes="",medication=MedicationPlan());confirm=false},
                onCollect=collect
            )
        }
        Field(when(kind){"用药"->"用量、频次、时间与途径（仅模拟）";"资料"->"原文 / 摘录";"透析"->"时长、体重、超滤量与血压";"症状"->"发作时间、表现与经过";else->"备注"},r.notes,true){r=r.copy(notes=it);confirm=false}
    }
    if(pendingRecheckOut!=null){
        val (outRec,outPics)=pendingRecheckOut!!
        AlertDialog(
            onDismissRequest={pendingRecheckOut=null},
            title={Text("同时生成复查计划？")},
            text={
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                    Label("根据「${outRec.title}」推荐以下监测项目，勾选后会同步加入复查待办：",13,Muted)
                    pendingRechecks.forEachIndexed{i,item->
                        Row(Modifier.fillMaxWidth().clickable{
                            pendingRechecks=pendingRechecks.mapIndexed{j,x->if(j==i)x.copy(checked=!x.checked) else x}
                        },verticalAlignment=Alignment.CenterVertically){
                            Checkbox(item.checked,{checked->
                                pendingRechecks=pendingRechecks.mapIndexed{j,x->if(j==i)x.copy(checked=checked) else x}
                            })
                            Column(Modifier.weight(1f)){
                                Label("${item.title}（${targetDateAfter(item.daysLater,if(existing==null)outRec.date else today())}）",14,Ink,true)
                                Label(item.reason,12,Muted)
                            }
                        }
                    }
                }
            },
            confirmButton={
                TextButton({
                    val extras=pendingRechecks.filter{it.checked}.map{
                        Record(owner=owner,kind="复查",title=it.title,date=targetDateAfter(it.daysLater,if(existing==null)outRec.date else today()),notes="由用药「${outRec.title}」演示规则建议：${it.reason}",source="med:"+outRec.id)
                    }
                    pendingRecheckOut=null
                    submit(outRec,outPics,extras.filterNot{new->patientRecords.any{old->old.kind=="复查"&&!old.done&&old.source==new.source&&old.title==new.title&&old.date==new.date}})
                }){Text("保存并添加复查")}
            },
            dismissButton={
                TextButton({
                    pendingRecheckOut=null
                    submit(outRec,outPics,emptyList())
                }){Text("仅保存用药")}
            }
        )
    }
    if(showLabGuide) TextbookLabDialog(onDismiss={showLabGuide=false})
    ButtonBar(if(doc)"保存到知识库" else "保存记录",Icons.Outlined.Check){
        try{
            if(lab){
                val idCheck=checkLabIdentity(r.labMetadata,targetPatient,allPatients)
                require(idCheck!=IdentityCheck.CONFLICT&&idCheck!=IdentityCheck.AMBIGUOUS){"报告身份冲突或不明确，请核对档案"}
                require(!mixedReport){"多张报告身份或日期冲突，请重新选择图片"}
                require(targetPatient!=null){"请先选择患者档案"}
                if(mode=="自动匹配")require(idCheck==IdentityCheck.MATCH){"自动匹配入口需要医院和患者 ID 一致"}
                require(confirm){"请先勾选已人工核对患者与化验结果"}
                require(r.labMetadata.sampleDate.isBlank()||r.labMetadata.sampleDate==r.date){"归档日期与原报告采样日期不一致"}
            }
            val out=r.copy(labMetadata=if(lab)r.labMetadata.copy(verified=confirm) else r.labMetadata,rows=if(lab)parseLabs(input) else emptyList(),photo=if(pages.isEmpty())r.photo else pages.joinToString(","){it.id},
                source=if(lab&&pages.isNotEmpty())combinePages(pages.map{it.originalRaw.ifBlank{it.raw}}) else r.source)
            validateCareRecord(out,patientRecords)
            val pics=pages.associate{it.id to it.bytes}
            if(kind=="用药"&&!out.done&&(existing==null||existing.title!=out.title||existing.notes!=out.notes||existing.date!=out.date||existing.medication!=out.medication)){
                require(runCatching{java.time.LocalDate.parse(out.date)}.isSuccess){"请检查用药日期"}
                val suggested=suggestRechecksForMed(out.title)
                if(suggested.isNotEmpty()){
                    pendingRecheckOut=out to pics
                    pendingRechecks=suggested
                    return@ButtonBar
                }
            }
            submit(out,pics,emptyList())
        }catch(e:IllegalArgumentException){android.widget.Toast.makeText(ctx,e.message,android.widget.Toast.LENGTH_LONG).show()}
    }
}
@Composable fun Selection(raw:String){
    var show by remember{mutableStateOf(false)}
    if(raw.isNotBlank()){
        TextButton({show=!show}){Text(if(show)"收起识别文字" else "查看识别文字")}
        if(show)androidx.compose.foundation.text.selection.SelectionContainer{Label(raw,14)}
    }
}
