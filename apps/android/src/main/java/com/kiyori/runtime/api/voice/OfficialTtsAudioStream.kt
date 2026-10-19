package com.kiyori.runtime.api.voice

import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlinx.serialization.json.*

/** 只有协议完成状态与非空音频同时成立才可发布，正常 EOF 不能冒充服务确认。 */
internal class OfficialTtsAudioStream(private val volcano: Boolean, private val maxBytes: Int = 32 * 1024 * 1024) {
    private val audio = ByteArrayOutputStream()
    var completed = false
        private set
    fun accept(json: JsonObject) {
        check(!completed) { "语音流在完成后仍收到数据" }
        if (volcano) {
            val code = json["code"]?.jsonPrimitive?.int ?: error("火山响应缺少状态码")
            check(code == 0 || code == 20000000) { "火山合成失败（$code），请检查资源和音色授权" }
            json["data"]?.jsonPrimitive?.contentOrNull?.let(::append)
            completed = code == 20000000
        } else {
            check(json["code"] == null) { "阿里云合成失败，请检查模型、音色、凭据及额度" }
            val result = json["output"]?.jsonObject ?: return
            result["audio"]?.jsonObject?.get("data")?.jsonPrimitive?.contentOrNull?.let(::append)
            completed = result["finish_reason"]?.jsonPrimitive?.contentOrNull == "stop"
        }
    }
    private fun append(value: String) {
        check(value.length <= maxBytes.toLong() * 2) { "音频帧超过上限" }
        val bytes = Base64.getDecoder().decode(value.filterNot(Char::isWhitespace))
        check(audio.size().toLong() + bytes.size <= maxBytes) { "单段音频超过大小上限" }
        audio.write(bytes)
    }
    fun finish(): ByteArray {
        check(completed && audio.size() > 0) { "平台音频流未完整结束，未保存半成品" }
        return audio.toByteArray()
    }
}
