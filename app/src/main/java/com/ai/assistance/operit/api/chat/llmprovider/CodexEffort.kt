package com.ai.assistance.operit.api.chat.llmprovider

// Presets from the local Codex catalog. Keep custom IDs and catalog refresh available.
internal object CodexEffort {
    val models = listOf(
        "gpt-6.3-astra", "gpt-6.2-astra", "gpt-6.2-sol", "gpt-6.1-terra",
        "gpt-6.1-sol", "gpt-6-astra", "gpt-6-sol", "gpt-6-luna", "gpt-5.6-luna"
    )
    private val ultraModels = models.filterNot { it.endsWith("-luna") }.toSet()
    private val standard = listOf("low", "medium", "high", "xhigh", "max")

    fun levels(model: String): List<String> {
        val ids = model.split(',').map { it.trim().removeSuffix("-fast") }
        return if (ids.all { it in ultraModels }) standard + "ultra" else standard
    }

    // Legacy disabled/empty configurations now start at low. Preserve a valid stored choice.
    fun selected(model: String, value: String): String = when {
        value in levels(model) -> value
        value == "ultra" -> "max"
        else -> "low"
    }

    fun mapping(model: String) = ThinkingQualityMapping(
        control = ThinkingQualityControl.LEVELS,
        parameterLabel = "reasoning.effort",
        reasoningRequired = true,
        directEffort = true,
        enabledActions = listOf(ThinkingQualityJsonAction("reasoning.summary", "auto")),
        options = levels(model).map { level ->
            ThinkingQualityOption(
                id = level,
                displayLabel = level,
                wireValue = ThinkingQualityWireValue.Text(level),
                actions = listOf(ThinkingQualityJsonAction("reasoning.effort", level, overwrite = true))
            )
        }
    )
}
