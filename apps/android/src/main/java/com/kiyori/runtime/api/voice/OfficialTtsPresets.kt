package com.kiyori.runtime.api.voice

import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.TtsHttpConfig
import com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType

/** 2026-10-19 官方目录快照。模型与音色属于同一预设，试用额度以用户控制台为准。 */
object OfficialTtsPresets {
    data class Preset(val title: String, val config: TtsHttpConfig, val voices: List<Pair<String, String>>,
        val documentation: String, val billing: String)
    private fun voices(vararg entries: Pair<String, String>) = entries.toList()
    val presets = linkedMapOf(
        VoiceServiceType.DOUBAO_WEB_TTS to Preset("豆包（网页版）", TtsHttpConfig(
            urlTemplate = "https://ws-samantha.doubao.com/samantha/audio/tts", apiKey = "", headers = emptyMap(),
            voiceId = "zh_female_wenroutaozi_uranus_bigtts"),
            voices("zh_female_wenroutaozi_uranus_bigtts" to "温柔桃子（升级版）",
                "zh_male_cixingjunyu_uranus_bigtts" to "磁性俊宇（升级版）",
                "zh_female_yangguangtianmei_uranus_bigtts" to "阳光甜妹（升级版）",
                "zh_female_wenroutaozi_v2_mars_bigtts" to "温柔桃子（经典版）",
                "zh_female_f261_conversation_wvae_bigtts" to "邻家女孩", "zh_female_sophie_conversation_wvae_bigtts" to "魅力苏菲"),
            "https://www.doubao.com/chat/", "在设置 → 我的账号登录豆包，与语音转文字共享账号；受官网额度与音色权限限制，不自动切换火山或其他声音"),
        VoiceServiceType.XFYUN_WEB_TTS to Preset("讯飞智作（网页试听）", TtsHttpConfig(
            urlTemplate = "https://peiyin.xunfei.cn", apiKey = "", headers = emptyMap(), voiceId = "574645670"),
            voices("574645670" to "聆小璎-超拟人（Pro）", "573532987" to "聆小瑧-超拟人（Pro）",
                "566059291" to "歪果仁讲中文-超拟人（Pro）", "556059291" to "萧文-超拟人（Pro）",
                "586059291" to "聆飞博-超拟人（Pro）"),
            "https://peiyin.xunfei.cn/", "官网公开试听，不需要开放平台 Key；受网站试听额度和条款限制，不承诺永久免费或商用授权。遇到登录或限额时明确停止"),
        VoiceServiceType.ZHIPU_TTS to Preset("智谱 GLM-TTS", TtsHttpConfig(
            urlTemplate = "https://open.bigmodel.cn/api/paas/v4/audio/speech", apiKey = "", headers = emptyMap(),
            modelName = "glm-tts", voiceId = "tongtong"),
            voices("tongtong" to "彤彤", "chuichui" to "锤锤", "xiaochen" to "小陈", "jam" to "Jam",
                "kazi" to "卡兹", "douji" to "豆集", "luodo" to "洛朵"),
            "https://docs.bigmodel.cn/api-reference/模型-api/文本转语音", "云端按量计费，赠送额度与余额以控制台为准"),
        VoiceServiceType.SILICONFLOW_TTS to Preset("硅基流动 CosyVoice2", TtsHttpConfig(
            urlTemplate = "https://api.siliconflow.cn/v1/audio/speech", apiKey = "", headers = emptyMap(),
            modelName = "FunAudioLLM/CosyVoice2-0.5B", voiceId = "FunAudioLLM/CosyVoice2-0.5B:anna"),
            listOf("alex", "benjamin", "charles", "david", "anna", "bella", "claire", "diana").map {
                "FunAudioLLM/CosyVoice2-0.5B:$it" to it.replaceFirstChar(Char::uppercase)
            }, "https://docs.siliconflow.cn/docs/userguide/capabilities/text-to-speech", "按输入 UTF-8 字节计费；账户赠送余额不等于永久免费"),
        VoiceServiceType.ALIYUN_TTS to Preset("阿里云百炼 Qwen3-TTS", TtsHttpConfig(
            urlTemplate = "https://dashscope.aliyuncs.com/api/v1/services/aigc/multimodal-generation/generation", apiKey = "", headers = emptyMap(),
            modelName = "qwen3-tts-flash", voiceId = "Cherry"),
            voices("Cherry" to "芊悦 · 亲切自然", "Serena" to "苏瑶 · 温柔", "Ethan" to "晨煦 · 阳光男声",
                "Chelsie" to "千雪 · 二次元", "Momo" to "茉兔 · 撒娇搞怪", "Vivian" to "十三 · 可爱",
                "Moon" to "月白 · 帅气男声"),
            "https://help.aliyun.com/zh/model-studio/qwen-tts-api", "支持官方新客免费额度及按量付费；地域、模型和额度需在百炼控制台核对"),
        VoiceServiceType.VOLCENGINE_TTS to Preset("火山引擎 · 豆包语音 2.0", TtsHttpConfig(
            urlTemplate = "https://openspeech.bytedance.com/api/v3/tts/unidirectional", apiKey = "", headers = emptyMap(),
            resourceId = "seed-tts-2.0", voiceId = "zh_female_vv_uranus_bigtts"),
            voices("zh_female_vv_uranus_bigtts" to "Vivi · 豆包语音 2.0"),
            "https://docs.volcengine.com/docs/DoubaoVoice/unidirectional-streaming-text-to-speech-http?lang=zh",
            "需开通对应资源包；试用/付费额度及音色权限以控制台为准"),
        VoiceServiceType.XFYUN_TTS to Preset("讯飞 · 超拟人 Pro", TtsHttpConfig(
            urlTemplate = "wss://cbm01.cn-huabei-1.xf-yun.com/v1/private/mcd9m97e6", apiKey = "", headers = emptyMap(),
            voiceId = "x6_lingxiaoxuan_pro"),
            voices("x6_lingxiaoxuan_pro" to "聆小旋 Pro · 官方默认免费音色",
                "x6_lingfeiyi_pro" to "聆飞逸 Pro · 官方默认免费音色",
                "x6_lingxiaoyue_pro" to "聆小玥 Pro · 官方默认免费音色",
                "x6_lingyuzhao_pro" to "聆玉昭 Pro · 官方默认免费音色",
                "x6_lingyuyan_pro" to "聆玉言 Pro · 官方默认免费音色",
                "x6_lingxiaoxue_pro" to "聆小雪 Pro · 需核对音色授权"),
            "https://www.xfyun.cn/doc/spark/super%20smart-tts.html",
            "默认免费音色仍需开通超拟人产品及合成额度；其他音色可能单独收费。聆小璎助手 ID 不可冒充 Pro ID"),
    )

    fun title(type: VoiceServiceType): String = presets[type]?.title ?: when (type) {
        VoiceServiceType.SIMPLE_TTS -> "系统 TTS"
        VoiceServiceType.HTTP_TTS -> "自定义 HTTP"
        VoiceServiceType.VITS_TTS -> "VITS / Piper（本地）"
        VoiceServiceType.OPENAI_TTS -> "OpenAI TTS"
        VoiceServiceType.OPENAI_WS_TTS -> "OpenAI Realtime"
        VoiceServiceType.MINIMAX_TTS -> "MiniMax"
        VoiceServiceType.MIMO_TTS -> "小米 MiMo"
        VoiceServiceType.DOUBAO_TTS -> "豆包语音（旧 V1）"
        else -> type.name
    }

    fun voices(type: VoiceServiceType): List<Pair<String, String>> = presets[type]?.voices ?: when (type) {
        VoiceServiceType.OPENAI_TTS -> com.ai.assistance.operit.api.voice.OpenAIVoiceProvider.AVAILABLE_VOICES
        VoiceServiceType.OPENAI_WS_TTS -> OpenAIRealtimeVoiceProvider.AVAILABLE_VOICES
        VoiceServiceType.MINIMAX_TTS -> MiniMaxVoiceProvider.AVAILABLE_VOICES
        VoiceServiceType.MIMO_TTS -> MimoVoiceProvider.AVAILABLE_VOICES
        VoiceServiceType.DOUBAO_TTS -> DoubaoVoiceProvider.AVAILABLE_VOICES
        else -> emptyList()
    }.map { it.id to it.name }

    fun config(type: VoiceServiceType): TtsHttpConfig = presets[type]?.config ?: when (type) {
        VoiceServiceType.OPENAI_TTS -> TtsHttpConfig(urlTemplate = "https://api.openai.com/v1/audio/speech", apiKey = "", headers = emptyMap(), modelName = "tts-1", voiceId = "alloy")
        VoiceServiceType.OPENAI_WS_TTS -> TtsHttpConfig(urlTemplate = "wss://api.openai.com/v1/realtime", apiKey = "", headers = emptyMap(), modelName = "gpt-realtime", voiceId = "alloy")
        VoiceServiceType.MINIMAX_TTS -> TtsHttpConfig(urlTemplate = MiniMaxVoiceProvider.DEFAULT_ENDPOINT_URL, apiKey = "", headers = emptyMap(), modelName = MiniMaxVoiceProvider.DEFAULT_MODEL_NAME, voiceId = MiniMaxVoiceProvider.DEFAULT_VOICE_ID)
        VoiceServiceType.MIMO_TTS -> TtsHttpConfig(urlTemplate = MimoVoiceProvider.DEFAULT_ENDPOINT_URL, apiKey = "", headers = emptyMap(), modelName = MimoVoiceProvider.DEFAULT_MODEL_NAME, voiceId = MimoVoiceProvider.DEFAULT_VOICE_ID)
        VoiceServiceType.DOUBAO_TTS -> TtsHttpConfig(urlTemplate = DoubaoVoiceProvider.DEFAULT_ENDPOINT_URL, apiKey = "", headers = emptyMap(), voiceId = DoubaoVoiceProvider.DEFAULT_VOICE_ID)
        else -> com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.DEFAULT_HTTP_TTS_PRESET
    }

    fun validate(type: VoiceServiceType, config: TtsHttpConfig): String? {
        if ((type in presets && type !in setOf(VoiceServiceType.XFYUN_WEB_TTS, VoiceServiceType.DOUBAO_WEB_TTS)) || type == VoiceServiceType.OPENAI_TTS || type == VoiceServiceType.OPENAI_WS_TTS) {
            if (config.apiKey.isBlank()) return if (type == VoiceServiceType.XFYUN_TTS) "请填写 APIPassword，或 APIKey 与 APISecret" else "请填写 API Key"
            if (config.urlTemplate.isBlank()) return "请填写服务地址"
            if (config.voiceId.isBlank()) return "请选择音色或填写音色 ID"
        }
        if (type == VoiceServiceType.XFYUN_TTS && config.appId.isBlank()) return "请填写讯飞 AppID"
        if (type == VoiceServiceType.VOLCENGINE_TTS && config.resourceId.isBlank()) return "请填写火山资源 ID"
        return null
    }
}
