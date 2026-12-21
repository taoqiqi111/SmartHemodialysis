package cn.smarthemodialysis.data

import androidx.room.*
import cn.smarthemodialysis.domain.Summary
import kotlinx.coroutines.flow.Flow

// All columns below, including names, are inside the SQLCipher database.
@Entity(tableName = "patient")
internal data class PatientRow(
    @PrimaryKey val id: String, val name: String, val sex: String?, val birthMonth: String?,
    val heightCm: String?, val weightKg: String?, val archived: Boolean,
    val createdAt: Long, val updatedAt: Long, val rowVersion: Long, val zone: String,
)

@Entity(
    tableName = "patient_identifier",
    foreignKeys = [ForeignKey(PatientRow::class, ["id"], ["patientId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("facility", "identifierType", "matchHmac", unique = true)],
)
internal data class IdentifierRow(
    @PrimaryKey val patientId: String, val facility: String, val number: String,
    val matchHmac: String, val identifierType: String = "SYNTH_LOCAL",
)

@Entity(
    tableName = "patient_profile",
    foreignKeys = [ForeignKey(PatientRow::class, ["id"], ["patientId"], onDelete = ForeignKey.CASCADE)],
)
internal data class ProfileRow(
    @PrimaryKey val patientId: String, val dialysisStart: String?, val weeklyFrequency: String?,
    val shift: String?, val primaryRenalDisease: String?, val residualUrineMlPerDay: String?,
    val urineDate: String?, val conditions: String?, val allergy: String?, val admissions: String?,
    val accessHistory: String?, val medicationHistory: String?, val prescriptionHistory: String?,
)

@Entity(
    tableName = "patient_revision", primaryKeys = ["patientId", "version"],
    foreignKeys = [ForeignKey(PatientRow::class, ["id"], ["patientId"], onDelete = ForeignKey.CASCADE)],
)
internal data class Revision(val patientId: String, val version: Long, val snapshot: String)

@Entity(tableName = "audit_event")
@kotlinx.serialization.Serializable
internal data class Audit(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val time: Long, val action: String, val patientId: String?, val version: Long?,
    val actor: String, val outcome: String, val priorHash: String, val currentHash: String,
)

@Dao
internal interface PatientDao {
    @Query("""
        SELECT p.id, i.number, p.name, i.facility, f.shift, p.archived FROM patient p
        JOIN patient_identifier i ON i.patientId = p.id
        JOIN patient_profile f ON f.patientId = p.id ORDER BY p.updatedAt DESC, p.id
    """)
    fun directory(): Flow<List<Summary>>

    @Query("""
        SELECT r.snapshot FROM patient_revision r JOIN patient p
        ON p.id = r.patientId AND p.rowVersion = r.version WHERE p.id = :id
    """)
    suspend fun current(id: String): String?

    @Query("SELECT patientId FROM patient_identifier WHERE facility=:facility AND matchHmac=:digest")
    suspend fun owner(facility: String, digest: String): String?

    @Query("SELECT snapshot FROM patient_revision ORDER BY patientId, version")
    suspend fun revisionsForBackup(): List<String>

    @Query("SELECT * FROM audit_event ORDER BY sequence")
    suspend fun history(): List<Audit>

    @Query("SELECT currentHash FROM audit_event ORDER BY sequence DESC LIMIT 1")
    suspend fun head(): String?

    @Insert suspend fun insert(event: Audit)
    @Insert suspend fun insert(revision: Revision)
    @Upsert suspend fun put(patient: PatientRow)
    @Upsert suspend fun put(identifier: IdentifierRow)
    @Upsert suspend fun put(profile: ProfileRow)
    @Query("DELETE FROM patient") suspend fun clearForRestore()
}
