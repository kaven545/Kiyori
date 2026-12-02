package com.kiyori.runtime.tools.builtin.standard

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import com.ai.assistance.operit.core.tools.HttpResponseData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.initAndroidPermissionPreferences
import com.kiyori.data.repository.WorkflowRepository
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriNetworkRoute
import com.kiyori.platform.network.KiyoriScriptNetworkCallIdentity
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.EventListener
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.stubbing.Answer
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class CancellableHttpAndToolsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private var originalProxyManager: KiyoriNetworkProxyManager? = null
    private val dispatcher = okhttp3.Dispatcher()
    private val connectionPool = okhttp3.ConnectionPool()

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        originalProxyManager = ReflectionHelpers.getStaticField(KiyoriNetworkProxyManager::class.java, "instance")
    }

    @After fun tearDown() {
        ReflectionHelpers.setStaticField(KiyoriNetworkProxyManager::class.java, "instance", originalProxyManager)
        dispatcher.executorService.shutdownNow()
        connectionPool.evictAll()
        Dispatchers.resetMain()
        StandardHttpTools.clearSharedCookies()
    }

    /** 真实 loopback TCP；收到请求后不发响应，或只发响应头，直到夹具被关闭。 */
    private class DelayedServer(private val sendHeaders: Boolean = false) : Closeable {
        private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        private val release = CountDownLatch(1)
        private val socket = AtomicReference<Socket?>()
        val accepted = CompletableDeferred<Unit>()
        val headersSent = CompletableDeferred<Unit>()
        val failure = AtomicReference<Throwable?>()
        val url = "http://127.0.0.1:${server.localPort}/slow"
        private val worker = thread(name = "wave3-loopback", isDaemon = true) {
            try {
                server.accept().use { peer ->
                    socket.set(peer)
                    accepted.complete(Unit)
                    peer.soTimeout = 5_000
                    val reader = peer.getInputStream().bufferedReader()
                    while (!reader.readLine().isNullOrEmpty()) { /* consume request headers */ }
                    if (sendHeaders) {
                        peer.getOutputStream().apply {
                            write("HTTP/1.1 200 OK\r\nContent-Length: 100\r\nContent-Type: text/plain\r\n\r\n".toByteArray())
                            flush()
                        }
                        headersSent.complete(Unit)
                    }
                    check(release.await(10, TimeUnit.SECONDS)) { "Test failed to release server" }
                }
            } catch (error: Throwable) {
                if (release.count != 0L) {
                    failure.set(error)
                    accepted.completeExceptionally(error)
                    headersSent.completeExceptionally(error)
                }
            }
        }

        override fun close() {
            release.countDown()
            server.close()
            socket.get()?.close()
            worker.join(2_000)
            assertFalse("loopback worker leaked", worker.isAlive)
            failure.get()?.let { throw AssertionError("loopback server failed", it) }
        }
    }

    private fun tool(name: String, vararg parameters: Pair<String, String>) =
        AITool(name, parameters.map { ToolParameter(it.first, it.second) })

    private fun installRoute(configure: (OkHttpClient.Builder) -> Unit) {
        val manager = Mockito.mock(KiyoriNetworkProxyManager::class.java, Answer { invocation ->
            check(invocation.method.name == "applyRoute") { invocation.method.name }
            val builder = invocation.getArgument<OkHttpClient.Builder>(0)
            builder.dispatcher(dispatcher).connectionPool(connectionPool)
            configure(builder)
            KiyoriNetworkRoute.Direct
        })
        ReflectionHelpers.setStaticField(KiyoriNetworkProxyManager::class.java, "instance", manager)
    }

    private suspend fun assertCancellation(action: suspend () -> Any?) {
        try {
            action()
            fail("Cancellation must propagate; no failure ToolResult may be returned")
        } catch (_: CancellationException) { }
    }

    @Test fun awaitCancellationAbortsRealSocketBeforeThirtySecondTimeout() = runBlocking {
        DelayedServer().use { server ->
            val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
            try {
                val call = client.newCall(Request.Builder().url(server.url).build())
                val request = async(Dispatchers.IO) { call.awaitCancellable().use { it.code } }
                withTimeout(5_000) { server.accepted.await() }
                val start = System.nanoTime()
                request.cancel(CancellationException("cancel accepted socket"))
                withTimeout(1_500) { request.join() }
                assertCancellation { request.await() }
                assertTrue(call.isCanceled())
                assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1_500)
            } finally {
                client.dispatcher.executorService.shutdownNow()
                client.connectionPool.evictAll()
            }
        }
    }

    private fun assertHttpToolCancellation(stream: Boolean = false, multipart: Boolean = false, body: Boolean = false) = runBlocking {
        DelayedServer(sendHeaders = body).use { server ->
            val callRef = AtomicReference<Call>()
            val bodyStarted = CompletableDeferred<Unit>()
            installRoute { builder ->
                builder.eventListener(object : EventListener() {
                    override fun callStart(call: Call) { callRef.set(call) }
                })
                if (body) builder.addInterceptor { chain ->
                    val response = chain.proceed(chain.request())
                    val originalBody = response.body
                    val source = object : ForwardingSource(originalBody.source()) {
                        override fun read(sink: Buffer, byteCount: Long): Long {
                            // 在实际阻塞读取之前发信号；OkHttp 的 body-start 事件可能等读取返回才发出。
                            bodyStarted.complete(Unit)
                            return super.read(sink, byteCount)
                        }
                    }.buffer()
                    response.newBuilder().body(object : ResponseBody() {
                        override fun contentType() = originalBody.contentType()
                        override fun contentLength() = originalBody.contentLength()
                        override fun source() = source
                    }).build()
                }
            }
            val tools = StandardHttpTools(context)
            val input = tool(if (multipart) "multipart_request" else "http_request", "url" to server.url,
                "read_timeout" to "30", "connect_timeout" to "30", "retry_on_connection_failure" to "false",
                "form_data" to "{\"field\":\"value\"}")
            val request = async(Dispatchers.IO) {
                when {
                    stream -> tools.httpRequestStream(input).collect()
                    multipart -> tools.multipartRequest(input)
                    else -> tools.httpRequest(input)
                }
            }
            withTimeout(5_000) {
                server.accepted.await()
                if (body) {
                    server.headersSent.await()
                    bodyStarted.await()
                }
            }
            val start = System.nanoTime()
            request.cancel(CancellationException("cancel tool request"))
            withTimeout(1_500) { request.join() }
            assertCancellation { request.await() }
            assertTrue("underlying tool Call must be cancelled", callRef.get().isCanceled())
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1_500)
        }
    }

    @Test fun httpToolCancellationAbortsHeadersWait() = assertHttpToolCancellation()
    @Test fun httpStreamCancellationAbortsHeadersWait() = assertHttpToolCancellation(stream = true)
    @Test fun multipartCancellationAbortsHeadersWait() = assertHttpToolCancellation(multipart = true)
    @Test fun httpToolCancellationAbortsBodyRead() = assertHttpToolCancellation(body = true)
    @Test fun httpStreamCancellationAbortsBodyRead() = assertHttpToolCancellation(stream = true, body = true)
    @Test fun multipartCancellationAbortsBodyRead() = assertHttpToolCancellation(multipart = true, body = true)

    private class TrackingBody : ResponseBody() {
        val closed = AtomicBoolean(false)
        private val input = object : ForwardingSource(Buffer().writeUtf8("response")) {
            override fun close() { closed.set(true); super.close() }
        }.buffer()
        override fun contentType(): MediaType? = null
        override fun contentLength() = 8L
        override fun source(): BufferedSource = input
    }

    /** 回调完全由测试驱动，用调度器隔离“收到响应”和“调用者接收响应”，不依靠 sleep 猜竞态。 */
    private class ControlledCall : Call by OkHttpClient().newCall(Request.Builder().url("http://127.0.0.1/").build()) {
        lateinit var callback: Callback
        private var cancelled = false
        private var executed = false
        override fun request() = Request.Builder().url("http://127.0.0.1/").build()
        override fun execute(): Response = error("await must enqueue")
        override fun enqueue(responseCallback: Callback) { executed = true; callback = responseCallback }
        override fun cancel() { cancelled = true }
        override fun isCanceled() = cancelled
        override fun isExecuted() = executed
        override fun timeout() = Timeout()
        override fun clone(): Call = ControlledCall()
        fun respond(body: ResponseBody) {
            callback.onResponse(this, Response.Builder().request(request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(body).build())
        }
    }

    @Test fun responseDeliveredAfterCancelIsClosed() = runTest {
        val call = ControlledCall()
        val request = async(start = CoroutineStart.UNDISPATCHED) { call.awaitCancellable() }
        request.cancel()
        val body = TrackingBody()
        call.respond(body)
        runCurrent()
        assertCancellation { request.await() }
        assertTrue(call.isCanceled())
        assertTrue(body.closed.get())
    }

    @Test fun responseResumedBeforeCancellationButNotConsumedIsClosed() = runTest {
        val call = ControlledCall()
        val request = async(start = CoroutineStart.UNDISPATCHED) { call.awaitCancellable() }
        val body = TrackingBody()
        call.respond(body)
        request.cancel()
        runCurrent()
        assertCancellation { request.await() }
        assertTrue(call.isCanceled())
        assertTrue(body.closed.get())
    }

    @Test fun failureAfterCancellationDoesNotResumeCancelledContinuation() = runTest {
        val call = ControlledCall()
        val request = async(start = CoroutineStart.UNDISPATCHED) { call.awaitCancellable() }
        request.cancel()
        call.callback.onFailure(call, IOException("socket cancelled"))
        runCurrent()
        assertCancellation { request.await() }
        assertTrue(call.isCanceled())
    }

    @Test fun ordinaryNetworkFailureRetainsOriginalException() = runTest {
        supervisorScope {
            val call = ControlledCall()
            val failure = IOException("connection refused")
            val request = async(start = CoroutineStart.UNDISPATCHED) { call.awaitCancellable() }
            call.callback.onFailure(call, failure)
            try { request.await(); fail("Expected IOException") } catch (actual: IOException) { assertEquals(failure.message, actual.message) }
        }
    }

    @Test fun responseClosesWhenBodyProcessingFails() = runTest {
        supervisorScope {
            val call = ControlledCall()
            val failure = IOException("decode failed")
            val request = async(start = CoroutineStart.UNDISPATCHED) {
                call.useCancellableResponse { throw failure }
            }
            val body = TrackingBody()
            call.respond(body)
            try { request.await(); fail("Expected IOException") } catch (actual: IOException) { assertEquals(failure.message, actual.message) }
            assertTrue(body.closed.get())
        }
    }

    @Test fun responseClosesOnSuccessWithoutCancellingCompletedCall() = runTest {
        val call = ControlledCall()
        val request = async(start = CoroutineStart.UNDISPATCHED) { call.useCancellableResponse { it.body.string() } }
        val body = TrackingBody()
        call.respond(body)
        assertEquals("response", request.await())
        assertTrue(body.closed.get())
        assertFalse(call.isCanceled())
    }

    @Test fun normalHttpStatusAndPayloadRemainIntact() = runBlocking {
        installRoute { builder ->
            builder.addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(418).message("Teapot").header("X-Fixture", "preserved")
                    .body(object : ResponseBody() {
                        override fun contentType(): MediaType? = null
                        override fun contentLength() = 8L
                        override fun source() = Buffer().writeUtf8("response")
                    }).build()
            }
        }
        val result = StandardHttpTools(context).httpRequest(tool("http_request", "url" to "http://127.0.0.1/"))
        assertTrue(result.success)
        val payload = result.result as HttpResponseData
        assertEquals(418, payload.statusCode)
        assertEquals("Teapot", payload.statusMessage)
        assertEquals("response", payload.content)
        assertEquals("preserved", payload.headers["X-Fixture"])
    }

    @Test fun ordinaryHttpErrorMessageIsUnchanged() = runBlocking {
        installRoute { builder -> builder.addInterceptor { throw IOException("fixture IO") } }
        val result = StandardHttpTools(context).httpRequest(tool("http_request", "url" to "http://127.0.0.1/"))
        assertFalse(result.success)
        assertEquals("Error executing HTTP request: fixture IO", result.error)
    }

    @Test fun httpAndWebVisitRethrowCancellationFromRouting() = runBlocking {
        installRoute { throw CancellationException("routing cancelled") }
        assertCancellation { StandardHttpTools(context).httpRequest(tool("http_request", "url" to "http://127.0.0.1/")) }
        assertCancellation {
            StandardWebVisitTool(context).invoke(tool("visit_web", "url" to "http://127.0.0.1/",
                KiyoriScriptNetworkCallIdentity.INTERNAL_PACKAGE_PARAMETER to "fixture"))
        }
    }

    @Test fun safNestedMetadataQueryRethrowsCancellation() = runBlocking {
        val resolver = Mockito.mock(ContentResolver::class.java, Answer { throw CancellationException("provider cancelled") })
        val wrapped = object : ContextWrapper(context) { override fun getContentResolver() = resolver }
        val tools = SafFileSystemTools(wrapped, Mockito.mock(ApiPreferences::class.java))
        assertCancellation { tools.fileExists(tool("file_exists", "path" to "content://fixture/document/a")) }
    }

    @Test fun systemToolRethrowsCancellationBeforeConstructingError() = runBlocking {
        val wrapped = object : ContextWrapper(context) {
            override fun getPackageManager(): PackageManager = throw CancellationException("package query cancelled")
        }
        assertCancellation { StandardSystemOperationTools(wrapped).listInstalledApps(tool("list_installed_apps")) }
    }

    @Test fun workflowToolRethrowsRepositoryCancellation() = runBlocking {
        val tools = StandardWorkflowTools(context)
        val repository = Mockito.mock(WorkflowRepository::class.java, Answer { throw CancellationException("repository cancelled") })
        ReflectionHelpers.setField(tools, "workflowRepository", repository)
        assertCancellation { tools.getAllWorkflows(tool("get_all_workflows")) }
    }

    @Test fun workflowRethrowsCancellationCarriedInsideResult() = runBlocking {
        val tools = StandardWorkflowTools(context)
        val repository = Mockito.mock(WorkflowRepository::class.java, Answer {
            repositoryFailure(CancellationException("repository cancelled"))
        })
        ReflectionHelpers.setField(tools, "workflowRepository", repository)
        assertCancellation { tools.getAllWorkflows(tool("get_all_workflows")) }
    }

    @Test fun workflowOrdinaryResultFailureKeepsMessageAndDto() = runBlocking {
        val tools = StandardWorkflowTools(context)
        val repository = Mockito.mock(WorkflowRepository::class.java, Answer {
            repositoryFailure(IOException("fixture IO"))
        })
        ReflectionHelpers.setField(tools, "workflowRepository", repository)
        val result = tools.getAllWorkflows(tool("get_all_workflows"))
        assertFalse(result.success)
        assertEquals("Failed to get workflow list: fixture IO", result.error)
        assertTrue(result.result is com.ai.assistance.operit.core.tools.WorkflowListResultData)
    }

    // 挂起仓库方法的 JVM ABI 返回 unboxed Result；Mockito 的通用 Answer 必须提供相同表示。
    private fun repositoryFailure(error: Throwable): Any? =
        Result::class.java.getMethod("unbox-impl").invoke(Result.failure<Any>(error))

    @Test fun softwareSettingsRethrowsCancellationFromPreferenceFlow() = runBlocking {
        Mockito.mockConstruction(SpeechServicesPreferences::class.java) { mock, _ ->
            Mockito.`when`(mock.ttsServiceTypeFlow).thenReturn(flow { throw CancellationException("preferences cancelled") })
        }.use {
            assertCancellation { StandardSoftwareSettingsModifyTools(context).getSpeechServicesConfig(tool("get_speech_services_config")) }
        }
    }

    @Test fun characterSettingsRethrowsBothListAndOperationCancellation() = runBlocking {
        val tools = StandardCharacterCardSettingsTools(context)
        val manager = Mockito.mock(CharacterCardManager::class.java, Answer { throw CancellationException("card lookup cancelled") })
        ReflectionHelpers.setField(tools, "characterCardManager", manager)
        assertCancellation { tools.listCharacterCards(tool("list_character_cards")) }
        assertCancellation { tools.getCharacterCard(tool("get_character_card", "character_card_id" to "fixture")) }
    }

    @Test fun intentAndBroadcastRethrowCancellationFromMainThreadAction() = runBlocking {
        initAndroidPermissionPreferences(context)
        com.kiyori.runtime.tools.system.AndroidShellExecutor.clearPreferredPermissionLevelCache()
        val wrapped = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) { throw CancellationException("activity cancelled") }
            override fun sendBroadcast(intent: Intent) { throw CancellationException("broadcast cancelled") }
        }
        assertCancellation { StandardIntentToolExecutor(wrapped).invoke(tool("intent", "action" to "fixture.action")) }
        assertCancellation { StandardSendBroadcastToolExecutor(wrapped).invoke(tool("send_broadcast", "action" to "fixture.action")) }
    }
}
