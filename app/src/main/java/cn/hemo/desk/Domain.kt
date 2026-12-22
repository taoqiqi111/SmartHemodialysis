package cn.hemo.desk

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.UUID

fun uid() = UUID.randomUUID().toString()
fun today() = LocalDate.now().toString()
@Serializable data class Patient(val id:String=uid(),val code:String,val name:String,val schedule:String="",val history:String="",val archived:Boolean=false,
    val sex:String="",val age:String="",val firstDate:String="",val reviews:List<DialysisReview> = emptyList(),val clinical:ClinicalMemory=ClinicalMemory(),val hospitalIdentities:List<HospitalIdentity> = emptyList()){
    fun withReview(row:DialysisReview)=copy(reviews=(reviews.filterNot{it.date==row.date}+row).sortedByDescending{it.date})
    fun summary()=listOf(code,sex,age.takeIf{it.isNotBlank()}?.plus(" 岁").orEmpty(),schedule).filter{it.isNotBlank()}.joinToString("  ")
}
@Serializable data class ClinicalMemory(val primaryDisease:String="",val comorbidities:String="",val allergies:String="",val intolerance:String="",val priorTreatment:String="",val hospitalHistory:String="",val residualUrine:String="",val confirmedNotes:String="")
@Serializable data class StudyRoute(val channel:String="",val model:String="")
@Serializable data class DocumentInfo(val format:String="",val completeness:String="未核验",val version:String="",val manufacturer:String="",val product:String="",val approvalNumber:String="",val barcode:String="",val barcodeFormat:String="")
@Serializable data class DialysisReview(
    val date:String=today(),val access:String="",val signs:String="",
    val hd:String="",val hdf:String="",val hp:String="",val hdModel:String="",val hdfModel:String="",
    val anticoagulant:String="",val dryKg:String=""
)
@Serializable data class ResultRow(val key:String,val value:String,val unit:String,val reference:String="",val flag:String="")
@Serializable data class LabMetadata(val reportedName:String="",val reportedId:String="",val sampleDate:String="",val sampleTime:String="",val institution:String="",val specimen:String="",val method:String="",val verified:Boolean=false,val idIssuer:String="",val reportedSex:String="",val reportedAge:String="")
@Serializable data class MedicationPlanSnapshot(
    val ingredient:String="",val product:String="",val dose:String="",val unit:String="mg",
    val frequency:String="",val route:String="",val timing:String="",val indication:String="",
    val phase:String="",val reviewNote:String="",val composition:DrugComposition?=null,
    val approvalNumber:String="",val barcode:String="",val changeReason:String=""
)
@Serializable data class MedicationVersion(
    val version:Int,val savedAt:String,val title:String,val date:String,val group:String,
    val notes:String,val source:String,val plan:MedicationPlanSnapshot,val reason:String
)
@Serializable data class MedicationPlan(
    val ingredient:String="",val product:String="",val dose:String="",val unit:String="mg",
    val frequency:String="",val route:String="",val timing:String="",val indication:String="",
    val phase:String="",val reviewNote:String="",val composition:DrugComposition?=null,
    val approvalNumber:String="",val barcode:String="",val changeReason:String="",
    val version:Int=1,val history:List<MedicationVersion> = emptyList()
){
    fun snapshot()=MedicationPlanSnapshot(ingredient,product,dose,unit,frequency,route,timing,indication,phase,reviewNote,composition,approvalNumber,barcode,changeReason)
}
@Serializable data class Record(
    val id:String=uid(),val owner:String,val kind:String,val title:String,val date:String= today(),
    val notes:String="",val group:String="",val rows:List<ResultRow> = emptyList(),
    val photo:String="",val done:Boolean=false,val source:String="",val tags:String="",val labMetadata:LabMetadata=LabMetadata(),val documentInfo:DocumentInfo=DocumentInfo(),val medication:MedicationPlan=MedicationPlan(),val richHtml:String="",val pdfFile:String="",val specialty:SpecialtyFields=SpecialtyFields(),val treatmentPrescription:TreatmentPrescription?=null,val treatmentSession:TreatmentSession?=null,val accessEvent:AccessEvent?=null,val followup:FollowupLink?=null,val education:EducationEntry?=null
)
@Serializable data class Desk(val people:List<Patient> = emptyList(),val records:List<Record> = emptyList(),val connections:Map<String,Channel> = emptyMap(),val activeChannel:String="硅基流动",val studyRoutes:Map<String,StudyRoute> = emptyMap(),val drugMappings:List<DrugComposition> = emptyList(),val appLockEnabled:Boolean=false,val remindersEnabled:Boolean=false) {
    fun forPerson(id:String)=records.filter{it.owner==id && it.kind!="资料"}.sortedByDescending{it.date}
    fun upsert(p:Patient):Desk {
        require(p.name.isNotBlank() && p.code.isNotBlank()){"请填写姓名并检查档案编号"}
        require(p.age.isBlank() || (p.age.all{it in '0'..'9'} && (p.age.toIntOrNull() ?: -1) in 0..150)){"年龄请填写 0 至 150 的整数"}
        require(p.reviews.all{it.dryKg.isBlank() || (it.dryKg.matches(Regex("[0-9]+([.][0-9]+)?")) && it.dryKg.toDoubleOrNull()?.let{v->v.isFinite() && v>0}==true)}){"干体重请填写大于 0 的数字，单位 kg"}
        require(p.firstDate.isBlank() || p.reviews.all{it.date>=p.firstDate}){"记录日期不能早于首次透析时间"}
        require(people.none {it.id!=p.id && it.code.equals(p.code,true)}){"编号已存在，请核对档案"}
        val updated=people.filterNot{it.id==p.id}+p
        validateHospitalIdentities(updated)
        return copy(people=updated)
    }
    fun save(r:Record):Desk {
        require(r.title.isNotBlank()){"请填写标题"}
        require(runCatching{LocalDate.parse(r.date)}.isSuccess){"请检查日期，格式为 yyyy-MM-dd"}
        require(if(r.kind=="资料") r.owner=="" else people.any{it.id==r.owner&&!it.archived}){"请先选择有效的演示档案"}
        require(records.none{it.id==r.id && (it.owner!=r.owner || it.kind!=r.kind)}){"记录归属不一致"}
        validateSpecialty(r)
        validateCareRecord(r,records)
        if(r.kind=="化验"){
            val identity=checkLabIdentity(r.labMetadata,people.firstOrNull{it.id==r.owner},people)
            require(identity!=IdentityCheck.CONFLICT&&identity!=IdentityCheck.AMBIGUOUS){"报告身份冲突或不明确"}
            require(r.rows.isNotEmpty()){"请录入并核对至少一项化验"}
            require(r.rows.distinctBy{it.key}.size==r.rows.size){"存在同名项目，请补充标本或检测方法区分"}
            require(records.none{it.id!=r.id && it.owner==r.owner && it.date==r.date && it.group==r.group && it.rows==r.rows}){"相同化验已保存，请核对日期与阶段"}
        }
        val previous=records.firstOrNull{it.id==r.id}
        val saved=if(r.kind=="用药"){
            require(r.medication.version in 1..100000&&r.medication.history.size<=100){"用药版本历史数量异常"}
            require(r.medication.barcode.isBlank()||normalizeDrugBarcode(r.medication.barcode)!=null){"包装条码校验失败，请重新扫描或核对"}
            require(r.medication.approvalNumber.length<=120&&r.medication.changeReason.length<=500){"批准文号或变更原因过长"}
            if(previous==null)r.copy(medication=r.medication.copy(version=1,history=emptyList()))
            else{
                val old=previous.medication
                val changed=previous.title!=r.title||previous.date!=r.date||previous.group!=r.group||previous.notes!=r.notes||previous.source!=r.source||old.snapshot()!=r.medication.snapshot()
                if(changed){
                    val entry=MedicationVersion(old.version,java.time.Instant.now().toString(),previous.title,previous.date,previous.group,previous.notes,previous.source,old.snapshot(),r.medication.changeReason.ifBlank{"用药记录内容更新"})
                    r.copy(medication=r.medication.copy(version=old.version+1,history=(old.history+entry).takeLast(100)))
                }else r.copy(medication=r.medication.copy(version=old.version,history=old.history))
            }
        }else r
        validateMedicationHistory(saved)
        return copy(records=listOf(saved)+records.filterNot{it.id==saved.id})
    }
}
internal fun validateMedicationHistory(r:Record){
    if(r.kind!="用药")return
    require(r.medication.version in 1..100000&&r.medication.history.size<=100){"用药版本历史无效"}
    require(r.medication.history.map{it.version}.distinct().size==r.medication.history.size&&r.medication.history.all{it.version in 1 until r.medication.version&&it.title.isNotBlank()&&runCatching{java.time.Instant.parse(it.savedAt)}.isSuccess}){"用药历史版本或时间戳无效"}
}
fun labLine(row:ResultRow):String {
    val core=row.key+" "+row.value+" "+row.unit
    return if(row.reference.isBlank()&&row.flag.isBlank())core else core+" | "+row.reference+" | "+row.flag
}
fun parseLabs(text:String):List<ResultRow> = text.lines().filter{it.isNotBlank()}.mapIndexed { index, line ->
    val cells=line.split("|")
    require(cells.size<=3){"第 "+(index+1)+" 行附加字段过多"}
    val pieces=cells[0].trim().split(Regex("[,，\\s]+"),limit=3)
    require(pieces.size==3 && pieces[2].isNotBlank() && pieces[1].matches(Regex("[<>≤≥]?[+-]?[0-9]+(\\.[0-9]+)?"))){"第 "+(index+1)+" 行请按「项目 数值 单位」填写"}
    val reference=cells.getOrNull(1)?.trim().orEmpty()
    val flag=cells.getOrNull(2)?.trim().orEmpty()
    require(flag in listOf("","↑","↓","H","L","正常","异常","*")){"第 "+(index+1)+" 行异常标记无法识别，请核对"}
    ResultRow(pieces[0],pieces[1],pieces[2],reference,flag)
}
fun suggestions(raw:String):String = labDraft(raw).rows.joinToString("\n",transform=::labLine)
fun excerpts(items:List<Record>,query:String):List<Record>{
    val terms=query.trim().split(Regex("\\s+")).filter{it.isNotBlank()}
    return items.filter{r->r.kind=="资料" && terms.all{t->listOf(r.title,r.group,r.source,r.notes,r.tags).any{it.contains(t,true)}}}
}
fun combinePages(pages:List<String>):String{
    val lines=mutableListOf<String>()
    pages.forEach { page->
        val more=page.trim().lines().filter{it.isNotBlank()}
        val n=(minOf(lines.size,more.size) downTo 2).firstOrNull{lines.takeLast(it)==more.take(it)}?:0
        lines.addAll(more.drop(n))
    }
    return lines.joinToString("\n")
}
data class ParsedPatientDraft(val patient:Patient,val review:DialysisReview,val matchedCount:Int)
fun parsePatientInfo(raw:String,current:Patient,currentReview:DialysisReview):ParsedPatientDraft{
    var p=current
    var r=currentReview
    var count=0
    fun normDate(text:String):String?{
        val m=Regex("""(20\d{2}|19\d{2})\s*[年/\-.]\s*(\d{1,2})\s*[月/\-.]\s*(\d{1,2})""").find(text)?:return null
        val (y,mo,d)=m.destructured
        return runCatching{LocalDate.of(y.toInt(),mo.toInt(),d.toInt()).toString()}.getOrNull()
    }
    fun valueAfter(line:String,vararg labels:String):String?{
        for(label in labels){
            val regex=Regex("""(?:^|[\s,，;；])$label\s*[:：=]?\s*(.+)$""",RegexOption.IGNORE_CASE)
            val m=regex.find(line)
            if(m!=null){
                val v=m.groupValues[1].trim().trim('，',',',';','；','。')
                if(v.isNotBlank()) return v
            }
        }
        return null
    }
    raw.lines().map{it.trim()}.filter{it.isNotBlank()}.forEach{line->
        valueAfter(line,"患者姓名","姓名")?.let{v->
            val clean=v.split(Regex("""\s+(?:患者ID|医院ID|病人ID|性别|年龄|床号|编号|ID)""")).first().trim()
            if(clean.isNotBlank()){p=p.copy(name=clean.take(40));count++}
        }
        if(line.contains("性别")){
            when{
                Regex("""性别\s*[:：]?\s*男""").containsMatchIn(line)->{p=p.copy(sex="男");count++}
                Regex("""性别\s*[:：]?\s*女""").containsMatchIn(line)->{p=p.copy(sex="女");count++}
            }
        }
        Regex("""年龄\s*[:：]?\s*(\d{1,3})\s*岁?""").find(line)?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it in 0..150}?.let{
            p=p.copy(age=it.toString());count++
        }
        if(line.contains("首次透析")||line.contains("首透")||line.contains("开始透析")){
            normDate(line)?.let{p=p.copy(firstDate=it);count++}
        }else if(line.contains("记录日期")||line.contains("透析日期")||Regex("""^日期\s*[:：]""").containsMatchIn(line)){
            normDate(line)?.let{r=r.copy(date=it);count++}
        }
        valueAfter(line,"透析班次","班次","排班")?.let{p=p.copy(schedule=it.take(80));count++}
        valueAfter(line,"过敏史","背景","病史","备注")?.let{p=p.copy(history=it.take(500));count++}
        valueAfter(line,"血管通路","通路")?.let{r=r.copy(access=it.take(120));count++}
        valueAfter(line,"临床表现/体征","临床表现","体征","症状")?.let{r=r.copy(signs=it.take(300));count++}
        valueAfter(line,"HDF\\s*频率","HDF频率")?.let{r=r.copy(hdf=it.take(80));count++}
        valueAfter(line,"HD\\s*频率","HD频率")?.let{r=r.copy(hd=it.take(80));count++}
        valueAfter(line,"HP\\s*频率","HP频率")?.let{r=r.copy(hp=it.take(80));count++}
        valueAfter(line,"HDF\\s*型号","HDF型号")?.let{r=r.copy(hdfModel=it.take(80));count++}
        valueAfter(line,"HD\\s*型号","HD型号","透析器型号","透析器")?.let{r=r.copy(hdModel=it.take(80));count++}
        valueAfter(line,"抗凝剂","抗凝方式","抗凝")?.let{r=r.copy(anticoagulant=it.take(80));count++}
        Regex("""干体重\s*[:：]?\s*(\d+(?:\.\d+)?)""").find(line)?.groupValues?.get(1)?.let{v->
            if(v.toDoubleOrNull()?.let{it.isFinite()&&it>0}==true){r=r.copy(dryKg=v);count++}
        }
    }
    if(p.firstDate.isNotBlank()&&r.date<p.firstDate) r=r.copy(date=p.firstDate)
    return ParsedPatientDraft(p,r,count)
}
fun example():Desk{
    val p=Patient(code="SYNTH-01",name="示例甲",schedule="周一、三、五 · 上午",history="合成档案，仅供体验")
    val b=Patient(code="SYNTH-02",name="示例乙",schedule="周二、四、六 · 下午")
    val now=LocalDate.now()
    val records=mutableListOf(
        Record(owner=p.id,kind="复查",title="核对本月化验报告",notes="合成示例待办，非真实患者记录"),
        Record(owner=b.id,kind="复查",date=now.plusDays(2).toString(),title="整理透析记录",notes="合成示例待办，非真实患者记录"),
        Record(owner=p.id,kind="症状",title="透析中腹部不适",notes="合成事件，待记录时间和处理经过；非真实患者记录")
    )
    // Synthetic-only P2 fixtures let the emulator exercise the specialist screens without real patient data.
    val accessTimeline=listOf(60L to "建立",45L to "超声",30L to "日常检查",21L to "穿刺",14L to "日常检查",7L to "日常检查")
    accessTimeline.forEachIndexed{index,item->
        val date=now.minusDays(item.first)
        records+=Record(owner=p.id,kind="通路",title="合成 AVF 事件 · "+item.second,date=date.toString(),
            notes="合成演示数据，非真实临床记录",
            accessEvent=AccessEvent(accessId="SYNTH-AVF-01",type="AVF",side="左侧",site="前臂",
                event=item.second,accessStatus="使用中",establishedDate=if(index==0)date.toString() else "",
                lastCannulationDate=if(index==5)now.minusDays(2).toString() else "",
                thrill=if(index==5)"合成演示：可触及" else "",bruit=if(index==5)"合成演示：可闻" else "",
                flowMlMin=if(index==5)"680" else "",stenosisPercent=if(index==5)"10" else "",
                recirculationPercent=if(index==5)"3" else "",
                infectionAssessment=if(index==5)"合成数据；不代表实际感染评估" else "",
                ultrasound=if(index==5)"合成超声测量；非真实检查" else "",
                reviewer=if(index==5)"演示数据" else "",reviewedAt=if(index==5)date.toString() else "",
                nextReview=if(index==5)now.plusDays(14).toString() else "",
                outcome="合成演示事件"))
    }
    records+=Record(owner=p.id,kind="透析",title="合成透析治疗记录",date=now.minusDays(1).toString(),
        notes="合成示例，非真实临床数据",
        treatmentSession=TreatmentSession(
            prescription=TreatmentPrescription(modality="HD",minutes="240",bloodFlow="250",dialysateFlow="500",dialyzer="示例透析器",access="SYNTH-AVF-01",targetWeight="60",plannedUfMl="1800"),
            actualMinutes="240",preKg="61.8",postKg="60",machineUfMl="1800",actualBloodFlow="250",
            actualAnticoagulation="合成示例",preBun="24",postBun="8"))
    records+=Record(owner=p.id,kind="用药",title="合成用药记录（演示）",date=now.minusDays(3).toString(),
        notes="非真实处方，不可用于患者",
        medication=MedicationPlan(ingredient="示例成分",product="示例药品",dose="1",unit="片",frequency="每日一次",route="口服",timing="早餐后",indication="演示用途",reviewNote="非真实处方"))
    records+=Record(owner=p.id,kind="宣教",title="血管通路保护宣教（演示）",date=now.minusDays(10).toString(),
        notes="合成演示内容，非真实宣教记录",
        education=EducationEntry(topic="血管通路",adherence="未评估",barriers="合成演示数据",agreedPlan="演示计划，不代表真实医嘱",teachBack="演示数据",nextReview=now.plusDays(30).toString()))
    records+=listOf("102","109","106").mapIndexed{i,v->
        Record(owner=p.id,kind="化验",title="月度化验（合成示例）",group="透析前",date=now.minusMonths((2-i).toLong()).toString(),
            notes="合成数据，非真实化验报告",
            rows=parseLabs("Hb "+v+" g/L\\n血钾 "+listOf("4.4","4.6","4.5")[i]+" mmol/L\\n白蛋白 "+(34+i)+" g/L"))
    }
    return Desk(listOf(p,b),records)
}

fun asCsv(records:List<Record>):String {
    fun csvRow(values:List<String>)=values.joinToString(","){v->
        val text=if(v.trimStart().firstOrNull()  in listOf<Char?>('=','+','-','@')) "'$v" else v
        "\"" + text.replace("\"","\"\"") + "\""
    }+"\r\n"
    return buildString{
        append('\uFEFF')
        append(csvRow(listOf("演示数据 · 项目","单位")+records.map{it.date+" "+it.group}))
        records.flatMap{it.rows}.map{it.key to it.unit}.distinct().forEach{n->
            append(csvRow(listOf(n.first,n.second)+records.map{r->
                r.rows.find{it.key==n.first && it.unit==n.second}?.value.orEmpty()
            }))
        }
    }
}
