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
    @Volatile private var lastConnection: String = "本次尚无中继连接"
    @Volatile private var lastFailure: String? = null
    val observation: String get() = listOfNotNull(lastConnection, lastFailure).joinToString("，")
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

    private fun handleClient(client: Socket) {
        client.soTimeout = 5_000
        val input = client.getInputStream()
        val head = readHttpHead(input) ?: return
        val target = parseAndValidateConnectTarget(head, expectedAuthHeader, allowedTargets) ?: run {
            if (head.lineSequence().any { it.equals("Proxy-Authorization: $expectedAuthHeader", true) }) {
                lastFailure = "中继拒绝了未授权的目标"
            }
            runCatching {
                client.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".toByteArray())
            }
            return
        }
        val (host, targetPort) = target
        val upstream = try {
            openUpstreamSocket(host, targetPort)
        } catch (_: IOException) {
            lastFailure = "中继连接失败 · $host"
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
        lastConnection = "中继已连接 · ${resolution.routeMode} · $host"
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

        internal fun parseAndValidateConnectTarget(
            head: String,
            expectedAuthHeader: String,
            allowedTargets: Set<String> = DEFAULT_ALLOWED_TARGETS,
        ): Pair<String, Int>? {
            if (!head.endsWith("\r\n\r\n")) return null
            val lines = head.split("\r\n")
            val requestLine = lines.firstOrNull() ?: return null
            val parts = requestLine.split(' ')
            if (parts.size != 3 || parts[0] != "CONNECT" || parts[2] != "HTTP/1.1") return null
            val authority = parts[1].lowercase()
            if (authority !in allowedTargets) return null
            val authLines = lines.filter { it.startsWith("Proxy-Authorization:", ignoreCase = true) }
            if (authLines.size != 1) return null
            val actualAuth = authLines.single().substringAfter(':').trim()
            if (actualAuth != expectedAuthHeader) return null
            val colon = authority.lastIndexOf(':')
            if (colon <= 0) return null
            val host = authority.substring(0, colon)
            val port = authority.substring(colon + 1).toIntOrNull() ?: return null
            return host to port
        }

        private fun generateSecret(): String {
            val bytes = ByteArray(24)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
