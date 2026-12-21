package cn.smarthemodialysis.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import cn.smarthemodialysis.domain.Channel
import cn.smarthemodialysis.domain.KnowledgeTask
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "models", indices = [Index("channel", "modelId", unique = true)])
internal data class ModelRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channel: Channel,
    val modelId: String,
)

@Entity(
    tableName = "assignments",
    foreignKeys = [
        ForeignKey(
            entity = ModelRow::class,
            parentColumns = ["id"],
            childColumns = ["modelKey"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("modelKey")],
)
internal data class AssignmentRow(@PrimaryKey val task: KnowledgeTask, val modelKey: Long)

internal data class ConfigRow(@Embedded val model: ModelRow, val task: KnowledgeTask?)

@Dao
internal interface SettingsDao {
    // One SQLite snapshot includes unassigned models and all task bindings.
    @Query("""
        SELECT models.*, assignments.task
        FROM models LEFT JOIN assignments ON models.id = assignments.modelKey
        ORDER BY models.id DESC, assignments.task
    """)
    fun observe(): Flow<List<ConfigRow>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(model: ModelRow): Long

    @Query("DELETE FROM models WHERE id = :id")
    suspend fun delete(id: Long)

    @Upsert
    suspend fun assign(assignment: AssignmentRow)

    @Query("DELETE FROM assignments WHERE task = :task")
    suspend fun clear(task: KnowledgeTask)
}

@Database(entities = [ModelRow::class, AssignmentRow::class], version = 1, exportSchema = true)
internal abstract class WorkspaceDatabase : RoomDatabase() {
    abstract fun settings(): SettingsDao
}
