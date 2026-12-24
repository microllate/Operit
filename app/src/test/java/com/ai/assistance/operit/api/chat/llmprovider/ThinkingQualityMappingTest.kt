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
    fun unknownModelOmitsUnsupportedLegacyParameters() {
        val request = org.json.JSONObject("""{"reasoning":{"effort":"none"}}""")
        val mapping = ThinkingConfigurationApplier.apply(
            requestJson = request,
            providerTypeId = ApiProviderType.OPENAI_CODEX.name,
            modelName = "unlisted-custom-model",
            apiEndpoint = "",
            thinkingConfigurations = """[{"disable":[{"path":"reasoning.effort","value":"none"}]}]""",
            enableThinking = false,
            optionId = "ultra"
        )
        assertTrue(mapping.directEffort)
        assertFalse(request.has("reasoning"))
    }

    @Test
    fun providersUseModelSpecificWireValues() {
        val gemini = mapping(ApiProviderType.GOOGLE, "gemini-3-flash")

        assertEquals(listOf("MINIMAL", "LOW", "MEDIUM", "HIGH"), gemini.options.map { it.displayLabel })
    }
}
