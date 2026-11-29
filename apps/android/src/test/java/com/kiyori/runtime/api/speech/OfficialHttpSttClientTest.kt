package com.kiyori.runtime.api.speech

import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.SttHttpConfig
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import java.io.File
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OfficialHttpSttClientTest {
    private suspend fun fixture(block: suspend (MockWebServer, OkHttpClient, File) -> Unit) {
        MockWebServer().use { server ->
            server.start()
            // 测试只把已经通过生产 HTTPS 配置校验的请求送至本机夹具，不放宽生产校验。
            val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false)
                .addInterceptor { chain -> chain.proceed(chain.request().newBuilder()
                    .url(server.url(chain.request().url.encodedPath)).build()) }.build()
            val file = File.createTempFile("official-http", ".pcm").also { it.writeBytes(byteArrayOf(1, 2, 3, 4)) }
            try { block(server, client, file) }
            finally { file.delete(); client.dispatcher.executorService.shutdownNow(); client.connectionPool.evictAll() }
        }
    }

    @Test fun zhipuSendsOnlyDocumentedMultipartFieldsAndCompleteWav() = runBlocking {
        fixture { server, client, file ->
            server.enqueue(MockResponse().setBody("""{"text":"完整识别"}"""))
            val config = OfficialSttPresets.defaultConfig(SpeechServiceType.ZHIPU_STT).copy(apiKey = "fixture")
            assertEquals("完整识别", OfficialHttpSttClient(client).transcribe(SpeechServiceType.ZHIPU_STT, config, file, "zh"))
            val request = server.takeRequest()
            assertEquals("Bearer fixture", request.getHeader("Authorization"))
            val body = request.body.readByteArray()
            val text = body.toString(Charsets.ISO_8859_1)
            assertTrue(text.contains("glm-asr-2512")); assertTrue(text.contains("name=\"stream\""))
            assertTrue(text.contains("false")); assertFalse(text.contains("response_format")); assertFalse(text.contains("name=\"language\""))
            val wav = SpeechPcmAudio.wavHeader(4) + file.readBytes()
            assertTrue(body.toList().windowed(wav.size).any { it == wav.toList() })
        }
    }

    @Test fun chatAudioPresetsEncodeCompleteWavWithProviderAuthAndLanguage() = runBlocking {
        fixture { server, client, file ->
            for (type in listOf(SpeechServiceType.XIAOMI_STT, SpeechServiceType.ALIYUN_STT)) {
                server.enqueue(MockResponse().setBody("""{"choices":[{"finish_reason":"stop","message":{"content":"hello"}}]}"""))
                val config = OfficialSttPresets.defaultConfig(type).copy(apiKey = "fixture")
                assertEquals("hello", OfficialHttpSttClient(client).transcribe(type, config, file, "auto"))
                val request = server.takeRequest()
                assertEquals(if (type == SpeechServiceType.XIAOMI_STT) "fixture" else "Bearer fixture",
                    request.getHeader(if (type == SpeechServiceType.XIAOMI_STT) "api-key" else "Authorization"))
                val json = JSONObject(request.body.readUtf8())
                assertEquals(config.modelName, json.getString("model")); assertFalse(json.getBoolean("stream"))
                val uri = json.getJSONArray("messages").getJSONObject(0).getJSONArray("content").getJSONObject(0)
                    .getJSONObject("input_audio").getString("data")
                assertArrayEquals(SpeechPcmAudio.wavHeader(4) + file.readBytes(), Base64.getDecoder().decode(uri.substringAfter(',')))
                assertEquals(type == SpeechServiceType.XIAOMI_STT, json.getJSONObject("asr_options").has("language"))

                server.enqueue(MockResponse().setBody("""{"choices":[{"finish_reason":"stop","message":{"content":"blank-auto"}}]}"""))
                assertEquals("blank-auto", OfficialHttpSttClient(client).transcribe(type, config, file, ""))
                val blankJson = JSONObject(server.takeRequest().body.readUtf8())
                assertEquals(type == SpeechServiceType.XIAOMI_STT, blankJson.getJSONObject("asr_options").has("language"))
            }
        }
    }

    @Test fun tencentCanonicalSignatureMatchesIndependentVectorAndUsesRawWav() = runBlocking {
        fixture { server, client, file ->
            val config = OfficialSttPresets.defaultConfig(SpeechServiceType.TENCENT_STT)
                .copy(apiKey = "fixture-secret", accessKey = "fixture-id", appId = "123")
            val request = OfficialHttpSttClient(client) { 0 }.tencentRequest(config, file)
            assertEquals("POST", request.method)
            assertEquals("/asr/flash/v1/123", request.url.encodedPath)
            assertEquals("16k_zh", request.url.queryParameter("engine_type"))
            assertEquals("fixture-id", request.url.queryParameter("secretid"))
            assertEquals("0", request.url.queryParameter("timestamp"))
            assertEquals("wav", request.url.queryParameter("voice_format"))
            assertEquals("421n04cLE69y+6+edd6rpzvQmNc=", request.header("Authorization"))
            assertEquals("application/octet-stream", request.body!!.contentType().toString())
            server.enqueue(MockResponse().setBody("""{"code":0,"flash_result":[{"channel_id":0,"text":"完整"}]}"""))
            assertEquals("完整", OfficialHttpSttClient(client) { 0 }.transcribe(SpeechServiceType.TENCENT_STT, config, file, "en"))
            assertArrayEquals(SpeechPcmAudio.wavHeader(4) + file.readBytes(), server.takeRequest().body.readByteArray())
        }
    }

    @Test fun businessErrorsMalformedResultsAndTruncatedChatNeverBecomeText() {
        for ((type, body) in listOf(
            SpeechServiceType.TENCENT_STT to """{"code":4004,"flash_result":[{"channel_id":0,"text":"partial"}]}""",
            SpeechServiceType.ZHIPU_STT to """{"error":{"code":"bad"},"text":"partial"}""",
            SpeechServiceType.ZHIPU_STT to """{"text":123}""",
            SpeechServiceType.XIAOMI_STT to """{"choices":[{"finish_reason":"length","message":{"content":"partial"}}]}""",
            SpeechServiceType.ALIYUN_STT to "<html>proxy</html>"
        )) assertTrue(runCatching { OfficialHttpSttClient.parse(type, body) }.isFailure)
        assertEquals("完整", OfficialHttpSttClient.parse(SpeechServiceType.TENCENT_STT,
            """{"code":0,"flash_result":[{"channel_id":0,"text":"完整"}]}"""))
    }

    @Test fun limitsAndIncompleteCredentialsRejectBeforeNetwork() = runBlocking {
        fixture { server, client, file ->
            java.io.RandomAccessFile(file, "rw").use { it.setLength(30L * 32000 + 2) }
            val type = SpeechServiceType.ZHIPU_STT
            assertTrue(runCatching { OfficialHttpSttClient(client).transcribe(type, OfficialSttPresets.defaultConfig(type).copy(apiKey = "fixture"), file, "zh") }.isFailure)
            assertEquals(0, server.requestCount)
            java.io.RandomAccessFile(file, "rw").use { it.setLength(7_500_000) }
            assertTrue(runCatching { OfficialSttPresets.validateInput(SpeechServiceType.XIAOMI_STT, file) }.isFailure)
            java.io.RandomAccessFile(file, "rw").use { it.setLength(30L * 32000) }
            assertEquals(960000L, OfficialSttPresets.validateInput(type, file))
            assertNotNull(OfficialSttPresets.configurationProblem(SpeechServiceType.TENCENT_STT,
                OfficialSttPresets.defaultConfig(SpeechServiceType.TENCENT_STT).copy(apiKey = "fixture")))
        }
    }

    @Test fun officialPresetsHaveSecureDefaultsAndNeverCarryCredentials() {
        assertEquals(6, OfficialSttPresets.presets.size)
        OfficialSttPresets.presets.forEach { (type, preset) ->
            assertTrue(OfficialSttPresets.httpUrl(preset.config.endpointUrl)!!.isHttps)
            assertTrue(preset.config.apiKey.isEmpty() && preset.config.appId.isEmpty() && preset.config.accessKey.isEmpty() && preset.config.apiSecret.isEmpty())
            assertEquals(OfficialSttPresets.Problem.TLS, OfficialSttPresets.configurationProblem(type,
                preset.config.copy(endpointUrl = preset.config.endpointUrl.replace("https://", "http://").replace("wss://", "ws://"))))
        }
    }
}
