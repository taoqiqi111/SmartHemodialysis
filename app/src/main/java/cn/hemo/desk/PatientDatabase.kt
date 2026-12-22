package cn.hemo.desk

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// IDs and positions are structural metadata only. Clinical content and configuration
// are encrypted separately using the existing Android Keystore key.
@Entity(tableName="patient_entry")
data class PatientEntry(@PrimaryKey val id:String,val position:Int,val sealedData:ByteArray)

@Entity(tableName="review_entry",primaryKeys=["patientId","position"],
    foreignKeys=[ForeignKey(entity=PatientEntry::class,parentColumns=["id"],childColumns=["patientId"],onDelete=ForeignKey.CASCADE)])
data class ReviewEntry(val patientId:String,val position:Int,val sealedData:ByteArray)

@Entity(tableName="clinical_entry",indices=[Index("ownerId"),Index(value=["ownerId","position"])],
    foreignKeys=[ForeignKey(entity=PatientEntry::class,parentColumns=["id"],childColumns=["ownerId"],onDelete=ForeignKey.RESTRICT)])
data class ClinicalEntry(@PrimaryKey val id:String,val ownerId:String?,val position:Int,val sealedData:ByteArray)

@Entity(tableName="lab_result_entry",primaryKeys=["recordId","position"],
    foreignKeys=[ForeignKey(entity=ClinicalEntry::class,parentColumns=["id"],childColumns=["recordId"],onDelete=ForeignKey.CASCADE)])
data class LabResultEntry(val recordId:String,val position:Int,val sealedData:ByteArray)

@Entity(tableName="medication_entry",
    foreignKeys=[ForeignKey(entity=ClinicalEntry::class,parentColumns=["id"],childColumns=["recordId"],onDelete=ForeignKey.CASCADE)])
data class MedicationEntry(@PrimaryKey val recordId:String,val sealedData:ByteArray)

@Entity(tableName="desk_settings")
data class DeskSettingsEntry(@PrimaryKey val id:Int=1,val sealedData:ByteArray)

@Dao
interface PatientStorage {
    @Query("SELECT * FROM dialysis_detail") fun dialysisDetails():List<DialysisDetailEntry>
    @Upsert fun putDialysisDetail(row:DialysisDetailEntry)
    @Query("SELECT * FROM access_detail") fun accessDetails():List<AccessDetailEntry>
    @Upsert fun putAccessDetail(row:AccessDetailEntry)
    @Query("SELECT * FROM symptom_detail") fun symptomDetails():List<SymptomDetailEntry>
    @Upsert fun putSymptomDetail(row:SymptomDetailEntry)
    @Query("SELECT * FROM recheck_detail") fun recheckDetails():List<RecheckDetailEntry>
    @Upsert fun putRecheckDetail(row:RecheckDetailEntry)
    @Query("SELECT * FROM knowledge_detail") fun knowledgeDetails():List<KnowledgeDetailEntry>
    @Upsert fun putKnowledgeDetail(row:KnowledgeDetailEntry)
    @Query("SELECT COUNT(*) FROM detail_layout") fun detailLayoutCount():Int
    @Insert fun markDetailLayout(row:DetailLayout)
    @Insert fun appendAudit(row:ChangeAudit)
    @Query("SELECT * FROM change_audit ORDER BY sequence DESC LIMIT :limit") fun recentAudit(limit:Int):List<ChangeAudit>
    @Query("SELECT * FROM change_audit ORDER BY sequence ASC") fun allAudit():List<ChangeAudit>
    @Query("DELETE FROM change_audit") fun clearAudit()

    @Query("SELECT * FROM patient_entry ORDER BY position,id") fun patients():List<PatientEntry>
    @Query("SELECT * FROM review_entry ORDER BY patientId,position") fun reviews():List<ReviewEntry>
    @Query("SELECT * FROM clinical_entry ORDER BY position,id") fun records():List<ClinicalEntry>
    @Query("SELECT * FROM lab_result_entry ORDER BY recordId,position") fun results():List<LabResultEntry>
    @Query("SELECT * FROM medication_entry") fun medications():List<MedicationEntry>
    @Query("SELECT * FROM desk_settings WHERE id=1") fun settings():DeskSettingsEntry?
    @Upsert fun putPatient(row:PatientEntry)
    @Upsert fun putRecord(row:ClinicalEntry)
    @Upsert fun putMedication(row:MedicationEntry)
    @Upsert fun putSettings(row:DeskSettingsEntry)
    @Insert fun putReviews(rows:List<ReviewEntry>)
    @Insert fun putResults(rows:List<LabResultEntry>)
    @Query("UPDATE patient_entry SET position=:position WHERE id=:id") fun movePatient(id:String,position:Int)
    @Query("UPDATE clinical_entry SET position=:position WHERE id=:id") fun moveRecord(id:String,position:Int)
    @Query("DELETE FROM review_entry WHERE patientId=:id") fun deleteReviews(id:String)
    @Query("DELETE FROM lab_result_entry WHERE recordId=:id") fun deleteResults(id:String)
    @Query("DELETE FROM medication_entry WHERE recordId=:id") fun deleteMedication(id:String)
    @Query("DELETE FROM clinical_entry WHERE id=:id") fun deleteRecord(id:String)
    @Query("DELETE FROM patient_entry WHERE id=:id") fun deletePatient(id:String)
    @Query("DELETE FROM clinical_entry") fun clearRecords()
    @Query("DELETE FROM patient_entry") fun clearPatients()
    @Query("DELETE FROM desk_settings") fun clearSettings()
}

// Additive Room migration. Existing Vault rows and database filename are untouched.
// Encrypted legacy payload is decoded only after Room opens, inside a second transaction.
val MIGRATION_1_2=object:Migration(1,2){
    override fun migrate(db:SupportSQLiteDatabase){
        db.execSQL("CREATE TABLE IF NOT EXISTS patient_entry (id TEXT NOT NULL, position INTEGER NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(id))")
        db.execSQL("CREATE TABLE IF NOT EXISTS review_entry (patientId TEXT NOT NULL, position INTEGER NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(patientId,position), FOREIGN KEY(patientId) REFERENCES patient_entry(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE IF NOT EXISTS clinical_entry (id TEXT NOT NULL, ownerId TEXT, position INTEGER NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(id), FOREIGN KEY(ownerId) REFERENCES patient_entry(id) ON UPDATE NO ACTION ON DELETE RESTRICT)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_clinical_entry_ownerId ON clinical_entry(ownerId)")
        db.execSQL("CREATE TABLE IF NOT EXISTS lab_result_entry (recordId TEXT NOT NULL, position INTEGER NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(recordId,position), FOREIGN KEY(recordId) REFERENCES clinical_entry(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE IF NOT EXISTS medication_entry (recordId TEXT NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(recordId), FOREIGN KEY(recordId) REFERENCES clinical_entry(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE IF NOT EXISTS desk_settings (id INTEGER NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(id))")
    }
}

// Do not silently drop old or imported records, including archived patients.
internal fun validateDatabaseLayout(d:Desk){
    require(d.people.all{it.id.isNotBlank()} && d.people.map{it.id}.toSet().size==d.people.size){"患者标识重复或缺失"}
    require(d.records.all{it.id.isNotBlank()} && d.records.map{it.id}.toSet().size==d.records.size){"记录标识重复或缺失"}
    validateHospitalIdentities(d.people)
    val ids=d.people.map{it.id}.toSet()
    require(d.records.all{if(it.kind=="资料")it.owner.isEmpty() else it.owner in ids}){"存在归属不明确的记录"}
}
internal fun patientHeader(p:Patient)=p.copy(reviews=emptyList())
internal fun recordHeader(r:Record)=r.copy(rows=emptyList(),medication=MedicationPlan())
internal fun settingsHeader(d:Desk)=d.copy(people=emptyList(),records=emptyList())
