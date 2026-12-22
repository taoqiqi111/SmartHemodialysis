package cn.hemo.desk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable fun TextbookLabCatalog(initialQuery:String=""){
    var query by remember(initialQuery){mutableStateOf(initialQuery)}
    var category by remember{mutableStateOf("全部")}
    var limit by remember(query,category){mutableStateOf(30)}
    val found=remember(query,category){searchTextbookLabs(query,category)}
    Banner("教材学习参考库，不是医院参考范围、危急值或透析治疗目标。所有条目仍需检验专业人员核验，未自动写入化验报告或用药规则。")
    Label(LAB_TEXTBOOK_SOURCE,13,Muted)
    Label("已整理 "+textbookLabRefs.map{it.name}.distinct().size+" 个项目 · "+textbookLabRefs.size+" 条参考/待核验记录",16,Ink,true)
    Field("搜索中文指标、英文缩写",query){query=it}
    Choices(listOf("全部")+textbookLabRefs.map{it.category}.distinct(),category){category=it}
    Label("匹配 "+found.size+" 条；不同人群、标本和方法分开显示。",13,Muted)
    if(query.isNotBlank()&&exactTextbookLabRefs(query).map{it.name}.distinct().size>1)Label("同名缩写可能指多个指标，务必核对完整名称、单位和标本。",13,Peach)
    if(found.isEmpty())Label("未收录，请核对实际报告或专业资料。",14,Muted)
    found.take(limit).forEach{r->CardArea{
        Label(r.name,16,Ink,true)
        Label(r.category+" · "+r.aliases.joinToString(" / "),12,Muted)
        Label(r.kind+"："+r.range+" "+r.unit,16,if(r.kind=="待核验")Peach else Ocean,true)
        Label("适用条件："+r.condition,13)
        Label("教材纸书 p."+r.page+" · PDF第"+(r.page+20)+"页 · 待专业审核",12,Muted)
    }}
    if(found.size>limit)OutlinedButton({limit+=30}){Text("显示更多（剩余 "+(found.size-limit)+" 条）")}
}
@Composable fun TextbookLabDialog(initialQuery:String="",onDismiss:()->Unit){
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize(),color=Paper){
            Column(Modifier.fillMaxSize().safeDrawingPadding()){
                Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                    IconButton(onDismiss){Icon(Icons.Outlined.Close,"关闭")}
                    Label("化验指标与教材参考库",17,Ink,true,Modifier.weight(1f))
                }
                HorizontalDivider(color=Edge)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    TextbookLabCatalog(initialQuery)
                }
            }
        }
    }
}
