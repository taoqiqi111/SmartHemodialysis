package cn.hemo.desk

import java.time.LocalDate
import kotlin.math.abs

enum class AlertLevel(val label:String,val rank:Int){
    CONTRA("明确禁忌",1),
    HIGH("高风险警告",2),
    CAUTION("谨慎使用",3),
    INFO("待补充信息",4)
}

data class SafetyAlert(
    val level:AlertLevel,
    val title:String,
    val drug:String,
    val trigger:String,
    val advice:String
)

data class CoreMetric(
    val key:String,
    val display:String,
    val value:String,
    val unit:String,
    val date:String,
    val status:String, // "normal", "high", "low", "empty"
    val targetText:String
)

data class RecheckSuggestion(
    val title:String,
    val daysLater:Long,
    val reason:String,
    val checked:Boolean=true
)

private val labAliases=mapOf(
    "Hb" to listOf("hb","hgb","血红蛋白","血色素"),
    "K" to listOf("血钾","k","k+","钾","血清钾"),
    "Na" to listOf("血钠","na","na+","钠","血清钠"),
    "Ca" to listOf("血钙","ca","总钙","血清钙","钙"),
    "P" to listOf("血磷","p","phos","磷","血清磷"),
    "iPTH" to listOf("ipth","pth","甲状旁腺激素","全段甲状旁腺激素"),
    "ALB" to listOf("白蛋白","alb","血清白蛋白"),
    "SF" to listOf("铁蛋白","sf","ferritin","血清铁蛋白"),
    "TSAT" to listOf("tsat","转铁蛋白饱和度"),
    "Kt/V" to listOf("kt/v","ktv","spkt/v"),
    "ALT" to listOf("alt","丙氨酸氨基转移酶","谷丙转氨酶"),
    "AST" to listOf("ast","天门冬氨酸氨基转移酶","谷草转氨酶"),
    "TBil" to listOf("tbil","总胆红素"),
    "PLT" to listOf("plt","血小板","血小板计数"),
    "Scr" to listOf("肌酐","scr","crea","cr","血清肌酐")
)

fun canonicalLab(name:String):String{
    val n=name.trim().lowercase()
    return labAliases.entries.firstOrNull{(_,aliases)->aliases.any{n==it}}?.key?:name.trim()
}

private fun parseNumeric(raw:String):Double?{
    return raw.trim().toDoubleOrNull()?.takeIf{it.isFinite()}
}

fun latestLabValue(records:List<Record>,canonical:String):Pair<ResultRow,String>?{
    val labs=records.filter{it.kind=="化验"}.sortedByDescending{it.date}
    for(rec in labs){
        val match=rec.rows.firstOrNull{canonicalLab(it.key).equals(canonical,true)}
        if(match!=null) return match to rec.date
    }
    return null
}

private fun normalizeHb(row:ResultRow):Double?{
    val v=parseNumeric(row.value)?:return null
    return when(row.unit.trim().lowercase()){"g/dl"->v*10.0;"g/l"->v;else->null}
}

private fun normalizeP(row:ResultRow):Double?{
    val v=parseNumeric(row.value)?:return null
    return when(row.unit.trim().lowercase()){"mg/dl"->v*0.323;"mmol/l"->v;else->null}
}

private fun normalizeCa(row:ResultRow):Double?{
    val v=parseNumeric(row.value)?:return null
    return when(row.unit.trim().lowercase()){"mg/dl"->v*0.25;"mmol/l"->v;else->null}
}

private fun evalStatus(v:Double?,low:Double,high:Double):String=when{
    v==null->"empty"
    v<low->"low"
    v>high->"high"
    else->"normal"
}

fun coreMetricsGrid(records:List<Record>):List<CoreMetric>{
    data class Spec(val key:String,val display:String,val low:Double,val high:Double,val target:String,val norm:(ResultRow)->Double?)
    val specs=listOf(
        Spec("Hb","血红蛋白",110.0,130.0,"110–130 g/L",::normalizeHb),
        Spec("P","血磷",1.13,1.78,"1.13–1.78 mmol/L",::normalizeP),
        Spec("Ca","血钙",2.10,2.50,"2.10–2.50 mmol/L",::normalizeCa),
        Spec("iPTH","iPTH",150.0,600.0,"150–600 pg/mL"){parseNumeric(it.value)},
        Spec("K","血钾",3.5,5.5,"3.5–5.5 mmol/L"){parseNumeric(it.value)},
        Spec("ALB","白蛋白",35.0,55.0,"≥35 g/L"){parseNumeric(it.value)},
        Spec("SF","铁蛋白",200.0,500.0,"200–500 ng/mL"){parseNumeric(it.value)},
        Spec("TSAT","TSAT",20.0,50.0,"20–50%"){parseNumeric(it.value)},
        Spec("Kt/V","Kt/V",1.2,3.0,"≥1.2"){parseNumeric(it.value)}
    )
    return specs.map{spec->
        val found=latestLabValue(records,spec.key)
        if(found==null){
            CoreMetric(spec.key,spec.display,"—","","","empty",spec.target)
        }else{
            val (row,date)=found
            CoreMetric(spec.key,spec.display,row.value,row.unit,date,evalStatus(spec.norm(row),spec.low,spec.high),spec.target)
        }
    }
}

private fun strictLab(row:ResultRow,vararg units:String):Double? = if(units.any{row.unit.trim().equals(it,true)})parseNumeric(row.value) else null

fun evaluateMedicationSafety(records:List<Record>,extraMed:Record?=null):List<SafetyAlert>{
    val activeMeds=(listOfNotNull(extraMed)+records.filter{it.kind=="用药"&&it.id!=extraMed?.id}).distinctBy{it.id}.filter{!it.done}
    if(activeMeds.isEmpty()) return emptyList()
    val alerts=mutableListOf<SafetyAlert>()

    val hb=latestLabValue(records,"Hb")?.let{normalizeHb(it.first) to it.second}
    val k=latestLabValue(records,"K")?.let{strictLab(it.first,"mmol/L") to it.second}
    val ca=latestLabValue(records,"Ca")?.let{normalizeCa(it.first) to it.second}
    val p=latestLabValue(records,"P")?.let{normalizeP(it.first) to it.second}
    val alt=latestLabValue(records,"ALT")?.let{strictLab(it.first,"U/L","IU/L") to it.second}
    val ast=latestLabValue(records,"AST")?.let{strictLab(it.first,"U/L","IU/L") to it.second}
    val tbil=latestLabValue(records,"TBil")?.let{strictLab(it.first,"μmol/L","µmol/L","umol/L") to it.second}
    val sf=latestLabValue(records,"SF")?.let{strictLab(it.first,"ng/mL","μg/L","µg/L","ug/L") to it.second}
    val plt=latestLabValue(records,"PLT")?.let{strictLab(it.first,"10^9/L","×10^9/L","10⁹/L","×10⁹/L","10*9/L") to it.second}

    fun has(med:Record,vararg terms:String):Boolean{
        val resolved=resolveIngredients(med)
        if(resolved.ids.isNotEmpty())return terms.any{term->resolved.ids.any{id->id.contains(term,true)||identifyDrug(id)?.name?.contains(term,true)==true}}
        if(med.medication.composition!=null||exactComposition(med.title)!=null||med.medication.ingredient.isNotBlank())return false
        return terms.any{med.title.contains(it,true)}
    }

    activeMeds.forEach{med->
        val required=when{
            has(med,"他汀","atorvastatin","rosuvastatin","statin")->listOf("ALT" to alt?.first,"AST" to ast?.first)
            has(med,"西那卡塞","cinacalcet")->listOf("Ca" to ca?.first)
            has(med,"骨化三醇","calcitriol","帕立骨化醇","碳酸钙","calcium carbonate")->listOf("Ca" to ca?.first,"P" to p?.first)
            has(med,"沙坦","普利","valsartan","irbesartan","benazepril","螺内酯","spironolactone")->listOf("K" to k?.first)
            has(med,"促红素","epo","罗沙司他","roxadustat")->listOf("Hb" to hb?.first)
            has(med,"蔗糖铁","iron sucrose","铁注射")->listOf("SF" to sf?.first)
            has(med,"肝素","heparin","enoxaparin","依诺肝素","那屈肝素","达肝素")->listOf("PLT" to plt?.first)
            else->emptyList()
        }
        val missing=required.filter{it.second==null}.map{it.first}
        if(missing.isNotEmpty())alerts+=SafetyAlert(AlertLevel.INFO,"监测资料不足",med.title,missing.joinToString("、"),"缺少有效数值或单位，无法完成规则检查。")
        if(required.isEmpty())alerts+=SafetyAlert(AlertLevel.INFO,"药物规则覆盖不足",med.title,"暂无对应演示规则","请核实实际说明书及相互作用。")
        // Statins + Liver injury
        if(has(med,"他汀","atorvastatin","rosuvastatin","statin")){
            val altV=alt?.first
            val astV=ast?.first
            if((altV!=null&&altV>=120.0)||(astV!=null&&astV>=120.0)){
                alerts+=SafetyAlert(
                    AlertLevel.HIGH,
                    "肝酶达到演示筛查阈值（120 U/L）",
                    med.title,
                    listOfNotNull(altV?.let{"ALT $it"},astV?.let{"AST $it"},tbil?.first?.let{"TBil $it"}).joinToString(" · "),
                    "建议结合症状与肝病史复核是否暂停或减量，并排查急性肝损伤原因（需医生审核确认）。"
                )
            }else if((altV!=null&&altV>40.0)||(astV!=null&&astV>40.0)){
                alerts+=SafetyAlert(
                    AlertLevel.CAUTION,
                    "肝酶超过演示筛查值（40 U/L），核对实际参考范围",
                    med.title,
                    listOfNotNull(altV?.let{"ALT $it"},astV?.let{"AST $it"}).joinToString(" · "),
                    "注意监测肝功能趋势，关注肌痛/乏力等不良反应。"
                )
            }
        }
        // Cinacalcet + Hypocalcemia
        if(has(med,"西那卡塞","cinacalcet")){
            ca?.first?.let{v->
                if(v<1.88){
                    alerts+=SafetyAlert(
                        AlertLevel.CONTRA,
                        "重度低钙血症禁忌/暂停警示",
                        med.title,
                        "血钙 $v mmol/L（${ca.second}）",
                        "校正血钙低于安全下限，建议医生立即评估暂停给药及补钙监测，警惕抽搐与 QT 延长。"
                    )
                }else if(v<2.10){
                    alerts+=SafetyAlert(
                        AlertLevel.HIGH,
                        "低钙血症风险",
                        med.title,
                        "血钙 $v mmol/L（${ca.second}）",
                        "建议复查校正血钙、血磷与 iPTH，评估是否减量或暂缓起始。"
                    )
                }
            }
        }
        // Calcitriol / Paricalcitol / Calcium carbonate + Hypercalcemia or Hyperphosphatemia
        if(has(med,"骨化三醇","calcitriol","帕立骨化醇","碳酸钙","calcium carbonate")){
            ca?.first?.let{v->
                if(v>2.65){
                    alerts+=SafetyAlert(
                        AlertLevel.HIGH,
                        "高钙血症风险，警惕血管钙化",
                        med.title,
                        "血钙 $v mmol/L（${ca.second}）",
                        "血钙明显高于目标范围，建议医生评估减停活性维 D 或改用不含钙磷结合剂。"
                    )
                }
            }
            if(has(med,"骨化三醇","calcitriol")) p?.first?.let{pv->
                if(pv>2.0){
                    alerts+=SafetyAlert(
                        AlertLevel.CAUTION,
                        "伴明显高磷血症",
                        med.title,
                        "血磷 $pv mmol/L（${p.second}）",
                        "活性维生素 D 可能升高血磷，建议配合强化控磷后复核。"
                    )
                }
            }
        }
        // RASi / Spironolactone + Hyperkalemia
        if(has(med,"沙坦","普利","valsartan","irbesartan","benazepril","螺内酯","spironolactone")){
            k?.first?.let{v->
                if(v>=6.0){
                    alerts+=SafetyAlert(
                        AlertLevel.CONTRA,
                        "高钾血症高危（≥6.0 mmol/L）",
                        med.title,
                        "血钾 $v mmol/L（${k.second}）",
                        "高钾危急风险，需立即进行临床评估与心电监护，复核是否暂停保钾/RAS 阻断药。"
                    )
                }else if(v>5.5){
                    alerts+=SafetyAlert(
                        AlertLevel.HIGH,
                        "血钾偏高，注意潴钾风险",
                        med.title,
                        "血钾 $v mmol/L（${k.second}）",
                        "建议复查血钾并排查饮食及合并用药，必要时医生评估调整方案。"
                    )
                }
            }
        }
        // ESA / Roxadustat + high Hb
        if(has(med,"促红素","epo","罗沙司他","roxadustat")){
            hb?.first?.let{v->
                if(v>130.0){
                    alerts+=SafetyAlert(
                        AlertLevel.HIGH,
                        "血红蛋白高于常规上限（>130 g/L）",
                        med.title,
                        "Hb $v g/L（${hb.second}）",
                        "Hb 过高增加血栓与心血管风险，建议医生复核减量或暂停给药。"
                    )
                }
            }
            if(has(med,"罗沙司他","roxadustat")) k?.first?.let{kv->
                if(kv>5.5){
                    alerts+=SafetyAlert(
                        AlertLevel.CAUTION,
                        "罗沙司他期间血钾偏高",
                        med.title,
                        "血钾 $kv mmol/L（${k.second}）",
                        "说明书提示需警惕高钾血症，建议复查电解质。"
                    )
                }
            }
        }
        // IV Iron + high ferritin
        if(has(med,"蔗糖铁","iron sucrose","铁注射")){
            sf?.first?.let{v->
                if(v>800.0){
                    alerts+=SafetyAlert(
                        AlertLevel.HIGH,
                        "铁蛋白显著升高（>800 ng/mL）",
                        med.title,
                        "SF $v ng/mL（${sf.second}）",
                        "需警惕铁过负荷或伴发急性炎症，建议医生暂缓静脉补铁并复查 TSAT 与 CRP。"
                    )
                }
            }
        }
        // Heparin / LMWH + thrombocytopenia
        if(has(med,"肝素","heparin","enoxaparin","依诺肝素","那屈肝素","达肝素")){
            plt?.first?.let{v->
                if(v<100.0){
                    alerts+=SafetyAlert(
                        AlertLevel.HIGH,
                        "血小板偏低（<100×10⁹/L）",
                        med.title,
                        "PLT $v（${plt.second}）",
                        "需评估出血风险并排查肝素诱导血小板减少症（HIT），建议考虑替代抗凝方案。"
                    )
                }
            }
        }
    }

    // Duplicate drug-class warning (e.g., ESA + Roxadustat, or two LMWH/Heparin)
    val esaCount=activeMeds.count{has(it,"促红素","epo")}
    val hifCount=activeMeds.count{has(it,"罗沙司他","roxadustat")}
    if(esaCount>0&&hifCount>0){
        alerts+=SafetyAlert(
            AlertLevel.CAUTION,
            "贫血药物联合提示（ESA + HIF-PHI）",
            "促红素 / 罗沙司他",
            "当前同时存在两类升 Hb 药物",
            "请核对是否为过渡期切换；通常不建议常规联用，注意避免 Hb 升高过快。"
        )
    }

    val heparinCount=activeMeds.count{has(it,"低分子肝素","普通肝素","heparin","enoxaparin","依诺肝素")}
    if(heparinCount>1){
        alerts+=SafetyAlert(
            AlertLevel.CAUTION,
            "存在多条肝素类抗凝记录",
            "抗凝药物",
            "当前启用 $heparinCount 条肝素类记录",
            "请确认旧方案是否已停用，防止重复抗凝增加出血风险。"
        )
    }

    alerts+=interactionAlerts(records,extraMed)
    return alerts.sortedBy{it.level.rank}
}

fun suggestRechecksForMed(medTitle:String):List<RecheckSuggestion>{
    val t=medTitle.lowercase()
    return when{
        t.contains("西那卡塞")||t.contains("cinacalcet")->listOf(
            RecheckSuggestion("复查血钙与血磷",7,"西那卡塞调量期需 1 周内评估低钙风险"),
            RecheckSuggestion("复查 iPTH",28,"评估 SHPT 控制效果并滴定剂量")
        )
        t.contains("骨化三醇")||t.contains("calcitriol")||t.contains("帕立骨化醇")->listOf(
            RecheckSuggestion("复查血钙与血磷",7,"活性维生素 D 警惕高钙/高磷血症"),
            RecheckSuggestion("复查 iPTH",28,"评估甲状旁腺抑制疗效")
        )
        t.contains("司维拉姆")||t.contains("sevelamer")||t.contains("碳酸钙")->listOf(
            RecheckSuggestion("复查血磷与血钙",28,"评估磷结合剂降磷疗效")
        )
        t.contains("促红素")||t.contains("epo")||t.contains("罗沙司他")||t.contains("roxadustat")->listOf(
            RecheckSuggestion("复查血常规（Hb）",14,"贫血治疗初期每 2–4 周评估 Hb 速率"),
            RecheckSuggestion("复查铁蛋白与 TSAT",28,"排查铁缺乏导致的低反应性")
        )
        t.contains("蔗糖铁")||t.contains("iron sucrose")->listOf(
            RecheckSuggestion("复查 Hb、铁蛋白、TSAT",28,"评估静脉补铁反应与铁负荷")
        )
        t.contains("他汀")||t.contains("atorvastatin")->listOf(
            RecheckSuggestion("复查肝功能（ALT/AST）",28,"监测他汀类肝酶变化"),
            RecheckSuggestion("复查血脂（LDL-C）",28,"按需要最早 4 周评估调脂反应")
        )
        t.contains("肝素")||t.contains("heparin")||t.contains("enoxaparin")->listOf(
            RecheckSuggestion("复查血小板计数（PLT）",7,"监测血小板变化与出血征象")
        )
        t.contains("沙坦")||t.contains("普利")||t.contains("螺内酯")->listOf(
            RecheckSuggestion("复查血钾（K）",7,"监测高钾血症风险")
        )
        else->emptyList()
    }
}

val symptomQuickChips=listOf(
    "透析中腹痛",
    "透析中低血压",
    "胸闷",
    "头痛",
    "肌肉痉挛",
    "皮肤瘙痒",
    "恶心呕吐",
    "透析后乏力",
    "心悸",
    "发热"
)

fun symptomSearchQuery(symptom:String):String=when{
    symptom.contains("腹痛")->"hemodialysis intradialytic abdominal pain mesenteric ischemia"
    symptom.contains("低血压")->"intradialytic hypotension hemodialysis management"
    symptom.contains("胸闷")->"hemodialysis chest pain dyspnea differential"
    symptom.contains("头痛")->"hemodialysis headache dialysis disequilibrium"
    symptom.contains("痉挛")->"hemodialysis muscle cramps prevention treatment"
    symptom.contains("瘙痒")->"chronic kidney disease associated pruritus hemodialysis"
    symptom.contains("恶心")||symptom.contains("呕吐")->"hemodialysis nausea vomiting intradialytic"
    symptom.contains("乏力")->"post-dialysis fatigue hemodialysis recovery"
    symptom.contains("心悸")->"hemodialysis arrhythmia palpitations potassium"
    symptom.contains("发热")->"hemodialysis catheter related bloodstream infection fever"
    else->"hemodialysis complication management"
}

fun deltaSummary(previous:Double?,current:Double?):String{
    if(previous==null||current==null) return ""
    val diff=current-previous
    if(abs(diff)<0.005) return "持平"
    val sign=if(diff>0)"↑ +" else "↓ "
    return "$sign${"%.2f".format(diff).trimEnd('0').trimEnd('.')}"
}

fun targetDateAfter(days:Long,anchor:String=today()):String=LocalDate.parse(anchor).plusDays(days).toString()
