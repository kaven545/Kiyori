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
}
