package com.kiyori.feature.chat.webview.workspace

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy
import java.net.URI
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import okhttp3.Dns
import okhttp3.OkHttpClient

class WorkspaceProxyRouteBlockedException(
    val statusCode: Int = 403,
    message: String
) : SecurityException(message)

internal object WorkspaceServerSecurity {
    const val HEADER_WORKSPACE_TOKEN: String = "X-Kiyori-Workspace-Token"
    const val MAX_PROXY_REDIRECTS: Int = 5
    const val MAX_HTML_INJECT_BYTES: Long = 8L * 1024L * 1024L // 8 MiB
    const val MAX_VIRTUAL_FILE_BYTES: Long = 32L * 1024L * 1024L // 32 MiB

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
        data class Allowed(
            val uri: URI,
            val validatedAddresses: List<InetAddress> = emptyList()
        ) : ProxyTargetValidation()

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
        val safeAddresses = ArrayList<InetAddress>(addresses.size)
        for (address in addresses) {
            if (isDisallowedProxyAddress(address)) {
                return ProxyTargetValidation.Rejected(
                    403,
                    "Proxy target resolves to a forbidden local or private address"
                )
            }
            safeAddresses.add(address)
        }
        return ProxyTargetValidation.Allowed(uri, safeAddresses)
    }

    /**
     * Binds OkHttp connection-layer DNS resolution directly to validated addresses (R2-10),
     * preventing DNS rebinding / check-vs-connect TOCTOU while preserving the original hostname
     * for HTTP Host headers, TLS SNI, and certificate hostname verification.
     */
    fun createPinnedValidatingDns(
        expectedHost: String,
        pinnedAddresses: List<InetAddress>,
        fallbackResolver: (String) -> Array<InetAddress> = InetAddress::getAllByName
    ): Dns {
        val normalizedExpected = expectedHost.trim().lowercase(Locale.ROOT)
        val sanitizedPinned = pinnedAddresses.filterNot(::isDisallowedProxyAddress)
        return Dns { hostname ->
            val normalized = hostname.trim().lowercase(Locale.ROOT)
            if (normalized == normalizedExpected && sanitizedPinned.isNotEmpty()) {
                return@Dns sanitizedPinned
            }
            val resolved = try {
                fallbackResolver(normalized)
            } catch (e: Exception) {
                throw UnknownHostException("Unable to resolve host: $hostname").apply { initCause(e) }
            }
            if (resolved.isEmpty()) {
                throw UnknownHostException("No addresses resolved for host: $hostname")
            }
            val filtered = resolved.toList()
            if (filtered.any(::isDisallowedProxyAddress)) {
                throw UnknownHostException("Blocked connection to forbidden local or private address for host: $hostname")
            }
            filtered
        }
    }

    /**
     * Builds an OkHttp client for a single workspace proxy hop that strictly enforces target IP
     * pinning (R2-10 / R3-07).
     *
     * Because OkHttp forwards HTTP/HTTPS requests over an HTTP or SOCKS proxy without invoking the
     * client's target [Dns], forwarding through an external proxy would bypass local private-IP
     * pinning. Rather than silently overriding user proxy settings to `DIRECT` or allowing the
     * bypass, this guard checks the effective proxy route for [targetUri] and fails closed with
     * [WorkspaceProxyRouteBlockedException] whenever a non-DIRECT proxy would be used.
     */
    fun buildPinnedHopClient(
        baseClient: OkHttpClient,
        targetUri: URI,
        pinnedAddresses: List<InetAddress>,
        fallbackResolver: (String) -> Array<InetAddress> = InetAddress::getAllByName
    ): OkHttpClient {
        val explicitProxy = baseClient.proxy
        if (explicitProxy != null && explicitProxy.type() != Proxy.Type.DIRECT) {
            throw WorkspaceProxyRouteBlockedException(
                statusCode = 403,
                message = "Blocked workspace proxy request: configured ${explicitProxy.type()} proxy cannot enforce target private-address pinning"
            )
        }
        val selectedProxies = runCatching { baseClient.proxySelector.select(targetUri) }.getOrNull().orEmpty()
        val nonDirect = selectedProxies.firstOrNull { it != null && it.type() != Proxy.Type.DIRECT }
        if (nonDirect != null) {
            throw WorkspaceProxyRouteBlockedException(
                statusCode = 403,
                message = "Blocked workspace proxy request: selected ${nonDirect.type()} proxy cannot enforce target private-address pinning"
            )
        }
        val pinnedDns = createPinnedValidatingDns(
            expectedHost = targetUri.host.orEmpty(),
            pinnedAddresses = pinnedAddresses,
            fallbackResolver = fallbackResolver
        )
        return baseClient.newBuilder()
            .proxy(Proxy.NO_PROXY)
            .dns(pinnedDns)
            .build()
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
                val b2 = raw[2].toInt() and 0xFF
                // 0.0.0.0/8 (this network)
                if (b0 == 0) return true
                // 10.0.0.0/8 (RFC1918)
                if (b0 == 10) return true
                // 100.64.0.0/10 (CGNAT RFC6598)
                if (b0 == 100 && (b1 in 64..127)) return true
                // 127.0.0.0/8 (loopback)
                if (b0 == 127) return true
                // 169.254.0.0/16 (link-local / cloud metadata)
                if (b0 == 169 && b1 == 254) return true
                // 172.16.0.0/12 (RFC1918)
                if (b0 == 172 && (b1 in 16..31)) return true
                // 192.0.0.0/24 (IETF Protocol Assignments RFC6890)
                if (b0 == 192 && b1 == 0 && b2 == 0) return true
                // 192.168.0.0/16 (RFC1918)
                if (b0 == 192 && b1 == 168) return true
                // 198.18.0.0/15 (Benchmarking RFC2544)
                if (b0 == 198 && (b1 == 18 || b1 == 19)) return true
                // 224.0.0.0/4 (multicast) & 240.0.0.0/4 (reserved/broadcast)
                if (b0 >= 224) return true
            }
            is Inet6Address -> {
                val b0 = raw[0].toInt() and 0xFF
                val b1 = raw[1].toInt() and 0xFF
                // fc00::/7 Unique Local Addresses
                if ((b0 and 0xFE) == 0xFC) return true
                // fe80::/10 Link-Local
                if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return true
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
            return ByteRangeResult.Full
        }
        val dashIndex = spec.indexOf('-')
        if (dashIndex < 0) return ByteRangeResult.Unsatisfiable
        val startPart = spec.substring(0, dashIndex).trim()
        val endPart = spec.substring(dashIndex + 1).trim()

        return if (startPart.isEmpty()) {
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
