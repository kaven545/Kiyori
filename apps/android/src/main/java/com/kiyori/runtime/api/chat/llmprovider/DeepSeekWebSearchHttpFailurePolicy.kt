package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONObject

internal data class DeepSeekWebSearchHttpFailureDetails(
    val providerErrorType: String?,
    val providerErrorCode: String?,
    val providerRequestId: String?,
)

internal object DeepSeekWebSearchHttpFailurePolicy {
    fun parseDetails(
        responseBody: String,
        providerRequestId: String?,
    ): DeepSeekWebSearchHttpFailureDetails {
        val normalizedRequestId = sanitizeRequestId(providerRequestId)
        val parsed = runCatching { JSONObject(responseBody.trim()) }.getOrNull()
        val errorValue = parsed?.opt("error")
        val errorObject = errorValue as? JSONObject
        val providerErrorType =
            sanitizeToken(
                (errorObject?.opt("type") as? String) ?: (parsed?.opt("type") as? String),
            )
        val providerErrorCode =
            sanitizeToken(
                (errorObject?.opt("code") as? String) ?: (parsed?.opt("code") as? String),
            )
        return DeepSeekWebSearchHttpFailureDetails(
            providerErrorType = providerErrorType,
            providerErrorCode = providerErrorCode,
            providerRequestId = normalizedRequestId,
        )
    }

    fun exception(
        statusCode: Int,
        details: DeepSeekWebSearchHttpFailureDetails =
            DeepSeekWebSearchHttpFailureDetails(
                providerErrorType = null,
                providerErrorCode = null,
                providerRequestId = null,
            ),
    ): DeepSeekWebSearchException {
        val code =
            when (statusCode) {
                401, 403 -> DeepSeekWebSearchErrorCode.API_KEY_INVALID
                402 -> DeepSeekWebSearchErrorCode.INSUFFICIENT_BALANCE
                429 -> DeepSeekWebSearchErrorCode.RATE_LIMITED
                else -> DeepSeekWebSearchErrorCode.HTTP_FAILURE
            }
        val message =
            when (statusCode) {
                401, 403 -> "DeepSeek Search API key was rejected."
                402 -> "DeepSeek account balance is insufficient for Search."
                404 -> "DeepSeek Search endpoint returned HTTP 404; verify that the relay supports /v1/tools/search."
                429 -> "DeepSeek Search was rate limited."
                else -> "DeepSeek Search failed with HTTP $statusCode."
            }
        return DeepSeekWebSearchException(
            code = code,
            message = message,
            httpStatus = statusCode,
            providerErrorType = details.providerErrorType,
            providerErrorCode = details.providerErrorCode,
            providerRequestId = details.providerRequestId,
            submissionState = DeepSeekWebSearchSubmissionState.RESPONSE_STARTED.wireValue,
        )
    }

    fun sanitizeRequestId(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val sanitized =
            raw.trim()
                .take(MAX_REQUEST_ID_CHARACTERS)
                .map { character ->
                    if (character.isLetterOrDigit() || character in "._:-") character else '_'
                }
                .joinToString("")
        return sanitized.ifBlank { null }
    }

    private fun sanitizeToken(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val sanitized =
            value
                .take(MAX_ERROR_TOKEN_CHARACTERS)
                .map { character ->
                    if (character.isLetterOrDigit() || character in "._:-") character else '_'
                }
                .joinToString("")
                .trim('_')
        return sanitized.ifBlank { null }
    }

    private const val MAX_REQUEST_ID_CHARACTERS = 128
    private const val MAX_ERROR_TOKEN_CHARACTERS = 80
}
