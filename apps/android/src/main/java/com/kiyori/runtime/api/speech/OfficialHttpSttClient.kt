package com.kiyori.runtime.api.speech

import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.SttHttpConfig
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import java.io.File
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** 按官方协议直接传输音频；不访问对象存储、不重试、不把 HTTP 200 当作业务完成。 */
internal class OfficialHttpSttClient(private val client: OkHttpClient, private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000 }) {
    suspend fun transcribe(type: SpeechServiceType, config: SttHttpConfig, pcm: File, language: String): String {
        require(OfficialSttPresets.configurationProblem(type, config) == null) { "语音服务配置无效，请检查端点及鉴权字段" }
        OfficialSttPresets.validateInput(type, pcm)
        return SpeechPcmAudio.withWav(pcm) { wav ->
            val request = when (type) {
                SpeechServiceType.ZHIPU_STT -> Request.Builder().url(config.endpointUrl)
                    .header("Authorization", "Bearer ${config.apiKey}")
                    .post(MultipartBody.Builder().setType(MultipartBody.FORM)
                        .addFormDataPart("model", config.modelName).addFormDataPart("stream", "false")
                        .addFormDataPart("file", "audio.wav", wav.asRequestBody("audio/wav".toMediaType())).build()).build()
                SpeechServiceType.XIAOMI_STT, SpeechServiceType.ALIYUN_STT -> chatRequest(type, config, wav, language)
                SpeechServiceType.TENCENT_STT -> tencentRequest(config, wav)
                else -> error("不支持的官方 HTTP 语音协议")
            }
            parse(type, SpeechHttpTranscription.readText(client, request))
        }
    }

    private fun chatRequest(type: SpeechServiceType, config: SttHttpConfig, wav: File, language: String): Request {
        val lang = language.trim().ifBlank { "auto" }.substringBefore('-').lowercase()
        require(lang in setOf("auto", "zh", "en")) { "当前预设仅提供自动、中英文语言选项" }
        val audio = JSONObject().put("data", "data:audio/wav;base64," + Base64.getEncoder().encodeToString(wav.readBytes()))
        val message = JSONObject().put("role", "user").put("content", JSONArray().put(
            JSONObject().put("type", "input_audio").put("input_audio", audio)))
        val options = JSONObject().apply {
            if (type == SpeechServiceType.XIAOMI_STT || lang != "auto") put("language", lang)
            if (type == SpeechServiceType.ALIYUN_STT) put("enable_itn", false)
        }
        val body = JSONObject().put("model", config.modelName).put("messages", JSONArray().put(message))
            .put("stream", false).put("asr_options", options)
        return Request.Builder().url(config.endpointUrl)
            .header(if (type == SpeechServiceType.XIAOMI_STT) "api-key" else "Authorization",
                if (type == SpeechServiceType.XIAOMI_STT) config.apiKey else "Bearer ${config.apiKey}")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
    }

    internal fun tencentRequest(config: SttHttpConfig, wav: File): Request {
        // 引擎本身决定语言，不能用工作台语言选项悄悄替换用户的计费模型。
        require(config.modelName.startsWith("16k_")) { "工作台音频为 16 kHz，请选择 16k 腾讯云引擎" }
        val base = requireNotNull(OfficialSttPresets.httpUrl(config.endpointUrl)).newBuilder()
            .addPathSegment(config.appId).build()
        val params = sortedMapOf("engine_type" to config.modelName, "secretid" to config.accessKey,
            "timestamp" to clockSeconds().toString(), "voice_format" to "wav")
        val canonical = params.entries.joinToString("&") { "${it.key}=${it.value}" }
        val signature = hmac("HmacSHA1", config.apiKey, "POST${base.host}${base.encodedPath}?$canonical")
        val url = base.newBuilder().apply { params.forEach { (key, value) -> addQueryParameter(key, value) } }.build()
        return Request.Builder().url(url).header("Authorization", signature)
            .post(wav.asRequestBody("application/octet-stream".toMediaType())).build()
    }

    companion object {
        internal fun hmac(algorithm: String, key: String, message: String): String = Base64.getEncoder().encodeToString(
            Mac.getInstance(algorithm).apply { init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), algorithm)) }
                .doFinal(message.toByteArray(Charsets.UTF_8)))

        internal fun parse(type: SpeechServiceType, body: String): String {
            val json = JSONObject(body)
            check(!json.has("error")) { "官方语音服务返回错误，请检查账户与模型权限" }
            val text = when (type) {
                SpeechServiceType.ZHIPU_STT -> json.get("text").also { check(it is String) }
                SpeechServiceType.TENCENT_STT -> {
                    check(json.get("code") is Number && json.getInt("code") == 0) {
                        "腾讯云识别失败（${json.optInt("code", -1)}），请检查账户与服务权限"
                    }
                    val results = json.getJSONArray("flash_result")
                    check(results.length() == 1 && results.getJSONObject(0).getInt("channel_id") == 0) { "腾讯云声道结果无效" }
                    results.getJSONObject(0).get("text").also { check(it is String) }
                }
                else -> {
                    val choices = json.getJSONArray("choices")
                    check(choices.length() == 1) { "语音响应候选数量无效" }
                    val choice = choices.getJSONObject(0)
                    check(choice.getString("finish_reason") == "stop") { "语音结果未完整结束，请选择更短的音频" }
                    choice.getJSONObject("message").get("content").also { check(it is String) }
                }
            } as String
            check(text.isNotBlank()) { "识别完成，但没有返回文字" }
            return text
        }
    }
}
