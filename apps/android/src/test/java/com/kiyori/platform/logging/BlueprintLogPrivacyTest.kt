package com.kiyori.platform.logging

import com.ai.assistance.operit.data.model.ApiProviderType
import com.kiyori.feature.token.webview.DeepseekJsInterface
import com.kiyori.feature.token.webview.JsScripts
import com.kiyori.platform.util.HttpLogSanitizer
import com.kiyori.runtime.api.chat.llmprovider.LlmNetworkEventListenerFactory
import com.kiyori.runtime.api.chat.llmprovider.ModelListFetcher
import okhttp3.Call
import okhttp3.Headers
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy

class BlueprintLogPrivacyTest {
    private val marker = "fixtureZebra947"

    @Test
    fun jsScriptsEmitNoConsoleCallsOrHardcodedTokens() {
        val scripts =
            listOf(
                JsScripts.getPageInfoScript(),
                JsScripts.getApiKeysScript(),
                JsScripts.deleteKeyScript("track-$marker"),
                JsScripts.getAuthTokenScript(),
                JsScripts.injectTokenExtractorScript(),
            )

        scripts.forEach { script ->
            assertFalse("Script must not invoke console.*", script.contains("console."))
            assertFalse("Script must not fall back to hardcoded token", script.contains("Using hardcoded token"))
        }

        val apiKeysScript = JsScripts.getApiKeysScript()
        assertTrue(apiKeysScript.contains("""if (!token) { Android.onError("AUTH_REQUIRED"); return; }"""))
        assertTrue(apiKeysScript.contains("""Android.onError("KEY_DELIVERY_FAILED")"""))
        assertTrue(apiKeysScript.contains("""Android.onError("INVALID_RESPONSE")"""))
        assertTrue(apiKeysScript.contains("""Android.onError("KEY_FETCH_FAILED")"""))

        val deleteKeyScript = JsScripts.deleteKeyScript("track-id")
        assertTrue(deleteKeyScript.contains("""if (!token) { Android.onError("AUTH_REQUIRED"); return; }"""))
        assertTrue(deleteKeyScript.contains("""Android.onError("KEY_DELETE_FAILED")"""))

        val authTokenScript = JsScripts.getAuthTokenScript()
        assertFalse(authTokenScript.contains("document.cookie"))
        assertFalse(authTokenScript.contains("localStorage"))
        assertFalse(authTokenScript.contains("sessionStorage"))
    }

    @Test
    fun deepseekJsInterfaceRedactsPayloadsAndCallbackExceptions() {
        val receivedKeys = mutableListOf<String>()
        val createdKeys = mutableListOf<String>()
        val deletedFlags = mutableListOf<Boolean>()
        val errors = mutableListOf<String>()
        val logged = mutableListOf<String>()

        val bridge =
            DeepseekJsInterface(
                onKeysReceived = { receivedKeys.add(it) },
                onKeyCreated = { createdKeys.add(it) },
                onKeyDeleted = { deletedFlags.add(it) },
                onError = { errors.add(it) },
            )

        Mockito.mockStatic(KiyoriLogger::class.java).use { logger ->
            logger.`when`<Int> { KiyoriLogger.d(any(), any()) }.thenAnswer { inv ->
                logged.add(inv.getArgument<String>(1))
                0
            }
            logger.`when`<Int> { KiyoriLogger.e(any(), any()) }.thenAnswer { inv ->
                logged.add(inv.getArgument<String>(1))
                0
            }
            logger.`when`<Int> { KiyoriLogger.e(any(), any(), any()) }.thenAnswer {
                throw AssertionError("DeepseekJsInterface must not pass Throwable to KiyoriLogger.e")
            }

            bridge.onKeysReceived("""{"api_keys":[{"key":"$marker"}]}""")
            bridge.onKeyCreated("sk-$marker")
            bridge.onKeyDeleted(true)
            bridge.onError("raw-error-$marker")
        }

        assertEquals(listOf("""{"api_keys":[{"key":"$marker"}]}"""), receivedKeys)
        assertEquals(listOf("sk-$marker"), createdKeys)
        assertEquals(listOf(true), deletedFlags)
        assertEquals(listOf("raw-error-$marker"), errors)
        assertEquals(
            listOf("keys received", "key created", "Key deleted: true", "bridge failure"),
            logged,
        )
        logged.forEach { msg -> assertFalse(msg.contains(marker)) }
    }

    @Test
    fun deepseekJsInterfaceCallbackFailureLogsOnlyExceptionType() {
        val errors = mutableListOf<String>()
        val logged = mutableListOf<String>()
        val bridge =
            DeepseekJsInterface(
                onKeysReceived = {
                    throw IllegalStateException(
                        "outer-$marker",
                        IllegalArgumentException("cause-$marker"),
                    )
                },
                onKeyCreated = {},
                onKeyDeleted = {},
                onError = { errors.add(it) },
            )

        Mockito.mockStatic(KiyoriLogger::class.java).use { logger ->
            logger.`when`<Int> { KiyoriLogger.d(any(), any()) }.thenAnswer { inv ->
                logged.add(inv.getArgument<String>(1))
                0
            }
            logger.`when`<Int> { KiyoriLogger.e(any(), any()) }.thenAnswer { inv ->
                logged.add(inv.getArgument<String>(1))
                0
            }
            logger.`when`<Int> { KiyoriLogger.e(any(), any(), any()) }.thenAnswer {
                throw AssertionError("Callback failure must not pass Throwable to KiyoriLogger.e")
            }

            bridge.onKeysReceived("payload-$marker")
        }

        assertEquals(1, errors.size)
        assertEquals(
            listOf("keys received", "bridge callback failed type=IllegalStateException"),
            logged,
        )
        logged.forEach { msg -> assertFalse(msg.contains(marker)) }
    }

    @Test
    fun modelListFetcherUrlLogsNeverExposeEndpointCredentialsOrPaths() {
        val logged = mutableListOf<String>()
        val endpoint =
            "https://user:$marker@relay.example/tenant/$marker/v1/chat/completions?custom=$marker#$marker"

        val derivedUrl =
            Mockito.mockStatic(KiyoriLogger::class.java).use { logger ->
                logger.`when`<Int> { KiyoriLogger.d(any(), any()) }.thenAnswer { inv ->
                    logged.add(inv.getArgument<String>(1))
                    0
                }
                logger.`when`<Int> { KiyoriLogger.e(any(), any()) }.thenAnswer { inv ->
                    logged.add(inv.getArgument<String>(1))
                    0
                }
                ModelListFetcher.getModelsListUrl(endpoint, ApiProviderType.OPENAI_GENERIC)
            }

        assertEquals(
            "https://user:$marker@relay.example/tenant/$marker/v1/models?custom=$marker#$marker",
            derivedUrl,
        )
        assertEquals(
            listOf(
                "model url start provider=OPENAI_GENERIC",
                "model base versioned",
                "model url ready",
            ),
            logged,
        )
        logged.forEach { msg ->
            assertFalse(msg.contains(marker))
            assertFalse(msg.contains("://"))
        }
    }

    @Test
    fun httpTraceListenerRedactsRequestPathsHostsAddressesAndReasonPhrase() {
        val request =
            Request.Builder()
                .url("https://$marker.example:8443/private/$marker?token=$marker")
                .get()
                .build()
        val response =
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(403)
                .message("Forbidden $marker")
                .build()
        val call = mock<Call>()
        whenever(call.request()).thenReturn(request)
        val address = InetAddress.getByAddress(byteArrayOf(10, 99, 88, 77))
        val socketAddress = InetSocketAddress(address, 8443)
        val logged = mutableListOf<String>()

        Mockito.mockStatic(KiyoriLogger::class.java).use { logger ->
            logger.`when`<Int> { KiyoriLogger.d(any(), any()) }.thenAnswer { inv ->
                logged.add(inv.getArgument<String>(1))
                0
            }
            logger.`when`<Int> { KiyoriLogger.e(any(), any()) }.thenAnswer { inv ->
                logged.add(inv.getArgument<String>(1))
                0
            }

            val listener = LlmNetworkEventListenerFactory.create(call)
            listener.callStart(call)
            listener.dnsStart(call, "$marker.example")
            listener.dnsEnd(call, "$marker.example", listOf(address))
            listener.connectStart(call, socketAddress, Proxy.NO_PROXY)
            listener.connectEnd(call, socketAddress, Proxy.NO_PROXY, Protocol.HTTP_2)
            listener.connectFailed(call, socketAddress, Proxy.NO_PROXY, Protocol.HTTP_2, IOException("boom-$marker"))
            listener.requestHeadersEnd(call, request)
            listener.responseHeadersEnd(call, response)
        }

        assertTrue(logged.any { it.endsWith("| GET bodyBytes=-1") })
        assertTrue(logged.any { it.endsWith("| code=403") })
        assertTrue(logged.any { it.endsWith("| addressCount=1") })
        logged.forEach { msg ->
            assertFalse("Trace leaked marker: $msg", msg.contains(marker))
            assertFalse("Trace leaked IP: $msg", msg.contains("10.99.88.77"))
            assertFalse("Trace leaked scheme: $msg", msg.contains("://"))
        }

        Mockito.mockStatic(KiyoriLogger::class.java).use { logger ->
            val silent = LlmNetworkEventListenerFactory.silent().create(call)
            silent.callStart(call)
            silent.responseHeadersEnd(call, response)
            logger.verifyNoInteractions()
        }
    }

    @Test
    fun httpLogSanitizerOmitsHeaderValues() {
        val headers =
            Headers.Builder()
                .add("X-Fixture", "secret-$marker")
                .build()
        val rendered = HttpLogSanitizer.headersForLog(headers)
        assertEquals("X-Fixture: [omitted]", rendered)
        assertFalse(rendered.contains(marker))
    }
}
