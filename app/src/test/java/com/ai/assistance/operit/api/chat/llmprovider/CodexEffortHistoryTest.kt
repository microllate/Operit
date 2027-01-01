package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class CodexEffortHistoryTest {
    private fun body(session: String, effort: String, vararg users: String, model: String = "gpt-6.3-astra"): JSONObject {
        val input = JSONArray()
        users.forEachIndexed { i, text ->
            if (i > 0) input.put(JSONObject().put("role", "assistant").put("content", "OK"))
            input.put(JSONObject().put("role", "user").put("content", text))
        }
        return JSONObject().put("model", model).put("input", input)
            .put("reasoning", JSONObject().put("effort", effort).put("summary", "auto"))
            .also { CodexEffortHistory.applyTo(session, it) }
    }

    @Test fun switchesReplayWithoutDuplicatingOnRetry() {
        body("switch", "low", "a")
        val second = body("switch", "high", "a", "b")
        assertEquals("low", second.getJSONObject("reasoning").getString("effort"))
        assertEquals("auto", second.getJSONObject("reasoning").getString("summary"))
        assertEquals(second.toString(), body("switch", "high", "a", "b").toString())
        val input = body("switch", "low", "a", "b", "c").getJSONArray("input")
        assertEquals(7, input.length())
        assertEquals("configuration_update", input.getJSONObject(2).getString("type"))
        assertEquals("high", input.getJSONObject(2).getJSONObject("reasoning").getString("effort"))
        assertEquals("low", input.getJSONObject(5).getJSONObject("reasoning").getString("effort"))
    }

    @Test fun isolatesSessionsModelsAndRewrittenHistory() {
        body("one", "medium", "a")
        assertEquals(3, body("two", "high", "a", "b").getJSONArray("input").length())
        assertEquals(3, body("one", "high", "a", "b", model = "other").getJSONArray("input").length())
        assertEquals(3, body("one", "high", "edited", "b").getJSONArray("input").length())
        assertEquals(5, body("one", "high", "edited", "b", "c").getJSONArray("input").length())
    }
}
