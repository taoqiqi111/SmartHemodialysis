package cn.hemo.desk

import androidx.compose.runtime.Composable

@Composable fun SpecialtyFieldsEditor(r:Record,change:(Record)->Unit){
    val s=r.specialty
    when(r.kind){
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
    }
}
