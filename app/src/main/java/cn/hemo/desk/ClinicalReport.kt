package cn.hemo.desk

import android.content.Context

fun printClinicalSummary(ctx:Context,p:Patient,records:List<Record>,options:ClinicalReportOptions=ClinicalReportOptions()){
    printClinicalHtml(ctx,p.code,buildClinicalReportHtml(p,records,options))
}
