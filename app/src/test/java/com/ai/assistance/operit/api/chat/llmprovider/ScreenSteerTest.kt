package com.ai.assistance.operit.api.chat.llmprovider

import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenSteerTest {
    private val gate = ScreenSteer("old")
    private val accepted = JSONObject("""{"type":"response.steer.accepted","steer":{"previous_response_id":"old"}}""")
    private val successor = JSONObject("""{"type":"response.created","response":{"id":"new","previous_response_id":"old"}}""")

    @Test fun messageTargetsTheRunningResponse() {
        val url = "data:image/jpeg;base64,AQID"
        val request = JSONObject(gate.message(url))
        assertEquals("response.steer", request.getString("type"))
        assertEquals("old", request.getString("previous_response_id"))
        val content = request.getJSONArray("input").getJSONObject(0).getJSONArray("content")
        assertEquals(url, content.getJSONObject(1).getString("image_url"))
    }

    @Test fun acceptedThenCompletedDiscardsOldCommands() {
        assertFalse(gate.isSuccessor(accepted))
        assertFalse(gate.isSuccessor(JSONObject("""{"type":"response.output_text.delta","delta":"old tap"}""")))
        assertFalse(gate.isSuccessor(JSONObject("""{"type":"response.completed","response":{"id":"old"}}""")))
        assertTrue(gate.isSuccessor(successor))
    }

    @Test fun interruptedThenAcknowledgedSelectsOnlyNewResponse() {
        assertFalse(gate.isSuccessor(JSONObject("""{"type":"response.incomplete","response":{"id":"old"}}""")))
        assertFalse(gate.isSuccessor(accepted))
        assertTrue(gate.isSuccessor(successor))
    }

    @Test(expected = IOException::class) fun rejectedUpdateCannotAuthorizeOldOutput() {
        gate.isSuccessor(JSONObject("""{"type":"response.steer.failed"}"""))
    }

    @Test(expected = IOException::class) fun wrongParentIsRejected() {
        gate.isSuccessor(accepted)
        gate.isSuccessor(JSONObject("""{"type":"response.completed","response":{"id":"old"}}"""))
        successor.getJSONObject("response").put("previous_response_id", "unrelated")
        gate.isSuccessor(successor)
    }
}
