package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import java.net.URI

/**
 * 用于自动补全API端点URL的工具类。
 */
object EndpointCompleter {

    /**
     * 为类似OpenAI的服务自动补全API端点URL。
     * - 如果端点是一个基础URL（例如 https://api.example.com），它会自动附加通用的路径 `/v1/chat/completions`。
     * - 如果端点路径以 `/v1` 结尾（例如 https://my-proxy/custom/v1），则会自动附加 `/chat/completions`。
     * 用户可以在URL末尾添加 '#' 来禁用此功能。
     *
     * @param endpoint 用户提供的端点URL。
     * @return 补全后的或原始的端点URL。
     */
    fun completeEndpoint(endpoint: String): String {
        return completeEndpointWithProtocol(endpoint, ApiProtocol.OPENAI_CHAT_COMPLETIONS)
    }

    /**
     * 只在 URI 的 path 上追加协议后缀，并原样保留 query 与 fragment。
     * 不能对整串做字符串后缀拼接：`?api-version=...`、路径尾斜杠或 `#fragment`
     * 会被错误地拼进查询串/片段，例如 Azure 的 api-version 或带缓存的代理地址。
     * Rust 侧 `model_profile::complete_endpoint` 使用相同规则。
     */
    private fun completeEndpointWithProtocol(endpoint: String, protocol: ApiProtocol): String {
        val trimmedEndpoint = endpoint.trim()
        if (trimmedEndpoint.endsWith("#")) {
            return trimmedEndpoint.removeSuffix("#")
        }

        val uri = try {
            URI(trimmedEndpoint)
        } catch (_: Exception) {
            return endpoint
        }
        val scheme = uri.scheme ?: return endpoint
        if (!scheme.equals("http", ignoreCase = true) &&
            !scheme.equals("https", ignoreCase = true)
        ) {
            return endpoint
        }
        val authority = uri.rawAuthority ?: return endpoint
        val schemeText = trimmedEndpoint.substringBefore(':', missingDelimiterValue = "")
        if (schemeText.isEmpty()) return endpoint

        val path = uri.rawPath.orEmpty().removeSuffix("/")
        val suffix = when (protocol) {
            ApiProtocol.OPENAI_CHAT_COMPLETIONS -> "chat/completions"
            ApiProtocol.OPENAI_RESPONSES -> "responses"
            ApiProtocol.ANTHROPIC_MESSAGES -> "messages"
            ApiProtocol.PROVIDER_NATIVE -> return endpoint.trim().removeSuffix("#")
        }
        val completedPath = when {
            protocol == ApiProtocol.ANTHROPIC_MESSAGES &&
                path.endsWith("/anthropic", ignoreCase = true) ->
                "$path/v1/messages"
            path.isEmpty() -> "/v1/$suffix"
            path.endsWith("/v1", ignoreCase = true) -> "$path/$suffix"
            // 不符合补全特征，保持用户输入的原始端点（包括 query/fragment 的原始写法）。
            else -> return endpoint
        }
        return buildString {
            append(schemeText).append("://").append(authority).append(completedPath)
            uri.rawQuery?.let { append('?').append(it) }
            uri.rawFragment?.let { append('#').append(it) }
        }
    }

    fun completeEndpoint(endpoint: String, protocol: ApiProtocol): String {
        return when (protocol) {
            ApiProtocol.OPENAI_CHAT_COMPLETIONS,
            ApiProtocol.OPENAI_RESPONSES,
            ApiProtocol.ANTHROPIC_MESSAGES ->
                completeEndpointWithProtocol(endpoint, protocol)
            ApiProtocol.PROVIDER_NATIVE -> endpoint.trim().removeSuffix("#")
        }
    }

    fun completeEndpoint(endpoint: String, providerType: ApiProviderType): String {
        return when (providerType) {
            ApiProviderType.GOOGLE,
            ApiProviderType.GEMINI_GENERIC,
            ApiProviderType.MNN -> endpoint.trim().removeSuffix("#")

            ApiProviderType.OPENAI_RESPONSES,
            ApiProviderType.OPENAI_RESPONSES_GENERIC ->
                completeEndpoint(endpoint, ApiProtocol.OPENAI_RESPONSES)

            ApiProviderType.ANTHROPIC,
            ApiProviderType.ANTHROPIC_GENERIC ->
                completeEndpoint(endpoint, ApiProtocol.ANTHROPIC_MESSAGES)

            else -> completeEndpoint(endpoint, ApiProtocol.OPENAI_CHAT_COMPLETIONS)
        }
    }
}
