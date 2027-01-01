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
    fun serverCitationsCanBeReusedOnlyForExactAssistantText() {
        val message = JSONObject("""{"type":"message","role":"assistant","id":"msg_1","content":[{"type":"output_text","text":"answer","annotations":[{"type":"url_citation","url":"https://example.org"}]}]}""")
        val plain = JSONObject("""{"type":"message","role":"assistant","content":"answer"}""")
        assertTrue(socket.matchesOutputItem(message, plain))
        assertFalse(socket.matchesOutputItem(plain, message))
        assertFalse(socket.matchesOutputItem(message, JSONObject(plain.toString()).put("content", "edited")))
        assertFalse(socket.matchesOutputItem(message, JSONObject(plain.toString()).put("id", "other")))
        val changed = JSONObject(message.toString().replace("example.org", "example.net"))
        assertFalse(socket.matchesOutputItem(message, changed))
        val part = message.getJSONArray("content").getJSONObject(0)
        part.getJSONArray("annotations").getJSONObject(0).put("type", "file_citation")
        assertFalse(socket.matchesOutputItem(message, plain))
        part.remove("annotations")
        message.getJSONArray("content").put(JSONObject().put("type", "input_image"))
        assertFalse(socket.matchesOutputItem(message, plain))
    }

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

    @Test
    fun dedicatedToolsPrecedeShellTerminalAndPackages() {
        val names = listOf("list_files", "read_file_part", "grep_code", "apply_file",
            "execute_shell", "execute_hidden_terminal_command", "wait_hidden_terminal", "use_package")
        val tools = JSONArray()
        names.reversed().forEach { tools.put(JSONObject().put("type", "function").put("name", it)) }
        val request = JSONObject().put("tools", tools)
        CodexReplayTools.normalize(request)
        val ordered = request.getJSONArray("tools")
        assertTrue(names == names.indices.map { ordered.getJSONObject(it).getString("name") })
    }

    @Test
    fun toolPrefixAndTypedHistoryAreStableAfterReopening() {
        val read = JSONObject("""{"type":"function","name":"read","parameters":{"properties":{"line":{"type":"integer"},"flag":{"type":"boolean"},"path":{"type":"string"}}}}""")
        val list = JSONObject("""{"type":"function","name":"list"}""")
        val args = JSONObject("""{"line":"12","flag":"false","path":"001","unknown":"42"}""")
        val call = JSONObject("""{"type":"function_call","name":"read","call_id":"call_1"}""")
            .put("arguments", args.toString())
        val request = JSONObject().put("tools", JSONArray().put(read).put(list))
            .put("input", JSONArray().put(call))
        CodexReplayTools.normalize(request)
        val restored = JSONObject(call.getString("arguments"))
        assertTrue(restored.get("line") is Number)
        assertTrue(restored.get("flag") == false)
        assertTrue(restored.get("path") == "001" && restored.get("unknown") == "42")
        assertTrue(request.getJSONArray("tools").getJSONObject(0).getString("name") == "list")
        val first = request.toString()
        CodexReplayTools.normalize(request)
        assertTrue(first == request.toString())
    }
}
