package cn.hemo.desk

import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Locale

@Serializable data class ActiveIngredient(val english:String,val chinese:String="",val rxcui:String="",val strength:String="",val unit:String="",val basis:String="",val verified:Boolean=false)
@Serializable data class DrugComposition(
    val name:String,val ingredients:List<ActiveIngredient>,val source:String,val version:String="",
    val productId:String="",val manufacturer:String="",val aliases:List<String> = emptyList(),
    val confirmed:Boolean=false,val approvalNumber:String="",val barcode:String="",val dosageForm:String="",val packageSpec:String=""
)
fun mappingKey(raw:String)=Normalizer.normalize(raw.trim(),Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(Regex("\\s+"),"")
private const val CN_CATALOG="https://www.ahjinzhai.gov.cn/public/6624680/38492468.html"
private const val CN_BRANDS="https://www.zjg.gov.cn/zjgszwz/fgw01kpcpuegmqtmtdkgmdhgcbfkqnqmgmuftgk/201908/ae8014a8f53b4d02b69db2130c55574f.shtml"
private const val CN_PRICE="https://www.yantai.gov.cn/col/col43245/art/2026/art_8423c686fc9a486a88f82ade428a4f7b.html"
private const val CN_PROCURE="https://ybj.huainan.gov.cn/public/118319876/1260191054.html"
private fun ing(en:String,cn:String)=ActiveIngredient(en,cn)
private fun combo(name:String,source:String,aliases:List<String>,vararg ingredients:ActiveIngredient)=DrugComposition(name,ingredients.toList(),source,"2026-12-22 检索",aliases=aliases)
val builtInCombinations=listOf(
    combo("缬沙坦氨氯地平片（Ⅰ）",CN_BRANDS,listOf("缬沙坦氨氯地平片","倍博特","valsartan / amlodipine"),ing("valsartan","缬沙坦"),ing("amlodipine","氨氯地平")),
    combo("缬沙坦氢氯噻嗪片",CN_CATALOG,listOf("金缬克","valsartan / hydrochlorothiazide"),ing("valsartan","缬沙坦"),ing("hydrochlorothiazide","氢氯噻嗪")),
    combo("厄贝沙坦氢氯噻嗪片","https://www.yantai.gov.cn/art/2025/9/10/art_66948_3288100.html",listOf("irbesartan / hydrochlorothiazide"),ing("irbesartan","厄贝沙坦"),ing("hydrochlorothiazide","氢氯噻嗪")),
    combo("替米沙坦氢氯噻嗪片","https://www.xyq.gov.cn/xyq/c100074/202603/c04_295704.shtml",listOf("telmisartan / hydrochlorothiazide"),ing("telmisartan","替米沙坦"),ing("hydrochlorothiazide","氢氯噻嗪")),
    combo("沙库巴曲缬沙坦钠片",CN_PRICE,listOf("沙库巴曲缬沙坦片","sacubitril / valsartan"),ing("sacubitril","沙库巴曲"),ing("valsartan","缬沙坦")),
    combo("复方磺胺甲噁唑片",CN_PROCURE,listOf("复方磺胺甲恶唑片","sulfamethoxazole / trimethoprim"),ing("sulfamethoxazole","磺胺甲噁唑"),ing("trimethoprim","甲氧苄啶")),
    combo("注射用阿莫西林钠克拉维酸钾",CN_PROCURE,emptyList(),ing("amoxicillin","阿莫西林"),ing("clavulanic acid","克拉维酸"))
)
fun normalizedIngredient(raw:String):String {
    val clean=Normalizer.normalize(raw.trim(),Normalizer.Form.NFKC)
    return identifyDrug(clean)?.id?:clean.lowercase(Locale.ROOT).replace(Regex("\\s+")," ")
}
fun validIngredient(raw:String):Boolean = raw.length in 1..160&&raw.matches(Regex("[A-Za-z0-9][A-Za-z0-9 .()'\\-]*"))&&raw.any{it.isLetter()}
fun validComposition(c:DrugComposition):Boolean =
    c.name.isNotBlank()&&c.name.length<=200&&c.source.startsWith("https://")&&c.source.length<=1500&&
    c.ingredients.size in 1..20&&c.ingredients.all{validIngredient(it.english)&&it.chinese.length<=160&&(it.rxcui.isBlank()||it.rxcui.matches(Regex("[0-9]+")))&&it.strength.length<=40&&it.unit.length<=24&&it.basis.length<=60&&(it.strength.isBlank()||it.strength.matches(Regex("[0-9]+(\\.[0-9]+)?")))&&(!it.verified||(it.strength.isNotBlank()&&it.unit.isNotBlank()&&it.basis.isNotBlank()))}&&
    (c.approvalNumber.isBlank()||c.approvalNumber.length<=120)&&(c.barcode.isBlank()||normalizeDrugBarcode(c.barcode)!=null)&&c.dosageForm.length<=60&&c.packageSpec.length<=100&&
    c.ingredients.map{normalizedIngredient(it.english)}.distinct().size==c.ingredients.size
private fun sameIngredients(a:DrugComposition,b:DrugComposition)=a.ingredients.map{listOf(normalizedIngredient(it.english),it.strength,it.unit,it.basis,it.verified.toString()).joinToString("|")}.toSet()==b.ingredients.map{listOf(normalizedIngredient(it.english),it.strength,it.unit,it.basis,it.verified.toString()).joinToString("|")}.toSet()
fun mappingCandidates(name:String,mappings:List<DrugComposition> = emptyList()):List<DrugComposition>{
    val key=mappingKey(name)
    if(key.isBlank())return emptyList()
    return (builtInCombinations+mappings).filter{validComposition(it)&&(listOf(it.name)+it.aliases).any{alias->mappingKey(alias)==key}}
}
fun exactComposition(name:String,mappings:List<DrugComposition> = emptyList()):DrugComposition?{
    val matches=mappingCandidates(name,mappings)
    if(matches.isEmpty()||matches.any{!sameIngredients(matches.first(),it)})return null
    return matches.first()
}
data class IngredientResolution(val ids:List<String>,val complete:Boolean,val reason:String)
fun resolveIngredients(r:Record):IngredientResolution{
    val p=r.medication
    val named=identifyDrug(r.title)
    val combo=exactComposition(r.title)
    val stored=p.composition
    if(stored!=null){
        if(!stored.confirmed||!validComposition(stored)||mappingKey(stored.name)!=mappingKey(r.title))
            return IngredientResolution(emptyList(),false,"已选成分未核验或药名已改变")
        val ids=stored.ingredients.map{normalizedIngredient(it.english)}
        if(named!=null&&ids.toSet()!=setOf(named.id)||combo!=null&&!sameIngredients(combo,stored))
            return IngredientResolution(emptyList(),false,"已选成分与已知名称冲突")
        if(p.ingredient.isNotBlank()&&(ids.size!=1||normalizedIngredient(p.ingredient)!=ids.single()))
            return IngredientResolution(emptyList(),false,"单方成分字段与复方映射冲突")
        return IngredientResolution(ids,true,"已人工核对的产品映射")
    }
    if(combo!=null){
        if(p.ingredient.isNotBlank())return IngredientResolution(emptyList(),false,"已知复方与单成分录入冲突")
        // Exact published name gives review candidates; never assume product/strength verified.
        return IngredientResolution(combo.ingredients.map{normalizedIngredient(it.english)},false,"公开目录复方候选，待核对实际产品")
    }
    val single=identifyMedication(r)
    if(single!=null)return IngredientResolution(listOf(single.id),true,"内置单方名称映射")
    if(named!=null||identifyDrug(p.ingredient)!=null)return IngredientResolution(emptyList(),false,"药名或成分冲突")
    val en=p.ingredient.trim()
    return if(validIngredient(en))IngredientResolution(listOf(normalizedIngredient(en)),false,"人工录入英文成分，产品未核验")
        else IngredientResolution(emptyList(),false,"成分未识别")
}
// Import format is an app-defined interchange format, not a native WHODrug file reader.
fun parseMappingCsv(bytes:ByteArray):List<DrugComposition>{
    require(bytes.size in 1..(6*1024*1024)){"词典大小超限"}
    val lines=bytes.inputStream().bufferedReader(Charsets.UTF_8)
    return lines.use{reader->
        val header=csvCells(reader.readLine()?.removePrefix("\uFEFF")?:error("空词典"))
        val expected=listOf("product_name","aliases","ingredient_en","ingredient_zh","source_url","version","product_id","manufacturer")
        require(header==expected){"CSV 列名不符合词典模板"}
        val groups=linkedMapOf<List<String>,MutableList<ActiveIngredient>>()
        var count=0
        reader.forEachLine{line->
            if(line.isNotBlank()){
                require(++count<=20000&&line.length<=12000){"词典行数或长度超限"}
                val cols=csvCells(line).map{it.trim()}
                require(cols.size==8){"词典列数错误"}
                val (name,aliases,en,zh,source)=cols
                val key=listOf(name,aliases,source,cols[5],cols[6],cols[7])
                require(name.length in 1..200&&aliases.length<=2000&&validIngredient(en)&&zh.length<=160&&source.startsWith("https://")&&source.length<=1500&&cols.drop(5).all{it.length<=300}){"词典记录字段无效"}
                groups.getOrPut(key){mutableListOf()}.add(ActiveIngredient(en,zh))
            }
        }
        require(groups.isNotEmpty()){"无有效词典数据"}
        groups.map{(k,ingredients)->
            val c=DrugComposition(k[0],ingredients.distinctBy{normalizedIngredient(it.english)},k[2],k[3],k[4],k[5],k[1].split("|").map{it.trim()}.filter{it.isNotBlank()}.distinct())
            require(validComposition(c)){"词典产品成分异常："+c.name}
            c
        }
    }
}
