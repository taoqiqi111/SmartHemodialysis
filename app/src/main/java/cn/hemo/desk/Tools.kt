package cn.hemo.desk

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.ln

@Composable
fun CalculatorScreen(){
    val tabsList=listOf("超滤率 UFR","体重增长 IDWG","血压 MAP","充分性 URR","铁代谢 TSAT","校正血钙","阴离子间隙","BMI","肝损伤 R")
    var pick by remember{mutableStateOf(tabsList.first())}
    var a by remember(pick){mutableStateOf("")}
    var b by remember(pick){mutableStateOf("")}
    var c by remember(pick){mutableStateOf("")}
    fun num(s:String)=s.trim().toDoubleOrNull()?.takeIf{it.isFinite()}
    fun fmt(v:Double,d:Int=2)=String.format(Locale.US,"%.${d}f",v)

    CardArea{
        Label("临床计算器（纯本地离线）",18,Ink,true)
        Label("所有计算仅在手机本地执行，不发送网络请求。结果仅供辅助核对，不替代临床判断。",13,Muted)
        Choices(tabsList,pick){pick=it}
    }
    CardArea{
        Label(pick,17,Ocean,true)
        when(pick){
            "超滤率 UFR"->{
                Field("超滤量（mL）",a){a=it}
                Field("干体重 / 透后体重（kg）",b){b=it}
                Field("治疗时长（小时，如 4）",c){c=it}
                val uf=num(a);val wt=num(b);val h=num(c)
                if(uf!=null&&wt!=null&&wt>0&&h!=null&&h>0){
                    val ufr=uf/wt/h
                    val high=ufr>=13.0
                    Pill(if(high)"偏高 · 警惕低血压/内脏低灌注" else "常规可耐受区间",if(high)Peach else Teal)
                    Label("${fmt(ufr)} mL/kg/h",26,if(high)Peach else Ink,true)
                    Label("常用参考：< 10 较稳妥，10–13 需观察血压，≥ 13 mL/kg/h 显著增加透中低血压与死亡风险。",13,Muted)
                }
            }
            "体重增长 IDWG"->{
                Field("透前体重（kg）",a){a=it}
                Field("上次透后 / 干体重（kg）",b){b=it}
                val pre=num(a);val dry=num(b)
                if(pre!=null&&dry!=null&&dry>0){
                    val diff=pre-dry
                    val pct=diff/dry*100.0
                    val warn=pct>5.0
                    Pill(if(warn)"增长过多（>5%）" else if(pct>4.0)"偏高（4%–5%）" else "控制良好",if(warn)Peach else if(pct>4.0)Ocean else Teal)
                    Label("${fmt(diff)} kg  （${fmt(pct,1)}%）",24,if(warn)Peach else Ink,true)
                    Label("常规建议：透析间期体重增长尽量控制在干体重的 3%–5% 以内。",13,Muted)
                }
            }
            "血压 MAP"->{
                Field("收缩压 SBP（mmHg）",a){a=it}
                Field("舒张压 DBP（mmHg）",b){b=it}
                val sbp=num(a);val dbp=num(b)
                if(sbp!=null&&dbp!=null){
                    val map=dbp+(sbp-dbp)/3.0
                    Pill(if(map<65)"偏低（<65 mmHg）" else "常规区间",if(map<65)Peach else Teal)
                    Label("${fmt(map,1)} mmHg",26,if(map<65)Peach else Ink,true)
                    Label("公式：MAP = DBP + (SBP - DBP) / 3。MAP < 65 mmHg 需警惕器官低灌注。",13,Muted)
                }
            }
            "充分性 URR"->{
                Field("透前尿素（mmol/L 或 mg/dL）",a){a=it}
                Field("透后尿素（同单位）",b){b=it}
                val pre=num(a);val post=num(b)
                if(pre!=null&&post!=null&&pre>0&&post>=0&&post<pre){
                    val urr=(pre-post)/pre*100.0
                    val ratio=post/pre
                    val ok=urr>=65.0
                    Pill(if(ok)"达到参考标准（≥65%）" else "低于参考目标（<65%）",if(ok)Teal else Peach)
                    Label("URR ${fmt(urr,1)}%",26,if(ok)Ink else Peach,true)
                    val est=-ln(ratio)
                    Label("粗估 -ln(R) ≈ ${fmt(est)}（精确 spKt/V 需结合 UF/W 与治疗时长）",13,Muted)
                }
            }
            "铁代谢 TSAT"->{
                Field("血清铁 SI（μmol/L 或 μg/dL）",a){a=it}
                Field("总铁结合力 TIBC（同单位）",b){b=it}
                val si=num(a);val tibc=num(b)
                if(si!=null&&tibc!=null&&tibc>0){
                    val tsat=si/tibc*100.0
                    val low=tsat<20.0
                    val high=tsat>50.0
                    Pill(if(low)"偏低（提示缺铁可能）" else if(high)"偏高（注意铁负荷）" else "常见目标范围",if(low||high)Peach else Teal)
                    Label("${fmt(tsat,1)}%",26,if(low||high)Peach else Ink,true)
                    Label("血透贫血常见参考目标：TSAT 20%–50%，需结合铁蛋白（SF）综合判断。",13,Muted)
                }
            }
            "校正血钙"->{
                Field("总血钙（mmol/L）",a){a=it}
                Field("血清白蛋白（g/L）",b){b=it}
                val ca=num(a);val alb=num(b)
                if(ca!=null&&alb!=null){
                    val corr=ca+0.02*(40.0-alb)
                    val flag=when{corr<2.10->"偏低";corr>2.50->"偏高";else->"常规目标区间"}
                    Pill(flag,if(flag=="常规目标区间")Teal else Peach)
                    Label("${fmt(corr)} mmol/L",26,Ink,true)
                    Label("Payne 估算公式：校正钙 = 总钙 + 0.02 × (40 − 白蛋白 g/L)。透析人群精准评估仍以离子钙为准。",13,Muted)
                }
            }
            "阴离子间隙"->{
                Field("血钠 Na⁺（mmol/L）",a){a=it}
                Field("血氯 Cl⁻（mmol/L）",b){b=it}
                Field("碳酸氢根 HCO₃⁻（mmol/L）",c){c=it}
                val na=num(a);val cl=num(b);val hco=num(c)
                if(na!=null&&cl!=null&&hco!=null){
                    val ag=na-cl-hco
                    val high=ag>16.0
                    Pill(if(high)"增高（>16）" else "常规参考范围",if(high)Peach else Teal)
                    Label("${fmt(ag,1)} mmol/L",26,Ink,true)
                    Label("公式：AG = Na − Cl − HCO₃⁻（常见参考 8–16 mmol/L，低白蛋白时需结合校正）。",13,Muted)
                }
            }
            "BMI"->{
                Field("体重（kg）",a){a=it}
                Field("身高（cm）",b){b=it}
                val w=num(a);val hCm=num(b)
                if(w!=null&&hCm!=null&&hCm>0){
                    val hM=hCm/100.0
                    val bmi=w/(hM*hM)
                    val tag=when{bmi<18.5->"偏低（注意营养不良）";bmi<24.0->"正常区间";bmi<28.0->"超重";else->"肥胖"}
                    Pill(tag,if(bmi<18.5)Peach else Teal)
                    Label("${fmt(bmi,1)} kg/m²",26,Ink,true)
                    Label("血透患者需使用干体重评估，警惕隐性营养不良与肌少症。",13,Muted)
                }
            }
            "肝损伤 R"->{
                Field("ALT 实测值（U/L）",a){a=it}
                Field("ALT 正常上限 ULN（默认 40）",b){b=it}
                Field("ALP 实测值 / ULN 比值（如 1.2）",c){c=it}
                val alt=num(a);val uln=num(b)?:40.0;val alpRatio=num(c)
                if(alt!=null&&uln>0&&alpRatio!=null&&alpRatio>0){
                    val r=(alt/uln)/alpRatio
                    val kind=when{r>=5.0->"肝细胞损伤型（R ≥ 5）";r<=2.0->"胆汁淤积型（R ≤ 2）";else->"混合型（2 < R < 5）"}
                    Pill(kind,Ocean)
                    Label("R = ${fmt(r,2)}",26,Ink,true)
                    Label("公式：R = (ALT / ALT_ULN) ÷ (ALP / ALP_ULN)，用于辅助药物性肝损伤（DILI）分型。",13,Muted)
                }
            }
        }
    }
}

@Composable
fun RiskScreeningScreen(d:Desk,select:(Patient)->Unit){
    val active=d.people.filterNot{it.archived}
    val findings=active.map{p->p to evaluateMedicationSafety(d.forPerson(p.id))}.filter{it.second.isNotEmpty()}
        .sortedBy{it.second.minOf{a->a.level.rank}}
    val highCount=findings.sumOf{pair->pair.second.count{it.level==AlertLevel.CONTRA||it.level==AlertLevel.HIGH}}
    val cautionCount=findings.sumOf{pair->pair.second.count{it.level==AlertLevel.CAUTION}}
    Row(Modifier.fillMaxWidth().background(White,soft).border(1.dp,Edge,soft).padding(vertical=14.dp)){
        listOf(
            Triple("筛查人数",active.size,Ink),
            Triple("预警患者",findings.size,if(findings.isNotEmpty())Peach else Teal),
            Triple("高风险/禁忌",highCount,if(highCount>0)Peach else Ink),
            Triple("谨慎提示",cautionCount,Ocean)
        ).forEach{(name,num,col)->
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                Label(num.toString(),24,col,true)
                Label(name,12,Muted)
            }
        }
    }
    if(findings.isEmpty()){
        CardArea{
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Glyph(Icons.Outlined.VerifiedUser,Teal,42)
                Column{
                    Label("暂未发现已知药物–化验冲突",16,Ink,true)
                    Label("规则引擎持续在本地自动核查（他汀+肝酶、西那卡塞+低钙、RASi+高钾、肝素+血小板等）。",13,Muted)
                }
            }
        }
    }else{
        findings.forEach{(p,alerts)->
            CardArea{
                Row(Modifier.fillMaxWidth().clickable{select(p)},verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Label(p.name,17,Ink,true)
                        Label(p.summary(),12,Muted)
                    }
                    Icon(Icons.Outlined.ChevronRight,null,tint=Muted)
                }
                HorizontalDivider(color=Edge)
                alerts.forEach{alert->
                    val badgeColor=when(alert.level){
                        AlertLevel.CONTRA->Peach
                        AlertLevel.HIGH->Peach
                        AlertLevel.CAUTION->Ocean
                        AlertLevel.INFO->Muted
                    }
                    Column(verticalArrangement=Arrangement.spacedBy(3.dp)){
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                            Pill(alert.level.label,badgeColor)
                            Label(alert.drug,13,Ink,true,lines=1)
                        }
                        Label(alert.title+"  ·  "+alert.trigger,13,badgeColor)
                        Label(alert.advice,12,Muted)
                    }
                }
            }
        }
    }
}
