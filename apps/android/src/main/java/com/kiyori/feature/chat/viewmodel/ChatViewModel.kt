package com.kiyori.feature.chat.viewmodel

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.RequiresApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TextFieldValue.Companion
import androidx.core.content.FileProvider
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.core.workspace.CommandConfig
import com.ai.assistance.operit.core.workspace.WorkspaceConfig
import com.ai.assistance.operit.core.workspace.WorkspaceConfigReader
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ChatMessageLocatorPreview
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.PromptFunctionType
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.WorkspaceRenameResult
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.ai.assistance.operit.terminal.TerminalManager
import com.ai.assistance.operit.terminal.provider.filesystem.FileSystemProvider
import com.ai.assistance.operit.terminal.utils.SSHFileConnectionManager
import com.ai.assistance.operit.ui.features.chat.webview.LocalWebServer
import com.ai.assistance.operit.ui.features.chat.webview.workspace.WorkspaceBackupManager
import com.ai.assistance.operit.util.WaifuMessageProcessor
import com.kiyori.data.audit.ConversationAuditExportFormat
import com.kiyori.data.audit.ConversationAuditExportProgress
import com.kiyori.data.audit.ConversationAuditExportRecordingException
import com.kiyori.data.audit.ConversationAuditExporter
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.feature.chat.components.CharacterSelectorTarget
import com.kiyori.feature.chat.components.ChatStyle
import com.kiyori.feature.chat.components.style.input.common.PendingQueueMessageItem
import com.kiyori.feature.chat.util.MessageImageGenerator
import com.kiyori.feature.chat.util.findMentionTokenEndingAtCursor
import com.kiyori.feature.chat.util.findMentionTokens
import com.kiyori.feature.chat.util.isMentionContinuation
import com.kiyori.feature.chat.webview.workspace.LoadedWorkspaceConfiguration
import com.kiyori.feature.chat.webview.workspace.WorkspaceCommandExecutionState
import com.kiyori.feature.chat.webview.workspace.WorkspaceEditorState
import com.kiyori.feature.chat.webview.workspace.WorkspacePreviewRefreshBus
import com.kiyori.feature.chat.webview.workspace.WorkspacePreviewRefreshEvent
import com.kiyori.feature.chat.webview.workspace.toWorkspaceCommandOutputEntries
import com.kiyori.feature.chat.webview.workspace.workspaceShellCommand
import com.kiyori.feature.floating.FloatingMode
import com.kiyori.feature.floating.ui.pet.AvatarEmotionManager
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.platform.services.ChatServiceCore
import com.kiyori.platform.services.ChatServiceUiBridge
import com.kiyori.platform.services.EmptyChatServiceUiBridge
import com.kiyori.platform.services.core.ApiConfigDelegate
import com.kiyori.platform.services.core.AttachmentDelegate
import com.kiyori.platform.services.core.ChatHistoryDelegate
import com.kiyori.platform.services.core.MessageCoordinationDelegate
import com.kiyori.platform.services.core.MessageProcessingDelegate
import com.kiyori.platform.services.core.TokenStatisticsDelegate
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.TtsCleaner
import com.kiyori.platform.util.TtsSegmenter
import com.kiyori.runtime.api.chat.ChatRuntimeHolder
import com.kiyori.runtime.api.chat.ChatRuntimeSlot
import com.kiyori.runtime.api.voice.BoundedSpeechPrefetch
import com.kiyori.runtime.api.voice.QueuedSpeechService
import com.kiyori.runtime.api.voice.TtsAudioFiles
import com.kiyori.runtime.api.voice.VoiceService
import com.kiyori.runtime.api.voice.VoiceServiceFactory
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.system.Terminal
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// 使用 services/core 的 Delegate 类
enum class ChatHistoryDisplayMode {
    BY_CHARACTER_CARD,
    BY_FOLDER,
    CURRENT_CHARACTER_ONLY
}

sealed interface WorkspaceRewindState {
    data object Idle : WorkspaceRewindState
    data class Running(val chatId: String, val timestamp: Long, val resend: Boolean) : WorkspaceRewindState
    data class Succeeded(val chatId: String, val timestamp: Long, val resend: Boolean) : WorkspaceRewindState
    data class Failed(val chatId: String, val timestamp: Long, val resend: Boolean, val historyChanged: Boolean) : WorkspaceRewindState
    data class Unknown(val chatId: String, val timestamp: Long) : WorkspaceRewindState
}

/** 流回调可从 IO 同步投递。只在短临界区登记文本，清洗、朗读和控制均在聊天页作用域执行。 */
internal class ChatSpeechSubmissions(
    private val scope: CoroutineScope,
    private val paused: MutableStateFlow<Boolean>,
    private val play: suspend (Block, suspend () -> Unit) -> Int?,
    private val onFailure: (Int, Exception?) -> Unit,
    private val stopEngine: suspend () -> Unit,
) {
    data class Block(val text: String, val interrupt: Boolean, val automatic: Boolean)

    private class Session(val automatic: Boolean) {
        val blocks = ArrayDeque<Block>()
        var chars = 0
        var worker: Job? = null
        var controlsStarted = false
        var interruptPending = true

        // 仅在 inbox 内调用。即使引擎短时不响应取消，也不继续持有整轮余文。
        fun detach(): Job? {
            blocks.clear()
            chars = 0
            return worker.also { worker = null }
        }
    }

    internal companion object {
        const val MAX_CHARS = TtsAudioFiles.MAX_TEXT_CHARS
        const val MAX_BLOCKS = MAX_CHARS / TtsSegmenter.MAX_SEGMENT_LENGTH
    }

    private val inbox = Any()
    private val controls = Mutex()
    @Volatile private var current: Session? = null

    fun submit(block: Block) {
        var previous: Job? = null
        val next = synchronized(inbox) {
            val session = if (block.interrupt) {
                previous = current?.detach()
                Session(block.automatic).also { current = it }
            } else {
                // 停止、出错或手动接管后，旧流的后续块不能重新开启朗读。
                current?.takeIf { it.automatic && block.automatic } ?: return
            }
            // 队首播完才退还预算，连暂停中的在播块一起计费。
            if (block.automatic && (session.blocks.size >= MAX_BLOCKS || block.text.length > MAX_CHARS - session.chars)) {
                previous = session.detach() ?: previous
                val rejected = Session(automatic = false)
                current = rejected
                scope.launch(start = CoroutineStart.LAZY) {
                    fail(rejected, R.string.chat_speak_failed)
                }.also { rejected.worker = it }
            } else {
                session.blocks.addLast(block)
                session.chars += block.text.length
                if (session.worker != null) return
                scope.launch(start = CoroutineStart.LAZY) {
                    drain(session)
                }.also { session.worker = it }
            }
        }
        previous?.cancel()
        next.start()
    }

    private suspend fun drain(session: Session) {
        while (true) {
            val block = synchronized(inbox) {
                if (session !== current) return
                session.blocks.first()
            }
            val error = try {
                beforeSubmit(session)
                // 原始首块可能被用户清洗规则删空，打断标记留给第一句实际提交的语音。
                val request = if (session.interruptPending && !block.interrupt) block.copy(interrupt = true) else block
                play(request) {
                    beforeSubmit(session)
                    session.interruptPending = false
                }
            } catch (cancelled: CancellationException) {
                val detached = synchronized(inbox) {
                    (session === current).also { if (it) current = null }
                }
                if (detached) paused.value = false
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                fail(session, R.string.chat_speak_failed, failure)
                return
            }
            if (error != null) {
                fail(session, error)
                return
            }
            synchronized(inbox) {
                if (session !== current) return
                session.chars -= session.blocks.removeFirst().text.length
                if (session.blocks.isEmpty()) {
                    session.worker = null
                    return
                }
            }
        }
    }

    private suspend fun fail(session: Session, message: Int, cause: Exception? = null) {
        synchronized(inbox) {
            if (session !== current) return
            current = null
            session.detach()
        }
        paused.value = false
        onFailure(message, cause)
        controls.withLock { if (current == null) stopEngine() }
    }

    fun cancel() {
        val previous = synchronized(inbox) { current?.detach().also { current = null } }
        previous?.cancel()
        paused.value = false
    }

    suspend fun stop(request: suspend () -> Unit) {
        cancel()
        controls.withLock { request() }
    }

    // 只在 controls 内首次进入该轮时清理旧暂停。首句启动前已确认的新暂停必须保留。
    private fun startControls(session: Session) {
        if (session.controlsStarted) return
        session.controlsStarted = true
        paused.value = false
    }

    private suspend fun beforeSubmit(session: Session) {
        while (true) {
            // 新一轮也等旧引擎控制动作退出，绝不持锁等整句播放或等待用户恢复。
            controls.withLock {
                currentCoroutineContext().ensureActive()
                if (session !== current) throw CancellationException("朗读已切换")
                startControls(session)
                if (!paused.value) return
            }
            paused.first { !it }
        }
    }

    suspend fun setPaused(target: Boolean, request: suspend () -> Boolean): Boolean {
        val owner = current ?: return false
        return controls.withLock {
            if (owner !== current) return@withLock false
            startControls(owner)
            if (paused.value == target) return@withLock false
            val accepted = request()
            currentCoroutineContext().ensureActive()
            if (owner !== current || !accepted) return@withLock false
            paused.value = target
            true
        }
    }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatViewModel internal constructor(
    private val context: Context,
    private val savedStateHandle: SavedStateHandle,
    private val draftPort: com.kiyori.capability.chat.DraftPort,
) : ViewModel() {

    constructor(
        context: Context,
        savedStateHandle: SavedStateHandle,
    ) : this(context, savedStateHandle, com.kiyori.integration.ai.navigation.DraftBindings)

    companion object {
        private const val TAG = "ChatViewModel"
        private const val PANEL_MODE_STATE_KEY = "chat_panel_mode"
        private const val CONVERSATION_AUDIT_EVENT_PAGE_SIZE = 100
    }

    private data class ActiveMentionTrigger(
        val triggerChar: Char,
        val triggerIndex: Int,
        val query: String,
    )

    private data class MentionDeletionNormalization(
        val value: TextFieldValue,
        val removedMentionToken: String? = null,
    )

    private fun logSpeechState(event: String, extra: String = "") {
        val suffix = if (extra.isNotBlank()) " $extra" else ""
        AppLogger.d(
            TAG,
            "speech[$event] session=${_isSpeechSessionActive.value} paused=${_isSpeechPaused.value} playing=${_isPlaying.value} autoRead=${isAutoReadEnabled.value}$suffix"
        )
    }

    // 添加语音服务
    private var voiceService: VoiceService? = null
    private var voiceStateCollectionJob: Job? = null
    private var speechControlsHideJob: Job? = null
    private val speechServicesPreferences = SpeechServicesPreferences(context)
    private val activePromptManager = ActivePromptManager.getInstance(context)
    private val characterCardManager = CharacterCardManager.getInstance(context)

    // 添加语音播放状态
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()
    private val _isSpeechSessionActive = MutableStateFlow(false)
    val isSpeechSessionActive: StateFlow<Boolean> = _isSpeechSessionActive.asStateFlow()
    private val _isSpeechPaused = MutableStateFlow(false)
    private val speechSubmissions = ChatSpeechSubmissions(
        scope = viewModelScope,
        paused = _isSpeechPaused,
        play = ::playSpeechBlock,
        onFailure = ::reportSpeechFailure,
        stopEngine = ::stopFailedSpeech,
    )
    val isSpeechPaused: StateFlow<Boolean> = _isSpeechPaused.asStateFlow()

    private val pendingMessageQueueStore = PendingMessageQueueStore()
    internal val pendingMessageQueueStates: StateFlow<Map<String, PendingMessageQueueState>> =
        pendingMessageQueueStore.states

    // 添加自动朗读状态 - Now managed by ApiConfigDelegate
    val isAutoReadEnabled: StateFlow<Boolean> by lazy { apiConfigDelegate.enableAutoRead }

    // 添加回复相关状态（CHAT-01：按 chatId 隔离回复目标，切换对话时整份切换投影）
    private val replyToMessageLock = Any()
    private val replyToMessageByChatId = mutableMapOf<String, ChatMessage>()
    private val _replyToMessage = MutableStateFlow<ChatMessage?>(null)
    val replyToMessage: StateFlow<ChatMessage?> = _replyToMessage.asStateFlow()

    // CHAT-04：按 chatId 统计并发附件导入任务数，避免先完成的任务提前清除忙碌状态
    private val pendingAttachmentOpsByChatId = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()

    // CHAT-09：由 ViewModel 按 chatId 持有 Waifu 合并批次（有序已落库用户消息），跨页面旋转/切换不丢失且绝不先删后发
    private val waifuMergeLock = Any()
    private val _waifuMergeBatchesByChatId = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
    internal val waifuMergeBatchesByChatId: StateFlow<Map<String, List<ChatMessage>>> = _waifuMergeBatchesByChatId.asStateFlow()

    // API服务
    private var enhancedAiService: EnhancedAIService? = null

    // 工具处理器
    private val toolHandler = AIToolHandler.getInstance(context)
    private val chatRuntimeHolder = ChatRuntimeHolder.getInstance(context)
    private val conversationAuditRepository = ConversationAuditRepository.from(context)
    private val conversationAuditExporter = ConversationAuditExporter(context)
    private var conversationAuditPagingGeneration = 0L
    private var conversationAuditPagingJob: Job? = null
    private var conversationDetailsMessagesJob: Job? = null
    private val _conversationAuditLoadError = MutableStateFlow<String?>(null)
    val conversationAuditLoadError = _conversationAuditLoadError.asStateFlow()
    private val _isLoadingConversationAudit = MutableStateFlow(false)
    val isLoadingConversationAudit = _isLoadingConversationAudit.asStateFlow()
    private val _isLoadingConversationMessages = MutableStateFlow(false)
    val isLoadingConversationMessages = _isLoadingConversationMessages.asStateFlow()
    private val _conversationMessagesLoadError = MutableStateFlow<String?>(null)
    val conversationMessagesLoadError = _conversationMessagesLoadError.asStateFlow()
    private var conversationDetailsOpenJob: Job? = null
    private var panelGeneration = 0L
    private val _conversationAuditStateChatId = MutableStateFlow<String?>(null)
    val conversationAuditStateChatId = _conversationAuditStateChatId.asStateFlow()
    private val _currentConversationAuditEvents =
        MutableStateFlow<List<ConversationAuditEventEntity>>(emptyList())
    val currentConversationAuditEvents: StateFlow<List<ConversationAuditEventEntity>> =
        _currentConversationAuditEvents.asStateFlow()
    private val _currentConversationAuditMessages =
        MutableStateFlow<List<ChatMessage>>(emptyList())
    val currentConversationAuditMessages: StateFlow<List<ChatMessage>> =
        _currentConversationAuditMessages.asStateFlow()
    private val _hasOlderConversationAuditEvents = MutableStateFlow(false)
    val hasOlderConversationAuditEvents: StateFlow<Boolean> =
        _hasOlderConversationAuditEvents.asStateFlow()
    private val _isLoadingOlderConversationAuditEvents = MutableStateFlow(false)
    val isLoadingOlderConversationAuditEvents: StateFlow<Boolean> =
        _isLoadingOlderConversationAuditEvents.asStateFlow()
    private val _currentConversationAuditStoredBytes = MutableStateFlow(0L)
    val currentConversationAuditStoredBytes: StateFlow<Long> =
        _currentConversationAuditStoredBytes.asStateFlow()

    // 工具权限系统
    private val toolPermissionSystem = ToolPermissionSystem.getInstance(context)
    
    // 终端管理器（用于执行工作区命令）
    private val terminal: Terminal? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Terminal.getInstance(context)
        } else {
            null
        }
    }
    
    // 工作区终端会话映射表：workspacePath -> sessionId
    private val workspaceTerminalSessions = mutableMapOf<Pair<String, String?>, String>()
    // 页面仅借用编辑状态，切换对话和重新进入工作区不销毁未保存正文。
    private val workspaceEditors = mutableMapOf<Pair<String, String?>, WorkspaceEditorState>()

    internal fun workspaceEditorState(path: String, environment: String?) =
        workspaceEditors.getOrPut(path to environment) {
            WorkspaceEditorState()
        }

    private var workspaceCommandExecutionJob: Job? = null
    private val workspaceDedicatedLaunches = mutableSetOf<Pair<String, String>>()
    private val workspaceToolLaunches = mutableSetOf<Triple<String, String?, String>>()
    private var workspaceOpenJob: Job? = null
    private val workspaceServerMutex = Mutex()
    private var inputProcessingStateListenerJob: Job? = null

    private lateinit var mainChatCore: ChatServiceCore
    internal val conversationWorkspace get() = mainChatCore.conversationWorkspace
    internal suspend fun createProjectChat(projectId: String, switchToNewChat: Boolean = true): String =
        chatHistoryDelegate.createNewChatAndReturnId(
            inheritGroupFromCurrent = false,
            setAsCurrentChat = switchToNewChat,
            projectId = projectId,
        )

    /**
     * 删除项目；若 deleteChats == true，经由标准聊天删除链逐一移除未锁定对话，确保当前会话与流状态一致。
     * 绝不触碰磁盘真实文件夹。
     */
    internal suspend fun deleteProject(projectId: String, deleteChats: Boolean): Boolean = viewModelScope.async {
        if (deleteChats) {
            val members = conversationWorkspace.projects.observeAllProjectChats().first()[projectId].orEmpty()
            for (member in members) {
                if (!member.locked) {
                    deleteChatHistoryAwait(member.id)
                }
            }
        }
        conversationWorkspace.projects.deleteProject(projectId = projectId, deleteChats = false)
        true
    }.await()

    // 切换会话会使旧 detailsChatId 的 Composable 离开组合，选择操作必须由 ViewModel 持有。
    internal suspend fun openProjectChat(chatId: String): Boolean = viewModelScope.async {
        switchChatAwait(chatId).also { if (it) closeActiveChatPanel() }
    }.await()
    private lateinit var attachmentDelegate: AttachmentDelegate
    lateinit var uiStateDelegate: UiStateDelegate
        private set
    private lateinit var tokenStatsDelegate: TokenStatisticsDelegate
    private lateinit var apiConfigDelegate: ApiConfigDelegate
    private lateinit var chatHistoryDelegate: ChatHistoryDelegate
    private lateinit var messageProcessingDelegate: MessageProcessingDelegate
    private lateinit var floatingWindowDelegate: FloatingWindowDelegate
    private lateinit var messageCoordinationDelegate: MessageCoordinationDelegate

    // Use lazy initialization for exposed properties to avoid circular reference issues
    // API配置相关
    val apiEndpoint: StateFlow<String> by lazy { apiConfigDelegate.apiEndpoint }
    val modelName: StateFlow<String> by lazy { apiConfigDelegate.modelName }
    val apiProviderType: StateFlow<ApiProviderType> by lazy { apiConfigDelegate.apiProviderType }
    val activeChatModelConfig by lazy { apiConfigDelegate.activeChatModelConfig }
    val activeChatConfigId by lazy { apiConfigDelegate.activeConfigId }
    val effectiveChatConfigTarget by lazy { apiConfigDelegate.effectiveChatConfigTarget }

    val featureToggles: StateFlow<Map<String, Boolean>> by lazy { apiConfigDelegate.featureToggles }
    val keepScreenOn: StateFlow<Boolean> by lazy { apiConfigDelegate.keepScreenOn }

    // 思考模式状态现在由ApiConfigDelegate管理
    val enableThinkingMode: StateFlow<Boolean> by lazy { apiConfigDelegate.enableThinkingMode }
    val thinkingQualityLevel: StateFlow<Int> by lazy { apiConfigDelegate.thinkingQualityLevel }
    val enableMemoryAutoUpdate: StateFlow<Boolean> by lazy { apiConfigDelegate.enableMemoryAutoUpdate }
    val enableTools: StateFlow<Boolean> by lazy { apiConfigDelegate.enableTools }
    val toolPromptVisibility: StateFlow<Map<String, Boolean>> by lazy { apiConfigDelegate.toolPromptVisibility }
    val disableStreamOutput: StateFlow<Boolean> by lazy { apiConfigDelegate.disableStreamOutput }
    val disableUserPreferenceDescription: StateFlow<Boolean> by lazy {
        apiConfigDelegate.disableUserPreferenceDescription
    }
    val summaryTokenThreshold: StateFlow<Float> by lazy { apiConfigDelegate.effectiveSummaryTokenThreshold }
    val enableSummary: StateFlow<Boolean> by lazy { apiConfigDelegate.effectiveEnableSummary }
    val enableSummaryByMessageCount: StateFlow<Boolean> by lazy {
        apiConfigDelegate.effectiveEnableSummaryByMessageCount
    }
    val summaryMessageCountThreshold: StateFlow<Int> by lazy {
        apiConfigDelegate.effectiveSummaryMessageCountThreshold
    }

    // 上下文长度
    val maxWindowSizeInK: StateFlow<Float> by lazy { apiConfigDelegate.effectiveContextLength }
    val baseContextLengthInK: StateFlow<Float> by lazy { apiConfigDelegate.effectiveBaseContextLength }
    val maxContextLengthInK: StateFlow<Float> by lazy {
        apiConfigDelegate.effectiveMaxContextLengthSetting
    }

    // 聊天历史相关
    val chatHistory: StateFlow<List<ChatMessage>> by lazy { chatHistoryDelegate.chatHistory }
    val showChatHistorySelector: StateFlow<Boolean> by lazy {
        chatHistoryDelegate.showChatHistorySelector
    }
    val chatHistories: StateFlow<List<ChatHistory>> by lazy { chatHistoryDelegate.chatHistories }
    val currentChatId: StateFlow<String?> by lazy { chatHistoryDelegate.currentChatId }
    val hasOlderDisplayHistory: StateFlow<Boolean> by lazy {
        chatHistoryDelegate.hasOlderDisplayHistory
    }
    val hasNewerDisplayHistory: StateFlow<Boolean> by lazy {
        chatHistoryDelegate.hasNewerDisplayHistory
    }
    val isLoadingDisplayWindow: StateFlow<Boolean> by lazy {
        chatHistoryDelegate.isLoadingDisplayWindow
    }
    val currentChatSelectionReadState by lazy { chatHistoryDelegate.currentChatSelectionReadState }

    fun retryCurrentChatSelection(failure: com.kiyori.data.repository.ChatSelectionReadState.Failed) =
        chatHistoryDelegate.retryCurrentChatSelection(failure)

    val chatWindowLoadFailure by lazy { chatHistoryDelegate.chatWindowLoadFailure }

    // 消息处理相关
    val userMessage: StateFlow<TextFieldValue> by lazy { messageProcessingDelegate.userMessage }
    val isLoading: StateFlow<Boolean> by lazy { messageProcessingDelegate.isLoading }

    // 会话隔离：仅当“当前聊天ID == 正在流式的聊天ID”时，才显示处理中/停止按钮
    val activeStreamingChatIds: StateFlow<Set<String>> by lazy { messageProcessingDelegate.activeStreamingChatIds }
    val currentChatIsLoading: StateFlow<Boolean> by lazy {
        kotlinx.coroutines.flow.combine(
            chatHistoryDelegate.currentChatId,
            messageProcessingDelegate.activeStreamingChatIds
        ) { currentId, activeIds ->
            currentId != null && activeIds.contains(currentId)
        }.stateIn(
            scope = viewModelScope,
            started = kotlinx.coroutines.flow.SharingStarted.Eagerly,
            initialValue = false
        )
    }
    val currentChatInputProcessingState: StateFlow<InputProcessingState> by lazy {
        kotlinx.coroutines.flow.combine(
            chatHistoryDelegate.currentChatId,
            messageProcessingDelegate.inputProcessingStateByChatId
        ) { currentId, stateMap ->
            if (currentId == null) return@combine InputProcessingState.Idle
            stateMap[currentId] ?: InputProcessingState.Idle
        }.stateIn(
            scope = viewModelScope,
            started = kotlinx.coroutines.flow.SharingStarted.Eagerly,
            initialValue = InputProcessingState.Idle
        )
    }

    val scrollToBottomEvent: SharedFlow<Unit> by lazy {
        messageProcessingDelegate.scrollToBottomEvent
    }

    // UI状态相关
    val errorMessage: StateFlow<String?> by lazy { uiStateDelegate.errorMessage }
    val popupMessage: StateFlow<String?> by lazy { uiStateDelegate.popupMessage }
    val toastEvent: StateFlow<ChatToastEvent?> by lazy { uiStateDelegate.toastEvent }
    val masterPermissionLevel: StateFlow<PermissionLevel> by lazy {
        uiStateDelegate.masterPermissionLevel
    }

    // 聊天统计相关
    val currentWindowSize: StateFlow<Long> by lazy { tokenStatsDelegate.currentWindowSizeFlow }
    val inputTokenCount: StateFlow<Long> by lazy { tokenStatsDelegate.cumulativeInputTokensFlow }
    val outputTokenCount: StateFlow<Long> by lazy { tokenStatsDelegate.cumulativeOutputTokensFlow }
    val perRequestTokenCount: StateFlow<Pair<Int, Int>?> by lazy { tokenStatsDelegate.perRequestTokenCountFlow }
    val providerUsageAggregate by lazy { tokenStatsDelegate.cumulativeProviderUsageFlow }
    val generationSpeed by lazy { tokenStatsDelegate.generationSpeedFlow }



    // 悬浮窗相关
    val isFloatingMode: StateFlow<Boolean> by lazy { floatingWindowDelegate.isFloatingMode }
    val moveTaskToBackEvents: SharedFlow<Unit> by lazy { floatingWindowDelegate.moveTaskToBackEvents }

    // 附件相关
    val attachments: StateFlow<List<AttachmentInfo>> by lazy { attachmentDelegate.attachments }

    // 聊天历史搜索状态
    private val _chatHistorySearchQuery = MutableStateFlow("")
    val chatHistorySearchQuery: StateFlow<String> = _chatHistorySearchQuery.asStateFlow()

    fun onChatHistorySearchQueryChange(query: String) {
        _chatHistorySearchQuery.value = query
    }

    fun setHistoryDisplayMode(mode: ChatHistoryDisplayMode) {
        _historyDisplayMode.value = mode
    }

    fun setAutoSwitchCharacterCard(enabled: Boolean) {
        _autoSwitchCharacterCard.value = enabled
    }

    fun toggleAutoSwitchCharacterCard() {
        setAutoSwitchCharacterCard(!_autoSwitchCharacterCard.value)
    }

    fun setAutoSwitchChatOnCharacterSelect(enabled: Boolean) {
        _autoSwitchChatOnCharacterSelect.value = enabled
    }

    private val _historyDisplayMode =
            MutableStateFlow(ChatHistoryDisplayMode.CURRENT_CHARACTER_ONLY)
    val historyDisplayMode: StateFlow<ChatHistoryDisplayMode> = _historyDisplayMode.asStateFlow()

    private val _autoSwitchCharacterCard = MutableStateFlow(false)
    val autoSwitchCharacterCard: StateFlow<Boolean> = _autoSwitchCharacterCard.asStateFlow()

    private val _autoSwitchChatOnCharacterSelect = MutableStateFlow(false)
    val autoSwitchChatOnCharacterSelect: StateFlow<Boolean> =
        _autoSwitchChatOnCharacterSelect.asStateFlow()
    
    // 总结状态
    val isSummarizing: StateFlow<Boolean> by lazy {
        if (::messageCoordinationDelegate.isInitialized) {
            messageCoordinationDelegate.isSummarizing
        } else {
            MutableStateFlow(false)
        }
    }
    val isSendTriggeredSummarizing: StateFlow<Boolean> by lazy {
        if (::messageCoordinationDelegate.isInitialized) {
            messageCoordinationDelegate.isSendTriggeredSummarizing
        } else {
            MutableStateFlow(false)
        }
    }

    // 添加一个用于跟踪附件面板状态的变量
    private val _attachmentPanelState = MutableStateFlow(false)
    val attachmentPanelState: StateFlow<Boolean> = _attachmentPanelState

    private val restoredPanelModeName = savedStateHandle.get<String>(PANEL_MODE_STATE_KEY)
    private val restoredPanelMode =
        if (restoredPanelModeName == null) {
            ChatPanelMode.CHAT
        } else {
            ChatPanelMode.valueOf(restoredPanelModeName)
        }
    private val _panelMode = MutableStateFlow(restoredPanelMode)
    val panelMode: StateFlow<ChatPanelMode> = _panelMode.asStateFlow()
    // 记录打开工作区前的来源面板（例如从对话详情「工作台」进入），关闭工作区时回到原面板。
    private var workspaceReturnPanel: ChatPanelMode? = null
    val showWebView: StateFlow<Boolean> =
        _panelMode
            .map { mode -> mode == ChatPanelMode.WORKSPACE }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val showConversationDetails: StateFlow<Boolean> =
        _panelMode
            .map { mode -> mode == ChatPanelMode.DETAILS }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _isWorkspacePreparing = MutableStateFlow(false)
    val isWorkspacePreparing: StateFlow<Boolean> = _isWorkspacePreparing.asStateFlow()

    // 添加工作区状态
    val isWorkspaceOpen: StateFlow<Boolean> by lazy {
        combine(currentChatId, chatHistories) { id, histories ->
            histories.find { it.id == id }?.workspace?.isNotBlank() == true
        }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    }

    val showAiComputer: StateFlow<Boolean> =
        _panelMode
            .map { mode -> mode == ChatPanelMode.TERMINAL }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val currentConversationAudit by lazy {
        currentChatId
            .flatMapLatest { chatId ->
                if (chatId == null) {
                    flowOf(null)
                } else {
                    conversationAuditRepository.observeAudit(chatId)
                }
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    }

    // 添加WebView刷新控制流 - 使用Int计数器避免重复刷新问题
    private val _webViewRefreshCounter = MutableStateFlow(0)
    val webViewRefreshCounter: StateFlow<Int> = _webViewRefreshCounter

    // 控制 @ mention 建议面板的可见性
    private val _showMentionSuggestionPanel = MutableStateFlow(false)
    val showMentionSuggestionPanel: StateFlow<Boolean> = _showMentionSuggestionPanel.asStateFlow()

    // 当前 @ mention 的搜索词
    private val _mentionSearchQuery = MutableStateFlow("")
    val mentionSearchQuery: StateFlow<String> = _mentionSearchQuery.asStateFlow()

    private val _mentionSuggestionTriggerChar = MutableStateFlow<Char?>(null)
    val mentionSuggestionTriggerChar: StateFlow<Char?> = _mentionSuggestionTriggerChar.asStateFlow()

    private val _workspaceCommandExecutionState =
        MutableStateFlow<WorkspaceCommandExecutionState?>(null)
    val workspaceCommandExecutionState: StateFlow<WorkspaceCommandExecutionState?> =
        _workspaceCommandExecutionState.asStateFlow()

    // 文件选择相关回调
    private var fileChooserCallback: ((Int, Intent?) -> Unit)? = null

    init {
        // Initialize delegates in correct order to avoid circular references
        initializeDelegates()
        startConversationAuditPaging()
        viewModelScope.launch {
            combine(currentChatId, chatHistories, _panelMode) { id, histories, panel ->
                val chat = histories.find { it.id == id }
                if (panel == ChatPanelMode.WORKSPACE) Triple(id, chat?.workspace, chat?.workspaceEnv) else null
            }.distinctUntilChanged().collectLatest { target ->
                if (target != null) {
                    try {
                        val started = prepareWorkspaceServerForCurrentChat(target.first)
                        if (started && currentChatId.value == target.first) refreshWebView()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        // 面板内部已呈现精准诊断与重试入口，避免重复全局弹窗干扰。
                        AppLogger.w(TAG, "Background workspace server sync skipped: ${error.message}")
                    }
                }
            }
        }

        // Setup additional components
        setupPermissionSystemCollection()
        setupAttachmentDelegateToastCollection()
        viewModelScope.launch {
            currentChatId.collect { activeChatId ->
                synchronized(replyToMessageLock) {
                    _replyToMessage.value = activeChatId?.let { replyToMessageByChatId[it] }
                }
            }
        }

        // 初始化语音服务
        initializeVoiceService()

    }

    private fun initializeDelegates() {
        mainChatCore = chatRuntimeHolder.getCore(ChatRuntimeSlot.MAIN)
        uiStateDelegate = mainChatCore.getUiStateDelegate()
        tokenStatsDelegate = mainChatCore.getTokenStatisticsDelegate()
        apiConfigDelegate = mainChatCore.getApiConfigDelegate()
        attachmentDelegate = mainChatCore.getAttachmentDelegate()
        chatHistoryDelegate = mainChatCore.getChatHistoryDelegate()
        messageProcessingDelegate = mainChatCore.getMessageProcessingDelegate()
        messageCoordinationDelegate = mainChatCore.getMessageCoordinationDelegate()

        enhancedAiService = mainChatCore.getEnhancedAiService()
        mainChatCore.setUiBridge(
                object : ChatServiceUiBridge {
                    override fun updateWebServerForCurrentChat(chatId: String) {
                        this@ChatViewModel.updateWebServerForCurrentChat(chatId)
                    }

                    override fun resetAttachmentPanelState() {
                        this@ChatViewModel.resetAttachmentPanelState()
                    }

                    override fun clearReplyToMessage() {
                        this@ChatViewModel.clearReplyToMessage()
                    }

                    override fun getReplyToMessage(): ChatMessage? = replyToMessage.value
                }
        )
        mainChatCore.setSpeakMessageHandler(::speakMessage)
        mainChatCore.setOnEnhancedAiServiceReady { service ->
            enhancedAiService = service
            setupInputProcessingStateListener(service)
        }

        floatingWindowDelegate =
                FloatingWindowDelegate(
                        context = context,
                        coroutineScope = viewModelScope,
                        inputProcessingState = this.currentChatInputProcessingState
                )
    }

    private fun setupPermissionSystemCollection() {
        viewModelScope.launch {
            toolPermissionSystem.masterSwitchFlow.collect { level ->
                uiStateDelegate.updateMasterPermissionLevel(level)
            }
        }
    }

    private fun setupAttachmentDelegateToastCollection() {
        viewModelScope.launch {
            attachmentDelegate.toastEvent.collect { message -> uiStateDelegate.showToast(message) }
        }
    }

    /** 设置服务相关的流收集逻辑 */
    /**
     * 设置输入处理状态监听
     * 当 EnhancedAIService 初始化或更新时调用
     */
    private fun setupInputProcessingStateListener(service: EnhancedAIService) {
        AppLogger.d(TAG, "EnhancedAIService 已就绪，开始监听输入处理状态")
        inputProcessingStateListenerJob?.cancel()
        // 全局/旧会话实例不属于当前聊天：只允许拥有明确 chatId 的实例写入其归属会话，
        // 避免旧 session 的迟到状态覆盖当前页面的输入状态。
        val serviceChatId = service.ownedChatId
        if (serviceChatId.isNullOrBlank()) {
            AppLogger.d(TAG, "忽略未绑定会话的 EnhancedAIService 输入状态监听")
            return
        }
        inputProcessingStateListenerJob = viewModelScope.launch {
            try {
                service.inputProcessingState.collect { state ->
                    if (!::messageProcessingDelegate.isInitialized) {
                        return@collect
                    }
                    if (messageProcessingDelegate.isChatLoading(serviceChatId) ||
                        messageProcessingDelegate.isLoading.value
                    ) {
                        return@collect
                    }
                    val isSummarizingActive =
                        ::messageCoordinationDelegate.isInitialized &&
                            (messageCoordinationDelegate.isSummarizing.value ||
                                messageCoordinationDelegate.isSendTriggeredSummarizing.value)
                    if (state is InputProcessingState.Completed && isSummarizingActive) {
                        val targetChatId =
                            if (messageCoordinationDelegate.isSummarizing.value) {
                                messageCoordinationDelegate.summarizingChatId.value
                            } else {
                                messageCoordinationDelegate.sendTriggeredSummarizingChatId.value
                            }

                        if (targetChatId != null) {
                            messageProcessingDelegate.setInputProcessingStateForChat(
                                targetChatId,
                                InputProcessingState.Summarizing(context.getString(R.string.chat_summarizing_memory))
                            )
                        }
                    } else if (
                        state is InputProcessingState.Idle ||
                            state is InputProcessingState.Completed ||
                            state is InputProcessingState.Error ||
                            (state is InputProcessingState.Summarizing && isSummarizingActive)
                    ) {
                        // 空闲对话绝不允许被迟到的流式/工具中间态重新锁死为处理中，否则停止按钮失效且新消息被永久排队。
                        messageProcessingDelegate.setInputProcessingStateForChat(serviceChatId, state)
                    }
                }
            } catch (e: CancellationException) {
                AppLogger.d(TAG, "输入处理状态监听已取消")
            } catch (e: Exception) {
                AppLogger.e(TAG, "输入处理状态收集出错: ${e.message}", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_input_processing_collect_failed, e.message ?: ""))
            }
        }
    }

    // API配置相关方法
    fun updateApiKey(key: String) = apiConfigDelegate.updateApiKey(key)

    fun updateApiEndpoint(endpoint: String) = apiConfigDelegate.updateApiEndpoint(endpoint)

    fun updateModelName(modelName: String) = apiConfigDelegate.updateModelName(modelName)

    fun updateApiProviderType(providerType: ApiProviderType) = apiConfigDelegate.updateApiProviderType(providerType)
    fun saveApiSettings() = apiConfigDelegate.saveApiSettings()
    fun useDefaultConfig() {
        if (apiConfigDelegate.useDefaultConfig()) {
            uiStateDelegate.showToast(context.getString(R.string.chat_use_default_config_continue))
        } else {
            // 修改：使用错误弹窗而不是Toast显示配置错误
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_default_config_incomplete))
        }
    }
    fun toggleFeature(featureKey: String) {
        apiConfigDelegate.toggleFeature(featureKey)
    }

    // 切换思考模式的方法现在委托给ApiConfigDelegate
    fun toggleThinkingMode() {
        apiConfigDelegate.toggleThinkingMode()
    }

    fun updateThinkingQualityLevel(level: Int) {
        apiConfigDelegate.updateThinkingQualityLevel(level)
    }

    // 切换记忆自动更新的方法现在委托给ApiConfigDelegate
    fun toggleMemoryAutoUpdate() {
        apiConfigDelegate.toggleMemoryAutoUpdate()
    }

    // 更新上下文长度
    fun updateContextLength(length: Float) {
        apiConfigDelegate.updateContextLength(length)
    }

    fun updateMaxContextLength(length: Float) {
        apiConfigDelegate.updateMaxContextLength(length)
    }


    fun updateSummaryTokenThreshold(threshold: Float) {
        apiConfigDelegate.updateSummaryTokenThreshold(threshold)
    }

    fun toggleEnableSummary() {
        apiConfigDelegate.toggleEnableSummary()
    }

    fun toggleEnableSummaryByMessageCount() {
        apiConfigDelegate.toggleEnableSummaryByMessageCount()
    }

    fun updateSummaryMessageCountThreshold(threshold: Int) {
        apiConfigDelegate.updateSummaryMessageCountThreshold(threshold)
    }

    fun toggleTools() {
        apiConfigDelegate.toggleTools()
    }

    fun saveToolPromptVisibility(toolName: String, isVisible: Boolean) {
        apiConfigDelegate.saveToolPromptVisibility(toolName, isVisible)
    }

    fun saveToolPromptVisibilityMap(visibilityMap: Map<String, Boolean>) {
        apiConfigDelegate.saveToolPromptVisibilityMap(visibilityMap)
    }

    val toolPromptOrder: StateFlow<List<String>> by lazy { apiConfigDelegate.toolPromptOrder }

    fun saveToolPromptOrder(order: List<String>) {
        apiConfigDelegate.saveToolPromptOrder(order)
    }

    fun toggleDisableStreamOutput() {
        apiConfigDelegate.toggleDisableStreamOutput()
    }

    fun toggleDisableUserPreferenceDescription() {
        apiConfigDelegate.toggleDisableUserPreferenceDescription()
    }

    // 聊天历史相关方法
    fun createNewChat(characterCardName: String? = null, characterGroupId: String? = null) {
        chatHistoryDelegate.createNewChat(characterCardName = characterCardName, characterGroupId = characterGroupId)
    }

    fun createNewChatWithDraft(draft: String) {
        val trimmedDraft = draft.trim()
        if (trimmedDraft.isBlank()) return
        launchDraftChat(trimmedDraft, request = null)
    }

    /** CHAT-11：直接获取新建对话真实 ID 后定向写入草稿并 compare-and-clear 原请求，避免盲等任意新 ID 导致错投。 */
    fun createNewChatWithDraft(request: com.kiyori.app.ai.PendingChatDraftRequest) {
        val trimmedDraft = request.text.trim()
        if (trimmedDraft.isBlank()) {
            draftPort.clearPendingDraftIfMatches(request.requestId)
            return
        }

        launchDraftChat(
            trimmedDraft,
            com.kiyori.capability.chat.DraftInput(
                requestId = request.requestId,
                source = request.source,
                text = request.text,
            ),
        )
    }

    internal fun createExecutionBranch(
        sourceId: String, choice: com.kiyori.platform.engines.DefaultEnginePreference, draft: String,
    ) {
        viewModelScope.launch {
            if (currentChatId.value != sourceId || draft.length > 12000) return@launch
            try {
                val previousEngineLabel = withContext(Dispatchers.IO) {
                    val existing = com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context)
                        .bindingRepository.getResolvedBinding(sourceId)?.entity?.engineId
                        ?: com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context)
                            .localLinkStore.choice(sourceId)?.engineId
                    com.kiyori.capability.engines.RuntimeProfiles.forEngineId(existing).shortBadgeLabel
                }
                val id = chatHistoryDelegate.createNewChatAndReturnId(
                    branchChoice = choice.copy(parentChatId = sourceId, revision = 0,
                        hostGrantId = null, imageConfigId = null, tools = emptySet()),
                )
                if (choice.engineId == com.kiyori.capability.engines.EngineId.KIYORI.value &&
                    choice.fundingKind == "existing_config" &&
                    !choice.configId.isNullOrBlank()
                ) {
                    withContext(Dispatchers.IO) {
                        com.ai.assistance.operit.data.preferences.FunctionalConfigManager(context).setConfigForFunction(
                            com.ai.assistance.operit.data.model.FunctionType.CHAT,
                            choice.configId,
                            choice.modelIndex,
                        )
                    }
                    EnhancedAIService.refreshServiceForFunction(
                        context,
                        com.ai.assistance.operit.data.model.FunctionType.CHAT,
                    )
                }
                if (draft.isNotBlank()) {
                    messageProcessingDelegate.setDraftForChat(id, TextFieldValue(draft, TextRange(draft.length)))
                }
                val targetLabel = com.kiyori.capability.engines.RuntimeProfiles.forEngineId(choice.engineId).shortBadgeLabel
                uiStateDelegate.showToast("已新建 $targetLabel 对话，原 $previousEngineLabel 对话已保留")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                uiStateDelegate.showToast(context.getString(R.string.chat_cannot_create_new))
            }
        }
    }

    private fun launchDraftChat(trimmedDraft: String, request: com.kiyori.capability.chat.DraftInput?) {
        viewModelScope.launch {
            if (request != null && !draftPort.claim(request)) return@launch
            try {
                showChatHistorySelector(false)
                val createdChatId = chatHistoryDelegate.createNewChatAndReturnId()
                if (createdChatId.isBlank()) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_cannot_create_new))
                    return@launch
                }
                messageProcessingDelegate.setDraftForChat(
                    createdChatId,
                    TextFieldValue(
                        text = trimmedDraft,
                        selection = TextRange(trimmedDraft.length)
                    )
                )
                if (request != null) draftPort.clearPendingDraftIfMatches(request.requestId)
                if (chatHistoryDelegate.currentChatId.value != createdChatId) {
                    uiStateDelegate.showToast("已为该内容创建新对话并保留草稿")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e(TAG, "createNewChatWithDraft failed", error)
                uiStateDelegate.showToast(context.getString(R.string.chat_cannot_create_new))
            } finally {
                if (request != null) draftPort.release(request.requestId)
            }
        }
    }

    fun switchChat(chatId: String) {
        viewModelScope.launch {
            try {
                if (!switchChatAwait(chatId)) uiStateDelegate.showToast(context.getString(R.string.chat_selection_failed))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AppLogger.e(TAG, "Chat selection failed: ${failure.javaClass.simpleName}")
                uiStateDelegate.showToast(context.getString(R.string.chat_selection_failed))
            }
        }
    }

    suspend fun switchChatAwait(chatId: String): Boolean {
        if (!chatHistoryDelegate.switchChatAwait(chatId)) return false
        // 浮窗已有实际选择观察器；不能在持久化之前再发一次请求目标同步。
        if (_autoSwitchCharacterCard.value && currentChatId.value == chatId) {
            autoSwitchCharacterTargetForChat(chatId)
        }
        return currentChatId.value == chatId
    }

    fun loadOlderMessagesForCurrentChat() {
        viewModelScope.launch {
            chatHistoryDelegate.loadOlderMessagesForCurrentChat()
        }
    }

    fun retryChatWindowLoad(failure: com.kiyori.platform.services.core.ChatWindowLoadFailure) {
        viewModelScope.launch { chatHistoryDelegate.retryChatWindowLoad(failure) }
    }

    fun dismissChatWindowLoadFailure(failure: com.kiyori.platform.services.core.ChatWindowLoadFailure) {
        chatHistoryDelegate.dismissChatWindowLoadFailure(failure)
    }

    fun loadNewerMessagesForCurrentChat() {
        viewModelScope.launch {
            chatHistoryDelegate.loadNewerMessagesForCurrentChat()
        }
    }

    fun showLatestMessagesForCurrentChat() {
        viewModelScope.launch {
            chatHistoryDelegate.showLatestMessagesForCurrentChat()
        }
    }

    suspend fun loadChatMessageLocatorPreviews(
        chatId: String,
        query: String = "",
    ): List<ChatMessageLocatorPreview> =
        chatHistoryDelegate.loadChatMessageLocatorPreviews(chatId, query)

    suspend fun revealMessageForCurrentChat(targetTimestamp: Long): Boolean =
        chatHistoryDelegate.revealMessageForCurrentChat(targetTimestamp)

    fun deleteChatHistory(chatId: String) {
        viewModelScope.launch {
            try {
                if (!deleteChatHistoryAwait(chatId)) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_delete_not_permitted))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AppLogger.e(TAG, "Chat deletion failed: ${failure.javaClass.simpleName}")
                uiStateDelegate.showToast(context.getString(
                    if (failure is com.kiyori.data.repository.ChatDeletionCleanupException)
                        R.string.chat_delete_cleanup_failed else R.string.chat_delete_failed
                ))
            }
        }
    }

    suspend fun deleteChatHistoryAwait(chatId: String): Boolean = viewModelScope.async {
        try {
            val deleted = chatHistoryDelegate.deleteChatHistoryAwait(chatId)
            if (deleted) pendingMessageQueueStore.removeChat(chatId)
            deleted
        } catch (partial: com.kiyori.data.repository.ChatDeletionCleanupException) {
            pendingMessageQueueStore.removeChat(chatId)
            throw partial
        }
    }.await()

    suspend fun archiveChatAwait(chatId: String, archived: Boolean): Boolean = viewModelScope.async {
        val manager = com.kiyori.data.repository.ChatHistoryManager.getInstance(context)
        val wasCurrent = currentChatId.value == chatId
        manager.updateChatArchived(chatId, archived)
        if (archived && wasCurrent) {
            val nextActive = chatHistories.value.firstOrNull {
                it.id != chatId && !it.archived && !it.isSubagent
            }
            if (nextActive != null) {
                switchChatAwait(nextActive.id)
            } else {
                createNewChat()
            }
        }
        true
    }.await()

    suspend fun clearArchivedChatsAwait(): Pair<Int, Int> = viewModelScope.async {
        val archivedAll = chatHistories.value.filter { it.archived && !it.isSubagent }
        val lockedCount = archivedAll.count { it.locked }
        var deletedCount = 0
        for (chat in archivedAll) {
            if (chat.locked) continue
            runCatching {
                if (deleteChatHistoryAwait(chat.id)) {
                    deletedCount++
                }
            }
        }
        deletedCount to lockedCount
    }.await()

    suspend fun setChatPlanModeAwait(chatId: String, enabled: Boolean): Boolean = viewModelScope.async {
        com.kiyori.runtime.extensions.plugins.planmode.NativePlanModePlugin
            .setPlanModeEnabled(context, chatId, enabled)
    }.await()

    fun clearCurrentChat() {
        chatHistoryDelegate.clearCurrentChat { deleted ->
            if (deleted) {
                uiStateDelegate.showToast(context.getString(R.string.chat_cleared))
            } else {
                uiStateDelegate.showToast(context.getString(R.string.chat_locked_cannot_delete))
            }
        }
    }
    fun toggleChatHistorySelector() = chatHistoryDelegate.toggleChatHistorySelector()
    fun showChatHistorySelector(show: Boolean) {
        chatHistoryDelegate.showChatHistorySelector(show)
    }

    fun switchActiveCharacterTarget(target: CharacterSelectorTarget) {
        viewModelScope.launch {
            when (target) {
                is CharacterSelectorTarget.CharacterCardTarget -> {
                    activePromptManager.setActivePrompt(ActivePrompt.CharacterCard(target.id))
                }
                is CharacterSelectorTarget.CharacterGroupTarget -> {
                    activePromptManager.setActivePrompt(ActivePrompt.CharacterGroup(target.id))
                }
            }

            if (_autoSwitchChatOnCharacterSelect.value) {
                autoSwitchChatForCharacterTarget(target)
            }
        }
    }

    private suspend fun autoSwitchCharacterTargetForChat(chatId: String) {
        val targetHistory = chatHistories.value.firstOrNull { it.id == chatId } ?: return
        try {
            activePromptManager.activateForChatBinding(
                characterCardName = targetHistory.characterCardName,
                characterGroupId = targetHistory.characterGroupId,
                stillValid = { currentChatId.value == chatId },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.w(TAG, "Auto switch character target failed", error)
        }
    }

    private suspend fun autoSwitchChatForCharacterTarget(target: CharacterSelectorTarget) {
        try {
            when (target) {
                is CharacterSelectorTarget.CharacterCardTarget -> {
                    val targetCard = characterCardManager.getCharacterCard(target.id)
                    val latestChat = findLatestChatForCharacterCard(targetCard)
                    if (latestChat != null) {
                        switchChat(latestChat.id)
                    } else {
                        chatHistoryDelegate.createNewChat(characterCardId = target.id)
                    }
                }
                is CharacterSelectorTarget.CharacterGroupTarget -> {
                    val targetGroupId = target.id.trim()
                    val latestChat =
                        chatHistories.value
                            .asSequence()
                            .filter { history ->
                                history.characterGroupId?.trim() == targetGroupId
                            }
                            .maxByOrNull { it.updatedAt }
                    if (latestChat != null) {
                        switchChat(latestChat.id)
                    } else {
                        chatHistoryDelegate.createNewChat(characterGroupId = targetGroupId)
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.w(TAG, "Auto switch chat for character target failed", error)
        }
    }

    private fun findLatestChatForCharacterCard(targetCard: com.ai.assistance.operit.data.model.CharacterCard): ChatHistory? {
        val targetCardName = targetCard.name.trim()
        return chatHistories.value
            .asSequence()
            .filter { history ->
                val historyGroupId = history.characterGroupId?.trim()?.takeIf { it.isNotBlank() }
                if (!historyGroupId.isNullOrBlank()) {
                    return@filter false
                }
                val historyCardName = history.characterCardName?.trim()?.takeIf { it.isNotBlank() }
                if (targetCard.isDefault) {
                    historyCardName == null || historyCardName == targetCardName
                } else {
                    historyCardName == targetCardName
                }
            }
            .maxByOrNull { it.updatedAt }
    }

    /** 创建对话分支 */
    fun createBranch(upToMessageTimestamp: Long? = null) {
        val sourceChatId = chatHistoryDelegate.currentChatId.value
        if (sourceChatId == null) {
            uiStateDelegate.showToast(context.getString(R.string.chat_no_active_conversation))
            return
        }
        viewModelScope.launch {
            try {
                val created =
                    chatHistoryDelegate.createBranchAwait(
                        upToMessageTimestamp = upToMessageTimestamp,
                        sourceChatIdOverride = sourceChatId,
                    )
                if (created) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_branch_created))
                } else {
                    uiStateDelegate.showToast(context.getString(R.string.chat_no_active_conversation))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "创建对话分支失败", e)
                uiStateDelegate.showToast(
                    context.getString(R.string.chat_branch_create_failed, e.message ?: "")
                )
            }
        }
    }

    /** 插入总结 */
    fun insertSummary(message: ChatMessage) {
        performInsertSummary(message)
    }

    private fun performInsertSummary(message: ChatMessage) {
        // 先冻结目标 chatId，确保异常与取消收尾永远只清理原会话状态，绝不覆盖用户已切换到的新会话。
        val targetChatId = chatHistoryDelegate.currentChatId.value
        if (targetChatId == null) {
            uiStateDelegate.showToast(context.getString(R.string.chat_no_active_conversation))
            return
        }
        if (message.sender != "user" && message.sender != "ai") {
            uiStateDelegate.showToast(context.getString(R.string.chat_no_messages_to_summarize))
            return
        }
        viewModelScope.launch {
            var markedSummarizing = false
            try {
                // 设置输入处理状态（按 targetChatId 隔离）
                messageProcessingDelegate.setInputProcessingStateForChat(
                    targetChatId,
                    InputProcessingState.Summarizing(context.getString(R.string.chat_summarizing_generating))
                )
                markedSummarizing = true

                // 显示生成中提示
                uiStateDelegate.showToast(context.getString(R.string.chat_summarizing_generating))

                // 检查是否是群聊
                val currentChat = chatHistoryDelegate.chatHistories.value.firstOrNull { it.id == targetChatId }
                val isGroupChat = currentChat?.characterGroupId != null
                val summarized =
                    messageCoordinationDelegate.summarizeConversationSlice(
                        chatId = targetChatId,
                        boundaryMessage = message,
                        isGroupChat = isGroupChat,
                    )
                if (summarized) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_summary_inserted))
                } else {
                    uiStateDelegate.showToast(context.getString(R.string.chat_summary_generation_failed))
                }

                // 仅在仍处于 Summarizing 态时复位为 Idle，避免覆盖同会话后续新回合状态
                if (messageProcessingDelegate.getInputProcessingStateForChat(targetChatId) is InputProcessingState.Summarizing) {
                    messageProcessingDelegate.setInputProcessingStateForChat(targetChatId, InputProcessingState.Idle)
                }
            } catch (e: CancellationException) {
                AppLogger.d(TAG, "插入总结已取消: $targetChatId")
                if (markedSummarizing &&
                    messageProcessingDelegate.getInputProcessingStateForChat(targetChatId) is InputProcessingState.Summarizing
                ) {
                    messageProcessingDelegate.setInputProcessingStateForChat(
                        targetChatId,
                        InputProcessingState.Idle
                    )
                }
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "插入总结时发生错误: $targetChatId", e)
                uiStateDelegate.showToast(context.getString(R.string.chat_insert_summary_failed, e.message ?: ""))
                if (markedSummarizing &&
                    messageProcessingDelegate.getInputProcessingStateForChat(targetChatId) is InputProcessingState.Summarizing
                ) {
                    messageProcessingDelegate.setInputProcessingStateForChat(targetChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    /** 删除单条消息 */
    fun deleteMessage(index: Int) {
        AppLogger.d(TAG, "准备删除消息，索引: $index")
        val chatIdSnapshot = chatHistoryDelegate.currentChatId.value
        val historySnapshot = chatHistoryDelegate.chatHistory.value
        val timestampSnapshot = historySnapshot.getOrNull(index)?.timestamp
        if (chatIdSnapshot != null && timestampSnapshot != null) {
            chatHistoryDelegate.deleteMessageByTimestamp(chatIdSnapshot, timestampSnapshot)
        } else {
            chatHistoryDelegate.deleteMessage(index)
        }
    }

    /** 从指定索引删除后续所有消息 */
    fun deleteMessagesFrom(index: Int) {
        viewModelScope.launch {
            AppLogger.d(TAG, "准备从索引 $index 开始删除后续消息")
            chatHistoryDelegate.deleteMessagesFrom(index)
        }
    }

    /** 批量删除消息 */
    fun deleteMessagesByIdentity(chatId: String, timestamps: Set<Long>) {
        if (chatId.isBlank() || timestamps.isEmpty()) return
        viewModelScope.launch {
            chatHistoryDelegate.deleteMessagesByTimestamps(chatId, timestamps.toList())
        }
    }

    /** 兼容索引入口，在启动异步任务前固定目标。 */
    fun deleteMessages(indices: Set<Int>) {
        val chatId = currentChatId.value ?: return
        val history = chatHistory.value
        val timestamps = indices.mapNotNull { history.getOrNull(it)?.timestamp }.toSet()
        if (timestamps.size != indices.size) {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_invalid_message_index))
            return
        }
        deleteMessagesByIdentity(chatId, timestamps)
    }

    fun setMessageFavorite(timestamp: Long, isFavorite: Boolean, chatId: String? = null) {
        val frozenChatId = chatId ?: chatHistoryDelegate.currentChatId.value ?: return
        chatHistoryDelegate.setMessageFavorite(
            timestamp = timestamp,
            isFavorite = isFavorite,
            chatIdOverride = frozenChatId,
        )
    }

    /** 分享消息为图片 */
    fun shareMessages(
        context: Context,
        selectedMessages: List<ChatMessage>,
        userMessageColor: Color,
        aiMessageColor: Color,
        userTextColor: Color,
        aiTextColor: Color,
        systemMessageColor: Color,
        systemTextColor: Color,
        thinkingBackgroundColor: Color,
        thinkingTextColor: Color,
        chatStyle: ChatStyle,
        cursorUserBubbleLiquidGlass: Boolean = false,
        cursorUserBubbleWaterGlass: Boolean = false,
        bubbleUserBubbleLiquidGlass: Boolean = false,
        bubbleUserBubbleWaterGlass: Boolean = false,
        bubbleAiBubbleLiquidGlass: Boolean = false,
        bubbleAiBubbleWaterGlass: Boolean = false,
        initialThinkingExpanded: Boolean = false,
        expandThinkToolsGroups: Boolean = false,
        includeBackground: Boolean = true,
        borderWidthDp: Float = 1.5f,
        forceShowThinkingProcess: Boolean = false,
        onSuccess: (Uri) -> Unit,
        onError: (String) -> Unit
    ): Job {
        val messageSnapshot = selectedMessages.toList()
        return viewModelScope.launch {
            try {
                AppLogger.d(TAG, "准备生成图片，选中消息数量: ${messageSnapshot.size}")
                
                // 生成图片（内部会自动处理线程切换）
                val imageFile = MessageImageGenerator
                    .generateMessageImage(
                        context = context,
                        messages = messageSnapshot,
                        userMessageColor = userMessageColor,
                        aiMessageColor = aiMessageColor,
                        userTextColor = userTextColor,
                        aiTextColor = aiTextColor,
                        systemMessageColor = systemMessageColor,
                        systemTextColor = systemTextColor,
                        thinkingBackgroundColor = thinkingBackgroundColor,
                        thinkingTextColor = thinkingTextColor,
                        chatStyle = chatStyle,
                        cursorUserBubbleLiquidGlass = cursorUserBubbleLiquidGlass,
                        cursorUserBubbleWaterGlass = cursorUserBubbleWaterGlass,
                        bubbleUserBubbleLiquidGlass = bubbleUserBubbleLiquidGlass,
                        bubbleUserBubbleWaterGlass = bubbleUserBubbleWaterGlass,
                        bubbleAiBubbleLiquidGlass = bubbleAiBubbleLiquidGlass,
                        bubbleAiBubbleWaterGlass = bubbleAiBubbleWaterGlass,
                        initialThinkingExpanded = initialThinkingExpanded,
                        expandThinkToolsGroups = expandThinkToolsGroups,
                        includeBackground = includeBackground,
                        borderWidthDp = borderWidthDp,
                        forceShowThinkingProcess = forceShowThinkingProcess
                    )
                
                AppLogger.d(TAG, "图片文件生成成功: ${imageFile.absolutePath}, 大小: ${imageFile.length()} bytes")
                
                // 使用 FileProvider 获取 Uri
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    imageFile
                )
                
                AppLogger.d(TAG, "Uri 获取成功: $uri")
                
                currentCoroutineContext().ensureActive()
                onSuccess(uri)
                
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "生成分享图片失败", e)
                onError(context.getString(R.string.chat_generate_share_image_failed, e.message ?: ""))
            }
        }
    }

    fun saveCurrentChat() {
        viewModelScope.launch {
            val (inputTokens, outputTokens) = tokenStatsDelegate.getCumulativeTokenCounts()
            val currentWindowSize = tokenStatsDelegate.getLastCurrentWindowSize()
            chatHistoryDelegate.saveCurrentChat(
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                actualContextWindowSize = currentWindowSize,
                providerUsage = tokenStatsDelegate.getCumulativeProviderUsage(),
            )
        }
    }

    // 添加消息编辑方法
    fun updateMessage(index: Int, editedMessage: ChatMessage) {
        val operationChatId = currentChatId.value ?: return
        viewModelScope.launch {
            try {
                if (isLoading.value) {
                    uiStateDelegate.showErrorMessage(
                        context.getString(R.string.chat_regenerate_busy)
                    )
                    return@launch
                }
                val currentHistory = chatHistoryDelegate.chatHistory.value
                if (currentChatId.value != operationChatId || currentHistory.none { it.timestamp == editedMessage.timestamp }) {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_invalid_message_index))
                    return@launch
                }

                reviseMessageProjection(editedMessage)

                // 显示成功提示
                uiStateDelegate.showToast(context.getString(R.string.chat_message_updated))
            } catch (e: Exception) {
                AppLogger.e(TAG, "更新消息失败", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_update_message_failed, e.message ?: ""))
            }
        }
    }

    suspend fun reviseConversationAuditMessage(chatId: String, original: ChatMessage, content: String): Boolean {
        return try {
            check(currentChatId.value == chatId) { context.getString(R.string.chat_draft_changed_before_send) }
            check(!isLoading.value) { context.getString(R.string.chat_regenerate_busy) }
            chatHistoryDelegate.reviseMessage(original.copy(content = content), chatId, original.content)
            if (currentChatId.value == chatId) {
                messageCoordinationDelegate.refreshStableContextWindow(chatId = chatId)
                uiStateDelegate.showToast(context.getString(R.string.chat_message_updated))
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "从对话详情修订消息失败", e)
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_update_message_failed, e.message.orEmpty()))
            false
        }
    }

    private suspend fun reviseMessageProjection(editedMessage: ChatMessage) {
        chatHistoryDelegate.reviseMessage(editedMessage)
        messageCoordinationDelegate.refreshStableContextWindow(chatId = currentChatId.value)
    }

    fun regenerateSingleAiMessage(index: Int) {
        val operationChatId = chatHistoryDelegate.currentChatId.value
        val targetTimestamp = chatHistoryDelegate.chatHistory.value.getOrNull(index)?.timestamp
        viewModelScope.launch {
            try {
                messageCoordinationDelegate.regenerateSingleAiMessage(
                    index = index,
                    expectedChatId = operationChatId,
                    expectedTimestamp = targetTimestamp,
                )
            } catch (e: CancellationException) {
                AppLogger.d(TAG, "单条重新生成已取消")
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "单条重新生成失败", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_regenerate_single_failed, e.message ?: ""),
                )
            }
        }
    }

    fun switchMessageVariant(index: Int, targetVariantIndex: Int) {
        val operationChatId = chatHistoryDelegate.currentChatId.value
        if (operationChatId == null) {
            uiStateDelegate.showToast(context.getString(R.string.chat_no_active_conversation))
            return
        }
        // 生成、总结或回退进行中禁止切版，避免切版触发破坏性历史变更钩子静默取消正在生成的新回答。
        if (messageProcessingDelegate.isChatLoading(operationChatId) || workspaceRewindJob?.isActive == true) {
            uiStateDelegate.showToast(context.getString(R.string.chat_regenerate_busy))
            return
        }
        val targetMessage = chatHistoryDelegate.chatHistory.value.getOrNull(index)
        if (targetMessage == null) {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_invalid_message_index))
            return
        }
        if (targetMessage.sender != "ai") {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_only_ai_message_allowed))
            return
        }
        viewModelScope.launch {
            try {
                if (messageProcessingDelegate.isChatLoading(operationChatId)) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_regenerate_busy))
                    return@launch
                }
                chatHistoryDelegate.selectMessageVariant(
                    timestamp = targetMessage.timestamp,
                    selectedVariantIndex = targetVariantIndex,
                    chatIdOverride = operationChatId,
                )
                messageCoordinationDelegate.refreshStableContextWindow(chatId = operationChatId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "切换回答版本失败", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_switch_variant_failed, e.message ?: ""),
                )
            }
        }
    }

    fun deleteCurrentMessageVariant(index: Int) {
        val operationChatId = chatHistoryDelegate.currentChatId.value
        if (operationChatId == null) {
            uiStateDelegate.showToast(context.getString(R.string.chat_no_active_conversation))
            return
        }
        if (messageProcessingDelegate.isChatLoading(operationChatId) || workspaceRewindJob?.isActive == true) {
            uiStateDelegate.showToast(context.getString(R.string.chat_regenerate_busy))
            return
        }
        val targetMessage = chatHistoryDelegate.chatHistory.value.getOrNull(index)
        if (targetMessage == null) {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_invalid_message_index))
            return
        }
        if (targetMessage.sender != "ai") {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_only_ai_message_allowed))
            return
        }
        if (targetMessage.variantCount <= 1) {
            uiStateDelegate.showErrorMessage(
                context.getString(R.string.chat_delete_single_variant_unavailable),
            )
            return
        }
        viewModelScope.launch {
            try {
                if (messageProcessingDelegate.isChatLoading(operationChatId)) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_regenerate_busy))
                    return@launch
                }
                chatHistoryDelegate.deleteMessageVariant(
                    timestamp = targetMessage.timestamp,
                    variantIndex = targetMessage.selectedVariantIndex,
                    chatIdOverride = operationChatId,
                )
                messageCoordinationDelegate.refreshStableContextWindow(chatId = operationChatId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "删除当前消息候选失败", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_delete_single_variant_failed, e.message ?: ""),
                )
            }
        }
    }

    /**
     * 回档到指定消息并重新发送
     * @param index 要回档到的消息索引
     * @param editedContent 编辑后的消息内容（如果有）
     */
    private var workspaceRewindJob: Job? = null
    private val _workspaceRewindState = MutableStateFlow<WorkspaceRewindState>(WorkspaceRewindState.Idle)
    val workspaceRewindState: StateFlow<WorkspaceRewindState> = _workspaceRewindState.asStateFlow()

    private suspend fun resolveRewindTimestamp(chatId: String, targetTimestamp: Long): Long {
        // 显示窗口可能分页或从定位器跳转，不能把窗口首条误认为全历史首条。
        return checkNotNull(chatHistoryDelegate.getMessagePredecessorTimestamp(chatId, targetTimestamp)) {
            context.getString(R.string.chat_invalid_message_index)
        }
    }

    private suspend fun truncateForWorkspaceRewind(chatId: String, targetTimestamp: Long): Boolean {
        val chat = chatHistories.value.find { it.id == chatId }
        val path = chat?.workspace
        val environment = chat?.workspaceEnv
        val editor = path?.takeIf { it.isNotBlank() }?.let { workspaceEditorState(it, environment) }
        check(editor == null || (!editor.isRestoring && editor.unsavedFiles.isEmpty() && editor.savingFiles.isEmpty())) {
            context.getString(R.string.workspace_rewind_save_first)
        }
        val truncate: suspend () -> Boolean = {
            var cleanup: suspend () -> Unit = {}
            chatHistoryDelegate.truncateChatHistory(
                targetTimestamp,
                chatId,
                afterTruncate = {
                    try {
                        cleanup()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        throw IllegalStateException(context.getString(R.string.workspace_rewind_cleanup_failed), error)
                    }
                },
            ) {
                // 在历史锁内重新定位边界，确认页面预览后目标未被删除或改绑。
                val rewindTimestamp = resolveRewindTimestamp(chatId, targetTimestamp)
                val latestChat = chatHistories.value.find { it.id == chatId }
                check(latestChat?.workspace == path && latestChat?.workspaceEnv == environment) {
                    context.getString(R.string.chat_draft_changed_before_send)
                }
                if (!path.isNullOrBlank()) {
                    cleanup = WorkspaceBackupManager.getInstance(context)
                        .prepareRewind(path, rewindTimestamp, environment, chatId)
                }
            }
        }
        return if (editor == null) truncate() else editor.withRewind(truncate)
    }

    fun rewindAndResendMessage(index: Int, editedContent: String) {
        if (workspaceRewindJob?.isActive == true) return
        val operationChatId = currentChatId.value ?: return
        val operationHistory = chatHistory.value.toList()
        _workspaceRewindState.value = WorkspaceRewindState.Idle
        workspaceRewindJob = viewModelScope.launch {
            var historyChanged = false
            try {
                // 获取当前聊天历史
                check(currentChatId.value == operationChatId) { context.getString(R.string.chat_draft_changed_before_send) }
                val currentHistory = operationHistory

                // 确保索引有效
                if (index < 0 || index >= currentHistory.size) {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_invalid_message_index))
                    return@launch
                }

                // 获取目标消息
                val targetMessage = currentHistory[index]

                // 检查目标消息是否是用户消息
                if (targetMessage.sender != "user") {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_only_user_message_allowed))
                    return@launch
                }
                _workspaceRewindState.value = WorkspaceRewindState.Running(operationChatId, targetMessage.timestamp, true)

                val timestampOfFirstDeletedMessage = currentHistory[index].timestamp
                check(truncateForWorkspaceRewind(operationChatId, timestampOfFirstDeletedMessage)) {
                    context.getString(R.string.chat_draft_changed_before_send)
                }
                historyChanged = true
                check(currentChatId.value == operationChatId) {
                    context.getString(R.string.chat_draft_changed_before_send)
                }

                // 使用修改后的消息内容来发送
                messageProcessingDelegate.updateUserMessage(editedContent)
                sendUserMessage()
                _workspaceRewindState.value = WorkspaceRewindState.Unknown(operationChatId, timestampOfFirstDeletedMessage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "回档并重新发送消息失败", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_rewind_failed, e.message ?: ""))
                _workspaceRewindState.value = WorkspaceRewindState.Failed(operationChatId, operationHistory.getOrNull(index)?.timestamp ?: 0L, true, historyChanged)
            }
        }
    }

    suspend fun previewWorkspaceChangesForMessage(targetTimestamp: Long): List<WorkspaceBackupManager.WorkspaceFileChange> {
        val chatId = currentChatId.value ?: error(context.getString(R.string.chat_invalid_message_index))
        val currentChat = chatHistories.value.find { it.id == chatId }
        val workspacePath = currentChat?.workspace
        val workspaceEnv = currentChat?.workspaceEnv
        val rewindTimestamp = resolveRewindTimestamp(chatId, targetTimestamp)
        if (workspacePath.isNullOrBlank()) return emptyList()
        return withContext(Dispatchers.IO) {
            WorkspaceBackupManager.getInstance(context)
                .previewChangesForRewind(workspacePath, workspaceEnv, rewindTimestamp, chatId)
        }
    }

    fun rollbackToMessage(index: Int) {
        if (workspaceRewindJob?.isActive == true) return
        val operationChatId = currentChatId.value ?: return
        val operationHistory = chatHistory.value.toList()
        _workspaceRewindState.value = WorkspaceRewindState.Idle
        workspaceRewindJob = viewModelScope.launch {
            var historyChanged = false
            try {
                check(currentChatId.value == operationChatId) { context.getString(R.string.chat_draft_changed_before_send) }
                val currentHistory = operationHistory

                if (index < 0 || index >= currentHistory.size) {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_invalid_message_index))
                    return@launch
                }

                val targetMessage = currentHistory[index]

                // 目前UI只允许对用户消息执行回滚，这里再做一次保护
                if (targetMessage.sender != "user") {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_only_user_message_allowed))
                    return@launch
                }
                _workspaceRewindState.value = WorkspaceRewindState.Running(operationChatId, targetMessage.timestamp, false)

                // 删除目标消息及其之后的所有消息
                val timestampOfFirstDeletedMessage = currentHistory[index].timestamp
                check(truncateForWorkspaceRewind(operationChatId, timestampOfFirstDeletedMessage)) {
                    context.getString(R.string.chat_draft_changed_before_send)
                }
                historyChanged = true
                check(currentChatId.value == operationChatId) {
                    context.getString(R.string.chat_draft_changed_before_send)
                }

                val plainText = AvatarEmotionManager.stripXmlLikeTags(targetMessage.content)
                updateUserMessage(TextFieldValue(plainText))

                uiStateDelegate.showToast(context.getString(R.string.chat_rolled_back_message_in_input))
                _workspaceRewindState.value = WorkspaceRewindState.Succeeded(operationChatId, timestampOfFirstDeletedMessage, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "回滚到指定消息失败", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_rollback_failed, e.message ?: ""))
                _workspaceRewindState.value = WorkspaceRewindState.Failed(operationChatId, operationHistory.getOrNull(index)?.timestamp ?: 0L, false, historyChanged)
            }
        }
    }

    // 消息处理相关方法
    fun updateUserMessage(value: TextFieldValue) {
        val normalization = normalizeMentionDeletion(userMessage.value, value)
        val normalizedValue = normalization.value
        val removedMentionToken = normalization.removedMentionToken

        if (
            !removedMentionToken.isNullOrBlank() &&
                !containsMentionToken(normalizedValue.text, removedMentionToken)
        ) {
            attachmentDelegate.removePackageAttachment(removedMentionToken)
            attachmentDelegate.removeWorkspaceMentionAttachment(removedMentionToken)
        }

        messageProcessingDelegate.updateUserMessage(normalizedValue)
        updateMentionSuggestionState(normalizedValue)
    }

    /**
     * 安全应用空会话推荐词：
     * - 校验当前会话身份（防止切换会话后的迟到回调覆盖新会话草稿）；
     * - 默认仅在草稿为空且无附件时填充，已有未发送草稿保持原样；
     * - 仅当调用方显式指定 [com.kiyori.platform.services.core.StarterPromptDraftMode.INSERT_AT_SELECTION] 时才按当前选区/光标插入；
     * - 绝不自动发送。
     */
    fun applyStarterPrompt(
        expectedChatId: String?,
        prompt: String,
        mode: com.kiyori.platform.services.core.StarterPromptDraftMode =
            com.kiyori.platform.services.core.StarterPromptDraftMode.FILL_IF_BLANK,
    ): com.kiyori.platform.services.core.StarterPromptApplyResult {
        if (currentChatId.value != expectedChatId) {
            return com.kiyori.platform.services.core.StarterPromptApplyResult.STALE_CHAT
        }
        val result =
            messageProcessingDelegate.applyStarterPrompt(
                expectedChatId = expectedChatId,
                prompt = prompt,
                mode = mode,
                hasBlockingAttachments = attachments.value.isNotEmpty(),
            )
        if (
            result == com.kiyori.platform.services.core.StarterPromptApplyResult.FILLED ||
                result == com.kiyori.platform.services.core.StarterPromptApplyResult.INSERTED
        ) {
            updateMentionSuggestionState(userMessage.value)
        }
        return result
    }

    fun insertRoleMention(roleName: String) {
        val trimmedRoleName = roleName.trim()
        if (trimmedRoleName.isEmpty()) return

        val mentionText = "@$trimmedRoleName"
        val current = userMessage.value
        val text = current.text
        val selectionStart = current.selection.start.coerceIn(0, text.length)
        val selectionEnd = current.selection.end.coerceIn(0, text.length)

        val before = text.substring(0, selectionStart)
        val after = text.substring(selectionEnd)

        val needLeadingSpace = before.isNotEmpty() && !before.last().isWhitespace()
        val insertion = buildString {
            if (needLeadingSpace) append(' ')
            append(mentionText)
            if (after.isEmpty() || !after.first().isWhitespace()) {
                append(' ')
            }
        }

        val newText = before + insertion + after
        val newCursor = (before.length + insertion.length).coerceAtMost(newText.length)
        updateUserMessage(TextFieldValue(newText, selection = TextRange(newCursor)))
    }

    /** 将用户在对话中选中的片段引用到当前输入框末尾，便于直接继续追问 AI。 */
    fun quoteSelectedTextToInput(selectedText: String) {
        val current = userMessage.value
        val updatedText =
            com.kiyori.feature.chat.components.appendQuotedSelectionToInput(
                existingInput = current.text,
                selectedText = selectedText,
            )
        if (updatedText == current.text) return
        updateUserMessage(
            TextFieldValue(
                text = updatedText,
                selection = TextRange(updatedText.length),
            )
        )
    }

    fun replaceCurrentMentionToken(token: String) {
        val trimmedToken = token.trim()
        if (trimmedToken.isEmpty()) return

        val current = userMessage.value
        val activeMention = findActiveMentionTrigger(current) ?: return
        val text = current.text
        val cursor = current.selection.start.coerceIn(0, text.length)
        val before = text.substring(0, activeMention.triggerIndex)
        val after = text.substring(cursor)
        val insertion =
            buildString {
                append(activeMention.triggerChar)
                append(trimmedToken)
                if (after.isEmpty() || !after.first().isWhitespace()) {
                    append(' ')
                }
            }

        val newText = before + insertion + after
        val newCursor = (before.length + insertion.length).coerceAtMost(newText.length)
        updateUserMessage(TextFieldValue(newText, selection = TextRange(newCursor)))
    }

    fun selectMentionPackage(packageName: String) {
        val trimmedPackageName = packageName.trim()
        if (trimmedPackageName.isEmpty()) return

        replaceCurrentMentionToken(trimmedPackageName)
        attachMentionPackage(trimmedPackageName)
        hideMentionSuggestionPanel()
    }

    fun selectMentionWorkspaceEntry(relativePath: String) {
        val normalizedRelativePath = relativePath.trim().replace('\\', '/')
        if (normalizedRelativePath.isEmpty()) return

        replaceCurrentMentionToken(normalizedRelativePath)

        val activeChat =
            chatHistories.value.firstOrNull { it.id == currentChatId.value }
        val workspacePath = activeChat?.workspace
        if (!workspacePath.isNullOrBlank()) {
            attachMentionWorkspaceEntry(
                workspacePath = workspacePath,
                relativePath = normalizedRelativePath,
                workspaceEnv = activeChat.workspaceEnv,
            )
        }

        hideMentionSuggestionPanel()
    }

    fun sendUserMessage(promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT) {
        hideMentionSuggestionPanel()
        viewModelScope.launch {
            messageCoordinationDelegate.sendUserMessage(
                promptFunctionType = promptFunctionType,
                preferActiveRoleCard = true
            )
        }
    }

    /** 当前对话和三个独立的 Flow 可能尚未同步。提交插件调用前后都要与目标会话核对。 */
    internal fun matchesComposerSnapshot(
        chatId: String,
        text: String,
        files: List<AttachmentInfo>,
        reply: ChatMessage?,
    ): Boolean = currentChatId.value == chatId &&
        messageProcessingDelegate.matchesActiveDraft(chatId, text) &&
        attachments.value == files && attachmentDelegate.getAttachmentsForChat(chatId) == files &&
        replyToMessage.value == reply &&
        synchronized(replyToMessageLock) { replyToMessageByChatId[chatId] == reply } &&
        currentChatId.value == chatId

    internal fun consumeStoredDraft(chatId: String, expectedText: String) {
        if (messageProcessingDelegate.consumeSubmittedDraft(chatId, expectedText) && currentChatId.value == chatId) {
            hideMentionSuggestionPanel()
        }
    }

    /** CHAT-02 / CHAT-06：以不可变冻结草稿提交并返回真实受理回执，避免挂起期间重读共享输入区。 */
    suspend fun submitComposerMessage(
        frozen: com.kiyori.platform.services.core.FrozenComposerSubmission,
        promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
    ): com.kiyori.platform.services.core.ChatTurnSubmissionResult {
        hideMentionSuggestionPanel()
        return messageCoordinationDelegate.submitUserMessage(
            promptFunctionType = promptFunctionType,
            preferActiveRoleCard = true,
            chatIdOverride = frozen.chatId,
            frozenComposerSubmission = frozen,
        ).await()
    }

    /** CHAT-05 / CHAT-06 / S10：队列项携冻结文本、附件、回复与已核验执行选择提交并返回真实受理回执。 */
    suspend fun submitQueuedMessage(
        chatId: String,
        text: String,
        attachments: List<AttachmentInfo>,
        replyToMessage: ChatMessage?,
        promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
        codex: com.kiyori.platform.services.core.CodexComposerSelection? = null,
        externalSelection: com.kiyori.platform.services.core.ExternalEngineComposerSelection? = null,
        selectionStamp: com.kiyori.capability.engines.SelectionStamp? = null,
        execution: com.kiyori.platform.engines.DefaultEnginePreference? = null,
        entryOrigin: com.kiyori.capability.engines.EntryOrigin = com.kiyori.capability.engines.EntryOrigin.QUEUED_USER_CONFIRMED,
    ): com.kiyori.platform.services.core.ChatTurnSubmissionResult {
        hideMentionSuggestionPanel()
        return messageCoordinationDelegate.submitUserMessage(
            promptFunctionType = promptFunctionType,
            preferActiveRoleCard = true,
            chatIdOverride = chatId,
            frozenComposerSubmission = com.kiyori.platform.services.core.FrozenComposerSubmission(
                chatId = chatId,
                text = text,
                attachments = attachments,
                replyToMessage = replyToMessage,
                consumeComposerDraftOnAccept = false,
                codex = codex,
                externalSelection = externalSelection,
                selectionStamp = selectionStamp,
                execution = execution,
                entryOrigin = entryOrigin,
            ),
        ).await()
    }

    /** CHAT-09：以已持久化用户消息启动合并回合，不再删除最后一条可见消息后重发。 */
    suspend fun submitPersistedMergedMessage(
        chatId: String,
        lastMessage: ChatMessage,
        promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
    ): com.kiyori.platform.services.core.ChatTurnSubmissionResult {
        hideMentionSuggestionPanel()
        return messageCoordinationDelegate.submitUserMessage(
            promptFunctionType = promptFunctionType,
            preferActiveRoleCard = true,
            chatIdOverride = chatId,
            messageTextOverride = lastMessage.content,
            persistedUserMessage = lastMessage,
            suppressUserMessageInHistory = true,
        ).await()
    }

    fun sendTextMessage(text: String, promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT) {
        hideMentionSuggestionPanel()
        viewModelScope.launch {
            messageCoordinationDelegate.sendUserMessage(
                promptFunctionType = promptFunctionType,
                preferActiveRoleCard = true,
                messageTextOverride = text
            )
        }
    }

    fun sendTextMessage(
        text: String,
        chatId: String,
        promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT
    ) {
        hideMentionSuggestionPanel()
        viewModelScope.launch {
            messageCoordinationDelegate.sendUserMessage(
                promptFunctionType = promptFunctionType,
                chatIdOverride = chatId,
                messageTextOverride = text
            )
        }
    }

    fun enqueuePendingQueueMessage(
        chatId: String,
        text: String,
        isQueueBlocked: Boolean,
        attachments: List<AttachmentInfo> = emptyList(),
        replyToMessage: ChatMessage? = null,
    ) {
        pendingMessageQueueStore.enqueue(
            chatId = chatId,
            text = text,
            isQueueBlocked = isQueueBlocked,
            attachments = attachments,
            replyToMessage = replyToMessage,
        )
    }

    fun removePendingQueueMessage(
        chatId: String,
        messageId: Long
    ): PendingQueueMessageItem? = pendingMessageQueueStore.remove(chatId, messageId)

    fun updatePendingQueueMessageText(chatId: String, messageId: Long, newText: String): Boolean =
        pendingMessageQueueStore.updateText(chatId, messageId, newText)

    fun restorePendingQueueMessage(
        chatId: String,
        message: PendingQueueMessageItem,
        status: com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus =
            com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus.QUEUED,
        statusMessage: String? = null,
    ) {
        pendingMessageQueueStore.restore(chatId, message, status, statusMessage)
    }

    fun setPendingQueueExpanded(chatId: String, expanded: Boolean) {
        pendingMessageQueueStore.setExpanded(chatId, expanded)
    }

    fun syncPendingQueueAutoDequeueEligibility(chatId: String, isQueueBlocked: Boolean): Boolean =
        pendingMessageQueueStore.syncAutoDequeueEligibility(chatId, isQueueBlocked)

    fun claimHeadPendingQueueMessageForAutoDequeue(
        chatId: String,
        isQueueBlocked: Boolean,
    ): PendingQueueMessageItem? =
        pendingMessageQueueStore.claimHeadForAutoDequeue(chatId, isQueueBlocked)

    fun consumePendingQueueAutoDequeueSignal(
        chatId: String,
        isQueueBlocked: Boolean
    ): Boolean = pendingMessageQueueStore.consumeAutoDequeueSignal(chatId, isQueueBlocked)

    fun suppressNextPendingQueueAutoDequeue(chatId: String) {
        pendingMessageQueueStore.suppressNextAutoDequeue(chatId)
    }

    fun appendWaifuMergeMessage(chatId: String, message: ChatMessage) {
        synchronized(waifuMergeLock) {
            val current = _waifuMergeBatchesByChatId.value[chatId].orEmpty()
            _waifuMergeBatchesByChatId.value = _waifuMergeBatchesByChatId.value + (chatId to (current + message))
        }
    }

    fun peekWaifuMergeBatch(chatId: String): List<ChatMessage> =
        synchronized(waifuMergeLock) { _waifuMergeBatchesByChatId.value[chatId].orEmpty() }

    fun consumeWaifuMergeBatchIfMatches(chatId: String, expectedLastTimestamp: Long): List<ChatMessage>? =
        synchronized(waifuMergeLock) {
            val current = _waifuMergeBatchesByChatId.value[chatId].orEmpty()
            if (current.isEmpty() || current.last().timestamp != expectedLastTimestamp) return@synchronized null
            _waifuMergeBatchesByChatId.value = _waifuMergeBatchesByChatId.value - chatId
            current
        }

    fun clearWaifuMergeBatch(chatId: String): List<ChatMessage> =
        synchronized(waifuMergeLock) {
            val existing = _waifuMergeBatchesByChatId.value[chatId].orEmpty()
            if (existing.isNotEmpty()) {
                _waifuMergeBatchesByChatId.value = _waifuMergeBatchesByChatId.value - chatId
            }
            existing
        }

    suspend fun addVisibleUserMessageToChat(chatId: String, text: String): ChatMessage? {
        val messageText = text.trim()
        if (messageText.isBlank() || chatId.isBlank()) return null

        val isFirstMessage = !chatHistoryDelegate.hasUserMessage(chatId)
        val fallbackTitle = if (isFirstMessage) {
            context.getString(R.string.new_conversation).also { chatHistoryDelegate.updateChatTitle(chatId, it) }
        } else {
            null
        }
        val persisted = ChatMessage(
            sender = "user",
            content = messageText,
            roleName = context.getString(R.string.message_role_user)
        )
        chatHistoryDelegate.addMessageToChat(persisted, chatId)
        fallbackTitle?.let { titleToPreserve ->
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val generatedTitle = EnhancedAIService.getChatInstance(context, chatId)
                        .generateConversationTitle(userText = messageText)
                        .trim()
                    val currentTitle = chatHistoryDelegate.chatHistories.value.firstOrNull { it.id == chatId }?.title
                    if (generatedTitle.isNotBlank() && currentTitle == titleToPreserve) {
                        chatHistoryDelegate.updateChatTitle(chatId, generatedTitle)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.e(TAG, "生成可见用户消息对话标题失败", e)
                }
            }
        }
        return persisted
    }

    suspend fun addVisibleUserMessageToCurrentChat(text: String): ChatMessage? {
        val chatId = currentChatId.value ?: return null
        return addVisibleUserMessageToChat(chatId, text)
    }

    private fun normalizeMentionDeletion(
        previous: TextFieldValue,
        proposed: TextFieldValue,
    ): MentionDeletionNormalization {
        if (previous.selection.start != previous.selection.end) return MentionDeletionNormalization(proposed)
        if (proposed.selection.start != proposed.selection.end) return MentionDeletionNormalization(proposed)
        if (previous.text.length != proposed.text.length + 1) return MentionDeletionNormalization(proposed)

        val oldCursor = previous.selection.start.coerceIn(0, previous.text.length)
        val newCursor = proposed.selection.start.coerceIn(0, proposed.text.length)
        if (newCursor != oldCursor - 1) return MentionDeletionNormalization(proposed)

        val expectedText = previous.text.removeRange(newCursor, oldCursor)
        if (expectedText != proposed.text) return MentionDeletionNormalization(proposed)

        val mentionToken =
            findMentionTokenEndingAtCursor(previous.text, oldCursor)
                ?: return MentionDeletionNormalization(proposed)
        val removedMentionToken =
            previous.text.substring(mentionToken.start + 1, mentionToken.contentEndExclusive).trim()
        val normalizedText = previous.text.removeRange(mentionToken.start, mentionToken.endExclusive)
        return MentionDeletionNormalization(
            value =
                proposed.copy(
                    text = normalizedText,
                    selection = TextRange(mentionToken.start),
                ),
            removedMentionToken = removedMentionToken.ifBlank { null },
        )
    }

    private fun attachMentionPackage(packageName: String) {
        viewModelScope.launch {
            try {
                attachmentDelegate.attachPackage(packageName)
                if (!containsMentionToken(userMessage.value.text, packageName)) {
                    attachmentDelegate.removePackageAttachment(packageName)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "添加 mention 包附件失败", e)
                uiStateDelegate.showToast(context.getString(R.string.attachment_package_failed, packageName))
            }
        }
    }

    private fun attachMentionWorkspaceEntry(
        workspacePath: String,
        relativePath: String,
        workspaceEnv: String?,
    ) {
        viewModelScope.launch {
            try {
                attachmentDelegate.attachWorkspaceMention(
                    workspacePath = workspacePath,
                    relativePath = relativePath,
                    workspaceEnv = workspaceEnv,
                )
                if (!containsMentionToken(userMessage.value.text, relativePath)) {
                    attachmentDelegate.removeWorkspaceMentionAttachment(relativePath)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "添加 mention 工作区附件失败", e)
                uiStateDelegate.showToast(context.getString(R.string.attachment_cannot_attach, relativePath))
            }
        }
    }

    private fun containsMentionToken(text: String, token: String): Boolean {
        val trimmedToken = token.trim()
        if (trimmedToken.isEmpty()) return false

        return findMentionTokens(text).any { mentionToken ->
            text.substring(mentionToken.start + 1, mentionToken.contentEndExclusive) == trimmedToken
        }
    }

    fun cancelCurrentMessage() {
        val chatId = chatHistoryDelegate.currentChatId.value
        if (chatId != null) {
            cancelMessage(chatId)
        }
    }

    fun cancelMessage(chatId: String) {
        if (::messageCoordinationDelegate.isInitialized) {
            messageCoordinationDelegate.cancelSummaryForChat(chatId)
        }
        messageProcessingDelegate.cancelMessage(chatId)
    }

    // UI状态相关方法
    fun showErrorMessage(message: String) = uiStateDelegate.showErrorMessage(message)
    fun clearError() = uiStateDelegate.clearError()
    fun dismissErrorDialog() {
        uiStateDelegate.clearError()
        val chatId = chatHistoryDelegate.currentChatId.value
        if (chatId != null) {
            messageProcessingDelegate.setInputProcessingStateForChat(chatId, InputProcessingState.Idle)
            EnhancedAIService.getChatInstance(context, chatId).setInputProcessingState(InputProcessingState.Idle)
        }
    }
    fun popupMessage(message: String) = uiStateDelegate.showPopupMessage(message)
    fun clearPopupMessage() = uiStateDelegate.clearPopupMessage()
    fun showToast(message: String) = uiStateDelegate.showToast(message)
    fun clearToastEvent(eventId: Long) = uiStateDelegate.clearToastEvent(eventId)

    // 悬浮窗相关方法
    fun onFloatingButtonClick(
        mode: FloatingMode,
        permissionLauncher: ActivityResultLauncher<String>,
        colorScheme: ColorScheme,
        typography: Typography,
        moveTaskToBackOnReady: Boolean = false
    ) {
        viewModelScope.launch {
            // 全屏语音入口：即使悬浮窗已开启（例如在窗口或语音球模式），点击话筒也直接切入全屏语音对话，
            // 仅在其它非全屏悬浮窗按钮重复点击时切换关闭。
            if (isFloatingMode.value && mode != FloatingMode.FULLSCREEN) {
                toggleFloatingMode()
                return@launch
            }

            when(mode) {
                FloatingMode.WINDOW -> launchFloatingWindowWithPermissionCheck(permissionLauncher) {
                    launchFloatingModeIn(
                        mode = FloatingMode.WINDOW,
                        colorScheme = colorScheme,
                        typography = typography,
                        moveTaskToBackOnReady = moveTaskToBackOnReady
                    )
                }
                FloatingMode.FULLSCREEN -> launchFullscreenVoiceModeWithPermissionCheck(
                    permissionLauncher,
                    colorScheme,
                    typography,
                    autoEnterVoiceChat = true
                )
                FloatingMode.SCREEN_OCR -> launchFloatingWindowWithPermissionCheck(permissionLauncher) {
                    launchFloatingModeIn(
                        mode = FloatingMode.WINDOW,
                        colorScheme = colorScheme,
                        typography = typography,
                        moveTaskToBackOnReady = moveTaskToBackOnReady
                    )
                }
                FloatingMode.BALL,
                FloatingMode.VOICE_BALL,
                FloatingMode.RESULT_DISPLAY -> {
                    // 这些模式暂时不处理，或者可以添加默认行为
                    AppLogger.d(TAG, "未实现的悬浮窗模式: $mode")
                }
            }
        }
    }


    fun toggleFloatingMode(colorScheme: ColorScheme? = null, typography: Typography? = null) {
        floatingWindowDelegate.toggleFloatingMode(colorScheme, typography)
    }

    fun setMasterPermissionLevel(level: PermissionLevel) {
        viewModelScope.launch {
            toolPermissionSystem.saveMasterSwitch(level)
        }
    }

    // 附件相关方法
    /** Handles a file or image attachment selected by the user（CHAT-04：绑定目标 chatId + 并发任务计数 + 异常/取消安全清理） */
    fun handleAttachment(filePath: String) {
        val targetChatId = chatHistoryDelegate.currentChatId.value ?: return
        viewModelScope.launch {
            val counter = pendingAttachmentOpsByChatId.computeIfAbsent(targetChatId) {
                java.util.concurrent.atomic.AtomicInteger(0)
            }
            counter.incrementAndGet()
            messageProcessingDelegate.setInputProcessingStateForChat(
                targetChatId,
                InputProcessingState.Processing(context.getString(R.string.chat_processing_attachment))
            )
            try {
                attachmentDelegate.handleAttachment(
                    filePath = filePath,
                    targetChatId = targetChatId,
                    isChatStillValid = {
                        chatHistoryDelegate.chatHistories.value.any { it.id == targetChatId } ||
                            chatHistoryDelegate.currentChatId.value == targetChatId
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "处理附件失败: targetChatId=$targetChatId", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_attachment_processing_failed, e.message ?: e.javaClass.simpleName)
                )
            } finally {
                if (counter.decrementAndGet() <= 0) {
                    pendingAttachmentOpsByChatId.remove(targetChatId, counter)
                    messageProcessingDelegate.setInputProcessingStateForChat(targetChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    suspend fun attachPastedText(text: String): Boolean {
        val currentChatId = chatHistoryDelegate.currentChatId.value ?: return false
        messageProcessingDelegate.setInputProcessingStateForChat(
            currentChatId,
            InputProcessingState.Processing(context.getString(R.string.chat_processing_attachment))
        )
        return try {
            attachmentDelegate.attachPastedText(text)
        } finally {
            messageProcessingDelegate.setInputProcessingStateForChat(
                currentChatId,
                InputProcessingState.Idle
            )
        }
    }

    /** Attaches another conversation's cleaned transcript as a structured reference chip（CHAT-13：倒序分页读取，严格区分读取失败与无内容）. */
    fun attachConversationReference(chatId: String, fallbackTitle: String? = null) {
        if (chatId.isBlank()) return
        val targetChatId = currentChatId.value
        viewModelScope.launch {
            try {
                val manager = com.kiyori.data.repository.ChatHistoryManager.getInstance(context)
                val resolvedTitle = chatHistoryDelegate.chatHistories.value
                    .firstOrNull { it.id == chatId }
                    ?.title
                    ?.takeIf { it.isNotBlank() }
                    ?: fallbackTitle?.takeIf { it.isNotBlank() }
                    ?: chatId
                val formatted = manager.buildConversationReferencePaged(chatId, resolvedTitle)
                attachmentDelegate.attachFormattedConversationReference(
                    chatId = chatId,
                    title = resolvedTitle,
                    formatted = formatted,
                    targetChatId = targetChatId,
                    stillValid = { currentChatId.value == targetChatId },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "引用对话失败", e)
                uiStateDelegate.showToast("暂时无法读取这段对话")
            }
        }
    }

    /** Removes an attachment by its file path */
    fun removeAttachment(filePath: String) {
        attachmentDelegate.removeAttachment(filePath)
    }

    /** Inserts a reference to an attachment at the current cursor position in the user's message */
    fun insertAttachmentReference(attachment: AttachmentInfo) {
        val currentMessage = userMessage.value
        val attachmentRef = attachmentDelegate.createAttachmentReference(attachment)

        // Insert at the end of the current message
        val currentText = currentMessage.text
        val newText = "$currentText $attachmentRef "
        updateUserMessage(TextFieldValue(newText, selection = TextRange(newText.length)))

        // Show a toast to confirm insertion
        uiStateDelegate.showToast(context.getString(R.string.chat_inserted_attachment_ref, attachment.fileName))
    }

    /** 隐藏 @ mention 建议面板 */
    fun hideMentionSuggestionPanel() {
        clearMentionSuggestionState()
    }

    /** Captures the current screen content and attaches it to the message */
    fun captureScreenContent() {
        viewModelScope.launch {
            try {
                // 获取当前会话ID并绑定
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId == null) return@launch
                
                // 显示屏幕内容获取进度
                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Processing(context.getString(R.string.chat_fetching_screen_content))
                )
                uiStateDelegate.showToast(context.getString(R.string.chat_fetching_screen_content))

                // 直接委托给attachmentDelegate执行
                attachmentDelegate.captureScreenContent()

                // 清除进度显示
                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } catch (e: Exception) {
                AppLogger.e(TAG, "截取屏幕内容失败", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_capture_screen_failed, e.message ?: ""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    /** 获取设备当前通知数据并添加为附件 */
    fun captureNotifications() {
        viewModelScope.launch {
            try {
                // 获取当前会话ID并绑定
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId == null) return@launch
                
                // 显示通知获取进度
                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Processing(context.getString(R.string.chat_fetching_notifications))
                )
                uiStateDelegate.showToast(context.getString(R.string.chat_fetching_notifications))

                // 直接委托给attachmentDelegate执行
                attachmentDelegate.captureNotifications()

                // 清除进度显示
                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } catch (e: Exception) {
                AppLogger.e(TAG, "获取通知数据失败", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_fetch_notifications_failed, e.message ?: ""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    /** 获取设备当前位置数据并添加为附件 */
    fun captureLocation() {
        viewModelScope.launch {
            try {
                // 获取当前会话ID并绑定
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId == null) return@launch
                
                // 显示位置获取进度
                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Processing(context.getString(R.string.chat_fetching_location))
                )
                uiStateDelegate.showToast(context.getString(R.string.chat_fetching_location))

                // 直接委托给attachmentDelegate执行
                attachmentDelegate.captureLocation()
                
                // 隐藏进度状态
                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error capturing location", e)
                uiStateDelegate.showToast(context.getString(R.string.chat_fetch_location_failed, e.message ?: ""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    /**
     * 捕获记忆文件夹作为附件
     */
    fun captureMemoryFolders(folderPaths: List<String>) {
        viewModelScope.launch {
            try {
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId == null) return@launch
                // 显示记忆文件夹附着进度
                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Processing(context.getString(R.string.chat_attaching_memory_folders))
                )
                uiStateDelegate.showToast(context.getString(R.string.chat_attaching_memory_folders))

                // 直接委托给attachmentDelegate执行
                attachmentDelegate.captureMemoryFolders(folderPaths)

                // 清除进度显示
                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } catch (e: Exception) {
                AppLogger.e(TAG, "附着记忆文件夹失败", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_attach_memory_folders_failed, e.message ?: ""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    /** Handles a photo taken by the camera */
    fun handleTakenPhoto(uri: Uri) {
        viewModelScope.launch {
            attachmentDelegate.handleTakenPhoto(uri)
        }
    }

    /** Attaches a package's prompt content to the current message as an attachment */
    fun attachPackage(packageName: String) {
        viewModelScope.launch {
            try {
                attachmentDelegate.attachPackage(packageName)
            } catch (e: Exception) {
                AppLogger.e(TAG, "添加包附件失败", e)
                uiStateDelegate.showToast(context.getString(R.string.attachment_package_failed, packageName))
            }
        }
    }

    private fun updateMentionSuggestionState(value: TextFieldValue) {
        val activeMention = findActiveMentionTrigger(value)
        if (activeMention == null) {
            clearMentionSuggestionState()
            return
        }

        _showMentionSuggestionPanel.value = true
        _mentionSuggestionTriggerChar.value = activeMention.triggerChar
        _mentionSearchQuery.value = activeMention.query
    }

    private fun clearMentionSuggestionState() {
        _showMentionSuggestionPanel.value = false
        _mentionSuggestionTriggerChar.value = null
        _mentionSearchQuery.value = ""
    }

    private fun findActiveMentionTrigger(value: TextFieldValue): ActiveMentionTrigger? {
        val text = value.text
        val cursor = value.selection.start.coerceIn(0, text.length)
        var index = cursor - 1
        while (index >= 0) {
            val currentChar = text[index]
            if (currentChar.isWhitespace()) {
                return null
            }
            if (currentChar != '@' && currentChar != '/') {
                index -= 1
                continue
            }
            if (currentChar == '@' && index > 0 && isMentionContinuation(text[index - 1], '@')) {
                index -= 1
                continue
            }
            if (currentChar == '/' && index > 0 && !text[index - 1].isWhitespace()) {
                index -= 1
                continue
            }

            val query = text.substring(index + 1, cursor)
            if (query.any(Char::isWhitespace)) {
                return null
            }

            return ActiveMentionTrigger(
                triggerChar = currentChar,
                triggerIndex = index,
                query = query.trim(),
            )
        }
        return null
    }

    private suspend fun awaitCurrentChat(chatId: String, maxWaitCount: Int = 40): Boolean {
        var waitCount = 0
        while (currentChatId.value != chatId && waitCount < maxWaitCount) {
            delay(50)
            waitCount++
        }
        return currentChatId.value == chatId
    }

    private suspend fun resolveTargetChatIdForSharedContent(targetChatId: String?): String? {
        if (!targetChatId.isNullOrBlank()) {
            if (currentChatId.value != targetChatId) {
                switchChat(targetChatId)
                if (!awaitCurrentChat(targetChatId)) {
                    AppLogger.e(TAG, "Failed to switch to target chat: $targetChatId")
                    return null
                }
            }
            return targetChatId
        }

        val existingChatIds = chatHistories.value.mapTo(mutableSetOf()) { it.id }
        val previousCurrentChatId = currentChatId.value
        createNewChat()

        var waitCount = 0
        var createdChatId: String? = null
        while (createdChatId.isNullOrBlank() && waitCount < 40) {
            createdChatId = chatHistories.value.firstOrNull { it.id !in existingChatIds }?.id
                ?: currentChatId.value
                    ?.takeIf { it != previousCurrentChatId && it !in existingChatIds }
            if (createdChatId.isNullOrBlank()) {
                delay(50)
                waitCount++
            }
        }

        if (createdChatId.isNullOrBlank()) {
            AppLogger.e(TAG, "Failed to detect newly created chat")
            return null
        }

        if (currentChatId.value != createdChatId) {
            switchChat(createdChatId)
            if (!awaitCurrentChat(createdChatId)) {
                AppLogger.e(TAG, "Failed to activate newly created chat: $createdChatId")
                return null
            }
        }

        return createdChatId
    }

    /**
     * Handles shared files from external apps
     * Attaches files to the selected chat or a newly created chat, then pre-fills the message
     */
    fun handleSharedText(text: String, targetChatId: String? = null) {
        val sharedText = text.trim()
        if (sharedText.isBlank()) return

        viewModelScope.launch {
            try {
                val chatId = resolveTargetChatIdForSharedContent(targetChatId)
                if (chatId == null) {
                    AppLogger.e(TAG, "Failed to prepare target chat for shared text")
                    uiStateDelegate.showErrorMessage(
                        context.getString(R.string.chat_prepare_shared_target_failed)
                    )
                    return@launch
                }

                val existingDraft = messageProcessingDelegate.draftTextForChat(chatId)
                if (existingDraft.isBlank()) {
                    messageProcessingDelegate.setDraftForChat(
                        chatId,
                        TextFieldValue(sharedText, TextRange(sharedText.length)),
                    )
                } else {
                    val combined = "$existingDraft\n$sharedText"
                    messageProcessingDelegate.setDraftForChat(
                        chatId,
                        TextFieldValue(combined, TextRange(combined.length)),
                    )
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "处理分享文本失败", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_process_shared_files_failed, e.message ?: "")
                )
            }
        }
    }

    fun handleSharedFiles(uris: List<Uri>, targetChatId: String? = null, sharedText: String? = null) {
        AppLogger.d(TAG, "handleSharedFiles called with ${uris.size} file(s)")
        uris.forEachIndexed { index, uri ->
            AppLogger.d(TAG, "  [$index] URI: $uri")
        }
        
        viewModelScope.launch {
            try {
                val chatId = resolveTargetChatIdForSharedContent(targetChatId)
                if (chatId == null) {
                    AppLogger.e(TAG, "Failed to prepare target chat for shared files")
                    uiStateDelegate.showErrorMessage(
                        context.getString(R.string.chat_prepare_shared_target_failed)
                    )
                    return@launch
                }

                AppLogger.d(TAG, "Target chat prepared successfully: $chatId")

                // Show processing state
                messageProcessingDelegate.setInputProcessingStateForChat(
                    chatId,
                    InputProcessingState.Processing(context.getString(R.string.chat_processing_shared_files))
                )

                // Attach each file
                AppLogger.d(TAG, "Starting to attach ${uris.size} file(s)...")
                uris.forEachIndexed { index, uri ->
                    val filePath = uri.toString()
                    AppLogger.d(TAG, "Attaching file [$index]: $filePath")
                    attachmentDelegate.handleAttachment(filePath)
                    delay(100) // Small delay between files
                }
                AppLogger.d(TAG, "All files attached successfully")
                
                if (messageProcessingDelegate.draftTextForChat(chatId).isBlank()) {
                    AppLogger.d(TAG, "Setting pre-filled message")
                    val text = sharedText?.trim()
                    if (!text.isNullOrBlank()) {
                        messageProcessingDelegate.setDraftForChat(
                            chatId,
                            TextFieldValue(text, TextRange(text.length)),
                        )
                    } else {
                        val prefill = context.getString(R.string.chat_prefill_check_file)
                        messageProcessingDelegate.setDraftForChat(
                            chatId,
                            TextFieldValue(prefill, TextRange(prefill.length)),
                        )
                    }
                }

                // Clear processing state
                messageProcessingDelegate.setInputProcessingStateForChat(chatId, InputProcessingState.Idle)
                
                AppLogger.d(TAG, "Successfully processed shared files")
                uiStateDelegate.showToast(context.getString(R.string.chat_added_files_count, uris.size))
            } catch (e: Exception) {
                AppLogger.e(TAG, "处理分享文件失败", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_process_shared_files_failed, e.message ?: ""))
                val chatId = currentChatId.value
                if (chatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(chatId, InputProcessingState.Idle)
                }
            }
        }
    }

    /** 确保AI服务可用，如果当前实例为空则创建一个默认实例 */
    fun ensureAiServiceAvailable() {
        if (enhancedAiService == null) {
            viewModelScope.launch {
                try {
                    // 使用默认配置或保存的配置创建一个新实例
                    AppLogger.d(TAG, "创建默认EnhancedAIService实例")
                    apiConfigDelegate.useDefaultConfig()

                    // 等待服务实例创建完成
                    var retryCount = 0
                    while (enhancedAiService == null && retryCount < 3) {
                        kotlinx.coroutines.delay(500)
                        retryCount++
                    }

                    if (enhancedAiService == null) {
                        AppLogger.e(TAG, "无法创建EnhancedAIService实例")
                        // 修改: 使用错误弹窗而不是 Toast 显示服务初始化错误
                        uiStateDelegate.showErrorMessage(context.getString(R.string.chat_ai_service_init_network_hint))
                    } else {
                        AppLogger.d(TAG, "成功创建EnhancedAIService实例")
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "创建EnhancedAIService实例时出错", e)
                    // 修改: 使用错误弹窗而不是 Toast 显示服务初始化错误
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_ai_service_init_failed, e.message ?: ""))
                }
            }
        }
    }

    /** 重置附件面板状态 - 在发送消息后关闭附件面板 */
    fun resetAttachmentPanelState() {
        _attachmentPanelState.value = false
    }

    /** 更新附件面板状态 */
    fun updateAttachmentPanelState(isExpanded: Boolean) {
        _attachmentPanelState.value = isExpanded
    }

    // WebView控制方法：即刻切换面板，绝不在全屏遮罩下阻塞等待本地预览服务或远程文件系统。
    fun toggleWebView() {
        if (_panelMode.value == ChatPanelMode.WORKSPACE) {
            closeWorkspacePanel()
            return
        }

        workspaceOpenJob?.cancel()
        val openingPanelGeneration = panelGeneration
        val returnPanel = _panelMode.value.takeIf { it == ChatPanelMode.DETAILS }
        workspaceOpenJob = viewModelScope.launch {
            try {
                val chatId = awaitWorkspaceChatId()
                currentCoroutineContext().ensureActive()
                if (panelGeneration != openingPanelGeneration || (chatId != null && currentChatId.value != chatId)) return@launch
                workspaceReturnPanel = returnPanel
                setPanelMode(ChatPanelMode.WORKSPACE)
            } catch (e: CancellationException) {
                AppLogger.d(TAG, "工作区打开流程已取消")
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "打开工作区失败", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_update_workspace_server_failed, e.message ?: "")
                )
            } finally {
                _isWorkspacePreparing.value = false
            }
        }
    }

    /** 关闭工作区面板；若是从对话详情（工作台）打开，则回到对话详情，否则回到对话主页。 */
    fun closeWorkspacePanel(): Boolean {
        workspaceOpenJob?.cancel()
        _isWorkspacePreparing.value = false
        if (_panelMode.value != ChatPanelMode.WORKSPACE) {
            workspaceReturnPanel = null
            return false
        }
        val targetPanel = workspaceReturnPanel?.takeIf { it != ChatPanelMode.WORKSPACE } ?: ChatPanelMode.CHAT
        workspaceReturnPanel = null
        setPanelMode(targetPanel)
        return true
    }

    private suspend fun awaitWorkspaceChatId(): String? {
        currentChatId.value?.let { return it }

        createNewChat()

        var waitCount = 0
        while (currentChatId.value == null && waitCount < 10) {
            delay(100)
            waitCount++
        }

        return currentChatId.value
    }

    internal suspend fun loadWorkspaceConfiguration(workspacePath: String, workspaceEnv: String?): LoadedWorkspaceConfiguration = withContext(Dispatchers.IO) {
        val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
        if (normalizedEnv == null) {
            val root = File(workspacePath)
            if (!root.exists() || !root.isDirectory) {
                throw com.kiyori.platform.storage.WorkspaceEnvironmentUnavailableException(
                    "工作目录不存在或无访问权限：$workspacePath"
                )
            }
            val detailed = WorkspaceConfigReader.readConfigDetailed(workspacePath)
            return@withContext LoadedWorkspaceConfiguration(
                config = detailed.config,
                environment = null,
                hasExplicitConfig = detailed.hasExplicitConfig,
                hasStaticWebEntry = WorkspaceConfigReader.hasStaticWebEntry(workspacePath),
                configPath = detailed.configPath,
                usedLegacyOperitConfig = detailed.usedLegacyOperitPath,
            )
        }
        // 书签工作区沿用已有文件管理合同；不将虚拟路径交给 Android File。
        if (normalizedEnv.startsWith("repo:", ignoreCase = true)) {
            return@withContext LoadedWorkspaceConfiguration(WorkspaceConfig(), environment = normalizedEnv)
        }
        if (!normalizedEnv.equals("linux", ignoreCase = true)) {
            throw com.kiyori.platform.storage.WorkspaceEnvironmentUnavailableException(
                "暂不支持的工作区环境：$normalizedEnv"
            )
        }
        val provider = currentLinuxWorkspaceFileSystem()
        loadRemoteWorkspaceConfiguration(workspacePath, normalizedEnv, provider)
    }

    private suspend fun loadRemoteWorkspaceConfiguration(
        workspacePath: String,
        environment: String,
        provider: FileSystemProvider,
    ): LoadedWorkspaceConfiguration {
        return try {
            kotlinx.coroutines.withTimeout(5_000L) {
                val rootEntries = provider.listDirectory(workspacePath)
                    ?: throw com.kiyori.platform.storage.WorkspaceEnvironmentUnavailableException(
                        "无法读取 Linux/SSH 工作区目录：$workspacePath（请确认文件连接、终端环境与目录权限）"
                    )
                val hasWebIndex = rootEntries.any {
                    !it.isDirectory && (it.name.equals("index.html", ignoreCase = true) || it.name.equals("index.htm", ignoreCase = true))
                }
                val candidates = listOf(
                    WorkspaceConfigReader.KIYORI_CONFIG_DIR to false,
                    WorkspaceConfigReader.LEGACY_CONFIG_DIR to true,
                )
                for ((dirName, isLegacy) in candidates) {
                    if (rootEntries.none { it.name == dirName }) continue
                    val configDirectory = "${workspacePath.trimEnd('/')}/$dirName"
                    val configEntries = provider.listDirectory(configDirectory)
                        ?: throw IOException("Unable to read workspace config directory")
                    if (configEntries.none { it.name == WorkspaceConfigReader.CONFIG_FILE_NAME }) continue
                    val configFilePath = "$configDirectory/${WorkspaceConfigReader.CONFIG_FILE_NAME}"
                    val content = provider.readFile(configFilePath)
                        ?: throw IOException("Unable to read workspace config")
                    return@withTimeout LoadedWorkspaceConfiguration(
                        config = WorkspaceConfigReader.parseConfig(content),
                        fileSystem = provider,
                        environment = environment,
                        hasExplicitConfig = true,
                        hasStaticWebEntry = hasWebIndex,
                        configPath = configFilePath,
                        usedLegacyOperitConfig = isLegacy,
                    )
                }
                LoadedWorkspaceConfiguration(
                    config = WorkspaceConfigReader.defaultWebConfig(),
                    fileSystem = provider,
                    environment = environment,
                    hasExplicitConfig = false,
                    hasStaticWebEntry = hasWebIndex,
                )
            }
        } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
            throw com.kiyori.platform.storage.WorkspaceEnvironmentUnavailableException(
                "读取 Linux/SSH 工作区目录超时（5 秒），请检查文件连接与环境状态后重试。",
                timeout,
            )
        }
    }

    private fun currentLinuxWorkspaceFileSystem(): FileSystemProvider =
        SSHFileConnectionManager.getInstance(context).getFileSystemProvider()
            ?: TerminalManager.getInstance(context).getFileSystemProvider()

    private suspend fun verifyWorkspaceCommandEnvironment(workspaceEnv: String?, expectedFileSystem: FileSystemProvider?) {
        withContext(Dispatchers.IO) {
            val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
            if (normalizedEnv == null) return@withContext
            check(normalizedEnv == com.kiyori.platform.storage.WorkspaceEnvironment.ENV_LINUX &&
                expectedFileSystem != null &&
                currentLinuxWorkspaceFileSystem() === expectedFileSystem &&
                TerminalManager.getInstance(context).getFileSystemProvider() === expectedFileSystem) {
                context.getString(R.string.workspace_command_environment_changed)
            }
        }
    }

    private suspend fun prepareWorkspaceServer(
        workspacePath: String,
        workspaceEnv: String?,
        expectedChatId: String?,
        forceStartIfEnabled: Boolean = false,
    ): Boolean {
        return withContext(Dispatchers.IO) {
            val webServer = LocalWebServer.getInstance(context, LocalWebServer.ServerType.WORKSPACE)
            val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
            val loaded = try {
                loadWorkspaceConfiguration(workspacePath, normalizedEnv)
            } catch (error: Exception) {
                webServer.stop()
                throw error
            }
            val latestChat = chatHistories.value.find { it.id == expectedChatId }
            val latestNormalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(latestChat?.workspaceEnv)
            if (currentChatId.value != expectedChatId || latestChat?.workspace != workspacePath || latestNormalizedEnv != normalizedEnv) {
                return@withContext false
            }

            val shouldStart = if (forceStartIfEnabled) loaded.config.server.enabled else loaded.shouldAutoStartPreviewServer
            if (!shouldStart) {
                if (webServer.isRunning()) {
                    webServer.stop()
                }
                false
            } else {
                try {
                    webServer.updateChatWorkspace(workspacePath, normalizedEnv)
                    if (!webServer.isRunning()) webServer.start()
                } catch (error: Exception) {
                    webServer.stop()
                    throw error
                }
                true
            }
        }
    }

    private suspend fun prepareWorkspaceServerForCurrentChat(
        chatId: String?,
        forceStartIfEnabled: Boolean = false,
    ): Boolean = workspaceServerMutex.withLock {
        withContext(Dispatchers.IO) {
            if (currentChatId.value != chatId) return@withContext false
            val chat = chatHistories.value.find { it.id == chatId }
            val workspacePath = chat?.workspace
            if (workspacePath == null) {
                LocalWebServer.getInstance(context, LocalWebServer.ServerType.WORKSPACE).stop()
                false
            } else {
                prepareWorkspaceServer(workspacePath, chat.workspaceEnv, chatId, forceStartIfEnabled)
            }
        }
    }


    // 更新当前聊天ID的Web服务器工作空间
    fun updateWebServerForCurrentChat(chatId: String, forceStartIfEnabled: Boolean = false) {
        viewModelScope.launch {
            try {
                val started = prepareWorkspaceServerForCurrentChat(chatId, forceStartIfEnabled)
                if (started && currentChatId.value == chatId) {
                    refreshWebView()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppLogger.e(TAG, "更新Web服务器工作空间失败", e)
                if (forceStartIfEnabled) {
                    uiStateDelegate.showErrorMessage(
                        context.getString(R.string.chat_update_workspace_server_failed, e.message ?: "")
                    )
                }
            }
        }
    }

    // 强制WebView刷新
    fun refreshWebView() {
        _webViewRefreshCounter.value += 1
    }

    private fun notifyWorkspacePreviewRefresh(
        workspacePath: String,
        workspaceEnv: String?,
        affectedPaths: List<String>,
        source: String
    ) {
        WorkspacePreviewRefreshBus.tryEmit(
            WorkspacePreviewRefreshEvent(
                workspacePath = workspacePath,
                workspaceEnv = workspaceEnv,
                affectedPaths = affectedPaths,
                source = source
            )
        )
    }

    private fun resolveWorkspaceEnvForPath(workspacePath: String): String? {
        val activeChatId = currentChatId.value
        val activeChat =
            chatHistories.value.firstOrNull { history ->
                history.id == activeChatId && history.workspace == workspacePath
            }
        if (activeChat != null) {
            return activeChat.workspaceEnv
        }
        return chatHistories.value.firstOrNull { it.workspace == workspacePath }?.workspaceEnv
    }

    // 用于启动文件选择器并处理结果
    fun startFileChooserForResult(intent: Intent, callback: (Int, Intent?) -> Unit) {
        fileChooserCallback = callback
        // 通过UIStateDelegate广播一个请求，让Activity处理文件选择
        uiStateDelegate.requestFileChooser(intent)
    }

    // 供Activity调用，处理文件选择结果
    fun handleFileChooserResult(resultCode: Int, data: Intent?) {
        fileChooserCallback?.invoke(resultCode, data)
        fileChooserCallback = null
    }

    /** 设置权限系统的颜色方案 */
    fun setPermissionSystemColorScheme(colorScheme: ColorScheme?, typography: Typography? = null) {
        toolPermissionSystem.setColorScheme(colorScheme, typography)
    }

    fun launchFloatingModeIn(
            mode: FloatingMode,
            colorScheme: ColorScheme? = null,
            typography: Typography? = null,
            moveTaskToBackOnReady: Boolean = false,
            autoEnterVoiceChat: Boolean = false
    ) {
        floatingWindowDelegate.launchInMode(
            mode = mode,
            colorScheme = colorScheme,
            typography = typography,
            moveTaskToBackOnReady = moveTaskToBackOnReady,
            autoEnterVoiceChat = autoEnterVoiceChat
        )
    }
    
    /**
     * 从Widget启动悬浮窗到指定模式（使用默认主题）
     */
    fun launchFloatingWindowInMode(mode: FloatingMode) {
        launchFloatingModeIn(mode, null, null)
    }

    fun launchWindowFloatingModeAfterMicPermissionGranted(
            colorScheme: ColorScheme? = null,
            typography: Typography? = null,
            moveTaskToBackOnReady: Boolean = false
    ) {
        if (!Settings.canDrawOverlays(context)) {
            openOverlayPermissionSettings()
            return
        }

        launchFloatingModeIn(
            mode = FloatingMode.WINDOW,
            colorScheme = colorScheme,
            typography = typography,
            moveTaskToBackOnReady = moveTaskToBackOnReady
        )
    }

    fun launchFullscreenVoiceModeAfterMicPermissionGranted(
            colorScheme: ColorScheme? = null,
            typography: Typography? = null,
            autoEnterVoiceChat: Boolean = true
    ) {
        // 麦克风授权回调后同样必须校验悬浮窗权限，避免无权限时直接 addView 崩溃。
        if (!Settings.canDrawOverlays(context)) {
            openOverlayPermissionSettings()
            return
        }

        launchFloatingModeIn(
            mode = FloatingMode.FULLSCREEN,
            colorScheme = colorScheme,
            typography = typography,
            autoEnterVoiceChat = autoEnterVoiceChat
        )
    }

    fun launchFloatingWindowWithPermissionCheck(
            launcher: ActivityResultLauncher<String>,
            onPermissionGranted: () -> Unit
    ) {
        val hasMicPermission =
                android.content.pm.PackageManager.PERMISSION_GRANTED ==
                        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        val canDrawOverlays = Settings.canDrawOverlays(context)

        if (!hasMicPermission) {
            launcher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (!canDrawOverlays) {
            openOverlayPermissionSettings()
        } else {
            onPermissionGranted()
        }
    }

    fun launchFullscreenVoiceModeWithPermissionCheck(
            launcher: ActivityResultLauncher<String>,
            colorScheme: ColorScheme? = null,
            typography: Typography? = null,
            autoEnterVoiceChat: Boolean = true
    ) {
        val hasMicPermission =
                android.content.pm.PackageManager.PERMISSION_GRANTED ==
                        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        val canDrawOverlays = Settings.canDrawOverlays(context)

        if (!hasMicPermission) {
            launcher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (!canDrawOverlays) {
            openOverlayPermissionSettings()
        } else {
            // Directly launch fullscreen voice mode
            launchFloatingModeIn(
                mode = FloatingMode.FULLSCREEN,
                colorScheme = colorScheme,
                typography = typography,
                autoEnterVoiceChat = autoEnterVoiceChat
            )
        }
    }

    private fun openOverlayPermissionSettings() {
        val intent =
                Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                )
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        showToast(context.getString(R.string.chat_need_overlay_permission_start_voice_assistant))
    }

    override fun onCleared() {
        inputProcessingStateListenerJob?.cancel()
        speechSubmissions.cancel()
        voiceStateCollectionJob?.cancel()
        // 清理悬浮窗资源
        floatingWindowDelegate.cleanup()

        if (::mainChatCore.isInitialized) {
            mainChatCore.setUiBridge(EmptyChatServiceUiBridge)
            mainChatCore.setSpeakMessageHandler { _, _ -> }
            mainChatCore.setOnEnhancedAiServiceReady(null)
        }
        
        // 清理语音服务资源
        voiceService?.shutdown()

        // 不再在这里停止Web服务器，因为使用的是单例模式
        // 服务器应在应用退出时由Application类或专门的服务管理类关闭
        // 这样可以在界面切换时保持服务器的连续运行
    }

    suspend fun editChatMetadata(
        original: ChatHistory,
        title: String,
        characterCardName: String?,
        characterGroupId: String?,
    ) {
        chatHistoryDelegate.editChatMetadata(
            original.id,
            com.kiyori.data.repository.ChatMetadataSnapshot(
                original.title, original.characterCardName, original.characterGroupId,
            ),
            com.kiyori.data.repository.ChatMetadataSnapshot(
                title, characterCardName, characterGroupId,
            ),
        )
    }

    /** 更新指定聊天的标题 */
    fun updateChatTitle(chatId: String, newTitle: String) {
        chatHistoryDelegate.updateChatTitle(chatId, newTitle)
    }

    /** 更新指定聊天绑定的角色卡 */
    fun updateChatCharacterCardBinding(chatId: String, characterCardName: String?) {
        chatHistoryDelegate.updateChatCharacterCard(chatId, characterCardName)
    }

    /** 更新指定聊天绑定的群组角色卡 */
    fun updateChatCharacterGroupBinding(chatId: String, characterGroupId: String?) {
        chatHistoryDelegate.updateChatCharacterGroup(chatId, characterGroupId)
    }

    /** 同时更新指定聊天绑定的角色卡与群组 */
    fun updateChatCharacterBinding(
        chatId: String,
        characterCardName: String?,
        characterGroupId: String?
    ) {
        chatHistoryDelegate.updateChatCharacterBinding(chatId, characterCardName, characterGroupId)
    }

    /** 更新指定聊天的活动工作目录与运行环境（统一规范化 Android 环境为 null）。 */
    suspend fun bindChatToWorkspace(chatId: String, workspace: String, workspaceEnv: String? = null) {
        val normalizedEnv = com.kiyori.platform.storage.WorkspaceEnvironment.normalize(workspaceEnv)
        // 1. Persist the change
        chatHistoryDelegate.bindChatToWorkspace(chatId, workspace, normalizedEnv)

        // 持久化成功后，现有观察器按当前聊天协调预览；页面离开不取消已完成的绑定。
    }

    /** 解绑聊天的工作区 */
    suspend fun unbindChatFromWorkspace(chatId: String, expectedWorkspace: String, expectedEnvironment: String?) {
        workspaceEditors[expectedWorkspace to expectedEnvironment]?.let { editor ->
            check(editor.unsavedFiles.isEmpty() && editor.savingFiles.isEmpty() && !editor.isRestoring) {
                context.getString(R.string.workspace_unbind_save_first)
            }
        }
        // 1. Persist the change
        chatHistoryDelegate.unbindChatFromWorkspace(chatId, expectedWorkspace, expectedEnvironment)
    }

    suspend fun renameWorkspace(
        chatId: String,
        newWorkspaceName: String
    ): WorkspaceRenameResult {
        val result = chatHistoryDelegate.renameWorkspaceAndChat(chatId, newWorkspaceName)
        try {
            prepareWorkspaceServerForCurrentChat(chatId)
            if (currentChatId.value == chatId) refreshWebView()
        } catch (error: CancellationException) {
            throw error
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to refresh workspace after rename", e)
            uiStateDelegate.showErrorMessage(
                context.getString(R.string.chat_update_workspace_server_failed, e.message ?: "")
            )
        }
        return result
    }

    /** 在工作区中执行命令（来自 config.json 按钮） */
    @RequiresApi(Build.VERSION_CODES.O)
    internal fun executeCommandInWorkspace(command: CommandConfig, workspacePath: String, loadedConfiguration: LoadedWorkspaceConfiguration) {
        val toolName = command.tool?.trim().orEmpty()
        if (toolName.isNotEmpty()) {
            executeWorkspaceTool(command, workspacePath, toolName, loadedConfiguration)
            return
        }

        val commandText = command.command?.trim().orEmpty()
        if (commandText.isBlank()) {
            uiStateDelegate.showErrorMessage(
                context.getString(R.string.chat_execute_command_failed, "No command/tool configured")
            )
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_terminal_requires_android_8))
            return
        }
        val terminalInstance = terminal ?: return
        val preparedCommand = try {
            workspaceShellCommand(workspacePath, commandText, command.workingDir, command.shell)
        } catch (error: IllegalArgumentException) {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_execute_command_failed, error.message ?: ""))
            return
        }

        if (command.usesDedicatedSession) {
            executeBackgroundWorkspaceCommand(command, workspacePath, preparedCommand, loadedConfiguration)
            return
        }

        if (workspaceCommandExecutionJob?.isActive == true) {
            uiStateDelegate.showToast(context.getString(R.string.workspace_command_already_running))
            return
        }

        val workspaceEnv = loadedConfiguration.environment
        val executionId = java.util.UUID.randomUUID().toString()
        workspaceCommandExecutionJob = viewModelScope.launch {
            try {
                AppLogger.d(TAG, "Executing workspace command ${command.id}")
                
                val workspaceDir = File(workspacePath)

                // 使用工作区的共享会话
                var sharedSessionId = workspaceTerminalSessions[workspacePath to workspaceEnv]

                // 如果会话不存在或已关闭，创建新会话
                if (sharedSessionId == null || terminalInstance.terminalState.value.sessions.none { it.id == sharedSessionId }) {
                    val workspaceName = workspaceDir.name.take(4) // 只取前4位

                    sharedSessionId = terminalInstance.createSession("Workspace: $workspaceName")

                    // 保存会话 ID
                    workspaceTerminalSessions[workspacePath to workspaceEnv] = sharedSessionId

                    AppLogger.d(
                        TAG,
                        "Created new workspace terminal session $sharedSessionId for $workspacePath"
                    )
                }

                val activeSessionId = sharedSessionId
                verifyWorkspaceCommandEnvironment(workspaceEnv, loadedConfiguration.fileSystem)
                if (workspaceEnv.isNullOrBlank()) {
                    check(terminalInstance.terminalState.value.sessions.firstOrNull { it.id == activeSessionId }?.terminalType ==
                        com.ai.assistance.operit.terminal.provider.type.TerminalType.LOCAL) {
                        context.getString(R.string.workspace_command_requires_local_terminal)
                    }
                }

                _workspaceCommandExecutionState.value =
                    WorkspaceCommandExecutionState(
                        workspacePath = workspacePath,
                        commandLabel = command.label,
                        commandText = commandText,
                        sessionId = activeSessionId,
                        commandId = executionId,
                        usesDedicatedSession = command.usesDedicatedSession,
                        workspaceEnvironment = workspaceEnv
                    )

                terminalInstance.executeCommandFlow(activeSessionId, preparedCommand, executionId).collect { event ->
                    val currentState = _workspaceCommandExecutionState.value
                    if (currentState?.commandId != executionId) {
                        return@collect
                    }

                    if (event.isCompleted) {
                        _workspaceCommandExecutionState.value =
                            currentState.copy(
                                isRunning = false,
                                isCancelling = false,
                                exitCode = event.exitCode
                            )
                        notifyWorkspacePreviewRefresh(
                            workspacePath = workspacePath,
                            workspaceEnv = workspaceEnv,
                            affectedPaths = listOf(workspacePath),
                            source = "workspace_command:${command.id}"
                        )
                    } else {
                        val appendedEntries = event.outputChunk.toWorkspaceCommandOutputEntries()
                        if (appendedEntries.isEmpty()) {
                            return@collect
                        }
                        _workspaceCommandExecutionState.value =
                            currentState.appendOutput(appendedEntries)
                    }
                }

                val currentState = _workspaceCommandExecutionState.value
                if (currentState?.commandId == executionId && !currentState.isVisible) {
                    _workspaceCommandExecutionState.value = null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to execute workspace command", e)
                val failedState = _workspaceCommandExecutionState.value
                if (failedState?.commandId == executionId) {
                    _workspaceCommandExecutionState.value = failedState.copy(isRunning = false, isCancelling = false)
                }
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_execute_command_failed, e.message ?: "")
                )
            } finally {
                workspaceCommandExecutionJob = null
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun executeBackgroundWorkspaceCommand(
        command: CommandConfig,
        workspacePath: String,
        preparedCommand: String,
        loadedConfiguration: LoadedWorkspaceConfiguration
    ) {
        val launchKey = workspacePath to command.id
        if (!workspaceDedicatedLaunches.add(launchKey)) {
            uiStateDelegate.showToast(context.getString(R.string.workspace_command_already_running))
            return
        }
        val launchChatId = currentChatId.value
        val workspaceEnv = loadedConfiguration.environment
        viewModelScope.launch {
            try {
                AppLogger.d(TAG, "Starting dedicated workspace command ${command.id}")

                val terminalInstance = terminal ?: run {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_terminal_requires_android_8))
                    return@launch
                }
                val sessionTitle = command.sessionTitle ?: command.label
                val dedicatedSessionId = terminalInstance.createSession(sessionTitle)

                if (workspaceEnv.isNullOrBlank()) {
                    check(terminalInstance.terminalState.value.sessions.firstOrNull { it.id == dedicatedSessionId }?.terminalType ==
                        com.ai.assistance.operit.terminal.provider.type.TerminalType.LOCAL) {
                        context.getString(R.string.workspace_command_requires_local_terminal)
                    }
                }
                verifyWorkspaceCommandEnvironment(workspaceEnv, loadedConfiguration.fileSystem)
                terminalInstance.sendInputAndWait(dedicatedSessionId, preparedCommand + "\r")
                if (currentChatId.value == launchChatId) {
                    terminalInstance.switchToSession(dedicatedSessionId)
                    openAiComputerForTerminalSession()
                }

                AppLogger.d(
                    TAG,
                    "Background workspace command started in dedicated terminal session $dedicatedSessionId"
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to execute background workspace command", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_execute_command_failed, e.message ?: "")
                )
            } finally { workspaceDedicatedLaunches.remove(launchKey) }
        }
    }

    private fun openAiComputerForTerminalSession() {
        setPanelMode(ChatPanelMode.TERMINAL)
    }

    fun dismissWorkspaceCommandExecutionDialog(workspacePath: String) {
        val currentState = _workspaceCommandExecutionState.value ?: return
        if (currentState.workspacePath != workspacePath) {
            return
        }
        _workspaceCommandExecutionState.value =
            if (currentState.isRunning) {
                currentState.copy(isVisible = false)
            } else {
                null
            }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun cancelWorkspaceCommandExecution() {
        val currentState = _workspaceCommandExecutionState.value ?: return
        if (!currentState.isRunning || currentState.isCancelling || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }

        _workspaceCommandExecutionState.value = currentState.copy(isCancelling = true)
        viewModelScope.launch {
            try {
                val result = terminal?.cancelCommand(currentState.sessionId, currentState.commandId, 3_000L)
                if (result?.settled != true && _workspaceCommandExecutionState.value?.commandId == currentState.commandId) {
                    _workspaceCommandExecutionState.value = _workspaceCommandExecutionState.value?.copy(isCancelling = false)
                    uiStateDelegate.showErrorMessage(context.getString(R.string.workspace_command_cancel_unconfirmed))
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (_workspaceCommandExecutionState.value?.commandId == currentState.commandId) {
                    _workspaceCommandExecutionState.value = _workspaceCommandExecutionState.value?.copy(isCancelling = false)
                    uiStateDelegate.showErrorMessage(context.getString(R.string.workspace_command_cancel_unconfirmed))
                }
            }
        }
    }

    private fun executeWorkspaceTool(command: CommandConfig, workspacePath: String, toolName: String, loadedConfiguration: LoadedWorkspaceConfiguration) {
        val workspaceEnv = loadedConfiguration.environment
        val launchKey = Triple(workspacePath, workspaceEnv, command.id)
        if (!workspaceToolLaunches.add(launchKey)) {
            uiStateDelegate.showToast(context.getString(R.string.workspace_command_already_running))
            return
        }
        viewModelScope.launch {
            try {
                if (loadedConfiguration.fileSystem != null) {
                    check(withContext(Dispatchers.IO) { currentLinuxWorkspaceFileSystem() === loadedConfiguration.fileSystem }) {
                        context.getString(R.string.workspace_command_environment_changed)
                    }
                    // 任意工具的环境语义由其参数合同决定，不能静默猜测或覆盖它。
                    check(command.toolParameters.keys.none(::isPathLikeToolParameter) ||
                        command.toolParameters["environment"]?.equals(workspaceEnv, ignoreCase = true) == true) {
                        context.getString(R.string.workspace_tool_environment_required)
                    }
                }
                val workspaceDir = File(workspacePath)
                val toolParameters = command.toolParameters.map { (name, value) ->
                    ToolParameter(
                        name = name,
                        value = resolveWorkspaceToolParameterValue(name, value, workspaceDir)
                    )
                }
                val tool = AITool(
                    name = toolName,
                    parameters = toolParameters,
                    description = "Workspace action: ${command.label}"
                )

                AppLogger.d(TAG, "Executing workspace tool: $toolName with ${toolParameters.size} params")
                val result = withContext(Dispatchers.IO) { toolHandler.executeTool(tool) }

                if (!result.success) {
                    uiStateDelegate.showErrorMessage(
                        context.getString(
                            R.string.chat_execute_command_failed,
                            result.error ?: "Tool execution failed"
                        )
                    )
                } else {
                    val affectedPaths =
                        when (val data = result.result) {
                            is FileOperationData -> listOf(data.path)
                            else -> listOf(workspacePath)
                        }
                    notifyWorkspacePreviewRefresh(
                        workspacePath = workspacePath,
                        workspaceEnv = workspaceEnv,
                        affectedPaths = affectedPaths,
                        source = "workspace_tool:$toolName"
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to execute workspace tool", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_execute_command_failed, e.message ?: "")
                )
            } finally { workspaceToolLaunches.remove(launchKey) }
        }
    }

    private fun resolveWorkspaceToolParameterValue(name: String, rawValue: String, workspaceDir: File): String {
        val workspacePath = workspaceDir.absolutePath
        val expanded = rawValue
            .replace("${'$'}WORKSPACE", workspacePath)
            .replace("${'$'}{WORKSPACE}", workspacePath)

        if (!isPathLikeToolParameter(name)) {
            return expanded
        }

        val trimmed = expanded.trim()
        if (trimmed.isEmpty() || trimmed.contains("://")) {
            return expanded
        }

        val file = File(trimmed)
        if (file.isAbsolute) {
            return trimmed
        }

        return File(workspaceDir, trimmed).absolutePath
    }

    private fun isPathLikeToolParameter(name: String): Boolean {
        val lowered = name.lowercase()
        return lowered.contains("path") || lowered.contains("file") || lowered.contains("dir")
    }

    suspend fun moveChat(move: com.kiyori.data.repository.ChatOrderMove) =
        chatHistoryDelegate.moveChat(move)

    /** 创建新分组（通过创建新聊天实现） */
    suspend fun createGroupAwait(groupName: String, characterCardName: String?, characterGroupId: String?) =
        chatHistoryDelegate.createGroupAwait(groupName, characterCardName, characterGroupId)

    /** 重命名分组 */
    suspend fun renameChatGroup(target: com.kiyori.data.repository.ChatGroupTarget, newName: String) {
        chatHistoryDelegate.renameChatGroup(target, newName)
    }

    suspend fun deleteChatGroup(target: com.kiyori.data.repository.ChatGroupTarget, deleteChats: Boolean) = viewModelScope.async {
        try {
            chatHistoryDelegate.deleteChatGroup(target, deleteChats).forEach(pendingMessageQueueStore::removeChat)
        } catch (partial: com.kiyori.data.repository.ChatGroupCleanupException) {
            partial.deletedChatIds.forEach(pendingMessageQueueStore::removeChat)
            throw partial
        }
    }.await()

    fun onWorkspaceButtonClick() {
        toggleWebView()
    }

    fun onAiComputerButtonClick() {
        toggleAiComputer()
    }

    fun onConversationDetailsButtonClick() {
        if (conversationDetailsOpenJob?.isActive == true) {
            conversationDetailsOpenJob?.cancel()
            return
        }
        val openingPanelGeneration = panelGeneration
        conversationDetailsOpenJob = viewModelScope.launch {
            try {
                if (_panelMode.value == ChatPanelMode.DETAILS) {
                    setPanelMode(ChatPanelMode.CHAT)
                    return@launch
                }
                val chatId = awaitWorkspaceChatId() ?: return@launch
                openConversationDetails(chatId, openingPanelGeneration)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "打开对话详情失败", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(
                        R.string.conversation_audit_open_failed,
                        e.message.orEmpty(),
                    )
                )
            }
        }
    }

    /** 历史入口固定目标并等待切换；不能复用顶栏的 toggle，否则已打开详情时会反向关闭。 */
    suspend fun openConversationDetailsFromHistory(chatId: String): Boolean {
        conversationDetailsOpenJob?.cancel()
        val openingPanelGeneration = panelGeneration
        if (!switchChatAwait(chatId)) return false
        if (panelGeneration != openingPanelGeneration) return false
        return openConversationDetails(chatId, openingPanelGeneration)
    }

    private suspend fun openConversationDetails(chatId: String, openingPanelGeneration: Long): Boolean {
        currentCoroutineContext().ensureActive()
        if (currentChatId.value != chatId || panelGeneration != openingPanelGeneration) return false
        // 先展示概览和任务，再按会话加载历史。预读的消息会被分页观察器清空并重复加载。
        setPanelMode(ChatPanelMode.DETAILS)
        return true
    }

    /**
     * 详情页只加载最近一页历史事件，并通过最后事件观察器增量拉取新事件。
     *
     * 不能直接长期 collect 全表：审计是永久记录，长对话的事件数量没有固定上限；分页边界必须
     * 位于 ViewModel/Repository，而不是只依赖 LazyColumn 做视觉虚拟化。
     */
    private fun startConversationAuditPaging() {
        conversationAuditPagingJob?.cancel()
        conversationDetailsMessagesJob?.cancel()
        conversationAuditPagingJob = viewModelScope.launch {
            combine(chatHistoryDelegate.currentChatId, _panelMode) { chatId, panel ->
                chatId.takeIf { panel == ChatPanelMode.DETAILS }
            }.distinctUntilChanged().collectLatest { chatId ->
                conversationAuditPagingGeneration++
                conversationDetailsMessagesJob?.cancel()
                _currentConversationAuditEvents.value = emptyList()
                _currentConversationAuditMessages.value = emptyList()
                _hasOlderConversationAuditEvents.value = false
                _isLoadingOlderConversationAuditEvents.value = false
                _currentConversationAuditStoredBytes.value = 0L
                _conversationAuditStateChatId.value = chatId
                _conversationAuditLoadError.value = null
                _conversationMessagesLoadError.value = null
                _isLoadingConversationAudit.value = chatId != null
                _isLoadingConversationMessages.value = chatId != null
                if (chatId == null) {
                    return@collectLatest
                }
                // 轨道 1：独立并发加载「消息」列表，彻底不被审计重建或审计写锁阻塞。
                conversationDetailsMessagesJob = viewModelScope.launch {
                    try {
                        val messages = withContext(Dispatchers.IO) {
                            chatHistoryDelegate.getChatHistory(chatId)
                        }
                        currentCoroutineContext().ensureActive()
                        if (currentChatId.value == chatId && _panelMode.value == ChatPanelMode.DETAILS) {
                            _currentConversationAuditMessages.value = messages
                            _conversationMessagesLoadError.value = null
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        AppLogger.e(TAG, "加载对话消息快照失败", error)
                        if (currentChatId.value == chatId) {
                            _conversationMessagesLoadError.value =
                                context.getString(R.string.conversation_audit_load_failed)
                        }
                    } finally {
                        if (currentChatId.value == chatId) {
                            _isLoadingConversationMessages.value = false
                        }
                    }
                }
                // 轨道 2：独立加载「审计」分页与增量事件流。
                try {
                    withContext(Dispatchers.IO) { conversationAuditRepository.reconstructLegacyAuditIfNeeded(chatId) }
                    currentCoroutineContext().ensureActive()
                    val latestPage =
                        conversationAuditRepository.getEventPage(
                            chatId = chatId,
                            beforeSequenceExclusive = null,
                            limit = CONVERSATION_AUDIT_EVENT_PAGE_SIZE,
                        )
                    currentCoroutineContext().ensureActive()
                    _currentConversationAuditEvents.value =
                        latestPage.sortedBy { event -> event.sequenceNumber }
                    _hasOlderConversationAuditEvents.value =
                        latestPage.minOfOrNull { event -> event.sequenceNumber }?.let { sequence ->
                            sequence > 1L
                        } == true
                    val storedBytes = conversationAuditRepository.getStoredPayloadBytesForChat(chatId)
                    currentCoroutineContext().ensureActive()
                    if (currentChatId.value != chatId) return@collectLatest
                    _currentConversationAuditStoredBytes.value = storedBytes
                    _isLoadingConversationAudit.value = false

                    conversationAuditRepository.observeLastEvent(chatId).collect { lastEvent ->
                        val currentLastSequence =
                            _currentConversationAuditEvents.value.lastOrNull()?.sequenceNumber ?: 0L
                        if (
                            lastEvent != null &&
                                lastEvent.sequenceNumber > currentLastSequence &&
                                chatHistoryDelegate.currentChatId.value == chatId
                        ) {
                            val appended =
                                conversationAuditRepository.getEventsAfterSequence(
                                    chatId = chatId,
                                    afterSequenceExclusive = currentLastSequence,
                                )
                            if (
                                appended.isNotEmpty() &&
                                    chatHistoryDelegate.currentChatId.value == chatId
                            ) {
                                _currentConversationAuditEvents.value =
                                    (_currentConversationAuditEvents.value + appended)
                                        .distinctBy { event -> event.eventId }
                                        .sortedBy { event -> event.sequenceNumber }
                                if (
                                    _panelMode.value == ChatPanelMode.DETAILS &&
                                        appended.any(::auditEventChangesConversationProjection)
                                ) {
                                    val messages = withContext(Dispatchers.IO) {
                                        chatHistoryDelegate.getChatHistory(chatId)
                                    }
                                    currentCoroutineContext().ensureActive()
                                    if (currentChatId.value != chatId) return@collect
                                    _currentConversationAuditMessages.value = messages
                                }
                                val bytes = conversationAuditRepository.getStoredPayloadBytesForChat(chatId)
                                currentCoroutineContext().ensureActive()
                                if (currentChatId.value == chatId) _currentConversationAuditStoredBytes.value = bytes
                            }
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    AppLogger.e(TAG, "加载对话审计失败", error)
                    if (currentChatId.value == chatId) {
                        _isLoadingConversationAudit.value = false
                        _conversationAuditLoadError.value = context.getString(R.string.conversation_audit_load_failed)
                    }
                }
            }
        }
    }

    fun retryConversationAuditLoading() = startConversationAuditPaging()

    private fun auditEventChangesConversationProjection(
        event: ConversationAuditEventEntity,
    ): Boolean =
        event.eventType in
            setOf(
                "PROVIDER_REQUEST_SUBMITTED",
                "ASSISTANT_PROJECTION_UPDATED",
                "MESSAGE_REVISED",
                "VARIANT_CREATED",
                "VARIANT_SELECTED",
                "VARIANT_DELETED",
                "MESSAGE_DELETED",
                "MESSAGES_ROLLED_BACK",
                "HISTORICAL_MESSAGE_RECONSTRUCTED",
                "HISTORICAL_VARIANT_RECONSTRUCTED",
            )

    fun loadOlderConversationAuditEvents() {
        val chatId = currentChatId.value ?: return
        if (_conversationAuditStateChatId.value != chatId) return
        val generation = conversationAuditPagingGeneration
        if (
            _isLoadingOlderConversationAuditEvents.value ||
                !_hasOlderConversationAuditEvents.value
        ) {
            return
        }
        _isLoadingOlderConversationAuditEvents.value = true
        viewModelScope.launch {
            try {
                val firstSequence =
                    _currentConversationAuditEvents.value.firstOrNull()?.sequenceNumber
                        ?: return@launch
                val olderPage =
                    conversationAuditRepository.getEventPage(
                        chatId = chatId,
                        beforeSequenceExclusive = firstSequence,
                        limit = CONVERSATION_AUDIT_EVENT_PAGE_SIZE,
                    )
                if (currentChatId.value != chatId || generation != conversationAuditPagingGeneration) {
                    return@launch
                }
                _currentConversationAuditEvents.value =
                    (olderPage.sortedBy { event -> event.sequenceNumber } +
                            _currentConversationAuditEvents.value)
                        .distinctBy { event -> event.eventId }
                        .sortedBy { event -> event.sequenceNumber }
                _hasOlderConversationAuditEvents.value =
                    olderPage.minOfOrNull { event -> event.sequenceNumber }?.let { sequence ->
                        sequence > 1L
                    } == true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "加载更早的对话审计事件失败", e)
                if (generation != conversationAuditPagingGeneration) return@launch
                uiStateDelegate.showErrorMessage(
                    context.getString(
                        R.string.conversation_audit_load_older_failed,
                        e.message.orEmpty(),
                    )
                )
            } finally {
                if (generation == conversationAuditPagingGeneration) _isLoadingOlderConversationAuditEvents.value = false
            }
        }
    }

    fun closeActiveChatPanel(): Boolean {
        if (_panelMode.value == ChatPanelMode.CHAT) {
            return false
        }
        setPanelMode(ChatPanelMode.CHAT)
        return true
    }

    suspend fun loadConversationAuditPayloads(
        eventId: String,
    ) =
        try {
            conversationAuditRepository.loadEventPayloads(eventId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "加载对话审计 payload 失败: eventId=$eventId", e)
            throw e
        }

    suspend fun searchConversationAudit(chatId: String, query: String, beforeSequence: Long?) =
        conversationAuditRepository.searchEventPage(chatId, query, beforeSequence)

    suspend fun addConversationAuditAnnotation(chatId: String, text: String): Boolean {
        return try {
            check(currentChatId.value == chatId) { context.getString(R.string.chat_draft_changed_before_send) }
            require(text.isNotBlank())
            conversationAuditRepository.appendUserAnnotation(chatId, text.trim())
            if (currentChatId.value == chatId) {
                uiStateDelegate.showToast(context.getString(R.string.conversation_audit_annotation_added))
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "添加对话审计注释失败", e)
            uiStateDelegate.showErrorMessage(context.getString(R.string.conversation_audit_annotation_failed, e.message.orEmpty()))
            false
        }
    }

    suspend fun exportCurrentConversationAudit(
        chatId: String,
        format: ConversationAuditExportFormat =
            ConversationAuditExportFormat.AI_DIAGNOSTICS_MARKDOWN,
        onProgress: (ConversationAuditExportProgress) -> Unit = {},
    ): Boolean {
        return try {
            check(currentChatId.value == chatId) { context.getString(R.string.chat_draft_changed_before_send) }
            val result = conversationAuditExporter.export(chatId, format, onProgress)
            uiStateDelegate.showToast(context.getString(R.string.conversation_audit_exported, result.eventCount, result.file.absolutePath))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: ConversationAuditExportRecordingException) {
            AppLogger.e(TAG, "审计导出文件已生成但完成记录失败", e)
            uiStateDelegate.showErrorMessage(context.getString(R.string.conversation_audit_export_recording_failed, e.exportedFile.absolutePath))
            false
        } catch (e: Exception) {
            AppLogger.e(TAG, "导出对话审计失败", e)
            uiStateDelegate.showErrorMessage(context.getString(R.string.conversation_audit_export_failed, e.message.orEmpty()))
            false
        }
    }

    // AI电脑控制方法
    fun toggleAiComputer() {
        viewModelScope.launch {
            val newShowState = _panelMode.value != ChatPanelMode.TERMINAL
            setPanelMode(
                if (newShowState) ChatPanelMode.TERMINAL else ChatPanelMode.CHAT
            )
            
            if (newShowState) {
                // 初始化AI电脑管理器
                try {
                    AppLogger.d(TAG, "AI电脑已启动")
                } catch (e: Exception) {
                    AppLogger.e(TAG, "启动AI电脑失败", e)
                    setPanelMode(ChatPanelMode.CHAT)
                    uiStateDelegate.showErrorMessage(
                        context.getString(R.string.chat_start_ai_computer_failed, e.message ?: "")
                    )
                }
            } else {
                AppLogger.d(TAG, "AI电脑已关闭")
            }
        }
    }

    private fun setPanelMode(mode: ChatPanelMode) {
        panelGeneration++
        if (mode != ChatPanelMode.WORKSPACE) {
            workspaceReturnPanel = null
        }
        _panelMode.value = mode
        savedStateHandle[PANEL_MODE_STATE_KEY] = mode.name
    }

    /** 初始化语音服务 */
    private fun initializeVoiceService() {
        // 监听TTS服务类型和配置的变化
        viewModelScope.launch {
            combine(
                speechServicesPreferences.ttsServiceTypeFlow,
                speechServicesPreferences.ttsHttpConfigFlow
            ) { type, config ->
                type to config
            }.collect { (type, _) ->
                try {
                    AppLogger.d(TAG, "TTS配置变化，重新初始化语音服务: type=$type")

                    val initialized = recreateVoiceService()
                    if (!initialized) {
                        AppLogger.w(TAG, "语音服务初始化失败")
                    } else {
                        AppLogger.i(TAG, "语音服务初始化成功")
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "初始化语音服务时出错", e)
                }
            }
        }
    }

    private suspend fun recreateVoiceService(): Boolean {
        voiceService?.let { service -> speechSubmissions.stop { service.stop() } }
        voiceStateCollectionJob?.cancel()
        VoiceServiceFactory.resetInstance()
        val currentVoiceService = VoiceServiceFactory.getInstance(context)
        voiceService = currentVoiceService
        val initialized = currentVoiceService.initialize()
        if (initialized) {
            observeVoiceState(currentVoiceService)
        } else {
            _isPlaying.value = false
            _isSpeechSessionActive.value = false
            _isSpeechPaused.value = false
        }
        return initialized
    }

    private suspend fun ensureActiveVoiceService(): VoiceService? {
        val latestVoiceService = VoiceServiceFactory.getInstance(context)
        if (voiceService !== latestVoiceService) {
            AppLogger.d(TAG, "检测到TTS服务实例已切换，更新聊天页引用")
            voiceStateCollectionJob?.cancel()
            voiceService = latestVoiceService
            logSpeechState("voiceService.swap", "provider=${latestVoiceService.javaClass.simpleName}")
        }

        val currentVoiceService = voiceService ?: return null
        logSpeechState("voiceService.ensure", "provider=${currentVoiceService.javaClass.simpleName} initialized=${currentVoiceService.isInitialized}")
        if (!currentVoiceService.isInitialized) {
            val initialized = currentVoiceService.initialize()
            logSpeechState("voiceService.initializeResult", "provider=${currentVoiceService.javaClass.simpleName} initialized=$initialized")
            if (!initialized) {
                return null
            }
        }

        if (voiceStateCollectionJob?.isActive != true) {
            observeVoiceState(currentVoiceService)
        }
        return currentVoiceService
    }

    private fun cancelSpeechControlsHide(reason: String) {
        if (speechControlsHideJob?.isActive == true) {
            speechControlsHideJob?.cancel()
            logSpeechState("cancelHide", "reason=$reason")
        }
        speechControlsHideJob = null
    }

    private fun observeVoiceState(service: VoiceService) {
        voiceStateCollectionJob?.cancel()
        cancelSpeechControlsHide("observeVoiceState.restart provider=${service::class.java.simpleName}")
        voiceStateCollectionJob = viewModelScope.launch {
            service.speakingStateFlow.collect { isSpeaking ->
                _isPlaying.value = isSpeaking
                logSpeechState(
                    event = "speakingStateFlow",
                    extra = "provider=${service::class.java.simpleName} emitted=$isSpeaking"
                )
                if (isSpeaking || !_isSpeechSessionActive.value || _isSpeechPaused.value || isAutoReadEnabled.value) {
                    cancelSpeechControlsHide(
                        "stateChanged provider=${service::class.java.simpleName} emitted=$isSpeaking"
                    )
                    return@collect
                }

                cancelSpeechControlsHide("reschedule provider=${service::class.java.simpleName}")
                logSpeechState("scheduleHide", "reason=idle provider=${service::class.java.simpleName} delayMs=3000")
                speechControlsHideJob = viewModelScope.launch {
                    delay(3000)
                    if (!_isPlaying.value && _isSpeechSessionActive.value && !_isSpeechPaused.value && !isAutoReadEnabled.value) {
                        _isSpeechSessionActive.value = false
                        logSpeechState("hideControls", "reason=idleTimeout provider=${service::class.java.simpleName}")
                    } else {
                        logSpeechState("skipHide", "reason=stateChangedDuringDelay provider=${service::class.java.simpleName}")
                    }
                }
            }
        }
    }

    /** 朗读消息内容 */
    fun speakMessage(message: String) {
        speechSubmissions.submit(ChatSpeechSubmissions.Block(message, interrupt = true, automatic = false))
    }

    fun speakMessage(message: String, interrupt: Boolean) {
        speechSubmissions.submit(ChatSpeechSubmissions.Block(message, interrupt, automatic = true))
    }

    /** 返回待提示的失败资源，成功时返回 null。 */
    private suspend fun playSpeechBlock(
        block: ChatSpeechSubmissions.Block,
        beforeSubmit: suspend () -> Unit,
    ): Int? {
        val (message, interrupt, automatic) = block
        cancelSpeechControlsHide("newSpeak")
        val currentVoiceService = ensureActiveVoiceService()
        currentCoroutineContext().ensureActive()
        _isSpeechSessionActive.value = true
        logSpeechState(
            "speakMessage.start",
            "interrupt=$interrupt provider=${currentVoiceService?.javaClass?.simpleName} rawLen=${message.length}"
        )
        if (currentVoiceService == null) {
            _isSpeechSessionActive.value = false
            logSpeechState("speakMessage.abort", "reason=noVoiceService")
            AppLogger.e(TAG, "语音服务不可用")
            return R.string.chat_voice_service_init_failed
        }

        val cleanerRegexs = speechServicesPreferences.ttsCleanerRegexsFlow.first()
        // 先按专用语音管道剥离思考/工具/协议元数据与可视化原始 JSON，再应用用户自定义清洗正则（修复 B06）。
        val cleanedText = TtsCleaner.cleanForSpeech(message, cleanerRegexs)
        val cleanMessage = WaifuMessageProcessor.cleanContentForWaifu(cleanedText)
        AppLogger.d(
            TAG,
            "speech[cleaned] rawLen=${message.length} cleanedLen=${cleanedText.length} finalLen=${cleanMessage.length}"
        )

        if (cleanMessage.isBlank()) {
            AppLogger.d(TAG, "朗读内容为空，跳过请求")
            _isSpeechSessionActive.value = false
            logSpeechState("speakMessage.abort", "reason=blankAfterClean")
            uiStateDelegate.showToast(context.getString(R.string.chat_speak_empty_content))
            return null
        }

        val segments = TtsSegmenter.splitAdaptive(cleanMessage)
        AppLogger.d(TAG, "speech[segments] count=${segments.size} lengths=${segments.joinToString(prefix = "[", postfix = "]") { it.length.toString() }}")
        suspend fun awaitResume() {
            beforeSubmit()
            if (voiceService !== currentVoiceService) throw CancellationException("语音服务已切换")
        }

        val queued = if (automatic) null else currentVoiceService as? QueuedSpeechService
        val played =
            if (queued != null) {
                // 仅独占整条消息的手动朗读预取后续句。
                BoundedSpeechPrefetch().run(count = segments.size, beforeSubmit = { awaitResume() }) { index ->
                    queued.enqueueSentence(
                        text = segments[index],
                        rate = null,
                        interrupt = index == 0 && interrupt,
                    ).also {
                        AppLogger.d(
                            TAG,
                            "speech[enqueue] index=$index/${segments.lastIndex} interrupt=${index == 0 && interrupt} len=${segments[index].length}"
                        )
                    }
                }
            } else {
                // 自动朗读和没有提交句柄的引擎均逐句提交。
                // 系统 TTS 的 speak() 提交即返回，自身按 QUEUE_ADD 排队，句间无同步合成等待。
                var isFirstSegment = true
                var allPlayed = true
                for ((index, segment) in segments.withIndex()) {
                    awaitResume()
                    AppLogger.d(
                        TAG,
                        "speech[segmentSpeak] index=$index/${segments.lastIndex} interrupt=${if (isFirstSegment) interrupt else false} len=${segment.length}"
                    )
                    val success = currentVoiceService.speak(
                        text = segment,
                        interrupt = if (isFirstSegment) interrupt else false,
                        rate = null,
                        pitch = null
                    )
                    AppLogger.d(TAG, "speech[segmentResult] index=$index success=$success provider=${currentVoiceService.javaClass.simpleName}")
                    if (!success) {
                        logSpeechState("segmentFailed", "index=$index")
                        allPlayed = false
                        break
                    }
                    isFirstSegment = false
                }
                allPlayed
            }

        currentCoroutineContext().ensureActive()
        if (voiceService !== currentVoiceService) throw CancellationException("语音服务已切换")
        return if (played) null else R.string.chat_speak_failed
    }

    private fun reportSpeechFailure(message: Int, cause: Exception?) {
        _isSpeechSessionActive.value = false
        logSpeechState("speakMessage.failed", "type=${cause?.javaClass?.simpleName} resource=$message")
        uiStateDelegate.showToast(context.getString(message))
    }

    private suspend fun stopFailedSpeech() {
        try {
            voiceService?.stop()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            logSpeechState("segmentStopFailed", "type=${e::class.java.simpleName}")
        }
    }

    /** 停止朗读 */
    fun stopSpeaking() {
        viewModelScope.launch {
            try {
                logSpeechState("stopSpeaking.request")
                cancelSpeechControlsHide("stopSpeaking")
                val service = voiceService
                _isSpeechSessionActive.value = false
                speechSubmissions.stop { service?.stop() }
                logSpeechState("stopSpeaking.done")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                logSpeechState("stopSpeaking.exception", "type=${e::class.java.simpleName} message=${e.message}")
                AppLogger.e(TAG, "停止朗读失败", e)
            }
        }
    }

    fun pauseSpeaking() {
        viewModelScope.launch {
            try {
                logSpeechState("pauseSpeaking.request")
                cancelSpeechControlsHide("pauseSpeaking")
                val service = voiceService ?: return@launch
                val success = speechSubmissions.setPaused(true) {
                    service === voiceService && service.pause() && service === voiceService
                }
                if (success) {
                    _isSpeechSessionActive.value = true
                    cancelSpeechControlsHide("pauseSpeaking.done")
                    logSpeechState("pauseSpeaking.done", "success=true")
                } else {
                    logSpeechState("pauseSpeaking.done", "success=false")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                logSpeechState("pauseSpeaking.exception", "type=${e::class.java.simpleName} message=${e.message}")
                AppLogger.e(TAG, "暂停朗读失败", e)
            }
        }
    }

    fun resumeSpeaking() {
        viewModelScope.launch {
            try {
                logSpeechState("resumeSpeaking.request")
                cancelSpeechControlsHide("resumeSpeaking")
                val service = voiceService ?: return@launch
                val success = speechSubmissions.setPaused(false) {
                    service === voiceService && service.resume() && service === voiceService
                }
                if (success) {
                    _isSpeechSessionActive.value = true
                    logSpeechState("resumeSpeaking.done", "success=true")
                } else {
                    logSpeechState("resumeSpeaking.done", "success=false")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                logSpeechState("resumeSpeaking.exception", "type=${e::class.java.simpleName} message=${e.message}")
                AppLogger.e(TAG, "继续朗读失败", e)
            }
        }
    }

    fun toggleAutoRead() {
        AppLogger.d(TAG, "speech[toggleAutoRead] before=${isAutoReadEnabled.value}")
        apiConfigDelegate.toggleAutoRead()
        // Stop speaking if auto-read is being turned off.
        // We check the new value directly from the delegate's state flow.
        viewModelScope.launch {
            // A small delay to allow the state flow to update, although it's often fast.
            delay(50)
            AppLogger.d(TAG, "speech[toggleAutoRead] after=${isAutoReadEnabled.value}")
            if (!isAutoReadEnabled.value) {
                stopSpeaking()
            }
        }
    }

    fun disableAutoRead() {
        if (isAutoReadEnabled.value) {
            AppLogger.d(TAG, "speech[disableAutoRead] current=true")
            apiConfigDelegate.toggleAutoRead() // This will set it to false
            stopSpeaking()
        }
    }

    fun enableAutoReadAndSpeak(content: String) {
        AppLogger.d(
            TAG,
            "speech[enableAutoReadAndSpeak] autoReadBefore=${isAutoReadEnabled.value} len=${content.length}"
        )
        if (!isAutoReadEnabled.value) {
            apiConfigDelegate.toggleAutoRead() // This will set it to true
        }
        speakMessage(content)
    }

    /** 设置回复目标消息（CHAT-01：绑定到当前对话，切换对话自动隔离） */
    fun setReplyToMessage(message: ChatMessage) {
        val activeChatId = currentChatId.value
        synchronized(replyToMessageLock) {
            if (activeChatId != null) {
                replyToMessageByChatId[activeChatId] = message
            }
            _replyToMessage.value = message
        }
    }

    /** 清除回复状态 */
    fun clearReplyToMessage(chatId: String? = currentChatId.value) {
        synchronized(replyToMessageLock) {
            if (chatId != null) {
                replyToMessageByChatId.remove(chatId)
            }
            if (chatId == null || chatId == currentChatId.value) {
                _replyToMessage.value = null
            }
        }
    }

    fun clearAttachmentsForChat(chatId: String, expectedAttachments: List<AttachmentInfo>? = null): Boolean =
        attachmentDelegate.clearAttachmentsForChat(chatId, expectedAttachments)

    fun manuallyUpdateMemory() {
        messageCoordinationDelegate.manuallyUpdateMemory()
    }

    fun enqueueSelectedMessagesForMemoryAutoSave(
        messages: List<ChatMessage>,
        targetChatId: String? = null,
    ) {
        messageCoordinationDelegate.enqueueSelectedMessagesForMemoryAutoSave(
            selectedMessages = messages,
            targetChatId = targetChatId ?: currentChatId.value,
        )
    }

    fun manuallySummarizeConversation() {
        messageCoordinationDelegate.manuallySummarizeConversation()
    }

}
