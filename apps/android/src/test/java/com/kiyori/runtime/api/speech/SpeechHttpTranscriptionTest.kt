package com.kiyori.runtime.api.speech

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test

class SpeechHttpTranscriptionTest {
    private suspend fun fixture(block: suspend (MockWebServer, OkHttpClient, File) -> Unit) {
        MockWebServer().use { server ->
            server.start()
            val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false).build()
            val file = File.createTempFile("speech-http", ".wav").also { it.writeBytes(byteArrayOf(1, 2, 3, 4)) }
            try { block(server, client, file) }
            finally { file.delete(); client.dispatcher.executorService.shutdownNow(); client.connectionPool.evictAll() }
        }
    }

    @Test fun openAiAndDeepgramSendSameCompleteAudioWithConfiguredLanguage() = runBlocking {
        fixture { server, client, file ->
            server.enqueue(MockResponse().setBody("{\"text\":\"hello\"}"))
            assertEquals("hello", SpeechHttpTranscription.transcribe(client, file, server.url("/audio/transcriptions").toString(), "fixture", "whisper", "en-US", false))
            val openai = server.takeRequest()
            assertEquals("Bearer fixture", openai.getHeader("Authorization"))
            val multipart = openai.body.readByteArray()
            assertEquals("en", multipart.toString(Charsets.ISO_8859_1).substringAfter("name=\"language\"").substringAfter("\r\n\r\n").substringBefore("\r\n"))
            assertTrue(multipart.toList().windowed(4).any { it == file.readBytes().toList() })
            server.enqueue(MockResponse().setBody("{\"results\":{\"channels\":[{\"alternatives\":[{\"transcript\":\"hi\"}]}]}}"))
            assertEquals("hi", SpeechHttpTranscription.transcribe(client, file, server.url("/listen").toString(), "fixture", "nova", "zh-CN", true))
            val deepgram = server.takeRequest()
            assertEquals("zh", deepgram.requestUrl!!.queryParameter("language"))
            assertArrayEquals(file.readBytes(), deepgram.body.readByteArray())
        }
    }

    @Test fun autoAndBlankLanguageOmitLanguageParameterForOpenAiAndDeepgram() = runBlocking {
        fixture { server, client, file ->
            for (lang in listOf("auto", "AUTO", "", "   ")) {
                server.enqueue(MockResponse().setBody("{\"text\":\"ok\"}"))
                assertEquals("ok", SpeechHttpTranscription.transcribe(client, file, server.url("/audio/transcriptions").toString(), "fixture", "whisper", lang, false))
                val openaiBody = server.takeRequest().body.readUtf8()
                assertFalse("language=$lang must be omitted for OpenAI", openaiBody.contains("name=\"language\""))

                server.enqueue(MockResponse().setBody("{\"results\":{\"channels\":[{\"alternatives\":[{\"transcript\":\"ok\"}]}]}}"))
                assertEquals("ok", SpeechHttpTranscription.transcribe(client, file, server.url("/listen").toString(), "fixture", "nova", lang, true))
                val deepgramReq = server.takeRequest()
                assertNull("language=$lang must be omitted for Deepgram", deepgramReq.requestUrl!!.queryParameter("language"))
            }
        }
    }

    @Test fun httpFailureAndRedirectAreNotRetriedOrReturnedAsTranscript() = runBlocking {
        fixture { server, client, file ->
            for (code in listOf(401, 429, 500, 307)) {
                server.enqueue(MockResponse().setResponseCode(code).setHeader("Location", server.url("/elsewhere"))
                    .setBody("private provider response"))
                val error = runCatching { SpeechHttpTranscription.transcribe(client, file, server.url("/stt").toString(), "fixture", "model", null, false) }.exceptionOrNull()
                assertNotNull(error)
                assertFalse(error!!.message.orEmpty().contains("private"))
            }
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun responseLimitIsEnforcedWithoutContentLength() = runBlocking {
        fixture { server, client, _ ->
            server.enqueue(MockResponse().setChunkedBody("x".repeat(100), 7))
            val error = runCatching { SpeechHttpTranscription.readText(client, Request.Builder().url(server.url("/")).build(), 32) }.exceptionOrNull()
            assertNotNull(error)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun cancellationCancelsInFlightCallWithoutRetry() = runBlocking {
        fixture { server, client, _ ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val task = async { SpeechHttpTranscription.readText(client, Request.Builder().url(server.url("/")).build()) }
            withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(3, TimeUnit.SECONDS)) }
            withTimeout(3000) { task.cancelAndJoin() }
            assertTrue(task.isCancelled)
            assertEquals(1, server.requestCount)
        }
    }
}
