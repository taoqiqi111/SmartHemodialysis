package cn.hemo.desk

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.UUID

fun uid() = UUID.randomUUID().toString()
fun today() = LocalDate.now().toString()
@Serializable data class Patient(val id:String=uid(),val code:String,val name:String,val schedule:String="",val history:String="",val archived:Boolean=false,
    val sex:String="",val age:String="",val firstDate:String="",val reviews:List<DialysisReview> = emptyList()){
    fun withReview(row:DialysisReview)=copy(reviews=(reviews.filterNot{it.date==row.date}+row).sortedByDescending{it.date})
    fun summary()=listOf(code,sex,age.takeIf{it.isNotBlank()}?.plus(" 岁").orEmpty(),schedule).filter{it.isNotBlank()}.joinToString("  ")
}
@Serializable data class DialysisReview(
    val date:String=today(),val access:String="",val signs:String="",
    val hd:String="",val hdf:String="",val hp:String="",val hdModel:String="",val hdfModel:String="",
    val anticoagulant:String="",val dryKg:String=""
)
@Serializable data class ResultRow(val key:String,val value:String,val unit:String)
@Serializable data class Record(
    val id:String=uid(),val owner:String,val kind:String,val title:String,val date:String= today(),
    val notes:String="",val group:String="",val rows:List<ResultRow> = emptyList(),
    val photo:String="",val done:Boolean=false,val source:String="",val tags:String=""
)
@Serializable data class Desk(val people:List<Patient> = emptyList(),val records:List<Record> = emptyList(),val connections:Map<String,Channel> = emptyMap(),val activeChannel:String="硅基流动") {
    fun forPerson(id:String)=records.filter{it.owner==id && it.kind!="资料"}.sortedByDescending{it.date}
    fun upsert(p:Patient):Desk {
        require(p.name.isNotBlank() && p.code.isNotBlank()){"请填写姓名并检查档案编号"}
        require(p.age.isBlank() || (p.age.all{it in '0'..'9'} && (p.age.toIntOrNull() ?: -1) in 0..150)){"年龄请填写 0 至 150 的整数"}
        require(p.reviews.all{it.dryKg.isBlank() || (it.dryKg.matches(Regex("[0-9]+([.][0-9]+)?")) && it.dryKg.toDoubleOrNull()?.let{v->v.isFinite() && v>0}==true)}){"干体重请填写大于 0 的数字，单位 kg"}
        require(p.firstDate.isBlank() || p.reviews.all{it.date>=p.firstDate}){"记录日期不能早于首次透析时间"}
        require(people.none {it.id!=p.id && it.code.equals(p.code,true)}){"编号已存在，请核对档案"}
        return copy(people=people.filterNot{it.id==p.id}+p)
    }
    fun save(r:Record):Desk {
        require(r.title.isNotBlank()){"请填写标题"}
        require(runCatching{LocalDate.parse(r.date)}.isSuccess){"请检查日期，格式为 yyyy-MM-dd"}
        require(if(r.kind=="资料") r.owner=="" else people.any{it.id==r.owner&&!it.archived}){"请先选择有效的演示档案"}
        require(records.none{it.id==r.id && (it.owner!=r.owner || it.kind!=r.kind)}){"记录归属不一致"}
        if(r.kind=="化验"){
            require(r.rows.isNotEmpty()){"请录入并核对至少一项化验"}
            require(r.rows.distinctBy{it.key}.size==r.rows.size){"存在同名项目，请补充标本或检测方法区分"}
            require(records.none{it.id!=r.id && it.owner==r.owner && it.date==r.date && it.group==r.group && it.rows==r.rows}){"相同化验已保存，请核对日期与阶段"}
        }
        return copy(records=listOf(r)+records.filterNot{it.id==r.id})
    }
}
fun parseLabs(text:String):List<ResultRow> = text.lines().filter{it.isNotBlank()}.mapIndexed { index, line ->
    val pieces=line.trim().split(Regex("[,，|\\s]+"),limit=3)
    require(pieces.size==3 && pieces[2].isNotBlank() && pieces[1].matches(Regex("[<>≤≥]?[+-]?[0-9]+(\\.[0-9]+)?"))){"第 ${index+1} 行请按「项目 数值 单位」填写"}
    ResultRow(pieces[0],pieces[1],pieces[2])
}
// Parse single-column, two-column, numbered, asterisked, and ref-range-trailing hospital lab reports.
private fun normalizeUnitToken(raw:String):String=raw
    .replace("10-9/L","10^9/L",true)
    .replace("10-12/L","10^12/L",true)
    .replace("10⁹/L","10^9/L",true)
    .replace("10¹²/L","10^12/L",true)
    .replace("10~9/L","10^9/L",true)
    .replace("10~12/L","10^12/L",true)
    .replace("10°/L","10^9/L",true)
    .replace("fl","fL")
    .replace("f1","fL")
    .replace("g/l","g/L")
    .replace("mmol/l","mmol/L")
    .replace("μmol/l","μmol/L")
    .replace("u/l","U/L")
    .trim()

private fun isUnitLike(token:String):Boolean=token.matches(Regex("""^(?:10[\^~\-⁰¹²⁹°]?\d+/[Ll]|[a-zA-Zμµ%‰]+(?:/[a-zA-Z0-9^·]+)?)$""")) && token.any{it.isLetter()||it=='%'}

private fun cleanLabName(raw:String):String=raw
    .replace(Regex("""^\s*\d{1,3}\s*[.)、]?\s*"""),"")
    .replace(Regex("""[*★※]+"""),"")
    .replace(Regex("""\s+"""),"")
    .trim()

private fun shouldSkipLabLine(line:String):Boolean{
    val skip=listOf("项目名称","检验项目","检验结果","参考区间","参考范围","采样时间","收样时间","报告时间","检验者","核对者","声明","备注","第","送检","临床诊断","条码号","样本","病区","病床号","医院","检验科","报告单")
    return skip.any{line.contains(it)}
}

private fun parseLabSegment(seg:String):String?{
    val s=seg.trim().replace(Regex("[|｜]")," ").replace(Regex("\\s+")," ")
    if(s.isBlank()||shouldSkipLabLine(s)) return null
    val numVal="""([<>≤≥]?[+-]?\d+(?:\.\d+)?)"""
    // Pattern A: [row] Name[*] Value [↑↓HL] [refLow-refHigh] Unit
    val pWithRef=Regex("""^(?:\d{1,3}\s*[.)、]?\s*)?([\p{L}][\p{L}0-9()（）.\-+%/*★※]{0,24})\s+$numVal(?:\s*[↑↓HLhl偏高低]{1,2})?\s+(?:\d+(?:\.\d+)?\s*[-~～–—]\s*\d+(?:\.\d+)?\s*)?([a-zA-Zμµ×%‰/0-9^·⁹¹²°\-]+)(?:\s.*)?$""")
    pWithRef.matchEntire(s)?.let{m->
        val name=cleanLabName(m.groupValues[1])
        val value=m.groupValues[2]
        val unit=normalizeUnitToken(m.groupValues[3])
        if(name.isNotBlank() && isUnitLike(unit) && !name.matches(Regex("^(?:男|女|ID|号|姓名|性别|年龄)$"))){
            return "$name $value $unit"
        }
    }
    // Pattern B: [row] Name[*] Value [↑↓HL] [refRange without unit] -> infer known unit from LabGuide
    val pKnown=Regex("""^(?:\d{1,3}\s*[.)、]?\s*)?([\p{L}][\p{L}0-9()（）.\-+%/*★※]{0,24})\s+$numVal(?:\s*[↑↓HLhl偏高低]{1,2})?(?:\s+\d+(?:\.\d+)?\s*[-~～–—]\s*\d+(?:\.\d+)?)?\s*$""")
    pKnown.matchEntire(s)?.let{m->
        val name=cleanLabName(m.groupValues[1])
        val value=m.groupValues[2]
        val ref=findLabReference(name)
        if(ref!=null && ref.defaultUnit.isNotBlank()){
            return "$name $value ${ref.defaultUnit}"
        }
    }
    return null
}

fun suggestions(raw:String):String {
    val lines=raw.lines().map{it.trim()}.filter{it.isNotBlank()}
    val results=mutableListOf<String>()
    val seenKeys=mutableSetOf<String>()
    fun addIfNew(row:String){
        val key=row.substringBefore(" ")
        if(key.isNotBlank() && seenKeys.add(key)) results+=row
    }
    for(line in lines){
        if(shouldSkipLabLine(line)) continue
        // Split merged two-column rows like: "1 红细胞* 3.92 3.8-5.1 10^12/L 13 嗜酸细胞百分比 2.5 0.4-8.0 %"
        val parts=line.split(Regex("""\s+(?=\d{1,2}\s+[\p{L}])"""))
        var matchedAny=false
        for(part in parts){
            parseLabSegment(part)?.let{addIfNew(it);matchedAny=true}
        }
        if(!matchedAny) parseLabSegment(line)?.let{addIfNew(it)}
    }
    // Fallback multi-line pass for separated table cells (e.g. "血红蛋白*" on line i, "115" on line i+1, "115-150 g/L" on line i+2)
    var i=0
    while(i<lines.size){
        val candName=cleanLabName(lines[i])
        if(candName.isNotBlank() && findLabReference(candName)!=null && !seenKeys.contains(candName)){
            var valStr:String?=null
            var unitStr:String?=null
            for(j in (i+1)..minOf(lines.size-1,i+4)){
                val t=lines[j].replace(Regex("[↑↓HLhl]"),"").trim()
                if(valStr==null && t.matches(Regex("""^[<>≤≥]?[+-]?\d+(?:\.\d+)?$"""))){
                    valStr=t
                }else if(valStr!=null){
                    val um=Regex("""([a-zA-Zμµ%‰/0-9^·⁹¹²°\-]+)$""").find(t)?.groupValues?.get(1)
                    if(um!=null && isUnitLike(normalizeUnitToken(um))){
                        unitStr=normalizeUnitToken(um)
                        break
                    }
                    if(findLabReference(cleanLabName(t))!=null) break
                }
            }
            if(valStr!=null){
                val finalUnit=unitStr?:findLabReference(candName)?.defaultUnit.orEmpty()
                if(finalUnit.isNotBlank()) addIfNew("$candName $valStr $finalUnit")
            }
        }
        i++
    }
    return results.joinToString("\n")
}

fun extractLabHeaderDate(raw:String):String?{
    val priority=Regex("""(?:采样时间|采样日期|检验日期|送检日期|报告时间|日期)\s*[:：]?\s*(20\d{2})\s*[-年/\.]\s*(\d{1,2})\s*[-月/\.]\s*(\d{1,2})""")
    val m=priority.find(raw)?:return null
    val (y,mo,d)=m.destructured
    return runCatching{LocalDate.of(y.toInt(),mo.toInt(),d.toInt()).toString()}.getOrNull()
}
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
