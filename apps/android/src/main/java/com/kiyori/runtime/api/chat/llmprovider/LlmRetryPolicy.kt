package com.kiyori.runtime.api.chat.llmprovider



internal object LlmRetryPolicy {
    const val MAX_RETRY_ATTEMPTS = 5
    private const val RETRY_BASE_DELAY_MS = 1000L
    private const val MIN_RETRY_AFTER_MS = 1000L
    private const val MAX_RETRY_AFTER_MS = 30_000L

    fun connectionRetryLimit(failure: Exception, configuredLimit: Int): Int {
        // 证书/主机身份错误重试无效；握手关闭最多重试一次，避免 31 秒重复等待同一失败。
        var cause: Throwable? = failure
        val visited = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        while (cause != null && visited.add(cause)) {
            if (cause is javax.net.ssl.SSLPeerUnverifiedException ||
                cause is java.security.cert.CertificateException ||
                cause is java.security.cert.CertPathValidatorException) return 0
            cause = cause.cause
        }
        return if (failure is javax.net.ssl.SSLHandshakeException) minOf(1, configuredLimit) else configuredLimit
    }

    /** 解析 HTTP 429 的 Retry-After 头（支持秒数或 IMF-fixdate），收敛到安全等待区间。 */
    fun parseRetryAfterMs(headerValue: String?, nowMs: Long = System.currentTimeMillis()): Long? {
        val raw = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        raw.toDoubleOrNull()?.let { seconds ->
            if (!seconds.isFinite() || seconds <= 0.0) return MIN_RETRY_AFTER_MS
            return (seconds * 1000.0).toLong().coerceIn(MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS)
        }
        val parsedMs = runCatching {
            java.time.ZonedDateTime.parse(raw, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant()
                .toEpochMilli()
        }.getOrNull() ?: return null
        return (parsedMs - nowMs).coerceIn(MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS)
    }

    fun nextDelayMs(retryAttempt: Int, retryAfterMs: Long? = null): Long {
        val normalizedAttempt = retryAttempt.coerceAtLeast(1)
        val backoff = RETRY_BASE_DELAY_MS * (1L shl (normalizedAttempt - 1))
        return retryAfterMs?.coerceIn(MIN_RETRY_AFTER_MS, MAX_RETRY_AFTER_MS)?.let { maxOf(backoff, it) }
            ?: backoff
    }

    /** 为常见中转站/上游 HTTP 错误提供明确中文排查建议，不隐藏原始错误细节。 */
    fun formatRelayDiagnosticHint(statusCode: Int, detail: String): String? {
        val lower = detail.lowercase()
        return when {
            statusCode == 401 ->
                "API Key 无效或已过期，请核对当前渠道密钥与端点是否匹配。"
            statusCode == 403 && ("/v1/messages" in lower || "dispatch" in lower || "permission_error" in lower) ->
                "当前渠道分组未开放此协议路径，请切换至该渠道支持的协议（如 Chat Completions 或 Responses）。"
            statusCode == 400 && "unsupported parameter" in lower && "background" in lower ->
                "该中转不支持 background 参数；请确认使用兼容 Responses 协议而非官方专属端点。"
            statusCode == 400 && ("reasoning" in lower || "effort" in lower) && "none" in lower ->
                "当前模型不支持关闭思考（none），请开启思考并选择合适的思考强度。"
            statusCode == 429 ->
                "上游触发限流（429），可稍后重试或检查中转额度/并发限制。"
            statusCode in setOf(502, 503) && ("model_not_found" in lower || "no available" in lower || "distributor" in lower || "channel" in lower) ->
                "中转上游暂无可用渠道支持该模型或接口，请核对模型名与协议。"
            else -> null
        }
    }
}
