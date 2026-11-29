package com.kiyori.runtime.api.speech

import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.SttHttpConfig
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

/** 两种官方 WS 协议共用连接/取消边界，线上鉴权、帧和完成条件分别处理。 */
internal class OfficialStreamingSttClient(private val client: OkHttpClient, private val timeoutMillis: Long = 20_000) {
    suspend fun transcribe(type: SpeechServiceType, config: SttHttpConfig, file: File, language: String, progress: (Float) -> Unit): String = coroutineScope {
        require(OfficialSttPresets.configurationProblem(type, config) == null) { "语音服务配置无效，请检查鉴权字段" }
        val size = OfficialSttPresets.validateInput(type, file)
        val volc = type == SpeechServiceType.VOLCENGINE_STT
        require(volc || type == SpeechServiceType.XFYUN_STT)
        val ready = CompletableDeferred<Unit>()
        val incoming = Channel<Pair<JSONObject, Boolean>>(64)
        val finalSent = AtomicBoolean(false)
        val request = if (volc) Request.Builder().url(requireNotNull(OfficialSttPresets.httpUrl(config.endpointUrl)))
            .header("X-Api-Key", config.apiKey).header("X-Api-Resource-Id", config.modelName)
            .header("X-Api-Request-Id", UUID.randomUUID().toString())
            .header("X-Api-Connect-Id", UUID.randomUUID().toString()).build()
            else xfyunRequest(config, Date())
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            private fun fail(error: Exception) {
                ready.completeExceptionally(error)
                incoming.close(error)
            }
            override fun onOpen(webSocket: WebSocket, response: Response) { ready.complete(Unit) }
            private fun deliver(parse: () -> Pair<JSONObject, Boolean>) {
                try {
                    check(incoming.trySend(parse()).isSuccess) { "语音响应队列已满" }
                } catch (error: Exception) {
                    fail(if (error is OfficialSttProtocolError) error else IOException("官方语音响应无效或服务返回错误"))
                }
            }
            override fun onMessage(webSocket: WebSocket, bytes: ByteString) = deliver {
                check(volc) { "讯飞返回了非 JSON 数据" }
                VolcengineSttProtocol.response(bytes.toByteArray())
            }
            override fun onMessage(webSocket: WebSocket, text: String) = deliver {
                check(!volc && text.toByteArray(Charsets.UTF_8).size <= SpeechPcmAudio.MAX_RESPONSE_BYTES)
                JSONObject(text) to false
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                fail(IOException("官方语音连接已关闭（$code）")); webSocket.close(code, null)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                fail(IOException("官方语音连接失败，请检查网络、设备时间与鉴权配置"))
            }
        })
        try {
            withTimeout(timeoutMillis) { ready.await() }
            withTimeout(size * 1000 / SpeechPcmAudio.BYTES_PER_SECOND + timeoutMillis * 2) {
                val receiver = async {
                    val segments = XfyunSttSegments()
                    while (true) {
                        val (json, terminal) = withTimeout(timeoutMillis) { incoming.receive() }
                        if (volc) {
                            if (terminal) {
                                check(finalSent.get()) { "火山引擎提前结束音频，未交付完整结果" }
                                val text = json.getJSONObject("result").get("text")
                                check(text is String && text.isNotBlank()) { "火山引擎未返回最终文字" }
                                return@async text
                            }
                        } else {
                            val (text, finished) = segments.accept(json)
                            if (finished) {
                                check(finalSent.get()) { "讯飞提前结束音频，请缩短录音中的长静音" }
                                check(text.isNotBlank()) { "讯飞未返回最终文字" }
                                return@async text
                            }
                        }
                    }
                    @Suppress("UNREACHABLE_CODE") ""
                }
                if (volc) {
                    val audio = JSONObject().put("format", "pcm").put("codec", "raw").put("rate", 16000).put("bits", 16).put("channel", 1)
                    val lang = language.trim().ifBlank { "auto" }.substringBefore('-').lowercase()
                    if (lang != "auto") audio.put("language", if (lang == "en") "en-US" else "zh-CN")
                    val payload = JSONObject().put("audio", audio).put("request", JSONObject()
                        .put("model_name", "bigmodel").put("result_type", "full").put("enable_punc", true).put("enable_itn", true))
                    check(socket.send(VolcengineSttProtocol.request(1, payload.toString().toByteArray(), false).toByteString()))
                }
                file.inputStream().use { input ->
                    val buffer = ByteArray(if (volc) 6400 else 1280)
                    var sent = 0L
                    val started = System.nanoTime()
                    while (sent < size) {
                        // 完整读取当前分包，不依赖 InputStream 一次 read 填满缓冲区。
                        val target = minOf(buffer.size.toLong(), size - sent).toInt()
                        var count = 0
                        while (count < target) {
                            val read = input.read(buffer, count, target - count)
                            check(read > 0) { "音频文件在读取时变得不完整" }; count += read
                        }
                        val last = sent + count == size
                        val bytes = buffer.copyOf(count)
                        if (volc) {
                            if (last) finalSent.set(true)
                            check(socket.send(VolcengineSttProtocol.request(2, bytes, last).toByteString()))
                        } else {
                            val data = JSONObject().put("status", if (sent == 0L) 0 else 1)
                                .put("format", "audio/L16;rate=16000").put("encoding", "raw")
                                .put("audio", Base64.getEncoder().encodeToString(bytes))
                            val frame = JSONObject().put("data", data)
                            if (sent == 0L) frame.put("common", JSONObject().put("app_id", config.appId))
                                .put("business", JSONObject().put("language", if (language.trim().lowercase().startsWith("en")) "en_us" else "zh_cn")
                                    .put("domain", config.modelName).put("accent", "mandarin").put("eos", 10000))
                            check(socket.send(frame.toString()))
                        }
                        sent += count
                        progress(sent.toFloat() / size)
                        // 按实际音频时长发送，避免突发发送导致服务丢帧；取消立即结束等待。
                        val remaining = sent * 1000 / SpeechPcmAudio.BYTES_PER_SECOND - (System.nanoTime() - started) / 1_000_000
                        if (remaining > 0) delay(remaining)
                    }
                }
                if (!volc) {
                    finalSent.set(true)
                    check(socket.send(JSONObject().put("data", JSONObject().put("status", 2)).toString()))
                }
                receiver.await()
            }
        } finally {
            // cancel 同时终止连接与排队的发送；不自动重连或重放已计费音频。
            socket.cancel()
            incoming.cancel()
        }
    }

    companion object {
        internal fun xfyunRequest(config: SttHttpConfig, now: Date): Request {
            val url = requireNotNull(OfficialSttPresets.httpUrl(config.endpointUrl))
            val date = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }.format(now)
            val signature = OfficialHttpSttClient.hmac("HmacSHA256", config.apiSecret, "host: ${url.host}\ndate: $date\nGET ${url.encodedPath} HTTP/1.1")
            val auth = """api_key="${config.apiKey}", algorithm="hmac-sha256", headers="host date request-line", signature="$signature""""
            return Request.Builder().url(url.newBuilder().addQueryParameter("authorization", Base64.getEncoder().encodeToString(auth.toByteArray()))
                .addQueryParameter("date", date).addQueryParameter("host", url.host).build()).build()
        }
    }
}

internal class XfyunSttSegments {
    private val segments = sortedMapOf<Int, String>()
    fun accept(json: JSONObject): Pair<String, Boolean> {
        check(json.get("code") is Number && json.getInt("code") == 0) { "讯飞识别失败（${json.optInt("code", -1)}）" }
        val data = json.getJSONObject("data")
        data.optJSONObject("result")?.let { result ->
            val sn = result.getInt("sn"); require(sn in 0..10000)
            if (result.optString("pgs") == "rpl") {
                val range = result.getJSONArray("rg"); require(range.length() == 2)
                val start = range.getInt(0); val end = range.getInt(1); require(start >= 0 && end >= start && end <= 10000)
                segments.keys.filter { it in start..end }.forEach(segments::remove)
            }
            val words = result.getJSONArray("ws")
            val text = buildString {
                repeat(words.length()) { index ->
                    val candidates = words.getJSONObject(index).getJSONArray("cw")
                    check(candidates.length() > 0)
                    val word = candidates.getJSONObject(0).get("w"); check(word is String); append(word)
                }
            }
            segments[sn] = text
        }
        val text = segments.values.joinToString("")
        check(text.length <= 250000) { "讯飞文字超过大小上限" }
        val status = data.getInt("status"); check(status in 0..2)
        return text to (status == 2)
    }
}

internal object VolcengineSttProtocol {
    fun request(type: Int, payload: ByteArray, last: Boolean): ByteArray = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
        .put(0x11.toByte()).put(((type shl 4) or if (last) 2 else 0).toByte())
        .put((if (type == 1) 0x10 else 0).toByte()).put(0).putInt(payload.size).put(payload).array()

    fun response(bytes: ByteArray): Pair<JSONObject, Boolean> {
        require(bytes.size in 8..SpeechPcmAudio.MAX_RESPONSE_BYTES.toInt())
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val first = buffer.get().toInt() and 255
        require(first ushr 4 == 1)
        val headerSize = (first and 15) * 4
        require(headerSize >= 4 && headerSize <= bytes.size - 4)
        val second = buffer.get().toInt() and 255
        val type = second ushr 4; val flags = second and 15
        require(type == 9 || type == 15); require(flags in 0..3)
        val third = buffer.get().toInt() and 255
        require(third ushr 4 == 1 && (third and 15) in 0..1)
        buffer.position(headerSize)
        if (type == 15) {
            require(buffer.remaining() >= 8)
            val code = buffer.int
            throw OfficialSttProtocolError("火山引擎识别失败（$code），请检查账户与服务权限")
        }
        if (flags and 1 != 0) { require(buffer.remaining() >= 8); buffer.int }
        require(buffer.remaining() >= 4)
        val length = buffer.int
        require(length >= 0 && length == buffer.remaining())
        val payload = ByteArray(length); buffer.get(payload)
        val decoded = if (third and 15 == 1) GZIPInputStream(payload.inputStream()).use { input ->
            val output = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val count = input.read(chunk); if (count < 0) break
                require(output.size().toLong() + count <= SpeechPcmAudio.MAX_RESPONSE_BYTES)
                output.write(chunk, 0, count)
            }
            output.toByteArray()
        } else payload
        return JSONObject(String(decoded, Charsets.UTF_8)) to (flags and 2 != 0)
    }
}

internal class OfficialSttProtocolError(message: String) : IOException(message)
