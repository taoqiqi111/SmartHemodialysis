package cn.hemo.desk

import java.time.LocalDate

data class AccessOverview(
    val accessId:String,val type:String,val side:String,val site:String,val status:String,
    val establishedDate:String,val lastEventDate:String,val nextReview:String,
    val eventCount:Int,val latest:Record,val events:List<Record>
){
    fun reviewState(on:LocalDate=LocalDate.now()):String{
        val due=runCatching{LocalDate.parse(nextReview)}.getOrNull()?:return "未安排"
        return when{due<on->"已逾期";due==on->"今日复查";else->"待复查"}
    }
}
fun accessOverviews(records:List<Record>):List<AccessOverview>{
    val events=records.filter{it.kind=="通路"&&it.accessEvent!=null}
    return events.groupBy{r->
        val a=r.accessEvent!!
        r.owner to a.accessId.ifBlank{a.type+"|"+a.side+"|"+a.site+"|"+r.id}
    }.mapNotNull{(key,items)->
        val id=key.second
        val ordered=items.sortedWith(compareBy<Record>{it.date}.thenBy{it.id})
        val latest=ordered.lastOrNull()?:return@mapNotNull null
        val a=latest.accessEvent?:return@mapNotNull null
        val status=a.accessStatus.ifBlank{if(a.event.contains("拔除")||a.event.contains("废弃"))"已拔除" else "状态未记录"}
        val next=a.nextReview
        AccessOverview(id,a.type,a.side,a.site,status,
            ordered.firstNotNullOfOrNull{it.accessEvent?.establishedDate?.takeIf{v->v.isNotBlank()}}.orEmpty(),
            latest.date,next,ordered.size,latest,ordered.asReversed())
    }.sortedWith(compareBy<AccessOverview>{it.nextReview.isBlank()}.thenBy{it.nextReview}.thenBy{it.accessId})
}

data class LongitudinalLabValue(val date:String,val group:String,val name:String,val value:String,val unit:String,val reference:String,val flag:String)
data class LongitudinalSummary(
    val recordCount:Int,val firstRecordDate:String,val lastRecordDate:String,
    val activeMedicationCount:Int,val verifiedLabCount:Int,val latestLabs:List<LongitudinalLabValue>,
    val dialysisSessionCount:Int,val lastDialysisDate:String,val meanUrr:Double?,val meanKtV:Double?,
    val pendingFollowups:Int,val overdueFollowups:Int,val accessCount:Int,val accessReviewOverdue:Int,
    val symptomCount:Int,val educationCount:Int
)
fun longitudinalSummary(patient:Patient,records:List<Record>,on:LocalDate=LocalDate.now()):LongitudinalSummary{
    val rows=records.filter{it.owner==patient.id&&it.kind!="资料"}
    val labs=rows.filter{it.kind=="化验"&&it.labMetadata.verified&&it.rows.isNotEmpty()}.sortedByDescending{it.date}
    val latest=linkedMapOf<String,LongitudinalLabValue>()
    labs.forEach{r->r.rows.forEach{v->
        val key=v.key.trim().lowercase()+"|"+v.unit.trim().lowercase()
        if(key !in latest)latest[key]=LongitudinalLabValue(r.date,r.group,v.key,v.value,v.unit,v.reference,v.flag)
    }}
    val sessions=rows.filter{it.treatmentSession!=null}.sortedByDescending{it.date}
    val adequacy=sessions.map{dialysisAdequacy(it.treatmentSession!!)}
    val urr=adequacy.mapNotNull{it.urrPercent}.takeIf{it.isNotEmpty()}?.average()
    val ktv=adequacy.mapNotNull{it.spKtV}.takeIf{it.isNotEmpty()}?.average()
    val pending=rows.filter{it.kind=="复查"&&!it.done}
    val accesses=accessOverviews(rows)
    return LongitudinalSummary(rows.size,rows.minOfOrNull{it.date}.orEmpty(),rows.maxOfOrNull{it.date}.orEmpty(),
        rows.count{it.kind=="用药"&&!it.done},labs.size,latest.values.take(12),
        sessions.size,sessions.firstOrNull()?.date.orEmpty(),urr,ktv,
        pending.size,pending.count{runCatching{LocalDate.parse(it.date).isBefore(on)}.getOrDefault(false)},
        accesses.count{it.status=="使用中"},accesses.count{it.status in listOf("使用中","成熟待评估","暂未使用","功能异常待评估")&&it.reviewState(on)=="已逾期"},
        rows.count{it.kind=="症状"||it.specialty.symptom.onset.isNotBlank()},
        rows.count{it.kind=="宣教"||it.education!=null})
}

data class ClinicalReportOptions(
    val startDate:String="",val endDate:String="",
    val includeProfile:Boolean=true,val includeMedication:Boolean=true,val includeLabs:Boolean=true,
    val includeDialysis:Boolean=true,val includeFollowups:Boolean=true,val includeAccess:Boolean=true,
    val includeSymptoms:Boolean=true,val includeEducation:Boolean=true
)
fun reportRecords(records:List<Record>,options:ClinicalReportOptions):List<Record>{
    val start=options.startDate.takeIf{it.isNotBlank()}?.let{LocalDate.parse(it)}
    val end=options.endDate.takeIf{it.isNotBlank()}?.let{LocalDate.parse(it)}
    require(start==null||end==null||start<=end){"报告开始日期不能晚于结束日期"}
    return records.filter{r->(start==null||!LocalDate.parse(r.date).isBefore(start))&&(end==null||!LocalDate.parse(r.date).isAfter(end))}.sortedBy{it.date}
}
private fun reportEscape(value:String)=value.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;")
private fun reportCell(value:String)=reportEscape(value.ifBlank{"—"})
fun buildClinicalReportHtml(patient:Patient,records:List<Record>,options:ClinicalReportOptions=ClinicalReportOptions(),generatedOn:String=today()):String{
    // Defense in depth: never allow a caller's mixed record list to leak another patient's data.
    val rows=reportRecords(records.filter{it.owner==patient.id&&it.kind!="资料"},options)
    val out=StringBuilder()
    out.append("<!doctype html><html><head><meta charset='utf-8'><style>")
    out.append("@page{size:A4;margin:12mm}body{font-family:sans-serif;color:#18222b;font-size:10pt;margin:0;line-height:1.4}h1{font-size:19pt}h2{font-size:14pt;margin-top:20px;border-bottom:1px solid #aaa;padding-bottom:4px}h3{font-size:11pt;margin:12px 0 4px}table{width:100%;border-collapse:collapse;table-layout:fixed;margin:7px 0 14px}td,th{border:1px solid #bbb;padding:5px;vertical-align:top;word-break:break-word;white-space:pre-wrap}th{background:#edf3f6;text-align:left}thead{display:table-header-group}tr{break-inside:avoid;page-break-inside:avoid}.warning{margin-top:24px;border-top:1px solid #aaa;padding-top:10px;font-size:9pt;color:#444}")
    out.append("</style></head><body>")
    out.append("<h1>SmartHemodialysis 患者临床工作报告</h1><p>生成日期："+reportCell(generatedOn)+" · 患者："+reportCell(patient.name)+" · 档案编号："+reportCell(patient.code)+"</p>")
    out.append("<p>报告区间："+reportCell(options.startDate.ifBlank{"全部"})+" 至 "+reportCell(options.endDate.ifBlank{"至今"})+" · 纳入记录 "+rows.size+" 条</p>")
    if(options.includeProfile){
        val m=patient.clinical
        out.append("<h2>患者基本资料与长期临床记忆（人工确认）</h2><table>")
        listOf("性别/年龄" to listOf(patient.sex,patient.age).filter{it.isNotBlank()}.joinToString(" / "),"首次透析" to patient.firstDate,"班次" to patient.schedule,
            "主要疾病" to m.primaryDisease,"合并症" to m.comorbidities,"过敏史" to m.allergies,"药物不耐受" to m.intolerance,
            "既往治疗" to m.priorTreatment,"住院史" to m.hospitalHistory,"残余尿" to m.residualUrine,"确认备注" to m.confirmedNotes)
            .forEach{(k,v)->out.append("<tr><th>"+reportCell(k)+"</th><td>"+reportCell(v)+"</td></tr>")}
        out.append("</table>")
    }
    if(options.includeMedication){
        val meds=rows.filter{it.kind=="用药"}
        out.append("<h2>用药记录（"+meds.size+"）</h2><table><thead><tr><th>日期/状态</th><th>药品、商品名与成分</th><th>剂量及用法</th><th>适应证/阶段</th><th>版本/变更</th></tr></thead>")
        meds.forEach{r->
            val m=r.medication
            out.append("<tr><td>"+reportCell(r.date+(if(r.done)" · 已停用" else " · 有效"))+"</td><td>"+reportCell(r.title+" · "+m.product+" · "+m.ingredient)+"</td><td>"+reportCell(medicationSummary(r)+" · "+m.route+" · "+m.frequency+" · "+m.timing)+"</td><td>"+reportCell(m.indication+" · "+m.phase)+"</td><td>"+reportCell("v"+m.version+" · "+m.changeReason)+"</td></tr>")
            m.history.forEach{h->
                out.append("<tr><td>"+reportCell(h.date+" · 历史版本")+"</td><td>"+reportCell(h.title+" · "+h.plan.product+" · "+h.plan.ingredient)+"</td><td>"+reportCell(h.plan.dose+" "+h.plan.unit+" · "+h.plan.route+" · "+h.plan.frequency+" · "+h.plan.timing)+"</td><td>"+reportCell(h.plan.indication+" · "+h.plan.phase)+"</td><td>"+reportCell("v"+h.version+" · "+h.reason)+"</td></tr>")
            }
        }
        out.append("</table>")
    }
    if(options.includeLabs){
        val labs=rows.filter{it.kind=="化验"}
        out.append("<h2>化验记录（"+labs.size+"；逐条标明核验状态）</h2>")
        labs.forEach{r->
            val m=r.labMetadata
            out.append("<h3>"+reportCell(r.date+" · "+r.group+" · "+r.title)+" · "+(if(m.verified)"已核验" else "未核验")+"</h3>")
            out.append("<p>"+reportCell("报告机构："+m.institution+"；标本："+m.specimen+"；方法："+m.method+"；采样："+m.sampleDate+" "+m.sampleTime+"；报告编号："+m.reportedId)+"</p>")
            out.append("<table><thead><tr><th>项目</th><th>结果/标记</th><th>单位</th><th>原报告参考范围</th></tr></thead>")
            r.rows.forEach{v->out.append("<tr><td>"+reportCell(v.key)+"</td><td>"+reportCell(v.value+" "+v.flag)+"</td><td>"+reportCell(v.unit)+"</td><td>"+reportCell(v.reference)+"</td></tr>")}
            out.append("</table>")
        }
    }
    if(options.includeDialysis){
        val sessions=rows.filter{it.treatmentSession!=null}
        val prescriptions=rows.filter{it.kind=="透析处方"&&it.treatmentPrescription!=null}
        out.append("<h2>透析处方与治疗记录（"+prescriptions.size+" 项处方，"+sessions.size+" 次治疗）</h2>")
        if(prescriptions.isNotEmpty()){
            out.append("<h3>处方记录</h3><table><thead><tr><th>日期/方式/时长</th><th>Qb/Qd/透析器</th><th>目标体重/UF</th><th>通路/透析液</th><th>抗凝/调整原因</th></tr></thead>")
            prescriptions.forEach{r->
                val p=r.treatmentPrescription!!
                out.append("<tr><td>"+reportCell(r.date+" · "+p.modality+" / "+p.minutes+" min")+"</td><td>"+reportCell(p.bloodFlow+" / "+p.dialysateFlow+" / "+p.dialyzer)+"</td><td>"+reportCell(p.targetWeight+" kg / "+p.plannedUfMl+" mL")+"</td><td>"+reportCell(p.access+" · Na "+p.sodium+" · K "+p.potassium+" · Ca "+p.calcium+" · HCO3 "+p.bicarbonate+" · "+p.temperature+" ℃")+"</td><td>"+reportCell(p.anticoagulant+" "+p.anticoagulantDose+" · "+p.changeReason)+"</td></tr>")
            }
            out.append("</table>")
        }
        out.append("<h3>实际治疗记录</h3><table><thead><tr><th>日期/模式/时长</th><th>体重/超滤</th><th>实际血流/抗凝/置换液</th><th>透前/透后尿素</th><th>URR/Kt/V</th><th>提前结束/分时事件</th></tr></thead>")
        sessions.forEach{r->
            val s=r.treatmentSession!!
            val a=dialysisAdequacy(s)
            val vitals=s.vitals.joinToString("\n"){v->"T+"+v.minute+" min · BP "+v.sbp+"/"+v.dbp+" mmHg · HR "+v.pulse+" · "+v.symptoms+" · "+v.intervention+" · "+v.response}
            out.append("<tr><td>"+reportCell(r.date+" · "+s.prescription.modality+" / "+s.actualMinutes+" min · 开始 "+s.startTime)+"</td><td>"+reportCell(s.preKg+" → "+s.postKg+" kg · "+s.machineUfMl+" mL")+"</td><td>"+reportCell(s.actualBloodFlow+" mL/min · "+s.actualAnticoagulation+" · "+s.replacementL+" L")+"</td><td>"+reportCell(s.preBun+" → "+s.postBun+" "+s.bunUnit)+"</td><td>"+reportCell(a.urrPercent?.let{String.format(java.util.Locale.US,"%.1f%%",it)}?:"资料不足")+" / "+reportCell(a.spKtV?.let{String.format(java.util.Locale.US,"%.2f",it)}?:"资料不足")+"</td><td>"+reportCell((if(s.endedEarly)"提前结束："+s.endReason else "正常结束")+"\n"+vitals)+"</td></tr>")
        }
        out.append("</table>")
    }
    if(options.includeFollowups){
        val follow=rows.filter{it.kind=="复查"}
        out.append("<h2>复查计划（"+follow.size+"）</h2><table><thead><tr><th>计划日期</th><th>项目</th><th>状态/审核日期</th><th>结论/改期理由/备注</th></tr></thead>")
        follow.forEach{r->
            val f=r.followup
            out.append("<tr><td>"+reportCell(r.date)+"</td><td>"+reportCell(r.title)+"</td><td>"+reportCell((if(r.done)"已完成" else if(r.date<generatedOn)"逾期" else "待办")+" · "+f?.reviewedOn.orEmpty())+"</td><td>"+reportCell(f?.outcome.orEmpty()+" · 改期："+f?.rescheduleReason.orEmpty()+" · "+r.notes)+"</td></tr>")
        }
        out.append("</table>")
    }
    if(options.includeAccess){
        val access=rows.filter{it.accessEvent!=null}
        out.append("<h2>血管通路管理与事件（"+access.size+"）</h2><table><thead><tr><th>日期/通路</th><th>状态/事件</th><th>体征/穿刺/感染</th><th>量化数据/超声/压力</th><th>检查/干预/结果/复查</th></tr></thead>")
        access.forEach{r->
            val a=r.accessEvent!!
            out.append("<tr><td>"+reportCell(r.date+" · "+a.accessId+" · "+a.type+" · "+a.side+" "+a.site+" · 建立 "+a.establishedDate+" · 最近穿刺 "+a.lastCannulationDate)+"</td><td>"+reportCell(a.accessStatus+" · "+a.event)+"</td><td>"+reportCell("震颤 "+a.thrill+"；杂音 "+a.bruit+"；皮肤 "+a.skin+"；穿刺 "+a.puncture+"；感染评估 "+a.infectionAssessment)+"</td><td>"+reportCell("血流 "+a.flowMlMin+" mL/min；狭窄 "+a.stenosisPercent+"%；再循环 "+a.recirculationPercent+"%；动脉压 "+a.arterialPressure+"；静脉压 "+a.venousPressure+"；超声 "+a.ultrasound)+"</td><td>"+reportCell("检查人员 "+a.reviewer+" · 检查日期 "+a.reviewedAt+"；干预 "+a.intervention+"；结果 "+a.outcome+"；下次复查 "+a.nextReview)+"</td></tr>")
        }
        out.append("</table>")
    }
    if(options.includeSymptoms){
        val symptoms=rows.filter{it.kind=="症状"||it.specialty.symptom.onset.isNotBlank()}
        out.append("<h2>症状与并发事件（"+symptoms.size+"）</h2><table><thead><tr><th>日期</th><th>症状/阶段/起始</th><th>表现/强度</th><th>措施/结果</th></tr></thead>")
        symptoms.forEach{r->
            val s=r.specialty.symptom
            out.append("<tr><td>"+reportCell(r.date)+"</td><td>"+reportCell(r.title+" · "+s.phase+" · "+s.onset)+"</td><td>"+reportCell(s.associatedSigns+" · "+s.intensity+" / 10 · "+r.notes)+"</td><td>"+reportCell(s.measures+" · "+s.outcome)+"</td></tr>")
        }
        out.append("</table>")
    }
    if(options.includeEducation){
        val education=rows.filter{it.kind=="宣教"||it.education!=null}
        out.append("<h2>患者宣教与共同计划（"+education.size+"）</h2><table><thead><tr><th>日期/主题</th><th>执行情况与困难</th><th>共同计划/复述</th><th>下次回访</th></tr></thead>")
        education.forEach{r->
            val e=r.education
            out.append("<tr><td>"+reportCell(r.date+" · "+(e?.topic?: "主题未记录")+" · "+r.title)+"</td><td>"+reportCell(e?.adherence.orEmpty()+" · "+e?.barriers.orEmpty())+"</td><td>"+reportCell(e?.agreedPlan.orEmpty()+" · "+e?.teachBack.orEmpty())+"</td><td>"+reportCell(e?.nextReview.orEmpty())+"</td></tr>")
        }
        out.append("</table>")
    }
    out.append("<p class='warning'>本报告仅汇总本机录入资料，不是正式医嘱、诊断证明或医疗证明。自动计算值仅供数据核对，不构成疗效评价或治疗建议。请以原始报告、正式病历及主管医师核对为准。</p></body></html>")
    return out.toString()
}
