package com.kiyori.platform.accounts.chatgpt

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LoopbackCallbackPayload(
    val code: String?,
    val state: String?,
    val error: String?,
    val errorDescription: String?,
    val issuedClientId: String?,
)

/**
 * Ephemeral `127.0.0.1` loopback OAuth callback listener for LocalPersonalOrOss ChatGPT sign-in.
 * Enforces exact path `/auth/callback`, GET-only, Host verification, bounded request size,
 * duplicate parameter rejection, and single-use consumption with zero query echo in HTML.
 */
class LoopbackCallbackReceiver(
    private val expectedState: String,
    private val timeoutMillis: Long = 180_000L,
) : AutoCloseable {
    private val socket: ServerSocket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply {
        soTimeout = 1000
    }
    private val closed = AtomicBoolean(false)

    val port: Int get() = socket.localPort
    val redirectUri: String get() = "http://127.0.0.1:$port/auth/callback"

    suspend fun awaitCallback(): Result<LoopbackCallbackPayload> = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        try {
            while (!closed.get() && System.currentTimeMillis() < deadline) {
                val client = try {
                    socket.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
                client.use { conn ->
                    conn.soTimeout = 3000
                    val reader = BufferedReader(InputStreamReader(conn.getInputStream(), StandardCharsets.US_ASCII))
                    val requestLine = reader.readLine() ?: return@use
                    if (requestLine.length > MAX_REQUEST_LINE_LEN) {
                        writeHtml(conn.getOutputStream(), 414, "Request too long.")
                        return@use
                    }
                    val parts = requestLine.split(' ')
                    if (parts.size < 2 || parts[0] != "GET") {
                        writeHtml(conn.getOutputStream(), 405, "Method not allowed.")
                        return@use
                    }
                    var hostHeader: String? = null
                    var headerCount = 0
                    while (headerCount < 48) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        headerCount++
                        val colon = line.indexOf(':')
                        if (colon > 0 && line.substring(0, colon).equals("Host", ignoreCase = true)) {
                            hostHeader = line.substring(colon + 1).trim()
                        }
                    }
                    if (hostHeader != "127.0.0.1:$port") {
                        writeHtml(conn.getOutputStream(), 400, "Invalid host.")
                        return@use
                    }
                    val target = parts[1]
                    val queryIndex = target.indexOf('?')
                    val path = if (queryIndex >= 0) target.substring(0, queryIndex) else target
                    if (path != CALLBACK_PATH) {
                        writeHtml(conn.getOutputStream(), 404, "Not found.")
                        return@use
                    }
                    val rawQuery = if (queryIndex >= 0) target.substring(queryIndex + 1) else ""
                    val params = parseStrictQuery(rawQuery)
                    if (params == null) {
                        writeHtml(conn.getOutputStream(), 400, "Duplicate or malformed parameters.")
                        return@use
                    }
                    val receivedState = params["state"]
                    if (receivedState != expectedState) {
                        writeHtml(conn.getOutputStream(), 400, "State mismatch.")
                        // Invalid attempt must not consume the valid callback slot.
                        return@use
                    }
                    val payload = LoopbackCallbackPayload(
                        code = params["code"],
                        state = receivedState,
                        error = params["error"],
                        errorDescription = params["error_description"],
                        issuedClientId = params["client_id"],
                    )
                    val okHtml = if (payload.error == null) {
                        "Authorization received. You may return to Kiyori."
                    } else {
                        "Authorization did not complete. You may return to Kiyori."
                    }
                    writeHtml(conn.getOutputStream(), 200, okHtml)
                    return@withContext Result.success(payload)
                }
            }
            Result.failure(IllegalStateException("CALLBACK_TIMEOUT_OR_CANCELLED"))
        } catch (error: Throwable) {
            Result.failure(error)
        } finally {
            close()
        }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            runCatching { socket.close() }
        }
    }

    private fun writeHtml(out: java.io.OutputStream, status: Int, bodyMessage: String) {
        val statusText = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            414 -> "URI Too Long"
            else -> "Error"
        }
        val html = "<!doctype html><html><head><meta charset=\"utf-8\"><title>Kiyori</title></head>" +
            "<body><p>$bodyMessage</p></body></html>"
        val bodyBytes = html.toByteArray(StandardCharsets.UTF_8)
        val response = buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Cache-Control: no-store\r\n")
            append("Pragma: no-cache\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(StandardCharsets.US_ASCII)
        runCatching {
            out.write(response)
            out.write(bodyBytes)
            out.flush()
        }
    }

    companion object {
        private const val CALLBACK_PATH = "/auth/callback"
        private const val MAX_REQUEST_LINE_LEN = 4096

        internal fun parseStrictQuery(rawQuery: String): Map<String, String>? {
            if (rawQuery.isEmpty()) return emptyMap()
            val map = LinkedHashMap<String, String>()
            for (pair in rawQuery.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val rawKey = if (eq >= 0) pair.substring(0, eq) else pair
                val rawVal = if (eq >= 0) pair.substring(eq + 1) else ""
                val key = URLDecoder.decode(rawKey, StandardCharsets.UTF_8.name())
                val value = URLDecoder.decode(rawVal, StandardCharsets.UTF_8.name())
                if (map.containsKey(key)) return null // Reject duplicate parameters.
                map[key] = value
            }
            return map
        }
    }
}
