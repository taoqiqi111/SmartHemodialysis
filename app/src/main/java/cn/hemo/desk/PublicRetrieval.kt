package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.sqrt

fun cosineScore(a:List<Double>,b:List<Double>):Double{
    require(a.size==b.size&&a.isNotEmpty()&&a.all{it.isFinite()}&&b.all{it.isFinite()})
    val aa=a.sumOf{it*it};val bb=b.sumOf{it*it}
    require(aa>0&&bb>0&&aa.isFinite()&&bb.isFinite())
    return (a.indices.sumOf{a[it]*b[it]}/sqrt(aa)/sqrt(bb)).coerceIn(-1.0,1.0)
}
data class RankedPassage(val passage:EvidencePassage,val score:Double)
suspend fun semanticPublicSearch(cfg:Channel,embedding:String,rerank:String,query:String,passages:List<EvidencePassage>):List<RankedPassage>{
    require(passages.size in 1..24)
    require(passages.all{it.record.owner.isBlank()&&it.record.kind=="资料"&&!it.record.done&&it.record.notes.substring(it.start,it.end)==it.text})
    val vectors=cfg.embedPublic(embedding,listOf(query)+passages.map{it.text})
    val ranked=passages.indices.map{i->RankedPassage(passages[i],cosineScore(vectors.first(),vectors[i+1]))}.sortedByDescending{it.score}
    if(rerank.isBlank())return ranked
    return cfg.rerankPublic(rerank,query,ranked.map{it.passage.text}).map{(i,score)->RankedPassage(ranked[i].passage,score)}
}
@Composable fun PublicRetrieval(d:Desk,open:(Record)->Unit){
    var query by remember{mutableStateOf("")}
    var embedding by remember{mutableStateOf("BAAI/bge-m3")}
    var rerank by remember{mutableStateOf("BAAI/bge-reranker-v2-m3")}
    var selected by remember{mutableStateOf(emptySet<String>())}
    var hits by remember{mutableStateOf(emptyList<EvidencePassage>())}
    var results by remember{mutableStateOf(emptyList<RankedPassage>())}
    var checked by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var snapshot by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val cfg=d.connections["硅基流动"]
    fun key(p:EvidencePassage)=p.record.id+":"+p.start
    Banner("公开文献语义检索实验。患者档案绝不参与。仅可选择已核验为公开、获准外发且无患者信息的摘录；下面完整显示实际将发送的文本。")
    CardArea{
        Field("公开医学检索词，不输入病历",query){if(!busy){query=it;hits=emptyList();results=emptyList();checked=false;selected=emptySet()}}
        Field("Embedding 模型 ID",embedding){if(!busy){embedding=it;checked=false}}
        Field("Rerank 模型 ID（空白跳过）",rerank){if(!busy){rerank=it;checked=false}}
        Label("目标："+(cfg?.base?:"请先配置硅基流动"),13,Muted)
        Button(onClick={
            snapshot=query.trim().take(500);hits=findEvidence(d.records,snapshot,24)
            selected=emptySet();checked=false;results=emptyList();status=if(hits.isEmpty())"无本地候选，请导入公开正文或更换检索词" else "请逐项核验后选择"
        },enabled=!busy&&query.isNotBlank()){Text("生成本地候选片段")}
    }
    hits.forEach{p->CardArea{
        val k=key(p)
        Row{Checkbox(k in selected,{on->if(!busy){selected=if(on)selected+k else selected-k;checked=false}});Label(p.record.title,14,Ink,true)}
        Label("原文字符 "+(p.start+1)+"–"+p.end,12,Muted)
        SelectionContainer{Label(p.text,13)}
    }}
    val chosen=hits.filter{key(it) in selected}
    if(chosen.isNotEmpty())CardArea{
        Label("将发送检索词："+snapshot,14,Ink,true)
        Label("已选择 "+chosen.size+" 个原文片段。Embedding 与 Rerank 可能分别计费。",13,Muted)
        Row{Checkbox(checked,{if(!busy)checked=it});Label("我已检查全部所选文字与检索词，确认均为公开、获准外发且不含任何患者信息",13)}
        Button(onClick={
            val target=cfg?:return@Button
            busy=true;status="";results=emptyList()
            scope.launch{
                try{results=semanticPublicSearch(target,embedding.trim(),rerank.trim(),snapshot,chosen);status="完成本次向量检索；相关性不是证据等级。"}
                catch(e:CancellationException){throw e}
                catch(e:Exception){status=explain(e)}
                finally{busy=false;checked=false}
            }
        },enabled=!busy&&checked&&cfg!=null&&cfg.base.startsWith("https://",true)&&embedding.isNotBlank()){Text(if(busy)"正在检索" else "确认联网向量检索")}
    }
    if(status.isNotBlank())Label(status,14,Ocean)
    results.forEach{hit->CardArea{
        Label("相关性排序："+hit.score.toString(),12,Muted)
        EvidenceResults(listOf(hit.passage),open)
    }}
}
