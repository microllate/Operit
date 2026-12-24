package com.ai.assistance.operit.core.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SummaryPersistenceTest {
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

    @Test fun summaryFoldersAreStableAndChatSpecific() {
        val first = SummaryMemorySyncManager.chatFolder("chat-1")
        assertEquals(first, SummaryMemorySyncManager.chatFolder("chat-1"))
        assertNotEquals(first, SummaryMemorySyncManager.chatFolder("chat-2"))
    }
}
