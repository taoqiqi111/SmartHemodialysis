package cn.hemo.desk

import java.time.LocalDate
import java.util.Locale

data class LabDraft(val rows:List<ResultRow>,val metadata:LabMetadata,val unmatched:Int,val category:String="未分类")
private val rangePattern=Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*[-–—~～至]\s*([+-]?\d+(?:\.\d+)?)\s*$""")
private val datePattern=Regex("""(19\d{2}|20\d{2})\s*[-./年]\s*(\d{1,2})\s*[-./月]\s*(\d{1,2})日?""")
fun referenceBounds(raw:String):Pair<Double,Double>?{
    val m=rangePattern.matchEntire(raw)?:return null
    val a=m.groupValues[1].toDoubleOrNull()?:return null
    val b=m.groupValues[2].toDoubleOrNull()?:return null
    return if(a.isFinite()&&b.isFinite()&&a<=b)a to b else null
}
fun referenceStatus(row:ResultRow):String{
    val v=row.value.toDoubleOrNull()?.takeIf{it.isFinite()}?:return "待核对"
    val (low,high)=referenceBounds(row.reference)?:return "参考范围未解析"
    return when{v<low->"↓";v>high->"↑";else->"范围内"}
}
private fun explicitDate(s:String):String?{
    val m=datePattern.find(s)?:return null
    return runCatching{LocalDate.of(m.groupValues[1].toInt(),m.groupValues[2].toInt(),m.groupValues[3].toInt()).toString()}.getOrNull()
}

internal fun inferLabCategory(rows:List<ResultRow>):String{
    val keys=rows.map{it.key.trim().lowercase(Locale.ROOT)}
    fun has(vararg tokens:String)=keys.count{k->tokens.any{token->
        if(token.all{it.isLetter()&&it.code<128}&&token.length<=4)Regex("""\b"""+Regex.escape(token.lowercase())+"""\b""",RegexOption.IGNORE_CASE).containsMatchIn(k)
        else k.contains(token.lowercase())
    }}
    val scores=linkedMapOf(
        "血常规" to has("白细胞","红细胞","血红蛋白","血小板","中性粒细胞","淋巴细胞","wbc","rbc","hgb","hct","plt","mcv","mch","mchc"),
        "生化" to has("白蛋白","总蛋白","球蛋白","总胆红素","直接胆红素","丙氨酸氨基转移酶","天门冬氨酸氨基转移酶","alt","ast","alb","tp","crea","bun","尿素氮","肌酐","尿酸","葡萄糖","甘油三酯","胆固醇","ldl","hdl","ggt","alp"),
        "电解质" to has("钾","钠","氯","钙","磷","镁","碳酸氢根","k","na","cl","ca","mg"),
        "铁代谢" to has("铁蛋白","转铁蛋白","总铁结合力","转铁蛋白饱和度","tibc","tsat","ferritin"),
        "骨矿代谢" to has("甲状旁腺激素","pth","25羟维生素d","25-oh","骨特异性碱性磷酸酶"),
        "凝血" to has("凝血酶原时间","活化部分凝血活酶","纤维蛋白原","d-二聚体","inr","aptt","pt","fib"),
        "血气" to has("ph","二氧化碳分压","氧分压","乳酸","碱剩余","pco2","po2","lactate"),
        "透析充分性" to has("kt/v","spkt/v","ekt/v","urr","尿素下降率","n pcr","npcr")
    )
    val ranked=scores.entries.sortedByDescending{it.value}
    val top=ranked.firstOrNull()?:return "未分类"
    val second=ranked.getOrNull(1)?.value?:0
    if(top.value==0)return "未分类"
    return if(top.value>second)top.key else "待人工确认"
}

fun labDraft(raw:String):LabDraft{
    val lines=raw.lineSequence().map{line->
        line.trim().replace(Regex("""姓\s*名\s*[:：]"""),"姓名：")
            .replace(Regex("""\bID\s*号\s*[:：]""",RegexOption.IGNORE_CASE),"ID：")
    }.filter{it.isNotBlank()}.toList()
    fun field(vararg names:String):String{
        for(line in lines)for(name in names){
            val match=Regex("""(?:^|\s)"""+Regex.escape(name)+"""\s*[:：]\s*(.+)$""").find(line)?:continue
            return match.groupValues[1].split(Regex("""\s+(?:性别|年龄|ID|编号|样本编号|样本类型|标本类型|病区|病床号|床号|临床诊断|条码号|送检机构|送检医生|报告时间|收样时间|采样时间|采集时间|患者ID所属医院|患者编号所属医院|ID所属医院|发号医院|检验机构|报告机构)\s*[:：]""")).first().trim().take(120)
        }
        return ""
    }
    val sample=field("采样时间","采集时间","采血时间","采样日期","采集日期")
    val meta=LabMetadata(
        reportedName=field("患者姓名","姓名"),
        reportedId=field("患者编号","患者ID","病人ID","ID"),
        idIssuer=field("患者ID所属医院","患者编号所属医院","ID所属医院","发号医院"),
        reportedSex=field("性别").takeIf{it in listOf("男","女")}.orEmpty(),
        reportedAge=Regex("""^\s*(\d{1,3})\s*岁?\s*$""").matchEntire(field("年龄"))?.groupValues?.get(1)?.takeIf{(it.toIntOrNull()?:-1) in 0..150}.orEmpty(),
        sampleDate=explicitDate(sample).orEmpty(),
        sampleTime=Regex("""\b(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d)?\b""").find(sample)?.value.orEmpty(),
        institution=field("检验机构","送检机构","报告机构"),
        specimen=field("标本类型","样本类型","标本"),
        method=field("检测方法","检验方法")
    )
    val rows=mutableListOf<ResultRow>()
    val seen=mutableSetOf<String>()
    var unmatched=0
    for(line in lines)for(segment in splitReportRows(line)){
        val parsed=parseReportRow(segment)
        if(parsed!=null){
            if(seen.add(parsed.key))rows+=parsed else unmatched++
        }else if(reportRowCandidate(segment))unmatched++
    }
    return LabDraft(rows,meta,unmatched,inferLabCategory(rows))
}

enum class IdentityCheck { MISSING, MATCH, CONFLICT, AMBIGUOUS, EXTERNAL_ID_UNLINKED }
fun checkLabIdentity(meta:LabMetadata,selected:Patient?,people:List<Patient>):IdentityCheck=
    checkScopedLabIdentity(meta,selected,people)
fun comparableRow(row:ResultRow):ResultRow{
    val canonical=canonicalLab(row.key)
    val unit=row.unit.trim().lowercase(Locale.ROOT)
    if(canonical=="Hb"&&unit=="g/dl"){
        val v=row.value.toBigDecimalOrNull()?:return row
        val bounds=referenceBounds(row.reference)
        val ref=if(bounds==null)"" else (bounds.first*10).toString()+"–"+(bounds.second*10)
        return row.copy(key="Hb",unit="g/L",value=v.multiply(java.math.BigDecimal.TEN).stripTrailingZeros().toPlainString(),reference=ref)
    }
    val normalized=when{
        canonical=="Hb"&&unit=="g/l"->"g/L"
        canonical in listOf("K","Ca","P")&&unit=="mmol/l"->"mmol/L"
        canonical in listOf("ALT","AST")&&unit=="u/l"->"U/L"
        else->return row
    }
    return row.copy(key=canonical,unit=normalized)
}
fun comparisonRows(r:Record):List<ResultRow>{
    val proposed=r.rows.map(::comparableRow)
    return if(proposed.groupingBy{it.key to it.unit}.eachCount().any{it.value>1})r.rows else proposed
}
fun comparisonPartition(r:Record):String = listOf(r.group.ifBlank{"未标明"},r.labMetadata.specimen.ifBlank{"标本未知"},r.labMetadata.method.ifBlank{"方法未知"}).joinToString(" · ")
