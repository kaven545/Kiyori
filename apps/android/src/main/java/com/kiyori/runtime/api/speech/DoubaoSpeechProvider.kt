package com.kiyori.runtime.api.speech

import android.content.Context
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient

/** 工具箱文件转写与助手录音入口共用同一豆包客户端。 */
internal class DoubaoSpeechProvider(context: Context) : RecordedSpeechProvider(context) {
    private val account = com.kiyori.platform.accounts.doubao.DoubaoAccountRepository.getInstance(context)
    private val client by lazy {
        DoubaoAsrClient(OkHttpClient.Builder().applyKiyoriNetworkProxy(KiyoriNetworkModule.AI_SERVICES)
            .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS).build(), cookieProvider = { account.credential() })
    }
    override suspend fun transcribePcm(file: File, languageCode: String, onProgress: (Float) -> Unit): String =
        withContext(Dispatchers.IO) { client.transcribe(file, onProgress) }

    override suspend fun getSupportedLanguages(): List<String> = listOf("auto")

    override val supportsStreamingPcm = true
    override val supportsStreamingPcmPartial = true
    override suspend fun transcribePcmStream(audio: Flow<ByteArray>, languageCode: String): String =
        transcribePcmStream(audio, languageCode) {}

    override suspend fun transcribePcmStream(
        audio: Flow<ByteArray>,
        languageCode: String,
        onPartial: (String) -> Unit,
    ): String = withContext(Dispatchers.IO) { client.transcribeStream(audio, onPartial) }
}
