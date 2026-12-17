package com.kiyori.runtime.api.chat.llmprovider

import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal object DeepSeekWebSearchContract {
    const val TOOLPKG_ID = "com.kiyori.deepseek_web_search"
    const val TOOLPKG_VERSION = "1.0.0"
    const val SUBPACKAGE_NAME = "deepseek_web_search"
    const val TOOL_NAME = "deepseek_web_search:deepseek_search"
    const val RESPONSE_SCHEMA_REVISION = 1
    const val ENDPOINT = "https://api.deepseek.com/v1/tools/search"

    const val MAX_QUERY_CODE_POINTS = 10_000
    const val MAX_ORIGINAL_QUESTION_CODE_POINTS = 128
    const val MAX_LOCALIZATION_LENGTH = 64
    const val MIN_COUNT = 1
    const val MAX_COUNT = 50
    const val DEFAULT_COUNT = 10
    const val MIN_TIMEOUT_SECONDS = 1
    const val MAX_TIMEOUT_SECONDS = 300
    const val DEFAULT_TIMEOUT_SECONDS = 60

    const val MAX_ATTEMPTS = 3
    const val MAX_RETRY_AFTER_WAIT_MS = 10_000L
    const val DEFAULT_RETRY_BACKOFF_MS = 500L
    const val MAX_RESPONSE_BYTES = 4L * 1024L * 1024L
    const val MAX_ERROR_RESPONSE_BYTES = 64L * 1024L

    const val ENV_ENDPOINT = "DEEPSEEK_WEB_SEARCH_ENDPOINT"
    const val ENV_API_KEY = "DEEPSEEK_WEB_SEARCH_API_KEY"
    const val ENV_DEFAULT_COUNT = "DEEPSEEK_WEB_SEARCH_DEFAULT_COUNT"
    const val ENV_NEED_CONTENT = "DEEPSEEK_WEB_SEARCH_NEED_CONTENT"
    const val ENV_TIMEOUT_SECONDS = "DEEPSEEK_WEB_SEARCH_TIMEOUT_SECONDS"

    val ENVIRONMENT_NAMES: List<String> =
        listOf(
            ENV_ENDPOINT,
            ENV_API_KEY,
            ENV_DEFAULT_COUNT,
            ENV_NEED_CONTENT,
            ENV_TIMEOUT_SECONDS,
        )
}

internal enum class DeepSeekWebSearchErrorCode {
    CONFIG_SOURCE_INVALID,
    INVALID_ARGUMENT,
    PACKAGE_ENV_MISSING,
    ENDPOINT_INVALID,
    ENDPOINT_NOT_HTTPS,
    API_KEY_MISSING,
    API_KEY_INVALID,
    INSUFFICIENT_BALANCE,
    RATE_LIMITED,
    REQUEST_TIMEOUT,
    REQUEST_CANCELLED,
    NETWORK_FAILURE,
    HTTP_FAILURE,
    RESPONSE_TOO_LARGE,
    RESPONSE_SCHEMA_INVALID,
    CALLER_NOT_AUTHORIZED,
    INTERNAL_ERROR,
}

internal enum class DeepSeekWebSearchArgumentReason {
    MISSING,
    INVALID_TYPE,
    INVALID_VALUE,
    CONFLICT,
    TOO_LARGE,
}

internal enum class DeepSeekWebSearchSubmissionState(val wireValue: String) {
    NOT_SENT("not_sent"),
    SUBMISSION_UNKNOWN("submission_unknown"),
    RESPONSE_STARTED("response_started"),
}

internal enum class DeepSeekWebSearchCancellationOwner(val wireValue: String) {
    TOOLPKG("toolpkg"),
    EXECUTION_OWNER("execution_owner"),
    COROUTINE("coroutine"),
    BRIDGE("bridge"),
    GATEWAY("gateway"),
}

internal enum class DeepSeekWebSearchTerminalOutcome {
    SUCCESS,
    FAILURE,
    CANCELLED,
}

internal enum class DeepSeekWebSearchRequestPhase(val wireValue: String) {
    CREATED("created"),
    PREPARING_HTTP("preparing_http"),
    WAITING_RESPONSE("waiting_response"),
    RETRY_WAIT("retry_wait"),
    PARSING_RESPONSE("parsing_response"),
    DELIVERING_CALLBACK("delivering_callback"),
    TERMINAL("terminal"),
}

internal data class DeepSeekWebSearchBinding(
    val toolPkgId: String,
    val apiKey: String,
    val defaultCount: Int,
    val needContent: Boolean,
    val timeoutSeconds: Int,
    val endpoint: String = DeepSeekWebSearchContract.ENDPOINT,
) {
    fun credentialRevision(): String = deepSeekWebSearchCredentialRevision(apiKey)
}

internal data class DeepSeekWebSearchRequest(
    val requestId: String = "dss_${UUID.randomUUID().toString().replace("-", "")}",
    val query: String,
    val count: Int? = null,
    val needContent: Boolean? = null,
    val oriQuestion: String? = null,
    val localization: String? = null,
)

internal data class DeepSeekWebSearchEffectiveRequest(
    val requestId: String,
    val query: String,
    val count: Int,
    val needContent: Boolean,
    val oriQuestion: String?,
    val localization: String? = null,
)

internal data class DeepSeekWebSearchExecutionDiagnostics(
    val totalElapsedMs: Long,
    val attempts: Int,
    val httpElapsedMs: Long?,
    val retryWaitMs: Long,
    val submissionState: DeepSeekWebSearchSubmissionState,
    val providerRequestId: String?,
) {
    fun toJson(): JSONObject =
        JSONObject()
            .put("total_elapsed_ms", totalElapsedMs)
            .put("attempts", attempts)
            .put("http_elapsed_ms", httpElapsedMs ?: JSONObject.NULL)
            .put("retry_wait_ms", retryWaitMs)
            .put("submission_state", submissionState.wireValue)
            .put("provider_request_id", providerRequestId ?: JSONObject.NULL)
}

internal data class DeepSeekWebSearchResultItem(
    val rank: Int,
    val title: String,
    val url: String,
    val snippet: String,
    val summary: String,
    val content: String,
    val siteName: String?,
    val siteIcon: String?,
    val date: String?,
    val authority: Int,
    val rerankScore: Double,
) {
    fun toJson(): JSONObject =
        JSONObject()
            .put("rank", rank)
            .put("title", title)
            .put("url", url)
            .put("snippet", snippet)
            .put("summary", summary)
            .put("content", content)
            .put("site_name", siteName ?: JSONObject.NULL)
            .put("site_icon", siteIcon ?: JSONObject.NULL)
            .put("date", date ?: JSONObject.NULL)
            .put("authority", authority)
            .put("rerank_score", rerankScore)
}

internal data class DeepSeekWebSearchResult(
    val requestId: String,
    val query: String,
    val count: Int,
    val needContent: Boolean,
    val results: List<DeepSeekWebSearchResultItem>,
    val warnings: List<String>,
    val executionDiagnostics: DeepSeekWebSearchExecutionDiagnostics,
) {
    val resultCount: Int
        get() = results.size

    fun toJson(): JSONObject =
        JSONObject()
            .put("success", true)
            .put("schema_version", DeepSeekWebSearchContract.RESPONSE_SCHEMA_REVISION)
            .put("provider", "deepseek")
            .put("backend", "tools_search")
            .put("request_id", requestId)
            .put("query", query)
            .put("count", count)
            .put("need_content", needContent)
            .put(
                "results",
                JSONArray().apply { results.forEach { item -> put(item.toJson()) } },
            )
            .put("result_count", resultCount)
            .put("warnings", JSONArray(warnings))
            .put("execution_diagnostics", executionDiagnostics.toJson())
}

internal data class DeepSeekWebSearchReadinessCheck(
    val state: String,
    val errorCode: String? = null,
    val message: String? = null,
)

internal data class DeepSeekWebSearchBindingInspection(
    val localValid: Boolean,
    val apiKeyConfigured: Boolean,
    val apiKeyRevision: String?,
    val defaultCount: Int?,
    val needContent: Boolean?,
    val timeoutSeconds: Int?,
    val readiness: Map<String, DeepSeekWebSearchReadinessCheck>,
    val endpointHost: String? = null,
)

internal class DeepSeekWebSearchException(
    val code: DeepSeekWebSearchErrorCode,
    override val message: String,
    val field: String? = null,
    val reason: DeepSeekWebSearchArgumentReason? = null,
    val httpStatus: Int? = null,
    val attempts: Int = 0,
    val providerErrorType: String? = null,
    val providerErrorCode: String? = null,
    val providerRequestId: String? = null,
    val retryWaitMs: Long? = null,
    val phase: String? = null,
    val cancelOwner: String? = null,
    val submissionState: String? = null,
    val elapsedMs: Long? = null,
    val configuredTimeoutMs: Long? = null,
    cause: Throwable? = null,
) : Exception(message, cause) {
    fun withAttempts(
        attempts: Int,
        retryWaitMs: Long? = this.retryWaitMs,
        providerRequestId: String? = this.providerRequestId,
        elapsedMs: Long? = this.elapsedMs,
        phase: String? = this.phase,
        submissionState: String? = this.submissionState,
    ): DeepSeekWebSearchException =
        DeepSeekWebSearchException(
            code = code,
            message = message,
            field = field,
            reason = reason,
            httpStatus = httpStatus,
            attempts = attempts,
            providerErrorType = providerErrorType,
            providerErrorCode = providerErrorCode,
            providerRequestId = providerRequestId ?: this.providerRequestId,
            retryWaitMs = retryWaitMs ?: this.retryWaitMs,
            phase = phase ?: this.phase,
            cancelOwner = cancelOwner,
            submissionState = submissionState ?: this.submissionState,
            elapsedMs = elapsedMs ?: this.elapsedMs,
            configuredTimeoutMs = configuredTimeoutMs,
            cause = this,
        )

    fun toJson(requestId: String?): JSONObject =
        JSONObject()
            .put("success", false)
            .put("attempts", attempts)
            .put(
                "error",
                JSONObject()
                    .put("code", code.name)
                    .put("field", field ?: JSONObject.NULL)
                    .put("reason", reason?.name ?: JSONObject.NULL)
                    .put("message", "[${code.name}] $message")
                    .put("http_status", httpStatus ?: JSONObject.NULL)
                    .put("attempts", attempts)
                    .put("retry_wait_ms", retryWaitMs ?: JSONObject.NULL)
                    .put("provider_error_type", providerErrorType ?: JSONObject.NULL)
                    .put("provider_error_code", providerErrorCode ?: JSONObject.NULL)
                    .put("provider_request_id", providerRequestId ?: JSONObject.NULL)
                    .put("phase", phase ?: JSONObject.NULL)
                    .put("cancel_owner", cancelOwner ?: JSONObject.NULL)
                    .put("submission_state", submissionState ?: JSONObject.NULL)
                    .put("elapsed_ms", elapsedMs ?: JSONObject.NULL)
                    .put("configured_timeout_ms", configuredTimeoutMs ?: JSONObject.NULL)
                    .put("request_id", requestId ?: JSONObject.NULL),
            )
}

internal fun deepSeekWebSearchInvalidArgument(
    field: String,
    reason: DeepSeekWebSearchArgumentReason,
    message: String,
    cause: Throwable? = null,
): DeepSeekWebSearchException =
    DeepSeekWebSearchException(
        code = DeepSeekWebSearchErrorCode.INVALID_ARGUMENT,
        field = field,
        reason = reason,
        message = message,
        submissionState = DeepSeekWebSearchSubmissionState.NOT_SENT.wireValue,
        cause = cause,
    )

internal fun deepSeekWebSearchCredentialRevision(apiKey: String): String =
    deepSeekSha256Hex("deepseek-web-search-credential\u0000${apiKey.trim()}").take(12)

private fun deepSeekSha256Hex(value: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }
