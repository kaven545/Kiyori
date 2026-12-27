package com.kiyori.runtime.api.voice.relay

import android.content.Context
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.api.voice.OfficialTtsPresets
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本地回环（127.0.0.1）HTTP TTS 中转服务：
 * 为外部软件（如其他阅读器、Legado HTTP 朗读源、OpenAI TTS 客户端、脚本与浏览器插件）
 * 提供零配置或令牌保护的统一 TTS 中转接口。
 *
 * 支持端点：
 * - `GET /health`：健康检查与活动配置信息
 * - `GET /v1/voices` 或 `GET /voices`：列出所有 Kiyori 语音配置
 * - `GET /tts?text=...&rate=...&pitch=...&profile=...&format=wav|mp3`
 * - `POST /tts`：JSON `{text, rate, pitch, profile, format}`
 * - `POST /v1/audio/speech`：OpenAI 兼容 `{model, input, voice, speed, response_format}`
 */
object KiyoriHttpTtsRelayServer {
    private const val TAG = "KiyoriHttpTtsRelayServer"
    private const val MAX_REQUEST_BODY_BYTES = 256 * 1024
    private const val SOCKET_TIMEOUT_MS = 120_000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = AtomicBoolean(false)
    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var acceptJob: Job? = null
    @Volatile
    private var boundPort: Int = KiyoriTtsRelayConfig.DEFAULT_HTTP_PORT
    @Volatile
    private var activeToken: String = ""

    val isRunning: Boolean
        get() = running.get()

    val currentPort: Int
        get() = boundPort

    @Synchronized
    fun start(context: Context, port: Int, accessToken: String = ""): Result<Int> {
        val safePort = port.coerceIn(
            KiyoriTtsRelayConfig.MIN_HTTP_PORT,
            KiyoriTtsRelayConfig.MAX_HTTP_PORT,
        )
        if (running.get() && boundPort == safePort && activeToken == accessToken.trim()) {
            return Result.success(safePort)
        }
        stop()
        val appContext = context.applicationContext
        return runCatching {
            val socket = ServerSocket(safePort, 32, InetAddress.getByName("127.0.0.1"))
            serverSocket = socket
            boundPort = socket.localPort
            activeToken = accessToken.trim()
            running.set(true)
            KiyoriTtsRelayEngine.updateHttpServerState(true, boundPort, null)
            acceptJob = scope.launch {
                acceptLoop(appContext, socket)
            }
            KiyoriLogger.i(TAG, "HTTP TTS Relay listening on 127.0.0.1:$boundPort")
            boundPort
        }.onFailure { error ->
            running.set(false)
            runCatching { serverSocket?.close() }
            serverSocket = null
            val msg = "启动本地 HTTP 中转失败（端口 $safePort）：${KiyoriTtsRelayEngine.sanitizeError(error)}"
            KiyoriTtsRelayEngine.updateHttpServerState(false, safePort, msg)
            KiyoriLogger.w(TAG, msg)
        }
    }

    @Synchronized
    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        KiyoriTtsRelayEngine.updateHttpServerState(false, boundPort, null)
    }

    private suspend fun acceptLoop(context: Context, socket: ServerSocket) {
        while (running.get() && !socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: Exception) {
                break
            }
            scope.launch {
                handleClient(context, client)
            }
        }
        if (running.compareAndSet(true, false)) {
            KiyoriTtsRelayEngine.updateHttpServerState(false, boundPort, null)
        }
    }

    private suspend fun handleClient(context: Context, client: Socket) {
        client.use { socket ->
            socket.soTimeout = SOCKET_TIMEOUT_MS
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            val request = readHttpRequest(input) ?: return

            if (request.method.equals("OPTIONS", ignoreCase = true)) {
                writeResponse(output, 204, "No Content", "text/plain", ByteArray(0))
                return
            }

            val path = request.path.substringBefore('?')
            val queryParams = parseQuery(request.path.substringAfter('?', ""))

            if (path != "/health" && activeToken.isNotEmpty()) {
                val bearer = request.headers["authorization"]
                    ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }
                    ?.substring(7)?.trim()
                val queryToken = queryParams["token"]?.trim()
                if (bearer != activeToken && queryToken != activeToken) {
                    writeJsonError(output, 401, "Unauthorized: invalid or missing token")
                    return
                }
            }

            when {
                path == "/health" -> handleHealth(context, output)
                path == "/v1/voices" || path == "/voices" -> handleVoices(context, output)
                path == "/tts" && request.method.equals("GET", ignoreCase = true) -> {
                    handleSynthesize(
                        context = context,
                        output = output,
                        text = queryParams["text"].orEmpty(),
                        profileHint = queryParams["profile"]?.takeIf { it.isNotBlank() } ?: queryParams["voice"],
                        rate = queryParams["rate"]?.toFloatOrNull() ?: queryParams["speed"]?.toFloatOrNull(),
                        pitch = queryParams["pitch"]?.toFloatOrNull(),
                        format = queryParams["format"] ?: queryParams["response_format"],
                    )
                }
                path == "/tts" && request.method.equals("POST", ignoreCase = true) -> {
                    val body = runCatching { JSONObject(request.body.toString(Charsets.UTF_8)) }.getOrNull()
                    if (body == null) {
                        writeJsonError(output, 400, "Invalid JSON body")
                        return
                    }
                    handleSynthesize(
                        context = context,
                        output = output,
                        text = body.optString("text").ifBlank { body.optString("input") },
                        profileHint = body.optString("profile").ifBlank { body.optString("voice") }.ifBlank { null },
                        rate = body.optDouble("rate", Double.NaN).takeIf { !it.isNaN() }?.toFloat()
                            ?: body.optDouble("speed", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                        pitch = body.optDouble("pitch", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                        format = body.optString("format").ifBlank { body.optString("response_format") }.ifBlank { null },
                    )
                }
                path == "/v1/audio/speech" && request.method.equals("POST", ignoreCase = true) -> {
                    val body = runCatching { JSONObject(request.body.toString(Charsets.UTF_8)) }.getOrNull()
                    if (body == null) {
                        writeJsonError(output, 400, "Invalid JSON body")
                        return
                    }
                    handleSynthesize(
                        context = context,
                        output = output,
                        text = body.optString("input").ifBlank { body.optString("text") },
                        profileHint = body.optString("voice").ifBlank { body.optString("profile") }.ifBlank { null },
                        rate = body.optDouble("speed", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                        pitch = body.optDouble("pitch", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                        format = body.optString("response_format").ifBlank { null },
                    )
                }
                else -> writeJsonError(output, 404, "Not Found: $path")
            }
        }
    }

    private suspend fun handleHealth(context: Context, output: OutputStream) {
        val snapshot = runCatching { SpeechServiceProfilesPreferences(context).ttsProfilesSnapshotFlow.first() }.getOrNull()
        val payload = JSONObject().apply {
            put("status", "ok")
            put("engine", "Kiyori TTS Relay")
            put("port", boundPort)
            put("activeProfile", snapshot?.current?.name.orEmpty())
            put("profileCount", snapshot?.profiles?.size ?: 0)
        }
        writeJson(output, 200, payload.toString())
    }

    private suspend fun handleVoices(context: Context, output: OutputStream) {
        val snapshot = SpeechServiceProfilesPreferences(context).ttsProfilesSnapshotFlow.first()
        val arr = JSONArray()
        snapshot.profiles.forEach { profile ->
            arr.put(
                JSONObject().apply {
                    put("id", profile.id)
                    put("name", profile.name)
                    put("engine", OfficialTtsPresets.title(profile.serviceType))
                    put("voiceId", profile.httpConfig.voiceId)
                    put("isCurrent", profile.id == snapshot.current.id)
                },
            )
        }
        val payload = JSONObject().apply {
            put("current", snapshot.current.id)
            put("voices", arr)
        }
        writeJson(output, 200, payload.toString())
    }

    private suspend fun handleSynthesize(
        context: Context,
        output: OutputStream,
        text: String,
        profileHint: String?,
        rate: Float?,
        pitch: Float?,
        format: String?,
    ) {
        if (text.isBlank()) {
            writeJsonError(output, 400, "Missing required text/input parameter")
            return
        }
        val normalizedRate = rate?.let { raw ->
            // Legado HTTP TTS 语速常用 5..50（10 = 1.0x），也兼容 0.5..2.5 倍率
            if (raw > 4f) ((raw + 5f) / 15f).coerceIn(0.4f, 3.0f) else raw.coerceIn(0.4f, 3.0f)
        }
        val relayConfig = KiyoriTtsRelayPreferences(context).getConfig()
        val wantMp3 = (format?.lowercase(Locale.ROOT) ?: relayConfig.defaultFormat) == "mp3"
        val tempFile = File(context.cacheDir, "http-tts-${UUID.randomUUID()}.${if (wantMp3) "mp3" else "audio"}")
        try {
            val result = KiyoriTtsRelayEngine.synthesizeToAudioFile(
                context = context,
                rawText = text,
                source = TtsRelaySource.HTTP_RELAY,
                profileHint = profileHint,
                rateOverride = normalizedRate,
                pitchOverride = pitch,
                outputFile = tempFile,
                preferMp3 = wantMp3,
                rejectSimpleTtsRecursion = true,
            )
            val bytes = result.file.readBytes()
            writeResponse(output, 200, "OK", result.mimeType, bytes)
        } catch (error: Exception) {
            writeJsonError(output, 500, KiyoriTtsRelayEngine.sanitizeError(error))
        } finally {
            tempFile.delete()
        }
    }

    fun buildGetUrlTemplate(port: Int, token: String = "", format: String = "wav"): String {
        val base = "http://127.0.0.1:$port/tts?text={{java.encodeURI(speakText)}}&rate={{speakSpeed}}&format=$format"
        return if (token.isNotBlank()) "$base&token=${token.trim()}" else base
    }

    fun buildOpenAiBaseUrl(port: Int): String = "http://127.0.0.1:$port/v1/audio/speech"

    /** 生成可直接导入 Legado / 其他兼容阅读软件的 HTTP TTS JSON。 */
    fun buildLegadoHttpTtsJson(
        name: String,
        port: Int,
        token: String = "",
        format: String = "wav",
    ): String {
        val headerObj = if (token.isNotBlank()) {
            JSONObject().put("Authorization", "Bearer ${token.trim()}").toString()
        } else {
            ""
        }
        val url = "http://127.0.0.1:$port/tts?text={{java.encodeURI(speakText)}}&rate={{speakSpeed}}&format=$format"
        val item = JSONObject().apply {
            put("id", 18765001L)
            put("name", name.ifBlank { "Kiyori TTS 中转器" })
            put("url", url)
            put("contentType", if (format == "mp3") "audio/mpeg" else "audio/wav")
            put("concurrentRate", "3")
            put("header", headerObj)
        }
        return JSONArray().put(item).toString(2)
    }

    private data class RawHttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private fun readHttpRequest(input: BufferedInputStream): RawHttpRequest? {
        val headerBytes = ByteArrayOutputStream()
        var state = 0
        var total = 0
        while (total < 32 * 1024) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.write(b)
            total++
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> 4
                b == '\r'.code -> 1
                else -> 0
            }
            if (state == 4) break
        }
        val headerText = headerBytes.toString("ISO-8859-1")
        val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val requestLine = lines.first().split(" ")
        if (requestLine.size < 2) return null
        val method = requestLine[0].trim()
        val path = requestLine[1].trim()
        val headers = linkedMapOf<String, String>()
        lines.drop(1).forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase(Locale.ROOT)] =
                    line.substring(idx + 1).trim()
            }
        }
        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_REQUEST_BODY_BYTES) ?: 0
        val body = if (contentLength > 0) {
            val buf = ByteArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val n = input.read(buf, read, contentLength - read)
                if (n <= 0) break
                read += n
            }
            if (read == contentLength) buf else buf.copyOf(read)
        } else {
            ByteArray(0)
        }
        return RawHttpRequest(method, path, headers, body)
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        query.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            val key = runCatching {
                URLDecoder.decode(if (idx >= 0) pair.substring(0, idx) else pair, "UTF-8")
            }.getOrDefault(pair)
            val value = if (idx >= 0) {
                runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault("")
            } else {
                ""
            }
            result[key] = value
        }
        return result
    }

    private fun writeJson(output: OutputStream, status: Int, json: String) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        writeResponse(output, status, reason, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
    }

    private fun writeJsonError(output: OutputStream, status: Int, message: String) {
        val json = JSONObject().put("error", JSONObject().put("message", message)).toString()
        writeJson(output, status, json)
    }

    private fun writeResponse(
        output: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        body: ByteArray,
    ) {
        val header = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Access-Control-Allow-Headers: Authorization, Content-Type\r\n")
            append("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        if (body.isNotEmpty()) {
            output.write(body)
        }
        output.flush()
    }
}
