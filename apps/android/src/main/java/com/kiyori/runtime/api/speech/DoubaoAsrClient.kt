package com.kiyori.runtime.api.speech

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

/** 每个任务固定账号 Cookie；未登录时保留显式游客入口，已有登录失效不能降为游客。 */
internal class DoubaoAsrClient(
    private val client: OkHttpClient,
    private val homepage: String = "https://www.doubao.com/chat/",
    private val gateway: String = "https://frontier-audio-web-ws.doubao.com/api/v2/sami/voicegenie",
    private val stageTimeoutMillis: Long = 15_000,
    private val cookieProvider: suspend () -> String? = { null },
) {
    companion object {
        // 公开网页应用标识，并非账号密钥；来源与 MIT 许可见专项。
        const val APP_KEY = "GOqQpfo1fO7slHv8"
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/155.0.0.0 Safari/537.36"
        private const val SESSION_CACHE_TTL_MS = 30L * 60L * 1000L

        private fun cookieFingerprint(cookie: String?): String {
            if (cookie == null) return "__guest__"
            val digest = MessageDigest.getInstance("SHA-256").digest(cookie.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        internal fun guestParameters(html: String, requireAccount: Boolean = false): Map<String, String> {
            val marker = Regex("window\\._ROUTER_DATA\\s*=\\s*").find(html)
                ?: error("豆包首页结构已变化，无法初始化游客会话")
            val layout = JSONObject(html.substring(marker.range.last + 1)).getJSONObject("loaderData")
                .getJSONObject("chat_layout").getJSONObject("chat_layout")
            if (requireAccount) {
                val account = layout.optJSONObject("accountInfo")?.optJSONObject("data")
                check(account != null && !account.optBoolean("is_visitor_account", true) && account.optLong("user_id", 0) > 0) {
                    "豆包账号已失效，请在设置 → 我的账号重新登录"
                }
            }
            val device = layout.getJSONObject("launchCore").get("web_id").toString()
            val version = layout.get("pc_version").toString()
            val aid = layout.get("aid").toString()
            require(device.matches(Regex("[0-9]{1,32}")) && device.any { it != '0' }) { "豆包游客标识无效" }
            require(version.length in 1..80 && aid.matches(Regex("[0-9]{1,20}"))) { "豆包前端版本数据无效" }
            return mapOf("api_app_key" to APP_KEY, "namespace" to "VoiceGenie", "version_code" to "20800",
                "language" to "zh", "device_platform" to "web", "pkg_type" to "release_version",
                "pc_version" to version, "doubao_pc_version" to version, "region" to "CN", "sys_region" to "CN",
                "samantha_web" to "1", "use-olympus-account" to "1", "doubao_device_platform" to "web",
                "aid" to aid, "real_aid" to aid, "device_id" to device, "web_platform" to "browser")
        }
    }

    suspend fun transcribe(file: File, onProgress: (Float) -> Unit): String {
        val size = SpeechPcmAudio.validate(file)
        return transcribeStream(flow {
            file.inputStream().use { input ->
                val buffer = ByteArray(3200)
                var sent = 0L
                val started = System.nanoTime()
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    emit(buffer.copyOf(count))
                    sent += count
                    onProgress(sent.toFloat() / size)
                    // 网页协议按实时音频消费；文件不盲目加速，避免服务提前结束或丢帧。
                    val remaining = sent * 1000 / SpeechPcmAudio.BYTES_PER_SECOND - (System.nanoTime() - started) / 1_000_000
                    if (remaining > 0) delay(remaining)
                }
            }
        })
    }

    private data class CachedSessionParams(
        val cookieKey: String,
        val params: Map<String, String>,
        val cachedAtMs: Long,
    )

    private val sessionCacheLock = Any()
    @Volatile
    private var cachedSessionParams: CachedSessionParams? = null

    private fun readCachedParams(cookieKey: String): Map<String, String>? = synchronized(sessionCacheLock) {
        val entry = cachedSessionParams ?: return@synchronized null
        if (entry.cookieKey != cookieKey) return@synchronized null
        if (System.currentTimeMillis() - entry.cachedAtMs > SESSION_CACHE_TTL_MS) {
            cachedSessionParams = null
            return@synchronized null
        }
        entry.params
    }

    private fun writeCachedParams(cookieKey: String, params: Map<String, String>) = synchronized(sessionCacheLock) {
        cachedSessionParams = CachedSessionParams(cookieKey, params, System.currentTimeMillis())
    }

    private fun invalidateCachedParams(cookieKey: String) = synchronized(sessionCacheLock) {
        if (cachedSessionParams?.cookieKey == cookieKey) {
            cachedSessionParams = null
        }
    }

    suspend fun transcribeStream(audio: Flow<ByteArray>, onPartial: (String) -> Unit = {}): String {
        val cookie = cookieProvider()
        val cookieKey = cookieFingerprint(cookie)
        // 复用同 Cookie 指纹的 30 分钟会话参数缓存，跳过每轮重复抓取最高 10 MiB 豆包首页 HTML 的冷启动耗时；
        // 登录态切换或连接建立前失败时自动失效，绝不静默降级为游客。
        val sessionParams = readCachedParams(cookieKey) ?: run {
            val html = withTimeout(stageTimeoutMillis) {
                SpeechHttpTranscription.readText(client, Request.Builder().url(homepage)
                    .apply { cookie?.let { header("Cookie", it) } }
                    .header("User-Agent", USER_AGENT).header("Accept-Language", "zh-CN,zh;q=0.9").build(), maxBytes = 10L * 1024 * 1024)
            }
            guestParameters(html, requireAccount = cookie != null).also { parsed ->
                writeCachedParams(cookieKey, parsed)
            }
        }
        val url = gateway.toHttpUrl().newBuilder().apply {
            sessionParams.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        val incoming = Channel<JSONObject>(64)
        val socket = client.newWebSocket(Request.Builder().url(url).header("Origin", "https://www.doubao.com")
            .apply { cookie?.let { header("Cookie", it) } }
            .header("User-Agent", USER_AGENT).build(), object : WebSocketListener() {
            private fun deliver(parse: () -> JSONObject) {
                try {
                    if (!incoming.trySend(parse()).isSuccess) {
                        incoming.close(IOException("语音响应队列已满或任务已取消"))
                    }
                } catch (error: Exception) {
                    incoming.close(IOException("豆包语音响应格式无效"))
                }
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = deliver {
                DoubaoAsrProtocol.response(bytes.toByteArray())
            }
            override fun onMessage(webSocket: WebSocket, text: String) = deliver {
                require(text.toByteArray(Charsets.UTF_8).size <= SpeechPcmAudio.MAX_RESPONSE_BYTES)
                JSONObject(text)
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                incoming.close(IOException("豆包在会话完成前关闭连接（$code）"))
                webSocket.close(code, null)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                incoming.close(IOException("豆包语音连接中断，请检查网络"))
            }
        })
        var taskId = ""
        var sessionStarted = false
        var sessionFinished = false
        val finals = StringBuilder()
        fun send(event: String, payload: JSONObject = JSONObject(), audio: ByteArray? = null, sequence: Int? = null) {
            check(socket.send(DoubaoAsrProtocol.request(event, APP_KEY, taskId, payload, audio, sequence).toByteString())) {
                "豆包语音连接不可写"
            }
        }
        fun process(response: JSONObject): String {
            val event = response.getString("event")
            if (response.has("task_id") && taskId.isNotEmpty()) check(response.getString("task_id") == taskId) {
                "豆包返回了不匹配的语音任务"
            }
            if (response.has("status_code") && !response.isNull("status_code")) {
                check(response.get("status_code") is Number && response.getLong("status_code") == 20_000_000L) {
                    "豆包拒绝语音任务（${response.optLong("status_code", -1)}）"
                }
            }
            check(event != "TaskFailed" && event != "SessionFailed") { "豆包语音任务失败" }
            if (event == "ASRResponse") {
                val raw = response.opt("payload") ?: "{}"
                val payload = if (raw is JSONObject) raw else JSONObject(raw.toString())
                val results = payload.optJSONArray("results")
                check(!payload.has("results") || results != null) { "豆包识别结果格式无效" }
                if (results != null) {
                    var interimPreview: String? = null
                    repeat(results.length()) { index ->
                        val result = results.getJSONObject(index)
                        val isInterim = result.opt("is_interim")
                        if (isInterim == false) {
                            val text = result.get("text")
                            check(text is String) { "豆包最终文字格式无效" }
                            check(finals.length + text.length <= 250_000) { "转写文字超过大小上限" }
                            finals.append(text)
                            interimPreview = finals.toString()
                        } else if (isInterim == true) {
                            val partial = result.opt("text") as? String
                            if (!partial.isNullOrBlank()) {
                                interimPreview = if (finals.isEmpty()) partial else finals.toString() + partial
                            }
                        }
                    }
                    interimPreview?.takeIf(String::isNotBlank)?.let(onPartial)
                }
            }
            return event
        }
        suspend fun waitFor(event: String): JSONObject = withTimeout(stageTimeoutMillis) {
            while (true) {
                val next = incoming.receive()
                val observed = process(next)
                if (observed == event) return@withTimeout next
                check(observed !in setOf("ASREnded", "SessionFinished", "TaskFinished")) { "豆包提前结束语音会话" }
            }
            @Suppress("UNREACHABLE_CODE") JSONObject()
        }
        try {
            send("StartTask")
            taskId = waitFor("TaskStarted").getString("task_id")
            check(taskId.isNotBlank()) { "豆包未返回任务标识" }
            send("StartSession", JSONObject().put("business", 1).put("request_type", 3).put("asr",
                JSONObject().put("audio_info", JSONObject().put("channel", 1).put("format", "pcm").put("sample_rate", 16000))))
            waitFor("SessionStarted")
            sessionStarted = true
            var sequence = 0
            var sent = 0L
            audio.collect { chunk ->
                require(chunk.isNotEmpty() && chunk.size % 2 == 0 && chunk.size <= 6400) { "实时 PCM 音频帧无效" }
                sent += chunk.size
                require(sent <= SpeechPcmAudio.MAX_BYTES) { "录音超过 25 MiB PCM 上限" }
                while (true) {
                    val next = incoming.tryReceive()
                    if (next.isClosed) throw IOException("豆包语音连接提前结束")
                    val response = next.getOrNull() ?: break
                    val event = process(response)
                    check(event !in setOf("ASREnded", "SessionFinished", "TaskFinished")) { "豆包提前结束语音会话" }
                }
                // 慢网络必须显式失败；不能无限堆积 PCM、丢帧或悄悄截断。
                check(socket.queueSize() <= 256 * 1024) { "网络发送过慢，请检查网络后重新录音" }
                send("TaskRequest", audio = chunk, sequence = ++sequence)
            }
            check(sent > 0) { "没有录制到音频" }
            send("EndASR")
            waitFor("ASREnded")
            send("FinishSession")
            waitFor("SessionFinished")
            sessionFinished = true
            check(finals.isNotBlank()) { "豆包会话已结束，但没有最终识别文字" }
            return finals.toString()
        } finally {
            if (!sessionStarted) {
                invalidateCachedParams(cookieKey)
            }
            if (sessionStarted && !sessionFinished) {
                socket.send(DoubaoAsrProtocol.request("CancelSession", APP_KEY, taskId).toByteString())
            }
            incoming.cancel()
            if (sessionFinished) socket.close(1000, null) else socket.cancel()
        }
    }
}
