package com.kiyori.data.mcp.plugins

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MCPBridgeFailureTest {
    private fun failure(message: String, state: String? = null, code: Int = -32603) =
        JSONObject().put("success", false).put("error", JSONObject().put("code", code)
            .put("message", message).put("data", JSONObject().put("bridgeState", state ?: JSONObject.NULL)))

    @Test fun lifecycleStatesAndExactLegacyErrorsInvalidateReadiness() {
        for (state in listOf("HELPER_STOPPED", "NOT_READY", "INACTIVE")) {
            val response = JSONObject(failure("fixture", state).toString())
            assertTrue(response.invalidatesMcpConnection("service"))
            assertFalse(response.put("success", true).invalidatesMcpConnection("service"))
        }
        for (message in listOf("Service 'service' is not active", "Service 'service' is not ready",
            "MCP helper stopped; tool outcome unknown", "connection closed", "not available", "not connected", "timeout")) {
            assertTrue(failure(message).invalidatesMcpConnection("service"))
        }
        assertTrue(null.invalidatesMcpConnection("service"))
    }

    @Test fun unrelatedToolAndServiceFailuresCannotImpersonateHelperLoss() {
        assertFalse(failure("Service 'different' is not ready").invalidatesMcpConnection("service"))
        assertFalse(failure("Service 'service' is not ready", code = -32000).invalidatesMcpConnection("service"))
        assertFalse(failure("invalid input", "INACTIVE", -32000).invalidatesMcpConnection("service"))
        assertFalse(failure("invalid input", "OTHER").invalidatesMcpConnection("service"))
        assertFalse(JSONObject().put("success", false).invalidatesMcpConnection("service"))
    }
}
