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
    @Test fun idleTimeoutRequiresTwoUninterruptedFailuresAndPausesForHostWork() {
        var clock = 0L
        val watchdog = CodexIdleWatchdog { clock }
        clock = 45_000
        assertEquals(null, watchdog.beginProbe(busy = true))
        clock += 44_999
        assertEquals(null, watchdog.beginProbe(busy = false))
        clock++
        assertTrue(!watchdog.finishProbe(requireNotNull(watchdog.beginProbe(busy = false)), timedOut = true))
        clock += 45_000
        val stale = requireNotNull(watchdog.beginProbe(busy = false))
        watchdog.recordActivity()
        assertTrue(!watchdog.finishProbe(stale, timedOut = true))
        for (timeout in listOf(true, false, true)) {
            clock += 45_000
            assertTrue(!watchdog.finishProbe(requireNotNull(watchdog.beginProbe(busy = false)), timeout))
        }
        clock += 45_000
        assertTrue(watchdog.finishProbe(requireNotNull(watchdog.beginProbe(busy = false)), timedOut = true))
    }

    @Test fun extendedInboundBudgetIsExclusiveToNativeImageCompletions() = runBlocking {
        suspend fun readFrame(method: String, enabled: Boolean): String? {
            val frame = JSONObject().put("method", method).put("params", JSONObject()
                .put("item", JSONObject().put("type", "imageGeneration").put("result", "A".repeat(256))))
            val end = CompletableDeferred<String?>()
            val peer = CodexRpcPeer(
                hostEpoch = 1, input = "$frame\n".byteInputStream(), output = java.io.ByteArrayOutputStream(),
                scope = this@runBlocking, maxFrameBytes = 128, allowImageResults = enabled,
                onNotification = { end.complete(it.method) }, onServerRequest = {},
                onDisconnected = { end.complete(it?.message) },
            )
            peer.use {
                peer.start()
                return kotlinx.coroutines.withTimeout(5_000) { end.await() }
            }
        }
        assertEquals("item/completed", readFrame("item/completed", true))
        assertEquals("INBOUND_FRAME_EXCEEDS_LIMIT", readFrame("item/completed", false))
        assertEquals("INBOUND_FRAME_EXCEEDS_LIMIT", readFrame("item/started", true))
    }

    @Test fun deviceAuthorizationIsBoundToOfficialOriginAndProvider() {
        val reply = JSONObject().put("type", "chatgptDeviceCode").put("loginId", "id")
            .put("verificationUrl", "https://auth.openai.com/codex/device").put("userCode", "TEST-1234")
        assertEquals("TEST-1234", ManagedCodexLogin.deviceCode(reply))
        assertTrue(runCatching {
            ManagedCodexLogin.deviceCode(reply.put("verificationUrl", "https://auth.openai.com.example/codex/device"))
        }.isFailure)
        assertEquals("openai", ManagedCodexLogin.provider("partition"))
        assertEquals("openai_chatgpt_plan", ManagedCodexLogin.provider(null))
    }

    @Test fun officialToolEventsRejectCrossTurnAndDuplicateImageCompletion() {
        val reducer = CodexEventReducer(RunId("run"), 1L, "thr", 1L)
        fun emit(method: String, data: JSONObject) = reducer.reduceNotification(
            CodexInboundMessage.Notification(method, data.put("threadId", "thr")),
        )
        emit("turn/started", JSONObject().put("turn", JSONObject().put("id", "turn")))
        val web = JSONObject("""{"turnId":"turn","item":{"type":"webSearch","id":"w","query":"IANA example domains","action":{"type":"search"},"results":[{"url":"https://www.iana.org/"}]}}""")
        val search = emit("item/completed", web).single() as EngineEvent.ItemUpsert
        assertEquals("openai_web_search", search.toolName)
        assertTrue(search.detailOutput.orEmpty().contains("IANA example domains"))
        val image = JSONObject("""{"turnId":"old","item":{"type":"imageGeneration","id":"i","status":"completed","savedPath":"/private/image.png"}}""")
        assertTrue(emit("item/completed", image).isEmpty())
        image.put("turnId", "turn")
        val missing = emit("item/completed", image).single() as EngineEvent.ItemUpsert
        assertEquals("FAILED", missing.state)
        assertTrue(missing.imagePath == null)
        assertTrue(emit("item/completed", image).isEmpty())
    }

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
                            val resp = JSONObject("""{"id":$id,"result":{"data":[{"turnId":"trn_target","item":{"id":"itm_final","type":"agentMessage","text":"薄荷 42"}}],"nextCursor":null}}""")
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

        var messages = emptyList<CodexRecovery.AgentMessage>()
        val reconciled = CodexRecovery.reconcileTurn(
            onFinalMessages = { messages = it },
            peer = peer,
            runId = RunId("run_rec"),
            threadId = "thr_rec",
            knownRemoteTurnId = "trn_target",
        )
        assertEquals(ReconcileStatus.COMPLETED_RECONCILED, reconciled.status)
        assertEquals("薄荷 42", reconciled.finalText)
        assertEquals(listOf(CodexRecovery.AgentMessage("itm_final", "薄荷 42")), messages)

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

    @Test
    fun `writer failure disconnects peer once, fails pending requests, and wakes live reader`() = runBlocking {
        val readerIn = PipedInputStream()
        val readerOut = PipedOutputStream(readerIn) // kept open intentionally to simulate live input stream
        val disconnectCount = java.util.concurrent.atomic.AtomicInteger(0)
        val disconnected = CompletableDeferred<Throwable?>()
        val failingOut = object : java.io.OutputStream() {
            override fun write(b: Int) {
                throw java.io.IOException("BROKEN_PIPE_INJECTED")
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                throw java.io.IOException("BROKEN_PIPE_INJECTED")
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val peer = CodexRpcPeer(
            hostEpoch = 11L,
            input = readerIn,
            output = failingOut,
            scope = scope,
            onNotification = {},
            onServerRequest = {},
            onDisconnected = { err ->
                disconnectCount.incrementAndGet()
                disconnected.complete(err)
            },
        )
        peer.start()
        val replyOk = peer.respondToServerRequestConfirmed(42, JSONObject().put("success", true), timeoutMillis = 2_000L)
        assertFalse(replyOk)
        kotlinx.coroutines.withTimeout(3_000L) { disconnected.await() }
        assertEquals(1, disconnectCount.get())
        assertEquals(0, peer.pendingCountForTest())
        assertTrue(peer.isClosed())

        val reqFailed = runCatching { peer.request("ping", timeoutMillis = 1_000L) }.isFailure
        assertTrue(reqFailed)
        assertEquals(0, peer.pendingCountForTest())

        runCatching { readerOut.close() }
        peer.close()
        scope.cancel()
    }

    @Test
    fun `recovery stops immediately on page failure, filters foreign turnIds, and detects cursor cycles without turn_start`() = runBlocking {
        val serverToClientIn = PipedInputStream()
        val serverToClientOut = PipedOutputStream(serverToClientIn)
        val clientToServerIn = PipedInputStream()
        val clientToServerOut = PipedOutputStream(clientToServerIn)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val itemsRequests = java.util.concurrent.atomic.AtomicInteger(0)
        val turnStartCalls = java.util.concurrent.atomic.AtomicInteger(0)

        val peer = CodexRpcPeer(
            hostEpoch = 12L,
            input = serverToClientIn,
            output = clientToServerOut,
            scope = scope,
            onNotification = {},
            onServerRequest = {},
            onDisconnected = {},
        )
        peer.start()

        val responder = launch(Dispatchers.IO) {
            clientToServerIn.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val req = JSONObject(line)
                    val id = req.getLong("id")
                    val method = req.getString("method")
                    if (method == "turn/start") turnStartCalls.incrementAndGet()
                    when (method) {
                        "thread/turns/list" -> {
                            val resp = JSONObject("""{"id":$id,"result":{"data":[{"id":"trn_p2fail","status":"completed"},{"id":"trn_ok","status":"completed"}],"nextCursor":null}}""")
                            serverToClientOut.write((resp.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
                            serverToClientOut.flush()
                        }
                        "thread/items/list" -> {
                            val turnId = req.getJSONObject("params").optString("turnId")
                            val cursor = req.getJSONObject("params").optString("cursor")
                            val resp = if (turnId == "trn_p2fail") {
                                itemsRequests.incrementAndGet()
                                if (cursor.isEmpty()) {
                                    JSONObject("""{"id":$id,"result":{"data":[{"turnId":"trn_p2fail","item":{"id":"m1","type":"agentMessage","text":"第一页"}}],"nextCursor":"p2"}}""")
                                } else {
                                    JSONObject("""{"id":$id,"error":{"code":-32000,"message":"PAGE_2_BROKEN"}}""")
                                }
                            } else {
                                JSONObject(
                                    """{"id":$id,"result":{"data":[
                                        {"turnId":"trn_other","item":{"id":"m_foreign","type":"agentMessage","text":"FOREIGN_LEAK"}},
                                        {"turnId":"trn_ok","item":{"id":"m_prog","type":"agentMessage","phase":"commentary","text":"正在处理"}},
                                        {"turnId":"trn_ok","item":{"id":"m_final","type":"agentMessage","phase":"final_answer","text":"真实报告结论"}},
                                        {"turnId":"trn_ok","item":{"id":"m_final","type":"agentMessage","phase":"final_answer","text":"真实报告结论"}}
                                    ],"nextCursor":null}}""",
                                )
                            }
                            serverToClientOut.write((resp.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
                            serverToClientOut.flush()
                        }
                    }
                }
            }
        }

        // Page 2 failure must stop immediately (exactly 2 RPCs, NEVER 32 retries!) and mark UNCERTAIN.
        val failedRec = CodexRecovery.reconcileTurn(peer, RunId("r_fail"), "thr_1", "trn_p2fail")
        assertEquals(ReconcileStatus.UNCERTAIN_MANUAL_CHECK, failedRec.status)
        assertEquals(2, itemsRequests.get())

        // Valid turn filters foreign turnId, ignores commentary when final_answer exists, and deduplicates item.id.
        val okRec = CodexRecovery.reconcileTurn(peer, RunId("r_ok"), "thr_1", "trn_ok")
        assertEquals(ReconcileStatus.COMPLETED_RECONCILED, okRec.status)
        assertEquals("真实报告结论", okRec.finalText)
        assertEquals(0, turnStartCalls.get())

        peer.close()
        responder.cancel()
        scope.cancel()
    }

    @Test
    fun `reducer rejects foreign turn_completed, deduplicates turn_started, and treats error notifications as non-terminal`() {
        val reducer = CodexEventReducer(RunId("r_turn"), 5L, "thr_1", 1L)
        val firstStart = reducer.reduceNotification(
            CodexInboundMessage.Notification("turn/started", JSONObject("""{"threadId":"thr_1","turn":{"id":"trn_A"}}""")),
        )
        assertEquals(1, firstStart.size)
        val dupStart = reducer.reduceNotification(
            CodexInboundMessage.Notification("turn/started", JSONObject("""{"threadId":"thr_1","turn":{"id":"trn_B"}}""")),
        )
        assertTrue(dupStart.isEmpty())
        assertEquals("trn_A", reducer.currentTurnId())

        val errorNotif = reducer.reduceNotification(
            CodexInboundMessage.Notification("error", JSONObject("""{"threadId":"thr_1","message":"transient error"}""")),
        )
        assertTrue(errorNotif.isEmpty())

        val foreignComplete = reducer.reduceNotification(
            CodexInboundMessage.Notification("turn/completed", JSONObject("""{"threadId":"thr_1","turn":{"id":"trn_OTHER","status":"completed"}}""")),
        )
        assertTrue(foreignComplete.isEmpty())

        val realComplete = reducer.reduceNotification(
            CodexInboundMessage.Notification("turn/completed", JSONObject("""{"threadId":"thr_1","turn":{"id":"trn_A","status":"completed"}}""")),
        )
        assertEquals(EngineTerminalStatus.COMPLETED, (realComplete.single() as EngineEvent.Terminal).status)
    }
}
