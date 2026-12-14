package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 与 Rust `kiyori_core::assistant::model_profile::complete_endpoint` 覆盖相同的
 * query / fragment / 尾斜杠 / 已有 /v1 边界，保证两端补全结果一致。
 */
class EndpointCompleterQueryTest {
    @Test
    fun `query parameters survive path completion without being rewritten`() {
        assertEquals(
            "https://api.example.com/v1/chat/completions?v=1",
            EndpointCompleter.completeEndpoint("https://api.example.com?v=1"),
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions?v=1",
            EndpointCompleter.completeEndpoint("https://api.example.com/?v=1"),
        )
        assertEquals(
            "https://api.example.com/custom/v1/chat/completions?api-version=2024-02-01",
            EndpointCompleter.completeEndpoint(
                "https://api.example.com/custom/v1?api-version=2024-02-01",
                ApiProtocol.OPENAI_CHAT_COMPLETIONS,
            ),
        )
        assertEquals(
            "https://api.example.com/custom/v1/chat/completions?api-version=2024-02-01",
            EndpointCompleter.completeEndpoint(
                "https://api.example.com/custom/v1/?api-version=2024-02-01",
                ApiProtocol.OPENAI_CHAT_COMPLETIONS,
            ),
        )
        assertEquals(
            "https://api.example.com/v1/responses?api-version=2024-02-01",
            EndpointCompleter.completeEndpoint(
                "https://api.example.com/v1?api-version=2024-02-01",
                ApiProtocol.OPENAI_RESPONSES,
            ),
        )
    }

    @Test
    fun `fragment is preserved after the completed path and query`() {
        assertEquals(
            "https://api.example.com/v1/chat/completions?api-version=2024-02-01#section",
            EndpointCompleter.completeEndpoint(
                "https://api.example.com/?api-version=2024-02-01#section",
            ),
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions#section",
            EndpointCompleter.completeEndpoint(
                "https://api.example.com/v1#section",
                ApiProtocol.OPENAI_CHAT_COMPLETIONS,
            ),
        )
        assertEquals(
            "https://api.example.com/v1/messages?api-version=2024-02-01#section",
            EndpointCompleter.completeEndpoint(
                "https://api.example.com/v1/?api-version=2024-02-01#section",
                ApiProtocol.ANTHROPIC_MESSAGES,
            ),
        )
        // 结尾单个 # 仍是禁用自动补全的显式标记。
        assertEquals(
            "https://api.example.com/v1",
            EndpointCompleter.completeEndpoint("https://api.example.com/v1#"),
        )
    }

    @Test
    fun `azure deployment path with api-version or custom non v1 paths stays untouched`() {
        val azure =
            "https://resource.openai.azure.com/openai/deployments/demo/chat/completions?api-version=2024-02-01"
        assertEquals(azure, EndpointCompleter.completeEndpoint(azure))
        val custom = "https://api.example.com/custom/chat?api-version=2024-02-01#frag"
        assertEquals(custom, EndpointCompleter.completeEndpoint(custom))
    }

    @Test
    fun `provider overloads keep query strings while completing or leaving native endpoints`() {
        assertEquals(
            "https://api.example.com/v1/responses?api-version=2024-02-01",
            EndpointCompleter.completeEndpoint(
                "https://api.example.com?api-version=2024-02-01",
                ApiProviderType.OPENAI_RESPONSES_GENERIC,
            ),
        )
        assertEquals(
            "https://api.example.com/anthropic/v1/messages?x=1",
            EndpointCompleter.completeEndpoint(
                "https://api.example.com/anthropic/?x=1",
                ApiProviderType.ANTHROPIC_GENERIC,
            ),
        )
        val native = "https://generativelanguage.googleapis.com/v1beta/models?key=demo"
        assertEquals(
            native,
            EndpointCompleter.completeEndpoint(native, ApiProviderType.GOOGLE),
        )
    }

    @Test
    fun `non http schemes are left untouched like the Rust implementation`() {
        assertEquals("file:///v1", EndpointCompleter.completeEndpoint("file:///v1"))
    }
}
