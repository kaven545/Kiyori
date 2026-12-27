package com.kiyori.feature.chat.components

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.InputChip
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.PreviewState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.ui.features.chat.webview.workspace.WorkspaceBackupManager
import com.kiyori.app.ai.AiHomeQuickAction
import com.kiyori.app.ai.PendingAiHomeActionHandler
import com.kiyori.app.ai.components.LocalKiyoriAiHostSystemBackEnabled
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.calculateKiyoriDrawerWidthDp
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.chat.components.MessageEditor
import com.kiyori.feature.chat.components.style.bubble.BubbleImageStyleConfig
import com.kiyori.feature.chat.viewmodel.ChatHistoryDisplayMode
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriEdgeFadeVeil
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@SuppressLint("UnusedBoxWithConstraintsScope")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreenContent(
        registerShortcutReveal: ((() -> Unit)?) -> Unit,
        modifier: Modifier = Modifier,
        paddingValues: PaddingValues,
        bottomInset: Dp = 0.dp,
        actualViewModel: ChatViewModel,
        enableMessageDialogs: Boolean = true,
        showChatHistorySelector: Boolean,
        chatHistory: List<ChatMessage>,
        isLoading: Boolean,
        userMessageColor: Color,
        aiMessageColor: Color,
        userTextColor: Color,
        aiTextColor: Color,
        systemMessageColor: Color,
        systemTextColor: Color,
        thinkingBackgroundColor: Color,
        thinkingTextColor: Color,
        hasBackgroundImage: Boolean,
        editingMessageIndex: MutableState<Int?>,
        editingMessageContent: MutableState<String>,
        chatScreenGestureConsumed: Boolean,
        onChatScreenGestureConsumed: (Boolean) -> Unit,
        scrollState: ScrollState,
        autoScrollToBottom: Boolean,
        onAutoScrollToBottomChange: (Boolean) -> Unit,
        coroutineScope: CoroutineScope,
        chatHistories: List<ChatHistory>,
        currentChatId: String,
        chatHeaderTransparent: Boolean,
        chatHeaderHistoryIconColor: Int?,
          chatHeaderPipIconColor: Int?,
          chatHeaderOverlayMode: Boolean,
        chatStyle: ChatStyle,
        cursorUserBubbleLiquidGlass: Boolean = false,
        cursorUserBubbleWaterGlass: Boolean = false,
        bubbleUserBubbleLiquidGlass: Boolean = false,
        bubbleUserBubbleWaterGlass: Boolean = false,
        bubbleAiBubbleLiquidGlass: Boolean = false,
        bubbleAiBubbleWaterGlass: Boolean = false,
        historyListState: LazyListState,
        showCharacterSelector: Boolean,
        onShowCharacterSelectorChange: (Boolean) -> Unit,
        onSwitchCharacter: (CharacterSelectorTarget) -> Unit,
        onOpenCharacterSettings: () -> Unit,
        chatAreaHorizontalPadding: Float = 16f,
        bubbleUserImageStyle: BubbleImageStyleConfig? = null,
        bubbleAiImageStyle: BubbleImageStyleConfig? = null,
        bubbleUserRoundedCornersEnabled: Boolean = true,
        bubbleAiRoundedCornersEnabled: Boolean = true,
        bubbleUserContentPaddingLeft: Float = 12f,
        bubbleUserContentPaddingRight: Float = 12f,
        bubbleAiContentPaddingLeft: Float = 12f,
        bubbleAiContentPaddingRight: Float = 12f,
        showChatFloatingDotsAnimation: Boolean = true,
) {
    val density = LocalDensity.current
    var headerHeight by remember { mutableStateOf(0.dp) }

    // Multi-select mode state
    var isMultiSelectMode by remember(currentChatId) { mutableStateOf(false) }
    var selectedMessageTimestamps by remember(currentChatId) { mutableStateOf(setOf<Long>()) }
    val selectedMessageIndices = if (selectedMessageTimestamps.isEmpty()) {
        emptySet()
    } else {
        projectSelectedMessageIndices(
            chatHistory.map { it.timestamp }, selectedMessageTimestamps,
        )
    }
    fun selectMessageIndices(indices: Set<Int>) {
        selectedMessageTimestamps = indices.mapNotNull { chatHistory.getOrNull(it)?.timestamp }.toSet()
    }
    val selectableMessageIndices = remember(isMultiSelectMode, chatHistory) {
        if (!isMultiSelectMode) {
            emptySet()
        } else {
            chatHistory.mapIndexedNotNull { index, message ->
                if (message.sender == "user" || message.sender == "ai") index else null
            }.toSet()
        }
    }
    var isGeneratingImage by remember { mutableStateOf(false) }
    var showSharePreviewDialog by remember(currentChatId) { mutableStateOf(false) }
    var shareMessageSnapshot by remember(currentChatId) { mutableStateOf(emptyList<ChatMessage>()) }
    var showDeleteSelectedConfirmDialog by remember(currentChatId) { mutableStateOf(false) }
    var pendingDeleteTimestamps by remember(currentChatId) { mutableStateOf(setOf<Long>()) }
    var sharePreviewUri by remember { mutableStateOf<Uri?>(null) }
    var sharePreviewThinkingExpanded by remember { mutableStateOf(false) }
    var sharePreviewExpandThinkToolsGroups by remember { mutableStateOf(false) }
    var sharePreviewIncludeBackground by remember { mutableStateOf(hasBackgroundImage) }
    var sharePreviewBorderWidth by remember { mutableFloatStateOf(1.5f) }

    // Export state
    val context = LocalContext.current
    val observableResources = LocalResources.current
    var showExportPlatformDialog by remember(currentChatId) { mutableStateOf(false) }
    var showAndroidExportDialog by remember(currentChatId) { mutableStateOf(false) }
    var showWindowsExportDialog by remember(currentChatId) { mutableStateOf(false) }
    var showExportProgressDialog by remember(currentChatId) { mutableStateOf(false) }
    var showExportCompleteDialog by remember(currentChatId) { mutableStateOf(false) }
    var exportProgress by remember(currentChatId) { mutableFloatStateOf(0f) }
    var exportStatus by remember(currentChatId) { mutableStateOf("") }
    var exportSuccess by remember(currentChatId) { mutableStateOf(false) }
    var exportFilePath by remember(currentChatId) { mutableStateOf<String?>(null) }
    var exportErrorMessage by remember(currentChatId) { mutableStateOf<String?>(null) }
    var exportJob by remember(currentChatId) { mutableStateOf<Job?>(null) }
    var webContentDir by remember(currentChatId) { mutableStateOf<File?>(null) }
    DisposableEffect(currentChatId) { onDispose { exportJob?.cancel() } }
    var editingMessageType by remember { mutableStateOf<String?>(null) }
    var editingTarget by remember(currentChatId) { mutableStateOf<ChatMessage?>(null) }
    var pendingRollbackTimestamp by remember(currentChatId) { mutableStateOf<Long?>(null) }
    var pendingRewindTimestamp by remember(currentChatId) { mutableStateOf<Long?>(null) }
    var pendingRewindContent by remember { mutableStateOf<String?>(null) }
    var rollbackPreview by remember(currentChatId, pendingRollbackTimestamp) { mutableStateOf<List<WorkspaceBackupManager.WorkspaceFileChange>>(emptyList()) }
    var rewindPreview by remember(currentChatId, pendingRewindTimestamp) { mutableStateOf<List<WorkspaceBackupManager.WorkspaceFileChange>>(emptyList()) }
    var rollbackPreviewLoading by remember(currentChatId, pendingRollbackTimestamp) { mutableStateOf(true) }
    var rewindPreviewLoading by remember(currentChatId, pendingRewindTimestamp) { mutableStateOf(true) }
    var rollbackPreviewError by remember(currentChatId, pendingRollbackTimestamp) { mutableStateOf<String?>(null) }
    var rewindPreviewError by remember(currentChatId, pendingRewindTimestamp) { mutableStateOf<String?>(null) }
    val hasOlderDisplayHistory by actualViewModel.hasOlderDisplayHistory.collectAsState()
    val hasNewerDisplayHistory by actualViewModel.hasNewerDisplayHistory.collectAsState()
    val isLoadingDisplayWindow by actualViewModel.isLoadingDisplayWindow.collectAsState()
    val selectionReadState by actualViewModel.currentChatSelectionReadState.collectAsState()
    val chatWindowLoadFailure by actualViewModel.chatWindowLoadFailure.collectAsState()
    val workspaceRewindState by actualViewModel.workspaceRewindState.collectAsState()
    val workspaceRewindRunning = workspaceRewindState is com.kiyori.feature.chat.viewmodel.WorkspaceRewindState.Running
    val aiHostSystemBackEnabled = LocalKiyoriAiHostSystemBackEnabled.current

    BackHandler(enabled = aiHostSystemBackEnabled && isMultiSelectMode) {
        isMultiSelectMode = false
        selectedMessageTimestamps = emptySet()
    }

    // 回滚或编辑重发完成后自动关闭确认弹窗；失败时仍保留弹窗方便用户查看或取消重试。
    LaunchedEffect(workspaceRewindState, currentChatId) {
        when (val state = workspaceRewindState) {
            is com.kiyori.feature.chat.viewmodel.WorkspaceRewindState.Succeeded -> {
                if (!state.resend && state.chatId == currentChatId && pendingRollbackTimestamp == state.timestamp) {
                    pendingRollbackTimestamp = null
                }
                if (state.resend && state.chatId == currentChatId && pendingRewindTimestamp == state.timestamp) {
                    pendingRewindTimestamp = null
                    pendingRewindContent = null
                }
            }
            is com.kiyori.feature.chat.viewmodel.WorkspaceRewindState.Unknown -> {
                if (state.chatId == currentChatId && pendingRewindTimestamp == state.timestamp) {
                    pendingRewindTimestamp = null
                    pendingRewindContent = null
                }
            }
            else -> Unit
        }
    }
    
    // 监听朗读状态
    val isSpeechSessionActive by actualViewModel.isSpeechSessionActive.collectAsState()
    val isSpeechPaused by actualViewModel.isSpeechPaused.collectAsState()
    val isAutoReadEnabled by actualViewModel.isAutoReadEnabled.collectAsState()
    val currentUserDraft by actualViewModel.userMessage.collectAsState()
    val currentAttachments by actualViewModel.attachments.collectAsState()
    val showMentionSuggestions by actualViewModel.showMentionSuggestionPanel.collectAsState()
    val canShowStarterSuggestions =
        currentUserDraft.text.isBlank() &&
            currentAttachments.isEmpty() &&
            !showMentionSuggestions &&
            editingMessageIndex.value == null &&
            !isSpeechSessionActive
    LaunchedEffect(isSpeechSessionActive, isSpeechPaused, isAutoReadEnabled) {
        AppLogger.d(
            "ChatScreenContent",
            "speechControls session=$isSpeechSessionActive paused=$isSpeechPaused autoRead=$isAutoReadEnabled visible=${isSpeechSessionActive || isSpeechPaused || isAutoReadEnabled}"
        )
    }
    LaunchedEffect(currentChatId, pendingRollbackTimestamp) {
        val target = pendingRollbackTimestamp ?: return@LaunchedEffect
        try {
            rollbackPreview = actualViewModel.previewWorkspaceChangesForMessage(target)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.e("ChatScreenContent", "Failed to preview workspace rollback", error)
            rollbackPreviewError = observableResources.getString(R.string.workspace_rewind_preview_failed)
        } finally {
            rollbackPreviewLoading = false
        }
    }

    LaunchedEffect(currentChatId, pendingRewindTimestamp) {
        val target = pendingRewindTimestamp ?: return@LaunchedEffect
        try {
            rewindPreview = actualViewModel.previewWorkspaceChangesForMessage(target)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.e("ChatScreenContent", "Failed to preview workspace resend", error)
            rewindPreviewError = observableResources.getString(R.string.workspace_rewind_preview_failed)
        } finally {
            rewindPreviewLoading = false
        }
    }

    val clearEditingState = {
        editingMessageIndex.value = null
        editingTarget = null
        editingMessageContent.value = ""
        editingMessageType = null
    }

    val onSelectMessageToEditCallback = remember(currentChatId, editingMessageIndex, editingMessageContent) {
        { index: Int, message: ChatMessage, senderType: String ->
            editingTarget = message
            editingMessageIndex.value = index
            editingMessageContent.value = message.content
            editingMessageType = senderType
        }
    }

    val renderChatArea: @Composable (Dp) -> Unit = { chatTopPadding ->
        ChatArea(
            chatHistory = chatHistory,
            currentChatId = currentChatId,
            scrollState = scrollState,
            isLoading = isLoading,
            enableDialogs = enableMessageDialogs,
            userMessageColor = userMessageColor,
            aiMessageColor = aiMessageColor,
            userTextColor = userTextColor,
            aiTextColor = aiTextColor,
            systemMessageColor = systemMessageColor,
            systemTextColor = systemTextColor,
            thinkingBackgroundColor = thinkingBackgroundColor,
            thinkingTextColor = thinkingTextColor,
            hasBackgroundImage = hasBackgroundImage,
            modifier = Modifier.fillMaxSize(),
            onSelectMessageToEdit = onSelectMessageToEditCallback,
            onDeleteMessage = { index -> actualViewModel.deleteMessage(index) },
            onDeleteCurrentMessageVariant = { index ->
                actualViewModel.deleteCurrentMessageVariant(index)
            },
            onDeleteMessagesFrom = { index -> actualViewModel.deleteMessagesFrom(index) },
            onRollbackToMessage = { index -> pendingRollbackTimestamp = chatHistory.getOrNull(index)?.timestamp },
            onRegenerateMessage = { index -> actualViewModel.regenerateSingleAiMessage(index) },
            onSwitchMessageVariant = { index, targetVariantIndex ->
                actualViewModel.switchMessageVariant(index, targetVariantIndex)
            },
            onSpeakMessage = { content -> actualViewModel.speakMessage(content) },
            onAutoReadMessage = { content -> actualViewModel.enableAutoReadAndSpeak(content) },
            onReplyToMessage = { message ->
                actualViewModel.setReplyToMessage(message)
                PendingAiHomeActionHandler.request(AiHomeQuickAction.FOCUS_INPUT)
                PendingAiHomeActionHandler.markAiHomeReady()
            },
            onToggleFavoriteMessage = { timestamp, isFavorite ->
                actualViewModel.setMessageFavorite(
                    timestamp = timestamp,
                    isFavorite = isFavorite,
                    chatId = currentChatId,
                )
            },
            onCreateBranch = { timestamp -> actualViewModel.createBranch(timestamp) },
            onInsertSummary = { message -> actualViewModel.insertSummary(message) },
            onMentionRoleFromAvatar = { roleName -> actualViewModel.insertRoleMention(roleName) },
            onAskAiAboutSelectedText = { selectedText ->
                actualViewModel.quoteSelectedTextToInput(selectedText)
                PendingAiHomeActionHandler.request(AiHomeQuickAction.FOCUS_INPUT)
                PendingAiHomeActionHandler.markAiHomeReady()
            },
            autoScrollToBottom = autoScrollToBottom,
            onAutoScrollToBottomChange = onAutoScrollToBottomChange,
            hasOlderDisplayHistory = hasOlderDisplayHistory,
            hasNewerDisplayHistory = hasNewerDisplayHistory,
            isLoadingDisplayWindow = isLoadingDisplayWindow,
            selectionReadFailure = selectionReadState as? com.kiyori.data.repository.ChatSelectionReadState.Failed,
            onRetrySelectionRead = actualViewModel::retryCurrentChatSelection,
            loadFailure = chatWindowLoadFailure,
            onRetryDisplayWindow = actualViewModel::retryChatWindowLoad,
            onDismissDisplayWindowFailure = actualViewModel::dismissChatWindowLoadFailure,
            onLoadOlderDisplayWindow = {
                actualViewModel.loadOlderMessagesForCurrentChat()
            },
            onLoadNewerDisplayWindow = {
                actualViewModel.loadNewerMessagesForCurrentChat()
            },
            onShowLatestDisplayWindow = {
                actualViewModel.showLatestMessagesForCurrentChat()
            },
            loadMessageLocatorEntries = { chatId, query ->
                actualViewModel.loadChatMessageLocatorPreviews(chatId, query)
            },
            onRevealMessageForLocator = { targetTimestamp ->
                actualViewModel.revealMessageForCurrentChat(targetTimestamp)
            },
            topPadding = chatTopPadding,
            bottomPadding = bottomInset,
            chatStyle = chatStyle,
            cursorUserBubbleLiquidGlass = cursorUserBubbleLiquidGlass,
            cursorUserBubbleWaterGlass = cursorUserBubbleWaterGlass,
            bubbleUserBubbleLiquidGlass = bubbleUserBubbleLiquidGlass,
            bubbleUserBubbleWaterGlass = bubbleUserBubbleWaterGlass,
            bubbleAiBubbleLiquidGlass = bubbleAiBubbleLiquidGlass,
            bubbleAiBubbleWaterGlass = bubbleAiBubbleWaterGlass,
            isMultiSelectMode = isMultiSelectMode,
            selectedMessageIndices = selectedMessageIndices,
            onToggleMultiSelectMode = { initialIndex ->
                isMultiSelectMode = !isMultiSelectMode
                if (!isMultiSelectMode) {
                    selectedMessageTimestamps = emptySet()
                } else if (initialIndex != null) {
                    // 进入多选模式时，自动选中触发的消息
                    selectMessageIndices(setOf(initialIndex))
                }
            },
            onToggleMessageSelection = { index ->
                chatHistory.getOrNull(index)?.timestamp?.let { timestamp ->
                    selectedMessageTimestamps = if (timestamp in selectedMessageTimestamps) {
                        selectedMessageTimestamps - timestamp
                    } else {
                        selectedMessageTimestamps + timestamp
                    }
                }
            },
            horizontalPadding = chatAreaHorizontalPadding.dp,
            bubbleUserImageStyle = bubbleUserImageStyle,
            bubbleAiImageStyle = bubbleAiImageStyle,
            bubbleUserRoundedCornersEnabled = bubbleUserRoundedCornersEnabled,
            bubbleAiRoundedCornersEnabled = bubbleAiRoundedCornersEnabled,
            bubbleUserContentPaddingLeft = bubbleUserContentPaddingLeft,
            bubbleUserContentPaddingRight = bubbleUserContentPaddingRight,
            bubbleAiContentPaddingLeft = bubbleAiContentPaddingLeft,
            bubbleAiContentPaddingRight = bubbleAiContentPaddingRight,
            showChatFloatingDotsAnimation = showChatFloatingDotsAnimation,
            onShowToast = actualViewModel::showToast,
            showStarterSuggestions = canShowStarterSuggestions,
            onSelectStarterPrompt = { prompt ->
                val expectedChatId = currentChatId.takeIf { it.isNotBlank() }
                val applyResult =
                    actualViewModel.applyStarterPrompt(
                        expectedChatId = expectedChatId,
                        prompt = prompt,
                    )
                if (applyResult != com.kiyori.platform.services.core.StarterPromptApplyResult.STALE_CHAT) {
                    PendingAiHomeActionHandler.request(AiHomeQuickAction.FOCUS_INPUT)
                    PendingAiHomeActionHandler.markAiHomeReady()
                }
            },
        )
    }

    val phoneAutomationSessions by PhoneAutomationCoordinator.sessions.collectAsState()
    val agents = remember(context) {
        com.kiyori.runtime.extensions.plugins.subagent.SubagentRuntimeCoordinator.getInstance(context)
    }
    val approvals by agents.pendingApprovals.collectAsState()
    val ime = WindowInsets.ime
    // 收起后列表可视区域增高，采用不同的收起和恢复距离，避免在边界反复伸缩。
    var readingHistory by remember(currentChatId, scrollState) { mutableStateOf(false) }
    LaunchedEffect(currentChatId, scrollState, density, hasOlderDisplayHistory, hasNewerDisplayHistory) {
        val hideAt = with(density) { 120.dp.roundToPx() }
        val restoreAt = with(density) { 16.dp.roundToPx() }
        snapshotFlow { scrollState.value to scrollState.maxValue }.collect { (offset, limit) ->
            readingHistory = shouldCollapseChatHeader(
                offset, limit, hasOlderDisplayHistory, hasNewerDisplayHistory,
                readingHistory, restoreAt, hideAt,
            )
        }
    }
    val keyboardOpen by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    val headerNeeded = showChatHistorySelector || (!currentChatId.isNullOrBlank() && (
        approvals.any { it.rootChatId == currentChatId || it.childChatId == currentChatId } ||
            phoneAutomationSessions.values.any { it.isActive && it.owner.callerChatId == currentChatId }
        ))
    // 手动展开只影响当前会话。下次滚动或重新打开键盘后恢复自动收起。
    var revealed by remember(currentChatId, scrollState) { mutableStateOf(false) }
    LaunchedEffect(scrollState.isScrollInProgress, keyboardOpen, readingHistory) {
        if (scrollState.isScrollInProgress || keyboardOpen || !readingHistory) revealed = false
    }
    val headerVisible = headerNeeded || revealed || (!readingHistory && !keyboardOpen)
    DisposableEffect(currentChatId, headerVisible, scrollState) {
        if (!headerVisible) registerShortcutReveal { revealed = true }
        onDispose { registerShortcutReveal(null) }
    }
    val renderSecondaryHeader: @Composable () -> Unit = {
        androidx.compose.animation.AnimatedVisibility(
            visible = headerVisible,
            enter = androidx.compose.animation.expandVertically(),
            exit = androidx.compose.animation.shrinkVertically(),
        ) {
            ChatScreenHeader(
                actualViewModel = actualViewModel,
                showChatHistorySelector = showChatHistorySelector,
                chatHeaderTransparent = chatHeaderTransparent,
                chatHeaderHistoryIconColor = chatHeaderHistoryIconColor,
                chatHeaderPipIconColor = chatHeaderPipIconColor,
                onCharacterSwitcherClick = { onShowCharacterSelectorChange(true) }
            )
        }
    }
    var poppedOutTabletRunId by remember { mutableStateOf<String?>(null) }
    val activeTabletHostedSession = remember(phoneAutomationSessions, currentChatId, poppedOutTabletRunId) {
        if (currentChatId.isNullOrBlank()) null
        else phoneAutomationSessions.values.firstOrNull {
            it.isActive &&
                it.isHostedDisplay &&
                it.displayId != null &&
                it.owner.callerChatId == currentChatId &&
                it.runId != poppedOutTabletRunId &&
                it.previewState != PreviewState.DOCKED
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize().padding(paddingValues)) {
        val showTabletInlinePreview = maxWidth >= 840.dp && activeTabletHostedSession != null
        Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
        if (chatHeaderOverlayMode && chatHeaderTransparent) {
            // 覆盖模式：Header + 进度胶囊浮动在 ChatArea 之上，滚动时通过顶缘羽化遮罩柔和挡住正文。
            val veilDistancePx = with(density) { 24.dp.toPx() }
            val scrollVeilAlpha by remember(scrollState, veilDistancePx) {
                derivedStateOf {
                    if (veilDistancePx <= 0f) 0f else (scrollState.value / veilDistancePx).coerceIn(0f, 1f)
                }
            }
            Box(modifier = Modifier.fillMaxSize()) {
                renderChatArea(headerHeight)
                if (!hasBackgroundImage && headerHeight > 0.dp) {
                    KiyoriEdgeFadeVeil(
                        alpha = scrollVeilAlpha,
                        height = headerHeight + 16.dp,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coordinates ->
                                headerHeight = with(density) { coordinates.size.height.toDp() }
                            },
                ) {
                    renderSecondaryHeader()
                    SubagentBreadcrumbBar(
                        chatId = currentChatId,
                        onNavigateToChat = actualViewModel::switchChat,
                    )
                    val activeChatArchived = chatHistories.firstOrNull { it.id == currentChatId }?.archived == true
                    ChatPlanProgressCapsule(
                        chatId = currentChatId,
                        repository = actualViewModel.conversationWorkspace,
                        onOpenWorkbench = { actualViewModel.onConversationDetailsButtonClick() },
                        isArchived = activeChatArchived,
                        onRestoreArchived = {
                            val cid = currentChatId ?: return@ChatPlanProgressCapsule
                            coroutineScope.launch {
                                runCatching { actualViewModel.archiveChatAwait(cid, false) }
                            }
                        },
                    )
                    PhoneAutomationChatHeaderSection(
                        currentChatId = currentChatId,
                        onSwitchToChat = actualViewModel::switchChat,
                    )
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                renderSecondaryHeader()
                SubagentBreadcrumbBar(
                    chatId = currentChatId,
                    onNavigateToChat = actualViewModel::switchChat,
                )
                val activeChatArchived = chatHistories.firstOrNull { it.id == currentChatId }?.archived == true
                ChatPlanProgressCapsule(
                    chatId = currentChatId,
                    repository = actualViewModel.conversationWorkspace,
                    onOpenWorkbench = { actualViewModel.onConversationDetailsButtonClick() },
                    isArchived = activeChatArchived,
                    onRestoreArchived = {
                        val cid = currentChatId ?: return@ChatPlanProgressCapsule
                        coroutineScope.launch {
                            runCatching { actualViewModel.archiveChatAwait(cid, false) }
                        }
                    },
                )
                PhoneAutomationChatHeaderSection(
                    currentChatId = currentChatId,
                    onSwitchToChat = actualViewModel::switchChat,
                )
                renderChatArea(0.dp)
            }
        }
            }
            if (showTabletInlinePreview && activeTabletHostedSession != null) {
                PhoneAutomationTabletPreviewPane(
                    snapshot = activeTabletHostedSession,
                    onPopOutToFloating = { poppedOutTabletRunId = activeTabletHostedSession.runId },
                )
            }
        }

        // 多选模式底部操作栏（对齐 dsh-Go 晨雾玻璃底栏 + 0.5dp 发丝描边 + 48dp 触控区）
        AnimatedVisibility(
            visible = isMultiSelectMode,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = bottomInset + 16.dp)
        ) {
            val selectMist = kiyoriMistBackdropColors()
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.groupCard,
                tonalElevation = 0.dp,
                shadowElevation = 4.dp,
                color = selectMist.chromeFallbackFill,
                border = androidx.compose.foundation.BorderStroke(KiyoriSurfaceTokens.outlineWidth, selectMist.chromeHairline),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 显示选中数量
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // 取消按钮移到左侧，保证 48dp 最小触控区
                        IconButton(
                            onClick = {
                                isMultiSelectMode = false
                                selectedMessageTimestamps = emptySet()
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.exit_multi_select),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        
                        Text(
                            text = if (selectedMessageIndices.isEmpty()) {
                                stringResource(R.string.multi_select)
                            } else {
                                stringResource(R.string.selected_count, selectedMessageIndices.size)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val allSelectableSelected =
                            selectableMessageIndices.isNotEmpty() &&
                                    selectableMessageIndices.all { selectedMessageIndices.contains(it) }

                        TextButton(
                            onClick = {
                                selectMessageIndices(
                                    if (allSelectableSelected) emptySet() else selectableMessageIndices
                                )
                            },
                            enabled = selectableMessageIndices.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SelectAll,
                                contentDescription = stringResource(
                                        if (allSelectableSelected) R.string.clear_selection else R.string.select_all_messages
                                ),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        val memoryEligibleMessages =
                            remember(selectedMessageIndices, chatHistory) {
                                selectedMessageIndices
                                    .asSequence()
                                    .mapNotNull { index -> chatHistory.getOrNull(index) }
                                    .filter { it.sender == "user" }
                                    .filter { it.content.isNotBlank() }
                                    .filter { it.contentStream == null }
                                    .filter {
                                        it.displayMode !=
                                            com.ai.assistance.operit.data.model.ChatMessageDisplayMode.HIDDEN_PLACEHOLDER
                                    }
                                    .sortedBy { it.timestamp }
                                    .toList()
                            }

                        FilledIconButton(
                            onClick = {
                                if (memoryEligibleMessages.isNotEmpty()) {
                                    actualViewModel.enqueueSelectedMessagesForMemoryAutoSave(
                                        messages = memoryEligibleMessages,
                                        targetChatId = currentChatId,
                                    )
                                }
                            },
                            enabled = memoryEligibleMessages.isNotEmpty(),
                            modifier = Modifier.size(40.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = stringResource(R.string.add_selected_to_memory),
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        // 分享按钮
                        FilledIconButton(
                            onClick = {
                                if (selectedMessageIndices.isNotEmpty() && !isGeneratingImage) {
                                    shareMessageSnapshot = selectedMessageIndices.sorted().map { chatHistory[it] }
                                    // 预览参数仅对本次截图生效，不污染正常聊天展示状态
                                    sharePreviewUri = null
                                    sharePreviewThinkingExpanded = false
                                    sharePreviewExpandThinkToolsGroups = false
                                    sharePreviewIncludeBackground = hasBackgroundImage
                                    sharePreviewBorderWidth = 1.5f
                                    showSharePreviewDialog = true
                                }
                            },
                            enabled = selectedMessageIndices.isNotEmpty() && !isGeneratingImage,
                            modifier = Modifier.size(40.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = stringResource(R.string.share_selected),
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        // 删除按钮
                        FilledIconButton(
                            onClick = {
                                if (selectedMessageIndices.isNotEmpty()) {
                                    pendingDeleteTimestamps = selectedMessageIndices.map { chatHistory[it].timestamp }.toSet()
                                    showDeleteSelectedConfirmDialog = true
                                }
                            },
                            enabled = selectedMessageIndices.isNotEmpty(),
                            modifier = Modifier.size(40.dp),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.delete_selected),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Stop reading button
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val endPadding = 16.dp
            val bottomPadding = 80.dp
            val fabSize = 40.dp

            val containerWidthPx = with(density) { maxWidth.toPx() }
            val containerHeightPx = with(density) { maxHeight.toPx() }
            val fabSizePx = with(density) { fabSize.toPx() }
            val bottomInsetPx = with(density) { bottomInset.toPx() }

            val initialOffsetXPx =
                (containerWidthPx - with(density) { (endPadding + fabSize).toPx() }).coerceAtLeast(0f)
            val initialOffsetYPx =
                (containerHeightPx - with(density) { (bottomPadding + bottomInset + fabSize).toPx() }).coerceAtLeast(0f)

            var stopButtonOffsetXPx by rememberSaveable { mutableFloatStateOf(initialOffsetXPx) }
            var stopButtonOffsetYPx by rememberSaveable { mutableFloatStateOf(initialOffsetYPx) }

            val maxX = (containerWidthPx - fabSizePx).coerceAtLeast(0f)
            val maxY = (containerHeightPx - fabSizePx - bottomInsetPx).coerceAtLeast(0f)

            // 屏幕尺寸变化（旋转/分屏）时，确保按钮仍然在可见区域内
            LaunchedEffect(maxX, maxY) {
                stopButtonOffsetXPx = stopButtonOffsetXPx.coerceIn(0f, maxX)
                stopButtonOffsetYPx = stopButtonOffsetYPx.coerceIn(0f, maxY)
            }

            AnimatedVisibility(
                visible = isSpeechSessionActive || isSpeechPaused || isAutoReadEnabled,
                enter = fadeIn() + slideInHorizontally(initialOffsetX = { it }),
                exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it }),
                modifier = Modifier
                    .offset {
                        IntOffset(
                            stopButtonOffsetXPx.roundToInt(),
                            stopButtonOffsetYPx.roundToInt()
                        )
                    }
                    .pointerInput(maxX, maxY) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            stopButtonOffsetXPx = (stopButtonOffsetXPx + dragAmount.x).coerceIn(0f, maxX)
                            stopButtonOffsetYPx = (stopButtonOffsetYPx + dragAmount.y).coerceIn(0f, maxY)
                        }
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SmallFloatingActionButton(
                        modifier = Modifier.align(Alignment.Top),
                        onClick = {
                            AppLogger.d(
                                "ChatScreenContent",
                                "speechControls pauseClick session=$isSpeechSessionActive paused=$isSpeechPaused autoRead=$isAutoReadEnabled"
                            )
                            actualViewModel.pauseSpeaking()
                        },
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Pause,
                            contentDescription = stringResource(R.string.pause_reading),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    AnimatedVisibility(
                        visible = isSpeechPaused,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.Top)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmallFloatingActionButton(
                                onClick = {
                                    AppLogger.d(
                                        "ChatScreenContent",
                                        "speechControls resumeClick session=$isSpeechSessionActive paused=$isSpeechPaused autoRead=$isAutoReadEnabled"
                                    )
                                    actualViewModel.resumeSpeaking()
                                },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = stringResource(R.string.resume_reading),
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            SmallFloatingActionButton(
                                onClick = {
                                    AppLogger.d(
                                        "ChatScreenContent",
                                        "speechControls stopClick session=$isSpeechSessionActive paused=$isSpeechPaused autoRead=$isAutoReadEnabled"
                                    )
                                    actualViewModel.stopSpeaking()
                                },
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Stop,
                                    contentDescription = stringResource(R.string.stop_reading),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showDeleteSelectedConfirmDialog) {
            KiyoriAlertDialog(
                onDismissRequest = { showDeleteSelectedConfirmDialog = false },
                title = { Text(stringResource(R.string.confirm_delete)) },
                text = { Text(stringResource(R.string.chat_delete_selected_messages_confirmation, pendingDeleteTimestamps.size)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            actualViewModel.deleteMessagesByIdentity(currentChatId, pendingDeleteTimestamps)
                            selectedMessageTimestamps = emptySet()
                            isMultiSelectMode = false
                            showDeleteSelectedConfirmDialog = false
                        }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.confirm_delete_action)) }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteSelectedConfirmDialog = false }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                },
            )
        }

        if (showSharePreviewDialog) {
            DisposableEffect(
                currentChatId,
                shareMessageSnapshot,
                sharePreviewThinkingExpanded,
                sharePreviewExpandThinkToolsGroups,
                sharePreviewIncludeBackground,
                sharePreviewBorderWidth
            ) {
                // 参数变化立即取消旧图；关闭面板后旧生成结果不得重新发布到预览。
                isGeneratingImage = true
                sharePreviewUri = null
                val generationJob = actualViewModel.shareMessages(
                    context = context,
                    selectedMessages = shareMessageSnapshot,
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
                    initialThinkingExpanded = sharePreviewThinkingExpanded,
                    expandThinkToolsGroups = sharePreviewExpandThinkToolsGroups,
                    includeBackground = sharePreviewIncludeBackground,
                    borderWidthDp = sharePreviewBorderWidth,
                    forceShowThinkingProcess = true,
                    onSuccess = { uri ->
                        sharePreviewUri = uri
                        isGeneratingImage = false
                    },
                    onError = { error ->
                        isGeneratingImage = false
                        AppLogger.e("ChatScreenContent", "Generate share image failed: $error")
                        actualViewModel.showToast(error)
                    }
                )
                onDispose {
                    generationJob.cancel()
                    isGeneratingImage = false
                }
            }
            ShareImagePreviewDialog(
                imageUri = sharePreviewUri,
                isGenerating = isGeneratingImage,
                thinkingExpanded = sharePreviewThinkingExpanded,
                expandThinkToolsGroups = sharePreviewExpandThinkToolsGroups,
                includeBackground = sharePreviewIncludeBackground,
                borderWidth = sharePreviewBorderWidth,
                onThinkingExpandedChange = { sharePreviewThinkingExpanded = it },
                onExpandThinkToolsGroupsChange = { sharePreviewExpandThinkToolsGroups = it },
                onIncludeBackgroundChange = { sharePreviewIncludeBackground = it },
                onBorderWidthChange = { sharePreviewBorderWidth = it },
                onDismiss = {
                    showSharePreviewDialog = false
                    sharePreviewUri = null
                },
                onShare = {
                    sharePreviewUri?.let { uri ->
                        try {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, observableResources.getString(R.string.share_selected)))
                            showSharePreviewDialog = false
                            isMultiSelectMode = false
                            selectedMessageTimestamps = emptySet()
                            sharePreviewUri = null
                        } catch (e: Exception) {
                            AppLogger.e("ChatScreenContent", "Share failed", e)
                            actualViewModel.showToast(observableResources.getString(R.string.share_failed))
                        }
                    }
                },
                onSave = {
                    sharePreviewUri?.let { uri ->
                        coroutineScope.launch {
                            val saved = saveShareImageToGallery(context, uri)
                            actualViewModel.showToast(
                                if (saved) {
                                    observableResources.getString(R.string.image_saved)
                                } else {
                                    observableResources.getString(R.string.save_failed)
                                }
                            )
                        }
                    }
                }
            )
        }

        // 导出平台选择对话框
        if (showExportPlatformDialog) {
            ExportPlatformDialog(
                    onDismiss = { showExportPlatformDialog = false },
                    onSelectAndroid = { showAndroidExportDialog = true },
                    onSelectWindows = { showWindowsExportDialog = true }
            )
        }

        // Android导出设置对话框
        val exportDirectory = webContentDir
        if (showAndroidExportDialog && exportDirectory != null) {
            AndroidExportDialog(
                    workDir = exportDirectory,
                    onDismiss = { showAndroidExportDialog = false },
                    onExport = { packageName, appName, iconUri, versionName, versionCode ->
                        if (exportJob?.isActive == true) return@AndroidExportDialog
                        showAndroidExportDialog = false
                        showExportProgressDialog = true
                        exportProgress = 0f
                        exportStatus = observableResources.getString(R.string.chat_starting_export)

                        // 启动导出过程
                        exportJob = coroutineScope.launch {
                            exportAndroidApp(
                                    context = context,
                                    packageName = packageName,
                                    appName = appName,
                                    versionName = versionName,
                                    versionCode = versionCode,
                                    iconUri = iconUri,
                                    webContentDir = exportDirectory,
                                    onProgress = { progress, status ->
                                        exportProgress = progress
                                        exportStatus = status
                                    },
                                    onComplete = { success, filePath, errorMessage ->
                                        exportJob = null
                                        showExportProgressDialog = false
                                        exportSuccess = success
                                        exportFilePath = filePath
                                        exportErrorMessage = errorMessage
                                        showExportCompleteDialog = true
                                    }
                            )
                        }
                    }
            )
        }

        // Windows导出设置对话框
        if (showWindowsExportDialog && exportDirectory != null) {
            WindowsExportDialog(
                    workDir = exportDirectory,
                    onDismiss = { showWindowsExportDialog = false },
                    onExport = { appName, iconUri ->
                        if (exportJob?.isActive == true) return@WindowsExportDialog
                        showWindowsExportDialog = false
                        showExportProgressDialog = true
                        exportProgress = 0f
                        exportStatus = observableResources.getString(R.string.chat_starting_export)

                        // 启动导出过程
                        exportJob = coroutineScope.launch {
                            exportWindowsApp(
                                    context = context,
                                    appName = appName,
                                    iconUri = iconUri,
                                    webContentDir = exportDirectory,
                                    onProgress = { progress, status ->
                                        exportProgress = progress
                                        exportStatus = status
                                    },
                                    onComplete = { success, filePath, errorMessage ->
                                        exportJob = null
                                        showExportProgressDialog = false
                                        exportSuccess = success
                                        exportFilePath = filePath
                                        exportErrorMessage = errorMessage
                                        showExportCompleteDialog = true
                                    }
                            )
                        }
                    }
            )
        }

        // 导出进度对话框
        if (showExportProgressDialog) {
            ExportProgressDialog(
                    progress = exportProgress,
                    status = exportStatus,
                    onCancel = {
                        exportJob?.cancel()
                        exportJob = null
                        showExportProgressDialog = false
                    }
            )
        }

        // 导出完成对话框
        if (showExportCompleteDialog) {
            ExportCompleteDialog(
                    success = exportSuccess,
                    filePath = exportFilePath,
                    errorMessage = exportErrorMessage,
                    onDismiss = { showExportCompleteDialog = false },
                    onOpenFile = { filePath ->
                        try {
                            val file = File(filePath)
                            val fileUri =
                                    FileProvider.getUriForFile(
                                            context,
                                            context.applicationContext.packageName +
                                                    ".fileprovider",
                                            file
                                    )
                            val intent = Intent(Intent.ACTION_VIEW)
                            intent.setDataAndType(
                                    fileUri,
                                    "application/vnd.android.package-archive"
                            )
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(intent)
                        } catch (e: ActivityNotFoundException) {
                            AppLogger.e("ChatScreenContent", "无法打开文件: $filePath", e)
                        } catch (e: Exception) {
                            AppLogger.e("ChatScreenContent", "文件操作错误: ${e.message}", e)
                        }
                    }
            )
        }

        // 当需要编辑消息时，显示消息编辑器
        if (editingMessageIndex.value != null && editingTarget != null) {
            key(currentChatId, editingTarget?.timestamp, editingTarget?.selectedVariantIndex) {
                MessageEditor(
                    editingMessageContent = editingMessageContent,
                    onCancel = {
                        // 关闭编辑器并重置编辑目标；重发流程的草稿保留由重发状态机独立管理，
                        // 不能把 onCancel 置空导致取消、右上角关闭和保存完成后都无法退出弹窗。
                        clearEditingState()
                    },
                    onSave = saveEdit@{ submittedContent ->
                        val target = editingTarget
                        val index = chatHistory.indexOfFirst { it.timestamp == target?.timestamp }
                        if (index < 0 || target == null) {
                            actualViewModel.showToast(observableResources.getString(R.string.chat_invalid_message_index))
                            return@saveEdit false
                        }
                        actualViewModel.reviseConversationAuditMessage(currentChatId, target, submittedContent)
                    },
                    onResend = resendEdit@{
                        val index = chatHistory.indexOfFirst { it.timestamp == editingTarget?.timestamp }
                        if (index < 0) {
                            actualViewModel.showToast(observableResources.getString(R.string.chat_invalid_message_index))
                            return@resendEdit
                        }
                        val editedContent = editingMessageContent.value
                        val currentChat = chatHistories.find { it.id == currentChatId }
                        val hasWorkspace = !currentChat?.workspace.isNullOrBlank()
                        val hasSubsequentMessages = index < chatHistory.lastIndex || hasNewerDisplayHistory

                        if (hasWorkspace || hasSubsequentMessages) {
                            // 存在工作区或后续历史消息时始终弹出二次确认，避免误截断后续对话轮次。
                            pendingRewindTimestamp = chatHistory.getOrNull(index)?.timestamp
                            pendingRewindContent = editedContent
                        } else {
                            actualViewModel.rewindAndResendMessage(index, editedContent)
                        }
                        clearEditingState()
                    },
                    showResendButton = editingMessageType == "user"
                )
            }
        }

        if (pendingRollbackTimestamp != null) {
            WorkspaceChangeConfirmDialog(
                mode = WorkspaceChangeConfirmMode.ROLLBACK,
                changes = rollbackPreview,
                isLoading = rollbackPreviewLoading || workspaceRewindRunning,
                errorMessage = rollbackPreviewError,
                onConfirm = {
                    val index = chatHistory.indexOfFirst { it.timestamp == pendingRollbackTimestamp }.takeIf { it >= 0 }
                    if (index != null) {
                        actualViewModel.rollbackToMessage(index)
                    }
                    // 保留确认上下文，直到回滚任务给出实际终态；避免失败后无法重试。
                },
                onDismiss = {
                    pendingRollbackTimestamp = null
                }
            )
        }

        if (pendingRewindTimestamp != null && pendingRewindContent != null) {
            WorkspaceChangeConfirmDialog(
                mode = WorkspaceChangeConfirmMode.EDIT_AND_RESEND,
                changes = rewindPreview,
                isLoading = rewindPreviewLoading || workspaceRewindRunning,
                errorMessage = rewindPreviewError,
                onConfirm = {
                    val index = chatHistory.indexOfFirst { it.timestamp == pendingRewindTimestamp }.takeIf { it >= 0 }
                    val content = pendingRewindContent
                    if (index != null && content != null) {
                        actualViewModel.rewindAndResendMessage(index, content)
                    }
                    // 重发可能已截断历史但尚未完成派发，保留快照和失败入口。
                },
                onDismiss = {
                    pendingRewindTimestamp = null
                    pendingRewindContent = null
                }
            )
        }
    }
}

@Composable
fun ChatHistorySelectorPanel(
        actualViewModel: ChatViewModel,
        chatHistories: List<ChatHistory>,
        currentChatId: String,
        showChatHistorySelector: Boolean,
        historyListState: LazyListState,
        onChatScreenGestureConsumed: (Boolean) -> Unit,
        searchQuery: String,
        onSearchQueryChange: (String) -> Unit,
        activePrompt: ActivePrompt,
        historyDisplayMode: ChatHistoryDisplayMode,
        onDisplayModeChange: (ChatHistoryDisplayMode) -> Unit,
        autoSwitchCharacterCard: Boolean,
        onAutoSwitchCharacterCardChange: (Boolean) -> Unit,
        autoSwitchChatOnCharacterSelect: Boolean,
        onAutoSwitchChatOnCharacterSelectChange: (Boolean) -> Unit,
) {
    // 宽度、材质、圆角、发丝线、高光、投影与顶部状态栏安全区均由外层统一 KiyoriModalSideDrawer /
    // KiyoriDrawerSurface 承载，此处仅处理底部导航栏与输入法安全区，保持与 AI 功能/文件/音乐抽屉完全同源。
    val activeStreamingChatIds by actualViewModel.activeStreamingChatIds.collectAsState()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                ),
            )
            .imePadding(),
    ) {
        ChatHistorySelector(
                modifier = Modifier.fillMaxSize(),
                onNewChat = { characterCardName, characterGroupId ->
                    actualViewModel.createNewChat(characterCardName, characterGroupId)
                    // 创建新对话后自动收起侧边框
                    actualViewModel.showChatHistorySelector(false)
                },
                onSelectChat = { chatId ->
                    val selected = actualViewModel.switchChatAwait(chatId)
                    if (selected) actualViewModel.showChatHistorySelector(false)
                    selected
                },
                onDeleteChat = { chatId -> actualViewModel.deleteChatHistoryAwait(chatId) },
                onOpenChatDetails = { chatId ->
                    val opened = actualViewModel.openConversationDetailsFromHistory(chatId)
                    if (opened) actualViewModel.showChatHistorySelector(false)
                    opened
                },
                onEditChatMetadata = { original, newTitle, characterCardName, characterGroupId ->
                    actualViewModel.editChatMetadata(original, newTitle, characterCardName, characterGroupId)
                },
                onCreateGroup = { groupName, characterCardName, characterGroupId ->
                    actualViewModel.createGroupAwait(groupName, characterCardName, characterGroupId)
                },
                onMoveChat = actualViewModel::moveChat,
                onUpdateGroupName = { target, newName ->
                    actualViewModel.renameChatGroup(target, newName)
                },
                onDeleteGroup = { target, deleteChats ->
                    actualViewModel.deleteChatGroup(target, deleteChats)
                },
                chatHistories = chatHistories,
                currentId = currentChatId,
                activeStreamingChatIds = activeStreamingChatIds,
                lazyListState = historyListState,
                onBack = { actualViewModel.toggleChatHistorySelector() },
                searchQuery = searchQuery,
                onSearchQueryChange = onSearchQueryChange,
                historyDisplayMode = historyDisplayMode,
                onDisplayModeChange = onDisplayModeChange,
                autoSwitchCharacterCard = autoSwitchCharacterCard,
                onAutoSwitchCharacterCardChange = onAutoSwitchCharacterCardChange,
                autoSwitchChatOnCharacterSelect = autoSwitchChatOnCharacterSelect,
                onAutoSwitchChatOnCharacterSelectChange = onAutoSwitchChatOnCharacterSelectChange,
                onQuickScrollInteractionChange = { consumed ->
                    onChatScreenGestureConsumed(consumed)
                },
                activePrompt = activePrompt,
                onShowToast = actualViewModel::showToast,
                workspaceRepository = actualViewModel.conversationWorkspace,
                onCreateProjectChat = { projectId -> actualViewModel.createProjectChat(projectId, switchToNewChat = true) },
                onDeleteProject = actualViewModel::deleteProject,
                onArchiveChat = actualViewModel::archiveChatAwait,
                onClearArchivedChats = actualViewModel::clearArchivedChatsAwait,
                onReferenceChat = { chatId, title ->
                    actualViewModel.attachConversationReference(chatId, title)
                    actualViewModel.showChatHistorySelector(false)
                },
        )
    }
}
