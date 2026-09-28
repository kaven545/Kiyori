package com.ai.assistance.operit.core.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicSourceProtocolTest {
    private fun state(vararg ids: Int) = JSONObject().put("initialized", JSONObject().put("status", true))
        .put("requests", JSONArray(ids.map { JSONObject().put("id", it) }))

    @Test fun `init and action requests and reply generated requests are all retained`() = runTest {
        val seen = mutableListOf<Int>()
        var invokes = 0
        val result = driveMusicSource(state(1, 2), JSONObject(),
            invoke = { invokes++; state(3) }, poll = { error("unexpected poll") },
            network = { seen += it.getInt("id"); JSONObject() },
            reply = { id, _ -> when (id) {
                1 -> state(4)
                4 -> state().put("result", JSONObject().put("value", "done"))
                else -> state()
            } },
        )
        assertEquals(listOf(1, 2, 3, 4), seen)
        assertEquals(1, invokes)
        assertEquals("done", result.getString("value"))
    }

    @Test fun `import does not execute optional update requests`() = runTest {
        val result = driveMusicSource(state(1), null, invoke = { error("unexpected action") }, poll = { error("unexpected poll") },
            network = { error("unexpected network") }, reply = { _, _ -> error("unexpected reply") })
        assertTrue(result.getBoolean("status"))
    }

    @Test fun `network failure is replied without provider error content`() = runTest {
        driveMusicSource(state(), JSONObject(), invoke = { state(1) }, poll = { error("unexpected poll") },
            network = { error("private provider error") }, reply = { id, response ->
                assertEquals(1, id); assertNull(response)
                state().put("result", JSONObject().put("value", "handled"))
            })
    }

    @Test fun `external cancellation is not sent as provider failure`() = runTest {
        try {
            driveMusicSource(state(), JSONObject(), invoke = { state(1) }, poll = { error("unexpected poll") },
                network = { throw CancellationException() }, reply = { _, _ -> error("must not reply") })
            fail("Expected cancellation")
        } catch (_: CancellationException) { }
    }

    @Test fun `request budget spans separate polls and replies`() = runTest {
        var calls = 0
        try {
            driveMusicSource(state(), JSONObject(), invoke = { state(1) }, poll = { state(calls + 1) },
                network = { calls++; JSONObject() }, reply = { _, _ -> state() })
            fail("Expected bounded failure")
        } catch (_: IllegalStateException) { assertEquals(64, calls) }
    }
}
