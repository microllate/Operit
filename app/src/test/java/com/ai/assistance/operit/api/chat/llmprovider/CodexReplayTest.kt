package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexReplayTest {
    private val socket = CodexWebSocketTransport("chat")
    private val original = JSONObject(
        """{"id":"rs_1","type":"reasoning","status":"completed","summary":[],"encrypted_content":"opaque"}"""
    )
    private val replay = JSONObject(
        """{"type":"reasoning","id":"rs_1","encrypted_content":"opaque","summary":[]}"""
    )

    @Test
    fun detachedSessionRejectsNewTurnsAndOtherChats() {
        assertTrue(socket.acquireTurn("another") == null)
        assertTrue(socket.acquireTurn("chat") === socket)
        socket.retire()
        assertTrue(socket.acquireTurn("chat") == null)
        socket.releaseTurn()
        assertTrue(socket.acquireTurn("chat") == null)
    }

    @Test
    fun matchesTheStreamedProjectionOnlyForTheSameReasoningItem() {
        val done = JSONObject(original.toString()).put("content", JSONArray())
        val finalItem = JSONObject(original.toString()).put("encrypted_content", "final-snapshot")
        val baseline = socket.replayBaseline(finalItem, done)
        assertTrue(socket.matchesOutputItem(baseline, replay))
        assertFalse(socket.matchesOutputItem(baseline, JSONObject(replay.toString()).put("encrypted_content", "other")))
        assertTrue(socket.replayBaseline(finalItem, done.put("id", "rs_other")) === finalItem)
        assertTrue(socket.replayBaseline(finalItem, null) === finalItem)
    }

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
