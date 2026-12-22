package cn.hemo.desk

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private fun reviewFrequency(r:DialysisReview):String =
    r.frequencyRaw.ifBlank{listOf("HD" to r.hd,"HDF" to r.hdf,"HP" to r.hp).filter{it.second.isNotBlank()}.joinToString(" · "){it.first+" "+it.second}}
private fun reviewModels(r:DialysisReview):String =
    r.modelRaw.ifBlank{listOf("HD" to r.hdModel,"HDF" to r.hdfModel).filter{it.second.isNotBlank()}.joinToString(" · "){it.first+" "+it.second}}
fun followupDisplayCells(r:DialysisReview):List<String> =
    listOf(r.date,r.access,r.signs,reviewFrequency(r),reviewModels(r),r.anticoagulant,r.dryKg,r.ultrafiltrationMl)
@Composable fun FollowupProfileCard(p:Patient){
    val r=p.profileReview()?:return
    CardArea{
        Label("个人透析资料（基线）",18,Ink,true)
        Label("来源日期："+r.date+" · 历史记录，不代表当前治疗处方",13,Muted)
        followupLabels.drop(1).zip(followupDisplayCells(r).drop(1)).forEach{(label,value)->
            Label(label,12,Muted)
            Label(value.ifBlank{"未记录"},15,Ink)
        }
    }
}
/** Compact horizontal history, each date is a column. Do not collapse repeated or missing cells. */
@Composable fun FollowupHistoryTable(reviews:List<DialysisReview>){
    if(reviews.isEmpty())return
    val rows=reviews.sortedBy{it.date}.map(::followupDisplayCells)
    CardArea{
        Label("血液透析随访表",18,Ink,true)
        Label("共 "+rows.size+" 次随访 · 横向滑动查看各日期 · 空白表示未记录",12,Muted)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Column(Modifier.width(115.dp)){
                followupLabels.forEachIndexed{i,label->
                    Box(Modifier.fillMaxWidth().height(if(i==0)48.dp else 84.dp).padding(4.dp),contentAlignment=Alignment.CenterStart){Label(label,13,Ink,true)}
                    HorizontalDivider(color=Edge)
                }
            }
            rows.forEach{cells->
                Column(Modifier.width(164.dp)){
                    cells.forEachIndexed{i,value->
                        Box(Modifier.fillMaxWidth().height(if(i==0)48.dp else 84.dp).padding(4.dp),contentAlignment=Alignment.CenterStart){Label(value.ifBlank{"未记录"},13,if(i==0)Ocean else Ink,i==0,lines=4)}
                        HorizontalDivider(color=Edge)
                    }
                }
            }
        }
        Label("表格用于历史对照，完整长文字请在该日随访详情中查看。",12,Muted)
    }
}
