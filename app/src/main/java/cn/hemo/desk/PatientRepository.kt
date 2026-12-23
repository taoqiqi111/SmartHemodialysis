package cn.hemo.desk

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Called only inside a Room transaction on Dispatchers.IO.
 * The old Desk interface remains the UI and backup compatibility boundary.
 */
internal class PatientRepository(
    private val dao:PatientStorage,
    private val seal:(String,ByteArray)->ByteArray,
    private val open:(String,ByteArray)->ByteArray
){
    private inline fun <reified T> encode(aad:String,value:T)=seal(aad,Json.encodeToString(value).toByteArray())
    private inline fun <reified T> decode(aad:String,value:ByteArray):T=Json.decodeFromString<T>(open(aad,value).decodeToString())
    fun hasSnapshot()=dao.settings()!=null
    fun requireEmpty(){
        check(dao.patients().isEmpty() && dao.records().isEmpty() && dao.reviews().isEmpty() &&
            dao.results().isEmpty() && dao.medications().isEmpty() && !hasSnapshot()){"数据库迁移状态异常"}
    }
    fun hasDetailLayout()=dao.detailLayoutCount()==1
    fun markDetailLayout(){dao.markDetailLayout(DetailLayout())}
    private fun details():Map<String,Pair<String,ByteArray>>{
        val entries=mutableListOf<Triple<String,String,ByteArray>>()
        dao.dialysisDetails().forEach{entries+=Triple(it.recordId,"透析",it.sealedData)}
        dao.accessDetails().forEach{entries+=Triple(it.recordId,"血管通路",it.sealedData)}
        dao.symptomDetails().forEach{entries+=Triple(it.recordId,"症状",it.sealedData)}
        dao.recheckDetails().forEach{entries+=Triple(it.recordId,"复查",it.sealedData)}
        dao.knowledgeDetails().forEach{entries+=Triple(it.recordId,"资料",it.sealedData)}
        check(entries.map{it.first}.distinct().size==entries.size){"专项记录重复"}
        return entries.associate{it.first to (it.second to it.third)}
    }
    fun requireEmptyDetails(){check(details().isEmpty()){"专项记录迁移状态异常"}}
    private fun putSpecialty(r:Record){
        val bytes=encode("specialty/"+r.id+"/"+r.kind,specialtyPayload(r))
        when(r.kind){
            "透析"->dao.putDialysisDetail(DialysisDetailEntry(r.id,bytes))
            "血管通路"->dao.putAccessDetail(AccessDetailEntry(r.id,bytes))
            "症状"->dao.putSymptomDetail(SymptomDetailEntry(r.id,bytes))
            "复查"->dao.putRecheckDetail(RecheckDetailEntry(r.id,bytes))
            "资料"->dao.putKnowledgeDetail(KnowledgeDetailEntry(r.id,bytes))
        }
    }
    fun appendAudit(event:LocalAuditEvent){
        val id=uid()
        dao.appendAudit(ChangeAudit(eventId=id,sealedData=encode("audit/"+id,event)))
    }
    fun recentAudit()=dao.recentAudit(50).map{decode<LocalAuditEvent>("audit/"+it.eventId,it.sealedData)}
    fun auditSnapshot()=dao.allAudit().map{decode<LocalAuditEvent>("audit/"+it.eventId,it.sealedData)}
    fun restoreAudit(events:List<LocalAuditEvent>){dao.clearAudit();events.forEach(::appendAudit)}
    fun clearAudit()=dao.clearAudit()
    fun load(legacy:Boolean=false):Desk{
        val settings=dao.settings()?:error("数据库配置记录缺失")
        val reviews=dao.reviews().groupBy{it.patientId}
        val results=dao.results().groupBy{it.recordId}
        val meds=dao.medications().associateBy{it.recordId}
        val people=dao.patients().map{p->
            val header=decode<Patient>("patient/"+p.id,p.sealedData)
            check(header.id==p.id && header.reviews.isEmpty()){"患者记录校验失败"}
            header.copy(reviews=reviews[p.id].orEmpty().map{r->
                decode<DialysisReview>("review/"+r.patientId+"/"+r.position,r.sealedData)
            })
        }
        val bodies=if(legacy)emptyMap() else details()
        val records=dao.records().map{r->
            val header=decode<Record>("record/"+r.id,r.sealedData)
            check(header.id==r.id && header.owner==(r.ownerId?:"") &&
                header.rows.isEmpty() && header.medication==MedicationPlan()){"临床记录校验失败"}
            val base=header.copy(rows=results[r.id].orEmpty().map{row->
                decode<ResultRow>("result/"+row.recordId+"/"+row.position,row.sealedData)
            },medication=meds[r.id]?.let{decode<MedicationPlan>("medication/"+r.id,it.sealedData)}?:MedicationPlan())
            if(!legacy&&base.kind in specialtyKinds){
                val body=bodies[base.id]?:error("专项记录缺失")
                check(body.first==base.kind && specialtyHeader(base)==base){"专项记录类型冲突"}
                restoreSpecialty(base,decode<SpecialtyPayload>("specialty/"+base.id+"/"+base.kind,body.second))
            }else base
        }
        if(!legacy)check(bodies.keys==records.filter{it.kind in specialtyKinds}.map{it.id}.toSet()){"专项记录关联异常"}
        val header=decode<Desk>("settings/1",settings.sealedData)
        check(header.people.isEmpty()&&header.records.isEmpty()){"配置记录校验失败"}
        return header.copy(people=people,records=records).also(::validateDatabaseLayout)
    }
    fun clear(){
        dao.clearRecords()
        dao.clearPatients()
        dao.clearSettings()
    }
    fun persist(old:Desk?,new:Desk){
        validateDatabaseLayout(new)
        val previousPeople=old?.people.orEmpty().withIndex().associateBy{it.value.id}
        val previousRecords=old?.records.orEmpty().withIndex().associateBy{it.value.id}
        val nextPeople=new.people.map{it.id}.toSet()
        val nextRecords=new.records.map{it.id}.toSet()

        // Children first on deletion; parents first on insertion.
        previousRecords.keys.filterNot{it in nextRecords}.forEach(dao::deleteRecord)
        new.people.forEachIndexed{i,p->
            val previous=previousPeople[p.id]
            val before=previous?.value
            if(before==null || patientHeader(before)!=patientHeader(p)){
                dao.putPatient(PatientEntry(p.id,i,encode("patient/"+p.id,patientHeader(p))))
            }else if(previous?.index!=i) dao.movePatient(p.id,i)
            if(before==null || before.reviews!=p.reviews){
                dao.deleteReviews(p.id)
                if(p.reviews.isNotEmpty())dao.putReviews(p.reviews.mapIndexed{j,row->
                    ReviewEntry(p.id,j,encode("review/"+p.id+"/"+j,row))
                })
            }
        }
        new.records.forEachIndexed{i,r->
            val previous=previousRecords[r.id]
            val before=previous?.value
            if(before==null || specialtyHeader(recordHeader(before))!=specialtyHeader(recordHeader(r))){
                dao.putRecord(ClinicalEntry(r.id,r.owner.takeIf{it.isNotEmpty()},i,encode("record/"+r.id,specialtyHeader(recordHeader(r)))))
            }else if(previous?.index!=i)dao.moveRecord(r.id,i)
            if(r.kind in specialtyKinds&&(before==null||specialtyPayload(before)!=specialtyPayload(r)))putSpecialty(r)
            if(before==null || before.rows!=r.rows){
                dao.deleteResults(r.id)
                if(r.rows.isNotEmpty())dao.putResults(r.rows.mapIndexed{j,row->
                    LabResultEntry(r.id,j,encode("result/"+r.id+"/"+j,row))
                })
            }
            if(before==null || before.medication!=r.medication){
                if(r.medication==MedicationPlan()) dao.deleteMedication(r.id)
                else dao.putMedication(MedicationEntry(r.id,encode("medication/"+r.id,r.medication)))
            }
        }
        previousPeople.keys.filterNot{it in nextPeople}.forEach(dao::deletePatient)
        if(old==null || settingsHeader(old)!=settingsHeader(new))
            dao.putSettings(DeskSettingsEntry(sealedData=encode("settings/1",settingsHeader(new))))
    }
}
