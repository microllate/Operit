package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexReplayTest {
    private val socket = CodexWebSocketTransport("chat", java.io.File("."))
    private fun matchesOutputItem(first: JSONObject, second: JSONObject) =
        socket.outputFingerprint(first) == socket.outputFingerprint(second)

    @Test
    fun restoredContinuationSendsOnlyTheNewMessage() {
        val before = JSONObject().put("type", "message").put("content", "private-input")
        val reply = JSONObject().put("type", "message").put("role", "assistant").put("content", "private-output")
        val next = JSONObject().put("type", "message").put("content", "new")
        val saved = CodexContinuation("resp_1", "scope", 1,
            CodexContinuation.fingerprint(listOf(before.toString())),
            listOf(socket.outputFingerprint(reply)), emptySet())
        val encoded = saved.encode()
        assertFalse(encoded.contains("private-"))
        val restored = CodexContinuation.decode(encoded)
        assertTrue(restored == saved)
        val input = JSONArray().put(before).put(reply).put(next)
        val reopened = CodexWebSocketTransport("chat", java.io.File("."))
        val delta = reopened.incrementalInput(input, List(input.length()) { input.get(it).toString() }, restored)
        assertTrue(delta?.length() == 1 && delta.getJSONObject(0) === next)
    }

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
        assertTrue(matchesOutputItem(baseline, replay))
        assertFalse(matchesOutputItem(baseline, JSONObject(replay.toString()).put("encrypted_content", "other")))
        assertTrue(socket.replayBaseline(finalItem, done.put("id", "rs_other")) === finalItem)
        assertTrue(socket.replayBaseline(finalItem, null) === finalItem)
    }

    @Test
    fun acceptsRebuiltReasoningWithCompletedStatusOmitted() {
        assertTrue(matchesOutputItem(original, replay))
        original.remove("summary")
        assertTrue(matchesOutputItem(original, replay))
    }

    @Test
    fun rejectsChangesToReasoningAndMissingItems() {
        for ((key, value) in mapOf(
            "type" to "function_call", "id" to "rs_2", "encrypted_content" to "changed",
            "summary" to JSONArray().put("changed"), "status" to "in_progress",
            "content" to JSONArray().put("unexpected")
        )) {
            assertFalse(key, matchesOutputItem(original, JSONObject(replay.toString()).put(key, value)))
        }
        replay.remove("encrypted_content")
        assertFalse(matchesOutputItem(original, replay))
    }
}
