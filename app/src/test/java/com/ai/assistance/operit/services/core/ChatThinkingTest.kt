package com.ai.assistance.operit.services.core

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.MessageVariantEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ChatThinkingTest {
    @Test fun scopesAreIndependentEvenForImportedIds() {
        val key = ChatThinking.key("a:b", "c", "model")
        assertNotEquals(key, ChatThinking.key("a", "b:c", "model"))
        assertNotEquals(key, ChatThinking.key("other", "c", "model"))
        assertNotEquals(key, ChatThinking.key("a:b", "d", "model"))
        assertNotEquals(key, ChatThinking.key("a:b", "c", "other"))
    }

    @Test fun historyAndRegenerationKeepSeparateLevels() {
        val old = ChatMessage(sender = "ai", modelName = "model")
        assertEquals("model", old.displayModelName)
        val low = MessageEntity.fromChatMessage("a", old.copy(thinkingLevel = "low"), 0).toChatMessage()
        val high = MessageVariantEntity.fromChatMessage("a", low.timestamp, 1, low.copy(thinkingLevel = "high"))
        assertEquals("model · high", high.applyTo(low, 2).displayModelName)
        assertEquals("model · low", low.displayModelName)
        assertEquals("model", low.modelName)
    }
}
