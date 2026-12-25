package com.kiyori.feature.chat.components.style.input.classic

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.isLiquidGlassSupported
import com.kiyori.design.theme.isWaterGlassSupported
import com.kiyori.design.theme.liquidGlass
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.design.theme.waterGlass
import com.kiyori.feature.chat.components.AttachmentChip
import com.kiyori.feature.chat.components.AttachmentSelectorPanel
import com.kiyori.feature.chat.components.FullscreenInputDialog
import com.kiyori.feature.chat.components.SimpleLinearProgressIndicator
import com.kiyori.feature.chat.components.style.input.agent.resolveComposerMaxLines
import com.kiyori.feature.chat.components.style.input.agent.shouldShowComposerFullscreenButton
import com.kiyori.feature.chat.components.style.input.common.PendingMessageQueuePanel
import com.kiyori.feature.chat.components.style.input.common.PendingQueueMessageItem
import com.kiyori.feature.chat.components.style.input.common.handleChatEnterKey
import com.kiyori.feature.chat.components.style.input.common.rememberMentionVisualTransformation
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import com.kiyori.feature.floating.FloatingMode
import com.kiyori.platform.util.ChatUtils
import com.kiyori.runtime.tools.ToolProgressBus
import com.kiyori.ui.common.animations.SimpleAnimatedVisibility
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.engines.LocalConversationExecution
import kotlinx.coroutines.launch

@Composable
fun ClassicChatInputSection(
    actualViewModel: ChatViewModel,
    userMessage: TextFieldValue,
    onUserMessageChange: (TextFieldValue) -> Unit,
    enableEnterToSend: Boolean = false,
    onSendMessage: () -> Unit,
    onQueueMessage: () -> Unit,
    onCancelMessage: () -> Unit,
    isLoading: Boolean,
    inputState: InputProcessingState = InputProcessingState.Idle,
    allowTextInputWhileProcessing: Boolean = false,
    onAttachmentRequest: (String) -> Unit = {},
    attachments: List<AttachmentInfo> = emptyList(),
    onRemoveAttachment: (String) -> Unit = {},
    onInsertAttachment: (AttachmentInfo) -> Unit = {},
    onAttachScreenContent: () -> Unit = {},
    onAttachNotifications: () -> Unit = {},
    onAttachLocation: () -> Unit = {},
    onAttachMemory: () -> Unit = {},
    onAttachPackage: (String) -> Unit = {},
    photoChatId: String?,
    hasBackgroundImage: Boolean = false,
    chatInputTransparent: Boolean = false,
    chatInputFloating: Boolean = false,
    chatInputLiquidGlass: Boolean = false,
    chatInputWaterGlass: Boolean = false,
    modifier: Modifier = Modifier,
    externalAttachmentPanelState: Boolean? = null,
    onAttachmentPanelStateChange: ((Boolean) -> Unit)? = null,
    externalInputFocusRequestId: Long? = null,
    externalVoiceRequestId: Long? = null,
    externalCameraCaptureRequestId: Long? = null,
    onExternalQuickActionHandled: (Long) -> Unit = {},
    showInputProcessingStatus: Boolean = true,
    enableTools: Boolean = true,
    replyToMessage: ChatMessage? = null, // 回复目标消息
    onClearReply: (() -> Unit)? = null, // 清除回复状态的回调
    isWorkspaceOpen: Boolean = false,
    pendingQueueMessages: List<PendingQueueMessageItem> = emptyList(),
    isPendingQueueExpanded: Boolean = true,
    onPendingQueueExpandedChange: (Boolean) -> Unit = {},
    onDeletePendingQueueMessage: (Long) -> Unit = {},
    onEditPendingQueueMessage: (Long) -> Unit = {},
    onUpdatePendingQueueMessage: ((Long, String) -> Unit)? = null,
    onSendPendingQueueMessage: (Long) -> Unit = {}
) {
    val showTokenLimitDialog = remember { mutableStateOf(false) }
    val showFullscreenInput = remember { mutableStateOf(false) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val execution = LocalConversationExecution.current
    val localizedResources = LocalResources.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val composerMaxLines = remember(imeVisible, density.fontScale) {
        resolveComposerMaxLines(imeVisible = imeVisible, fontScale = density.fontScale)
    }
    var measuredLineCount by remember { mutableIntStateOf(1) }
    val showFullscreenButton = remember(userMessage.text, measuredLineCount) {
        shouldShowComposerFullscreenButton(userMessage.text, measuredLineCount)
    }
    val uiTokens = rememberKiyoriUiTokens()
    val inputFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val isProcessing =
        isLoading ||
            inputState is InputProcessingState.Connecting ||
            inputState is InputProcessingState.ExecutingTool ||
            inputState is InputProcessingState.ToolProgress ||
            inputState is InputProcessingState.Processing ||
            inputState is InputProcessingState.ProcessingToolResult ||
            inputState is InputProcessingState.Summarizing ||
            inputState is InputProcessingState.Receiving

    if (showTokenLimitDialog.value) {
        KiyoriAlertDialog(
            onDismissRequest = {
                showTokenLimitDialog.value = false
            },
            title = { Text(localizedResources.getString(R.string.token_limit_warning)) },
            text = { Text(localizedResources.getString(R.string.token_limit_warning_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showTokenLimitDialog.value = false
                        onSendMessage()
                    }
                ) { Text(localizedResources.getString(R.string.continue_send)) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showTokenLimitDialog.value = false
                    },
                ) {
                    Text(localizedResources.getString(R.string.cancel))
                }
            }
        )
    }
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val reducedMotion = rememberKiyoriReducedMotion()
    val modernTextStyle = typography.bodyMedium
    val mentionVisualTransformation = rememberMentionVisualTransformation(modernTextStyle)

    val toolProgressEvent by remember(photoChatId) {
        ToolProgressBus.progressForChat(photoChatId)
    }.collectAsState(initial = ToolProgressBus.getProgressForChat(photoChatId))

    // Token limit calculation
    val currentWindowSize by actualViewModel.currentWindowSize.collectAsState()
    val maxWindowSizeInK by actualViewModel.maxWindowSizeInK.collectAsState()
    val maxTokens = (maxWindowSizeInK * 1024).toLong().coerceAtLeast(0L)
    val userMessageTokens = remember(userMessage.text) { ChatUtils.estimateTokenCount(userMessage.text) }
    val projectedTokens = userMessageTokens.toLong() + currentWindowSize

    val isOverTokenLimit =
        if (maxTokens > 0) {
            projectedTokens > maxTokens
        } else {
            false
        }

    val hasDraftText = userMessage.text.isNotBlank()
    val canSendMessage = hasDraftText || attachments.isNotEmpty()
    val showQueueAction = isProcessing && canSendMessage
    val showCancelAction = isProcessing && !showQueueAction
    val sendButtonEnabled =
        when {
            isProcessing -> true // Queue / Cancel button
            canSendMessage -> true // Send button is always enabled if there's content
            else -> true // Mic button
        }

    val voicePermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            if (isGranted) {
                actualViewModel.launchFullscreenVoiceModeAfterMicPermissionGranted(
                    colorScheme,
                    typography
                )
            } else {
                actualViewModel.showToast(localizedResources.getString(R.string.microphone_permission_denied_toast))
            }
        }

    androidx.compose.runtime.LaunchedEffect(externalVoiceRequestId) {
        val requestId = externalVoiceRequestId
        if (requestId != null) {
            actualViewModel.onFloatingButtonClick(
                FloatingMode.FULLSCREEN,
                voicePermissionLauncher,
                colorScheme,
                typography,
            )
            onExternalQuickActionHandled(requestId)
        }
    }

    LaunchedEffect(externalInputFocusRequestId) {
        val requestId = externalInputFocusRequestId
        if (requestId != null) {
            inputFocusRequester.requestFocus()
            withFrameNanos { }
            keyboardController?.show()
            onExternalQuickActionHandled(requestId)
        }
    }

    // 控制附件面板的展开状态 - 使用外部状态或本地状态
    val (showAttachmentPanel, setShowAttachmentPanel) =
        androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf(
                externalAttachmentPanelState ?: false
            )
        }

    // 当外部状态变化时更新本地状态
    androidx.compose.runtime.LaunchedEffect(externalAttachmentPanelState) {
        externalAttachmentPanelState?.let { setShowAttachmentPanel(it) }
    }

    // 当本地状态改变时通知外部
    androidx.compose.runtime.LaunchedEffect(showAttachmentPanel) {
        onAttachmentPanelStateChange?.invoke(showAttachmentPanel)
    }
    fun handleEnterSendAction() {
        if (!canSendMessage) return
        if (showQueueAction) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onQueueMessage()
            setShowAttachmentPanel(false)
            return
        }
        if (isOverTokenLimit) {
            showTokenLimitDialog.value = true
            return
        }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onSendMessage()
        setShowAttachmentPanel(false)
    }

    val surfaceColor = when {
        chatInputTransparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0f)
        hasBackgroundImage -> MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.surface
    }
    val queueContainerColor = when {
        chatInputTransparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
        else -> surfaceColor
    }
    val queueItemColor = when {
        chatInputTransparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
        hasBackgroundImage -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
        else -> MaterialTheme.colorScheme.surface
    }
    val inputLiquidGlassEnabled =
        chatInputTransparent && chatInputLiquidGlass && !chatInputWaterGlass && isLiquidGlassSupported()
    val inputWaterGlassEnabled =
        chatInputTransparent && chatInputWaterGlass && isWaterGlassSupported()
    val containerShape = if (chatInputFloating) KiyoriUiShapes.card else RoundedCornerShape(0.dp)
    val containerModifier =
        if (chatInputFloating) {
            modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        } else {
            modifier
        }

    Box(
        modifier =
            containerModifier
                .then(
                    if (chatInputFloating && !inputLiquidGlassEnabled && !inputWaterGlassEnabled) {
                        Modifier.shadow(4.dp, containerShape, clip = false)
                    } else {
                        Modifier
                    }
                )
                .waterGlass(
                    enabled = inputWaterGlassEnabled,
                    shape = containerShape,
                    containerColor = MaterialTheme.colorScheme.surface,
                    shadowElevation = if (chatInputFloating) 10.dp else 14.dp,
                    borderWidth = 0.7.dp,
                    overlayAlphaBoost = if (chatInputFloating) 0.04f else 0.08f,
                )
                .liquidGlass(
                    enabled = inputLiquidGlassEnabled,
                    shape = containerShape,
                    containerColor = MaterialTheme.colorScheme.surface,
                    shadowElevation = if (chatInputFloating) 10.dp else 14.dp,
                    borderWidth = 0.42.dp,
                    blurRadius = if (chatInputFloating) 16.dp else 20.dp,
                    overlayAlphaBoost = if (chatInputFloating) 0.06f else 0.10f,
                )
                .clip(containerShape)
                .background(
                    if (inputLiquidGlassEnabled || inputWaterGlassEnabled) {
                        Color.Transparent
                    } else {
                        surfaceColor
                    }
                ),
    ) {
        Column {
            // Reply preview section（对齐 dsh-Go 晨雾胶囊 + 0.5dp 发丝边 + 48dp 取消触控区）
            replyToMessage?.let { message ->
                val replyMist = com.kiyori.design.theme.kiyoriMistBackdropColors()
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    color = replyMist.pillFill,
                    border = androidx.compose.foundation.BorderStroke(
                        com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                        replyMist.pillHairline,
                    ),
                    shape = KiyoriUiShapes.control,
                ) {
                    Row(
                        modifier = Modifier
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                            .fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Reply,
                            contentDescription = localizedResources.getString(R.string.reply_message),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )

                        Spacer(modifier = Modifier.width(8.dp))

                        val previewText =
                            com.kiyori.feature.chat.components.cleanMessageContentForReplyPreview(
                                content = message.content,
                                maxLength = 50,
                            )
                        Text(
                            text = "${stringResource(R.string.reply_message)}: $previewText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        IconButton(
                            onClick = { onClearReply?.invoke() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = localizedResources.getString(R.string.cancel_reply),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            PendingMessageQueuePanel(
                queuedMessages = pendingQueueMessages,
                expanded = isPendingQueueExpanded,
                onExpandedChange = onPendingQueueExpandedChange,
                onDeleteMessage = onDeletePendingQueueMessage,
                onEditMessage = onEditPendingQueueMessage,
                onUpdateMessage = onUpdatePendingQueueMessage,
                onSendMessage = onSendPendingQueueMessage,
                containerColor = queueContainerColor,
                itemColor = queueItemColor,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            // Input processing indicator (AI 控屏已有顶部实时卡片时隐藏底部重复的 run_task 灰条)
            val activePhoneAutomationSessions by com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator.sessions.collectAsState()
            val suppressDuplicateAutomationStatus =
                inputState is InputProcessingState.ExecutingTool &&
                    (inputState.toolName == "screen_control_run" ||
                        inputState.toolName == "automatic_ui_base:run_task" ||
                        inputState.toolName == "run_ui_subagent") &&
                    activePhoneAutomationSessions.values.any { it.isActive }

            SimpleAnimatedVisibility(
                visible =
                    showInputProcessingStatus &&
                        !suppressDuplicateAutomationStatus &&
                        inputState !is InputProcessingState.Idle &&
                        inputState !is InputProcessingState.Completed &&
                        inputState !is InputProcessingState.Error
            ) {
                val (progressColor, baseMessage) = when (inputState) {
                    is InputProcessingState.Connecting -> MaterialTheme.colorScheme.tertiary to inputState.message
                    is InputProcessingState.ExecutingTool -> MaterialTheme.colorScheme.secondary to localizedResources.getString(R.string.executing_tool, inputState.toolName)
                    is InputProcessingState.ToolProgress -> MaterialTheme.colorScheme.secondary to inputState.message
                    is InputProcessingState.Processing -> MaterialTheme.colorScheme.primary to inputState.message
                    is InputProcessingState.ProcessingToolResult -> MaterialTheme.colorScheme.tertiary.copy(
                        alpha = 0.8f
                    ) to localizedResources.getString(R.string.processing_tool_result, inputState.toolName)
                    is InputProcessingState.Summarizing -> MaterialTheme.colorScheme.tertiary to inputState.message
                    is InputProcessingState.Receiving -> MaterialTheme.colorScheme.secondary to inputState.message
                    else -> MaterialTheme.colorScheme.primary to ""
                }

                val presentation = com.kiyori.feature.chat.components.resolveChatInputProgressPresentation(
                    inputState = inputState,
                    toolProgressEvent = toolProgressEvent,
                    baseColor = progressColor,
                    baseMessage = baseMessage,
                )
                val message = presentation.message

                SimpleLinearProgressIndicator(
                    progress = presentation.determinateProgress,
                    modifier = Modifier.fillMaxWidth(),
                    color = presentation.color
                )

                if (message.isNotBlank()) {
                    Row(
                        modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = 16.dp,
                                vertical = 4.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color =
                            MaterialTheme.colorScheme.onSurface
                                .copy(alpha = 0.8f),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }


            // Attachment chips row - only show if there are attachments
            if (attachments.isNotEmpty()) {
                LazyRow(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                start = 16.dp,
                                end = 16.dp,
                                top = 0.dp,
                                bottom = 6.dp
                            ),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    items(attachments) { attachment ->
                        AttachmentChip(
                            attachmentInfo = attachment,
                            onRemove = {
                                onRemoveAttachment(
                                    attachment.filePath
                                )
                            },
                            onInsert = {
                                onInsertAttachment(attachment)
                            }
                        )
                    }
                }
            }

            val classicInputRowHorizontalPadding = if (chatInputFloating) 14.dp else 22.dp
            val classicInputRowVerticalPadding = if (chatInputFloating) 6.dp else 8.dp

            Row(
                modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = classicInputRowHorizontalPadding)
                    .padding(top = classicInputRowVerticalPadding, bottom = classicInputRowVerticalPadding)
                    .wrapContentHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Input field (保持原有高度)

                val classicInputShape = KiyoriUiShapes.field
                val classicInputEnabled = !isProcessing || allowTextInputWhileProcessing
                val classicInputBorderColor =
                    if (userMessage.text.isNotBlank()) {
                        MaterialTheme.colorScheme.outline
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.72f)
                    }

                BasicTextField(
                    value = userMessage,
                    onValueChange = onUserMessageChange,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 30.dp)
                        .focusRequester(inputFocusRequester)
                        .onPreviewKeyEvent { keyEvent ->
                            handleChatEnterKey(
                                event = keyEvent,
                                enabled = enableEnterToSend,
                                isComposing = userMessage.composition != null,
                                onSubmit = ::handleEnterSendAction,
                            )
                        },
                    textStyle = modernTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    visualTransformation = mentionVisualTransformation,
                    onTextLayout = { layoutResult -> measuredLineCount = layoutResult.lineCount },
                    maxLines = composerMaxLines,
                    minLines = 1,
                    keyboardOptions =
                    KeyboardOptions(imeAction = if (enableEnterToSend) ImeAction.Send else ImeAction.Default),
                    keyboardActions =
                    if (enableEnterToSend) {
                        KeyboardActions(onSend = { handleEnterSendAction() })
                    } else {
                        KeyboardActions()
                    },
                    enabled = classicInputEnabled,
                    decorationBox = { innerTextField ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .border(
                                        width = 1.dp,
                                        color = classicInputBorderColor,
                                        shape = classicInputShape,
                                    )
                                    .clip(classicInputShape)
                                    .background(
                                        if (inputLiquidGlassEnabled || inputWaterGlassEnabled) {
                                            Color.Transparent
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        }
                                    )
                                    .padding(start = 14.dp, end = if (showFullscreenButton) 2.dp else 12.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .padding(end = if (showFullscreenButton) 4.dp else 0.dp, top = 7.dp, bottom = 7.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (userMessage.text.isEmpty()) {
                                    Text(
                                        text =
                                            if (isWorkspaceOpen) {
                                                localizedResources.getString(R.string.input_question_with_workspace)
                                            } else {
                                                localizedResources.getString(R.string.input_question_hint)
                                            },
                                        style = modernTextStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                innerTextField()
                            }

                            AnimatedVisibility(
                                visible = showFullscreenButton,
                                enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) + expandHorizontally(),
                                exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) + shrinkHorizontally(),
                            ) {
                                IconButton(
                                    onClick = { showFullscreenInput.value = true },
                                    modifier = Modifier.size(48.dp).clip(CircleShape),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Fullscreen,
                                        contentDescription = stringResource(R.string.chat_fullscreen_input),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    },
                )

                Spacer(modifier = Modifier.width(2.dp))

                // 统一的圆形工具按钮风格：静默态同权中性圆底，展开/发送/取消平滑切换语义强调色。
                val peerIdleContainerColor =
                    if (inputLiquidGlassEnabled || inputWaterGlassEnabled) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.76f)
                    }
                val attachmentBg by animateColorAsState(
                    targetValue =
                        if (showAttachmentPanel) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            peerIdleContainerColor
                        },
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "classicAttachmentBg",
                )
                val attachmentTint by animateColorAsState(
                    targetValue =
                        if (showAttachmentPanel) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "classicAttachmentTint",
                )
                val attachmentRotation by animateFloatAsState(
                    targetValue = if (showAttachmentPanel) 45f else 0f,
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "classicAttachmentRotation",
                )

                IconButton(
                    onClick = { setShowAttachmentPanel(!showAttachmentPanel) },
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(attachmentBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = localizedResources.getString(R.string.add_attachment),
                            tint = attachmentTint,
                            modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = attachmentRotation }
                        )
                    }
                }

                val actionKey =
                    when {
                        showCancelAction -> 0
                        showQueueAction -> 1
                        canSendMessage -> 2
                        else -> 3
                    }
                val targetActionBackground =
                    when {
                        showCancelAction -> MaterialTheme.colorScheme.error
                        showQueueAction -> MaterialTheme.colorScheme.tertiary
                        canSendMessage ->
                            if (isOverTokenLimit) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.primary
                        else -> peerIdleContainerColor
                    }
                val semanticActionBackground by animateColorAsState(
                    targetValue = targetActionBackground,
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "classicActionBg",
                )
                val targetIconTint =
                    when {
                        showCancelAction -> MaterialTheme.colorScheme.onError
                        showQueueAction -> MaterialTheme.colorScheme.onTertiary
                        canSendMessage ->
                            if (isOverTokenLimit) MaterialTheme.colorScheme.onSecondary
                            else MaterialTheme.colorScheme.onPrimary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                val iconTint by animateColorAsState(
                    targetValue = targetIconTint,
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "classicActionTint",
                )

                // B10：Classic 风格生成期间带草稿时同样保留独立停止按钮，与排队按钮并列。
                if (showQueueAction) {
                    IconButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onCancelMessage()
                        },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.errorContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = localizedResources.getString(R.string.cancel),
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                IconButton(
                    onClick = {
                        when {
                            showCancelAction -> {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onCancelMessage()
                            }
                            showQueueAction -> {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val activeChatId = actualViewModel.currentChatId.value
                                val assembly = com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context)
                                val runner = assembly.externalTurnRunner
                                val activity = activeChatId?.let { runner.activityByChat.value[it] }
                                val hasBlocking = activity?.pendingApproval != null ||
                                    activity?.phase == com.kiyori.capability.engines.EngineRunPhase.UNCERTAIN
                                val liveSteerSupported = !activeChatId.isNullOrBlank() && runner.supportsLiveSteer(activeChatId)
                                val followUpAction = assembly.submitCoordinator.resolveInTurnAction(
                                    followUpMode = execution?.choice?.followUpMode ?: "queue",
                                    isExternalHosted = execution?.usesHostedRunner == true,
                                    isLiveRunning = !activeChatId.isNullOrBlank() && runner.isRunningLive(activeChatId),
                                    hasAttachments = attachments.isNotEmpty(),
                                    hasPendingInteractionOrUncertain = hasBlocking,
                                    supportsLiveSteer = liveSteerSupported,
                                )
                                when (followUpAction) {
                                    com.kiyori.platform.services.core.InTurnFollowUpAction.BLOCKED_WAIT_INTERACTION_OR_VERIFY -> {
                                        actualViewModel.showToast("请先处理当前请求或核对本轮状态")
                                    }
                                    com.kiyori.platform.services.core.InTurnFollowUpAction.STEER_CURRENT_TURN -> {
                                        val frozenChatId = activeChatId!!
                                        val frozenRawText = userMessage.text
                                        val expectedRunId = runner.activeRunId(frozenChatId)
                                        val snapshot = com.kiyori.platform.services.core.FrozenFollowUpDraft(
                                            chatId = frozenChatId,
                                            expectedRunId = expectedRunId,
                                            rawText = frozenRawText,
                                            hasAttachments = false,
                                            draftVersion = System.nanoTime(),
                                        )
                                        scope.launch {
                                            when (
                                                val res = assembly.submitCoordinator.submitSteer(
                                                    snapshot = snapshot,
                                                    dispatchSteer = { cid, txt, runId ->
                                                        runner.steerDetailed(cid, txt, runId)
                                                    },
                                                    draftStillMatches = {
                                                        actualViewModel.currentChatId.value == frozenChatId &&
                                                            actualViewModel.userMessage.value.text == frozenRawText
                                                    },
                                                )
                                            ) {
                                                is com.kiyori.platform.services.core.FollowUpSubmitResult.SteeredAndClearDraft -> {
                                                    onUserMessageChange(TextFieldValue(""))
                                                    actualViewModel.showToast("已补充本轮")
                                                }
                                                is com.kiyori.platform.services.core.FollowUpSubmitResult.SteeredKeepModifiedDraft -> {
                                                    actualViewModel.showToast("已补充本轮，新草稿已保留")
                                                }
                                                is com.kiyori.platform.services.core.FollowUpSubmitResult.SteerUnknownKeepDraft -> {
                                                    actualViewModel.showToast("未确认是否送达，已保留草稿，请勿重复发送")
                                                }
                                                is com.kiyori.platform.services.core.FollowUpSubmitResult.SteerRejectedKeepDraft -> {
                                                    actualViewModel.showToast(
                                                        com.kiyori.platform.services.core.ConversationSubmitCoordinator
                                                            .formatSteerRejectionMessage(res.reason)
                                                    )
                                                }
                                                is com.kiyori.platform.services.core.FollowUpSubmitResult.RouteToQueue -> {
                                                    onQueueMessage()
                                                }
                                                else -> Unit
                                            }
                                        }
                                    }
                                    com.kiyori.platform.services.core.InTurnFollowUpAction.QUEUE_FOR_NEXT_TURN -> {
                                        if (execution?.usesHostedRunner == true && attachments.isNotEmpty() && execution.choice.followUpMode == "steer") {
                                            actualViewModel.showToast("附件将在下一轮发送")
                                        } else if (execution?.usesHostedRunner == true && !liveSteerSupported && execution.choice.followUpMode == "steer") {
                                            actualViewModel.showToast("已加入发送队列，将在本轮结束后自动发送")
                                        }
                                        onQueueMessage()
                                    }
                                }
                                setShowAttachmentPanel(false)
                            }

                            canSendMessage -> {
                                if (isOverTokenLimit) {
                                    showTokenLimitDialog.value = true
                                } else {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSendMessage()
                                    // 发送消息后关闭附件面板
                                    setShowAttachmentPanel(
                                        false
                                    )
                                }
                            }

                            else -> {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                actualViewModel.onFloatingButtonClick(
                                    FloatingMode.FULLSCREEN,
                                    voicePermissionLauncher,
                                    colorScheme,
                                    typography
                                )
                            }
                        }
                    },
                    enabled = sendButtonEnabled,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(semanticActionBackground),
                        contentAlignment = Alignment.Center,
                    ) {
                        AnimatedContent(
                            targetState = actionKey,
                            transitionSpec = { KiyoriMotion.badgeContentTransform(reducedMotion) },
                            label = "classicActionIcon",
                        ) { key ->
                            Icon(
                                imageVector =
                                when (key) {
                                    0 -> Icons.Rounded.Stop
                                    1 -> Icons.AutoMirrored.Outlined.PlaylistAdd
                                    2 -> Icons.AutoMirrored.Outlined.Send
                                    else -> Icons.Outlined.Mic
                                },
                                contentDescription =
                                when (key) {
                                    0 -> localizedResources.getString(R.string.cancel)
                                    1 -> localizedResources.getString(R.string.chat_queue_add_message)
                                    2 -> localizedResources.getString(R.string.send)
                                    else -> localizedResources.getString(R.string.voice_input)
                                },
                                tint = iconTint,
                                modifier = Modifier.size(if (key == 3) 20.dp else 18.dp)
                            )
                        }
                    }
                }

            }



            // Token limit warning
            if (isOverTokenLimit && canSendMessage && !showQueueAction) {
                Text(
                    text =
                    localizedResources.getString(R.string.token_limit_exceeded_message, projectedTokens, maxTokens),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                    modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 4.dp)
                )
            }

            AttachmentSelectorPanel(
                visible = showAttachmentPanel,
                onAttachImage = { filePath ->
                    onAttachmentRequest(filePath)
                },
                onAttachFile = { filePath ->
                    onAttachmentRequest(filePath)
                },
                onAttachScreenContent = onAttachScreenContent,
                onAttachNotifications = onAttachNotifications,
                onAttachLocation = onAttachLocation,
                onAttachMemory = onAttachMemory,
                onAttachPackage = onAttachPackage,
                photoChatId = photoChatId,
                userQuery = userMessage.text,
                externalCameraCaptureRequestId = externalCameraCaptureRequestId,
                onExternalCameraCaptureHandled = onExternalQuickActionHandled,
                onDismiss = { setShowAttachmentPanel(false) }
            )

            if (showFullscreenInput.value) {
                FullscreenInputDialog(
                    value = userMessage,
                    onValueChange = onUserMessageChange,
                    onDismiss = { showFullscreenInput.value = false },
                    onConfirm = { showFullscreenInput.value = false }
                )
            }

        }
    }
}
