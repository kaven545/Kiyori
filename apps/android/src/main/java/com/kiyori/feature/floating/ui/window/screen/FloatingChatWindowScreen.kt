package com.kiyori.feature.floating.ui.window.screen

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.PromptFunctionType
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.chat.components.AttachmentChip
import com.kiyori.feature.chat.components.ChatMessageHeightMemory
import com.kiyori.feature.chat.components.ScrollToBottomButton
import com.kiyori.feature.chat.components.rememberChatMessageHeightMemory
import com.kiyori.feature.chat.components.style.cursor.CursorStyleChatMessage
import com.kiyori.ui.common.markdown.LocalXmlRenderHostContext
import com.kiyori.ui.common.markdown.XmlRenderHostContext
import com.kiyori.feature.floating.FloatContext
import com.kiyori.feature.floating.FloatingMode
import com.kiyori.feature.floating.ui.window.components.*
import com.kiyori.feature.floating.ui.window.components.FloatingChatWindowInputControls
import com.kiyori.feature.floating.ui.window.components.LoadingDotsIndicator
import com.kiyori.feature.floating.ui.window.models.*
import com.kiyori.feature.floating.ui.window.models.boundFloatingWindowDimensionPx
import com.kiyori.feature.floating.ui.window.viewmodel.*
import com.kiyori.feature.floating.ui.window.viewmodel.FloatingChatWindowModeViewModel
import com.kiyori.feature.floating.ui.window.viewmodel.rememberFloatingChatWindowModeViewModel
import com.kiyori.platform.services.core.ChatWindowLoadFailure
import com.kiyori.platform.services.core.ChatWindowLoadOperation
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.extensions.plugins.chatview.ChatViewEvent
import com.kiyori.runtime.extensions.plugins.chatview.ChatViewHookParams
import com.kiyori.runtime.extensions.plugins.chatview.ChatViewHookPluginRegistry
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 渲染悬浮窗的窗口模式界面 - 简化版 */
@Composable
fun FloatingChatWindowMode(floatContext: FloatContext) {
    val viewModel = rememberFloatingChatWindowModeViewModel(floatContext)
    ReportFloatingChatViewEffect(floatContext)

    LaunchedEffect(
        floatContext.windowWidthState,
        floatContext.windowHeightState,
        floatContext.windowScale
    ) {
        viewModel.syncWindowState()
    }

    FloatingChatWindowContent(floatContext, viewModel)
}

@Composable
private fun ReportFloatingChatViewEffect(floatContext: FloatContext) {
    val service = floatContext.chatService ?: return
    val chatCore = remember(service) { service.getChatCore() }
    val chatHistories = chatCore.chatHistories.collectAsState(initial = emptyList()).value
    val currentChatId = chatCore.currentChatId.collectAsState(initial = null).value
    val currentChat = remember(chatHistories, currentChatId) {
        chatHistories.find { it.id == currentChatId }
    }
    val viewId = rememberSaveable { UUID.randomUUID().toString() }
    val latestChatViewParams by rememberUpdatedState(
        ChatViewHookParams(
            context = service,
            viewId = viewId,
            chatId = currentChatId,
            workspacePath = currentChat?.workspace,
            workspaceEnv = currentChat?.workspaceEnv,
            runtime = "floating",
            title = currentChat?.title
        )
    )
    var hasDispatchedOpen by remember(viewId) { mutableStateOf(false) }
    LaunchedEffect(
        viewId,
        currentChatId,
        currentChat?.workspace,
        currentChat?.workspaceEnv,
        currentChat?.title
    ) {
        val event =
            if (hasDispatchedOpen) {
                ChatViewEvent.VIEW_UPDATED
            } else {
                hasDispatchedOpen = true
                ChatViewEvent.VIEW_OPENED
            }
        ChatViewHookPluginRegistry.dispatchAsync(event, latestChatViewParams)
    }
    DisposableEffect(viewId) {
        onDispose {
            ChatViewHookPluginRegistry.dispatchAsync(
                ChatViewEvent.VIEW_CLOSED,
                latestChatViewParams
            )
        }
    }
}

/** 主窗口内容 */
@Composable
private fun FloatingChatWindowContent(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel
) {
    val density = LocalDensity.current
    val cornerRadius = 20.dp
    val borderThickness = 2.dp
    val edgeHighlightColor = MaterialTheme.colorScheme.primary
    val backgroundColor = com.kiyori.design.theme.kiyoriMistBackdropColors().sheetFallbackFill

    var showRecentChatSelector by remember { mutableStateOf(false) }

    Layout(
        content = {
            Box(modifier = Modifier.fillMaxSize()) {
                MainWindowBox(
                    floatContext = floatContext,
                    viewModel = viewModel,
                    cornerRadius = cornerRadius,
                    borderThickness = borderThickness,
                    edgeHighlightColor = edgeHighlightColor,
                    backgroundColor = backgroundColor,
                    showRecentChatSelector = showRecentChatSelector,
                    onToggleRecentChatSelector = { showRecentChatSelector = !showRecentChatSelector }
                )
            }
        },
        modifier = Modifier.graphicsLayer { alpha = floatContext.animatedAlpha.value }
    ) { measurables, _ ->
        // Compose Constraints 使用 18 位尺寸编码；窗口状态来自系统拖拽/持久化，测量边界必须
        // 在进入 Constraints.fixed 前再次收口，避免异常 display metrics 直接触发 APP_FATAL。
        val widthInPx = with(density) {
            boundFloatingWindowDimensionPx(viewModel.windowState.width.toPx().roundToInt())
        }
        val heightInPx = with(density) {
            boundFloatingWindowDimensionPx(viewModel.windowState.height.toPx().roundToInt())
        }
        val scale = viewModel.windowState.scale

        val placeable = measurables.first().measure(
            androidx.compose.ui.unit.Constraints.fixed(
                width = widthInPx,
                height = heightInPx
            )
        )

        layout(
            width = (widthInPx * scale).roundToInt(),
            height = (heightInPx * scale).roundToInt()
        ) {
            placeable.placeRelativeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
                alpha = floatContext.animatedAlpha.value
            }
        }
    }
}

@Composable
private fun RecentChatSelectorOverlay(
    floatContext: FloatContext,
    visible: Boolean,
    onDismiss: () -> Unit
) {
    if (!visible) return

    val chatCore = remember(floatContext.chatService) {
        floatContext.chatService?.getChatCore()
    }
    val chatHistoriesState = chatCore?.chatHistories?.collectAsState(initial = emptyList())
    val currentChatIdState = chatCore?.currentChatId?.collectAsState(initial = null)
    val chatHistories = chatHistoriesState?.value ?: emptyList()
    val currentChatId = currentChatIdState?.value
    val context = floatContext.chatService ?: return
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val userPreferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val coroutineScope = rememberCoroutineScope()
    val ungroupedText = stringResource(R.string.ungrouped)
    val items = remember(chatHistories) {
        chatHistories.sortedByDescending { it.updatedAt }.take(20)
    }

    val avatarUriMap = remember { mutableStateMapOf<String, String?>() }
    LaunchedEffect(items) {
        items.forEach { history ->
            val characterName = history.characterCardName?.takeIf { it.isNotBlank() }
            if (characterName != null && !avatarUriMap.containsKey(history.id)) {
                coroutineScope.launch {
                    val card = characterCardManager.findCharacterCardByName(characterName)
                    val uri = card?.id?.let { id ->
                        userPreferencesManager.getAiAvatarForCharacterCardFlow(id).first()
                    }
                    avatarUriMap[history.id] = uri
                }
            } else if (!avatarUriMap.containsKey(history.id)) {
                avatarUriMap[history.id] = null
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .pointerInput(Unit) {
                detectTapGestures { onDismiss() }
            }
    ) {
        com.kiyori.ui.components.KiyoriGlassCard(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            tier = com.kiyori.design.theme.KiyoriSurfaceTier.SHEET,
            cornerRadius = 20.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.chat_history),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(items) { history ->
                        val isActive = history.id == currentChatId
                        val avatarUri = avatarUriMap[history.id]
                        val groupText = history.group?.takeIf { it.isNotBlank() } ?: ungroupedText
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isActive)
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    else
                                        Color.Transparent
                                )
                                .clickable {
                                    chatCore?.switchChatLocal(history.id)
                                    onDismiss()
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                if (avatarUri != null) {
                                    Image(
                                        painter = rememberAsyncImagePainter(model = Uri.parse(avatarUri)),
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.Person,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = history.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = groupText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 主窗口盒子 */
@Composable
private fun MainWindowBox(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel,
    cornerRadius: Dp,
    borderThickness: Dp,
    edgeHighlightColor: Color,
    backgroundColor: Color,
    showRecentChatSelector: Boolean,
    onToggleRecentChatSelector: () -> Unit
) {
    var isResizingHeight by remember { mutableStateOf(false) }
    var isScaling by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .shadow(8.dp, RoundedCornerShape(cornerRadius))
            .border(
                width = borderThickness,
                color = if (floatContext.isEdgeResizing || isResizingHeight || isScaling) edgeHighlightColor else Color.Transparent,
                shape = RoundedCornerShape(cornerRadius)
            )
            .clip(RoundedCornerShape(cornerRadius))
            .background(backgroundColor)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            CloseButtonEffect(floatContext, viewModel)
            TitleBar(floatContext, viewModel, onToggleRecentChatSelector)
            ChatContentArea(floatContext, viewModel)
            ProcessingStatusIndicator(floatContext)
            FloatingChatWindowInputControls(floatContext, viewModel)
        }

        RecentChatSelectorOverlay(
            floatContext = floatContext,
            visible = showRecentChatSelector,
            onDismiss = onToggleRecentChatSelector
        )

        // 底部高度调整分隔线
        BottomResizeHandle(
            floatContext = floatContext,
            viewModel = viewModel,
            onResizingChange = { isResizingHeight = it }
        )

        // 左右边框缩放手柄
        if (!floatContext.showInputDialog) {
            RightEdgeScaleHandle(
                floatContext = floatContext,
                viewModel = viewModel,
                onScalingChange = { isScaling = it }
            )
        }

        // 四个角落的缩放手柄
        if (!floatContext.showInputDialog) {
            CornerScaleHandle(
                floatContext = floatContext,
                viewModel = viewModel,
                alignment = Alignment.BottomEnd,
                onScalingChange = { isScaling = it }
            )
        }
    }
}

/** 关闭按钮效果 */
@Composable
private fun CloseButtonEffect(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    LaunchedEffect(viewModel.closeButtonPressed, reducedMotion) {
        if (viewModel.closeButtonPressed) {
            floatContext.animatedAlpha.animateTo(0f, animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion))
            floatContext.onClose()
            viewModel.closeButtonPressed = false
        }
    }
}

/** 标题栏 */
@Composable
private fun TitleBar(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel,
    onToggleRecentChatSelector: () -> Unit
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val coroutineScope = rememberCoroutineScope()
    var returningToMain by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            // 标题栏只有图标与拖动区：固定56dp让内边距后仍有48dp，避免fillMaxSize吞掉聊天正文。
            .height(56.dp)
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(
                    alpha = if (viewModel.titleBarHover) 0.3f else 0.2f
                )
            )
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        viewModel.titleBarHover = event.changes.any { it.pressed }
                    }
                }
            }
    ) {
        if (floatContext.contentVisible) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 左侧按钮组
                Row(
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TitleBarButton(
                        icon = Icons.Default.History,
                        description = stringResource(R.string.chat_history),
                        onClick = onToggleRecentChatSelector
                    )
                    TitleBarButton(
                        icon = Icons.Default.Fullscreen,
                        description = stringResource(R.string.floating_fullscreen),
                        onClick = { floatContext.onModeChange(FloatingMode.FULLSCREEN) }
                    )
                    MinimizeButton(viewModel, primaryColor) {
                        floatContext.onModeChange(FloatingMode.BALL)
                    }
                }

                // 中间可拖动区域（只占用中间空间，避免覆盖左右按钮点击）
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { viewModel.startDragging() },
                                onDragEnd = {
                                    viewModel.endDragging()
                                    floatContext.saveWindowState?.invoke()
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    viewModel.handleMove(dragAmount.x, dragAmount.y)
                                }
                            )
                        }
                )

                // 右侧按钮组
                Row(
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 返回主应用按钮
                    TitleBarButton(
                        icon = Icons.Default.Home,
                        description = stringResource(R.string.floating_back_to_main),
                        enabled = !returningToMain,
                        onClick = {
                            val context = floatContext.chatService
                            if (context == null) {
                                floatContext.onClose()
                            } else {
                                returningToMain = true
                                coroutineScope.launch {
                                    try {
                                        if (!context.getChatCore().syncCurrentChatIdToGlobalAwait()) {
                                            context.getChatCore().getUiStateDelegate().showErrorMessage(
                                                context.getString(R.string.chat_selection_failed)
                                            )
                                            return@launch
                                        }
                                        val intent = Intent(
                                            context,
                                            com.ai.assistance.operit.ui.main.MainActivity::class.java
                                        ).apply {
                                            flags =
                                                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                                        }
                                        context.startActivity(intent)
                                        floatContext.onClose()
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        AppLogger.e(
                                            "FloatingChatWindow",
                                            "Return to main failed: ${error.javaClass.simpleName}",
                                        )
                                        context.getChatCore().getUiStateDelegate().showErrorMessage(
                                            context.getString(R.string.chat_selection_failed)
                                        )
                                    } finally {
                                        returningToMain = false
                                    }
                                }
                            }
                        }
                    )
                    // 关闭按钮
                    CloseButton(
                        viewModel = viewModel,
                        errorColor = errorColor,
                        onSurfaceVariantColor = onSurfaceVariantColor
                    ) {
                        viewModel.closeButtonPressed = true
                    }
                }
            }
        }
    }
}

/** 标题栏按钮 */
@Composable
private fun TitleBarButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(48.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** 最小化按钮 */
@Composable
private fun MinimizeButton(
    viewModel: FloatingChatWindowModeViewModel,
    primaryColor: Color,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .background(
                color = if (viewModel.minimizeHover) primaryColor.copy(alpha = 0.1f) else Color.Transparent,
                shape = CircleShape
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        viewModel.minimizeHover = event.changes.any { it.pressed }
                    }
                }
            }
    ) {
        Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            contentDescription = stringResource(R.string.floating_minimize),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** 关闭按钮 */
@Composable
private fun CloseButton(
    viewModel: FloatingChatWindowModeViewModel,
    errorColor: Color,
    onSurfaceVariantColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(48.dp)
            .background(
                color = if (viewModel.closeHover) errorColor.copy(alpha = 0.1f) else Color.Transparent,
                shape = CircleShape
            )
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        viewModel.closeHover = event.changes.any { it.pressed }
                    }
                }
            }
    ) {
        Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = stringResource(R.string.floating_close),
            tint = if (viewModel.closeHover) errorColor else onSurfaceVariantColor,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** 聊天内容区域 */
@Composable
private fun ColumnScope.ChatContentArea(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .pointerInput(Unit) {
                detectTapGestures {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                    floatContext.onInputFocusRequest?.invoke(false)
                }
            }
    ) {
        if (!floatContext.showInputDialog) {
            ChatMessagesView(floatContext)
        } else {
            InputDialogView(floatContext, viewModel)
        }
    }
}

/** 聊天消息视图 */
@Composable
private fun ChatMessagesView(floatContext: FloatContext) {
    val history = remember(floatContext.chatService) {
        floatContext.chatService?.getChatCore()?.getChatHistoryDelegate()?.let { delegate ->
            FloatingWindowHistory(
                chatId = delegate.currentChatId,
                messages = delegate.chatHistory,
                older = delegate.hasOlderDisplayHistory,
                newer = delegate.hasNewerDisplayHistory,
                loading = delegate.isLoadingDisplayWindow,
                failure = delegate.chatWindowLoadFailure,
                loadOlder = delegate::loadOlderMessagesForCurrentChat,
                loadNewer = delegate::loadNewerMessagesForCurrentChat,
                loadLatest = delegate::showLatestMessagesForCurrentChat,
                retry = delegate::retryChatWindowLoad,
                dismiss = delegate::dismissChatWindowLoadFailure,
            )
        }
    }
    FloatingMessageViewport(
        history = history,
        fallbackMessages = if (history == null) floatContext.messages else emptyList(),
        inputState = floatContext.inputProcessingState.value,
    ) { chatId, sourceIndex, message, heightMemory ->
        val hostContext = remember(chatId, message.timestamp, message.selectedVariantIndex) {
            XmlRenderHostContext(
                runtimeSlot = "FLOATING",
                chatId = chatId,
                messageId = message.timestamp,
                messageRevision = message.selectedVariantIndex,
                readOnly = chatId.isBlank(),
            )
        }

        CompositionLocalProvider(LocalXmlRenderHostContext provides hostContext) {
            val colors = MaterialTheme.colorScheme
            FloatingMessageItem(
                index = sourceIndex,
                message = message,
                userMessageColor = colors.primaryContainer,
                aiMessageColor = colors.surface,
                userTextColor = colors.onPrimaryContainer,
                aiTextColor = colors.onSurface,
                systemMessageColor = colors.surfaceVariant,
                systemTextColor = colors.onSurfaceVariant,
                thinkingBackgroundColor = colors.surfaceVariant.copy(alpha = 0.7f),
                thinkingTextColor = colors.onSurfaceVariant,
                heightMemory = heightMemory,
                onSelectMessageToEdit = null,
            )
        }
    }
}

// 消息和边界均来自浮窗自己的委托。服务转交给 FloatContext 的消息可能晚一帧。
internal class FloatingWindowHistory(
    val chatId: StateFlow<String?>,
    val messages: StateFlow<List<ChatMessage>>,
    val older: StateFlow<Boolean>,
    val newer: StateFlow<Boolean>,
    val loading: StateFlow<Boolean>,
    val failure: StateFlow<ChatWindowLoadFailure?>,
    val loadOlder: suspend () -> Boolean,
    val loadNewer: suspend () -> Boolean,
    val loadLatest: suspend () -> Boolean,
    val retry: suspend (ChatWindowLoadFailure) -> Unit,
    val dismiss: (ChatWindowLoadFailure) -> Unit,
)

private data class FloatingMessageRow(val key: String, val sourceIndex: Int, val message: ChatMessage)

// 委托按实例认领失败。回调也必须区分内容相同的两次失败。
private class FloatingFailure(val event: ChatWindowLoadFailure)

private fun floatingRows(chatId: String?, messages: List<ChatMessage>): List<FloatingMessageRow> {
    val occurrences = mutableMapOf<Long, Int>()
    return messages.mapIndexedNotNull { index, message ->
        val timestamp = message.timestamp
        val occurrence = occurrences[timestamp] ?: 0
        occurrences[timestamp] = occurrence + 1
        if (message.sender == "think") return@mapIndexedNotNull null
        // 同戳序号只区分当前投影中的行，不用于持久化定位。
        FloatingMessageRow("message:$chatId:$timestamp:$occurrence", index, message)
    }.asReversed()
}

@Composable
internal fun FloatingMessageViewport(
    history: FloatingWindowHistory?,
    fallbackMessages: List<ChatMessage>,
    inputState: InputProcessingState,
    messageContent: @Composable (String, Int, ChatMessage, ChatMessageHeightMemory) -> Unit,
) {
    key(history) {
        val chatId = history?.chatId?.collectAsState()?.value
        key(chatId) {
            FloatingMessageList(history, chatId, fallbackMessages, inputState, messageContent)
        }
    }
}

@Composable
private fun FloatingMessageList(
    history: FloatingWindowHistory?,
    chatId: String?,
    fallbackMessages: List<ChatMessage>,
    inputState: InputProcessingState,
    messageContent: @Composable (String, Int, ChatMessage, ChatMessageHeightMemory) -> Unit,
) {
    val messages = history?.messages?.collectAsState()?.value ?: fallbackMessages
    val older = history?.older?.collectAsState()?.value == true
    val newer = history?.newer?.collectAsState()?.value == true
    val loading = history?.loading?.collectAsState()?.value == true
    var failure by remember { mutableStateOf<FloatingFailure?>(null) }
    fun showFailure(event: ChatWindowLoadFailure?) {
        val current = event?.takeIf { it.chatId == chatId }
        if (failure?.event !== current) failure = current?.let(::FloatingFailure)
    }
    LaunchedEffect(history) {
        history?.failure?.collect { showFailure(it) }
    }

    val rows = remember(messages) { floatingRows(chatId, messages) }
    val heightMemory = rememberChatMessageHeightMemory(messages)
    val scrollState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var following by remember { mutableStateOf(true) }
    var requesting by remember { mutableStateOf(false) }
    val lastMessage = messages.lastOrNull()
    val showLoadingIndicator =
        inputState !is InputProcessingState.Idle &&
            inputState !is InputProcessingState.Completed &&
            (lastMessage?.sender == "user" || (lastMessage?.sender == "ai" && lastMessage.content.isBlank()))

    val error = failure
    fun matchesWindow(): Boolean =
        history == null || (
            // 两帧间先清空后恢复的等值列表可能被 Compose 合流，只有失败回执按实例认领。
            history.chatId.value == chatId && history.messages.value == messages &&
                history.older.value == older && history.newer.value == newer &&
                !history.loading.value && history.failure.value === error?.event
        )

    fun request(follow: Boolean, load: suspend () -> Unit) {
        if (requesting || loading || !matchesWindow()) return
        following = follow
        requesting = true
        scope.launch {
            try {
                if (matchesWindow()) load()
            } finally {
                // 快速重试可在两帧间再次产生同值错误，保留委托实际要求的对象身份。
                showFailure(history?.failure?.value)
                requesting = false
            }
        }
    }

    val ready = !requesting && !loading && error == null
    LaunchedEffect(following, ready, error, newer, messages, older, showLoadingIndicator, lastMessage?.content?.length) {
        if (error != null) following = false
        if (!following || !ready || newer || rows.isEmpty()) return@LaunchedEffect
        // 先等消息和提示行进入本次布局。状态变化会取消等待或进行中的对齐。
        val expectedCount = rows.size + (if (older) 1 else 0) + (if (showLoadingIndicator) 1 else 0)
        withFrameNanos { }
        snapshotFlow { scrollState.layoutInfo.totalItemsCount }.first { it == expectedCount }
        if (following && !requesting && matchesWindow() && scrollState.canScrollBackward) {
            scrollState.animateScrollToItem(0)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = scrollState,
            reverseLayout = true,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        ) {
            if (newer && history != null) {
                item(key = "hint:newer") {
                    FloatingHistoryLink(R.string.load_newer_history, ready) {
                        request(follow = false) { history.loadNewer() }
                    }
                }
            }
            if (showLoadingIndicator) {
                item(key = "hint:loading") {
                    Box(Modifier.fillMaxWidth().padding(start = 16.dp)) {
                        LoadingDotsIndicator(MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
            items(items = rows, key = { it.key }) { row ->
                messageContent(chatId.orEmpty(), row.sourceIndex, row.message, heightMemory)
                Spacer(Modifier.height(8.dp))
            }
            if (older && history != null) {
                item(key = "hint:older") {
                    FloatingHistoryLink(R.string.load_more_history, ready) {
                        request(follow = false) { history.loadOlder() }
                    }
                }
            }
        }

        ScrollToBottomButton(
            scrollState = scrollState,
            coroutineScope = scope,
            autoScrollToBottom = following,
            hasNewerDisplayHistory = newer,
            onRequestLatestMessages = {
                if (ready && newer && history != null) {
                    request(follow = true) { history.loadLatest() }
                }
            },
            reverseLayout = true,
            onAutoScrollToBottomChange = { if (!it || (ready && matchesWindow())) following = it },
            enabled = ready,
            modifier = Modifier.align(if (newer) Alignment.BottomEnd else Alignment.BottomCenter)
                .padding(bottom = 16.dp),
        )

        if (error != null && history != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        stringResource(
                            if (error.event.historyChanged) R.string.chat_window_history_changed
                            else R.string.chat_window_load_failed,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row {
                        TextButton(
                            enabled = !loading && !requesting,
                            onClick = {
                                request(follow = error.event.operation == ChatWindowLoadOperation.LATEST) {
                                    history.retry(error.event)
                                }
                            },
                        ) { Text(stringResource(R.string.chat_window_retry)) }
                        TextButton(onClick = { history.dismiss(error.event) }) {
                            Text(stringResource(R.string.close))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingHistoryLink(label: Int, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text = stringResource(label),
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 16.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = Color.Gray,
        textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun FloatingMessageItem(
    index: Int,
    message: ChatMessage,
    userMessageColor: Color,
    aiMessageColor: Color,
    userTextColor: Color,
    aiTextColor: Color,
    systemMessageColor: Color,
    systemTextColor: Color,
    thinkingBackgroundColor: Color,
    thinkingTextColor: Color,
    heightMemory: ChatMessageHeightMemory,
    onSelectMessageToEdit: ((Int, ChatMessage, String) -> Unit)?,
) {
    CursorStyleChatMessage(
        message = message,
        userMessageColor = userMessageColor,
        aiMessageColor = aiMessageColor,
        userTextColor = userTextColor,
        aiTextColor = aiTextColor,
        systemMessageColor = systemMessageColor,
        systemTextColor = systemTextColor,
        thinkingBackgroundColor = thinkingBackgroundColor,
        thinkingTextColor = thinkingTextColor,
        heightMemory = heightMemory,
        index = index,
        enableDialogs = false,
        onEditSummary = { summaryMessage ->
            onSelectMessageToEdit?.invoke(index, summaryMessage, "summary")
        },
    )
}

/** 输入对话框视图 */
@Composable
private fun InputDialogView(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Spacer(modifier = Modifier.height(32.dp))

        InputDialogHeader(viewModel)
        Spacer(modifier = Modifier.height(8.dp))

        if (floatContext.attachments.isNotEmpty()) {
            AttachmentsList(floatContext)
            Spacer(modifier = Modifier.height(8.dp))
        }

        InputTextField(floatContext, viewModel)
    }
}

/** 输入对话框头部 */
@Composable
private fun InputDialogHeader(viewModel: FloatingChatWindowModeViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.send_message),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        IconButton(onClick = { viewModel.hideInputDialog() }) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.floating_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 附件列表 */
@Composable
private fun AttachmentsList(floatContext: FloatContext) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .animateContentSize(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        floatContext.attachments.forEach { attachment ->
            AttachmentChip(
                attachmentInfo = attachment,
                onRemove = { floatContext.onRemoveAttachment?.invoke(attachment.filePath) },
                onInsert = { }
            )
        }
    }
}

/** 输入文本框 */
@Composable
private fun ColumnScope.InputTextField(
    floatContext: FloatContext,
    _viewModel: FloatingChatWindowModeViewModel
) {
    val focusRequester = remember { FocusRequester() }

    // 检测 AI 是否正在处理消息 - 使用 chatService 的 isLoading 状态
    val isProcessing =
        floatContext.chatService?.getChatCore()?.isLoading?.collectAsState()?.value ?: false

    val inputContext = LocalContext.current
    val imeOwner = remember { Any() }
    LaunchedEffect(floatContext.showInputDialog) {
        if (floatContext.showInputDialog) {
            // 焦点任务属于编辑器组合，退出后自动取消，避免旧输入框重新抢焦点。
            withFrameNanos { }
            focusRequester.requestFocus()
            com.ai.assistance.operit.api.chat.AIForegroundService.setWakeListeningSuspendedForIme(inputContext, true, imeOwner)
        }
    }
    DisposableEffect(inputContext, imeOwner) {
        onDispose {
            com.ai.assistance.operit.api.chat.AIForegroundService.setWakeListeningSuspendedForIme(inputContext, false, imeOwner)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .weight(1f)
    ) {
        KiyoriOutlinedTextField(
            value = floatContext.userMessage,
            onValueChange = { floatContext.userMessage = it },
            placeholder = { Text(stringResource(R.string.floating_enter_your_question)) },
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester),
            textStyle = TextStyle.Default,
            maxLines = Int.MAX_VALUE,
            keyboardOptions = KeyboardOptions(
                imeAction = if (isProcessing) ImeAction.Default else ImeAction.Send,
                autoCorrectEnabled = true
            ),
            keyboardActions = KeyboardActions(
                onSend = {
                    if (!isProcessing && (floatContext.userMessage.isNotBlank() || floatContext.attachments.isNotEmpty())) {
                        floatContext.onSendMessage?.invoke(
                            floatContext.userMessage,
                            PromptFunctionType.CHAT
                        )
                        floatContext.userMessage = ""
                        floatContext.showInputDialog = false
                        floatContext.showAttachmentPanel = false
                    }
                }
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline
            ),)

        // 发送/取消按钮
        FloatingActionButton(
            onClick = {
                when {
                    isProcessing -> {
                        // 取消当前消息处理
                        floatContext.onCancelMessage?.invoke()
                    }

                    floatContext.userMessage.isNotBlank() || floatContext.attachments.isNotEmpty() -> {
                        // 发送消息
                        floatContext.onSendMessage?.invoke(
                            floatContext.userMessage,
                            PromptFunctionType.CHAT
                        )
                        floatContext.userMessage = ""
                        floatContext.showInputDialog = false
                        floatContext.showAttachmentPanel = false
                    }
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(8.dp)
                .size(46.dp),
            containerColor = if (isProcessing)
                MaterialTheme.colorScheme.error
            else
                MaterialTheme.colorScheme.primary
        ) {
            Icon(
                imageVector = if (isProcessing) Icons.Outlined.Close else Icons.AutoMirrored.Filled.Send,
                contentDescription = if (isProcessing) stringResource(R.string.floating_chat_cancel) else stringResource(R.string.floating_chat_send),
                tint = if (isProcessing)
                    MaterialTheme.colorScheme.onError
                else
                    MaterialTheme.colorScheme.onPrimary
            )
        }
    }
}

/** 右边框缩放手柄 */
@Composable
private fun BoxScope.RightEdgeScaleHandle(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel,
    onScalingChange: (Boolean) -> Unit
) {
    val density = LocalDensity.current
    var isHovering by remember { mutableStateOf(false) }
    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(16.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        isHovering = event.changes.any { it.pressed }
                    }
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        viewModel.startEdgeResize()
                        onScalingChange(true)
                    },
                    onDragEnd = {
                        viewModel.endEdgeResize()
                        onScalingChange(false)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val widthDelta = with(density) { dragAmount.x.toDp() }
                        val newWidth = viewModel.windowState.width + widthDelta
                        viewModel.handleResize(newWidth, viewModel.windowState.height)
                    }
                )
            }
    ) {
        val lineColor =
            if (isHovering || floatContext.isEdgeResizing) {
                primaryColor.copy(alpha = 0.8f)
            } else {
                primaryColor.copy(alpha = 0.4f)
            }

        Box(
            modifier = Modifier
                .width(6.dp)
                .height(60.dp)
                .align(Alignment.Center)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val lineSpacing = size.width / 4

                drawLine(
                    color = lineColor,
                    start = Offset(lineSpacing, 0f),
                    end = Offset(lineSpacing, size.height),
                    strokeWidth = 2f
                )
                drawLine(
                    color = lineColor,
                    start = Offset(lineSpacing * 2, 0f),
                    end = Offset(lineSpacing * 2, size.height),
                    strokeWidth = 2f
                )
                drawLine(
                    color = lineColor,
                    start = Offset(lineSpacing * 3, 0f),
                    end = Offset(lineSpacing * 3, size.height),
                    strokeWidth = 2f
                )
            }
        }
    }
}

/** 角落缩放手柄 */
@Composable
private fun BoxScope.CornerScaleHandle(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel,
    alignment: Alignment,
    onScalingChange: (Boolean) -> Unit
) {
    val density = LocalDensity.current
    var dragStartScale by remember { mutableFloatStateOf(1f) }
    var baseWidthInPx by remember { mutableFloatStateOf(0f) }
    var baseHeightInPx by remember { mutableFloatStateOf(0f) }
    var totalDragX by remember { mutableFloatStateOf(0f) }
    var totalDragY by remember { mutableFloatStateOf(0f) }
    var isHovering by remember { mutableStateOf(false) }
    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .align(alignment)
            .size(24.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        isHovering = event.changes.any { it.pressed }
                    }
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        viewModel.startDragging()
                        onScalingChange(true)
                        dragStartScale = viewModel.windowState.scale
                        baseWidthInPx = with(density) { viewModel.windowState.width.toPx() }
                        baseHeightInPx = with(density) { viewModel.windowState.height.toPx() }
                        totalDragX = 0f
                        totalDragY = 0f
                    },
                    onDragEnd = {
                        viewModel.endDragging()
                        onScalingChange(false)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        totalDragX += dragAmount.x
                        totalDragY += dragAmount.y

                        val alignmentFactorX =
                            if (alignment == Alignment.TopStart || alignment == Alignment.BottomStart) -1 else 1
                        val alignmentFactorY =
                            if (alignment == Alignment.TopStart || alignment == Alignment.TopEnd) -1 else 1

                        val effectiveDragX = totalDragX * alignmentFactorX
                        val effectiveDragY = totalDragY * alignmentFactorY

                        val scaleDelta =
                            if (kotlin.math.abs(effectiveDragX) > kotlin.math.abs(effectiveDragY)) {
                                if (baseWidthInPx > 0) effectiveDragX / baseWidthInPx else 0f
                            } else {
                                if (baseHeightInPx > 0) effectiveDragY / baseHeightInPx else 0f
                            }
                        val newScale = dragStartScale + scaleDelta
                        viewModel.handleScaleChange(newScale)
                    }
                )
            }
    ) {
        // 高亮显示
        if (isHovering) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .align(Alignment.Center)
                    .background(primaryColor.copy(alpha = 0.6f), CircleShape)
            )
        }
    }
}

/** 底部高度调整手柄 */
@Composable
private fun BoxScope.BottomResizeHandle(
    floatContext: FloatContext,
    viewModel: FloatingChatWindowModeViewModel,
    onResizingChange: (Boolean) -> Unit
) {
    val density = LocalDensity.current
    var isHovering by remember { mutableStateOf(false) }
    val primaryColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .height(12.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        isHovering = event.changes.any { it.pressed }
                    }
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        viewModel.startEdgeResize()
                        onResizingChange(true)
                    },
                    onDragEnd = {
                        viewModel.endEdgeResize()
                        onResizingChange(false)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        // 直接使用拖动距离，不需要除以 scale
                        val heightDelta = with(density) { dragAmount.y.toDp() }
                        val newHeight = viewModel.windowState.height + heightDelta
                        viewModel.handleResize(viewModel.windowState.width, newHeight)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // 拖动手柄的视觉表示（三条横线）
        Box(
            modifier = Modifier
                .width(60.dp)
                .height(6.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val lineColor = if (isHovering || floatContext.isEdgeResizing) {
                    primaryColor.copy(alpha = 0.8f)
                } else {
                    primaryColor.copy(alpha = 0.4f)
                }
                val lineSpacing = size.height / 4

                // 绘制三条横线
                drawLine(
                    color = lineColor,
                    start = Offset(0f, lineSpacing),
                    end = Offset(size.width, lineSpacing),
                    strokeWidth = 2f
                )
                drawLine(
                    color = lineColor,
                    start = Offset(0f, lineSpacing * 2),
                    end = Offset(size.width, lineSpacing * 2),
                    strokeWidth = 2f
                )
                drawLine(
                    color = lineColor,
                    start = Offset(0f, lineSpacing * 3),
                    end = Offset(size.width, lineSpacing * 3),
                    strokeWidth = 2f
                )
            }
        }
    }
}

@Composable
private fun ProcessingStatusIndicator(floatContext: FloatContext) {
    val state = floatContext.inputProcessingState.value
    
    if (state !is InputProcessingState.Idle && state !is InputProcessingState.Completed) {
        val text = when (state) {
            is InputProcessingState.Processing -> state.message
            is InputProcessingState.Connecting -> state.message
            is InputProcessingState.Receiving -> state.message
            is InputProcessingState.ExecutingTool -> stringResource(R.string.floating_using_tool, state.toolName)
            is InputProcessingState.ProcessingToolResult -> stringResource(R.string.floating_processing_tool_result, state.toolName)
            is InputProcessingState.Summarizing -> state.message
            is InputProcessingState.ExecutingPlan -> state.message
            is InputProcessingState.Error -> stringResource(R.string.floating_error, state.message)
            else -> stringResource(R.string.floating_processing)
        }
        
        val backgroundColor = if (state is InputProcessingState.Error) 
            MaterialTheme.colorScheme.errorContainer 
        else 
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f)
            
        val contentColor = if (state is InputProcessingState.Error) 
            MaterialTheme.colorScheme.onErrorContainer 
        else 
            MaterialTheme.colorScheme.onSurfaceVariant

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(backgroundColor)
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state !is InputProcessingState.Error) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 2.dp,
                        color = contentColor
                    )
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor,
                    maxLines = 1
                )
            }
        }
    }
}
