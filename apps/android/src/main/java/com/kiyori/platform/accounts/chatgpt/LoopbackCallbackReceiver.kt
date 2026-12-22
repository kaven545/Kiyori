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
    private val timeoutMillis: Long = 180_000L,
) : AutoCloseable {
    private val socket: ServerSocket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).apply {
        soTimeout = 1000
    }
    private val closed = AtomicBoolean(false)

    val port: Int get() = socket.localPort
    val redirectUri: String get() = "http://127.0.0.1:$port/auth/callback"

    suspend fun awaitCallback(expectedState: String): Result<LoopbackCallbackPayload> = withContext(Dispatchers.IO) {
        require(expectedState.isNotBlank())
        val started = System.nanoTime()
        try {
            while (!closed.get() && (System.nanoTime() - started) / 1_000_000 < timeoutMillis) {
                val client = try {
                    socket.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
                try {
                    client.use { conn ->
                        conn.soTimeout = 3000
                        val reader = BufferedReader(InputStreamReader(conn.getInputStream(), StandardCharsets.US_ASCII))
                        val requestLine = reader.boundedLine()
                        if (requestLine.length > MAX_REQUEST_LINE_LEN) {
                            writeHtml(conn.getOutputStream(), 414, "Request too long.")
                            return@use
                        }
                        val parts = requestLine.split(' ')
                        if (parts.size != 3 || parts[0] != "GET") {
                            writeHtml(conn.getOutputStream(), 405, "Method not allowed.")
                            return@use
                        }
                        var hostHeader: String? = null
                        var headerCount = 0
                        while (headerCount < 48) {
                            val line = reader.boundedLine()
                            if (line.isEmpty()) break
                            headerCount++
                            val colon = line.indexOf(':')
                            if (colon > 0 && line.substring(0, colon).equals("Host", ignoreCase = true)) {
                                if (hostHeader != null) return@use
                                hostHeader = line.substring(colon + 1).trim()
                            }
                        }
                        if (headerCount == 48 || hostHeader != "127.0.0.1:$port") {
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
                        if (params["code"].isNullOrBlank() == params["error"].isNullOrBlank()) {
                            writeHtml(conn.getOutputStream(), 400, "Invalid authorization response.")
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
                } catch (_: java.io.IOException) {
                    // Browsers may preconnect or close an unused socket. Keep the actual callback alive.
                    continue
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
        // Never render callback parameters. The browser only acknowledges delivery, while the
        // application verifies the signed identity and determines whether the plan was granted.
        val heading = when {
            status != 200 -> "请求无效，请返回 Kiyori"
            bodyMessage.startsWith("Authorization received") -> "已收到授权，请返回 Kiyori 查看结果"
            else -> "授权未完成，请返回 Kiyori"
        }
        val html = """
            <!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Kiyori · ChatGPT</title>
            <style>
            :root{color-scheme:light dark}body{margin:0;display:grid;min-height:100svh;place-items:center;
            font:1rem/1.6 system-ui,sans-serif}main{padding:2rem;max-width:28rem}
            h1{font-size:1.4rem;line-height:1.4}p{opacity:.78}b{color:light-dark(#166899,#99d0ff)}
            </style></head><body><main><b>Kiyori · ChatGPT</b><h1>$heading</h1>
            <p lang="en">$bodyMessage</p></main></body></html>
        """.trimIndent()
        val bodyBytes = html.toByteArray(StandardCharsets.UTF_8)
        val response = buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Cache-Control: no-store\r\n")
            append("Referrer-Policy: no-referrer\r\n")
            append("Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'\r\n")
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

        private fun BufferedReader.boundedLine(): String {
            val line = StringBuilder()
            while (line.length <= MAX_REQUEST_LINE_LEN) {
                when (val ch = read()) {
                    -1 -> throw java.io.EOFException()
                    10 -> return line.toString().removeSuffix("\r")
                    else -> line.append(ch.toChar())
                }
            }
            throw java.io.IOException("Header too long")
        }

        internal fun parseStrictQuery(rawQuery: String): Map<String, String>? {
            if (rawQuery.isEmpty()) return emptyMap()
            val map = LinkedHashMap<String, String>()
            for (pair in rawQuery.split('&')) {
                if (pair.isEmpty()) continue
                val eq = pair.indexOf('=')
                val rawKey = if (eq >= 0) pair.substring(0, eq) else pair
                val rawVal = if (eq >= 0) pair.substring(eq + 1) else ""
                val key = runCatching { URLDecoder.decode(rawKey, "UTF-8") }.getOrNull() ?: return null
                val value = runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrNull() ?: return null
                if (map.containsKey(key)) return null // Reject duplicate parameters.
                map[key] = value
            }
            return map
        }
    }
}
