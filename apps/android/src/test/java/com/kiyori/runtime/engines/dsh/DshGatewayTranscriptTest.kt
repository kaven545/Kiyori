package com.kiyori.runtime.engines.dsh

import com.kiyori.capability.engines.AdmittedRun
import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineEventSink
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.ReconcileStatus
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.platform.accounts.deepseek.DshSessionCapabilityProbe
import com.kiyori.platform.accounts.deepseek.DshSessionTransport
import com.kiyori.platform.engines.dsh.DshJournalCodec
import com.kiyori.platform.engines.dsh.DshProtocolConflictException
import com.kiyori.platform.engines.dsh.DshRawEvent
import com.kiyori.platform.engines.dsh.DshSessionClient
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * D01-D06: DeepSeek Harness Native Host protocol alignment tests.
 */
class DshGatewayTranscriptTest {

    private class FakeDshTransport(
        private val handler: (method: String, params: JSONObject) -> Any?,
    ) : DshSessionTransport {
        val calls = mutableListOf<Pair<String, JSONObject>>()
        override val isHostAvailable: Boolean = true
        override val origin: String = "http://127.0.0.1:18080"
        override val hostEpoch: Long = 7L

        override suspend fun probeSessionCapability(): DshSessionCapabilityProbe =
            DshSessionCapabilityProbe(
                hostPaired = true,
                accountSignedIn = true,
                sessionProtocolSupported = true,
                protocolVersion = "1.0",
                availableModels = listOf("deepseek-reasoner"),
                hostEpoch = hostEpoch,
            )

        override suspend fun callSessionRpc(method: String, params: JSONObject): Result<Any?> {
            calls += method to params
            return runCatching { handler(method, params) }
        }
    }

    @Test
    fun `codec rejects missing seq, missing accepted flag, and same-seq content conflict`() {
        val codec = DshJournalCodec()

        // Missing accepted flag MUST throw
        try {
            codec.decodePromptAck(JSONObject().put("turnId", "t1"))
            fail("Expected DshProtocolConflictException for missing accepted flag")
        } catch (e: DshProtocolConflictException) {
            assertEquals("DSH_MISSING_ACCEPTED_FLAG", e.code)
        }

        // Missing seq MUST throw (no synthetic seq fabrication!)
        try {
            codec.decodeFollowPage(
                expectedSessionId = "s1",
                sinceSeq = 0L,
                raw = JSONObject().put(
                    "events",
                    JSONArray().put(JSONObject().put("type", "text/delta").put("text", "hi")),
                ),
            )
            fail("Expected DshProtocolConflictException for missing seq")
        } catch (e: DshProtocolConflictException) {
            assertEquals("DSH_MISSING_SEQ", e.code)
        }

        // Same seq with same payload is idempotent; same seq with DIFFERENT payload throws conflict!
        val ev1 = JSONObject().put("seq", 1L).put("type", "text/delta").put("payload", JSONObject().put("delta", "hello"))
        val ev1Dup = JSONObject().put("seq", 1L).put("type", "text/delta").put("payload", JSONObject().put("delta", "hello"))
        val ev1Mutated = JSONObject().put("seq", 1L).put("type", "text/delta").put("payload", JSONObject().put("delta", "tampered"))

        codec.decodeFollowPage("s1", 0L, JSONObject().put("events", JSONArray().put(ev1)))
        codec.decodeFollowPage("s1", 0L, JSONObject().put("events", JSONArray().put(ev1Dup)))
        try {
            codec.decodeFollowPage("s1", 0L, JSONObject().put("events", JSONArray().put(ev1Mutated)))
            fail("Expected DSH_SEQ_CONTENT_CONFLICT")
        } catch (e: DshProtocolConflictException) {
            assertEquals("DSH_SEQ_CONTENT_CONFLICT", e.code)
        }
    }

    @Test
    fun `reducer separates last vs total usage instead of duplicating values`() {
        val reducer = DshEventReducer(
            runId = RunId("r1"),
            hostEpoch = 1L,
            expectedSessionId = "s1",
            policyRevision = 1L,
        )
        val events = reducer.reduce(
            DshRawEvent(
                seq = 1L,
                type = "usage",
                sessionId = "s1",
                payload = JSONObject()
                    .put("last", JSONObject().put("inputTokens", 120).put("outputTokens", 40))
                    .put("total", JSONObject().put("inputTokens", 500).put("outputTokens", 200)),
            ),
        )
        val usage = (events.single() as EngineEvent.UsageObserved).usage
        assertEquals(120L, usage.lastInputTokens)
        assertEquals(40L, usage.lastOutputTokens)
        assertEquals(500L, usage.totalInputTokens)
        assertEquals(200L, usage.totalOutputTokens)

        // When only per-turn flat fields are reported, total must stay null (not duplicated!).
        val events2 = reducer.reduce(
            DshRawEvent(
                seq = 2L,
                type = "usage",
                sessionId = "s1",
                payload = JSONObject().put("inputTokens", 80).put("outputTokens", 20),
            ),
        )
        val usage2 = (events2.single() as EngineEvent.UsageObserved).usage
        assertEquals(80L, usage2.lastInputTokens)
        assertNull(usage2.totalInputTokens)
    }

    @Test
    fun `adapter executes create, selectModel, follow with gap backfill, prompt, and terminal cleanly`() = runBlocking {
        var followStep = 0
        val transport = FakeDshTransport { method, params ->
            when (method) {
                "session/create" -> JSONObject().put("sessionId", "dsh-sess-42").put("seq", 0L)
                "session/selectModel" -> JSONObject().put("selected", true).put("model", params.optString("model"))
                "session/follow" -> when (followStep++) {
                    0 -> JSONObject().put("subscribed", true).put("snapshotSeq", 0L).put("events", JSONArray())
                    else -> JSONObject()
                        .put("subscribed", true)
                        .put("nextSeq", 3L)
                        .put(
                            "events",
                            JSONArray()
                                // Jump straight to seq=2,3 leaving seq=1 as a gap!
                                .put(JSONObject().put("seq", 2L).put("type", "text/delta").put("payload", JSONObject().put("delta", "world")))
                                .put(JSONObject().put("seq", 3L).put("type", "turn/end").put("payload", JSONObject().put("turnId", "t1").put("status", "completed"))),
                        )
                }
                "session/events" -> JSONObject()
                    .put("subscribed", true)
                    .put(
                        "events",
                        JSONArray()
                            .put(JSONObject().put("seq", 1L).put("type", "text/delta").put("payload", JSONObject().put("delta", "hello "))),
                    )
                "session/prompt" -> JSONObject().put("accepted", true).put("turnId", "t1")
                "session/get" -> JSONObject().put("sessionId", "dsh-sess-42").put("lastSeq", 3L)
                else -> error("Unexpected RPC $method")
            }
        }
        val adapter = DeepSeekHarnessAdapter(DshSessionClient(transportProvider = { transport }))
        val plan = TurnPlan(
            chatId = "chat-dsh",
            bindingId = com.kiyori.capability.engines.BindingId("bind-dsh"),
            revision = 1L,
            engine = EngineId.DEEPSEEK_HARNESS,
            runtime = RuntimeId.LOCAL_DSH_HOST,
            funding = FundingRef.HostAccount(RuntimeId.LOCAL_DSH_HOST, ConnectionId("c1"), 1L, "DSH"),
            modelId = "deepseek-reasoner",
            effortId = null,
            capabilityRevision = "dsh:1.0:7",
            workspaceGrantId = null,
            policyRevision = 1L,
            origin = com.kiyori.capability.engines.EntryOrigin.FOREGROUND_COMPOSER,
        )
        val session = adapter.open(plan, resume = null)
        val collected = mutableListOf<EngineEvent>()
        session.start(
            AdmittedRun(runId = RunId("run-dsh-1"), chatId = "chat-dsh", turnId = 1L, promptText = "hi", plan = plan),
            EngineEventSink { collected += it },
        )

        // Verify call sequence: NO `session/watch` fallback, explicit `session/selectModel` + `session/follow` + gap `session/events`
        val calledMethods = transport.calls.map { it.first }
        assertTrue("session/selectModel" in calledMethods)
        assertTrue("session/follow" in calledMethods)
        assertTrue("session/events" in calledMethods)
        assertTrue("session/watch" !in calledMethods)

        val text = collected.filterIsInstance<EngineEvent.TextDelta>().joinToString("") { it.delta }
        assertEquals("hello world", text)
        val terminal = collected.filterIsInstance<EngineEvent.Terminal>().single()
        assertEquals(EngineTerminalStatus.COMPLETED, terminal.status)

        // Journal-backed reconcile returns COMPLETED_RECONCILED with recovered text
        val reconciled = session.reconcile(RunId("run-dsh-1"))
        assertEquals(ReconcileStatus.COMPLETED_RECONCILED, reconciled.status)
        assertEquals("hello world", reconciled.finalText)
    }

    @Test
    fun `S14 X01 session capabilities fallback to session list must NOT claim sessionProtocolSupported`() {
        val probe = com.kiyori.platform.accounts.deepseek.evaluateDshSessionCapabilityProbe(
            hostPaired = true,
            accountSignedIn = true,
            hostEpoch = 5L,
            capabilitiesResult = Result.failure(IllegalStateException("DSH_REQUEST_FAILED")),
            sessionListFallbackResult = Result.success(JSONObject().put("sessions", JSONArray())),
        )
        assertTrue(probe.hostPaired)
        assertTrue(probe.hostReachable)
        assertTrue(probe.accountSignedIn)
        assertEquals(false, probe.sessionProtocolSupported)
        assertEquals(false, probe.sessionTransportVerified)
        assertEquals("SESSION_TRANSPORT_UNVERIFIED", probe.diagnosticCode)
    }

    @Test
    fun `X02 DshJournalCodec supports initial empty cursor -1 and records plus snapshot assistantRevision`() {
        val codec = DshJournalCodec()
        // Empty cursor -1 with first event at seq=0 has NO gap
        val snap0 = codec.decodeFollowPage(
            expectedSessionId = "s-init",
            sinceSeq = -1L,
            raw = JSONObject()
                .put("subscribed", true)
                .put("snapshot", JSONObject().put("seq", -1L).put("assistantRevision", 3L))
                .put("cursor", 0L)
                .put(
                    "records",
                    JSONArray().put(
                        JSONObject().put("seq", 0L).put("type", "text/delta").put("payload", JSONObject().put("delta", "A")),
                    ),
                ),
        )
        assertNull(snap0.gapRange)
        assertEquals(0L, snap0.nextSeq)
        assertEquals(3L, snap0.assistantRevision)

        // Empty cursor -1 with first event at seq=1 detects missing seq=0 gap!
        val snapGap = codec.decodeFollowPage(
            expectedSessionId = "s-gap0",
            sinceSeq = -1L,
            raw = JSONObject()
                .put("subscribed", true)
                .put(
                    "records",
                    JSONArray().put(
                        JSONObject().put("seq", 1L).put("type", "text/delta").put("payload", JSONObject().put("delta", "B")),
                    ),
                ),
        )
        assertEquals(0L until 1L, snapGap.gapRange)
    }
}
