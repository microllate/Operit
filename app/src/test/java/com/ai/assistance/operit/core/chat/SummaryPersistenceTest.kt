package com.ai.assistance.operit.core.chat

import com.ai.assistance.operit.util.ChatMarkupRegex
import org.junit.Assert.assertEquals
import org.junit.Test

class SummaryPersistenceTest {
    @Test fun stripsReplayMetadataFromHiddenSummaryOnly() {
        val json = """{"issues":[{"title":"保留正文"}]}"""
        val reasoning = ChatMarkupRegex.openAiResponsesReasoningMetaTag("YWJj")
        val output = ChatMarkupRegex.openAiResponsesOutputItemMetaTag("ZGVm")
        val signature = ChatMarkupRegex.geminiThoughtSignatureMetaTag("YWJj")
        for (response in listOf(json, "\n$reasoning\n$json$output", "$signature<think>x</think>$json")) {
            assertEquals(json, SummaryMemorySyncManager.summaryBody(response))
        }
    }

    @Test fun repairsOnlyOneTrailingDelimiter() {
        val prefix = """{"issues":[{"next":"literal }}]} in text""" + "\""
        val valid = prefix + "}]}"
        for (tail in listOf("}}]}", "}]", "}}", "]}", "}]]}")) {
            assertEquals(valid, SummaryMemorySyncManager.normalizeIssueTail(prefix + tail))
        }
        for (text in listOf(valid, prefix + "}", prefix + "}]}.", prefix + "]}]}")) {
            assertEquals(text, SummaryMemorySyncManager.normalizeIssueTail(text))
        }
    }

}
