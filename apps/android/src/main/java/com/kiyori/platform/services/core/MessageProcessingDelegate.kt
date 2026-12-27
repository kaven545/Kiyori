package com.kiyori.platform.services.core

import android.content.Context
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.*
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ChatMessageDisplayMode
import com.ai.assistance.operit.data.model.ChatMessageTimestampAllocator
import com.ai.assistance.operit.data.model.ChatTurnOptions
import com.ai.assistance.operit.data.model.ConversationAuditCompletenessStatus
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.InputProcessingState as EnhancedInputProcessingState
import com.ai.assistance.operit.data.model.PromptFunctionType
import com.ai.assistance.operit.data.model.ProviderUsageAggregate
import com.ai.assistance.operit.data.model.toProviderUsageAggregate
import com.ai.assistance.operit.data.model.withProviderUsageAggregate
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.ai.assistance.operit.ui.features.chat.webview.workspace.WorkspaceBackupManager
import com.ai.assistance.operit.util.WaifuMessageProcessor
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.kiyori.data.audit.ConversationAuditEventRequest
import com.kiyori.data.audit.ConversationAuditPayloadInput
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.data.audit.resolveConversationAuditTextChange
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.preferences.WaifuPreferences
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatUtils
import com.kiyori.platform.util.TtsSegmenter
import com.kiyori.platform.util.stream.SecondaryStreamObservation
import com.kiyori.platform.util.stream.SharedStream
import com.kiyori.platform.util.stream.TextStreamEventCarrier
import com.kiyori.platform.util.stream.TextStreamEventType
import com.kiyori.platform.util.WaifuSegmentMessageStore
import com.kiyori.platform.util.WaifuSegmentUpdate
import com.kiyori.platform.util.stream.applyRevisionEvents
import com.kiyori.platform.util.stream.TextStreamRevisionTracker
import com.kiyori.platform.util.stream.claimPrimaryMessageFailureOwner
import com.kiyori.platform.util.stream.collectForMessageFailureOwner
import com.kiyori.platform.util.stream.extractMessageFailureExecutionId
import com.kiyori.platform.util.stream.observeSecondaryStream
import com.kiyori.platform.util.stream.snapshotMessageFailure
import com.kiyori.runtime.api.chat.AssistantResponseCompletionPolicy
import com.kiyori.runtime.api.chat.AssistantTurnDiagnostics
import com.kiyori.runtime.api.chat.AssistantTurnFailureKind
import com.kiyori.runtime.api.chat.AssistantTurnFailurePolicy
import com.kiyori.runtime.api.chat.llmprovider.ProviderRequestContext
import com.kiyori.runtime.api.chat.llmprovider.RequestThinkingQualityOverride
import com.kiyori.runtime.api.chat.llmprovider.isModelOutputLimit
import com.kiyori.runtime.chat.AIMessageManager
import com.kiyori.runtime.chat.AssistantReplayEligibility
import com.kiyori.runtime.chat.AssistantReplayHistoryProjector
import com.kiyori.runtime.chat.AssistantTurnCancellationPolicy
import com.kiyori.runtime.chat.AssistantTurnCancellationSource
import com.kiyori.runtime.chat.AssistantTurnCancellationTerminal
import com.kiyori.runtime.chat.logMessageTiming
import com.kiyori.runtime.chat.messageTimingNow
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.ToolProgressBus
import com.kiyori.runtime.tools.agent.PhoneAgentJobRegistry
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 推荐词填充策略：默认仅在空白草稿时填入，不覆盖用户已输入内容。 */
enum class StarterPromptDraftMode {
    FILL_IF_BLANK,
    INSERT_AT_SELECTION,
}

/** 推荐词应用结果，供调用方区分成功填充、按选区插入、保留现有草稿或跨会话过期回调。 */
enum class StarterPromptApplyResult {
    FILLED,
    INSERTED,
    PRESERVED_EXISTING_DRAFT,
    STALE_CHAT,
    BLANK_PROMPT,
}

/** 输入框只展示当前对话。切换、定向写入与按快照消费必须作为整体执行，不能跨对话读取展示值。 */
internal class ChatComposerDrafts {
    private val drafts = mutableMapOf<String, TextFieldValue>()
    private var activeId: String? = null
    private var version: Long = 0L
    private val visible = MutableStateFlow(TextFieldValue(""))
    val current = visible.asStateFlow()

    @Synchronized
    fun activeChatId(): String? = activeId

    @Synchronized
    fun version(): Long = version

    @Synchronized
    fun select(chatId: String?) {
        if (activeId == chatId) return
        val unbound = visible.value.takeIf { activeId == null && it.text.isNotEmpty() }
        activeId = chatId
        if (!chatId.isNullOrBlank() && unbound != null && chatId !in drafts) drafts[chatId] = unbound
        visible.value = chatId?.let { drafts[it] } ?: TextFieldValue("")
        version += 1L
    }

    @Synchronized
    fun edit(value: TextFieldValue) {
        val id = activeId
        if (id == null) {
            visible.value = value
            version += 1L
        } else {
            put(id, value)
        }
    }

    @Synchronized
    fun put(chatId: String, value: TextFieldValue) {
        if (chatId.isBlank()) return
        if (value.text.isEmpty()) drafts.remove(chatId) else drafts[chatId] = value
        if (activeId == chatId) visible.value = value
        version += 1L
    }

    @Synchronized
    fun applyStarterPrompt(
        expectedChatId: String?,
        prompt: String,
        mode: StarterPromptDraftMode = StarterPromptDraftMode.FILL_IF_BLANK,
        hasBlockingAttachments: Boolean = false,
    ): StarterPromptApplyResult {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) return StarterPromptApplyResult.BLANK_PROMPT
        if (activeId != expectedChatId) return StarterPromptApplyResult.STALE_CHAT
        val existing = visible.value
        val isBlankDraft = existing.text.isBlank() && !hasBlockingAttachments
        return when (mode) {
            StarterPromptDraftMode.FILL_IF_BLANK -> {
                if (!isBlankDraft) {
                    StarterPromptApplyResult.PRESERVED_EXISTING_DRAFT
                } else {
                    edit(TextFieldValue(cleanPrompt, androidx.compose.ui.text.TextRange(cleanPrompt.length)))
                    StarterPromptApplyResult.FILLED
                }
            }
            StarterPromptDraftMode.INSERT_AT_SELECTION -> {
                if (existing.text.isEmpty()) {
                    edit(TextFieldValue(cleanPrompt, androidx.compose.ui.text.TextRange(cleanPrompt.length)))
                    StarterPromptApplyResult.FILLED
                } else {
                    val start = minOf(existing.selection.start, existing.selection.end).coerceIn(0, existing.text.length)
                    val end = maxOf(existing.selection.start, existing.selection.end).coerceIn(start, existing.text.length)
                    val before = existing.text.substring(0, start)
                    val after = existing.text.substring(end)
                    val needLeadingSpace = before.isNotEmpty() && !before.last().isWhitespace()
                    val needTrailingSpace = after.isNotEmpty() && !after.first().isWhitespace()
                    val insertion = buildString {
                        if (needLeadingSpace) append(' ')
                        append(cleanPrompt)
                        if (needTrailingSpace) append(' ')
                    }
                    val updated = before + insertion + after
                    val cursor = (before.length + insertion.length).coerceAtMost(updated.length)
                    edit(TextFieldValue(updated, androidx.compose.ui.text.TextRange(cursor)))
                    StarterPromptApplyResult.INSERTED
                }
            }
        }
    }

    @Synchronized
    fun textFor(chatId: String): String = drafts[chatId]?.text.orEmpty()

    @Synchronized
    fun matches(chatId: String, text: String): Boolean = activeId == chatId && visible.value.text == text

    @Synchronized
    fun consume(chatId: String, expectedText: String): Boolean {
        if (drafts[chatId]?.text.orEmpty() != expectedText) return false
        put(chatId, TextFieldValue(""))
        return true
    }
}

/** 委托类，负责处理消息处理相关功能 */
class MessageProcessingDelegate(
        private val context: Context,
        private val coroutineScope: CoroutineScope,
        private val getEnhancedAiService: () -> EnhancedAIService?,
        private val getFullChatHistory: suspend (String) -> List<ChatMessage>,
        private val getRuntimeChatHistory: suspend (String) -> List<ChatMessage>,
        private val hasUserMessage: suspend (String) -> Boolean,
        private val addMessageToChat: suspend (String, ChatMessage) -> Unit,
        private val retractStreamingMessages: suspend (String, List<Long>) -> Unit,
        private val saveCurrentChat: suspend (chatId: String) -> Unit,
        private val showErrorMessage: (String) -> Unit,
        private val updateChatTitle: (chatId: String, title: String) -> Unit,
        private val getChatTitle: (chatId: String) -> String?,
        private val onTurnStatisticsReady:
            suspend (chatId: String?, service: EnhancedAIService, nextWindowSize: Int?, turnOptions: ChatTurnOptions) -> Unit,
        private val onTokenLimitExceeded: suspend (
            chatId: String?,
            roleCardId: String?,
            isGroupOrchestrationTurn: Boolean,
            groupParticipantNamesText: String?
        ) -> Unit,
        // 添加自动朗读相关的回调
        private val getIsAutoReadEnabled: () -> Boolean,
        private var speakMessageHandler: (String, Boolean) -> Unit,
        private val sharedAdmissionCoordinator: ChatTurnAdmissionCoordinator? = null,
) {
    companion object {
        private const val TAG = "MessageProcessingDelegate"
        private const val STREAM_SCROLL_THROTTLE_MS = 200L
        private const val STREAM_PERSIST_INTERVAL_MS = 1000L
        // 停止等待有界，避免底层协程在 NonCancellable/慢 I/O 上卡死导致取消锁和 CANCELLING 槽位永久死锁。
        private const val CANCELLATION_JOIN_TIMEOUT_MS = 5_000L

        internal fun completeInterruptedMessage(
            streamingMessage: ChatMessage,
            finalContent: String,
            snapshot: TurnCancellationSnapshot?,
            completedAt: Long,
        ): ChatMessage {
            val replaySafeContent =
                closeInterruptedThinkingMarkup(
                    AssistantReplayHistoryProjector.project(finalContent).content
                )
            val messageWithMetrics =
                snapshot?.let { stats ->
                    streamingMessage.copy(
                        inputTokens = stats.inputTokens,
                        outputTokens = stats.outputTokens,
                        cachedInputTokens = stats.cachedInputTokens,
                        sentAt = stats.sentAt.takeIf { it > 0L } ?: streamingMessage.sentAt,
                        outputDurationMs = stats.outputDurationMs,
                        waitDurationMs = stats.waitDurationMs,
                    )
                } ?: streamingMessage
            return messageWithMetrics.copy(
                content = replaySafeContent,
                contentStream = null,
                completedAt = completedAt,
            )
        }

        /**
         * 将失败回合的已接收内容转换为可持久化的本地投影。
         *
         * 思考-only 内容只保留为本地中断事实，不进入 Provider 历史；空内容不产生消息，
         * 避免把只有传输错误的回合投影成一条看似成功的空回答。
         */
        internal fun projectFailedAssistantMessage(
            streamingMessage: ChatMessage,
            finalContent: String,
            snapshot: TurnCancellationSnapshot?,
            completedAt: Long,
        ): ChatMessage? {
            val replaySafeContent =
                closeInterruptedThinkingMarkup(
                    AssistantReplayHistoryProjector.project(finalContent).content
                )
            val (visibleContent, thinkingContent) =
                ChatUtils.extractThinkingContent(replaySafeContent)
            if (visibleContent.isBlank() && thinkingContent.isBlank()) {
                return null
            }
            return completeInterruptedMessage(
                streamingMessage = streamingMessage,
                finalContent = replaySafeContent,
                snapshot = snapshot,
                completedAt = completedAt,
            )
        }

        /** Provider 已经发出 `<think>` 时，只补齐本地展示标签；这不代表远端执行完成。 */
        private fun closeInterruptedThinkingMarkup(content: String): String {
            val lastOpen = content.lastIndexOf("<think>")
            val lastClose = content.lastIndexOf("</think>")
            return if (lastOpen > lastClose) "$content</think>" else content
        }

        internal data class TurnFailureTerminal(
            val terminalOutcome: String,
            val finalInputState: EnhancedInputProcessingState.Error,
            val shouldNotifyTurnComplete: Boolean,
        )

        internal fun createTurnFailureTerminal(
            message: String,
            failureKind: AssistantTurnFailureKind,
        ): TurnFailureTerminal {
            return TurnFailureTerminal(
                terminalOutcome = failureKind.terminalOutcome,
                finalInputState = EnhancedInputProcessingState.Error(message),
                shouldNotifyTurnComplete = false,
            )
        }

        internal fun applyWaifuTurnMetrics(
            messages: List<ChatMessage>,
            sourceMessage: ChatMessage,
        ): List<ChatMessage> {
            val sourceProviderUsage = sourceMessage.toProviderUsageAggregate()
            return messages.mapIndexed { index, message ->
                val messageWithMetrics =
                    message.copy(
                        inputTokens = sourceMessage.inputTokens,
                        outputTokens = sourceMessage.outputTokens,
                        cachedInputTokens = sourceMessage.cachedInputTokens,
                        sentAt = sourceMessage.sentAt,
                        outputDurationMs = sourceMessage.outputDurationMs,
                        waitDurationMs = sourceMessage.waitDurationMs,
                        completedAt = sourceMessage.completedAt,
                    )
                // Waifu 模式不持久化普通 aiMessage。整轮 provider usage 必须由最后一个
                // 实际分段唯一持有，否则按消息汇总时会重复计费或完全丢失该回合。
                messageWithMetrics.withProviderUsageAggregate(
                    if (index == messages.lastIndex) {
                        sourceProviderUsage
                    } else {
                        ProviderUsageAggregate()
                    }
                )
            }
        }

        /** 审计与展示分别报告故障，任一失败都不得重入正文保存。 */
        internal suspend fun observeFinalMessage(
            onError: suspend (Exception) -> Unit,
            observe: suspend () -> Unit,
        ) {
            coroutineContext.ensureActive()
            try {
                observe()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onError(error)
            }
        }

        /** 统计和完成通知的消费者不同。群聊及自动续聊只能在回执释放后收到完成信号。 */
        internal suspend fun finalizeTurnStatisticsBeforeRelease(
            shouldNotifyTurnComplete: Boolean,
            deferTurnCompleteToAsyncJob: Boolean,
            persistStatistics: suspend () -> Unit,
            onStatisticsError: (Exception) -> Unit,
            releaseRuntime: () -> Boolean,
            notifyTurnComplete: () -> Unit,
        ) {
            var notify = shouldNotifyTurnComplete && !deferTurnCompleteToAsyncJob
            try {
                if (notify) {
                    try {
                        persistStatistics()
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        notify = false
                        throw cancelled
                    } catch (error: Exception) {
                        onStatisticsError(error)
                    }
                }
            } finally {
                if (releaseRuntime() && notify) notifyTurnComplete()
            }
        }
    }



    private fun fallbackConversationTitle(userText: String, attachments: List<AttachmentInfo>): String {
        return attachments.firstOrNull()?.fileName?.trim()?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.new_conversation)
    }

    private fun launchConversationTitleGeneration(
        chatId: String,
        userText: String,
        attachments: List<AttachmentInfo>,
        fallbackTitle: String
    ) {
        coroutineScope.launch(Dispatchers.IO) {
            try {
                val generatedTitle = EnhancedAIService.getChatInstance(context, chatId)
                    .generateConversationTitle(
                        userText = userText,
                        attachmentFileNames = attachments.map { it.fileName }
                    )
                    .trim()
                if (generatedTitle.isNotBlank() && getChatTitle(chatId) == fallbackTitle) {
                    updateChatTitle(chatId, generatedTitle)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "生成对话标题失败", e)
            }
        }
    }

    // 角色卡管理器
    private val characterCardManager = CharacterCardManager.getInstance(context)
    
    // 模型配置管理器
    private val modelConfigManager = ModelConfigManager(context)
    
    // 功能配置管理器，用于获取正确的模型配置ID
    private val functionalConfigManager = FunctionalConfigManager(context)
    private val conversationAuditRepository = ConversationAuditRepository.from(context)
    private val conversationAuditGson: Gson =
        GsonBuilder().disableHtmlEscaping().serializeNulls().create()

    private val composerDrafts = ChatComposerDrafts()
    val userMessage: StateFlow<TextFieldValue> = composerDrafts.current

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _activeStreamingChatIds = MutableStateFlow<Set<String>>(emptySet())
    val activeStreamingChatIds: StateFlow<Set<String>> = _activeStreamingChatIds.asStateFlow()

    private val _inputProcessingStateByChatId =
        MutableStateFlow<Map<String, EnhancedInputProcessingState>>(emptyMap())
    val inputProcessingStateByChatId: StateFlow<Map<String, EnhancedInputProcessingState>> =
        _inputProcessingStateByChatId.asStateFlow()

    private val _scrollToBottomEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val scrollToBottomEvent = _scrollToBottomEvent.asSharedFlow()

    private val _nonFatalErrorEvent = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val nonFatalErrorEvent = _nonFatalErrorEvent.asSharedFlow()

    /** 通过现有聊天通知流展示 ToolPkg Hook 非致命超时，不创建第二套提示通道。 */
    fun reportNonFatalError(message: String) {
        if (message.isBlank()) {
            return
        }
        coroutineScope.launch {
            _nonFatalErrorEvent.emit(message)
        }
    }

    private val _turnCompleteCounterByChatId = MutableStateFlow<Map<String, Long>>(emptyMap())
    val turnCompleteCounterByChatId: StateFlow<Map<String, Long>> =
        _turnCompleteCounterByChatId.asStateFlow()
    private val _currentTurnToolInvocationCountByChatId =
        MutableStateFlow<Map<String, Int>>(emptyMap())
    val currentTurnToolInvocationCountByChatId: StateFlow<Map<String, Int>> =
        _currentTurnToolInvocationCountByChatId.asStateFlow()

    /** 取消方会在 join 前取得活动流。即使等待超时，也必须看到同一轮的最终写入已经开始。 */
    internal class FinalAssistantCommit(private val receipt: ChatTurnSubmissionReceipt) {
        @Volatile var started = false
            private set
        @Volatile private var claimedMessage: ChatMessage? = null

        fun claimedFor(owner: ChatTurnSubmissionReceipt): ChatMessage? =
            if (owner === receipt) claimedMessage else null

        suspend fun requireOwner(coordinator: ChatTurnAdmissionCoordinator, claim: () -> Unit = {}) {
            coroutineContext.ensureActive()
            // 与 beginCancellation 互斥，槽锁内只检查和认领，不触发存储或回执回调。
            val current = coordinator.publishIfRunning(receipt, claim)
            if (!current) throw CancellationException("Assistant turn no longer owns publication")
        }

        private suspend fun persistFinal(
            candidate: ChatMessage,
            write: suspend (ChatMessage) -> Unit,
        ): ChatMessage {
            val snapshot = candidate.copy(contentStream = null)
            // ChatMessage 的正文可变，显示窗口可能持有写入参数，保留独立的回执副本。
            write(snapshot.copy())
            return snapshot
        }

        suspend fun publish(
            coordinator: ChatTurnAdmissionCoordinator,
            candidate: ChatMessage,
            write: suspend (ChatMessage) -> Unit,
            onWriteFailure: suspend (Exception) -> EnhancedInputProcessingState.Error,
            onConfirmed: suspend (ChatMessage) -> Unit,
        ): EnhancedInputProcessingState {
            requireOwner(coordinator) {
                check(!started) { "Final assistant write already attempted" }
                started = true
            }
            val confirmed = try {
                persistFinal(candidate, write)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                try {
                    requireOwner(coordinator)
                } catch (cancelled: CancellationException) {
                    cancelled.addSuppressed(failure)
                    throw cancelled
                }
                return onWriteFailure(failure)
            }
            // 在停止可接管的同一把槽锁中决定快照归属。此后即使发送协程停在回调前，
            // 取消方也会用已认领的快照结算原回执，不会把它补成 null。
            requireOwner(coordinator) { claimedMessage = confirmed }
            receipt.publishFinalAssistantMessage(confirmed)
            // Deferred 回调可以同步发起停止，不能单凭 Job 尚未取消就继续发完成审计。
            requireOwner(coordinator)
            onConfirmed(confirmed)
            requireOwner(coordinator)
            return EnhancedInputProcessingState.Completed
        }

        suspend fun present(
            coordinator: ChatTurnAdmissionCoordinator,
            audit: suspend () -> Unit,
            speak: suspend () -> Unit,
            scroll: () -> Unit,
            onError: suspend (Exception) -> Unit,
        ) {
            requireOwner(coordinator)
            audit()
            requireOwner(coordinator)
            observeFinalMessage(onError, speak)
            requireOwner(coordinator)
            observeFinalMessage(onError) { scroll() }
        }
    }

    private data class ActiveStreamingTurn(
        val message: ChatMessage,
        val finalCommit: FinalAssistantCommit,
        val segmentedMessages: MutableList<ChatMessage>? = null,
    )

    // 当前活跃的AI响应流
    private data class ChatRuntime(
        var sendJob: Job? = null,
        @Volatile var externalRunner: ExternalEngineTurnRunner? = null,
        var responseStream: SharedStream<String>? = null,
        // 取消收尾必须持有运行态对象；Room 不保存 contentStream，重载后无法识别当前流消息。
        @Volatile var activeStreamingTurn: ActiveStreamingTurn? = null,
        var streamCollectionJob: Job? = null,
        var stateCollectionJob: Job? = null,
        var currentTurnOptions: ChatTurnOptions = ChatTurnOptions(),
        var requestSentAt: Long = 0L,
        var requestStartElapsed: Long = 0L,
        var firstResponseElapsed: Long? = null,
        val cancellationMutex: Mutex = Mutex(),
        val isLoading: MutableStateFlow<Boolean> = MutableStateFlow(false)
    )

    private val admissionCoordinator = sharedAdmissionCoordinator ?: ChatTurnAdmissionCoordinator()

    /**
     * 普通发送的跨阶段状态载体。
     *
     * 发送过程包含模型配置读取、消息持久化、Responses 提交、流式观察和收尾等多个挂起点。
     * 如果把这些值全部作为一个 suspend 方法的局部变量，Kotlin 会把它们展开到同一个 DEX
     * continuation，vivo Android 16 的 ART 解释器可能在恢复这个巨大状态机时触发 unused-e6。
     * 将状态集中到对象字段后，每个阶段的 continuation 只需要保存对象引用，不再复制整轮局部变量。
     */
    private class SendUserMessageTurnState(
        val attachments: List<AttachmentInfo>,
        val chatId: String,
        val originalMessageText: String,
        val persistedGroupInput: ChatMessage?,
        val proxySenderNameOverride: String?,
        val workspacePath: String?,
        val workspaceEnv: String?,
        val promptFunctionType: PromptFunctionType,
        val roleCardId: String,
        val enableThinking: Boolean,
        val enableMemoryAutoUpdate: Boolean,
        val maxTokens: Int,
        val tokenUsageThreshold: Double,
        val replyToMessage: ChatMessage?,
        val isAutoContinuation: Boolean,
        val enableSummary: Boolean,
        val chatModelConfigIdOverride: String?,
        val chatModelIndexOverride: Int?,
        val memorySpaceIdOverride: String?,
        val suppressUserMessageInHistory: Boolean,
        val isGroupOrchestrationTurn: Boolean,
        val groupParticipantNamesText: String?,
        val turnOptions: ChatTurnOptions,
        val chatRuntime: ChatRuntime,
        val receipt: ChatTurnSubmissionReceipt,
        val frozenBuiltInPlanRoute: com.kiyori.capability.engines.ExecutionRoute.BuiltInPlan? = null,
    ) {
        val turnId: Long = receipt.turnId
        val finalCommit = FinalAssistantCommit(receipt)
        val activeChatId: String = chatId
        val effectivePersistTurn: Boolean = turnOptions.persistTurn
        val effectiveHideUserMessage: Boolean =
            effectivePersistTurn && turnOptions.hideUserMessage

        var sendUserMessageStartTime: Long = 0L
        var finalMessageContent: String = ""
        var userMessageAdded: Boolean = false
        lateinit var userMessage: ChatMessage
        var toolHandler: AIToolHandler? = null
        var workspaceToolHookSession: WorkspaceBackupManager.WorkspaceToolHookSession? = null

        lateinit var service: EnhancedAIService
        var providerExecutionStarted: Boolean = false
        var characterName: String? = null
        var avatarUri: String? = null
        var currentRoleName: String = ""
        lateinit var chatHistory: List<ChatMessage>
        var requestMessageContent: String = ""
        var provider: String = ""
        var modelName: String = ""
        var effectiveMaxTokens: Int = 0
        var effectiveTokenUsageThreshold: Double = Double.MAX_VALUE
        var effectiveOnTokenLimitExceeded: (suspend () -> Unit)? = null

        var isWaifuModeEnabled: Boolean = false
        var waifuCharDelay: Int = 0
        var waifuRemovePunctuation: Boolean = false
        lateinit var sharedCharStream: SharedStream<String>
        lateinit var aiMessage: ChatMessage
        val waifuEmittedMessages: MutableList<ChatMessage> = mutableListOf()
        var didStreamAutoRead: Boolean = false

        var requestSentAt: Long = 0L
        var requestStartElapsed: Long = 0L
        var responseStartTime: Long = 0L
        var firstResponseElapsed: Long? = null
        var turnInputTokens: Int = 0
        var turnOutputTokens: Int = 0
        var turnCachedInputTokens: Int = 0
        var turnProviderUsage: ProviderUsageAggregate = ProviderUsageAggregate()
        var calculateNextWindowSize: (suspend () -> Int?)? = null

        var shouldNotifyTurnComplete: Boolean = false
        var finalInputStateAfterSend: EnhancedInputProcessingState? = null
        var cancellationToPropagate: kotlinx.coroutines.CancellationException? = null
        var receivedChunkCount: Int = 0
        var lastAuditedContent: String = ""
        var terminalOutcome: String = "unknown"
        var terminalCancellationSource: AssistantTurnCancellationSource? = null
        var providerRequestContextPresent: Boolean = false
        var providerRequestContext: ProviderRequestContext? = null
        var terminalFailure: Throwable? = null

        fun hasAiMessage(): Boolean = this::aiMessage.isInitialized

        fun visibleContentLength(): Int {
            return if (this::aiMessage.isInitialized) aiMessage.content.length else 0
        }
    }

    private val chatRuntimes = ConcurrentHashMap<String, ChatRuntime>()
    private val lastScrollEmitMsByChatKey = ConcurrentHashMap<String, AtomicLong>()
    private val suppressIdleCompletedStateByChatId = ConcurrentHashMap<String, Boolean>()
    private val pendingAsyncSummaryUiByChatId = ConcurrentHashMap<String, Boolean>()

    private fun chatKey(chatId: String?): String = chatId ?: "__DEFAULT_CHAT__"

    private fun tryEmitScrollToBottomThrottled(chatId: String?) {
        val key = chatKey(chatId)
        val now = System.currentTimeMillis()
        val last = lastScrollEmitMsByChatKey.getOrPut(key) { AtomicLong(0L) }
        val prev = last.get()
        if (now - prev >= STREAM_SCROLL_THROTTLE_MS && last.compareAndSet(prev, now)) {
            _scrollToBottomEvent.tryEmit(Unit)
        }
    }

    private fun forceEmitScrollToBottom(chatId: String?) {
        val key = chatKey(chatId)
        lastScrollEmitMsByChatKey.getOrPut(key) { AtomicLong(0L) }.set(System.currentTimeMillis())
        _scrollToBottomEvent.tryEmit(Unit)
    }

    private fun runtimeFor(chatId: String?): ChatRuntime {
        val key = chatKey(chatId)
        return chatRuntimes.computeIfAbsent(key) { ChatRuntime() }
    }

    private fun updateGlobalLoadingState() {
        val anyLoading = chatRuntimes.values.any { it.isLoading.value }
        val activeChatIds = chatRuntimes
            .filter { (_, runtime) -> runtime.isLoading.value }
            .keys
            .filter { it != "__DEFAULT_CHAT__" }
            .toSet()

        _activeStreamingChatIds.value = activeChatIds
        _isLoading.value = anyLoading
    }

    private fun isTerminalInputState(state: EnhancedInputProcessingState): Boolean {
        return state is EnhancedInputProcessingState.Idle ||
            state is EnhancedInputProcessingState.Completed
    }

    private fun setChatInputProcessingState(chatId: String?, state: EnhancedInputProcessingState) {
        if (chatId != null &&
            runtimeFor(chatId).isLoading.value &&
            isTerminalInputState(state)
        ) {
            return
        }
        if (chatId != null && suppressIdleCompletedStateByChatId.containsKey(chatId)) {
            if (isTerminalInputState(state)) {
                return
            }
        }
        if (state !is EnhancedInputProcessingState.ExecutingTool &&
            state !is EnhancedInputProcessingState.Summarizing
        ) {
            // GROUP-10：仅清理本对话的工具进度桶，绝不误清其他并发会话的进度。
            ToolProgressBus.clearForChat(chatId)
        }
        val key = chatKey(chatId)
        _inputProcessingStateByChatId.update { current -> current + (key to state) }
    }

    fun setSuppressIdleCompletedStateForChat(chatId: String, suppress: Boolean) {
        if (suppress) {
            suppressIdleCompletedStateByChatId[chatId] = true
        } else {
            suppressIdleCompletedStateByChatId.remove(chatId)
        }
    }

    fun setPendingAsyncSummaryUiForChat(chatId: String, pending: Boolean) {
        if (pending) {
            pendingAsyncSummaryUiByChatId[chatId] = true
        } else {
            pendingAsyncSummaryUiByChatId.remove(chatId)
        }
    }

    fun setInputProcessingStateForChat(chatId: String, state: EnhancedInputProcessingState) {
        setChatInputProcessingState(chatId, state)
    }

    fun getInputProcessingStateForChat(chatId: String): EnhancedInputProcessingState {
        return _inputProcessingStateByChatId.value[chatKey(chatId)] ?: EnhancedInputProcessingState.Idle
    }

    suspend fun buildUserMessageContentForGroupOrchestration(
        messageText: String,
        attachments: List<AttachmentInfo>,
        workspacePath: String?,
        workspaceEnv: String?,
        replyToMessage: ChatMessage?,
        chatId: String? = null
    ): String = withContext(Dispatchers.IO) {
        val totalStartTime = messageTimingNow()
        val configId = functionalConfigManager.getConfigIdForFunction(FunctionType.CHAT)
        val currentModelConfig = modelConfigManager.getModelConfigFlow(configId).first()
        val mediaCapabilities =
            com.kiyori.runtime.api.chat.llmprovider.ModelMediaInputCapabilities.resolve(currentModelConfig)
        val enableDirectImageProcessing = mediaCapabilities.image
        val enableDirectAudioProcessing = mediaCapabilities.audio
        val enableDirectVideoProcessing = mediaCapabilities.video

        val finalMessageContent = AIMessageManager.buildUserMessageContent(
            context = context,
            messageText = messageText,
            attachments = attachments,
            workspacePath = workspacePath,
            workspaceEnv = workspaceEnv,
            replyToMessage = replyToMessage,
            enableDirectImageProcessing = enableDirectImageProcessing,
            enableDirectAudioProcessing = enableDirectAudioProcessing,
            enableDirectVideoProcessing = enableDirectVideoProcessing,
            chatId = chatId,
            onHookTimeout = { pluginIdentifier ->
                reportNonFatalError(
                    context.getString(
                        R.string.toolpkg_hook_timeout_continue_sending_with_plugin,
                        pluginIdentifier
                    )
                )
            }
        )
        logMessageTiming(
            stage = "delegate.groupOrchestration.buildUserMessageContent",
            startTimeMs = totalStartTime,
            details = "attachments=${attachments.size}, configId=$configId, finalLength=${finalMessageContent.length}"
        )
        finalMessageContent
    }

    fun getResponseStream(chatId: String): SharedStream<String>? {
        return chatRuntimes[chatKey(chatId)]?.responseStream
    }

    private fun resolveFinalContent(aiMessage: ChatMessage): String {
        val sharedStream = aiMessage.contentStream as? SharedStream<String>
        val chunks = sharedStream?.replayCache
        if (!chunks.isNullOrEmpty()) {
            val events = (aiMessage.contentStream as? TextStreamEventCarrier)
                ?.eventChannel?.replayCache.orEmpty()
            return applyRevisionEvents(chunks.joinToString(""), events)
        }
        return aiMessage.content
    }

    private fun ChatMessage.withTurnMetrics(
        inputTokens: Int,
        outputTokens: Int,
        cachedInputTokens: Int,
        sentAt: Long,
        outputDurationMs: Long,
        waitDurationMs: Long
    ): ChatMessage {
        return copy(
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            cachedInputTokens = cachedInputTokens,
            sentAt = sentAt,
            outputDurationMs = outputDurationMs,
            waitDurationMs = waitDurationMs
        )
    }

    internal data class TurnCancellationSnapshot(
        val inputTokens: Int,
        val outputTokens: Int,
        val cachedInputTokens: Int,
        val sentAt: Long,
        val outputDurationMs: Long,
        val waitDurationMs: Long,
    )

    private fun readCurrentTurnCancellationSnapshot(chatId: String): TurnCancellationSnapshot? {
        val runtime = runtimeFor(chatId)
        return runCatching {
            val snapshot = EnhancedAIService.getChatInstance(context, chatId).captureCurrentTurnTokenSnapshot()
            val sentAt = runtime.requestSentAt
            val firstResponseElapsed = runtime.firstResponseElapsed
            val waitDurationMs =
                if (runtime.requestStartElapsed > 0L && firstResponseElapsed != null) {
                    (firstResponseElapsed - runtime.requestStartElapsed).coerceAtLeast(0L)
                } else {
                    0L
                }
            val outputDurationMs =
                if (firstResponseElapsed != null) {
                    (messageTimingNow() - firstResponseElapsed).coerceAtLeast(0L)
                } else {
                    0L
                }
            TurnCancellationSnapshot(
                inputTokens = snapshot.inputTokens,
                outputTokens = snapshot.outputTokens,
                cachedInputTokens = snapshot.cachedInputTokens,
                sentAt = sentAt,
                outputDurationMs = outputDurationMs,
                waitDurationMs = waitDurationMs,
            )
        }.onFailure {
            AppLogger.w(TAG, "读取取消请求的统计快照失败", it)
        }.getOrNull()
    }

    private suspend fun detachStreamingAiMessage(
        chatId: String,
        activeTurn: ActiveStreamingTurn,
        snapshot: TurnCancellationSnapshot? = null,
    ): ChatMessage {
        val streamingMessage = activeTurn.message
        val finalContent = resolveFinalContent(streamingMessage)
        val completedAt = System.currentTimeMillis()
        val finalMessage =
            completeInterruptedMessage(
                streamingMessage = streamingMessage,
                finalContent = finalContent,
                snapshot = snapshot,
                completedAt = completedAt,
            )
        streamingMessage.content = finalMessage.content
        streamingMessage.contentStream = null
        val shouldPersistMessage = AssistantReplayHistoryProjector.isDurable(finalMessage.content)
        val messages = getRuntimeChatHistory(chatId)
        // ChatHistoryDelegate.addMessageToChat 已持有每会话互斥锁并在后台持久化；切到 Dispatchers.Main
        // 会在长消息 UI 繁忙时卡死停止收尾，并让 Room 写入与 ToolPkg 钩子抢占主线程。
        withContext(Dispatchers.IO) {
            snapshot?.let { stats ->
                val matchingUserMessage =
                    messages.lastOrNull { message ->
                        message.sender == "user" &&
                            message.sentAt == (stats.sentAt.takeIf { it > 0L } ?: streamingMessage.sentAt)
                    }
                if (matchingUserMessage != null) {
                    addMessageToChat(
                        chatId,
                        matchingUserMessage.withTurnMetrics(
                            inputTokens = stats.inputTokens,
                            outputTokens = stats.outputTokens,
                            cachedInputTokens = stats.cachedInputTokens,
                            sentAt = stats.sentAt.takeIf { it > 0L } ?: matchingUserMessage.sentAt,
                            outputDurationMs = stats.outputDurationMs,
                            waitDurationMs = stats.waitDurationMs,
                        ),
                    )
                }
            }
            val segmentedMessages = activeTurn.segmentedMessages
            if (segmentedMessages == null) {
                if (shouldPersistMessage) {
                    addMessageToChat(chatId, finalMessage)
                }
            } else {
                segmentedMessages.forEach { segmentMessage ->
                    if (
                        AssistantReplayHistoryProjector.isDurable(segmentMessage.content)
                    ) {
                        addMessageToChat(
                            chatId,
                            segmentMessage.copy(
                                inputTokens = finalMessage.inputTokens,
                                outputTokens = finalMessage.outputTokens,
                                cachedInputTokens = finalMessage.cachedInputTokens,
                                sentAt = finalMessage.sentAt,
                                outputDurationMs = finalMessage.outputDurationMs,
                                waitDurationMs = finalMessage.waitDurationMs,
                                completedAt = completedAt,
                            ),
                        )
                    }
                }
            }
        }
        return finalMessage
    }

    /**
     * 失败回合只保存已经收到且可持久化的 assistant 本地投影。
     *
     * Responses 正文中断时提交状态仍然未知，不能重发原 POST；消息层必须在清理活动流前固定
     * 当前共享流内容，并让后续输入从没有未闭合工具事务的历史继续。reasoning-only 投影只用于
     * 本地呈现和审计，不进入下一次 Provider 请求。
     */
    private suspend fun persistFailedAssistantProjection(
        state: SendUserMessageTurnState,
    ): ChatMessage? {
        if (!state.effectivePersistTurn || !state.hasAiMessage()) {
            return null
        }
        val activeTurn = state.chatRuntime.activeStreamingTurn ?: return null
        val finalContent = resolveFinalContent(activeTurn.message)
        projectFailedAssistantMessage(
            streamingMessage = activeTurn.message,
            finalContent = finalContent,
            snapshot = null,
            completedAt = System.currentTimeMillis(),
        ) ?: return null
        val persistedMessage =
            detachStreamingAiMessage(
                chatId = state.chatId,
                activeTurn = activeTurn,
                snapshot = readCurrentTurnCancellationSnapshot(state.chatId),
            )
        // detachStreamingAiMessage 使用同一 replay 投影；保留其实际返回值作为失败回合的唯一消息快照。
        state.aiMessage = persistedMessage
        state.receipt.publishFinalAssistantMessage(persistedMessage)
        return persistedMessage
    }

    private suspend fun cancelMessageInternal(
        chatId: String,
        keepPartialResponse: Boolean,
        expectedTurnId: Long? = null,
        source: AssistantTurnCancellationSource,
    ) {
        val chatRuntime = runtimeFor(chatId)
        chatRuntime.cancellationMutex.withLock {
            val receipt = admissionCoordinator.beginCancellation(chatId, expectedTurnId) ?: return@withLock
            val claimedMessage = chatRuntime.activeStreamingTurn?.finalCommit?.claimedFor(receipt)
            // 接管后必须等待旧 Job 退出，不能因发起取消的调用方离开而放行下一轮。
            withContext(NonCancellable) {
                try {
                    val activeTurn = if (keepPartialResponse) chatRuntime.activeStreamingTurn else null
                    val snapshot =
                        if (activeTurn != null) readCurrentTurnCancellationSnapshot(chatId) else null
                    try {
                        AIMessageManager.cancelOperation(
                            chatId = chatId,
                            source = source,
                            operationId = receipt.turnId,
                        )
                    } finally {
                        val sendJob = chatRuntime.sendJob
                        // Give app-server a bounded opportunity to confirm interruption. Losing
                        // the transport alone cannot establish whether a turn finished remotely.
                        chatRuntime.externalRunner?.let { runner ->
                            withTimeoutOrNull(4000L) {
                                if (runner.interrupt(chatId, receipt.turnId)) sendJob?.join()
                            }
                        }
                        sendJob?.cancel()
                        chatRuntime.stateCollectionJob?.cancel()
                        chatRuntime.streamCollectionJob?.cancel()
                        val joined = withTimeoutOrNull(CANCELLATION_JOIN_TIMEOUT_MS) {
                            sendJob?.join()
                            // 请求准备期间可能刚好注册了独立的流收集器，发送 Job 退出后再收敛一次。
                            chatRuntime.stateCollectionJob?.cancelAndJoin()
                            chatRuntime.streamCollectionJob?.cancelAndJoin()
                            true
                        }
                        if (joined == null) {
                            AppLogger.w(
                                TAG,
                                "取消回合等待旧协程退出超时 (${CANCELLATION_JOIN_TIMEOUT_MS}ms)，强制推进收尾释放槽位: chatId=$chatId, turnId=${receipt.turnId}"
                            )
                            chatRuntime.stateCollectionJob?.cancel()
                            chatRuntime.streamCollectionJob?.cancel()
                        }
                    }
                    if (activeTurn != null && !activeTurn.finalCommit.started) {
                        // 取消清理仍持有本轮槽位。把已经投影的正文交给同一回执，避免续聊后按时间猜测归属。
                        val partial = detachStreamingAiMessage(chatId, activeTurn, snapshot)
                        if (AssistantReplayHistoryProjector.isDurable(partial.content)) {
                            receipt.publishFinalAssistantMessage(partial)
                        }
                    }
                    if (keepPartialResponse && chatRuntime.currentTurnOptions.persistTurn) {
                        withContext(Dispatchers.IO) { saveCurrentChat(chatId) }
                    }
                } finally {
                    cleanupRuntimeAfterSend(
                        chatId, chatRuntime, receipt.turnId, EnhancedInputProcessingState.Idle,
                        fromCancellation = true,
                        finalMessage = claimedMessage,
                    )
                }
            }
        }
    }

    internal fun getActiveTurnReceipt(chatId: String): ChatTurnSubmissionReceipt? =
        admissionCoordinator.activeReceipt(chatId)

    fun getActiveTurnId(chatId: String): Long = getActiveTurnReceipt(chatId)?.turnId ?: 0L

    fun cancelMessage(chatId: String) {
        val expectedTurnId = getActiveTurnId(chatId)
        if (expectedTurnId > 0L) {
            cancelMessage(chatId, expectedTurnId)
        } else {
            // 无活跃回执但 UI 仍滞留在处理态（如迟到状态或异常中断）时，主动恢复为空闲并允许立即续聊。
            recoverStaleProcessingState(chatId)
        }
    }

    internal fun recoverStaleProcessingState(chatId: String) {
        if (getActiveTurnId(chatId) > 0L) return
        val chatRuntime = runtimeFor(chatId)
        val currentState = getInputProcessingStateForChat(chatId)
        val isStuckActiveState =
            chatRuntime.isLoading.value ||
                currentState is EnhancedInputProcessingState.Connecting ||
                currentState is EnhancedInputProcessingState.Processing ||
                currentState is EnhancedInputProcessingState.Receiving ||
                currentState is EnhancedInputProcessingState.ExecutingTool ||
                currentState is EnhancedInputProcessingState.ToolProgress ||
                currentState is EnhancedInputProcessingState.ProcessingToolResult ||
                currentState is EnhancedInputProcessingState.Summarizing
        if (!isStuckActiveState) return
        AppLogger.w(
            TAG,
            "检测到无活跃回执但状态停留在 $currentState，执行强制空闲恢复: chatId=$chatId"
        )
        suppressIdleCompletedStateByChatId.remove(chatId)
        pendingAsyncSummaryUiByChatId.remove(chatId)
        chatRuntime.isLoading.value = false
        clearCurrentTurnToolInvocationCount(chatId)
        updateGlobalLoadingState()
        setChatInputProcessingState(chatId, EnhancedInputProcessingState.Idle)
        runCatching {
            EnhancedAIService.getChatInstance(context, chatId)
                .setInputProcessingState(EnhancedInputProcessingState.Idle)
        }
        runCatching {
            AIMessageManager.cancelOperation(
                chatId = chatId,
                source = AssistantTurnCancellationSource.USER_STOP,
            )
        }
    }

    /**
     * 仅取消匹配冻结 turnId 的活跃回合；延迟到达的旧连接关闭回调绝不会误杀同聊天的新回合。
     */
    fun cancelMessage(chatId: String, expectedTurnId: Long) {
        if (expectedTurnId <= 0L) return
        if (getActiveTurnId(chatId) != expectedTurnId) return
        coroutineScope.launch(Dispatchers.IO) {
            cancelMessageInternal(
                chatId = chatId,
                keepPartialResponse = true,
                expectedTurnId = expectedTurnId,
                source = AssistantTurnCancellationSource.USER_STOP,
            )
        }
    }

    suspend fun cancelMessageForDestructiveMutation(chatId: String) {
        cancelMessageInternal(
            chatId = chatId,
            keepPartialResponse = false,
            source = AssistantTurnCancellationSource.DESTRUCTIVE_HISTORY_MUTATION,
        )
    }

    init {
        AppLogger.d(TAG, "MessageProcessingDelegate初始化: 创建滚动事件流")
    }

    fun setActiveDraftChat(chatId: String?) = composerDrafts.select(chatId)

    fun activeDraftChatId(): String? = composerDrafts.activeChatId()

    fun draftVersion(): Long = composerDrafts.version()

    fun updateUserMessage(message: String) = composerDrafts.edit(TextFieldValue(message))

    fun updateUserMessage(value: TextFieldValue) = composerDrafts.edit(value)

    fun applyStarterPrompt(
        expectedChatId: String?,
        prompt: String,
        mode: StarterPromptDraftMode = StarterPromptDraftMode.FILL_IF_BLANK,
        hasBlockingAttachments: Boolean = false,
    ): StarterPromptApplyResult =
        composerDrafts.applyStarterPrompt(
            expectedChatId = expectedChatId,
            prompt = prompt,
            mode = mode,
            hasBlockingAttachments = hasBlockingAttachments,
        )

    fun setDraftForChat(chatId: String, value: TextFieldValue) = composerDrafts.put(chatId, value)

    internal fun draftTextForChat(chatId: String): String = composerDrafts.textFor(chatId)

    internal fun matchesActiveDraft(chatId: String, text: String) = composerDrafts.matches(chatId, text)

    internal fun consumeSubmittedDraft(chatId: String, expectedText: String) =
        composerDrafts.consume(chatId, expectedText)

    fun scrollToBottom() {
        _scrollToBottomEvent.tryEmit(Unit)
    }

    fun getTurnCompleteCounter(chatId: String): Long {
        return _turnCompleteCounterByChatId.value[chatId] ?: 0L
    }

    fun isChatLoading(chatId: String): Boolean {
        return runtimeFor(chatId).isLoading.value
    }

    suspend fun awaitChatTurnIdleForHistoryBoundary(chatId: String) {
        runtimeFor(chatId).isLoading.first { isLoading -> !isLoading }
    }

    fun setSpeakMessageHandler(handler: (String, Boolean) -> Unit) {
        speakMessageHandler = handler
    }

    private fun resetCurrentTurnToolInvocationCount(chatId: String) {
        _currentTurnToolInvocationCountByChatId.update { current -> current + (chatId to 0) }
    }

    private fun incrementCurrentTurnToolInvocationCount(receipt: ChatTurnSubmissionReceipt) {
        admissionCoordinator.publishIfRunning(receipt) {
            _currentTurnToolInvocationCountByChatId.update { current ->
                current + (receipt.chatId to ((current[receipt.chatId] ?: 0) + 1))
            }
        }
    }

    private fun collectTurnInputState(
        receipt: ChatTurnSubmissionReceipt,
        service: EnhancedAIService,
    ): Job = coroutineScope.launch {
        var lastErrorMessage: String? = null
        service.inputProcessingState.collect { state ->
            admissionCoordinator.publishIfRunning(receipt) {
                setChatInputProcessingState(receipt.chatId, state)
            }
            if (state is EnhancedInputProcessingState.Error) {
                val message = state.message
                if (message != lastErrorMessage) {
                    lastErrorMessage = message
                    withContext(Dispatchers.Main) {
                        admissionCoordinator.publishIfRunning(receipt) { showErrorMessage(message) }
                    }
                }
            } else {
                lastErrorMessage = null
            }
        }
    }

    private fun clearCurrentTurnToolInvocationCount(chatId: String) {
        _currentTurnToolInvocationCountByChatId.update { current -> current - chatId }
    }

    fun sendUserMessage(
            attachments: List<AttachmentInfo> = emptyList(),
            chatId: String,
            messageTextOverride: String? = null,
            consumeComposerDraft: Boolean = false,
            persistedGroupInput: ChatMessage? = null,
            proxySenderNameOverride: String? = null,
            workspacePath: String? = null,
            workspaceEnv: String? = null,
            promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
            roleCardId: String,
            enableThinking: Boolean = false,
            enableMemoryAutoUpdate: Boolean = true,
            maxTokens: Int,
            tokenUsageThreshold: Double,
            replyToMessage: ChatMessage? = null, // 新增回复消息参数
            isAutoContinuation: Boolean = false, // 标识是否为自动续写
            enableSummary: Boolean = true,
            chatModelConfigIdOverride: String? = null,
            chatModelIndexOverride: Int? = null,
            memorySpaceIdOverride: String? = null,
            suppressUserMessageInHistory: Boolean = false,
            isGroupOrchestrationTurn: Boolean = false,
            groupParticipantNamesText: String? = null,
            turnOptions: ChatTurnOptions = ChatTurnOptions()
    ) {
        submitUserMessage(
            attachments = attachments,
            chatId = chatId,
            messageTextOverride = messageTextOverride,
            consumeComposerDraft = consumeComposerDraft,
            persistedGroupInput = persistedGroupInput,
            proxySenderNameOverride = proxySenderNameOverride,
            workspacePath = workspacePath,
            workspaceEnv = workspaceEnv,
            promptFunctionType = promptFunctionType,
            roleCardId = roleCardId,
            enableThinking = enableThinking,
            enableMemoryAutoUpdate = enableMemoryAutoUpdate,
            maxTokens = maxTokens,
            tokenUsageThreshold = tokenUsageThreshold,
            replyToMessage = replyToMessage,
            isAutoContinuation = isAutoContinuation,
            enableSummary = enableSummary,
            chatModelConfigIdOverride = chatModelConfigIdOverride,
            chatModelIndexOverride = chatModelIndexOverride,
            memorySpaceIdOverride = memorySpaceIdOverride,
            suppressUserMessageInHistory = suppressUserMessageInHistory,
            isGroupOrchestrationTurn = isGroupOrchestrationTurn,
            groupParticipantNamesText = groupParticipantNamesText,
            turnOptions = turnOptions
        )
    }

    /**
     * Atomically admits a chat turn through [ChatTurnAdmissionCoordinator] and returns a strongly-typed
     * [ChatTurnSubmissionResult] carrying the bound [ChatTurnSubmissionReceipt] (R2-15).
     */
    fun submitUserMessage(
            attachments: List<AttachmentInfo> = emptyList(),
            chatId: String,
            messageTextOverride: String? = null,
            consumeComposerDraft: Boolean = false,
            persistedGroupInput: ChatMessage? = null,
            proxySenderNameOverride: String? = null,
            workspacePath: String? = null,
            workspaceEnv: String? = null,
            promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
            roleCardId: String,
            enableThinking: Boolean = false,
            enableMemoryAutoUpdate: Boolean = true,
            maxTokens: Int,
            tokenUsageThreshold: Double,
            replyToMessage: ChatMessage? = null,
            isAutoContinuation: Boolean = false,
            enableSummary: Boolean = true,
            chatModelConfigIdOverride: String? = null,
            chatModelIndexOverride: Int? = null,
            memorySpaceIdOverride: String? = null,
            suppressUserMessageInHistory: Boolean = false,
            isGroupOrchestrationTurn: Boolean = false,
            groupParticipantNamesText: String? = null,
            turnOptions: ChatTurnOptions = ChatTurnOptions(),
            frozenBuiltInPlanRoute: com.kiyori.capability.engines.ExecutionRoute.BuiltInPlan? = null,
    ): ChatTurnSubmissionResult {
        require(persistedGroupInput == null || suppressUserMessageInHistory) {
            "Persisted user input requires suppressUserMessageInHistory=true"
        }
        val rawMessageText = messageTextOverride ?: draftTextForChat(chatId)
        // 群组编排模式下，允许空消息（后续成员不需要用户消息）
        if (rawMessageText.isBlank() && attachments.isEmpty() && !isAutoContinuation && !isGroupOrchestrationTurn) {
            AppLogger.d(
                TAG,
                "sendUserMessage忽略: 空消息且无附件, chatId=$chatId, autoContinuation=$isAutoContinuation"
            )
            return ChatTurnSubmissionResult.Rejected(chatId, "Message and attachments are both empty")
        }
        val chatRuntime = runtimeFor(chatId)
        val processing = EnhancedInputProcessingState.Processing(context.getString(R.string.message_processing))
        val originalMessageText = rawMessageText.trim()
        return admissionCoordinator.tryAdmit(chatId) { receipt ->
            if (messageTextOverride == null || consumeComposerDraft) {
                consumeSubmittedDraft(chatId, expectedText = rawMessageText)
            }
            chatRuntime.currentTurnOptions = turnOptions
            chatRuntime.isLoading.value = true
            resetCurrentTurnToolInvocationCount(chatId)
            updateGlobalLoadingState()
            setChatInputProcessingState(chatId, processing)

            val sendJob = coroutineScope.launch(Dispatchers.IO) {
                // ACT-09：切到 IO 协程、离开 slot 锁后、首步模型/工具执行前挂接外部回合护栏；
                // 严禁在 tryAdmit(synchronized(slot)) 内或主线程同步回调 SubagentRuntimeCoordinator，
                // 否则会与 startExternalTurnMonitor(ownershipLock -> activeReceipt) 形成 AB-BA 死锁导致主线程 ANR。
                com.kiyori.runtime.extensions.plugins.subagent.SubagentPermissionBridge
                    .onChatTurnAdmitted
                    ?.invoke(chatId, receipt)
                executeSendUserMessageTurn(
                    attachments = attachments,
                    chatId = chatId,
                    originalMessageText = originalMessageText,
                    persistedGroupInput = persistedGroupInput,
                    proxySenderNameOverride = proxySenderNameOverride,
                    workspacePath = workspacePath,
                    workspaceEnv = workspaceEnv,
                    promptFunctionType = promptFunctionType,
                    roleCardId = roleCardId,
                    enableThinking = enableThinking,
                    enableMemoryAutoUpdate = enableMemoryAutoUpdate,
                    maxTokens = maxTokens,
                    tokenUsageThreshold = tokenUsageThreshold,
                    replyToMessage = replyToMessage,
                    isAutoContinuation = isAutoContinuation,
                    enableSummary = enableSummary,
                    chatModelConfigIdOverride = chatModelConfigIdOverride,
                    chatModelIndexOverride = chatModelIndexOverride,
                    memorySpaceIdOverride = memorySpaceIdOverride,
                    suppressUserMessageInHistory = suppressUserMessageInHistory,
                    isGroupOrchestrationTurn = isGroupOrchestrationTurn,
                    groupParticipantNamesText = groupParticipantNamesText,
                    turnOptions = turnOptions,
                    chatRuntime = chatRuntime,
                    receipt = receipt,
                    frozenBuiltInPlanRoute = frozenBuiltInPlanRoute,
                )
            }
            chatRuntime.sendJob = sendJob
            // 已取消的作用域可能根本不进入 launch 块，仍须终结刚受理的回执。
            sendJob.invokeOnCompletion { failure ->
                if (failure != null) {
                    cleanupRuntimeAfterSend(chatId, chatRuntime, receipt.turnId, EnhancedInputProcessingState.Idle)
                }
            }
        }
    }

    /**
     * Admits and executes an external-engine turn (e.g. Codex) inside the exact same
     * [ChatTurnAdmissionCoordinator] slot shared by the main UI, floating window, and HTTP bridge.
     */
    fun submitExternalEngineTurn(
        chatId: String,
        plan: com.kiyori.capability.engines.TurnPlan,
        promptText: String,
        runner: ExternalEngineTurnRunner,
        consumeComposerDraft: Boolean = true,
    ): ChatTurnSubmissionResult {
        require(plan.chatId == chatId && plan.isExternalEngine && plan.origin.allowsNewEngineRoutes)
        val trimmed = promptText.trim()
        if (trimmed.isEmpty()) {
            return ChatTurnSubmissionResult.Rejected(chatId, "Message is empty")
        }
        val chatRuntime = runtimeFor(chatId)
        val processing = EnhancedInputProcessingState.Processing(context.getString(R.string.message_processing))
        return admissionCoordinator.tryAdmit(chatId) { receipt ->
            if (consumeComposerDraft) {
                consumeSubmittedDraft(chatId, expectedText = promptText)
            }
            chatRuntime.isLoading.value = true
            resetCurrentTurnToolInvocationCount(chatId)
            updateGlobalLoadingState()
            setChatInputProcessingState(chatId, processing)

            fun failureLabel(code: String): EnhancedInputProcessingState.Error {
                val label = when (code) {
                    "USAGE_LIMIT" -> R.string.ex_limit
                    "USAGE_UNAVAILABLE" -> R.string.ex_unavailable
                    "CODEX_MANAGED_SIGN_IN_REQUIRED" -> R.string.codex_managed_login_required
                    "CODEX_UPDATE_REQUIRED", "ANTIGRAVITY_SESSION_UNSUPPORTED", "ANTIGRAVITY_INSTALLATION_INVALID" -> R.string.ex_engine_hint
                    "CODEX_MODEL_CHANGED", "ACP_MODEL_UNAVAILABLE", "ACP_MODEL_MISMATCH",
                    "ACP_EFFORT_UNAVAILABLE", "ACP_EFFORT_MISMATCH" -> R.string.ex_model_missing
                    "CODEX_AUTH_FAILED", "ANTIGRAVITY_AUTH_REQUIRED", "AUTH_REQUIRED" -> R.string.ex_account
                    "BINDING_CHANGED", "HOST_EPOCH_MISMATCH", "IDENTITY_EPOCH_MISMATCH" -> R.string.ex_bad_binding
                    "CODE_HOST_FAILED" -> R.string.ex_host_update
                    "CODEX_PIPE_DISCONNECTED", "CODEX_IDLE_STALL_TIMEOUT", "SUBMISSION_UNCERTAIN",
                    "ACP_STREAM_EOF", "ACP_RPC_TIMEOUT", "ACP_DISCONNECTED", "ACP_CANCEL_UNVERIFIED" -> R.string.ex_uncertain
                    "CODEX_RUNTIME_BUSY", "CODEX_BINARY_UNAVAILABLE", "BIND_TIMEOUT", "HELLO_TIMEOUT",
                    "BIND_PERMISSION_DENIED", "COMPANION_PACKAGE_NOT_FOUND",
                    "ANTIGRAVITY_OPEN_FAILED", "ANTIGRAVITY_BIND_FAILED", "ANTIGRAVITY_HANDSHAKE_INVALID",
                    "RUNTIME_BUSY", "BINARY_NOT_BUNDLED", "PROCESS_LAUNCH_FAILED" -> R.string.ex_engine_hint
                    else -> R.string.engine_failed
                }
                return EnhancedInputProcessingState.Error(context.getString(label))
            }

            val defaultNewChatPrefix = context.getString(R.string.new_conversation)
            val publicationPort = object : TurnPublicationPort {
                override suspend fun persistUserMessage(chatId: String, text: String): ChatMessage {
                    val isFirstMessage = !hasUserMessage(chatId)
                    val existingTitle = getChatTitle(chatId)?.trim().orEmpty()
                    val shouldAutoTitle = isFirstMessage && (
                        existingTitle.isEmpty() ||
                            existingTitle == defaultNewChatPrefix ||
                            existingTitle.startsWith("$defaultNewChatPrefix ")
                        )
                    val userMsg = ChatMessage(
                        sender = "user",
                        content = if (plan.images.isEmpty()) text else
                            text + "\n" + context.getString(R.string.ex_images_sent, plan.images.size),
                        timestamp = System.currentTimeMillis(),
                    )
                    addMessageToChat(chatId, userMsg)
                    if (shouldAutoTitle) {
                        val baselineTitle = existingTitle.ifEmpty {
                            fallbackConversationTitle(trimmed, emptyList()).also { fallback ->
                                updateChatTitle(chatId, fallback)
                            }
                        }
                        launchConversationTitleGeneration(
                            chatId = chatId,
                            userText = trimmed,
                            attachments = emptyList(),
                            fallbackTitle = baselineTitle,
                        )
                    }
                    return userMsg
                }

                override suspend fun allocateAssistantMessage(
                    chatId: String,
                    providerLabel: String,
                    modelLabel: String,
                ): ChatMessage {
                    val aiMsg = ChatMessage(
                        sender = "ai",
                        content = "",
                        timestamp = System.currentTimeMillis() + 1L,
                        provider = providerLabel,
                        modelName = modelLabel,
                    )
                    return aiMsg
                }

                override suspend fun updateAssistantMessage(chatId: String, message: ChatMessage) {
                    addMessageToChat(chatId, message)
                }

                override fun updateInputProcessingState(chatId: String, state: EnhancedInputProcessingState) {
                    setChatInputProcessingState(chatId, when (state) {
                        is EnhancedInputProcessingState.Error -> failureLabel(state.message)
                        is EnhancedInputProcessingState.Processing -> processing
                        else -> state
                    })
                }

                override fun publishFinalReceipt(
                    receipt: ChatTurnSubmissionReceipt,
                    finalState: EnhancedInputProcessingState,
                    finalAssistantMessage: ChatMessage?,
                ) {
                    receipt.publishFinalAssistantMessage(finalAssistantMessage)
                    val displayState = if (finalState is EnhancedInputProcessingState.Error) {
                        failureLabel(finalState.message)
                    } else finalState
                    cleanupRuntimeAfterSend(chatId, chatRuntime, receipt.turnId, displayState)
                }
            }

            val sendJob = coroutineScope.launch(Dispatchers.IO) {
                com.kiyori.runtime.extensions.plugins.subagent.SubagentPermissionBridge
                    .onChatTurnAdmitted?.invoke(chatId, receipt)
                runner.execute(
                    receipt = receipt,
                    plan = plan,
                    promptText = trimmed,
                    publicationPort = publicationPort,
                )
            }
            chatRuntime.sendJob = sendJob
            chatRuntime.externalRunner = runner
            sendJob.invokeOnCompletion { failure ->
                if (chatRuntime.sendJob === sendJob) chatRuntime.externalRunner = null
                if (failure != null) {
                    cleanupRuntimeAfterSend(chatId, chatRuntime, receipt.turnId, EnhancedInputProcessingState.Idle)
                }
            }
        }
    }

    /**
     * 执行单轮普通发送。
     *
     * 这里必须保持为独立 suspend 入口，不能重新内联进 launch：vivo Android 16 的 ART
     * 会在解释原先包含整轮状态机的巨大 invokeSuspend 时遇到非法 opcode 并直接 SIGABRT。
     * 独立入口让启动 Job 的 invokeSuspend 只承担一次稳定调用，后续阶段可以继续按 DEX 证据拆分。
     */
    private suspend fun executeSendUserMessageTurn(
        attachments: List<AttachmentInfo>,
        chatId: String,
        originalMessageText: String,
        persistedGroupInput: ChatMessage?,
        proxySenderNameOverride: String?,
        workspacePath: String?,
        workspaceEnv: String?,
        promptFunctionType: PromptFunctionType,
        roleCardId: String,
        enableThinking: Boolean,
        enableMemoryAutoUpdate: Boolean,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        replyToMessage: ChatMessage?,
        isAutoContinuation: Boolean,
        enableSummary: Boolean,
        chatModelConfigIdOverride: String?,
        chatModelIndexOverride: Int?,
        memorySpaceIdOverride: String?,
        suppressUserMessageInHistory: Boolean,
        isGroupOrchestrationTurn: Boolean,
        groupParticipantNamesText: String?,
        turnOptions: ChatTurnOptions,
        chatRuntime: ChatRuntime,
        receipt: ChatTurnSubmissionReceipt,
        frozenBuiltInPlanRoute: com.kiyori.capability.engines.ExecutionRoute.BuiltInPlan? = null,
    ) {
            var effectiveEnableThinking = enableThinking
            var effectiveChatModelConfigIdOverride = chatModelConfigIdOverride
            var effectiveChatModelIndexOverride = chatModelIndexOverride
            var voiceThinkingQualityOverride: Int? = null
            if (promptFunctionType == PromptFunctionType.VOICE) {
                val wakePrefs = WakeWordPreferences(context.applicationContext)
                if (effectiveChatModelConfigIdOverride.isNullOrBlank()) {
                    val overrideEnabled = runCatching { wakePrefs.voiceModelOverrideEnabledFlow.first() }.getOrDefault(false)
                    if (overrideEnabled) {
                        val voiceConfigId = runCatching { wakePrefs.voiceModelConfigIdFlow.first() }.getOrDefault("")
                        if (voiceConfigId.isNotBlank()) {
                            effectiveChatModelConfigIdOverride = voiceConfigId
                            effectiveChatModelIndexOverride = runCatching { wakePrefs.voiceModelIndexFlow.first() }.getOrDefault(0)
                        }
                    }
                }
                val policy = runCatching { wakePrefs.voiceThinkingPolicyFlow.first() }
                    .getOrDefault(WakeWordPreferences.DEFAULT_VOICE_THINKING_POLICY)
                when (policy) {
                    WakeWordPreferences.VoiceThinkingPolicy.FOLLOW_CHAT -> Unit
                    WakeWordPreferences.VoiceThinkingPolicy.FORCE_OFF -> {
                        effectiveEnableThinking = false
                    }
                    WakeWordPreferences.VoiceThinkingPolicy.FORCE_ON -> {
                        effectiveEnableThinking = true
                        voiceThinkingQualityOverride = runCatching { wakePrefs.voiceThinkingQualityLevelFlow.first() }
                            .getOrDefault(WakeWordPreferences.DEFAULT_VOICE_THINKING_QUALITY_LEVEL)
                    }
                }
            }
            val state =
                SendUserMessageTurnState(
                    attachments = attachments,
                    chatId = chatId,
                    originalMessageText = originalMessageText,
                    persistedGroupInput = persistedGroupInput,
                    proxySenderNameOverride = proxySenderNameOverride,
                    workspacePath = workspacePath,
                    workspaceEnv = workspaceEnv,
                    promptFunctionType = promptFunctionType,
                    roleCardId = roleCardId,
                    enableThinking = effectiveEnableThinking,
                    enableMemoryAutoUpdate = enableMemoryAutoUpdate,
                    maxTokens = maxTokens,
                    tokenUsageThreshold = tokenUsageThreshold,
                    replyToMessage = replyToMessage,
                    isAutoContinuation = isAutoContinuation,
                    enableSummary = enableSummary,
                    chatModelConfigIdOverride = effectiveChatModelConfigIdOverride,
                    chatModelIndexOverride = effectiveChatModelIndexOverride,
                    memorySpaceIdOverride = memorySpaceIdOverride,
                    suppressUserMessageInHistory = suppressUserMessageInHistory,
                    isGroupOrchestrationTurn = isGroupOrchestrationTurn,
                    groupParticipantNamesText = groupParticipantNamesText,
                    turnOptions = turnOptions,
                    chatRuntime = chatRuntime,
                    receipt = receipt,
                    frozenBuiltInPlanRoute = frozenBuiltInPlanRoute,
                )
            state.sendUserMessageStartTime = messageTimingNow()
            try {
                withContext(RequestThinkingQualityOverride.contextElement(voiceThinkingQualityOverride)) {
                    prepareSendUserMessageTurn(state)
                    prepareAssistantRequest(state)
                    submitAssistantResponse(state)
                    startAndAwaitAssistantResponseCollection(state)
                    completeAssistantResponse(state)
                }
                state.terminalOutcome = "provider_completed"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    val cancellation =
                        resolveAssistantTurnCancellation(
                            chatId = state.chatId,
                            turnId = state.turnId,
                            error = e,
                        )
                    state.finalInputStateAfterSend = cancellation.terminalState
                    state.shouldNotifyTurnComplete = false
                    state.cancellationToPropagate = e
                    state.terminalCancellationSource = cancellation.source
                    state.terminalOutcome =
                        if (cancellation.source ==
                            AssistantTurnCancellationSource.USER_STOP ||
                            cancellation.source ==
                            AssistantTurnCancellationSource.DESTRUCTIVE_HISTORY_MUTATION
                        ) {
                            "user_cancelled"
                        } else {
                            "unexpected_cancelled"
                        }
                    if (
                        state.effectivePersistTurn &&
                            cancellation.source != AssistantTurnCancellationSource.USER_STOP &&
                            cancellation.source !=
                                AssistantTurnCancellationSource.DESTRUCTIVE_HISTORY_MUTATION
                    ) {
                        withContext(NonCancellable) {
                            state.chatRuntime.activeStreamingTurn?.let { activeTurn ->
                                runCatching {
                                    detachStreamingAiMessage(
                                        chatId = state.chatId,
                                        activeTurn = activeTurn,
                                        snapshot = readCurrentTurnCancellationSnapshot(state.chatId),
                                    )
                                }.onFailure { persistenceError ->
                                    AppLogger.e(
                                        TAG,
                                        "非预期取消回合的安全部分消息持久化失败",
                                        persistenceError,
                                    )
                                }
                            }
                            runCatching { saveCurrentChat(state.chatId) }
                                .onFailure { persistenceError ->
                                    AppLogger.e(
                                        TAG,
                                        "非预期取消回合的聊天状态保存失败",
                                        persistenceError,
                                    )
                                }
                        }
                    }
                    if (state.effectivePersistTurn) {
                        withContext(NonCancellable) {
                            runCatching {
                                conversationAuditRepository.appendEvent(
                                    ConversationAuditEventRequest(
                                        chatId = state.chatId,
                                        category = "PROVIDER",
                                        eventType = "PROVIDER_TERMINAL",
                                        actor = "KIYORI",
                                        summary =
                                            "回合已取消，来源为 ${cancellation.source.name}",
                                        messageTimestamp =
                                            state.takeIf { it.hasAiMessage() }
                                                ?.aiMessage
                                                ?.timestamp
                                                ?.takeIf { it > 0L },
                                        variantIndex = 0,
                                        terminalState = "CANCELLED",
                                        completeness =
                                            ConversationAuditCompletenessStatus.PARTIAL,
                                        payloads =
                                            listOf(
                                                ConversationAuditPayloadInput.text(
                                                    label = "cancellation",
                                                    role = "error",
                                                    value = e.stackTraceToString(),
                                                    mediaType =
                                                        "text/x-java-stacktrace",
                                                )
                                            ),
                                    )
                                )
                                conversationAuditRepository.seal(
                                    state.chatId,
                                    reason = "TURN_CANCELLED",
                                )
                            }.onFailure { auditError ->
                                AppLogger.e(
                                    TAG,
                                    "取消回合的审计终态写入失败",
                                    auditError,
                                )
                            }
                        }
                    }
                } else {
                    handleAssistantTurnFailure(state, e)
                }
            } finally {
                finishSendUserMessageTurn(state)
                logMessageTiming(
                    stage = "delegate.sendUserMessage.total",
                    startTimeMs = state.sendUserMessageStartTime,
                    details = "chatId=${state.activeChatId}, addedUserMessage=${state.userMessageAdded}, enableSummary=${state.enableSummary}, persistTurn=${state.turnOptions.persistTurn}"
                )
                AppLogger.d(
                    TAG,
                    buildString {
                        append("turn terminal: outcome=${state.terminalOutcome}, ")
                        append("cancellationSource=${state.terminalCancellationSource}, ")
                        append("chunks=${state.receivedChunkCount}, ")
                        append("visibleChars=${state.visibleContentLength()}, ")
                        state.terminalFailure?.let { failure ->
                            val diagnostics =
                                snapshotMessageFailure(
                                    failure = failure,
                                    phase = "message_owner",
                                )
                            append("diagnosticCode=${diagnostics.diagnosticCode}, ")
                            append("failurePhase=${diagnostics.phase}, ")
                            append("executionRef=${diagnostics.executionRef}, ")
                            append("observerCount=${diagnostics.secondaryObserverCount}, ")
                            append(
                                "propagationBoundaryCount=" +
                                    "${diagnostics.propagationBoundaryCount}, "
                            )
                        }
                        append("provider=${state.provider}, model=${state.modelName}, ")
                        append(
                            "providerRequestContextPresent=" +
                                state.providerRequestContextPresent
                        )
                    }
                )
            }
            state.cancellationToPropagate?.let { throw it }
    }

    private suspend fun finishSendUserMessageTurn(state: SendUserMessageTurnState) {
        var finalized = false
        try {
            ensureAssistantTurnTerminalOutcome(state)
            // 这里已经离开 Provider 的异常处理区。写入结果未知时不能再走失败前缀补写。
            if (state.terminalOutcome == "provider_completed") {
                val finalizeMessageStartTime = messageTimingNow()
                finalizeMessageAndNotify(state)
                logMessageTiming(
                    stage = "delegate.finalizeMessage",
                    startTimeMs = finalizeMessageStartTime,
                    details = "chatId=${state.activeChatId}, notifyTurnComplete=${state.shouldNotifyTurnComplete}"
                )
            }
            // 失败/取消也需保存供应商报告覆盖率，但不能触发 Completed 通知。
            // 请求准备失败时服务可能还带着上一轮累计，必须排除未启动的本轮。
            if (state.terminalOutcome != "completed" && state.providerExecutionStarted &&
                state.terminalCancellationSource != AssistantTurnCancellationSource.DESTRUCTIVE_HISTORY_MUTATION) {
                withContext(NonCancellable) {
                    try {
                        onTurnStatisticsReady(state.activeChatId, state.service, null, state.turnOptions)
                    } catch (statisticsError: Exception) {
                        AppLogger.e(TAG, "Failed to persist unsuccessful turn statistics", statisticsError)
                    }
                }
            }
            finalized = true
        } finally {
            // 最终消息写入也可能被取消。释放 hook 和准入不能依赖这一步顺利返回。
            state.workspaceToolHookSession?.let { session ->
                val cleanupWorkspaceHookStartTime = messageTimingNow()
                state.toolHandler?.let { toolHandler ->
                    runCatching { toolHandler.removeToolHook(session) }
                        .onFailure {
                            AppLogger.w(TAG, "Failed to remove workspace hook", it)
                        }
                }
                runCatching { session.close() }
                    .onFailure {
                        AppLogger.w(TAG, "Failed to close workspace hook session", it)
                    }
                logMessageTiming(
                    stage = "delegate.cleanupWorkspaceHook",
                    startTimeMs = cleanupWorkspaceHookStartTime,
                    details = "chatId=${state.activeChatId}"
                )
            }

            val finalState = if (finalized) state.finalInputStateAfterSend else null
            finalizeTurnStatisticsBeforeRelease(
                shouldNotifyTurnComplete = finalized && state.shouldNotifyTurnComplete,
                deferTurnCompleteToAsyncJob = false,
                persistStatistics = {
                    val nextWindowSize = state.calculateNextWindowSize?.invoke()
                    onTurnStatisticsReady(state.activeChatId, state.service, nextWindowSize, state.turnOptions)
                },
                onStatisticsError = { error ->
                    AppLogger.e(TAG, "Failed to persist completed turn statistics", error)
                },
                releaseRuntime = {
                    cleanupRuntimeAfterSend(
                        state.chatId, state.chatRuntime, state.turnId,
                        finalState ?: EnhancedInputProcessingState.Idle,
                    )
                },
                notifyTurnComplete = {
                    _turnCompleteCounterByChatId.update { current ->
                        current + (state.chatId to ((current[state.chatId] ?: 0L) + 1L))
                    }
                },
            )
        }
    }

    private suspend fun prepareSendUserMessageTurn(
        state: SendUserMessageTurnState,
    ) {
        val isFirstMessage = !hasUserMessage(state.chatId)
        val titleFallback =
            if (state.effectivePersistTurn && isFirstMessage) {
                fallbackConversationTitle(state.originalMessageText, state.attachments).also { fallbackTitle ->
                    updateChatTitle(state.chatId, fallbackTitle)
                }
            } else {
                null
            }

        AppLogger.d(TAG, "开始处理用户消息：附件数量=${state.attachments.size}")
        if (state.effectivePersistTurn) {
            conversationAuditRepository.appendEvent(
                ConversationAuditEventRequest(
                    chatId = state.chatId,
                    category = "USER",
                    eventType = "USER_INPUT_SUBMITTED",
                    actor = "USER",
                    summary = "用户提交了原始输入",
                    completeness = ConversationAuditCompletenessStatus.IN_PROGRESS,
                    payloads =
                        listOf(
                            ConversationAuditPayloadInput.text(
                                label = "raw_input",
                                role = "user",
                                value = state.originalMessageText,
                            ),
                            ConversationAuditPayloadInput.text(
                                label = "submission_context",
                                role = "context",
                                value =
                                    conversationAuditGson.toJson(
                                        mapOf(
                                            "proxySenderName" to
                                                state.proxySenderNameOverride,
                                            "replyToMessageTimestamp" to
                                                state.replyToMessage?.timestamp,
                                            "workspacePath" to state.workspacePath,
                                            "workspaceEnv" to state.workspaceEnv,
                                            "attachments" to
                                                state.attachments.map { attachment ->
                                                    mapOf(
                                                        "fileName" to attachment.fileName,
                                                        "mimeType" to attachment.mimeType,
                                                        "fileSize" to attachment.fileSize,
                                                        "expandedContentLength" to
                                                            attachment.content.length,
                                                    )
                                                },
                                        )
                                    ),
                                mediaType = "application/json",
                            ),
                        ),
                )
            )
        }

        val configId =
            state.chatModelConfigIdOverride?.takeIf { it.isNotBlank() }
                ?: functionalConfigManager.getConfigIdForFunction(FunctionType.CHAT)
        val loadModelConfigStartTime = messageTimingNow()
        val currentModelConfig = modelConfigManager.getModelConfigFlow(configId).first()
        val mediaCapabilities =
            com.kiyori.runtime.api.chat.llmprovider.ModelMediaInputCapabilities.resolve(currentModelConfig)
        val enableDirectImageProcessing = mediaCapabilities.image
        val enableDirectAudioProcessing = mediaCapabilities.audio
        val enableDirectVideoProcessing = mediaCapabilities.video
        AppLogger.d(TAG, "直接图片处理状态: $enableDirectImageProcessing (配置ID: $configId)")
        logMessageTiming(
            stage = "delegate.loadModelConfig",
            startTimeMs = loadModelConfigStartTime,
            details = "chatId=${state.chatId}, configId=$configId"
        )

        val buildUserMessageStartTime = messageTimingNow()
        state.finalMessageContent =
            state.persistedGroupInput?.content ?: AIMessageManager.buildUserMessageContent(
                context = context,
                messageText = state.originalMessageText,
                proxySenderName = state.proxySenderNameOverride,
                attachments = state.attachments,
                workspacePath = state.workspacePath,
                workspaceEnv = state.workspaceEnv,
                replyToMessage = state.replyToMessage,
                enableDirectImageProcessing = enableDirectImageProcessing,
                enableDirectAudioProcessing = enableDirectAudioProcessing,
                enableDirectVideoProcessing = enableDirectVideoProcessing,
                chatId = state.chatId,
                roleCardId = state.roleCardId,
                onHookTimeout = { pluginIdentifier ->
                    reportNonFatalError(
                        context.getString(
                            R.string.toolpkg_hook_timeout_continue_sending_with_plugin,
                            pluginIdentifier
                        )
                    )
                }
            )
        logMessageTiming(
            stage = "delegate.buildUserMessageContent",
            startTimeMs = buildUserMessageStartTime,
            details = "chatId=${state.chatId}, attachments=${state.attachments.size}, finalLength=${state.finalMessageContent.length}"
        )

        // 自动继续和群组编排的空消息仍然只参与请求，不写入聊天历史。
        val shouldAddUserMessageToChat =
            state.effectivePersistTurn &&
                !state.suppressUserMessageInHistory &&
                !(state.isAutoContinuation &&
                    state.originalMessageText.isBlank() &&
                    state.attachments.isEmpty()) &&
                !(state.isGroupOrchestrationTurn &&
                    state.originalMessageText.isBlank() &&
                    state.attachments.isEmpty())
        state.userMessage =
            state.persistedGroupInput ?: ChatMessage(
                sender = "user",
                content = state.finalMessageContent,
                roleName = context.getString(R.string.message_role_user),
                displayMode =
                    if (state.effectiveHideUserMessage) {
                        ChatMessageDisplayMode.HIDDEN_PLACEHOLDER
                    } else {
                        ChatMessageDisplayMode.NORMAL
                    }
            )
        if (state.effectivePersistTurn) {
            conversationAuditRepository.appendEvent(
                ConversationAuditEventRequest(
                    chatId = state.chatId,
                    category = "CONTEXT",
                    eventType = "USER_INPUT_TRANSFORMED",
                    actor = "KIYORI",
                    summary = "用户输入已完成代理发送者、回复、工作区和附件转换",
                    messageTimestamp = state.userMessage.timestamp,
                    variantIndex = 0,
                    completeness = ConversationAuditCompletenessStatus.IN_PROGRESS,
                    payloads =
                        listOf(
                            ConversationAuditPayloadInput.text(
                                label = "final_user_message",
                                role = "user",
                                value = state.finalMessageContent,
                            )
                        ),
                )
            )
        }

        val toolHandler = AIToolHandler.getInstance(context)
        state.toolHandler = toolHandler

        // 在消息发送期间临时挂载 workspace hook，结束后由统一收尾阶段卸载。
        if (!state.workspacePath.isNullOrBlank()) {
            val attachWorkspaceHookStartTime = messageTimingNow()
            try {
                val session =
                    WorkspaceBackupManager.getInstance(context)
                        .createWorkspaceToolHookSession(
                            workspacePath = state.workspacePath,
                            workspaceEnv = state.workspaceEnv,
                            messageTimestamp = state.userMessage.timestamp,
                            chatId = state.chatId
                        )
                state.workspaceToolHookSession = session
                toolHandler.addToolHook(session)
                AppLogger.d(
                    TAG,
                    "Workspace hook attached for timestamp=${state.userMessage.timestamp}, path=${state.workspacePath}"
                )
                logMessageTiming(
                    stage = "delegate.attachWorkspaceHook",
                    startTimeMs = attachWorkspaceHookStartTime,
                    details = "chatId=${state.chatId}, workspacePath=${state.workspacePath}"
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to attach workspace hook", e)
                _nonFatalErrorEvent.emit(
                    context.getString(R.string.message_workspace_sync_failed, e.message)
                )
            }
        }

        if (shouldAddUserMessageToChat) {
            val addUserMessageStartTime = messageTimingNow()
            addMessageToChat(state.chatId, state.userMessage)
            state.userMessageAdded = true
            logMessageTiming(
                stage = "delegate.addUserMessageToChat",
                startTimeMs = addUserMessageStartTime,
                details = "chatId=${state.chatId}, contentLength=${state.userMessage.content.length}"
            )
            titleFallback?.let { fallbackTitle ->
                launchConversationTitleGeneration(
                    chatId = state.chatId,
                    userText = state.originalMessageText,
                    attachments = state.attachments,
                    fallbackTitle = fallbackTitle
                )
            }
        }
    }

    private suspend fun prepareAssistantRequest(
        state: SendUserMessageTurnState,
    ) {
        val acquireServiceStartTime = messageTimingNow()
        val service = EnhancedAIService.getChatInstance(context, state.activeChatId)
        state.service = service
        logMessageTiming(
            stage = "delegate.acquireService",
            startTimeMs = acquireServiceStartTime,
            details = "chatId=${state.activeChatId}, reusedChatInstance=true"
        )

        // 清除上一次可能残留的 Error 状态，避免 StateFlow 重放导致新一轮发送立即再次触发弹窗。
        service.setInputProcessingState(
            EnhancedInputProcessingState.Processing(context.getString(R.string.message_processing))
        )

        state.chatRuntime.stateCollectionJob = collectTurnInputState(state.receipt, service)

        state.responseStartTime = messageTimingNow()
        val userPreferencesManager = UserPreferencesManager.getInstance(context)

        val loadRoleInfoStartTime = messageTimingNow()
        val (characterName, avatarUri) =
            try {
                val roleCard = characterCardManager.getCharacterCardFlow(state.roleCardId).first()
                val avatar =
                    userPreferencesManager.getAiAvatarForCharacterCardFlow(roleCard.id).first()
                Pair(roleCard.name, avatar)
            } catch (e: Exception) {
                AppLogger.e(TAG, "获取角色信息失败: ${e.message}", e)
                Pair(null, null)
            }
        state.characterName = characterName
        state.avatarUri = avatarUri
        state.currentRoleName = characterName ?: "Kiyori"
        logMessageTiming(
            stage = "delegate.loadRoleInfo",
            startTimeMs = loadRoleInfoStartTime,
            details = "chatId=${state.activeChatId}, roleCardId=${state.roleCardId}, roleName=${state.currentRoleName}"
        )
        state.calculateNextWindowSize = window@{
            runCatching {
                AIMessageManager.calculateStableContextWindow(
                    enhancedAiService = service,
                    chatId = state.activeChatId,
                    messageContent = "",
                    chatHistory = getRuntimeChatHistory(state.activeChatId),
                    workspacePath = state.workspacePath,
                    workspaceEnv = state.workspaceEnv,
                    promptFunctionType = state.promptFunctionType,
                    roleCardId = state.roleCardId,
                    currentRoleName = state.currentRoleName,
                    splitHistoryByRole = true,
                    groupOrchestrationMode = state.isGroupOrchestrationTurn,
                    groupParticipantNamesText = state.groupParticipantNamesText,
                    chatModelConfigIdOverride = state.chatModelConfigIdOverride,
                    chatModelIndexOverride = state.chatModelIndexOverride,
                    memorySpaceIdOverride = state.memorySpaceIdOverride,
                    publishEstimate = false
                )
            }.onFailure {
                AppLogger.w(TAG, "回合结束后重算上下文窗口失败", it)
            }.getOrNull()
        }

        val loadChatHistoryStartTime = messageTimingNow()
        state.chatHistory = historyWithoutCurrentGroupInput(
            getRuntimeChatHistory(state.activeChatId),
            if (state.persistedGroupInput != null || (state.isGroupOrchestrationTurn && state.userMessageAdded)) {
                state.userMessage
            } else null,
        )
        logMessageTiming(
            stage = "delegate.loadChatHistory",
            startTimeMs = loadChatHistoryStartTime,
            details = "chatId=${state.activeChatId}, size=${state.chatHistory.size}"
        )

        state.effectiveMaxTokens = state.maxTokens
        val effectiveEnableSummary = state.enableSummary && state.effectivePersistTurn
        state.effectiveTokenUsageThreshold =
            if (effectiveEnableSummary) state.tokenUsageThreshold else Double.MAX_VALUE
        state.effectiveOnTokenLimitExceeded =
            if (effectiveEnableSummary) {
                suspend {
                    onTokenLimitExceeded(
                        state.activeChatId,
                        state.roleCardId,
                        state.isGroupOrchestrationTurn,
                        state.groupParticipantNamesText
                    )
                }
            } else {
                null
            }

        state.requestMessageContent =
            if (state.isGroupOrchestrationTurn &&
                state.finalMessageContent.trimStart().isNotEmpty() &&
                !state.finalMessageContent.trimStart().startsWith("[From user]")
            ) {
                "[From user]\n${state.finalMessageContent}"
            } else {
                state.finalMessageContent
            }

        val loadProviderModelStartTime = messageTimingNow()
        val (provider, modelName) =
            try {
                service.getDisplayProviderAndModelForFunction(
                    functionType = FunctionType.CHAT,
                    chatModelConfigIdOverride = state.chatModelConfigIdOverride,
                    chatModelIndexOverride = state.chatModelIndexOverride
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "获取provider和model信息失败: ${e.message}", e)
                Pair("", "")
            }
        state.provider = provider
        state.modelName = modelName
        logMessageTiming(
            stage = "delegate.loadProviderModel",
            startTimeMs = loadProviderModelStartTime,
            details = "chatId=${state.activeChatId}, provider=$provider, model=$modelName"
        )
        if (state.effectivePersistTurn) {
            conversationAuditRepository.appendEvent(
                ConversationAuditEventRequest(
                    chatId = state.activeChatId,
                    category = "PROVIDER",
                    eventType = "PROVIDER_REQUEST_PREPARED",
                    actor = "KIYORI",
                    summary = "已生成交给 Provider 的请求上下文",
                    messageTimestamp = state.userMessage.timestamp,
                    variantIndex = 0,
                    completeness = ConversationAuditCompletenessStatus.IN_PROGRESS,
                    payloads =
                        listOf(
                            ConversationAuditPayloadInput.text(
                                label = "request_message",
                                role = "user",
                                value = state.requestMessageContent,
                            ),
                            ConversationAuditPayloadInput.text(
                                label = "history",
                                role = "context",
                                value =
                                    conversationAuditGson.toJson(
                                        state.chatHistory.map { message ->
                                            mapOf(
                                                "sender" to message.sender,
                                                "content" to message.content,
                                                "timestamp" to message.timestamp,
                                                "roleName" to message.roleName,
                                                "selectedVariantIndex" to
                                                    message.selectedVariantIndex,
                                                "provider" to message.provider,
                                                "modelName" to message.modelName,
                                            )
                                        }
                                    ),
                                mediaType = "application/json",
                            ),
                            ConversationAuditPayloadInput.text(
                                label = "request_parameters",
                                role = "context",
                                value =
                                    conversationAuditGson.toJson(
                                        mapOf(
                                            "provider" to state.provider,
                                            "modelName" to state.modelName,
                                            "promptFunctionType" to
                                                state.promptFunctionType.name,
                                            "roleCardId" to state.roleCardId,
                                            "currentRoleName" to state.currentRoleName,
                                            "enableThinking" to state.enableThinking,
                                            "enableMemoryAutoUpdate" to
                                                state.enableMemoryAutoUpdate,
                                            "maxTokens" to state.effectiveMaxTokens,
                                            "tokenUsageThreshold" to
                                                state.effectiveTokenUsageThreshold,
                                            "chatModelConfigIdOverride" to
                                                state.chatModelConfigIdOverride,
                                            "chatModelIndexOverride" to
                                                state.chatModelIndexOverride,
                                            "memorySpaceIdOverride" to
                                                state.memorySpaceIdOverride,
                                        )
                                    ),
                                mediaType = "application/json",
                            ),
                        ),
                )
            )
        }

        val waifuPreferences = WaifuPreferences.getInstance(context)
        state.isWaifuModeEnabled = waifuPreferences.enableWaifuModeFlow.first()
        state.waifuCharDelay = waifuPreferences.waifuCharDelayFlow.first()
        state.waifuRemovePunctuation =
            if (state.isWaifuModeEnabled) {
                waifuPreferences.waifuRemovePunctuationFlow.first()
            } else {
                false
            }

        state.requestSentAt = System.currentTimeMillis()
        state.requestStartElapsed = messageTimingNow()
        state.chatRuntime.requestSentAt = state.requestSentAt
        state.chatRuntime.requestStartElapsed = state.requestStartElapsed
        state.chatRuntime.firstResponseElapsed = null
        if (state.userMessageAdded) {
            state.userMessage = state.userMessage.copy(sentAt = state.requestSentAt)
            addMessageToChat(state.chatId, state.userMessage)
        }
    }

    private suspend fun submitAssistantResponse(
        state: SendUserMessageTurnState,
    ) {
        val prepareResponseStreamStartTime = messageTimingNow()
        val aiMessageTimestamp = ChatMessageTimestampAllocator.next()
        val providerRequestContext =
            if (state.effectivePersistTurn) {
                ProviderRequestContext.create(
                    chatId = state.activeChatId,
                    messageTimestamp = aiMessageTimestamp,
                    variantIndex = 0,
                )
            } else {
                null
            }
        state.providerRequestContext = providerRequestContext
        state.providerRequestContextPresent = providerRequestContext != null
        val responseStream =
            AIMessageManager.sendMessage(
                enhancedAiService = state.service,
                chatId = state.activeChatId,
                messageContent = state.requestMessageContent,
                chatHistory = state.chatHistory,
                workspacePath = state.workspacePath,
                workspaceEnv = state.workspaceEnv,
                promptFunctionType = state.promptFunctionType,
                enableThinking = state.enableThinking,
                enableMemoryAutoUpdate = state.enableMemoryAutoUpdate,
                maxTokens = state.effectiveMaxTokens,
                tokenUsageThreshold = state.effectiveTokenUsageThreshold,
                onNonFatalError = { error ->
                    _nonFatalErrorEvent.emit(error)
                },
                onTokenLimitExceeded = state.effectiveOnTokenLimitExceeded,
                characterName = state.characterName,
                avatarUri = state.avatarUri,
                roleCardId = state.roleCardId,
                currentRoleName = state.currentRoleName,
                splitHistoryByRole = true,
                groupOrchestrationMode = state.isGroupOrchestrationTurn,
                groupParticipantNamesText = state.groupParticipantNamesText,
                proxySenderName = state.proxySenderNameOverride,
                onToolInvocation = {
                    incrementCurrentTurnToolInvocationCount(state.receipt)
                },
                notifyReplyOverride = state.turnOptions.notifyReply,
                chatModelConfigIdOverride = state.chatModelConfigIdOverride,
                chatModelIndexOverride = state.chatModelIndexOverride,
                memorySpaceIdOverride = state.memorySpaceIdOverride,
                disableWarning = state.turnOptions.disableWarning,
                providerRequestContext = providerRequestContext,
                operationId = state.turnId,
                frozenBuiltInPlanRoute = state.frozenBuiltInPlanRoute,
            )
        state.providerExecutionStarted = true
        if (state.effectivePersistTurn) {
            conversationAuditRepository.appendEvent(
                ConversationAuditEventRequest(
                    chatId = state.activeChatId,
                    category = "PROVIDER",
                    eventType = "PROVIDER_REQUEST_SUBMITTED",
                    actor = "KIYORI",
                    summary = "请求已交给 Provider 执行管线",
                    messageTimestamp = aiMessageTimestamp,
                    variantIndex = 0,
                    completeness = ConversationAuditCompletenessStatus.IN_PROGRESS,
                )
            )
        }
        state.sharedCharStream = responseStream
        state.chatRuntime.responseStream = responseStream
        state.receipt.publishStream(responseStream)
        state.aiMessage =
            ChatMessage(
                sender = "ai",
                contentStream = responseStream,
                timestamp = aiMessageTimestamp,
                roleName = state.currentRoleName,
                provider = state.provider,
                modelName = state.modelName,
                sentAt = state.requestSentAt
            )
        if (state.effectivePersistTurn) {
            state.chatRuntime.activeStreamingTurn =
                ActiveStreamingTurn(
                    message = state.aiMessage,
                    finalCommit = state.finalCommit,
                    segmentedMessages =
                        if (state.isWaifuModeEnabled) state.waifuEmittedMessages else null,
                )
        }
        logMessageTiming(
            stage = "delegate.prepareResponseStream",
            startTimeMs = prepareResponseStreamStartTime,
            details = "chatId=${state.activeChatId}, requestLength=${state.requestMessageContent.length}, history=${state.chatHistory.size}"
        )
        AppLogger.d(
            TAG,
            "创建带流的AI消息, stream is null: ${state.aiMessage.contentStream == null}, timestamp: ${state.aiMessage.timestamp}"
        )

        // 首个有意义快照前只由 ChatRuntime 持有活动流；提前写入空占位会让首包前停止
        // 留下一条 Provider 无法接受的 assistant 历史。
    }

    private fun createWaifuMessageStore(state: SendUserMessageTurnState) =
        WaifuSegmentMessageStore(
            messages = state.waifuEmittedMessages,
            createMessage = { segment ->
                ChatMessage(
                    sender = "ai", content = segment, contentStream = null,
                    timestamp = ChatMessageTimestampAllocator.next(),
                    roleName = state.currentRoleName, provider = state.provider,
                    modelName = state.modelName, sentAt = state.requestSentAt,
                )
            },
            appendMessage = { message, interrupt ->
                if (state.effectivePersistTurn && AssistantReplayHistoryProjector.isDurable(message.content)) {
                    addMessageToChat(state.chatId, message)
                }
                if (getIsAutoReadEnabled()) {
                    state.didStreamAutoRead = true
                    speakMessageHandler(message.content, interrupt)
                }
                tryEmitScrollToBottomThrottled(state.chatId)
            },
            removeMessages = { messages ->
                // 修订属于同一回合，不能调用会取消当前生成的用户删除入口。
                if (state.effectivePersistTurn) {
                    retractStreamingMessages(state.chatId, messages.map { it.timestamp })
                }
            },
        )

    private suspend fun syncWaifuMessageMetrics(
        state: SendUserMessageTurnState,
        sourceMessage: ChatMessage,
    ) {
        if (!state.effectivePersistTurn || state.waifuEmittedMessages.isEmpty()) return

        withContext(Dispatchers.Main) {
            val updatedMessages =
                applyWaifuTurnMetrics(
                    messages = state.waifuEmittedMessages,
                    sourceMessage = sourceMessage,
                )
            updatedMessages.forEachIndexed { index, updatedMessage ->
                state.waifuEmittedMessages[index] = updatedMessage
                if (AssistantReplayHistoryProjector.isDurable(updatedMessage.content)) {
                    addMessageToChat(state.chatId, updatedMessage)
                }
            }
        }
    }

    private suspend fun startAndAwaitAssistantResponseCollection(
        state: SendUserMessageTurnState,
    ) {
        val streamCollectionResult = CompletableDeferred<Throwable?>()
        state.chatRuntime.streamCollectionJob =
            coroutineScope.launch(Dispatchers.IO) {
                collectAssistantResponseStream(state, streamCollectionResult)
            }

        val streamCollectionError = streamCollectionResult.await()
        if (streamCollectionError != null) {
            throw streamCollectionError
        }
        logMessageTiming(
            stage = "delegate.sharedStreamComplete",
            startTimeMs = state.responseStartTime,
            details = "chatId=${state.activeChatId}"
        )
    }

    private suspend fun collectAssistantResponseStream(
        state: SendUserMessageTurnState,
        streamCollectionResult: CompletableDeferred<Throwable?>,
    ) {
        collectForMessageFailureOwner(streamCollectionResult) {
            var hasLoggedFirstChunk = false
            var lastStreamingPersistAt = 0L
            val revisionTracker = TextStreamRevisionTracker()
            val revisionMutex = Mutex()
            val autoReadBuffer = StringBuilder()
            var isFirstAutoReadSegment = true
            val autoReadStream =
                if (!state.isWaifuModeEnabled && getIsAutoReadEnabled()) {
                    // Disabled speech must not run a second Markdown parser over every tool result.
                    WaifuMessageProcessor.streamTtsText(state.sharedCharStream)
                } else {
                    null
                }
            val revisableStream = state.sharedCharStream as? TextStreamEventCarrier

            fun flushAutoReadSegment(segment: String, interrupt: Boolean) {
                val trimmed = segment.trim()
                if (trimmed.isNotEmpty()) {
                    state.didStreamAutoRead = true
                    AppLogger.d(
                        TAG,
                        "autoRead[flush] interrupt=$interrupt didStreamAutoRead=${state.didStreamAutoRead} rawLen=${segment.length} trimmedLen=${trimmed.length}"
                    )
                    speakMessageHandler(trimmed, interrupt)
                } else if (segment.isNotEmpty()) {
                    AppLogger.d(
                        TAG,
                        "autoRead[flush.skipBlank] rawLen=${segment.length}"
                    )
                }
            }

            fun tryFlushAutoRead() {
                if (!getIsAutoReadEnabled()) return
                if (state.isWaifuModeEnabled) return
                while (true) {
                    val bufferBefore = autoReadBuffer.length
                    val cutIdx = TtsSegmenter.nextSegmentEnd(autoReadBuffer)
                    if (cutIdx < 0) return

                    val seg = autoReadBuffer.substring(0, cutIdx)
                    autoReadBuffer.delete(0, cutIdx)
                    AppLogger.d(
                        TAG,
                        "autoRead[cut] cutIdx=$cutIdx bufferBefore=$bufferBefore bufferAfter=${autoReadBuffer.length} firstSegment=$isFirstAutoReadSegment rawLen=${seg.length}"
                    )

                    flushAutoReadSegment(seg, interrupt = isFirstAutoReadSegment)
                    isFirstAutoReadSegment = false
                }
            }

            fun claimStreamingSnapshot(): Boolean {
                if (!state.effectivePersistTurn || state.isWaifuModeEnabled) return false
                val now = messageTimingNow()
                if (now - lastStreamingPersistAt < STREAM_PERSIST_INTERVAL_MS) {
                    return false
                }
                lastStreamingPersistAt = now
                return true
            }

            val autoReadJob =
                autoReadStream?.let { stream ->
                    launch {
                        var observedChars = 0
                        observeSecondaryStream(
                            observation = {
                                SecondaryStreamObservation(
                                    observerName = "auto_read",
                                    phase = "secondary_auto_read",
                                    terminalOutcome = "main_stream_failure",
                                    chunks = observedChars,
                                    visibleChars = observedChars,
                                )
                            },
                            onFailure = { secondaryFailure ->
                                AppLogger.w(
                                    TAG,
                                    secondaryFailure.format(),
                                )
                            }
                        ) {
                            stream.collect { char ->
                                observedChars += 1
                                if (getIsAutoReadEnabled()) {
                                    autoReadBuffer.append(char)
                                    tryFlushAutoRead()
                                } else {
                                    autoReadBuffer.clear()
                                }
                            }
                        }
                    }
                }
            val waifuMessageStore = createWaifuMessageStore(state)
            val waifuSegmentsJob =
                if (state.isWaifuModeEnabled) {
                    launch {
                        var observedSegments = 0
                        var observedChars = 0
                        observeSecondaryStream(
                            observation = {
                                SecondaryStreamObservation(
                                    observerName = "waifu_segments",
                                    phase = "secondary_waifu_segments",
                                    terminalOutcome = "main_stream_failure",
                                    chunks = observedSegments,
                                    visibleChars = observedChars,
                                )
                            },
                            onFailure = { secondaryFailure ->
                                AppLogger.w(
                                    TAG,
                                    secondaryFailure.format(),
                                )
                            }
                        ) {
                            WaifuMessageProcessor.streamSegmentUpdatesWithTypingQueue(
                                sourceStream = state.sharedCharStream,
                                removePunctuation = state.waifuRemovePunctuation,
                                charDelayMs = state.waifuCharDelay
                            ).collect { update ->
                                observedSegments += 1
                                if (update is WaifuSegmentUpdate.Append) observedChars += update.content.length
                                withContext(Dispatchers.Main) { waifuMessageStore.apply(update) }
                            }
                        }
                    }
                } else {
                    null
                }

            val revisionJob =
                revisableStream?.let { carrier ->
                    launch {
                        var observedEvents = 0
                        var observedVisibleChars = 0
                        observeSecondaryStream(
                            observation = {
                                SecondaryStreamObservation(
                                    observerName = "revision_events",
                                    phase = "secondary_revision_events",
                                    terminalOutcome = "main_stream_failure",
                                    chunks = observedEvents,
                                    visibleChars = observedVisibleChars,
                                )
                            },
                            onFailure = { secondaryFailure ->
                                AppLogger.w(
                                    TAG,
                                    secondaryFailure.format(),
                                )
                            }
                        ) {
                            carrier.eventChannel.collect { event ->
                                observedEvents += 1
                                when (event.eventType) {
                                    TextStreamEventType.SAVEPOINT -> {
                                        revisionMutex.withLock {
                                            revisionTracker.savepoint(event.id, event.contentLength)
                                            observedVisibleChars =
                                                revisionTracker.currentContent().length
                                        }
                                    }

                                    TextStreamEventType.ROLLBACK -> {
                                        val rollbackResult =
                                            revisionMutex.withLock {
                                                revisionTracker.rollback(event.id, event.contentLength, event.discardedLength)?.let { content ->
                                                    content.toString() to claimStreamingSnapshot()
                                                }
                                            } ?: return@collect
                                        val (snapshot, shouldPersist) = rollbackResult
                                        observedVisibleChars = snapshot.length

                                        state.aiMessage.content = snapshot

                                        if (shouldPersist) {
                                            persistStreamingSnapshot(state, snapshot)
                                        }
                                        if (!state.isWaifuModeEnabled) {
                                            tryEmitScrollToBottomThrottled(state.chatId)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

            try {
                state.sharedCharStream.collect { chunk ->
                    state.receivedChunkCount += 1
                    if (!hasLoggedFirstChunk) {
                        hasLoggedFirstChunk = true
                        if (state.firstResponseElapsed == null) {
                            state.firstResponseElapsed = messageTimingNow()
                            state.chatRuntime.firstResponseElapsed = state.firstResponseElapsed
                        }
                        logMessageTiming(
                            stage = "delegate.firstResponseChunk",
                            startTimeMs = state.responseStartTime,
                            details = "chatId=${state.activeChatId}, firstChunkLength=${chunk.length}"
                        )
                    }
                    val contentSnapshot =
                        revisionMutex.withLock {
                            val liveContent = revisionTracker.append(chunk)
                            // Claim the interval before materializing the mutable buffer;
                            // checking afterward recreates the original quadratic copying.
                            if (claimStreamingSnapshot()) liveContent.toString() else null
                        }
                    if (contentSnapshot != null) {
                        state.aiMessage.content = contentSnapshot
                        persistStreamingSnapshot(state, contentSnapshot)
                    }
                    if (!state.isWaifuModeEnabled) {
                        tryEmitScrollToBottomThrottled(state.chatId)
                    }
                }
            } finally {
                withContext(NonCancellable) {
                    revisionJob?.cancelAndJoin()
                    // 取消时也必须先发布最终修订快照，否则随后持久化的统计会绑定到过期正文。
                    state.aiMessage.content =
                        revisionMutex.withLock {
                            revisionTracker.applyEventHistory(revisableStream?.eventChannel?.replayCache.orEmpty()).toString()
                        }
                    // 定时保存可能尚未覆盖最后一段。先封存原始尾部，再由完成/失败路径生成
                    // 可重放投影，否则未闭合工具参数被投影截断后，在审计中也无从查证。
                    persistStreamingAuditSnapshot(state, resolveFinalContent(state.aiMessage))
                }
            }

            autoReadJob?.join()
            waifuSegmentsJob?.join()

            if (getIsAutoReadEnabled() && !state.isWaifuModeEnabled) {
                val remaining = autoReadBuffer.toString()
                autoReadBuffer.clear()
                AppLogger.d(
                    TAG,
                    "autoRead[remaining] firstSegment=$isFirstAutoReadSegment rawLen=${remaining.length} trimmedLen=${remaining.trim().length}"
                )
                // 尾段在次级流观察器之外，朗读故障不能触发主流的失败投影。
                observeFinalMessage(onError = ::logFinalPresentationFailure) {
                    flushAutoReadSegment(remaining, interrupt = isFirstAutoReadSegment)
                }
            }
        }
    }

    private suspend fun persistStreamingSnapshot(
        state: SendUserMessageTurnState,
        contentSnapshot: String,
    ) {
        persistStreamingAuditSnapshot(state, contentSnapshot)
        val projection = AssistantReplayHistoryProjector.project(contentSnapshot)
        if (AssistantReplayHistoryProjector.projectedEligibility(projection) != AssistantReplayEligibility.NONE) {
            addMessageToChat(
                state.chatId,
                state.aiMessage.copy(content = projection.content)
            )
        }
    }

    private suspend fun persistStreamingAuditSnapshot(
        state: SendUserMessageTurnState,
        contentSnapshot: String,
    ) {
        try {
            if (state.effectivePersistTurn) {
                val textChange =
                    resolveConversationAuditTextChange(
                        previous = state.lastAuditedContent,
                        current = contentSnapshot,
                    )
                if (textChange != null) {
                    conversationAuditRepository.appendEvent(
                        ConversationAuditEventRequest(
                            chatId = state.chatId,
                            category = "PROVIDER",
                            eventType = textChange.eventType,
                            actor = "PROVIDER",
                            summary =
                                if (textChange.isRevision) {
                                    "Provider 修订了已接收的流式文本"
                                } else {
                                    "收到 ${textChange.value.length} 个可见文本字符"
                                },
                            messageTimestamp = state.aiMessage.timestamp,
                            variantIndex = 0,
                            completeness = ConversationAuditCompletenessStatus.IN_PROGRESS,
                            payloads =
                                listOf(
                                    ConversationAuditPayloadInput.text(
                                        label = textChange.payloadLabel,
                                        role = "assistant",
                                        value = textChange.value,
                                    )
                                ),
                        )
                    )
                    state.lastAuditedContent = contentSnapshot
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (auditError: Exception) {
            // 审计故障必须可见，但不能冒充 Provider 断流，也不能阻断聊天正文的保存。
            AppLogger.e(TAG, "流式原始正文审计保存失败", auditError)
            runCatching { conversationAuditRepository.markRecordingInterrupted(state.chatId) }
                .onFailure { AppLogger.e(TAG, "审计记录中断状态保存失败", it) }
        }
    }

    private suspend fun completeAssistantResponse(
        state: SendUserMessageTurnState,
    ) {
        val finalContent = resolveFinalContent(state.aiMessage)
        val stateAfterStream =
            _inputProcessingStateByChatId.value[chatKey(state.chatId)]
        AppLogger.d(
            TAG,
            "assistant completion invariant: chunks=${state.receivedChunkCount}, " +
                "visibleChars=${finalContent.length}, provider=${state.provider}, " +
                "model=${state.modelName}, " +
                "providerRequestContextPresent=${state.providerRequestContextPresent}, " +
                "lastInputState=${stateAfterStream?.javaClass?.simpleName ?: "none"}"
        )
        if (stateAfterStream is EnhancedInputProcessingState.Error) {
            // 服务状态已经明确失败时不能继续把共享流的正常关闭解释为成功；保留服务提供的真实错误。
            throw IllegalStateException(stateAfterStream.message)
        }
        val replaySafeFinalContent =
            AssistantReplayHistoryProjector.requireClosed(
                content = finalContent,
                boundary = "assistant_completion",
            )
        // Provider、共享流或服务层即使以正常完成返回，消息最终 owner 也只能在存在可交付内容时
        // 写入 Completed；否则目标设备会表现为加载结束但没有正文和错误。
        AssistantResponseCompletionPolicy.requireContent(
            content = replaySafeFinalContent,
            emptyResponseMessage =
                context.getString(
                    R.string.openai_error_stream_output_empty,
                    AssistantTurnDiagnostics.STREAM_EMPTY_TERMINATION,
                ),
        )
        state.aiMessage.content = replaySafeFinalContent

        runCatching {
            state.turnInputTokens = state.service.getCurrentInputTokenCount()
            state.turnOutputTokens = state.service.getCurrentOutputTokenCount()
            state.turnCachedInputTokens = state.service.getCurrentCachedInputTokenCount()
            state.turnProviderUsage = state.service.getCurrentProviderUsageAggregate()
        }.onFailure {
            AppLogger.w(TAG, "operation MessageProcessingDelegate failed type=${it.javaClass.simpleName}")
        }

        val waitDurationMs =
            if (state.requestStartElapsed > 0L && state.firstResponseElapsed != null) {
                (state.firstResponseElapsed!! - state.requestStartElapsed).coerceAtLeast(0L)
            } else {
                0L
            }
        val outputDurationMs =
            if (state.firstResponseElapsed != null) {
                (messageTimingNow() - state.firstResponseElapsed!!).coerceAtLeast(0L)
            } else {
                0L
            }

        if (state.requestSentAt > 0L) {
            if (state.userMessageAdded) {
                state.userMessage =
                    state.userMessage.withTurnMetrics(
                        inputTokens = state.turnInputTokens,
                        outputTokens = state.turnOutputTokens,
                        cachedInputTokens = state.turnCachedInputTokens,
                        sentAt = state.requestSentAt,
                        outputDurationMs = outputDurationMs,
                        waitDurationMs = waitDurationMs,
                    )
                addMessageToChat(state.chatId, state.userMessage)
            }

            state.aiMessage =
                state.aiMessage.withTurnMetrics(
                    inputTokens = state.turnInputTokens,
                    outputTokens = state.turnOutputTokens,
                    cachedInputTokens = state.turnCachedInputTokens,
                    sentAt = state.requestSentAt,
                    outputDurationMs = outputDurationMs,
                    waitDurationMs = waitDurationMs,
                ).withProviderUsageAggregate(state.turnProviderUsage)
        }
        // 冻结已经闭合且通过非空检查的正文；后续不再重读流或生成第二个完成时间。
        state.aiMessage = state.aiMessage.copy(contentStream = null, completedAt = System.currentTimeMillis())
        if (state.isWaifuModeEnabled) {
            syncWaifuMessageMetrics(state, state.aiMessage)
        }
    }

    private suspend fun recordFinalMessageAudit(state: SendUserMessageTurnState, confirmed: Boolean) {
        if (!state.effectivePersistTurn) return
        state.finalCommit.requireOwner(admissionCoordinator)
        observeFinalMessage(onError = { failure ->
            AppLogger.e(TAG, "最终回答审计失败: ${failure.javaClass.simpleName}")
            state.finalCommit.requireOwner(admissionCoordinator)
            observeFinalMessage(onError = { gap ->
                AppLogger.e(TAG, "审计中断标记写入失败: ${gap.javaClass.simpleName}")
            }) { conversationAuditRepository.markRecordingInterrupted(state.chatId) }
        }) {
            conversationAuditRepository.appendEvent(
                ConversationAuditEventRequest(
                    chatId = state.chatId,
                    category = "PROVIDER",
                    eventType = "PROVIDER_TERMINAL",
                    actor = "PROVIDER",
                    summary = "Provider 回合已正常完成",
                    messageTimestamp = state.aiMessage.timestamp,
                    variantIndex = 0,
                    terminalState = "COMPLETED",
                    completeness = ConversationAuditCompletenessStatus.IN_PROGRESS,
                    payloads =
                        listOf(
                            ConversationAuditPayloadInput.text(
                                label = "usage",
                                role = "metadata",
                                value =
                                    conversationAuditGson.toJson(
                                        mapOf(
                                            "inputTokens" to state.turnInputTokens,
                                            "outputTokens" to state.turnOutputTokens,
                                            "cachedInputTokens" to
                                                state.turnCachedInputTokens,
                                            "sentAt" to state.aiMessage.sentAt,
                                            "waitDurationMs" to
                                                state.aiMessage.waitDurationMs,
                                            "outputDurationMs" to
                                                state.aiMessage.outputDurationMs,
                                            "completedAt" to
                                                state.aiMessage.completedAt,
                                        )
                                    ),
                                mediaType = "application/json",
                            )
                        ),
                )
            )
            state.finalCommit.requireOwner(admissionCoordinator)
            if (!confirmed) {
                conversationAuditRepository.appendEvent(
                    ConversationAuditEventRequest(
                        chatId = state.chatId,
                        category = "ASSISTANT",
                        eventType = "ASSISTANT_PROJECTION_UNCONFIRMED",
                        actor = "KIYORI",
                        summary = "未能确认最终 AI 回答已写入聊天投影",
                        messageTimestamp = state.aiMessage.timestamp,
                        variantIndex = state.aiMessage.selectedVariantIndex,
                        terminalState = "FAILED",
                        completeness = ConversationAuditCompletenessStatus.PARTIAL,
                        failureCode = "ASSISTANT_PROJECTION_UNCONFIRMED",
                    )
                )
                state.finalCommit.requireOwner(admissionCoordinator)
                conversationAuditRepository.seal(state.chatId, reason = "TURN_FAILED")
                return@observeFinalMessage
            }
            conversationAuditRepository.appendEvent(
                ConversationAuditEventRequest(
                    chatId = state.chatId,
                    category = "ASSISTANT",
                    eventType = "ASSISTANT_PROJECTION_UPDATED",
                    actor = "KIYORI",
                    summary = "最终 AI 可见回答已提交到聊天投影",
                    messageTimestamp = state.aiMessage.timestamp,
                    variantIndex = 0,
                    terminalState = "COMPLETED",
                    completeness = ConversationAuditCompletenessStatus.COMPLETE,
                    payloads =
                        listOf(
                            ConversationAuditPayloadInput.text(
                                label = "assistant_output",
                                role = "assistant",
                                value = state.aiMessage.content,
                            )
                        ),
                )
            )
            state.finalCommit.requireOwner(admissionCoordinator)
            conversationAuditRepository.seal(
                state.chatId,
                reason = "TURN_COMPLETED",
            )
        }
    }

    private fun markAssistantCompleted(state: SendUserMessageTurnState) {
        // 审计与朗读可以挂起。恢复时若停止已接管，不得再改动后续回合的摘要显示标记。
        val summarizing = if (pendingAsyncSummaryUiByChatId.containsKey(state.chatId)) {
            EnhancedInputProcessingState.Summarizing(context.getString(R.string.message_summarizing))
        } else null
        val published = admissionCoordinator.publishIfRunning(state.receipt) {
            state.terminalOutcome = "completed"
            state.shouldNotifyTurnComplete = true
            state.finalInputStateAfterSend = EnhancedInputProcessingState.Completed
            if (summarizing != null && pendingAsyncSummaryUiByChatId.containsKey(state.chatId)) {
                setSuppressIdleCompletedStateForChat(state.chatId, true)
                state.finalInputStateAfterSend = summarizing
            }
        }
        if (!published) throw CancellationException("Assistant turn was stopped during finalization")

        logMessageTiming(
            stage = "delegate.responseProcessingComplete",
            startTimeMs = state.responseStartTime,
            details = "chatId=${state.activeChatId}, waifu=${state.isWaifuModeEnabled}, autoRead=${state.didStreamAutoRead}"
        )
    }

    private suspend fun handleAssistantTurnFailure(
        state: SendUserMessageTurnState,
        error: Exception,
    ) {
        val failureKind = AssistantTurnFailurePolicy.classify(error)
        val failureExecutionId = extractMessageFailureExecutionId(error)
        val responsesFailure = generateSequence<Throwable>(error) { it.cause }.take(8)
            .filterIsInstance<com.kiyori.runtime.api.chat.llmprovider.OpenAIResponsesSubmissionUnknownException>()
            .firstOrNull()
        val chatTransportFailure = generateSequence<Throwable>(error) { it.cause }.take(8)
            .filterIsInstance<com.kiyori.runtime.api.chat.llmprovider.OpenAIChatTransportFailure>()
            .firstOrNull()
            ?.takeIf { it.transportDiagnostics != null }
        val causeMessage =
            if (responsesFailure != null) context.getString(
                if (responsesFailure.responseStarted) R.string.message_responses_stream_interrupted
                else R.string.message_responses_submission_unknown
            )
            else if (chatTransportFailure != null) context.getString(
                when (chatTransportFailure.userFailureKind) {
                    com.kiyori.runtime.api.chat.llmprovider.ChatTransportFailureKind.SUBMISSION_UNKNOWN ->
                        R.string.message_chat_submission_unknown
                    com.kiyori.runtime.api.chat.llmprovider.ChatTransportFailureKind.RESPONSE_INTERRUPTED ->
                        R.string.message_responses_stream_interrupted
                    com.kiyori.runtime.api.chat.llmprovider.ChatTransportFailureKind.CONNECTION_FAILED ->
                        R.string.provider_error_network_interrupted
                }
            )
            else if (error.isModelOutputLimit())
                context.getString(R.string.message_output_token_limit)
            else error.message
                ?.takeIf { it.isNotBlank() }
                ?: error::class.java.simpleName
        val partialProjection =
            withContext(NonCancellable) {
                runCatching { persistFailedAssistantProjection(state) }
                    .onFailure {
                        AppLogger.e(TAG, "失败回合的部分 assistant 投影持久化失败", it)
                    }
                    .getOrNull()
            }
        if (partialProjection == null) {
            withContext(NonCancellable) {
                state.chatRuntime.activeStreamingTurn?.message?.contentStream = null
                if (state.hasAiMessage()) {
                    state.aiMessage.contentStream = null
                }
            }
        }
        val userMessage =
            if (partialProjection != null) {
                context.getString(R.string.message_send_failed_partial, causeMessage)
            } else {
                context.getString(R.string.message_send_failed, causeMessage)
            }
        val terminal = createTurnFailureTerminal(userMessage, failureKind)
        state.terminalOutcome = terminal.terminalOutcome
        state.finalInputStateAfterSend = terminal.finalInputState
        state.shouldNotifyTurnComplete = terminal.shouldNotifyTurnComplete
        state.terminalFailure = error
        val ownerClaim =
            claimPrimaryMessageFailureOwner(
                failure = error,
                phase = "message_owner",
            )
        val ownerMessage =
            "发送消息时出错: outcome=${terminal.terminalOutcome}, " +
                ownerClaim.diagnostics.format()
        if (ownerClaim.shouldLogCause) {
            AppLogger.e(TAG, ownerMessage, error)
        } else {
            AppLogger.e(TAG, ownerMessage)
        }
        // 清理前后都由消息最终 owner 持有 Error。原 Job 若已被上游取消，普通挂起提交可能不会
        // 执行，最终 UI 就会再次只看到 Idle，因此这里只提交终态和用户提示。
        withContext(NonCancellable) {
            if (state.effectivePersistTurn) {
                partialProjection?.let { partialMessage ->
                    runCatching {
                        conversationAuditRepository.appendEvent(
                            ConversationAuditEventRequest(
                                chatId = state.chatId,
                                category = "ASSISTANT",
                                eventType = "ASSISTANT_PROJECTION_UPDATED",
                                actor = "KIYORI",
                                summary = "回合未正常完成，已保存可安全恢复的 AI 回答投影",
                                messageTimestamp = partialMessage.timestamp,
                                variantIndex = partialMessage.selectedVariantIndex,
                                localExecutionId = failureExecutionId,
                                terminalState = "FAILED",
                                completeness = ConversationAuditCompletenessStatus.PARTIAL,
                                failureCode = "ASSISTANT_PARTIAL_PROJECTION",
                                payloads =
                                    listOf(
                                        ConversationAuditPayloadInput.text(
                                            label = "assistant_partial_output",
                                            role = "assistant",
                                            value = partialMessage.content,
                                        )
                                    ),
                            )
                        )
                    }.onFailure { auditError ->
                        AppLogger.e(TAG, "失败回合的部分 assistant 投影审计写入失败", auditError)
                        runCatching { conversationAuditRepository.markRecordingInterrupted(state.chatId) }
                            .onFailure { AppLogger.e(TAG, "审计记录中断状态保存失败", it) }
                    }
                }
                runCatching {
                    conversationAuditRepository.appendThrowable(
                        chatId = state.chatId,
                        eventType = "PROVIDER_TERMINAL_ERROR",
                        summary = "Provider 回合失败：${failureKind.name}",
                        throwable = error,
                        messageTimestamp =
                            state.takeIf { it.hasAiMessage() }
                                ?.aiMessage
                                ?.timestamp
                                ?.takeIf { it > 0L },
                        variantIndex = 0,
                        localExecutionId = failureExecutionId,
                        completeness = ConversationAuditCompletenessStatus.PARTIAL,
                    )
                    conversationAuditRepository.seal(
                        state.chatId,
                        reason = "TURN_FAILED",
                    )
                }.onFailure { auditError ->
                    AppLogger.e(TAG, "失败回合的审计终态写入失败", auditError)
                    runCatching { conversationAuditRepository.markRecordingInterrupted(state.chatId) }
                        .onFailure { AppLogger.e(TAG, "审计记录中断状态保存失败", it) }
                }
            }
            setChatInputProcessingState(state.chatId, terminal.finalInputState)
            withContext(Dispatchers.Main) {
                showErrorMessage(userMessage)
            }
        }
    }

    private suspend fun ensureAssistantTurnTerminalOutcome(
        state: SendUserMessageTurnState,
    ) {
        if (state.terminalOutcome != "unknown") return

        val message =
            context.getString(
                R.string.message_send_terminal_missing,
                AssistantTurnDiagnostics.TURN_TERMINAL_MISSING,
            )
        val terminal =
            createTurnFailureTerminal(
                message = message,
                failureKind = AssistantTurnFailureKind.TERMINAL_MISSING,
            )
        state.terminalOutcome = terminal.terminalOutcome
        state.finalInputStateAfterSend = terminal.finalInputState
        state.shouldNotifyTurnComplete = terminal.shouldNotifyTurnComplete
        AppLogger.e(
            TAG,
            "turn terminal invariant failed: " +
                "diagnosticCode=${AssistantTurnDiagnostics.TURN_TERMINAL_MISSING}, " +
                "chunks=${state.receivedChunkCount}, visibleChars=${state.visibleContentLength()}, " +
                "provider=${state.provider}, model=${state.modelName}"
        )
        withContext(NonCancellable) {
            setChatInputProcessingState(state.chatId, terminal.finalInputState)
            withContext(Dispatchers.Main) {
                showErrorMessage(message)
            }
        }
    }

    suspend fun regenerateAiMessageVariant(
        chatId: String,
        targetMessageTimestamp: Long,
        targetVariantIndex: Int,
        requestMessageContent: String,
        requestHistory: List<ChatMessage>,
        workspacePath: String?,
        promptFunctionType: PromptFunctionType,
        roleCardId: String,
        currentRoleName: String,
        enableThinking: Boolean,
        enableMemoryAutoUpdate: Boolean,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        chatModelConfigIdOverride: String?,
        chatModelIndexOverride: Int?,
        memorySpaceIdOverride: String?,
        groupOrchestrationMode: Boolean,
        groupParticipantNamesText: String?,
        onVariantPreviewStarted: suspend (ChatMessage) -> Unit,
        onVariantReady: suspend (ChatMessage) -> Unit,
    ) {
        val chatRuntime = runtimeFor(chatId)
        check(com.ai.assistance.operit.data.db.AppDatabase.getDatabase(context).engineDao()
            .getBindingByChatId(chatId) == null) { context.getString(R.string.engine_blocked) }
        val currentJob = coroutineContext[Job] ?: throw IllegalStateException("Missing coroutine job")
        val processing = EnhancedInputProcessingState.Processing(context.getString(R.string.message_processing))
        // 重新生成与普通发送必须原子地争用同一槽位，单独读取 isLoading 无法阻止并发受理。
        val admitted = admissionCoordinator.tryAdmit(chatId) {
            chatRuntime.sendJob = currentJob
            chatRuntime.isLoading.value = true
            resetCurrentTurnToolInvocationCount(chatId)
            updateGlobalLoadingState()
            setChatInputProcessingState(chatId, processing)
        }
        val receipt = (admitted as? ChatTurnSubmissionResult.Accepted)?.receipt
            ?: throw IllegalStateException(context.getString(R.string.chat_regenerate_busy))
        val turnId = receipt.turnId
        var serviceForTerminalCleanup: EnhancedAIService? = null
        var terminalState: EnhancedInputProcessingState = EnhancedInputProcessingState.Idle
        var exceptionToPropagate: Exception? = null

        try {
            val service = EnhancedAIService.getChatInstance(context, chatId)
            serviceForTerminalCleanup = service
            service.setInputProcessingState(
                EnhancedInputProcessingState.Processing(context.getString(R.string.message_processing))
            )

            chatRuntime.stateCollectionJob = collectTurnInputState(receipt, service)

            val (provider, modelName) =
                service.getDisplayProviderAndModelForFunction(
                    functionType = FunctionType.CHAT,
                    chatModelConfigIdOverride = chatModelConfigIdOverride,
                    chatModelIndexOverride = chatModelIndexOverride,
                )

            var firstResponseElapsed: Long? = null
            val requestSentAt = System.currentTimeMillis()
            val requestStartElapsed = messageTimingNow()
            val effectiveRequestMessageContent =
                if (groupOrchestrationMode &&
                    requestMessageContent.trimStart().isNotEmpty() &&
                    !requestMessageContent.trimStart().startsWith("[From user]")
                ) {
                    "[From user]\n$requestMessageContent"
                } else {
                    requestMessageContent
                }

            val responseStream =
                AIMessageManager.sendMessage(
                    enhancedAiService = service,
                    chatId = chatId,
                    messageContent = effectiveRequestMessageContent,
                    chatHistory = requestHistory,
                    workspacePath = workspacePath,
                    promptFunctionType = promptFunctionType,
                    enableThinking = enableThinking,
                    enableMemoryAutoUpdate = enableMemoryAutoUpdate,
                    maxTokens = maxTokens,
                    tokenUsageThreshold = tokenUsageThreshold,
                    onNonFatalError = { error -> _nonFatalErrorEvent.emit(error) },
                    characterName = currentRoleName,
                    roleCardId = roleCardId,
                    currentRoleName = currentRoleName,
                    splitHistoryByRole = true,
                    groupOrchestrationMode = groupOrchestrationMode,
                    groupParticipantNamesText = groupParticipantNamesText,
                    onToolInvocation = { incrementCurrentTurnToolInvocationCount(receipt) },
                    chatModelConfigIdOverride = chatModelConfigIdOverride,
                    chatModelIndexOverride = chatModelIndexOverride,
                    memorySpaceIdOverride = memorySpaceIdOverride,
                    providerRequestContext =
                        ProviderRequestContext.create(
                            chatId = chatId,
                            messageTimestamp = targetMessageTimestamp,
                            variantIndex = targetVariantIndex,
                        ),
                    operationId = turnId,
                )

            val sharedResponseStream = responseStream
            chatRuntime.responseStream = sharedResponseStream
            receipt.publishStream(sharedResponseStream)

            val aiMessage =
                ChatMessage(
                    sender = "ai",
                    contentStream = sharedResponseStream,
                    timestamp = targetMessageTimestamp,
                    roleName = currentRoleName,
                    provider = provider,
                    modelName = modelName,
                    sentAt = requestSentAt,
                )
            onVariantPreviewStarted(aiMessage)

            coroutineScope {
                val revisableStream = sharedResponseStream as? TextStreamEventCarrier
                val revisionTracker = TextStreamRevisionTracker()
                val revisionMutex = Mutex()

                val revisionJob =
                    revisableStream?.let { carrier ->
                        launch {
                            carrier.eventChannel.collect { event ->
                                when (event.eventType) {
                                    TextStreamEventType.SAVEPOINT -> {
                                        revisionMutex.withLock {
                                            revisionTracker.savepoint(event.id, event.contentLength)
                                        }
                                    }

                                    TextStreamEventType.ROLLBACK -> {
                                        val snapshot =
                                            revisionMutex.withLock {
                                                revisionTracker.rollback(event.id, event.contentLength, event.discardedLength)?.toString()
                                            } ?: return@collect
                                        aiMessage.content = snapshot
                                    }
                                }
                            }
                        }
                    }

                sharedResponseStream.collect { chunk ->
                    if (firstResponseElapsed == null) {
                        firstResponseElapsed = messageTimingNow()
                    }
                    revisionMutex.withLock {
                        revisionTracker.append(chunk)
                    }
                }

                revisionJob?.cancelAndJoin()
                aiMessage.content =
                    revisionMutex.withLock {
                        revisionTracker.applyEventHistory(revisableStream?.eventChannel?.replayCache.orEmpty()).toString()
                    }
            }

            val finalContent =
                AssistantReplayHistoryProjector.requireClosed(
                    content = resolveFinalContent(aiMessage),
                    boundary = "regeneration_completion",
                )
            var turnInputTokens = 0
            var turnOutputTokens = 0
            var turnCachedInputTokens = 0
            var turnProviderUsage = ProviderUsageAggregate()
            runCatching {
                turnInputTokens = service.getCurrentInputTokenCount()
                turnOutputTokens = service.getCurrentOutputTokenCount()
                turnCachedInputTokens = service.getCurrentCachedInputTokenCount()
                turnProviderUsage = service.getCurrentProviderUsageAggregate()
            }.onFailure {
                AppLogger.w(TAG, "operation MessageProcessingDelegate failed type=${it.javaClass.simpleName}")
            }

            val waitDurationMs =
                if (firstResponseElapsed != null) {
                    (firstResponseElapsed - requestStartElapsed).coerceAtLeast(0L)
                } else {
                    0L
                }
            val outputDurationMs =
                if (firstResponseElapsed != null) {
                    (messageTimingNow() - firstResponseElapsed).coerceAtLeast(0L)
                } else {
                    0L
                }

            val completedAt = System.currentTimeMillis()
            val finalVariant =
                aiMessage.withTurnMetrics(
                    inputTokens = turnInputTokens,
                    outputTokens = turnOutputTokens,
                    cachedInputTokens = turnCachedInputTokens,
                    sentAt = requestSentAt,
                    outputDurationMs = outputDurationMs,
                    waitDurationMs = waitDurationMs,
                ).withProviderUsageAggregate(turnProviderUsage).copy(
                    content = finalContent,
                    contentStream = null,
                    completedAt = completedAt,
                )
            onVariantReady(finalVariant)
            receipt.publishFinalAssistantMessage(finalVariant)
            try {
                onTurnStatisticsReady(chatId, service, null, chatRuntime.currentTurnOptions)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e(TAG, "Failed to persist regenerated turn statistics", error)
            }
            terminalState = EnhancedInputProcessingState.Completed
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) {
                terminalState =
                    resolveAssistantTurnCancellation(
                        chatId = chatId,
                        turnId = turnId,
                        error = e,
                    ).terminalState
            } else {
                AppLogger.e(TAG, "单条重新生成失败", e)
                terminalState = EnhancedInputProcessingState.Error(
                    context.getString(R.string.chat_regenerate_single_failed, e.message ?: "")
                )
            }
            exceptionToPropagate = e
        } finally {
            cleanupRuntimeAfterSend(
                chatId, chatRuntime, turnId, terminalState,
                resetServiceToIdle = serviceForTerminalCleanup.takeIf {
                    terminalState is EnhancedInputProcessingState.Completed
                },
            )
        }
        exceptionToPropagate?.let { throw it }
    }

    private data class AssistantTurnCancellationHandling(
        val source: AssistantTurnCancellationSource,
        val terminalState: EnhancedInputProcessingState,
    )

    private suspend fun resolveAssistantTurnCancellation(
        chatId: String,
        turnId: Long,
        error: kotlinx.coroutines.CancellationException,
    ): AssistantTurnCancellationHandling {
        val source = AIMessageManager.consumeCancellationSource(chatId, turnId)
        val decision = AssistantTurnCancellationPolicy.resolve(source)
        if (decision.terminal == AssistantTurnCancellationTerminal.IDLE) {
            AppLogger.d(
                TAG,
                "消息发送按预期取消: source=${decision.source}, turnId=$turnId"
            )
            return AssistantTurnCancellationHandling(
                source = decision.source,
                terminalState = EnhancedInputProcessingState.Idle,
            )
        }

        val message = context.getString(R.string.message_send_interrupted_unexpected)
        val errorState = EnhancedInputProcessingState.Error(message)
        AppLogger.e(
            TAG,
            "消息发送被非预期取消: source=${decision.source}, turnId=$turnId",
            error,
        )
        // 原发送 Job 已处于 cancelled 状态；这里只在 NonCancellable 中提交必要的终态和提示，
        // 不能重新执行请求、工具或其他业务逻辑。
        withContext(NonCancellable) {
            setChatInputProcessingState(chatId, errorState)
            withContext(Dispatchers.Main) {
                showErrorMessage(message)
            }
        }
        return AssistantTurnCancellationHandling(
            source = decision.source,
            terminalState = errorState,
        )
    }

    private suspend fun finalizeMessageAndNotify(state: SendUserMessageTurnState) {
        if (state.effectivePersistTurn && !state.isWaifuModeEnabled) {
            val result = state.finalCommit.publish(
                coordinator = admissionCoordinator,
                candidate = state.aiMessage,
                write = { message -> addMessageToChat(state.chatId, message) },
                onWriteFailure = { failure ->
                    state.terminalFailure = failure
                    AppLogger.e(TAG, "最终回答写入未确认: ${failure.javaClass.simpleName}")
                    EnhancedInputProcessingState.Error(context.getString(R.string.save_failed))
                },
                onConfirmed = { message ->
                    state.aiMessage = message
                    presentFinalMessage(state)
                },
            )
            if (result is EnhancedInputProcessingState.Error) {
                // 内存可能已更新，甚至正文行已提交。不要再尝试保存或声称原记录已丢失。
                state.terminalOutcome = "final_write_unconfirmed"
                state.finalInputStateAfterSend = result
                state.shouldNotifyTurnComplete = false
                recordFinalMessageAudit(state, confirmed = false)
                observeFinalMessage(onError = ::logFinalPresentationFailure) {
                    withContext(Dispatchers.Main) {
                        admissionCoordinator.publishIfRunning(state.receipt) { showErrorMessage(result.message) }
                    }
                }
                return
            }
        } else {
            // 临时回合不落库，分段回合只写各段，均不能在此额外追加一条普通回答。
            state.receipt.publishFinalAssistantMessage(state.aiMessage)
            presentFinalMessage(state)
        }
        markAssistantCompleted(state)
    }

    private suspend fun presentFinalMessage(state: SendUserMessageTurnState) {
        state.finalCommit.present(
            coordinator = admissionCoordinator,
            audit = { recordFinalMessageAudit(state, confirmed = true) },
            speak = {
                if (!state.isWaifuModeEnabled && !state.didStreamAutoRead && getIsAutoReadEnabled()) {
                    withContext(Dispatchers.Main) {
                        state.finalCommit.requireOwner(admissionCoordinator)
                        speakMessageHandler(state.aiMessage.content, true)
                    }
                }
            },
            scroll = { forceEmitScrollToBottom(state.chatId) },
            onError = ::logFinalPresentationFailure,
        )
    }

    private suspend fun logFinalPresentationFailure(error: Exception) {
        AppLogger.w(TAG, "回答展示或朗读失败: ${error.javaClass.simpleName}")
    }

    private fun cleanupRuntimeAfterSend(
        chatId: String,
        chatRuntime: ChatRuntime,
        turnId: Long,
        finalState: EnhancedInputProcessingState,
        fromCancellation: Boolean = false,
        resetServiceToIdle: EnhancedAIService? = null,
        finalMessage: ChatMessage? = null,
    ): Boolean = admissionCoordinator.releaseIfMatches(
        chatId, turnId, finalState, finalMessage = finalMessage, fromCancellation = fromCancellation,
    ) {
        // 回执完成后等待者可立即发下一轮，所有旧回合的写操作必须先完成。
        chatRuntime.sendJob = null
        chatRuntime.streamCollectionJob?.cancel()
        chatRuntime.streamCollectionJob = null
        chatRuntime.stateCollectionJob?.cancel()
        chatRuntime.stateCollectionJob = null
        chatRuntime.responseStream = null
        chatRuntime.activeStreamingTurn = null
        chatRuntime.currentTurnOptions = ChatTurnOptions()
        chatRuntime.requestSentAt = 0L
        chatRuntime.requestStartElapsed = 0L
        chatRuntime.firstResponseElapsed = null
        clearCurrentTurnToolInvocationCount(chatId)
        if (fromCancellation) {
            suppressIdleCompletedStateByChatId.remove(chatId)
            pendingAsyncSummaryUiByChatId.remove(chatId)
        }
        chatRuntime.isLoading.value = false
        updateGlobalLoadingState()
        setChatInputProcessingState(chatId, finalState)
        if (fromCancellation) {
            runCatching {
                EnhancedAIService.getChatInstance(context, chatId)
                    .setInputProcessingState(EnhancedInputProcessingState.Idle)
            }
        }
        if (resetServiceToIdle != null) {
            resetServiceToIdle.setInputProcessingState(EnhancedInputProcessingState.Idle)
            setChatInputProcessingState(chatId, EnhancedInputProcessingState.Idle)
        }
    }

    /**
     * 刷新聚合后的加载状态。
     * 仅重新计算全局/按会话的加载派生值，不会直接改写具体 chat 的 isLoading。
     */
    fun refreshGlobalLoadingState() {
        updateGlobalLoadingState()
    }
}
