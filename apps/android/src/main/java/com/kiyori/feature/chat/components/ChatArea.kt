package com.kiyori.feature.chat.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AiReference
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ChatMessageDisplayMode
import com.kiyori.ui.common.markdown.LocalXmlRenderHostContext
import com.kiyori.ui.common.markdown.XmlRenderHostContext
import com.ai.assistance.operit.data.model.ChatMessageLocatorPreview
import com.ai.assistance.operit.data.model.messageTokenStatistics
import com.kiyori.app.ai.components.LocalKiyoriAiHostSystemBackEnabled
import com.kiyori.app.ai.navigation.LocalSearchWebText
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriThemeEmptyStateSpec
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.browser.BrowserSelectedTextTranslationDialog
import com.kiyori.feature.chat.components.style.bubble.BubbleImageStyleConfig
import com.kiyori.feature.chat.components.style.bubble.BubbleStyleChatMessage
import com.kiyori.feature.chat.components.style.cursor.CursorStyleChatMessage
import com.kiyori.platform.services.core.ChatWindowLoadFailure
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.LatexMathMlConverter
import com.kiyori.platform.util.stream.SecondaryStreamObservation
import com.kiyori.platform.util.stream.observeSecondaryStream
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser
import com.kiyori.runtime.extensions.plugins.chatmessage.ChatMessageMenuDialogRequest
import com.kiyori.runtime.extensions.plugins.chatmessage.ChatMessageMenuItemDefinition
import com.kiyori.runtime.extensions.plugins.chatmessage.ChatMessageMenuItemParams
import com.kiyori.runtime.extensions.plugins.chatmessage.ChatMessageMenuItemRegistry
import com.kiyori.ui.common.composedsl.ToolPkgComposeDslDialogHost
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.icons.MaterialIconNameResolver
import com.kiyori.ui.common.markdown.markdownToPlainTextForCopy
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 清理复制文本中的内部标记，保留围栏与行内代码中的示例文本，并将可视化声明转为可读 Markdown/纯文本。
 */
internal fun cleanMessageContentForCopy(content: String): String {
    return com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerTextExtractor
        .cleanMessageForCopy(content, includeVisualMarkdownTables = true)
}

/**
 * 为「回复预览」与 `<reply_to>` 标签生成干净的单行摘要，避免 `<think>`/`<tool>`/`<meta>` 正文泄露或 `<` 破坏标签匹配。
 */
internal fun cleanMessageContentForReplyPreview(content: String, maxLength: Int = 100): String {
    val cleaned =
        cleanMessageContentForCopy(content)
            .replace(ChatMarkupRegex.anyXmlTag, "")
            .replace('<', ' ')
            .replace('>', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
    return if (cleaned.length > maxLength) {
        cleaned.take(maxLength) + "..."
    } else {
        cleaned
    }
}

private fun isHiddenUserPlaceholder(message: ChatMessage): Boolean {
    return message.sender == "user" &&
        message.displayMode == ChatMessageDisplayMode.HIDDEN_PLACEHOLDER
}

enum class ChatStyle {
    CURSOR,
    BUBBLE
}

@Composable
fun ChatArea(
    chatHistory: List<ChatMessage>,
    currentChatId: String,
    scrollState: ScrollState,
    aiReferences: List<AiReference> = emptyList(),
    isLoading: Boolean,
    enableDialogs: Boolean = true,
    userMessageColor: Color,
    aiMessageColor: Color,
    userTextColor: Color,
    aiTextColor: Color,
    systemMessageColor: Color,
    systemTextColor: Color,
    thinkingBackgroundColor: Color,
    thinkingTextColor: Color,
    hasBackgroundImage: Boolean = false,
    modifier: Modifier = Modifier,
    onSelectMessageToEdit: ((Int, ChatMessage, String) -> Unit)? = null,
    onCopyMessage: ((ChatMessage) -> Unit)? = null,
    onDeleteMessage: ((Int) -> Unit)? = null,
    onDeleteCurrentMessageVariant: ((Int) -> Unit)? = null,
    onDeleteMessagesFrom: ((Int) -> Unit)? = null,
    onRollbackToMessage: ((Int) -> Unit)? = null, // 回滚到指定消息的回调
    onRegenerateMessage: ((Int) -> Unit)? = null,
    onSwitchMessageVariant: ((Int, Int) -> Unit)? = null,
    onSpeakMessage: ((String) -> Unit)? = null, // 添加朗读回调参数
    onAutoReadMessage: ((String) -> Unit)? = null, // 添加自动朗读回调参数
    onReplyToMessage: ((ChatMessage) -> Unit)? = null, // 添加回复回调参数
    onToggleFavoriteMessage: ((Long, Boolean) -> Unit)? = null,
    onCreateBranch: ((Long) -> Unit)? = null, // 添加创建分支回调参数
    onInsertSummary: ((ChatMessage) -> Unit)? = null, // 添加插入总结回调参数
    onMentionRoleFromAvatar: ((String) -> Unit)? = null, // 长按角色头像提及
    onAskAiAboutSelectedText: ((String) -> Unit)? = null, // 原地选文「问AI」回调
    autoScrollToBottom: Boolean = true,
    onAutoScrollToBottomChange: ((Boolean) -> Unit)? = null,
    hasOlderDisplayHistory: Boolean = false,
    hasNewerDisplayHistory: Boolean = false,
    isLoadingDisplayWindow: Boolean = false,
    selectionReadFailure: com.kiyori.data.repository.ChatSelectionReadState.Failed? = null,
    onRetrySelectionRead: ((com.kiyori.data.repository.ChatSelectionReadState.Failed) -> Unit)? = null,
    loadFailure: ChatWindowLoadFailure? = null,
    onRetryDisplayWindow: ((ChatWindowLoadFailure) -> Unit)? = null,
    onDismissDisplayWindowFailure: ((ChatWindowLoadFailure) -> Unit)? = null,
    onLoadOlderDisplayWindow: (() -> Unit)? = null,
    onLoadNewerDisplayWindow: (() -> Unit)? = null,
    onShowLatestDisplayWindow: (() -> Unit)? = null,
    loadMessageLocatorEntries: (suspend (String, String) -> List<ChatMessageLocatorPreview>)? = null,
    onRevealMessageForLocator: (suspend (Long) -> Boolean)? = null,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 0.dp,
    chatStyle: ChatStyle = ChatStyle.CURSOR, // 新增参数，默认为CURSOR风格
    cursorUserBubbleLiquidGlass: Boolean = false,
    cursorUserBubbleWaterGlass: Boolean = false,
    bubbleUserBubbleLiquidGlass: Boolean = false,
    bubbleUserBubbleWaterGlass: Boolean = false,
    bubbleAiBubbleLiquidGlass: Boolean = false,
    bubbleAiBubbleWaterGlass: Boolean = false,
    isMultiSelectMode: Boolean = false, // 是否处于多选模式
    selectedMessageIndices: Set<Int> = emptySet(), // 已选中的消息索引集合
    onToggleMultiSelectMode: ((Int?) -> Unit)? = null, // 切换多选模式的回调，可传入要初始选中的消息索引
    onToggleMessageSelection: ((Int) -> Unit)? = null, // 切换消息选中状态的回调
    horizontalPadding: Dp = 16.dp, // 水平内边距，可自定义
    bubbleUserImageStyle: BubbleImageStyleConfig? = null,
    bubbleAiImageStyle: BubbleImageStyleConfig? = null,
    bubbleUserRoundedCornersEnabled: Boolean = true,
    bubbleAiRoundedCornersEnabled: Boolean = true,
    bubbleUserContentPaddingLeft: Float = 12f,
    bubbleUserContentPaddingRight: Float = 12f,
    bubbleAiContentPaddingLeft: Float = 12f,
    bubbleAiContentPaddingRight: Float = 12f,
    showChatFloatingDotsAnimation: Boolean = true,
    onShowToast: ((String) -> Unit)? = null,
    chatHistoryPrefixEpoch: Long? = null,
    showStarterSuggestions: Boolean = true,
    onSelectStarterPrompt: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val density = LocalDensity.current
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val latestOnShowToast by rememberUpdatedState(onShowToast)
    val notifyMessage: (String) -> Unit = remember(snackbarFeedback) {
        { messageText ->
            val toastHandler = latestOnShowToast
            if (toastHandler != null) {
                toastHandler(messageText)
            } else {
                snackbarFeedback.show(messageText)
            }
        }
    }
    val aiHostSystemBackEnabled = LocalKiyoriAiHostSystemBackEnabled.current
    val searchWebText = LocalSearchWebText.current
    val visibleLoadFailure = loadFailure?.takeIf { it.chatId == currentChatId }
    var failureHeightPx by remember(currentChatId, visibleLoadFailure, selectionReadFailure) { mutableIntStateOf(0) }
    val failureHeight = with(density) { failureHeightPx.toDp() }
    val coroutineScope = rememberCoroutineScope()
    val preferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val messageDisplayConfig = rememberChatMessageDisplayConfig()
    val showMessageTokenStats by
        preferencesManager.showMessageTokenStats.collectAsState(initial = false)
    val showMessageTimingStats by
        preferencesManager.showMessageTimingStats.collectAsState(initial = false)
    val showMessageTimestamp by
        preferencesManager.showMessageTimestamp.collectAsState(initial = false)
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var chatAreaRootOffset by remember { mutableStateOf(Offset.Zero) }
    var activeTextSelectionKey by remember(currentChatId) { mutableStateOf<MessageRenderKey?>(null) }
    var activeTextSelectionSnapshot by remember(currentChatId) { mutableStateOf<ChatInlineTextSelectionSnapshot?>(null) }
    var selectAllTrigger by remember(currentChatId) { mutableIntStateOf(0) }
    var translateSelectedText by remember(currentChatId) { mutableStateOf<String?>(null) }
    val exitTextSelection: () -> Unit = remember(currentChatId) {
        {
            activeTextSelectionKey = null
            activeTextSelectionSnapshot = null
        }
    }
    LaunchedEffect(isMultiSelectMode) {
        if (isMultiSelectMode && activeTextSelectionKey != null) {
            exitTextSelection()
        }
    }
    val activeSelectionForValidityCheck = activeTextSelectionKey
    if (activeSelectionForValidityCheck != null) {
        LaunchedEffect(chatHistory, activeSelectionForValidityCheck) {
            if (chatHistory.none { it.timestamp == activeSelectionForValidityCheck.timestamp }) {
                exitTextSelection()
            }
        }
    }
    BackHandler(enabled = aiHostSystemBackEnabled && activeTextSelectionKey != null) {
        exitTextSelection()
    }
    // 使用普通 HashMap 承载高频 onGloballyPositioned 写入，避免每帧触发 SnapshotStateMap 重组（修复 BUG-01）。
    var locatedMessage by remember(currentChatId) { mutableStateOf<Long?>(null) }
    LaunchedEffect(locatedMessage) {
        if (locatedMessage != null) {
            kotlinx.coroutines.delay(1300)
            locatedMessage = null
        }
    }
    val messageAnchors = remember(currentChatId) { HashMap<Long, ChatScrollMessageAnchor>() }
    val messageRenderKeyAnchors = remember(currentChatId) { HashMap<MessageRenderKey, ChatScrollMessageAnchor>() }
    var pendingAnchorReadyVersion by remember(currentChatId) { mutableIntStateOf(0) }
    var pendingJumpToMessageTimestamp by remember(currentChatId) { mutableStateOf<Long?>(null) }
    val autoFollowController = rememberChatAutoFollowController(currentChatId)
    val latestAutoScrollToBottom by rememberUpdatedState(autoScrollToBottom)
    val latestHasNewerDisplayHistory by rememberUpdatedState(hasNewerDisplayHistory)
    val latestIsLoadingDisplayWindow by rememberUpdatedState(isLoadingDisplayWindow)
    val latestMessagesCount by rememberUpdatedState(chatHistory.size)

    // 监听用户拖拽状态但不暴露为 Compose State，避免触摸/滑动手势引发整个 ChatArea 重组。
    LaunchedEffect(scrollState, autoFollowController) {
        var activeDragCount = 0
        scrollState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    activeDragCount += 1
                    autoFollowController.updateUserDragging(true)
                }
                is DragInteraction.Stop,
                is DragInteraction.Cancel -> {
                    activeDragCount = (activeDragCount - 1).coerceAtLeast(0)
                    autoFollowController.updateUserDragging(activeDragCount > 0)
                }
            }
        }
    }

    val lastMessage = chatHistory.lastOrNull()
    val latestIsStreamingTail by rememberUpdatedState(isLoading || lastMessage?.contentStream != null)
    var hasLastAiMessageStartedStreaming by remember(lastMessage?.timestamp) {
        mutableStateOf(
            lastMessage?.let {
                it.sender == "ai" &&
                    hasVisibleStreamingContent(it.content, messageDisplayConfig.showThinkingProcess)
            } == true
        )
    }

    val messagesCount = chatHistory.size
    LaunchedEffect(currentChatId, chatHistory.isEmpty()) {
        if (chatHistory.isEmpty()) {
            pendingJumpToMessageTimestamp = null
        }
    }

    // 处于自动跟随且当前仅加载旧窗口时，拉取最新展示窗口。
    LaunchedEffect(
        autoScrollToBottom,
        hasNewerDisplayHistory,
        isLoadingDisplayWindow,
        visibleLoadFailure,
        selectionReadFailure,
    ) {
        if (
            autoScrollToBottom &&
                hasNewerDisplayHistory &&
                !isLoadingDisplayWindow &&
                visibleLoadFailure == null &&
                selectionReadFailure == null &&
                onShowLatestDisplayWindow != null
        ) {
            onShowLatestDisplayWindow.invoke()
        }
    }

    // 流式输出期间通过 snapshotFlow 观察 scrollState.maxValue 变化驱动跟随，
    // 禁止在组合阶段直接读取 scrollState.maxValue 或 lastMessage.content.length。
    LaunchedEffect(scrollState, autoFollowController) {
        snapshotFlow { scrollState.maxValue }
            .distinctUntilChanged()
            .collectLatest { maxValue ->
                if (latestMessagesCount > 0 && pendingJumpToMessageTimestamp == null) {
                    autoFollowController.followToBottomIfAllowed(
                        scrollState = scrollState,
                        targetMaxValue = maxValue,
                        isAutoFollowEnabled = latestAutoScrollToBottom,
                        hasNewerDisplayHistory = latestHasNewerDisplayHistory,
                        isLoadingDisplayWindow = latestIsLoadingDisplayWindow,
                        isUserDragging = autoFollowController.isUserDragging,
                        isStreamingActive = latestIsStreamingTail,
                    )
                }
            }
    }

    // 用户重新开启自动跟随（例如发送新消息或点击回底）或切换会话时立即对齐底部。
    LaunchedEffect(autoScrollToBottom, currentChatId, messagesCount) {
        if (autoScrollToBottom && messagesCount > 0 && pendingJumpToMessageTimestamp == null) {
            autoFollowController.followToBottomIfAllowed(
                scrollState = scrollState,
                targetMaxValue = scrollState.maxValue,
                isAutoFollowEnabled = true,
                hasNewerDisplayHistory = latestHasNewerDisplayHistory,
                isLoadingDisplayWindow = latestIsLoadingDisplayWindow,
                isUserDragging = autoFollowController.isUserDragging,
                isStreamingActive = false,
            )
        }
    }

    // 处理显式定位跳转（消息定位器或重试失败跳转），与流式自动跟随解耦且不在组合中读取 scrollState.maxValue。
    LaunchedEffect(
        pendingJumpToMessageTimestamp,
        pendingAnchorReadyVersion,
        messagesCount,
        chatHistory.firstOrNull()?.timestamp,
        chatHistory.lastOrNull()?.timestamp,
    ) {
        val targetTimestamp = pendingJumpToMessageTimestamp ?: return@LaunchedEffect
        val targetIndex = chatHistory.indexOfFirst { it.timestamp == targetTimestamp }
        if (targetIndex < 0) {
            return@LaunchedEffect
        }

        val targetAnchor = messageAnchors[targetTimestamp] ?: return@LaunchedEffect
        val isActualLatestMessage =
            targetIndex == messagesCount - 1 && !hasNewerDisplayHistory
        onAutoScrollToBottomChange?.invoke(isActualLatestMessage)

        try {
            if (targetIndex == messagesCount - 1) {
                scrollState.animateScrollTo(scrollState.maxValue)
            } else {
                val targetOffset =
                    targetAnchor.absoluteTopPx.roundToInt().coerceIn(0, scrollState.maxValue)
                scrollState.animateScrollTo(targetOffset)
            }
            locatedMessage = targetTimestamp
        } catch (e: CancellationException) {
            throw e
        } finally {
            pendingJumpToMessageTimestamp = null
        }
    }

    LaunchedEffect(
        lastMessage?.timestamp,
        lastMessage?.contentStream,
        messageDisplayConfig.showThinkingProcess,
    ) {
        val showThinking = messageDisplayConfig.showThinkingProcess
        val lastAiMessageHasStaticContent =
            lastMessage?.let {
                it.sender == "ai" && hasVisibleStreamingContent(it.content, showThinking)
            } == true
        hasLastAiMessageStartedStreaming = lastAiMessageHasStaticContent

        val shouldAwaitFirstChunk =
            lastMessage?.let {
                it.sender == "ai" && !hasVisibleStreamingContent(it.content, showThinking) && it.contentStream != null
            } == true
        val stream = lastMessage?.contentStream

        if (!lastAiMessageHasStaticContent && shouldAwaitFirstChunk && stream != null) {
            var observedChunks = 0
            var observedVisibleChars = 0
            val accumulated = StringBuilder()
            val firstChunkObserved = kotlinx.coroutines.CancellationException("First visible streaming chunk observed")
            try {
                observeSecondaryStream(
                    observation = {
                        SecondaryStreamObservation(
                            observerName = "chat_area_first_chunk",
                            phase = "secondary_ui_first_chunk",
                            terminalOutcome = "main_stream_failure",
                            chunks = observedChunks,
                            visibleChars = observedVisibleChars,
                        )
                    },
                    onFailure = { secondaryFailure ->
                        AppLogger.w(
                            "ChatArea",
                            secondaryFailure.format(),
                        )
                    }
                ) {
                    stream.collect { chunk ->
                        observedChunks += 1
                        observedVisibleChars += chunk.length
                        if (!hasLastAiMessageStartedStreaming) {
                            accumulated.append(chunk)
                            // 仅在真正出现用户可见正文/可见思考/工具标签时才撤下加载占位，并立即退出收集，
                            // 避免在长回答期间持续占用主线程反复消费上万个流式分片。
                            if (hasVisibleStreamingContent(accumulated.toString(), showThinking)) {
                                hasLastAiMessageStartedStreaming = true
                                throw firstChunkObserved
                            }
                        }
                    }
                }
            } catch (signal: kotlinx.coroutines.CancellationException) {
                if (signal !== firstChunkObserved) throw signal
            }
        }
    }

    LaunchedEffect(
        messagesCount,
        chatHistory.firstOrNull()?.timestamp,
        chatHistory.lastOrNull()?.timestamp,
    ) {
        val visibleTimestamps = chatHistory.mapTo(mutableSetOf()) { it.timestamp }
        messageAnchors.keys
            .toList()
            .filterNot { it in visibleTimestamps }
            .forEach(messageAnchors::remove)
        messageRenderKeyAnchors.keys
            .toList()
            .filterNot { it.timestamp in visibleTimestamps }
            .forEach(messageRenderKeyAnchors::remove)
    }

    val isLatestMessageVisible = messagesCount > 0 && !hasNewerDisplayHistory
    val showLoadingIndicator =
        isLatestMessageVisible &&
            isLoading &&
            (
                lastMessage?.sender == "user" ||
                    lastMessage?.let {
                        it.sender == "ai" &&
                            it.content.isBlank() &&
                            !hasLastAiMessageStartedStreaming
                    } == true
            )
    val shouldHideLastAiMessage =
        isLatestMessageVisible &&
            showLoadingIndicator &&
            chatStyle == ChatStyle.BUBBLE &&
            lastMessage.sender == "ai"
    val visualSessions = remember(currentChatId) { com.kiyori.feature.chat.components.visual.VisualAnswerSessions() }
    val rowsCache = remember(currentChatId) { ChatRowsCache() }
    val effectiveChatHistoryPrefixEpoch =
        chatHistoryPrefixEpoch ?: (chatHistory as? ChatHistoryPrefixEpochProvider)?.prefixEpoch
    val rowsProjection =
        if (effectiveChatHistoryPrefixEpoch != null) {
            // Avoid Compose `remember` O(N) List.equals when the owner provides a verified prefix epoch.
            rowsCache.resolve(
                chatHistory = chatHistory,
                shouldHideLastAiMessage = shouldHideLastAiMessage,
                prefixEpoch = effectiveChatHistoryPrefixEpoch,
            )
        } else {
            remember(rowsCache, chatHistory, shouldHideLastAiMessage) {
                rowsCache.resolve(
                    chatHistory = chatHistory,
                    shouldHideLastAiMessage = shouldHideLastAiMessage,
                )
            }
        }
    val scrollValueProvider: () -> Int = remember(scrollState) { { scrollState.value } }

    // 稳定化上游传入的动作回调，使历史 MessageItem 在流式分片更新时真正跳过重组。
    val latestOnSelectMessageToEdit by rememberUpdatedState(onSelectMessageToEdit)
    val latestOnCopyMessage by rememberUpdatedState(onCopyMessage)
    val latestOnDeleteMessage by rememberUpdatedState(onDeleteMessage)
    val latestOnDeleteCurrentMessageVariant by rememberUpdatedState(onDeleteCurrentMessageVariant)
    val latestOnDeleteMessagesFrom by rememberUpdatedState(onDeleteMessagesFrom)
    val latestOnRollbackToMessage by rememberUpdatedState(onRollbackToMessage)
    val latestOnRegenerateMessage by rememberUpdatedState(onRegenerateMessage)
    val latestOnSwitchMessageVariant by rememberUpdatedState(onSwitchMessageVariant)
    val latestOnSpeakMessage by rememberUpdatedState(onSpeakMessage)
    val latestOnReplyToMessage by rememberUpdatedState(onReplyToMessage)
    val latestOnToggleFavoriteMessage by rememberUpdatedState(onToggleFavoriteMessage)
    val latestOnCreateBranch by rememberUpdatedState(onCreateBranch)
    val latestOnInsertSummary by rememberUpdatedState(onInsertSummary)
    val latestOnMentionRoleFromAvatar by rememberUpdatedState(onMentionRoleFromAvatar)
    val latestOnToggleMultiSelectMode by rememberUpdatedState(onToggleMultiSelectMode)
    val latestOnToggleMessageSelection by rememberUpdatedState(onToggleMessageSelection)

    val stableOnSelectMessageToEdit: ((Int, ChatMessage, String) -> Unit)? =
        remember(onSelectMessageToEdit != null) {
            if (onSelectMessageToEdit != null) {
                { idx, msg, senderType -> latestOnSelectMessageToEdit?.invoke(idx, msg, senderType) }
            } else {
                null
            }
        }
    val stableOnCopyMessage: ((ChatMessage) -> Unit)? =
        remember(onCopyMessage != null) {
            if (onCopyMessage != null) {
                { msg -> latestOnCopyMessage?.invoke(msg) }
            } else {
                null
            }
        }
    val stableOnDeleteMessage: ((Int) -> Unit)? =
        remember(onDeleteMessage != null) {
            if (onDeleteMessage != null) {
                { idx -> latestOnDeleteMessage?.invoke(idx) }
            } else {
                null
            }
        }
    val stableOnDeleteCurrentMessageVariant: ((Int) -> Unit)? =
        remember(onDeleteCurrentMessageVariant != null) {
            if (onDeleteCurrentMessageVariant != null) {
                { idx -> latestOnDeleteCurrentMessageVariant?.invoke(idx) }
            } else {
                null
            }
        }
    val stableOnDeleteMessagesFrom: ((Int) -> Unit)? =
        remember(onDeleteMessagesFrom != null) {
            if (onDeleteMessagesFrom != null) {
                { idx -> latestOnDeleteMessagesFrom?.invoke(idx) }
            } else {
                null
            }
        }
    val stableOnRollbackToMessage: ((Int) -> Unit)? =
        remember(onRollbackToMessage != null) {
            if (onRollbackToMessage != null) {
                { idx -> latestOnRollbackToMessage?.invoke(idx) }
            } else {
                null
            }
        }
    val stableOnRegenerateMessage: ((Int) -> Unit)? =
        remember(onRegenerateMessage != null) {
            if (onRegenerateMessage != null) {
                { idx -> latestOnRegenerateMessage?.invoke(idx) }
            } else {
                null
            }
        }
    val stableOnSwitchMessageVariant: ((Int, Int) -> Unit)? =
        remember(onSwitchMessageVariant != null) {
            if (onSwitchMessageVariant != null) {
                { idx, variant -> latestOnSwitchMessageVariant?.invoke(idx, variant) }
            } else {
                null
            }
        }
    val stableOnSpeakMessage: ((String) -> Unit)? =
        remember(onSpeakMessage != null) {
            if (onSpeakMessage != null) {
                { text -> latestOnSpeakMessage?.invoke(text) }
            } else {
                null
            }
        }
    val stableOnReplyToMessage: ((ChatMessage) -> Unit)? =
        remember(onReplyToMessage != null) {
            if (onReplyToMessage != null) {
                { msg -> latestOnReplyToMessage?.invoke(msg) }
            } else {
                null
            }
        }
    val stableOnToggleFavoriteMessage: ((Long, Boolean) -> Unit)? =
        remember(onToggleFavoriteMessage != null) {
            if (onToggleFavoriteMessage != null) {
                { ts, fav -> latestOnToggleFavoriteMessage?.invoke(ts, fav) }
            } else {
                null
            }
        }
    val stableOnCreateBranch: ((Long) -> Unit)? =
        remember(onCreateBranch != null) {
            if (onCreateBranch != null) {
                { ts -> latestOnCreateBranch?.invoke(ts) }
            } else {
                null
            }
        }
    val stableOnInsertSummary: ((ChatMessage) -> Unit)? =
        remember(onInsertSummary != null) {
            if (onInsertSummary != null) {
                { msg -> latestOnInsertSummary?.invoke(msg) }
            } else {
                null
            }
        }
    val stableOnMentionRoleFromAvatar: ((String) -> Unit)? =
        remember(onMentionRoleFromAvatar != null) {
            if (onMentionRoleFromAvatar != null) {
                { role -> latestOnMentionRoleFromAvatar?.invoke(role) }
            } else {
                null
            }
        }
    val stableOnToggleMultiSelectMode: ((Int?) -> Unit)? =
        remember(onToggleMultiSelectMode != null) {
            if (onToggleMultiSelectMode != null) {
                { idx -> latestOnToggleMultiSelectMode?.invoke(idx) }
            } else {
                null
            }
        }
    val onRowAnchorPositioned: (ChatDisplayRow, ChatScrollMessageAnchor) -> Unit =
        remember(currentChatId, messageAnchors, messageRenderKeyAnchors) {
            { row, anchor ->
                val ts = row.message.timestamp
                val hadPrimaryAnchor = messageAnchors.containsKey(ts)
                messageRenderKeyAnchors[row.stableKey] = anchor
                if (row.timestampOccurrence == 0 || !hadPrimaryAnchor) {
                    messageAnchors[ts] = anchor
                }
                if (!hadPrimaryAnchor && pendingJumpToMessageTimestamp == ts) {
                    pendingAnchorReadyVersion += 1
                }
            }
        }
    val onRowEnterTextSelection: (MessageRenderKey) -> Unit =
        remember(currentChatId) {
            { renderKey ->
                selectAllTrigger = 0
                activeTextSelectionSnapshot = null
                activeTextSelectionKey = renderKey
            }
        }
    val onRowTextSelectionSnapshotChange: (MessageRenderKey, ChatInlineTextSelectionSnapshot) -> Unit =
        remember(currentChatId) {
            { renderKey, snapshot ->
                if (activeTextSelectionKey == renderKey) {
                    activeTextSelectionSnapshot = snapshot
                }
            }
        }
    val onRowToggleSelection: (Int) -> Unit =
        remember {
            { idx -> latestOnToggleMessageSelection?.invoke(idx) }
        }

    // Freeze the reading position on DOWN. Waiting for a list drag misses chart scrubs and button taps.
    val pauseFollow by rememberUpdatedState<() -> Unit> {
        if (autoScrollToBottom && (isLoading || lastMessage?.contentStream != null)) {
            onAutoScrollToBottomChange?.invoke(false)
            if (autoFollowController.isProgrammaticFollowActive && scrollState.isScrollInProgress && !autoFollowController.isUserDragging) {
                coroutineScope.launch { autoFollowController.stopProgrammaticFollow(scrollState) }
            }
        }
    }
    val onVisualTouch = remember { { pauseFollow() } }
    CompositionLocalProvider(
        LocalChatMessageDisplayConfig provides messageDisplayConfig,
        com.kiyori.feature.chat.components.visual.LocalVisualSessions provides visualSessions,
        com.kiyori.feature.chat.components.visual.LocalVisualInteractionStart provides onVisualTouch,
    ) {
    Box(
        modifier =
            modifier
                .background(Color.Transparent)
                .onGloballyPositioned { coordinates ->
                    viewportHeightPx = coordinates.size.height
                    chatAreaRootOffset = coordinates.positionInRoot()
                },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    // 输入栏占据实际视口。留白在滚动层之外，避免消息从悬浮栏下沿露出或接收误触。
                    .padding(horizontal = horizontalPadding)
                    .padding(bottom = bottomPadding)
                    .verticalScroll(scrollState)
                    .background(Color.Transparent)
                    .padding(top = topPadding + failureHeight),
        ) {
            if (isLoadingDisplayWindow) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.loading), modifier = Modifier.padding(start = 8.dp))
                }
            }
            if (hasOlderDisplayHistory) {
                Text(
                    text = stringResource(id = R.string.load_more_history),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                onAutoScrollToBottomChange?.invoke(false)
                                if (!isLoadingDisplayWindow) {
                                    onLoadOlderDisplayWindow?.invoke()
                                }
                            }
                            .padding(vertical = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            if (
                showStarterSuggestions &&
                rowsProjection.rows.isEmpty() &&
                !isLoadingDisplayWindow &&
                !hasOlderDisplayHistory &&
                !hasNewerDisplayHistory
            ) {
                val viewportHeightDp = with(density) { viewportHeightPx.toDp() }
                val emptyStateMinHeight =
                    (viewportHeightDp - topPadding - failureHeight - bottomPadding - 24.dp)
                        .coerceAtLeast(240.dp)
                ChatEmptyConversationState(
                    hasBackgroundImage = hasBackgroundImage,
                    minHeight = emptyStateMinHeight,
                    onStarterClick = { starterPrompt ->
                        val directHandler = onSelectStarterPrompt
                        if (directHandler != null) {
                            directHandler(starterPrompt)
                        } else {
                            onAskAiAboutSelectedText?.invoke(starterPrompt)
                        }
                    },
                )
            }

            rowsProjection.rows.forEach { row ->
                key(row.stableKey) {
                    ChatMessageRowHost(
                        row = row,
                        located = locatedMessage == row.message.timestamp,
                        currentChatId = currentChatId,
                        isLoading = isLoading,
                        enableDialogs = enableDialogs,
                        userMessageColor = userMessageColor,
                        aiMessageColor = aiMessageColor,
                        userTextColor = userTextColor,
                        aiTextColor = aiTextColor,
                        systemMessageColor = systemMessageColor,
                        systemTextColor = systemTextColor,
                        thinkingBackgroundColor = thinkingBackgroundColor,
                        thinkingTextColor = thinkingTextColor,
                        onSelectMessageToEdit = stableOnSelectMessageToEdit,
                        onCopyMessage = stableOnCopyMessage,
                        onDeleteMessage = stableOnDeleteMessage,
                        onDeleteCurrentMessageVariant = stableOnDeleteCurrentMessageVariant,
                        onDeleteMessagesFrom = stableOnDeleteMessagesFrom,
                        onRollbackToMessage = stableOnRollbackToMessage,
                        onRegenerateMessage = stableOnRegenerateMessage,
                        onSwitchMessageVariant = stableOnSwitchMessageVariant,
                        onSpeakMessage = stableOnSpeakMessage,
                        onReplyToMessage = stableOnReplyToMessage,
                        onToggleFavoriteMessage = stableOnToggleFavoriteMessage,
                        onCreateBranch = stableOnCreateBranch,
                        onInsertSummary = stableOnInsertSummary,
                        onMentionRoleFromAvatar = stableOnMentionRoleFromAvatar,
                        chatStyle = chatStyle,
                        showMessageTokenStats = showMessageTokenStats,
                        showMessageTimingStats = showMessageTimingStats,
                        showMessageTimestamp = showMessageTimestamp,
                        cursorUserBubbleLiquidGlass = cursorUserBubbleLiquidGlass,
                        cursorUserBubbleWaterGlass = cursorUserBubbleWaterGlass,
                        bubbleUserBubbleLiquidGlass = bubbleUserBubbleLiquidGlass,
                        bubbleUserBubbleWaterGlass = bubbleUserBubbleWaterGlass,
                        bubbleAiBubbleLiquidGlass = bubbleAiBubbleLiquidGlass,
                        bubbleAiBubbleWaterGlass = bubbleAiBubbleWaterGlass,
                        isMultiSelectMode = isMultiSelectMode,
                        isSelected = isMultiSelectMode && selectedMessageIndices.contains(row.index),
                        onToggleSelectionByIndex = onRowToggleSelection,
                        onToggleMultiSelectMode = stableOnToggleMultiSelectMode,
                        isTextSelecting = activeTextSelectionKey == row.stableKey,
                        hasAnyTextSelectionActive = activeTextSelectionKey != null,
                        selectAllTrigger = if (activeTextSelectionKey == row.stableKey) selectAllTrigger else 0,
                        scrollValueProvider = scrollValueProvider,
                        onEnterTextSelectionByKey = onRowEnterTextSelection,
                        onExitTextSelection = exitTextSelection,
                        onTextSelectionSnapshotChangeByKey = onRowTextSelectionSnapshotChange,
                        onAnchorPositioned = onRowAnchorPositioned,
                        bubbleUserImageStyle = bubbleUserImageStyle,
                        bubbleAiImageStyle = bubbleAiImageStyle,
                        bubbleUserRoundedCornersEnabled = bubbleUserRoundedCornersEnabled,
                        bubbleAiRoundedCornersEnabled = bubbleAiRoundedCornersEnabled,
                        bubbleUserContentPaddingLeft = bubbleUserContentPaddingLeft,
                        bubbleUserContentPaddingRight = bubbleUserContentPaddingRight,
                        bubbleAiContentPaddingLeft = bubbleAiContentPaddingLeft,
                        bubbleAiContentPaddingRight = bubbleAiContentPaddingRight,
                        onShowMessage = notifyMessage,
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
            }

            if (hasNewerDisplayHistory) {
                Text(
                    text = stringResource(id = R.string.load_newer_history),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!isLoadingDisplayWindow) {
                                    onLoadNewerDisplayWindow?.invoke()
                                }
                            }
                            .padding(vertical = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            if (showLoadingIndicator) {
                when (chatStyle) {
                    ChatStyle.BUBBLE -> {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 0.dp)
                                    .offset(y = (-24).dp),
                        ) {
                            Box(modifier = Modifier.padding(start = 16.dp)) {
                                if (showChatFloatingDotsAnimation) {
                                    LoadingDotsIndicator(aiTextColor)
                                }
                            }
                        }
                    }

                    ChatStyle.CURSOR -> {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 0.dp),
                        ) {
                            Box(modifier = Modifier.padding(start = 16.dp)) {
                                if (showChatFloatingDotsAnimation) {
                                    LoadingDotsIndicator(aiTextColor)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        if (visibleLoadFailure != null || selectionReadFailure != null) {
            val failure = visibleLoadFailure
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = topPadding)
                    .onGloballyPositioned { failureHeightPx = it.size.height }
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        stringResource(
                            if (selectionReadFailure != null) R.string.chat_selection_read_failed
                            else if (failure?.historyChanged == true) R.string.chat_window_history_changed
                            else R.string.chat_window_load_failed,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow {
                        TextButton(
                            enabled = !isLoadingDisplayWindow,
                            onClick = {
                                if (selectionReadFailure != null) {
                                    onRetrySelectionRead?.invoke(selectionReadFailure)
                                } else if (failure != null) {
                                    failure.targetTimestamp?.let { pendingJumpToMessageTimestamp = it }
                                    onRetryDisplayWindow?.invoke(failure)
                                }
                            },
                        ) { Text(stringResource(R.string.chat_window_retry)) }
                        if (selectionReadFailure == null && failure != null) {
                            TextButton(onClick = { onDismissDisplayWindowFailure?.invoke(failure) }) {
                                Text(stringResource(R.string.close))
                            }
                        }
                    }
                }
            }
        }

        val isProgrammaticFollowActiveProvider: () -> Boolean =
            remember(autoFollowController) { { autoFollowController.isProgrammaticFollowActive } }
        val scrollNavigatorVerticalOffset =
            ((topPadding + failureHeight - bottomPadding) / 2f).coerceIn((-96).dp, 48.dp)
        ChatScrollNavigator(
            chatHistory = chatHistory,
            currentChatId = currentChatId,
            scrollState = scrollState,
            messageAnchors = messageAnchors,
            viewportHeightPx = viewportHeightPx,
            autoScrollToBottom = autoScrollToBottom,
            hasNewerDisplayHistory = hasNewerDisplayHistory,
            isProgrammaticFollowActiveProvider = isProgrammaticFollowActiveProvider,
            loadLocatorEntries = loadMessageLocatorEntries,
            onRequestLatestMessages = onShowLatestDisplayWindow,
            onAutoScrollToBottomChange = onAutoScrollToBottomChange,
            onToggleFavoriteMessage = onToggleFavoriteMessage,
            onJumpToMessageTimestamp = { targetTimestamp ->
                pendingJumpToMessageTimestamp = targetTimestamp
                val targetIndex = chatHistory.indexOfFirst { it.timestamp == targetTimestamp }
                if (targetIndex >= 0) {
                    val isActualLatestMessage =
                        targetIndex == messagesCount - 1 && !hasNewerDisplayHistory
                    onAutoScrollToBottomChange?.invoke(isActualLatestMessage)
                } else if (onRevealMessageForLocator != null) {
                    onAutoScrollToBottomChange?.invoke(false)
                    coroutineScope.launch {
                        val didReveal = onRevealMessageForLocator.invoke(targetTimestamp)
                        if (
                            !didReveal &&
                            pendingJumpToMessageTimestamp == targetTimestamp &&
                            chatHistory.none { it.timestamp == targetTimestamp }
                        ) {
                            pendingJumpToMessageTimestamp = null
                        }
                    }
                } else {
                    pendingJumpToMessageTimestamp = null
                }
            },
            onJumpToMessage = { targetIndex ->
                chatHistory.getOrNull(targetIndex)?.let { targetMessage ->
                    val isActualLatestMessage =
                        targetIndex == messagesCount - 1 && !hasNewerDisplayHistory
                    onAutoScrollToBottomChange?.invoke(isActualLatestMessage)
                    pendingJumpToMessageTimestamp = targetMessage.timestamp
                }
            },
            modifier =
                Modifier
                    .align(Alignment.CenterEnd)
                    .offset(y = scrollNavigatorVerticalOffset)
                    .padding(end = 10.dp),
        )

        val currentSelectionSnapshot = activeTextSelectionSnapshot
        if (activeTextSelectionKey != null && currentSelectionSnapshot != null) {
            val topInsetPx = with(density) { (topPadding + failureHeight).roundToPx() }
            val bottomInsetPx = with(density) { bottomPadding.roundToPx() }
            ChatTextSelectionToolbar(
                snapshot = currentSelectionSnapshot,
                areaRootOffset = chatAreaRootOffset,
                topInsetPx = topInsetPx,
                bottomInsetPx = bottomInsetPx,
                modifier = Modifier.align(Alignment.TopStart),
                onAskAi = {
                    val selected = currentSelectionSnapshot.selectedText.trim()
                    if (selected.isNotEmpty()) {
                        onAskAiAboutSelectedText?.invoke(selected)
                        exitTextSelection()
                    }
                },
                onCopy = {
                    val selected = currentSelectionSnapshot.selectedText
                    if (selected.isNotEmpty()) {
                        context.copyPlainTextToClipboard("Kiyori message selection", selected)
                        notifyMessage(localizedResources.getString(R.string.message_copied_to_clipboard))
                        exitTextSelection()
                    }
                },
                onSelectAll = {
                    selectAllTrigger += 1
                },
                onSearch = {
                    val selected = currentSelectionSnapshot.selectedText.trim()
                    if (selected.isNotEmpty()) {
                        exitTextSelection()
                        if (searchWebText != null) {
                            searchWebText.invoke(selected)
                        } else {
                            runCatching {
                                val intent =
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.bing.com/search?q=${Uri.encode(selected)}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }.onFailure {
                                AppLogger.w("ChatArea", "Open web search fallback failed", it)
                                notifyMessage(localizedResources.getString(R.string.operation_failed))
                            }
                        }
                    }
                },
                onTranslate = {
                    val selected = currentSelectionSnapshot.selectedText.trim()
                    if (selected.isNotEmpty()) {
                        exitTextSelection()
                        translateSelectedText = selected
                    }
                },
                onShare = {
                    val selected = currentSelectionSnapshot.selectedText
                    if (selected.isNotEmpty()) {
                        exitTextSelection()
                        runCatching {
                            val shareIntent =
                                Intent(Intent.ACTION_SEND)
                                    .setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, selected)
                            context.startActivity(
                                Intent.createChooser(
                                    shareIntent,
                                    localizedResources.getString(R.string.chat_text_selection_share_title),
                                )
                            )
                        }.onFailure {
                            AppLogger.w("ChatArea", "Share selected text failed", it)
                            notifyMessage(localizedResources.getString(R.string.share_failed))
                        }
                    }
                },
            )
        }

        translateSelectedText?.let { pendingTranslate ->
            BrowserSelectedTextTranslationDialog(
                text = pendingTranslate,
                onDismiss = { translateSelectedText = null },
            )
        }

        if (onShowToast == null) {
            SnackbarHost(
                hostState = snackbarFeedback.hostState,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = bottomPadding + 12.dp),
            )
        }
    }
    }
}

/**
 * 稳定参数边界：消费不可变 [ChatDisplayRow] 并绑定行级记忆化回调，
 * 使流式尾行更新时历史行完整跳过重组。
 */
@Composable
private fun ChatMessageRowHost(
    row: ChatDisplayRow,
    located: Boolean,
    currentChatId: String,
    isLoading: Boolean,
    enableDialogs: Boolean,
    userMessageColor: Color,
    aiMessageColor: Color,
    userTextColor: Color,
    aiTextColor: Color,
    systemMessageColor: Color,
    systemTextColor: Color,
    thinkingBackgroundColor: Color,
    thinkingTextColor: Color,
    onSelectMessageToEdit: ((Int, ChatMessage, String) -> Unit)?,
    onCopyMessage: ((ChatMessage) -> Unit)?,
    onDeleteMessage: ((Int) -> Unit)?,
    onDeleteCurrentMessageVariant: ((Int) -> Unit)?,
    onDeleteMessagesFrom: ((Int) -> Unit)?,
    onRollbackToMessage: ((Int) -> Unit)?,
    onRegenerateMessage: ((Int) -> Unit)?,
    onSwitchMessageVariant: ((Int, Int) -> Unit)?,
    onSpeakMessage: ((String) -> Unit)?,
    onReplyToMessage: ((ChatMessage) -> Unit)?,
    onToggleFavoriteMessage: ((Long, Boolean) -> Unit)?,
    onCreateBranch: ((Long) -> Unit)?,
    onInsertSummary: ((ChatMessage) -> Unit)?,
    onMentionRoleFromAvatar: ((String) -> Unit)?,
    chatStyle: ChatStyle,
    showMessageTokenStats: Boolean,
    showMessageTimingStats: Boolean,
    showMessageTimestamp: Boolean,
    cursorUserBubbleLiquidGlass: Boolean,
    cursorUserBubbleWaterGlass: Boolean,
    bubbleUserBubbleLiquidGlass: Boolean,
    bubbleUserBubbleWaterGlass: Boolean,
    bubbleAiBubbleLiquidGlass: Boolean,
    bubbleAiBubbleWaterGlass: Boolean,
    isMultiSelectMode: Boolean,
    isSelected: Boolean,
    onToggleSelectionByIndex: (Int) -> Unit,
    onToggleMultiSelectMode: ((Int?) -> Unit)?,
    isTextSelecting: Boolean,
    hasAnyTextSelectionActive: Boolean,
    selectAllTrigger: Int,
    scrollValueProvider: () -> Int,
    onEnterTextSelectionByKey: (MessageRenderKey) -> Unit,
    onExitTextSelection: () -> Unit,
    onTextSelectionSnapshotChangeByKey: (MessageRenderKey, ChatInlineTextSelectionSnapshot) -> Unit,
    onAnchorPositioned: (ChatDisplayRow, ChatScrollMessageAnchor) -> Unit,
    bubbleUserImageStyle: BubbleImageStyleConfig?,
    bubbleAiImageStyle: BubbleImageStyleConfig?,
    bubbleUserRoundedCornersEnabled: Boolean,
    bubbleAiRoundedCornersEnabled: Boolean,
    bubbleUserContentPaddingLeft: Float,
    bubbleUserContentPaddingRight: Float,
    bubbleAiContentPaddingLeft: Float,
    bubbleAiContentPaddingRight: Float,
    onShowMessage: (String) -> Unit,
) {
    val onToggleSelection = remember(row.index, onToggleSelectionByIndex) {
        { onToggleSelectionByIndex(row.index) }
    }
    val onEnterTextSelection = remember(row.stableKey, onEnterTextSelectionByKey) {
        { onEnterTextSelectionByKey(row.stableKey) }
    }
    val onTextSelectionSnapshotChange = remember(row.stableKey, onTextSelectionSnapshotChangeByKey) {
        { snapshot: ChatInlineTextSelectionSnapshot ->
            onTextSelectionSnapshotChangeByKey(row.stableKey, snapshot)
        }
    }

    Box(
        modifier =
            Modifier.background(
                if (located) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f) else Color.Transparent,
                com.kiyori.design.theme.KiyoriUiShapes.card,
            ).onGloballyPositioned { coordinates ->
                onAnchorPositioned(
                    row,
                    ChatScrollMessageAnchor(
                        absoluteTopPx = coordinates.positionInParent().y,
                        heightPx = coordinates.size.height,
                    ),
                )
            },
    ) {
        CompositionLocalProvider(
            com.kiyori.feature.chat.components.visual.LocalMessageOccurrence provides row.timestampOccurrence,
        ) {
            MessageItem(
                index = row.index,
                currentChatId = currentChatId,
                message = row.message,
                isLoading = isLoading,
                enableDialogs = enableDialogs,
                userMessageColor = userMessageColor,
                aiMessageColor = aiMessageColor,
                userTextColor = userTextColor,
                aiTextColor = aiTextColor,
                systemMessageColor = systemMessageColor,
                systemTextColor = systemTextColor,
                thinkingBackgroundColor = thinkingBackgroundColor,
                thinkingTextColor = thinkingTextColor,
                onSelectMessageToEdit = onSelectMessageToEdit,
                onCopyMessage = onCopyMessage,
                onDeleteMessage = onDeleteMessage,
                onDeleteCurrentMessageVariant = onDeleteCurrentMessageVariant,
                onDeleteMessagesFrom = onDeleteMessagesFrom,
                onRollbackToMessage = onRollbackToMessage,
                onRegenerateMessage = onRegenerateMessage,
                onSwitchMessageVariant = onSwitchMessageVariant,
                onSpeakMessage = onSpeakMessage,
                onReplyToMessage = onReplyToMessage,
                onToggleFavoriteMessage = onToggleFavoriteMessage,
                onCreateBranch = onCreateBranch,
                onInsertSummary = onInsertSummary,
                onMentionRoleFromAvatar = onMentionRoleFromAvatar,
                chatStyle = chatStyle,
                showMessageTokenStats = showMessageTokenStats,
                showMessageTimingStats = showMessageTimingStats,
                showMessageTimestamp = showMessageTimestamp,
                cursorUserBubbleLiquidGlass = cursorUserBubbleLiquidGlass,
                cursorUserBubbleWaterGlass = cursorUserBubbleWaterGlass,
                bubbleUserBubbleLiquidGlass = bubbleUserBubbleLiquidGlass,
                bubbleUserBubbleWaterGlass = bubbleUserBubbleWaterGlass,
                bubbleAiBubbleLiquidGlass = bubbleAiBubbleLiquidGlass,
                bubbleAiBubbleWaterGlass = bubbleAiBubbleWaterGlass,
                isHidden = row.isHidden,
                isMultiSelectMode = isMultiSelectMode,
                isSelected = isSelected,
                onToggleSelection = onToggleSelection,
                onToggleMultiSelectMode = onToggleMultiSelectMode,
                isTextSelecting = isTextSelecting,
                hasAnyTextSelectionActive = hasAnyTextSelectionActive,
                selectAllTrigger = selectAllTrigger,
                scrollValueProvider = scrollValueProvider,
                onEnterTextSelection = onEnterTextSelection,
                onExitTextSelection = onExitTextSelection,
                onTextSelectionSnapshotChange = onTextSelectionSnapshotChange,
                messageIndex = row.index,
                bubbleUserImageStyle = bubbleUserImageStyle,
                bubbleAiImageStyle = bubbleAiImageStyle,
                bubbleUserRoundedCornersEnabled = bubbleUserRoundedCornersEnabled,
                bubbleAiRoundedCornersEnabled = bubbleAiRoundedCornersEnabled,
                bubbleUserContentPaddingLeft = bubbleUserContentPaddingLeft,
                bubbleUserContentPaddingRight = bubbleUserContentPaddingRight,
                bubbleAiContentPaddingLeft = bubbleAiContentPaddingLeft,
                bubbleAiContentPaddingRight = bubbleAiContentPaddingRight,
                onShowMessage = onShowMessage,
            )
        }
    }
}

/** 单个消息项组件 将消息渲染逻辑提取到单独的组件，减少重组范围 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageItem(
    index: Int,
    currentChatId: String,
    message: ChatMessage,
    isLoading: Boolean,
    enableDialogs: Boolean,
    userMessageColor: Color,
    aiMessageColor: Color,
    userTextColor: Color,
    aiTextColor: Color,
    systemMessageColor: Color,
    systemTextColor: Color,
    thinkingBackgroundColor: Color,
    thinkingTextColor: Color,
    onSelectMessageToEdit: ((Int, ChatMessage, String) -> Unit)?,
    onCopyMessage: ((ChatMessage) -> Unit)?,
    onDeleteMessage: ((Int) -> Unit)?,
    onDeleteCurrentMessageVariant: ((Int) -> Unit)?,
    onDeleteMessagesFrom: ((Int) -> Unit)?,
    onRollbackToMessage: ((Int) -> Unit)? = null, // 回滚到指定消息的回调
    onRegenerateMessage: ((Int) -> Unit)? = null,
    onSwitchMessageVariant: ((Int, Int) -> Unit)? = null,
    onSpeakMessage: ((String) -> Unit)? = null, // 添加朗读回调
    onReplyToMessage: ((ChatMessage) -> Unit)? = null, // 添加回复回调
    onToggleFavoriteMessage: ((Long, Boolean) -> Unit)? = null,
    onCreateBranch: ((Long) -> Unit)? = null, // 添加创建分支回调
    onInsertSummary: ((ChatMessage) -> Unit)? = null, // 添加插入总结回调
    onMentionRoleFromAvatar: ((String) -> Unit)? = null, // 长按角色头像提及
    chatStyle: ChatStyle, // 新增参数
    showMessageTokenStats: Boolean = false,
    showMessageTimingStats: Boolean = false,
    showMessageTimestamp: Boolean = false,
    cursorUserBubbleLiquidGlass: Boolean = false,
    cursorUserBubbleWaterGlass: Boolean = false,
    bubbleUserBubbleLiquidGlass: Boolean = false,
    bubbleUserBubbleWaterGlass: Boolean = false,
    bubbleAiBubbleLiquidGlass: Boolean = false,
    bubbleAiBubbleWaterGlass: Boolean = false,
    isHidden: Boolean = false, // 新增参数控制隐藏
    isMultiSelectMode: Boolean = false, // 是否处于多选模式
    isSelected: Boolean = false, // 是否被选中
    onToggleSelection: (() -> Unit)? = null, // 切换选中状态的回调
    onToggleMultiSelectMode: ((Int?) -> Unit)? = null, // 切换多选模式的回调，可传入要初始选中的消息索引
    isTextSelecting: Boolean = false,
    hasAnyTextSelectionActive: Boolean = false,
    selectAllTrigger: Int = 0,
    scrollValueProvider: () -> Int = { 0 },
    onEnterTextSelection: (() -> Unit)? = null,
    onExitTextSelection: (() -> Unit)? = null,
    onTextSelectionSnapshotChange: ((ChatInlineTextSelectionSnapshot) -> Unit)? = null,
    messageIndex: Int, // 消息索引，用于进入多选时自动选中
    bubbleUserImageStyle: BubbleImageStyleConfig? = null,
    bubbleAiImageStyle: BubbleImageStyleConfig? = null,
    bubbleUserRoundedCornersEnabled: Boolean = true,
    bubbleAiRoundedCornersEnabled: Boolean = true,
    bubbleUserContentPaddingLeft: Float = 12f,
    bubbleUserContentPaddingRight: Float = 12f,
    bubbleAiContentPaddingLeft: Float = 12f,
    bubbleAiContentPaddingRight: Float = 12f,
    onShowMessage: (String) -> Unit = {},
) {
    var showContextMenu by remember(currentChatId, message.timestamp) { mutableStateOf(false) }
    var showMessageInfoDialog by remember(currentChatId, message.timestamp) { mutableStateOf(false) }
    var showHiddenUserMessageDialog by remember(currentChatId, message.timestamp) { mutableStateOf(false) }
    var showDeleteMessageConfirmDialog by remember(currentChatId, message.timestamp) { mutableStateOf(false) }
    var copyPreviewText by remember(currentChatId, message.timestamp) { mutableStateOf<String?>(null) }
    var pluginMenuBusy by remember(currentChatId, message.timestamp) { mutableStateOf(false) }
    var toolPkgDialogRequest by remember(currentChatId, message.timestamp) {
        mutableStateOf<ChatMessageMenuDialogRequest?>(null)
    }
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()
    val messageInteractionSource = remember { MutableInteractionSource() }

    // 只有用户和AI的消息才能被操作
    val isActionable = message.sender == "user" || message.sender == "ai"
    val isHiddenUserMessage = isHiddenUserPlaceholder(message)
    val isStreamingMessage = message.contentStream != null
    // 严禁在组合阶段对长消息同步跑多轮正则清理；仅打开操作菜单或点击复制时才按需计算。
    val cleanTextForActions =
        remember(message.content, showContextMenu) {
            if (!showContextMenu) {
                ""
            } else {
                cleanMessageContentForCopy(message.content)
            }
        }
    val hasReadableText = message.content.isNotBlank()
    var pluginMenuItems by remember(currentChatId, message.timestamp) {
        mutableStateOf<List<ChatMessageMenuItemDefinition>>(emptyList())
    }

    fun buildPluginMenuItemParams(): ChatMessageMenuItemParams =
        ChatMessageMenuItemParams(
            context = context,
            chatId = currentChatId,
            messageIndex = messageIndex,
            message = message
        )

    val openMessageActionDrawer = {
        pluginMenuItems =
            if (!isHiddenUserMessage && enableDialogs) {
                ChatMessageMenuItemRegistry.createMenuItems(buildPluginMenuItemParams())
            } else {
                emptyList()
            }
        showContextMenu = true
    }

    val boxInteractionModifier =
        if (isTextSelecting) {
            Modifier
        } else {
            Modifier.combinedClickable(
                interactionSource = messageInteractionSource,
                indication = null,
                onClick = {
                    if (hasAnyTextSelectionActive) {
                        onExitTextSelection?.invoke()
                    } else if (isMultiSelectMode && isActionable) {
                        onToggleSelection?.invoke()
                    } else if (!isMultiSelectMode && enableDialogs && isHiddenUserMessage) {
                        showHiddenUserMessageDialog = true
                    }
                },
                onLongClick = {
                    if (hasAnyTextSelectionActive) {
                        onExitTextSelection?.invoke()
                    } else if (!isMultiSelectMode && isActionable) {
                        openMessageActionDrawer()
                    }
                },
            )
        }

    Box(
        modifier =
            Modifier
                .alpha(if (isHidden) 0f else 1f)
                .then(
                    if (isSelected) {
                        Modifier.background(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                            shape = KiyoriUiShapes.small
                        )
                    } else {
                        Modifier
                    }
                )
                .then(boxInteractionModifier),
    ) {
        Column {
            if (isTextSelecting) {
                // 仅在原地文本选择激活时延迟读取 scrollState.value，彻底消除滚动时全列表逐像素重组（修复 BUG-01）。
                ChatInlineSelectableMessageContent(
                    message = message,
                    textColor = if (message.sender == "user") userTextColor else aiTextColor,
                    containerColor = if (message.sender == "user") userMessageColor else aiMessageColor,
                    selectAllTrigger = selectAllTrigger,
                    scrollValue = scrollValueProvider(),
                    onSnapshotChange = { snapshot -> onTextSelectionSnapshotChange?.invoke(snapshot) },
                    onExitSelection = { onExitTextSelection?.invoke() },
                )
            } else {
                val hostContext = remember(currentChatId, message.timestamp, message.selectedVariantIndex) {
                    XmlRenderHostContext(
                        runtimeSlot = "MAIN",
                        chatId = currentChatId,
                        messageId = message.timestamp,
                        messageRevision = message.selectedVariantIndex,
                        readOnly = currentChatId.isBlank(),
                    )
                }
                CompositionLocalProvider(LocalXmlRenderHostContext provides hostContext) {
                    when (chatStyle) {
                        ChatStyle.CURSOR -> {
                            CursorStyleChatMessage(
                                message = message,
                                userMessageColor = userMessageColor,
                                userMessageLiquidGlassEnabled = cursorUserBubbleLiquidGlass,
                                userMessageWaterGlassEnabled = cursorUserBubbleWaterGlass,
                                aiMessageColor = aiMessageColor,
                                userTextColor = userTextColor,
                                aiTextColor = aiTextColor,
                                systemMessageColor = systemMessageColor,
                                systemTextColor = systemTextColor,
                                thinkingBackgroundColor = thinkingBackgroundColor,
                                thinkingTextColor = thinkingTextColor,
                                supportToolMarkup = true,
                                initialThinkingExpanded = false,
                                onDeleteMessage = onDeleteMessage,
                                index = index,
                                enableDialogs = enableDialogs,
                                onEditSummary = { summaryMessage ->
                                    onSelectMessageToEdit?.invoke(index, summaryMessage, "summary")
                                }
                            )
                        }

                        ChatStyle.BUBBLE -> {
                            BubbleStyleChatMessage(
                                message = message,
                                userMessageColor = userMessageColor,
                                aiMessageColor = aiMessageColor,
                                userTextColor = userTextColor,
                                aiTextColor = aiTextColor,
                                systemMessageColor = systemMessageColor,
                                systemTextColor = systemTextColor,
                                userMessageLiquidGlassEnabled = bubbleUserBubbleLiquidGlass,
                                userMessageWaterGlassEnabled = bubbleUserBubbleWaterGlass,
                                aiMessageLiquidGlassEnabled = bubbleAiBubbleLiquidGlass,
                                aiMessageWaterGlassEnabled = bubbleAiBubbleWaterGlass,
                                userBubbleImageStyle = bubbleUserImageStyle,
                                aiBubbleImageStyle = bubbleAiImageStyle,
                                bubbleUserRoundedCornersEnabled = bubbleUserRoundedCornersEnabled,
                                bubbleAiRoundedCornersEnabled = bubbleAiRoundedCornersEnabled,
                                bubbleUserContentPaddingLeft = bubbleUserContentPaddingLeft,
                                bubbleUserContentPaddingRight = bubbleUserContentPaddingRight,
                                bubbleAiContentPaddingLeft = bubbleAiContentPaddingLeft,
                                bubbleAiContentPaddingRight = bubbleAiContentPaddingRight,
                                isHidden = isHidden,
                                onDeleteMessage = onDeleteMessage,
                                index = index,
                                enableDialogs = enableDialogs,
                                onRoleAvatarLongPress = onMentionRoleFromAvatar,
                                onEditSummary = { summaryMessage ->
                                    onSelectMessageToEdit?.invoke(index, summaryMessage, "summary")
                                }
                            )
                        }
                    }
                }
            }

            if (message.sender == "ai" && !isStreamingMessage && !isHidden && !isMultiSelectMode && !isTextSelecting) {
                AiMessageActionBar(
                    message = message,
                    isLoading = isLoading,
                    hasReadableText = hasReadableText,
                    showMessageTokenStats = showMessageTokenStats,
                    showMessageTimingStats = showMessageTimingStats,
                    showMessageTimestamp = showMessageTimestamp,
                    onQuickCopy = {
                        val copyText = cleanTextForActions.ifBlank { cleanMessageContentForCopy(message.content) }
                        if (copyText.isNotBlank()) {
                            context.copyPlainTextToClipboard("Kiyori message", copyText)
                            onCopyMessage?.invoke(message)
                            onShowMessage(localizedResources.getString(R.string.message_copied_to_clipboard))
                        }
                    },
                    onOpenCopyPreview = {
                        if (enableDialogs) {
                            copyPreviewText = cleanTextForActions.ifBlank { cleanMessageContentForCopy(message.content) }
                        }
                    },
                    onRegenerate = onRegenerateMessage?.let { cb -> { cb(index) } },
                    onReadAloud = onSpeakMessage?.let { cb -> { cb(message.content) } },
                    onToggleFavorite = onToggleFavoriteMessage?.let { cb ->
                        {
                            val nextFav = !message.isFavorite
                            cb(message.timestamp, nextFav)
                            onShowMessage(
                                localizedResources.getString(
                                    if (nextFav) R.string.chat_favorite_added else R.string.chat_favorite_removed,
                                )
                            )
                        }
                    },
                    onOpenMoreActions = {
                        if (enableDialogs) {
                            openMessageActionDrawer()
                        }
                    },
                    onOpenMessageInfo = {
                        if (enableDialogs) {
                            showMessageInfoDialog = true
                        }
                    },
                    onSelectVariant = onSwitchMessageVariant?.let { cb ->
                        { targetVariantIndex -> cb(index, targetVariantIndex) }
                    },
                )
            } else if (message.sender == "ai" &&
                (
                    message.variantCount > 1 ||
                        (showMessageTokenStats && hasDisplayableTokenStats(message)) ||
                        (showMessageTimingStats && hasDisplayableTimingStats(message)) ||
                        (showMessageTimestamp && hasDisplayableMessageTimestamp(message))
                )
            ) {
                MessageFooterBar(
                    message = message,
                    showMessageTokenStats = showMessageTokenStats,
                    showMessageTimingStats = showMessageTimingStats,
                    showMessageTimestamp = showMessageTimestamp,
                    onSelectVariant = { targetVariantIndex ->
                        onSwitchMessageVariant?.invoke(index, targetVariantIndex)
                    },
                )
            }
        }

        if (showContextMenu && enableDialogs) {
            val drawerLayout =
                remember(
                    message.sender,
                    isHiddenUserMessage,
                    isLoading,
                    isStreamingMessage,
                    hasReadableText,
                    onSelectMessageToEdit != null,
                    onDeleteMessage != null,
                    onRegenerateMessage != null,
                    onRollbackToMessage != null,
                    onSpeakMessage != null,
                    onReplyToMessage != null,
                    onToggleFavoriteMessage != null,
                    onInsertSummary != null,
                    onCreateBranch != null,
                    onToggleMultiSelectMode != null,
                    enableDialogs,
                ) {
                    resolveMessageActionDrawerLayout(
                        sender = message.sender,
                        isHiddenUserMessage = isHiddenUserMessage,
                        isLoading = isLoading,
                        isStreamingMessage = isStreamingMessage,
                        hasReadableText = hasReadableText,
                        canEdit = onSelectMessageToEdit != null,
                        canDelete = onDeleteMessage != null,
                        canRegenerate = onRegenerateMessage != null,
                        canRollback = onRollbackToMessage != null,
                        canSpeak = onSpeakMessage != null,
                        canReply = onReplyToMessage != null,
                        canFavorite = onToggleFavoriteMessage != null,
                        canInsertSummary = onInsertSummary != null,
                        canCreateBranch = onCreateBranch != null,
                        canMultiSelect = onToggleMultiSelectMode != null,
                        enableDialogs = enableDialogs,
                    )
                }
            val snippetPreview =
                remember(cleanTextForActions) {
                    cleanTextForActions
                        .replace(Regex("\\s+"), " ")
                        .trim()
                        .take(140)
                }
            MessageActionBottomDrawer(
                message = message,
                isHiddenUserMessage = isHiddenUserMessage,
                previewSnippet = snippetPreview,
                cleanCharCount = cleanTextForActions.length,
                layout = drawerLayout,
                pluginMenuItems = if (isActionable && !isHiddenUserMessage) pluginMenuItems else emptyList(),
                pluginMenuBusy = pluginMenuBusy,
                onDismiss = { showContextMenu = false },
                onAction = { actionId ->
                    showContextMenu = false
                    when (actionId) {
                        MessageDrawerActionId.QUICK_COPY -> {
                            val copyText = cleanTextForActions.ifBlank { cleanMessageContentForCopy(message.content) }
                            if (copyText.isNotBlank()) {
                                context.copyPlainTextToClipboard("Kiyori message", copyText)
                                onCopyMessage?.invoke(message)
                                onShowMessage(localizedResources.getString(R.string.message_copied_to_clipboard))
                            }
                        }
                        MessageDrawerActionId.COPY_PREVIEW -> {
                            copyPreviewText = cleanTextForActions.ifBlank { cleanMessageContentForCopy(message.content) }
                        }
                        MessageDrawerActionId.SELECT_TEXT -> onEnterTextSelection?.invoke()
                        MessageDrawerActionId.REGENERATE -> onRegenerateMessage?.invoke(index)
                        MessageDrawerActionId.ROLLBACK -> onRollbackToMessage?.invoke(index)
                        MessageDrawerActionId.READ_ALOUD -> onSpeakMessage?.invoke(message.content)
                        MessageDrawerActionId.FAVORITE -> {
                            val nextFav = !message.isFavorite
                            onToggleFavoriteMessage?.invoke(message.timestamp, nextFav)
                            onShowMessage(
                                localizedResources.getString(
                                    if (nextFav) R.string.chat_favorite_added else R.string.chat_favorite_removed,
                                )
                            )
                        }
                        MessageDrawerActionId.EDIT -> onSelectMessageToEdit?.invoke(index, message, message.sender)
                        MessageDrawerActionId.DELETE -> showDeleteMessageConfirmDialog = true
                        MessageDrawerActionId.REPLY -> onReplyToMessage?.invoke(message)
                        MessageDrawerActionId.INSERT_SUMMARY -> onInsertSummary?.invoke(message)
                        MessageDrawerActionId.CREATE_BRANCH -> onCreateBranch?.invoke(message.timestamp)
                        MessageDrawerActionId.INFO -> showMessageInfoDialog = true
                        MessageDrawerActionId.MULTI_SELECT -> onToggleMultiSelectMode?.invoke(messageIndex)
                        MessageDrawerActionId.VIEW_HIDDEN_ORIGINAL -> showHiddenUserMessageDialog = true
                    }
                },
                onPluginClick = { pluginMenuItem ->
                    if (pluginMenuBusy) return@MessageActionBottomDrawer
                    pluginMenuBusy = true
                    val clickParams = buildPluginMenuItemParams()
                    showContextMenu = false
                    coroutineScope.launch {
                        try {
                            val result = pluginMenuItem.onClick(clickParams)
                            val dialogRequest = result?.dialog
                            if (dialogRequest != null && enableDialogs) {
                                toolPkgDialogRequest = dialogRequest
                            }
                        } catch (error: kotlinx.coroutines.CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            AppLogger.e(
                                "ChatArea",
                                "chat message menu item failed: ${pluginMenuItem.id}",
                                error
                            )
                            onShowMessage(localizedResources.getString(R.string.operation_failed))
                        } finally {
                            pluginMenuBusy = false
                        }
                    }
                },
            )
        }

        if (enableDialogs && isHiddenUserMessage && showHiddenUserMessageDialog) {
            KiyoriAlertDialog(
                onDismissRequest = { showHiddenUserMessageDialog = false },
                title = { Text(text = stringResource(R.string.chat_hidden_user_message_badge)) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            text = message.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showHiddenUserMessageDialog = false }) {
                        Text(text = stringResource(R.string.floating_close))
                    }
                },
            )
        }

        if (showMessageInfoDialog) {
            MessageInfoDialog(
                message = message,
                onDismiss = { showMessageInfoDialog = false }
            )
        }

        if (showDeleteMessageConfirmDialog) {
            val hasMultipleVariants =
                message.sender == "ai" &&
                    message.variantCount > 1 &&
                    onDeleteCurrentMessageVariant != null
            KiyoriAlertDialog(
                onDismissRequest = { showDeleteMessageConfirmDialog = false },
                title = { Text(text = stringResource(R.string.confirm_delete)) },
                text = {
                    Text(
                        text =
                            if (hasMultipleVariants) {
                                stringResource(
                                    R.string.chat_delete_variant_confirm_message,
                                    message.variantCount,
                                    message.selectedVariantIndex + 1,
                                )
                            } else {
                                stringResource(R.string.chat_delete_message_confirm_message)
                            }
                    )
                },
                confirmButton = {
                    if (hasMultipleVariants) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                        ) {
                            TextButton(
                                onClick = {
                                    onDeleteCurrentMessageVariant?.invoke(index)
                                    showDeleteMessageConfirmDialog = false
                                }
                            ) {
                                Text(text = stringResource(R.string.chat_delete_current_variant_action))
                            }
                            TextButton(
                                onClick = {
                                    onDeleteMessage?.invoke(index)
                                    showDeleteMessageConfirmDialog = false
                                },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Text(text = stringResource(R.string.chat_delete_all_variants_action))
                            }
                        }
                    } else {
                        TextButton(
                            onClick = {
                                onDeleteMessage?.invoke(index)
                                showDeleteMessageConfirmDialog = false
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text(text = stringResource(R.string.confirm_delete_action))
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteMessageConfirmDialog = false }) {
                        Text(text = stringResource(R.string.cancel))
                    }
                },
            )
        }

        copyPreviewText?.let { previewText ->
            MessageCopyPreviewBottomSheet(
                text = previewText,
                onShowMessage = onShowMessage,
                onDismiss = { copyPreviewText = null }
            )
        }

        toolPkgDialogRequest?.let { dialogRequest ->
            ToolPkgComposeDslDialogHost(
                request = dialogRequest,
                onDismiss = { toolPkgDialogRequest = null }
            )
        }
    }
}

/**
 * 消息菜单保留至少 48dp 触控区，大字体按内容增高；长菜单由 DropdownMenu 自身滚动。
 */
@Composable
internal fun CompactMessageActionMenuItem(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
) {
    val contentColor =
        when {
            !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            isDestructive -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
        }
    val iconTint =
        when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
            isDestructive -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun MessageCopyPreviewBottomSheet(
    text: String,
    onShowMessage: (String) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    var showPlainText by remember(text) { mutableStateOf(true) }
    var plainText by remember(text) { mutableStateOf<String?>(null) }
    LaunchedEffect(text, context) {
        plainText =
            withContext(Dispatchers.Default) {
                markdownToPlainTextForCopy(text) { formulas ->
                    LatexMathMlConverter.convertAll(context, formulas)
                }
            }
    }
    val isReady = !showPlainText || plainText != null
    val displayedText = if (showPlainText) plainText.orEmpty() else text
    var previewFieldValue by remember(displayedText) { mutableStateOf(TextFieldValue(displayedText)) }
    val selectedSlice =
        remember(previewFieldValue) {
            val sel = previewFieldValue.selection
            val minIdx = sel.min.coerceIn(0, previewFieldValue.text.length)
            val maxIdx = sel.max.coerceIn(minIdx, previewFieldValue.text.length)
            if (maxIdx > minIdx) previewFieldValue.text.substring(minIdx, maxIdx) else ""
        }
    val hasPartialSelection =
        selectedSlice.isNotEmpty() && selectedSlice.length < displayedText.length
    val copyActionLabel =
        if (hasPartialSelection) {
            stringResource(R.string.chat_copy_sheet_copy_selection)
        } else {
            stringResource(R.string.chat_menu_copy)
        }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp),
        ) {
            // 顶部栏：标题居中左对齐，复制按钮固定在顶部右上角，半展开或长文场景下也一触即达。
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(id = R.string.copy_message),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                Spacer(modifier = Modifier.width(12.dp))
                FilledTonalButton(
                    enabled = isReady && displayedText.isNotBlank(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    onClick = {
                        val textToCopy = if (hasPartialSelection) selectedSlice else displayedText
                        context.copyPlainTextToClipboard("Kiyori message", textToCopy)
                        onShowMessage(localizedResources.getString(R.string.message_copied_to_clipboard))
                        dismissDrawer()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = copyActionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }

            // 模式切换 + 实时字数统计
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = stringResource(R.string.plain_text),
                        selected = showPlainText,
                        onClick = { showPlainText = true },
                    )
                    com.kiyori.ui.components.KiyoriCapsuleChip(
                        label = stringResource(R.string.markdown_source),
                        selected = !showPlainText,
                        onClick = { showPlainText = false },
                    )
                }
                if (isReady && displayedText.isNotEmpty()) {
                    Text(
                        text =
                            stringResource(
                                R.string.chat_copy_sheet_char_count,
                                if (hasPartialSelection) selectedSlice.length else displayedText.length,
                            ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 正文预览卡片：随抽屉视口自适应高度，保证半展开与全展开时都不会截断顶部栏或内容。
            Surface(
                modifier = Modifier.fillMaxWidth().weight(1f),
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border =
                    BorderStroke(
                        width = 0.75.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    ),
            ) {
                if (!isReady) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.5.dp,
                        )
                    }
                } else if (displayedText.isBlank()) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.chat_copy_sheet_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    val baseStyle = MaterialTheme.typography.bodyMedium
                    val previewTextStyle =
                        if (showPlainText) {
                            baseStyle.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                lineHeight = 22.sp,
                            )
                        } else {
                            baseStyle.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 20.sp,
                            )
                        }
                    // 单一文本控件持有选择与滚动，屏蔽系统软键盘弹出，拖动选区到边缘时可平滑滚动。
                    InterceptPlatformTextInput(
                        interceptor = { _, _ -> awaitCancellation() },
                    ) {
                        BasicTextField(
                            value = previewFieldValue,
                            onValueChange = { updated ->
                                if (updated.text == previewFieldValue.text) {
                                    previewFieldValue = updated
                                }
                            },
                            readOnly = true,
                            cursorBrush = SolidColor(Color.Transparent),
                            textStyle = previewTextStyle,
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun hasDisplayableTokenStats(message: ChatMessage): Boolean {
    return message.providerRequestCount > 0 || message.inputTokens > 0 || message.outputTokens > 0
}

private fun hasDisplayableTimingStats(message: ChatMessage): Boolean {
    return message.waitDurationMs > 0L || message.outputDurationMs > 0L
}

private fun hasDisplayableMessageTimestamp(message: ChatMessage): Boolean {
    return message.completedAt > 0L
}

private fun formatCompactDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0ms"
    return if (durationMs >= 1000L) {
        if (durationMs >= 10_000L) {
            String.format(Locale.getDefault(), "%.0fs", durationMs / 1000f)
        } else {
            String.format(Locale.getDefault(), "%.1fs", durationMs / 1000f)
        }
    } else {
        "${durationMs}ms"
    }
}

private fun formatCompactTimestamp(completedAt: Long): String {
    if (completedAt <= 0L) return ""
    return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(completedAt))
}

@Composable
private fun MessageFooterBar(
    message: ChatMessage,
    showMessageTokenStats: Boolean,
    showMessageTimingStats: Boolean,
    showMessageTimestamp: Boolean,
    onSelectVariant: (Int) -> Unit,
) {
    val hasPrevious = message.selectedVariantIndex > 0
    val hasNext = message.selectedVariantIndex < message.variantCount - 1
    val observableResources = LocalResources.current
    val configuration = LocalConfiguration.current
    val tokenSummary =
        remember(configuration, message.inputTokens, message.outputTokens, message.providerRequestCount,
            message.providerTotalInputTokens, message.providerOutputTokens,
            message.providerCacheReadTokens, message.providerUsageRequestCount, message.providerCacheMetricRequestCount) {
            val stats = message.messageTokenStatistics()
            val unavailable = observableResources.getString(R.string.chat_stats_unavailable)
            observableResources.getString(
                R.string.chat_message_token_stats_compact,
                stats.total?.toString() ?: unavailable,
                stats.cached?.toString() ?: unavailable,
                stats.input?.toString() ?: unavailable,
                stats.output?.toString() ?: unavailable,
            ) + if (stats.estimated) " · " + observableResources.getString(R.string.chat_stats_local_estimate) else ""
        }
    val timeSummary =
        remember(configuration, message.waitDurationMs, message.outputDurationMs) {
            val totalDuration = (message.waitDurationMs + message.outputDurationMs).coerceAtLeast(0L)
            observableResources.getString(
                R.string.chat_message_timing_stats_compact,
                formatCompactDuration(totalDuration),
                formatCompactDuration(message.waitDurationMs),
                formatCompactDuration(message.outputDurationMs),
            )
        }
    val messageTimeSummary =
        remember(configuration, message.completedAt) {
            observableResources.getString(
                R.string.chat_message_timestamp_compact,
                formatCompactTimestamp(message.completedAt),
            )
        }
    val statsTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f)

    Column(
        modifier = Modifier.padding(start = 16.dp, top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (message.variantCount > 1) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.chat_previous_variant),
                    tint =
                        if (hasPrevious) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                    modifier =
                        Modifier
                            .size(16.dp)
                            .clickable(enabled = hasPrevious) {
                                onSelectVariant(message.selectedVariantIndex - 1)
                            },
                )
                Text(
                    text =
                        stringResource(
                            R.string.chat_message_variant_counter,
                            message.selectedVariantIndex + 1,
                            message.variantCount,
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = stringResource(R.string.chat_next_variant),
                    tint =
                        if (hasNext) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                        },
                    modifier =
                        Modifier
                            .size(16.dp)
                            .clickable(enabled = hasNext) {
                                onSelectVariant(message.selectedVariantIndex + 1)
                            },
                )
            }
        }

        if (showMessageTokenStats && hasDisplayableTokenStats(message)) {
            Text(
                text = tokenSummary,
                style = MaterialTheme.typography.labelSmall,
                color = statsTextColor,
            )
        }

        if (showMessageTimingStats && hasDisplayableTimingStats(message)) {
            Text(
                text = timeSummary,
                style = MaterialTheme.typography.labelSmall,
                color = statsTextColor,
            )
        }

        if (showMessageTimestamp && hasDisplayableMessageTimestamp(message)) {
            Text(
                text = messageTimeSummary,
                style = MaterialTheme.typography.labelSmall,
                color = statsTextColor,
            )
        }
    }
}

@Composable
private fun LoadingDotsIndicator(textColor: Color) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val primary = MaterialTheme.colorScheme.primary
    val pulseAlpha =
        if (reducedMotion) {
            0.85f
        } else {
            val infiniteTransition = rememberInfiniteTransition(label = "kiyori_thinking_pulse")
            infiniteTransition.animateFloat(
                initialValue = 0.42f,
                targetValue = 1f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 850),
                        repeatMode = RepeatMode.Reverse,
                    ),
                label = "kiyori_thinking_alpha",
            ).value
        }

    Surface(
        shape = KiyoriUiShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.92f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.padding(vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(20.dp)
                        .background(
                            color = primary.copy(alpha = 0.14f * pulseAlpha + 0.06f),
                            shape = CircleShape,
                        ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = primary.copy(alpha = pulseAlpha),
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = stringResource(R.string.chat_ai_preparing_reply),
                style = MaterialTheme.typography.labelMedium,
                color = textColor.copy(alpha = 0.78f),
            )
        }
    }
}

private data class ChatStarterSuggestion(
    val title: String,
    val subtitle: String,
    val prompt: String,
    val icon: ImageVector,
)

@Composable
private fun ChatEmptyConversationState(
    hasBackgroundImage: Boolean,
    minHeight: Dp,
    onStarterClick: (String) -> Unit,
) {
    val resolvedAppearance = LocalKiyoriResolvedAppearance.current
    val emptyStateSpec: KiyoriThemeEmptyStateSpec? = resolvedAppearance?.activePack?.emptyState
    val mist = kiyoriMistBackdropColors()
    val colorScheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val configuration = LocalConfiguration.current
    val languageCode =
        remember(configuration) {
            configuration.locales.takeIf { !it.isEmpty }?.get(0)?.language
                ?: Locale.getDefault().language
        }
    val isZh = languageCode.startsWith("zh", ignoreCase = true)

    val greeting =
        emptyStateSpec?.greeting?.resolve(languageCode)?.takeIf { it.isNotBlank() }
            ?: if (isZh) "今天想聊点什么？" else "What would you like to explore?"
    val explicitSubtitle = emptyStateSpec?.subtitle?.resolve(languageCode)?.takeIf { it.isNotBlank() }
    val subtitle =
        explicitSubtitle
            ?: if (emptyStateSpec?.showConnectedSubtitle != false) {
                if (isZh) "提问、写作、分析代码或整理思路，随时开始"
                else "Ask a question, draft, analyze code, or organize ideas."
            } else {
                null
            }

    val starters =
        remember(isZh) {
            if (isZh) {
                listOf(
                    ChatStarterSuggestion(
                        title = "梳理复杂问题",
                        subtitle = "把想法拆成清晰步骤与权衡要点",
                        prompt = "帮我把下面这个主题拆解成清晰的执行步骤，并列出关键风险与权衡：",
                        icon = Icons.Outlined.AutoAwesome,
                    ),
                    ChatStarterSuggestion(
                        title = "提炼长文要点",
                        subtitle = "快速总结结论、关键数据与待办",
                        prompt = "请帮我提炼以下内容的核心结论、关键论据和可执行待办：",
                        icon = Icons.Outlined.Summarize,
                    ),
                    ChatStarterSuggestion(
                        title = "分析与排查代码",
                        subtitle = "定位根因、优化性能或解释实现",
                        prompt = "请帮我审查下面这段代码，指出潜在边界问题并给出更简洁的改法：",
                        icon = Icons.Outlined.Extension,
                    ),
                    ChatStarterSuggestion(
                        title = "润色与改写表达",
                        subtitle = "让文案更自然克制、重点突出",
                        prompt = "请帮我润色下面这段文字，保持原意的同时让表达更清晰自然：",
                        icon = Icons.Outlined.Edit,
                    ),
                )
            } else {
                listOf(
                    ChatStarterSuggestion(
                        title = "Break down a topic",
                        subtitle = "Turn an idea into clear steps and tradeoffs",
                        prompt = "Help me break down this topic into clear steps, key risks, and tradeoffs: ",
                        icon = Icons.Outlined.AutoAwesome,
                    ),
                    ChatStarterSuggestion(
                        title = "Summarize key points",
                        subtitle = "Distill conclusions, facts, and action items",
                        prompt = "Summarize the key conclusions, supporting facts, and action items from: ",
                        icon = Icons.Outlined.Summarize,
                    ),
                    ChatStarterSuggestion(
                        title = "Review & debug code",
                        subtitle = "Find root causes, edge cases, or cleaner patterns",
                        prompt = "Review this code for root-cause bugs, edge cases, and cleaner structure: ",
                        icon = Icons.Outlined.Extension,
                    ),
                    ChatStarterSuggestion(
                        title = "Polish & rewrite",
                        subtitle = "Make drafts clearer, tighter, and more natural",
                        prompt = "Polish and tighten the following draft while preserving its original intent: ",
                        icon = Icons.Outlined.Edit,
                    ),
                )
            }
        }

    val isEditorialLayout =
        emptyStateSpec?.layout.equals("editorial", ignoreCase = true) ||
            emptyStateSpec?.layout.equals("top", ignoreCase = true)
    val horizontalAlignment = if (isEditorialLayout) Alignment.Start else Alignment.CenterHorizontally
    val textAlign = if (isEditorialLayout) TextAlign.Start else TextAlign.Center
    val heroStyle = emptyStateSpec?.heroStyle ?: "badge"
    val heroScale = (emptyStateSpec?.heroScale ?: 1.0).toFloat().coerceIn(0.75f, 1.35f)
    val heroGlyph = emptyStateSpec?.heroGlyph?.takeIf { it.isNotBlank() }
    val useReadingFont = emptyStateSpec?.useReadingFontForGreeting == true
    val suggestionsDisplay = emptyStateSpec?.suggestionsDisplay ?: "expanded"

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight)
                .padding(horizontal = 4.dp, vertical = 20.dp),
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = if (isEditorialLayout) Arrangement.Top else Arrangement.Center,
    ) {
        val headerContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 460.dp),
                horizontalAlignment = horizontalAlignment,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!heroStyle.equals("none", ignoreCase = true)) {
                    val badgeSize = (48f * heroScale).dp
                    val isSeal =
                        heroStyle.equals("seal", ignoreCase = true) ||
                            heroStyle.equals("squircle", ignoreCase = true)
                    val badgeShape = if (isSeal) KiyoriUiShapes.card else CircleShape
                    Surface(
                        shape = badgeShape,
                        color = colorScheme.primaryContainer.copy(alpha = 0.72f),
                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                        modifier = Modifier.size(badgeSize),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (heroGlyph != null) {
                                Text(
                                    text = heroGlyph,
                                    style =
                                        MaterialTheme.typography.titleLarge.copy(
                                            fontFamily = if (useReadingFont || isSeal) FontFamily.Serif else null,
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                    color = colorScheme.onPrimaryContainer,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size((22f * heroScale).dp),
                                )
                            }
                        }
                    }
                }

                Text(
                    text = greeting,
                    style =
                        MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = if (useReadingFont) FontFamily.Serif else null,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    color = colorScheme.onSurface,
                    textAlign = textAlign,
                    modifier = Modifier.semantics { heading() },
                )

                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                        textAlign = textAlign,
                    )
                }
            }
        }

        if (hasBackgroundImage) {
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
            ) {
                headerContent()
            }
        } else {
            headerContent()
        }

        if (!suggestionsDisplay.equals("hidden", ignoreCase = true)) {
            Spacer(modifier = Modifier.height(22.dp))
            if (suggestionsDisplay.equals("compact", ignoreCase = true)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
                    horizontalArrangement =
                        if (isEditorialLayout) Arrangement.spacedBy(8.dp)
                        else Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    starters.forEach { starter ->
                        KiyoriCapsuleChip(
                            label = starter.title,
                            selected = false,
                            icon = starter.icon,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onStarterClick(starter.prompt)
                            },
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    starters.forEach { starter ->
                        KiyoriGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onStarterClick(starter.prompt)
                            },
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(34.dp)
                                            .clip(KiyoriUiShapes.small)
                                            .background(colorScheme.primaryContainer.copy(alpha = 0.56f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = starter.icon,
                                        contentDescription = null,
                                        tint = colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = starter.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = starter.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
