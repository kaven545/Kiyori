package com.kiyori.platform.logging

import java.net.URI

/**
 * Centralized log sanitizer that strips Bearer/Basic credentials, API keys, and sensitive
 * URL query parameters before strings reach Logcat or persistent log files.
 */
object KiyoriLogRedactor {

    private const val REDACTED = "<redacted>"

    private val BEARER_OR_BASIC_REGEX = Regex(
        """(?i)\b(Bearer|Basic)\s+([A-Za-z0-9._~+/=-]{4,})"""
    )

    private val QUERY_SECRET_REGEX = Regex(
        """(?i)([?&](?:api[_-]?key|key|token|access[_-]?token|auth[_-]?token|refresh[_-]?token|bearer|secret|client[_-]?secret|password|passwd|pwd|sig|signature|session|cookie)=)([^&\s#"']+)"""
    )

    private val JSON_SECRET_REGEX = Regex(
        """(?i)("(?:api[_-]?key|bearer[_-]?token|auth[_-]?token|access[_-]?token|refresh[_-]?token|client[_-]?secret|password|passwd|secret|authorization|cookie|private[_-]?key)"\s*:\s*")([^"]+)(")"""
    )

    private val KV_SECRET_REGEX = Regex(
        """(?i)\b((?:api[_-]?key|bearer[_-]?token|auth[_-]?token|access[_-]?token|refresh[_-]?token|client[_-]?secret|password|passwd|secret|authorization)\s*[=:]\s*)([^\s,;'"&}\]]{4,})"""
    )

    private val PROVIDER_KEY_REGEX = Regex(
        """\b(?:sk-[A-Za-z0-9_-]{12,}|ghp_[A-Za-z0-9]{20,}|gho_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|AIza[0-9A-Za-z_-]{20,}|xox[baprs]-[0-9A-Za-z-]{12,})\b"""
    )

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var result = text
        result = BEARER_OR_BASIC_REGEX.replace(result) { match ->
            "${match.groupValues[1]} $REDACTED"
        }
        result = QUERY_SECRET_REGEX.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED"
        }
        result = JSON_SECRET_REGEX.replace(result) { match ->
            "${match.groupValues[1]}$REDACTED${match.groupValues[3]}"
        }
        result = KV_SECRET_REGEX.replace(result) { match ->
            val value = match.groupValues[2]
            if (value.equals("<none>", ignoreCase = true) ||
                value.equals("<configured>", ignoreCase = true) ||
                value.equals(REDACTED, ignoreCase = true)
            ) {
                match.value
            } else {
                "${match.groupValues[1]}$REDACTED"
            }
        }
        result = PROVIDER_KEY_REGEX.replace(result, REDACTED)
        return result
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
