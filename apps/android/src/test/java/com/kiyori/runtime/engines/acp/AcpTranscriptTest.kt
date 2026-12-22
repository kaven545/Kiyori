package com.kiyori.runtime.engines.acp

import com.kiyori.capability.engines.AdmittedRun
import com.kiyori.capability.engines.CloseReason
import com.kiyori.capability.engines.DecideOutcome
import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineEventSink
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.capability.engines.UserDecision
import com.kiyori.platform.engines.acp.AcpFrameTooLargeException
import com.kiyori.platform.engines.acp.AcpStdioTransport
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * P01-P04: Generic ACP v1 protocol & controlled test server verification:
 * - initialize v1 capability intersection (default NO phone fs/terminal)
 * - exact JSON-RPC ID type preservation (string vs int)
 * - unauthorized fs/write_text_file rejected with -32601
 * - session/request_permission strict optionId reply
 * - session/update projection & stopReason terminal settlement
 * - frame size cap enforcement
 */
class AcpTranscriptTest {

    @Test
    fun `full ACP v1 duplex transcript handles init, config option, permission, fs denial, and end_turn`() = runBlocking {
        // Two duplex pipes: client->server and server->client
        val clientOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientOut, 64 * 1024)
        val serverOut = PipedOutputStream()
        val clientIn = PipedInputStream(serverOut, 64 * 1024)

        val clientTransport = AcpStdioTransport(clientIn, clientOut)
        val serverTransport = AcpStdioTransport(serverIn, serverOut)

        val fsDeniedCode = CompletableDeferred<Int>()
        val permissionReplyIdTypeOk = CompletableDeferred<Boolean>()
        val permissionSelectedOption = CompletableDeferred<String>()

        // Controlled in-process ACP v1 test server
        val serverJob = launch(Dispatchers.IO) {
            try {
                while (true) {
                    val req = serverTransport.readMessage() ?: break
                    val method = req.optString("method")
                    val id = req.opt("id")
                    when (method) {
                        "initialize" -> {
                            // Verify client advertised NO fs/terminal
                            val caps = req.getJSONObject("params").getJSONObject("clientCapabilities")
                            assertFalse(caps.getJSONObject("fs").getBoolean("writeTextFile"))
                            assertFalse(caps.getBoolean("terminal"))
                            serverTransport.writeMessage(
                                JSONObject()
                                    .put("jsonrpc", "2.0")
                                    .put("id", id)
                                    .put(
                                        "result",
                                        JSONObject()
                                            .put("protocolVersion", 1)
                                            .put("agentCapabilities", JSONObject().put("loadSession", false))
                                            .put("agentInfo", JSONObject().put("name", "test-acp").put("version", "1.0")),
                                    ),
                            )
                        }
                        "session/new" -> {
                            serverTransport.writeMessage(
                                JSONObject()
                                    .put("jsonrpc", "2.0")
                                    .put("id", id)
                                    .put(
                                        "result",
                                        JSONObject()
                                            .put("sessionId", "acp-s1")
                                            .put(
                                                "configOptions",
                                                JSONArray().put(
                                                    JSONObject()
                                                        .put("id", "model")
                                                        .put("name", "Model")
                                                        .put("category", "model")
                                                        .put("currentValue", "default-m")
                                                        .put(
                                                            "options",
                                                            JSONArray().put(
                                                                JSONObject().put("value", "fast-m").put("name", "Fast Model"),
                                                            ),
                                                        ),
                                                ),
                                            ),
                                    ),
                            )
                        }
                        "session/set_config_option" -> {
                            serverTransport.writeMessage(
                                JSONObject()
                                    .put("jsonrpc", "2.0")
                                    .put("id", id)
                                    .put("result", JSONObject().put("configOptions", JSONArray())),
                            )
                        }
                        "session/prompt" -> {
                            // 1. Emit streaming message chunk
                            serverTransport.writeMessage(
                                JSONObject()
                                    .put("jsonrpc", "2.0")
                                    .put("method", "session/update")
                                    .put(
                                        "params",
                                        JSONObject()
                                            .put("sessionId", "acp-s1")
                                            .put(
                                                "update",
                                                JSONObject()
                                                    .put("sessionUpdate", "agent_message_chunk")
                                                    .put("content", JSONObject().put("type", "text").put("text", "Hello ACP!")),
                                            ),
                                    ),
                            )
                            // 2. Attempt unauthorized phone fs/write_text_file (string ID) -> MUST get -32601!
                            serverTransport.writeMessage(
                                JSONObject()
                                    .put("jsonrpc", "2.0")
                                    .put("id", "fs-req-1")
                                    .put("method", "fs/write_text_file")
                                    .put("params", JSONObject().put("path", "/etc/passwd")),
                            )
                            val fsReply = serverTransport.readMessage()!!
                            assertEquals("fs-req-1", fsReply.opt("id"))
                            fsDeniedCode.complete(fsReply.getJSONObject("error").getInt("code"))

                            // 3. Send permission request with STRING ID and wait for strict selected optionId
                            serverTransport.writeMessage(
                                JSONObject()
                                    .put("jsonrpc", "2.0")
                                    .put("id", "perm-str-99")
                                    .put("method", "session/request_permission")
                                    .put(
                                        "params",
                                        JSONObject()
                                            .put("sessionId", "acp-s1")
                                            .put("toolCall", JSONObject().put("toolCallId", "tc1").put("title", "Run tests"))
                                            .put(
                                                "options",
                                                JSONArray()
                                                    .put(JSONObject().put("optionId", "opt-allow").put("name", "Allow").put("kind", "allow_once"))
                                                    .put(JSONObject().put("optionId", "opt-deny").put("name", "Deny").put("kind", "reject_once")),
                                            ),
                                    ),
                            )
                            val permReply = serverTransport.readMessage()!!
                            permissionReplyIdTypeOk.complete(permReply.opt("id") is String && permReply.optString("id") == "perm-str-99")
                            val outcome = permReply.getJSONObject("result").getJSONObject("outcome")
                            permissionSelectedOption.complete(outcome.getString("optionId"))

                            // 4. Settle prompt with end_turn
                            serverTransport.writeMessage(
                                JSONObject()
                                    .put("jsonrpc", "2.0")
                                    .put("id", id)
                                    .put("result", JSONObject().put("stopReason", "end_turn")),
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }

        val adapter = AcpEngineAdapter(
            productionVisible = false,
            transportFactory = { clientTransport },
        )
        assertFalse("ACP must keep productionVisible=false by default", adapter.descriptor.productionVisible)

        val plan = TurnPlan(
            chatId = "chat-acp",
            bindingId = com.kiyori.capability.engines.BindingId("bind-acp"),
            revision = 1L,
            engine = EngineId("acp"),
            runtime = com.kiyori.capability.engines.RuntimeId("acp_stdio"),
            funding = FundingRef.ExistingConfig("local", "0", "local"),
            modelId = "fast-m",
            effortId = null,
            capabilityRevision = "acp:v1:1.0",
            workspaceGrantId = null,
            policyRevision = 1L,
            origin = com.kiyori.capability.engines.EntryOrigin.FOREGROUND_COMPOSER,
        )
        val session = adapter.open(plan, resume = null)
        val events = mutableListOf<EngineEvent>()
        val runJob = async {
            session.start(
                AdmittedRun(runId = RunId("acp-r1"), chatId = "chat-acp", turnId = 1L, promptText = "ping", plan = plan),
                EngineEventSink { ev ->
                    events += ev
                    if (ev is EngineEvent.ApprovalRequested) {
                        launch {
                            val outcome = session.decideConfirmed(ev.request, UserDecision.ACCEPT)
                            assertEquals(DecideOutcome.CONFIRMED, outcome)
                        }
                    }
                },
            )
        }

        runJob.await()
        assertEquals(-32601, fsDeniedCode.await())
        assertTrue(permissionReplyIdTypeOk.await())
        assertEquals("opt-allow", permissionSelectedOption.await())

        val streamed = events.filterIsInstance<EngineEvent.TextDelta>().joinToString("") { it.delta }
        assertEquals("Hello ACP!", streamed)
        val terminal = events.filterIsInstance<EngineEvent.Terminal>().single()
        assertEquals(EngineTerminalStatus.COMPLETED, terminal.status)

        session.close(CloseReason.USER_STOP)
        serverTransport.close()
        serverJob.cancel()
    }

    @Test
    fun `transport rejects oversized frames fail-closed`() {
        val hugeLine = ("{\"x\":\"" + "a".repeat(2048) + "\"}\n").toByteArray()
        val transport = AcpStdioTransport(
            input = ByteArrayInputStream(hugeLine),
            output = ByteArrayOutputStream(),
            maxFrameBytes = 1024,
        )
        try {
            transport.readMessage()
            fail("Expected AcpFrameTooLargeException")
        } catch (e: AcpFrameTooLargeException) {
            assertEquals(1024, e.limitBytes)
        }
    }
}
