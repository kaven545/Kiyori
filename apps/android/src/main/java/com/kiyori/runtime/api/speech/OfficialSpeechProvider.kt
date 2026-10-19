package com.kiyori.runtime.api.speech

import android.content.Context
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences.SttHttpConfig
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import com.kiyori.runtime.api.speech.SpeechServiceFactory.SpeechServiceType
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

internal class OfficialSpeechProvider(context: Context, private val type: SpeechServiceType, private val config: SttHttpConfig) :
    RecordedSpeechProvider(context) {
    private val client by lazy {
        OkHttpClient.Builder().applyKiyoriNetworkProxy(KiyoriNetworkModule.AI_SERVICES)
            .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS).build()
    }
    override suspend fun transcribePcm(file: File, languageCode: String, onProgress: (Float) -> Unit): String =
        withContext(Dispatchers.IO) {
            require(OfficialSttPresets.configurationProblem(type, config) == null) { "语音服务配置无效，请检查端点及鉴权字段" }
            OfficialSttPresets.validateInput(type, file)
            if (type == SpeechServiceType.VOLCENGINE_STT || type == SpeechServiceType.XFYUN_STT)
                OfficialStreamingSttClient(client).transcribe(type, config, file, languageCode, onProgress)
            else OfficialHttpSttClient(client).transcribe(type, config, file, languageCode).also { onProgress(1f) }
        }
    override suspend fun getSupportedLanguages(): List<String> =
        if (type == SpeechServiceType.TENCENT_STT) emptyList() else listOf("zh", "en")
}
