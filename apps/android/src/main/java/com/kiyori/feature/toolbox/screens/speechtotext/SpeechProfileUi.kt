package com.kiyori.feature.toolbox.screens.speechtotext

import androidx.annotation.StringRes
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@StringRes
internal fun SpeechServiceType.titleRes(): Int = when (this) {
    SpeechServiceType.SHERPA_NCNN -> R.string.speech_services_stt_type_sherpa
    SpeechServiceType.OPENAI_STT -> R.string.speech_services_stt_type_openai
    SpeechServiceType.DEEPGRAM_STT -> R.string.speech_services_stt_type_deepgram
    SpeechServiceType.DOUBAO_WEB_STT -> R.string.speech_stt_doubao
}

@StringRes
internal fun SpeechServiceType.descriptionRes(): Int = when (this) {
    SpeechServiceType.SHERPA_NCNN -> R.string.speech_stt_local_description
    SpeechServiceType.DOUBAO_WEB_STT -> R.string.speech_stt_doubao_description
    else -> R.string.speech_stt_custom_description
}

@StringRes
internal fun validateSpeechProfile(type: SpeechServiceType, config: SpeechServicesPreferences.SttHttpConfig): Int? {
    if (type == SpeechServiceType.SHERPA_NCNN || type == SpeechServiceType.DOUBAO_WEB_STT) return null
    val url = config.endpointUrl.toHttpUrlOrNull() ?: return R.string.speech_stt_invalid_url
    if (type == SpeechServiceType.OPENAI_STT && !url.encodedPath.endsWith("/audio/transcriptions")) return R.string.speech_stt_invalid_path
    if (config.apiKey.isBlank() || config.modelName.isBlank()) return R.string.speech_stt_missing_config
    return null
}
