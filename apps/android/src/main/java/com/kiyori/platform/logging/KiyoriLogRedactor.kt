package com.kiyori.platform.logging

import java.net.URI
import java.util.Locale

/**
 * Single authoritative secret redactor shared across system/file logging, crash persistence,
 * and diagnostic view/copy/export surfaces (R2-20 / R3-16 / R3-17).
 *
 * Handles:
 * - Bearer / Basic authorization tokens
 * - HTTP credential headers (`Authorization`, `Proxy-Authorization`, `Cookie`, `Set-Cookie`, `X-Api-Key`)
 * - Sensitive URL query parameters
 * - Escape-aware JSON double-quoted values (including `\"`, `\\`, and truncated strings without closing quote)
 * - Escape-aware single-quoted values and unquoted key=value / key:value pairs
 * - Known provider API key prefixes (`sk-`, `ghp_`, `github_pat_`, `AIza`, `xox...`)
 */
object KiyoriLogRedactor {

    private const val REDACTED = "<redacted>"

    private const val SECRET_KEY_PATTERN =
        "(?:api[_-]?key|apikey|bearer[_-]?token|auth[_-]?token|access[_-]?token|refresh[_-]?token|" +
            "session[_-]?token|client[_-]?secret|app[_-]?secret|password|passwd|pwd|secret|" +
            "authorization|proxy[_-]?authorization|cookie|set[_-]?cookie|private[_-]?key|x[_-]?api[_-]?key|credential)"

    private val SENSITIVE_KEY_NAMES = setOf(
        "api_key", "apikey", "api-key",
        "bearer_token", "bearer-token",
        "auth_token", "auth-token",
        "access_token", "access-token",
        "refresh_token", "refresh-token",
        "session_token", "session-token",
        "client_secret", "client-secret",
        "app_secret", "app-secret",
        "password", "passwd", "pwd",
        "secret", "authorization", "proxy-authorization",
        "cookie", "set-cookie", "private_key", "private-key",
        "x-api-key", "x_api_key", "credential"
    )

    private val HTTP_COOKIE_HEADER_REGEX = Regex(
        """(?im)(^|\r?\n)([ \t]*(?:cookie|set-cookie)\s*:\s*)([^\r\n]+)"""
    )

    private val HTTP_AUTH_HEADER_REGEX = Regex(
        """(?i)\b((?:authorization|proxy-authorization|x-api-key)\s*:\s*)(?:(?:Bearer|Basic|Digest|Token)\s+[^\s,;\r\n]+|[^\s,;\r\n]+)"""
    )

    private val BEARER_OR_BASIC_REGEX = Regex(
        """(?i)\b(Bearer|Basic)\s+([A-Za-z0-9._~+/=-]{4,})"""
    )

    private val QUERY_SECRET_REGEX = Regex(
        """(?i)([?&](?:api[_-]?key|key|token|access[_-]?token|auth[_-]?token|refresh[_-]?token|bearer|secret|client[_-]?secret|app[_-]?secret|password|passwd|pwd|sig|signature|session|cookie|credential)=)([^&#\s"']+)"""
    )

    // R2-20 / R3-17: 严格按 JSON 字符串转义语法 `(?:\\.|[^"\\])*` 匹配完整双引号值（兼容截断到末尾无闭合引号），
    // 防止包含 `\"` 或 `\\` 的密钥截断并泄露转义引号后的尾部原文。
    private val JSON_SECRET_REGEX = Regex(
        """(?i)("$SECRET_KEY_PATTERN"\s*:\s*")((?:\\.|[^"\\])*)("|$)"""
    )

    private val SINGLE_QUOTED_SECRET_REGEX = Regex(
        """(?i)(['"]?$SECRET_KEY_PATTERN['"]?\s*[:=]\s*')((?:\\.|[^'\\])*)('|$)"""
    )

    private val DOUBLE_QUOTED_KV_SECRET_REGEX = Regex(
        """(?i)(\b$SECRET_KEY_PATTERN\s*=\s*")((?:\\.|[^"\\])*)("|$)"""
    )

    private val KV_SECRET_REGEX = Regex(
        """(?i)\b($SECRET_KEY_PATTERN\s*[=:]\s*)([^\s,;'"&}\]]{4,})"""
    )

    private val PROVIDER_KEY_REGEX = Regex(
        """\b(?:sk-[A-Za-z0-9_-]{12,}|ghp_[A-Za-z0-9]{20,}|gho_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|AIza[0-9A-Za-z_-]{20,}|xox[baprs]-[0-9A-Za-z-]{12,})\b"""
    )

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var result = text
        result = HTTP_COOKIE_HEADER_REGEX.replace(result) { match ->
            val current = match.groupValues[3].trim()
            if (current.equals(REDACTED, ignoreCase = true) || current.equals("[redacted]", ignoreCase = true)) {
                match.value
            } else {
                "${match.groupValues[1]}${match.groupValues[2]}$REDACTED"
            }
        }
        result = HTTP_AUTH_HEADER_REGEX.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED"
        }
        result = JSON_SECRET_REGEX.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED${match.groupValues[3]}"
        }
        result = SINGLE_QUOTED_SECRET_REGEX.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED${match.groupValues[3]}"
        }
        result = DOUBLE_QUOTED_KV_SECRET_REGEX.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED${match.groupValues[3]}"
        }
        result = BEARER_OR_BASIC_REGEX.replace(result) { match ->
            "${match.groupValues[1]} $REDACTED"
        }
        result = QUERY_SECRET_REGEX.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED"
        }
        result = KV_SECRET_REGEX.replace(result) { match ->
            val value = match.groupValues[2]
            if (value.equals("<none>", ignoreCase = true) ||
                value.equals("<configured>", ignoreCase = true) ||
                value.equals(REDACTED, ignoreCase = true) ||
                value.equals("[redacted]", ignoreCase = true)
            ) {
                match.value
            } else {
                "${match.groupValues[1]}$REDACTED"
            }
        }
        result = PROVIDER_KEY_REGEX.replace(result, REDACTED)
        return result
    }

    /**
     * Structured redaction helper for callers emitting key-value diagnostics before serialization,
     * replacing sensitive values with `<redacted>` while retaining non-sensitive diagnostic fields.
     */
    fun redactStructuredFields(fields: Map<String, Any?>): Map<String, String> {
        val out = LinkedHashMap<String, String>(fields.size)
        for ((key, value) in fields) {
            val normalizedKey = key.trim().lowercase(Locale.ROOT)
            val isSensitive = normalizedKey in SENSITIVE_KEY_NAMES ||
                normalizedKey.endsWith("_secret") ||
                normalizedKey.endsWith("_token") ||
                normalizedKey.endsWith("_key") ||
                normalizedKey.contains("password")
            out[key] = if (isSensitive) {
                if (value == null) "<none>" else "$REDACTED(len=${value.toString().length})"
            } else {
                redact(value?.toString() ?: "null")
            }
        }
        return out
    }

    fun redactUrl(rawUrl: String?): String {
        if (rawUrl.isNullOrBlank()) return "<none>"
        val parsed = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return redact(rawUrl)
        val scheme = parsed.scheme
        val host = parsed.host
        if (scheme.isNullOrBlank() || host.isNullOrBlank()) {
            return redact(rawUrl)
        }
        val portPart = if (parsed.port != -1) ":${parsed.port}" else ""
        val pathPart = parsed.rawPath.orEmpty()
        val querySuffix = if (!parsed.rawQuery.isNullOrEmpty()) "?<redacted-query>" else ""
        return "$scheme://$host$portPart$pathPart$querySuffix"
    }
}
