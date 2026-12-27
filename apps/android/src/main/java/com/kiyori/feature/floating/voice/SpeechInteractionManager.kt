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
import com.kiyori.data.preferences.SttPostProcessPreferences
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.TtsCleaner
import com.kiyori.runtime.api.speech.SpeechPrerollStore
import com.kiyori.runtime.api.speech.SpeechServiceFactory
import com.kiyori.runtime.api.speech.SpeechService
import com.kiyori.runtime.api.speech.SpeechService.RecognitionResult
import com.kiyori.runtime.api.speech.SttTranscriptPostProcessor
import com.kiyori.runtime.api.speech.WakePhraseSnapshot
import com.kiyori.runtime.api.voice.QueuedSpeechService
import com.kiyori.runtime.api.voice.VoiceServiceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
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
    private val onNoSpeech: (() -> Unit)? = null,
    private val onError: ((String) -> Unit)? = null,
) {
    companion object {
        // 工厂返回同一识别服务；不同浮窗实例也必须通过同一操作链交接。
        private val captureOperations = SpeechCaptureOperations()
        private val playbackMutex = Mutex()
        private var playbackOwner: Any? = null
        // 能量门限语音端点检测：用于无流式 partial 引擎在免提通话中自动结束录音。
        private const val SPEECH_ACTIVE_VOLUME_THRESHOLD = 0.16f
        private const val SPEECH_KEEPALIVE_VOLUME_THRESHOLD = 0.11f
        private const val SPEECH_START_SUSTAIN_MS = 140L
        private const val SPEECH_END_SILENCE_MS = 950L
        private const val PARTIAL_AUTO_SEND_SILENCE_MS = 1150L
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
    private var volumeSilenceJob: Job? = null
    private var stopCompleted = false
    private var captureEpoch = 0L
    private var captureReady = false
    private var lastOffered: RecognitionResult? = null
    private var delivering: RecognitionResult? = null
    private var lastAccepted: RecognitionResult? = null
    private var serviceStateJob: Job? = null
    private var postProcessPrefsJob: Job? = null
    @Volatile
    private var postProcessOptions: SttTranscriptPostProcessor.Options? = null

    // ===== 服务 =====
    val voiceService
        get() = VoiceServiceFactory.getInstance(context)
    private val inputMethodManager = context.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    // 暴露 Flow 给外部使用
    val volumeLevelFlow get() = speechService.volumeLevelFlow
    // 全屏收集者同步检查外放、耳机、尾音及指纹。只有它在本次分发内交回帧才算准入。
    // 按服务快照实例只交付一次，重订阅不得在尾窗过后再审同一个被拒终帧。
    val recognitionResultFlow = flow<RecognitionResult> {
        speechService.recognitionResultFlow.collect { frame ->
            val epoch = captureEpoch
            if (!captureReady || !ownsCapture(epoch) || lastOffered === frame) return@collect
            lastOffered = frame
            delivering = frame
            try {
                emit(frame)
            } finally {
                if (epoch == captureEpoch) delivering = null
            }
        }
    }

    private fun ownsCapture(epoch: Long): Boolean =
        epoch == captureEpoch && captureOperations.owns(captureOwner) && (isRecording || isProcessingSpeech)

    // ===== 初始化与清理 =====
    suspend fun initialize() {
        resetState()
        postProcessPrefsJob?.cancel()
        val appCtx = runCatching { context.applicationContext }.getOrNull()
        if (appCtx != null) {
            postProcessPrefsJob = coroutineScope.launch {
                runCatching {
                    SttPostProcessPreferences(appCtx).optionsFlow.collect { options ->
                        postProcessOptions = options
                    }
                }
            }
        }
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
        postProcessPrefsJob?.cancel()
        postProcessPrefsJob = null
        resetState()
        captureOperations.stop(captureOwner, coroutineScope) {
            releaseRecognition(cancel = true)
        }
        stopSpeaking()
    }

    private fun resetState() {
        captureEpoch++
        captureReady = false
        isRecording = false
        isProcessingSpeech = false
        userMessage = ""
        transcript.clear()
        stopCompleted = false
        lastOffered = null
        delivering = null
        lastAccepted = null
        wakePhraseSnapshot = null
        timeoutJob?.cancel()
        silenceTimeoutJob?.cancel()
        volumeSilenceJob?.cancel()
        serviceStateJob?.cancel()
    }

    // ===== 焦点管理 =====
    fun requestFocus(view: View?): Boolean {
        if (view == null) {
            hasFocus = false
            return false
        }
        // 只申请视图焦点并收起可能残留的软键盘，不再先弹出再隐藏输入法以免屏幕闪动。
        view.requestFocus()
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

    private fun readServiceErrorMessage(): String {
        val raw = runCatching { speechService.recognitionErrorFlow?.value?.message }.getOrNull()?.trim().orEmpty()
        return raw.ifBlank { context.getString(R.string.floating_start_recording_failed) }
    }

    // ===== 语音识别流程 =====

    fun startListening(
        onStartFailure: ((String) -> Unit)? = null,
        autoEndOnSilence: Boolean = false,
    ): Boolean {
        if (isRecording || isProcessingSpeech) return false
        resetState()
        val epoch = captureEpoch
        isRecording = true
        wakePhraseSnapshot = SpeechPrerollStore.consumePendingWakePhrase()
        onStateChange(context.getString(R.string.speech_stt_preparing))

        // 启动监听
        captureOperations.start(captureOwner, coroutineScope, releasePrevious = {
            releaseRecognition(cancel = true, epoch = epoch)
        }) {
            try {
                prepareMicrophone()

                var ok = false
                var attempt = 0
                while (!ok && attempt < 12) {
                    if (attempt > 0) {
                        delay(160)
                    }
                    if (!ownsCapture(epoch) || !isRecording) return@start
                    ok = speechService.startRecognition(
                        languageCode = "zh-CN",
                        continuousMode = true,
                        partialResults = true
                    )
                    attempt++
                }

                if (!ownsCapture(epoch) || !isRecording) return@start
                if (!ok) {
                    val errorMsg = readServiceErrorMessage()
                    resetState()
                    onStateChange(errorMsg)
                    onStartFailure?.invoke(errorMsg)
                    onError?.invoke(errorMsg)
                } else {
                    // 提供方启动时重置结果。准备期间已留在 StateFlow 中的帧无法证明属于本轮。
                    lastOffered = speechService.recognitionResultFlow.value
                    captureReady = true
                    serviceStateJob = coroutineScope.launch {
                        speechService.recognitionStateFlow.collect { state ->
                            if (ownsCapture(epoch)) {
                                when (state) {
                                    SpeechService.RecognitionState.PREPARING -> onStateChange(context.getString(R.string.speech_stt_preparing))
                                    SpeechService.RecognitionState.RECOGNIZING -> {
                                        onStateChange(context.getString(R.string.floating_listening))
                                        if (autoEndOnSilence && isRecording) {
                                            startVolumeSilenceMonitor(epoch)
                                        }
                                    }
                                    SpeechService.RecognitionState.PROCESSING -> {
                                        if (isRecording) {
                                            volumeSilenceJob?.cancel()
                                            silenceTimeoutJob?.cancel()
                                            onStateChange(context.getString(R.string.floating_recognizing))
                                        }
                                    }
                                    SpeechService.RecognitionState.IDLE -> {
                                        // 自动端点也只确认采集已结束，不替屏幕接纳服务快照。
                                        if (isRecording) {
                                            isRecording = false
                                            isProcessingSpeech = true
                                            stopCompleted = true
                                            volumeSilenceJob?.cancel()
                                            silenceTimeoutJob?.cancel()
                                        }
                                        if (stopCompleted) awaitFinalFrame(epoch)
                                    }
                                    SpeechService.RecognitionState.ERROR -> {
                                        val errorMsg = readServiceErrorMessage()
                                        resetState()
                                        onStateChange(errorMsg)
                                        onError?.invoke(errorMsg)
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
                if (!ownsCapture(epoch)) return@start
                val errorMsg = e.message?.trim().orEmpty().ifBlank { readServiceErrorMessage() }
                resetState()
                onStateChange(errorMsg)
                onStartFailure?.invoke(errorMsg)
                onError?.invoke(errorMsg)
            }
        }
        return true
    }

    /**
     * 免提语音通话模式下，结合音量电平与实时转写文本监测语句结束静音。
     * 这样即便使用非流式录音转写引擎（无中间 partial 回调），说完后也能稳定自动停录并发送。
     */
    private fun startVolumeSilenceMonitor(epoch: Long) {
        volumeSilenceJob?.cancel()
        val volumeFlow = runCatching { speechService.volumeLevelFlow }.getOrNull() ?: return
        volumeSilenceJob = coroutineScope.launch {
            var speechStartCandidateAtMs = 0L
            var hasHeardSpeech = false
            var lastVoiceActiveAtMs = 0L
            volumeFlow.collect { level ->
                if (!ownsCapture(epoch) || !isRecording) return@collect
                val now = System.currentTimeMillis()
                if (userMessage.isNotBlank()) {
                    hasHeardSpeech = true
                }
                if (!hasHeardSpeech) {
                    if (level >= SPEECH_ACTIVE_VOLUME_THRESHOLD) {
                        if (speechStartCandidateAtMs == 0L) {
                            speechStartCandidateAtMs = now
                        } else if (now - speechStartCandidateAtMs >= SPEECH_START_SUSTAIN_MS) {
                            hasHeardSpeech = true
                            lastVoiceActiveAtMs = now
                        }
                    } else {
                        speechStartCandidateAtMs = 0L
                    }
                } else {
                    if (level >= SPEECH_KEEPALIVE_VOLUME_THRESHOLD) {
                        lastVoiceActiveAtMs = now
                        if (silenceTimeoutJob?.isActive == true) {
                            silenceTimeoutJob?.cancel()
                        }
                    } else if (lastVoiceActiveAtMs > 0L && now - lastVoiceActiveAtMs >= SPEECH_END_SILENCE_MS) {
                        if (silenceTimeoutJob?.isActive != true) {
                            stopListening(isCancel = false)
                        }
                    }
                }
            }
        }
    }

    fun stopListening(isCancel: Boolean) {
        if (!isRecording && !(isCancel && isProcessingSpeech)) return
        isRecording = false
        silenceTimeoutJob?.cancel()
        volumeSilenceJob?.cancel()
        timeoutJob?.cancel()

        if (isCancel) {
            // 同步撤销结果资格；取消服务的挂起期间也不能接受迟到最终识别。
            resetState()
            onStateChange(context.getString(R.string.floating_hold_microphone))
            captureOperations.stop(captureOwner, coroutineScope) {
                releaseRecognition(cancel = true)
            }
        } else {
            val epoch = captureEpoch
            isProcessingSpeech = true
            onStateChange(context.getString(R.string.floating_recognizing))
            val stopJob = captureOperations.stop(captureOwner, coroutineScope, releaseOwner = false, nonCancellableRelease = false) {
                try { releaseRecognition(cancel = false, epoch = epoch) }
                catch (cancelled: CancellationException) {
                    // 等最终网络结果可取消，释放资源不可取消，避免取消按钮排队等待整次转写。
                    withContext(NonCancellable) { releaseRecognition(cancel = true, epoch = epoch) }
                    throw cancelled
                }
            }
            coroutineScope.launch {
                stopJob?.join()
                if (ownsCapture(epoch) && isProcessingSpeech) {
                    stopCompleted = true
                    // 结果 collector 可能先于 stop 返回运行；只在停止真正完成后提交已确认文字。
                    // 不能在 stop 挂起时把上一个分句的 final 当作整次录音结束。
                    if (speechService.currentState == SpeechService.RecognitionState.ERROR) {
                        val errorMsg = readServiceErrorMessage()
                        resetState()
                        onStateChange(errorMsg)
                        onError?.invoke(errorMsg)
                    } else {
                        awaitFinalFrame(epoch)
                    }
                }
            }
        }
    }

    private suspend fun releaseRecognition(cancel: Boolean, epoch: Long? = null): Boolean {
        return try {
            if (cancel) speechService.cancelRecognition() else speechService.stopRecognition()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.e(TAG, "Failed to release speech capture", error)
            if (epoch != null && ownsCapture(epoch)) {
                resetState()
                onStateChange(context.getString(R.string.floating_start_recording_failed))
            }
            false
        }
    }

    // 处理识别结果
    fun handleRecognitionResult(resultText: String, isFinal: Boolean, autoSendSilence: Boolean = false) {
        val epoch = captureEpoch
        val frame = delivering ?: return
        if (!ownsCapture(epoch) || frame.text != resultText || frame.isFinal != isFinal) return
        delivering = null
        lastAccepted = frame
        val effectiveText = stripWakePhrasePrefixIfNeeded(resultText)
        transcript.accept(effectiveText, isFinal)
        userMessage = transcript.text
        if (isRecording && autoSendSilence && effectiveText.isNotBlank()) {
            silenceTimeoutJob?.cancel()
            silenceTimeoutJob = coroutineScope.launch {
                delay(PARTIAL_AUTO_SEND_SILENCE_MS)
                // 静默仅请求停止采集，仍等待 provider 的最终确认，不能直接提交 partial。
                if (ownsCapture(epoch) && isRecording) stopListening(isCancel = false)
            }
        } else if (isProcessingSpeech && isFinal && stopCompleted) {
            awaitFinalFrame(epoch)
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

    // IDLE、主动停止和实时收集可任意先到。服务末值仅供核对，不得重读成新分句。
    private fun finishIfConfirmed(epoch: Long): Boolean {
        if (!ownsCapture(epoch) || !isProcessingSpeech || !stopCompleted) return false
        val accepted = lastAccepted ?: return false
        if (!accepted.isFinal || speechService.currentState != SpeechService.RecognitionState.IDLE ||
            speechService.recognitionResultFlow.value !== accepted
        ) return false
        finalizeSpeechInput()
        return true
    }

    private fun awaitFinalFrame(epoch: Long) {
        if (finishIfConfirmed(epoch) || timeoutJob?.isActive == true) return
        timeoutJob = coroutineScope.launch {
            delay(3000)
            if (!ownsCapture(epoch) || !isProcessingSpeech || finishIfConfirmed(epoch)) return@launch
            AppLogger.w(TAG, "Final recognition result was not confirmed")
            resetState()
            onStateChange(context.getString(R.string.floating_didnt_hear_clearly))
            onNoSpeech?.invoke()
        }
    }

    private fun finalizeSpeechInput() {
        val rawText = transcript.finalText
        val options = postProcessOptions
        val text = if (options != null && rawText.isNotBlank()) {
            SttTranscriptPostProcessor.process(rawText, options)
        } else {
            rawText
        }

        // 回调可同步发起下一次录音，旧轮不得在回调后清空新轮。
        resetState()
        if (text.isNotBlank()) {
            onStateChange(context.getString(R.string.floating_thinking_2))
            onSpeechResult(text, true)
        } else {
            onStateChange(context.getString(R.string.floating_didnt_hear_clearly))
            onNoSpeech?.invoke()
        }
    }
    
    // ===== TTS 辅助 =====
    
    /**
     * 面向流式朗读的并发预取入队入口：
     * - 若底层引擎实现 [QueuedSpeechService]，仅在入队瞬间持有 [playbackMutex] 以保证提交顺序与所有权，
     *   随后在锁外等待该句播放结束，让后续分句并行预取合成，彻底消除句间数秒停顿。
     * - 非排队引擎自动退回 [speak] 串行语义。
     */
    fun enqueueSpeak(text: String, interrupt: Boolean = false): Job? {
        if (text.isBlank()) return null
        val queued = voiceService as? QueuedSpeechService ?: return speak(text, interrupt)
        if (interrupt) playbackJobs.toList().forEach { it.cancel() }
        playbackOwner = captureOwner
        val job = coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val handle = playbackMutex.withLock {
                    if (playbackOwner !== captureOwner) return@withLock null
                    queued.enqueueSentence(text = text, rate = null, interrupt = interrupt)
                }
                handle?.await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "TTS Queued Error", e)
            }
        }
        playbackJobs.add(job)
        job.invokeOnCompletion { playbackJobs.remove(job) }
        return job
    }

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
