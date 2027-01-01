package com.ai.assistance.operit.api.chat.llmprovider

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

// Both HTTP replay and WebSocket delta detection need the same configuration boundaries.
// Keep only user-turn fingerprints and effort levels, never messages or tool output.
internal object CodexEffortHistory {
    private data class Turn(val fingerprint: String, val effort: String)
    private val histories = LinkedHashMap<String, List<Turn>>(16, 0.75f, true)
    private val supported = setOf("low", "medium", "high", "xhigh")

    fun applyTo(session: String, request: JSONObject) {
        if (request.optString("model") != "gpt-6.3-astra") return
        val reasoning = request.optJSONObject("reasoning") ?: return
        val selected = reasoning.optString("effort")
        if (selected !in supported || reasoning.has("multi_agent_reasoning_effort")) return
        val input = request.optJSONArray("input") ?: return
        val positions = mutableListOf<Int>()
        for (i in 0 until input.length()) {
            val item = input.optJSONObject(i) ?: return
            if (item.optString("type") == "configuration_update") return
            if (item.optString("role") == "user") positions.add(i)
        }
        if (positions.isEmpty()) return
        val digest = MessageDigest.getInstance("SHA-256")
        val ids = positions.map { index ->
            digest.digest(input.get(index).toString().toByteArray()).toString(Charsets.ISO_8859_1)
        }
        val turns = synchronized(histories) {
            val old = histories[session].orEmpty()
            var common = 0
            while (common < minOf(ids.size, old.size) && ids[common] == old[common].fingerprint) common++
            // Replace the current turn on retry; discard stale boundaries after edits/compaction.
            val next = ids.mapIndexed { i, id ->
                if (i < common && i != ids.lastIndex) old[i] else Turn(id, selected)
            }
            histories[session] = next
            if (histories.size > 32) histories.remove(histories.keys.first())
            next
        }
        val changes = (1 until turns.size).filter { turns[it].effort != turns[it - 1].effort }
        if (changes.isEmpty()) return
        reasoning.put("effort", turns.first().effort)
        val replay = JSONArray()
        var cursor = 0
        for (turn in changes) {
            while (cursor < positions[turn]) replay.put(input.get(cursor++))
            replay.put(JSONObject().put("type", "configuration_update")
                .put("reasoning", JSONObject().put("effort", turns[turn].effort)))
        }
        while (cursor < input.length()) replay.put(input.get(cursor++))
        request.put("input", replay)
    }
}
