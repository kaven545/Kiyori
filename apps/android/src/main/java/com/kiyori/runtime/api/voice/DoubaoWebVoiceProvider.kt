package com.kiyori.runtime.api.voice

import android.content.Context
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.TtsHttpConfig
import com.kiyori.platform.accounts.doubao.DoubaoAccountRepository
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import com.kiyori.runtime.api.speech.DoubaoAsrClient
import com.kiyori.runtime.api.speech.SpeechHttpTranscription
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString
import org.json.JSONObject
import kotlin.math.roundToInt

/** 豆包官网原生声音，不复制插件的跨供应商替代、身份轮换或重试。 */
internal class DoubaoWebVoiceProvider(private val context: Context, private val config: TtsHttpConfig) : VoiceService, QueuedSpeechService {
    private val account = DoubaoAccountRepository.getInstance(context)
    private val client = OkHttpClient.Builder().applyKiyoriNetworkProxy(KiyoriNetworkModule.AI_SERVICES)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).build()
    private var cookie = ""
    private var parameters = emptyMap<String, String>()
    private var voice = config.voiceId
    private val files = java.util.concurrent.ConcurrentHashMap.newKeySet<File>()
    private val queue = QueuedTtsPlayback(context) { request ->
        val file = File(context.cacheDir, "doubao-tts-${UUID.randomUUID()}.aac")
        files.add(file)
        try {
            val preferences = SpeechServicesPreferences(context)
            synthesizeToFile(request.text, file, request.rate ?: preferences.ttsSpeechRateFlow.first(), request.pitch ?: preferences.ttsPitchFlow.first())
            QueuedTtsPlayback.Audio(file, onClose = { files.remove(file); file.delete() })
        } catch (failure: Throwable) { files.remove(file); file.delete(); throw failure }
    }
    override var isInitialized = false
        private set
    override val isSpeaking get() = queue.isSpeaking
    override val hasPendingPlayback get() = queue.hasPendingOrPlaying
    override val speakingStateFlow get() = queue.speakingStateFlow
    override suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        if (isInitialized) return@withContext true
        cookie = account.credential() ?: error("请先在设置 → 我的账号登录豆包")
        val html = SpeechHttpTranscription.readText(client, request("https://www.doubao.com/chat/"), maxBytes = 10L * 1024 * 1024)
        parameters = DoubaoAsrClient.guestParameters(html, requireAccount = true).filterKeys { it != "api_app_key" && it != "namespace" }
        isInitialized = true
        true
    }
    private fun request(url: String) = Request.Builder().url(url).header("Cookie", cookie)
        .header("Origin", "https://www.doubao.com").header("User-Agent", DoubaoAccountRepository.USER_AGENT).build()
    override suspend fun speak(text: String, interrupt: Boolean, rate: Float?, pitch: Float?, extraParams: Map<String, String>) = queue.speak(text, interrupt, rate, pitch, extraParams)
    override suspend fun enqueueSentence(text: String, rate: Float?, interrupt: Boolean, extraParams: Map<String, String>): Deferred<Boolean> = queue.enqueue(text, interrupt, rate, null, extraParams)
    override suspend fun stop() = queue.stop()
    override suspend fun pause() = queue.pause()
    override suspend fun resume() = queue.resume()
    override fun shutdown() { queue.shutdown(); files.forEach(File::delete); files.clear(); cookie = ""; isInitialized = false }
    override suspend fun setVoice(voiceId: String): Boolean { voice = voiceId; return true }

    override suspend fun getAvailableVoices(): List<VoiceService.Voice> = withContext(Dispatchers.IO) {
        initialize()
        val voices = linkedMapOf<String, VoiceService.Voice>()
        // 官网五个类别去重；每类最多 200 项，明确的用户动作才查询，不在打开页面时联网。
        listOf(1 to "", 10 to "female", 10 to "male", 10 to "characters", 10 to "accent").forEach { (type, tab) ->
            val url = "https://www.doubao.com/alice/user_voice/recommend".toHttpUrl().newBuilder().apply {
                parameters.forEach { (key, value) -> addQueryParameter(key, value) }
                addQueryParameter("tea_uuid", parameters.getValue("device_id")); addQueryParameter("web_id", parameters.getValue("device_id"))
            }.build()
            val body = JSONObject().put("page_index", 1).put("page_size", 200).put("recommend_type", type).put("tab_key", tab)
            val response = JSONObject(SpeechHttpTranscription.readText(client, request(url.toString()).newBuilder()
                .post(body.toString().toRequestBody("application/json".toMediaType())).build(), maxBytes = 4L * 1024 * 1024))
            check(response.optInt("code", -1) == 0) { "豆包音色获取失败，请重新验证账号" }
            val list = response.getJSONObject("data").getJSONArray("ugc_voice_list")
            repeat(list.length()) { index ->
                val item = list.getJSONObject(index)
                val id = item.getString("style_id")
                voices[id] = VoiceService.Voice(id, item.getString("name"), item.optString("language_code"), "")
            }
        }
        check(voices.isNotEmpty()) { "豆包没有返回可用音色" }
        voices.values.toList()
    }

    override suspend fun synthesizeToFile(text: String, output: File, rate: Float, pitch: Float) = withContext(Dispatchers.IO) {
        initialize()
        require(text.isNotBlank() && text.length <= 1024) { "豆包单段文本无效或过长" }
        require(voice.isNotBlank()) { "请选择豆包音色" }
        val url = "https://ws-samantha.doubao.com/samantha/audio/tts".toHttpUrl().newBuilder().apply {
            parameters.forEach { (key, value) -> addQueryParameter(key, value) }
            addQueryParameter("format", "aac"); addQueryParameter("speaker", voice)
            addQueryParameter("speech_rate", ((rate - 1f) * 100).roundToInt().coerceIn(-50, 100).toString())
            addQueryParameter("pitch", ((pitch - 1f) * 50).roundToInt().coerceIn(-25, 50).toString())
            addQueryParameter("tea_uuid", parameters.getValue("device_id")); addQueryParameter("web_id", parameters.getValue("device_id"))
        }.build()
        val completed = CompletableDeferred<ByteArray>()
        val audio = ByteArrayOutputStream()
        var finished = false
        val socket = client.newWebSocket(request(url.toString()), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!webSocket.send(JSONObject().put("event", "text").put("podcast_extra", JSONObject().put("role", "")).put("text", text).toString())
                    || !webSocket.send("{\"event\":\"finish\"}")) completed.completeExceptionally(IOException("豆包语音请求发送失败"))
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (completed.isCompleted) return
                if (audio.size() + bytes.size > OfficialVoiceProvider.MAX_AUDIO_BYTES) {
                    completed.completeExceptionally(IOException("豆包音频超过单段上限")); webSocket.cancel()
                } else audio.write(bytes.toByteArray())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (completed.isCompleted) return
                try {
                    require(text.length <= 1024 * 1024)
                    val json = JSONObject(text)
                    check(json.optInt("code", 0) == 0) { "豆包拒绝语音请求，请检查登录态、额度与音色权限" }
                    if (json.optString("event") == "finish") finished = true
                } catch (failure: Exception) { completed.completeExceptionally(IOException("豆包语音返回错误，请重新验证账号及音色权限")); webSocket.cancel() }
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (code == 1000 && finished && audio.size() > 0) completed.complete(audio.toByteArray())
                else completed.completeExceptionally(IOException("豆包音频未完整结束，未保存半成品"))
                webSocket.close(code, null)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                completed.completeExceptionally(IOException("豆包语音连接失败，请检查网络或重新登录"))
            }
        })
        try {
            val bytes = withTimeout(90_000) { completed.await() }
            currentCoroutineContext().ensureActive()
            output.writeBytes(bytes)
        } catch (failure: Throwable) { output.delete(); throw failure
        } finally { socket.cancel() }
    }
}
