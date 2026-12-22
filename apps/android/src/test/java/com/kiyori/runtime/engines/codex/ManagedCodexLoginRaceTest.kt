package com.kiyori.runtime.engines.codex

import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * N07: Race-free single-lock LoginCompletionMatcher + early overflow cap + v2 rateLimits parsing.
 */
class ManagedCodexLoginRaceTest {

    @Test
    fun `completion notification arriving BEFORE bindExpectedLoginId resolves immediately once bound`() = runBlocking {
        val matcher = ManagedCodexLogin.LoginCompletionMatcher()
        matcher.onNotification(JSONObject().put("loginId", "login-race-1").put("success", true))

        matcher.bindExpectedLoginId("login-race-1")
        val outcome = matcher.await()
        assertTrue(outcome.getBoolean("success"))
        assertEquals("login-race-1", outcome.getString("loginId"))
    }

    @Test
    fun `completion notification arriving AFTER bindExpectedLoginId wakes waiter and ignores mismatched ids`() = runBlocking {
        val matcher = ManagedCodexLogin.LoginCompletionMatcher()
        matcher.bindExpectedLoginId("login-2")
        val waiter = async { matcher.await() }

        // Mismatched loginId must NOT complete the waiter
        matcher.onNotification(JSONObject().put("loginId", "other-login").put("success", false).put("error", "WRONG"))
        assertFalse(waiter.isCompleted)

        matcher.onNotification(JSONObject().put("loginId", "login-2").put("success", true))
        val outcome = waiter.await()
        assertTrue(outcome.getBoolean("success"))
        assertEquals("login-2", outcome.getString("loginId"))
    }

    @Test
    fun `early notification overflow above 8 entries fails closed with LOGIN_EARLY_OVERFLOW`() = runBlocking {
        val matcher = ManagedCodexLogin.LoginCompletionMatcher()
        repeat(9) { idx ->
            matcher.onNotification(JSONObject().put("loginId", "early-$idx").put("success", true))
        }
        try {
            matcher.await()
            fail("Expected LOGIN_EARLY_OVERFLOW")
        } catch (e: IllegalStateException) {
            assertEquals("LOGIN_EARLY_OVERFLOW", e.message)
        }
    }

    @Test
    fun `v2 rateLimits parses bucketsByLimitId and three-state ordinaryUsageAllowed accurately`() {
        val payload = JSONObject()
            .put("allowed", true)
            .put(
                "rateLimitsByLimitId",
                JSONObject()
                    .put("codex", JSONObject().put("allowed", true).put("primary", JSONObject().put("usedPercent", 22.0)))
                    .put("codex_priority", JSONObject().put("allowed", false).put("primary", JSONObject().put("usedPercent", 100.0))),
            )
        val parsed = ManagedCodexLogin.parseRateLimits(payload)
        assertEquals(true, parsed.ordinaryUsageAllowed)
        assertEquals(2, parsed.bucketsByLimitId.size)
        assertEquals(false, parsed.bucketsByLimitId["codex_priority"]?.ordinaryUsageAllowed)

        val unknownPayload = JSONObject()
        val unknownParsed = ManagedCodexLogin.parseRateLimits(unknownPayload)
        assertNull(unknownParsed.ordinaryUsageAllowed)
    }
}
