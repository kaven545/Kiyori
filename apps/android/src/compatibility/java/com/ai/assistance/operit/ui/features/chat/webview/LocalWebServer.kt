package com.ai.assistance.operit.ui.features.chat.webview

import android.content.Context
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Base64
import com.ai.assistance.operit.core.tools.BinaryFileContentData
import com.ai.assistance.operit.core.tools.DirectoryListingData
import com.ai.assistance.operit.core.tools.FileInfoData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.feature.chat.webview.isFileWithinWorkspace
import com.kiyori.feature.chat.webview.workspace.BoundedFileInputStream
import com.kiyori.feature.chat.webview.workspace.WorkspaceServerSecurity
import com.kiyori.feature.chat.webview.workspace.workspaceMimeTypeForPath
import com.kiyori.integration.http.ExternalChatRequestBodyReader
import com.kiyori.integration.http.InvalidContentLengthException
import com.kiyori.integration.http.PayloadTooLargeException
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.OutboundCredentialPolicy
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.OperitPaths
import com.kiyori.runtime.tools.AIToolHandler
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.FileDescriptor
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class FileApiEntry(val name: String, val isDirectory: Boolean)

/** LocalWebServer - 基于NanoHTTPD的本地Web服务器 用于显示工作空间目录中的文件 */
class LocalWebServer
private constructor(
    private val context: Context,
    private val port: Int,
    initialRootPath: String,
    private val type: ServerType
) : NanoHTTPD(LOOPBACK_HOST, port) {

    private data class WorkspaceLocation(
        val path: String,
        val environment: String?,
        val sessionToken: String
    )
    // 路径、环境与预览会话租约必须一同发布；每次请求只消费一份快照，避免跨聊天混用。
    @Volatile
    private var workspaceLocation = WorkspaceLocation(
        path = initialRootPath,
        environment = null,
        sessionToken = WorkspaceServerSecurity.generateSessionToken()
    )
    private val proxyClient = OkHttpClient.Builder()
        .applyKiyoriNetworkProxy(KiyoriNetworkModule.BROWSER)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
    private val serverLock = Any()

    enum class ServerType {
        WORKSPACE
    }

    companion object {
        private const val TAG = "LocalWebServer"
        private const val SOCK_CLOEXEC = 0x80000
        const val LOOPBACK_HOST = "127.0.0.1"
        const val HEADER_WORKSPACE_TOKEN = WorkspaceServerSecurity.HEADER_WORKSPACE_TOKEN

        // Port constants
        const val WORKSPACE_PORT = 18093

        fun isWorkspaceServerUrl(url: String?, port: Int = WORKSPACE_PORT): Boolean {
            return WorkspaceServerSecurity.isWorkspaceServerUrl(url, port)
        }

        @Volatile
        private var instances = mutableMapOf<ServerType, LocalWebServer>()

        @Synchronized
        fun getInstance(context: Context, type: ServerType): LocalWebServer {
            return instances.getOrPut(type) {
                val server: LocalWebServer = when (type) {
                    ServerType.WORKSPACE -> {
                        val workspaceRoot = OperitPaths.workspaceDir()
                        LocalWebServer(
                            context.applicationContext,
                            WORKSPACE_PORT,
                            workspaceRoot.absolutePath,
                            ServerType.WORKSPACE
                        )
                    }
                }
                server
            }
        }

        private fun createSocket(address: InetAddress): FileDescriptor {
            return try {
                val domain = when (address) {
                    is Inet6Address -> OsConstants.AF_INET6
                    is Inet4Address -> OsConstants.AF_INET
                    else -> OsConstants.AF_INET
                }
                Os.socket(domain, OsConstants.SOCK_STREAM or SOCK_CLOEXEC, 0)
            } catch (e: ErrnoException) {
                throw SocketException(e.message)
            }
        }

        private fun setSocketIntOption(
            descriptor: FileDescriptor,
            level: Int,
            option: Int,
            value: Int
        ) {
            try {
                Os.setsockoptInt(descriptor, level, option, value)
            } catch (e: ErrnoException) {
                throw SocketException(e.message)
            }
        }

        private fun awaitReadable(descriptor: FileDescriptor, timeoutMs: Int) {
            if (timeoutMs == 0) {
                return
            }
            val pollDescriptor =
                StructPollfd().apply {
                    fd = descriptor
                    events = OsConstants.POLLIN.toShort()
                }
            val readyCount =
                try {
                    Os.poll(arrayOf(pollDescriptor), timeoutMs)
                } catch (e: ErrnoException) {
                    throw SocketException(e.message)
                }
            if (readyCount == 0) {
                throw SocketTimeoutException("Socket read timed out after $timeoutMs ms")
            }
        }
    }

    init {
        setServerSocketFactory(CloseOnExecServerSocketFactory)
    }

    @Volatile
    private var isServerRunning = false

    @Throws(IOException::class)
    override fun start() {
        synchronized(serverLock) {
            if (isServerRunning) {
                AppLogger.d(TAG, "服务器已在 $LOOPBACK_HOST:$port 上运行，跳过启动")
                return
            }
            workspaceLocation = workspaceLocation.copy(
                sessionToken = WorkspaceServerSecurity.generateSessionToken()
            )
            super.start(SOCKET_READ_TIMEOUT, false)
            isServerRunning = true
            AppLogger.d(TAG, "本地Web服务器已在 $LOOPBACK_HOST:$port 上启动")
        }
    }

    override fun stop() {
        synchronized(serverLock) {
            super.stop()
            isServerRunning = false
            workspaceLocation = workspaceLocation.copy(
                sessionToken = WorkspaceServerSecurity.generateSessionToken()
            )
            AppLogger.d(TAG, "Local server stopped at $LOOPBACK_HOST:$port")
        }
    }

    fun updateChatWorkspace(newWorkspacePath: String, newWorkspaceEnv: String?) {
        synchronized(serverLock) {
            val normalizedEnv = newWorkspaceEnv?.trim()?.takeUnless {
                it.isEmpty() || it.equals("android", ignoreCase = true)
            }
            if (normalizedEnv == null) {
                check(File(newWorkspacePath).isDirectory) { "Workspace directory is unavailable" }
            }
            val current = workspaceLocation
            val token = if (current.path == newWorkspacePath && current.environment == normalizedEnv) {
                current.sessionToken
            } else {
                // 切换工作区时必须轮换预览会话租约，使旧页面与旧预览句柄立即失效。
                WorkspaceServerSecurity.generateSessionToken()
            }
            workspaceLocation = WorkspaceLocation(newWorkspacePath, normalizedEnv, token)
        }
    }

    fun currentSessionToken(): String = workspaceLocation.sessionToken

    fun buildAuthHeadersForUrl(url: String?): Map<String, String> {
        if (!isWorkspaceServerUrl(url, port)) return emptyMap()
        return mapOf(HEADER_WORKSPACE_TOKEN to workspaceLocation.sessionToken)
    }

    fun isRunning(): Boolean = synchronized(serverLock) { isServerRunning }

    private object CloseOnExecServerSocketFactory : NanoHTTPD.ServerSocketFactory {
        override fun create(): ServerSocket {
            return CloseOnExecServerSocket()
        }
    }

    private class CloseOnExecServerSocket : ServerSocket() {
        private var listenerFd: FileDescriptor? = null
        private var bound = false
        private var closed = false
        private var localAddress: InetSocketAddress? = null
        private var reuseAddress = false
        private var receiveTimeoutMs = 0

        override fun bind(endpoint: SocketAddress?) {
            bind(endpoint, 50)
        }

        override fun bind(endpoint: SocketAddress?, backlog: Int) {
            if (closed) throw SocketException("Socket is closed")
            if (bound) throw SocketException("Already bound")
            val requested = when (endpoint) {
                null -> InetSocketAddress(InetAddress.getByName(LOOPBACK_HOST), 0)
                is InetSocketAddress -> endpoint
                else -> throw IllegalArgumentException("Unsupported address type")
            }
            if (requested.isUnresolved) throw SocketException("Unresolved address")
            // 强制收敛到 loopback，禁止工作区内部预览服务以通配地址暴露到局域网。
            val socketAddress = if (requested.address.isAnyLocalAddress) {
                InetSocketAddress(InetAddress.getByName(LOOPBACK_HOST), requested.port)
            } else {
                requested
            }
            val descriptor = createSocket(socketAddress.address)
            try {
                setSocketIntOption(descriptor, OsConstants.SOL_SOCKET, OsConstants.SO_REUSEADDR, if (reuseAddress) 1 else 0)
                Os.bind(descriptor, socketAddress.address, socketAddress.port)
                Os.listen(descriptor, if (backlog < 1) 50 else backlog)
                listenerFd = descriptor
                localAddress = Os.getsockname(descriptor) as InetSocketAddress
                bound = true
            } catch (e: ErrnoException) {
                try {
                    Os.close(descriptor)
                } catch (_: ErrnoException) {
                }
                throw SocketException(e.message)
            }
        }

        override fun accept(): Socket {
            if (closed) throw SocketException("Socket is closed")
            if (!bound) throw SocketException("Socket is not bound yet")
            val acceptedAddress = InetSocketAddress(0)
            val descriptor = listenerFd ?: throw SocketException("Socket is closed")
            awaitReadable(descriptor, receiveTimeoutMs)
            val acceptedFd = try {
                Os.accept(descriptor, acceptedAddress)
            } catch (e: ErrnoException) {
                throw SocketException(e.message)
            }
            return CloseOnExecSocket(acceptedFd, acceptedAddress)
        }

        override fun close() {
            if (closed) return
            closed = true
            val descriptor = listenerFd ?: return
            listenerFd = null
            try {
                Os.close(descriptor)
            } catch (e: ErrnoException) {
                throw SocketException(e.message)
            }
        }

        override fun isBound(): Boolean = bound

        override fun isClosed(): Boolean = closed

        override fun getInetAddress(): InetAddress? = localAddress?.address

        override fun getLocalPort(): Int = localAddress?.port ?: -1

        override fun getLocalSocketAddress(): SocketAddress? = localAddress

        override fun setReuseAddress(on: Boolean) {
            reuseAddress = on
            listenerFd?.let {
                setSocketIntOption(it, OsConstants.SOL_SOCKET, OsConstants.SO_REUSEADDR, if (on) 1 else 0)
            }
        }

        override fun getReuseAddress(): Boolean = reuseAddress

        override fun setSoTimeout(timeout: Int) {
            require(timeout >= 0) { "timeout must be non-negative" }
            receiveTimeoutMs = timeout
        }

        override fun getSoTimeout(): Int = receiveTimeoutMs
    }

    private class CloseOnExecSocket(
        private var socketFd: FileDescriptor?,
        private val remoteAddress: InetSocketAddress
    ) : Socket() {
        private var closed = false
        private var receiveTimeoutMs = 0

        override fun isClosed(): Boolean {
            return closed
        }

        override fun isConnected(): Boolean {
            return !closed
        }

        override fun getInputStream(): InputStream {
            val descriptor = requireDescriptor()
            return object : InputStream() {
                override fun read(): Int {
                    val buffer = ByteArray(1)
                    val count = read(buffer, 0, 1)
                    return if (count == -1) -1 else buffer[0].toInt() and 0xff
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (length == 0) return 0
                    awaitReadable(descriptor, receiveTimeoutMs)
                    return try {
                        val count = Os.read(descriptor, buffer, offset, length)
                        if (count == 0) -1 else count
                    } catch (e: java.io.InterruptedIOException) {
                        throw SocketTimeoutException(e.message)
                    } catch (e: ErrnoException) {
                        throw SocketException(e.message)
                    }
                }
            }
        }

        override fun getOutputStream(): OutputStream {
            val descriptor = requireDescriptor()
            return object : OutputStream() {
                override fun write(value: Int) {
                    val buffer = byteArrayOf(value.toByte())
                    write(buffer, 0, 1)
                }

                override fun write(buffer: ByteArray, offset: Int, length: Int) {
                    var written = 0
                    while (written < length) {
                        val count = try {
                            Os.write(descriptor, buffer, offset + written, length - written)
                        } catch (e: java.io.InterruptedIOException) {
                            throw SocketTimeoutException(e.message)
                        } catch (e: ErrnoException) {
                            throw SocketException(e.message)
                        }
                        written += count
                    }
                }
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            val descriptor = socketFd ?: return
            socketFd = null
            try {
                Os.close(descriptor)
            } catch (e: ErrnoException) {
                throw SocketException(e.message)
            }
        }

        override fun shutdownInput() {
            shutdown(OsConstants.SHUT_RD)
        }

        override fun shutdownOutput() {
            shutdown(OsConstants.SHUT_WR)
        }

        override fun setSoTimeout(timeout: Int) {
            require(timeout >= 0) { "timeout must be non-negative" }
            receiveTimeoutMs = timeout
        }

        override fun getSoTimeout(): Int = receiveTimeoutMs

        override fun getInetAddress(): InetAddress = remoteAddress.address

        override fun getPort(): Int = remoteAddress.port

        override fun getRemoteSocketAddress(): SocketAddress = remoteAddress

        override fun getLocalSocketAddress(): SocketAddress? {
            val descriptor = requireDescriptor()
            return try {
                Os.getsockname(descriptor)
            } catch (e: ErrnoException) {
                throw SocketException(e.message)
            }
        }

        private fun requireDescriptor(): FileDescriptor {
            return socketFd ?: throw SocketException("Socket is closed")
        }

        @Throws(IOException::class)
        private fun shutdown(how: Int) {
            try {
                Os.shutdown(requireDescriptor(), how)
            } catch (e: ErrnoException) {
                throw SocketException(e.message)
            }
        }
    }

    override fun serve(session: IHTTPSession): Response {
        val location = workspaceLocation
        val origin = session.headers["origin"]
        AppLogger.d(TAG, "Request received: ${session.method} ${session.uri} at $LOOPBACK_HOST:$port")

        if (!origin.isNullOrBlank() && !WorkspaceServerSecurity.isTrustedWorkspaceOrigin(origin, port)) {
            return newFixedLengthResponse(
                Response.Status.FORBIDDEN,
                MIME_PLAINTEXT,
                "Forbidden origin"
            ).applyNoStore()
        }

        // R2-12: 彻底移除跨端口共享的 Cookie 租约认证，只接受严格同端口宿主附加的
        // X-Kiyori-Workspace-Token 请求头，杜绝向 127.0.0.1 其他端口泄漏工作区能力。
        val headerToken = session.headers[HEADER_WORKSPACE_TOKEN.lowercase(Locale.ROOT)]
        if (!WorkspaceServerSecurity.constantTimeEquals(location.sessionToken, headerToken)) {
            return newFixedLengthResponse(
                Response.Status.UNAUTHORIZED,
                MIME_PLAINTEXT,
                "Unauthorized workspace preview session"
            ).applyNoStore()
        }

        val response = if (session.uri.startsWith("/api/")) {
            handleApiRequest(session, location, origin)
        } else {
            val uri = if (session.uri == "/") "/index.html" else session.uri
            val mimeType = getCustomMimeType(uri)
            if (type == ServerType.WORKSPACE && !location.environment.isNullOrBlank()) {
                serveWorkspaceFileViaTool(session, uri, mimeType, location, origin)
            } else {
                serveFileFromDisk(session, uri, mimeType, location, origin)
            }
        }
        return response
    }

    private fun normalizeWebPath(path: String): String {
        var p = path.trim()
        if (!p.startsWith("/")) p = "/$p"
        while (p.contains("//")) p = p.replace("//", "/")
        return p
    }

    private fun isSafeRelativeWebPath(path: String): Boolean {
        val normalized = normalizeWebPath(path)
        if (normalized.contains("\\")) return false
        return !normalized.split('/').any { it == ".." }
    }

    private fun joinVirtualRoot(root: String, uri: String): String {
        val base = normalizeWebPath(root)
        val rel = normalizeWebPath(uri)
        return if (base == "/") rel else normalizeWebPath(base.trimEnd('/') + rel)
    }

    private fun serveWorkspaceFileViaTool(
        session: IHTTPSession,
        uri: String,
        mimeType: String,
        location: WorkspaceLocation,
        origin: String?
    ): Response {
        val (rootPath, workspaceEnv, _) = location
        if (!isSafeRelativeWebPath(uri)) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Access denied").addCorsHeaders(origin)
        }

        return try {
            val toolHandler = AIToolHandler.getInstance(context)
            val fullPath = joinVirtualRoot(rootPath, uri)

            // R2-22: 先通过 file_info 读取元数据，确保 HEAD 请求零正文开销，且在大文件进入 Base64
            // 编码/解码之前拦截超限体积。
            val infoTool = AITool(
                name = "file_info",
                parameters = listOf(
                    ToolParameter("path", fullPath),
                    ToolParameter("environment", workspaceEnv ?: "")
                )
            )
            val infoResult = toolHandler.executeTool(infoTool)
            val fileInfo = infoResult.result as? FileInfoData
            if (infoResult.success && fileInfo != null) {
                if (!fileInfo.exists || !fileInfo.fileType.equals("file", ignoreCase = true)) {
                    return newFixedLengthResponse(
                        Response.Status.NOT_FOUND,
                        MIME_PLAINTEXT,
                        "File not found"
                    ).addCorsHeaders(origin)
                }
                if (session.method == Method.HEAD) {
                    val headResponse = newFixedLengthResponse(
                        Response.Status.OK,
                        mimeType,
                        ByteArrayInputStream(ByteArray(0)),
                        0L
                    )
                    headResponse.setGzipEncoding(false)
                    headResponse.addHeader("Content-Length", fileInfo.size.coerceAtLeast(0L).toString())
                    headResponse.addHeader("Accept-Ranges", "none")
                    return headResponse.addCorsHeaders(origin)
                }
                if (fileInfo.size > WorkspaceServerSecurity.MAX_VIRTUAL_FILE_BYTES) {
                    return newFixedLengthResponse(
                        Response.Status.PAYLOAD_TOO_LARGE,
                        MIME_PLAINTEXT,
                        "Virtual workspace file exceeds maximum preview size (${WorkspaceServerSecurity.MAX_VIRTUAL_FILE_BYTES} bytes)"
                    ).addCorsHeaders(origin)
                }
            } else {
                // R3-15: 元数据不可用时不静默回退到无界读取；HEAD 直接返回 404，GET 仍强制向底层工具传递硬字节上限。
                if (session.method == Method.HEAD) {
                    return newFixedLengthResponse(
                        Response.Status.NOT_FOUND,
                        MIME_PLAINTEXT,
                        infoResult.error ?: "File not found"
                    ).addCorsHeaders(origin)
                }
            }

            val tool = AITool(
                name = "read_file_binary",
                parameters = listOf(
                    ToolParameter("path", fullPath),
                    ToolParameter("environment", workspaceEnv ?: ""),
                    ToolParameter("max_bytes", WorkspaceServerSecurity.MAX_VIRTUAL_FILE_BYTES.toString())
                )
            )

            AppLogger.d(TAG, "execute read_file_binary path=$fullPath env=$workspaceEnv max_bytes=${WorkspaceServerSecurity.MAX_VIRTUAL_FILE_BYTES}")
            val result = toolHandler.executeTool(tool)
            AppLogger.d(TAG, "result read_file_binary success=${result.success} error=${result.error}")

            if (!result.success || result.result !is BinaryFileContentData) {
                val errText = result.error.orEmpty()
                if (errText.contains("FILE_TOO_LARGE", ignoreCase = true) ||
                    errText.contains("exceeds maximum", ignoreCase = true)
                ) {
                    return newFixedLengthResponse(
                        Response.Status.PAYLOAD_TOO_LARGE,
                        MIME_PLAINTEXT,
                        errText.ifBlank { "Virtual workspace file exceeds maximum preview size" }
                    ).addCorsHeaders(origin)
                }
                return newFixedLengthResponse(
                    Response.Status.NOT_FOUND,
                    MIME_PLAINTEXT,
                    errText.ifBlank { "File not found" }
                ).addCorsHeaders(origin)
            }

            val data = result.result
            val base64Content = data.contentBase64
            // Base64 解码前二次校验估算长度，防止未支持 file_info 的极端后端返回超限正文。
            val estimatedBytes = (base64Content.length.toLong() * 3L) / 4L
            if (estimatedBytes > WorkspaceServerSecurity.MAX_VIRTUAL_FILE_BYTES) {
                return newFixedLengthResponse(
                    Response.Status.PAYLOAD_TOO_LARGE,
                    MIME_PLAINTEXT,
                    "Virtual workspace file exceeds maximum preview size"
                ).addCorsHeaders(origin)
            }
            val bytes = Base64.decode(base64Content, Base64.DEFAULT)

            if (mimeType == "text/html" && bytes.size.toLong() <= WorkspaceServerSecurity.MAX_HTML_INJECT_BYTES) {
                val htmlContent = String(bytes, Charsets.UTF_8)
                val injectedHtml = injectConsoleBootstrapIntoHtml(htmlContent, location.sessionToken)
                return newFixedLengthResponse(Response.Status.OK, mimeType, injectedHtml)
                    .apply { setGzipEncoding(false) }
                    .addCorsHeaders(origin)
            }

            val inputStream = ByteArrayInputStream(bytes)
            val response = newFixedLengthResponse(Response.Status.OK, mimeType, inputStream, bytes.size.toLong())
            response.setGzipEncoding(false)
            response.addHeader("Accept-Ranges", "none")
            response.addCorsHeaders(origin)
            response
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error serving workspace file via tool", e)
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Could not read file.").addCorsHeaders(origin)
        }
    }

    private fun serveFileFromDisk(
        session: IHTTPSession,
        uri: String,
        mimeType: String,
        location: WorkspaceLocation,
        origin: String?
    ): Response {
        val file = File(location.path, uri)

        if (!file.isFile || !isInRoot(file, location.path)) {
            AppLogger.w(TAG, "File not found or access denied: ${file.absolutePath}")
            return newFixedLengthResponse(
                Response.Status.NOT_FOUND,
                MIME_PLAINTEXT,
                "File not found"
            ).addCorsHeaders(origin)
        }

        return try {
            val fileLength = file.length()
            if (session.method == Method.HEAD) {
                val headResponse = newFixedLengthResponse(
                    Response.Status.OK,
                    mimeType,
                    ByteArrayInputStream(ByteArray(0)),
                    0L
                )
                headResponse.setGzipEncoding(false)
                headResponse.addHeader("Content-Length", fileLength.toString())
                headResponse.addHeader("Accept-Ranges", "bytes")
                return headResponse.addCorsHeaders(origin)
            }

            if (mimeType == "text/html" && fileLength <= WorkspaceServerSecurity.MAX_HTML_INJECT_BYTES) {
                val htmlContent = file.readText(Charsets.UTF_8)
                val injectedHtml = injectConsoleBootstrapIntoHtml(htmlContent, location.sessionToken)
                val htmlBytes = injectedHtml.toByteArray(Charsets.UTF_8)
                val response = newFixedLengthResponse(
                    Response.Status.OK,
                    mimeType,
                    ByteArrayInputStream(htmlBytes),
                    htmlBytes.size.toLong()
                )
                response.setGzipEncoding(false)
                return response.addCorsHeaders(origin)
            }

            when (val range = WorkspaceServerSecurity.parseByteRange(session.headers["range"], fileLength)) {
                WorkspaceServerSecurity.ByteRangeResult.Unsatisfiable -> {
                    val response = newFixedLengthResponse(
                        Response.Status.RANGE_NOT_SATISFIABLE,
                        MIME_PLAINTEXT,
                        "Requested range not satisfiable"
                    )
                    response.addHeader("Content-Range", "bytes */$fileLength")
                    response.addHeader("Accept-Ranges", "bytes")
                    response.addCorsHeaders(origin)
                }
                is WorkspaceServerSecurity.ByteRangeResult.Partial -> {
                    val stream = BoundedFileInputStream(file, range.start, range.length)
                    val response = newFixedLengthResponse(
                        Response.Status.PARTIAL_CONTENT,
                        mimeType,
                        stream,
                        range.length
                    )
                    response.setGzipEncoding(false)
                    response.addHeader("Content-Range", "bytes ${range.start}-${range.endInclusive}/$fileLength")
                    response.addHeader("Accept-Ranges", "bytes")
                    response.addCorsHeaders(origin)
                }
                WorkspaceServerSecurity.ByteRangeResult.Full -> {
                    // 使用有界文件流并显式关闭 NanoHTTPD 自动 GZIP，既避免大文件整份进堆，也规避 WebView GZIP Broken pipe。
                    val stream = BoundedFileInputStream(file, 0L, fileLength)
                    val response = newFixedLengthResponse(Response.Status.OK, mimeType, stream, fileLength)
                    response.setGzipEncoding(false)
                    response.addHeader("Accept-Ranges", "bytes")
                    response.addCorsHeaders(origin)
                }
            }
        } catch (ioe: IOException) {
            AppLogger.e(TAG, "Error streaming workspace file from disk", ioe)
            newFixedLengthResponse(
                Response.Status.INTERNAL_ERROR,
                MIME_PLAINTEXT,
                "Could not read file."
            ).addCorsHeaders(origin)
        }
    }

    private fun injectConsoleBootstrapIntoHtml(htmlContent: String, leaseToken: String): String {
        val escapedLease = leaseToken.replace("\\", "\\\\").replace("'", "\\'")
        val consoleBootstrapScript =
            """
            <script>
            (function() {
                if (window.__operitConsoleBootstrapInstalled) { return; }
                window.__operitConsoleBootstrapInstalled = true;
                var __kiyoriDocLease = '$escapedLease';
                var __kiyoriDocOrigin = window.location.origin;
                function __kiyoriIsSameWorkspaceOrigin(rawUrl) {
                    try {
                        var resolved = new URL(rawUrl, window.location.href);
                        return resolved.origin === __kiyoriDocOrigin;
                    } catch (e) {
                        return false;
                    }
                }
                if (typeof window.fetch === 'function') {
                    var __kiyoriOrigFetch = window.fetch.bind(window);
                    window.fetch = function(input, init) {
                        var targetUrl = typeof input === 'string' ? input : (input && input.url ? input.url : '');
                        if (targetUrl && __kiyoriIsSameWorkspaceOrigin(targetUrl)) {
                            var nextInit = Object.assign({}, init || {});
                            var headers = new Headers(nextInit.headers || (typeof input !== 'string' && input && input.headers ? input.headers : undefined));
                            if (!headers.has('X-Kiyori-Workspace-Token')) {
                                headers.set('X-Kiyori-Workspace-Token', __kiyoriDocLease);
                            }
                            nextInit.headers = headers;
                            return __kiyoriOrigFetch(input, nextInit);
                        }
                        return __kiyoriOrigFetch(input, init);
                    };
                }
                if (typeof window.XMLHttpRequest === 'function') {
                    var __kiyoriOrigXhrOpen = XMLHttpRequest.prototype.open;
                    var __kiyoriOrigXhrSend = XMLHttpRequest.prototype.send;
                    XMLHttpRequest.prototype.open = function(method, url) {
                        this.__kiyoriSameOrigin = typeof url === 'string' && __kiyoriIsSameWorkspaceOrigin(url);
                        return __kiyoriOrigXhrOpen.apply(this, arguments);
                    };
                    XMLHttpRequest.prototype.send = function() {
                        if (this.__kiyoriSameOrigin) {
                            try { this.setRequestHeader('X-Kiyori-Workspace-Token', __kiyoriDocLease); } catch (e) {}
                        }
                        return __kiyoriOrigXhrSend.apply(this, arguments);
                    };
                }
                var originalConsole = window.console || {};
                var levels = ['log', 'info', 'warn', 'error', 'debug'];
                var buffer = window.__operitEarlyConsoleBuffer = window.__operitEarlyConsoleBuffer || [];
                window.__operitConsoleReplayInProgress = false;
                window.__operitOriginalConsoleMethods = window.__operitOriginalConsoleMethods || {};

                levels.forEach(function(level) {
                    if (window.__operitOriginalConsoleMethods[level]) {
                        return;
                    }
                    var original = typeof originalConsole[level] === 'function'
                        ? originalConsole[level].bind(originalConsole)
                        : (typeof originalConsole.log === 'function'
                            ? originalConsole.log.bind(originalConsole)
                            : function() {});
                    window.__operitOriginalConsoleMethods[level] = original;
                    originalConsole[level] = function() {
                        if (!window.__operitConsoleReplayInProgress) {
                            buffer.push({
                                level: level,
                                args: Array.prototype.slice.call(arguments),
                                timestamp: Date.now()
                            });
                            if (buffer.length > 500) {
                                buffer.shift();
                            }
                        }
                        return original.apply(null, arguments);
                    };
                });

                window.addEventListener('error', function(event) {
                    if (window.__operitConsoleReplayInProgress) {
                        return;
                    }
                    buffer.push({
                        level: 'error',
                        args: [
                            event && event.message ? event.message : 'Script error',
                            event && event.filename ? event.filename : '',
                            event && typeof event.lineno === 'number' ? 'line ' + event.lineno : '',
                            event && typeof event.colno === 'number' ? 'col ' + event.colno : ''
                        ],
                        timestamp: Date.now()
                    });
                });

                window.addEventListener('unhandledrejection', function(event) {
                    if (window.__operitConsoleReplayInProgress) {
                        return;
                    }
                    buffer.push({
                        level: 'error',
                        args: ['Unhandled promise rejection', event ? event.reason : undefined],
                        timestamp: Date.now()
                    });
                });
            })();
            </script>
            """.trimIndent()

        // 不自动注入未固定版本的外部 CDN 调试脚本，仅保留无外联依赖的本地控制台采集引导。
        return injectHtmlAtHeadStart(htmlContent, consoleBootstrapScript)
    }

    private fun injectHtmlAtHeadStart(
        htmlContent: String,
        snippet: String
    ): String {
        val headRegex = Regex("<head\\b[^>]*>", RegexOption.IGNORE_CASE)
        val headMatch = headRegex.find(htmlContent)
        if (headMatch != null) {
            val insertIndex = headMatch.range.last + 1
            return htmlContent.substring(0, insertIndex) + snippet + htmlContent.substring(insertIndex)
        }

        val htmlRegex = Regex("<html\\b[^>]*>", RegexOption.IGNORE_CASE)
        val htmlMatch = htmlRegex.find(htmlContent)
        if (htmlMatch != null) {
            val insertIndex = htmlMatch.range.last + 1
            return htmlContent.substring(0, insertIndex) + "<head>$snippet</head>" + htmlContent.substring(insertIndex)
        }

        return snippet + htmlContent
    }

    private fun injectHtmlBeforeBodyEnd(
        htmlContent: String,
        snippet: String
    ): String {
        val bodyCloseRegex = Regex("</body>", RegexOption.IGNORE_CASE)
        val bodyCloseMatch = bodyCloseRegex.find(htmlContent)
        if (bodyCloseMatch != null) {
            val insertIndex = bodyCloseMatch.range.first
            return htmlContent.substring(0, insertIndex) + snippet + htmlContent.substring(insertIndex)
        }

        return htmlContent + snippet
    }

    private fun isInRoot(file: File, rootPath: String): Boolean {
        return try {
            val rootDir = File(rootPath)
            isFileWithinWorkspace(rootDir, file)
        } catch (e: IOException) {
            AppLogger.e(TAG, "Error checking file path: ${e.message}")
            false
        }
    }

    private fun handleApiRequest(
        session: IHTTPSession,
        location: WorkspaceLocation,
        origin: String?
    ): Response {
        val uri = session.uri
        return when {
            uri.startsWith("/api/proxy") -> {
                handleProxyRequest(session, origin)
            }
            uri.startsWith("/api/files") -> {
                val path = session.parameters["path"]?.firstOrNull() ?: ""
                listDirectory(path, location, origin)
            }
            else -> {
                newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "API endpoint not found").addCorsHeaders(origin)
            }
        }
    }

    private fun handleProxyRequest(session: IHTTPSession, origin: String?): Response {
        if (session.method == Method.OPTIONS) {
            return newFixedLengthResponse(Response.Status.NO_CONTENT, MIME_PLAINTEXT, "").addCorsHeaders(origin)
        }
        if (session.method.name !in WorkspaceServerSecurity.ALLOWED_PROXY_METHODS) {
            return newFixedLengthResponse(
                Response.Status.METHOD_NOT_ALLOWED,
                MIME_PLAINTEXT,
                "Method not allowed"
            ).addCorsHeaders(origin)
        }

        val targetUrl = session.parameters["url"]?.firstOrNull()?.trim().orEmpty()
        val initialValidation = WorkspaceServerSecurity.validateProxyTargetUrl(targetUrl)
        if (initialValidation is WorkspaceServerSecurity.ProxyTargetValidation.Rejected) {
            val status = Response.Status.lookup(initialValidation.statusCode) ?: Response.Status.BAD_REQUEST
            return newFixedLengthResponse(status, MIME_PLAINTEXT, initialValidation.reason).addCorsHeaders(origin)
        }

        val contentType = session.headers["content-type"]
        val hasBodyMethod = session.method != Method.GET && session.method != Method.HEAD
        val bodyBytes = if (hasBodyMethod) {
            when (val readResult = readProxyRequestBody(session)) {
                is ProxyBodyReadResult.Success -> readResult.bytes
                is ProxyBodyReadResult.Failure -> {
                    return newFixedLengthResponse(
                        readResult.status,
                        MIME_PLAINTEXT,
                        readResult.message
                    ).addCorsHeaders(origin)
                }
            }
        } else {
            ByteArray(0)
        }

        val initialAllowed = initialValidation as WorkspaceServerSecurity.ProxyTargetValidation.Allowed
        val initialOrigin = OutboundCredentialPolicy.parseOrigin(initialAllowed.uri)
        var currentUri = initialAllowed.uri
        var currentValidatedAddresses = initialAllowed.validatedAddresses
        var currentMethod = session.method.name
        var currentBodyBytes: ByteArray? = if (hasBodyMethod) bodyBytes else null
        var currentHeaders: Map<String, String> = session.headers.entries
            .filterNot { (name, _) -> name.lowercase(Locale.US) in WorkspaceServerSecurity.BLOCKED_PROXY_REQUEST_HEADERS }
            .associate { (k, v) -> k to v }

        try {
            var hop = 0
            while (true) {
                val requestBody = if (currentMethod == "GET" || currentMethod == "HEAD") {
                    null
                } else {
                    (currentBodyBytes ?: ByteArray(0)).toRequestBody(contentType?.toMediaTypeOrNull())
                }
                val requestBuilder = Request.Builder()
                    .url(currentUri.toString())
                    .method(currentMethod, requestBody)
                currentHeaders.forEach { (name, value) ->
                    requestBuilder.addHeader(name, value)
                }

                // R2-10 / R3-07: 验证出站路由不会经 HTTP/SOCKS 代理绕过目标 IP pinning，
                // 直连路径将预检验证过的 IP 直接绑定到 OkHttp 连接层 Dns，同时完整保留 Host/SNI/TLS 校验。
                val hopClient = try {
                    WorkspaceServerSecurity.buildPinnedHopClient(
                        baseClient = proxyClient,
                        targetUri = currentUri,
                        pinnedAddresses = currentValidatedAddresses
                    )
                } catch (blocked: com.kiyori.feature.chat.webview.workspace.WorkspaceProxyRouteBlockedException) {
                    val status = Response.Status.lookup(blocked.statusCode) ?: Response.Status.FORBIDDEN
                    return newFixedLengthResponse(
                        status,
                        MIME_PLAINTEXT,
                        blocked.message ?: "Blocked workspace proxy route"
                    ).addCorsHeaders(origin)
                }

                // 严格禁止无条件读取并附加普通 WebView CookieManager 中的用户站点登录态。
                val response = hopClient.newCall(requestBuilder.build()).execute()
                val code = response.code
                val locationHeader = response.header("Location")
                if (code in setOf(301, 302, 303, 307, 308) && !locationHeader.isNullOrBlank()) {
                    response.close()
                    if (hop >= WorkspaceServerSecurity.MAX_PROXY_REDIRECTS) {
                        return newFixedLengthResponse(
                            Response.Status.BAD_REQUEST,
                            MIME_PLAINTEXT,
                            "Too many redirects"
                        ).addCorsHeaders(origin)
                    }
                    val nextUri = runCatching { currentUri.resolve(locationHeader.trim()) }.getOrNull()
                        ?: return newFixedLengthResponse(
                            Response.Status.BAD_REQUEST,
                            MIME_PLAINTEXT,
                            "Invalid redirect location"
                        ).addCorsHeaders(origin)
                    val hopValidation = WorkspaceServerSecurity.validateProxyTargetUrl(nextUri.toString())
                    if (hopValidation is WorkspaceServerSecurity.ProxyTargetValidation.Rejected) {
                        val status = Response.Status.lookup(hopValidation.statusCode) ?: Response.Status.FORBIDDEN
                        return newFixedLengthResponse(status, MIME_PLAINTEXT, hopValidation.reason).addCorsHeaders(origin)
                    }
                    val nextAllowed = hopValidation as WorkspaceServerSecurity.ProxyTargetValidation.Allowed
                    val prevOrigin = OutboundCredentialPolicy.parseOrigin(currentUri)
                    val nextOrigin = OutboundCredentialPolicy.parseOrigin(nextAllowed.uri)
                    val hasCredentials = OutboundCredentialPolicy.hasSensitiveCredentials(currentHeaders)

                    // R2-11: 禁止携带凭据的请求从 HTTPS 降级重定向到明文 HTTP；跨源重定向剥离所有敏感凭据头，
                    // 并阻止跨源 307/308 重放携带原始请求体的敏感提交。
                    if (hasCredentials && OutboundCredentialPolicy.isSchemeDowngrade(prevOrigin, nextOrigin)) {
                        return newFixedLengthResponse(
                            Response.Status.FORBIDDEN,
                            MIME_PLAINTEXT,
                            "Blocked HTTPS to HTTP redirect downgrade for authenticated proxy request"
                        ).addCorsHeaders(origin)
                    }
                    val crossOrigin = !OutboundCredentialPolicy.isSameOrigin(initialOrigin, nextOrigin) ||
                        !OutboundCredentialPolicy.isSameOrigin(prevOrigin, nextOrigin)
                    if (crossOrigin) {
                        currentHeaders = OutboundCredentialPolicy.filterHeadersForTarget(
                            sourceOrigin = initialOrigin,
                            targetUrl = nextAllowed.uri.toString(),
                            headers = currentHeaders
                        )
                        if (code in setOf(307, 308) && currentBodyBytes != null && currentBodyBytes.isNotEmpty() && hasCredentials) {
                            return newFixedLengthResponse(
                                Response.Status.FORBIDDEN,
                                MIME_PLAINTEXT,
                                "Blocked cross-origin 307/308 redirect preserving authenticated request body"
                            ).addCorsHeaders(origin)
                        }
                    }

                    currentUri = nextAllowed.uri
                    currentValidatedAddresses = nextAllowed.validatedAddresses
                    if (code == 303 || ((code == 301 || code == 302) && currentMethod == "POST")) {
                        currentMethod = "GET"
                        currentBodyBytes = null
                    }
                    hop++
                    continue
                }

                val status = Response.Status.lookup(code) ?: Response.Status.OK
                val body = response.body
                val mimeType = body.contentType()?.toString() ?: "application/octet-stream"
                val responseStream = body.byteStream().let { stream ->
                    ResponseBodyInputStream(response, stream)
                }
                val contentLength = body.contentLength()
                val nanoResponse = if (contentLength >= 0) {
                    newFixedLengthResponse(status, mimeType, responseStream, contentLength)
                } else {
                    newChunkedResponse(status, mimeType, responseStream)
                }
                nanoResponse.setGzipEncoding(false)

                response.headers.forEach { (name, value) ->
                    val lower = name.lowercase(Locale.US)
                    if (lower in WorkspaceServerSecurity.BLOCKED_PROXY_RESPONSE_HEADERS) return@forEach
                    nanoResponse.addHeader(name, value)
                }
                return nanoResponse.addCorsHeaders(origin)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Proxy request failed", e)
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Proxy request failed").addCorsHeaders(origin)
        }
    }

    private sealed class ProxyBodyReadResult {
        data class Success(val bytes: ByteArray) : ProxyBodyReadResult()
        data class Failure(val status: Response.Status, val message: String) : ProxyBodyReadResult()
    }

    private fun readProxyRequestBody(session: IHTTPSession): ProxyBodyReadResult {
        return try {
            val contentLength = ExternalChatRequestBodyReader.parseContentLengthHeader(session.headers["content-length"])
            if (contentLength == null) {
                val transferEncoding = session.headers["transfer-encoding"]
                if (!transferEncoding.isNullOrBlank()) {
                    return ProxyBodyReadResult.Failure(
                        Response.Status.LENGTH_REQUIRED,
                        "Content-Length header is required"
                    )
                }
                return ProxyBodyReadResult.Success(ByteArray(0))
            }
            // 直接按真实字节流读取，严禁将 NanoHTTPD 的 postData 原始正文当作本机文件路径读取，且失败时不吞错发送空正文。
            val bytes = ExternalChatRequestBodyReader.readBytes(
                inputStream = session.inputStream,
                contentLength = contentLength,
                maxBytes = ExternalChatRequestBodyReader.DEFAULT_MAX_PROXY_BODY_BYTES
            )
            ProxyBodyReadResult.Success(bytes)
        } catch (e: PayloadTooLargeException) {
            ProxyBodyReadResult.Failure(Response.Status.PAYLOAD_TOO_LARGE, e.message ?: "Payload too large")
        } catch (e: InvalidContentLengthException) {
            ProxyBodyReadResult.Failure(Response.Status.BAD_REQUEST, e.message ?: "Invalid Content-Length")
        } catch (e: EOFException) {
            ProxyBodyReadResult.Failure(Response.Status.BAD_REQUEST, "Incomplete request body")
        } catch (e: IOException) {
            AppLogger.e(TAG, "Failed to read proxy request body", e)
            ProxyBodyReadResult.Failure(Response.Status.BAD_REQUEST, "Failed to read request body")
        }
    }

    private fun listDirectory(
        relativePath: String,
        location: WorkspaceLocation,
        origin: String?
    ): Response {
        val (rootPath, workspaceEnv, _) = location
        try {
            val toolHandler = AIToolHandler.getInstance(context)

            val requestedPath = if (type == ServerType.WORKSPACE && !workspaceEnv.isNullOrBlank()) {
                if (!isSafeRelativeWebPath(relativePath)) {
                    return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Access denied").addCorsHeaders(origin)
                }
                joinVirtualRoot(rootPath, relativePath)
            } else {
                // Security check: ensure the path is within our root directory
                val requestedDir = File(rootPath, relativePath).canonicalFile
                if (!isFileWithinWorkspace(File(rootPath), requestedDir)) {
                    return newFixedLengthResponse(Response.Status.FORBIDDEN, MIME_PLAINTEXT, "Access denied").addCorsHeaders(origin)
                }
                requestedDir.absolutePath
            }

            val params = mutableListOf(ToolParameter("path", requestedPath))
            if (type == ServerType.WORKSPACE && !workspaceEnv.isNullOrBlank()) {
                params.add(ToolParameter("environment", workspaceEnv))
            }

            val tool = AITool(
                name = "list_files",
                parameters = params
            )

            val result = toolHandler.executeTool(tool)

            if (result.success && result.result is DirectoryListingData) {
                val directoryListing = result.result
                val apiEntries = directoryListing.entries.map { FileApiEntry(it.name, it.isDirectory) }
                val jsonResult = Json.encodeToString(apiEntries)
                return newFixedLengthResponse(Response.Status.OK, "application/json", jsonResult)
                    .apply { setGzipEncoding(false) }
                    .addCorsHeaders(origin)
            } else {
                return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, result.error ?: "Failed to list files").addCorsHeaders(origin)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error listing directory", e)
            return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Error: ${e.message}").addCorsHeaders(origin)
        }
    }

    private fun Response.applyNoStore(): Response {
        this.addHeader("Cache-Control", "no-store")
        this.addHeader("X-Content-Type-Options", "nosniff")
        return this
    }

    private fun Response.addCorsHeaders(origin: String? = null): Response {
        this.addHeader("X-Content-Type-Options", "nosniff")
        if (!origin.isNullOrBlank() && WorkspaceServerSecurity.isTrustedWorkspaceOrigin(origin, port)) {
            this.addHeader("Access-Control-Allow-Origin", origin)
            this.addHeader("Access-Control-Allow-Methods", "GET, POST, PUT, PATCH, DELETE, OPTIONS, HEAD")
            this.addHeader(
                "Access-Control-Allow-Headers",
                "X-Requested-With, Content-Type, Authorization, Origin, Accept, $HEADER_WORKSPACE_TOKEN"
            )
            this.addHeader("Access-Control-Max-Age", "3600")
            this.addHeader("Access-Control-Allow-Credentials", "true")
            this.addHeader("Vary", "Origin")
        }
        return this
    }

    private class ResponseBodyInputStream(
        private val response: okhttp3.Response,
        inputStream: InputStream
    ) : FilterInputStream(inputStream) {
        override fun close() {
            try {
                super.close()
            } finally {
                response.close()
            }
        }
    }
    
    /**
     * 根据文件路径获取MIME类型
     */
    private fun getCustomMimeType(uri: String): String {
        return workspaceMimeTypeForPath(uri)
    }
}
