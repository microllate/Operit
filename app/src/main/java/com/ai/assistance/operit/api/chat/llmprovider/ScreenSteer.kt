package com.ai.assistance.operit.api.chat.llmprovider

import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/** One outstanding screen update on a dedicated, single-response WebSocket. */
internal class ScreenSteer(private val parent: String) {
    private var accepted = false
    private var ended = false

    fun message(imageUrl: String): String {
        val content = JSONArray()
            .put(JSONObject().put("type", "input_text").put("text",
                "Updated virtual screen. No earlier action was executed. Decide only from this latest image."))
            .put(JSONObject().put("type", "input_image").put("image_url", imageUrl))
        val user = JSONObject().put("role", "user").put("content", content)
        return JSONObject().put("type", "response.steer").put("previous_response_id", parent)
            .put("input", JSONArray().put(user)).toString()
    }

    fun isSuccessor(event: JSONObject): Boolean {
        val response = event.optJSONObject("response")
        when (val type = event.optString("type")) {
            "response.steer.accepted" -> {
                // Some acknowledgements carry only a steer ID. This socket has a single pending steer.
                val origin = event.optJSONObject("steer")?.optString("previous_response_id").orEmpty()
                if (accepted || (origin.isNotBlank() && origin != parent)) {
                    throw IOException("Unexpected screen update acknowledgement")
                }
                accepted = true
            }
            "response.completed", "response.incomplete" -> {
                if (ended || response?.optString("id") != parent) throw IOException("Unexpected screen response termination")
                ended = true
            }
            "response.created" -> {
                val id = response?.optString("id").orEmpty()
                val previous = response?.takeUnless { it.isNull("previous_response_id") }?.optString("previous_response_id")
                if (!accepted || !ended || id.isBlank() || id == parent || (previous != null && previous != parent)) {
                    throw IOException("Unrelated screen response")
                }
                return true
            }
            // This agent only consumes text commands. It cannot provide tool approvals or results.
            "response.steer.pending", "response.steer.failed", "response.failed", "response.error",
            "response.cancelled", "error" -> throw IOException("Screen update stopped: $type")
        }
        return false
    }
}
