package com.kiyori.feature.floating.ui.fullscreen.viewmodel

import android.content.Context
import androidx.compose.runtime.*
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.PromptFunctionType
import com.ai.assistance.operit.data.preferences.SpeechServiceProfilesPreferences
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.kiyori.feature.floating.FloatContext
import com.kiyori.feature.floating.ui.fullscreen.XmlTextProcessor
import com.kiyori.feature.floating.ui.pet.AvatarEmotionManager
import com.kiyori.feature.floating.voice.SpeechInteractionManager
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.TtsSegmenter
import com.kiyori.platform.util.stream.Stream
import com.kiyori.runtime.api.speech.SpeechService
import com.kiyori.runtime.avatar.common.state.AvatarEmotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "FloatingFullscreenViewModel"
private const val FULLSCREEN_TTS_CAPTURE_SUPPRESS_MS = 1200L

enum class VoiceSessionPhase {
    IDLE,
    PREPARING,
    LISTENING,
    RECOGNIZING,
    THINKING,
    SPEAKING,
    PAUSED,
    ERROR,
}

data class VoiceAvatarMotionRequest(
    val emotion: AvatarEmotion = AvatarEmotion.IDLE,
    val triggerName: String? = null,
    val playOnce: Boolean = false,
    val sequence: Long = 0L
)

class FloatingFullscreenModeViewModel(
    private val context: Context,
    private val floatContext: FloatContext,
    private val coroutineScope: CoroutineScope,
    initialWaveActive: Boolean
) {
    // ===== 状态定义 =====
    var aiMessage by mutableStateOf(context.getString(R.string.floating_hold_microphone_to_speak))
    var voiceErrorMessage by mutableStateOf<String?>(null)
        private set
    var isMicPaused by mutableStateOf(false)
        private set
    var activeSttProfileName by mutableStateOf("")
        private set
    var isTtsSpeaking by mutableStateOf(false)
        private set
    
    // UI状态
    var isWaveActive by mutableStateOf(initialWaveActive)
    var showBottomControls by mutableStateOf(true)
    var isEditMode by mutableStateOf(false)
    var editableText by mutableStateOf("")
    var inputText by mutableStateOf("")
    var isPreparingMessage by mutableStateOf(false)
        private set
    private var prepareMessageJob: Job? = null
    var showDragHints by mutableStateOf(false)

    var attachScreenContent by mutableStateOf(false)
    var attachNotifications by mutableStateOf(false)
    var attachLocation by mutableStateOf(false)
    var hasOcrSelection by mutableStateOf(false)
    var isStreamingTtsMuted by mutableStateOf(false)
    var voiceAvatarMotionRequest by mutableStateOf(VoiceAvatarMotionRequest())
        private set
    
    // 在 ViewModel 构造瞬间冻结历史最后一条消息的时间戳，避免异步初始化期间吞掉新对话首条 AI 回复的朗读。
    private var initialMessageTimestamp: Long? = floatContext.messages.lastOrNull()?.timestamp

    private var aiStreamJob: Job? = null
    private var activeAiStreamIdentity: Int? = null
    private var activeAiMessageTimestamp: Long? = null
    private var ttsSpeakJob: Job? = null
    private var ttsStateJob: Job? = null
    private var profileNameJob: Job? = null
    private var noSpeechAutoResumeJob: Job? = null

    private val wakePrefs by lazy { WakeWordPreferences(context.applicationContext) }
    private val sttProfilePrefs by lazy { SpeechServiceProfilesPreferences(context.applicationContext) }
    private var inactivityTimeoutSeconds: Int = WakeWordPreferences.DEFAULT_VOICE_CALL_INACTIVITY_TIMEOUT_SECONDS
    private var prefsJob: Job? = null
    private var inactivityJob: Job? = null
    private var lastVoiceActivityAtMs: Long = 0L

    private var wakeEnterJob: Job? = null
    private var resumeVoiceCaptureJob: Job? = null
    private var shouldResumeVoiceCaptureAfterAiTurn: Boolean = false
    private var suppressRecognitionUntilMs: Long = 0L
    private var waveModeAutoTimeoutEnabled: Boolean = false
    var isVoiceCapturePausedForAi by mutableStateOf(false)
    private var voiceAvatarSequence: Long = 0L
    private var lastHandledVoiceAvatarMessageKey: String? = null
    private var hasInitializedVoiceAvatarFromSnapshot: Boolean = false
    
    // ===== 语音交互管理器 =====
    val speechManager = SpeechInteractionManager(
        context = context,
        coroutineScope = coroutineScope,
        onSpeechResult = { text, _ -> 
            // 收到最终语音结果后直接发送，不再写入底部输入框
            voiceErrorMessage = null
            val finalText = text.trim()
            if (finalText.isNotEmpty()) {
                submitVoiceMessage(finalText, onFailure = { enterEditMode(finalText) }) {}
            }
        },
        onStateChange = { msg -> aiMessage = msg },
        onNoSpeech = {
            if (isWaveActive && !isMicPaused && !isVoiceCapturePausedForAi && !isAiTurnStillActive() && voiceErrorMessage == null) {
                scheduleNoSpeechAutoResume()
            }
        },
        onError = { errorMsg ->
            voiceErrorMessage = errorMsg
            aiMessage = errorMsg
        }
    )
    
    // 代理属性，方便 UI 访问
    val isRecording: Boolean get() = speechManager.isRecording
    val isProcessingSpeech: Boolean get() = speechManager.isProcessingSpeech
    val userMessage: String get() = speechManager.userMessage
    val hasFocus: Boolean get() = speechManager.hasFocus
    // UI 用到 volumeFlow 和 recognitionResultFlow
    val speechService get() = speechManager.speechService
    val volumeLevelFlow get() = speechManager.volumeLevelFlow
    val recognitionResultFlow get() = speechManager.recognitionResultFlow

    val voicePhase: VoiceSessionPhase
        get() = when {
            voiceErrorMessage != null -> VoiceSessionPhase.ERROR
            isWaveActive && isMicPaused -> VoiceSessionPhase.PAUSED
            isPreparingMessage -> VoiceSessionPhase.THINKING
            isTtsSpeaking || ttsSpeakJob?.isActive == true -> VoiceSessionPhase.SPEAKING
            isAiBusy() || aiStreamJob?.isActive == true -> VoiceSessionPhase.THINKING
            isProcessingSpeech -> VoiceSessionPhase.RECOGNIZING
            isRecording -> if (speechService.currentState == SpeechService.RecognitionState.PREPARING) {
                VoiceSessionPhase.PREPARING
            } else {
                VoiceSessionPhase.LISTENING
            }
            else -> VoiceSessionPhase.IDLE
        }

    // ===== 业务逻辑 =====

    fun toggleStreamingTtsMuted() {
        isStreamingTtsMuted = !isStreamingTtsMuted
        if (isStreamingTtsMuted) {
            stopCurrentTtsPlayback()
        }
    }

    fun dismissVoiceError() {
        voiceErrorMessage = null
    }

    fun retryVoiceCapture() {
        voiceErrorMessage = null
        isMicPaused = false
        noSpeechAutoResumeJob?.cancel()
        if (isWaveActive) {
            startVoiceCapture(autoEndOnSilence = true)
        } else {
            enterWaveMode(enableAutoTimeout = false)
        }
    }

    fun toggleMicPause() {
        if (!isWaveActive) return
        noSpeechAutoResumeJob?.cancel()
        if (isMicPaused) {
            isMicPaused = false
            voiceErrorMessage = null
            if (!isVoiceCapturePausedForAi && !isAiTurnStillActive()) {
                startVoiceCapture(autoEndOnSilence = true)
            }
        } else {
            isMicPaused = true
            if (speechManager.isRecording || speechManager.isProcessingSpeech) {
                stopVoiceCapture(isCancel = true)
            }
        }
    }

    fun finishCurrentUtterance() {
        if (speechManager.isRecording) {
            noSpeechAutoResumeJob?.cancel()
            stopVoiceCapture(isCancel = false)
        }
    }

    fun interruptAiAndListen() {
        val shouldCancelAiTurn = shouldResumeVoiceCaptureAfterAiTurn || isAiBusy()
        noSpeechAutoResumeJob?.cancel()
        cancelPendingVoiceCaptureResume()
        voiceErrorMessage = null
        isMicPaused = false
        if (shouldCancelAiTurn) {
            floatContext.onCancelMessage?.invoke()
        }
        aiStreamJob?.cancel()
        aiStreamJob = null
        coroutineScope.launch {
            stopCurrentTtsPlayback()
            speechManager.stopSpeaking().join()
            if (isWaveActive && !speechManager.isRecording && !speechManager.isProcessingSpeech) {
                startVoiceCapture(autoEndOnSilence = true)
            }
        }
    }

    fun onNewChatStarted() {
        initialMessageTimestamp = null
        activeAiMessageTimestamp = null
        activeAiStreamIdentity = null
        aiStreamJob?.cancel()
        aiStreamJob = null
        stopCurrentTtsPlayback()
        voiceErrorMessage = null
        cancelPendingVoiceCaptureResume()
        if (isWaveActive && !isMicPaused && !speechManager.isRecording && !speechManager.isProcessingSpeech) {
            startVoiceCapture(autoEndOnSilence = true)
        }
    }

    private fun scheduleNoSpeechAutoResume() {
        noSpeechAutoResumeJob?.cancel()
        noSpeechAutoResumeJob = coroutineScope.launch {
            delay(650)
            if (isActive && isWaveActive && !isMicPaused && !isVoiceCapturePausedForAi &&
                !isAiTurnStillActive() && voiceErrorMessage == null &&
                !speechManager.isRecording && !speechManager.isProcessingSpeech
            ) {
                startVoiceCapture(autoEndOnSilence = true)
            }
        }
    }

    private fun stopCurrentTtsPlayback() {
        ttsSpeakJob?.cancel()
        ttsSpeakJob = null
        speechManager.stopSpeaking()
    }

    private fun isAiBusyOrSpeaking(): Boolean {
        return isAiBusy() || isTtsSpeaking || speechManager.voiceService.isSpeaking
    }

    private fun isAiTurnStillActive(): Boolean {
        return isAiBusyOrSpeaking() || aiStreamJob?.isActive == true || ttsSpeakJob?.isActive == true
    }

    private fun shouldInterceptCenterAvatarClick(): Boolean {
        return isVoiceCapturePausedForAi || isAiTurnStillActive()
    }

    private fun prepareVoiceCaptureForAiTurn() {
        if (!isWaveActive) return
        noSpeechAutoResumeJob?.cancel()
        shouldResumeVoiceCaptureAfterAiTurn = true
        isVoiceCapturePausedForAi = true
        resumeVoiceCaptureJob?.cancel()
        if (speechManager.isRecording || speechManager.isProcessingSpeech) {
            stopVoiceCapture(true)
        }
    }

    private fun awaitAiTurnAndResumeVoiceCapture() {
        if (!isWaveActive || !shouldResumeVoiceCaptureAfterAiTurn) return
        resumeVoiceCaptureJob?.cancel()
        resumeVoiceCaptureJob = coroutineScope.launch {
            delay(120)
            var observedAiBusy = false
            val startedAtMs = System.currentTimeMillis()
            while (isActive && isWaveActive && shouldResumeVoiceCaptureAfterAiTurn) {
                val busy = isAiTurnStillActive()
                if (busy) {
                    observedAiBusy = true
                }
                val timedOutWaitingForAiStart = !observedAiBusy && (System.currentTimeMillis() - startedAtMs >= 4500L)
                if ((observedAiBusy && !busy) || timedOutWaitingForAiStart) {
                    // 短暂防抖确认：避免流式文本刚结束而 TTS 尚未起播时提前重启麦克风造成回声循环。
                    delay(240)
                    if (observedAiBusy && isAiTurnStillActive()) {
                        continue
                    }
                    shouldResumeVoiceCaptureAfterAiTurn = false
                    isVoiceCapturePausedForAi = false
                    // AI 这一轮结束后，总是从此刻重新开始计算空闲超时。
                    lastVoiceActivityAtMs = System.currentTimeMillis()
                    if (!isMicPaused && voiceErrorMessage == null && !speechManager.isRecording && !speechManager.isProcessingSpeech) {
                        startVoiceCapture(autoEndOnSilence = true)
                    }
                    return@launch
                }
                delay(120)
            }
        }
    }

    private fun cancelPendingVoiceCaptureResume() {
        shouldResumeVoiceCaptureAfterAiTurn = false
        isVoiceCapturePausedForAi = false
        resumeVoiceCaptureJob?.cancel()
        resumeVoiceCaptureJob = null
    }

    fun processAndSpeakAiMessage(lastMessage: ChatMessage?, ttsCleanerRegexs: List<String>) {
        val message = lastMessage ?: return

        // If we are switching to a new message, stop any previous stream collector.
        // This avoids duplicate collectors (and duplicated replay) when the upstream SharedStream replays history.
        if (activeAiMessageTimestamp != null && activeAiMessageTimestamp != message.timestamp) {
            aiStreamJob?.cancel()
            aiStreamJob = null
            activeAiStreamIdentity = null
        }
        activeAiMessageTimestamp = message.timestamp
        
        if (initialMessageTimestamp != null && message.timestamp == initialMessageTimestamp) {
            initialMessageTimestamp = null
            if (message.sender == "ai" && message.contentStream == null) {
                aiMessage = stripVoiceAvatarTags(message.content)
                return
            }
        } else if (initialMessageTimestamp != null) {
            initialMessageTimestamp = null
        }
        
        stopCurrentTtsPlayback()
        
        when (message.sender) {
            "think" -> {
                aiStreamJob?.cancel()
                aiStreamJob = null
                activeAiStreamIdentity = null
                aiMessage = context.getString(R.string.floating_thinking)
            }
            "ai" -> {
                val stream = message.contentStream
                if (stream != null) {
                    val streamIdentity = System.identityHashCode(stream)
                    if (aiStreamJob?.isActive == true && activeAiStreamIdentity == streamIdentity) {
                        return
                    }
                    aiStreamJob?.cancel()
                    aiStreamJob = null
                    activeAiStreamIdentity = streamIdentity

                    // 不要立即清空，等待流内容到达
                    aiStreamJob = coroutineScope.launch {
                        handleStreamResponse(stream, ttsCleanerRegexs)
                    }
                } else {
                    aiStreamJob?.cancel()
                    aiStreamJob = null
                    activeAiStreamIdentity = null
                    handleStaticResponse(message.content)
                }
            }
        }
    }

    private suspend fun handleStreamResponse(stream: Stream<String>, cleaners: List<String>) {
        val fullMessageBuilder = StringBuilder()
        val sb = StringBuilder()
        var isFirstSentence = true
        XmlTextProcessor.processStreamToText(stream).collect { chunk ->
            fullMessageBuilder.append(chunk)
            aiMessage = fullMessageBuilder.toString()
            sb.append(chunk)
            
            val cutIdx = TtsSegmenter.nextSegmentEnd(sb)
            if (cutIdx >= 0) {
                val segment = sb.substring(0, cutIdx)
                if (trySpeak(segment, isFirstSentence, cleaners, armMicSuppression = isFirstSentence)) {
                    isFirstSentence = false
                    sb.delete(0, cutIdx)
                }
            }
        }
        trySpeak(sb.toString(), isFirstSentence, cleaners, armMicSuppression = isFirstSentence)
    }

    private fun handleStaticResponse(content: String) {
        val plainContent = stripVoiceAvatarTags(content)
        aiMessage = plainContent
    }

    private fun trySpeak(
        text: String,
        interrupt: Boolean,
        cleaners: List<String>,
        armMicSuppression: Boolean = false
    ): Boolean {
        val cleanText = speechManager.cleanTextForTts(text.trim(), cleaners)
        if (cleanText.isNotEmpty()) {
            // 静音开关在语音通话模式和底部输入模式下保持一致生效。
            if (isStreamingTtsMuted) {
                return true
            }
            if (armMicSuppression && isWaveActive) {
                suppressRecognitionUntilMs = System.currentTimeMillis() + FULLSCREEN_TTS_CAPTURE_SUPPRESS_MS
            }
            enqueueSpeak(cleanText, interrupt)
            return true
        }
        return false
    }

    private fun enqueueSpeak(text: String, interrupt: Boolean) {
        val previousJob = if (interrupt) {
            ttsSpeakJob?.cancel()
            null
        } else {
            ttsSpeakJob
        }

        ttsSpeakJob =
            coroutineScope.launch {
                try {
                    previousJob?.join()
                    speechManager.speak(text, interrupt)?.join()
                } catch (_: kotlinx.coroutines.CancellationException) {
                } catch (e: Exception) {
                    AppLogger.e(TAG, "TTS playback failed", e)
                }
            }
    }

    // ===== 语音交互 =====

    fun startVoiceCapture(autoEndOnSilence: Boolean = isWaveActive) {
        voiceErrorMessage = null
        noSpeechAutoResumeJob?.cancel()
        // 如果AI正在生成，尝试取消
        val lastMessage = floatContext.messages.lastOrNull()
        val isAiWorking = lastMessage?.sender == "think" || 
                          (lastMessage?.sender == "ai" && lastMessage.contentStream != null)
        
        if (isAiWorking) {
            floatContext.onCancelMessage?.invoke()
        }
        
        speechManager.startListening(
            onStartFailure = { errorMsg ->
                voiceErrorMessage = errorMsg
                aiMessage = errorMsg
            },
            autoEndOnSilence = autoEndOnSilence
        )
    }

    fun stopVoiceCapture(isCancel: Boolean) {
        noSpeechAutoResumeJob?.cancel()
        speechManager.stopListening(isCancel)
    }

    fun enterWaveMode(
        wakeLaunched: Boolean = false,
        enableAutoTimeout: Boolean = false
    ) {
        wakeEnterJob?.cancel()
        noSpeechAutoResumeJob?.cancel()
        wakeEnterJob = coroutineScope.launch {
            voiceErrorMessage = null
            isMicPaused = false
            // 语音态 UI 先切换出来（唤醒场景更符合预期）
            isWaveActive = true
            waveModeAutoTimeoutEnabled = enableAutoTimeout
            inactivityJob?.cancel()
            inactivityJob = null

            playWakeGreetingIfNeeded(wakeLaunched)

            startVoiceCapture(autoEndOnSilence = true)
            if (waveModeAutoTimeoutEnabled) {
                lastVoiceActivityAtMs = System.currentTimeMillis()
                startInactivityMonitor()
            }
        }
    }
    
    fun exitWaveMode() {
        wakeEnterJob?.cancel()
        wakeEnterJob = null
        noSpeechAutoResumeJob?.cancel()
        noSpeechAutoResumeJob = null
        cancelPendingVoiceCaptureResume()
        suppressRecognitionUntilMs = 0L
        waveModeAutoTimeoutEnabled = false
        isMicPaused = false
        voiceErrorMessage = null
        stopVoiceCapture(true)
        stopCurrentTtsPlayback()
        isWaveActive = false
        showBottomControls = true
        inactivityJob?.cancel()
        inactivityJob = null
        resetVoiceAvatarToIdle()
    }

    private suspend fun playWakeGreetingIfNeeded(wakeLaunched: Boolean) {
        if (!wakeLaunched) return

        val enabled = wakePrefs.wakeGreetingEnabledFlow.first()
        if (!enabled) return

        val text =
            wakePrefs.wakeGreetingTextFlow.first().trim().ifBlank {
                WakeWordPreferences.DEFAULT_WAKE_GREETING_TEXT
            }
        if (text.isBlank()) return

        // 唤醒问候语与录音并行执行（全双工）
        if (isWaveActive) {
            suppressRecognitionUntilMs = System.currentTimeMillis() + FULLSCREEN_TTS_CAPTURE_SUPPRESS_MS
        }
        speechManager.speak(text, interrupt = true)
    }

    fun onCenterAvatarClick() {
        if (isWaveActive && shouldInterceptCenterAvatarClick()) {
            interruptAiAndListen()
            return
        }

        if (isWaveActive) {
            if (voiceErrorMessage != null) {
                retryVoiceCapture()
            } else if (speechManager.isRecording && userMessage.isNotBlank()) {
                finishCurrentUtterance()
            } else {
                toggleMicPause()
            }
        } else {
            enterWaveMode(enableAutoTimeout = false)
        }
    }

    fun handleRecognitionResult(resultText: String, isFinal: Boolean) {
        if (isWaveActive && System.currentTimeMillis() < suppressRecognitionUntilMs) {
            return
        }
        if (isWaveActive && resultText.isNotBlank()) {
            lastVoiceActivityAtMs = System.currentTimeMillis()
        }
        // 委托给 Manager 处理，波浪模式下启用自动静默发送
        speechManager.handleRecognitionResult(resultText, isFinal, autoSendSilence = isWaveActive)
    }

    // ===== 初始化与清理 =====

    suspend fun initialize(autoEnterVoiceChat: Boolean = false, wakeLaunched: Boolean = false) {
        speechManager.initialize()
        cancelPendingVoiceCaptureResume()
        prefsJob?.cancel()
        prefsJob = coroutineScope.launch {
            wakePrefs.voiceCallInactivityTimeoutSecondsFlow.collectLatest { seconds ->
                inactivityTimeoutSeconds = seconds.coerceIn(1, 600)
            }
        }
        ttsStateJob?.cancel()
        ttsStateJob = coroutineScope.launch {
            speechManager.voiceService.speakingStateFlow.collectLatest { speaking ->
                isTtsSpeaking = speaking
            }
        }
        profileNameJob?.cancel()
        profileNameJob = coroutineScope.launch {
            runCatching {
                sttProfilePrefs.sttProfilesSnapshotFlow.collectLatest { snapshot ->
                    activeSttProfileName = snapshot.current.name
                }
            }
        }
        isWaveActive = autoEnterVoiceChat
        isMicPaused = false
        voiceErrorMessage = null
        showBottomControls = true
        hasInitializedVoiceAvatarFromSnapshot = false
        lastHandledVoiceAvatarMessageKey = null
        resetVoiceAvatarToIdle()
        exitEditMode()

        // 获取焦点（不再因为浮窗焦点尚未就绪而阻断后续录音）
        val view = floatContext.chatService?.getComposeView()
        speechManager.requestFocus(view)
        aiMessage = context.getString(R.string.floating_hold_microphone_to_speak)

        if (autoEnterVoiceChat) {
            // 仅语音唤醒自动拉起时启用无操作自动挂断；用户手动点击话筒进入不强制超时关闭。
            enterWaveMode(wakeLaunched = wakeLaunched, enableAutoTimeout = wakeLaunched)
        }
    }

    fun cleanup() {
        prepareMessageJob?.cancel()
        prepareMessageJob = null
        noSpeechAutoResumeJob?.cancel()
        noSpeechAutoResumeJob = null
        val view = floatContext.chatService?.getComposeView()
        speechManager.releaseFocus(view)
        speechManager.cleanup()
        ttsSpeakJob?.cancel()
        ttsSpeakJob = null
        ttsStateJob?.cancel()
        ttsStateJob = null
        profileNameJob?.cancel()
        profileNameJob = null
        cancelPendingVoiceCaptureResume()

        prefsJob?.cancel()
        prefsJob = null
        inactivityJob?.cancel()
        inactivityJob = null

        aiStreamJob?.cancel()
        aiStreamJob = null
        activeAiStreamIdentity = null

        wakeEnterJob?.cancel()
        wakeEnterJob = null
        hasInitializedVoiceAvatarFromSnapshot = false
        lastHandledVoiceAvatarMessageKey = null
        resetVoiceAvatarToIdle()
    }

    private fun startInactivityMonitor() {
        inactivityJob?.cancel()
        inactivityJob = coroutineScope.launch {
            while (isActive && isWaveActive) {
                val timeoutMs = inactivityTimeoutSeconds.toLong() * 1000L
                val elapsed = System.currentTimeMillis() - lastVoiceActivityAtMs
                val remaining = timeoutMs - elapsed
                if (remaining <= 0L) {
                    // 如果 AI 正在朗读，不要在朗读过程中退出/关闭。
                    // 等朗读结束后再重新评估 remaining。
                    val voiceService = speechManager.voiceService
                    if (voiceService.isSpeaking) {
                        withTimeoutOrNull(20_000L) {
                            voiceService.speakingStateFlow.filter { speaking -> !speaking }.first()
                        }
                        // 朗读结束后重置计时，给用户一个完整的超时窗口
                        lastVoiceActivityAtMs = System.currentTimeMillis()
                        continue
                    }

                    // AI 在工具调用/处理/生成过程中，也不要自动关闭。
                    // 否则会出现“工具调用耗时较长 -> 超时 -> 窗口自动关闭”。
                    if (isAiBusy()) {
                        while (isActive && isWaveActive && isAiBusy()) {
                            delay(250L)
                        }
                        // AI 忙完后重置计时，避免立刻触发关闭
                        lastVoiceActivityAtMs = System.currentTimeMillis()
                        continue
                    }

                    exitWaveMode()
                    if (floatContext.chatService?.isWakeLaunched() == true) {
                        floatContext.onClose()
                    }
                    return@launch
                }
                delay(minOf(remaining, 500L))
            }
        }
    }

    private fun isAiBusy(): Boolean {
        val state = floatContext.inputProcessingState.value
        val stateBusy =
            state !is InputProcessingState.Idle &&
                state !is InputProcessingState.Completed &&
                state !is InputProcessingState.Error

        val lastMessage = floatContext.messages.lastOrNull()
        val streamBusy =
            lastMessage?.sender == "think" ||
                (lastMessage?.sender == "ai" && lastMessage.contentStream != null)

        return stateBusy || streamBusy
    }

    // ===== 编辑模式 =====

    fun enterEditMode(text: String) {
        coroutineScope.launch { speechManager.stopListening(isCancel = true) }
        editableText = text
        isEditMode = true
        aiMessage = context.getString(R.string.floating_edit_your_message)
    }
    
    fun exitEditMode() {
        isEditMode = false
        editableText = ""
        aiMessage = context.getString(R.string.floating_hold_microphone_to_speak)
    }
    
    fun sendEditedMessage() {
        val text = editableText
        if (text.isBlank()) return
        submitVoiceMessage(text, isDraftCurrent = { isEditMode && editableText == text }) {
            if (editableText == text) {
                isEditMode = false
                editableText = ""
            }
        }
    }

    fun sendInputMessage() {
        val draft = inputText
        val screen = attachScreenContent
        val notifications = attachNotifications
        val location = attachLocation
        val ocr = hasOcrSelection
        if (draft.isBlank() && !screen && !notifications && !location && !ocr) return
        submitVoiceMessage(
            draft.trim(), screen, notifications, location,
            isDraftCurrent = {
                inputText == draft && attachScreenContent == screen &&
                    attachNotifications == notifications && attachLocation == location && hasOcrSelection == ocr
            },
        ) {
            inputText = ""
            attachScreenContent = false
            attachNotifications = false
            attachLocation = false
            hasOcrSelection = false
        }
    }

    private fun submitVoiceMessage(
        text: String,
        screen: Boolean = false,
        notifications: Boolean = false,
        location: Boolean = false,
        isDraftCurrent: () -> Boolean = { true },
        onFailure: () -> Unit = {},
        onSubmitted: () -> Unit,
    ) {
        if (isPreparingMessage) return
        val service = floatContext.chatService
        val send = floatContext.onSendMessage
        if (service == null || send == null) {
            onFailure()
            aiMessage = context.getString(R.string.floating_message_prepare_failed)
            return
        }
        isPreparingMessage = true
        val chatId = service.getChatCore().currentChatId.value
        aiMessage = context.getString(R.string.floating_message_preparing)
        prepareMessageJob = coroutineScope.launch {
            try {
                val attachments = service.getChatCore().getAttachmentDelegate()
                check(!screen || attachments.captureScreenContent())
                check(!notifications || attachments.captureNotifications())
                check(!location || attachments.captureLocation())
                check(maybeAutoAttachByKeyword(text, screen, notifications, location))
                // 采集会挂起。只提交仍属于当前窗口且未被继续编辑的草稿。
                if (floatContext.chatService !== service || service.getChatCore().currentChatId.value != chatId || !isDraftCurrent()) {
                    onFailure()
                    aiMessage = context.getString(R.string.floating_message_draft_changed)
                    return@launch
                }
                startVoiceAvatarThinking()
                prepareVoiceCaptureForAiTurn()
                send(text, PromptFunctionType.VOICE)
                onSubmitted()
                aiMessage = context.getString(R.string.floating_thinking)
                awaitAiTurnAndResumeVoiceCapture()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogger.e(TAG, "Failed to prepare voice message", error)
                onFailure()
                aiMessage = context.getString(R.string.floating_message_prepare_failed)
                resetVoiceAvatarToIdle()
            } finally {
                isPreparingMessage = false
            }
        }
    }

    private suspend fun maybeAutoAttachByKeyword(
        text: String, screenCaptured: Boolean, notificationsCaptured: Boolean, locationCaptured: Boolean,
    ): Boolean {
        if (text.isBlank()) return true

        wakePrefs.migrateVoiceAutoAttachItemsIfNeeded()

        val enabled = wakePrefs.voiceAutoAttachEnabledFlow.first()
        if (!enabled) return true

        val attachmentDelegate = floatContext.chatService?.getChatCore()?.getAttachmentDelegate() ?: return false

        val items = wakePrefs.voiceAutoAttachItemsFlow.first()
        items
            .asSequence()
            .filter { it.enabled }
            .forEach { item ->
                val keywordConfig = item.keywords.trim()
                if (keywordConfig.isBlank()) return@forEach
                if (!matchesAnyKeyword(text, keywordConfig)) return@forEach

                val captured = when (item.type) {
                    WakeWordPreferences.VoiceAutoAttachType.SCREEN_OCR -> {
                        screenCaptured || attachmentDelegate.captureScreenContent()
                    }
                    WakeWordPreferences.VoiceAutoAttachType.NOTIFICATIONS -> {
                        notificationsCaptured || attachmentDelegate.captureNotifications()
                    }
                    WakeWordPreferences.VoiceAutoAttachType.LOCATION -> {
                        locationCaptured || attachmentDelegate.captureLocation()
                    }
                    WakeWordPreferences.VoiceAutoAttachType.TIME -> {
                        attachmentDelegate.captureCurrentTime()
                    }
                }
                if (!captured) return false
            }
        return true
    }

    private fun matchesAnyKeyword(text: String, keywordConfig: String): Boolean {
        val keywords =
            keywordConfig
                .split('|', ',', '，', ';', '；', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        if (keywords.isEmpty()) return false
        return keywords.any { k -> text.contains(k, ignoreCase = true) }
    }

    fun handleVoiceAvatarMessage(message: ChatMessage?) {
        if (!hasInitializedVoiceAvatarFromSnapshot) {
            hasInitializedVoiceAvatarFromSnapshot = true
            if (message?.sender == "ai" && message.contentStream == null) {
                lastHandledVoiceAvatarMessageKey = buildVoiceAvatarMessageKey(message)
                return
            }
        }

        when (message?.sender) {
            "think" -> startVoiceAvatarThinking()
            "ai" -> {
                if (message.contentStream != null) {
                    startVoiceAvatarThinking()
                    return
                }

                val messageKey = buildVoiceAvatarMessageKey(message)
                if (lastHandledVoiceAvatarMessageKey == messageKey) {
                    return
                }
                lastHandledVoiceAvatarMessageKey = messageKey

                val triggerName = AvatarEmotionManager.extractMoodTagValue(message.content)
                if (!triggerName.isNullOrBlank()) {
                    pushVoiceAvatarMotion(
                        emotion = AvatarEmotionManager.analyzeEmotion(message.content),
                        triggerName = triggerName,
                        playOnce = true
                    )
                    return
                }

                val emotion = AvatarEmotionManager.analyzeEmotion(message.content)
                if (emotion == AvatarEmotion.IDLE) {
                    resetVoiceAvatarToIdle()
                } else {
                    pushVoiceAvatarMotion(emotion = emotion, playOnce = true)
                }
            }
        }
    }

    fun syncVoiceAvatarWithProcessingState(
        state: InputProcessingState,
        latestMessage: ChatMessage?
    ) {
        val shouldResetThinking =
            (state is InputProcessingState.Idle || state is InputProcessingState.Error) &&
                voiceAvatarMotionRequest.triggerName.isNullOrBlank() &&
                voiceAvatarMotionRequest.emotion == AvatarEmotion.THINKING
        if (!shouldResetThinking) {
            return
        }

        val hasCompletedAiMessage =
            latestMessage?.sender == "ai" && latestMessage.contentStream == null
        if (!hasCompletedAiMessage) {
            resetVoiceAvatarToIdle()
        }
    }

    private fun buildVoiceAvatarMessageKey(message: ChatMessage): String {
        return "${message.sender}:${message.timestamp}:${message.content.hashCode()}:${message.contentStream == null}"
    }

    private fun pushVoiceAvatarMotion(
        emotion: AvatarEmotion,
        triggerName: String? = null,
        playOnce: Boolean
    ) {
        voiceAvatarSequence += 1
        voiceAvatarMotionRequest = VoiceAvatarMotionRequest(
            emotion = emotion,
            triggerName = triggerName,
            playOnce = playOnce,
            sequence = voiceAvatarSequence
        )
    }

    private fun startVoiceAvatarThinking() {
        pushVoiceAvatarMotion(emotion = AvatarEmotion.THINKING, playOnce = false)
    }

    private fun resetVoiceAvatarToIdle() {
        pushVoiceAvatarMotion(emotion = AvatarEmotion.IDLE, playOnce = false)
    }

    private fun stripVoiceAvatarTags(content: String): String {
        return AvatarEmotionManager.stripXmlLikeTags(content)
    }
}

@Composable
 fun rememberFloatingFullscreenModeViewModel(
     context: Context,
     floatContext: FloatContext,
     coroutineScope: CoroutineScope,
     initialWaveActive: Boolean
 ) = remember(context, initialWaveActive) {
     FloatingFullscreenModeViewModel(context, floatContext, coroutineScope, initialWaveActive)
 }
