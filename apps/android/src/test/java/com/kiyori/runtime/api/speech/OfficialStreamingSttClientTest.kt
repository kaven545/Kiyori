package com.kiyori.runtime.api.speech

import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import java.io.File
import java.nio.ByteBuffer
import java.util.Base64
import java.util.Date
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OfficialStreamingSttClientTest {
    private fun response(json: String, flags: Int = 3, gzip: Boolean = false): ByteArray {
        val plain = json.toByteArray()
        val payload = if (gzip) java.io.ByteArrayOutputStream().also { output -> GZIPOutputStream(output).use { it.write(plain) } }.toByteArray() else plain
        return ByteBuffer.allocate(12 + payload.size).put(0x11).put(((9 shl 4) or flags).toByte())
            .put((if (gzip) 0x11 else 0x10).toByte()).put(0).putInt(-1).putInt(payload.size).put(payload).array()
    }
    private suspend fun fixture(listener: WebSocketListener, block: suspend (MockWebServer, OkHttpClient, File) -> Unit) {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(listener)); server.start()
            val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false)
                .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().url(server.url(chain.request().url.encodedPath)).build()) }.build()
            val file = File.createTempFile("official-ws", ".pcm").also { it.writeBytes(byteArrayOf(1, 2, 3, 4)) }
            try { block(server, client, file) }
            finally { file.delete(); client.dispatcher.executorService.shutdownNow(); client.connectionPool.evictAll() }
        }
    }
    private fun config(type: SpeechServiceType) = OfficialSttPresets.defaultConfig(type).copy(
        apiKey = "fixture-key", apiSecret = "fixture-secret", appId = "123")

    @Test fun xfyunSigningMatchesIndependentVector() {
        val request = OfficialStreamingSttClient.xfyunRequest(config(SpeechServiceType.XFYUN_STT), Date(0))
        assertEquals("Thu, 01 Jan 1970 00:00:00 GMT", request.url.queryParameter("date"))
        val auth = String(Base64.getDecoder().decode(request.url.queryParameter("authorization")))
        assertEquals("""api_key="fixture-key", algorithm="hmac-sha256", headers="host date request-line", signature="dD7Xnb03zCc+ivAyqzv9w4V4vWzx17FHCTwfmG5gS78="""", auth)
    }

    @Test fun volcengineChecksFramingGzipFinalFlagAndResponseBounds() {
        for (gzip in listOf(false, true)) {
            val (json, final) = VolcengineSttProtocol.response(response("""{"result":{"text":"hello"}}""", gzip = gzip))
            assertTrue(final); assertEquals("hello", json.getJSONObject("result").getString("text"))
        }
        val valid = response("""{"result":{"text":"hello"}}""")
        for (bad in listOf(byteArrayOf(), valid.copyOf(7), valid.copyOf(valid.size - 1), valid + 0,
            valid.clone().also { it[0] = 0x21 }, valid.clone().also { it[1] = 0x94.toByte() })) {
            assertTrue(runCatching { VolcengineSttProtocol.response(bad) }.isFailure)
        }
        assertTrue(runCatching { VolcengineSttProtocol.response(response("x".repeat(1_048_577), gzip = true)) }.isFailure)
        val error = ByteBuffer.allocate(12).put(0x11).put(0xf0.toByte()).put(0x10).put(0).putInt(45000000).putInt(0).array()
        assertTrue(runCatching { VolcengineSttProtocol.response(error) }.isFailure)
        val frame = VolcengineSttProtocol.request(2, byteArrayOf(1, 2), true)
        assertEquals(0x22, frame[1].toInt()); assertEquals(2, ByteBuffer.wrap(frame, 4, 4).int)
    }

    @Test fun xfyunSegmentsReplaceRangesAndRejectBusinessErrors() {
        val segments = XfyunSttSegments()
        fun frame(sn: Int, text: String, extra: String = "", status: Int = 1) = JSONObject(
            """{"code":0,"data":{"status":$status,"result":{"sn":$sn,$extra"ws":[{"cw":[{"w":"$text"}]}]}}}""")
        assertEquals("甲", segments.accept(frame(1, "甲")).first)
        assertEquals("甲乙", segments.accept(frame(2, "乙")).first)
        assertEquals("新", segments.accept(frame(3, "新", """"pgs":"rpl","rg":[1,2],""", 2)).first)
        assertTrue(runCatching { segments.accept(JSONObject("""{"code":11200,"message":"private"}""")) }.isFailure)
    }

    @Test fun volcengineUploadsBinaryAndRequiresTerminalResponse() = runBlocking {
        var packets = 0
        val listener = object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val raw = bytes.toByteArray(); packets++
                if (packets == 1) {
                    val json = JSONObject(String(raw.copyOfRange(8, raw.size)))
                    assertEquals("pcm", json.getJSONObject("audio").getString("format"))
                    assertEquals("full", json.getJSONObject("request").getString("result_type"))
                    webSocket.send(response("{}", 1).toByteString())
                } else {
                    assertEquals(0x22, raw[1].toInt())
                    assertArrayEquals(byteArrayOf(1, 2, 3, 4), raw.copyOfRange(8, raw.size))
                    webSocket.send(response("""{"result":{"text":"最终文字"}}""").toByteString())
                }
            }
        }
        fixture(listener) { server, client, file ->
            val type = SpeechServiceType.VOLCENGINE_STT
            assertEquals("最终文字", OfficialStreamingSttClient(client).transcribe(type, config(type), file, "zh") {})
            val request = server.takeRequest()
            assertEquals("fixture-key", request.getHeader("X-Api-Key"))
            assertEquals("volc.seedasr.sauc.duration", request.getHeader("X-Api-Resource-Id"))
            assertEquals(2, packets); assertEquals(1, server.requestCount)
        }
    }

    @Test fun volcengineTreatsBlankLanguageAsAutoWithoutForcingChinese() = runBlocking {
        var sawLanguageField = false
        var packets = 0
        fixture(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val raw = bytes.toByteArray(); packets++
                if (packets == 1) {
                    val json = JSONObject(String(raw.copyOfRange(8, raw.size)))
                    sawLanguageField = json.getJSONObject("audio").has("language")
                    webSocket.send(response("{}", 1).toByteString())
                } else {
                    webSocket.send(response("""{"result":{"text":"auto ok"}}""").toByteString())
                }
            }
        }) { _, client, file ->
            val type = SpeechServiceType.VOLCENGINE_STT
            assertEquals("auto ok", OfficialStreamingSttClient(client).transcribe(type, config(type), file, "") {})
            assertFalse(sawLanguageField)
        }
    }

    @Test fun xfyunSendsFirstAndEndFramesAndReturnsCompleteText() = runBlocking {
        var first = false
        fixture(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val json = JSONObject(text); val data = json.getJSONObject("data")
                if (data.getInt("status") == 0) {
                    first = true; assertEquals("123", json.getJSONObject("common").getString("app_id"))
                    assertEquals("en_us", json.getJSONObject("business").getString("language"))
                    assertArrayEquals(byteArrayOf(1, 2, 3, 4), Base64.getDecoder().decode(data.getString("audio")))
                    webSocket.send("""{"code":0,"data":{"status":1,"result":{"sn":1,"ws":[{"cw":[{"w":"hello"}]}]}}}""")
                } else if (data.getInt("status") == 2) webSocket.send("""{"code":0,"data":{"status":2}}""")
            }
        }) { server, client, file ->
            assertEquals("hello", OfficialStreamingSttClient(client).transcribe(SpeechServiceType.XFYUN_STT, config(SpeechServiceType.XFYUN_STT), file, "en") {})
            assertTrue(first); assertEquals(1, server.requestCount)
        }
    }

    @Test fun earlyEndAndDisconnectNeverReturnPartialText() = runBlocking {
        for (close in listOf(false, true)) fixture(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (close) webSocket.close(1000, null)
                else webSocket.send("""{"code":0,"data":{"status":2,"result":{"sn":1,"ws":[{"cw":[{"w":"partial"}]}]}}}""")
            }
        }) { server, client, file ->
            file.writeBytes(ByteArray(32000))
            assertTrue(runCatching { OfficialStreamingSttClient(client, 1000).transcribe(SpeechServiceType.XFYUN_STT, config(SpeechServiceType.XFYUN_STT), file, "zh") {} }.isFailure)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun cancellationAndTimeoutDoNotReconnect() = runBlocking {
        for (cancel in listOf(false, true)) {
            val started = CompletableDeferred<Unit>()
            fixture(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) { started.complete(Unit) }
            }) { server, client, file ->
                val task = async { runCatching { OfficialStreamingSttClient(client, 200).transcribe(SpeechServiceType.VOLCENGINE_STT, config(SpeechServiceType.VOLCENGINE_STT), file, "zh") {} } }
                withTimeout(3000) { started.await() }
                if (cancel) { task.cancelAndJoin(); assertTrue(task.isCancelled) }
                else assertTrue(withTimeout(3000) { task.await() }.isFailure)
                assertEquals(1, server.requestCount)
            }
        }
    }
}
