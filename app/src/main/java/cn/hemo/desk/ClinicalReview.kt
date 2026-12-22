package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable fun EvidenceResults(hits:List<EvidencePassage>,open:(Record)->Unit){
    if(hits.isEmpty())Empty("未找到相关正文片段。请换关键词或导入原文；不能据此判断没有医学证据。")
    hits.forEach{h->CardArea{
        Label(h.record.title,16,Ink,true)
        Label("原文字符 "+(h.start+1)+"–"+h.end+" · "+h.record.date,12,Muted)
        if(h.record.source.isNotBlank())Label(h.record.source,12,Muted)
        SelectionContainer{Label(h.text,14)}
        Label("本地匹配片段，未经循证审核。",12,Muted)
        OutlinedButton({open(h.record)}){Text("查看原文记录")}
    }}
}
@Composable fun ClinicalReview(d:Desk,p:Patient,open:(Record)->Unit,setup:()->Unit,save:(Record)->Unit,configureRoutes:()->Unit){
    PatientCaseWorkspace(d,p,open,setup,save,configureRoutes)
    P1PatientPanel(d,p,open)
    val c=patientContext(d,p.id)?:return
    CardArea{
        Label("本地用药规则复核（独立于 AI）",17,Ink,true)
        val alerts=evaluateMedicationSafety(c.records.filter{it.kind!="化验"||it.labMetadata.verified})
        if(alerts.isEmpty())Label("当前演示规则未命中，不等于安全。",14,Muted)
        alerts.forEach{a->Label(a.level.label+" · "+a.drug+" · "+a.title,14,Peach,true);Label(a.trigger+"；"+a.advice,13,Muted)}
    }
}
