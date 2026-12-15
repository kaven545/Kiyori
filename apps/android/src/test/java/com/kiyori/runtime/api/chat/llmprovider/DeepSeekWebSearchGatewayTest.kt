package com.kiyori.runtime.api.chat.llmprovider

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DeepSeekWebSearchGatewayTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    @Test
    fun sendsExactlyOneFixedPostWithHostAuthenticationAndAllowedFields() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(successBody(JSONArray().put(resultItem()))))
        val gateway = gateway()
        val request =
            DeepSeekWebSearchEffectiveRequest(
                requestId = "dss_test",
                query = "DeepSeek 搜索",
                count = 5,
                needContent = true,
                oriQuestion = "原始问题",
            )

        val execution = gateway.execute(binding(), request)

        assertEquals(1, execution.result.resultCount)
        assertEquals("Example", execution.result.results.single().title)
        assertEquals("https://example.com/a", execution.result.results.single().url)
        assertEquals(1, execution.result.results.single().rank)
        assertEquals(1, execution.result.executionDiagnostics.attempts)
        val recorded = server.takeRequest(1, TimeUnit.SECONDS)
        assertNotNull(recorded)
        requireNotNull(recorded)
        assertEquals("POST", recorded.method)
        assertEquals("/v1/tools/search", recorded.path)
        assertEquals("Bearer test-key", recorded.getHeader("Authorization"))
        assertEquals("application/json", recorded.getHeader("Accept"))
        assertEquals("application/json", recorded.getHeader("Content-Type"))
        val payload = JSONObject(recorded.body.readUtf8())
        assertEquals("DeepSeek 搜索", payload.getString("query"))
        assertEquals(5, payload.getInt("count"))
        assertTrue(payload.getBoolean("need_content"))
        assertEquals("原始问题", payload.getString("ori_question"))
        assertEquals(setOf("query", "count", "need_content", "ori_question"), payload.keys().asSequence().toSet())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun retries429and5xxWithBoundedRetryAfterAndReportsAttempts() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Retry-After", "1")
                .setBody("""{"error":{"type":"rate_limit_error","code":"rate_limited"}}"""),
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(503)
                .setHeader("Retry-After", "120")
                .setBody("""{"error":{"type":"server_error","code":"busy"}}"""),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"results":[]}"""))
        val delays = mutableListOf<Long>()
        val gateway = gateway(retrySleeper = { waitMs -> delays += waitMs })

        val execution = gateway.execute(binding(), effectiveRequest(requestId = "dss_retry"))

        assertEquals(0, execution.result.resultCount)
        assertEquals(3, execution.result.executionDiagnostics.attempts)
        assertEquals(11_000L, execution.result.executionDiagnostics.retryWaitMs)
        assertEquals(listOf(1_000L, 10_000L), delays)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun stopsAfterThreeRetryableAttemptsWithStructuredFailure() = runBlocking {
        repeat(3) {
            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":{"type":"server_error"}}"""))
        }
        val delays = mutableListOf<Long>()
        val gateway = gateway(retrySleeper = { waitMs -> delays += waitMs })

        val failure = failureOf {
            gateway.execute(binding(), effectiveRequest(requestId = "dss_500"))
        }

        assertEquals(DeepSeekWebSearchErrorCode.HTTP_FAILURE, failure.code)
        assertEquals(500, failure.httpStatus)
        assertEquals(3, failure.attempts)
        assertEquals(1_500L, failure.retryWaitMs ?: -1L)
        assertEquals(listOf(500L, 1_000L), delays)
        assertEquals(3, server.requestCount)
        assertTrue(failure.toJson("dss_500").toString().contains("\"attempts\":3"))
    }

    @Test
    fun rateLimitedAfterThreeAttemptsKeepsRateLimitedCode() = runBlocking {
        repeat(3) {
            server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"type":"rate_limit_error"}}"""))
        }
        val delays = mutableListOf<Long>()
        val gateway = gateway(retrySleeper = { waitMs -> delays += waitMs })

        val failure = failureOf {
            gateway.execute(binding(), effectiveRequest(requestId = "dss_429"))
        }

        assertEquals(DeepSeekWebSearchErrorCode.RATE_LIMITED, failure.code)
        assertEquals(429, failure.httpStatus)
        assertEquals(3, failure.attempts)
        assertEquals(listOf(500L, 1_000L), delays)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun doesNotRetryRedirectsOrOther4xxAndNeverLeaksKeysOrErrorBody() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", "/redirected"))
        val redirect = gateway().executeExpectingFailure(binding(), effectiveRequest(requestId = "dss_redirect"))
        assertEquals(DeepSeekWebSearchErrorCode.HTTP_FAILURE, redirect.code)
        assertEquals(307, redirect.httpStatus)
        assertEquals(1, redirect.attempts)
        assertEquals(1, server.requestCount)
        assertNull(server.takeRequest(100, TimeUnit.MILLISECONDS)?.let { request -> if (request.path == "/redirected") request else null })

        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"error":{"type":"authentication_error","code":"invalid_api_key","message":"Incorrect API key provided: test-key <script>untrusted</script>"}}"""),
        )
        val auth = gateway().executeExpectingFailure(binding(), effectiveRequest(requestId = "dss_401"))
        assertEquals(DeepSeekWebSearchErrorCode.API_KEY_INVALID, auth.code)
        assertEquals(401, auth.httpStatus)
        assertEquals(1, auth.attempts)
        assertEquals("authentication_error", auth.providerErrorType)
        assertEquals("invalid_api_key", auth.providerErrorCode)
        val serialized = auth.toJson("dss_401").toString()
        assertFalse(serialized.contains("test-key"))
        assertFalse(serialized.contains("untrusted"))
        assertFalse(checkNotNull(server.takeRequest(1, TimeUnit.SECONDS)).body.readUtf8().contains("test-key"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun mapsInsufficientBalanceAndDoesNotRetry402() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(402).setBody("""{"error":{"type":"insufficient_balance","code":"insufficient_balance"}}"""))
        val failure = failureOf {
            gateway().execute(binding(), effectiveRequest(requestId = "dss_402"))
        }
        assertEquals(DeepSeekWebSearchErrorCode.INSUFFICIENT_BALANCE, failure.code)
        assertEquals(402, failure.httpStatus)
        assertEquals(1, failure.attempts)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun malformedJsonMissingResultsAndOversizedResponseAreNotRetried() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{broken"))
        val invalidJson = failureOf {
            gateway().execute(binding(), effectiveRequest(requestId = "dss_bad_json"))
        }
        assertEquals(DeepSeekWebSearchErrorCode.RESPONSE_SCHEMA_INVALID, invalidJson.code)
        assertEquals(1, invalidJson.attempts)
        assertEquals(1, server.requestCount)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"error":"not a results object"}"""))
        val missingResults = failureOf {
            gateway().execute(binding(), effectiveRequest(requestId = "dss_no_results"))
        }
        assertEquals(DeepSeekWebSearchErrorCode.RESPONSE_SCHEMA_INVALID, missingResults.code)
        assertEquals(1, missingResults.attempts)
        assertEquals(2, server.requestCount)

        server.enqueue(MockResponse().setResponseCode(200).setBody("x".repeat(DeepSeekWebSearchContract.MAX_RESPONSE_BYTES.toInt() + 1)))
        val tooLarge = failureOf {
            gateway().execute(binding(), effectiveRequest(requestId = "dss_large"))
        }
        assertEquals(DeepSeekWebSearchErrorCode.RESPONSE_TOO_LARGE, tooLarge.code)
        assertEquals(1, tooLarge.attempts)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun cancellingAnActiveAttemptReportsRequestCancelledAndStopsTransport() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val gateway = gateway()
        val lifecycle = DeepSeekWebSearchRequestLifecycle("dss_cancel")
        val deferred =
            async(Dispatchers.IO) {
                runCatching {
                    gateway.execute(binding(timeoutSeconds = 30), effectiveRequest(requestId = "dss_cancel"), lifecycle)
                }.exceptionOrNull()
            }
        server.takeRequest(2, TimeUnit.SECONDS)
        assertTrue(lifecycle.requestCancellation(DeepSeekWebSearchCancellationOwner.TOOLPKG, "user cancelled"))
        assertTrue(gateway.cancelTransport("dss_cancel"))
        val failure = withContext(Dispatchers.IO) { deferred.await() } as DeepSeekWebSearchException
        assertEquals(DeepSeekWebSearchErrorCode.REQUEST_CANCELLED, failure.code)
        assertEquals(1, failure.attempts)
        assertEquals("toolpkg", failure.cancelOwner)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun timeoutIsNotRetriedAndReportsAttempts() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val failure = failureOf {
            gateway().execute(binding(timeoutSeconds = 1), effectiveRequest(requestId = "dss_timeout"))
        }
        assertEquals(DeepSeekWebSearchErrorCode.REQUEST_TIMEOUT, failure.code)
        assertEquals(1, failure.attempts)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun cancellationDuringRetryWaitPropagatesAsCancellation() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503).setBody("{}"))
        val gateway =
            gateway(
                retrySleeper = { throw CancellationException("cancelled during retry wait") },
            )
        val failure =
            runCatching {
                gateway.execute(binding(), effectiveRequest(requestId = "dss_retry_cancel"))
            }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(1, server.requestCount)
    }

    private suspend fun DeepSeekWebSearchGateway.executeExpectingFailure(
        binding: DeepSeekWebSearchBinding,
        request: DeepSeekWebSearchEffectiveRequest,
    ): DeepSeekWebSearchException =
        try {
            execute(binding, request)
            throw AssertionError("Expected DeepSeekWebSearchException")
        } catch (error: DeepSeekWebSearchException) {
            error
        }

    private suspend fun failureOf(block: suspend () -> Any?): DeepSeekWebSearchException =
        try {
            block()
            throw AssertionError("Expected DeepSeekWebSearchException")
        } catch (error: DeepSeekWebSearchException) {
            error
        }

    private fun gateway(
        retrySleeper: suspend (Long) -> Unit = {},
    ): DeepSeekWebSearchGateway =
        DeepSeekWebSearchGateway(
            baseHttpClient = OkHttpClient(),
            endpoint = server.url("/v1/tools/search").toString(),
            retrySleeper = retrySleeper,
            nowMs = { 1_000_000L },
        )

    private fun binding(timeoutSeconds: Int = 30): DeepSeekWebSearchBinding =
        DeepSeekWebSearchBinding(
            toolPkgId = DeepSeekWebSearchContract.TOOLPKG_ID,
            apiKey = "test-key",
            defaultCount = 10,
            needContent = false,
            timeoutSeconds = timeoutSeconds,
        )

    private fun effectiveRequest(
        requestId: String,
        query: String = "DeepSeek 搜索",
        count: Int = 10,
        needContent: Boolean = false,
        oriQuestion: String? = null,
    ): DeepSeekWebSearchEffectiveRequest =
        DeepSeekWebSearchEffectiveRequest(
            requestId = requestId,
            query = query,
            count = count,
            needContent = needContent,
            oriQuestion = oriQuestion,
        )

    private fun successBody(results: JSONArray): String =
        JSONObject().put("results", results).toString()

    private fun resultItem(): JSONObject =
        JSONObject()
            .put("title", "Example")
            .put("url", "https://example.com/a")
            .put("snippet", "snippet")
            .put("summary", "summary")
            .put("content", "")
            .put("site_name", "Example")
            .put("site_icon", JSONObject.NULL)
            .put("date", "2026-01-01T00:00:00+00:00")
            .put("authority", 3)
            .put("rerank_score", 2.4)
}
