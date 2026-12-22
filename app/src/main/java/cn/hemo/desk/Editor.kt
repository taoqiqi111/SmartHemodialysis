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

val kinds=listOf("化验","用药","复查","症状","透析")
val medGroups=listOf("贫血","钙磷","血压","心血管","血糖","透析相关","其他")
val bookGroups=listOf("公众号","文献","指南","说明书","临床经验","笔记")
@Composable fun PatientForm(p:Patient?,collect:((Record)->Unit)?=null,save:(Patient)->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var draft by remember(p?.id){mutableStateOf(p?:Patient(code="HD-"+uid().take(8).uppercase(),name=""))}
    var row by remember(p?.id){mutableStateOf(p?.profileReview()?:p?.reviews?.firstOrNull()?:DialysisReview())}
    var pages by remember(p?.id){mutableStateOf(emptyList<Page>())}
    var progress by remember(p?.id){mutableStateOf("")}
    var notice by remember(p?.id){mutableStateOf("")}
    var filePath by rememberSaveable(p?.id){mutableStateOf("")}
    var worker by remember{mutableStateOf<Job?>(null)}
    var showAccessGuide by remember{mutableStateOf(false)}
    var accessLitQuery by remember{mutableStateOf<String?>(null)}
    var followupMode by remember{mutableStateOf(false)}
    var followupPage by remember{mutableStateOf<Page?>(null)}
    fun load(uris:List<Uri>){
        if(uris.isEmpty())return
        if(uris.size>6){notice="每次最多选择 6 张图片";return}
        worker=scope.launch{
            notice=""
            try{
                val result=uris.mapIndexed{i,u->
                    progress="正在本机识别  ${i+1} / ${uris.size}"
                    scan(ctx,u)
                }
                pages=result
                val raw=combinePages(pages.map{it.raw})
                if(followupMode||raw.contains("随访记录")||result.any{it.originalRaw.contains("随访记录")}){
                    followupMode=true
                    notice="请选择原图，圈选前8行数据区域，逐列核对后导入；未自动修改档案。"
                    if(result.size==1)followupPage=result.single()
                    return@launch
                }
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
        Choices(listOf("普通档案识别","随访表前8行"),if(followupMode)"随访表前8行" else "普通档案识别"){followupMode=it=="随访表前8行"}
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
            OutlinedButton({followupPage=pg},enabled=progress.isBlank()){Text("按随访表前8行识别")}
        }
    }
    followupPage?.let{pg->FollowupImportDialog(pg,draft,{followupPage=null}){updated->
        draft=updated;row=updated.profileReview()?:updated.reviews.first();followupPage=null;notice="基本信息和选中随访已导入草稿；第一列个人资料关联日期："+updated.profileReviewDate.ifBlank{"未设置"}+"，请核对后保存"
    }}
    CardArea{
        Label("基本信息",18,bold=true)
        Field("姓名",draft.name){draft=draft.copy(name=it)}
        Label("性别",14,Muted)
        Choices(listOf("男","女","未填"),draft.sex.ifBlank{"未填"}){draft=draft.copy(sex=if(it=="未填") "" else it)}
        Field("年龄（岁）",draft.age){draft=draft.copy(age=it.trim())}
        DateField("首次透析时间",draft.firstDate){draft=draft.copy(firstDate=it)}
        if(draft.firstDate.isNotBlank()) TextButton({draft=draft.copy(firstDate="")}){Text("清除首次透析时间")}
        if(draft.schedule.isNotBlank()||!p?.schedule.isNullOrBlank()) Field("透析班次",draft.schedule){draft=draft.copy(schedule=it)}
        Field("背景与备注",draft.history,true){draft=draft.copy(history=it)}
        Label("医院患者ID（核对后绑定）",15,Ink,true)
        draft.hospitalIds.forEachIndexed{i,h->
            Field("医院名称",h.hospital){v->draft=draft.copy(hospitalIds=draft.hospitalIds.mapIndexed{j,x->if(i==j)x.copy(hospital=v)else x})}
            Field("患者ID（保留前导0）",h.patientId){v->draft=draft.copy(hospitalIds=draft.hospitalIds.mapIndexed{j,x->if(i==j)x.copy(patientId=v)else x})}
            TextButton({draft=draft.copy(hospitalIds=draft.hospitalIds.filterIndexed{j,_->j!=i})}){Text("解除此医院ID绑定")}
        }
        OutlinedButton({draft=draft.copy(hospitalIds=draft.hospitalIds+HospitalPatientId("",""))}){Text("添加医院患者ID")}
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
        Label("个人透析资料 / 随访记录编辑",18,bold=true)
        if(draft.profileReviewDate.isNotBlank())Label("个人档案基线日期："+draft.profileReviewDate+"（不是当前处方）",13,Muted)
        if(draft.reviews.isNotEmpty())Choices(draft.reviews.map{it.date},row.date){date->
            val target=draft.reviews.firstOrNull{it.date==date}
            if(target!=null){draft=draft.withReview(row);row=target}
        }
        if(draft.reviews.any{it.date==row.date}&&row.date!=draft.profileReviewDate)TextButton({draft=draft.withReview(row).copy(profileReviewDate=row.date)}){Text("将本日资料设为个人档案基线")}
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
        Field("超滤量（mL）",row.ultrafiltrationMl){row=row.copy(ultrafiltrationMl=it.trim())}
        Field("原表透析频率（未拆分原文）",row.frequencyRaw){row=row.copy(frequencyRaw=it)}
        Field("原表透析器型号（待核对分类）",row.modelRaw){row=row.copy(modelRaw=it)}
    }
    if(draft.reviews.isNotEmpty())FollowupHistoryTable(draft.withReview(row).reviews)
    ButtonBar("保存档案",Icons.Outlined.Check){save(draft.copy(name=draft.name.trim()).withReview(row))}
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
    submit:(Record,Map<String,ByteArray>,List<Record>,Boolean)->Unit
){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val lab=kind=="化验"
    val doc=kind=="资料"
    var r by remember{mutableStateOf(existing?:Record(owner=owner,kind=kind,title=if(lab)"化验报告" else "",
        group=when(kind){"化验"->"未标明";"用药"->medGroups.first();"资料"->bookGroups.first();else->""},
        notes=sharedText.takeIf{doc}.orEmpty()))}
    var input by remember{mutableStateOf(r.rows.joinToString("\n",transform=::labLine))}
    var pages by remember{mutableStateOf(emptyList<Page>())}
    var progress by remember{mutableStateOf("")}
    var warning by remember{mutableStateOf("")}
    var confirm by remember{mutableStateOf(false)}
    var filePath by rememberSaveable{mutableStateOf("")}
    var worker by remember{mutableStateOf<Job?>(null)}
    var drugDialogTab by remember{mutableStateOf<String?>(null)}
    var symptomLitQuery by remember{mutableStateOf<String?>(null)}
    var pendingRecheckOut by remember{mutableStateOf<Pair<Record,Map<String,ByteArray>>?>(null)}
    var pendingRechecks by remember{mutableStateOf<List<RecheckSuggestion>>(emptyList())}
    var wechatUrl by remember{mutableStateOf("")}
    var showLabGuide by remember{mutableStateOf(false)}
    var previewPdf by remember{mutableStateOf(false)}
    var audits by remember{mutableStateOf(emptyList<NumberedLabAudit>())}
    var expectedCount by remember{mutableStateOf(r.labMetadata.expectedNumbers[1]?.toString().orEmpty())}
    var identityConfirmed by remember{mutableStateOf(false)}
    var rememberHospitalId by remember{mutableStateOf(false)}
    var partialConfirmed by remember{mutableStateOf(false)}
    var patientSearch by remember{mutableStateOf("")}
    val labPatient=allPatients.find{it.id==r.owner&&!it.archived}
    LaunchedEffect(r.owner,r.labMetadata,input,expectedCount,r.date,r.title,r.group){identityConfirmed=false;partialConfirmed=false;rememberHospitalId=false}
    fun load(uris:List<Uri>){
        if(uris.isEmpty())return
        if(uris.size>6){warning="每次最多选择 6 张同一份资料的图片";return}
        worker=scope.launch{
            warning=""
            try{
                val result=uris.mapIndexed{i,u->
                    progress="正在本机识别  ${i+1} / ${uris.size}"
                    scan(ctx,u,labTable=lab)
                }
                pages=result
                val raw=combinePages(pages.map{it.raw})
                warning=result.map{it.error}.filter{it.isNotEmpty()}.distinct().joinToString("。")
                if(lab){
                    val perPage=result.map{labDraft(it.raw)}
                    val metas=perPage.map{it.metadata}
                    val first=metas.first()
                    fun sameField(values:List<String>)=values.filter{it.isNotBlank()}.distinct().size<=1
                    require(sameField(metas.map{it.reportedName})&&sameField(metas.map{it.reportedId})&&sameField(metas.map{it.institution})&&sameField(metas.map{it.sampleDate})&&sameField(metas.map{it.reportedSex})){"所选图片患者、医院或采样日期冲突，请分开导入"}
                    val meta=labDraft(raw).metadata
                    // Distinct reports should be imported separately; numbering is scoped to each selected page.
                    audits=result.map{numberedLabAudit(it.raw)}
                    expectedCount=if(result.size==1&&audits.first().active)audits.first().expected.toString()else ""
                    val rows=perPage.flatMapIndexed{i,d->if(audits[i].active)numberedRows(audits[i],i+1)else d.rows.map{it.copy(reportPage=i+1)}}
                    input=rows.joinToString("\n",transform=::labLine)
                    val guess=guessLabType(raw,rows)
                    val matched=if(result.any{it.ocrIdentityConflict})null else autoLabPatient(meta,allPatients)
                    r=r.copy(owner=matched?.id?:r.owner,labMetadata=meta.copy(reportType=guess.type),date=meta.sampleDate.ifBlank{r.date},title=if(guess.type=="未确定")"化验报告" else guess.type+"报告")
                    val parsed=LabDraft(rows,meta,perPage.sumOf{it.unmatched})
                    warning+=" 类型建议："+guess.type+"（"+guess.reason+"）。"+if(matched!=null)" 已按医院患者ID定位档案，仍需核对。" else " 未取得唯一医院ID匹配，请核对档案。"
                    warning+=" 已提取 "+parsed.rows.size+" 项，"+parsed.unmatched+" 个疑似项目未解析或重复；请核对原图全部项目。"
                    if(parsed.rows.size<labDraft(combinePages(pages.map{it.originalRaw})).rows.size)warning+=" 原始识别顺序另有候选项，请查看识别文字核对，未自动合并。"
                    if(parsed.metadata.sampleDate.isBlank())warning+=" 未确认采样日期，请手动核对。"
                    if(input.isBlank())warning+=" 未提取到完整行，请对照图片补录数值和单位。"
                }else{
                    r=r.copy(notes=raw,title=r.title.ifBlank{raw.lineSequence().firstOrNull().orEmpty().take(50)})
                }
                confirm=false
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(lab){pages=emptyList();audits=emptyList();input="";r=r.copy(labMetadata=LabMetadata());identityConfirmed=false};warning="图片读取失败：${e.message?.take(100)?:"请重新选择可访问的图片"}"}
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
                    tags=listOf("公众号",art.account,"PDF").filter{it.isNotBlank()}.distinct().joinToString(" · "),
                    notes=art.text.take(40000),
                    richHtml=art.rawHtml.take(250000),
                    pdfFile=pdfPair?.first.orEmpty(),
                    documentInfo=r.documentInfo.copy(
                        format=if(pdfPair!=null)"公众号 PDF" else "公众号原排版",
                        completeness=if(pdfPair!=null)"共 ${pdfPair.second} 页 · 含原排版与图片" else "已保留原排版（PDF 转换失败可打开后重试）"
                    )
                )
                warning=if(pdfPair!=null){
                    "已转为 PDF（共 ${pdfPair.second} 页，保留原排版与配图）"
                }else{
                    "文章已保存为原排版（转 PDF 失败：${pdfRes.exceptionOrNull()?.message?.take(40)?:""}）"
                }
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
            if(lab){
                if(pg.ocrNotice.isNotBlank())Label(pg.ocrNotice,13,Peach)
                Selection("【ML Kit原始文字】\n"+pg.originalRaw+"\n\n【编号重建候选】\n"+pg.raw+if(pg.paddleRaw.isNotBlank())"\n\n【PaddleOCR独立识别文字】\n"+pg.paddleRaw else "")
            }
        }
    }
    CardArea{
        DateField(when(kind){"化验"->"采样日期";"复查"->"计划日期";"资料"->"收藏日期";else->"记录日期"},r.date){r=r.copy(date=it);confirm=false}
        Field(when(kind){"用药"->"药名与规格";"复查"->"复查项目";"症状"->"症状";else->"标题"},r.title){r=r.copy(title=it,medication=if(kind=="用药"&&it!=r.title)MedicationPlan() else r.medication);confirm=false}
        when(kind){
            "化验"->{
                Choices(listOf("未标明","透析前","透析中","透析后"),r.group){r=r.copy(group=it);confirm=false}
                Label("化验类型（自动建议，可修改）",15,Ink,true)
                Choices(labReportTypes,r.labMetadata.reportType){r=r.copy(labMetadata=r.labMetadata.copy(reportType=it));confirm=false}
                if(audits.isEmpty()&&r.labMetadata.expectedNumbers.isNotEmpty()){
                    Label("原报告编号范围："+r.labMetadata.expectedNumbers.entries.joinToString(" · "){it.key.toString()+"页 1–"+it.value},13,Muted)
                    Row{Checkbox(partialConfirmed,{partialConfirmed=it});Label("已核对原编号和当前补录内容",13)}
                }
                if(audits.any{it.active}){
                    val entered=runCatching{parseLabs(input)}.getOrDefault(emptyList())
                    if(audits.size==1)Field("原报告末项编号（请对照原图确认）",expectedCount){expectedCount=it}
                    audits.forEachIndexed{i,a->if(a.active){
                        val end=if(audits.size==1)expectedCount.toIntOrNull()?:a.expected else a.expected
                        val missing=unresolvedNumberedRows(a,entered,i+1,end.coerceIn(0,500))
                        Label("第 "+(i+1)+" 页 · 编号候选 "+a.candidates.size+" · 未齐全："+missing.joinToString(",").ifBlank{"无"},13,if(missing.isEmpty())Muted else Peach)
                        if(a.duplicate.isNotEmpty())Label("重复编号："+a.duplicate.joinToString(",")+"，请核对原图",13,Peach)
                        a.candidates.filter{it.result==null||it.number in a.duplicate}.forEach{c->Label("待核对 #"+(i+1)+"/"+c.number+"："+c.raw,12,Peach)}
                    }}
                    Row{Checkbox(partialConfirmed,{partialConfirmed=it});Label("已核对原图编号；若仍有漏项，确认仅保存部分报告",13)}
                }
                Label("每行一项：项目 数值 单位 | 参考范围 | 异常标记。原编号格式 #页/序号，例如 #1/4 MCV 90 fL | 82–100。请保留编号。",13,Muted)
                Field("项目 数值 单位（附加字段可省略）",input,true){input=it;confirm=false}
                Label("化验单来源核对",15,Ink,true)
                Field("报告姓名（识别结果）",r.labMetadata.reportedName){r=r.copy(labMetadata=r.labMetadata.copy(reportedName=it));confirm=false}
                Field("报告患者 ID（不是样本编号）",r.labMetadata.reportedId){r=r.copy(labMetadata=r.labMetadata.copy(reportedId=it));confirm=false}
                Field("报告性别",r.labMetadata.reportedSex){r=r.copy(labMetadata=r.labMetadata.copy(reportedSex=it));confirm=false}
                Field("报告年龄（岁）",r.labMetadata.reportedAge){r=r.copy(labMetadata=r.labMetadata.copy(reportedAge=it));confirm=false}
                Field("原报告采样日期",r.labMetadata.sampleDate){r=r.copy(labMetadata=r.labMetadata.copy(sampleDate=it));confirm=false}
                Field("采样时刻",r.labMetadata.sampleTime){r=r.copy(labMetadata=r.labMetadata.copy(sampleTime=it));confirm=false}
                Field("检验机构",r.labMetadata.institution){r=r.copy(labMetadata=r.labMetadata.copy(institution=it));confirm=false}
                Field("标本类型",r.labMetadata.specimen){r=r.copy(labMetadata=r.labMetadata.copy(specimen=it));confirm=false}
                Field("检测方法",r.labMetadata.method){r=r.copy(labMetadata=r.labMetadata.copy(method=it));confirm=false}
                val identity=checkLabIdentity(r.labMetadata,labPatient,allPatients)
                val candidates=labPatientCandidates(r.labMetadata,allPatients)
                Label("当前档案："+(labPatient?.name?:"未选")+" · "+(labPatient?.code?:""),13,Ocean)
                if(existing==null){
                    val auto=if(pages.any{it.ocrIdentityConflict})null else autoLabPatient(r.labMetadata,allPatients)
                    if(auto!=null&&auto.id!=r.owner)OutlinedButton({r=r.copy(owner=auto.id)}){Text("切换到医院ID匹配档案："+auto.name)}
                    Field("搜索其他档案（姓名/内部编号）",patientSearch){patientSearch=it}
                    val choices=(candidates+allPatients.filter{!it.archived&&patientSearch.isNotBlank()&&(it.name+" "+it.code).contains(patientSearch,true)}).distinctBy{it.id}.take(30)
                    choices.forEach{candidate->if(!candidate.archived)TextButton({r=r.copy(owner=candidate.id)}){Text((if(candidate.id==r.owner)"✓ "else "")+candidate.name+" · "+candidate.code)}}
                }
                if(labPatient!=null&&ageDifference(r.labMetadata,labPatient))Label("报告年龄与当前档案不同，请核对报告日期；不会自动修改档案年龄。",13,Peach)
                if(labPatient!=null&&identity==IdentityCheck.EXTERNAL_ID_UNLINKED&&reportHospitalIdentity(r.labMetadata)!=null&&!demographicsConflict(r.labMetadata,labPatient)){
                    Row{Checkbox(rememberHospitalId,{rememberHospitalId=it});Label("人工核对后绑定此医院患者ID，下次自动关联",13)}
                }
                Row{Checkbox(identityConfirmed,{identityConfirmed=it});Label("已核对原图、患者身份、日期、类型及全部结果",14)}
                Label(when(identity){
                    IdentityCheck.MATCH->"报告标识与所选档案初步一致，仍需人工确认。"
                    IdentityCheck.MISSING->"报告身份信息缺失，请核对原图；不自动匹配。"
                    IdentityCheck.CONFLICT->"报告标识与所选患者冲突，禁止保存。请返回选择正确档案。"
                    IdentityCheck.AMBIGUOUS->"同名患者，不能自动匹配。请核对患者编号。"
                    IdentityCheck.EXTERNAL_ID_UNLINKED->"报告 ID 尚未与本机编号关联，请人工核对；不会自动合并。"
                },13,if(identity==IdentityCheck.CONFLICT||identity==IdentityCheck.AMBIGUOUS)Peach else Muted)
                if(r.labMetadata.sampleDate.isNotBlank()&&r.labMetadata.sampleDate!=r.date)Label("采样日期与归档日期不同，请核对。",13,Peach)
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
                    submit(outRec,outPics,extras.filterNot{new->patientRecords.any{old->old.kind=="复查"&&!old.done&&old.source==new.source&&old.title==new.title&&old.date==new.date}},false)
                }){Text("保存并添加复查")}
            },
            dismissButton={
                TextButton({
                    pendingRecheckOut=null
                    submit(outRec,outPics,emptyList(),false)
                }){Text("仅保存用药")}
            }
        )
    }
    if(showLabGuide) TextbookLabDialog(onDismiss={showLabGuide=false})
    ButtonBar(if(doc)"保存到知识库" else "保存记录",Icons.Outlined.Check){
        try{
            if(lab){
                val idCheck=checkLabIdentity(r.labMetadata,labPatient,allPatients)
                require(labPatient!=null&&identityConfirmed){"请选择档案并核对报告身份及结果"}
                require(idCheck!=IdentityCheck.CONFLICT&&idCheck!=IdentityCheck.AMBIGUOUS){"报告身份冲突或不明确，请核对档案"}
                require(audits.none{it.active}||partialConfirmed){"请核对报告编号并确认完整或部分保存"}
                require(audits.size!=1||!audits.first().active||(expectedCount.toIntOrNull()?:0) in 1..500){"请填写原报告末项编号"}
                require(r.labMetadata.sampleDate.isBlank()||r.labMetadata.sampleDate==r.date){"归档日期与原报告采样日期不一致"}
            }
            val entered=if(lab)parseLabs(input).sortedWith(compareBy<ResultRow>{it.reportPage}.thenBy{it.reportNumber}) else emptyList()
            val expected=if(lab&&audits.isNotEmpty())audits.mapIndexedNotNull{i,a->
                if(!a.active)null else (i+1) to if(audits.size==1)maxOf(a.expected,expectedCount.toIntOrNull()?:0)else a.expected
            }.toMap() else r.labMetadata.expectedNumbers
            val missing=expected.mapValues{(page,end)->(1..end).filter{n->entered.count{it.reportPage==page&&it.reportNumber==n}!=1}}.filterValues{it.isNotEmpty()}
            if(lab&&expected.isNotEmpty()&&audits.isEmpty())require(missing==r.labMetadata.missingNumbers||partialConfirmed){"编号完整性变化，请核对原报告"}
            val out=r.copy(labMetadata=if(lab)r.labMetadata.copy(verified=identityConfirmed,expectedNumbers=expected,missingNumbers=missing)else r.labMetadata,rows=entered,photo=if(pages.isEmpty())r.photo else pages.joinToString(","){it.id},
                source=if(lab&&pages.isNotEmpty())combinePages(pages.map{it.originalRaw.ifBlank{it.raw}+(if(it.paddleRaw.isNotBlank())"\n【PaddleOCR独立候选】\n"+it.paddleRaw else "")}) else r.source)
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
            submit(out,pics,emptyList(),lab&&rememberHospitalId)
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
