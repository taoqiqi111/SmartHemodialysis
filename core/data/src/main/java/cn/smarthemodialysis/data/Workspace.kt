package cn.smarthemodialysis.data

import androidx.room.withTransaction
import cn.smarthemodialysis.domain.*
import cn.smarthemodialysis.domain.Field.*
import java.io.Closeable
import java.security.MessageDigest
import java.time.ZoneId
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.SecretKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class Backup(
    val schema: Int, val scope: String, val revisions: List<Patient>, val configuration: Configuration,
    val history: List<Audit>,
)

private fun Audit.digest(): String {
    val bytes = Json.encodeToString(copy(sequence = 0, currentHash = "")).toByteArray()
    return MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
}

private fun ByteArray.toHex() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

/** A single unlocked local operator owns the entire synthetic directory, never a clinical database. */
class Workspace internal constructor(
    private val db: WorkspaceDatabase,
    private val matchKey: SecretKey,
) : PatientRepository, Closeable {
    private val dao = db.patients()
    @Volatile private var unlocked = true
    private var selected: String? = null
    val settings = SettingsRepository(db.settings(), ::authorize)
    override val directory = dao.directory().onEach { authorize() }

    private fun authorize() {
        check(unlocked) { "Locked" }
    }

    private fun checkSelection(id: String) {
        authorize()
        check(id == selected && id.startsWith("SYNTH-")) { "Patient scope mismatch" }
    }

    private suspend fun log(action: String, patient: Patient? = null, outcome: String = "OK") {
        authorize()
        val event = Audit(
            time = System.currentTimeMillis(), action = action, patientId = patient?.id,
            version = patient?.version, actor = "LOCAL_DEMO", outcome = outcome,
            priorHash = dao.head().orEmpty(), currentHash = "",
        )
        dao.insert(event.copy(currentHash = event.digest()))
    }

    private fun digest(profile: Profile) = Mac.getInstance("HmacSHA256").run {
        init(matchKey)
        doFinal("${profile.facility}|${profile.number}".toByteArray()).toHex()
    }

    private suspend fun read(id: String): Patient {
        authorize()
        val snapshot = dao.current(id) ?: throw Conflict("档案不存在，请刷新列表")
        return Json.decodeFromString<Patient>(snapshot).also { check(it.id == id) }
    }

    override suspend fun load(id: String) = db.withTransaction {
        authorize()
        check(id.startsWith("SYNTH-"))
        val patient = read(id)
        selected = patient.id
        log("VIEW", patient)
        patient
    }

    private suspend fun latest(previous: Patient): Patient {
        checkSelection(previous.id)
        val current = read(previous.id)
        if (previous != current) throw Conflict("档案已变化，请重新打开后再编辑")
        return current
    }

    override suspend fun save(previous: Patient?, input: Profile, confirmedMatches: Set<String>) =
        db.withTransaction {
            authorize()
            input.issue()?.let { throw Conflict(it) }
            val current = previous?.let { latest(it) }
            if (current?.archived == true) throw Conflict("请先恢复归档")
            val owner = dao.owner(input.facility, digest(input))
            if (owner != null && owner != current?.id) throw Conflict("该机构编号已存在，请查阅在管和归档列表")
            if (current?.profile?.name != input.name) {
                val matches = directory.first().filter { it.name == input.name && it.id != current?.id }
                if (matches.any { it.id !in confirmedMatches }) throw SameName(matches)
            }
            val now = System.currentTimeMillis()
            val next = Patient(
                current?.id ?: "SYNTH-${UUID.randomUUID()}", input, false,
                (current?.version ?: 0) + 1, current?.createdAt ?: now, now, ZoneId.systemDefault().id,
            )
            persist(next)
            log(if (current == null) "CREATE" else "EDIT", next)
            selected = next.id
            next
        }

    override suspend fun archive(previous: Patient, archived: Boolean) = db.withTransaction {
        val current = latest(previous)
        if (current.archived == archived) return@withTransaction current
        val next = current.copy(
            archived = archived, version = current.version + 1,
            updatedAt = System.currentTimeMillis(), zone = ZoneId.systemDefault().id,
        )
        persist(next)
        log(if (archived) "ARCHIVE" else "REACTIVATE", next)
        next
    }

    private suspend fun persist(p: Patient) {
        authorize()
        val f = p.profile.values
        dao.put(PatientRow(p.id, p.profile.name, f[SEX], f[BIRTH], f[HEIGHT], f[WEIGHT], p.archived,
            p.createdAt, p.updatedAt, p.version, p.zone))
        dao.put(IdentifierRow(p.id, p.profile.facility, p.profile.number, digest(p.profile)))
        dao.put(ProfileRow(p.id, f[START], f[FREQUENCY], f[SHIFT], f[DISEASE], f[URINE], f[URINE_DATE],
            f[CONDITIONS], f[ALLERGY], f[ADMISSIONS], f[ACCESS], f[MEDICATION], f[PRESCRIPTION]))
        dao.insert(Revision(p.id, p.version, Json.encodeToString(p)))
    }

    suspend fun backup(pass: CharArray): ByteArray {
        val copy = db.withTransaction {
            log("BACKUP_REQUEST")
            Backup(2, "SYNTH", dao.revisionsForBackup().map { Json.decodeFromString<Patient>(it) },
                settings.configuration.first(), dao.history())
        }
        val plain = Json.encodeToString(copy).toByteArray()
        return try {
            ArchiveCipher.seal(plain, pass).also { authorize() }
        } finally {
            plain.fill(0)
        }
    }

    suspend fun recordExport(success: Boolean) = db.withTransaction {
        log("EXPORT", outcome = if (success) "OK" else "FAILED")
    }

    suspend fun restore(bytes: ByteArray, pass: CharArray) {
        authorize()
        val plain = ArchiveCipher.open(bytes, pass)
        val copy = try {
            Json.decodeFromString<Backup>(plain.decodeToString(throwOnInvalidSequence = true))
        } finally {
            plain.fill(0)
        }
        require(copy.scope == "SYNTH" && copy.schema == 2)
        var hash = ""
        for (entry in copy.history) {
            require(entry.priorHash == hash && entry.digest() == entry.currentHash)
            hash = entry.currentHash
        }
        val groups = copy.revisions.groupBy { it.id }
        for (group in groups.values) {
            group.forEachIndexed { i, row ->
                require(row.version == i + 1L && row.profile.issue() == null)
                require(row.createdAt == group.first().createdAt)
                ZoneId.of(row.zone)
            }
        }
        val config = copy.configuration
        require(config.models.map { it.id }.distinct().size == config.models.size)
        require(config.models.containsAll(config.assignments.values))

        // Preserve the local audit trail. Any failure rolls the entire replacement back.
        db.withTransaction {
            authorize()
            dao.clearForRestore()
            db.settings().clearForRestore()
            for (group in groups.values) {
                persist(group.last())
                for (old in group.dropLast(1)) {
                    dao.insert(Revision(old.id, old.version, Json.encodeToString(old)))
                }
            }
            config.models.forEach { check(settings.add(it.spec)) }
            val restored = settings.configuration.first().models.associateBy { it.spec }
            config.assignments.forEach { (task, model) -> settings.assign(task, restored.getValue(model.spec)) }
            if (hash.isNotEmpty() && dao.history().none { it.currentHash == hash }) {
                for (entry in copy.history) {
                    val event = entry.copy(sequence = 0, action = "IMPORTED_" + entry.action.removePrefix("IMPORTED_"),
                        priorHash = dao.head().orEmpty())
                    dao.insert(event.copy(currentHash = event.digest()))
                }
            }
            log("RESTORE")
            selected = null
        }
    }

    fun revoke() { unlocked = false }

    override fun close() {
        revoke()
        db.close()
    }
}
