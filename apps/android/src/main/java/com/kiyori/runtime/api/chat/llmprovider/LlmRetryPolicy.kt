package com.kiyori.runtime.api.chat.llmprovider



internal object LlmRetryPolicy {
    const val MAX_RETRY_ATTEMPTS = 5
    private const val RETRY_BASE_DELAY_MS = 1000L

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

    fun nextDelayMs(retryAttempt: Int): Long {
        val normalizedAttempt = retryAttempt.coerceAtLeast(1)
        return RETRY_BASE_DELAY_MS * (1L shl (normalizedAttempt - 1))
    }
}
