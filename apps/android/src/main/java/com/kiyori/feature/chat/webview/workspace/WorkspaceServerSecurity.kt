package com.kiyori.feature.chat.webview.workspace

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale

internal object WorkspaceServerSecurity {
    const val HEADER_WORKSPACE_TOKEN: String = "X-Kiyori-Workspace-Token"
    const val COOKIE_WORKSPACE_LEASE: String = "__kiyori_ws_lease"
    const val MAX_PROXY_REDIRECTS: Int = 5
    const val MAX_HTML_INJECT_BYTES: Long = 8L * 1024L * 1024L // 8 MiB

    private val secureRandom = SecureRandom()

    val ALLOWED_PROXY_METHODS: Set<String> = setOf(
        "GET",
        "HEAD",
        "POST",
        "PUT",
        "PATCH",
        "DELETE",
        "OPTIONS"
    )

    val BLOCKED_PROXY_REQUEST_HEADERS: Set<String> = setOf(
        "host",
        "connection",
        "keep-alive",
        "proxy-authenticate",
        "proxy-authorization",
        "te",
        "trailer",
        "transfer-encoding",
        "upgrade",
        "content-length",
        "accept-encoding",
        "cookie",
        "x-kiyori-workspace-token"
    )

    val BLOCKED_PROXY_RESPONSE_HEADERS: Set<String> = setOf(
        "content-length",
        "content-encoding",
        "transfer-encoding",
        "connection",
        "keep-alive",
        "set-cookie",
        "set-cookie2",
        "access-control-allow-origin",
        "access-control-allow-credentials",
        "access-control-allow-methods",
        "access-control-allow-headers",
        "access-control-max-age"
    )

    fun generateSessionToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun constantTimeEquals(expected: String?, actual: String?): Boolean {
        if (expected.isNullOrEmpty() || actual.isNullOrEmpty()) return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            actual.toByteArray(Charsets.UTF_8)
        )
    }

    fun extractCookieValue(cookieHeader: String?, cookieName: String): String? {
        if (cookieHeader.isNullOrBlank()) return null
        val pairs = cookieHeader.split(';')
        for (pair in pairs) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val name = pair.substring(0, idx).trim()
            if (name == cookieName) {
                val value = pair.substring(idx + 1).trim()
                if (value.isNotEmpty()) return value
            }
        }
        return null
    }

    fun isTrustedWorkspaceOrigin(origin: String?, port: Int): Boolean {
        if (origin.isNullOrBlank()) return false
        val uri = runCatching { URI(origin.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("http", ignoreCase = true)) return false
        if (!uri.rawPath.isNullOrEmpty() || uri.rawQuery != null || uri.rawFragment != null) return false
        if (uri.rawUserInfo != null) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return (host == "127.0.0.1" || host == "localhost") && uri.port == port
    }

    fun isWorkspaceServerUrl(rawUrl: String?, port: Int): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        if (!uri.scheme.equals("http", ignoreCase = true)) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return (host == "127.0.0.1" || host == "localhost") && uri.port == port
    }

    sealed class ProxyTargetValidation {
        data class Allowed(val uri: URI) : ProxyTargetValidation()
        data class Rejected(val statusCode: Int, val reason: String) : ProxyTargetValidation()
    }

    fun validateProxyTargetUrl(
        rawUrl: String,
        resolveAddresses: (String) -> Array<InetAddress> = InetAddress::getAllByName
    ): ProxyTargetValidation {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return ProxyTargetValidation.Rejected(400, "Missing url")
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return ProxyTargetValidation.Rejected(400, "Malformed url")
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme != "http" && scheme != "https") {
            return ProxyTargetValidation.Rejected(400, "Unsupported url scheme")
        }
        if (uri.rawUserInfo != null) {
            return ProxyTargetValidation.Rejected(400, "Credentials in proxy url are not allowed")
        }
        val host = uri.host?.trim()?.lowercase(Locale.ROOT)
        if (host.isNullOrEmpty()) {
            return ProxyTargetValidation.Rejected(400, "Missing url host")
        }
        if (uri.port != -1 && (uri.port < 1 || uri.port > 65535)) {
            return ProxyTargetValidation.Rejected(400, "Invalid url port")
        }
        if (host == "localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host.endsWith(".internal")
        ) {
            return ProxyTargetValidation.Rejected(403, "Local or internal proxy targets are forbidden")
        }

        val addresses = try {
            resolveAddresses(host)
        } catch (_: Exception) {
            return ProxyTargetValidation.Rejected(502, "Unable to resolve target host")
        }
        if (addresses.isEmpty()) {
            return ProxyTargetValidation.Rejected(502, "Target host resolved to no addresses")
        }
        for (address in addresses) {
            if (isDisallowedProxyAddress(address)) {
                return ProxyTargetValidation.Rejected(
                    403,
                    "Proxy target resolves to a forbidden local or private address"
                )
            }
        }
        return ProxyTargetValidation.Allowed(uri)
    }

    internal fun isDisallowedProxyAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        val raw = address.address
        when (address) {
            is Inet4Address -> {
                val b0 = raw[0].toInt() and 0xFF
                val b1 = raw[1].toInt() and 0xFF
                // 0.0.0.0/8 (this network), 100.64.0.0/10 (CGNAT), 192.0.0.0/24, 198.18.0.0/15, 240.0.0.0/4
                if (b0 == 0) return true
                if (b0 == 100 && (b1 in 64..127)) return true
                if (b0 >= 240) return true
            }
            is Inet6Address -> {
                val b0 = raw[0].toInt() and 0xFF
                // fc00::/7 Unique Local Addresses
                if ((b0 and 0xFE) == 0xFC) return true
                // Check IPv4-mapped IPv6 (::ffff:0:0/96)
                if (raw.size == 16 &&
                    (0..9).all { raw[it] == 0.toByte() } &&
                    raw[10] == 0xFF.toByte() &&
                    raw[11] == 0xFF.toByte()
                ) {
                    val v4 = InetAddress.getByAddress(raw.copyOfRange(12, 16))
                    return isDisallowedProxyAddress(v4)
                }
            }
        }
        return false
    }

    sealed class ByteRangeResult {
        data object Full : ByteRangeResult()
        data class Partial(val start: Long, val endInclusive: Long) : ByteRangeResult() {
            val length: Long get() = (endInclusive - start) + 1L
        }
        data object Unsatisfiable : ByteRangeResult()
    }

    fun parseByteRange(rangeHeader: String?, totalLength: Long): ByteRangeResult {
        if (rangeHeader.isNullOrBlank()) return ByteRangeResult.Full
        if (totalLength <= 0L) return ByteRangeResult.Unsatisfiable
        val trimmed = rangeHeader.trim()
        if (!trimmed.startsWith("bytes=", ignoreCase = true)) {
            return ByteRangeResult.Full
        }
        val spec = trimmed.substring(6).trim()
        if (spec.isEmpty() || spec.contains(',')) {
            // Multiple ranges not needed; treat single-range strictly
            return ByteRangeResult.Full
        }
        val dashIndex = spec.indexOf('-')
        if (dashIndex < 0) return ByteRangeResult.Unsatisfiable
        val startPart = spec.substring(0, dashIndex).trim()
        val endPart = spec.substring(dashIndex + 1).trim()

        return if (startPart.isEmpty()) {
            // Suffix range: bytes=-500
            val suffix = endPart.toLongOrNull() ?: return ByteRangeResult.Unsatisfiable
            if (suffix <= 0L) return ByteRangeResult.Unsatisfiable
            val start = maxOf(0L, totalLength - suffix)
            ByteRangeResult.Partial(start, totalLength - 1L)
        } else {
            val start = startPart.toLongOrNull() ?: return ByteRangeResult.Unsatisfiable
            if (start < 0L || start >= totalLength) return ByteRangeResult.Unsatisfiable
            val end = if (endPart.isEmpty()) {
                totalLength - 1L
            } else {
                val parsedEnd = endPart.toLongOrNull() ?: return ByteRangeResult.Unsatisfiable
                if (parsedEnd < start) return ByteRangeResult.Unsatisfiable
                minOf(parsedEnd, totalLength - 1L)
            }
            ByteRangeResult.Partial(start, end)
        }
    }
}

/**
 * Streams a bounded slice of a local file without loading the entire file into JVM heap.
 */
internal class BoundedFileInputStream(
    file: File,
    offset: Long,
    length: Long
) : InputStream() {
    private val raf = RandomAccessFile(file, "r")
    private var remaining: Long = length
    private var closed: Boolean = false

    init {
        require(offset >= 0L && length >= 0L) { "Invalid offset/length" }
        try {
            if (offset > 0L) {
                raf.seek(offset)
            }
        } catch (e: IOException) {
            runCatching { raf.close() }
            throw e
        }
    }

    override fun read(): Int {
        if (closed || remaining <= 0L) return -1
        val value = raf.read()
        if (value >= 0) {
            remaining--
        }
        return value
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (closed) throw IOException("Stream closed")
        if (len == 0) return 0
        if (remaining <= 0L) return -1
        val toRead = minOf(len.toLong(), remaining).toInt()
        val read = raf.read(b, off, toRead)
        if (read > 0) {
            remaining -= read
        }
        return read
    }

    override fun close() {
        if (closed) return
        closed = true
        raf.close()
    }
}
