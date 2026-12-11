package com.kiyori.platform.network

import java.net.URI
import java.util.Locale

/**
 * Pure origin and outbound credential-scoping policy shared by workspace HTTP proxy (R2-11)
 * and browser download transport/M3U8 subresources (R2-23).
 *
 * Design invariants:
 * - Origin equality requires exact match of lowercase scheme, lowercase host, and effective port.
 * - Cross-origin requests or redirects MUST NEVER inherit caller credentials (`Authorization`,
 *   `Proxy-Authorization`, `Cookie`, `X-Api-Key`, `X-Auth-Token`, etc.).
 * - HTTPS -> HTTP scheme downgrades MUST strip credentials and `Referer`, and proxy redirects
 *   carrying credentials across a downgrade are blocked outright.
 */
internal object OutboundCredentialPolicy {

    data class OriginKey(
        val scheme: String,
        val host: String,
        val effectivePort: Int
    )

    private val EXACT_SENSITIVE_HEADERS: Set<String> = setOf(
        "authorization",
        "proxy-authorization",
        "cookie",
        "cookie2",
        "x-api-key",
        "api-key",
        "apikey",
        "x-auth-token",
        "x-access-token",
        "x-csrf-token",
        "x-xsrf-token",
        "x-session-token",
        "x-kiyori-workspace-token",
        "private-token",
        "x-goog-api-key",
        "x-openai-api-key"
    )

    fun parseOrigin(rawUrl: String?): OriginKey? {
        if (rawUrl.isNullOrBlank()) return null
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return null
        return parseOrigin(uri)
    }

    fun parseOrigin(uri: URI): OriginKey? {
        val scheme = uri.scheme?.trim()?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
        val port = when {
            uri.port > 0 -> uri.port
            scheme == "https" -> 443
            else -> 80
        }
        return OriginKey(scheme = scheme, host = host, effectivePort = port)
    }

    fun isSameOrigin(a: OriginKey?, b: OriginKey?): Boolean {
        return a != null && b != null && a == b
    }

    fun isSchemeDowngrade(from: OriginKey?, to: OriginKey?): Boolean {
        return from != null && to != null && from.scheme == "https" && to.scheme == "http"
    }

    fun isSensitiveCredentialHeader(headerName: String): Boolean {
        val lower = headerName.trim().lowercase(Locale.ROOT)
        if (lower in EXACT_SENSITIVE_HEADERS) return true
        if (lower.endsWith("-api-key") ||
            lower.endsWith("-auth-token") ||
            lower.endsWith("-access-token") ||
            lower.endsWith("-secret") ||
            lower.endsWith("-secret-key") ||
            lower.endsWith("-authorization") ||
            lower.startsWith("x-auth-")
        ) {
            return true
        }
        return false
    }

    fun hasSensitiveCredentials(headers: Map<String, String>): Boolean {
        return headers.entries.any { (name, value) ->
            value.isNotBlank() && isSensitiveCredentialHeader(name)
        }
    }

    /**
     * Filters [headers] originally scoped to [sourceOrigin] for a request targeting [targetUrl].
     *
     * - Same-origin: preserves headers unchanged.
     * - Cross-origin: strips all sensitive credential headers (including Cookie, Authorization,
     *   X-Api-Key, etc.). On HTTPS -> HTTP downgrade, also strips `Referer`.
     * - If [targetCookieProvider] is supplied on a cross-origin hop (for example, browser download
     *   scoped to the active browser profile), queries fresh legitimate cookies for [targetUrl]
     *   without ever leaking cookies from [sourceOrigin].
     */
    fun filterHeadersForTarget(
        sourceOrigin: OriginKey?,
        targetUrl: String,
        headers: Map<String, String>,
        targetCookieProvider: ((String) -> String?)? = null
    ): Map<String, String> {
        val targetOrigin = parseOrigin(targetUrl)
        if (isSameOrigin(sourceOrigin, targetOrigin)) {
            return headers
        }
        val downgrade = isSchemeDowngrade(sourceOrigin, targetOrigin)
        val filtered = LinkedHashMap<String, String>(headers.size)
        for ((name, value) in headers) {
            if (isSensitiveCredentialHeader(name)) continue
            if (downgrade && name.equals("referer", ignoreCase = true)) continue
            filtered[name] = value
        }
        if (targetCookieProvider != null && targetOrigin != null) {
            val targetCookie = runCatching { targetCookieProvider(targetUrl) }.getOrNull()
            if (!targetCookie.isNullOrBlank()) {
                filtered["Cookie"] = targetCookie
            }
        }
        return filtered
    }
}
