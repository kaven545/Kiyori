package com.kiyori.codexruntime

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * musl cannot consult Android Network's resolver. Resolve only provider-specific destinations via Android
 * (or via Kiyori's authenticated host proxy relay so embedded Mihomo / system VPN rules apply)
 * and relay TLS bytes untouched. The child still checks the official hostname and certificate.
 */
internal class CodexNetwork(
    private val managed: Boolean = false,
    private val upstreamRelayPort: Int? = null,
    private val upstreamRelaySecret: String? = null,
) : Closeable {
    private val listener = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val permits = Semaphore(8)
    private val secret = UUID.randomUUID().toString()
    private val auth = "Basic " + Base64.getEncoder().encodeToString("codex:$secret".toByteArray())

    fun environment(root: File): Map<String, String> {
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trust.init(null as KeyStore?)
        val roots = trust.trustManagers.filterIsInstance<X509TrustManager>().single().acceptedIssuers
        check(roots.isNotEmpty())
        val ca = File(root, "system-roots.pem")
        ca.bufferedWriter().use { writer ->
            val encoder = Base64.getMimeEncoder(64, byteArrayOf(10))
            roots.forEach { cert ->
                writer.appendLine("-----BEGIN CERTIFICATE-----")
                writer.appendLine(encoder.encodeToString(cert.encoded))
                writer.appendLine("-----END CERTIFICATE-----")
            }
        }
        scope.launch {
            while (!listener.isClosed) {
                val client = try { listener.accept() } catch (_: IOException) { break }
                sockets.add(client)
                if (listener.isClosed || !permits.tryAcquire()) {
                    sockets.remove(client)
                    client.close()
                    continue
                }
                launch {
                    try {
                        client.use { forward(it) }
                    } catch (_: IOException) {
                        // EOF on the tunnel signals a transport failure to the original TLS client.
                    } finally {
                        sockets.remove(client)
                        permits.release()
                    }
                }
            }
        }
        return mapOf(
            "HTTPS_PROXY" to "http://codex:$secret@127.0.0.1:${listener.localPort}",
            "CODEX_CA_CERTIFICATE" to ca.absolutePath,
            "SSL_CERT_FILE" to ca.absolutePath,
        )
    }

    private fun forward(client: Socket) {
        client.soTimeout = 3000
        val input = client.getInputStream()
        val head = StringBuilder()
        while (head.length < 8192 && !head.endsWith("\r\n\r\n")) {
            val ch = input.read()
            if (ch < 0) return
            head.append(ch.toChar())
        }
        val host = target(head.toString(), auth, managed) ?: return
        val remote = try {
            openUpstream(host)
        } catch (_: IOException) {
            return
        }
        remote.use { target ->
            sockets.add(target)
            try {
                if (listener.isClosed) return
                client.soTimeout = 0
                target.soTimeout = 0
                client.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                scope.launch {
                    try {
                        input.copyTo(target.getOutputStream())
                    } catch (_: IOException) {
                        // Peer closed.
                    } finally {
                        runCatching { target.close() }
                    }
                }
                target.getInputStream().copyTo(client.getOutputStream())
            } finally {
                sockets.remove(target)
            }
        }
    }

    private fun openUpstream(host: String): Socket {
        val relayPort = upstreamRelayPort
        val relaySecret = upstreamRelaySecret
        if (relayPort != null && relayPort in 1..65535 && !relaySecret.isNullOrBlank()) {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress("127.0.0.1", relayPort), 15_000)
                socket.soTimeout = 15_000
                val relayAuth = "Basic " + Base64.getEncoder().encodeToString("kiyori:$relaySecret".toByteArray(Charsets.UTF_8))
                val req = "CONNECT $host:443 HTTP/1.1\r\nHost: $host:443\r\nProxy-Authorization: $relayAuth\r\n\r\n"
                socket.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                socket.getOutputStream().flush()
                val resp = StringBuilder()
                val upstreamIn = socket.getInputStream()
                while (resp.length < 8192 && !resp.endsWith("\r\n\r\n")) {
                    val ch = upstreamIn.read()
                    if (ch < 0) throw IOException("HOST_RELAY_EOF")
                    resp.append(ch.toChar())
                }
                val code = resp.toString().lineSequence().firstOrNull().orEmpty().split(' ').getOrNull(1)?.toIntOrNull() ?: -1
                if (code !in 200..299) throw IOException("HOST_RELAY_REJECTED:$code")
                socket.soTimeout = 0
                return socket
            } catch (err: Throwable) {
                runCatching { socket.close() }
                if (err is IOException) throw err
                throw IOException("HOST_RELAY_FAILED", err)
            }
        }
        return Socket().apply {
            connect(InetSocketAddress(host, 443), 15_000)
        }
    }

    override fun close() {
        listener.close()
        sockets.forEach { runCatching { it.close() } }
        scope.cancel()
    }

    companion object {
        internal fun accepts(head: String, auth: String) = target(head, auth, false) != null

        internal fun target(head: String, auth: String, managed: Boolean): String? {
            if (!head.endsWith("\r\n\r\n")) return null
            val lines = head.split("\r\n")
            val credential = lines.singleOrNull { it.startsWith("Proxy-Authorization:", ignoreCase = true) }
            if (credential?.substringAfter(':')?.trim() != auth) return null
            val hosts = if (managed) listOf("auth.openai.com", "chatgpt.com", "api.openai.com")
                else listOf("api.openai.com")
            return hosts.singleOrNull { lines.first() == "CONNECT $it:443 HTTP/1.1" }
        }
    }
}
