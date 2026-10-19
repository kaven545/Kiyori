package com.kiyori.runtime.api.chat.llmprovider

import android.app.Application
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ParameterValueType
import com.kiyori.platform.logging.KiyoriLogger
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 调用实际 final provider 的生产装配入口；只给定设置值，不替换编译器或历史处理。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class ResponsesProductionRequestTest {
    private fun parameter(name: String, value: Int) = ModelParameter(
        id = name, name = name, apiName = name, defaultValue = value, currentValue = value,
        isEnabled = true, valueType = ParameterValueType.INT,
    )

    @Test
    fun actualProviderPreservesExplicitOutputLimitRegardlessOfParameterOrder() {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val provider = OpenAIResponsesProvider(
                "https://api.openai.com/v1/responses", SingleApiKeyProvider("fixture-no-network"),
                "gpt-6.1-sol", OkHttpClient(),
            )
            val history = listOf(PromptTurn(PromptTurnKind.SYSTEM, "stable"), PromptTurn(PromptTurnKind.USER, "中文😀"))
            val parameters = listOf(parameter("max_output_tokens", 32), parameter("max_tokens", 16), parameter("temperature", 1))
            for (order in listOf(parameters, parameters.reversed())) {
                val request = provider.createRequestJson(
                    RuntimeEnvironment.getApplication(), history, order, enableThinking = true,
                    stream = true, thinkingQualityLevel = 5,
                )
                assertEquals("gpt-6.1-sol", request.getString("model"))
                assertEquals(32, request.getInt("max_output_tokens"))
                assertFalse(request.has("max_tokens"))
                assertFalse(request.has("temperature"))
                assertFalse(request.has("messages"))
                assertEquals("max", request.getJSONObject("reasoning").getString("effort"))
                assertTrue(request.getBoolean("background"))
                assertFalse(request.getBoolean("store"))
                assertTrue(request.getString("prompt_cache_key").startsWith("kiyori_resp_"))
                assertEquals("中文😀", request.getJSONArray("input").getJSONObject(1).getString("content"))
            }
        }
    }

    @Test
    fun routedDeepSeekIdentityAndResponsesContractRemainIndependent() {
        Mockito.mockStatic(KiyoriLogger::class.java).use {
            val provider = OpenAIResponsesProvider(
                "https://relay.example/v1/responses", SingleApiKeyProvider("fixture-no-network"),
                "custom-model", OkHttpClient(), responsesProviderType = ApiProviderType.DEEPSEEK,
                capabilityProviderType = ApiProviderType.OPENAI_RESPONSES_GENERIC,
            )
            val request = provider.createRequestJson(
                RuntimeEnvironment.getApplication(), listOf(PromptTurn(PromptTurnKind.SYSTEM, "stable")),
                enableThinking = true, stream = true, thinkingQualityLevel = 3,
            )
            assertEquals("system", request.getJSONArray("input").getJSONObject(0).getString("role"))
            assertEquals("max", request.getJSONObject("reasoning").getString("effort"))
            for (field in listOf("background", "store", "include", "prompt_cache_key", "max_output_tokens")) {
                assertFalse(field, request.has(field))
            }
        }
    }
}
