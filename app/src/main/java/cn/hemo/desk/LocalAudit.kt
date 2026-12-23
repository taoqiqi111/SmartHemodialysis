package cn.hemo.desk

import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable data class LocalAuditEvent(
    val at:String,val action:String,val patientsAdded:Int=0,val patientsChanged:Int=0,val patientsRemoved:Int=0,
    val recordsAdded:Int=0,val recordsChanged:Int=0,val recordsRemoved:Int=0,
    val changedPatientIds:List<String> = emptyList(),val changedRecordIds:List<String> = emptyList(),val configurationChanged:Boolean=false,
    val patientFieldChanges:Map<String,List<String>> = emptyMap(),val recordFieldChanges:Map<String,List<String>> = emptyMap()
)
private fun patientDiff(a:Patient?,b:Patient?):List<String>{
    if(a==null)return listOf("新增档案")
    if(b==null)return listOf("删除档案")
    return buildList{
        if(patientHeader(a)!=patientHeader(b))add("档案基本资料")
        if(a.reviews!=b.reviews)add("透析随访")
    }
}
private fun recordDiff(a:Record?,b:Record?):List<String>{
    if(a==null)return listOf("新增记录")
    if(b==null)return listOf("删除记录")
    return buildList{
        if(recordHeader(a)!=recordHeader(b))add("记录内容/附件")
        if(a.rows!=b.rows)add("化验结果")
        if(a.medication!=b.medication)add("用药计划")
    }
}
internal fun auditChange(before:Desk,after:Desk,action:String):LocalAuditEvent{
    val p=before.people.associateBy{it.id};val q=after.people.associateBy{it.id}
    val a=before.records.associateBy{it.id};val b=after.records.associateBy{it.id}
    val patientChanges=(p.keys+q.keys).distinct().mapNotNull{id->patientDiff(p[id],q[id]).takeIf{it.isNotEmpty()}?.let{id to it}}.toMap()
    val recordChanges=(a.keys+b.keys).distinct().mapNotNull{id->recordDiff(a[id],b[id]).takeIf{it.isNotEmpty()}?.let{id to it}}.toMap()
    return LocalAuditEvent(Instant.now().toString(),action,
        (q.keys-p.keys).size,q.keys.intersect(p.keys).count{q[it]!=p[it]},(p.keys-q.keys).size,
        (b.keys-a.keys).size,b.keys.intersect(a.keys).count{b[it]!=a[it]},(a.keys-b.keys).size,
        patientChanges.keys.toList(),recordChanges.keys.toList(),settingsHeader(before)!=settingsHeader(after),
        patientChanges,recordChanges)
}
internal fun validateAuditSnapshot(events:List<LocalAuditEvent>):List<LocalAuditEvent>{
    require(events.size<=50000){"操作历史条数异常"}
    events.forEach{e->
        require(runCatching{Instant.parse(e.at)}.isSuccess&&e.action.isNotBlank()&&e.action.length<=80){"操作历史时间或类型无效"}
        val counts=listOf(e.patientsAdded,e.patientsChanged,e.patientsRemoved,e.recordsAdded,e.recordsChanged,e.recordsRemoved)
        require(counts.all{it in 0..100000}){"操作历史计数异常"}
        require(e.changedPatientIds.size<=10000&&e.changedRecordIds.size<=100000&&
            (e.changedPatientIds+e.changedRecordIds).all{it.isNotBlank()&&it.length<=128}){"操作历史关联异常"}
        require(e.patientFieldChanges.keys.all{it in e.changedPatientIds}&&e.recordFieldChanges.keys.all{it in e.changedRecordIds}){"操作历史字段关联异常"}
        require((e.patientFieldChanges.values+e.recordFieldChanges.values).flatten().all{it.isNotBlank()&&it.length<=80}){"操作历史字段内容异常"}
    }
    return events
}
