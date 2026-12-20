package com.ai.assistance.operit.core.player.runtime

import android.content.Context
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.net.toUri
import com.kiyori.platform.network.OutboundCredentialPolicy
import com.kiyori.platform.protocol.HlsManifest
import com.kiyori.runtime.player.PlayerDebugLogBuffer
import com.kiyori.runtime.player.PlayerDebugLogLevel
import com.kiyori.runtime.player.PlayerHlsResources
import com.kiyori.runtime.player.snapshotPlayerLocalHls
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal fun isPlayerMediaProxyBridgeTarget(target: String): Boolean {
    val uri = runCatching { URI(target) }.getOrNull() ?: return false
    if (
        !uri.scheme.equals("http", ignoreCase = true) ||
            uri.host != PLAYER_MEDIA_BRIDGE_HOST ||
            uri.port !in 1..65_535
    ) {
        return false
    }
    val token =
        uri.path
            ?.removePrefix(PLAYER_MEDIA_BRIDGE_PATH)
            ?.substringBefore('/')
            .orEmpty()
    return token.length == PLAYER_MEDIA_BRIDGE_TOKEN_LENGTH &&
        token.all { it in '0'..'9' || it in 'a'..'f' }
}

internal class PlayerMediaResolver(context: Context) {
    private val appContext = context.applicationContext
    private var contentFileDescriptor: ParcelFileDescriptor? = null
    private var localHlsSnapshot: File? = null
    val isLocalHls: Boolean get() = localHlsSnapshot != null

    fun resolveLocal(uriText: String): String {
        close()
        val uri = uriText.toUri()
        return when (uri.scheme?.lowercase(Locale.ROOT)) {
            "content" -> {
                val name = appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
                val mime = appContext.contentResolver.getType(uri).orEmpty()
                if (name?.endsWith(".m3u8", ignoreCase = true) == true || mime.contains("mpegurl", ignoreCase = true)) {
                    localHlsSnapshot = requireNotNull(appContext.contentResolver.openInputStream(uri)).use {
                        snapshotPlayerLocalHls(it, File(appContext.cacheDir, "player-local-hls"))
                    }
                    localHlsSnapshot?.let { return it.absolutePath }
                }
                val descriptor =
                    requireNotNull(appContext.contentResolver.openFileDescriptor(uri, "r")) {
                        "Cannot open content URI"
                    }
                contentFileDescriptor = descriptor
                "fd://${descriptor.fd}"
            }
            "file" -> resolveFile(File(requireNotNull(uri.path) { "File URI has no path" }))
            "http", "https" -> uriText
            "rtsp", "rtmp", "rtmps" -> uriText
            null -> resolveFile(File(uriText))
            else -> error("Unsupported player URI scheme: ${uri.scheme}")
        }
    }

    private fun resolveFile(file: File): String {
        if (file.extension.equals("m3u8", ignoreCase = true)) {
            localHlsSnapshot = file.inputStream().use {
                snapshotPlayerLocalHls(it, File(appContext.cacheDir, "player-local-hls"), file.toURI().toString())
            }
        }
        return localHlsSnapshot?.absolutePath ?: file.absolutePath
    }

    fun close() {
        runCatching { contentFileDescriptor?.close() }
            .onFailure { error ->
                Log.w(TAG, "Failed to close player content descriptor", error)
            }
        contentFileDescriptor = null
        localHlsSnapshot?.delete()
        localHlsSnapshot = null
    }

    private companion object {
        const val TAG = "PlayerMediaResolver"
    }
}

/**
 * mpv's HTTP proxy option does not proxy HTTPS media. This loopback-only bridge gives mpv a
 * normal HTTP stream while the actual request is made through the existing PLAYER route.
 * The random path is the only capability; the server never accepts non-loopback connections.
 */
internal class PlayerMediaStreamBridge(
    private val targetUrl: String,
    requestHeaders: Map<String, String>,
    proxySelector: ProxySelector,
    private val hlsManifestTransform: ((String) -> String)? = null,
    private val diagnostic: (PlayerDebugLogLevel, String) -> Unit = { level, message ->
        PlayerDebugLogBuffer.append(level, "PlayerMediaBridge", message)
    },
    configureClient: ((OkHttpClient.Builder) -> Unit)? = null,
) : AutoCloseable {
    private val server =
        ServerSocket().apply {
            reuseAddress = true
            bind(
                InetSocketAddress(
                    InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)),
                    0,
                ),
                8,
            )
        }
    private val token = UUID.randomUUID().toString().replace("-", "")
    private val path = "$PLAYER_MEDIA_BRIDGE_PATH$token"
    private val requestHeaders = requestHeaders.filterKeys(::isForwardableHeader)
    private val resources = PlayerHlsResources<MediaResource> { it.url.length }
    private val executor: ExecutorService = Executors.newCachedThreadPool()
    private val lifecycleLock = Any()
    private val activeConnections = mutableSetOf<Socket>()
    // OkHttp closes pooled sockets from evictAll(). Android treats that as network I/O, so this
    // cleanup must never run from PlayerSession's main-thread lifecycle callbacks.
    private val cleanupExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "Kiyori-PlayerMediaBridge-Cleanup").apply { isDaemon = true }
        }
    private val client =
        OkHttpClient.Builder()
            .proxySelector(proxySelector)
            .apply { configureClient?.invoke(this) }
            // 重定向与子清单使用同一套来源规则，防止自动跟随时带出原站请求身份。
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    private val closed = AtomicBoolean(false)
    @Volatile private var started = false

    private data class MediaResource(
        val url: String,
        val headers: Map<String, String>,
    )

    fun start(): String = synchronized(lifecycleLock) {
        check(!closed.get()) { "Player media stream bridge is closed" }
        check(!started) { "Player media stream bridge has already started" }
        started = true
        executor.execute {
            while (!closed.get()) {
                val socket =
                    try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                // accept 与线程池关闭之间也可能收到最后一个连接，投递和回收必须共用生命周期锁。
                synchronized(lifecycleLock) {
                    if (closed.get()) {
                        closeClient(socket)
                    } else {
                        activeConnections += socket
                        executor.execute { handle(socket) }
                    }
                }
            }
        }
        bridgeUrl()
    }

    override fun close() {
        val connections = synchronized(lifecycleLock) {
            if (!closed.compareAndSet(false, true)) return
            runCatching { server.close() }
            executor.shutdownNow()
            activeConnections.toList().also { activeConnections.clear() }
        }
        resources.close()
        cleanupExecutor.execute {
            try {
                // shutdownNow 不能中断 Android Socket 的请求头读取；主动关闭已接收连接，且不阻塞 UI。
                connections.forEach(::closeClient)
                client.dispatcher.cancelAll()
                client.connectionPool.evictAll()
                client.dispatcher.executorService.shutdown()
            } catch (error: Throwable) {
                Log.w(TAG, "Failed to finish player media bridge cleanup", error)
            } finally {
                cleanupExecutor.shutdown()
            }
        }
    }

    private fun handle(socket: Socket) {
        try {
            diagnostic(PlayerDebugLogLevel.DEBUG, "桥接客户端已连接")
            handleConnection(socket)
        } catch (error: IOException) {
            // 错误响应自身也可能遇到客户端 RST；不能让这个预期网络错误进入全局崩溃处理器。
            if (!closed.get()) diagnostic(PlayerDebugLogLevel.ERROR,
                "桥接客户端连接已结束 stage=CLIENT_CONNECTION type=${error.javaClass.simpleName}")
        } finally {
            synchronized(lifecycleLock) { activeConnections -= socket }
        }
    }

    private fun closeClient(socket: Socket) {
        try { socket.close() } catch (error: IOException) {
            diagnostic(PlayerDebugLogLevel.WARN, "关闭桥接客户端失败 type=${error.javaClass.simpleName}")
        }
    }

    private fun handleConnection(socket: Socket) {
        socket.use { connection ->
            connection.soTimeout = 30_000
            var responseHeadersCommitted = false
            val output = BufferedOutputStream(connection.getOutputStream())
            try {
                val input = BufferedInputStream(connection.getInputStream())
                val requestLine = readLine(input) ?: return
                val requestParts = requestLine.split(' ', limit = 3)
                if (requestParts.size != 3 || requestParts[2] != "HTTP/1.1" && requestParts[2] != "HTTP/1.0") {
                    writeError(output, 400, "Bad Request")
                    return
                }
                val method = requestParts[0].uppercase(Locale.ROOT)
                if (method != "GET" && method != "HEAD") {
                    writeError(output, 405, "Method Not Allowed")
                    return
                }
                val path = requestParts[1].substringBefore('?')
                if (
                    path != this@PlayerMediaStreamBridge.path &&
                        !path.startsWith("${this@PlayerMediaStreamBridge.path}/")
                ) {
                    writeError(output, 404, "Not Found")
                    return
                }
                val resourceId = path.removePrefix(this@PlayerMediaStreamBridge.path).removePrefix("/")
                val resource =
                    if (resourceId.isEmpty()) {
                        MediaResource(targetUrl, requestHeaders)
                    } else {
                        resources.lookup(resourceId)
                            ?: run {
                                writeError(output, 404, "Not Found")
                                return
                            }
                    }
                val incomingHeaders = linkedMapOf<String, String>()
                var headerBytes = 0
                while (true) {
                    val line = readLine(input) ?: throw BridgeProtocolException("Incomplete request headers")
                    headerBytes += line.toByteArray(Charsets.ISO_8859_1).size + 2
                    if (headerBytes > MAX_HEADER_BYTES) {
                        throw BridgeProtocolException("Bridge request headers exceed $MAX_HEADER_BYTES bytes")
                    }
                    if (line.isEmpty()) break
                    val separator = line.indexOf(':')
                    if (separator <= 0) continue
                    incomingHeaders[line.substring(0, separator).trim().lowercase(Locale.ROOT)] =
                        line.substring(separator + 1).trim()
                }
                diagnostic(
                    PlayerDebugLogLevel.INFO,
                    "桥接请求开始 method=$method range=${incomingHeaders.containsKey("range")}",
                )
                forward(resource, method, incomingHeaders) { response, scopedHeaders ->
                    diagnostic(
                        if (response.isSuccessful) PlayerDebugLogLevel.INFO else PlayerDebugLogLevel.ERROR,
                        "上游响应 code=${response.code} method=$method range=${incomingHeaders.containsKey("range")}",
                    )
                    writeResponse(
                        output = output,
                        response = response,
                        scopedHeaders = scopedHeaders,
                        headOnly = method == "HEAD",
                        onHeadersCommitted = { responseHeadersCommitted = true },
                    )
                }
            } catch (error: BridgeProtocolException) {
                if (!closed.get()) {
                    diagnostic(
                        PlayerDebugLogLevel.ERROR,
                        "桥接请求协议无效 stage=REQUEST_PROTOCOL type=${error.javaClass.simpleName}",
                    )
                    if (!responseHeadersCommitted) {
                        writeError(output, 400, "Bad Request")
                    }
                }
            } catch (error: Exception) {
                if (!closed.get()) {
                    diagnostic(
                        PlayerDebugLogLevel.ERROR,
                        "桥接请求失败 stage=${bridgeFailureStage(error, responseHeadersCommitted)} " +
                            "type=${error.javaClass.simpleName} " +
                            "causeType=${error.cause?.javaClass?.simpleName ?: "none"}",
                    )
                    if (!responseHeadersCommitted) {
                        writeError(output, 502, "Bad Gateway")
                    }
                    Log.w(TAG, "Player media stream bridge request failed: ${error.javaClass.simpleName}")
                }
            }
        }
    }

    private fun forward(
        resource: MediaResource,
        method: String,
        incoming: Map<String, String>,
        deliver: (Response, Map<String, String>) -> Unit,
    ) {
        var current = resource
        repeat(MAX_REDIRECTS + 1) { hop ->
            check(!closed.get()) { "播放桥接已关闭" }
            val request = Request.Builder().url(current.url).method(method, null).apply {
                current.headers.forEach { (name, value) -> header(name, value) }
                header("Accept-Encoding", "identity")
                // 每一跳的范围与条件只来自本次播放器请求，不从浏览器抓取记录或父清单继承。
                PLAYER_CONDITIONAL_HEADERS.forEach { name ->
                    incoming[name]?.let { header(name, it) }
                }
            }.build()
            client.newCall(request).execute().use { response ->
                val location = response.header("Location")
                if (response.code !in REDIRECT_CODES) {
                    deliver(response, current.headers)
                    return
                }
                if (location.isNullOrBlank() || hop == MAX_REDIRECTS) {
                    throw IOException("播放资源重定向缺少目标或超过上限")
                }
                current = resolveResource(response.request.url, location, current.headers)
            }
        }
    }

    private fun resolveResource(
        source: okhttp3.HttpUrl,
        reference: String,
        headers: Map<String, String>,
    ): MediaResource {
        val target = source.resolve(reference)?.toString() ?: throw IOException("播放资源地址无效")
        val scoped = OutboundCredentialPolicy.filterHeadersForTarget(
            sourceOrigin = OutboundCredentialPolicy.parseOrigin(source.toString()),
            targetUrl = target,
            headers = headers,
        )
        return MediaResource(target, scoped)
    }

    private fun writeResponse(
        output: BufferedOutputStream,
        response: Response,
        scopedHeaders: Map<String, String>,
        headOnly: Boolean,
        onHeadersCommitted: () -> Unit,
    ) {
        val forwardBody = response.isSuccessful && !headOnly
        val manifestHead = headOnly && response.isSuccessful && hasManifestMetadata(response)
        val manifestBody = if (forwardBody && isManifest(response)) {
            val encoding = response.header("Content-Encoding")
            require(encoding.isNullOrBlank() || encoding.equals("identity", ignoreCase = true)) {
                "HLS 清单响应编码不受支持"
            }
            val content = HlsManifest.read(response.body.byteStream())
            if (response.code == 206) {
                // 播放器常以 bytes=0- 打开清单。仅当响应确实覆盖全部字节时才重写。
                val bytes = content.toByteArray(Charsets.UTF_8).size
                require(response.header("Content-Range").equals("bytes 0-${bytes - 1}/$bytes", ignoreCase = true)) {
                    "不完整的 HLS 响应无法改写"
                }
            }
            rewriteHlsManifest(response, content, scopedHeaders)
        } else {
            null
        }
        val transformed = manifestBody != null || manifestHead
        val responseCode = if (transformed) 200 else response.code
        val reason = response.message.replace(Regex("[\\r\\n]"), " ").trim().take(64).ifBlank { "OK" }
        val responseReason = if (transformed) "OK" else reason
        output.write("HTTP/1.1 $responseCode $responseReason\r\n".toByteArray(Charsets.ISO_8859_1))
        response.headers.forEach { (name, value) ->
            val normalized = name.lowercase(Locale.ROOT)
            if (normalized in REMOVED_RESPONSE_HEADERS ||
                transformed && normalized in ORIGINAL_REPRESENTATION_HEADERS
            ) return@forEach
            output.write("$name: $value\r\n".toByteArray(Charsets.ISO_8859_1))
        }
        if (transformed) {
            // 伪装的 text/plain 和原站缓存策略不适用于仅在本次会话有效的资源地址。
            output.write("Content-Type: application/vnd.apple.mpegurl\r\nCache-Control: no-store\r\n".toByteArray(Charsets.ISO_8859_1))
        }
        val responseBodyLength =
            when {
                !response.isSuccessful -> 0L
                manifestBody != null -> manifestBody.size.toLong()
                manifestHead -> -1L // HEAD 无正文，无法沿用上游改写前的字节数
                headOnly -> response.header("Content-Length")?.toLongOrNull() ?: -1L
                else -> response.body.contentLength()
            }
        responseBodyLength.takeIf { it >= 0L }?.let { length ->
            output.write("Content-Length: $length\r\n".toByteArray(Charsets.ISO_8859_1))
        }
        output.write("Connection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        output.flush()
        onHeadersCommitted()
        if (!forwardBody) return
        if (manifestBody != null) {
            output.write(manifestBody)
            output.flush()
            return
        }
        val body = response.body
        try {
            body.byteStream().use { source ->
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    output.flush()
                }
            }
        } catch (error: IOException) {
            diagnostic(
                PlayerDebugLogLevel.ERROR,
                "上游响应体读取失败 stage=UPSTREAM_BODY type=${error.javaClass.simpleName}",
            )
        }
    }

    private fun hasManifestMetadata(response: Response): Boolean =
        response.header("Content-Type").orEmpty().contains("mpegurl", ignoreCase = true) ||
            response.request.url.encodedPath.endsWith(".m3u8", ignoreCase = true)

    private fun isManifest(response: Response): Boolean {
        if (hasManifestMetadata(response)) return true
        // 无后缀或伪装 MIME 的清单也必须走桥接。仅探测从文件开头返回的正文，不消费分片。
        if (response.code != 200 &&
            !(response.code == 206 && response.header("Content-Range")?.startsWith("bytes 0-", true) == true)
        ) return false
        val peek = response.body.source().peek()
        // 已经可以排除清单的二进制分片无需再等待更多上游字节。
        if (!peek.request(1)) return false
        val first = peek.buffer[0].toInt() and 0xff
        if (first != 0xef && first != '#'.code && !first.toChar().isWhitespace()) return false
        peek.request(64)
        val size = minOf(peek.buffer.size, 64L)
        return size >= 7 && HlsManifest.hasHeader(peek.readByteArray(size).toString(Charsets.UTF_8))
    }

    private fun rewriteHlsManifest(
        response: Response,
        original: String,
        scopedHeaders: Map<String, String>,
    ): ByteArray {
        require(HlsManifest.hasHeader(original)) { "播放源未返回有效的 HLS 清单" }
        val manifest = hlsManifestTransform?.invoke(original) ?: original
        require(HlsManifest.hasHeader(manifest)) { "处理后的 HLS 清单无效" }
        val base = response.request.url
        // 同一清单跨站分片的过滤结果通常一致。避免为每个分片长久持有一整份相同的请求头。
        val headerSets = mutableMapOf<Map<String, String>, Map<String, String>>()
        return resources.rewrite(manifest, bridgeUrl() + "/") { reference ->
            val resolved = resolveResource(base, reference, scopedHeaders)
            val shared = headerSets.getOrPut(resolved.headers) { resolved.headers }
            if (shared === resolved.headers) resolved else resolved.copy(headers = shared)
        }.toByteArray(Charsets.UTF_8)
    }

    private fun bridgeUrl(): String = "http://$PLAYER_MEDIA_BRIDGE_HOST:${server.localPort}$path"

    private fun writeError(output: BufferedOutputStream, code: Int, reason: String) {
        val body = "$code $reason\n".toByteArray(Charsets.UTF_8)
        output.write("HTTP/1.1 $code $reason\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }

    private fun bridgeFailureStage(error: Exception, responseHeadersCommitted: Boolean): String =
        when {
            responseHeadersCommitted -> "UPSTREAM_BODY"
            error is javax.net.ssl.SSLHandshakeException ||
                error.cause is javax.net.ssl.SSLHandshakeException -> "UPSTREAM_TLS"
            else -> "UPSTREAM_CONNECT"
        }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (bytes.size() < MAX_LINE_BYTES) {
            val value = input.read()
            if (value < 0) return if (bytes.size() == 0) null else bytes.toString(Charsets.ISO_8859_1.name())
            if (value == '\n'.code) break
            if (value != '\r'.code) bytes.write(value)
        }
        if (bytes.size() >= MAX_LINE_BYTES) {
            throw BridgeProtocolException("Bridge request line exceeds $MAX_LINE_BYTES bytes")
        }
        return bytes.toString(Charsets.ISO_8859_1.name())
    }

    private fun isForwardableHeader(name: String): Boolean {
        val normalized = name.lowercase(Locale.ROOT)
        return normalized !in REMOVED_REQUEST_HEADERS && normalized !in PLAYER_CONDITIONAL_HEADERS
    }

    private companion object {
        const val TAG = "PlayerMediaStreamBridge"
        const val MAX_REDIRECTS = 10
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        val PLAYER_CONDITIONAL_HEADERS = setOf("range", "if-range", "if-none-match", "if-modified-since")
        val REMOVED_REQUEST_HEADERS = setOf(
            "host", "connection", "proxy-connection", "proxy-authorization", "accept-encoding",
            "content-length", "transfer-encoding", "if-match", "if-unmodified-since", "upgrade",
        )
        val REMOVED_RESPONSE_HEADERS = setOf(
            "transfer-encoding", "connection", "content-length", "keep-alive", "set-cookie", "set-cookie2",
            "proxy-authenticate", "upgrade", "trailer",
        )
        val ORIGINAL_REPRESENTATION_HEADERS = setOf(
            "content-type", "content-encoding", "content-range", "accept-ranges", "etag", "last-modified",
            "cache-control", "expires", "age", "content-location",
            "content-md5", "digest", "content-digest", "repr-digest",
        )
        const val MAX_LINE_BYTES = 16 * 1024
        const val MAX_HEADER_BYTES = 64 * 1024
    }
}

private class BridgeProtocolException(message: String) : IOException(message)

private const val PLAYER_MEDIA_BRIDGE_HOST = "127.0.0.1"
private const val PLAYER_MEDIA_BRIDGE_PATH = "/_kiyori_player/"
private const val PLAYER_MEDIA_BRIDGE_TOKEN_LENGTH = 32
