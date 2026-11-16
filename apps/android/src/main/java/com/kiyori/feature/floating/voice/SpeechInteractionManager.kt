package com.kiyori.feature.floating.voice

import android.content.Context
import android.content.Context.INPUT_METHOD_SERVICE
import android.content.Intent
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.ai.assistance.operit.util.WaifuMessageProcessor
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.TtsCleaner
import com.kiyori.runtime.api.speech.SpeechPrerollStore
import com.kiyori.runtime.api.speech.SpeechServiceFactory
import com.kiyori.runtime.api.speech.SpeechService
import com.kiyori.runtime.api.speech.WakePhraseSnapshot
import com.kiyori.runtime.api.voice.VoiceServiceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val TAG = "SpeechInteractionManager"

/**
 * 通用语音交互管理器
 * 封装了：语音识别、TTS、焦点获取、文本累积、静默检测等逻辑
 */
class SpeechInteractionManager(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    private val onSpeechResult: (String, Boolean) -> Unit, // (text, isFinal)
    private val onStateChange: (String) -> Unit, // 更新状态提示文本
    val speechService: SpeechService = SpeechServiceFactory.getInstance(context),
    private val prepareMicrophone: suspend () -> Unit = { prepareSpeechMicrophone(context) },
) {
    companion object {
        // 工厂返回同一识别服务；不同浮窗实例也必须通过同一操作链交接。
        private val captureOperations = SpeechCaptureOperations()
        private val playbackMutex = Mutex()
        private var playbackOwner: Any? = null
    }
    private val captureOwner = Any()
    private val playbackJobs = mutableSetOf<Job>()

    // ===== 状态 =====
    var isRecording by mutableStateOf(false)
        private set
    var isProcessingSpeech by mutableStateOf(false)
        private set
    var hasFocus by mutableStateOf(false)
        private set

    // 文本累积
    var userMessage by mutableStateOf("")
        private set
    private val transcript = SpeechTranscriptAccumulator()

    private var wakePhraseSnapshot: WakePhraseSnapshot? = null

    // 任务控制
    private var timeoutJob: Job? = null
    private var silenceTimeoutJob: Job? = null
    private var stopCompleted = false
    private var lastHandledResult: Pair<String, Boolean>? = null
    private var serviceStateJob: Job? = null

    // ===== 服务 =====
    val voiceService
        get() = VoiceServiceFactory.getInstance(context)
    private val inputMethodManager = context.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    // 暴露 Flow 给外部使用
    val volumeLevelFlow get() = speechService.volumeLevelFlow
    val recognitionResultFlow get() = speechService.recognitionResultFlow

    // ===== 初始化与清理 =====
    suspend fun initialize() {
        resetState()
        try {
            speechService.initialize()
            voiceService.initialize()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to initialize speech services", e)
        }
    }

    fun cleanup() {
        resetState()
        captureOperations.stop(captureOwner, coroutineScope) {
            releaseRecognition(cancel = true)
        }
        stopSpeaking()
    }

    private fun resetState() {
        isRecording = false
        isProcessingSpeech = false
        userMessage = ""
        transcript.clear()
        stopCompleted = false
        lastHandledResult = null
        wakePhraseSnapshot = null
        timeoutJob?.cancel()
        silenceTimeoutJob?.cancel()
        serviceStateJob?.cancel()
    }

    // ===== 焦点管理 =====
    fun requestFocus(view: View?): Boolean {
        if (view == null) {
            hasFocus = false
            return false
        }
        view.requestFocus()
        inputMethodManager.showSoftInput(view, 0)
        inputMethodManager.hideSoftInputFromWindow(view.windowToken, 0)
        hasFocus = true
        return true
    }

    fun releaseFocus(view: View?) {
        view?.let {
            inputMethodManager.hideSoftInputFromWindow(it.windowToken, 0)
        }
        hasFocus = false // 逻辑上释放，虽然物理上可能还在
    }

    // ===== 语音识别流程 =====

    fun startListening(onStartFailure: ((String) -> Unit)? = null) {
        if (isRecording) return
        if (!hasFocus) {
            onStartFailure?.invoke(context.getString(R.string.floating_cannot_get_focus))
            return
        }

        // 重置超时
        timeoutJob?.cancel()
        
        // 重置文本状态
        isRecording = true
        isProcessingSpeech = false
        userMessage = ""
        transcript.clear()
        stopCompleted = false
        lastHandledResult = null
        wakePhraseSnapshot = SpeechPrerollStore.consumePendingWakePhrase()
        onStateChange(context.getString(R.string.speech_stt_preparing))

        // 启动监听
        captureOperations.start(captureOwner, coroutineScope, releasePrevious = {
            releaseRecognition(cancel = true)
        }) {
            try {
                prepareMicrophone()

                var ok = false
                var attempt = 0
                while (!ok && attempt < 12) {
                    if (attempt > 0) {
                        delay(160)
                    }
                    ok = speechService.startRecognition(
                        languageCode = "zh-CN",
                        continuousMode = true,
                        partialResults = true
                    )
                    attempt++
                }

                if (!ok) {
                    isRecording = false
                    isProcessingSpeech = false
                    onStateChange(context.getString(R.string.floating_hold_microphone))
                    onStartFailure?.invoke(context.getString(R.string.floating_start_recording_failed))
                } else {
                    serviceStateJob?.cancel()
                    serviceStateJob = coroutineScope.launch {
                        speechService.recognitionStateFlow.collect { state ->
                            if (captureOperations.owns(captureOwner) && (isRecording || isProcessingSpeech)) {
                                when (state) {
                                    SpeechService.RecognitionState.PREPARING -> onStateChange(context.getString(R.string.speech_stt_preparing))
                                    SpeechService.RecognitionState.RECOGNIZING -> onStateChange(context.getString(R.string.floating_listening))
                                    SpeechService.RecognitionState.ERROR -> {
                                        resetState()
                                        onStateChange(context.getString(R.string.floating_start_recording_failed))
                                    }
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                isRecording = false
                isProcessingSpeech = false
                onStateChange(context.getString(R.string.floating_hold_microphone))
                onStartFailure?.invoke(e.message ?: context.getString(R.string.floating_start_recording_failed))
            }
        }

        // 监听结果流 (假设这是 ViewModel 或者外部调用者通过 collectLatest 连接到 handleRecognitionResult)
        // 注意：SpeechService 的结果是通过 Flow 发出的，这里我们需要一个桥接方式，
        // 或者让 ViewModel 监听 Flow 并调用这里的 handleRecognitionResult。
        // 为了简化，这里我们假设 ViewModel 负责监听 SpeechService 的 Flow 并调用本类的 handleRecognitionResult
    }

    fun stopListening(isCancel: Boolean) {
        if (!isRecording && !(isCancel && isProcessingSpeech)) return
        isRecording = false
        silenceTimeoutJob?.cancel()
        timeoutJob?.cancel()

        if (isCancel) {
            // 同步撤销结果资格；取消服务的挂起期间也不能接受迟到最终识别。
            resetState()
            onStateChange(context.getString(R.string.floating_hold_microphone))
            captureOperations.stop(captureOwner, coroutineScope) {
                releaseRecognition(cancel = true)
            }
        } else {
            isProcessingSpeech = true
            onStateChange(context.getString(R.string.floating_recognizing))
            val stopJob = captureOperations.stop(captureOwner, coroutineScope, releaseOwner = false, nonCancellableRelease = false) {
                try { releaseRecognition(cancel = false) }
                catch (cancelled: CancellationException) {
                    // 等最终网络结果可取消，释放资源不可取消，避免取消按钮排队等待整次转写。
                    withContext(NonCancellable) { releaseRecognition(cancel = true) }
                    throw cancelled
                }
            }
            coroutineScope.launch {
                stopJob?.join()
                if (captureOperations.owns(captureOwner) && isProcessingSpeech) {
                    stopCompleted = true
                    // 结果 collector 可能先于 stop 返回运行；只在停止真正完成后提交已确认文字。
                    // 不能在 stop 挂起时把上一个分句的 final 当作整次录音结束。
                    if (speechService.currentState == SpeechService.RecognitionState.ERROR) {
                        resetState()
                        onStateChange(context.getString(R.string.floating_start_recording_failed))
                    } else {
                        val final = speechService.recognitionResultFlow.value
                        if (speechService.currentState == SpeechService.RecognitionState.IDLE && final.isFinal) {
                            if (lastHandledResult != (final.text to true)) handleRecognitionResult(final.text, true)
                            else finalizeSpeechInput()
                        } else startFallbackTimeout()
                    }
                }
            }
        }
    }

    private suspend fun releaseRecognition(cancel: Boolean): Boolean {
        return try {
            if (cancel) speechService.cancelRecognition() else speechService.stopRecognition()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.e(TAG, "Failed to release speech capture", error)
            if (captureOperations.owns(captureOwner)) {
                resetState()
                onStateChange(context.getString(R.string.floating_start_recording_failed))
            }
            false
        }
    }

    // 处理识别结果
    fun handleRecognitionResult(resultText: String, isFinal: Boolean, autoSendSilence: Boolean = false) {
        if (!captureOperations.owns(captureOwner)) return
        val effectiveText = stripWakePhrasePrefixIfNeeded(resultText)
        if (!isRecording && !isProcessingSpeech) return
        lastHandledResult = resultText to isFinal
        transcript.accept(effectiveText, isFinal)
        userMessage = transcript.text
        if (isRecording && autoSendSilence && effectiveText.isNotBlank()) {
            silenceTimeoutJob?.cancel()
            silenceTimeoutJob = coroutineScope.launch {
                delay(2000)
                // 静默仅请求停止采集，仍等待 provider 的最终确认，不能直接提交 partial。
                stopListening(isCancel = false)
            }
        } else if (isProcessingSpeech && isFinal && stopCompleted) {
            timeoutJob?.cancel()
            finalizeSpeechInput()
        }
    }

    private fun stripWakePhrasePrefixIfNeeded(text: String): String {
        val snapshot = wakePhraseSnapshot ?: return text
        if (text.isBlank()) return text

        val leadingRegex = Regex("^[\\s\\p{Punct}，。！？；：、“”‘’【】（）()\\[\\]{}<>《》]+")
        val leadingMatch = leadingRegex.find(text)
        val startIdx = leadingMatch?.value?.length ?: 0
        val trimmed = text.substring(startIdx)

        if (trimmed.isBlank()) return text

        if (snapshot.regexEnabled) {
            return try {
                val m = Regex(snapshot.phrase).find(trimmed)
                if (m != null && m.range.first == 0) {
                    val remainder = trimmed.substring(m.value.length)
                    remainder.replaceFirst(leadingRegex, "")
                } else {
                    text
                }
            } catch (_: Exception) {
                text
            }
        }

        val phrase = snapshot.phrase
        if (phrase.isBlank()) return text
        return if (trimmed.startsWith(phrase)) {
            val remainder = trimmed.substring(phrase.length)
            remainder.replaceFirst(leadingRegex, "")
        } else {
            text
        }
    }

    private fun startFallbackTimeout() {
        timeoutJob = coroutineScope.launch {
            delay(3000)
            if (isProcessingSpeech) {
                if (speechService.currentState == SpeechService.RecognitionState.IDLE &&
                    speechService.recognitionResultFlow.value.isFinal) finalizeSpeechInput()
                else {
                    AppLogger.w(TAG, "Final recognition result was not delivered")
                    resetState()
                    onStateChange(context.getString(R.string.floating_didnt_hear_clearly))
                }
            }
        }
    }

    private fun finalizeSpeechInput() {
        isProcessingSpeech = false
        isRecording = false
        silenceTimeoutJob?.cancel()
        val text = transcript.finalText
        
        if (text.isNotBlank()) {
            onSpeechResult(text, true)
            onStateChange(context.getString(R.string.floating_thinking_2))
        } else {
            onStateChange(context.getString(R.string.floating_didnt_hear_clearly))
        }

        // 如果不是静默超时触发的，重置文本（静默超时可能意味着这一句结束，准备下一句，或者直接发送）
        // 这里我们统一重置，因为 onSpeechResult 通常会触发发送
        userMessage = ""
        transcript.clear()
    }
    
    // ===== TTS 辅助 =====
    
    fun speak(text: String, interrupt: Boolean = true): Job? {
        if (text.isBlank()) return null
        if (interrupt) playbackJobs.toList().forEach { it.cancel() }
        playbackOwner = captureOwner
        val job = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                playbackMutex.withLock {
                    if (playbackOwner === captureOwner) voiceService.speak(text, interrupt)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "TTS Error", e)
            }
        }
        playbackJobs.add(job)
        job.invokeOnCompletion { playbackJobs.remove(job) }
        return job
    }

    fun stopSpeaking(): Job {
        playbackJobs.toList().forEach { it.cancel() }
        return coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                // 检查与 stop 同处串行区间，旧页面的迟到清理不能停止新页面的朗读。
                playbackMutex.withLock {
                    if (playbackOwner !== captureOwner) return@withLock
                    playbackOwner = null
                    try {
                        voiceService.stop()
                    } catch (error: Exception) {
                        AppLogger.e(TAG, "Failed to stop TTS playback", error)
                    }
                }
            }
        }
    }
    
    fun cleanTextForTts(text: String, regexs: List<String>): String {
        return WaifuMessageProcessor.cleanContentForWaifu(TtsCleaner.cleanForSpeech(text, regexs))
    }
}

private suspend fun prepareSpeechMicrophone(context: Context) {
    try {
        AIForegroundService.ensureMicrophoneForeground(context, forceStart = true)
    } catch (error: Exception) {
        AppLogger.w(TAG, "Failed to request microphone foreground", error)
    }
    try {
        context.startService(Intent(context, AIForegroundService::class.java).apply {
            action = AIForegroundService.ACTION_PREPARE_WAKE_HANDOFF
        })
    } catch (error: Exception) {
        AppLogger.w(TAG, "Failed to request wake handoff prepare", error)
    }
    // 唤醒识别服务需要先释放麦克风；该交接等待不属于在线转写的结果等待。
    delay(180)
}
