package com.kiyori.runtime.api.voice

import android.content.Context
import java.util.Base64
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.TtsHttpConfig
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/** 官方协议适配；合成与播放复用同一实现，不经公共代理、不自动重试计费请求。 */
internal class OfficialVoiceProvider(
    private val context: Context,
    private val type: VoiceServiceType,
    private var config: TtsHttpConfig,
) : VoiceService, QueuedSpeechService {
    init {
        // 旧硅基流动配置没有 URL，短音色 ID 由旧 provider 自动加模型前缀；保留同一显式模型/音色。
        if (type == VoiceServiceType.SILICONFLOW_TTS) {
            val base = OfficialTtsPresets.config(type)
            val model = config.modelName.ifBlank { base.modelName }
            val voice = config.voiceId.ifBlank { "charles" }
            config = config.copy(urlTemplate = config.urlTemplate.ifBlank { base.urlTemplate }, modelName = model,
                voiceId = if (':' in voice) voice else "$model:$voice")
        }
    }
    private val client = OkHttpClient.Builder().applyKiyoriNetworkProxy(KiyoriNetworkModule.AI_SERVICES)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS).build()
    private val files = java.util.concurrent.ConcurrentHashMap.newKeySet<File>()
    private val queue = QueuedTtsPlayback(context) { request ->
        val file = File(context.cacheDir, "official-tts-${UUID.randomUUID()}.audio")
        files.add(file)
        try {
            val preferences = com.ai.assistance.operit.data.preferences.SpeechServicesPreferences(context)
            synthesizeToFile(request.text, file, request.rate ?: preferences.ttsSpeechRateFlow.first(), request.pitch ?: preferences.ttsPitchFlow.first())
            QueuedTtsPlayback.Audio(file, onClose = { files.remove(file); file.delete() })
        } catch (error: Throwable) { files.remove(file); file.delete(); throw error }
    }
    override var isInitialized = false
        private set
    override val isSpeaking get() = queue.isSpeaking
    override val hasPendingPlayback get() = queue.hasPendingOrPlaying
    override val speakingStateFlow: Flow<Boolean> get() = queue.speakingStateFlow
    override suspend fun initialize(): Boolean {
        OfficialTtsPresets.validate(type, config)?.let { error(it) }
        val url = config.urlTemplate.replaceFirst("wss://", "https://").toHttpUrl()
        require((url.isHttps || type == VoiceServiceType.OPENAI_TTS) && url.username.isEmpty() && url.password.isEmpty()) { "官方平台必须使用 HTTPS / WSS 地址" }
        isInitialized = true
        return true
    }
    override suspend fun speak(text: String, interrupt: Boolean, rate: Float?, pitch: Float?, extraParams: Map<String, String>) =
        queue.speak(text, interrupt, rate, pitch, extraParams)
    override suspend fun enqueueSentence(text: String, rate: Float?, interrupt: Boolean, extraParams: Map<String, String>): Deferred<Boolean> =
        queue.enqueue(text, interrupt, rate, null, extraParams)
    override suspend fun stop() = queue.stop()
    override suspend fun pause() = queue.pause()
    override suspend fun resume() = queue.resume()
    override fun shutdown() { queue.shutdown(); files.forEach(File::delete); files.clear(); isInitialized = false }
    override suspend fun getAvailableVoices() = OfficialTtsPresets.voices(type).map {
        VoiceService.Voice(it.first, it.second, "", "")
    }
    override suspend fun setVoice(voiceId: String): Boolean { config = config.copy(voiceId = voiceId); return true }

    override suspend fun synthesizeToFile(text: String, output: File, rate: Float, pitch: Float) = withContext(Dispatchers.IO) {
        initialize()
        require(text.isNotBlank()) { "请输入需要合成的文字" }
        require(text.length <= 1024) { "单段文本超过平台上限，请使用工作台分段合成" }
        try {
            val bytes = when (type) {
                VoiceServiceType.XFYUN_TTS -> xfyun(text, rate, pitch)
                VoiceServiceType.XFYUN_WEB_TTS -> xfyunWeb(text, rate, pitch)
                else -> http(text, rate)
            }
            check(bytes.isNotEmpty() && bytes.size <= MAX_AUDIO_BYTES) { "平台没有返回有效音频" }
            // JSON 错误不能作为“音频”进入试听和导出。具体编码完整性由解码阶段再次核验。
            check(bytes.first().toInt() != '{'.code && bytes.first().toInt() != '<'.code) { "平台返回了错误内容而非音频" }
            currentCoroutineContext().ensureActive()
            output.writeBytes(bytes)
        } catch (error: Throwable) { output.delete(); throw error }
    }

    private suspend fun xfyunWeb(text: String, rate: Float, pitch: Float): ByteArray = coroutineScope {
        require(config.urlTemplate.trimEnd('/') == "https://peiyin.xunfei.cn") { "网页试听只连接讯飞智作官网" }
        require(config.voiceId.matches(Regex("[0-9]{5,12}"))) { "请输入讯飞智作数字音色 ID" }
        val hash = java.security.MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        // 官网公开网页协议的固定编码材料，不是用户 API Key；不用于绕过账号、配额或验证码。
        val key = SecretKeySpec("G%.g7\"Y&Nf^40Ee<".toByteArray(Charsets.UTF_8), "AES")
        fun crypt(mode: Int, bytes: ByteArray): ByteArray = javax.crypto.Cipher.getInstance("AES/ECB/PKCS5Padding").run {
            init(mode, key); doFinal(bytes)
        }
        val payload = buildJsonObject { put("channel", 40000001); put("synth_text_hash_code", hash) }.toString()
        val body = buildJsonObject { put("req", Base64.getEncoder().encodeToString(crypt(javax.crypto.Cipher.ENCRYPT_MODE, payload.toByteArray()))) }
        val request = Request.Builder().url("https://peiyin.xunfei.cn/web-server/1.0/works_synth_sign")
            .header("Referer", "https://peiyin.xunfei.cn/").header("Origin", "https://peiyin.xunfei.cn")
            .post(body.toString().toRequestBody("application/json;charset=UTF-8".toMediaType())).build()
        suspend fun read(request: Request, limit: Int): ByteArray {
            val call = client.newCall(request)
            val cancellation = launch { try { awaitCancellation() } finally { call.cancel() } }
            try {
                return call.awaitTtsResponse().use { response ->
                    check(response.isSuccessful) { "讯飞智作 HTTP ${response.code}，请稍后在官网确认服务状态" }
                    val buffer = ByteArrayOutputStream()
                    checkNotNull(response.body).byteStream().use { input ->
                        val bytes = ByteArray(8192)
                        while (true) {
                            ensureActive(); val count = input.read(bytes); if (count < 0) break
                            check(buffer.size() + count <= limit) { "讯飞智作响应超过上限" }; buffer.write(bytes, 0, count)
                        }
                    }
                    buffer.toByteArray()
                }
            } finally { cancellation.cancel() }
        }
        val signed = try {
            val response = Json.parseToJsonElement(read(request, 64 * 1024).toString(Charsets.UTF_8)).jsonObject
            val encrypted = response["body"]?.jsonPrimitive?.content ?: error("缺少签名")
            Json.parseToJsonElement(crypt(javax.crypto.Cipher.DECRYPT_MODE, Base64.getDecoder().decode(encrypted)).toString(Charsets.UTF_8)).jsonObject
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (error: Exception) { error("讯飞智作签名失败，请在官网确认试听额度、登录要求或接口变化") }
        val stamp = signed["time_stamp"]?.jsonPrimitive?.content ?: error("讯飞智作签名无效")
        val signature = signed["sign_text"]?.jsonPrimitive?.content ?: error("讯飞智作签名无效")
        val url = "https://peiyin.xunfei.cn/synth".toHttpUrl().newBuilder()
            .addQueryParameter("ts", stamp).addQueryParameter("sign", signature).addQueryParameter("sid", "")
            .addQueryParameter("vid", config.voiceId).addQueryParameter("volume", "0")
            .addQueryParameter("speed", ((rate - 1f) * 100).roundToInt().toString())
            .addQueryParameter("pitch", "0").addQueryParameter("content", text)
            .addQueryParameter("listen", "1").build()
        val audio = read(Request.Builder().url(url).header("Referer", "https://peiyin.xunfei.cn/").build(), MAX_AUDIO_BYTES)
        check(audio.size > 44 && audio.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF") {
            "讯飞智作未返回完整音频，请在官网确认试听权限或限额；未自动重试"
        }
        audio
    }

    private suspend fun http(text: String, rate: Float): ByteArray = coroutineScope {
        val builder = Request.Builder().url(config.urlTemplate)
        if (type == VoiceServiceType.VOLCENGINE_TTS) {
            builder.header("X-Api-Key", config.apiKey).header("X-Api-Resource-Id", config.resourceId)
                .header("X-Api-Request-Id", UUID.randomUUID().toString())
        } else builder.header("Authorization", "Bearer ${config.apiKey}")
        if (type == VoiceServiceType.ALIYUN_TTS) builder.header("X-DashScope-SSE", "enable")
        val body = buildOfficialTtsBody(type, config, text, rate)
        val call = client.newCall(builder.post(body.toString().toRequestBody("application/json".toMediaType())).build())
        // Call 在整个响应读取期间可取消，不能只取消“等响应头”的阶段。
        val cancellation = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            call.awaitTtsResponse().use { response ->
                check(response.isSuccessful) { "语音平台 HTTP ${response.code}，请检查凭据、额度和服务地址" }
                val source = checkNotNull(response.body).source()
                if (type != VoiceServiceType.VOLCENGINE_TTS && type != VoiceServiceType.ALIYUN_TTS) {
                    val buffer = ByteArrayOutputStream()
                    source.inputStream().use { input ->
                        val bytes = ByteArray(8192)
                        while (true) {
                            ensureActive()
                            val size = input.read(bytes)
                            if (size < 0) break
                            check(buffer.size() + size <= MAX_AUDIO_BYTES) { "单段音频超过 32 MiB 上限" }
                            buffer.write(bytes, 0, size)
                        }
                    }
                    buffer.toByteArray()
                } else {
                    val audio = OfficialTtsAudioStream(type == VoiceServiceType.VOLCENGINE_TTS)
                    var total = 0L
                    while (!source.exhausted()) {
                        ensureActive()
                        val line = source.readUtf8LineStrict(2L * 1024 * 1024)
                        total += line.length
                        check(total <= MAX_AUDIO_BYTES * 2L) { "平台流式响应超过上限" }
                        val data = if (type == VoiceServiceType.ALIYUN_TTS) {
                            if (!line.startsWith("data:")) continue
                            val event = line.removePrefix("data:").trim()
                            if (event == "[DONE]") break
                            event
                        } else line.trim()
                        if (data.isEmpty()) continue
                        val json = Json.parseToJsonElement(data).jsonObject
                        audio.accept(json)
                        if (audio.completed) break
                    }
                    audio.finish()
                }
            }
        } finally { cancellation.cancel() }
    }

    private suspend fun xfyun(text: String, rate: Float, pitch: Float): ByteArray = withTimeout(90_000) {
        val completed = CompletableDeferred<ByteArray>()
        val audio = ByteArrayOutputStream()
        val url = config.urlTemplate.replaceFirst("wss://", "https://").toHttpUrl()
        val request = if (config.apiSecret.isBlank()) Request.Builder().url(url).header("x-api-key", config.apiKey).build()
        else {
            val date = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }.format(java.util.Date())
            val signature = "host: ${url.host}\ndate: $date\nGET ${url.encodedPath} HTTP/1.1"
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(config.apiSecret.toByteArray(), "HmacSHA256")) }
            val signed = Base64.getEncoder().encodeToString(mac.doFinal(signature.toByteArray()))
            val auth = "api_key=\"${config.apiKey}\", algorithm=\"hmac-sha256\", headers=\"host date request-line\", signature=\"$signed\""
            Request.Builder().url(url.newBuilder().addQueryParameter("authorization", Base64.getEncoder().encodeToString(auth.toByteArray()))
                .addQueryParameter("date", date).addQueryParameter("host", url.host).build()).build()
        }
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!webSocket.send(buildXfyunTtsBody(config, text, rate, pitch).toString())) completed.completeExceptionally(IOException("讯飞请求发送失败"))
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (completed.isCompleted) return
                try {
                    check(text.length <= MAX_AUDIO_BYTES * 2) { "讯飞音频帧超过上限" }
                    val json = Json.parseToJsonElement(text).jsonObject
                    val header = checkNotNull(json["header"]).jsonObject
                    val code = header["code"]?.jsonPrimitive?.int ?: error("讯飞响应缺少状态码")
                    check(code == 0) { "讯飞合成失败（$code），请检查产品及音色授权" }
                    val payload = json["payload"]?.jsonObject?.get("audio")?.jsonObject
                    payload?.get("audio")?.jsonPrimitive?.contentOrNull?.let { appendAudio(audio, it) }
                    if (header["status"]?.jsonPrimitive?.intOrNull == 2 || payload?.get("status")?.jsonPrimitive?.intOrNull == 2) {
                        check(audio.size() > 0) { "讯飞未返回音频" }
                        completed.complete(audio.toByteArray()); webSocket.close(1000, null)
                    }
                } catch (error: Exception) { completed.completeExceptionally(error); webSocket.cancel() }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                completed.completeExceptionally(IOException("讯飞连接失败，请核对网络与鉴权配置"))
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!completed.isCompleted) completed.completeExceptionally(IOException("讯飞音频流提前关闭"))
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (!completed.isCompleted) completed.completeExceptionally(IOException("讯飞音频流提前关闭"))
                webSocket.close(code, null)
            }
        })
        try { completed.await() } finally { socket.cancel() }
    }

    private fun appendAudio(output: ByteArrayOutputStream, value: String) {
        check(value.length <= MAX_AUDIO_BYTES * 2) { "音频帧超过上限" }
        val bytes = Base64.getDecoder().decode(value.filterNot(Char::isWhitespace))
        check(output.size() + bytes.size <= MAX_AUDIO_BYTES) { "单段音频超过 32 MiB 上限" }
        output.write(bytes)
    }
    companion object { const val MAX_AUDIO_BYTES = 32 * 1024 * 1024 }
}

internal fun buildOfficialTtsBody(type: VoiceServiceType, config: TtsHttpConfig, text: String, rate: Float): JsonObject = buildJsonObject {
    when (type) {
        VoiceServiceType.VOLCENGINE_TTS -> putJsonObject("req_params") {
            put("text", text); put("speaker", config.voiceId)
            putJsonObject("audio_params") { put("format", "mp3"); put("sample_rate", 24000); put("speech_rate", ((rate - 1f) * 100).roundToInt().coerceIn(-50, 100)) }
        }
        VoiceServiceType.ALIYUN_TTS -> {
            put("model", config.modelName)
            putJsonObject("input") { put("text", text); put("voice", config.voiceId); put("language_type", "Auto") }
        }
        else -> {
            put("model", config.modelName); put("input", text); put("voice", config.voiceId)
            put("response_format", if (type == VoiceServiceType.ZHIPU_TTS) "wav" else "mp3")
            put("speed", rate.coerceIn(0.5f, 2f))
        }
    }
}

internal fun buildXfyunTtsBody(config: TtsHttpConfig, text: String, rate: Float, pitch: Float): JsonObject = buildJsonObject {
    putJsonObject("header") { put("app_id", config.appId); put("status", 2) }
    putJsonObject("parameter") {
        // 保留原文，避免口语化模型自行加词或改写文件内容。
        putJsonObject("oral") { put("oral_level", "mid"); put("remain", 1) }
        putJsonObject("tts") {
            put("vcn", config.voiceId)
            put("speed", (if (rate <= 1f) rate * 100 - 50 else rate * 50).roundToInt().coerceIn(0, 100))
            put("volume", 50); put("pitch", (pitch * 50).roundToInt().coerceIn(0, 100)); put("bgs", 0); put("reg", 0); put("rdn", 0); put("rhy", 0)
            putJsonObject("audio") { put("encoding", "lame"); put("sample_rate", 24000); put("channels", 1); put("bit_depth", 16); put("frame_size", 0) }
        }
    }
    putJsonObject("payload") { putJsonObject("text") {
        put("encoding", "utf8"); put("compress", "raw"); put("format", "plain"); put("status", 2); put("seq", 0)
        put("text", Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8)))
    } }
}

private suspend fun Call.awaitTtsResponse(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resumeWithException(IOException("语音服务网络请求失败")) }
        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response) { _, value, _ -> value.close() }
        }
    })
}
