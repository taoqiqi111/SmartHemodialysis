package cn.hemo.desk

data class DualLabReading(val raw:String,val notice:String,val identityDisagreement:Boolean=false)
private fun resultFingerprint(r:ResultRow)=listOf(r.key,r.value,r.unit,r.reference,r.flag)
fun compareLocalLabEngines(ml:String,paddle:String):DualLabReading{
    if(ml.isBlank())return DualLabReading(paddle,"ML Kit未取得结果；PaddleOCR候选须逐项核对。")
    if(paddle.isBlank())return DualLabReading(ml,"PaddleOCR未取得结果；使用ML Kit候选。")
    val maMeta=labDraft(ml).metadata;val paMeta=labDraft(paddle).metadata
    val fields=listOf(maMeta.reportedName to paMeta.reportedName,maMeta.reportedId to paMeta.reportedId,
        maMeta.institution to paMeta.institution,maMeta.reportedSex to paMeta.reportedSex,maMeta.sampleDate to paMeta.sampleDate)
    if(fields.any{(a,b)->a.isNotBlank()&&b.isNotBlank()&&a!=b})return DualLabReading(ml,"双引擎患者身份、医院或采样日期有冲突；不自动合并或匹配，请核对原图与两份候选。",true)
    val a=numberedLabAudit(ml);val b=numberedLabAudit(paddle)
    if(!a.active||!b.active){
        val m=labDraft(ml).rows;val p=labDraft(paddle).rows
        val same=m.map(::resultFingerprint)==p.map(::resultFingerprint)&&m.isNotEmpty()
        return DualLabReading(ml,if(same)"双引擎候选一致，仍须核对原图。" else "两套OCR结果或编号结构不同，请查看PaddleOCR文字逐项核对。")
    }
    val ma=a.candidates.filter{it.number !in a.duplicate&&it.result!=null}.associateBy{it.number}
    val pb=b.candidates.filter{it.number !in b.duplicate&&it.result!=null}.associateBy{it.number}
    val different=(ma.keys intersect pb.keys).filter{resultFingerprint(ma.getValue(it).result!!)!=resultFingerprint(pb.getValue(it).result!!)}.sorted()
    val extra=(pb.keys-ma.keys).filter{it !in a.duplicate}.sorted()
    var raw=ml
    for(n in extra){
        val occurrences=raw.lines().count{reportNumber(it)==n}
        if(occurrences==0)raw+="\n"+pb.getValue(n).raw
        else if(occurrences==1&&n in a.failed)raw=raw.lines().joinToString("\n"){if(reportNumber(it)==n)pb.getValue(n).raw else it}
    }
    val notice=buildString{
        append("PaddleOCR＋ML Kit 双引擎识别。")
        if(extra.isNotEmpty())append(" PaddleOCR补充候选编号："+extra.joinToString(",")+"；须核对原图。")
        if(different.isNotEmpty())append(" 双引擎冲突编号："+different.joinToString(",")+"；保留ML Kit候选，不自动决定数值。")
        if(different.isEmpty()&&extra.isEmpty())append(" 请逐项核对原图。")
    }
    return DualLabReading(raw,notice)
}
