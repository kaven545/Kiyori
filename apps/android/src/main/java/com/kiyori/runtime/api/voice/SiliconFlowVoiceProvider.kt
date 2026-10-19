package com.kiyori.runtime.api.voice

import android.content.Context

/** 旧构造入口保持兼容；请求和播放统一使用有界、可取消的官方适配。 */
class SiliconFlowVoiceProvider(
    context: Context,
    apiKey: String,
    initialVoiceId: String = "",
    initialModelName: String = "",
) : VoiceService by OfficialVoiceProvider(context,
    VoiceServiceFactory.VoiceServiceType.SILICONFLOW_TTS,
    OfficialTtsPresets.config(VoiceServiceFactory.VoiceServiceType.SILICONFLOW_TTS).let { base ->
        base.copy(apiKey = apiKey,
            voiceId = initialVoiceId.ifBlank { base.voiceId },
            modelName = initialModelName.ifBlank { base.modelName })
    })
