package cn.hemo.desk

import androidx.compose.runtime.Composable

@Composable fun SpecialtyFieldsEditor(r:Record,change:(Record)->Unit){
    val s=r.specialty
    when(r.kind){
        "透析"->{
            val t=s.dialysis
            fun set(v:DialysisSession)=change(r.copy(specialty=s.copy(dialysis=v)))
            Label("治疗参数（实际记录，不自动推算）",16,bold=true)
            Choices(listOf("HD","HDF","HP","联合治疗","其他"),t.modality){set(t.copy(modality=it))}
            Field("治疗时长（分钟）",t.durationMinutes){set(t.copy(durationMinutes=it.trim()))}
            Field("透前体重（kg）",t.preWeightKg){set(t.copy(preWeightKg=it.trim()))}
            Field("透后体重（kg）",t.postWeightKg){set(t.copy(postWeightKg=it.trim()))}
            Field("干体重（kg）",t.dryWeightKg){set(t.copy(dryWeightKg=it.trim()))}
            Field("实际超滤量（mL）",t.actualUfMl){set(t.copy(actualUfMl=it.trim()))}
            Field("透前血压（mmHg）",t.preBp){set(t.copy(preBp=it.trim()))}
            Field("透后血压（mmHg）",t.postBp){set(t.copy(postBp=it.trim()))}
            Field("最低血压（mmHg）",t.lowestBp){set(t.copy(lowestBp=it.trim()))}
            Field("血流量（mL/min）",t.bloodFlowMlMin){set(t.copy(bloodFlowMlMin=it.trim()))}
            Field("透析器型号",t.dialyzer){set(t.copy(dialyzer=it))}
            Field("实际抗凝记录",t.anticoagulant,true){set(t.copy(anticoagulant=it))}
            Field("使用通路",t.access){set(t.copy(access=it))}
            Field("治疗中事件与处理",t.events,true){set(t.copy(events=it))}
        }
        "血管通路"->{
            val t=s.access
            fun set(v:AccessObservation)=change(r.copy(specialty=s.copy(access=v)))
            Label("血管通路专项记录",16,bold=true)
            Choices(listOf("AVF","AVG","TCC","NCC","其他"),t.accessType){set(t.copy(accessType=it))}
            Field("部位及侧别",t.site){set(t.copy(site=it))}
            Field("实际通路状态",t.status){set(t.copy(status=it))}
            Field("检查及观察记录",t.examination,true){set(t.copy(examination=it))}
            Field("已采取措施",t.intervention,true){set(t.copy(intervention=it))}
            Field("随访计划",t.followUp,true){set(t.copy(followUp=it))}
        }
        "症状"->{
            val t=s.symptom
            fun set(v:SymptomObservation)=change(r.copy(specialty=s.copy(symptom=v)))
            Field("实际发作时间",t.onset){set(t.copy(onset=it))}
            Choices(listOf("透析前","透析中","透析后","非透析日","未标明"),t.phase){set(t.copy(phase=it))}
            Field("持续时间（注明单位）",t.duration){set(t.copy(duration=it))}
            Field("患者自述评分（0–10，可留空）",t.intensity){set(t.copy(intensity=it.trim()))}
            Field("伴随症状及体征",t.associatedSigns,true){set(t.copy(associatedSigns=it))}
            Field("实际处理经过",t.measures,true){set(t.copy(measures=it))}
            Field("处理后结果",t.outcome,true){set(t.copy(outcome=it))}
        }
        "复查"->{
            val t=s.recheck
            fun set(v:RecheckPlan)=change(r.copy(specialty=s.copy(recheck=v)))
            Field("复查原因",t.reason,true){set(t.copy(reason=it))}
            Field("责任人（可选）",t.responsible){set(t.copy(responsible=it))}
            Field("实际复查日期（yyyy-MM-dd）",t.reviewedDate){set(t.copy(reviewedDate=it.trim()))}
            Field("复查结果与审核记录",t.result,true){set(t.copy(result=it))}
        }
    }
}
