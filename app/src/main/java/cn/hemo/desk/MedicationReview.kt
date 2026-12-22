package cn.hemo.desk

import java.util.Locale
import java.time.LocalDate

// Imported reference profiles are educational US-label comparisons, not approved Chinese prescribing rules.
data class DrugIdentity(val id:String,val name:String,val aliases:List<String>)
private fun drug(id:String,name:String,vararg aliases:String)=DrugIdentity(id,name,listOf(id,name)+aliases)
val reviewDrugs=listOf(
    drug("atorvastatin","阿托伐他汀","阿托伐他汀钙","阿托伐他汀钙片","立普妥","Lipitor"),
    drug("simvastatin","辛伐他汀","辛伐他汀片","舒降之","Zocor"),
    drug("rosuvastatin","瑞舒伐他汀","瑞舒伐他汀钙片","可定","Crestor"),
    drug("clarithromycin","克拉霉素","克拉霉素片"),
    drug("itraconazole","伊曲康唑","伊曲康唑胶囊"),
    drug("ketoconazole","酮康唑","酮康唑片"),
    drug("cyclosporine","环孢素","环孢素软胶囊","ciclosporin"),
    drug("colchicine","秋水仙碱","秋水仙碱片"),
    drug("gemfibrozil","吉非贝齐","吉非贝齐胶囊"),
    drug("amlodipine","氨氯地平","苯磺酸氨氯地平","苯磺酸氨氯地平片","络活喜","Norvasc"),
    drug("cinacalcet","西那卡塞","盐酸西那卡塞","盐酸西那卡塞片","Sensipar"),
    drug("metoprolol","美托洛尔","琥珀酸美托洛尔缓释片","酒石酸美托洛尔片","倍他乐克"),
    drug("carvedilol","卡维地洛","卡维地洛片"),
    drug("sevelamer","司维拉姆","碳酸司维拉姆","碳酸司维拉姆片","盐酸司维拉姆","sevelamer carbonate","Renvela"),
    drug("ciprofloxacin","环丙沙星","盐酸环丙沙星片"),
    drug("mycophenolate mofetil","吗替麦考酚酯","吗替麦考酚酯胶囊","骁悉","CellCept"),
    drug("losartan","氯沙坦","氯沙坦钾","氯沙坦钾片","科素亚","Cozaar"),
    drug("spironolactone","螺内酯","螺内酯片","安体舒通"),
    drug("enalapril","依那普利","马来酸依那普利片"),
    drug("aliskiren","阿利吉仑"),
    drug("potassium chloride","氯化钾","氯化钾缓释片"),
    drug("clopidogrel","氯吡格雷","硫酸氢氯吡格雷片","波立维","Plavix"),
    drug("omeprazole","奥美拉唑","奥美拉唑肠溶胶囊"),
    drug("esomeprazole","艾司奥美拉唑","埃索美拉唑","耐信"),
    drug("warfarin","华法林","华法林钠片"),
    drug("aspirin","阿司匹林","阿司匹林肠溶片","拜阿司匹灵"),
    drug("heparin","普通肝素","普通肝素 (UFH)","肝素钠","肝素钠注射液"),
    drug("enoxaparin","依诺肝素","依诺肝素钠注射液"),
    drug("ibuprofen","布洛芬","布洛芬缓释胶囊"),
    drug("diclofenac","双氯芬酸","双氯芬酸钠片"),
    drug("linagliptin","利格列汀","利格列汀片","欧唐宁","Tradjenta"),
    drug("insulin","胰岛素","人胰岛素"),
    drug("glimepiride","格列美脲","格列美脲片"),
    drug("calcitriol","骨化三醇","骨化三醇软胶囊","罗盖全"),
    drug("calcium carbonate","碳酸钙","碳酸钙片"),
    drug("digoxin","地高辛","地高辛片"),
    drug("epoetin alfa","重组人促红素","重组人促红素 (rHuEPO)","rHuEPO"),
    drug("roxadustat","罗沙司他","罗沙司他胶囊","爱瑞卓"),
    drug("iron sucrose","蔗糖铁","蔗糖铁注射液"),
    drug("lanthanum carbonate","碳酸镧","碳酸镧咀嚼片"),
    drug("paricalcitol","帕立骨化醇","帕立骨化醇注射液"),
    drug("valsartan","缬沙坦","缬沙坦胶囊","缬沙坦片"),
    drug("hydrochlorothiazide","氢氯噻嗪","氢氯噻嗪片"),
    drug("irbesartan","厄贝沙坦","厄贝沙坦片"),
    drug("telmisartan","替米沙坦","替米沙坦片"),
    drug("sacubitril","沙库巴曲"),
    drug("sulfamethoxazole","磺胺甲噁唑","磺胺甲恶唑"),
    drug("trimethoprim","甲氧苄啶","甲氧苄啶片"),
    drug("amoxicillin","阿莫西林","阿莫西林胶囊","阿莫西林片","阿莫西林钠"),
    drug("clavulanic acid","克拉维酸","克拉维酸钾"),
    drug("nifedipine","硝苯地平","硝苯地平控释片","硝苯地平缓释片"),
    drug("bisoprolol","比索洛尔","富马酸比索洛尔片"),
    drug("sodium citrate","枸橼酸钠","枸橼酸钠（局部抗凝 RCA）"),
    drug("levocarnitine","左卡尼汀","左卡尼汀注射液")
)
private fun identityKey(s:String)=s.trim().lowercase(Locale.ROOT)
    .replace(Regex("""\s+\d+(?:\.\d+)?\s*(?:mg|g|mcg|[μµ]g|iu|u|毫克|微克|克)(?:/片)?$"""),"")
    .replace(Regex("""[\s（）()]+"""),"")
fun identifyDrug(name:String):DrugIdentity?{
    val key=identityKey(name)
    if(key.isBlank())return null
    return reviewDrugs.singleOrNull{d->d.aliases.any{identityKey(it)==key}}
}
fun identifyMedication(r:Record):DrugIdentity?{
    val named=identifyDrug(r.title)
    val entered=identifyDrug(r.medication.ingredient)
    // Explicit field supports custom brand names, but conflicting recognized names require review.
    if(named!=null&&r.medication.ingredient.isNotBlank()&&entered?.id!=named.id)return null
    if(r.medication.ingredient.isNotBlank()&&entered==null)return null
    return entered?:named
}

data class LabelSource(val name:String,val url:String,val section:String)
private fun label(name:String,id:String,section:String)=LabelSource(name,"https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid="+id,section)
val atorLabel=label("美国 LIPITOR 说明书","a60cc18b-0631-4cf0-b021-9f52224ece65","2、7、8")
val simLabel=label("美国 ZOCOR 说明书","8f55d5de-5a4f-4a39-8c84-c53976dd6af9","4、7")
val cinLabel=label("美国 CINACALCET 说明书","6bad4e06-c0a1-4123-83c2-67d3b081e8a9","2.2、4、7")
val sevLabel=label("美国 RENVELA 说明书","e6328460-a57b-450b-a48c-6dcd4b476360","2、4、5、7")
val losLabel=label("美国 COZAAR 说明书","9949448f-c3b9-44ee-94ed-c1aca8c90f39","7.1、7.4")
val clopLabel=label("美国 CLOPIDOGREL 说明书","ab32a331-2cea-453b-bba1-5451d38edd73","5、7")
val amloLabel=label("美国 AMLODIPINE 说明书","a6635bb3-b8d5-4046-ac56-27af9bac877e","7")
val norvascLabel=label("美国 NORVASC 说明书","abd6a2ca-40c2-485c-bc53-db1c652505ed","2")
val linaLabel=label("美国 TRADJENTA 说明书","c797ea5c-cab7-494b-9044-27eba0cfe40f","2.1、5.2")
val warLabel=label("美国 WARFARIN 说明书","72d3ea20-27e4-4368-a666-a9b76530dbb9","7.3")
val calcLabel=label("美国 CALCITRIOL 胶囊说明书","554a54a0-3e46-4a9d-8e54-3d853302dbbb","Precautions / General")
data class PairRule(val code:String,val a:Set<String>,val b:Set<String>,val level:AlertLevel,val mechanism:String,val action:String,val source:LabelSource,val dailyLimitMg:Double?=null,val limitedDrug:String="")
private fun pair(code:String,a:String,b:String,level:AlertLevel,mechanism:String,action:String,source:LabelSource,limit:Double?=null,limited:String="")=
    PairRule(code,a.split("|").toSet(),b.split("|").toSet(),level,mechanism,action,source,limit,limited)
val interactionRules=listOf(
    pair("INT-01","atorvastatin","clarithromycin|itraconazole",AlertLevel.HIGH,"CYP3A4 抑制可增加阿托伐他汀暴露及肌病风险","美国参考标签有限量规定；核对真实制剂、剂量及替代方案。",atorLabel,20.0,"atorvastatin"),
    pair("INT-02","atorvastatin","cyclosporine|gemfibrozil",AlertLevel.HIGH,"暴露或肌毒性风险增加","美国标签不推荐联用；复核当地说明书与治疗必要性。",atorLabel),
    pair("INT-03","atorvastatin","colchicine",AlertLevel.HIGH,"叠加肌病及横纹肌溶解风险","核查肌肉症状、相关检查和透析患者用药依据。",atorLabel),
    pair("INT-04","simvastatin","clarithromycin|itraconazole|ketoconazole",AlertLevel.CONTRA,"强 CYP3A4 抑制可显著增加辛伐他汀暴露","美国参考标签列为禁忌组合；不自动改医嘱。",simLabel),
    pair("INT-05","simvastatin","amlodipine",AlertLevel.HIGH,"辛伐他汀暴露增加","核查相互作用剂量上限及具体制剂。",amloLabel,20.0,"simvastatin"),
    pair("INT-06","cinacalcet","ketoconazole|itraconazole",AlertLevel.HIGH,"强 CYP3A4 抑制可增加西那卡塞暴露","复核剂量、血钙和用药变更后的监测。",cinLabel),
    pair("INT-07","cinacalcet","metoprolol|carvedilol",AlertLevel.CAUTION,"西那卡塞抑制 CYP2D6，可能影响合用药暴露","核查心率、血压、症状和剂量。",cinLabel),
    pair("INT-08","sevelamer","ciprofloxacin|mycophenolate mofetil",AlertLevel.HIGH,"口服药吸收可能下降","区分给药途径；核对说明书规定的间隔及疗效或浓度监测。",sevLabel),
    pair("INT-09","losartan","spironolactone|potassium chloride",AlertLevel.HIGH,"血钾升高风险叠加","复核血钾、其他升钾药、临床适应证。",losLabel),
    pair("INT-10","losartan","enalapril|aliskiren",AlertLevel.HIGH,"双重 RAS 阻断增加低血压、高钾等风险","审核适应证与风险；需核对特殊人群限制。",losLabel),
    pair("INT-11","clopidogrel","omeprazole|esomeprazole",AlertLevel.HIGH,"CYP2C19 抑制可降低氯吡格雷活性代谢物","美国标签提示避免联用；核对胃保护治疗方案。",clopLabel),
    pair("INT-12","clopidogrel","warfarin|ibuprofen|diclofenac",AlertLevel.HIGH,"出血风险叠加","评估出血史、合用必要性和监测；不能仅凭警告停药。",clopLabel),
    pair("INT-13","warfarin","aspirin|heparin|ibuprofen|diclofenac",AlertLevel.HIGH,"抗凝、抗血小板或 NSAID 相关出血风险叠加","复核 INR、出血史、适应证及透析抗凝计划。",warLabel),
    pair("INT-14","linagliptin","insulin|glimepiride",AlertLevel.CAUTION,"低血糖风险增加","核对实际降糖药、血糖及低血糖记录。",linaLabel),
    pair("INT-15","calcitriol","calcium carbonate",AlertLevel.CAUTION,"总钙负荷增加可能引起高钙","结合钙、磷和实际元素钙摄入审核。",calcLabel),
    pair("INT-16","calcitriol","digoxin",AlertLevel.HIGH,"高钙状态可能增加洋地黄相关心律失常风险","核查钙、电解质、心电图及地高辛暴露。",calcLabel)
)
data class PairFinding(val first:Record,val second:Record,val rules:List<PairRule>,val duplicate:Boolean,val identified:Boolean,val sharedIngredients:List<String> = emptyList()){
    val status get()=when{duplicate->"重复有效成分";rules.isNotEmpty()->"已知相互作用";!identified->"药名未识别，无法核查";else->"当前规则库未覆盖"}
}
fun activeMedicationList(records:List<Record>,candidate:Record?=null):List<Record>{
    val meds=(listOfNotNull(candidate)+records.filter{it.id!=candidate?.id}).filter{it.kind=="用药"&&!it.done}
    return meds.distinctBy{it.id}.filter{candidate==null||it.owner==candidate.owner}
}
fun pairFindings(records:List<Record>,candidate:Record?=null):List<PairFinding>{
    val meds=activeMedicationList(records,candidate)
    return meds.indices.flatMap{i->(i+1 until meds.size).mapNotNull{j->
        val a=meds[i];val b=meds[j]
        if(a.owner!=b.owner)return@mapNotNull null
        val x=resolveIngredients(a);val y=resolveIngredients(b)
        val matched=interactionRules.filter{rule->x.ids.any{i->y.ids.any{j->(i in rule.a&&j in rule.b)||(j in rule.a&&i in rule.b)}}}
        val shared=x.ids.intersect(y.ids.toSet()).toList()
        PairFinding(a,b,matched,shared.isNotEmpty(),x.complete&&y.complete,shared)
    }}
}
fun interactionAlerts(records:List<Record>,candidate:Record?=null):List<SafetyAlert>{
    return pairFindings(records,candidate).flatMap{p->
        val names=p.first.title+" + "+p.second.title
        val duplicates=if(p.duplicate)listOf(SafetyAlert(AlertLevel.HIGH,"重复有效成分",names,"共享成分："+p.sharedIngredients.joinToString("、"),"核查实际产品及是否重复给药。"))else emptyList()
        duplicates+p.rules.map{rule->SafetyAlert(rule.level,"相互作用 "+rule.code,names,rule.mechanism,rule.action+" "+rule.source.name+" §"+rule.source.section+"；仅供复核。")}
    }
}
fun mgPerDay(p:MedicationPlan):Double?{
    val n=p.dose.trim().toDoubleOrNull()?.takeIf{it.isFinite()&&it>0}?:return null
    val factor=when(p.unit.trim().lowercase(Locale.ROOT)){"mg"->1.0;"g"->1000.0;"μg","µg","mcg","ug"->0.001;else->return null}
    val count=when(p.frequency){"每日1次"->1;"每日2次"->2;"每日3次"->3;"每日4次"->4;else->return null}
    return (n*factor*count).takeIf{it.isFinite()}
}
data class DoseProfile(val id:String,val purpose:String,val maxMg:Double,val fixedMg:Double?,val source:LabelSource,val dialysisNote:String)
val doseProfiles=listOf(
    DoseProfile("atorvastatin","调脂",80.0,null,atorLabel,"核对既往是否已在透析前治疗、肝脏病史及适应证；不因 LDL-C 单项升高自动启动。"),
    DoseProfile("amlodipine","血压",10.0,null,norvascLabel,"结合透析前中后血压、容量及低血压史。"),
    DoseProfile("linagliptin","血糖",5.0,5.0,linaLabel,"核对糖尿病类型、实际血糖及合用降糖药。"),
    DoseProfile("cinacalcet","甲旁亢",180.0,null,cinLabel,"美国成人透析 SHPT 标签；中国规格及剂量方案可能不同。核对血钙、血磷和 iPTH。")
)
data class DoseReview(val messages:List<String>,val source:LabelSource?,val dailyMg:Double?)
fun reviewDose(p:Patient?,r:Record,records:List<Record>):DoseReview{
    val plan=r.medication
    val resolved=resolveIngredients(r)
    if(resolved.ids.size>1||exactComposition(r.title)?.ingredients?.size?.let{it>1}==true||plan.composition?.ingredients?.size?.let{it>1}==true)return DoseReview(listOf("复方药物：必须按实际产品的各成分规格核查；整片剂量不能当作任何单一成分剂量。"),null,null)
    val id=resolved.ids.singleOrNull()?.takeIf{resolved.complete}
    val profile=doseProfiles.firstOrNull{it.id==id}
    val daily=mgPerDay(plan)
    val result=mutableListOf<String>()
    if(id==null)result+="药物成分未知或名称冲突，不能匹配剂量规则。"
    if(plan.product.isBlank())result+="缺少厂家、剂型和规格信息。"
    if(plan.indication.isBlank())result+="缺少治疗目的。"
    if(plan.phase.isBlank())result+="缺少起始、维持或调量阶段。"
    if(plan.timing.isBlank())result+="缺少相对透析/进餐的给药安排。"
    if(plan.route.isBlank())result+="缺少给药途径。"
    if(daily==null)result+="不能计算每日总 mg：剂量、单位或频次缺失/不支持。IU、每周及按体重剂量不自动换算。"
    if(profile==null)result+="没有该成分的结构化剂量参考；请查看对应实际说明书。"
    else{
        result+=profile.dialysisNote
        if(p?.age?.toIntOrNull()?.let{it>=18}!=true||plan.route!="口服"||plan.indication!=profile.purpose){
            result+="不满足此美国成人口服参考的适应证/年龄/途径选择条件，不进行上限比较。"
        }else if(daily!=null){
            if(daily>profile.maxMg)result+="高风险待核查：录入每日总量超过美国参考标签的剂量上限。"
            if(profile.fixedMg!=null&&daily!=profile.fixedMg)result+="录入量与美国标签的常规剂量不同，请核对。"
            if(plan.frequency!="每日1次")result+="录入频次与本参考标签的每日一次方式不同。"
            if(daily<=profile.maxMg&&plan.frequency=="每日1次"&&(profile.fixedMg==null||daily==profile.fixedMg))result+="仅未超过所选美国参考范围；不表示剂量适合当前患者。"
        }
    }
    pairFindings(records,r).filter{it.first.id==r.id||it.second.id==r.id}.flatMap{it.rules}.distinctBy{it.code}.forEach{rule->
        if(rule.limitedDrug==id&&daily!=null&&rule.dailyLimitMg?.let{daily>it}==true)
            result+="高风险待核查："+rule.code+" 联用情况下录入量超过美国参考标签的限制。"
    }
    result+="需核查国内对应产品说明书、透析方式、残余肾功能、实际合用药与临床指征。不得据此生成或执行处方。"
    return DoseReview(result,profile?.source,daily)
}
data class TreatmentGoal(val name:String,val drugIds:List<String>,val labs:List<String>,val checks:String)
val treatmentGoals=listOf(
    TreatmentGoal("贫血",listOf("epoetin alfa","roxadustat","iron sucrose"),listOf("Hb","SF","TSAT","CRP"),"先审核贫血病因、铁状态、失血、炎症、既往治疗反应及血压。"),
    TreatmentGoal("降磷",listOf("sevelamer","calcium carbonate","lanthanum carbonate"),listOf("P","Ca","iPTH","ALB"),"联合评估钙磷和 PTH 趋势、饮食、依从性、透析充分性及胃肠耐受。"),
    TreatmentGoal("甲旁亢",listOf("cinacalcet","calcitriol","paricalcitol"),listOf("Ca","P","iPTH","ALB"),"核对血钙实际参考范围及测量类型、血磷和 PTH 趋势。"),
    TreatmentGoal("调脂",listOf("atorvastatin","rosuvastatin"),listOf("LDL-C","ALT","AST","TBil"),"区分开始与延续治疗，核对肝病、心血管适应证及联合用药。"),
    TreatmentGoal("血压",listOf("amlodipine","metoprolol","losartan"),listOf("K"),"核对实际血压、心率、容量状态和透析中低血压。"),
    TreatmentGoal("血糖",listOf("linagliptin","insulin"),listOf("Hb","HbA1c","血糖"),"核对糖尿病类型、低血糖、实际血糖和营养状态。")
)
fun labReviewLines(records:List<Record>,key:String):List<String>{
    val rows=records.filter{it.kind=="化验"}.sortedByDescending{it.date}.flatMap{r->
        r.rows.filter{canonicalLab(it.key).equals(key,true)}.map{r to it}
    }.take(3)
    if(rows.isEmpty())return listOf(key+"：未录入")
    return rows.map{(r,v)->
        val date=runCatching{LocalDate.parse(r.date)}.getOrNull()
        val aged=date==null||date>LocalDate.now()||date<LocalDate.now().minusDays(30)
        key+" "+v.value+" "+v.unit+" · "+r.date+" · "+r.group+" · 参考 "+v.reference.ifBlank{"未记录"}+
            (if(!r.labMetadata.verified)" · 未核验" else "")+(if(aged)" · 日期需复核" else "")
    }
}
fun matchingLeaflets(records:List<Record>,drug:DrugIdentity):List<Record>{
    return records.filter{it.kind=="资料"&&it.owner.isBlank()&&!it.done&&it.group=="说明书"&&
        (identifyDrug(it.documentInfo.product)?.id==drug.id||identifyDrug(it.title)?.id==drug.id)}
        .sortedByDescending{it.date}
}
fun medicationSummary(r:Record):String{
    val p=r.medication
    return listOf(listOf(p.dose,p.unit,p.frequency,p.route,p.timing).filter{it.isNotBlank()}.joinToString(" ").takeIf{p.dose.isNotBlank()}.orEmpty(),r.notes).filter{it.isNotBlank()}.joinToString("\n")
}
