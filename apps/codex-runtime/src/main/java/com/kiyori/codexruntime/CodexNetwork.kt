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
 * musl cannot consult Android Network's resolver. Resolve exactly one destination via Android
 * and relay TLS bytes untouched. The child still checks the official hostname and certificate.
 */
internal class CodexNetwork : Closeable {
    private val listener = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val permits = Semaphore(6)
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
        if (!accepts(head.toString(), auth)) return
        Socket().use { remote ->
            sockets.add(remote)
            try {
                if (listener.isClosed) return
                remote.connect(InetSocketAddress("api.openai.com", 443), 15000)
                client.soTimeout = 0
                client.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                scope.launch {
                    try {
                        input.copyTo(remote.getOutputStream())
                    } catch (_: IOException) {
                        // Peer closed.
                    } finally {
                        runCatching { remote.close() }
                    }
                }
                remote.getInputStream().copyTo(client.getOutputStream())
            } finally {
                sockets.remove(remote)
            }
        }
    }

    override fun close() {
        listener.close()
        sockets.forEach { runCatching { it.close() } }
        scope.cancel()
    }

    companion object {
        internal fun accepts(head: String, auth: String): Boolean {
            if (!head.endsWith("\r\n\r\n")) return false
            val lines = head.split("\r\n")
            if (lines.first() != "CONNECT api.openai.com:443 HTTP/1.1") return false
            val credential = lines.singleOrNull { it.startsWith("Proxy-Authorization:", ignoreCase = true) }
            return credential?.substringAfter(':')?.trim() == auth
        }
    }
}
