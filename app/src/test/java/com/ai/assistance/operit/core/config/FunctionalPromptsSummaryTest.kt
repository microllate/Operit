package com.ai.assistance.operit.core.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FunctionalPromptsSummaryTest {
    @Test
    fun compactInstruction_excludesInjectedContextAndFixedHeadings() {
        val zh = FunctionalPrompts.compactInstruction(false)
        val en = FunctionalPrompts.compactInstruction(true)
        for (prompt in listOf(zh, en)) {
            assertTrue(prompt.contains("search_chat_history"))
            assertTrue(prompt.contains("AGENT.md"))
            assertTrue(prompt.contains("AGENTS.md"))
        }
        assertTrue(zh.contains("不要复述"))
        assertTrue(zh.contains("用户偏好"))
        assertTrue(en.contains("never repeat"))
        assertTrue(en.contains("preferences"))
        assertFalse(zh.contains("【用户目标】"))
        assertFalse(en.contains("[Task Progress]"))
        assertEquals(zh, FunctionalPrompts.buildSummarySystemPrompt(null, false))
    }

    @Test
    fun previousSummary_isProvidedOnceAsDataBeforeCompactRules() {
        val prompt = FunctionalPrompts.buildSummarySystemPrompt("Old evidence", true)
        assertEquals(1, Regex("Old evidence").findAll(prompt).count())
        assertTrue(prompt.endsWith(FunctionalPrompts.compactInstruction(true)))
    }
}
