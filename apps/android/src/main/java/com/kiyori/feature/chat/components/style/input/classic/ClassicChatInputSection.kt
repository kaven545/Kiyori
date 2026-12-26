package com.kiyori.feature.chat.components.style.input.classic

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.chat.components.AttachmentSelectorPanel
import com.kiyori.feature.chat.components.ChatInputProgressPresentation
import com.kiyori.feature.chat.components.FullscreenInputDialog
import com.kiyori.feature.chat.components.resolveChatInputProgressPresentation
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerActionButton
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerAttachmentStrip
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerMetrics
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerPrimaryMode
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerPrimarySendButton
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerReplyBanner
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerSendOptionsMenu
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerStatusBanner
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerStopButton
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerSurface
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerTextFieldZone
import com.kiyori.feature.chat.components.style.input.common.PendingMessageQueuePanel
import com.kiyori.feature.chat.components.style.input.common.PendingQueueMessageItem
import com.kiyori.feature.chat.components.style.input.common.dispatchComposerInTurnFollowUp
import com.kiyori.feature.chat.components.style.input.common.handleChatEnterKey
import com.kiyori.feature.chat.components.style.input.common.rememberMentionVisualTransformation
import com.kiyori.feature.chat.components.style.input.common.resolveKiyoriComposerMaxLines
import com.kiyori.feature.chat.components.style.input.common.resolveKiyoriComposerPrimaryMode
import com.kiyori.feature.chat.components.style.input.common.shouldShowKiyoriComposerFullscreenButton
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import com.kiyori.feature.floating.FloatingMode
import com.kiyori.platform.util.ChatUtils
import com.kiyori.runtime.tools.ToolProgressBus
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.engines.LocalConversationExecution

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
    replyToMessage: ChatMessage? = null,
    onClearReply: (() -> Unit)? = null,
    isWorkspaceOpen: Boolean = false,
    pendingQueueMessages: List<PendingQueueMessageItem> = emptyList(),
    isPendingQueueExpanded: Boolean = true,
    onPendingQueueExpandedChange: (Boolean) -> Unit = {},
    onDeletePendingQueueMessage: (Long) -> Unit = {},
    onEditPendingQueueMessage: (Long) -> Unit = {},
    onUpdatePendingQueueMessage: ((Long, String) -> Unit)? = null,
    onSendPendingQueueMessage: (Long) -> Unit = {},
) {
    val showTokenLimitDialog = remember { mutableStateOf(false) }
    val showFullscreenInput = remember { mutableStateOf(false) }
    var showSendOptionsMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val execution = LocalConversationExecution.current
    val localizedResources = LocalResources.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val composerMaxLines = remember(imeVisible, density.fontScale) {
        resolveKiyoriComposerMaxLines(imeVisible = imeVisible, fontScale = density.fontScale)
    }
    var measuredLineCount by remember { mutableIntStateOf(1) }
    val showFullscreenButton = remember(userMessage.text, measuredLineCount) {
        shouldShowKiyoriComposerFullscreenButton(userMessage.text, measuredLineCount)
    }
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
            onDismissRequest = { showTokenLimitDialog.value = false },
            title = { Text(localizedResources.getString(R.string.token_limit_warning)) },
            text = { Text(localizedResources.getString(R.string.token_limit_warning_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showTokenLimitDialog.value = false
                        onSendMessage()
                    },
                ) { Text(localizedResources.getString(R.string.continue_send)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { showTokenLimitDialog.value = false },
                ) {
                    Text(localizedResources.getString(R.string.cancel))
                }
            },
        )
    }

    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val mist = kiyoriMistBackdropColors()
    val mentionTextStyle = TextStyle(
        fontSize = KiyoriComposerMetrics.InputFontSize,
        lineHeight = KiyoriComposerMetrics.InputLineHeight,
        color = MaterialTheme.colorScheme.onSurface,
    )
    val mentionVisualTransformation = rememberMentionVisualTransformation(mentionTextStyle)

    val toolProgressEvent by remember(photoChatId) {
        ToolProgressBus.progressForChat(photoChatId)
    }.collectAsState(initial = ToolProgressBus.getProgressForChat(photoChatId))

    val currentWindowSize by actualViewModel.currentWindowSize.collectAsState()
    val maxWindowSizeInK by actualViewModel.maxWindowSizeInK.collectAsState()
    val maxTokens = (maxWindowSizeInK * 1024).toLong().coerceAtLeast(0L)
    val userMessageTokens = remember(userMessage.text) { ChatUtils.estimateTokenCount(userMessage.text) }
    val projectedTokens = userMessageTokens.toLong() + currentWindowSize

    val isOverTokenLimit = if (maxTokens > 0) projectedTokens > maxTokens else false

    val hasDraftText = userMessage.text.isNotBlank()
    val canSendMessage = hasDraftText || attachments.isNotEmpty()
    val showQueueAction = isProcessing && canSendMessage
    val showCancelAction = isProcessing && !showQueueAction
    val primaryMode = resolveKiyoriComposerPrimaryMode(
        isProcessing = isProcessing,
        hasDraftOrAttachments = canSendMessage,
    )
    val sendButtonEnabled = true
    val tokenLimitWarningMessage =
        if (isOverTokenLimit && canSendMessage && !showQueueAction) {
            localizedResources.getString(R.string.token_limit_exceeded_message, projectedTokens, maxTokens)
        } else {
            null
        }

    val voicePermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            if (isGranted) {
                actualViewModel.launchFullscreenVoiceModeAfterMicPermissionGranted(colorScheme, typography)
            } else {
                actualViewModel.showToast(localizedResources.getString(R.string.microphone_permission_denied_toast))
            }
        }

    LaunchedEffect(externalVoiceRequestId) {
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

    val (showAttachmentPanel, setShowAttachmentPanel) =
        remember { mutableStateOf(externalAttachmentPanelState ?: false) }

    LaunchedEffect(externalAttachmentPanelState) {
        externalAttachmentPanelState?.let { setShowAttachmentPanel(it) }
    }

    LaunchedEffect(showAttachmentPanel) {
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

    val activePhoneAutomationSessions by PhoneAutomationCoordinator.sessions.collectAsState()
    val suppressDuplicateAutomationStatus =
        inputState is InputProcessingState.ExecutingTool &&
            (inputState.toolName == "screen_control_run" ||
                inputState.toolName == "automatic_ui_base:run_task" ||
                inputState.toolName == "run_ui_subagent") &&
            activePhoneAutomationSessions.values.any { it.isActive }

    val showProcessingStatus =
        showInputProcessingStatus &&
            !suppressDuplicateAutomationStatus &&
            inputState !is InputProcessingState.Idle &&
            inputState !is InputProcessingState.Completed &&
            inputState !is InputProcessingState.Error

    val progressPresentation =
        if (showProcessingStatus) {
            val (progressColor, baseMessage) = when (inputState) {
                is InputProcessingState.Connecting -> MaterialTheme.colorScheme.tertiary to inputState.message
                is InputProcessingState.ExecutingTool ->
                    MaterialTheme.colorScheme.secondary to localizedResources.getString(R.string.executing_tool, inputState.toolName)
                is InputProcessingState.ToolProgress -> MaterialTheme.colorScheme.secondary to inputState.message
                is InputProcessingState.Processing -> MaterialTheme.colorScheme.primary to inputState.message
                is InputProcessingState.ProcessingToolResult ->
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f) to
                        localizedResources.getString(R.string.processing_tool_result, inputState.toolName)
                is InputProcessingState.Summarizing -> MaterialTheme.colorScheme.tertiary to inputState.message
                is InputProcessingState.Receiving -> MaterialTheme.colorScheme.secondary to inputState.message
                else -> MaterialTheme.colorScheme.primary to ""
            }
            resolveChatInputProgressPresentation(
                inputState = inputState,
                toolProgressEvent = toolProgressEvent,
                baseColor = progressColor,
                baseMessage = baseMessage,
            )
        } else {
            ChatInputProgressPresentation(
                color = MaterialTheme.colorScheme.primary,
                message = "",
                determinateProgress = null,
            )
        }

    val queueContainerColor = when {
        chatInputTransparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
        hasBackgroundImage -> mist.chromeFill
        else -> mist.chromeFallbackFill
    }
    val queueItemColor = when {
        chatInputTransparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
        hasBackgroundImage -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
        else -> MaterialTheme.colorScheme.surface
    }

    Surface(color = Color.Transparent, modifier = modifier) {
        Column {
            KiyoriComposerReplyBanner(
                replyToMessage = replyToMessage,
                onClearReply = onClearReply,
            )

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
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )

            KiyoriComposerStatusBanner(
                showProcessingStatus = showProcessingStatus,
                processingMessage = progressPresentation.message,
                processingColor = progressPresentation.color,
                determinateProgress = progressPresentation.determinateProgress,
                showLinearProgress = true,
                tokenLimitWarningMessage = tokenLimitWarningMessage,
            )

            KiyoriComposerSurface(
                chatInputTransparent = chatInputTransparent,
                chatInputFloating = chatInputFloating,
                chatInputLiquidGlass = chatInputLiquidGlass,
                chatInputWaterGlass = chatInputWaterGlass,
                hasBackgroundImage = hasBackgroundImage,
            ) {
                // Zone 1: removable attachments + 15sp multiline input + dynamic fullscreen button
                KiyoriComposerAttachmentStrip(
                    attachments = attachments,
                    onRemoveAttachment = onRemoveAttachment,
                    onInsertAttachment = onInsertAttachment,
                )

                KiyoriComposerTextFieldZone(
                    value = userMessage,
                    onValueChange = onUserMessageChange,
                    placeholderText = if (isWorkspaceOpen) {
                        localizedResources.getString(R.string.input_question_with_workspace)
                    } else {
                        localizedResources.getString(R.string.input_question_hint)
                    },
                    enabled = !isProcessing || allowTextInputWhileProcessing,
                    maxLines = composerMaxLines,
                    enableEnterToSend = enableEnterToSend,
                    onEnterSubmit = ::handleEnterSendAction,
                    onPreviewKeyEvent = { keyEvent ->
                        handleChatEnterKey(
                            event = keyEvent,
                            enabled = enableEnterToSend,
                            isComposing = userMessage.composition != null,
                            onSubmit = ::handleEnterSendAction,
                        )
                    },
                    focusRequester = inputFocusRequester,
                    visualTransformation = mentionVisualTransformation,
                    // 输入框右上角常驻全屏展开图标
                    showFullscreenButton = showFullscreenButton,
                    onOpenFullscreen = { showFullscreenInput.value = true },
                    onTextLayout = { layoutResult -> measuredLineCount = layoutResult.lineCount },
                )

                Spacer(modifier = Modifier.height(4.dp))

                // Zone 2: 右侧保持与 Agent 模式一致的圆钮序列（添加、语音/发送）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Spacer(modifier = Modifier.weight(1f))

                    KiyoriComposerActionButton(
                        icon = Icons.Outlined.Add,
                        contentDescription = localizedResources.getString(R.string.add_attachment),
                        onClick = { setShowAttachmentPanel(!showAttachmentPanel) },
                        active = showAttachmentPanel,
                        rotationDegrees = if (showAttachmentPanel) 45f else 0f,
                        iconSize = 19.dp,
                        touchTargetSize = 44.dp,
                        testTag = "composer_attachment_button",
                    )

                    if (showQueueAction) {
                        KiyoriComposerStopButton(onStop = onCancelMessage)
                    }

                    Box {
                        KiyoriComposerPrimarySendButton(
                            mode = primaryMode,
                            isOverTokenLimit = isOverTokenLimit,
                            enabled = sendButtonEnabled,
                            showProcessingProgress = showProcessingStatus,
                            processingColor = progressPresentation.color,
                            determinateProgress = progressPresentation.determinateProgress,
                            onClick = {
                                when {
                                    showCancelAction -> onCancelMessage()
                                    showQueueAction -> {
                                        dispatchComposerInTurnFollowUp(
                                            context = context,
                                            scope = scope,
                                            activeChatId = actualViewModel.currentChatId.value,
                                            execution = execution,
                                            userMessageText = userMessage.text,
                                            attachments = attachments,
                                            currentChatIdProvider = { actualViewModel.currentChatId.value },
                                            currentMessageTextProvider = { actualViewModel.userMessage.value.text },
                                            onUserMessageChange = onUserMessageChange,
                                            onQueueMessage = onQueueMessage,
                                            onShowToast = actualViewModel::showToast,
                                        )
                                        setShowAttachmentPanel(false)
                                    }
                                    canSendMessage -> {
                                        if (isOverTokenLimit) {
                                            showTokenLimitDialog.value = true
                                        } else {
                                            onSendMessage()
                                            setShowAttachmentPanel(false)
                                        }
                                    }
                                    else -> {
                                        actualViewModel.onFloatingButtonClick(
                                            FloatingMode.FULLSCREEN,
                                            voicePermissionLauncher,
                                            colorScheme,
                                            typography,
                                        )
                                    }
                                }
                            },
                            onLongPressSendOptions = { showSendOptionsMenu = true },
                        )

                        KiyoriComposerSendOptionsMenu(
                            expanded = showSendOptionsMenu,
                            onDismiss = { showSendOptionsMenu = false },
                            hasText = hasDraftText,
                            onSendNow = {
                                if (isOverTokenLimit) {
                                    showTokenLimitDialog.value = true
                                } else {
                                    onSendMessage()
                                    setShowAttachmentPanel(false)
                                }
                            },
                            onQueueMessage = {
                                onQueueMessage()
                                setShowAttachmentPanel(false)
                            },
                            onOpenFullscreen = { showFullscreenInput.value = true },
                            onClearDraft = { onUserMessageChange(TextFieldValue("")) },
                        )
                    }
                }
            }

            AttachmentSelectorPanel(
                visible = showAttachmentPanel,
                onAttachImage = { filePath -> onAttachmentRequest(filePath) },
                onAttachFile = { filePath -> onAttachmentRequest(filePath) },
                onAttachScreenContent = onAttachScreenContent,
                onAttachNotifications = onAttachNotifications,
                onAttachLocation = onAttachLocation,
                onAttachMemory = onAttachMemory,
                onAttachPackage = onAttachPackage,
                photoChatId = photoChatId,
                userQuery = userMessage.text,
                externalCameraCaptureRequestId = externalCameraCaptureRequestId,
                onExternalCameraCaptureHandled = onExternalQuickActionHandled,
                onDismiss = { setShowAttachmentPanel(false) },
            )

            if (showFullscreenInput.value) {
                FullscreenInputDialog(
                    value = userMessage,
                    onValueChange = onUserMessageChange,
                    onDismiss = { showFullscreenInput.value = false },
                    onConfirm = { showFullscreenInput.value = false },
                )
            }
        }
    }
}
