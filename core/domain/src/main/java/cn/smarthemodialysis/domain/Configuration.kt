package cn.smarthemodialysis.domain

/** Local routing labels, never sent to an API as model identifiers. */
enum class Channel {
    GEMINI_4N, GEMINI_4H, GEMINI_HE, CLAUDE, SILICON_FLOW, OPENAI, CUSTOM
}

enum class KnowledgeTask {
    PARSE_TEXT, CLASSIFY, INTERPRET_FIGURES, EMBED, RERANK
}

@kotlinx.serialization.Serializable
data class ModelSpec(val channel: Channel, val modelId: String) {
    init {
        require(isValid(modelId)) { "Invalid model identifier" }
    }

    companion object {
        private val identifier = Regex("[A-Za-z0-9][A-Za-z0-9._:/@+-]{0,127}")

        fun isValid(value: String): Boolean =
            identifier.matches(value) && "://" !in value &&
                !value.startsWith("sk-", ignoreCase = true) && !value.startsWith("AIza")
    }
}

@kotlinx.serialization.Serializable
data class LocalModel(val id: Long, val spec: ModelSpec)

@kotlinx.serialization.Serializable
data class Configuration(
    val models: List<LocalModel>,
    val assignments: Map<KnowledgeTask, LocalModel>,
)
