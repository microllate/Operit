package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ModelOption
import org.json.JSONArray
import org.json.JSONObject

@kotlinx.serialization.Serializable
internal data class CodexCapability(
    val id: String,
    val name: String,
    val levels: List<String>,
    val defaultLevel: String?,
    val summary: String?,
    val multiAgentEffort: String?,
    val fast: Boolean,
    val visible: Boolean
) {
    // Match the CLI's ordinary Responses request. Ultra itself is a CLI orchestration preset.
    fun wireEffort(choice: String): String? {
        val level = choice.takeIf { it in levels } ?: defaultLevel
        return when (level) {
            "ultra" -> multiAgentEffort?.takeIf { it != "ultra" && it in levels }
                ?: "max".takeIf { it in levels } ?: levels.lastOrNull { it != "ultra" } ?: "medium"
            "persistent" -> "disabled"
            else -> level
        }
    }
}

internal object CodexEffort {
    const val DEFAULT = "default"
    fun choices(catalog: List<CodexCapability>): List<ModelOption> = buildList {
        for (model in catalog.filter { it.visible }) {
            add(ModelOption(model.id, model.name))
            if (model.fast) add(ModelOption(model.id + "-fast", model.name + " Fast"))
        }
    }.distinctBy { it.id }

    fun capability(model: String, catalog: List<CodexCapability> = CodexCatalog.models.value) =
        catalog.firstOrNull { it.id == CodexModelVariant.apiModelId(model.trim()) }

    fun levels(model: String, catalog: List<CodexCapability> = CodexCatalog.models.value): List<String> {
        val shared = model.split(',').map { capability(it, catalog)?.levels.orEmpty() }
            .reduce { a, b -> a.filter { it in b } }
        return listOf(DEFAULT) + shared
    }

    fun selected(model: String, value: String, catalog: List<CodexCapability> = CodexCatalog.models.value): String =
        value.takeIf { it in levels(model, catalog) } ?: DEFAULT

    fun mapping(model: String, catalog: List<CodexCapability> = CodexCatalog.models.value): ThinkingQualityMapping {
        val info = capability(model, catalog)
        return ThinkingQualityMapping(
            control = ThinkingQualityControl.LEVELS,
            parameterLabel = "reasoning.effort",
            reasoningRequired = true,
            directEffort = true,
            enabledActions = listOfNotNull(info?.summary?.let {
                ThinkingQualityJsonAction("reasoning.summary", it, overwrite = true)
            }),
            options = levels(model, catalog).map { id ->
                val wire = info?.wireEffort(id)
                ThinkingQualityOption(
                    id = id,
                    displayLabel = if (wire != null && wire != id) "$id · $wire" else id,
                    wireValue = if (wire == null) ThinkingQualityWireValue.Omitted else ThinkingQualityWireValue.Text(wire),
                    actions = listOfNotNull(wire?.let { ThinkingQualityJsonAction("reasoning.effort", it, overwrite = true) })
                )
            }
        )
    }

    fun parse(body: String): List<CodexCapability> {
        val models = JSONObject(body).getJSONArray("models")
        return buildList {
            for (i in 0 until models.length()) {
                val model = models.getJSONObject(i)
                val id = model.getString("slug").trim()
                if (id.isBlank()) continue
                val levels = model.optJSONArray("supported_reasoning_levels") ?: JSONArray()
                val efforts = (0 until levels.length()).mapNotNull {
                    levels.optJSONObject(it)?.optString("effort")?.trim()?.takeIf { value -> value.isNotEmpty() }
                }.distinct()
                val speeds = model.optJSONArray("additional_speed_tiers") ?: JSONArray()
                val tiers = model.optJSONArray("service_tiers") ?: JSONArray()
                val summary = model.optString("default_reasoning_summary", "none")
                    .takeIf { model.optBoolean("supports_reasoning_summary_parameter", true) &&
                        it in listOf("auto", "concise", "detailed") }
                add(CodexCapability(
                    id, model.optString("display_name", id), efforts,
                    model.optString("default_reasoning_level").takeIf { it in efforts },
                    summary, model.optString("multi_agent_reasoning_effort").takeIf { it in efforts },
                    (0 until speeds.length()).any { speeds.optString(it) == "fast" } ||
                        (0 until tiers.length()).any { tiers.optJSONObject(it)?.optString("id") == "priority" },
                    model.optString("visibility") == "list"
                ))
            }
        }.distinctBy { it.id }.also { require(it.any { model -> model.visible }) { "Empty Codex model catalog" } }
    }
}
