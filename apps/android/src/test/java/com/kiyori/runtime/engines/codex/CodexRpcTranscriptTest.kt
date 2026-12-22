package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.ReconcileStatus
import com.kiyori.capability.engines.RunId
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexRpcTranscriptTest {
    @Test
    fun `reduces duplicate Chinese deltas, calibrates item_completed without double append, and handles approvals`() {
        val reducer = CodexEventReducer(
            runId = RunId("run_1"),
            hostEpoch = 7L,
            expectedThreadId = "thr_1",
            policyRevision = 1L,
        )

        val started = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "turn/started",
                JSONObject("""{"threadId":"thr_1","turn":{"id":"trn_1","status":"inProgress"}}"""),
            ),
        )
        assertTrue(started.single() is EngineEvent.Started)

        reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "item/started",
                JSONObject("""{"threadId":"thr_1","turnId":"trn_1","item":{"id":"itm_1","type":"agentMessage"}}"""),
            ),
        )
        reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "item/agentMessage/delta",
                JSONObject("""{"threadId":"thr_1","turnId":"trn_1","itemId":"itm_1","delta":"收到"}"""),
            ),
        )
        reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "item/agentMessage/delta",
                JSONObject("""{"threadId":"thr_1","turnId":"trn_1","itemId":"itm_1","delta":"收到"}"""),
            ),
        )
        assertEquals("收到收到", reducer.assembledTextForItem("itm_1"))

        // item/completed calibrates exact snapshot without appending again.
        reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "item/completed",
                JSONObject("""{"threadId":"thr_1","turnId":"trn_1","item":{"id":"itm_1","type":"agentMessage","text":"收到收到"}}"""),
            ),
        )
        assertEquals("收到收到", reducer.assembledFinalMessage())

        // Cross-thread notification must be ignored.
        val foreign = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "item/agentMessage/delta",
                JSONObject("""{"threadId":"thr_OTHER","turnId":"trn_9","itemId":"itm_9","delta":"leak"}"""),
            ),
        )
        assertTrue(foreign.isEmpty())

        // Server approval request bound to hostEpoch & rpcId, cleared by serverRequest/resolved.
        val approval = reducer.reduceServerRequest(
            CodexInboundMessage.ServerRequest(
                idKey = "n:71",
                rawId = 71,
                method = "item/fileChange/requestApproval",
                params = JSONObject("""{"threadId":"thr_1","turnId":"trn_1","itemId":"itm_fc","reason":"Patch Prices.kt","availableDecisions":["accept","decline"]}"""),
            ),
        )
        assertEquals(7L, approval?.request?.hostEpoch)
        assertEquals("n:71", approval?.request?.rpcId)

        val cleared = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "serverRequest/resolved",
                JSONObject("""{"threadId":"thr_1","requestId":71}"""),
            ),
        )
        assertEquals("n:71", (cleared.single() as EngineEvent.ApprovalCleared).rpcId)

        val terminal = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "turn/completed",
                JSONObject("""{"threadId":"thr_1","turn":{"id":"trn_1","status":"completed"}}"""),
            ),
        )
        assertEquals(EngineTerminalStatus.COMPLETED, (terminal.single() as EngineEvent.Terminal).status)
    }

    @Test
    fun `handles split multi-byte UTF-8 JSONL frames and paginated recovery`() = runBlocking {
        val serverToClientIn = PipedInputStream()
        val serverToClientOut = PipedOutputStream(serverToClientIn)
        val clientToServerIn = PipedInputStream()
        val clientToServerOut = PipedOutputStream(clientToServerIn)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val receivedNotif = CompletableDeferred<String>()

        val peer = CodexRpcPeer(
            hostEpoch = 9L,
            input = serverToClientIn,
            output = clientToServerOut,
            scope = scope,
            onNotification = { notif ->
                if (notif.method == "item/agentMessage/delta") {
                    receivedNotif.complete(notif.params.getString("delta"))
                }
            },
            onServerRequest = {},
            onDisconnected = {},
        )
        peer.start()

        // Fake app-server responding to paginated thread/turns/list & thread/items/list.
        val responder = launch(Dispatchers.IO) {
            clientToServerIn.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val req = JSONObject(line)
                    val id = req.getLong("id")
                    when (req.getString("method")) {
                        "thread/turns/list" -> {
                            val cursor = req.getJSONObject("params").optString("cursor")
                            val resp = if (cursor.isEmpty()) {
                                JSONObject("""{"id":$id,"result":{"turns":[{"id":"trn_old","status":"completed"}],"nextCursor":"page2"}}""")
                            } else {
                                JSONObject("""{"id":$id,"result":{"turns":[{"id":"trn_target","status":"completed"}]}}""")
                            }
                            serverToClientOut.write((resp.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
                            serverToClientOut.flush()
                        }
                        "thread/items/list" -> {
                            val resp = JSONObject("""{"id":$id,"result":{"items":[{"id":"itm_final","type":"agentMessage","text":"薄荷 42"}]}}""")
                            serverToClientOut.write((resp.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
                            serverToClientOut.flush()
                        }
                    }
                }
            }
        }

        // Write a UTF-8 Chinese notification split across 1-byte chunks to prove byte-buffered framing.
        val notifBytes = """{"method":"item/agentMessage/delta","params":{"delta":"薄荷 42"}}"""
            .plus("\n")
            .toByteArray(StandardCharsets.UTF_8)
        for (b in notifBytes) {
            serverToClientOut.write(byteArrayOf(b))
            serverToClientOut.flush()
        }
        assertEquals("薄荷 42", receivedNotif.await())

        val reconciled = CodexRecovery.reconcileTurn(
            peer = peer,
            runId = RunId("run_rec"),
            threadId = "thr_rec",
            knownRemoteTurnId = "trn_target",
        )
        assertEquals(ReconcileStatus.COMPLETED_RECONCILED, reconciled.status)
        assertEquals("薄荷 42", reconciled.finalText)

        peer.close()
        responder.cancel()
        scope.cancel()
    }

    @Test
    fun `parses full Long token usage with context window and deduplicates v2 contextCompaction with legacy notification`() {
        val reducer = CodexEventReducer(
            runId = RunId("run_usage"),
            hostEpoch = 1L,
            expectedThreadId = "thr_u",
            policyRevision = 1L,
        )
        reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "turn/started",
                JSONObject("""{"threadId":"thr_u","turn":{"id":"trn_u","status":"inProgress"}}"""),
            ),
        )
        val hugeTotal = 3_000_000_000L
        val usageEvents = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "thread/tokenUsage/updated",
                JSONObject(
                    """{
                        "threadId":"thr_u",
                        "turnId":"trn_u",
                        "tokenUsage":{
                            "total":{"totalTokens":$hugeTotal,"inputTokens":2500000000,"cachedInputTokens":1200000000,"outputTokens":500000000,"reasoningOutputTokens":100000000},
                            "last":{"totalTokens":64000,"inputTokens":50000,"cachedInputTokens":30000,"outputTokens":14000,"reasoningOutputTokens":4000},
                            "modelContextWindow":200000
                        }
                    }""",
                ),
            ),
        )
        val usage = (usageEvents.single() as EngineEvent.UsageObserved).usage
        assertEquals(hugeTotal, usage.totalTokens)
        assertEquals(200_000L, usage.modelContextWindow)
        assertEquals(64_000L, usage.effectiveLastContextTokens)
        assertEquals(4_000L, usage.lastReasoningOutputTokens)

        // Canonical v2 contextCompaction emits ContextCompacted(AUTO); immediate legacy thread/compacted is deduplicated.
        val compactItem = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "item/completed",
                JSONObject("""{"threadId":"thr_u","item":{"id":"cmp_1","type":"contextCompaction","status":"completed"}}"""),
            ),
        )
        assertEquals(2, compactItem.size)
        val compacted = compactItem[1] as EngineEvent.ContextCompacted
        assertEquals(com.kiyori.capability.engines.EngineCompactionOrigin.AUTO, compacted.origin)

        val dupLegacy = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "thread/compacted",
                JSONObject("""{"threadId":"thr_u","summary":"compacted"}"""),
            ),
        )
        assertTrue(dupLegacy.isEmpty())
    }

    @Test
    fun `compaction coordinator enforces per-binding exclusivity and tracks unverified state`() = runBlocking {
        val coordinator = CodexCompactionCoordinator()
        assertTrue(
            coordinator.canCompact(
                chatId = "chat_1",
                hasBoundThread = true,
                hasValidGrantAndRuntime = true,
                isGeneratingOrQueued = false,
                hasPendingApproval = false,
            ),
        )
        assertFalse(
            coordinator.canCompact(
                chatId = "chat_1",
                hasBoundThread = true,
                hasValidGrantAndRuntime = true,
                isGeneratingOrQueued = true,
                hasPendingApproval = false,
            ),
        )
        val rec = coordinator.requestManualCompaction(
            chatId = "chat_1",
            bindingId = com.kiyori.capability.engines.BindingId("bind_1"),
            usageBefore = null,
            execute = { _, onPhase ->
                onPhase(CompactionPhase.REQUESTING, "已提交")
                onPhase(CompactionPhase.COMPACTING, "压缩中")
                CompactionTransportOutcome.Unverified("TIMEOUT", "等待超时")
            },
        )
        assertEquals(CompactionPhase.UNVERIFIED, rec.phase)
        assertEquals(CompactionPhase.UNVERIFIED, coordinator.currentRecord("chat_1")?.phase)
    }
}
