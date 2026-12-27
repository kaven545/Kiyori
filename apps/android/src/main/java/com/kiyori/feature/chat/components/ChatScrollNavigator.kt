package com.kiyori.feature.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.semantics.selected
import com.kiyori.data.repository.locatorText
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ChatMessageDisplayMode
import com.ai.assistance.operit.data.model.ChatMessageLocatorPreview
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.chat.components.lazy.LazyListState as ChatLazyListState
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriSearchField
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private data class ChatScrollNavigatorSnapshot(
    val centeredMessageIndex: Int?,
    val isScrollInProgress: Boolean,
)

private enum class LocatorScope { ALL, USER, AI, FAVORITE }
private const val TAG = "ChatScrollNavigator"
private const val NAVIGATOR_HIDE_DELAY_MS = 850L

internal data class ChatScrollMessageAnchor(
    val absoluteTopPx: Float,
    val heightPx: Int,
)

private data class ChatMessageLocatorEntry(
    val index: Int,
    val preview: ChatMessageLocatorPreview,
)

@Composable
internal fun ChatScrollNavigator(
    chatHistory: List<ChatMessage>,
    currentChatId: String? = null,
    scrollState: ChatLazyListState,
    minVisibleIndex: Int,
    visibleMessageCount: Int,
    loadLocatorEntries: (suspend (String, String) -> List<ChatMessageLocatorPreview>)? = null,
    onJumpToMessageTimestamp: ((Long) -> Unit)? = null,
    onJumpToMessage: (Int) -> Unit,
    onToggleFavoriteMessage: ((Long, Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (chatHistory.size <= 1 || visibleMessageCount <= 0) {
        return
    }

    val isDragged by scrollState.interactionSource.collectIsDraggedAsState()
    val currentIsDragged by rememberUpdatedState(isDragged)
    var showNavigatorChip by remember { mutableStateOf(false) }
    var userScrollSessionActive by remember { mutableStateOf(false) }
    var showLocatorDialog by remember { mutableStateOf(false) }
    var currentMessageIndex by remember(chatHistory) {
        mutableStateOf(chatHistory.lastIndex.takeIf { it >= 0 })
    }

    LaunchedEffect(isDragged) {
        if (isDragged) {
            userScrollSessionActive = true
            showNavigatorChip = true
        }
    }

    LaunchedEffect(scrollState, minVisibleIndex, visibleMessageCount, chatHistory.size) {
        snapshotFlow {
            ChatScrollNavigatorSnapshot(
                centeredMessageIndex =
                    resolveCenteredMessageIndex(
                        scrollState = scrollState,
                        minVisibleIndex = minVisibleIndex,
                        visibleMessageCount = visibleMessageCount,
                        totalMessageCount = chatHistory.size,
                    ),
                isScrollInProgress = scrollState.isScrollInProgress || currentIsDragged,
            )
        }.collectLatest { snapshot ->
            snapshot.centeredMessageIndex?.let { currentMessageIndex = it }
            if (!userScrollSessionActive) {
                return@collectLatest
            }
            if (snapshot.isScrollInProgress || currentIsDragged) {
                showNavigatorChip = true
                return@collectLatest
            }
            delay(NAVIGATOR_HIDE_DELAY_MS)
            if (!scrollState.isScrollInProgress && !currentIsDragged) {
                showNavigatorChip = false
                userScrollSessionActive = false
            }
        }
    }

    val activeMessageIndex = currentMessageIndex
    val activeMessageTimestamp = activeMessageIndex?.let { chatHistory.getOrNull(it)?.timestamp }
    var locatorEntries by remember(currentChatId) { mutableStateOf<List<ChatMessageLocatorPreview>>(emptyList()) }
    var isLoadingLocatorEntries by remember(currentChatId) { mutableStateOf(false) }
    var locatorLoadFailed by remember(currentChatId) { mutableStateOf(false) }

    // 仅在定位弹窗实际打开时才按需查询数据库，避免每新增一条消息就在后台全量扫描。
    LaunchedEffect(
        showLocatorDialog,
        currentChatId,
        chatHistory.size,
        chatHistory.firstOrNull()?.timestamp,
        chatHistory.lastOrNull()?.timestamp,
    ) {
        if (!showLocatorDialog) {
            return@LaunchedEffect
        }
        if (currentChatId.isNullOrBlank() || loadLocatorEntries == null) {
            locatorEntries = withContext(Dispatchers.Default) { chatHistory.mapIndexed(::toLocatorPreview) }
            isLoadingLocatorEntries = false
            locatorLoadFailed = false
            return@LaunchedEffect
        }

        isLoadingLocatorEntries = true
        locatorLoadFailed = false
        try {
            locatorEntries = loadLocatorEntries(currentChatId, "")
            locatorLoadFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "加载聊天定位预览失败", e)
            locatorEntries = emptyList()
            locatorLoadFailed = true
        }
        isLoadingLocatorEntries = false
    }

    val activeGlobalMessageIndex =
        activeMessageTimestamp?.let { timestamp ->
            locatorEntries.indexOfFirst { it.timestamp == timestamp }.takeIf { it >= 0 }
        }
    val reducedMotion = rememberKiyoriReducedMotion()
    val navigatorLabel = stringResource(R.string.chat_message_locator_title)

    AnimatedVisibility(
        visible = showNavigatorChip && activeMessageIndex != null,
        modifier = modifier,
        enter =
            if (reducedMotion) {
                fadeIn(animationSpec = KiyoriMotion.fastEffectsSpec(true))
            } else {
                fadeIn(animationSpec = KiyoriMotion.fastEffectsSpec(false)) +
                    slideInHorizontally(
                        animationSpec = KiyoriMotion.fastEffectsSpec(false),
                        initialOffsetX = { it / 2 },
                    )
            },
        exit =
            if (reducedMotion) {
                fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(true))
            } else {
                fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(false)) +
                    slideOutHorizontally(
                        animationSpec = KiyoriMotion.fastEffectsSpec(false),
                        targetOffsetX = { it / 2 },
                    )
            },
    ) {
        val bubbleColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f)
        val anchorLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        val anchorDotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
        val navigatorBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.12f)
        val navigatorShape =
            RoundedCornerShape(
                topStart = 14.dp,
                bottomStart = 14.dp,
                topEnd = 10.dp,
                bottomEnd = 10.dp,
            )
        val progressTotalCount =
            locatorEntries.size.takeIf { it > 0 } ?: chatHistory.size
        val progressIndex =
            activeGlobalMessageIndex ?: activeMessageIndex ?: 0
        val progress =
            if (progressTotalCount <= 1) {
                1f
            } else {
                (progressIndex.toFloat() / (progressTotalCount - 1).toFloat()).coerceIn(0f, 1f)
            }

        Row(
            modifier =
                Modifier
                    .semantics { contentDescription = navigatorLabel }
                    .clickable(role = Role.Button, onClickLabel = navigatorLabel) {
                        showLocatorDialog = true
                        showNavigatorChip = false
                        userScrollSessionActive = false
                    },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .clip(navigatorShape)
                        .background(bubbleColor)
                        .border(1.dp, navigatorBorderColor, navigatorShape),
            ) {
                Box(
                    modifier =
                        Modifier
                            .width(20.dp)
                            .height(58.dp)
                            .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.size(width = 8.dp, height = 34.dp)) {
                        val centerX = size.width / 2f
                        val topY = 2.dp.toPx()
                        val bottomY = size.height - 2.dp.toPx()
                        val dotCenterY = topY + (bottomY - topY) * progress
                        drawLine(
                            color = anchorLineColor,
                            start = Offset(centerX, topY),
                            end = Offset(centerX, bottomY),
                            strokeWidth = 1.5.dp.toPx(),
                        )
                        drawCircle(
                            color = anchorDotColor,
                            radius = 3.dp.toPx(),
                            center = Offset(centerX, dotCenterY),
                        )
                    }
                }
            }

            Canvas(
                modifier =
                    Modifier
                        .offset(x = (-1).dp)
                        .size(width = 9.dp, height = 18.dp),
            ) {
                val arrowPath =
                    Path().apply {
                        moveTo(0f, 0f)
                        lineTo(size.width, size.height / 2f)
                        lineTo(0f, size.height)
                        close()
                    }
                drawPath(path = arrowPath, color = bubbleColor)
            }
        }
    }

    if (showLocatorDialog && activeMessageTimestamp != null) {
        ChatMessageLocatorDialog(
            locatorEntries = locatorEntries,
            currentMessageTimestamp = activeMessageTimestamp,
            isLoading = isLoadingLocatorEntries,
            loadFailed = locatorLoadFailed,
            currentChatId = currentChatId,
            loadLocatorEntries = loadLocatorEntries,
            onDismiss = { showLocatorDialog = false },
            onToggleFavoriteMessage = onToggleFavoriteMessage,
            onJumpToMessage = { targetTimestamp ->
                showLocatorDialog = false
                val targetIndex = chatHistory.indexOfFirst { it.timestamp == targetTimestamp }
                if (targetIndex >= 0) {
                    onJumpToMessage(targetIndex)
                } else {
                    onJumpToMessageTimestamp?.invoke(targetTimestamp)
                }
            },
        )
    }
}

@Composable
internal fun ChatScrollNavigator(
    chatHistory: List<ChatMessage>,
    currentChatId: String? = null,
    scrollState: ScrollState,
    messageAnchors: Map<Long, ChatScrollMessageAnchor>,
    viewportHeightPx: Int,
    autoScrollToBottom: Boolean,
    hasNewerDisplayHistory: Boolean = false,
    isProgrammaticFollowActiveProvider: () -> Boolean = { false },
    loadLocatorEntries: (suspend (String, String) -> List<ChatMessageLocatorPreview>)? = null,
    onRequestLatestMessages: (() -> Unit)? = null,
    onAutoScrollToBottomChange: ((Boolean) -> Unit)? = null,
    onJumpToMessageTimestamp: ((Long) -> Unit)? = null,
    onJumpToMessage: (Int) -> Unit,
    onToggleFavoriteMessage: ((Long, Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (chatHistory.isEmpty() || viewportHeightPx <= 0) {
        return
    }

    val isDragged by scrollState.interactionSource.collectIsDraggedAsState()
    val currentIsDragged by rememberUpdatedState(isDragged)
    val coroutineScope = rememberCoroutineScope()
    var showNavigatorChip by remember { mutableStateOf(false) }
    var userScrollSessionActive by remember { mutableStateOf(false) }
    var showLocatorDialog by remember { mutableStateOf(false) }
    var currentMessageIndex by remember(chatHistory) {
        mutableStateOf(chatHistory.lastIndex.takeIf { it >= 0 })
    }
    val currentAutoScrollToBottom by rememberUpdatedState(autoScrollToBottom)
    val currentHasNewerDisplayHistory by rememberUpdatedState(hasNewerDisplayHistory)
    val currentOnRequestLatestMessages by rememberUpdatedState(onRequestLatestMessages)
    val currentOnAutoScrollToBottomChange by rememberUpdatedState(onAutoScrollToBottomChange)

    LaunchedEffect(isDragged) {
        if (isDragged) {
            userScrollSessionActive = true
            showNavigatorChip = true
        }
    }

    LaunchedEffect(
        scrollState,
        viewportHeightPx,
        chatHistory.size,
        chatHistory.firstOrNull()?.timestamp,
        chatHistory.lastOrNull()?.timestamp,
    ) {
        snapshotFlow {
            ChatScrollNavigatorSnapshot(
                centeredMessageIndex =
                    resolveCenteredMessageIndex(
                        scrollState = scrollState,
                        viewportHeightPx = viewportHeightPx,
                        chatHistory = chatHistory,
                        messageAnchors = messageAnchors,
                    ),
                isScrollInProgress = scrollState.isScrollInProgress || currentIsDragged,
            )
        }.collectLatest { snapshot ->
            snapshot.centeredMessageIndex?.let { currentMessageIndex = it }
            if (!userScrollSessionActive) {
                return@collectLatest
            }
            if (snapshot.isScrollInProgress || currentIsDragged) {
                showNavigatorChip = true
                return@collectLatest
            }
            delay(NAVIGATOR_HIDE_DELAY_MS)
            if (!scrollState.isScrollInProgress && !currentIsDragged) {
                showNavigatorChip = false
                userScrollSessionActive = false
            }
        }
    }

    val density = LocalDensity.current
    val bottomTolerancePx = remember(density) {
        with(density) { CHAT_AUTO_FOLLOW_BOTTOM_TOLERANCE_DP.dp.roundToPx() }
    }
    val isAtBottomState = remember(scrollState, bottomTolerancePx) {
        derivedStateOf {
            ChatAutoFollowPolicy.isWithinBottomTolerance(
                scrollValue = scrollState.value,
                maxValue = scrollState.maxValue,
                tolerancePx = bottomTolerancePx,
            )
        }
    }
    val currentIsProgrammaticFollowActiveProvider by rememberUpdatedState(isProgrammaticFollowActiveProvider)

    LaunchedEffect(scrollState, isAtBottomState) {
        var lastPosition = scrollState.value
        snapshotFlow { scrollState.value to isAtBottomState.value }
            .distinctUntilChanged()
            .collectLatest { (currentPosition, isAtBottom) ->
                val isUserScrolling =
                    currentIsDragged ||
                        (scrollState.isScrollInProgress && !currentIsProgrammaticFollowActiveProvider())
                val decision =
                    ChatAutoFollowPolicy.resolveUserScrollFollowDecision(
                        previousScrollValue = lastPosition,
                        currentScrollValue = currentPosition,
                        isAtBottom = isAtBottom,
                        hasNewerDisplayHistory = currentHasNewerDisplayHistory,
                        isAutoFollowEnabled = currentAutoScrollToBottom,
                        isUserScrollInProgress = isUserScrolling,
                    )
                when (decision) {
                    UserScrollFollowDecision.PAUSE_AUTO_FOLLOW ->
                        currentOnAutoScrollToBottomChange?.invoke(false)
                    UserScrollFollowDecision.RESUME_AUTO_FOLLOW ->
                        currentOnAutoScrollToBottomChange?.invoke(true)
                    UserScrollFollowDecision.NO_CHANGE -> Unit
                }
                lastPosition = currentPosition
            }
    }

    val activeMessageIndex = currentMessageIndex
    val activeMessageTimestamp = activeMessageIndex?.let { chatHistory.getOrNull(it)?.timestamp }
    var locatorEntries by remember(currentChatId) { mutableStateOf<List<ChatMessageLocatorPreview>>(emptyList()) }
    var isLoadingLocatorEntries by remember(currentChatId) { mutableStateOf(false) }
    var locatorLoadFailed by remember(currentChatId) { mutableStateOf(false) }

    // 仅在定位弹窗实际打开时才按需查询数据库，避免每新增一条消息就在后台全量扫描。
    LaunchedEffect(
        showLocatorDialog,
        currentChatId,
        chatHistory.size,
        chatHistory.firstOrNull()?.timestamp,
        chatHistory.lastOrNull()?.timestamp,
    ) {
        if (!showLocatorDialog) {
            return@LaunchedEffect
        }
        if (currentChatId.isNullOrBlank() || loadLocatorEntries == null) {
            locatorEntries = withContext(Dispatchers.Default) { chatHistory.mapIndexed(::toLocatorPreview) }
            isLoadingLocatorEntries = false
            locatorLoadFailed = false
            return@LaunchedEffect
        }

        isLoadingLocatorEntries = true
        locatorLoadFailed = false
        try {
            locatorEntries = loadLocatorEntries(currentChatId, "")
            locatorLoadFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "加载聊天定位预览失败", e)
            locatorEntries = emptyList()
            locatorLoadFailed = true
        }
        isLoadingLocatorEntries = false
    }

    val activeGlobalMessageIndex =
        activeMessageTimestamp?.let { timestamp ->
            locatorEntries.indexOfFirst { it.timestamp == timestamp }.takeIf { it >= 0 }
        }
    val shouldShowNavigatorControl = activeMessageIndex != null && showNavigatorChip &&
        (isDragged || !currentIsProgrammaticFollowActiveProvider())
    val reducedMotion = rememberKiyoriReducedMotion()
    val navigatorLabel = stringResource(R.string.chat_message_locator_title)

    AnimatedVisibility(
        visible = shouldShowNavigatorControl,
        modifier = modifier,
        enter =
            if (reducedMotion) {
                fadeIn(animationSpec = KiyoriMotion.fastEffectsSpec(true))
            } else {
                fadeIn(animationSpec = KiyoriMotion.fastEffectsSpec(false)) +
                    slideInHorizontally(
                        animationSpec = KiyoriMotion.fastEffectsSpec(false),
                        initialOffsetX = { it / 2 },
                    )
            },
        exit =
            if (reducedMotion) {
                fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(true))
            } else {
                fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(false)) +
                    slideOutHorizontally(
                        animationSpec = KiyoriMotion.fastEffectsSpec(false),
                        targetOffsetX = { it / 2 },
                    )
            },
    ) {
        val bubbleColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f)
        val anchorLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        val anchorDotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f)
        val navigatorBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.12f)
        val navigatorShape =
            RoundedCornerShape(
                topStart = 14.dp,
                bottomStart = 14.dp,
                topEnd = 10.dp,
                bottomEnd = 10.dp,
            )
        val progressTotalCount =
            locatorEntries.size.takeIf { it > 0 } ?: chatHistory.size
        val progressIndex =
            activeGlobalMessageIndex ?: activeMessageIndex ?: 0
        val progress =
            if (progressTotalCount <= 1) {
                1f
            } else {
                (progressIndex.toFloat() / (progressTotalCount - 1).toFloat()).coerceIn(0f, 1f)
            }

        Box(modifier = Modifier.size(width = 34.dp, height = 114.dp)) {
            Row(
                modifier =
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = 4.5.dp)
                        .semantics { contentDescription = navigatorLabel }
                        .clickable(role = Role.Button, onClickLabel = navigatorLabel) {
                            showLocatorDialog = true
                            showNavigatorChip = false
                            userScrollSessionActive = false
                        },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .clip(navigatorShape)
                            .background(bubbleColor)
                            .border(1.dp, navigatorBorderColor, navigatorShape),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .width(20.dp)
                                .height(58.dp)
                                .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.size(width = 8.dp, height = 34.dp)) {
                            val centerX = size.width / 2f
                            val topY = 2.dp.toPx()
                            val bottomY = size.height - 2.dp.toPx()
                            val dotCenterY = topY + (bottomY - topY) * progress
                            drawLine(
                                color = anchorLineColor,
                                start = Offset(centerX, topY),
                                end = Offset(centerX, bottomY),
                                strokeWidth = 1.5.dp.toPx(),
                            )
                            drawCircle(
                                color = anchorDotColor,
                                radius = 3.dp.toPx(),
                                center = Offset(centerX, dotCenterY),
                            )
                        }
                    }
                }

                Canvas(
                    modifier =
                        Modifier
                            .offset(x = (-1).dp)
                            .size(width = 9.dp, height = 18.dp),
                ) {
                    val arrowPath =
                        Path().apply {
                            moveTo(0f, 0f)
                            lineTo(size.width, size.height / 2f)
                            lineTo(0f, size.height)
                            close()
                        }
                    drawPath(path = arrowPath, color = bubbleColor)
                }
            }

            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .align(Alignment.TopStart)
                        .offset(x = 2.5.dp, y = 90.dp)
                        .clip(CircleShape)
                        .background(bubbleColor)
                        .border(1.dp, navigatorBorderColor, CircleShape)
                        .clickable {
                            coroutineScope.launch {
                                if (currentHasNewerDisplayHistory) {
                                    currentOnRequestLatestMessages?.invoke()
                                }
                                scrollState.animateScrollTo(scrollState.maxValue)
                            }
                            currentOnAutoScrollToBottomChange?.invoke(true)
                        },
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.history_scroll_to_bottom),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }

    if (showLocatorDialog && activeMessageTimestamp != null) {
        ChatMessageLocatorDialog(
            locatorEntries = locatorEntries,
            currentMessageTimestamp = activeMessageTimestamp,
            isLoading = isLoadingLocatorEntries,
            loadFailed = locatorLoadFailed,
            currentChatId = currentChatId,
            loadLocatorEntries = loadLocatorEntries,
            onDismiss = { showLocatorDialog = false },
            onToggleFavoriteMessage = onToggleFavoriteMessage,
            onJumpToMessage = { targetTimestamp ->
                showLocatorDialog = false
                val targetIndex = chatHistory.indexOfFirst { it.timestamp == targetTimestamp }
                if (targetIndex >= 0) {
                    onJumpToMessage(targetIndex)
                } else {
                    onJumpToMessageTimestamp?.invoke(targetTimestamp)
                }
            },
        )
    }
}

@Composable
private fun ChatMessageLocatorDialog(
    locatorEntries: List<ChatMessageLocatorPreview>,
    currentMessageTimestamp: Long,
    isLoading: Boolean,
    loadFailed: Boolean,
    currentChatId: String?,
    loadLocatorEntries: (suspend (String, String) -> List<ChatMessageLocatorPreview>)?,
    onDismiss: () -> Unit,
    onToggleFavoriteMessage: ((Long, Boolean) -> Unit)?,
    onJumpToMessage: (Long) -> Unit,
) {
    val currentMessageIndex = locatorEntries.indexOfFirst { it.timestamp == currentMessageTimestamp }
    val initialIndex =
        currentMessageIndex
            .takeIf { it >= 0 }
            ?.let { (it - 2).coerceAtLeast(0) }
            ?: 0
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    var searchQuery by remember { mutableStateOf("") }
    var searchEntries by remember { mutableStateOf<List<ChatMessageLocatorPreview>>(emptyList()) }
    var isLoadingSearchEntries by remember { mutableStateOf(false) }
    var searchLoadFailed by remember { mutableStateOf(false) }
    var scope by remember { mutableStateOf(LocatorScope.ALL) }
    var favoriteOverrides by remember(locatorEntries) { mutableStateOf<Map<Long, Boolean>>(emptyMap()) }
    val hiddenPlaceholderText = stringResource(R.string.chat_hidden_user_message_placeholder)
    val normalizedSearchQuery = normalizeMessageSearchText(searchQuery)
    val activeLocatorEntries =
        if (normalizedSearchQuery.isBlank()) {
            locatorEntries
        } else {
            searchEntries
        }
    val dialogIsLoading = isLoading || isLoadingSearchEntries
    val dialogLoadFailed =
        if (normalizedSearchQuery.isBlank()) {
            loadFailed
        } else {
            searchLoadFailed
        }
    val indexedEntries =
        activeLocatorEntries.mapIndexed { index, preview ->
            ChatMessageLocatorEntry(index = preview.messageIndex ?: index, preview = preview)
        }
    val filteredEntries =
        if (dialogIsLoading) {
            indexedEntries
        } else {
            indexedEntries.filter { entry ->
                val isFavorite =
                    favoriteOverrides[entry.preview.timestamp] ?: entry.preview.isFavorite
                when (scope) {
                    LocatorScope.ALL -> true
                    LocatorScope.USER -> entry.preview.sender == "user"
                    LocatorScope.AI -> entry.preview.sender == "ai"
                    LocatorScope.FAVORITE -> isFavorite
                }
            }
        }

    LaunchedEffect(normalizedSearchQuery, currentChatId, loadLocatorEntries, locatorEntries) {
        if (normalizedSearchQuery.isBlank()) {
            searchEntries = emptyList()
            isLoadingSearchEntries = false
            searchLoadFailed = false
            return@LaunchedEffect
        }

        if (currentChatId.isNullOrBlank() || loadLocatorEntries == null) {
            searchEntries = withContext(Dispatchers.Default) {
                locatorEntries.filter { it.previewContent.contains(normalizedSearchQuery, ignoreCase = true) }
            }
            isLoadingSearchEntries = false
            searchLoadFailed = false
            return@LaunchedEffect
        }

        isLoadingSearchEntries = true
        searchLoadFailed = false
        delay(180)
        try {
            searchEntries = loadLocatorEntries(currentChatId, normalizedSearchQuery)
            searchLoadFailed = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "搜索聊天定位预览失败", e)
            searchEntries = emptyList()
            searchLoadFailed = true
        } finally {
            isLoadingSearchEntries = false
        }
    }

    LaunchedEffect(scope, normalizedSearchQuery, filteredEntries.size, currentMessageIndex, dialogIsLoading) {
        if (dialogIsLoading || filteredEntries.isEmpty()) {
            return@LaunchedEffect
        }

        val targetListIndex =
            if (normalizedSearchQuery.isBlank()) {
                filteredEntries.indexOfFirst { it.index == currentMessageIndex }
                    .takeIf { it >= 0 }
                    ?.let { (it - 2).coerceAtLeast(0) }
                    ?: 0
            } else {
                filteredEntries.indices.minByOrNull { entryIndex ->
                    abs(filteredEntries[entryIndex].index - currentMessageIndex)
                } ?: 0
            }
        listState.scrollToItem(targetListIndex)
    }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, partialVisibleFraction = 0.93f) { close ->
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.94f).imePadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.chat_message_locator_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text =
                                stringResource(
                                    R.string.chat_message_locator_current,
                                    (currentMessageIndex + 1).coerceAtLeast(0),
                                    locatorEntries.size,
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    TextButton(onClick = close) {
                        Text(text = stringResource(R.string.close))
                    }
                }

                KiyoriSearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = stringResource(R.string.chat_message_locator_search_placeholder),
                    trailingIcon = if (searchQuery.isEmpty()) null else ({
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.clear))
                        }
                    }),
                )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (choice in LocatorScope.entries) {
                        val active = scope == choice
                        TextButton(
                            onClick = { scope = choice },
                            modifier = Modifier.semantics { selected = active },
                            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                                containerColor = if (active) MaterialTheme.colorScheme.primaryContainer
                                    else androidx.compose.ui.graphics.Color.Transparent,
                                contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                        ) {
                            Text(when (choice) {
                                LocatorScope.ALL -> "全部"
                                LocatorScope.USER -> "我的消息"
                                LocatorScope.AI -> "AI"
                                LocatorScope.FAVORITE -> "收藏"
                            })
                        }
                    }
                }

                if (normalizedSearchQuery.isNotBlank() && filteredEntries.isNotEmpty() && !dialogIsLoading) {
                    Text(
                        text =
                            stringResource(
                                R.string.chat_message_locator_search_results,
                                filteredEntries.size,
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (dialogIsLoading) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else if (dialogLoadFailed) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text =
                                stringResource(
                                    R.string.loading_failed,
                                    stringResource(R.string.chat_message_locator_title),
                                ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else if (filteredEntries.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.chat_message_locator_search_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(
                            items = filteredEntries,
                            key = { index, entry -> "${index}_${entry.preview.timestamp}_${entry.index}" },
                        ) { _, entry ->
                            ChatMessageLocatorRow(
                                index = entry.index,
                                preview = entry.preview,
                                isFavorite =
                                    favoriteOverrides[entry.preview.timestamp] ?: entry.preview.isFavorite,
                                isCurrent = entry.index == currentMessageIndex,
                                canFavorite = onToggleFavoriteMessage != null,
                                searchQuery = searchQuery,
                                onToggleFavorite = {
                                    val nextFavorite =
                                        !(favoriteOverrides[entry.preview.timestamp]
                                            ?: entry.preview.isFavorite)
                                    favoriteOverrides =
                                        favoriteOverrides.toMutableMap().apply {
                                            put(entry.preview.timestamp, nextFavorite)
                                        }
                                    onToggleFavoriteMessage?.invoke(entry.preview.timestamp, nextFavorite)
                                },
                                onClick = { onJumpToMessage(entry.preview.timestamp) },
                            )
                        }
                    }
                }
        }
    }
}

@Composable
internal fun ChatMessageLocatorRow(
    index: Int,
    preview: ChatMessageLocatorPreview,
    isFavorite: Boolean,
    isCurrent: Boolean,
    canFavorite: Boolean = true,
    searchQuery: String,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit,
) {
    val hiddenPlaceholderText = stringResource(R.string.chat_hidden_user_message_placeholder)
    val colors = MaterialTheme.colorScheme
    val text = buildMessagePreview(preview, hiddenPlaceholderText, searchQuery)
    val needle = normalizeMessageSearchText(searchQuery)
    val match = text.indexOf(needle, ignoreCase = true)
    val marked = buildAnnotatedString {
        append(text)
        if (needle.isNotEmpty() && match >= 0) {
            addStyle(SpanStyle(color = colors.onTertiaryContainer, background = colors.tertiaryContainer),
                match, match + needle.length)
        }
    }
    Row(
        Modifier.fillMaxWidth().clip(KiyoriUiShapes.control)
            .background(if (isCurrent) colors.primaryContainer.copy(alpha = 0.6f) else androidx.compose.ui.graphics.Color.Transparent)
            .semantics { selected = isCurrent }.clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${index + 1}  ·  ${stringResource(senderLabelRes(preview.sender))}",
                style = MaterialTheme.typography.labelMedium,
                color = if (isCurrent) colors.primary else colors.onSurfaceVariant)
            Text(marked, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = colors.onSurface, style = MaterialTheme.typography.bodyMedium)
        }
        if (canFavorite) IconButton(onClick = onToggleFavorite, modifier = Modifier.size(48.dp)) {
            Icon(if (isFavorite) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                stringResource(if (isFavorite) R.string.chat_menu_unfavorite else R.string.chat_menu_favorite),
                tint = if (isFavorite) colors.primary else colors.onSurfaceVariant)
        }
    }
}

private fun resolveCenteredMessageIndex(
    scrollState: ChatLazyListState,
    minVisibleIndex: Int,
    visibleMessageCount: Int,
    totalMessageCount: Int,
): Int? {
    if (visibleMessageCount <= 0 || totalMessageCount <= 0) {
        return null
    }
    val layoutInfo = scrollState.layoutInfo
    val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f
    val visibleMessageItem =
        layoutInfo.visibleItemsInfo
            .filter { it.index in 0 until visibleMessageCount }
            .minByOrNull { item ->
                abs((item.offset + item.size / 2f) - viewportCenter)
            } ?: return null

    return (minVisibleIndex + visibleMessageItem.index).coerceIn(0, totalMessageCount - 1)
}

private fun resolveCenteredMessageIndex(
    scrollState: ScrollState,
    viewportHeightPx: Int,
    chatHistory: List<ChatMessage>,
    messageAnchors: Map<Long, ChatScrollMessageAnchor>,
): Int? {
    if (viewportHeightPx <= 0 || chatHistory.isEmpty() || messageAnchors.isEmpty()) {
        return null
    }

    val viewportCenter = scrollState.value + viewportHeightPx / 2f
    val centeredTimestamp =
        messageAnchors
            .entries
            .minByOrNull { (_, anchor) ->
                abs((anchor.absoluteTopPx + anchor.heightPx / 2f) - viewportCenter)
            }?.key ?: return null

    return chatHistory.indexOfFirst { it.timestamp == centeredTimestamp }.takeIf { it >= 0 }
}

private fun senderLabelRes(sender: String): Int =
    when (sender) {
        "user" -> R.string.chat_sender_user
        "ai" -> R.string.chat_sender_ai
        "summary" -> R.string.chat_sender_summary
        "system" -> R.string.chat_sender_system
        "think" -> R.string.chat_sender_think
        else -> R.string.chat_sender_other
    }

private fun toLocatorPreview(index: Int, message: ChatMessage): ChatMessageLocatorPreview {
    val previewContent =
        if (
            message.sender == "user" &&
            message.displayMode == ChatMessageDisplayMode.HIDDEN_PLACEHOLDER
        ) {
            ""
        } else {
            locatorText(message.sender, message.content, "").orEmpty()
        }
    val contentLength = previewContent.length
    return ChatMessageLocatorPreview(
        messageIndex = index,
        timestamp = message.timestamp,
        sender = message.sender,
        previewContent = previewContent,
        contentLength = contentLength,
        displayMode = message.displayMode.name,
        isFavorite = message.isFavorite,
    )
}

private fun visibleLocatorContent(preview: ChatMessageLocatorPreview, hiddenPlaceholderText: String): String {
    return if (
        preview.sender == "user" &&
        preview.resolvedDisplayMode == ChatMessageDisplayMode.HIDDEN_PLACEHOLDER
    ) {
        hiddenPlaceholderText
    } else {
        preview.previewContent
    }
}

private fun buildMessagePreview(
    preview: ChatMessageLocatorPreview,
    hiddenPlaceholderText: String,
    searchQuery: String = "",
): String {
    val content = normalizeMessageSearchText(visibleLocatorContent(preview, hiddenPlaceholderText))
    if (content.isEmpty()) {
        return preview.sender
    }

    val normalizedSearchQuery = normalizeMessageSearchText(searchQuery)
    if (normalizedSearchQuery.isNotEmpty()) {
        val matchIndex = content.indexOf(normalizedSearchQuery, ignoreCase = true)
        if (matchIndex >= 0) {
            val previewLength = 72
            val preferredStart = (matchIndex - 18).coerceAtLeast(0)
            val start = preferredStart.coerceAtMost((content.length - previewLength).coerceAtLeast(0))
            val end = (start + previewLength).coerceAtMost(content.length)
            val prefix = if (start > 0) "..." else ""
            val suffix = if (end < content.length) "..." else ""
            val snippet = content.substring(start, end).trim()
            if (snippet.isNotEmpty()) {
                return prefix + snippet + suffix
            }
        }
    }

    return content.take(72).let { preview ->
        if (preview.length < content.length) {
            preview.trimEnd() + "..."
        } else {
            preview
        }
    }
}

private fun normalizeMessageSearchText(text: String): String {
    if (text.isEmpty()) {
        return ""
    }

    val previewBuilder = StringBuilder(text.length)
    var pendingWhitespace = false

    for (char in text) {
        val normalizedChar =
            when (char) {
                '\n', '\r', '\t' -> ' '
                else -> char
            }
        if (normalizedChar.isWhitespace()) {
            pendingWhitespace = previewBuilder.isNotEmpty()
            continue
        }
        if (pendingWhitespace) {
            previewBuilder.append(' ')
            pendingWhitespace = false
        }
        previewBuilder.append(normalizedChar)
    }

    return previewBuilder.toString().trim()
}
