package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*

@Composable fun P1RuleRegistry(d:Desk,open:(Record)->Unit,save:(Record)->Unit){
    var expanded by remember{mutableStateOf(false)}
    var ingredient by remember{mutableStateOf("")}
    var kind by remember{mutableStateOf(p1RuleKinds.first())}
    var sourceId by remember{mutableStateOf("")}
    var quote by remember{mutableStateOf("")}
    var reviewer by remember{mutableStateOf("")}
    var notes by remember{mutableStateOf("")}
    var until by remember{mutableStateOf("")}
    var status by remember{mutableStateOf("")}
    val candidates=d.records.filter{it.owner.isBlank()&&it.kind=="资料"&&it.group=="说明书"&&!it.done&&it.documentInfo.version.isNotBlank()}
    CardArea{
        Label("药品规则审核与版本管理",17,Ink,true)
        Label("原文摘录与审核登记，不直接作为自动诊疗规则。",13,Muted)
        OutlinedButton({expanded=!expanded}){Text(if(expanded)"收起规则管理" else "展开规则管理")}
        if(expanded){
            Field("有效成分",ingredient){ingredient=it.take(120)}
            Choices(p1RuleKinds,kind){kind=it}
            val filtered=candidates.filter{ingredient.isNotBlank()&&(it.title.contains(ingredient,true)||it.documentInfo.product.contains(ingredient,true)||it.notes.contains(ingredient,true))}
            filtered.take(12).forEach{r->
                Row{RadioButton(sourceId==r.id,{sourceId=r.id;quote=""});Label(r.title+" · "+r.documentInfo.version,13)}
                OutlinedButton({open(r)}){Text("查看原始说明书")}
            }
            if(filtered.isEmpty())Label("无匹配的有版本说明书，请先从公共药品库导入并核验。",13,Muted)
            Field("逐字摘录原说明书（10–1500字）",quote,true){quote=it.take(1500)}
            Field("审核人",reviewer){reviewer=it.take(80)}
            Field("适用人群、地区、理由及局限",notes,true){notes=it.take(1000)}
            Field("下次复核 yyyy-MM-dd",until){until=it.take(10)}
            Button(onClick={
                val source=filtered.firstOrNull{it.id==sourceId}
                if(source==null)status="请先选择当前有效说明书"
                else runCatching{p1BuildRuleReview(ingredient,kind,source,quote,reviewer,notes,until)}.onSuccess{save(it);status="已提交登记，保存结果以系统提示为准"}.onFailure{status=it.message?:"登记失败"}
            }){Text("登记人工审核规则")}
            if(status.isNotBlank())Label(status,13,Muted)
            d.records.filter{it.owner.isBlank()&&it.kind=="资料"&&it.group==P1_RULE_GROUP&&!it.done}.sortedByDescending{it.date}.take(30).forEach{r->
                Label(r.title+" · "+r.documentInfo.version+" · "+r.date,13)
                Label(p1RuleReviewStatus(r,d.records),12,Muted)
                OutlinedButton({open(r)}){Text("查看审核记录")}
            }
        }
    }
}
