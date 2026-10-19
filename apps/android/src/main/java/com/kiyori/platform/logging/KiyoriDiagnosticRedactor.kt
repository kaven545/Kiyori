package com.kiyori.platform.logging

/** 日志显示/导出的最后一道文本脱敏；不把任意业务词或普通 URL 当作密钥。 */
internal object KiyoriDiagnosticRedactor {
    private val header = Regex("(?im)\\b(authorization|proxy-authorization|cookie|set-cookie)\\s*:\\s*[^\\r\\n]+")
    private val secret = Regex("(?i)([\"']?(?:api[_-]?key|access[_-]?token|refresh[_-]?token|password|client[_-]?secret|app[_-]?secret)[\"']?\\s*[:=]\\s*)(?:\"[^\"]*\"|'[^']*'|[^\\s,;&}]+)")
    private val query = Regex("(?i)([?&](?:key|token|signature|sig|credential|api_key|access_token)=)[^&#\\s]+")
    private val bearer = Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]+=*")
    private val knownKey = Regex("\\bsk-[A-Za-z0-9_-]{16,}\\b")
    fun redact(text: String): String {
        var value = header.replace(text) { "${it.groupValues[1]}: [redacted]" }
        value = secret.replace(value) { "${it.groupValues[1]}[redacted]" }
        value = query.replace(value) { "${it.groupValues[1]}[redacted]" }
        return knownKey.replace(bearer.replace(value, "Bearer [redacted]"), "[redacted]")
    }
}
