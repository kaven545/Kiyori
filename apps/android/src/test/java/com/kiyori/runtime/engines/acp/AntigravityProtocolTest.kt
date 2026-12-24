package com.kiyori.runtime.engines.acp

import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.capability.engines.*
import com.kiyori.engine.ipc.antigravity.*
import com.kiyori.integration.ai.engines.AntigravityConnectionPlugin
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.platform.engines.acp.AcpStdioTransport
import com.kiyori.platform.engines.acp.AcpConnection
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AntigravityProtocolTest {
    private val source = FundingRef.HostAccount(RuntimeId.ACP_ANTIGRAVITY, ConnectionId("r"), 3L, "Antigravity")
    private val plan = TurnPlan("chat", BindingId("binding"), 1, EngineId.ANTIGRAVITY,
        RuntimeId.ACP_ANTIGRAVITY, source, "model-1", null, "rev", null, 1, EntryOrigin.FOREGROUND_COMPOSER,
        enabledTools = setOf("plan"), allowedToolIds = setOf("kiyori_plan_update"))

    @Test fun snapshotDoesNotDoubleCountOrTreatContextAsBilling() {
        val usage = AcpUsage()
        val first = usage.observe(final = JSONObject("""{"inputTokens":32066,"outputTokens":4,"cachedReadTokens":10236,"cachedWriteTokens":0,"totalTokens":42306}"""))!!
        assertNull(first.effectiveLastContextTokens)
        val before = first.withTurnTotals(null)
        val next = AcpUsage()
        val sample = JSONObject("""{"inputTokens":44282,"outputTokens":71,"cachedReadTokens":43685,"cachedWriteTokens":0,"thoughtTokens":0,"totalTokens":88038}""")
        val msg = JSONObject("""{"used":44169,"size":1000000,"_meta":{"antigravity":{"turnUsage":$sample}}}""")
        val current = next.observe(msg)!!.withTurnTotals(before)
        assertEquals(87967L, current.lastInputTokens)
        assertEquals(44169L, current.effectiveLastContextTokens)
        assertEquals(130344L, current.totalTokens)
        assertEquals(53921L, current.totalCachedInputTokens)
        assertEquals(0L, current.totalCacheWriteTokens)
        assertNull(next.observe(final = sample))
        assertNull(next.observe(JSONObject("""{"size":0,"used":-2}""")))
    }

    @Test fun perModelThoughtOptionsAreNotInheritedFromTheDefaultModel() {
        val catalog = AntigravityCatalogCodec.encode("a", listOf(
            AntigravityCatalogModel("a", "A", effortIds = listOf("low", "high"), defaultEffort = "high"),
            AntigravityCatalogModel("b", "B", effortIds = listOf("low")),
            AntigravityCatalogModel("c", "C", effortIds = emptyList()),
        ), "high", listOf(AntigravityThoughtOption("low", "Low"), AntigravityThoughtOption("high", "High")),
            supportsAuto = true, supportsHttpMcp = true)
        val decoded = AntigravityCatalogCodec.decode(AntigravityCatalogResult(
            true, null, "v", "inst", "reg", 1, true, true, true, catalog, 1,
        ))!!
        assertTrue(decoded.supportsAuto && decoded.supportsHttpMcp)
        assertEquals("high", decoded.models.first().defaultEffort)
        assertEquals(listOf("low"), decoded.levelsFor("b").map { it.value })
        assertTrue(decoded.levelsFor("c").isEmpty())
    }

    @Test fun sparseReportsRecomputeInclusiveCountsOnce() {
        val usage = AcpUsage()
        val sample = JSONObject("""{"inputTokens":26496,"outputTokens":568,"thoughtTokens":487}""")
        usage.observe(JSONObject("""{"used":24300,"size":1048576,"_meta":{"antigravity":{"turnUsage":$sample}}}"""))
        val split = usage.observe(final = JSONObject("""{"cachedReadTokens":21458,"totalTokens":48522}"""))!!
        assertEquals(47954L, split.lastInputTokens)
        assertEquals(568L, split.lastOutputTokens)
        assertEquals(24300L, split.effectiveLastContextTokens)
        assertNull(usage.observe(final = sample))
        assertEquals(48522L, split.withTurnTotals(null).totalTokens)
        assertEquals(0L, usage.observe(JSONObject("""{"used":0}"""))!!.contextUsedTokens)
    }

    @Test fun mcpToolNamesAndRedactedArgumentsSurvivePatches() {
        val tools = AcpTools()
        val run = RunId("tool")
        val start = JSONObject("""{"name":"call_mcp_tool","toolCallId":"id","kind":"execute",
            "rawInput":{"ServerName":"kiyori","ToolName":"kiyori_fs_write","Arguments":{"path":"a","content":"private"}}}""")
        val first = tools.observe(run, start)!!
        assertEquals("kiyori_fs_write", first.toolName)
        assertFalse(first.detailInput!!.contains("private"))
        assertNull(tools.observe(run, start))
        val done = tools.observe(run, JSONObject("""{"toolCallId":"id","status":"completed"}"""))!!
        assertEquals(EngineItemKind.MCP_TOOL, done.kind)
        assertEquals(first.toolName, done.toolName)
    }

    @Test fun quotaRetainsZeroCountAndWindowAndDropsBadValues() {
        val fixture = """{"status":"SUCCESS","command":{"name":"usage","data":{"groups":[
            {"name":"Gemini Models","buckets":[{"window":"weekly","remaining_fraction":0},
            {"window":"5h","remaining_fraction":0.79,"reset_time":"2026-12-24T00:00:00Z"},{"remaining_fraction":1.5}]},
            {"name":"Other","buckets":[{"name":"Requests","remaining_amount":0}]}]}}}"""
        val rows = AntigravityQuota.fromCli(fixture)
        assertEquals(3, rows.size)
        assertEquals(0.0, rows.first().remaining!!, 0.0)
        assertEquals("5h", rows[1].window)
        assertEquals(0L, rows.last().amount)
        assertEquals(rows, AntigravityQuota.decode(AntigravityQuota.encode(rows)))
    }

    @Test fun splitMarkdownImportsOnlyOneImage() = runBlocking {
        val links = AcpImageLinks()
        val files = mutableListOf<String>()
        val text = StringBuilder()
        for (chunk in listOf("a!", "[cup](fi", "le:///x/y.", "jpg) and [cup](file:///x/y.jpg)", " ok")) {
            links.append(chunk, false, { text.append(it) }, { files.add(it); links.imported(it) })
        }
        links.append("", true, { text.append(it) }, { fail(it) })
        assertEquals(listOf("/x/y.jpg"), files)
        assertEquals("a and cup ok", text.toString())
    }

    @Test fun nativeReadsJoinByCallIdAndOnlyPublishCurrentSessionImages() = runBlocking {
        val links = AcpImageLinks()
        val tools = AcpTools()
        val pkg = "com.kiyori.antigravityruntime"
        val cwd = "/data/data/$pkg/no_backup/sessions/binding/empty-workspace"
        val home = "user/0/$pkg/no_backup/official/.gemini/antigravity-cli/brain"
        fun observe(json: String): String? {
            val update = JSONObject(json)
            val item = tools.observe(RunId("turn"), update)!!
            assertFalse(item.detailInput.orEmpty().contains("no_backup"))
            return links.completedRead(item, update, "s", cwd)
        }
        for (id in listOf("first", "second")) {
            assertNull(observe("""{"toolCallId":"$id","name":"read_file","title":"File ../../../../../../$home/s/$id.jpg"}"""))
        }
        assertNull(observe("""{"toolCallId":"second","status":"failed"}"""))
        val path = requireNotNull(observe("""{"toolCallId":"first","status":"completed"}"""))
        assertEquals("/data/$home/s/first.jpg", path)
        links.imported(path)
        assertNull(observe("""{"toolCallId":"third","name":"read_file","rawInput":{"AbsolutePath":"/data/$home/other/secret.jpg"},"status":"completed"}"""))
        assertNull(observe("""{"toolCallId":"four","name":"read_file","status":"completed","rawOutput":"/data/$home/s/other.jpg"}"""))
        val text = StringBuilder()
        val alias = path.replace("/user/0/", "/data/")
        val next = "/data/$home/s/new image.webp"
        val parts = listOf("x".repeat(5000) + "![first](fi", "le://$alias) [next](file://$next)")
        val requests = mutableListOf<String>()
        parts.forEach { part -> links.append(part, false, { text.append(it) }, { requests.add(it) }) }
        assertEquals(listOf(next), requests)
        assertEquals("x".repeat(5000) + "first ", text.toString())
    }

    @Test fun largeFramesPreserveUtf8AcrossBoundariesAndSkipWhitespaceKeepalives() {
        val value = "中".repeat(180000)
        val frame = JSONObject().put("value", value).toString()
        val input = " \r\n$frame\r\n\n{\"id\":2}\n{\"id\":3}".byteInputStream()
        val transport = AcpStdioTransport(input, java.io.ByteArrayOutputStream(), frame.toByteArray().size)
        assertEquals(value, transport.readMessage()!!.getString("value"))
        assertEquals(2, transport.readMessage()!!.getInt("id"))
        assertEquals(3, transport.readMessage()!!.getInt("id"))
        assertNull(transport.readMessage())
    }

    @Test fun toolPatchPreservesSearchNameAndSanitizesFailure() {
        val tools = AcpTools()
        val run = RunId("x")
        tools.observe(run, JSONObject("""{"toolCallId":"a","kind":"search","name":"search_web","title":"Kotlin"}"""))
        val patch = JSONObject("""{"toolCallId":"a","status":"failed","rawOutput":"problem Bearer fixtureSecret"}""")
        val event = tools.observe(run, patch)!!
        assertEquals("Kotlin", event.detailInput)
        assertEquals(EngineItemKind.WEB_SEARCH, event.kind)
        assertEquals("search_web", event.toolName)
        assertFalse(event.detailOutput!!.contains("fixtureSecret"))
        assertNull(tools.observe(run, patch))
        val structured = tools.observe(run, JSONObject("""{"toolCallId":"b","status":"failed",
            "error":{"code":"TIMEOUT","message":"private tool arguments"}}"""))!!
        assertEquals("TIMEOUT", structured.detailOutput)
    }

    @Test fun pluginIsConfinedToReviewedIdentityAndLiveGroups() {
        val p = DefaultEnginePreference(engineId = plan.engine.value, registrationId = "r", grantEpoch = 3,
            fundingKind = "host_account", connectionEnabled = true, tools = setOf("plan"))
        fun ok(pref: DefaultEnginePreference) = AntigravityConnectionPlugin.accepts(pref, plan, "kiyori_plan_update")
        assertTrue(ok(p))
        assertFalse(ok(p.copy(grantEpoch = 4)))
        assertFalse(ok(p.copy(registrationId = "other")))
        assertFalse(ok(p.copy(connectionEnabled = false)))
        assertFalse(ok(p.copy(tools = emptySet())))
    }

    @Test fun mcpInstructionsDescribeOnlyAvailableWorkspaceTools() {
        val limited = AcpHostTools(plan) { _, _, _, _ -> error("no calls") }.instructions()
        assertFalse(limited.contains("kiyori_fs"))
        assertFalse(limited.contains("kiyori_artifact"))
        assertFalse(limited.contains("kiyori_terminal"))
        val ids = setOf("kiyori_fs_list", "kiyori_fs_write", "kiyori_artifact_list", "kiyori_artifact_export", "kiyori_terminal_exec")
        val enabled = AcpHostTools(plan.copy(enabledTools = setOf("files", "terminal"), allowedToolIds = ids)) {
            _, _, _, _ -> error("no calls")
        }.instructions()
        ids.forEach { assertTrue(it, enabled.contains(it)) }
        assertTrue(enabled.contains("shared_with_turn"))
    }

    @Test(timeout = 15000) fun mcpRestrictsAuthorizationDeclaredNamesAndLifetime() {
        val count = java.util.concurrent.atomic.AtomicInteger()
        val started = java.util.concurrent.CountDownLatch(7)
        val host = AcpHostTools(plan) { _, callId, _, _ ->
            if (callId.substringAfterLast(':').toInt() >= 10) {
                started.countDown()
                check(started.await(5, java.util.concurrent.TimeUnit.SECONDS))
                if (callId == "mcp:n:12") error("private concurrent failure")
            }
            if (callId == "mcp:n:4") error("internal failure must stay private")
            if (callId == "mcp:n:6") return@AcpHostTools JSONObject().put("broken", true)
            count.incrementAndGet()
            CodexDynamicTools.result(true, "ready")
        }
        try {
            val server = host.configuration().getJSONObject(0)
            val token = server.getJSONArray("headers").getJSONObject(0).getString("value")
            fun post(name: String, auth: String = token, id: Int = 5): String {
                val conn = URL(server.getString("url")).openConnection() as HttpURLConnection
                conn.setRequestProperty("Authorization", auth)
                conn.doOutput = true
                conn.readTimeout = 8000
                conn.outputStream.use { it.write("""{"jsonrpc":"2.0","id":$id,"method":"tools/call","params":{"name":"$name"}}""".toByteArray()) }
                return try {
                    if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() }
                    else conn.responseCode.toString()
                } finally { conn.disconnect() }
            }
            assertTrue(post("kiyori_plan_update").contains("KIYORI_TOOL_DENIED"))
            host.admit(AdmittedRun(RunId("r"), "chat", 1L, "hi", plan))
            assertEquals("403", post("kiyori_plan_update", "wrong"))
            post("kiyori_terminal_exec").let { assertTrue(it, it.contains("KIYORI_TOOL_DENIED")) }
            val failure = post("kiyori_plan_update", id = 4)
            assertTrue(failure.contains("KIYORI_TOOL_RESULT_UNCERTAIN"))
            assertFalse(failure.contains("internal failure"))
            assertTrue(post("kiyori_plan_update", id = 6).contains("KIYORI_TOOL_RESULT_UNCERTAIN"))
            assertTrue(post("kiyori_plan_update").contains("ready"))
            val batch = runBlocking {
                (10..16).map { id -> async(Dispatchers.IO) { post("kiyori_plan_update", id = id) } }.map { it.await() }
            }
            assertEquals(6, batch.count { it.contains("ready") })
            assertTrue(batch[2].contains("KIYORI_TOOL_RESULT_UNCERTAIN"))
            assertFalse(batch[2].contains("private concurrent failure"))
            host.revoke()
            assertTrue(post("kiyori_plan_update").contains("KIYORI_TOOL_DENIED"))
            assertEquals(7, count.get())
        } finally { host.stop() }
    }

    @Test(timeout = 10000) fun promptWaitsForHumanBeyondOneIdleInterval() = runBlocking {
        val clientOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientOut, 65536)
        val serverOut = PipedOutputStream()
        val client = AcpStdioTransport(PipedInputStream(serverOut, 65536), clientOut)
        val server = AcpStdioTransport(serverIn, serverOut)
        val connection = AcpConnection(client, this, { _, _ -> }, {
            delay(700)
            JSONObject()
        })
        connection.start()
        val job = async(Dispatchers.IO) {
            val request = server.readMessage()!!
            server.writeMessage(JSONObject("""{"jsonrpc":"2.0","method":"session/request_permission","id":"p","params":{}}"""))
            assertEquals("p", server.readMessage()!!.getString("id"))
            server.writeMessage(JSONObject().put("jsonrpc", "2.0").put("id", request.get("id")).put("result", JSONObject()))
        }
        try {
            connection.request("session/prompt", timeoutMs = 300)
            job.await()
        } finally { connection.close(); server.close() }
    }

    @Test(timeout = 10000) fun unacknowledgedCancelEndsUncertainWithoutResending() = checkCancellation(false)

    @Test(timeout = 10000) fun cancelBeforePromptDoesNotSendOrReportFailure() = checkCancellation(true)

    private fun checkCancellation(beforePrompt: Boolean) = runBlocking {
        val clientOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientOut, 65536)
        val serverOut = PipedOutputStream()
        val client = AcpStdioTransport(PipedInputStream(serverOut, 65536), clientOut)
        val server = AcpStdioTransport(serverIn, serverOut)
        val session = LiveAcpSession(client, plan, null, "test", RuntimeId.ACP_ANTIGRAVITY, cancelGraceMillis = 150)
        val run = AdmittedRun(RunId("stop"), "chat", 1, "test", plan)
        val events = mutableListOf<EngineEvent>()
        val job = async(Dispatchers.IO) {
            for (result in listOf("""{"protocolVersion":1}""",
                """{"sessionId":"s","configOptions":[{"id":"model","currentValue":"model-1","options":[{"value":"model-1","name":"M"}]}]}""")) {
                val request = server.readMessage()!!
                server.writeMessage(JSONObject().put("jsonrpc", "2.0").put("id", request.get("id")).put("result", JSONObject(result)))
            }
            if (!beforePrompt) {
                assertEquals("session/prompt", server.readMessage()!!.getString("method"))
                assertEquals(InterruptAckState.NOT_FOUND, session.interrupt(RunId("other")).state)
                assertEquals(InterruptAckState.ACCEPTED_WAITING_TERMINAL, session.interrupt(run.runId).state)
                assertEquals("session/cancel", server.readMessage()!!.getString("method"))
            }
            assertNull(server.readMessage())
        }
        try {
            session.start(run, EngineEventSink {
                events.add(it)
                if (beforePrompt && it is EngineEvent.Started) session.interrupt(run.runId)
            })
            job.await()
            val end = events.filterIsInstance<EngineEvent.Terminal>().single()
            assertEquals(if (beforePrompt) EngineTerminalStatus.INTERRUPTED else EngineTerminalStatus.UNCERTAIN, end.status)
            assertEquals(if (beforePrompt) null else "ACP_CANCEL_UNVERIFIED", end.errorCode)
        } finally { session.close(CloseReason.USER_STOP); server.close() }
    }

    @Test(timeout = 10000) fun currentBrainReadIsPublishedBeforeNextToolAndMarkdownDoesNotReimport() = runBlocking {
        val output = PipedOutputStream()
        val incoming = PipedOutputStream()
        val server = AcpStdioTransport(PipedInputStream(output, 65536), incoming)
        val client = AcpStdioTransport(PipedInputStream(incoming, 65536), output)
        val path = "/data/user/0/com.kiyori.antigravityruntime/no_backup/official/.gemini/antigravity-cli/brain/s/cup.jpg"
        val reads = mutableListOf<Pair<String, String>>()
        val session = LiveAcpSession(client, plan, null, "test", RuntimeId.ACP_ANTIGRAVITY,
            importImage = { sid, source ->
                reads.add(sid to source)
                if (source == path) "/gallery/cup.jpg" else null
            })
        val events = mutableListOf<EngineEvent>()
        val job = async(Dispatchers.IO) {
            fun reply(body: String) {
                val request = server.readMessage()!!
                server.writeMessage(JSONObject().put("jsonrpc", "2.0").put("id", request.get("id")).put("result", JSONObject(body)))
            }
            fun send(body: String) {
                server.writeMessage(JSONObject("""{"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"s","update":$body}}"""))
            }
            reply("""{"protocolVersion":1}""")
            reply("""{"sessionId":"s","configOptions":[{"id":"model","currentValue":"model-1","options":[{"value":"model-1","name":"M"}]}]}""")
            // Wait for prompt dispatch before sending live updates.
            val prompt = server.readMessage()!!
            send("""{"sessionUpdate":"tool_call","name":"read_file","toolCallId":"a","rawInput":{"AbsolutePath":"$path"}}""")
            send("""{"sessionUpdate":"tool_call_update","toolCallId":"a","status":"completed"}""")
            send("""{"sessionUpdate":"tool_call","name":"call_mcp_tool","toolCallId":"b","status":"completed"}""")
            send("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"[cup](file://$path) [bad](file:///bad.jpg)"}}""")
            server.writeMessage(JSONObject().put("jsonrpc", "2.0").put("id", prompt.get("id"))
                .put("result", JSONObject().put("stopReason", "end_turn")))
        }
        try {
            session.start(AdmittedRun(RunId("r"), "chat", 1, "test", plan), EngineEventSink { events.add(it) })
            job.await()
            val items = events.filterIsInstance<EngineEvent.ItemUpsert>()
            val image = items.single { it.kind == EngineItemKind.IMAGE_GENERATION }
            assertEquals("/gallery/cup.jpg", image.imagePath)
            assertNull(image.imageBase64)
            assertTrue(items.indexOf(image) < items.indexOfFirst { it.itemId == "b" })
            assertEquals(listOf("s" to path, "s" to "/bad.jpg"), reads)
            assertEquals("cup 〔图片引用无法读取〕", events.filterIsInstance<EngineEvent.TextDelta>().joinToString("") { it.delta })
            assertEquals(EngineTerminalStatus.COMPLETED, events.filterIsInstance<EngineEvent.Terminal>().single().status)
        } finally { session.close(CloseReason.IDLE_RECLAIM); server.close() }
    }

    @Test(timeout = 15000) fun twoTurnsOnOneWireDoNotRestartOrReplayApprovals() = runBlocking {
        val clientOut = PipedOutputStream()
        val serverIn = PipedInputStream(clientOut, 65536)
        val serverOut = PipedOutputStream()
        val client = AcpStdioTransport(PipedInputStream(serverOut, 65536), clientOut)
        val server = AcpStdioTransport(serverIn, serverOut)
        val wire = AcpWire(client, "test")
        val job = async(Dispatchers.IO) {
            for (method in listOf("initialize", "session/new", "session/prompt", "session/prompt")) {
                val request = server.readMessage()!!
                assertEquals(method, request.getString("method"))
                val result = when (method) {
                    "initialize" -> JSONObject("""{"protocolVersion":1}""")
                    "session/new" -> JSONObject("""{"sessionId":"s","configOptions":[{"id":"model","currentValue":"model-1","options":[{"value":"model-1","name":"Model"}]}]}""")
                    else -> {
                        server.writeMessage(JSONObject("""{"jsonrpc":"2.0","method":"session/request_permission","id":"foreign","params":{"sessionId":"wrong","toolCall":{"toolCallId":"tool"},"options":[{"kind":"allow_once","optionId":"allow"}]}}"""))
                        assertEquals("cancelled", server.readMessage()!!.getJSONObject("result").getJSONObject("outcome").getString("outcome"))
                        server.writeMessage(JSONObject("""{"jsonrpc":"2.0","method":"session/request_permission","id":"req","params":{"sessionId":"s","toolCall":{"toolCallId":"tool","title":"Edit"},"options":[{"kind":"allow_once","optionId":"allow"}]}}"""))
                        assertEquals("allow", server.readMessage()!!.getJSONObject("result").getJSONObject("outcome").getString("optionId"))
                        JSONObject("""{"stopReason":"end_turn","usage":{"inputTokens":11,"outputTokens":4,"totalTokens":15}}""")
                    }
                }
                server.writeMessage(JSONObject().put("jsonrpc", "2.0").put("id", request.get("id")).put("result", result))
            }
        }
        var resume: ResumeRef? = null
        val events = mutableListOf<EngineEvent>()
        try {
            repeat(2) { i ->
                val current = if (i == 0) plan else plan.copy(permissionPreset = CodexPermissionPreset.FULL_ACCESS)
                val run = AdmittedRun(RunId("r$i"), "chat", i.toLong(), "test", current)
                val session = LiveAcpSession(client, current, resume, "test", RuntimeId.ACP_ANTIGRAVITY,
                    wire = wire, onIdle = { resume = ResumeRef(it, null) })
                session.start(run, EngineEventSink {
                    events.add(it)
                    if (it is EngineEvent.ApprovalRequested) {
                        assertEquals(DecideOutcome.STALE_EPOCH, session.decideConfirmed(it.request.copy(turnId = "wrong"), UserDecision.ACCEPT))
                        assertEquals(DecideOutcome.CONFIRMED, session.decideConfirmed(it.request, UserDecision.ACCEPT))
                    }
                })
                session.close(CloseReason.IDLE_RECLAIM)
            }
            job.await()
            assertEquals(1, events.filterIsInstance<EngineEvent.ApprovalRequested>().size)
            assertEquals(2, events.filterIsInstance<EngineEvent.UsageObserved>().size)
            assertEquals(2, events.filterIsInstance<EngineEvent.Terminal>().count { it.status == EngineTerminalStatus.COMPLETED })
        } finally { wire.dispose(); server.close() }
    }

    @Test(timeout = 10000) fun readFilePathKeyAndWorkspaceImageLinksAreHandledCleanly() = runBlocking {
        val output = PipedOutputStream()
        val incoming = PipedOutputStream()
        val server = AcpStdioTransport(PipedInputStream(output, 65536), incoming)
        val client = AcpStdioTransport(PipedInputStream(incoming, 65536), output)
        val pkg = "com.kiyori.antigravityruntime"
        val cwd = "/data/data/$pkg/no_backup/sessions/bind1/empty-workspace"
        val brainImg = "/data/data/$pkg/no_backup/official/.gemini/antigravity-cli/brain/s/robot.jpg"
        val workspaceImg = "/storage/emulated/0/Download/Kiyori/workspace/test_robot.jpg"
        val planWithWs = plan.copy(
            workspaceRoots = listOf("/storage/emulated/0/Download/Kiyori/workspace"),
        )
        val reads = mutableListOf<String>()
        val session = LiveAcpSession(
            client, planWithWs, null, "test", RuntimeId.ACP_ANTIGRAVITY,
            workspaceCwdOverride = cwd,
            importImage = { _, source ->
                reads.add(source)
                if (source == brainImg) "/gallery/robot.jpg" else null
            },
        )
        val events = mutableListOf<EngineEvent>()
        val job = async(Dispatchers.IO) {
            fun reply(body: String) {
                val request = server.readMessage()!!
                server.writeMessage(JSONObject().put("jsonrpc", "2.0").put("id", request.get("id")).put("result", JSONObject(body)))
            }
            fun send(body: String) {
                server.writeMessage(JSONObject("""{"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"s","update":$body}}"""))
            }
            reply("""{"protocolVersion":1}""")
            reply("""{"sessionId":"s","configOptions":[{"id":"model","currentValue":"model-1","options":[{"value":"model-1","name":"M"}]}]}""")
            val prompt = server.readMessage()!!
            // Antigravity read_file uses capital "Path" and may also report title "File brain/..."
            send("""{"sessionUpdate":"tool_call","name":"read_file","toolCallId":"r1","rawInput":{"Path":"brain/robot.jpg"}}""")
            send("""{"sessionUpdate":"tool_call_update","toolCallId":"r1","status":"completed"}""")
            send("""{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"导出成功：[test_robot.jpg](file://$workspaceImg) 与 [bad](file:///bad.jpg)"}}""")
            server.writeMessage(JSONObject().put("jsonrpc", "2.0").put("id", prompt.get("id"))
                .put("result", JSONObject().put("stopReason", "end_turn")))
        }
        try {
            session.start(AdmittedRun(RunId("r2"), "chat", 1, "test", planWithWs), EngineEventSink { events.add(it) })
            job.await()
            val images = events.filterIsInstance<EngineEvent.ItemUpsert>().filter { it.kind == EngineItemKind.IMAGE_GENERATION }
            assertEquals(1, images.size)
            assertEquals("/gallery/robot.jpg", images.single().imagePath)
            // Authorized workspace link must be preserved verbatim; unauthorized /bad.jpg still rejected.
            val text = events.filterIsInstance<EngineEvent.TextDelta>().joinToString("") { it.delta }
            assertEquals("导出成功：[test_robot.jpg](file://$workspaceImg) 与 〔图片引用无法读取〕", text)
            assertEquals(listOf(brainImg, "/bad.jpg"), reads)
        } finally { session.close(CloseReason.IDLE_RECLAIM); server.close() }
    }

    @Test(timeout = 10000) fun mcpAcceptsChunkedTransferEncodingSafely() {
        val host = AcpHostTools(plan) { _, _, _, _ -> CodexDynamicTools.result(true, "chunked_ok") }
        try {
            val server = host.configuration().getJSONObject(0)
            val token = server.getJSONArray("headers").getJSONObject(0).getString("value")
            host.admit(AdmittedRun(RunId("r-chunk"), "chat", 1L, "hi", plan))
            val conn = URL(server.getString("url")).openConnection() as HttpURLConnection
            conn.setRequestProperty("Authorization", token)
            conn.setChunkedStreamingMode(16)
            conn.doOutput = true
            conn.readTimeout = 5000
            conn.outputStream.use {
                it.write("""{"jsonrpc":"2.0","id":77,"method":"tools/call","params":{"name":"kiyori_plan_update"}}""".toByteArray())
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            assertEquals(200, conn.responseCode)
            assertTrue(body, body.contains("chunked_ok"))
            conn.disconnect()
        } finally { host.stop() }
    }

    @Test fun acpToolsRedactsCliPrivatePathsAndRewritesImportedImageLinks() = runBlocking {
        val tools = AcpTools()
        val raw = "File ../../../../../../user/0/com.kiyori.antigravityruntime/no_backup/official/.gemini/antigravity-cli/mcp/kiyori/instructions.md"
        val preview = tools.preview(raw)
        assertFalse(preview, preview.contains("no_backup"))
        assertTrue(preview, preview.contains("antigravity-cli/mcp/kiyori/instructions.md"))

        val links = AcpImageLinks()
        val privateImg = "/data/user/0/com.kiyori.antigravityruntime/no_backup/official/.gemini/antigravity-cli/brain/s/banner.jpg"
        links.imported(privateImg, "/data/user/0/com.kiyori/no_backup/codex_images/c/banner.jpg")
        val out = StringBuilder()
        links.append("完成！\n![系统自检测试图](file://$privateImg)", true, { out.append(it) }, { fail("must not re-import") })
        assertEquals("完成！\n![系统自检测试图](file:///data/user/0/com.kiyori/no_backup/codex_images/c/banner.jpg)", out.toString())
    }

    @Test(timeout = 10000) fun acpPlanAndUpdateStepsEmitPlanChangedAndHostInstructionsMentionPlan() = runBlocking {
        val host = AcpHostTools(plan) { _, _, _, _ -> CodexDynamicTools.result(true, "ok") }
        try {
            assertTrue(host.instructions().contains("kiyori_plan_update"))
        } finally { host.stop() }

        val clientToServer = PipedOutputStream()
        val serverIn = PipedInputStream(clientToServer, 65536)
        val serverToClient = PipedOutputStream()
        val clientIn = PipedInputStream(serverToClient, 65536)
        val server = AcpStdioTransport(serverIn, serverToClient)
        val session = LiveAcpSession(
            AcpStdioTransport(clientIn, clientToServer),
            plan,
            null,
            "0.1.0",
            RuntimeId.ACP_ANTIGRAVITY,
        )
        val events = mutableListOf<EngineEvent>()
        val job = async(Dispatchers.IO) {
            fun reply(body: String) {
                val request = server.readMessage()!!
                server.writeMessage(JSONObject().put("jsonrpc", "2.0").put("id", request.get("id")).put("result", JSONObject(body)))
            }
            fun send(body: String) {
                server.writeMessage(JSONObject("""{"jsonrpc":"2.0","method":"session/update","params":{"sessionId":"s","update":$body}}"""))
            }
            reply("""{"protocolVersion":1}""")
            reply("""{"sessionId":"s","configOptions":[{"id":"model","currentValue":"model-1","options":[{"value":"model-1","name":"M"}]}]}""")
            val prompt = server.readMessage()!!
            send("""{"sessionUpdate":"plan","entries":[{"content":"检查环境","status":"completed"},{"content":"写入报告","status":"in_progress"}]}""")
            send("""{"sessionUpdate":"tool_call","name":"update_steps","toolCallId":"u1","rawInput":{"steps":[{"title":"检查环境","status":"done"},{"title":"写入报告","status":"done"}]},"status":"completed"}""")
            server.writeMessage(JSONObject().put("jsonrpc", "2.0").put("id", prompt.get("id"))
                .put("result", JSONObject().put("stopReason", "end_turn")))
        }
        try {
            session.start(AdmittedRun(RunId("r-plan"), "chat", 1L, "hi", plan), EngineEventSink { events.add(it) })
            job.await()
            val plans = events.filterIsInstance<EngineEvent.PlanChanged>()
            assertEquals(2, plans.size)
            assertEquals(listOf("检查环境" to "completed", "写入报告" to "in_progress"), plans[0].steps.map { it.title to it.status })
            assertEquals(listOf("检查环境" to "done", "写入报告" to "done"), plans[1].steps.map { it.title to it.status })
        } finally { session.close(CloseReason.IDLE_RECLAIM); server.close() }
    }
}
