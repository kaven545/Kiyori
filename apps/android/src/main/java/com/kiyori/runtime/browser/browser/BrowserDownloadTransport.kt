package com.kiyori.runtime.browser.browser

import android.net.Network
import com.kiyori.platform.android.ApplicationContextAccess
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyLogStore
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.OutboundCredentialPolicy
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response

internal const val BROWSER_DOWNLOAD_TRANSPORT_RETRY_COUNT = 5
internal const val BROWSER_DOWNLOAD_TRANSPORT_RESOURCE_BUFFER_BYTES = 64 * 1024
internal const val BROWSER_DOWNLOAD_MAX_TEXT_RESPONSE_BYTES = 4L * 1024L * 1024L

internal data class BrowserDownloadTransportConfig(
    val maxConcurrentTasks: Int,
    val normalThreadCount: Int,
    val m3u8ThreadCount: Int,
    val chunkSizeKb: Int,
    val enableHttp2: Boolean,
)

internal data class BrowserDownloadProbeResult(
    val finalUrl: String,
    val contentLength: Long,
    val acceptsRanges: Boolean,
    val mimeType: String,
    val etag: String?,
    val lastModified: String?,
    val effectiveHeaders: Map<String, String> = emptyMap(),
)

internal fun resolveBrowserDownloadIfRangeValidator(
    etag: String?,
    lastModified: String?,
): String? {
    val normalizedEtag = etag?.trim().orEmpty()
    if (
        normalizedEtag.length >= 2 &&
            normalizedEtag.startsWith("\"") &&
            normalizedEtag.endsWith("\"") &&
            !normalizedEtag.startsWith("W/", ignoreCase = true)
    ) {
        return normalizedEtag
    }
    return lastModified?.trim()?.takeIf { value -> value.isNotBlank() }
}

internal open class BrowserDownloadNonRetryableException(
    message: String,
) : IOException(message)

internal class BrowserDownloadRepresentationChangedException :
    BrowserDownloadNonRetryableException(
        "The remote download resource changed while ranged data was being retrieved.",
    )

internal data class BrowserDownloadTextResult(
    val finalUrl: String,
    val mimeType: String,
    val content: String,
    val effectiveHeaders: Map<String, String> = emptyMap(),
)

private fun validateBrowserDownloadTransportConfig(
    config: BrowserDownloadTransportConfig,
): BrowserDownloadTransportConfig {
    require(isSupportedBrowserDownloadConcurrency(config.maxConcurrentTasks)) {
        "Unsupported browser download concurrency: ${config.maxConcurrentTasks}"
    }
    require(isSupportedBrowserDownloadSegmentThreadCount(config.normalThreadCount)) {
        "Unsupported browser download segment thread count: ${config.normalThreadCount}"
    }
    require(isSupportedBrowserDownloadM3u8ThreadCount(config.m3u8ThreadCount)) {
        "Unsupported browser download M3U8 thread count: ${config.m3u8ThreadCount}"
    }
    require(isSupportedBrowserDownloadChunkSizeKb(config.chunkSizeKb)) {
        "Unsupported browser download chunk size: ${config.chunkSizeKb}"
    }
    require(
        config.maxConcurrentTasks <=
            resolveBrowserDownloadMaxConcurrentTasksLimit(
                normalThreadCount = config.normalThreadCount,
                m3u8ThreadCount = config.m3u8ThreadCount,
            ),
    ) {
        "Browser download concurrency exceeds the active thread limit: ${config.maxConcurrentTasks}"
    }
    return config
}

internal class BrowserDownloadTransport(
    config: BrowserDownloadTransportConfig,
    network: Network? = null,
    private val retryDelay: ((Long) -> Unit)? = null,
    private val targetCookieProvider: ((String) -> String?)? = null,
) : Closeable {
    private val config = validateBrowserDownloadTransportConfig(config)
    private val cancelled = AtomicBoolean(false)
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()
    private val cancelSignal = Object()
    private val cancelWatcherExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "kiyori-dl-cancel-watch").apply { isDaemon = true }
    }
    private val dispatcher =
        Dispatcher().apply {
            maxRequests = config.maxConcurrentTasks * maxOf(config.normalThreadCount, config.m3u8ThreadCount)
            maxRequestsPerHost = maxOf(config.normalThreadCount, config.m3u8ThreadCount)
        }
    private val connectionPool =
        ConnectionPool(dispatcher.maxRequests, 30L, TimeUnit.SECONDS)
    private val resolvedProxySelector =
        if (ApplicationContextAccess.isInstalled()) {
            KiyoriNetworkProxyManager.getInstance(ApplicationContextAccess.current)
                .proxySelectorBlocking(KiyoriNetworkModule.DOWNLOADS)
        } else {
            null
        }
    private val usesLoopbackProxy =
        resolvedProxySelector?.let { selector ->
            runCatching {
                val probe = selector.select(java.net.URI("https://example.com")).firstOrNull()
                val addr = probe?.address() as? java.net.InetSocketAddress
                probe != null &&
                    probe.type() != java.net.Proxy.Type.DIRECT &&
                    addr?.hostString in setOf("127.0.0.1", "localhost", "::1")
            }.getOrDefault(false)
        } == true
    private val clientBuilder =
        OkHttpClient.Builder()
            .apply {
                resolvedProxySelector?.let { proxySelector(it) }
            }
            // R2-23: 禁用 OkHttp 盲目自动重定向，改为逐跳受控重定向以严格隔离跨站 Cookie、Authorization 与自定义认证头。
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .connectTimeout(20L, TimeUnit.SECONDS)
            .readTimeout(90L, TimeUnit.SECONDS)
            .writeTimeout(90L, TimeUnit.SECONDS)
            .dispatcher(dispatcher)
            .connectionPool(connectionPool)
            .protocols(
                if (config.enableHttp2) {
                    listOf(Protocol.HTTP_2, Protocol.HTTP_1_1)
                } else {
                    listOf(Protocol.HTTP_1_1)
                },
            )
            .apply {
                // 当下载经由本机回环 Mihomo (127.0.0.1) 代理时，不能把 socketFactory 绑定到外部物理 Network，
                // 否则 Android 14+ JobScheduler 分配的外部网络会拒绝连接 127.0.0.1。
                if (!usesLoopbackProxy) {
                    network?.let { assignedNetwork ->
                        socketFactory(assignedNetwork.socketFactory)
                        dns(
                            object : Dns {
                                override fun lookup(hostname: String): List<java.net.InetAddress> =
                                    assignedNetwork.getAllByName(hostname).toList()
                            },
                        )
                    }
                }
            }
    private val client = clientBuilder.build()

    internal val protocols: List<Protocol>
        get() = client.protocols

    /**
     * Immediately cancels every in-flight OkHttp Call owned by this task's transport and wakes any
     * sleeping retry backoff thread without affecting sibling download tasks (R2-24).
     */
    internal fun cancelActiveRequests() {
        cancelled.set(true)
        synchronized(cancelSignal) {
            cancelSignal.notifyAll()
        }
        activeCalls.forEach { call ->
            runCatching { call.cancel() }
        }
    }

    internal fun scopeHeadersForTarget(
        sourceUrl: String,
        targetUrl: String,
        sourceHeaders: Map<String, String>,
    ): Map<String, String> =
        OutboundCredentialPolicy.filterHeadersForTarget(
            sourceOrigin = OutboundCredentialPolicy.parseOrigin(sourceUrl),
            targetUrl = targetUrl,
            headers = sourceHeaders,
            targetCookieProvider = targetCookieProvider,
        )

    private data class RedirectedCall(
        val call: Call,
        val response: Response,
        val finalUrl: String,
        val effectiveHeaders: Map<String, String>,
    )

    private fun <T> withCancellableCall(
        url: String,
        headers: Map<String, String>,
        method: String = "GET",
        range: Pair<Long, Long>? = null,
        ifRangeValidator: String? = null,
        isCancelled: () -> Boolean = { false },
        block: (RedirectedCall) -> T,
    ): T {
        // R3-12: 逐跳追踪当前 headers 所属的 origin，而非永远与 initialOrigin 比较。
        // 这样 A -> B -> A 返跳时 B -> A 会被正确识别为跨源，剥离 B 的 Cookie 并重取 A 的 Cookie。
        var currentOrigin = OutboundCredentialPolicy.parseOrigin(url)
        var currentUrl = url
        var currentHeaders = headers
        var currentMethod = method
        var hop = 0
        var activeCall: Call? = null
        var watcher: ScheduledFuture<*>? = null

        try {
            while (true) {
                if (cancelled.get() || isCancelled()) {
                    throw CancellationException("Browser download cancelled")
                }
                val request = buildRequest(
                    url = currentUrl,
                    headers = currentHeaders,
                    range = range,
                    ifRangeValidator = ifRangeValidator,
                    method = currentMethod,
                )
                val call = client.newCall(request)
                activeCall = call
                activeCalls.add(call)

                // Watch external isCancelled() predicate while blocking in connect/read so flipping
                // the flag actively cancels the OkHttp Call and unblocks socket I/O immediately.
                watcher = runCatching {
                    cancelWatcherExecutor.scheduleWithFixedDelay(
                        {
                            if (cancelled.get() || isCancelled()) {
                                runCatching { call.cancel() }
                            }
                        },
                        10L,
                        15L,
                        TimeUnit.MILLISECONDS,
                    )
                }.getOrNull()

                val response = try {
                    call.execute()
                } catch (e: IOException) {
                    if (cancelled.get() || isCancelled() || call.isCanceled()) {
                        throw CancellationException("Browser download cancelled").apply { initCause(e) }
                    }
                    throw e
                }

                val code = response.code
                val locationHeader = response.header("Location")
                if (code in REDIRECT_STATUS_CODES && !locationHeader.isNullOrBlank()) {
                    response.close()
                    watcher?.cancel(false)
                    watcher = null
                    activeCalls.remove(call)
                    activeCall = null

                    if (hop >= MAX_DOWNLOAD_REDIRECTS) {
                        throw BrowserDownloadNonRetryableException(
                            "Too many redirects while downloading ($MAX_DOWNLOAD_REDIRECTS)",
                        )
                    }
                    val nextUri = runCatching { URI(currentUrl).resolve(locationHeader.trim()) }.getOrNull()
                        ?: throw BrowserDownloadNonRetryableException("Invalid redirect location: $locationHeader")
                    val nextScheme = nextUri.scheme?.lowercase()
                    if (nextScheme != "http" && nextScheme != "https") {
                        throw BrowserDownloadNonRetryableException("Unsupported redirect scheme: $nextScheme")
                    }
                    val nextUrl = nextUri.toString()
                    currentHeaders = OutboundCredentialPolicy.filterHeadersForTarget(
                        sourceOrigin = currentOrigin,
                        targetUrl = nextUrl,
                        headers = currentHeaders,
                        targetCookieProvider = targetCookieProvider,
                    )
                    currentOrigin = OutboundCredentialPolicy.parseOrigin(nextUrl)
                    if (code == 303 && currentMethod != "HEAD") {
                        currentMethod = "GET"
                    }
                    currentUrl = nextUrl
                    hop += 1
                    continue
                }

                return try {
                    response.use { openResponse ->
                        block(
                            RedirectedCall(
                                call = call,
                                response = openResponse,
                                finalUrl = currentUrl,
                                effectiveHeaders = currentHeaders,
                            ),
                        )
                    }
                } catch (e: IOException) {
                    if (cancelled.get() || isCancelled() || call.isCanceled()) {
                        throw CancellationException("Browser download cancelled").apply { initCause(e) }
                    }
                    throw e
                }
            }
        } finally {
            watcher?.cancel(false)
            activeCall?.let { activeCalls.remove(it) }
        }
    }

    internal fun probe(
        url: String,
        headers: Map<String, String> = emptyMap(),
        useRangeRequest: Boolean = false,
        isCancelled: () -> Boolean = { false },
    ): BrowserDownloadProbeResult =
        executeWithRetry(operation = "probe", targetUrl = url, isCancelled = isCancelled) {
            if (useRangeRequest) {
                probeWithRange(url, headers, headResult = null, isCancelled = isCancelled)
            } else {
                probeOnce(url, headers, isCancelled = isCancelled)
            }
        }

    private fun probeOnce(
        url: String,
        headers: Map<String, String>,
        isCancelled: () -> Boolean,
    ): BrowserDownloadProbeResult {
        var fallbackToRange = false
        val headResult = withCancellableCall(
            url = url,
            headers = headers,
            method = "HEAD",
            isCancelled = isCancelled,
        ) { redirected ->
            val head = redirected.response
            if (head.code == 405 || head.code == 501) {
                fallbackToRange = true
                return@withCancellableCall null
            }
            if (!head.isSuccessful) {
                throw browserDownloadHttpException(head.code, "probing download metadata")
            }
            BrowserDownloadProbeResult(
                finalUrl = redirected.finalUrl,
                contentLength = head.header("Content-Length")?.toLongOrNull() ?: -1L,
                acceptsRanges = head.header("Accept-Ranges").equals("bytes", ignoreCase = true),
                mimeType = head.header("Content-Type").orEmpty(),
                etag = head.header("ETag"),
                lastModified = head.header("Last-Modified"),
                effectiveHeaders = redirected.effectiveHeaders,
            )
        }
        if (fallbackToRange || headResult == null) {
            return probeWithRange(url, headers, headResult = null, isCancelled = isCancelled)
        }
        if (headResult.contentLength > 0L && headResult.acceptsRanges) {
            return headResult
        }
        return probeWithRange(
            url = headResult.finalUrl,
            headers = headResult.effectiveHeaders,
            headResult = headResult,
            isCancelled = isCancelled,
        )
    }

    internal fun downloadRangeWithRetry(
        url: String,
        headers: Map<String, String>,
        startInclusive: Long,
        endInclusive: Long,
        destination: File,
        append: Boolean,
        expectedTotalBytes: Long? = null,
        ifRangeValidator: String? = null,
        onChunk: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Long {
        require(startInclusive >= 0L) { "Browser download range start is negative: $startInclusive" }
        require(endInclusive >= startInclusive) {
            "Browser download range end precedes start: $startInclusive-$endInclusive"
        }
        val initialLength = if (append && destination.exists()) destination.length() else 0L
        var attemptBytes = 0L
        return executeWithRetry(
            operation = "range",
            targetUrl = url,
            isCancelled = isCancelled,
            onAttemptFailure = {
                rollbackFile(destination, initialLength, append)
                emitNegativeChunkDelta(attemptBytes, onChunk)
            },
        ) {
            attemptBytes = 0L
            executeRangeOnce(
                url = url,
                headers = headers,
                startInclusive = startInclusive,
                endInclusive = endInclusive,
                destination = destination,
                append = append,
                expectedTotalBytes = expectedTotalBytes,
                ifRangeValidator = ifRangeValidator,
                onChunk = { bytes ->
                    attemptBytes += bytes.toLong()
                    onChunk(bytes)
                },
                isCancelled = isCancelled,
            )
        }
    }

    internal fun downloadStreamWithRetry(
        url: String,
        headers: Map<String, String>,
        destination: File,
        bufferSizeBytes: Int,
        append: Boolean = false,
        expectedLength: Long? = null,
        onChunk: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Long {
        require(bufferSizeBytes > 0) { "Browser download buffer size must be positive: $bufferSizeBytes" }
        val initialLength = if (append && destination.exists()) destination.length() else 0L
        var attemptBytes = 0L
        return executeWithRetry(
            operation = "stream",
            targetUrl = url,
            isCancelled = isCancelled,
            onAttemptFailure = {
                rollbackFile(destination, initialLength, append)
                emitNegativeChunkDelta(attemptBytes, onChunk)
            },
        ) {
            attemptBytes = 0L
            executeStreamOnce(
                url = url,
                headers = headers,
                destination = destination,
                bufferSizeBytes = bufferSizeBytes,
                append = append,
                expectedLength = expectedLength,
                onChunk = { bytes ->
                    attemptBytes += bytes.toLong()
                    onChunk(bytes)
                },
                isCancelled = isCancelled,
            )
        }
    }

    internal fun downloadResourceWithRetry(
        url: String,
        headers: Map<String, String>,
        destination: File,
        onChunk: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Long =
        downloadStreamWithRetry(
            url = url,
            headers = headers,
            destination = destination,
            bufferSizeBytes = BROWSER_DOWNLOAD_TRANSPORT_RESOURCE_BUFFER_BYTES,
            onChunk = onChunk,
            isCancelled = isCancelled,
        )

    internal fun readTextWithRetry(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Long = BROWSER_DOWNLOAD_MAX_TEXT_RESPONSE_BYTES,
        isCancelled: () -> Boolean = { false },
    ): BrowserDownloadTextResult =
        executeWithRetry(operation = "text", targetUrl = url, isCancelled = isCancelled) {
            require(maxBytes > 0L) { "Browser download text limit must be positive" }
            withCancellableCall(
                url = url,
                headers = headers,
                method = "GET",
                isCancelled = isCancelled,
            ) { redirected ->
                val response = redirected.response
                if (!response.isSuccessful) {
                    throw browserDownloadHttpException(response.code, "reading download content")
                }
                val body = response.body

                if (body.contentLength() > maxBytes) {
                    throw BrowserDownloadNonRetryableException(
                        "The download text response exceeded $maxBytes bytes.",
                    )
                }
                val source = body.source()
                if (source.request(maxBytes + 1L)) {
                    throw BrowserDownloadNonRetryableException(
                        "The download text response exceeded $maxBytes bytes.",
                    )
                }
                val charset =
                    body.contentType()?.charset(StandardCharsets.UTF_8)
                        ?: StandardCharsets.UTF_8
                BrowserDownloadTextResult(
                    finalUrl = redirected.finalUrl,
                    mimeType = response.header("Content-Type") ?: body.contentType()?.toString().orEmpty(),
                    content = String(source.readByteArray(), charset),
                    effectiveHeaders = redirected.effectiveHeaders,
                )
            }
        }

    override fun close() {
        cancelActiveRequests()
        cancelWatcherExecutor.shutdownNow()
        dispatcher.cancelAll()
        dispatcher.executorService.shutdownNow()
        connectionPool.evictAll()
    }

    private fun probeWithRange(
        url: String,
        headers: Map<String, String>,
        headResult: BrowserDownloadProbeResult?,
        isCancelled: () -> Boolean,
    ): BrowserDownloadProbeResult {
        return withCancellableCall(
            url = url,
            headers = headers,
            method = "GET",
            range = 0L to 0L,
            isCancelled = isCancelled,
        ) { redirected ->
            val response = redirected.response
            val finalUrl = redirected.finalUrl
            when (response.code) {
                206 -> {
                    val contentRange = parseContentRange(response.header("Content-Range"))
                    if (contentRange.startInclusive != 0L || contentRange.endInclusive != 0L) {
                        throw IOException(
                            "Range probe returned an unexpected Content-Range: ${response.header("Content-Range")}",
                        )
                    }
                    BrowserDownloadProbeResult(
                        finalUrl = finalUrl,
                        contentLength = contentRange.totalBytes,
                        acceptsRanges = true,
                        mimeType = response.header("Content-Type") ?: headResult?.mimeType.orEmpty(),
                        etag = response.header("ETag") ?: headResult?.etag,
                        lastModified = response.header("Last-Modified") ?: headResult?.lastModified,
                        effectiveHeaders = redirected.effectiveHeaders,
                    )
                }
                200 -> {
                    BrowserDownloadProbeResult(
                        finalUrl = finalUrl,
                        contentLength =
                            response.body.contentLength().takeIf { it >= 0L }
                                ?: headResult?.contentLength
                                ?: -1L,
                        acceptsRanges = false,
                        mimeType = response.header("Content-Type") ?: headResult?.mimeType.orEmpty(),
                        etag = response.header("ETag") ?: headResult?.etag,
                        lastModified = response.header("Last-Modified") ?: headResult?.lastModified,
                        effectiveHeaders = redirected.effectiveHeaders,
                    )
                }
                else -> throw browserDownloadHttpException(response.code, "probing byte-range support")
            }
        }
    }

    private fun executeRangeOnce(
        url: String,
        headers: Map<String, String>,
        startInclusive: Long,
        endInclusive: Long,
        destination: File,
        append: Boolean,
        expectedTotalBytes: Long?,
        ifRangeValidator: String?,
        onChunk: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ): Long {
        return withCancellableCall(
            url = url,
            headers = headers,
            method = "GET",
            range = startInclusive to endInclusive,
            ifRangeValidator = ifRangeValidator,
            isCancelled = isCancelled,
        ) { redirected ->
            val response = redirected.response
            if (response.code == 200 && !ifRangeValidator.isNullOrBlank()) {
                throw BrowserDownloadRepresentationChangedException()
            }
            if (response.code != 206) {
                throw BrowserDownloadNonRetryableException(
                    "Expected HTTP 206 for range $startInclusive-$endInclusive, received ${response.code}",
                )
            }
            if (
                !ifRangeValidator.isNullOrBlank() &&
                    !responseMatchesIfRangeValidator(response, ifRangeValidator)
            ) {
                throw BrowserDownloadRepresentationChangedException()
            }
            val contentRange = parseContentRange(response.header("Content-Range"))
            if (
                contentRange.startInclusive != startInclusive ||
                    contentRange.endInclusive != endInclusive
            ) {
                throw BrowserDownloadNonRetryableException(
                    "Range response does not match requested bytes: ${response.header("Content-Range")}",
                )
            }
            if (expectedTotalBytes != null && contentRange.totalBytes != expectedTotalBytes) {
                throw BrowserDownloadRepresentationChangedException()
            }
            val expectedLength = endInclusive - startInclusive + 1L
            val body = response.body

            writeBody(
                body = body,
                destination = destination,
                bufferSizeBytes = BROWSER_DOWNLOAD_TRANSPORT_RESOURCE_BUFFER_BYTES,
                append = append,
                expectedLength = expectedLength,
                onChunk = onChunk,
                isCancelled = isCancelled,
            )
        }
    }

    private fun responseMatchesIfRangeValidator(
        response: Response,
        expectedValidator: String,
    ): Boolean {
        val actualValidator =
            if (expectedValidator.startsWith("\"")) {
                response.header("ETag")
            } else {
                response.header("Last-Modified")
            }
        return actualValidator.isNullOrBlank() || actualValidator.trim() == expectedValidator
    }

    private fun executeStreamOnce(
        url: String,
        headers: Map<String, String>,
        destination: File,
        bufferSizeBytes: Int,
        append: Boolean,
        expectedLength: Long?,
        onChunk: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ): Long {
        return withCancellableCall(
            url = url,
            headers = headers,
            method = "GET",
            range = null,
            isCancelled = isCancelled,
        ) { redirected ->
            val response = redirected.response
            if (!response.isSuccessful) {
                throw browserDownloadHttpException(response.code, "downloading content")
            }
            val body = response.body

            writeBody(
                body = body,
                destination = destination,
                bufferSizeBytes = bufferSizeBytes,
                append = append,
                expectedLength = expectedLength,
                onChunk = onChunk,
                isCancelled = isCancelled,
            )
        }
    }

    private fun writeBody(
        body: okhttp3.ResponseBody,
        destination: File,
        bufferSizeBytes: Int,
        append: Boolean,
        expectedLength: Long?,
        onChunk: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ): Long {
        destination.parentFile?.mkdirs()
        var downloadedBytes = 0L
        val buffer = ByteArray(bufferSizeBytes)
        body.byteStream().use { input ->
            FileOutputStream(destination, append).buffered().use { output ->
                while (true) {
                    if (cancelled.get() || isCancelled()) {
                        throw CancellationException("Browser download cancelled")
                    }
                    val read = input.read(buffer)
                    if (read < 0) {
                        break
                    }
                    if (read == 0) {
                        continue
                    }
                    downloadedBytes += read.toLong()
                    if (expectedLength != null && downloadedBytes > expectedLength) {
                        throw IOException(
                            "Downloaded body exceeded expected length: $downloadedBytes > $expectedLength",
                        )
                    }
                    output.write(buffer, 0, read)
                    onChunk(read)
                }
                output.flush()
            }
        }
        if (expectedLength != null && downloadedBytes != expectedLength) {
            throw IOException(
                "Downloaded body length does not match expected length: $downloadedBytes != $expectedLength",
            )
        }
        return downloadedBytes
    }

    private fun buildRequest(
        url: String,
        headers: Map<String, String>,
        range: Pair<Long, Long>?,
        ifRangeValidator: String? = null,
        method: String = "GET",
    ): Request {
        val builder = Request.Builder().url(url)
        headers.forEach { (name, value) ->
            if (
                name.isNotBlank() &&
                    value.isNotBlank() &&
                    !name.equals("Range", ignoreCase = true) &&
                    !name.equals("If-Range", ignoreCase = true) &&
                    !name.equals("Accept-Encoding", ignoreCase = true)
            ) {
                builder.header(name, value)
            }
        }
        builder.header("Accept-Encoding", "identity")
        if (range != null) {
            builder.header("Range", "bytes=${range.first}-${range.second}")
            ifRangeValidator?.takeIf { value -> value.isNotBlank() }?.let { value ->
                builder.header("If-Range", value)
            }
        }
        return when (method) {
            "GET" -> builder.get().build()
            "HEAD" -> builder.head().build()
            else -> throw IllegalArgumentException("Unsupported browser download method: $method")
        }
    }

    private fun <T> executeWithRetry(
        operation: String,
        targetUrl: String,
        isCancelled: () -> Boolean = { false },
        onAttemptFailure: () -> Unit = {},
        action: () -> T,
    ): T {
        var attempt = 0
        var lastError: IOException? = null
        while (attempt < BROWSER_DOWNLOAD_TRANSPORT_RETRY_COUNT) {
            if (cancelled.get() || isCancelled()) {
                throw CancellationException("Browser download cancelled")
            }
            try {
                return action()
            } catch (error: CancellationException) {
                onAttemptFailure()
                throw error
            } catch (error: BrowserDownloadNonRetryableException) {
                onAttemptFailure()
                KiyoriNetworkProxyLogStore.error(
                    "浏览器下载",
                    "请求不可重试 operation=$operation url=$targetUrl " +
                        "type=${error::class.java.simpleName} message=${error.message.orEmpty()}",
                )
                throw error
            } catch (error: IOException) {
                if (cancelled.get() || isCancelled()) {
                    onAttemptFailure()
                    throw CancellationException("Browser download cancelled").apply { initCause(error) }
                }
                lastError = error
                attempt += 1
                onAttemptFailure()
                val levelMessage = if (attempt < BROWSER_DOWNLOAD_TRANSPORT_RETRY_COUNT) {
                    "请求失败，将重试"
                } else {
                    "请求失败，重试耗尽"
                }
                if (attempt < BROWSER_DOWNLOAD_TRANSPORT_RETRY_COUNT) {
                    KiyoriNetworkProxyLogStore.warning(
                        "浏览器下载",
                        "$levelMessage operation=$operation attempt=$attempt/$BROWSER_DOWNLOAD_TRANSPORT_RETRY_COUNT " +
                            "url=$targetUrl type=${error::class.java.simpleName} message=${error.message.orEmpty()}",
                    )
                } else {
                    KiyoriNetworkProxyLogStore.error(
                        "浏览器下载",
                        "$levelMessage operation=$operation attempt=$attempt/$BROWSER_DOWNLOAD_TRANSPORT_RETRY_COUNT " +
                            "url=$targetUrl type=${error::class.java.simpleName} message=${error.message.orEmpty()}",
                    )
                }
                if (attempt < BROWSER_DOWNLOAD_TRANSPORT_RETRY_COUNT) {
                    waitBeforeRetry(250L * attempt, isCancelled)
                }
            }
        }
        throw lastError ?: IOException("Browser download transport failed")
    }

    private fun waitBeforeRetry(delayMillis: Long, isCancelled: () -> Boolean) {
        if (cancelled.get() || isCancelled()) {
            throw CancellationException("Browser download cancelled")
        }
        val customDelay = retryDelay
        if (customDelay != null) {
            customDelay(delayMillis)
            if (cancelled.get() || isCancelled()) {
                throw CancellationException("Browser download cancelled")
            }
            return
        }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(delayMillis)
        synchronized(cancelSignal) {
            while (true) {
                if (cancelled.get() || isCancelled()) {
                    throw CancellationException("Browser download cancelled")
                }
                val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
                if (remainingMs <= 0L) break
                try {
                    cancelSignal.wait(minOf(remainingMs, 25L))
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw CancellationException("Browser download cancelled").apply { initCause(interrupted) }
                }
            }
        }
    }

    private fun rollbackFile(destination: File, initialLength: Long, append: Boolean) {
        if (!destination.exists()) {
            return
        }
        if (!append || initialLength == 0L) {
            destination.delete()
            return
        }
        RandomAccessFile(destination, "rw").use { file -> file.setLength(initialLength) }
    }

    private fun emitNegativeChunkDelta(downloadedBytes: Long, onChunk: (Int) -> Unit) {
        var remaining = downloadedBytes
        while (remaining > 0L) {
            val delta = minOf(remaining, Int.MAX_VALUE.toLong()).toInt()
            onChunk(-delta)
            remaining -= delta.toLong()
        }
    }

    private data class ContentRange(
        val startInclusive: Long,
        val endInclusive: Long,
        val totalBytes: Long,
    )

    private fun parseContentRange(value: String?): ContentRange {
        val match =
            CONTENT_RANGE_PATTERN.matchEntire(value?.trim().orEmpty())
                ?: throw BrowserDownloadNonRetryableException(
                    "Missing or invalid Content-Range: $value",
                )
        val totalBytes =
            match.groups[3]?.value?.toLongOrNull()
                ?: throw BrowserDownloadNonRetryableException(
                    "Content-Range total length is unknown: $value",
                )
        val startInclusive = match.groups[1]!!.value.toLong()
        val endInclusive = match.groups[2]!!.value.toLong()
        if (endInclusive < startInclusive || totalBytes <= endInclusive) {
            throw BrowserDownloadNonRetryableException(
                "Content-Range bounds are invalid: $value",
            )
        }
        return ContentRange(
            startInclusive = startInclusive,
            endInclusive = endInclusive,
            totalBytes = totalBytes,
        )
    }

    companion object {
        private const val MAX_DOWNLOAD_REDIRECTS = 10
        private val REDIRECT_STATUS_CODES = setOf(301, 302, 303, 307, 308)
        private val CONTENT_RANGE_PATTERN = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+)", RegexOption.IGNORE_CASE)
    }
}

private fun browserDownloadHttpException(
    statusCode: Int,
    operation: String,
): IOException {
    val message = "HTTP $statusCode while $operation"
    return if (statusCode in RETRYABLE_BROWSER_DOWNLOAD_HTTP_STATUS_CODES) {
        IOException(message)
    } else {
        BrowserDownloadNonRetryableException(message)
    }
}

private val RETRYABLE_BROWSER_DOWNLOAD_HTTP_STATUS_CODES =
    setOf(408, 425, 429, 500, 502, 503, 504)
