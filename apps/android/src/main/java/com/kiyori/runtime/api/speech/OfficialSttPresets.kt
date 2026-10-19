package com.kiyori.runtime.api.speech

import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.SttHttpConfig
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

/** 预设、鉴权及输入边界共用一份定义；旧配置缺少新增字段时继续使用空默认值。 */
internal object OfficialSttPresets {
    data class Preset(val config: SttHttpConfig, val documentation: String, val maxSeconds: Int? = null)
    val presets = mapOf(
        SpeechServiceType.ZHIPU_STT to Preset(
            SttHttpConfig("https://open.bigmodel.cn/api/paas/v4/audio/transcriptions", "", "glm-asr-2512"),
            "https://docs.bigmodel.cn/api-reference/模型-api/语音转文本", 30),
        SpeechServiceType.VOLCENGINE_STT to Preset(
            SttHttpConfig("wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_nostream", "", "volc.seedasr.sauc.duration"),
            "https://docs.volcengine.com/docs/DoubaoVoice/LargemodelstreamingautomaticspeechrecognitionAPI?lang=zh", 60),
        SpeechServiceType.XFYUN_STT to Preset(
            SttHttpConfig("wss://iat-api.xfyun.cn/v2/iat", "", "iat"),
            "https://www.xfyun.cn/doc/asr/voicedictation/API.html", 60),
        SpeechServiceType.ALIYUN_STT to Preset(
            SttHttpConfig("https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions", "", "qwen3-asr-flash"),
            "https://help.aliyun.com/zh/model-studio/qwen-asr-api-reference", 300),
        SpeechServiceType.TENCENT_STT to Preset(
            SttHttpConfig("https://asr.cloud.tencent.com/asr/flash/v1", "", "16k_zh"),
            "https://cloud.tencent.com/document/product/1093/52097"),
        SpeechServiceType.XIAOMI_STT to Preset(
            SttHttpConfig("https://api.xiaomimimo.com/v1/chat/completions", "", "mimo-v2.5-asr"),
            "https://mimo.mi.com/docs/zh-CN/api/audio/Speech-Recognition"),
    )

    fun needsConfiguration(type: SpeechServiceType) =
        type != SpeechServiceType.SHERPA_NCNN && type != SpeechServiceType.DOUBAO_WEB_STT

    fun defaultConfig(type: SpeechServiceType): SttHttpConfig = presets[type]?.config ?: when (type) {
        SpeechServiceType.OPENAI_STT -> SttHttpConfig("https://api.openai.com/v1/audio/transcriptions", "", "whisper-1")
        SpeechServiceType.DEEPGRAM_STT -> SttHttpConfig("https://api.deepgram.com/v1/listen", "", "nova-3")
        else -> SttHttpConfig("", "", "")
    }

    fun httpUrl(endpoint: String): HttpUrl? = endpoint.replaceFirst("wss://", "https://")
        .replaceFirst("ws://", "http://").toHttpUrlOrNull()

    enum class Problem { URL, TLS, PATH, CREDENTIALS }

    fun configurationProblem(type: SpeechServiceType, config: SttHttpConfig): Problem? {
        if (!needsConfiguration(type)) return null
        val url = httpUrl(config.endpointUrl) ?: return Problem.URL
        if (type in presets && !url.isHttps) return Problem.TLS
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null) return Problem.URL
        val path = url.encodedPath
        val validPath = when (type) {
            SpeechServiceType.OPENAI_STT, SpeechServiceType.ZHIPU_STT -> path.endsWith("/audio/transcriptions")
            SpeechServiceType.ALIYUN_STT, SpeechServiceType.XIAOMI_STT -> path.endsWith("/chat/completions")
            SpeechServiceType.VOLCENGINE_STT -> path == "/api/v3/sauc/bigmodel_nostream"
            SpeechServiceType.XFYUN_STT -> path == "/v2/iat"
            SpeechServiceType.TENCENT_STT -> path.trimEnd('/') == "/asr/flash/v1"
            else -> true
        }
        if (!validPath || (type in presets && url.query != null)) return Problem.PATH
        if (config.apiKey.isBlank() || config.modelName.isBlank()) return Problem.CREDENTIALS
        if (type == SpeechServiceType.XFYUN_STT && (config.appId.isBlank() || config.apiSecret.isBlank())) return Problem.CREDENTIALS
        if (type == SpeechServiceType.TENCENT_STT &&
            (!config.appId.matches(Regex("[0-9]{1,20}")) || config.accessKey.isBlank())) return Problem.CREDENTIALS
        return null
    }

    /** 上传前按实际发送的 WAV/Base64 体积检查，绝不截断或隐式分段。 */
    fun validateInput(type: SpeechServiceType, pcm: File): Long {
        val size = SpeechPcmAudio.validate(pcm)
        presets[type]?.maxSeconds?.let { seconds ->
            require(size <= seconds.toLong() * SpeechPcmAudio.BYTES_PER_SECOND) {
                "当前服务单段上限为 ${seconds} 秒，请选择更短的音频"
            }
        }
        if (type == SpeechServiceType.ALIYUN_STT || type == SpeechServiceType.XIAOMI_STT) {
            val encodedBytes = ((size + 44 + 2) / 3) * 4 + "data:audio/wav;base64,".length
            require(encodedBytes <= 10_000_000) { "当前服务要求 Base64 编码后不超过 10 MB，请选择更短的音频" }
        }
        return size
    }
}
