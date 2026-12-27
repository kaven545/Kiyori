package com.kiyori.runtime.api.voice.relay

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.kiyori.platform.lifecycle.MainApplicationInitialization
import com.kiyori.platform.logging.KiyoriLogger
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Android 系统级 TTS 引擎服务（TTS 中转器）：
 * 任何外部应用（阅读器、浏览器、无障碍、翻译软件等）只需在系统 TTS 设置中选用
 * 「Kiyori 语音引擎」，即可直接调用 Kiyori 统一管理的云端 / HTTP / 本地 VITS 语音配置。
 */
class KiyoriTtsRelayService : TextToSpeechService() {
    companion object {
        private const val TAG = "KiyoriTtsRelayService"
        private val SUPPORTED_LANGUAGES = setOf(
            "zho", "zh", "cmn", "eng", "en", "jpn", "ja", "kor", "ko",
            "fra", "fr", "deu", "de", "spa", "es", "rus", "ru", "por", "pt",
        )
    }

    private val stopRequested = AtomicBoolean(false)
    @Volatile
    private var activeJob: Job? = null
    @Volatile
    private var selectedVoiceName: String? = null
    @Volatile
    private var currentLanguage: Array<String> = arrayOf("zho", "CHN", "")

    override fun onCreate() {
        super.onCreate()
        (application as? MainApplicationInitialization)?.initializeMainApplication()
    }

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val code = lang?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (code.isEmpty() || code in SUPPORTED_LANGUAGES) {
            return if (!country.isNullOrBlank()) {
                TextToSpeech.LANG_COUNTRY_AVAILABLE
            } else {
                TextToSpeech.LANG_AVAILABLE
            }
        }
        // 大多数云端多语种 TTS 均支持混合语种朗读
        return TextToSpeech.LANG_AVAILABLE
    }

    override fun onGetLanguage(): Array<String> = currentLanguage

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val l = lang?.trim()?.ifBlank { "zho" } ?: "zho"
        val c = country?.trim().orEmpty()
        val v = variant?.trim().orEmpty()
        currentLanguage = arrayOf(l, c, v)
        return onIsLanguageAvailable(l, c, v)
    }

    override fun onGetVoices(): MutableList<Voice> {
        val voices = mutableListOf<Voice>()
        val profiles = runCatching {
            runBlocking { SpeechServiceProfilesPreferences(applicationContext).ttsProfilesSnapshotFlow.first().profiles }
        }.getOrDefault(emptyList())
        profiles.forEach { profile ->
            val locale = profile.httpConfig.localeTag
                .takeIf { it.isNotBlank() }
                ?.let { Locale.forLanguageTag(it) }
                ?: Locale.SIMPLIFIED_CHINESE
            val isLocal = profile.serviceType ==
                com.kiyori.runtime.api.voice.VoiceServiceFactory.VoiceServiceType.VITS_TTS
            voices += Voice(
                KiyoriTtsRelayEngine.voiceNameForProfile(profile.id),
                locale,
                Voice.QUALITY_HIGH,
                Voice.LATENCY_NORMAL,
                !isLocal,
                emptySet(),
            )
        }
        if (voices.isEmpty()) {
            voices += Voice(
                KiyoriTtsRelayEngine.DEFAULT_VOICE_NAME,
                Locale.SIMPLIFIED_CHINESE,
                Voice.QUALITY_HIGH,
                Voice.LATENCY_NORMAL,
                true,
                emptySet(),
            )
        }
        return voices
    }

    override fun onIsValidVoiceName(voiceName: String?): Int {
        if (voiceName.isNullOrBlank()) return TextToSpeech.ERROR
        return if (KiyoriTtsRelayEngine.profileIdFromVoiceName(voiceName) != null ||
            voiceName == KiyoriTtsRelayEngine.DEFAULT_VOICE_NAME
        ) {
            TextToSpeech.SUCCESS
        } else {
            TextToSpeech.ERROR
        }
    }

    override fun onLoadVoice(voiceName: String?): Int {
        selectedVoiceName = voiceName?.takeIf { it.isNotBlank() }
        return TextToSpeech.SUCCESS
    }

    override fun onStop() {
        stopRequested.set(true)
        activeJob?.cancel()
    }

    override fun onSynthesizeText(request: SynthesisRequest?, callback: SynthesisCallback?) {
        if (request == null || callback == null) return
        stopRequested.set(false)
        val text = request.charSequenceText?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            callback.start(24_000, AudioFormat.ENCODING_PCM_16BIT, 1)
            callback.done()
            return
        }

        val tempFile = File(cacheDir, "sys-tts-${UUID.randomUUID()}.audio")
        try {
            runBlocking {
                activeJob = coroutineContext[Job]
                val config = KiyoriTtsRelayPreferences(applicationContext).getConfig()
                if (!config.systemTtsEnabled) {
                    callback.error(TextToSpeech.ERROR_SERVICE)
                    return@runBlocking
                }
                val rateScale = (request.speechRate.coerceIn(25, 400) / 100f)
                val pitchScale = (request.pitch.coerceIn(25, 300) / 100f)
                val voiceHint = request.voiceName?.takeIf { it.isNotBlank() } ?: selectedVoiceName
                val result = KiyoriTtsRelayEngine.synthesizeToAudioFile(
                    context = applicationContext,
                    rawText = text,
                    source = TtsRelaySource.SYSTEM_TTS,
                    profileHint = voiceHint,
                    rateOverride = rateScale,
                    pitchOverride = pitchScale,
                    outputFile = tempFile,
                    preferMp3 = false,
                    rejectSimpleTtsRecursion = true,
                )
                if (stopRequested.get()) {
                    callback.done()
                    return@runBlocking
                }
                var callbackStarted = false
                KiyoriTtsRelayEngine.decodeAudioFileToPcm16(
                    audioFile = result.file,
                    isCancelled = { stopRequested.get() },
                    onFormat = { sampleRate, channels ->
                        if (!stopRequested.get()) {
                            callback.start(sampleRate, AudioFormat.ENCODING_PCM_16BIT, channels)
                            callbackStarted = true
                        }
                    },
                    onPcmChunk = { bytes, length ->
                        if (callbackStarted && !stopRequested.get()) {
                            val maxBuf = callback.maxBufferSize.coerceAtLeast(1024)
                            var offset = 0
                            while (offset < length && !stopRequested.get()) {
                                val step = minOf(maxBuf, length - offset)
                                val ret = callback.audioAvailable(bytes, offset, step)
                                if (ret != TextToSpeech.SUCCESS) {
                                    stopRequested.set(true)
                                    break
                                }
                                offset += step
                            }
                        }
                    },
                )
                if (!callbackStarted && !stopRequested.get()) {
                    callback.error(TextToSpeech.ERROR_OUTPUT)
                } else {
                    callback.done()
                }
            }
        } catch (_: CancellationException) {
            runCatching { callback.done() }
        } catch (error: Exception) {
            KiyoriLogger.w(TAG, "System TTS relay failed: ${KiyoriTtsRelayEngine.sanitizeError(error)}")
            runCatching { callback.error(TextToSpeech.ERROR_SYNTHESIS) }
        } finally {
            activeJob = null
            tempFile.delete()
        }
    }
}
