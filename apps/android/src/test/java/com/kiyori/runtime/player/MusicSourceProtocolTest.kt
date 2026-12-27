package com.kiyori.runtime.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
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
        val released = mutableListOf<String>()
        val result = runMusicSourceOperation(
            warm = null, importing = true, bind = { "validation" },
            release = { released += it }, canRetain = { error("must not cache an import") },
        ) { _, reused, _ ->
            assertFalse(reused)
            driveMusicSource(state(1), null, invoke = { error("unexpected action") }, poll = { error("unexpected poll") },
                network = { error("unexpected network") }, reply = { _, _ -> error("unexpected reply") })
        }
        assertTrue(result.getBoolean("status"))
        assertEquals(listOf("validation"), released)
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

    @Test fun `a lost reply after a completed request never replays a warm or fresh action`() = runTest {
        for (warm in listOf("warm", null)) {
            var binds = 0
            var actions = 0
            var writes = 0
            val released = mutableListOf<String>()
            var retained: String? = null
            suspend fun call(cached: String?, loseReply: Boolean) = runMusicSourceOperation(
                warm = cached,
                importing = false,
                bind = { "new-${++binds}" },
                release = { released += it },
                canRetain = { retained = it; true },
            ) { _, reused, dispatch ->
                fun issue(): JSONObject {
                    dispatch()
                    actions++
                    return state(7)
                }
                driveMusicSource(
                    initial = if (reused) issue() else state(),
                    action = JSONObject(),
                    invoke = { issue() },
                    alreadyInvoked = reused,
                    poll = { error("unexpected poll") },
                    network = { writes++; JSONObject().put("statusCode", 200) },
                    reply = { id, response ->
                        assertEquals(7, id)
                        assertEquals(200, requireNotNull(response).getInt("statusCode"))
                        if (loseReply) throw MusicSourceException(MusicSourceFailure.CONNECTION)
                        state().put("result", JSONObject().put("value", "ok"))
                    },
                )
            }

            try {
                call(warm, loseReply = true)
                fail("Expected unknown outcome")
            } catch (failure: MusicSourceOutcomeUnknown) {
                assertTrue(failure.message.orEmpty().contains("结果未知"))
                assertNull(failure.cause)
            }
            val initialBinds = if (warm == null) 1 else 0
            assertEquals(initialBinds, binds)
            assertEquals(1, actions)
            assertEquals(1, writes)
            assertEquals(listOf(warm ?: "new-1"), released)
            assertNull(retained)

            assertEquals("ok", call(null, loseReply = false).getString("value"))
            assertEquals(initialBinds + 1, binds)
            assertEquals(2, actions)
            assertEquals(2, writes)
            assertEquals("new-$binds", retained)
            assertEquals(1, released.size)
        }
    }

    @Test fun `incomplete state and post dispatch timeouts are unknown without rebinding`() = runTest {
        for (missingChunk in listOf(true, false)) {
            var releases = 0
            var attempts = 0
            try {
                runMusicSourceOperation(
                    warm = "warm", importing = false,
                    bind = { error("must not replay") },
                    release = { releases++ }, canRetain = { error("must not cache") },
                ) { _, _, dispatch ->
                    dispatch()
                    attempts++
                    if (!missingChunk) awaitCancellation()
                    val assembler = MusicSourceIpcAssembler()
                    assertFalse(assembler.append(9, 0, 2, byteArrayOf(1)))
                    JSONObject(assembler.completedState(9))
                }
                fail("Expected unknown outcome")
            } catch (_: MusicSourceOutcomeUnknown) {
                assertEquals(1, releases)
                assertEquals(1, attempts)
            }
        }
    }

    @Test fun `a replacement first chunk cannot masquerade as a complete reply after a write`() = runTest {
        val first = MusicSourceStateChunk(9, 0, 2, ByteArray(MusicSourceIpc.CHUNK_BYTES) { 32 })
        val validResult = """{"result":{"value":"ok"}}""".toByteArray()
        val good = assembleMusicSourceState(first) { id, index ->
            assertEquals(9, id)
            assertEquals(1, index)
            MusicSourceStateChunk(id, index, 2, validResult)
        }
        assertEquals("ok", JSONObject(good).getJSONObject("result").getString("value"))
        for (broken in listOf(
            MusicSourceStateChunk(9, 0, 1, validResult),
            MusicSourceStateChunk(9, 0, 2, validResult),
            MusicSourceStateChunk(8, 1, 2, validResult),
            MusicSourceStateChunk(9, 1, 3, validResult),
            MusicSourceStateChunk(9, 1, 2, byteArrayOf()),
        )) {
            var actions = 0
            var writes = 0
            var pulls = 0
            var releases = 0
            try {
                runMusicSourceOperation(
                    warm = "warm", importing = false, bind = { error("must not replay") },
                    release = { releases++ }, canRetain = { error("must not cache") },
                ) { _, _, dispatch ->
                    dispatch()
                    actions++
                    driveMusicSource(
                        initial = state(7), action = JSONObject(), alreadyInvoked = true,
                        invoke = { error("must not replay") }, poll = { error("unexpected poll") },
                        network = { writes++; JSONObject() },
                        reply = { _, _ -> JSONObject(assembleMusicSourceState(first) { _, _ -> pulls++; broken }) },
                    )
                }
                fail("Expected unknown outcome")
            } catch (_: MusicSourceOutcomeUnknown) {
                assertEquals(listOf(1, 1, 1, 1), listOf(actions, writes, pulls, releases))
            }
        }
    }

    @Test fun `repeated request in a reply cannot enter the network twice`() = runTest {
        val ids = MusicSourceRequestIds()
        var writes = 0
        var releases = 0
        try {
            runMusicSourceOperation(
                warm = "warm", importing = false, bind = { error("must not replay") },
                release = { releases++ }, canRetain = { false },
            ) { _, _, dispatch ->
                dispatch()
                driveMusicSource(
                    initial = ids.checked(state(7)), action = JSONObject(), alreadyInvoked = true,
                    invoke = { error("must not replay") }, poll = { error("unexpected poll") },
                    network = { writes++; JSONObject() },
                    reply = { _, _ -> ids.checked(state(7)) },
                )
            }
            fail("Expected unknown outcome")
        } catch (_: MusicSourceOutcomeUnknown) {
            assertEquals(1, writes)
            assertEquals(1, releases)
        }
    }

    @Test fun `cancellation while pulling a continuation releases without retry`() = runTest {
        val first = MusicSourceStateChunk(1, 0, 2, ByteArray(MusicSourceIpc.CHUNK_BYTES))
        var pulls = 0
        var releases = 0
        try {
            withTimeout(10) {
                runMusicSourceOperation(
                    warm = "warm", importing = false, bind = { error("must not retry") },
                    release = { releases++ }, canRetain = { error("must not cache") },
                ) { _, _, dispatch ->
                    dispatch()
                    JSONObject(assembleMusicSourceState(first) { _, _ -> pulls++; awaitCancellation() })
                }
            }
            fail("Expected caller cancellation")
        } catch (_: TimeoutCancellationException) {
            assertEquals(1, pulls)
            assertEquals(1, releases)
        }
    }

    @Test fun `only a known pre-dispatch interruption may use the initial bind path once`() = runTest {
        val events = mutableListOf<String>()
        val response = runMusicSourceOperation(
            warm = "warm", importing = false,
            bind = { events += "bind"; "fresh" },
            release = { events += "release $it" },
            canRetain = { events += "retain $it"; true },
        ) { _, reused, dispatch ->
            if (reused) throw MusicSourceException(MusicSourceFailure.RESPONSE)
            dispatch()
            events += "action"
            JSONObject().put("value", "ok")
        }
        assertEquals("ok", response.getString("value"))
        assertEquals(listOf("release warm", "bind", "action", "retain fresh"), events)
        events.clear()
        try {
            runMusicSourceOperation(
                warm = "warm", importing = false,
                bind = { events += "bind"; "fresh" },
                release = { events += "release $it" }, canRetain = { false },
            ) { _, _, _ -> throw MusicSourceException(MusicSourceFailure.CONNECTION) }
            fail("Expected connection failure")
        } catch (failure: MusicSourceException) {
            assertEquals(MusicSourceFailure.CONNECTION, failure.reason)
        }
        assertEquals(listOf("release warm", "bind", "release fresh"), events)
    }

    @Test fun `outer cancellation and explicit script failures stay distinct from unknown outcomes`() = runTest {
        val released = mutableListOf<String>()
        suspend fun call(cancel: Boolean) = runMusicSourceOperation(
            warm = "warm", importing = false,
            bind = { error("must not replay") }, release = { released += it }, canRetain = { false },
        ) { _, _, dispatch ->
            dispatch()
            if (cancel) awaitCancellation()
            throw MusicSourceException(MusicSourceFailure.SCRIPT)
        }
        try {
            withTimeout(10) { call(true) }
            fail("Expected outer cancellation")
        } catch (_: TimeoutCancellationException) { }
        try {
            call(false)
            fail("Expected script failure")
        } catch (failure: MusicSourceException) {
            assertEquals(MusicSourceFailure.SCRIPT, failure.reason)
        }
        assertEquals(listOf("warm", "warm"), released)
    }
}
