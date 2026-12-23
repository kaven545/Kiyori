package com.kiyori.capability.engines

import org.json.JSONArray
import org.json.JSONObject

/**
 * Structured, sanitized tool error contract shared across script bridges, native tools,
 * Codex dynamic tools, inspector drawers, and diagnostic exports (Chapter 06.5 / F12 / B08-07..08).
 *
 * Guarantees:
 * - Never includes raw search queries, full URLs, credentials, headers, or raw HTML bodies.
 * - `httpStatus` is present ONLY when an HTTP status was genuinely observed (null on local validation).
 * - Preserves structured `attempts`, `field`, `range`, and `retryAfterSeconds` across every layer.
 */
data class ToolFailureAttempt(
    val attemptIndex: Int,
    val statusCode: Int? = null,
    val safeMessage: String,
    val maskedKey: String? = null,
)

data class ToolFailure(
    val code: String,
    val stage: String, // "validation" | "authorization" | "transport" | "upstream_http" | "budget" | "decode"
    val safeMessage: String,
    val field: String? = null,
    val rangeMin: Long? = null,
    val rangeMax: Long? = null,
    val httpStatus: Int? = null,
    val retryAfterSeconds: Long? = null,
    val attempts: List<ToolFailureAttempt> = emptyList(),
    val retryPolicy: String = "do_not_retry", // "change_input" | "retry_after" | "user_confirm" | "do_not_retry"
    val traceRef: String,
) {
    fun toSafeJson(): JSONObject = JSONObject().apply {
        put("success", false)
        put("code", code)
        put("stage", stage)
        put("safeMessage", safeMessage)
        if (field != null) put("field", field)
        if (rangeMin != null && rangeMax != null) {
            put("range", JSONArray().put(rangeMin).put(rangeMax))
        }
        put("httpStatus", httpStatus ?: JSONObject.NULL)
        if (retryAfterSeconds != null) put("retryAfterSeconds", retryAfterSeconds)
        put(
            "attempts",
            JSONArray().apply {
                attempts.forEach { a ->
                    put(
                        JSONObject().apply {
                            put("attemptIndex", a.attemptIndex)
                            if (a.statusCode != null) put("statusCode", a.statusCode)
                            put("safeMessage", a.safeMessage)
                            if (a.maskedKey != null) put("maskedKey", a.maskedKey)
                        },
                    )
                }
            },
        )
        put("retryPolicy", retryPolicy)
        put("traceRef", traceRef)
    }
}

/**
 * Local parameter validator for Brave Search LLM Context endpoint (Chapter 06.5 / B08-07).
 * Strictly enforces `maximum_number_of_tokens` in [1024, 32768] when supplied (never silently clamps
 * 700 up to a higher-cost value; omission remains allowed to use server default).
 */
object BraveLlmContextValidator {
    const val MIN_TOKENS = 1024L
    const val MAX_TOKENS = 32768L

    fun validate(
        params: Map<String, Any?>,
        traceRef: String,
    ): ToolFailure? {
        val raw = params["maximum_number_of_tokens"] ?: return null
        val numeric = when (raw) {
            is Number -> {
                val d = raw.toDouble()
                if (d != d.toLong().toDouble()) null else raw.toLong()
            }
            is String -> raw.trim().toLongOrNull()
            else -> null
        }
        if (numeric == null || numeric !in MIN_TOKENS..MAX_TOKENS) {
            return ToolFailure(
                code = "INVALID_ARGUMENT",
                stage = "validation",
                safeMessage = "maximum_number_of_tokens must be an integer between $MIN_TOKENS and $MAX_TOKENS (or omitted).",
                field = "maximum_number_of_tokens",
                rangeMin = MIN_TOKENS,
                rangeMax = MAX_TOKENS,
                httpStatus = null,
                attempts = emptyList(),
                retryPolicy = "change_input",
                traceRef = traceRef,
            )
        }
        return null
    }
}
