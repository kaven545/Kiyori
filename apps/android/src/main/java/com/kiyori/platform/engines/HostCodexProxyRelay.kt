package com.kiyori.platform.engines

import android.content.Context
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

typealias HostCodexProxyRelay = HostRuntimeProxyRelay

enum class ProxyRelayFailureCategory(val label: String) {
    INVALID_REQUEST("请求格式异常"),
    AUTH_FAILED("中继鉴权失败"),
    TARGET_DENIED("目标不在允许列表"),
    UPSTREAM_FAILED("上游连接失败"),
}

sealed interface ConnectValidationResult {
    data class Allowed(val host: String, val port: Int) : ConnectValidationResult
    data class Rejected(val category: ProxyRelayFailureCategory) : ConnectValidationResult
}

/**
 * Structured, redacted network relay observation separating successful allowed connections
 * from rejected/failed requests so mixed events never produce ambiguous single-line diagnostics.
 */
data class ProxyRelayObservation(
    val routeMode: String? = null,
    val successCount: Int = 0,
    val lastSuccessHost: String? = null,
    val lastSuccessAtMillis: Long? = null,
    val failureCount: Int = 0,
    val lastFailureCategory: ProxyRelayFailureCategory? = null,
    val lastFailureHost: String? = null,
    val lastFailureAtMillis: Long? = null,
) {
    val hasSuccess: Boolean get() = successCount > 0
    val hasFailure: Boolean get() = failureCount > 0

    val statusBadge: String
        get() = when {
            hasSuccess && hasFailure -> "部分请求受限"
            hasSuccess -> "已通过"
            hasFailure -> "连接受限"
            else -> "跟随内置浏览器"
        }

    fun formatSummary(): String = when {
        hasSuccess && hasFailure -> {
            val failText = when (lastFailureCategory) {
                ProxyRelayFailureCategory.TARGET_DENIED -> "另有非白名单连接请求被拒绝（$failureCount 次）"
                ProxyRelayFailureCategory.UPSTREAM_FAILED -> "另有上游连接失败（$failureCount 次）"
                ProxyRelayFailureCategory.AUTH_FAILED -> "另有中继鉴权异常（$failureCount 次）"
                ProxyRelayFailureCategory.INVALID_REQUEST -> "另有格式异常请求（$failureCount 次）"
                null -> "另有连接异常（$failureCount 次）"
            }
            "必要服务已连接（$successCount 次），$failText"
        }
        hasSuccess -> "必要服务连接已通过（$successCount 次）"
        hasFailure -> when (lastFailureCategory) {
            ProxyRelayFailureCategory.TARGET_DENIED -> "有 $failureCount 次目标不在允许范围内"
            ProxyRelayFailureCategory.UPSTREAM_FAILED -> "上游连接失败（$failureCount 次）"
            ProxyRelayFailureCategory.AUTH_FAILED -> "中继鉴权未通过"
            ProxyRelayFailureCategory.INVALID_REQUEST -> "收到格式异常的代理请求"
            null -> "连接未通过"
        }
        else -> "尚未建立网络中继"
    }

    fun formatDetailLines(): List<String> = buildList {
        routeMode?.let { add("路由模式：$it") }
        if (hasSuccess) {
            val hostPart = lastSuccessHost?.let { " · 最近目标 $it" }.orEmpty()
            add("已放行连接：$successCount 次$hostPart")
        } else {
            add("已放行连接：尚无样本")
        }
        if (hasFailure) {
            val cat = lastFailureCategory?.label ?: "未知原因"
            val hostPart = lastFailureHost?.let { " · $it" }.orEmpty()
            add("异常/拒绝记录：$failureCount 次 · $cat$hostPart")
        }
    }
}

/**
 * Host-owned authenticated HTTP CONNECT relay for isolated runtime companions.
 *
 * Keeps `KiyoriNetworkProxyManager` as the sole proxy & Mihomo owner in `:app`:
 * - Neither companion receives Mihomo credentials, subscription YAML, or internal ports.
 * - Each approved CONNECT dynamically resolves the latest route for its own module
 *   (embedded Mihomo `mixed-port`, Android system HTTP/PAC proxy, or direct/system VPN).
 * - TLS remains end-to-end verified inside the CLI. This relay only tunnels raw bytes.
 */
class HostRuntimeProxyRelay(
    context: Context,
    private val module: KiyoriNetworkModule = KiyoriNetworkModule.AI_SERVICES,
    private val allowedTargets: Set<String> = DEFAULT_ALLOWED_TARGETS,
    private val caller: String = "codex_runtime",
) : Closeable {
    private val observationLock = Any()
    @Volatile private var _structuredObservation: ProxyRelayObservation = ProxyRelayObservation()
    val structuredObservation: ProxyRelayObservation get() = _structuredObservation
    val observation: String get() = _structuredObservation.formatSummary()
    private val appContext = context.applicationContext
    private val proxyManager = KiyoriNetworkProxyManager.getInstance(appContext)
    private val listener = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val permits = Semaphore(12)

    val port: Int get() = listener.localPort
    val secret: String = generateSecret()
    private val expectedAuthHeader: String =
        "Basic " + Base64.getEncoder().encodeToString("kiyori:$secret".toByteArray(Charsets.UTF_8))

    init {
        scope.launch {
            while (!listener.isClosed) {
                val client = try {
                    listener.accept()
                } catch (_: IOException) {
                    break
                }
                sockets.add(client)
                if (listener.isClosed || !permits.tryAcquire()) {
                    sockets.remove(client)
                    runCatching { client.close() }
                    continue
                }
                launch {
                    try {
                        client.use { handleClient(it) }
                    } catch (_: IOException) {
                        // Peer reset or upstream failure cleanly closes the tunnel.
                    } finally {
                        sockets.remove(client)
                        permits.release()
                    }
                }
            }
        }
    }

    private fun recordSuccess(routeMode: String, allowedHost: String) {
        val now = System.currentTimeMillis()
        synchronized(observationLock) {
            val prev = _structuredObservation
            _structuredObservation = prev.copy(
                routeMode = routeMode,
                successCount = prev.successCount + 1,
                lastSuccessHost = allowedHost,
                lastSuccessAtMillis = now,
            )
        }
    }

    private fun recordFailure(category: ProxyRelayFailureCategory, allowedHostOrNull: String? = null) {
        val now = System.currentTimeMillis()
        synchronized(observationLock) {
            val prev = _structuredObservation
            _structuredObservation = prev.copy(
                failureCount = prev.failureCount + 1,
                lastFailureCategory = category,
                lastFailureHost = allowedHostOrNull,
                lastFailureAtMillis = now,
            )
        }
    }

    private fun handleClient(client: Socket) {
        client.soTimeout = 5_000
        val input = client.getInputStream()
        val head = readHttpHead(input) ?: return
        val validated = validateConnectTargetDetailed(head, expectedAuthHeader, allowedTargets)
        val target = when (validated) {
            is ConnectValidationResult.Allowed -> validated.host to validated.port
            is ConnectValidationResult.Rejected -> {
                // Only surface redacted category; never record unrecognized external hostnames.
                recordFailure(validated.category, allowedHostOrNull = null)
                val statusLine = if (validated.category == ProxyRelayFailureCategory.AUTH_FAILED) {
                    "HTTP/1.1 407 Proxy Authentication Required\r\nProxy-Authenticate: Basic realm=\"kiyori\"\r\nContent-Length: 0\r\n\r\n"
                } else {
                    "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n"
                }
                runCatching { client.getOutputStream().write(statusLine.toByteArray()) }
                return
            }
        }
        val (host, targetPort) = target
        val upstream = try {
            openUpstreamSocket(host, targetPort)
        } catch (_: IOException) {
            recordFailure(ProxyRelayFailureCategory.UPSTREAM_FAILED, allowedHostOrNull = host)
            runCatching {
                client.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
            }
            return
        }
        upstream.use { remote ->
            sockets.add(remote)
            try {
                if (listener.isClosed) return
                client.soTimeout = 0
                remote.soTimeout = 0
                client.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                client.getOutputStream().flush()
                val pumpJob = scope.launch {
                    try {
                        input.copyTo(remote.getOutputStream())
                    } catch (_: IOException) {
                        // Tunnel closed by client.
                    } finally {
                        runCatching { remote.shutdownOutput() }
                    }
                }
                try {
                    remote.getInputStream().copyTo(client.getOutputStream())
                } catch (_: IOException) {
                    // Tunnel closed by remote.
                } finally {
                    pumpJob.cancel()
                    runCatching { client.shutdownOutput() }
                }
            } finally {
                sockets.remove(remote)
            }
        }
    }

    private fun openUpstreamSocket(host: String, targetPort: Int): Socket {
        val targetUri = URI("https", null, host, targetPort, null, null, null)
        val resolution = proxyManager.resolveBridgeProxyBlocking(
            module = module,
            uri = targetUri,
            caller = caller,
        )
        val socket = when {
            resolution.proxyType.equals("HTTP", ignoreCase = true) &&
                resolution.host.isNotBlank() &&
                resolution.port in 1..65535 -> {
                // Strictly use the resolved embedded Mihomo endpoint; never silently bypass to direct.
                openViaHttpProxy(resolution.host, resolution.port, host, targetPort)
            }
            resolution.routeMode.equals("SYSTEM", ignoreCase = true) -> {
                openViaSystemProxySelector(targetUri, host, targetPort)
            }
            resolution.routeMode == "DIRECT" -> {
                Socket().apply {
                    connect(InetSocketAddress(host, targetPort), CONNECT_TIMEOUT_MS)
                }
            }
            else -> throw IOException("INVALID_RELAY_ROUTE")
        }
        recordSuccess(resolution.routeMode, host)
        return socket
    }

    private fun openViaSystemProxySelector(targetUri: URI, host: String, targetPort: Int): Socket {
        val candidates = runCatching { ProxySelector.getDefault()?.select(targetUri) }.getOrNull().orEmpty()
        var lastError: IOException? = null
        for (proxy in candidates) {
            try {
                when (proxy.type()) {
                    Proxy.Type.HTTP -> {
                        val addr = proxy.address() as? InetSocketAddress ?: continue
                        return openViaHttpProxy(addr.hostString, addr.port, host, targetPort)
                    }
                    Proxy.Type.SOCKS -> {
                        return Socket(proxy).apply {
                            connect(InetSocketAddress(host, targetPort), CONNECT_TIMEOUT_MS)
                        }
                    }
                    Proxy.Type.DIRECT -> {
                        return Socket().apply {
                            connect(InetSocketAddress(host, targetPort), CONNECT_TIMEOUT_MS)
                        }
                    }
                }
            } catch (err: IOException) {
                lastError = err
            }
        }
        if (lastError != null) throw lastError
        return Socket().apply {
            connect(InetSocketAddress(host, targetPort), CONNECT_TIMEOUT_MS)
        }
    }

    private fun openViaHttpProxy(proxyHost: String, proxyPort: Int, targetHost: String, targetPort: Int): Socket {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(proxyHost, proxyPort), CONNECT_TIMEOUT_MS)
            socket.soTimeout = HANDSHAKE_TIMEOUT_MS
            val request = "CONNECT $targetHost:$targetPort HTTP/1.1\r\nHost: $targetHost:$targetPort\r\n\r\n"
            socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
            socket.getOutputStream().flush()
            val responseHead = readHttpHead(socket.getInputStream())
                ?: throw IOException("UPSTREAM_PROXY_EOF")
            val statusLine = responseHead.lineSequence().firstOrNull().orEmpty()
            val statusCode = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: -1
            if (statusCode !in 200..299) {
                throw IOException("UPSTREAM_PROXY_REJECTED:$statusCode")
            }
            socket.soTimeout = 0
            return socket
        } catch (error: Throwable) {
            runCatching { socket.close() }
            if (error is IOException) throw error
            throw IOException("UPSTREAM_PROXY_FAILED", error)
        }
    }

    override fun close() {
        runCatching { listener.close() }
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
        scope.cancel()
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val HANDSHAKE_TIMEOUT_MS = 15_000
        private const val MAX_HEAD_BYTES = 8192

        val DEFAULT_ALLOWED_TARGETS: Set<String> = setOf("api.openai.com:443")
        // Google 登录、账号发现和个人版空会话。不可与 Codex 目标合并或接受任意域名。
        internal val ANTIGRAVITY_TARGETS = setOf(
            "accounts.google.com:443", "oauth2.googleapis.com:443", "www.googleapis.com:443",
            "openidconnect.googleapis.com:443", "people.googleapis.com:443",
            "cloudcode-pa.googleapis.com:443", "daily-cloudcode-pa.googleapis.com:443",
            "aicode.googleapis.com:443", "businessaicode.googleapis.com:443",
            "cloudresourcemanager.googleapis.com:443", "antigravity.google:443",
        )

        internal fun forAntigravity(context: Context) = HostRuntimeProxyRelay(
            context, KiyoriNetworkModule.BROWSER, ANTIGRAVITY_TARGETS, "antigravity_runtime",
        )

        fun currentProxySummary(context: Context): String {
            val manager = KiyoriNetworkProxyManager.getInstance(context.applicationContext)
            val status = manager.currentBridgeStatusSummary()
            return status.summary
        }

        fun isEmbeddedProxyPreferredForBrowser(context: Context): Boolean {
            val manager = KiyoriNetworkProxyManager.getInstance(context.applicationContext)
            val status = manager.currentBridgeStatusSummary()
            return status.enabled && status.active && !status.routeMode.equals("DIRECT", ignoreCase = true)
        }

        internal fun readHttpHead(input: java.io.InputStream): String? {
            val head = StringBuilder()
            while (head.length < MAX_HEAD_BYTES && !head.endsWith("\r\n\r\n")) {
                val ch = input.read()
                if (ch < 0) return null
                head.append(ch.toChar())
            }
            return if (head.endsWith("\r\n\r\n")) head.toString() else null
        }

        internal fun validateConnectTargetDetailed(
            head: String,
            expectedAuthHeader: String,
            allowedTargets: Set<String> = DEFAULT_ALLOWED_TARGETS,
        ): ConnectValidationResult {
            if (!head.endsWith("\r\n\r\n")) return ConnectValidationResult.Rejected(ProxyRelayFailureCategory.INVALID_REQUEST)
            val lines = head.split("\r\n")
            val requestLine = lines.firstOrNull() ?: return ConnectValidationResult.Rejected(ProxyRelayFailureCategory.INVALID_REQUEST)
            val parts = requestLine.split(' ')
            if (parts.size != 3 || parts[0] != "CONNECT" || parts[2] != "HTTP/1.1") {
                return ConnectValidationResult.Rejected(ProxyRelayFailureCategory.INVALID_REQUEST)
            }
            val authLines = lines.filter { it.startsWith("Proxy-Authorization:", ignoreCase = true) }
            if (authLines.size != 1) return ConnectValidationResult.Rejected(ProxyRelayFailureCategory.AUTH_FAILED)
            val actualAuth = authLines.single().substringAfter(':').trim()
            if (actualAuth != expectedAuthHeader) return ConnectValidationResult.Rejected(ProxyRelayFailureCategory.AUTH_FAILED)
            val authority = parts[1].lowercase()
            val colon = authority.lastIndexOf(':')
            if (colon <= 0) return ConnectValidationResult.Rejected(ProxyRelayFailureCategory.INVALID_REQUEST)
            val host = authority.substring(0, colon)
            val port = authority.substring(colon + 1).toIntOrNull()
                ?: return ConnectValidationResult.Rejected(ProxyRelayFailureCategory.INVALID_REQUEST)
            if (authority !in allowedTargets) return ConnectValidationResult.Rejected(ProxyRelayFailureCategory.TARGET_DENIED)
            return ConnectValidationResult.Allowed(host, port)
        }

        internal fun parseAndValidateConnectTarget(
            head: String,
            expectedAuthHeader: String,
            allowedTargets: Set<String> = DEFAULT_ALLOWED_TARGETS,
        ): Pair<String, Int>? = when (val res = validateConnectTargetDetailed(head, expectedAuthHeader, allowedTargets)) {
            is ConnectValidationResult.Allowed -> res.host to res.port
            is ConnectValidationResult.Rejected -> null
        }

        private fun generateSecret(): String {
            val bytes = ByteArray(24)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
