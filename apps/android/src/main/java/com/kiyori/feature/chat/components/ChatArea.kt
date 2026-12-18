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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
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
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.kiyori.design.theme.KiyoriUiShapes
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
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 清理复制文本中的内部标记，保留Markdown格式和纯文本内容
 */
internal fun cleanMessageContentForCopy(content: String): String {
    return content
        // Provider元数据必须保留在消息中供后续轮次使用，但不能暴露在复制内容中
        .let(ChatMarkupRegex::removeGeminiThoughtSignatureMeta)
        .let(ChatMarkupRegex::removeGeminiContentPartsMeta)
        .let(ChatMarkupRegex::removeOpenAiResponsesReasoningMeta)
        .let(ChatMarkupRegex::removeAnthropicContentBlocksMeta)
        // 移除内部记忆、回复与代理发送者标签（避免用户消息复制/选文时泄露原始协议标记）
        .replace(ChatMarkupRegex.memoryTag, "")
        .replace(ChatMarkupRegex.replyToTag, "")
        .replace(ChatMarkupRegex.proxySenderTag, "")
        // 移除状态标签
        .replace(ChatMarkupRegex.statusTag, "")
        .replace(ChatMarkupRegex.statusSelfClosingTag, "")
        // 移除思考标签（包括 <think> 和 <thinking>）
        .replace(ChatMarkupRegex.thinkTag, "")
        .replace(ChatMarkupRegex.thinkSelfClosingTag, "")
        // 移除搜索来源标签
        .replace(ChatMarkupRegex.searchTag, "")
        .replace(ChatMarkupRegex.searchSelfClosingTag, "")
        // 移除工具标签
        .replace(ChatMarkupRegex.toolTag, "")
        .replace(ChatMarkupRegex.toolSelfClosingTag, "")
        // 移除工具结果标签
        .replace(ChatMarkupRegex.toolResultTag, "")
        .replace(ChatMarkupRegex.toolResultSelfClosingTag, "")
        // 移除emotion标签
        .replace(ChatMarkupRegex.emotionTag, "")
        // 移除附件与工作区上下文
        .replace(ChatMarkupRegex.workspaceAttachmentTag, "")
        .replace(ChatMarkupRegex.attachmentTag, "")
        .replace(ChatMarkupRegex.attachmentSelfClosingTag, "")
        // 移除多媒体链接标签
        .let(MediaLinkParser::removeImageLinks)
        .let(MediaLinkParser::removeMediaLinks)
        .trim()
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
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val density = LocalDensity.current
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val notifyMessage: (String) -> Unit = { messageText ->
        if (onShowToast != null) {
            onShowToast(messageText)
        } else {
            snackbarFeedback.show(messageText)
        }
    }
    val aiHostSystemBackEnabled = LocalKiyoriAiHostSystemBackEnabled.current
    val searchWebText = LocalSearchWebText.current
    val visibleLoadFailure = loadFailure?.takeIf { it.chatId == currentChatId }
    var failureHeightPx by remember(currentChatId, visibleLoadFailure, selectionReadFailure) { mutableIntStateOf(0) }
    val failureHeight = with(density) { failureHeightPx.toDp() }
    val coroutineScope = rememberCoroutineScope()
    val preferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val showMessageTokenStats by
        preferencesManager.showMessageTokenStats.collectAsState(initial = false)
    val showMessageTimingStats by
        preferencesManager.showMessageTimingStats.collectAsState(initial = false)
    val showMessageTimestamp by
        preferencesManager.showMessageTimestamp.collectAsState(initial = false)
    var viewportHeightPx by remember { mutableIntStateOf(0) }
    var chatAreaRootOffset by remember { mutableStateOf(Offset.Zero) }
    var activeTextSelectionTimestamp by remember(currentChatId) { mutableStateOf<Long?>(null) }
    var activeTextSelectionSnapshot by remember(currentChatId) { mutableStateOf<ChatInlineTextSelectionSnapshot?>(null) }
    var selectAllTrigger by remember(currentChatId) { mutableIntStateOf(0) }
    var translateSelectedText by remember(currentChatId) { mutableStateOf<String?>(null) }
    val exitTextSelection = {
        activeTextSelectionTimestamp = null
        activeTextSelectionSnapshot = null
    }
    LaunchedEffect(isMultiSelectMode) {
        if (isMultiSelectMode && activeTextSelectionTimestamp != null) {
            exitTextSelection()
        }
    }
    LaunchedEffect(chatHistory, activeTextSelectionTimestamp) {
        val activeTs = activeTextSelectionTimestamp ?: return@LaunchedEffect
        if (chatHistory.none { it.timestamp == activeTs }) {
            exitTextSelection()
        }
    }
    BackHandler(enabled = aiHostSystemBackEnabled && activeTextSelectionTimestamp != null) {
        exitTextSelection()
    }
    val messageAnchors = remember(currentChatId) { mutableStateMapOf<Long, ChatScrollMessageAnchor>() }
    var pendingJumpToMessageTimestamp by remember(currentChatId) { mutableStateOf<Long?>(null) }
    // true = pending jump was scheduled by streaming auto-follow (not by an explicit user jump)
    var pendingJumpIsAutoFollow by remember(currentChatId) { mutableStateOf(false) }
    val isUserDragging by scrollState.interactionSource.collectIsDraggedAsState()
    val latestAutoScrollToBottom by rememberUpdatedState(autoScrollToBottom)
    LaunchedEffect(isUserDragging) {
        // A drag gesture always wins over a queued auto-follow jump; otherwise the queued
        // jump fires right after the finger is lifted and snaps the list back to bottom.
        if (isUserDragging && pendingJumpIsAutoFollow) {
            pendingJumpToMessageTimestamp = null
            pendingJumpIsAutoFollow = false
        }
    }
    val lastMessage = chatHistory.lastOrNull()
    val pendingTargetAnchor =
        pendingJumpToMessageTimestamp?.let { targetTimestamp -> messageAnchors[targetTimestamp] }
    var hasLastAiMessageStartedStreaming by remember(lastMessage?.timestamp) {
        mutableStateOf(lastMessage?.run { sender == "ai" && content.isNotBlank() } == true)
    }

    val messagesCount = chatHistory.size
    LaunchedEffect(currentChatId, chatHistory.isEmpty()) {
        if (chatHistory.isEmpty()) {
            pendingJumpToMessageTimestamp = null
            pendingJumpIsAutoFollow = false
        }
    }

    val lastMessageContentLength = lastMessage?.content?.length
    LaunchedEffect(
        autoScrollToBottom,
        messagesCount,
        hasNewerDisplayHistory,
        isLoadingDisplayWindow,
        lastMessageContentLength,
    ) {
        if (
            autoScrollToBottom &&
                hasNewerDisplayHistory &&
                !isLoadingDisplayWindow &&
                visibleLoadFailure == null && selectionReadFailure == null &&
                onShowLatestDisplayWindow != null
        ) {
            onShowLatestDisplayWindow.invoke()
        } else if (autoScrollToBottom && messagesCount > 0 && !isUserDragging) {
            pendingJumpIsAutoFollow = true
            pendingJumpToMessageTimestamp = lastMessage?.timestamp
        }
    }

    LaunchedEffect(
        pendingJumpToMessageTimestamp,
        messagesCount,
        chatHistory.firstOrNull()?.timestamp,
        chatHistory.lastOrNull()?.timestamp,
        pendingTargetAnchor,
        scrollState.maxValue,
    ) {
        val targetTimestamp = pendingJumpToMessageTimestamp ?: return@LaunchedEffect
        val targetIndex = chatHistory.indexOfFirst { it.timestamp == targetTimestamp }
        if (targetIndex < 0) {
            return@LaunchedEffect
        }

        val targetAnchor = pendingTargetAnchor ?: return@LaunchedEffect
        if (pendingJumpIsAutoFollow) {
            if (!latestAutoScrollToBottom || isUserDragging) {
                // User scrolled away (or is holding the list): drop the stale follow jump
                pendingJumpToMessageTimestamp = null
                pendingJumpIsAutoFollow = false
                return@LaunchedEffect
            }
        } else {
            val isActualLatestMessage =
                targetIndex == messagesCount - 1 && !hasNewerDisplayHistory
            onAutoScrollToBottomChange?.invoke(isActualLatestMessage)
        }

        if (targetIndex == messagesCount - 1) {
            scrollState.animateScrollTo(scrollState.maxValue)
        } else {
            val targetOffset =
                targetAnchor.absoluteTopPx.roundToInt().coerceIn(0, scrollState.maxValue)
            scrollState.animateScrollTo(targetOffset)
        }
        pendingJumpToMessageTimestamp = null
        pendingJumpIsAutoFollow = false
    }

    LaunchedEffect(lastMessage?.timestamp, lastMessage?.contentStream) {
        val lastAiMessageHasStaticContent =
            lastMessage?.let { it.sender == "ai" && it.content.isNotBlank() } == true
        hasLastAiMessageStartedStreaming = lastAiMessageHasStaticContent

        val shouldAwaitFirstChunk =
            lastMessage?.let {
                it.sender == "ai" && it.content.isBlank() && it.contentStream != null
            } == true
        val stream = lastMessage?.contentStream

        if (!lastAiMessageHasStaticContent && shouldAwaitFirstChunk && stream != null) {
            var observedChunks = 0
            var observedVisibleChars = 0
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
                    if (!hasLastAiMessageStartedStreaming && chunk.isNotEmpty()) {
                        hasLastAiMessageStartedStreaming = true
                    }
                }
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
                    .padding(horizontal = horizontalPadding)
                    .verticalScroll(scrollState)
                    .background(Color.Transparent)
                    .padding(top = topPadding + failureHeight, bottom = bottomPadding),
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
                    color = Color.Gray,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }

            val timestampKeyOccurrences = mutableMapOf<Long, Int>()
            chatHistory.forEachIndexed { actualIndex, message ->
                val isLastAiMessage = actualIndex == messagesCount - 1 && message.sender == "ai"
                val shouldHide = shouldHideLastAiMessage && isLastAiMessage
                val timestampKeyOccurrence = timestampKeyOccurrences[message.timestamp] ?: 0
                timestampKeyOccurrences[message.timestamp] = timestampKeyOccurrence + 1

                key(message.timestamp, timestampKeyOccurrence) {
                    Box(
                        modifier =
                            Modifier.onGloballyPositioned { coordinates ->
                                messageAnchors[message.timestamp] =
                                    ChatScrollMessageAnchor(
                                        absoluteTopPx = coordinates.positionInParent().y,
                                        heightPx = coordinates.size.height,
                                    )
                            },
                    ) {
                        MessageItem(
                            index = actualIndex,
                            currentChatId = currentChatId,
                            message = message,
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
                            isHidden = shouldHide,
                            isMultiSelectMode = isMultiSelectMode,
                            isSelected = selectedMessageIndices.contains(actualIndex),
                            onToggleSelection = { onToggleMessageSelection?.invoke(actualIndex) },
                            onToggleMultiSelectMode = onToggleMultiSelectMode,
                            isTextSelecting = activeTextSelectionTimestamp == message.timestamp,
                            hasAnyTextSelectionActive = activeTextSelectionTimestamp != null,
                            selectAllTrigger = selectAllTrigger,
                            scrollValue = scrollState.value,
                            onEnterTextSelection = {
                                selectAllTrigger = 0
                                activeTextSelectionSnapshot = null
                                activeTextSelectionTimestamp = message.timestamp
                            },
                            onExitTextSelection = exitTextSelection,
                            onTextSelectionSnapshotChange = { snapshot ->
                                if (activeTextSelectionTimestamp == snapshot.messageTimestamp) {
                                    activeTextSelectionSnapshot = snapshot
                                }
                            },
                            messageIndex = actualIndex,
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
                }

                Spacer(modifier = Modifier.height(8.dp))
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
                    color = Color.Gray,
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

        ChatScrollNavigator(
            chatHistory = chatHistory,
            currentChatId = currentChatId,
            scrollState = scrollState,
            messageAnchors = messageAnchors,
            viewportHeightPx = viewportHeightPx,
            autoScrollToBottom = autoScrollToBottom,
            hasNewerDisplayHistory = hasNewerDisplayHistory,
            loadLocatorEntries = loadMessageLocatorEntries,
            onRequestLatestMessages = onShowLatestDisplayWindow,
            onAutoScrollToBottomChange = onAutoScrollToBottomChange,
            onToggleFavoriteMessage = onToggleFavoriteMessage,
            onJumpToMessageTimestamp = { targetTimestamp ->
                pendingJumpIsAutoFollow = false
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
                    pendingJumpIsAutoFollow = false
                    pendingJumpToMessageTimestamp = targetMessage.timestamp
                }
            },
            modifier =
                Modifier
                    .align(Alignment.CenterEnd)
                    .offset(y = (-56).dp)
                    .padding(end = 10.dp),
        )

        val currentSelectionSnapshot = activeTextSelectionSnapshot
        if (activeTextSelectionTimestamp != null && currentSelectionSnapshot != null) {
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
    scrollValue: Int = 0,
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
    val cleanTextForActions = remember(message.content) { cleanMessageContentForCopy(message.content) }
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
                        pluginMenuItems =
                            if (!isHiddenUserMessage) {
                                ChatMessageMenuItemRegistry.createMenuItems(
                                    buildPluginMenuItemParams()
                                )
                            } else {
                                emptyList()
                            }
                        showContextMenu = true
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
                ChatInlineSelectableMessageContent(
                    message = message,
                    textColor = if (message.sender == "user") userTextColor else aiTextColor,
                    containerColor = if (message.sender == "user") userMessageColor else aiMessageColor,
                    selectAllTrigger = selectAllTrigger,
                    scrollValue = scrollValue,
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

            if (message.sender == "ai" &&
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

        val menuActions =
            remember(
                message.sender,
                isHiddenUserMessage,
                isLoading,
                isStreamingMessage,
                cleanTextForActions.isNotBlank(),
                onSelectMessageToEdit != null,
                onDeleteMessage != null,
                onRegenerateMessage != null,
                onRollbackToMessage != null,
                onSpeakMessage != null,
                onReplyToMessage != null,
                onInsertSummary != null,
                onCreateBranch != null,
                onToggleMultiSelectMode != null,
            ) {
                resolveChatMessageMenuActions(
                    sender = message.sender,
                    isHiddenUserMessage = isHiddenUserMessage,
                    isLoading = isLoading,
                    isStreamingMessage = isStreamingMessage,
                    hasReadableText = cleanTextForActions.isNotBlank(),
                    canEdit = onSelectMessageToEdit != null,
                    canDelete = onDeleteMessage != null,
                    canRegenerate = onRegenerateMessage != null,
                    canRollback = onRollbackToMessage != null,
                    canSpeak = onSpeakMessage != null,
                    canReply = onReplyToMessage != null,
                    canInsertSummary = onInsertSummary != null,
                    canCreateBranch = onCreateBranch != null,
                    canMultiSelect = onToggleMultiSelectMode != null,
                )
            }

        DropdownMenu(
            expanded = showContextMenu,
            onDismissRequest = { showContextMenu = false },
            modifier = Modifier.widthIn(min = 148.dp, max = 200.dp),
            shape = KiyoriUiShapes.control,
            containerColor = kiyoriSurfaceColors().popup,
            tonalElevation = 0.dp,
            shadowElevation = 6.dp,
            properties = PopupProperties(
                focusable = true,
                dismissOnBackPress = true,
                dismissOnClickOutside = true
            )
        ) {
            menuActions.forEachIndexed { actionIndex, actionSpec ->
                if (actionIndex > 0) MessageActionMenuDivider()
                val (labelRes, icon) =
                    when (actionSpec.id) {
                        ChatMessageActionId.COPY -> R.string.chat_menu_copy to Icons.Outlined.ContentCopy
                        ChatMessageActionId.SELECT_TEXT -> R.string.chat_menu_select_text to Icons.Outlined.TextFields
                        ChatMessageActionId.REGENERATE -> R.string.chat_menu_regenerate to Icons.Outlined.Refresh
                        ChatMessageActionId.ROLLBACK -> R.string.chat_menu_rollback to Icons.AutoMirrored.Outlined.Undo
                        ChatMessageActionId.READ_ALOUD -> R.string.chat_menu_read_aloud to Icons.AutoMirrored.Rounded.VolumeUp
                        ChatMessageActionId.EDIT -> R.string.chat_menu_edit to Icons.Outlined.Edit
                        ChatMessageActionId.DELETE -> R.string.chat_menu_delete to Icons.Outlined.Delete
                        ChatMessageActionId.REPLY -> R.string.chat_menu_reply to Icons.AutoMirrored.Filled.Reply
                        ChatMessageActionId.INSERT_SUMMARY -> R.string.chat_menu_insert_summary to Icons.Outlined.Summarize
                        ChatMessageActionId.CREATE_BRANCH -> R.string.chat_menu_create_branch to Icons.Default.AccountTree
                        ChatMessageActionId.INFO -> R.string.chat_menu_info to Icons.Outlined.Info
                        ChatMessageActionId.MULTI_SELECT -> R.string.chat_menu_multi_select to Icons.Outlined.CheckCircle
                    }
                CompactMessageActionMenuItem(
                    label = stringResource(id = labelRes),
                    icon = icon,
                    enabled = actionSpec.enabled,
                    isDestructive = actionSpec.isDestructive,
                    onClick = {
                        showContextMenu = false
                        when (actionSpec.id) {
                            ChatMessageActionId.COPY -> {
                                copyPreviewText = cleanTextForActions
                                onCopyMessage?.invoke(message)
                            }
                            ChatMessageActionId.SELECT_TEXT -> {
                                onEnterTextSelection?.invoke()
                            }
                            ChatMessageActionId.REGENERATE -> {
                                onRegenerateMessage?.invoke(index)
                            }
                            ChatMessageActionId.ROLLBACK -> {
                                onRollbackToMessage?.invoke(index)
                            }
                            ChatMessageActionId.READ_ALOUD -> {
                                onSpeakMessage?.invoke(message.content)
                            }
                            ChatMessageActionId.EDIT -> {
                                onSelectMessageToEdit?.invoke(index, message, message.sender)
                            }
                            ChatMessageActionId.DELETE -> {
                                showDeleteMessageConfirmDialog = true
                            }
                            ChatMessageActionId.REPLY -> {
                                onReplyToMessage?.invoke(message)
                            }
                            ChatMessageActionId.INSERT_SUMMARY -> {
                                onInsertSummary?.invoke(message)
                            }
                            ChatMessageActionId.CREATE_BRANCH -> {
                                onCreateBranch?.invoke(message.timestamp)
                            }
                            ChatMessageActionId.INFO -> {
                                showMessageInfoDialog = true
                            }
                            ChatMessageActionId.MULTI_SELECT -> {
                                onToggleMultiSelectMode?.invoke(messageIndex)
                            }
                        }
                    },
                )
            }

            if (isActionable && !isHiddenUserMessage && pluginMenuItems.isNotEmpty()) {
                pluginMenuItems.forEach { pluginMenuItem ->
                    MessageActionMenuDivider()
                    CompactMessageActionMenuItem(
                        label = pluginMenuItem.title,
                        icon =
                            MaterialIconNameResolver.resolveOrDefault(
                                pluginMenuItem.icon,
                                Icons.Outlined.Extension
                            ),
                        enabled = !pluginMenuBusy,
                        onClick = {
                            if (pluginMenuBusy) return@CompactMessageActionMenuItem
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
            }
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

@Composable
private fun MessageActionMenuDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 12.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
    )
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
                    FilterChip(
                        selected = showPlainText,
                        onClick = { showPlainText = true },
                        label = { Text(stringResource(R.string.plain_text)) },
                    )
                    FilterChip(
                        selected = !showPlainText,
                        onClick = { showPlainText = false },
                        label = { Text(stringResource(R.string.markdown_source)) },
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

    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (reducedMotion) {
            (0..2).forEach { index ->
                val dotAlpha = 0.4f + index * 0.2f
                Box(
                    modifier =
                        Modifier
                            .size(6.dp)
                            .background(
                                color = textColor.copy(alpha = dotAlpha),
                                shape = CircleShape,
                            ),
                )
            }
        } else {
            val infiniteTransition = rememberInfiniteTransition(label = "loading_dots")
            val jumpHeight = -5f
            val animationDelay = 160

            (0..2).forEach { index ->
                val offsetY by
                infiniteTransition.animateFloat(
                    initialValue = 0f,
                    targetValue = jumpHeight,
                    animationSpec =
                    infiniteRepeatable(
                        animation =
                        keyframes {
                            durationMillis = 600
                            0f at 0
                            jumpHeight * 0.4f at 100
                            jumpHeight * 0.8f at 200
                            jumpHeight at 300
                            jumpHeight * 0.8f at 400
                            jumpHeight * 0.4f at 500
                            0f at 600
                        },
                        repeatMode = RepeatMode.Restart,
                        initialStartOffset = StartOffset(index * animationDelay),
                    ),
                    label = "loading_dot_$index",
                )

                Box(
                    modifier =
                    Modifier
                        .size(6.dp)
                        .offset { IntOffset(0, offsetY.dp.roundToPx()) }
                        .background(
                            color = textColor.copy(alpha = 0.6f),
                            shape = CircleShape,
                        ),
                )
            }
        }
    }
}
