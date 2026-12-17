package com.kiyori.runtime.api.speech

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import okhttp3.OkHttpClient
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DoubaoAsrClientTest {
    private val homepage = "window._ROUTER_DATA={\"loaderData\":{\"chat_layout\":{\"chat_layout\":{\"launchCore\":{\"web_id\":\"12345\"},\"pc_version\":\"1\",\"aid\":\"123\"}}}};"

    private suspend fun fixture(mode: String, onAudio: () -> Unit = {}, cookie: String? = null, block: suspend (DoubaoAsrClient, File, MockWebServer, CountDownLatch) -> Unit) {
        MockWebServer().use { server ->
            val ended = CountDownLatch(1)
            val page = if (cookie == null) homepage else homepage.replace("\"launchCore\"", "\"accountInfo\":{\"data\":{\"user_id\":\"123\",\"is_visitor_account\":false}},\"launchCore\"")
            server.enqueue(MockResponse().setBody(page).addHeader("Set-Cookie", "private-fixture=discard"))
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                private fun reply(socket: WebSocket, event: String, payload: JSONObject? = null, code: Int = 20_000_000) {
                    val body = JSONObject().put("event", event).put("task_id", "fixture-task").put("status_code", code)
                    if (payload != null) body.put("payload", payload.toString())
                    if (mode == "binary") {
                        // 独立构造响应字段，覆盖线上使用的二进制响应而非仅 JSON 模拟。
                        val output = java.io.ByteArrayOutputStream()
                        fun number(value: Long) {
                            var remaining = value
                            while (remaining > 127) { output.write((remaining.toInt() and 127) or 128); remaining = remaining ushr 7 }
                            output.write(remaining.toInt())
                        }
                        fun field(tag: Int, value: String) {
                            val data = value.toByteArray(Charsets.UTF_8)
                            number((tag * 8 + 2).toLong()); number(data.size.toLong()); output.write(data)
                        }
                        field(1, "fixture-task"); field(4, event)
                        number(40); number(code.toLong())
                        if (payload != null) field(7, payload.toString())
                        socket.send(output.toByteArray().toByteString())
                    } else {
                        if (mode == "wrong-task" && event == "SessionStarted") body.put("task_id", "different-task")
                        socket.send(body.toString())
                    }
                }
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val packet = bytes.utf8()
                    when {
                        packet.contains("StartTask") -> {
                            when (mode) {
                                "rejected" -> reply(webSocket, "TaskFailed", code = 400)
                                "timeout", "cancel" -> Unit
                                else -> reply(webSocket, "TaskStarted")
                            }
                        }
                        packet.contains("StartSession") -> {
                            if (mode == "early-close") webSocket.close(1000, null)
                            else reply(webSocket, "SessionStarted")
                        }
                        packet.contains("TaskRequest") -> onAudio()
                        packet.contains("EndASR") -> {
                            if (mode != "missing-final") reply(webSocket, "ASRResponse", JSONObject().put("results", JSONArray()
                                .put(JSONObject().put("is_interim", mode == "interim-only").put("text", "完整文字"))))
                            reply(webSocket, "ASREnded")
                        }
                        packet.contains("FinishSession") -> {
                            if (mode == "missing-finish") webSocket.close(1000, null)
                            else reply(webSocket, "SessionFinished")
                        }
                    }
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) { ended.countDown() }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null); ended.countDown() }
            }))
            server.start()
            val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false).build()
            val pcm = File.createTempFile("speech-fixture", ".pcm")
            pcm.writeBytes(ByteArray(3200))
            try {
                block(DoubaoAsrClient(client, server.url("/chat").toString(), server.url("/voice").toString(), 500, cookieProvider = { cookie }), pcm, server, ended)
            } finally {
                pcm.delete()
                client.dispatcher.executorService.shutdownNow()
                client.connectionPool.evictAll()
            }
        }
    }

    @Test fun sharedAccountCookieIsFrozenForHomepageAndAudioSession() = runBlocking {
        fixture("success", cookie = "sessionid=fixture-private") { client, file, server, _ ->
            assertEquals("完整文字", client.transcribe(file) {})
            assertEquals("sessionid=fixture-private", server.takeRequest().getHeader("Cookie"))
            assertEquals("sessionid=fixture-private", server.takeRequest().getHeader("Cookie"))
            assertEquals(2, server.requestCount)
        }
    }
    @Test fun expiredAccountCannotSilentlyBecomeVisitor() {
        assertTrue(runCatching { DoubaoAsrClient.guestParameters(homepage, requireAccount = true) }.isFailure)
        assertEquals("12345", DoubaoAsrClient.guestParameters(homepage)["device_id"])
    }

    @Test fun binaryEnvelopeProducesFinalText() = runBlocking {
        fixture("binary") { client, file, _, _ -> assertEquals("完整文字", client.transcribe(file) {}) }
    }

    @Test fun finalTextRequiresBothTerminalConfirmationsAndDoesNotForwardCookies() = runBlocking {
        fixture("success") { client, file, server, _ ->
            var progress = 0f
            assertEquals("完整文字", client.transcribe(file) { progress = it })
            assertEquals(1f, progress)
            assertEquals(2, server.requestCount)
            server.takeRequest()
            val request = server.takeRequest()
            assertNull(request.getHeader("Cookie"))
            assertNull(request.getHeader("Authorization"))
            assertTrue(request.path!!.contains("device_id=12345"))
        }
    }

    @Test fun rejectsFailureTimeoutEmptyFinalAndPrematureCloseWithoutRetry() = runBlocking {
        for (mode in listOf("rejected", "timeout", "missing-final", "early-close", "missing-finish", "wrong-task", "interim-only")) {
            fixture(mode) { client, file, server, _ ->
                val failure = runCatching { withTimeout(3000) { client.transcribe(file) {} } }.exceptionOrNull()
                assertNotNull(mode, failure)
                assertEquals("must not reinitialize visitor: $mode", 2, server.requestCount)
            }
        }
    }

    @Test fun cancellingStageWaitClosesWebSocketAndNeverStartsAnotherRequest() = runBlocking {
        fixture("cancel") { client, file, server, ended ->
            val task = async { client.transcribe(file) {} }
            withTimeout(2000) { while (server.requestCount < 2) kotlinx.coroutines.delay(10) }
            task.cancelAndJoin()
            assertTrue(ended.await(2, TimeUnit.SECONDS))
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun invalidInputIsRejectedBeforeAnyVisitorRequest() = runBlocking {
        fixture("success") { client, file, server, _ ->
            file.writeBytes(ByteArray(0))
            assertTrue(runCatching { client.transcribe(file) {} }.isFailure)
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun liveAudioReachesSocketBeforeCaptureCompletesWithoutReplayingRecording() = runBlocking {
        val received = CompletableDeferred<Unit>()
        fixture("success", onAudio = { received.complete(Unit) }) { client, _, server, _ ->
            var producerEnded = false
            val capture = flow {
                emit(ByteArray(3200))
                withTimeout(2000) { received.await() }
                assertFalse(producerEnded)
                emit(ByteArray(3200))
                producerEnded = true
            }
            assertEquals("完整文字", client.transcribeStream(capture))
            assertTrue(producerEnded)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun cancellingLiveCaptureCancelsProducerAndClosesSocket() = runBlocking {
        val received = CompletableDeferred<Unit>()
        fixture("success", onAudio = { received.complete(Unit) }) { client, _, server, ended ->
            var released = false
            val task = async { client.transcribeStream(flow {
                try { emit(ByteArray(3200)); awaitCancellation() } finally { released = true }
            }) }
            withTimeout(2000) { received.await() }
            task.cancelAndJoin()
            assertTrue(released)
            assertTrue(ended.await(2, TimeUnit.SECONDS))
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun rejectedSessionNeverStartsCaptureAndInvalidPcmNeverSucceeds() = runBlocking {
        fixture("rejected") { client, _, _, _ ->
            var captured = false
            assertTrue(runCatching { client.transcribeStream(flow { captured = true; emit(ByteArray(3200)) }) }.isFailure)
            assertFalse(captured)
        }
        fixture("success") { client, _, _, _ ->
            assertTrue(runCatching { client.transcribeStream(flow { emit(ByteArray(3)) }) }.isFailure)
        }
    }

    @Test fun cachesHomepageSessionParametersAcrossTurnsWithSameCookie() = runBlocking {
        MockWebServer().use { server ->
            fun wsResponse() = MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                private fun reply(socket: WebSocket, event: String, payload: JSONObject? = null) {
                    val body = JSONObject().put("event", event).put("task_id", "cache-task").put("status_code", 20_000_000)
                    if (payload != null) body.put("payload", payload.toString())
                    socket.send(body.toString())
                }
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val packet = bytes.utf8()
                    when {
                        packet.contains("StartTask") -> reply(webSocket, "TaskStarted")
                        packet.contains("StartSession") -> reply(webSocket, "SessionStarted")
                        packet.contains("EndASR") -> {
                            reply(webSocket, "ASRResponse", JSONObject().put("results", JSONArray()
                                .put(JSONObject().put("is_interim", false).put("text", "命中缓存"))))
                            reply(webSocket, "ASREnded")
                        }
                        packet.contains("FinishSession") -> reply(webSocket, "SessionFinished")
                    }
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, null)
                }
            })
            // 仅入队 1 次首页 + 2 次 WebSocket：第二轮必须跳过首页直接建连。
            server.enqueue(MockResponse().setBody(homepage))
            server.enqueue(wsResponse())
            server.enqueue(wsResponse())
            server.start()
            val okHttp = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false).build()
            val asrClient = DoubaoAsrClient(okHttp, server.url("/chat").toString(), server.url("/voice").toString(), 500)
            try {
                assertEquals("命中缓存", asrClient.transcribeStream(flow { emit(ByteArray(3200)) }))
                assertEquals("命中缓存", asrClient.transcribeStream(flow { emit(ByteArray(3200)) }))
                assertEquals(3, server.requestCount)
            } finally {
                okHttp.dispatcher.executorService.shutdownNow()
                okHttp.connectionPool.evictAll()
            }
        }
    }
}
