package com.kiyori.feature.toolbox.screens.speechtotext

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.kiyori.runtime.api.speech.SpeechAudioInput
import com.kiyori.runtime.api.speech.SpeechPcmAudio
import com.kiyori.runtime.api.speech.SpeechServiceFactory
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class TranscriptionPhase { IDLE, PREPARING, RECORDING, DECODING, TRANSCRIBING, CANCELLING }

internal data class TranscriptionState(
    val phase: TranscriptionPhase = TranscriptionPhase.IDLE,
    val text: String = "",
    val interimText: String = "",
    val error: String? = null,
    val elapsedMillis: Long = 0,
    val volume: Float = 0f,
    val progress: Float? = null,
    val activeProfile: SpeechServiceProfilesPreferences.SttProfile? = null,
    val microphoneDenied: Boolean = false,
) {
    val busy get() = phase != TranscriptionPhase.IDLE
}

/** 正文与每次任务的唯一 owner；配置继续由原 DataStore 持有。 */
internal class SpeechToTextViewModel internal constructor(
    application: Application,
    private val operations: SpeechTranscriptionOperations,
    private val io: CoroutineDispatcher,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, SpeechTranscriptionOperations(), Dispatchers.IO)
    private val mutableState = MutableStateFlow(TranscriptionState())
    val state = mutableState.asStateFlow()
    private var task: Job? = null
    private var stopped = AtomicBoolean(false)
    private var exportText: String? = null

    fun prepareExport() { exportText = mutableState.value.text }
    fun takeExport(): String? = exportText.also { exportText = null }

    fun editText(text: String) {
        mutableState.update { if (it.busy) it else it.copy(text = text) }
    }

    fun clear() {
        if (mutableState.value.busy) return
        exportText = null
        mutableState.value = TranscriptionState()
    }

    fun reportError(message: String) { mutableState.update { it.copy(error = message, microphoneDenied = false) } }
    fun reportMicrophoneDenied(message: String) {
        mutableState.update { if (it.busy) it else it.copy(error = message, microphoneDenied = true) }
    }
    fun onMicrophoneGranted() {
        mutableState.update { if (it.microphoneDenied) it.copy(error = null, microphoneDenied = false) else it }
    }
    fun dismissError() { mutableState.update { it.copy(error = null, microphoneDenied = false) } }

    fun start(profile: SpeechServiceProfilesPreferences.SttProfile, language: String, uri: Uri? = null) {
        if (mutableState.value.busy) return
        stopped = AtomicBoolean(false)
        mutableState.update { it.copy(phase = if (uri == null) TranscriptionPhase.PREPARING else TranscriptionPhase.DECODING,
            activeProfile = profile, interimText = "", error = null, microphoneDenied = false,
            elapsedMillis = 0, volume = 0f, progress = null) }
        val stopSignal = stopped
        // 立即进入 try/finally；紧接 start 的导航取消也必须完成清理并恢复 IDLE。
        task = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            var directory: File? = null
            var service: com.kiyori.runtime.api.speech.SpeechService? = null
            try {
                val result = withContext(io) {
                    directory = File(getApplication<Application>().cacheDir, "speech-task-${UUID.randomUUID()}").also {
                        check(it.mkdir()) { "无法创建语音临时目录" }
                    }
                    val root = checkNotNull(directory)
                    val engine = operations.createService(getApplication(), profile)
                    service = engine
                    if (uri == null && engine.supportsStreamingPcm) {
                        val pcmFlow = flow {
                            operations.recordStream(File(root, "audio.pcm"), stopSignal, { emit(it) }) { level, elapsed ->
                                mutableState.update { it.copy(volume = level, elapsedMillis = elapsed,
                                    phase = if (it.phase == TranscriptionPhase.PREPARING) TranscriptionPhase.RECORDING else it.phase) }
                            }
                            mutableState.update { it.copy(phase = TranscriptionPhase.TRANSCRIBING, volume = 0f) }
                        }.buffer(8)
                        return@withContext if (engine.supportsStreamingPcmPartial) {
                            engine.transcribePcmStream(pcmFlow, language) { partial ->
                                // 仅用于实时预览区展示，严禁写入最终正文 state.text。
                                mutableState.update { current ->
                                    if (current.busy) current.copy(interimText = partial) else current
                                }
                            }
                        } else {
                            engine.transcribePcmStream(pcmFlow, language)
                        }
                    }
                    val pcm = if (uri == null) {
                        File(root, "audio.pcm").also { output ->
                            operations.record(output, stopSignal) { level, elapsed ->
                                mutableState.update { it.copy(volume = level, elapsedMillis = elapsed,
                                    phase = if (it.phase == TranscriptionPhase.PREPARING) TranscriptionPhase.RECORDING else it.phase) }
                            }
                        }
                    } else operations.decode(getApplication(), uri, root)
                    currentCoroutineContext().ensureActive()
                    mutableState.update { it.copy(phase = TranscriptionPhase.TRANSCRIBING, volume = 0f,
                        elapsedMillis = SpeechPcmAudio.validate(pcm) / 32) }
                    engine.transcribePcm(pcm, language) { progress ->
                        mutableState.update { it.copy(progress = progress.coerceIn(0f, 1f)) }
                    }
                }
                // 回到主线程后一次性提交正文，取消与结果提交按同一线程顺序判定。
                currentCoroutineContext().ensureActive()
                check(result.isNotBlank()) { "没有识别到文字，请检查音频内容" }
                mutableState.update { it.copy(text = appendTranscription(it.text, result)) }
            } catch (timeout: TimeoutCancellationException) {
                // 服务内部阶段超时必须可见；它与用户主动取消使用相同的协程异常基类。
                mutableState.update { it.copy(error = "语音服务响应超时，请检查网络或选择更短的音频") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // 不记录 URI、端点、正文或供应商原始响应，避免将个人音频信息写入日志。
                mutableState.update { it.copy(error = error.message ?: "语音转写失败，请检查服务与音频") }
            } finally {
                try { service?.shutdown() } catch (error: Exception) {
                    mutableState.update { it.copy(error = "语音服务资源释放失败，请重新打开工作台") }
                } finally {
                    // 仅清理本任务刚创建的私有 UUID 目录，原始 content URI 从未写入或删除。
                    // 保持主线程清理尾声不可取消；否则 IO 返回时的取消检查会跳过 IDLE 发布。
                    withContext(NonCancellable) {
                        try { withContext(io) { directory?.deleteRecursively() } }
                        finally { mutableState.update { it.copy(phase = TranscriptionPhase.IDLE, interimText = "", volume = 0f, progress = null, activeProfile = null) } }
                    }
                }
            }
        }
    }

    fun finishRecording() {
        if (mutableState.value.phase == TranscriptionPhase.RECORDING) {
            mutableState.update { it.copy(phase = TranscriptionPhase.TRANSCRIBING, volume = 0f) }
            stopped.set(true)
        }
    }

    fun cancel() {
        if (!mutableState.value.busy) return
        mutableState.update { it.copy(phase = TranscriptionPhase.CANCELLING) }
        task?.cancel()
    }
}

internal class SpeechTranscriptionOperations(
    val recordStream: suspend (File, AtomicBoolean, suspend (ByteArray) -> Unit, (Float, Long) -> Unit) -> Unit = { file, stop, audio, level ->
        SpeechAudioInput.record(file, stop, onAudio = audio, onLevel = level)
    },
    val record: suspend (File, AtomicBoolean, (Float, Long) -> Unit) -> Unit = { file, stop, level ->
        SpeechAudioInput.record(file, stop, onLevel = level)
    },
    val decode: suspend (Application, Uri, File) -> File = { app, uri, root -> SpeechAudioInput.decode(app, uri, root) },
    val createService: (Application, SpeechServiceProfilesPreferences.SttProfile) -> com.kiyori.runtime.api.speech.SpeechService = { app, profile ->
        SpeechServiceFactory.createSpeechService(app, profile)
    },
)

internal fun appendTranscription(previous: String, result: String): String =
    if (previous.isBlank()) result.trim() else previous.trimEnd() + "\n\n" + result.trim()
