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

    @Test
    fun `S15 P07 ACP permission request with only allow_always refuses ACCEPT and never grants persistent permission`() = runBlocking {
        val clientOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientOut, 64 * 1024)
        val serverOut = PipedOutputStream()
        val clientIn = PipedInputStream(serverOut, 64 * 1024)

        val clientTransport = AcpStdioTransport(clientIn, clientOut)
        val serverTransport = AcpStdioTransport(serverIn, serverOut)
        val receivedPermReply = CompletableDeferred<String>()

        val serverJob = launch(Dispatchers.IO) {
            try {
                while (true) {
                    val req = serverTransport.readMessage() ?: break
                    val method = req.optString("method")
                    val id = req.opt("id")
                    when (method) {
                        "initialize" -> serverTransport.writeMessage(
                            JSONObject().put("jsonrpc", "2.0").put("id", id)
                                .put(
                                    "result",
                                    JSONObject()
                                        .put("protocolVersion", 1)
                                        .put("agentCapabilities", JSONObject().put("loadSession", false))
                                        .put("agentInfo", JSONObject().put("name", "test-acp").put("version", "1.0")),
                                ),
                        )
                        "session/new" -> serverTransport.writeMessage(
                            JSONObject().put("jsonrpc", "2.0").put("id", id)
                                .put("result", JSONObject().put("sessionId", "acp-s2").put("configOptions", JSONArray())),
                        )
                        "session/prompt" -> {
                            serverTransport.writeMessage(
                                JSONObject().put("jsonrpc", "2.0").put("id", "perm-always-only")
                                    .put("method", "session/request_permission")
                                    .put(
                                        "params",
                                        JSONObject()
                                            .put("sessionId", "acp-s2")
                                            .put("toolCall", JSONObject().put("toolCallId", "tc2").put("title", "Shell"))
                                            .put(
                                                "options",
                                                JSONArray()
                                                    // ONLY allow_always and reject_once — NO allow_once!
                                                    .put(JSONObject().put("optionId", "opt-always").put("kind", "allow_always"))
                                                    .put(JSONObject().put("optionId", "opt-deny").put("kind", "reject_once")),
                                            ),
                                    ),
                            )
                            val permReply = serverTransport.readMessage()!!
                            receivedPermReply.complete(permReply.toString())
                            serverTransport.writeMessage(
                                JSONObject().put("jsonrpc", "2.0").put("id", id)
                                    .put("result", JSONObject().put("stopReason", "max_tokens")),
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }

        val adapter = AcpEngineAdapter(productionVisible = false, transportFactory = { clientTransport })
        val plan = TurnPlan(
            chatId = "chat-acp-2",
            bindingId = com.kiyori.capability.engines.BindingId("bind-acp-2"),
            revision = 1L,
            engine = EngineId("acp"),
            runtime = com.kiyori.capability.engines.RuntimeId("acp_stdio"),
            funding = FundingRef.ExistingConfig("local", "0", "local"),
            modelId = "",
            effortId = null,
            capabilityRevision = "acp:v1:1.0",
            workspaceGrantId = null,
            policyRevision = 1L,
            origin = com.kiyori.capability.engines.EntryOrigin.FOREGROUND_COMPOSER,
        )
        val session = adapter.open(plan, resume = null)
        val events = mutableListOf<EngineEvent>()
        val advertisedAccept = CompletableDeferred<Boolean>()
        val acceptOutcome = CompletableDeferred<DecideOutcome>()

        try {
            kotlinx.coroutines.withTimeout(10_000) {
                val runJob = async {
                    session.start(
                        AdmittedRun(RunId("acp-r2"), "chat-acp-2", 1L, "hi", plan),
                        EngineEventSink { ev ->
                            events += ev
                            if (ev is EngineEvent.ApprovalRequested) {
                                advertisedAccept.complete("accept" in ev.request.availableDecisions)
                                launch {
                                    // Even if caller forces ACCEPT when only allow_always exists, adapter MUST
                                    // fail-closed to cancelled outcome and NEVER grant allow_always (S15 / P07)!
                                    val tryAccept = session.decideConfirmed(ev.request, UserDecision.ACCEPT)
                                    acceptOutcome.complete(tryAccept)
                                }
                            }
                        },
                    )
                }
                runJob.await()

                assertFalse("Must NOT advertise accept when only allow_always exists", advertisedAccept.await())
                assertEquals(DecideOutcome.CONFIRMED, acceptOutcome.await())
                val replyJson = receivedPermReply.await()
                assertFalse("Must NEVER select allow_always optionId", replyJson.contains("opt-always"))
                assertTrue("Must send cancelled outcome instead of allow_always", replyJson.contains("cancelled"))

                // X03: max_tokens must preserve distinct errorCode + incomplete-reply message
                val terminal = events.filterIsInstance<EngineEvent.Terminal>().single()
                assertEquals(EngineTerminalStatus.COMPLETED, terminal.status)
                assertEquals("ACP_MAX_TOKENS", terminal.errorCode)
                assertTrue(terminal.safeMessage.orEmpty().contains("未完成"))
            }
        } finally {
            session.close(CloseReason.USER_STOP)
            serverTransport.close()
            serverJob.cancel()
        }
    }

    @Test
    fun `missing kind and duplicate optionIds in permission request are rejected fail-closed`() {
        val req = com.kiyori.platform.engines.acp.AcpIncomingRequest(
            id = com.kiyori.platform.engines.acp.AcpRpcId.StringId("perm-malformed"),
            method = "session/request_permission",
            params = JSONObject()
                .put("sessionId", "s-1")
                .put(
                    "options",
                    JSONArray()
                        // Missing kind MUST NOT default to allow_once!
                        .put(JSONObject().put("optionId", "opt-blank-kind").put("name", "Blank Kind"))
                        // Duplicate optionId MUST be dropped!
                        .put(JSONObject().put("optionId", "opt-dup").put("kind", "allow_once"))
                        .put(JSONObject().put("optionId", "opt-dup").put("kind", "reject_once"))
                        // Valid reject_once remains
                        .put(JSONObject().put("optionId", "opt-reject").put("kind", "reject_once")),
                ),
        )
        val parsed = com.kiyori.platform.engines.acp.AcpSessionClient.parsePermissionRequest(req)
        assertEquals(1, parsed.options.size)
        assertEquals("opt-reject", parsed.options.single().optionId)
        assertEquals("reject_once", parsed.options.single().kind)
    }

    @Test
    fun `parseConfigOptions handles ACP v1 grouped options and preserves order and group labels`() {
        val raw = JSONArray().put(
            JSONObject()
                .put("id", "model")
                .put("name", "Model")
                .put("category", "model")
                .put("currentValue", "m-pro")
                .put(
                    "options",
                    JSONArray()
                        .put(
                            JSONObject()
                                .put("group", "recommended")
                                .put("name", "推荐")
                                .put(
                                    "options",
                                    JSONArray()
                                        .put(JSONObject().put("value", "m-pro").put("name", "Model Pro"))
                                        .put(JSONObject().put("value", "m-flash").put("name", "Model Flash")),
                                ),
                        )
                        .put(JSONObject().put("value", "m-lite").put("name", "Model Lite")),
                ),
        )
        val parsed = com.kiyori.platform.engines.acp.AcpSessionClient.parseConfigOptions(raw)
        assertEquals(1, parsed.size)
        val opts = parsed.single().options
        assertEquals(listOf("m-pro", "m-flash", "m-lite"), opts.map { it.value })
        assertEquals(listOf("推荐", "推荐", null), opts.map { it.groupName })
    }

    @Test
    fun `R01 session load isolates 50 replayed historical updates and emits only new turn output`() = runBlocking {
        val clientOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientOut, 128 * 1024)
        val serverOut = PipedOutputStream()
        val clientIn = PipedInputStream(serverOut, 128 * 1024)
        val clientTransport = AcpStdioTransport(clientIn, clientOut)
        val serverTransport = AcpStdioTransport(serverIn, serverOut)
        val replayPermCancelled = CompletableDeferred<Boolean>()

        val serverJob = launch(Dispatchers.IO) {
            try {
                while (true) {
                    val req = serverTransport.readMessage() ?: break
                    val method = req.optString("method")
                    val id = req.opt("id")
                    when (method) {
                        "initialize" -> serverTransport.writeMessage(
                            JSONObject().put("jsonrpc", "2.0").put("id", id).put(
                                "result",
                                JSONObject()
                                    .put("protocolVersion", 1)
                                    .put("agentCapabilities", JSONObject().put("loadSession", true))
                                    .put("agentInfo", JSONObject().put("name", "antigravity").put("version", "1.6.3")),
                            ),
                        )
                        "session/load" -> {
                            // Replay 50 historical messages + an old permission request BEFORE responding to session/load!
                            repeat(50) { idx ->
                                serverTransport.writeMessage(
                                    JSONObject().put("jsonrpc", "2.0").put("method", "session/update").put(
                                        "params",
                                        JSONObject().put("sessionId", "s-existing").put(
                                            "update",
                                            JSONObject()
                                                .put("sessionUpdate", "agent_message_chunk")
                                                .put("content", JSONObject().put("type", "text").put("text", "OLD_TURN_$idx ")),
                                        ),
                                    ),
                                )
                            }
                            serverTransport.writeMessage(
                                JSONObject().put("jsonrpc", "2.0").put("id", "old-perm").put("method", "session/request_permission")
                                    .put("params", JSONObject().put("sessionId", "s-existing").put("options", JSONArray())),
                            )
                            val permReply = serverTransport.readMessage()!!
                            replayPermCancelled.complete(permReply.toString().contains("cancelled"))
                            serverTransport.writeMessage(
                                JSONObject().put("jsonrpc", "2.0").put("id", id).put(
                                    "result",
                                    JSONObject().put("sessionId", "s-existing").put(
                                        "configOptions",
                                        JSONArray().put(
                                            JSONObject().put("id", "model").put("category", "model").put("currentValue", "m-1")
                                                .put("options", JSONArray().put(JSONObject().put("value", "m-1").put("name", "M1"))),
                                        ),
                                    ),
                                ),
                            )
                        }
                        "session/prompt" -> {
                            serverTransport.writeMessage(
                                JSONObject().put("jsonrpc", "2.0").put("method", "session/update").put(
                                    "params",
                                    JSONObject().put("sessionId", "s-existing").put(
                                        "update",
                                        JSONObject()
                                            .put("sessionUpdate", "agent_message_chunk")
                                            .put("content", JSONObject().put("type", "text").put("text", "NEW_TURN_ONLY")),
                                    ),
                                ),
                            )
                            serverTransport.writeMessage(
                                JSONObject().put("jsonrpc", "2.0").put("id", id)
                                    .put("result", JSONObject().put("stopReason", "end_turn")),
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }

        val plan = TurnPlan(
            chatId = "chat-replay",
            bindingId = com.kiyori.capability.engines.BindingId("bind-replay"),
            revision = 1L,
            engine = EngineId.ANTIGRAVITY,
            runtime = com.kiyori.capability.engines.RuntimeId.ACP_ANTIGRAVITY,
            funding = FundingRef.HostAccount(
                com.kiyori.capability.engines.RuntimeId.ACP_ANTIGRAVITY,
                com.kiyori.capability.accounts.ConnectionId("reg-1"),
                1L,
                "Antigravity",
            ),
            modelId = "m-1",
            effortId = null,
            capabilityRevision = "v1",
            workspaceGrantId = null,
            policyRevision = 1L,
            origin = com.kiyori.capability.engines.EntryOrigin.FOREGROUND_COMPOSER,
        )
        val session = LiveAcpSession(
            transport = clientTransport,
            plan = plan,
            resumeRef = com.kiyori.capability.engines.ResumeRef("s-existing", null),
            clientVersion = "0.1.0",
            runtimeId = com.kiyori.capability.engines.RuntimeId.ACP_ANTIGRAVITY,
            hostEpoch = 42L,
            allowInteractivePermissions = false,
        )
        val events = mutableListOf<EngineEvent>()
        try {
            kotlinx.coroutines.withTimeout(10_000) {
                session.start(
                    AdmittedRun(RunId("r-replay"), "chat-replay", 2L, "follow up", plan),
                    EngineEventSink { events += it },
                )
            }
            assertTrue("Replayed permission request MUST be cancelled", replayPermCancelled.await())
            assertEquals(50, session.observedReplayUpdateCount())
            val text = events.filterIsInstance<EngineEvent.TextDelta>().joinToString("") { it.delta }
            assertEquals("NEW_TURN_ONLY", text)
            assertTrue("No interactive approval may leak from replay", events.filterIsInstance<EngineEvent.ApprovalRequested>().isEmpty())
            val started = events.filterIsInstance<EngineEvent.Started>().single()
            assertEquals("m-1", started.confirmedModelId)
            assertEquals("", started.remoteTurnId)
            assertEquals(42L, started.hostEpoch)
        } finally {
            session.close(CloseReason.USER_STOP)
            serverTransport.close()
            serverJob.cancel()
        }
    }

    @Test
    fun `M01 strict model verification aborts before prompt with zero prompt calls when model mismatches`() = runBlocking {
        val clientOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientOut, 64 * 1024)
        val serverOut = PipedOutputStream()
        val clientIn = PipedInputStream(serverOut, 64 * 1024)
        val clientTransport = AcpStdioTransport(clientIn, clientOut)
        val serverTransport = AcpStdioTransport(serverIn, serverOut)
        var promptCalls = 0

        val serverJob = launch(Dispatchers.IO) {
            try {
                while (true) {
                    val req = serverTransport.readMessage() ?: break
                    val method = req.optString("method")
                    val id = req.opt("id")
                    when (method) {
                        "initialize" -> serverTransport.writeMessage(
                            JSONObject().put("jsonrpc", "2.0").put("id", id).put(
                                "result",
                                JSONObject()
                                    .put("protocolVersion", 1)
                                    .put("agentCapabilities", JSONObject().put("loadSession", false)),
                            ),
                        )
                        "session/new" -> serverTransport.writeMessage(
                            JSONObject().put("jsonrpc", "2.0").put("id", id).put(
                                "result",
                                JSONObject().put("sessionId", "s-mismatch").put(
                                    "configOptions",
                                    JSONArray().put(
                                        JSONObject().put("id", "model").put("category", "model").put("currentValue", "m-default")
                                            .put(
                                                "options",
                                                JSONArray()
                                                    .put(JSONObject().put("value", "m-default").put("name", "Default"))
                                                    .put(JSONObject().put("value", "m-wanted").put("name", "Wanted")),
                                            ),
                                    ),
                                ),
                            ),
                        )
                        "session/set_config_option" -> {
                            // Server silently ignores switch and returns m-default instead of m-wanted!
                            serverTransport.writeMessage(
                                JSONObject().put("jsonrpc", "2.0").put("id", id).put(
                                    "result",
                                    JSONObject().put(
                                        "configOptions",
                                        JSONArray().put(
                                            JSONObject().put("id", "model").put("category", "model").put("currentValue", "m-default")
                                                .put("options", JSONArray().put(JSONObject().put("value", "m-default").put("name", "Default"))),
                                        ),
                                    ),
                                ),
                            )
                        }
                        "session/prompt" -> {
                            promptCalls++
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }

        val plan = TurnPlan(
            chatId = "chat-mismatch",
            bindingId = com.kiyori.capability.engines.BindingId("bind-mm"),
            revision = 1L,
            engine = EngineId.ANTIGRAVITY,
            runtime = com.kiyori.capability.engines.RuntimeId.ACP_ANTIGRAVITY,
            funding = FundingRef.HostAccount(
                com.kiyori.capability.engines.RuntimeId.ACP_ANTIGRAVITY,
                com.kiyori.capability.accounts.ConnectionId("reg-1"),
                1L,
                "Antigravity",
            ),
            modelId = "m-wanted",
            effortId = null,
            capabilityRevision = "v1",
            workspaceGrantId = null,
            policyRevision = 1L,
            origin = com.kiyori.capability.engines.EntryOrigin.FOREGROUND_COMPOSER,
        )
        val session = LiveAcpSession(
            transport = clientTransport,
            plan = plan,
            resumeRef = null,
            clientVersion = "0.1.0",
            runtimeId = com.kiyori.capability.engines.RuntimeId.ACP_ANTIGRAVITY,
            strictModelVerification = true,
        )
        val events = mutableListOf<EngineEvent>()
        try {
            kotlinx.coroutines.withTimeout(10_000) {
                session.start(
                    AdmittedRun(RunId("r-mm"), "chat-mismatch", 1L, "hello", plan),
                    EngineEventSink { events += it },
                )
            }
            assertEquals("Must NEVER send session/prompt after model mismatch", 0, promptCalls)
            val terminal = events.filterIsInstance<EngineEvent.Terminal>().single()
            assertEquals(EngineTerminalStatus.FAILED, terminal.status)
            assertEquals("ACP_MODEL_MISMATCH", terminal.errorCode)
        } finally {
            session.close(CloseReason.USER_STOP)
            serverTransport.close()
            serverJob.cancel()
        }
    }
}
