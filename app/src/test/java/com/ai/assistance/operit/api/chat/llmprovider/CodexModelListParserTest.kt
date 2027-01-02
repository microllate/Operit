package com.ai.assistance.operit.api.chat.llmprovider

import org.junit.Assert.*
import org.junit.Test

class CodexModelListParserTest {
    private val catalog = CodexEffort.parse("""
        {"models":[
          {"slug":"gpt-a","visibility":"list","display_name":"A","additional_speed_tiers":["fast"],
           "supported_reasoning_levels":[{"effort":"low"},{"effort":"high"},{"effort":"ultra"}],
           "default_reasoning_level":"high","multi_agent_reasoning_effort":"high",
           "default_reasoning_summary":"auto"},
          {"slug":"gpt-b","visibility":"list","supported_reasoning_levels":[{"effort":"low"}],
           "supports_reasoning_summary_parameter":false,"default_reasoning_summary":"auto"},
          {"slug":"gpt-hidden","visibility":"hide","default_reasoning_summary":"none"}
        ]}
    """.trimIndent())

    @Test fun visibleModelsAndAdvertisedFastTiersOnly() {
        assertEquals(listOf("gpt-a","gpt-a-fast","gpt-b"), CodexEffort.choices(catalog).map { it.id })
        assertEquals(listOf("default","low"), CodexEffort.levels("gpt-a-fast,gpt-b", catalog))
    }

    @Test fun respectsModelDefaultsAndSummaryCapability() {
        val first = CodexEffort.mapping("gpt-a-fast", catalog)
        assertEquals("high", first.textValueFor("default"))
        assertEquals("high", first.textValueFor("ultra"))
        assertEquals("auto", first.enabledActions.single().value)
        assertEquals("default", CodexEffort.selected("gpt-b", "ultra", catalog))
        assertTrue(CodexEffort.mapping("gpt-b", catalog).enabledActions.isEmpty())
        assertTrue(CodexEffort.mapping("gpt-hidden", catalog).enabledActions.isEmpty())
        assertNull(CodexEffort.mapping("unknown", catalog).textValueFor("default"))
    }
}
