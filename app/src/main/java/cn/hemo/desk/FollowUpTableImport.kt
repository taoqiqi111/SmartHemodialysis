package cn.hemo.desk

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class FollowUpCandidate(
    val name:String,val number:String,val patient:Patient?,val isNew:Boolean,
    val reviews:List<DialysisReview>,val warning:String
)
private fun extractFollowUpName(raw:String):String?=
    Regex("""(?:患者姓名|姓名)\s*[:：]?\s*([^\s,，;；|]+)""").find(raw)?.groupValues?.get(1)
private fun extractFollowUpId(raw:String):String?=
    Regex("""(?:患者\s*ID|医院\s*ID|病人\s*ID|患者编号|病人编号|住院号|病案号|就诊卡号|编号|\bID\b)\s*[:：#]?\s*([A-Za-z0-9][A-Za-z0-9._/-]{0,79})""",RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
private fun hasReviewData(r:DialysisReview)=listOf(r.access,r.signs,r.hd,r.hdf,r.hp,r.hdModel,r.hdfModel,r.anticoagulant,r.dryKg).any{it.isNotBlank()}
private fun appendUnique(old:String,new:String,max:Int=2000):String=
    listOf(old.trim(),new.trim()).filter{it.isNotBlank()}.distinct().joinToString("\n").take(max)

internal fun mergeFollowUpReview(old:DialysisReview?,incoming:DialysisReview):Pair<DialysisReview,List<String>>{
    if(old==null)return incoming to emptyList()
    val conflicts=mutableListOf<String>()
    fun pick(label:String,a:String,b:String):String{
        if(a.isBlank())return b
        if(b.isBlank()||a.trim()==b.trim())return a
        conflicts+=label
        return a
    }
    return old.copy(
        access=pick("血管通路",old.access,incoming.access),
        signs=pick("临床表现",old.signs,incoming.signs),
        hd=pick("HD频率",old.hd,incoming.hd),
        hdf=pick("HDF频率",old.hdf,incoming.hdf),
        hp=pick("HP频率",old.hp,incoming.hp),
        hdModel=pick("HD型号",old.hdModel,incoming.hdModel),
        hdfModel=pick("HDF型号",old.hdfModel,incoming.hdfModel),
        anticoagulant=pick("抗凝剂",old.anticoagulant,incoming.anticoagulant),
        dryKg=pick("干体重",old.dryKg,incoming.dryKg)
    ) to conflicts
}
internal fun buildFollowUpCandidate(
    row:FollowUpGridRow,dates:List<String>,hospital:String,people:List<Patient>
):FollowUpCandidate{
    val raw=row.firstColumn.trim()
    val starter=Patient(code="IMPORT-TEMP",name="待核对")
    val parsed=parsePatientInfo(raw,starter,DialysisReview(date=dates.firstOrNull()?:today()))
    val name=row.nameOverride.ifBlank{extractFollowUpName(raw)?:parsed.patient.name.takeIf{it!="待核对"}.orEmpty()}
    val number=row.numberOverride.ifBlank{extractFollowUpId(raw).orEmpty()}
    val warnings=mutableListOf<String>()
    if(hospital.isBlank())warnings+="请填写患者ID所属医院（含院区）"
    if(name.isBlank())warnings+="未识别姓名，请手动填写"
    if(number.isBlank())warnings+="未识别医院患者ID，请手动填写；不能使用样本号"
    val baselineDate=parsed.patient.firstDate.ifBlank{dates.firstOrNull().orEmpty()}
    val reviews=linkedMapOf<String,DialysisReview>()
    val baseline=parsed.review.copy(date=baselineDate)
    if(baselineDate.isNotBlank()&&hasReviewData(baseline))reviews[baselineDate]=baseline
    dates.forEach{date->
        val cell=row.values[date].orEmpty().trim()
        if(cell.isBlank())return@forEach
        val item=parsePatientInfo(cell,parsed.patient,DialysisReview(date=date))
        var incoming=item.review.copy(date=date)
        if(!hasReviewData(incoming))incoming=incoming.copy(signs=cell)
        val (merged,conflicts)=mergeFollowUpReview(reviews[date],incoming)
        reviews[date]=merged
        if(conflicts.isNotEmpty())warnings+="日期 $date 的随访数据与第一列基线冲突："+conflicts.distinct().joinToString("、")
    }
    if(reviews.isEmpty())warnings+="没有识别到可保存的透析基线或日期随访内容"
    if(parsed.patient.firstDate.isNotBlank()&&reviews.keys.any{it<parsed.patient.firstDate})
        warnings+="存在早于首次透析日期的随访记录，请核对日期"
    val note="随访表第一列原文："+raw
    val identity=if(hospital.isNotBlank()&&number.isNotBlank())HospitalIdentity(hospital.trim(),number)else null
    val exact=identity?.let{link->people.filter{p->p.hospitalIdentities.any{it.key()==link.key()}}}.orEmpty()
    if(exact.size>1)warnings+="医院患者ID对应多个档案，禁止自动关联"
    if(exact.size==1){
        val old=exact.single()
        if(old.archived)warnings+="匹配到已归档档案，请先人工恢复档案"
        if(name.isNotBlank()&&!old.name.equals(name,true))warnings+="患者姓名与医院ID对应档案不一致"
        if(old.sex.isNotBlank()&&parsed.patient.sex.isNotBlank()&&old.sex!=parsed.patient.sex)warnings+="性别与已有档案不一致"
        if(old.age.isNotBlank()&&parsed.patient.age.isNotBlank()&&old.age!=parsed.patient.age)warnings+="年龄与已有档案不一致"
        if(old.firstDate.isNotBlank()&&parsed.patient.firstDate.isNotBlank()&&old.firstDate!=parsed.patient.firstDate)warnings+="首次透析日期与已有档案不一致"
        val mergedReviews=old.reviews.associateBy{it.date}.toMutableMap()
        reviews.values.forEach{incoming->
            val (merged,conflicts)=mergeFollowUpReview(mergedReviews[incoming.date],incoming)
            if(conflicts.isNotEmpty())warnings+="日期 "+incoming.date+" 已有随访记录冲突："+conflicts.distinct().joinToString("、")
            mergedReviews[incoming.date]=merged
        }
        val updated=old.copy(
            sex=old.sex.ifBlank{parsed.patient.sex},
            age=old.age.ifBlank{parsed.patient.age},
            schedule=old.schedule.ifBlank{parsed.patient.schedule},
            firstDate=old.firstDate.ifBlank{parsed.patient.firstDate},
            history=appendUnique(old.history,parsed.patient.history,500),
            reviews=mergedReviews.values.sortedByDescending{it.date},
            clinical=old.clinical.copy(confirmedNotes=appendUnique(old.clinical.confirmedNotes,note,4000))
        )
        return FollowUpCandidate(name,number,if(warnings.isEmpty())updated else null,false,reviews.values.toList(),warnings.distinct().joinToString("；"))
    }
    if(exact.isEmpty()&&name.isNotBlank()&&people.any{it.name.equals(name,true)})
        warnings+="存在同名档案但医院患者ID不同，必须先人工核对，不能自动新建"
    val newPatient=if(warnings.isEmpty()&&identity!=null){
        Patient(code="HD-"+uid().take(12).uppercase(),name=name,sex=parsed.patient.sex,age=parsed.patient.age,
            schedule=parsed.patient.schedule,history=parsed.patient.history,firstDate=parsed.patient.firstDate,
            reviews=reviews.values.sortedByDescending{it.date},
            clinical=ClinicalMemory(confirmedNotes=note),hospitalIdentities=listOf(identity))
    }else null
    return FollowUpCandidate(name,number,newPatient,true,reviews.values.toList(),warnings.distinct().joinToString("；"))
}
internal fun buildFollowUpCandidates(rows:List<FollowUpGridRow>,dates:List<String>,hospital:String,people:List<Patient>):List<FollowUpCandidate>{
    val out=rows.map{buildFollowUpCandidate(it,dates,hospital,people)}
    return out.mapIndexed{i,c->
        val duplicateId=c.number.isNotBlank()&&out.count{it.number==c.number}>1
        val duplicateName=c.name.isNotBlank()&&out.count{it.name.equals(c.name,true)}>1
        if(duplicateId||duplicateName)c.copy(patient=null,warning=listOf(c.warning,"表格内存在重复患者ID或姓名，需人工核对").filter{it.isNotBlank()}.distinct().joinToString("；"))else c
    }
}
internal fun appendFollowUpRows(d:Desk,hospital:String,rows:List<FollowUpGridRow>,dates:List<String>,selected:Set<Int>):Desk{
    require(selected.isNotEmpty()){"请至少选择一行"}
    val candidates=buildFollowUpCandidates(rows,dates,hospital,d.people)
    require(selected.all{it in candidates.indices}){"选择的行号无效"}
    require(selected.all{candidates[it].warning.isBlank()&&candidates[it].patient!=null}){"所选行存在身份或随访数据冲突，请先核对"}
    var out=d
    selected.sorted().forEach{out=out.upsert(candidates[it].patient!!)}
    return out
}

@Composable fun FollowUpTableImport(d:Desk,save:(Desk)->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var hospital by remember{mutableStateOf("")}
    var pages by remember{mutableStateOf(emptyList<Page>())}
    var dates by remember{mutableStateOf(emptyList<String>())}
    var rows by remember{mutableStateOf(emptyList<FollowUpGridRow>())}
    var selected by remember{mutableStateOf(emptySet<Int>())}
    var confirmed by remember{mutableStateOf(false)}
    var working by remember{mutableStateOf(false)}
    var progress by remember{mutableStateOf("")}
    var status by remember{mutableStateOf("")}
    val candidates=remember(rows,dates,hospital,d.people){buildFollowUpCandidates(rows,dates,hospital,d.people)}
    val album=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        if(uris.isNotEmpty()){
            if(uris.size>6)status="每次最多选择6张随访表图片"
            else{
                working=true;progress="正在读取随访表"
                scope.launch{
                    try{
                        val scanned=uris.map{scan(ctx,it,onProgress={progress=it})}
                        val combined=combineFollowUpGrids(scanned.map{parseFollowUpGrid(it.cells)},8)
                        pages=scanned;dates=combined.dates;rows=combined.rows
                        selected=emptySet();confirmed=false
                        status=(scanned.map{it.error}+combined.warnings).filter{it.isNotBlank()}.distinct().joinToString("；")
                        if(rows.isEmpty()&&status.isBlank())status="未识别到可导入的数据行，请检查图片"
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){status="识别失败："+(e.message?: "请重试")}
                    finally{working=false;progress=""}
                }
            }
        }
    }
    CardArea{
        Label("随访表批量导入",18,bold=true)
        Label("按表头识别全部日期列，只处理数据行前8行。第一列解析为患者个人信息及透析基线，逐行人工核对后一次性保存。",13,Muted)
        Field("患者ID所属医院（含院区）",hospital){hospital=it;selected=emptySet();confirmed=false}
        OutlinedButton({album.launch(arrayOf("image/*"))},enabled=!working){Text("选择随访表图片")}
        if(working)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(progress.isNotBlank())Label(progress,13,Ocean)
        pages.forEach{Picture(it.bytes);if(it.error.isNotBlank())Label(it.error,12,Peach)}
        if(dates.isNotEmpty())Label("识别到 "+dates.size+" 个日期列："+dates.joinToString("、"),13,Ocean)
        if(status.isNotBlank())Label(status,13,Peach)
    }
    rows.forEachIndexed{i,row->
        val c=candidates[i]
        var expanded by remember(i,row.firstColumn){mutableStateOf(i==0)}
        CardArea{
            Row(verticalAlignment=Alignment.CenterVertically){
                Checkbox(i in selected,{v->selected=if(v)selected+i else selected-i;confirmed=false},enabled=c.warning.isBlank())
                Column(Modifier.weight(1f)){
                    Label("第 "+(i+1)+" 行 · "+c.name.ifBlank{"姓名待核对"},15,bold=true)
                    Label("医院患者ID："+c.number.ifBlank{"未识别"},12,Muted)
                }
                Label(if(c.isNew)"新建档案" else "关联档案",12,Ocean)
            }
            Field("患者姓名（可修正）",c.name){value->
                rows=rows.mapIndexed{j,x->if(i==j)x.copy(nameOverride=value)else x};selected=selected-i;confirmed=false
            }
            Field("医院患者ID（保留前导零，可修正）",c.number){value->
                rows=rows.mapIndexed{j,x->if(i==j)x.copy(numberOverride=value)else x};selected=selected-i;confirmed=false
            }
            Field("第一列个人信息及透析基线",row.firstColumn,true){value->
                rows=rows.mapIndexed{j,x->if(i==j)x.copy(firstColumn=value,nameOverride="",numberOverride="")else x};selected=selected-i;confirmed=false
            }
            Label("将保存 "+c.reviews.size+" 条基线/日期随访记录。",12,Muted)
            TextButton({expanded=!expanded}){Text(if(expanded)"收起日期明细" else "展开全部日期明细")}
            if(expanded)dates.forEach{date->
                Field(date,row.values[date].orEmpty(),true){value->
                    rows=rows.mapIndexed{j,x->if(i==j)x.copy(values=x.values+(date to value))else x};selected=selected-i;confirmed=false
                }
            }
            if(c.warning.isNotBlank())Label(c.warning,12,Peach)
        }
    }
    if(rows.isNotEmpty()){
        Row(verticalAlignment=Alignment.CenterVertically){
            Checkbox(confirmed,{confirmed=it})
            Text("已核对医院、前8行患者身份、第一列基线、全部日期及随访数值")
        }
        Button(onClick={
            runCatching{appendFollowUpRows(d,hospital,rows,dates,selected)}.onSuccess(save).onFailure{status=it.message.orEmpty()}
        },enabled=confirmed&&selected.isNotEmpty()&&hospital.isNotBlank()&&!working,modifier=Modifier.fillMaxWidth()){
            Text("保存所选前8行及全部日期随访")
        }
    }
}
