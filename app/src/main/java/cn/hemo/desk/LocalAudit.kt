package cn.hemo.desk

import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable data class LocalAuditEvent(
    val at:String,val action:String,val patientsAdded:Int=0,val patientsChanged:Int=0,val patientsRemoved:Int=0,
    val recordsAdded:Int=0,val recordsChanged:Int=0,val recordsRemoved:Int=0,
    val changedPatientIds:List<String> = emptyList(),val changedRecordIds:List<String> = emptyList(),val configurationChanged:Boolean=false
)
internal fun auditChange(before:Desk,after:Desk,action:String):LocalAuditEvent{
    val p=before.people.associateBy{it.id};val q=after.people.associateBy{it.id}
    val a=before.records.associateBy{it.id};val b=after.records.associateBy{it.id}
    return LocalAuditEvent(Instant.now().toString(),action,
        (q.keys-p.keys).size,q.keys.intersect(p.keys).count{q[it]!=p[it]},(p.keys-q.keys).size,
        (b.keys-a.keys).size,b.keys.intersect(a.keys).count{b[it]!=a[it]},(a.keys-b.keys).size,
        (p.keys+q.keys).filter{p[it]!=q[it]},(a.keys+b.keys).filter{a[it]!=b[it]},settingsHeader(before)!=settingsHeader(after))
}
