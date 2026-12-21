package cn.smarthemodialysis.data

import cn.smarthemodialysis.domain.Configuration
import cn.smarthemodialysis.domain.KnowledgeTask
import cn.smarthemodialysis.domain.LocalModel
import cn.smarthemodialysis.domain.ModelSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Contains only local preferences. No patient data, documents, prompts or credentials. */
class SettingsRepository internal constructor(private val dao: SettingsDao) {

    val configuration: Flow<Configuration> = dao.observe().map { rows ->
        val models = mutableMapOf<Long, LocalModel>()
        val assignments = mutableMapOf<KnowledgeTask, LocalModel>()
        rows.forEach { (row, task) ->
            val model = models.getOrPut(row.id) {
                LocalModel(row.id, ModelSpec(row.channel, row.modelId))
            }
            if (task != null) assignments[task] = model
        }
        Configuration(models.values.toList(), assignments)
    }

    suspend fun add(spec: ModelSpec): Boolean =
        dao.insert(ModelRow(channel = spec.channel, modelId = spec.modelId)) != -1L

    suspend fun remove(model: LocalModel) = dao.delete(model.id)

    suspend fun assign(task: KnowledgeTask, model: LocalModel?) {
        if (model == null) dao.clear(task) else dao.assign(AssignmentRow(task, model.id))
    }
}
