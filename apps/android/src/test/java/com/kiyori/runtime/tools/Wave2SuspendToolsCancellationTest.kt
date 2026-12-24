package com.kiyori.runtime.tools

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemorySearchConfig
import com.ai.assistance.operit.terminal.CommandCancellationResult
import com.ai.assistance.operit.terminal.CommandExecutionEvent
import com.ai.assistance.operit.terminal.data.TerminalSessionData
import com.ai.assistance.operit.terminal.data.TerminalState
import com.ai.assistance.operit.util.OCRUtils
import com.google.android.gms.tasks.OnSuccessListener
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer
import com.kiyori.data.preferences.AndroidPermissionPreferences
import com.kiyori.data.preferences.MemorySearchSettingsPreferences
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.preferences.UserProfileDocumentRepository
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.data.mcp.plugins.MCPBridgeClient
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriNetworkRoute
import com.kiyori.platform.network.KiyoriScriptNetworkCallIdentity
import com.kiyori.runtime.extensions.plugins.memory.MemoryLibraryPlugin
import com.kiyori.runtime.tools.builtin.standard.*
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import com.kiyori.runtime.tools.system.Terminal
import com.kiyori.runtime.tools.mcp.MCPManager
import com.kiyori.runtime.tools.mcp.MCPToolExecutor
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.kotlin.*
import org.mockito.stubbing.Answer
import org.json.JSONArray
import org.json.JSONObject
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class Wave2SuspendToolsCancellationTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val restore = mutableListOf<() -> Unit>()
    private val dispatcher = okhttp3.Dispatcher()
    private val pool = okhttp3.ConnectionPool()

    @Before fun setUp() { Dispatchers.setMain(Dispatchers.Unconfined) }
    @After fun tearDown() {
        restore.asReversed().forEach { it() }
        dispatcher.executorService.shutdownNow()
        pool.evictAll()
        Dispatchers.resetMain()
    }

    private fun replaceStatic(type: Class<*>, field: String, value: Any?) {
        val old = ReflectionHelpers.getStaticField<Any?>(type, field)
        ReflectionHelpers.setStaticField(type, field, value)
        restore.add { ReflectionHelpers.setStaticField(type, field, old) }
    }

    private fun tool(name: String, vararg params: Pair<String, String>) =
        AITool(name, params.map { ToolParameter(it.first, it.second) })

    private suspend fun assertCancelled(action: suspend () -> Any?) {
        try {
            action()
            fail("Cancellation must propagate without a ToolResult")
        } catch (_: CancellationException) { }
    }

    private class DelayedServer(body: Boolean) : Closeable {
        private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        private val release = CountDownLatch(1)
        private val socket = AtomicReference<Socket?>()
        private val failure = AtomicReference<Throwable?>()
        val entered = CompletableDeferred<Unit>()
        val url = "http://127.0.0.1:${server.localPort}/visit"
        private val worker = thread(name = "wave2-visit-loopback", isDaemon = true) {
            try {
                server.accept().use { peer ->
                    socket.set(peer)
                    peer.soTimeout = 5_000
                    val reader = peer.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) { }
                    if (body) peer.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: 1024\r\nContent-Type: text/html\r\n\r\n".toByteArray())
                        flush()
                    }
                    entered.complete(Unit)
                    check(release.await(10, TimeUnit.SECONDS))
                }
            } catch (e: Throwable) {
                if (release.count > 0) { failure.set(e); entered.completeExceptionally(e) }
            }
        }
        override fun close() {
            release.countDown()
            server.close()
            socket.get()?.close()
            worker.join(2_000)
            assertFalse("loopback thread leaked", worker.isAlive)
            failure.get()?.let { throw AssertionError(it) }
        }
    }

    private fun assertWebCancellation(handlerPath: Boolean, body: Boolean) = runBlocking {
        DelayedServer(body).use { server ->
            val callRef = AtomicReference<Call>()
            val reading = CompletableDeferred<Unit>()
            val route = Mockito.mock(KiyoriNetworkProxyManager::class.java, Answer { invocation ->
                check(invocation.method.name == "applyRoute")
                invocation.getArgument<OkHttpClient.Builder>(0).apply {
                    dispatcher(dispatcher).connectionPool(pool)
                    eventListener(object : EventListener() {
                        override fun callStart(call: Call) { callRef.set(call) }
                    })
                    if (body) addInterceptor { chain ->
                        val response = chain.proceed(chain.request())
                        val original = response.body
                        val source = object : ForwardingSource(original.source()) {
                            override fun read(sink: Buffer, byteCount: Long): Long {
                                reading.complete(Unit)
                                return super.read(sink, byteCount)
                            }
                        }.buffer()
                        response.newBuilder().body(object : okhttp3.ResponseBody() {
                            override fun contentType() = original.contentType()
                            override fun contentLength() = original.contentLength()
                            override fun source() = source
                        }).build()
                    }
                }
                KiyoriNetworkRoute.Direct
            })
            replaceStatic(KiyoriNetworkProxyManager::class.java, "instance", route)
            val input = tool("visit_web", "url" to server.url,
                KiyoriScriptNetworkCallIdentity.INTERNAL_PACKAGE_PARAMETER to "wave2.fixture")
            ToolRegistrationTestFixture().use { fixture ->
                fixture.allowAccess()
                // Exercise the real domain registration; constructor-only owners are unrelated.
                Mockito.mockConstruction(StandardHttpTools::class.java).use {
                    ToolRegistrationContext(fixture.handler, context).registerBrowserAndWebTools()
                }
                assertTrue(fixture.handler.getToolExecutor("visit_web") is SuspendToolExecutor)
                var emitted = false
                val request = async(Dispatchers.IO) {
                    val stream = if (handlerPath) fixture.handler.executeToolAndStream(input)
                        else StandardWebVisitTool(context).invokeAndStream(input)
                    stream.collect { emitted = true }
                }
                withTimeout(5_000) { server.entered.await(); if (body) reading.await() }
                val start = System.nanoTime()
                request.cancel(CancellationException("cancel real visit response"))
                withTimeout(1_500) { request.join() }
                assertCancelled { request.await() }
                assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1_500)
                assertTrue(callRef.get().isCanceled())
                assertFalse(emitted)
            }
        }
    }

    @Test fun visitStreamCancelsRealResponseHeaders() = assertWebCancellation(false, false)
    @Test fun registeredVisitCancelsRealResponseHeaders() = assertWebCancellation(true, false)
    @Test fun visitStreamCancelsRealResponseBody() = assertWebCancellation(false, true)
    @Test fun registeredVisitCancelsRealResponseBody() = assertWebCancellation(true, true)

    @Test fun shellCancellationAndOrdinaryErrorsRetainTheirDistinctContracts() = runBlocking {
        val preferences: AndroidPermissionPreferences = mock()
        replaceStatic(Class.forName("com.kiyori.data.preferences.AndroidPermissionPreferencesKt"), "androidPermissionPreferences", preferences)
        replaceStatic(AndroidShellExecutor::class.java, "context", context)
        replaceStatic(AndroidShellExecutor::class.java, "hasCachedPreferredPermissionLevel", false)
        val executor = StandardShellToolExecutor(context)
        assertFalse(executor.invokeSuspend(tool("execute_shell")).success)
        assertEquals("Command parameter is required", executor.invokeSuspend(tool("execute_shell")).error)
        assertFalse(executor.invokeSuspend(tool("execute_shell", "command" to "rm -rf /")).success)
        whenever(preferences.getPreferredPermissionLevel()).thenAnswer { throw CancellationException("shell permission cancelled") }
        assertCancelled { executor.invokeSuspend(tool("execute_shell", "command" to "id")) }
        doAnswer { throw IOException("shell io") }.whenever(preferences).getPreferredPermissionLevel()
        val failure = executor.invokeSuspend(tool("execute_shell", "command" to "id"))
        assertFalse(failure.success)
        assertEquals("Privileged shell execution failed: shell io", failure.error)
    }

    @Test fun registrationsKeepAllTerminalAndMemoryOwnersSuspending() {
        ToolRegistrationTestFixture().use { fixture ->
            Mockito.mockConstruction(StandardChatManagerTool::class.java).use {
                val registration = ToolRegistrationContext(fixture.handler, fixture.context)
                registration.registerSystemAndUiTools()
                registration.registerSettingsAndAiTools()
                MemoryLibraryPlugin.registerTools(fixture.handler, fixture.context)
            }
            val expected = terminalNames + memoryNames + listOf("execute_shell", "update_user_profile", "update_user_preferences")
            for (name in expected) assertTrue(name, fixture.handler.getToolExecutor(name) is SuspendToolExecutor)
            assertFalse(fixture.handler.getToolExecutor("execute_in_terminal_session_streaming") is SuspendToolExecutor)
            assertEquals(21, expected.size)
            // Lambda registrations historically had the default permissive validator. The action
            // still performs its own checks; adding an eager validator would change hook behavior.
            for (name in expected) assertTrue(fixture.handler.getToolExecutor(name)!!.validateParameters(tool(name)).valid)
        }
    }

    private fun installTerminal(terminal: Terminal) = replaceStatic(Terminal::class.java, "INSTANCE", terminal)

    @Test fun sixTerminalSuspendMethodsRetainParameterValidationAndRethrowCancellation() = runBlocking {
        val executor = StandardTerminalCommandExecutor(context)
        val entries: List<Pair<String, suspend (AITool) -> ToolResult>> = listOf(
            "create_terminal_session" to executor::createOrGetSessionSuspend,
            "execute_in_terminal_session" to executor::executeCommandInSessionSuspend,
            "execute_hidden_terminal_command" to executor::executeHiddenCommandSuspend,
            "close_terminal_session" to executor::closeSessionSuspend,
            "input_in_terminal_session" to executor::inputInSessionSuspend,
            "get_terminal_session_screen" to executor::getSessionScreenSuspend,
        )
        entries.forEach { (name, action) -> assertFalse(name, action(tool(name)).success) }
        val terminal = Mockito.mock(Terminal::class.java, Answer { throw CancellationException("terminal boundary cancelled") })
        installTerminal(terminal)
        entries.forEach { (name, action) ->
            assertCancelled { action(tool(name, "session_id" to "wave2-session", "session_name" to "Wave2", "command" to "sleep 30", "input" to "x")) }
        }
    }

    @Test fun cancellingTerminalOutputStopsTheExactCommandAndDoesNotReturnFailure(): Unit = runBlocking {
        val terminal: Terminal = mock()
        installTerminal(terminal)
        whenever(terminal.terminalState).thenReturn(MutableStateFlow(TerminalState(sessions = listOf(TerminalSessionData(id = "wave2-session", title = "Wave2")))))
        whenever(terminal.ensureSessionReady(any())).thenReturn(true)
        whenever(terminal.getSessionShellGeneration(any())).thenReturn(1L)
        whenever(terminal.isSessionHealthy(any())).thenReturn(true)
        val entered = CompletableDeferred<String>()
        val stopped = CompletableDeferred<Unit>()
        whenever(terminal.executeCommandFlow(any(), any(), any())).thenAnswer { invocation ->
            val id = invocation.getArgument<String>(2)
            flow<CommandExecutionEvent> {
                entered.complete(id)
                try { awaitCancellation() } finally { stopped.complete(Unit) }
            }
        }
        whenever(terminal.cancelCommand(any(), any(), any())).thenReturn(CommandCancellationResult(true, true, true, false, true))
        val request = async { StandardTerminalCommandExecutor(context).executeCommandInSessionSuspend(tool("execute_in_terminal_session", "session_id" to "wave2-session", "command" to "sleep 30")) }
        val id = withTimeout(5_000) { entered.await() }
        request.cancel()
        withTimeout(1_500) { request.join(); stopped.await() }
        assertCancelled { request.await() }
        verify(terminal).cancelCommand(eq("wave2-session"), eq(id), any())
    }

    @Test fun hiddenTerminalCancellationReachesItsSuspendedOwnerFinally() = runBlocking {
        val terminal: Terminal = mock()
        installTerminal(terminal)
        val entered = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        whenever(terminal.executeHiddenCommand(any(), any(), any(), any())).doSuspendableAnswer {
            entered.complete(Unit)
            try { awaitCancellation() } finally { stopped.complete(Unit) }
        }
        val request = async { StandardTerminalCommandExecutor(context).executeHiddenCommandSuspend(tool("execute_hidden_terminal_command", "command" to "sleep 30")) }
        withTimeout(5_000) { entered.await() }
        request.cancel()
        withTimeout(1_500) { request.join(); stopped.await() }
        assertCancelled { request.await() }
    }

    @Test fun terminalSshRouteLookupInheritsCancellationBeforeCommandSubmission(): Unit = runBlocking {
        val terminal: Terminal = mock()
        installTerminal(terminal)
        val manager: KiyoriNetworkProxyManager = mock()
        replaceStatic(KiyoriNetworkProxyManager::class.java, "instance", manager)
        val entered = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        whenever(manager.proxySelector(any(), anyOrNull())).doSuspendableAnswer {
            entered.complete(Unit)
            try { awaitCancellation() } finally { stopped.complete(Unit) }
        }
        val request = async { StandardTerminalCommandExecutor(context).executeHiddenCommandSuspend(tool("execute_hidden_terminal_command",
            "command" to "ssh __KIYORI_SSH_PROXY_OPTION__ host", "ssh_host" to "host")) }
        withTimeout(5_000) { entered.await() }
        request.cancel()
        withTimeout(1_500) { request.join(); stopped.await() }
        assertCancelled { request.await() }
        verify(terminal, never()).executeHiddenCommand(any(), any(), any(), any())
    }

    @Test fun memoryProfileLookupRemainsSuspendedAndCollectorCancellationReachesIt() = runBlocking {
        val preferences: UserPreferencesManager = mock()
        replaceStatic(UserPreferencesManager::class.java, "INSTANCE", preferences)
        val entered = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        whenever(preferences.activeMemorySpaceIdFlow).thenReturn(flow {
            entered.complete(Unit)
            try { awaitCancellation() } finally { stopped.complete(Unit) }
        })
        val executor = MemoryQueryToolExecutor(context)
        val request = async { executor.invokeAndStream(tool("memory_folders")).collect() }
        withTimeout(5_000) { entered.await() }
        request.cancel()
        withTimeout(1_500) { request.join(); stopped.await() }
        assertCancelled { request.await() }
    }

    @Test fun allMemoryActionsRethrowCancellationAtTheirRepositoryBoundary() = runBlocking<Unit> {
        val preferences: UserPreferencesManager = mock()
        replaceStatic(UserPreferencesManager::class.java, "INSTANCE", preferences)
        whenever(preferences.activeMemorySpaceIdFlow).thenReturn(flowOf("wave2"))
        val cancellation = CancellationException("memory boundary cancelled")
        val repository = Mockito.mock(MemoryRepository::class.java, Answer { throw cancellation })
        val settings = Mockito.mock(MemorySearchSettingsPreferences::class.java, Answer { throw cancellation })
        doReturn(MemorySearchConfig()).whenever(settings).load()
        val profile = Mockito.mock(UserProfileDocumentRepository::class.java, Answer { throw cancellation })
        replaceStatic(UserProfileDocumentRepository::class.java, "INSTANCE", profile)
        val executor = MemoryQueryToolExecutor(context)
        ReflectionHelpers.getField<MutableMap<String, MemoryRepository>>(executor, "memoryRepositories")["wave2"] = repository
        ReflectionHelpers.getField<MutableMap<String, MemorySearchSettingsPreferences>>(executor, "settingsRepositories")["wave2"] = settings
        // 按动作提供合法参数。把单条和批量定位符混用会在进入仓库之前被拒绝。
        val requests = listOf(
            tool("query_memory", "query" to "entry"),
            tool("get_memory_by_title", "uuid" to "entry-id"),
            tool("create_memory", "title" to "entry", "content" to "body"),
            tool("update_memory", "uuid" to "entry-id", "content" to "body"),
            tool("delete_memory", "uuid" to "entry-id"),
            tool("append_diary", "uuid" to "entry-id", "content" to "body"),
            tool("memory_folders", "action" to "list"),
            tool("move_memory", "uuids" to "entry-id", "target_folder_path" to "target"),
            tool("link_memories", "source_title" to "source", "target_title" to "target"),
            tool("query_memory_links", "link_id" to "1"),
            tool("update_memory_link", "link_id" to "1", "weight" to "0.5"),
            tool("delete_memory_link", "link_id" to "1"),
            tool("update_user_profile", "markdown" to "profile"),
            tool("update_user_preferences", "occupation" to "developer"),
        )
        assertEquals(memoryNames + listOf("update_user_profile", "update_user_preferences"), requests.map { it.name })
        for (request in requests) {
            assertCancelled {
                executor.invokeSuspend(request)
                fail("Expected cancellation at the repository for " + request.name)
            }
        }
        // 未挂载 ObjectBox 的非零 ID 属于不可授权的存量记录。这里用内存草稿验证分块查询的取消传播。
        val document = Memory(uuid = "document-id", title = "document", isDocumentNode = true)
        doReturn(document).whenever(repository).findMemoryByUuid(document.uuid)
        doReturn(1).whenever(repository).getTotalChunkCount(document.id)
        assertCancelled { executor.invokeSuspend(tool("get_memory_by_title", "uuid" to document.uuid, "query" to "chunk")) }
        verify(repository).searchChunksInDocument(document.id, "chunk", 20)
    }

    private class FileTools(context: Context) : StandardFileSystemTools(context) {
        suspend fun readImage(path: String) = handleSpecialFileRead(AITool("read_file_full"), path, "png")
    }

    private fun imageFile(): File {
        val file = File.createTempFile("wave2-ocr-", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        restore.add { file.delete() }
        return file
    }

    private suspend fun assertOcrRecycle(mode: String) {
        // Manifest 初始化在此 JVM 夹具中关闭；InputImage 的遥测也要求 ML Kit 上下文。
        com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(
            context, listOf(com.google.mlkit.common.internal.CommonComponentRegistrar())
        )
        val bitmap = AtomicReference<Bitmap>()
        val entered = CompletableDeferred<Unit>()
        val text: Text = mock()
        whenever(text.text).thenReturn(if (mode == "empty") "" else "recognized")
        val task: Task<Text> = mock()
        whenever(task.addOnSuccessListener(any<OnSuccessListener<in Text>>())).thenAnswer { invocation ->
            if (mode != "cancel") invocation.getArgument<OnSuccessListener<Text>>(0).onSuccess(text)
            task
        }
        whenever(task.addOnFailureListener(any())).thenReturn(task)
        val recognizer: TextRecognizer = mock()
        whenever(recognizer.process(any<InputImage>())).thenAnswer { invocation ->
            bitmap.set(invocation.getArgument<InputImage>(0).bitmapInternal)
            entered.complete(Unit)
            when (mode) {
                "error" -> throw IOException("ocr io")
                "throw_cancel" -> throw CancellationException("ocr cancelled")
                else -> task
            }
        }
        replaceStatic(OCRUtils::class.java, "latinRecognizer", recognizer)
        replaceStatic(OCRUtils::class.java, "chineseRecognizer", recognizer)
        val file = imageFile()
        coroutineScope {
            val request = async { FileTools(context).readImage(file.absolutePath) }
            withTimeout(5_000) {
                select<Unit> {
                    entered.onAwait { }
                    request.onAwait { result ->
                        val errors = org.robolectric.shadows.ShadowLog.getLogsForTag("OCRUtils")
                            .joinToString { "${it.msg}: ${it.throwable}" }
                        fail("OCR returned before reaching recognizer: $result; $errors")
                    }
                }
            }
            if (mode == "cancel") request.cancel()
            if (mode == "cancel" || mode == "throw_cancel") {
                withTimeout(1_500) { request.join() }
                assertCancelled { request.await() }
            } else {
                val result = request.await()!!
                assertTrue(result.success)
                assertEquals(if (mode == "empty" || mode == "error") "No text detected in image." else "recognized", (result.result as FileContentData).content)
            }
            assertTrue("decoded bitmap must be recycled for $mode", bitmap.get().isRecycled)
        }
    }

    @Test fun ocrRecyclesDecodedBitmapOnSuccess() = runBlocking { assertOcrRecycle("success") }
    @Test fun ocrRecyclesDecodedBitmapForEmptyText() = runBlocking { assertOcrRecycle("empty") }
    @Test fun ocrRecyclesDecodedBitmapAfterOrdinaryRecognitionError() = runBlocking { assertOcrRecycle("error") }
    @Test fun ocrRecyclesDecodedBitmapWhenSuspendedRecognitionIsCancelled() = runBlocking { assertOcrRecycle("cancel") }
    @Test fun ocrRethrowsRecognitionCancellationAndRecyclesBitmap() = runBlocking { assertOcrRecycle("throw_cancel") }

    private fun readyService() = JSONObject().put("success", true).put("result", JSONObject()
        .put("active", true).put("ready", true).put("services", JSONArray().put(JSONObject()
            .put("name", "service").put("active", true).put("ready", true))))

    private fun assertMcpCancellation(stage: String) = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        var listCount = 0
        var block = true
        val commands = mutableListOf<String>()
        val client = MCPBridgeClient(context, "service", commandSender = { command ->
            val kind = command.getString("command")
            commands.add(kind)
            if (kind == "list") listCount++
            val shouldBlock = when (stage) {
                "connect" -> kind == "list" && listCount == 1
                "isActive" -> kind == "list" && listCount == 2
                "getTools" -> kind == "listtools"
                else -> kind == "toolcall"
            }
            if (block && shouldBlock) {
                entered.complete(Unit)
                try { awaitCancellation() } finally { stopped.complete(Unit) }
            }
            // Force a real dispatcher handoff while the per-service coroutine lock is held.
            withContext(Dispatchers.Default) { yield() }
            if (kind == "list") readyService() else JSONObject().put("success", true)
                .put("result", JSONObject().put("tools", JSONArray()))
        }, dispatcher = Dispatchers.IO)
        val manager = MCPManager { client }
        manager.registerServer("service", "mcp://plugin/service")
        val executor = MCPToolExecutor(context, manager)
        var emitted = false
        val request = async { executor.invokeAndStream(tool("service:write")).collect { emitted = true } }
        withTimeout(5_000) { entered.await() }
        val start = System.nanoTime()
        request.cancel()
        withTimeout(1_500) { request.join(); stopped.await() }
        assertCancelled { request.await() }
        assertFalse(emitted)
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1_500)
        if (stage != "callTool") assertFalse(commands.contains("toolcall"))
        if (stage == "connect") assertFalse(client.isConnected())
        block = false
        assertTrue(withTimeout(5_000) { executor.invokeSuspend(tool("service:write")) }.success)
        assertNull(manager.getLastConnectionFailureReason("service"))
        manager.shutdown()
    }

    @Test fun mcpStreamCancellationAbortsConnectAndAllowsReconnect() = assertMcpCancellation("connect")
    @Test fun mcpStreamCancellationAbortsActiveStatus() = assertMcpCancellation("isActive")
    @Test fun mcpStreamCancellationAbortsToolMetadata() = assertMcpCancellation("getTools")
    @Test fun mcpStreamCancellationAbortsSubmittedToolWithoutFabricatedFailure() = assertMcpCancellation("callTool")

    @Test fun mcpConnectionMutexWaitIsCancellableAndPreservesRegistrationGeneration() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val firstClient = MCPBridgeClient(context, "service", commandSender = {
            entered.complete(Unit)
            release.await()
            readyService()
        }, dispatcher = Dispatchers.IO)
        val freshClient = MCPBridgeClient(context, "service", commandSender = { readyService() }, dispatcher = Dispatchers.IO)
        var calls = 0
        val manager = MCPManager { if (calls++ == 0) firstClient else freshClient }
        manager.registerServer("service", "mcp://old")
        val first = async { manager.getOrCreateClientSuspend("service") }
        withTimeout(5_000) { entered.await() }
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { manager.getOrCreateClientSuspend("service") }
        waiter.cancel()
        withTimeout(1_500) { waiter.join() }
        assertCancelled { waiter.await() }
        manager.unregisterServer("service")
        manager.registerServer("service", "mcp://new")
        val fresh = async(start = CoroutineStart.UNDISPATCHED) { manager.getOrCreateClientSuspend("service") }
        assertEquals(1, calls)
        release.complete(Unit)
        assertNull(withTimeout(5_000) { first.await() })
        assertSame(freshClient, withTimeout(5_000) { fresh.await() })
        assertFalse(firstClient.isConnected())
        assertNull(manager.getLastConnectionFailureReason("service"))
        manager.shutdown()
    }

    @Test fun mcpSuspendParametersMatchSyncRecursiveMapListNullAndPrimitiveConversion() = runBlocking {
        val submitted = mutableListOf<JSONObject>()
        val client = MCPBridgeClient(context, "service", commandSender = { command ->
            if (command.getString("command") == "toolcall") {
                submitted.add(command.getJSONObject("params").getJSONObject("params"))
                JSONObject().put("success", true)
            } else readyService()
        }, dispatcher = Dispatchers.Unconfined)
        val parameters: Map<String, Any> = linkedMapOf(
            "nested" to linkedMapOf<Any, Any?>("list" to listOf(mapOf("value" to 3), true, null, listOf("x", 1.5)), 7 to "ignored"),
            "text" to "literal", "integer" to 4, "number" to 2.5, "boolean" to false,
            "json" to JSONObject().put("native", true), "array" to JSONArray().put(9),
        )
        assertTrue(client.callToolSync("write", parameters)!!.getBoolean("success"))
        assertTrue(client.callTool("write", MCPBridgeClient.toolParametersToJson(parameters))!!.getBoolean("success"))
        assertEquals(submitted[0].toString(), submitted[1].toString())
        val nested = submitted[1].getJSONObject("nested")
        assertFalse(nested.has("7"))
        assertTrue(nested.getJSONArray("list").isNull(2))
        assertEquals(3, nested.getJSONArray("list").getJSONObject(0).getInt("value"))
        val manager = MCPManager { client }
        manager.registerServer("service", "mcp://service")
        assertTrue(MCPToolExecutor(context, manager).invokeSuspend(tool("service:write", "nested" to "{\"list\":[{\"value\":3},true,null,[\"x\",1.5]]}",
            "integer" to "4", "boolean" to "false")).success)
        assertEquals(nested.toString(), submitted.last().getJSONObject("nested").toString())
        assertEquals(4, submitted.last().getInt("integer"))
        assertFalse(submitted.last().getBoolean("boolean"))
        manager.shutdown()
    }

    companion object {
        private val terminalNames = listOf("create_terminal_session", "execute_in_terminal_session", "execute_hidden_terminal_command",
            "close_terminal_session", "input_in_terminal_session", "get_terminal_session_screen")
        private val memoryNames = listOf("query_memory", "get_memory_by_title", "create_memory", "update_memory", "delete_memory", "append_diary",
            "memory_folders", "move_memory", "link_memories", "query_memory_links", "update_memory_link", "delete_memory_link")
    }
}
