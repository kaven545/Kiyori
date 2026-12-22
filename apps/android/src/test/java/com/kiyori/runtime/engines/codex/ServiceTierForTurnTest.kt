package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.CodexServiceTier
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * SP01-SP02: Speed tier (`tierForNewTurn`) mapping & model metadata `serviceTiers` parsing.
 */
class ServiceTierForTurnTest {

    @Test
    fun `tierForNewTurn always sends default for standard and requires priority capability for fast`() {
        assertEquals("default", tierForNewTurn(CodexServiceTier.STANDARD, setOf("priority"), routeAllowsPriority = true))
        assertEquals("default", tierForNewTurn(CodexServiceTier.STANDARD, emptySet(), routeAllowsPriority = false))
        assertEquals("priority", tierForNewTurn(CodexServiceTier.FAST, setOf("default", "priority"), routeAllowsPriority = true))

        try {
            tierForNewTurn(CodexServiceTier.FAST, setOf("default"), routeAllowsPriority = true)
            fail("Expected FAST_UNAVAILABLE when model lacks priority tier")
        } catch (e: IllegalArgumentException) {
            assertEquals("FAST_UNAVAILABLE", e.message)
        }

        try {
            tierForNewTurn(CodexServiceTier.FAST, setOf("priority"), routeAllowsPriority = false)
            fail("Expected FAST_UNAVAILABLE when route disallows priority")
        } catch (e: IllegalArgumentException) {
            assertEquals("FAST_UNAVAILABLE", e.message)
        }
    }

    @Test
    fun `parseRuntimeModelMetadata extracts serviceTiers and supportsPriorityTier accurately`() {
        val withPriority = CodexEngineAdapter.parseRuntimeModelMetadata(
            JSONObject()
                .put("id", "gpt-5.3-codex")
                .put("model", "gpt-5.3-codex")
                .put("displayName", "GPT-5.3 Codex")
                .put("serviceTiers", JSONArray().put("default").put("priority"))
                .put("defaultServiceTier", "default"),
        )!!
        assertTrue(withPriority.supportsPriorityTier)
        assertEquals(listOf("default", "priority"), withPriority.serviceTiers)
        assertEquals("default", withPriority.defaultServiceTier)

        val standardOnly = CodexEngineAdapter.parseRuntimeModelMetadata(
            JSONObject()
                .put("id", "gpt-5.3-mini")
                .put("serviceTiers", JSONArray().put(JSONObject().put("id", "default"))),
        )!!
        assertFalse(standardOnly.supportsPriorityTier)
        assertEquals(listOf("default"), standardOnly.serviceTiers)
    }
}
