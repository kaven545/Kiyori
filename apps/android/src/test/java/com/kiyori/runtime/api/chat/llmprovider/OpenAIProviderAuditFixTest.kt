package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import android.util.Log
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.api.chat.llmprovider.ProviderToolResultCallMatcher
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIImageFrameBuffer
import com.ai.assistance.operit.api.chat.llmprovider.isRetryableChatHttpRejection
import com.ai.assistance.operit.api.chat.llmprovider.safeStringOrEmpty
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ToolPrompt
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.mock

class OpenAIProviderAuditFixTest {
    private class TestHttpFailure(
        override val statusCode: Int,
        override val retryAfterMs: Long? = null,
    ) : IOException("http $statusCode"), HttpStatusCodeException

    @Test
    fun chatHttpRetryBoundaryOnlyAllowsExplicitRateLimitAndServerFailures() {
        for (status in listOf(429, 500, 502, 503, 504)) {
            assertTrue("status=$status", isRetryableChatHttpRejection(TestHttpFailure(status)))
        }
        for (status in listOf(400, 401, 403, 404, 408, 409, 422)) {
            assertFalse("status=$status", isRetryableChatHttpRejection(TestHttpFailure(status)))
        }
        assertFalse(isRetryableChatHttpRejection(IOException("connection reset")))
    }

    @Test
    fun imageFramesReplacePreviousCompleteFrameInsteadOfConcatenatingBytes() {
        val buffer = OpenAIImageFrameBuffer()
        assertEquals(false, buffer.replace(0, ByteArray(0), "image/png"))
        assertTrue(buffer.replace(0, byteArrayOf(1, 2), "image/png"))
        assertTrue(buffer.replace(0, byteArrayOf(3, 4, 5), "image/png"))
        assertTrue(buffer.replace(1, byteArrayOf(9), "image/jpeg"))

        val frames = buffer.drain()
        assertEquals(setOf(0, 1), frames.keys)
        assertArrayEquals(byteArrayOf(3, 4, 5), frames.getValue(0).bytes)
        assertEquals("image/png", frames.getValue(0).mimeType)
        assertArrayEquals(byteArrayOf(9), frames.getValue(1).bytes)
        assertFalse(buffer.hasFrames())
        assertTrue(buffer.drain().isEmpty())
    }

    @Test
    fun toolResultCallMatchingUsesExactProviderIdAndPositionalOnlyWhenIdMissing() {
        val open = mutableListOf("call_a", "call_b", "call_c")
        assertEquals("call_b", ProviderToolResultCallMatcher.takePendingCallId(open, "call_b", "fixture"))
        assertEquals(listOf("call_a", "call_c"), open)
        assertEquals("call_a", ProviderToolResultCallMatcher.takePendingCallId(open, null, "fixture"))
        assertEquals("call_c", ProviderToolResultCallMatcher.takePendingCallId(open, " call_c ", "fixture"))
        assertTrue(open.isEmpty())

        val unknown =
            assertThrows(ProviderToolHistoryProtocolException::class.java) {
                ProviderToolResultCallMatcher.takePendingCallId(mutableListOf("call_a"), "call_other", "fixture")
            }
        assertEquals(ProviderToolHistoryViolation.TOOL_RESULT_CALL_ID_MISMATCH, unknown.violation)
        val missing =
            assertThrows(ProviderToolHistoryProtocolException::class.java) {
                ProviderToolResultCallMatcher.takePendingCallId(mutableListOf(), "call_a", "fixture")
            }
        assertEquals(ProviderToolHistoryViolation.TOOL_RESULT_WITHOUT_CALL, missing.violation)
        val noIdWithoutPending =
            assertThrows(ProviderToolHistoryProtocolException::class.java) {
                ProviderToolResultCallMatcher.takePendingCallId(mutableListOf(), null, "fixture")
            }
        assertEquals(ProviderToolHistoryViolation.TOOL_RESULT_WITHOUT_CALL, noIdWithoutPending.violation)
    }

    @Test
    fun jsonNullStringIsEmptyButLiteralNullStringIsPreserved() {
        val payload = JSONObject().put("content", JSONObject.NULL).put("literal", "null")
        assertEquals("", payload.safeStringOrEmpty("content"))
        assertEquals("null", payload.safeStringOrEmpty("literal"))
        assertEquals("", payload.safeStringOrEmpty("missing"))
    }

    @Test
    fun openAiChatHistoryPairsResultsByProviderCallIdAndKeepsNullContentKey() {
        Mockito.mockStatic(Log::class.java).use {
            val provider =
                HistoryProvider(
                    modelName = "deepseek-v4-flash",
                    providerType = ApiProviderType.OPENAI_GENERIC,
                    enableToolCall = true,
                )
            val history =
                listOf(
                    PromptTurn(PromptTurnKind.USER, "read both"),
                    PromptTurn(
                        PromptTurnKind.ASSISTANT,
                        toolCallXml("read_file", "call_a", "path", "a.txt") +
                            "\n" +
                            toolCallXml("read_file", "call_b", "path", "b.txt"),
                    ),
                    PromptTurn(
                        PromptTurnKind.TOOL_RESULT,
                        toolResultXml("read_file", "second", "call_b") +
                            "\n" +
                            toolResultXml("read_file", "first", "call_a"),
                    ),
                )
            val request = provider.requestJson(history)
            val messages = request.getJSONArray("messages")
            val assistant = messages.getJSONObject(1)
            assertTrue(assistant.has("content"))
            assertTrue(assistant.isNull("content"))
            assertEquals("call_b", messages.getJSONObject(2).getString("tool_call_id"))
            assertEquals("second", messages.getJSONObject(2).getString("content"))
            assertEquals("call_a", messages.getJSONObject(3).getString("tool_call_id"))
            assertEquals("first", messages.getJSONObject(3).getString("content"))
        }
    }

    private class HistoryProvider(
        modelName: String,
        providerType: ApiProviderType,
        enableToolCall: Boolean,
    ) : OpenAIProvider(
        apiEndpoint = "https://example.test/v1/chat/completions",
        apiKeyProvider = SingleApiKeyProvider("test-key"),
        modelName = modelName,
        client = OkHttpClient(),
        providerType = providerType,
        enableToolCall = enableToolCall,
    ) {
        fun requestJson(history: List<PromptTurn>): JSONObject {
            val body =
                createRequestBody(
                    context = mock<Context>(),
                    chatHistory = history,
                    modelParameters = emptyList<ModelParameter<*>>(),
                    enableThinking = false,
                    stream = true,
                    availableTools = emptyList<ToolPrompt>(),
                    preserveThinkInHistory = false,
                )
            return JSONObject(bufferText(body))
        }
    }

    private fun toolCallXml(
        name: String,
        callId: String,
        parameterName: String,
        parameterValue: String,
    ): String =
        """
        <tool_A1 name="$name" provider_name="OPENAI_GENERIC" provider_call_id="$callId">
        <param name="$parameterName">$parameterValue</param>
        </tool_A1>
        """.trimIndent()

    private fun toolResultXml(
        name: String,
        content: String,
        callId: String,
    ): String =
        """<tool_result_A1 name="$name" provider_call_id="$callId" status="success"><content>$content</content></tool_result_A1>"""

    private companion object {
        fun bufferText(body: RequestBody): String =
            Buffer().use { buffer ->
                body.writeTo(buffer)
                buffer.readUtf8()
            }
    }
}
