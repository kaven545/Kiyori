package com.kiyori.platform.network

import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankVectorIndex
import com.kiyori.runtime.api.chat.llmprovider.ChatGptPlanTransport
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ServiceRouteAssemblyTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun reply(request: Request, code: Int, body: String): Response = Response.Builder()
        .request(request)
        .protocol(Protocol.HTTP_1_1)
        .code(code)
        .message("fixture")
        .body(body.toResponseBody())
        .build()

    @Test
    fun missingContextDoesNotPublishADirectClient() {
        val missing = RequiredNetworkRoute { module, builder -> requiredRoutedBuilder(null, module, builder) }
        assertThrows(IllegalStateException::class.java) {
            ChatGptPlanTransport.buildRestrictedClient(missing)
        }
        val index = QuestionBankVectorIndex(temporary.root, missing)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { index.testConnection("https://embedding.invalid", "", "fixture") }
        }
    }

    @Test
    fun planKeepsOrderedSystemCandidatesAndRejectsAnEmptyDecision() {
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("proxy.invalid", 8080))
        var candidates = listOf(proxy, Proxy.NO_PROXY)
        val platform = object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> = candidates
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
        }
        val selector = KiyoriSystemProxySelector { platform }
        val route = RequiredNetworkRoute { module, builder ->
            assertEquals(KiyoriNetworkModule.AI_SERVICES, module)
            builder.proxySelector(selector)
        }
        val client = ChatGptPlanTransport.buildRestrictedClient(route)
        val uri = URI("https://api.openai.com/v1/responses")
        assertNull(client.proxy)
        assertSame(selector, client.proxySelector)
        assertEquals(listOf(proxy, Proxy.NO_PROXY), client.proxySelector.select(uri))
        candidates = listOf(Proxy.NO_PROXY)
        assertEquals(candidates, client.proxySelector.select(uri))
        candidates = emptyList()
        assertThrows(IllegalStateException::class.java) { client.proxySelector.select(uri) }
        val cancelled = CancellationException("cancelled during assembly")
        val failure = assertThrows(CancellationException::class.java) {
            ChatGptPlanTransport.buildRestrictedClient(RequiredNetworkRoute { _, _ -> throw cancelled })
        }
        assertSame(cancelled, failure)
    }

    @Test
    fun planStillFiltersBeforeTransportAndNeverFollowsRedirects() {
        val seen = mutableListOf<Request>()
        val client = ChatGptPlanTransport.buildRestrictedClient(
            RequiredNetworkRoute { _, builder -> builder.proxy(Proxy.NO_PROXY) }
        ).newBuilder().addInterceptor { chain ->
            seen.add(chain.request())
            reply(chain.request(), 307, "")
        }.build()
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertFalse(client.retryOnConnectionFailure)
        val request = Request.Builder()
            .url("https://api.openai.com/v1/responses")
            .post("{}".toRequestBody())
            .header("Accept", "text/event-stream")
            .header("X-Fixture", "remove")
            .build()
        val other = request.newBuilder().url("https://relay.invalid/v1/responses").build()
        assertThrows(IOException::class.java) { client.newCall(other).execute().close() }
        assertEquals(0, seen.size)
        val redirect = assertThrows(IOException::class.java) { client.newCall(request).execute().close() }
        assertEquals("PLAN_REDIRECT_REJECTED", redirect.message)
        assertEquals("text/event-stream", seen.single().header("Accept"))
        assertNull(seen.single().header("X-Fixture"))
    }

    @Test
    fun vectorRequestStopsOnMissingOrInvalidDynamicConfiguration() {
        val calls = AtomicInteger()
        var fixture: OkHttpClient? = null
        val index = QuestionBankVectorIndex(temporary.root) { _, builder ->
            val routed = builder.addInterceptor { chain ->
                when (calls.incrementAndGet()) {
                    1 -> throw KiyoriNetworkException(KiyoriNetworkErrorCode.CONFIG_INVALID, "invalid")
                    2 -> throw KiyoriNetworkException(KiyoriNetworkErrorCode.CONFIG_MISSING, "missing")
                    else -> reply(chain.request(), 200, """{"data":[{"index":0,"embedding":[1.0,0.0]}]}""")
                }
            }.build()
            fixture = routed
            routed.newBuilder()
        }
        fun probe() = runBlocking { index.testConnection("https://embedding.invalid", "", "fixture").first }
        try {
            val errors = listOf(KiyoriNetworkErrorCode.CONFIG_INVALID, KiyoriNetworkErrorCode.CONFIG_MISSING)
            for ((offset, expected) in errors.withIndex()) {
                val error = assertThrows(KiyoriNetworkException::class.java) { probe() }
                assertEquals(expected, error.code)
                assertEquals(offset + 1, calls.get())
            }
            assertEquals(2, probe())
            assertEquals(3, calls.get())
        } finally {
            fixture?.dispatcher?.executorService?.shutdown()
            fixture?.connectionPool?.evictAll()
        }
    }

    @Test
    fun vectorAssemblyRetriesOnlyOnTheNextRequestAndCachesOnlySuccess() {
        val assemblies = AtomicInteger()
        val calls = AtomicInteger()
        var fixture: OkHttpClient? = null
        val index = QuestionBankVectorIndex(temporary.root) { module, builder ->
            assertEquals(KiyoriNetworkModule.AI_SERVICES, module)
            when (assemblies.incrementAndGet()) {
                1 -> throw IOException("route unavailable")
                2 -> throw CancellationException("assembly cancelled")
            }
            val routed = builder.proxy(Proxy.NO_PROXY).addInterceptor { chain ->
                calls.incrementAndGet()
                reply(chain.request(), 200, """{"data":[{"index":0,"embedding":[1.0,0.0]}]}""")
            }.build()
            fixture = routed
            assertEquals(16, routed.dispatcher.maxRequests)
            assertEquals(12, routed.dispatcher.maxRequestsPerHost)
            assertEquals(20_000, routed.connectTimeoutMillis)
            assertEquals(90_000, routed.readTimeoutMillis)
            assertEquals(30_000, routed.writeTimeoutMillis)
            routed.newBuilder()
        }
        fun probe() = runBlocking { index.testConnection("https://embedding.invalid", "", "fixture").first }

        try {
            assertThrows(IOException::class.java) { probe() }
            assertEquals(1, assemblies.get())
            assertThrows(CancellationException::class.java) { probe() }
            assertEquals(2, assemblies.get())
            assertEquals(0, calls.get())
            assertEquals(2, probe())
            assertEquals(2, probe())
            assertEquals(3, assemblies.get())
            assertEquals(2, calls.get())
        } finally {
            fixture?.dispatcher?.executorService?.shutdown()
            fixture?.connectionPool?.evictAll()
        }
    }
}
