package cn.hemo.desk

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.UUID

fun uid() = UUID.randomUUID().toString()
fun today() = LocalDate.now().toString()
@Serializable data class Patient(val id:String=uid(),val code:String,val name:String,val schedule:String="",val history:String="",val archived:Boolean=false,
    val sex:String="",val age:String="",val firstDate:String="",val reviews:List<DialysisReview> = emptyList(),val clinical:ClinicalMemory=ClinicalMemory(),val profileReviewDate:String="",val hospitalIds:List<HospitalPatientId> = emptyList()){
    fun withReview(row:DialysisReview)=copy(reviews=(reviews.filterNot{it.date==row.date}+row).sortedByDescending{it.date})
    fun profileReview():DialysisReview?=reviews.firstOrNull{it.date==profileReviewDate}
    fun summary()=listOf(code,sex,age.takeIf{it.isNotBlank()}?.plus(" 岁").orEmpty(),schedule).filter{it.isNotBlank()}.joinToString("  ")
}
@Serializable data class ClinicalMemory(val primaryDisease:String="",val comorbidities:String="",val allergies:String="",val intolerance:String="",val priorTreatment:String="",val hospitalHistory:String="",val residualUrine:String="",val confirmedNotes:String="")
@Serializable data class StudyRoute(val channel:String="",val model:String="")
@Serializable data class DocumentInfo(val format:String="",val completeness:String="未核验",val version:String="",val manufacturer:String="",val product:String="",val approvalNumber:String="")
@Serializable data class DialysisReview(
    val date:String=today(),val access:String="",val signs:String="",
    val hd:String="",val hdf:String="",val hp:String="",val hdModel:String="",val hdfModel:String="",
    val anticoagulant:String="",val dryKg:String="",val ultrafiltrationMl:String="",val frequencyRaw:String="",val modelRaw:String=""
)
@Serializable data class ResultRow(val key:String,val value:String,val unit:String,val reference:String="",val flag:String="",val reportNumber:Int=0,val reportPage:Int=0)
@Serializable data class LabMetadata(val reportedName:String="",val reportedId:String="",val sampleDate:String="",val sampleTime:String="",val institution:String="",val specimen:String="",val method:String="",val verified:Boolean=false,val reportedSex:String="",val reportedAge:String="",val sendingInstitution:String="",val reportType:String="未确定",val expectedNumbers:Map<Int,Int> = emptyMap(),val missingNumbers:Map<Int,List<Int>> = emptyMap())
@Serializable data class MedicationPlan(
    val ingredient:String="",val product:String="",val dose:String="",val unit:String="mg",
    val frequency:String="",val route:String="",val timing:String="",val indication:String="",
    val phase:String="",val reviewNote:String="",val composition:DrugComposition?=null
)
@Serializable data class Record(
    val id:String=uid(),val owner:String,val kind:String,val title:String,val date:String= today(),
    val notes:String="",val group:String="",val rows:List<ResultRow> = emptyList(),
    val photo:String="",val done:Boolean=false,val source:String="",val tags:String="",val labMetadata:LabMetadata=LabMetadata(),val documentInfo:DocumentInfo=DocumentInfo(),val medication:MedicationPlan=MedicationPlan(),val richHtml:String="",val pdfFile:String=""
)
@Serializable data class Desk(val people:List<Patient> = emptyList(),val records:List<Record> = emptyList(),val connections:Map<String,Channel> = emptyMap(),val activeChannel:String="硅基流动",val studyRoutes:Map<String,StudyRoute> = emptyMap(),val drugMappings:List<DrugComposition> = emptyList()) {
    fun forPerson(id:String)=records.filter{it.owner==id && it.kind!="资料"}.sortedByDescending{it.date}
    fun upsert(p:Patient):Desk {
        require(p.name.isNotBlank() && p.code.isNotBlank()){"请填写姓名并检查档案编号"}
        require(p.age.isBlank() || (p.age.all{it in '0'..'9'} && (p.age.toIntOrNull() ?: -1) in 0..150)){"年龄请填写 0 至 150 的整数"}
        require(p.reviews.all{it.dryKg.isBlank() || (it.dryKg.matches(Regex("[0-9]+([.][0-9]+)?")) && it.dryKg.toDoubleOrNull()?.let{v->v.isFinite() && v>0}==true)}){"干体重请填写大于 0 的数字，单位 kg"}
        require(p.reviews.all{it.ultrafiltrationMl.isBlank()||it.ultrafiltrationMl.matches(Regex("[0-9]+([.][0-9]+)?"))&&it.ultrafiltrationMl.toDoubleOrNull()?.let{v->v.isFinite()&&v>=0}==true}){"超滤量请填写非负数字，单位mL"}
        require(p.profileReviewDate.isBlank()||p.reviews.any{it.date==p.profileReviewDate}){"个人档案关联的随访日期不存在"}
        require(p.firstDate.isBlank() || p.reviews.all{it.date>=p.firstDate}){"记录日期不能早于首次透析时间"}
        require(p.hospitalIds.all(::validHospitalIdentity)&&p.hospitalIds.distinctBy(::hospitalIdentityKey).size==p.hospitalIds.size){"医院患者ID格式错误或重复"}
        require(people.filter{it.id!=p.id}.flatMap{it.hospitalIds}.none{other->p.hospitalIds.any{hospitalIdentityKey(it)==hospitalIdentityKey(other)}}){"医院患者ID已绑定其他患者"}
        require(people.none {it.id!=p.id && it.code.equals(p.code,true)}){"编号已存在，请核对档案"}
        return copy(people=people.filterNot{it.id==p.id}+p)
    }
    fun save(r:Record):Desk {
        require(r.title.isNotBlank()){"请填写标题"}
        require(runCatching{LocalDate.parse(r.date)}.isSuccess){"请检查日期，格式为 yyyy-MM-dd"}
        require(if(r.kind=="资料") r.owner=="" else people.any{it.id==r.owner&&!it.archived}){"请先选择有效的演示档案"}
        require(records.none{it.id==r.id && (it.owner!=r.owner || it.kind!=r.kind)}){"记录归属不一致"}
        if(r.kind=="化验"){
            val selected=people.firstOrNull{it.id==r.owner}
            val identity=checkLabIdentity(r.labMetadata,selected,people)
            require(identity!=IdentityCheck.CONFLICT&&identity!=IdentityCheck.AMBIGUOUS){"报告身份冲突，请核对后保存"}
            require(r.rows.filter{it.reportNumber>0}.all{it.reportPage in 1..6&&it.reportNumber in 1..500}&&r.rows.filter{it.reportNumber>0}.distinctBy{it.reportPage to it.reportNumber}.size==r.rows.count{it.reportNumber>0}){"原报告编号重复或无效"}
            require(r.labMetadata.expectedNumbers.all{(page,end)->page in 1..6&&end in 1..500}){"报告末项编号无效"}
            require(r.labMetadata.missingNumbers==r.labMetadata.expectedNumbers.mapValues{(page,end)->(1..end).filter{n->r.rows.count{it.reportPage==page&&it.reportNumber==n}!=1}}.filterValues{it.isNotEmpty()}){"请重新核对报告缺项"}
            require(r.rows.isNotEmpty()){"请录入并核对至少一项化验"}
            require(r.rows.distinctBy{it.key}.size==r.rows.size){"存在同名项目，请补充标本或检测方法区分"}
            require(records.none{it.id!=r.id && it.owner==r.owner && it.date==r.date && it.group==r.group && it.rows==r.rows}){"相同化验已保存，请核对日期与阶段"}
        }
        return copy(records=listOf(r)+records.filterNot{it.id==r.id})
    }
}
fun labLine(row:ResultRow):String {
    val prefix=if(row.reportNumber>0&&row.reportPage>0)"#"+row.reportPage+"/"+row.reportNumber+" " else ""
    val core=prefix+row.key+" "+row.value+" "+row.unit
    return if(row.reference.isBlank()&&row.flag.isBlank())core else core+" | "+row.reference+" | "+row.flag
}
fun parseLabs(text:String):List<ResultRow> = text.lines().filter{it.isNotBlank()}.mapIndexed { index, line ->
    val prefix=Regex("""^#([1-6])/(\d{1,3})\s+""").find(line.trim())
    val cells=(if(prefix!=null)line.trim().substring(prefix.range.last+1) else line).split("|")
    require(cells.size<=3){"第 "+(index+1)+" 行附加字段过多"}
    val pieces=cells[0].trim().split(Regex("[,，\\s]+"),limit=3)
    require(pieces.size==3 && pieces[2].isNotBlank() && pieces[1].matches(Regex("[<>≤≥]?[+-]?[0-9]+(\\.[0-9]+)?"))){"第 "+(index+1)+" 行请按「项目 数值 单位」填写"}
    val reference=cells.getOrNull(1)?.trim().orEmpty()
    val flag=cells.getOrNull(2)?.trim().orEmpty()
    require(flag in listOf("","↑","↓","H","L","正常","异常","*")){"第 "+(index+1)+" 行异常标记无法识别，请核对"}
    ResultRow(pieces[0],pieces[1],pieces[2],reference,flag,prefix?.groupValues?.get(2)?.toIntOrNull()?:0,prefix?.groupValues?.get(1)?.toIntOrNull()?:0)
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
            val clean=v.split(Regex("""\s+(?:性别|年龄|床号|编号|ID)""")).first().trim()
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
    return Desk(listOf(p,b),listOf(
        Record(owner=p.id,kind="复查",title="核对本月化验报告"),
        Record(owner=b.id,kind="复查",date=now.plusDays(2).toString(),title="整理透析记录"),
        Record(owner=p.id,kind="症状",title="透析中腹部不适",notes="合成事件，待记录时间和处理经过")
    )+listOf("102","109","106").mapIndexed{i,v->
        Record(owner=p.id,kind="化验",title="月度化验",group="透析前",date=now.minusMonths((2-i).toLong()).toString(),
            rows=parseLabs("Hb $v g/L\n血钾 ${listOf("4.4","4.6","4.5")[i]} mmol/L\n白蛋白 ${34+i} g/L"))
    })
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
