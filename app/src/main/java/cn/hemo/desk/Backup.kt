package cn.hemo.desk

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private val magic="SHBACKUP1".toByteArray(Charsets.US_ASCII)
private const val maxBackup=64*1024*1024
@Serializable data class BackupPayload(val schema:Int=1,val desk:Desk,val images:Map<String,String>,val pdfs:Map<String,String> = emptyMap(),val translations:Map<String,String> = emptyMap(),val audits:List<LocalAuditEvent> = emptyList())
data class RestoreBundle(val desk:Desk,val images:Map<String,ByteArray>,val pdfs:Map<String,ByteArray>,val legacy:Boolean,val translations:Map<String,String> = emptyMap(),val audits:List<LocalAuditEvent> = emptyList())
data class BackupMergeStats(val desk:Desk,val patientsAdded:Int,val patientsMerged:Int,val recordsAdded:Int,val recordsSkipped:Int)
private fun mergeText(a:String,b:String,label:String):String=when{
    a.isBlank()->b
    b.isBlank()||a==b->a
    else->error("备份合并冲突：$label 不一致，请先人工核对")
}
private fun mergeClinical(a:ClinicalMemory,b:ClinicalMemory)=ClinicalMemory(
    mergeText(a.primaryDisease,b.primaryDisease,"主要疾病"),
    mergeText(a.comorbidities,b.comorbidities,"合并症"),
    mergeText(a.allergies,b.allergies,"过敏史"),
    mergeText(a.intolerance,b.intolerance,"药物不耐受"),
    mergeText(a.priorTreatment,b.priorTreatment,"既往治疗"),
    mergeText(a.hospitalHistory,b.hospitalHistory,"住院史"),
    mergeText(a.residualUrine,b.residualUrine,"残余尿"),
    mergeText(a.confirmedNotes,b.confirmedNotes,"长期临床备注")
)
fun mergeBackupDesk(current:Desk,incoming:Desk):BackupMergeStats{
    validateDatabaseLayout(current);validateDatabaseLayout(incoming)
    val people=current.people.toMutableList()
    val ownerMap=mutableMapOf<String,String>()
    var addedPeople=0;var mergedPeople=0
    for(candidate in incoming.people){
        val sameId=people.firstOrNull{it.id==candidate.id}
        val hospitalMatches=people.filter{existing->candidate.hospitalIdentities.any{link->existing.hospitalIdentities.any{it.key()==link.key()}}}
        require(hospitalMatches.size<=1){"备份合并冲突：医院患者 ID 对应多个本机档案"}
        val byHospital=hospitalMatches.singleOrNull()
        val byCode=people.firstOrNull{it.code.equals(candidate.code,true)}
        require(sameId==null||byHospital==null||sameId.id==byHospital.id){"备份合并冲突：相同档案 ID 与医院患者 ID 指向不同患者"}
        require(byHospital==null||byCode==null||byHospital.id==byCode.id){"备份合并冲突：档案编号与医院患者 ID 指向不同患者"}
        require(sameId==null||byCode==null||sameId.id==byCode.id){"备份合并冲突：内部档案 ID 与档案编号指向不同患者"}
        val target=sameId?:byHospital?:byCode
        if(target==null){
            require(people.none{it.code.equals(candidate.code,true)}){"备份合并冲突：档案编号重复"}
            people+=candidate
            ownerMap[candidate.id]=candidate.id
            addedPeople++
        }else{
            require(identityText(target.name).equals(identityText(candidate.name),true)){"备份合并冲突：同一患者标识对应的姓名不同"}
            if(target.sex.isNotBlank()&&candidate.sex.isNotBlank())require(target.sex==candidate.sex){"备份合并冲突：性别不同"}
            if(sameId!=null)require(target.code.equals(candidate.code,true)){"备份合并冲突：同一内部 ID 的档案编号不同"}
            val reviews=target.reviews.associateBy{it.date}.toMutableMap()
            candidate.reviews.forEach{row->
                val old=reviews[row.date]
                require(old==null||old==row){"备份合并冲突：同一日期的透析随访数据不同"}
                reviews[row.date]=row
            }
            val identities=(target.hospitalIdentities+candidate.hospitalIdentities).distinctBy{it.key()}
            val merged=target.copy(
                schedule=mergeText(target.schedule,candidate.schedule,"透析班次"),
                history=mergeText(target.history,candidate.history,"既往病史备注"),
                sex=mergeText(target.sex,candidate.sex,"性别"),
                age=mergeText(target.age,candidate.age,"年龄"),
                firstDate=mergeText(target.firstDate,candidate.firstDate,"首次透析日期"),
                reviews=reviews.values.sortedByDescending{it.date},
                clinical=mergeClinical(target.clinical,candidate.clinical),
                hospitalIdentities=identities
            )
            people[people.indexOfFirst{it.id==target.id}]=merged
            ownerMap[candidate.id]=target.id
            mergedPeople++
        }
    }
    val records=current.records.toMutableList()
    var addedRecords=0;var skippedRecords=0
    for(source in incoming.records){
        val owner=if(source.kind=="资料")"" else ownerMap[source.owner]?:error("备份合并冲突：记录找不到所属患者")
        val candidate=source.copy(owner=owner)
        val old=records.firstOrNull{it.id==candidate.id}
        if(old!=null){
            require(old==candidate){"备份合并冲突：记录 ID 相同但内容不同，未覆盖本机记录"}
            skippedRecords++
        }else{records+=candidate;addedRecords++}
    }
    val mapping=linkedMapOf<String,DrugComposition>()
    (current.drugMappings+incoming.drugMappings).forEach{m->
        val key=listOf(m.productId,m.manufacturer,m.name.trim().lowercase()).joinToString("|")
        val old=mapping[key]
        require(old==null||old==m){"备份合并冲突：药品成分映射不同"}
        mapping[key]=m
    }
    val merged=current.copy(people=people,records=records,drugMappings=mapping.values.toList(),
        connections=current.connections,activeChannel=current.activeChannel,studyRoutes=current.studyRoutes,
        appLockEnabled=current.appLockEnabled,remindersEnabled=current.remindersEnabled)
    validateDatabaseLayout(merged)
    merged.records.forEach{validateCareRecord(it,merged.records);validateMedicationHistory(it)}
    return BackupMergeStats(merged,addedPeople,mergedPeople,addedRecords,skippedRecords)
}
private fun passwordKey(password:String,salt:ByteArray):SecretKeySpec{
    require(password.length>=12){"备份密码至少12字符"}
    val spec=PBEKeySpec(password.toCharArray(),salt,310000,256)
    return try{SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded,"AES")}
    finally{spec.clearPassword()}
}
fun encryptBackup(plain:ByteArray,password:String):ByteArray{
    require(plain.size<=maxBackup-128){"备份超过64MB，请减少测试资料"}
    val rng=SecureRandom()
    val salt=ByteArray(16).also(rng::nextBytes)
    val iv=ByteArray(12).also(rng::nextBytes)
    val c=Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.ENCRYPT_MODE,passwordKey(password,salt),GCMParameterSpec(128,iv))
    c.updateAAD(magic+salt+iv)
    return magic+salt+iv+c.doFinal(plain)
}
fun decryptBackup(encrypted:ByteArray,password:String):ByteArray{
    require(encrypted.size in (magic.size+44)..maxBackup&&encrypted.copyOfRange(0,magic.size).contentEquals(magic)){"不是支持的加密备份"}
    val salt=encrypted.copyOfRange(magic.size,magic.size+16)
    val iv=encrypted.copyOfRange(magic.size+16,magic.size+28)
    val c=Cipher.getInstance("AES/GCM/NoPadding")
    c.init(Cipher.DECRYPT_MODE,passwordKey(password,salt),GCMParameterSpec(128,iv))
    c.updateAAD(magic+salt+iv)
    return c.doFinal(encrypted,magic.size+28,encrypted.size-magic.size-28)
}
private fun imageIds(d:Desk):Set<String> = d.records.flatMap{it.photo.split(",").filter(String::isNotBlank)}.toSet()
fun sanitizedBackupDesk(d:Desk)=d.copy(connections=emptyMap(),studyRoutes=emptyMap(),appLockEnabled=false,remindersEnabled=false)
fun validateBackup(payload:BackupPayload):Map<String,ByteArray>{
    require(payload.schema in 1..5&&payload.desk.connections.isEmpty()&&payload.desk.studyRoutes.isEmpty()){"不支持的备份或含接口配置"}
    val d=payload.desk
    validateHospitalIdentities(d.people)
    require(payload.schema>=4||payload.audits.isEmpty()){"旧备份不能包含操作历史"}
    validateAuditSnapshot(payload.audits)
    require(d.people.size<=10000&&d.records.size<=100000&&d.people.map{it.id}.distinct().size==d.people.size&&d.records.map{it.id}.distinct().size==d.records.size){"档案或记录数量异常"}
    require(d.people.map{it.code.lowercase()}.distinct().size==d.people.size&&d.people.all{it.id.isNotBlank()&&it.name.isNotBlank()&&it.code.isNotBlank()}){"档案标识不合法"}
    require(d.records.all{it.id.isNotBlank()&&it.title.isNotBlank()&&runCatching{java.time.LocalDate.parse(it.date)}.isSuccess&&if(it.kind=="资料")it.owner.isBlank() else d.people.any{p->p.id==it.owner}}){"记录日期或归属不合法"}
    validateDatabaseLayout(d)
    d.records.forEach{validateCareRecord(it,d.records);validateMedicationHistory(it)}
    val ids=imageIds(d)
    require(ids==payload.images.keys&&ids.all{it!="state"&&it.matches(Regex("[a-zA-Z0-9-]{1,80}"))}){"附件索引异常"}
    return payload.images.mapValues{(_,encoded)->Base64.getDecoder().decode(encoded).also{require(it.isNotEmpty()&&it.size<=30*1024*1024){"附件损坏或过大"}}}
}
internal fun validateBackupPdfs(payload:BackupPayload):Map<String,ByteArray>{
    if(payload.schema==1){require(payload.pdfs.isEmpty());return emptyMap()}
    val expected=payload.desk.records.map{it.pdfFile}.filter{it.isNotBlank()}.toSet()
    require(expected==payload.pdfs.keys&&expected.all{it.matches(Regex("[a-zA-Z0-9_.-]+\\.pdf"))}){"PDF 附件索引不一致"}
    var total=0L
    return payload.pdfs.mapValues{(_,encoded)->
        Base64.getDecoder().decode(encoded).also{bytes->
            require(bytes.size in 5..30*1024*1024&&bytes.copyOfRange(0,5).decodeToString()=="%PDF-"){"PDF 附件损坏"}
            total+=bytes.size
            require(total<=40*1024*1024){"PDF 附件过大"}
        }
    }
}
suspend fun writeBackup(ctx:Context,uri:Uri,vm:DeskModel,d:Desk,password:String)=withContext(Dispatchers.IO){
    val safe=sanitizedBackupDesk(d)
    val images=mutableMapOf<String,String>()
    var total=0L
    for(id in imageIds(safe)){
        val bytes=vm.image(id)?:error("存在缺失附件，未导出")
        total+=bytes.size
        require(total<=40*1024*1024){"附件超过40MB，本版不支持该大小的备份"}
        images[id]=Base64.getEncoder().encodeToString(bytes)
    }
    val pdfs=mutableMapOf<String,String>()
    for(name in safe.records.map{it.pdfFile}.filter{it.isNotBlank()}.distinct()){
        val bytes=SecureDocuments.bytes(ctx,name)?:error("存在缺失 PDF，未导出")
        require(bytes.size<=30*1024*1024){"单个 PDF 超过30MB备份限制"}
        total+=bytes.size
        require(total<=40L*1024*1024&&bytes.size>=5&&bytes.copyOfRange(0,5).decodeToString()=="%PDF-"){"PDF 文件无效或过大"}
        pdfs[name]=Base64.getEncoder().encodeToString(bytes)
    }
    val translations=TranslationArchive.snapshot(40L*1024*1024-total)
    val audits=validateAuditSnapshot(vm.auditSnapshot())
    val bytes=encryptBackup(Json.encodeToString(BackupPayload(schema=5,desk=safe,images=images,pdfs=pdfs,translations=translations,audits=audits)).toByteArray(),password)
    ctx.contentResolver.openOutputStream(uri,"w")?.use{it.write(bytes)}?:error("无法打开输出文件")
}
suspend fun readBackup(ctx:Context,uri:Uri,password:String):RestoreBundle = withContext(Dispatchers.IO){
    val data=ctx.contentResolver.openInputStream(uri)?.use{input->
        val out=ByteArrayOutputStream();val buf=ByteArray(8192)
        while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=maxBackup){"备份文件过大"};out.write(buf,0,n)}
        out.toByteArray()
    }?:error("无法读取备份")
    val payload=Json.decodeFromString<BackupPayload>(decryptBackup(data,password).decodeToString())
    val images=validateBackup(payload);val pdfs=validateBackupPdfs(payload)
    require(images.values.sumOf{it.size.toLong()}+pdfs.values.sumOf{it.size.toLong()}<=40L*1024*1024){"附件总量过大"}
    require(payload.schema>=3||payload.translations.isEmpty()){"旧备份包含未知译文数据"}
    val translations=validateTranslationSnapshot(payload.translations)
    require(payload.schema>=4||payload.audits.isEmpty()){"旧备份包含未知操作历史"}
    val audits=validateAuditSnapshot(payload.audits)
    require(images.values.sumOf{it.size.toLong()}+pdfs.values.sumOf{it.size.toLong()}+translations.values.sumOf{it.toByteArray().size.toLong()}<=40L*1024*1024){"附件及译文总量过大"}
    RestoreBundle(payload.desk,images,pdfs,payload.schema==1,translations,audits)
}
@Composable fun BackupScreen(vm:DeskModel,d:Desk){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var password by remember{mutableStateOf("")}
    var repeat by remember{mutableStateOf("")}
    var status by remember{mutableStateOf("")}
    var working by remember{mutableStateOf(false)}
    var restore by remember{mutableStateOf<RestoreBundle?>(null)}
    val mergePreview by produceState<Result<BackupMergeStats>?>(null,restore,d){
        value=restore?.let{payload->withContext(Dispatchers.IO){runCatching{mergeBackupDesk(d,payload.desk)}}}
    }
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        if(uri!=null){working=true;scope.launch{
            try{writeBackup(ctx,uri,vm,d,password);status="加密备份已保存。请妥善保存密码。"}
            catch(e:CancellationException){throw e}
            catch(e:Exception){status="导出失败，可能存在未完成文件："+(e.message?:"请检查空间")}
            finally{working=false;password="";repeat=""}
        }}
    }
    val import=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null){working=true;scope.launch{
            try{restore=readBackup(ctx,uri,password);status="备份已解密并校验，等待确认"}
            catch(e:CancellationException){throw e}
            catch(e:Exception){status="无法恢复：密码错误、文件损坏或格式不兼容。未修改数据。"}
            finally{working=false;password="";repeat=""}
        }}
    }
    OutlinedTextField(password,{password=it},label={Text("备份密码（至少12字符）")},visualTransformation=PasswordVisualTransformation(),enabled=!working,modifier=Modifier.fillMaxWidth())
    OutlinedTextField(repeat,{repeat=it},label={Text("重复密码（导出时）")},visualTransformation=PasswordVisualTransformation(),enabled=!working,modifier=Modifier.fillMaxWidth())
    Button(onClick={export.launch("SmartHemodialysis-"+today()+".shbackup")},enabled=!working&&password.length>=12&&password==repeat){Text("导出加密备份")}
    OutlinedButton(onClick={import.launch(arrayOf("application/octet-stream","*/*"))},enabled=!working&&password.length>=12){Text("选择备份并核验")}
    Label("可恢复到空档案，也可与本机数据安全合并。身份或记录内容冲突时会中止，不覆盖现有记录。",13,Muted)
    Label("新备份包含已关联 PDF、图片、译文缓存及完整本机操作历史；附件与译文合计最多40MB，整体64MB。旧版备份仍可恢复。",13,Muted)
    if(working)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(status.isNotBlank())Label(status,14,Ocean)
    if(vm.error.isNotBlank())Label(vm.error,13,Peach)
    restore?.let{payload->
        val empty=d.people.isEmpty()&&d.records.isEmpty()
        val preview=mergePreview
        AlertDialog(onDismissRequest={restore=null},title={Text(if(empty)"确认恢复备份" else "确认合并备份")},
            text={
                Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                    if(empty)Label("将恢复 "+payload.desk.people.size+" 份档案和 "+payload.desk.records.size+" 条记录。",14,Ink)
                    else if(preview?.isSuccess==true){
                        val stats=preview.getOrThrow()
                        Label("新增患者 "+stats.patientsAdded+" 人；匹配合并 "+stats.patientsMerged+" 人。",14,Ink)
                        Label("新增记录 "+stats.recordsAdded+" 条；完全相同而跳过 "+stats.recordsSkipped+" 条。",14,Ink)
                    }else Label("无法安全合并："+(preview?.exceptionOrNull()?.message?:"正在校验") ,13,Peach)
                    Label("附件："+payload.images.size+" 张图片、"+payload.pdfs.size+" 份 PDF、"+payload.translations.size+" 条译文。"+if(payload.legacy)"旧备份不含 PDF。" else "",12,Muted)
                    Label("本机接口、应用锁和提醒设置会保留。备份中的患者身份冲突、同 ID 不同内容、附件同名不同内容均会中止，不会覆盖本机数据。",12,Muted)
                }
            },
            confirmButton={TextButton(onClick={
                if(!empty&&preview?.isSuccess!=true){status="合并冲突，未修改任何数据。"}
                else scope.launch{
                    working=true
                    try{
                        if(empty){
                            vm.write(payload.desk.copy(connections=d.connections,activeChannel=d.activeChannel,studyRoutes=d.studyRoutes,appLockEnabled=d.appLockEnabled,remindersEnabled=d.remindersEnabled),
                                payload.images,restoredPdfs=payload.pdfs,restoredTranslations=payload.translations,restoredAudits=payload.audits){status="备份恢复已保存"}
                        }else{
                            val stats=preview!!.getOrThrow()
                            val images=linkedMapOf<String,ByteArray>()
                            val pdfs=linkedMapOf<String,ByteArray>()
                            val translations=linkedMapOf<String,String>()
                            withContext(Dispatchers.IO){
                                payload.images.forEach{(id,bytes)->
                                    val old=vm.image(id)
                                    if(old==null)images[id]=bytes else require(old.contentEquals(bytes)){"图片 ID 冲突，未覆盖现有图片"}
                                }
                                payload.pdfs.forEach{(name,bytes)->
                                    val old=SecureDocuments.bytes(ctx,name)
                                    if(old==null)pdfs[name]=bytes else require(old.contentEquals(bytes)){"PDF 文件名冲突，未覆盖现有文件"}
                                }
                                val existing=TranslationArchive.snapshot(40L*1024*1024)
                                payload.translations.forEach{(key,value)->
                                    val old=existing[key]
                                    if(old==null)translations[key]=value else require(old==value){"译文缓存键冲突，未覆盖现有译文"}
                                }
                            }
                            val audits=(vm.auditSnapshot()+payload.audits).distinctBy{it.at+"|"+it.action+"|"+it.changedPatientIds.joinToString()+"|"+it.changedRecordIds.joinToString()}.sortedBy{it.at}.takeLast(50000)
                            vm.write(stats.desk,images,restoredPdfs=pdfs,restoredTranslations=translations,restoredAudits=validateAuditSnapshot(audits)){
                                status="安全合并完成：新增患者 "+stats.patientsAdded+" 人，合并患者 "+stats.patientsMerged+" 人，新增记录 "+stats.recordsAdded+" 条。"
                            }
                        }
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){status="合并失败，未覆盖本机数据："+(e.message?:"请检查备份附件")}
                    finally{working=false}
                    restore=null
                }
            },enabled=empty||preview?.isSuccess==true){Text(if(empty)"确认恢复" else "确认合并")}},
            dismissButton={TextButton({restore=null}){Text("取消")}}
        )
    }
}
