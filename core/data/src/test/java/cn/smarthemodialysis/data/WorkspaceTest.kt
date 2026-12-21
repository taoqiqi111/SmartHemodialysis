package cn.smarthemodialysis.data

import android.app.Application
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import cn.smarthemodialysis.domain.*
import cn.smarthemodialysis.domain.Field.*
import javax.crypto.KeyGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WorkspaceTest {
    private val context: Application get() = RuntimeEnvironment.getApplication()
    private lateinit var ws: Workspace
    private lateinit var db: WorkspaceDatabase
    @get:Rule val migration = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), WorkspaceDatabase::class.java)
    private val a = Profile(mapOf(NUMBER to "SYNTH-A", NAME to "SYNTH-甲", FACILITY to "SYNTH-1"))
    private val b = Profile(a.values + (FACILITY to "SYNTH-2"))
    private val password = "SYNTH-test-archive".toCharArray()

    @Before fun prepare() {
        db = Room.inMemoryDatabaseBuilder(context, WorkspaceDatabase::class.java).build()
        ws = Workspace(db, KeyGenerator.getInstance("HmacSHA256").generateKey())
    }

    @After fun close() = ws.close()

    @Test fun identityScopeAndStaleWrites() = runBlocking {
        assertTrue(ws.directory.first().isEmpty())
        val first = ws.save(null, a)
        val conflict = runCatching { ws.save(null, b) }.exceptionOrNull() as SameName
        assertEquals(first.id, conflict.matches.single().id)
        val second = ws.save(null, b, setOf(first.id))
        assertNotEquals(first.id, second.id)
        assertTrue(runCatching { ws.archive(first, true) }.isFailure)
        assertEquals(first, ws.load(first.id))
        val archived = ws.archive(first, true)
        assertTrue(runCatching { ws.save(null, a) }.exceptionOrNull() is Conflict)
        assertTrue(runCatching { ws.save(first, b) }.exceptionOrNull() is Conflict)
        val active = ws.archive(archived, false)
        assertFalse(active.archived)
        assertEquals(2, ws.directory.first().size)
        assertEquals(second, ws.load(second.id))
        assertEquals(4, db.patients().revisionsForBackup().size)
    }

    @Test fun revokeDeniesPreviouslySelectedRecord() = runBlocking {
        val p = ws.save(null, a)
        ws.revoke()
        assertTrue(runCatching { ws.load(p.id) }.isFailure)
        assertTrue(runCatching { ws.directory.first() }.isFailure)
        assertTrue(runCatching { ws.archive(p, true) }.isFailure)
        assertTrue(runCatching { ws.backup(password) }.isFailure)
    }

    @Test fun foreignKeyAndTaskReassignment() = runBlocking {
        val spec = ModelSpec(Channel.CUSTOM, "SYNTH-local")
        assertTrue(ws.settings.add(spec))
        assertFalse(ws.settings.add(spec))
        val model = ws.settings.configuration.first().models.single()
        ws.settings.assign(KnowledgeTask.EMBED, model)
        assertEquals(model, ws.settings.configuration.first().assignments[KnowledgeTask.EMBED])
        ws.settings.remove(model)
        assertTrue(ws.settings.configuration.first().assignments.isEmpty())
        assertTrue(runCatching { ws.settings.assign(KnowledgeTask.EMBED, model) }.isFailure)
    }

    @Test fun restoreReplacesOnlyAfterValidation() = runBlocking {
        val old = ws.save(null, a)
        ws.settings.add(ModelSpec(Channel.CUSTOM, "SYNTH-id"))
        ws.settings.assign(KnowledgeTask.RERANK, ws.settings.configuration.first().models.single())
        val backup = ws.backup(password)
        assertFalse(backup.decodeToString().contains(a.number))
        val changed = ws.save(old, Profile(a.values + (WEIGHT to "1.250")))
        val damaged = backup.clone().apply { this[lastIndex] = (last() + 1).toByte() }
        assertTrue(runCatching { ws.restore(damaged, password) }.isFailure)
        assertTrue(runCatching { ws.restore(backup, "SYNTH-wrong-pass".toCharArray()) }.isFailure)
        assertEquals(changed, ws.load(old.id))
        ws.restore(backup, password)
        assertEquals(old, ws.load(old.id))
        assertEquals("SYNTH-id", ws.settings.configuration.first().assignments.getValue(KnowledgeTask.RERANK).spec.modelId)
    }

    @Test fun dataAndAuditRollBackTogether() = runBlocking {
        val first = ws.save(null, a)
        val copy = ws.backup(password)
        val newer = ws.save(first, Profile(a.values + (SHIFT to "早班")))
        val count = db.patients().history().size
        db.openHelper.writableDatabase.execSQL("""
            CREATE TRIGGER fail_restore BEFORE INSERT ON audit_event
            WHEN NEW.action = 'RESTORE' BEGIN SELECT RAISE(ABORT, 'SYNTH-fault'); END
        """)
        assertTrue(runCatching { ws.restore(copy, password) }.isFailure)
        assertEquals(count, db.patients().history().size)
        assertEquals(newer, ws.load(first.id))
        assertEquals(2, db.patients().revisionsForBackup().size)
    }

    @Test fun failedMigrationPreservesOldDatabase() {
        val name = "SYNTH-migration-failure"
        migration.createDatabase(name, 1).apply {
            execSQL("INSERT INTO models VALUES(1,'CUSTOM','SYNTH-original')")
            close()
        }
        val failure = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM models")
                error("SYNTH-stop")
            }
        }
        val candidate = Room.databaseBuilder(context, WorkspaceDatabase::class.java, name)
            .addMigrations(failure).build()
        try {
            assertTrue(runCatching { candidate.openHelper.writableDatabase }.isFailure)
        } finally { candidate.close() }
        migration.runMigrationsAndValidate(name, 2, true).apply {
            query("SELECT modelId FROM models").use {
                assertTrue(it.moveToFirst())
                assertEquals("SYNTH-original", it.getString(0))
            }
            close()
        }
    }

    @Test fun preserveV1ModelAndBinding() {
        migration.createDatabase("SYNTH-migrate", 1).apply {
            execSQL("INSERT INTO models VALUES(1,'CUSTOM','SYNTH-local')")
            execSQL("INSERT INTO assignments VALUES('EMBED',1)")
            close()
        }
        migration.runMigrationsAndValidate("SYNTH-migrate", 2, true).apply {
            query("SELECT modelId FROM models JOIN assignments ON models.id = assignments.modelKey").use {
                assertTrue(it.moveToFirst())
                assertEquals("SYNTH-local", it.getString(0))
            }
            close()
        }
    }
}
