package com.kiyori.integration.http

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal object ExternalIntegrationSecurity {
    const val EXTRA_AUTH_TOKEN = "auth_token"
    const val EXTRA_BEARER_TOKEN = "bearer_token"
    const val EXTRA_TRIGGER_ID = "trigger_id"
    const val EXTRA_INTERNAL_NONCE = "_kiyori_internal_intent_nonce"

    const val MAX_INTENT_EXTRAS_KEYS = 64
    const val MAX_INTENT_EXTRA_VALUE_CHARS = 16 * 1024
    const val MAX_INTENT_EXTRAS_TOTAL_CHARS = 256 * 1024

    private val secureRandom = SecureRandom()

    /**
     * Per-process random nonce used exclusively to authenticate in-process intents
     * (such as internal workflow triggers) without exposing secrets to external callers.
     */
    val processInternalNonce: String = run {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    val externalChatRateLimiter = SlidingWindowRateLimiter(maxRequests = 30, windowMs = 60_000L)
    val externalWorkflowRateLimiter = SlidingWindowRateLimiter(maxRequests = 60, windowMs = 60_000L)
    val workflowTriggerDedup = TriggerIdDeduplicator(ttlMs = 5 * 60_000L, maxEntries = 256)

    private val SECRET_EXTRA_KEYS: Set<String> = setOf(
        EXTRA_AUTH_TOKEN,
        EXTRA_BEARER_TOKEN,
        EXTRA_INTERNAL_NONCE
    )

    private val ACTIVE_CONTENT_MIME_TYPES: Set<String> = setOf(
        "text/html",
        "application/xhtml+xml",
        "image/svg+xml",
        "application/javascript",
        "text/javascript",
        "application/ecmascript",
        "text/ecmascript",
        "text/xml",
        "application/xml",
        "application/x-shockwave-flash",
        "multipart/related",
        "message/rfc822"
    )

    private val ACTIVE_CONTENT_EXTENSIONS: Set<String> = setOf(
        "htm",
        "html",
        "xhtml",
        "xht",
        "svg",
        "svgz",
        "js",
        "mjs",
        "cjs",
        "xml",
        "xsl",
        "xslt",
        "mht",
        "mhtml",
        "swf"
    )

    fun constantTimeEquals(expected: String?, actual: String?): Boolean {
        if (expected.isNullOrEmpty() || actual.isNullOrEmpty()) return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            actual.toByteArray(Charsets.UTF_8)
        )
    }

    fun isInternalProcessIntent(nonceExtra: String?): Boolean {
        return constantTimeEquals(processInternalNonce, nonceExtra)
    }

    fun isActiveWebContent(mimeType: String?, fileName: String? = null): Boolean {
        val normalizedMime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (normalizedMime in ACTIVE_CONTENT_MIME_TYPES) return true
        if (normalizedMime.endsWith("+xml") || normalizedMime.contains("html") || normalizedMime.contains("script")) {
            return true
        }
        val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
        return ext.isNotEmpty() && ext in ACTIVE_CONTENT_EXTENSIONS
    }

    fun sanitizeDispositionFileName(fileName: String?): String {
        val raw = fileName?.substringAfterLast('/')?.substringAfterLast('\\')?.trim().orEmpty()
        val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_')
        return cleaned.ifBlank { "attachment.bin" }
    }

    /**
     * Strips authentication credentials and bounds total size of untrusted intent extras
     * before forwarding them into workflow execution.
     */
    fun sanitizeWorkflowExtras(rawExtras: Map<String, String>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        var totalChars = 0
        for ((key, value) in rawExtras) {
            if (result.size >= MAX_INTENT_EXTRAS_KEYS) break
            if (key.lowercase(Locale.ROOT) in SECRET_EXTRA_KEYS) continue
            val boundedValue = if (value.length > MAX_INTENT_EXTRA_VALUE_CHARS) {
                value.substring(0, MAX_INTENT_EXTRA_VALUE_CHARS)
            } else {
                value
            }
            if (totalChars + key.length + boundedValue.length > MAX_INTENT_EXTRAS_TOTAL_CHARS) {
                break
            }
            totalChars += key.length + boundedValue.length
            result[key] = boundedValue
        }
        return result
    }
}

internal class SlidingWindowRateLimiter(
    private val maxRequests: Int,
    private val windowMs: Long,
    private val nowProvider: () -> Long = System::currentTimeMillis
) {
    private val timestamps = ArrayDeque<Long>()

    @Synchronized
    fun tryAcquire(): Boolean {
        val now = nowProvider()
        val cutoff = now - windowMs
        while (timestamps.isNotEmpty() && timestamps.first() <= cutoff) {
            timestamps.removeFirst()
        }
        if (timestamps.size >= maxRequests) {
            return false
        }
        timestamps.addLast(now)
        return true
    }

    @Synchronized
    fun reset() {
        timestamps.clear()
    }
}

internal class TriggerIdDeduplicator(
    private val ttlMs: Long,
    private val maxEntries: Int,
    private val nowProvider: () -> Long = System::currentTimeMillis
) {
    private val seen = ConcurrentHashMap<String, Long>()

    /**
     * Returns true if [key] has not been seen within [ttlMs], recording it atomically.
     */
    @Synchronized
    fun tryRecord(key: String): Boolean {
        val now = nowProvider()
        val cutoff = now - ttlMs
        seen.entries.removeIf { it.value <= cutoff }
        if (seen.containsKey(key)) {
            return false
        }
        if (seen.size >= maxEntries) {
            val oldest = seen.entries.minByOrNull { it.value }?.key
            if (oldest != null) {
                seen.remove(oldest)
            }
        }
        seen[key] = now
        return true
    }

    @Synchronized
    fun clear() {
        seen.clear()
    }
}
