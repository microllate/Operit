package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexReplayTest {
    private val socket = CodexWebSocketTransport()
    private val original = JSONObject(
        """{"id":"rs_1","type":"reasoning","status":"completed","summary":[],"encrypted_content":"opaque"}"""
    )
    private val replay = JSONObject(
        """{"type":"reasoning","id":"rs_1","encrypted_content":"opaque","summary":[]}"""
    )

    @Test
    fun acceptsRebuiltReasoningWithCompletedStatusOmitted() {
        assertTrue(socket.matchesOutputItem(original, replay))
        original.remove("summary")
        assertTrue(socket.matchesOutputItem(original, replay))
    }

    @Test
    fun rejectsChangesToReasoningAndMissingItems() {
        for ((key, value) in mapOf(
            "type" to "function_call", "id" to "rs_2", "encrypted_content" to "changed",
            "summary" to JSONArray().put("changed"), "status" to "in_progress",
            "content" to JSONArray().put("unexpected")
        )) {
            assertFalse(key, socket.matchesOutputItem(original, JSONObject(replay.toString()).put(key, value)))
        }
        replay.remove("encrypted_content")
        assertFalse(socket.matchesOutputItem(original, replay))
    }
}
