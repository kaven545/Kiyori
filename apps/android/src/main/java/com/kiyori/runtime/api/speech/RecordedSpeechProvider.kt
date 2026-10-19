package com.kiyori.runtime.api.speech

import android.content.Context
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 在线引擎复用采集和释放生命周期；配置各自处理，initialize 不联网。 */
internal abstract class RecordedSpeechProvider(private val context: Context) : SpeechService {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stopped = AtomicBoolean(false)
    private var job: Job? = null
    private val state = MutableStateFlow(SpeechService.RecognitionState.UNINITIALIZED)
    private val initialized = MutableStateFlow(false)
    private val result = MutableStateFlow(SpeechService.RecognitionResult(""))
    private val error = MutableStateFlow(SpeechService.RecognitionError(0, ""))
    private val volume = MutableStateFlow(0f)
    override val recognitionStateFlow = state.asStateFlow()
    override val isInitialized = initialized.asStateFlow()
    override val recognitionResultFlow = result.asStateFlow()
    override val recognitionErrorFlow = error.asStateFlow()
    override val volumeLevelFlow = volume.asStateFlow()
    override val currentState get() = state.value
    override val isRecognizing get() = state.value == SpeechService.RecognitionState.RECOGNIZING

    override suspend fun initialize(): Boolean {
        if (!initialized.value) {
            initialized.value = true
            state.value = SpeechService.RecognitionState.IDLE
        }
        return true
    }

    override suspend fun startRecognition(languageCode: String, continuousMode: Boolean, partialResults: Boolean, audioSource: Int): Boolean {
        if (job?.isActive == true) return false
        initialize()
        stopped.set(false)
        result.value = SpeechService.RecognitionResult("")
        error.value = SpeechService.RecognitionError(0, "")
        state.value = SpeechService.RecognitionState.RECOGNIZING
        job = scope.launch {
            var pcm: File? = null
            try {
                val audio = File.createTempFile("speech-recording-", ".pcm", context.cacheDir).also { pcm = it }
                SpeechAudioInput.record(audio, stopped, audioSource) { level, _ -> volume.value = level }
                volume.value = 0f
                state.value = SpeechService.RecognitionState.PROCESSING
                result.value = SpeechService.RecognitionResult(transcribePcm(audio, languageCode), isFinal = true)
                state.value = SpeechService.RecognitionState.IDLE
            } catch (timeout: TimeoutCancellationException) {
                state.value = SpeechService.RecognitionState.ERROR
                error.value = SpeechService.RecognitionError(-1, "语音服务响应超时")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                state.value = SpeechService.RecognitionState.ERROR
                error.value = SpeechService.RecognitionError(-1, failure.message ?: "在线语音识别失败")
            } finally {
                pcm?.delete()
                volume.value = 0f
            }
        }
        return true
    }

    override suspend fun stopRecognition(): Boolean {
        if (!isRecognizing) return false
        stopped.set(true)
        job?.join()
        return currentState == SpeechService.RecognitionState.IDLE
    }

    override suspend fun cancelRecognition() {
        job?.cancelAndJoin()
        job = null
        volume.value = 0f
        state.value = if (initialized.value) SpeechService.RecognitionState.IDLE else SpeechService.RecognitionState.UNINITIALIZED
    }

    override fun shutdown() {
        scope.cancel()
        initialized.value = false
        volume.value = 0f
        state.value = SpeechService.RecognitionState.UNINITIALIZED
    }


    override suspend fun recognize(audioData: FloatArray) = withContext(Dispatchers.IO) {
        require(audioData.isNotEmpty() && audioData.size.toLong() * 2 <= SpeechPcmAudio.MAX_BYTES)
        val pcm = File.createTempFile("speech-audio-", ".pcm", context.cacheDir)
        try {
            pcm.outputStream().use { stream ->
                audioData.forEach { sample ->
                    require(sample.isFinite())
                    val value = (sample.coerceIn(-1f, 1f) * 32767).toInt()
                    stream.write(value and 255)
                    stream.write((value shr 8) and 255)
                }
            }
            state.value = SpeechService.RecognitionState.PROCESSING
            result.value = SpeechService.RecognitionResult(transcribePcm(pcm), isFinal = true)
            state.value = SpeechService.RecognitionState.IDLE
        } finally {
            pcm.delete()
        }
    }
}
