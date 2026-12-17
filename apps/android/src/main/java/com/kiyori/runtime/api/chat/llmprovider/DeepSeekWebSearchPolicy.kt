package com.kiyori.runtime.api.chat.llmprovider

import java.net.URI
import java.util.Locale

internal object DeepSeekWebSearchPolicy {
    fun validateBinding(binding: DeepSeekWebSearchBinding) {
        if (binding.toolPkgId != DeepSeekWebSearchContract.TOOLPKG_ID) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.CALLER_NOT_AUTHORIZED,
                message = "DeepSeek Search binding belongs to an unexpected ToolPkg.",
            )
        }
        validateEndpoint(binding.endpoint)
        validateCredential(binding.apiKey)
        validateDefaultCount(binding.defaultCount)
        validateTimeoutSeconds(binding.timeoutSeconds)
    }

    /**
     * Normalize a user-entered official or third-party DeepSeek Search endpoint to a canonical
     * HTTPS Search Tool URL. Accepts blank (defaults to official), bare host, `/v1`, `/v1/response`,
     * `/v1/responses`, `/v1/chat/completions`, `/tools/search`, `/v1/tools/search`, and custom
     * relay path prefixes.
     */
    fun normalizeEndpoint(rawEndpoint: String): String {
        val trimmed = rawEndpoint.trim()
        if (trimmed.isEmpty()) {
            return DeepSeekWebSearchContract.ENDPOINT
        }
        val withoutTrailingSlash = trimmed.trimEnd('/')
        val uri =
            runCatching { URI(trimmed) }.getOrNull()
                ?: throw DeepSeekWebSearchException(
                    code = DeepSeekWebSearchErrorCode.ENDPOINT_INVALID,
                    message = "DeepSeek Search endpoint is not a valid URI.",
                )
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.ENDPOINT_NOT_HTTPS,
                message = "DeepSeek Search endpoint must use HTTPS.",
            )
        }
        val host = uri.host
        if (
            host.isNullOrBlank() ||
                uri.userInfo != null ||
                uri.rawQuery != null ||
                uri.rawFragment != null
        ) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.ENDPOINT_INVALID,
                message =
                    "DeepSeek Search endpoint must have a valid host and no userinfo, query, " +
                        "or fragment.",
            )
        }
        val normalizedPath = uri.rawPath.orEmpty().trimEnd('/')
        val lowerPath = normalizedPath.lowercase(Locale.ROOT)
        val versionedApiSuffixes =
            listOf(
                "/v1/responses",
                "/v1/response",
                "/v1/chat/completions",
                "/v1/messages",
            )
        for (suffix in versionedApiSuffixes) {
            if (lowerPath.endsWith(suffix)) {
                val prefix = withoutTrailingSlash.dropLast(suffix.length)
                return "$prefix/v1/tools/search"
            }
        }
        val rootApiSuffixes =
            listOf(
                "/responses",
                "/response",
                "/chat/completions",
                "/messages",
            )
        for (suffix in rootApiSuffixes) {
            if (lowerPath.endsWith(suffix)) {
                val prefix = withoutTrailingSlash.dropLast(suffix.length)
                return "$prefix/v1/tools/search"
            }
        }
        return when {
            normalizedPath.isEmpty() -> "$withoutTrailingSlash/v1/tools/search"
            lowerPath.endsWith("/v1/tools/search") -> withoutTrailingSlash
            lowerPath.endsWith("/tools/search") -> {
                if (host.equals("api.deepseek.com", ignoreCase = true)) {
                    "${withoutTrailingSlash.dropLast("/tools/search".length)}/v1/tools/search"
                } else {
                    withoutTrailingSlash
                }
            }
            lowerPath.endsWith("/v1") -> "$withoutTrailingSlash/tools/search"
            else -> "$withoutTrailingSlash/v1/tools/search"
        }
    }

    fun validateEndpoint(endpoint: String): URI {
        val normalized = normalizeEndpoint(endpoint)
        return URI(normalized)
    }

    fun validateCredential(apiKey: String) {
        requireNonBlank(apiKey, DeepSeekWebSearchErrorCode.API_KEY_MISSING, "DeepSeek Search API key is missing.")
        if (apiKey.any { character -> character == '\r' || character == '\n' }) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.API_KEY_INVALID,
                message = "DeepSeek Search API key is invalid.",
            )
        }
    }

    fun validateDefaultCount(count: Int) {
        if (count !in DeepSeekWebSearchContract.MIN_COUNT..DeepSeekWebSearchContract.MAX_COUNT) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.CONFIG_SOURCE_INVALID,
                message =
                    "DeepSeek Search default count must be between " +
                        "${DeepSeekWebSearchContract.MIN_COUNT} and " +
                        "${DeepSeekWebSearchContract.MAX_COUNT}.",
            )
        }
    }

    fun validateTimeoutSeconds(timeoutSeconds: Int) {
        if (timeoutSeconds !in DeepSeekWebSearchContract.MIN_TIMEOUT_SECONDS..DeepSeekWebSearchContract.MAX_TIMEOUT_SECONDS) {
            throw DeepSeekWebSearchException(
                code = DeepSeekWebSearchErrorCode.CONFIG_SOURCE_INVALID,
                message =
                    "DeepSeek Search timeout must be between " +
                        "${DeepSeekWebSearchContract.MIN_TIMEOUT_SECONDS} and " +
                        "${DeepSeekWebSearchContract.MAX_TIMEOUT_SECONDS} seconds.",
            )
        }
    }

    fun normalizeQuery(rawQuery: String): String {
        val query = rawQuery.trim()
        val codePoints = query.codePointCount(0, query.length)
        if (codePoints == 0) {
            throw deepSeekWebSearchInvalidArgument(
                field = "query",
                reason = DeepSeekWebSearchArgumentReason.MISSING,
                message = "DeepSeek Search query is required.",
            )
        }
        if (codePoints > DeepSeekWebSearchContract.MAX_QUERY_CODE_POINTS) {
            throw deepSeekWebSearchInvalidArgument(
                field = "query",
                reason = DeepSeekWebSearchArgumentReason.TOO_LARGE,
                message =
                    "DeepSeek Search query must contain at most " +
                        "${DeepSeekWebSearchContract.MAX_QUERY_CODE_POINTS} Unicode characters.",
            )
        }
        return query
    }

    fun normalizeOriQuestion(rawQuestion: String?): String? {
        if (rawQuestion == null) return null
        val question = rawQuestion.trim()
        val codePoints = question.codePointCount(0, question.length)
        if (codePoints == 0) {
            throw deepSeekWebSearchInvalidArgument(
                field = "ori_question",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message = "DeepSeek Search ori_question must not be blank.",
            )
        }
        if (codePoints > DeepSeekWebSearchContract.MAX_ORIGINAL_QUESTION_CODE_POINTS) {
            throw deepSeekWebSearchInvalidArgument(
                field = "ori_question",
                reason = DeepSeekWebSearchArgumentReason.TOO_LARGE,
                message =
                    "DeepSeek Search ori_question must contain at most " +
                        "${DeepSeekWebSearchContract.MAX_ORIGINAL_QUESTION_CODE_POINTS} Unicode characters.",
            )
        }
        return question
    }

    fun normalizeLocalization(rawLocalization: String?): String? {
        if (rawLocalization == null) return null
        val localization = rawLocalization.trim()
        if (localization.isEmpty()) return null
        if (
            localization.length > DeepSeekWebSearchContract.MAX_LOCALIZATION_LENGTH ||
                localization.any { it.isISOControl() }
        ) {
            throw deepSeekWebSearchInvalidArgument(
                field = "localization",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message = "DeepSeek Search localization must be a valid IP or location string.",
            )
        }
        return localization
    }

    fun validateRequestCount(count: Int) {
        if (count !in DeepSeekWebSearchContract.MIN_COUNT..DeepSeekWebSearchContract.MAX_COUNT) {
            throw deepSeekWebSearchInvalidArgument(
                field = "count",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message =
                    "DeepSeek Search count must be between " +
                        "${DeepSeekWebSearchContract.MIN_COUNT} and " +
                        "${DeepSeekWebSearchContract.MAX_COUNT}.",
            )
        }
    }

    fun validateEffectiveRequest(request: DeepSeekWebSearchEffectiveRequest) {
        if (request.query != normalizeQuery(request.query)) {
            throw deepSeekWebSearchInvalidArgument(
                field = "query",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message = "DeepSeek Search query must be normalized before dispatch.",
            )
        }
        validateRequestCount(request.count)
        if (request.oriQuestion != null && request.oriQuestion != normalizeOriQuestion(request.oriQuestion)) {
            throw deepSeekWebSearchInvalidArgument(
                field = "ori_question",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message = "DeepSeek Search ori_question must be normalized before dispatch.",
            )
        }
        if (request.localization != null && request.localization != normalizeLocalization(request.localization)) {
            throw deepSeekWebSearchInvalidArgument(
                field = "localization",
                reason = DeepSeekWebSearchArgumentReason.INVALID_VALUE,
                message = "DeepSeek Search localization must be normalized before dispatch.",
            )
        }
    }

    fun compileEffectiveRequest(
        binding: DeepSeekWebSearchBinding,
        request: DeepSeekWebSearchRequest,
    ): DeepSeekWebSearchEffectiveRequest {
        validateBinding(binding)
        val effective =
            DeepSeekWebSearchEffectiveRequest(
                requestId = request.requestId,
                query = normalizeQuery(request.query),
                count = request.count ?: binding.defaultCount,
                needContent = request.needContent ?: binding.needContent,
                oriQuestion = normalizeOriQuestion(request.oriQuestion),
                localization = normalizeLocalization(request.localization),
            )
        validateEffectiveRequest(effective)
        return effective
    }

    private fun requireNonBlank(
        value: String,
        code: DeepSeekWebSearchErrorCode,
        message: String,
    ) {
        if (value.isBlank()) {
            throw DeepSeekWebSearchException(code = code, message = message)
        }
    }
}
