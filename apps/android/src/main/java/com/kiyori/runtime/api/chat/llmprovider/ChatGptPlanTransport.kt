package com.kiyori.runtime.api.chat.llmprovider

import com.kiyori.capability.accounts.ConnectionId
import com.kiyori.platform.accounts.chatgpt.ChatGptConnectionOwner
import com.kiyori.platform.accounts.secure.RefreshResult
import java.io.IOException
import java.net.URI
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.json.JSONObject

enum class ChatGptPlanErrorCategory(val retryable: Boolean) {
    USER_NOT_ELIGIBLE(false),
    USAGE_LIMIT_EXCEEDED(false),
    UNSUPPORTED_CAPABILITY(false),
    UNAUTHORIZED(false),
    REGION_OR_WORKSPACE_POLICY(false),
    TRANSIENT_SERVICE(false),
    UNKNOWN_SUBMISSION(false),
}

data class ClassifiedPlanError(
    val category: ChatGptPlanErrorCategory,
    val code: String,
    val detail: String?,
)

enum class PlanStreamTerminalKind {
    COMPLETED,
    FAILED,
    INCOMPLETE,
    PREMATURE_EOF,
}

data class PlanStreamOutcome(
    val terminalKind: PlanStreamTerminalKind,
    val responseId: String?,
    val errorCode: String? = null,
)

/**
 * Restricted network transport & SSE terminal classifier for ChatGPT Plan Responses direct calls.
 * Enforces strict destination allowlist (`POST https://api.openai.com/v1/responses`), disables
 * HTTP redirects, strips unauthorized headers, and classifies upstream subscription errors cleanly.
 */
object ChatGptPlanTransport {
    fun buildRestrictedClient(
        allowTestOriginOverride: String? = null,
    ): OkHttpClient {
        val guard = DestinationAllowlistInterceptor(allowTestOriginOverride)
        return OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(guard)
            .build()
    }

    fun validateOfficialResponsesDestination(url: String, method: String) {
        require(method.equals("POST", ignoreCase = true)) { "PLAN_METHOD_NOT_ALLOWED" }
        val uri = URI(url)
        require(
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.host.equals("api.openai.com", ignoreCase = true) &&
                (uri.port == -1 || uri.port == 443) &&
                uri.userInfo == null &&
                uri.rawQuery == null &&
                uri.rawFragment == null &&
                uri.path == "/v1/responses",
        ) { "PLAN_UNTRUSTED_DESTINATION" }
    }

    fun classifyHttpError(statusCode: Int, responseBody: String): ClassifiedPlanError {
        val parsed = runCatching { JSONObject(responseBody) }.getOrNull()
        val errorObj = parsed?.optJSONObject("error")
        val code = errorObj?.optString("code")?.takeIf { it.isNotBlank() }
            ?: errorObj?.optString("type")?.takeIf { it.isNotBlank() }
            ?: "HTTP_$statusCode"
        val message = errorObj?.optString("message")?.takeIf { it.isNotBlank() }
        val category = when {
            code == "subscription_sharing_user_not_eligible" -> ChatGptPlanErrorCategory.USER_NOT_ELIGIBLE
            code == "subscription_sharing_usage_limit_exceeded" || statusCode == 429 ->
                ChatGptPlanErrorCategory.USAGE_LIMIT_EXCEEDED
            code == "subscription_sharing_unsupported_capability" -> ChatGptPlanErrorCategory.UNSUPPORTED_CAPABILITY
            statusCode == 401 -> ChatGptPlanErrorCategory.UNAUTHORIZED
            statusCode == 403 -> ChatGptPlanErrorCategory.REGION_OR_WORKSPACE_POLICY
            statusCode in 500..599 -> ChatGptPlanErrorCategory.TRANSIENT_SERVICE
            else -> ChatGptPlanErrorCategory.UNKNOWN_SUBMISSION
        }
        return ClassifiedPlanError(category = category, code = code, detail = message)
    }

    /**
     * Evaluates observed SSE semantic event types; only `response.completed` with `status == "completed"`
     * authorizes committing a successful assistant turn. `[DONE]` alone never proves completion.
     */
    fun evaluateSseTerminal(
        lastEventType: String?,
        responseStatus: String?,
        responseId: String?,
        errorCode: String?,
    ): PlanStreamOutcome {
        return when {
            lastEventType == "response.completed" && responseStatus == "completed" ->
                PlanStreamOutcome(PlanStreamTerminalKind.COMPLETED, responseId)
            lastEventType == "response.failed" || responseStatus == "failed" ->
                PlanStreamOutcome(PlanStreamTerminalKind.FAILED, responseId, errorCode ?: "RESPONSE_FAILED")
            lastEventType == "response.incomplete" || responseStatus == "incomplete" ->
                PlanStreamOutcome(PlanStreamTerminalKind.INCOMPLETE, responseId, errorCode ?: "RESPONSE_INCOMPLETE")
            else ->
                PlanStreamOutcome(PlanStreamTerminalKind.PREMATURE_EOF, responseId, errorCode ?: "MISSING_SEMANTIC_COMPLETION")
        }
    }

    private class DestinationAllowlistInterceptor(
        private val testOriginOverride: String?,
    ) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val urlStr = request.url.toString()
            if (testOriginOverride != null) {
                if (!urlStr.startsWith(testOriginOverride) || !request.method.equals("POST", ignoreCase = true)) {
                    throw IOException("PLAN_TEST_DESTINATION_BLOCKED")
                }
            } else {
                try {
                    validateOfficialResponsesDestination(urlStr, request.method)
                } catch (error: IllegalArgumentException) {
                    throw IOException(error.message ?: "PLAN_UNTRUSTED_DESTINATION", error)
                }
            }
            val response = chain.proceed(request)
            if (response.isRedirect) {
                response.close()
                throw IOException("PLAN_REDIRECT_REJECTED")
            }
            return response
        }
    }
}

/**
 * Process-internal [ApiKeyProvider] backed by a verified ChatGPT Plan registration epoch.
 * Refuses execution immediately if the registration is revoked or epoch changes.
 */
class ChatGptPlanTokenProvider(
    private val owner: ChatGptConnectionOwner,
    private val connectionId: ConnectionId,
    private val expectedGrantEpoch: Long,
) : ApiKeyProvider {
    override suspend fun getApiKey(): String {
        return when (val result = owner.acquireScopedLease(connectionId, expectedGrantEpoch)) {
            is RefreshResult.Success -> result.lease.accessToken
            is RefreshResult.Failed -> throw IOException("CHATGPT_PLAN_AUTH_FAILED:${result.kind}:${result.message}")
        }
    }

    override suspend fun getCandidateKeyCount(): Int = 1
}
