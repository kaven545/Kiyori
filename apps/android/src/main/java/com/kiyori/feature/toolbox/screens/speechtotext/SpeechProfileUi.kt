package com.kiyori.feature.toolbox.screens.speechtotext

import androidx.annotation.StringRes
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import com.kiyori.runtime.api.speech.OfficialSttPresets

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
