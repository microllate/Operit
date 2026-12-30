package com.ai.assistance.operit.core.config

import com.ai.assistance.operit.data.model.ConversationSummaryConfig
import com.ai.assistance.operit.data.model.SummarySectionOverride
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FunctionalPromptsSummaryTest {
    @Test
    fun compactInstruction_preservesEvidenceAndOverrides() {
        val prompt = FunctionalPrompts.compactInstruction(emptyList(), false)
        assertTrue(prompt.contains("上次摘要"))
        assertTrue(prompt.contains("实测数值及单位"))
        assertTrue(prompt.contains("阻塞原因"))
        val custom = FunctionalPrompts.compactInstruction(listOf(
            SummarySectionOverride("core_task", title = "Scope", instruction = "Keep dates"),
            SummarySectionOverride("interaction", enabled = false)
        ), true)
        assertTrue(custom.contains("[Scope] Keep dates"))
        assertFalse(custom.contains("[Task Progress]"))
        assertTrue(custom.contains("[Completed Work]"))
    }

    @Test
    fun buildSummarySystemPrompt_withoutOverridesKeepsLegacyPrompt() {
        val prompt = FunctionalPrompts.buildSummarySystemPrompt(
            previousSummary = null,
            useEnglish = false
        )

        assertEquals(FunctionalPrompts.SUMMARY_PROMPT.trimIndent(), prompt)
    }

    @Test
    fun buildSummarySystemPrompt_disablingMiddleSectionDoesNotRemoveLaterSections() {
        val prompt = FunctionalPrompts.buildSummarySystemPrompt(
            previousSummary = null,
            useEnglish = false,
            summaryConfig = ConversationSummaryConfig(
                sectionOverrides = listOf(
                    SummarySectionOverride(
                        id = "core_task",
                        title = "工程状态",
                        instruction = "仅记录已验证的工程变更。"
                    ),
                    SummarySectionOverride(id = "interaction", enabled = false)
                )
            )
        )

        assertTrue(prompt.contains("【工程状态】"))
        assertTrue(prompt.contains("仅记录已验证的工程变更。"))
        assertFalse(prompt.contains("【互动情节与设定】"))
        assertTrue(prompt.contains("【错误与排查过程】"))
        assertTrue(prompt.contains("【下一步与接手说明】"))
    }

    @Test
    fun buildSummarySystemPrompt_unknownOverrideKeepsLegacyTemplate() {
        val prompt = FunctionalPrompts.buildSummarySystemPrompt(
            previousSummary = null,
            useEnglish = true,
            summaryConfig = ConversationSummaryConfig(
                sectionOverrides = listOf(SummarySectionOverride(id = "unknown"))
            )
        )

        assertEquals(FunctionalPrompts.SUMMARY_PROMPT_EN.trimIndent(), prompt)
    }

    @Test
    fun buildSummarySectionOverrides_onlyPersistsChangedFields() {
        val sections = FunctionalPrompts.resolveSummarySections(emptyList(), useEnglish = false)
            .map { section ->
                if (section.id == "core_task") section.copy(title = "工程状态") else section
            }

        assertEquals(
            listOf(SummarySectionOverride(id = "core_task", title = "工程状态")),
            FunctionalPrompts.buildSummarySectionOverrides(sections, useEnglish = false)
        )
    }
}
