package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.data.collects.ModelThinkingConfigDefaults
import com.ai.assistance.operit.data.model.ApiProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThinkingQualityMappingTest {
    private fun mapping(providerType: ApiProviderType, modelName: String): ThinkingQualityMapping =
        ThinkingQualityMappingRegistry.resolve(
            providerTypeId = providerType.name,
            modelName = modelName,
            thinkingConfigurations = ModelThinkingConfigDefaults.forProvider(providerType.name)
        )

    @Test
    fun codexUsesNamedEffortValues() {
        val mapping = mapping(ApiProviderType.OPENAI_CODEX, "gpt-5.6-luna")

        assertEquals(listOf("low", "medium", "high", "xhigh", "max"), mapping.options.map { it.displayLabel })
        assertEquals("high", mapping.textValueFor("high"))
    }

    @Test
    fun codexUsesSelectedEffortEvenWithLegacyToggleOff() {
        val request = org.json.JSONObject("""{"reasoning":{"effort":"none"}}""")
        val mapping = ThinkingConfigurationApplier.apply(
            requestJson = request,
            providerTypeId = ApiProviderType.OPENAI_CODEX.name,
            modelName = "gpt-6.3-astra",
            apiEndpoint = "",
            thinkingConfigurations = """[{"disable":[{"path":"reasoning.effort","value":"none"}]}]""",
            enableThinking = false,
            optionId = "ultra"
        )
        assertTrue(mapping.directEffort)
        assertEquals("ultra", request.getJSONObject("reasoning").getString("effort"))
        assertEquals("auto", request.getJSONObject("reasoning").getString("summary"))
    }

    @Test
    fun codexChoicesRespectModelAndKeepValidSelections() {
        assertEquals("low", CodexEffort.selected("gpt-6.3-astra", "none"))
        assertEquals("high", CodexEffort.selected("gpt-6-luna", "high"))
        assertEquals("max", CodexEffort.selected("gpt-6-luna", "ultra"))
        assertEquals("ultra", CodexEffort.selected("gpt-6.3-astra-fast", "ultra"))
        assertFalse("ultra" in CodexEffort.levels("gpt-6.3-astra,gpt-6-luna"))
    }

    @Test
    fun providersUseModelSpecificWireValues() {
        val gemini = mapping(ApiProviderType.GOOGLE, "gemini-3-flash")

        assertEquals(listOf("MINIMAL", "LOW", "MEDIUM", "HIGH"), gemini.options.map { it.displayLabel })
    }
}
