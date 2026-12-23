package cn.hemo.desk

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName="dialysis_detail",foreignKeys=[ForeignKey(entity=ClinicalEntry::class,parentColumns=["id"],childColumns=["recordId"],onDelete=ForeignKey.CASCADE)])
data class DialysisDetailEntry(@PrimaryKey val recordId:String,val sealedData:ByteArray)

@Entity(tableName="access_detail",foreignKeys=[ForeignKey(entity=ClinicalEntry::class,parentColumns=["id"],childColumns=["recordId"],onDelete=ForeignKey.CASCADE)])
data class AccessDetailEntry(@PrimaryKey val recordId:String,val sealedData:ByteArray)

@Entity(tableName="symptom_detail",foreignKeys=[ForeignKey(entity=ClinicalEntry::class,parentColumns=["id"],childColumns=["recordId"],onDelete=ForeignKey.CASCADE)])
data class SymptomDetailEntry(@PrimaryKey val recordId:String,val sealedData:ByteArray)

@Entity(tableName="recheck_detail",foreignKeys=[ForeignKey(entity=ClinicalEntry::class,parentColumns=["id"],childColumns=["recordId"],onDelete=ForeignKey.CASCADE)])
data class RecheckDetailEntry(@PrimaryKey val recordId:String,val sealedData:ByteArray)

@Entity(tableName="knowledge_detail",foreignKeys=[ForeignKey(entity=ClinicalEntry::class,parentColumns=["id"],childColumns=["recordId"],onDelete=ForeignKey.CASCADE)])
data class KnowledgeDetailEntry(@PrimaryKey val recordId:String,val sealedData:ByteArray)

@Entity(tableName="detail_layout")
data class DetailLayout(@PrimaryKey val id:Int=1)

@Entity(tableName="change_audit",indices=[Index(value=["eventId"],unique=true)])
data class ChangeAudit(@PrimaryKey(autoGenerate=true) val sequence:Long=0,val eventId:String,val sealedData:ByteArray)

val MIGRATION_2_3=object:Migration(2,3){
    override fun migrate(db:SupportSQLiteDatabase){
        db.execSQL("CREATE TABLE IF NOT EXISTS dialysis_detail (recordId TEXT NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(recordId), FOREIGN KEY(recordId) REFERENCES clinical_entry(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE IF NOT EXISTS access_detail (recordId TEXT NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(recordId), FOREIGN KEY(recordId) REFERENCES clinical_entry(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE IF NOT EXISTS symptom_detail (recordId TEXT NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(recordId), FOREIGN KEY(recordId) REFERENCES clinical_entry(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE IF NOT EXISTS recheck_detail (recordId TEXT NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(recordId), FOREIGN KEY(recordId) REFERENCES clinical_entry(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE IF NOT EXISTS knowledge_detail (recordId TEXT NOT NULL, sealedData BLOB NOT NULL, PRIMARY KEY(recordId), FOREIGN KEY(recordId) REFERENCES clinical_entry(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
        db.execSQL("CREATE TABLE IF NOT EXISTS detail_layout (id INTEGER NOT NULL, PRIMARY KEY(id))")
        db.execSQL("CREATE TABLE IF NOT EXISTS change_audit (sequence INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, eventId TEXT NOT NULL, sealedData BLOB NOT NULL)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_change_audit_eventId ON change_audit(eventId)")
    }
}

// Additive index migration for patient timeline queries; encrypted rows are untouched.
val MIGRATION_3_4=object:Migration(3,4){
    override fun migrate(db:SupportSQLiteDatabase){
        db.execSQL("CREATE INDEX IF NOT EXISTS index_clinical_entry_ownerId_position ON clinical_entry(ownerId,position)")
    }
}
