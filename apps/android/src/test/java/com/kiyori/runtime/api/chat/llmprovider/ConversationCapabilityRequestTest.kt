package com.kiyori.runtime.api.chat.llmprovider

import android.content.Context
import android.util.Log
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ToolPrompt
import com.kiyori.runtime.api.chat.enhance.ConversationInputProjection
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito
import org.mockito.kotlin.mock

class ConversationCapabilityRequestTest {
    private val call = """<tool name="read_file" provider_call_id="c1"><param name="path">clip.mp3</param></tool>"""
    private val result = """<tool_result name="read_file" provider_call_id="c1" status="error"><content>Direct audio disabled. No media was attached.</content></tool_result>"""

    @Test fun nativeAndXmlRequestsContinueAfterRejectedMediaReadAcrossBothProtocols() {
        Mockito.mockStatic(Log::class.java).use {
            for (responses in listOf(true, false)) for (native in listOf(true, false)) {
                val history = listOf(
                    PromptTurn(PromptTurnKind.USER, "read audio"),
                    PromptTurn(PromptTurnKind.TOOL_CALL, call),
                    PromptTurn(PromptTurnKind.TOOL_RESULT, result),
                )
                val compiler = RequestCompiler(native, responses)
                for (currentTools in listOf(emptyList(), listOf(ToolPrompt("read_file", "Read file")))) {
                    for (next in listOf(emptyList(), listOf(PromptTurn(PromptTurnKind.USER, "continue")))) {
                        val json = compiler.request(ConversationInputProjection.toolMode(history + next, native), currentTools)
                        assertTrue(json.toString().contains("Direct audio disabled"))
                        assertFalse(json.toString().contains("input_audio"))
                        val input = json.getJSONArray(if (responses) "input" else "messages")
                        val items = (0 until input.length()).map(input::getJSONObject)
                        if (native) {
                            if (responses) {
                                assertEquals(1, items.count { it.optString("type") == "function_call" })
                                assertEquals(1, items.count { it.optString("type") == "function_call_output" })
                            } else assertEquals(1, items.count { it.optString("role") == "tool" })
                        } else {
                            assertFalse(items.any { it.optString("role") == "tool" || it.optString("type") == "function_call" })
                            assertTrue("XML call must survive replay projection", items.any {
                                it.optString("role") == "assistant" && it.optString("content").contains("read_file")
                            })
                        }
                    }
                }
            }
        }
    }

    @Test fun poisonedPastMediaIsExplicitlyDescribedAndNewTextCompiles() {
        Mockito.mockStatic(Log::class.java).use {
            val raw = listOf(PromptTurn(PromptTurnKind.USER, "<link type=\"audio\" id=\"lost\"></link>"),
                PromptTurn(PromptTurnKind.USER, "continue"))
            val projected = ConversationInputProjection.historicalMedia(raw, "continue", ModelMediaInputCapabilities(true, false, false))
            val request = RequestCompiler(false, true).request(projected, emptyList())
            assertTrue(request.toString().contains("Media not provided"))
            assertFalse(request.toString().contains("input_audio"))
            assertTrue(raw.first().content.contains("<link"))
        }
    }

    private class RequestCompiler(native: Boolean, private val responses: Boolean) : OpenAIProvider(
        apiEndpoint = "https://example.test/v1/responses", apiKeyProvider = SingleApiKeyProvider("test-key"),
        modelName = "deepseek-flash", client = OkHttpClient(), providerType = ApiProviderType.DEEPSEEK,
        endpointProtocol = if (responses) ApiProtocol.OPENAI_RESPONSES else ApiProtocol.OPENAI_CHAT_COMPLETIONS,
        supportsVision = true, enableToolCall = native,
    ) {
        override val useResponsesApi get() = responses
        fun request(history: List<PromptTurn>, tools: List<ToolPrompt>) = JSONObject(
            createRequestBodyInternal(mock<Context>(), history, availableTools = tools),
        )
    }
}
