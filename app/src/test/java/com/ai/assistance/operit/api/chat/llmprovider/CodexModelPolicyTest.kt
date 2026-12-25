package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CodexModelPolicyTest {
    @Test
    fun fastVariantUsesCanonicalApiModelAndPriorityTier() {
        val request = JSONObject().put("model", "gpt-5.6-luna-fast")

        CodexModelVariant.applyRequestParameters(request, "gpt-5.6-luna-fast")

        assertEquals("gpt-5.6-luna", request.getString("model"))
        assertEquals("priority", request.getString("service_tier"))
    }

    @Test
    fun baseModelDoesNotAddVariantParameters() {
        val request = JSONObject().put("model", "gpt-5.6-luna")

        CodexModelVariant.applyRequestParameters(request, "gpt-5.6-luna")

        assertEquals("gpt-5.6-luna", request.getString("model"))
        assertFalse(request.has("service_tier"))
    }

}
