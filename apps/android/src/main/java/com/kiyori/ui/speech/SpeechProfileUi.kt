package com.kiyori.ui.speech

import androidx.annotation.StringRes
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.runtime.api.speech.OfficialSttPresets
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType

@StringRes
internal fun SpeechServiceType.titleRes(): Int = when (this) {
    SpeechServiceType.SHERPA_NCNN -> R.string.speech_services_stt_type_sherpa
    SpeechServiceType.OPENAI_STT -> R.string.speech_services_stt_type_openai
    SpeechServiceType.DEEPGRAM_STT -> R.string.speech_services_stt_type_deepgram
    SpeechServiceType.DOUBAO_WEB_STT -> R.string.speech_stt_doubao
    SpeechServiceType.ZHIPU_STT -> R.string.speech_stt_zhipu
    SpeechServiceType.VOLCENGINE_STT -> R.string.speech_stt_volcengine
    SpeechServiceType.XFYUN_STT -> R.string.speech_stt_xfyun
    SpeechServiceType.ALIYUN_STT -> R.string.speech_stt_aliyun
    SpeechServiceType.TENCENT_STT -> R.string.speech_stt_tencent
    SpeechServiceType.XIAOMI_STT -> R.string.speech_stt_xiaomi
}

@StringRes
internal fun SpeechServiceType.descriptionRes(): Int = when (this) {
    SpeechServiceType.SHERPA_NCNN -> R.string.speech_stt_local_description
    SpeechServiceType.DOUBAO_WEB_STT -> R.string.speech_stt_doubao_description
    SpeechServiceType.ZHIPU_STT -> R.string.speech_stt_zhipu_description
    SpeechServiceType.VOLCENGINE_STT -> R.string.speech_stt_volcengine_description
    SpeechServiceType.XFYUN_STT -> R.string.speech_stt_xfyun_description
    SpeechServiceType.ALIYUN_STT -> R.string.speech_stt_aliyun_description
    SpeechServiceType.TENCENT_STT -> R.string.speech_stt_tencent_description
    SpeechServiceType.XIAOMI_STT -> R.string.speech_stt_xiaomi_description
    else -> R.string.speech_stt_custom_description
}

/** 根据各引擎真实协议能力返回可选语言代码，避免向官方预设传入协议不支持的语种。 */
internal fun SpeechServiceType.supportedLanguages(): List<String> = when (this) {
    SpeechServiceType.OPENAI_STT, SpeechServiceType.DEEPGRAM_STT -> listOf("auto", "zh", "en", "ja", "ko")
    SpeechServiceType.ALIYUN_STT, SpeechServiceType.XIAOMI_STT, SpeechServiceType.VOLCENGINE_STT -> listOf("auto", "zh", "en")
    SpeechServiceType.XFYUN_STT -> listOf("zh", "en")
    SpeechServiceType.SHERPA_NCNN,
    SpeechServiceType.DOUBAO_WEB_STT,
    SpeechServiceType.ZHIPU_STT,
    SpeechServiceType.TENCENT_STT,
    -> emptyList()
}

@StringRes
internal fun languageLabelRes(code: String): Int = when (code.trim().lowercase()) {
    "", "auto" -> R.string.speech_stt_auto_language
    "en" -> R.string.speech_stt_en
    "ja" -> R.string.speech_stt_ja
    "ko" -> R.string.speech_stt_ko
    else -> R.string.speech_stt_zh
}

internal fun SpeechServiceType.capabilityBadgeRes(): List<Int> = when (this) {
    SpeechServiceType.SHERPA_NCNN -> listOf(R.string.speech_stt_badge_local, R.string.speech_stt_badge_no_key)
    SpeechServiceType.DOUBAO_WEB_STT -> listOf(R.string.speech_stt_badge_streaming, R.string.speech_stt_badge_no_key)
    SpeechServiceType.VOLCENGINE_STT, SpeechServiceType.XFYUN_STT -> listOf(R.string.speech_stt_badge_streaming, R.string.speech_stt_badge_cloud)
    else -> listOf(R.string.speech_stt_badge_cloud)
}

@StringRes
internal fun validateSpeechProfile(type: SpeechServiceType, config: SpeechServicesPreferences.SttHttpConfig): Int? {
    return when (OfficialSttPresets.configurationProblem(type, config)) {
        null -> null
        OfficialSttPresets.Problem.URL -> R.string.speech_stt_invalid_url
        OfficialSttPresets.Problem.TLS -> R.string.speech_stt_require_tls
        OfficialSttPresets.Problem.PATH -> R.string.speech_stt_protocol_path
        OfficialSttPresets.Problem.CREDENTIALS -> R.string.speech_stt_missing_credentials
    }
}
