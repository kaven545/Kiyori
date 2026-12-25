package com.kiyori.feature.chat.components.style.input.agent

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.engines.EngineTabs
import com.kiyori.ui.engines.LocalConversationExecution
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.TipsAndUpdates
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Whatshot
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.CharacterCardChatModelBindingMode
import com.ai.assistance.operit.data.model.CharacterCardMemoryProfileBindingMode
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.MemorySpace
import com.ai.assistance.operit.data.model.ModelConfigSummary
import com.ai.assistance.operit.data.model.getModelByIndex
import com.ai.assistance.operit.data.model.getModelList
import com.ai.assistance.operit.data.model.getValidModelIndex
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.data.preferences.FunctionConfigMapping
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.MemorySearchSettingsPreferences
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.MemoryAutoSaveCandidateRepository
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.isLiquidGlassSupported
import com.kiyori.design.theme.isWaterGlassSupported
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.liquidGlass
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.design.theme.waterGlass
import com.kiyori.feature.chat.components.AttachmentChip
import com.kiyori.feature.chat.components.AttachmentSelectorPopupPanel
import com.kiyori.feature.chat.components.FullscreenInputDialog
import com.kiyori.feature.chat.components.style.input.common.CharacterCardMemoryBindingSwitchConfirmDialog
import com.kiyori.feature.chat.components.style.input.common.CharacterCardModelBindingSwitchConfirmDialog
import com.kiyori.feature.chat.components.style.input.common.InputMenuToggleDefinition
import com.kiyori.feature.chat.components.style.input.common.InputMenuToggleHookParams
import com.kiyori.feature.chat.components.style.input.common.InputMenuTogglePluginRegistry
import com.kiyori.feature.chat.components.style.input.common.InputMenuToggleSlots
import com.kiyori.feature.chat.components.style.input.common.PendingMessageQueuePanel
import com.kiyori.feature.chat.components.style.input.common.PendingQueueMessageItem
import com.kiyori.feature.chat.components.style.input.common.ToolPromptManagerDialog
import com.kiyori.feature.chat.components.style.input.common.handleChatEnterKey
import com.kiyori.feature.chat.components.style.input.common.rememberMentionVisualTransformation
import com.kiyori.feature.chat.components.style.input.common.resolveThinkingTierOptions
import com.kiyori.feature.chat.components.style.input.common.thinkingQualityLabelRes
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import com.kiyori.feature.floating.FloatingMode
import com.kiyori.feature.permissions.PermissionLevel
import com.kiyori.platform.util.ChatUtils
import com.kiyori.runtime.api.chat.library.MemoryAutoSaveScheduler
import com.kiyori.runtime.tools.ToolProgressBus
import com.kiyori.ui.chat.resolveUiModelCapabilityProfile
import com.kiyori.ui.common.animations.SimpleAnimatedVisibility
import com.kiyori.ui.common.icons.MaterialIconNameResolver
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 对齐 dsh-Go `Composer.linesFor`：根据软键盘可见性与系统字号缩放动态计算输入最大行数，
 * 在键盘弹出或大字号下为对话流保留足够阅读空间，同时始终至少保留 2 行编辑视野。
 */
internal fun resolveComposerMaxLines(
    imeVisible: Boolean,
    fontScale: Float,
): Int {
    val safeFontScale = fontScale.coerceIn(0.75f, 3.0f)
    return if (imeVisible) {
        when {
            safeFontScale <= 1.05f -> 4
            safeFontScale <= 1.30f -> 3
            else -> 2
        }
    } else {
        when {
            safeFontScale <= 1.15f -> 6
            safeFontScale <= 1.45f -> 5
            safeFontScale <= 1.80f -> 4
            else -> 3
        }
    }
}

internal fun shouldShowComposerFullscreenButton(
    text: String,
    measuredLineCount: Int = 1,
): Boolean {
    if (text.isBlank()) return false
    return measuredLineCount > 1 || text.contains('\n') || text.length >= 48
}

@Composable
fun AgentChatInputSection(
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
    enableThinkingMode: Boolean = false,
    onToggleThinkingMode: () -> Unit = {},
    thinkingQualityLevel: Int = ApiPreferences.DEFAULT_THINKING_QUALITY_LEVEL,
    onThinkingQualityLevelChange: (Int) -> Unit = {},
    currentChatId: String?,
    featureStates: Map<String, Boolean> = emptyMap(),
    onToggleFeature: (String) -> Unit = {},
    inputMenuRuntime: String = "main",
    permissionLevel: PermissionLevel = PermissionLevel.ASK,
    onSetPermissionLevel: (PermissionLevel) -> Unit = {},
    enableMemoryAutoUpdate: Boolean = false,
    onToggleMemoryAutoUpdate: () -> Unit = {},
    isAutoReadEnabled: Boolean = false,
    onToggleAutoRead: () -> Unit = {},
    onToggleTools: () -> Unit = {},
    disableStreamOutput: Boolean = false,
    onToggleDisableStreamOutput: () -> Unit = {},
    disableUserPreferenceDescription: Boolean = false,
    onToggleDisableUserPreferenceDescription: () -> Unit = {},
    onNavigateToUserPreferences: () -> Unit = {},
    onNavigateToPackageManager: () -> Unit = {},
    toolPromptVisibility: Map<String, Boolean> = emptyMap(),
    onSaveToolPromptVisibilityMap: (Map<String, Boolean>) -> Unit = {},
    toolOrder: List<String> = emptyList(),
    onSaveToolOrder: (List<String>) -> Unit = {},
    onManualMemoryUpdate: () -> Unit = {},
    onNavigateToModelConfig: () -> Unit = {},
    characterCardBoundChatModelConfigId: String? = null,
    characterCardBoundChatModelIndex: Int = 0,
    characterCardBoundMemoryProfileId: String? = null,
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
    val showModelSelectorPopup = remember { mutableStateOf(false) }
    val showExtraSettingsPopup = remember { mutableStateOf(false) }
    var showCharacterCardBindingSwitchConfirm by remember { mutableStateOf(false) }
    var pendingCharacterCardModelSelection by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var showCharacterCardMemoryBindingSwitchConfirm by remember { mutableStateOf(false) }
    var pendingCharacterCardMemorySelection by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val localizedResources = LocalResources.current
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val composerMaxLines = remember(imeVisible, density.fontScale) {
        resolveComposerMaxLines(imeVisible = imeVisible, fontScale = density.fontScale)
    }
    val showFullscreenButton = remember(userMessage.text) {
        shouldShowComposerFullscreenButton(userMessage.text)
    }
    val uiTokens = rememberKiyoriUiTokens()
    val inputFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val characterCardManager = remember(context) { CharacterCardManager.getInstance(context) }
    val activePromptManager = remember(context) { ActivePromptManager.getInstance(context) }
    val functionalConfigManager = remember(context) { FunctionalConfigManager(context) }
    val modelConfigManager = remember(context) { ModelConfigManager(context) }
    val userPreferencesManager = remember(context) { UserPreferencesManager.getInstance(context) }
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
                    },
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
            },
        )
    }

    CharacterCardModelBindingSwitchConfirmDialog(
        visible = showCharacterCardBindingSwitchConfirm,
        onConfirm = {
            val selection = pendingCharacterCardModelSelection
            if (selection == null) {
                showCharacterCardBindingSwitchConfirm = false
                return@CharacterCardModelBindingSwitchConfirmDialog
            }
            scope.launch {
                val activePrompt = activePromptManager.getActivePrompt()
                val activeCard = when (activePrompt) {
                    is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCard(activePrompt.id)
                    is ActivePrompt.CharacterGroup -> null
                }
                if (activeCard != null) {
                    characterCardManager.updateCharacterCard(
                        activeCard.copy(
                            chatModelBindingMode = CharacterCardChatModelBindingMode.FIXED_CONFIG,
                            chatModelConfigId = selection.first,
                            chatModelIndex = selection.second.coerceAtLeast(0),
                        ),
                    )
                }
                showModelSelectorPopup.value = false
                showCharacterCardBindingSwitchConfirm = false
                pendingCharacterCardModelSelection = null
            }
        },
        onDismiss = {
            showCharacterCardBindingSwitchConfirm = false
            pendingCharacterCardModelSelection = null
        },
    )

    CharacterCardMemoryBindingSwitchConfirmDialog(
        visible = showCharacterCardMemoryBindingSwitchConfirm,
        onConfirm = {
            val profileId = pendingCharacterCardMemorySelection
            if (profileId.isNullOrBlank()) {
                showCharacterCardMemoryBindingSwitchConfirm = false
                return@CharacterCardMemoryBindingSwitchConfirmDialog
            }
            scope.launch {
                val activePrompt = activePromptManager.getActivePrompt()
                val activeCard = when (activePrompt) {
                    is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCard(activePrompt.id)
                    is ActivePrompt.CharacterGroup -> null
                }
                if (activeCard != null) {
                    characterCardManager.updateCharacterCard(
                        activeCard.copy(
                            memoryProfileBindingMode = CharacterCardMemoryProfileBindingMode.FIXED_PROFILE,
                            memoryProfileId = profileId,
                        ),
                    )
                    EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
                }
                showCharacterCardMemoryBindingSwitchConfirm = false
                pendingCharacterCardMemorySelection = null
            }
        },
        onDismiss = {
            showCharacterCardMemoryBindingSwitchConfirm = false
            pendingCharacterCardMemorySelection = null
        },
    )

    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val reducedMotion = rememberKiyoriReducedMotion()
    val inputTextStyle = typography.bodyMedium
    val mentionVisualTransformation = rememberMentionVisualTransformation(inputTextStyle)

    val toolProgressEvent by remember(photoChatId) {
        ToolProgressBus.progressForChat(photoChatId)
    }.collectAsState(initial = ToolProgressBus.getProgressForChat(photoChatId))
    val currentModelName by actualViewModel.modelName.collectAsState()
    val configMappingWithIndex by
        functionalConfigManager.functionConfigMappingWithIndexFlow.collectAsState(initial = emptyMap())
    val configSummaries by
            modelConfigManager.configSummariesFlow.collectAsState(initial = emptyList())
    val activeProfileId by userPreferencesManager.activeMemorySpaceIdFlow.collectAsState(initial = "default")
    var preferenceProfiles by remember { mutableStateOf<List<MemorySpace>>(emptyList()) }
    val execution = LocalConversationExecution.current
    val currentConfigMapping =
        configMappingWithIndex[FunctionType.CHAT]
            ?: FunctionConfigMapping(FunctionalConfigManager.DEFAULT_CONFIG_ID, 0)
    val isModelSelectionLockedByCharacterCard = !characterCardBoundChatModelConfigId.isNullOrBlank()
    val isMemorySelectionLockedByCharacterCard = !characterCardBoundMemoryProfileId.isNullOrBlank()
    val effectiveConfigMapping =
        if (isModelSelectionLockedByCharacterCard) {
            FunctionConfigMapping(
                characterCardBoundChatModelConfigId,
                characterCardBoundChatModelIndex.coerceAtLeast(0),
            )
        } else {
            execution?.mapping ?: currentConfigMapping
        }
    val effectiveProfileId =
        if (isMemorySelectionLockedByCharacterCard) {
            characterCardBoundMemoryProfileId
        } else {
            activeProfileId
        }

    LaunchedEffect(Unit) {
        val profileIds = userPreferencesManager.memorySpaceListFlow.first()
        preferenceProfiles =
            profileIds.map { profileId -> userPreferencesManager.getMemorySpaceFlow(profileId).first() }
    }

    val mappedModelName =
        configSummaries.find { it.id == effectiveConfigMapping.configId }?.let { config ->
            val validIndex = getValidModelIndex(config.modelName, effectiveConfigMapping.modelIndex)
            getModelByIndex(config.modelName, validIndex)
        }
    val displayModelName =
        if (isModelSelectionLockedByCharacterCard) {
            mappedModelName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.common_not_selected)
        } else {
            mappedModelName?.takeIf { it.isNotBlank() } ?: currentModelName
        }

    val currentWindowSize by actualViewModel.currentWindowSize.collectAsState()
    val maxWindowSizeInK by actualViewModel.maxWindowSizeInK.collectAsState()
    val baseContextLengthInK by actualViewModel.baseContextLengthInK.collectAsState()
    val maxContextLengthInK by actualViewModel.maxContextLengthInK.collectAsState()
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
    val sendButtonEnabled = true
    val tokenLimitWarning: @Composable () -> Unit = {
        if (isOverTokenLimit && canSendMessage && !showQueueAction) {
            Text(
                text =
                    localizedResources.getString(
                        R.string.token_limit_exceeded_message,
                        projectedTokens,
                        maxTokens,
                    ),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 4.dp),
            )
        }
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
    val onEnterToSendKeyEvent: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { keyEvent ->
        handleChatEnterKey(
            event = keyEvent,
            enabled = enableEnterToSend,
            isComposing = userMessage.composition != null,
            onSubmit = ::handleEnterSendAction,
        )
    }

    val isDarkTheme = MaterialTheme.colorScheme.onSurface.luminance() > 0.5f
    val mist = kiyoriMistBackdropColors()
    val darkModeInputColor =
        lerp(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.onSurface,
            0.08f,
        )

    val inputContainerColor =
        when {
            chatInputTransparent -> Color.Transparent
            hasBackgroundImage -> mist.chromeFill
            else -> mist.chromeFallbackFill
        }
    val popupContainerColor = kiyoriSurfaceColors().popup
    val queueContainerColor =
        when {
            chatInputTransparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
            else -> inputContainerColor
        }
    val queueItemColor =
        when {
            chatInputTransparent -> MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
            isDarkTheme -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
            else -> MaterialTheme.colorScheme.surface
        }
    val modelLabel = execution?.label ?: displayModelName.ifBlank {
        localizedResources.getString(R.string.model_config)
    }

    val onSelectModel: (String, Int) -> Unit = { selectedId, modelIndex ->
        if (isModelSelectionLockedByCharacterCard) {
            val currentModelIndex = configSummaries.find { it.id == effectiveConfigMapping.configId }?.let { config ->
                getValidModelIndex(config.modelName, effectiveConfigMapping.modelIndex)
            } ?: effectiveConfigMapping.modelIndex.coerceAtLeast(0)
            val isSameSelection =
                selectedId == effectiveConfigMapping.configId && modelIndex == currentModelIndex
            if (isSameSelection) {
                showModelSelectorPopup.value = false
            } else {
                pendingCharacterCardModelSelection = selectedId to modelIndex
                showModelSelectorPopup.value = false
                showCharacterCardBindingSwitchConfirm = true
            }
        } else if (execution != null) {
            val name = configSummaries.firstOrNull { it.id == selectedId }?.let { getModelByIndex(it.modelName, modelIndex) }
            if (name != null) execution.native(selectedId, modelIndex, name) { showModelSelectorPopup.value = false }
        } else {
            scope.launch {
                functionalConfigManager.setConfigForFunction(
                    FunctionType.CHAT,
                    selectedId,
                    modelIndex,
                )
                EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
                showModelSelectorPopup.value = false
            }
        }
    }

    val onModelSelectorClick = {
        showExtraSettingsPopup.value = false
        showModelSelectorPopup.value = !showModelSelectorPopup.value
    }

    val onSelectMemory: (String) -> Unit = { selectedId ->
        if (isMemorySelectionLockedByCharacterCard) {
            val isSameSelection = selectedId == effectiveProfileId
            if (!isSameSelection) {
                pendingCharacterCardMemorySelection = selectedId
                showCharacterCardMemoryBindingSwitchConfirm = true
            }
        } else {
            scope.launch {
                userPreferencesManager.setActiveMemorySpace(selectedId)
                EnhancedAIService.refreshServiceForFunction(context, FunctionType.CHAT)
                showExtraSettingsPopup.value = false
            }
        }
    }

    val activePhoneAutomationSessions by com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator.sessions.collectAsState()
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
            val (progressColor, baseMessage) =
                when (inputState) {
                    is InputProcessingState.Connecting -> MaterialTheme.colorScheme.tertiary to inputState.message
                    is InputProcessingState.ExecutingTool ->
                        MaterialTheme.colorScheme.secondary to
                            localizedResources.getString(R.string.executing_tool, inputState.toolName)
                    is InputProcessingState.ToolProgress -> MaterialTheme.colorScheme.secondary to inputState.message
                    is InputProcessingState.Processing -> MaterialTheme.colorScheme.primary to inputState.message
                    is InputProcessingState.ProcessingToolResult ->
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.8f) to
                            localizedResources.getString(R.string.processing_tool_result, inputState.toolName)
                    is InputProcessingState.Summarizing -> MaterialTheme.colorScheme.tertiary to inputState.message
                    is InputProcessingState.Receiving -> MaterialTheme.colorScheme.secondary to inputState.message
                    else -> MaterialTheme.colorScheme.primary to ""
                }
            com.kiyori.feature.chat.components.resolveChatInputProgressPresentation(
                inputState = inputState,
                toolProgressEvent = toolProgressEvent,
                baseColor = progressColor,
                baseMessage = baseMessage,
            )
        } else {
            com.kiyori.feature.chat.components.ChatInputProgressPresentation(
                color = MaterialTheme.colorScheme.primary,
                message = "",
                determinateProgress = null,
            )
        }
    val processingProgressColor = progressPresentation.color
    val processingMessage = progressPresentation.message
    val processingDeterminateProgress = progressPresentation.determinateProgress

    val floatingContainerModifier =
        if (chatInputFloating) {
            modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        } else {
            modifier
        }

    Surface(color = Color.Transparent, modifier = floatingContainerModifier) {
        Column {
            replyToMessage?.let { message ->
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    color = mist.pillFill,
                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                    shape = KiyoriUiShapes.control,
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp).fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(20.dp)
                                .clip(KiyoriUiShapes.pill)
                                .background(MaterialTheme.colorScheme.primary)
                        )

                        Spacer(modifier = Modifier.width(8.dp))

                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Reply,
                            contentDescription = localizedResources.getString(R.string.reply_message),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )

                        Spacer(modifier = Modifier.width(6.dp))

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
                            modifier = Modifier.weight(1f),
                        )

                        IconButton(onClick = { onClearReply?.invoke() }, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = localizedResources.getString(R.string.cancel_reply),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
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
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )

            SimpleAnimatedVisibility(
                visible = showProcessingStatus,
            ) {
                if (processingMessage.isNotBlank()) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = mist.pillFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(processingProgressColor)
                                )
                                Text(
                                    text = processingMessage,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (attachments.isNotEmpty()) {
                LazyRow(
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 0.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    items(attachments) { attachment ->
                        AttachmentChip(
                            attachmentInfo = attachment,
                            onRemove = { onRemoveAttachment(attachment.filePath) },
                            onInsert = { onInsertAttachment(attachment) },
                        )
                    }
                }
            }

            val inputCardShape =
                if (chatInputFloating) {
                    KiyoriUiShapes.dialog
                } else {
                    KiyoriUiShapes.sheet
                }
            val inputLiquidGlassEnabled =
                chatInputTransparent && chatInputLiquidGlass && !chatInputWaterGlass && isLiquidGlassSupported()
            val inputWaterGlassEnabled =
                chatInputTransparent && chatInputWaterGlass && isWaterGlassSupported()
            val inputLiquidGlassTint =
                if (isDarkTheme) {
                    darkModeInputColor
                } else {
                    MaterialTheme.colorScheme.surface
                }
            val inputContainerEffectModifier =
                if (isDarkTheme) {
                    Modifier.topEdgeHighlight(
                        shape = inputCardShape,
                        lineColor =
                            MaterialTheme.colorScheme.onSurface.copy(
                                alpha = if (chatInputFloating) 0.03f else 0.05f,
                            ),
                        glowColor =
                            MaterialTheme.colorScheme.onSurface.copy(
                                alpha = if (chatInputFloating) 0.008f else 0.015f,
                            ),
                        glowHeight = if (chatInputFloating) 1.dp else 2.dp,
                    )
                } else {
                    Modifier.outerDiffuseShadow(
                        shape = inputCardShape,
                        spread = if (chatInputFloating) 3.dp else 6.dp,
                    )
                }

            val inputCardContent: @Composable () -> Unit = {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    KiyoriOutlinedTextField(
                        value = userMessage,
                        onValueChange = onUserMessageChange,
                        visualTransformation = mentionVisualTransformation,
                        placeholder = {
                            Text(
                                if (isWorkspaceOpen) {
                                    localizedResources.getString(R.string.input_question_with_workspace)
                                } else {
                                    localizedResources.getString(R.string.input_question_hint)
                                },
                                style = inputTextStyle,
                            )
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .focusRequester(inputFocusRequester)
                                .onPreviewKeyEvent(onEnterToSendKeyEvent),
                        textStyle = inputTextStyle,
                        maxLines = composerMaxLines,
                        minLines = 1,
                        singleLine = false,
                        keyboardOptions =
                            KeyboardOptions(
                                imeAction = if (enableEnterToSend) ImeAction.Send else ImeAction.Default
                            ),
                        keyboardActions =
                            if (enableEnterToSend) {
                                KeyboardActions(onSend = { handleEnterSendAction() })
                            } else {
                                KeyboardActions()
                            },
                        colors =
                            OutlinedTextFieldDefaults.colors(
                                // Tool execution temporarily disables editing by default, but the
                                // existing draft must remain readable while the turn is running.
                                disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                disabledPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                disabledBorderColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                            ),
                        trailingIcon = if (showFullscreenButton) {
                            {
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
                        } else {
                            null
                        },
                        enabled = !isProcessing || allowTextInputWhileProcessing,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    val modelChipBg by animateColorAsState(
                        targetValue =
                            when {
                                showModelSelectorPopup.value -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                inputLiquidGlassEnabled || inputWaterGlassEnabled -> Color.Transparent
                                else -> mist.pillFill
                            },
                        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                        label = "agentModelChipBg",
                    )
                    val modelChipBorder by animateColorAsState(
                        targetValue =
                            when {
                                showModelSelectorPopup.value -> MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                enableThinkingMode -> MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)
                                else -> mist.pillHairline
                            },
                        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                        label = "agentModelChipBorder",
                    )
                    val modelChevronRotation by animateFloatAsState(
                        targetValue = if (showModelSelectorPopup.value) 180f else 0f,
                        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                        label = "agentModelChevronRotation",
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val thinkingModeDesc = stringResource(R.string.thinking_type_mode)
                            val modelChipInteraction = remember { MutableInteractionSource() }
                            Surface(
                                shape = KiyoriUiShapes.pill,
                                color = modelChipBg,
                                modifier =
                                    Modifier
                                        .widthIn(min = 0.dp, max = 220.dp)
                                        .heightIn(min = 40.dp)
                                        .kiyoriPressScale(modelChipInteraction)
                                        .border(
                                            width = KiyoriSurfaceTokens.outlineWidth,
                                            color = modelChipBorder,
                                            shape = KiyoriUiShapes.pill,
                                        )
                                        .clip(KiyoriUiShapes.pill)
                                        .clickable(
                                            interactionSource = modelChipInteraction,
                                            indication = androidx.compose.material3.ripple(),
                                            onClick = onModelSelectorClick,
                                        ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    // 运行时与思考状态图标：Codex / DSH 展示辨识度运行时图标，Kiyori 保留思考星芒/主题圆点。
                                    when {
                                        execution?.isCodex == true -> {
                                            Icon(
                                                imageVector = Icons.Outlined.Terminal,
                                                contentDescription = "Codex",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                        execution?.isDsh == true -> {
                                            Icon(
                                                imageVector = Icons.Outlined.Hub,
                                                contentDescription = "DSH",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                        execution?.isAntigravity == true -> {
                                            Icon(
                                                imageVector = Icons.Outlined.RocketLaunch,
                                                contentDescription = "Antigravity",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                        else -> {
                                            AnimatedContent(
                                                targetState = enableThinkingMode,
                                                label = "agentModelThinkingIndicator",
                                            ) { thinking ->
                                                if (thinking) {
                                                    Icon(
                                                        imageVector = Icons.Outlined.AutoAwesome,
                                                        contentDescription = thinkingModeDesc,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(14.dp),
                                                    )
                                                } else {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(6.dp)
                                                            .clip(CircleShape)
                                                            .background(MaterialTheme.colorScheme.primary)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = modelLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        color =
                                            if (showModelSelectorPopup.value) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Icon(
                                        imageVector = Icons.Outlined.KeyboardArrowDown,
                                        contentDescription = localizedResources.getString(R.string.select_model_config),
                                        tint =
                                            if (showModelSelectorPopup.value) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = modelChevronRotation },
                                    )
                                }
                            }
                        }

                        // 右下角三个工具按钮统一采用 40dp 圆形裁剪与 Outlined 图标家族，
                        // 静默态保持一致的清爽无底风格，仅在展开面板或发送/排队/取消时平滑过渡为高亮圆底。
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 6.dp),
                        ) {
                            val settingsBg by animateColorAsState(
                                targetValue =
                                    if (showExtraSettingsPopup.value) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                    } else {
                                        Color.Transparent
                                    },
                                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                label = "agentSettingsBg",
                            )
                            val settingsTint by animateColorAsState(
                                targetValue =
                                    if (showExtraSettingsPopup.value) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                label = "agentSettingsTint",
                            )
                            val codexBadgeColor = if (execution != null && execution.external) {
                                when (com.kiyori.capability.engines.CodexPermissionPreset.parse(execution.choice.permissionPreset)) {
                                    com.kiyori.capability.engines.CodexPermissionPreset.FULL_ACCESS -> MaterialTheme.colorScheme.error
                                    com.kiyori.capability.engines.CodexPermissionPreset.AUTO_REVIEW -> MaterialTheme.colorScheme.primary
                                    com.kiyori.capability.engines.CodexPermissionPreset.READ_ONLY -> MaterialTheme.colorScheme.tertiary
                                    com.kiyori.capability.engines.CodexPermissionPreset.ASK -> null
                                }
                            } else null
                            IconButton(
                                onClick = {
                                    showModelSelectorPopup.value = false
                                    showExtraSettingsPopup.value = !showExtraSettingsPopup.value
                                },
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(settingsBg),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Tune,
                                        contentDescription = localizedResources.getString(R.string.settings_options),
                                        tint = settingsTint,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    if (codexBadgeColor != null) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(top = 7.dp, end = 7.dp)
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(codexBadgeColor),
                                        )
                                    }
                                }
                            }

                            val attachmentBg by animateColorAsState(
                                targetValue =
                                    if (showAttachmentPanel) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                                    } else {
                                        Color.Transparent
                                    },
                                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                label = "agentAttachmentBg",
                            )
                            val attachmentTint by animateColorAsState(
                                targetValue =
                                    if (showAttachmentPanel) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                label = "agentAttachmentTint",
                            )
                            val attachmentRotation by animateFloatAsState(
                                targetValue = if (showAttachmentPanel) 45f else 0f,
                                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                label = "agentAttachmentRotation",
                            )
                            IconButton(
                                onClick = {
                                    showModelSelectorPopup.value = false
                                    showExtraSettingsPopup.value = false
                                    setShowAttachmentPanel(!showAttachmentPanel)
                                },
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
                                        modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = attachmentRotation },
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
                                        if (isOverTokenLimit) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    else -> Color.Transparent
                                }
                            val actionButtonBackground by animateColorAsState(
                                targetValue = targetActionBackground,
                                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                label = "agentActionBg",
                            )

                            val targetActionIconTint =
                                when {
                                    showCancelAction -> MaterialTheme.colorScheme.onError
                                    showQueueAction -> MaterialTheme.colorScheme.onTertiary
                                    canSendMessage ->
                                        if (isOverTokenLimit) {
                                            MaterialTheme.colorScheme.onSecondary
                                        } else {
                                            MaterialTheme.colorScheme.onPrimary
                                        }
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            val actionButtonIconTint by animateColorAsState(
                                targetValue = targetActionIconTint,
                                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                                label = "agentActionTint",
                            )

                            // B10：生成期间即使有草稿，也在排队按钮旁常驻独立停止按钮，无需清空草稿即可随时中断生成。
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
                                            val activeChatId = currentChatId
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
                                                setShowAttachmentPanel(false)
                                            }
                                        }
                                        else -> {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            actualViewModel.onFloatingButtonClick(
                                                FloatingMode.FULLSCREEN,
                                                voicePermissionLauncher,
                                                colorScheme,
                                                typography,
                                            )
                                        }
                                    }
                                },
                                enabled = sendButtonEnabled,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Box(
                                    modifier = Modifier.size(40.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (showProcessingStatus) {
                                        val determinate = processingDeterminateProgress
                                        if (determinate != null) {
                                            CircularProgressIndicator(
                                                progress = { determinate },
                                                modifier = Modifier.fillMaxSize(),
                                                color = processingProgressColor,
                                                trackColor = processingProgressColor.copy(alpha = 0.2f),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            CircularProgressIndicator(
                                                modifier = Modifier.fillMaxSize(),
                                                color = processingProgressColor,
                                                trackColor = processingProgressColor.copy(alpha = 0.2f),
                                                strokeWidth = 2.dp,
                                            )
                                        }
                                    }

                                    Box(
                                        modifier =
                                            Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(actionButtonBackground),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AnimatedContent(
                                            targetState = actionKey,
                                            transitionSpec = { KiyoriMotion.badgeContentTransform(reducedMotion) },
                                            label = "agentActionIcon",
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
                                            tint = actionButtonIconTint,
                                            modifier = Modifier.size(if (key == 3) 20.dp else 18.dp),
                                        )
                                    }
                                    }
                                }
                            }
                        }
                    }

                    tokenLimitWarning()
                }
            }

            if (chatInputTransparent) {
                // 透明模式：玻璃材质自带阴影与边缘高光，避免再叠加容器外阴影或顶部高光产生重影。
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = if (chatInputFloating) 2.dp else 4.dp)
                            .then(
                                if (inputLiquidGlassEnabled || inputWaterGlassEnabled) {
                                    Modifier
                                } else {
                                    inputContainerEffectModifier
                                }
                            )
                            .waterGlass(
                                enabled = inputWaterGlassEnabled,
                                shape = inputCardShape,
                                containerColor = inputLiquidGlassTint,
                                shadowElevation = if (chatInputFloating) 12.dp else 18.dp,
                                borderWidth = 0.7.dp,
                                overlayAlphaBoost = if (chatInputFloating) 0.04f else 0.08f,
                            )
                            .liquidGlass(
                                enabled = inputLiquidGlassEnabled,
                                shape = inputCardShape,
                                containerColor = inputLiquidGlassTint,
                                shadowElevation = if (chatInputFloating) 12.dp else 18.dp,
                                borderWidth = 0.42.dp,
                                blurRadius = if (chatInputFloating) 16.dp else 20.dp,
                                overlayAlphaBoost = if (chatInputFloating) 0.06f else 0.10f,
                            )
                            .clip(inputCardShape)
                            .background(
                                if (inputLiquidGlassEnabled || inputWaterGlassEnabled) {
                                    Color.Transparent
                                } else {
                                    inputContainerColor
                                }
                            ),
                ) {
                    inputCardContent()
                }
            } else {
                // 非透明模式：现代浮层容器 + 细描边，亮暗主题均清晰区分画布
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = if (chatInputFloating) 2.dp else 4.dp)
                            .then(inputContainerEffectModifier)
                            .clip(inputCardShape)
                            .background(inputContainerColor)
                            .border(
                                width = 0.85.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDarkTheme) 0.45f else 0.65f),
                                shape = inputCardShape,
                            ),
                ) {
                    inputCardContent()
                }
            }

            AgentModelSelectorDrawer(
                visible = showModelSelectorPopup.value,
                configSummaries = configSummaries,
                currentConfigMapping = effectiveConfigMapping,
                enableThinkingMode = enableThinkingMode,
                onToggleThinkingMode = onToggleThinkingMode,
                thinkingQualityLevel = thinkingQualityLevel,
                onThinkingQualityLevelChange = onThinkingQualityLevelChange,
                baseContextLengthInK = baseContextLengthInK,
                maxContextLengthInK = maxContextLengthInK,
                currentChatId = currentChatId,
                featureStates = featureStates,
                onToggleFeature = onToggleFeature,
                inputMenuRuntime = inputMenuRuntime,
                onSelectModel = onSelectModel,
                onManageModels = {
                    showModelSelectorPopup.value = false
                    onNavigateToModelConfig()
                },
                onDismiss = { showModelSelectorPopup.value = false },
            )

            if (execution != null && (execution.isCodex || execution.isAntigravity)) {
                com.kiyori.ui.engines.CodexPermissionDrawer(
                    visible = showExtraSettingsPopup.value,
                    execution = execution,
                    onDismiss = { showExtraSettingsPopup.value = false },
                )
            } else if (execution != null && execution.external) {
                // DSH Phase 1: host owns tool policy; no Codex permission drawer shown.
                showExtraSettingsPopup.value = false
            } else {
                AgentControlCenterDrawer(
                    visible = showExtraSettingsPopup.value,
                    preferenceProfiles = preferenceProfiles,
                    currentProfileId = effectiveProfileId,
                    onSelectMemory = onSelectMemory,
                    onManageMemory = {
                        showExtraSettingsPopup.value = false
                        onNavigateToUserPreferences()
                    },
                    enableMemoryAutoUpdate = enableMemoryAutoUpdate,
                    onToggleMemoryAutoUpdate = onToggleMemoryAutoUpdate,
                    currentChatId = currentChatId,
                    featureStates = featureStates,
                    onToggleFeature = onToggleFeature,
                    inputMenuRuntime = inputMenuRuntime,
                    isAutoReadEnabled = isAutoReadEnabled,
                    onToggleAutoRead = onToggleAutoRead,
                    permissionLevel = permissionLevel,
                    onSetPermissionLevel = onSetPermissionLevel,
                    enableTools = enableTools,
                    onToggleTools = onToggleTools,
                    disableStreamOutput = disableStreamOutput,
                    onToggleDisableStreamOutput = onToggleDisableStreamOutput,
                    disableUserPreferenceDescription = disableUserPreferenceDescription,
                    onToggleDisableUserPreferenceDescription = onToggleDisableUserPreferenceDescription,
                    toolPromptVisibility = toolPromptVisibility,
                    onSaveToolPromptVisibilityMap = onSaveToolPromptVisibilityMap,
                    toolOrder = toolOrder,
                    onSaveToolOrder = onSaveToolOrder,
                    onNavigateToPackageManager = onNavigateToPackageManager,
                    onManualMemoryUpdate = onManualMemoryUpdate,
                    onDismiss = { showExtraSettingsPopup.value = false },
                )
            }

            AttachmentSelectorPopupPanel(
                visible = showAttachmentPanel,
                onAttachImage = { filePath -> onAttachmentRequest(filePath) },
                onAttachFile = { filePath -> onAttachmentRequest(filePath) },
                onAttachScreenContent = onAttachScreenContent,
                onAttachNotifications = onAttachNotifications,
                onAttachLocation = onAttachLocation,
                onAttachMemory = onAttachMemory,
                onAttachPackage = onAttachPackage,
                photoChatId = photoChatId,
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

/**
 * 输入框左下角「模型与推理」现代底部抽屉：
 * 专注模型切换、推理模式与思考强度分段控制，不再混入与模型无关的插件或工具开关。
 */
@Composable
internal fun AgentModelSelectorDrawer(
    visible: Boolean,
    configSummaries: List<ModelConfigSummary>,
    currentConfigMapping: FunctionConfigMapping,
    enableThinkingMode: Boolean,
    onToggleThinkingMode: () -> Unit,
    thinkingQualityLevel: Int,
    onThinkingQualityLevelChange: (Int) -> Unit,
    baseContextLengthInK: Float,
    maxContextLengthInK: Float,
    currentChatId: String?,
    featureStates: Map<String, Boolean>,
    onToggleFeature: (String) -> Unit,
    inputMenuRuntime: String,
    onSelectModel: (String, Int) -> Unit,
    onManageModels: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return

    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val inputMenuToggles = InputMenuTogglePluginRegistry.changeVersion.collectAsState().value.let {
        InputMenuTogglePluginRegistry.createToggles(
            params = InputMenuToggleHookParams(
                context = context,
                chatId = currentChatId,
                featureStates = featureStates,
                onToggleFeature = onToggleFeature,
                runtime = inputMenuRuntime,
            )
        )
    }
    val inputMenuTogglesBySlot = inputMenuToggles.groupBy { InputMenuToggleSlots.normalize(it.slot) }
    val reasoningToggles =
        inputMenuTogglesBySlot[InputMenuToggleSlots.THINKING].orEmpty() +
            inputMenuTogglesBySlot[InputMenuToggleSlots.MODEL].orEmpty()

    val maxThinkingQualityLevel = ApiPreferences.MAX_THINKING_QUALITY_LEVEL
    val minThinkingQualityLevel = ApiPreferences.MIN_THINKING_QUALITY_LEVEL
    val currentConfig = configSummaries.find { it.id == currentConfigMapping.configId }
    val currentModelName = currentConfig?.let { config ->
        val validIndex = getValidModelIndex(config.modelName, currentConfigMapping.modelIndex)
        getModelByIndex(config.modelName, validIndex)
    }.orEmpty()
    val currentCapabilityProfile = remember(
        currentConfig?.apiProviderType,
        currentConfig?.apiProtocol,
        currentModelName,
        currentConfig?.apiEndpoint,
    ) {
        currentConfig?.let { cfg ->
            resolveUiModelCapabilityProfile(
                providerType = cfg.apiProviderType,
                apiProtocol = cfg.apiProtocol,
                modelName = currentModelName,
                apiEndpoint = cfg.apiEndpoint,
            )
        }
    }
    val thinkingTierOptions = remember(currentCapabilityProfile) {
        resolveThinkingTierOptions(currentCapabilityProfile)
    }
    val thinkingRequiredByModel =
        currentCapabilityProfile != null &&
            currentCapabilityProfile.supportsReasoning &&
            !currentCapabilityProfile.supportsDisabledThinking
    val nonReasoningModel =
        currentCapabilityProfile != null &&
            currentCapabilityProfile.reasoningWireFormat != com.kiyori.runtime.api.chat.llmprovider.ReasoningWireFormat.NONE &&
            !currentCapabilityProfile.supportsReasoning

    var searchQuery by remember { mutableStateOf("") }
    var expandedConfigId by remember(currentConfigMapping.configId) {
        mutableStateOf(currentConfigMapping.configId.takeIf { id ->
            val cfg = configSummaries.find { it.id == id }
            cfg != null && getModelList(cfg.modelName).size > 1
        })
    }
    var autoGlmWarning by remember { mutableStateOf<String?>(null) }

    val totalModelCount = remember(configSummaries) {
        configSummaries.sumOf { getModelList(it.modelName).size.coerceAtLeast(1) }
    }
    val trimmedQuery = searchQuery.trim()
    val filteredConfigs = remember(configSummaries, trimmedQuery) {
        if (trimmedQuery.isEmpty()) configSummaries
        else configSummaries.filter { cfg ->
            cfg.name.contains(trimmedQuery, ignoreCase = true) ||
                getModelList(cfg.modelName).any { it.contains(trimmedQuery, ignoreCase = true) }
        }
    }

    val controls = LocalConversationExecution.current
    var tabEngine by remember(controls?.chatId) { mutableStateOf(controls?.engineId ?: com.kiyori.capability.engines.EngineId.KIYORI) }
    val isActiveKiyoriStandard = controls == null || (controls.isKiyori && !controls.isBuiltInPlan)
    val kiyoriContextSummary = if (maxContextLengthInK > 0f) {
        "${formatContextK(baseContextLengthInK)}K / ${formatContextK(maxContextLengthInK)}K"
    } else null

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.ex_title),
            onClose = dismissDrawer,
            compact = true,
            showScrollHandle = true,
            headerAction = {
                com.kiyori.ui.components.KiyoriActiveRuntimeChip(
                    engineId = controls?.engineId ?: com.kiyori.capability.engines.EngineId.KIYORI,
                )
            },
        ) {
            if (controls != null) {
                EngineTabs(
                    execution = controls,
                    selectedEngine = tabEngine,
                    onSelectEngine = { tabEngine = it },
                    close = dismissDrawer,
                    kiyoriModelSummary = currentModelName.takeIf { it.isNotBlank() },
                    kiyoriContextSummary = kiyoriContextSummary,
                    onManageKiyoriModels = onManageModels,
                )
                if (tabEngine != com.kiyori.capability.engines.EngineId.KIYORI || controls.isQuarantined || controls.unknownEngine) {
                    return@KiyoriDrawerScaffold
                }
            }

            // 卡片 2：可用模型列表（跨运行时常驻可见；同运行时原地换模，异运行时自动新建对话保留原对话）
            com.kiyori.ui.engines.RuntimeSectionCard(
                title = stringResource(R.string.model),
                icon = Icons.Outlined.AutoAwesome,
                accentColor = com.kiyori.design.theme.KiyoriSemanticTone.BLUE.resolveColors().icon,
                badgeText = if (totalModelCount > 0) "$totalModelCount" else null,
            ) {
                if (totalModelCount >= 5) {
                    KiyoriSearchField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        placeholder = stringResource(R.string.input_drawer_model_search_hint),
                        leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Clear, stringResource(R.string.clear_search), modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (!autoGlmWarning.isNullOrBlank()) {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = autoGlmWarning.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }

                if (filteredConfigs.isEmpty()) {
                    Text(
                        text = stringResource(R.string.no_models_available),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        filteredConfigs.forEach { config ->
                            val isSelectedConfig = isActiveKiyoriStandard && config.id == currentConfigMapping.configId
                            val allModels = getModelList(config.modelName)
                            val matchingIndices = remember(allModels, trimmedQuery, config.name) {
                                if (trimmedQuery.isEmpty() || config.name.contains(trimmedQuery, ignoreCase = true)) {
                                    allModels.indices.toList()
                                } else {
                                    allModels.indices.filter { allModels[it].contains(trimmedQuery, ignoreCase = true) }
                                }
                            }
                            val hasMultipleModels = allModels.size > 1
                            val isExpanded = trimmedQuery.isNotEmpty() || expandedConfigId == config.id
                            val validSelectedIndex = getValidModelIndex(config.modelName, currentConfigMapping.modelIndex)

                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = if (isSelectedConfig) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = if (isSelectedConfig) 1.dp else 0.65.dp,
                                    color = if (isSelectedConfig) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                                    },
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .clickable {
                                                if (hasMultipleModels) {
                                                    expandedConfigId = if (expandedConfigId == config.id) null else config.id
                                                } else {
                                                    val singleName = allModels.firstOrNull().orEmpty()
                                                    if (singleName.contains("autoglm", ignoreCase = true)) {
                                                        autoGlmWarning = localizedResources.getString(R.string.chat_autoglm_warning)
                                                    } else {
                                                        autoGlmWarning = null
                                                        onSelectModel(config.id, 0)
                                                        dismissDrawer()
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = config.name,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = if (isSelectedConfig) FontWeight.SemiBold else FontWeight.Medium,
                                                color = if (isSelectedConfig) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (!hasMultipleModels && config.modelName.isNotBlank()) {
                                                Text(
                                                    text = config.modelName,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        if (hasMultipleModels) {
                                            Surface(
                                                shape = KiyoriUiShapes.pill,
                                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.chat_model_count, allModels.size),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                )
                                            }
                                            Icon(
                                                imageVector = if (isExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        } else if (isSelectedConfig) {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(19.dp),
                                            )
                                        }
                                    }

                                    if (hasMultipleModels && isExpanded) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            matchingIndices.forEach { index ->
                                                val modelName = allModels[index]
                                                val isModelSelected = isSelectedConfig && validSelectedIndex == index
                                                Surface(
                                                    onClick = {
                                                        if (modelName.contains("autoglm", ignoreCase = true)) {
                                                            autoGlmWarning = localizedResources.getString(R.string.chat_autoglm_warning)
                                                        } else {
                                                            autoGlmWarning = null
                                                            onSelectModel(config.id, index)
                                                            dismissDrawer()
                                                        }
                                                    },
                                                    shape = KiyoriUiShapes.small,
                                                    color = if (isModelSelected) {
                                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
                                                    } else {
                                                        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f)
                                                    },
                                                    border = if (isModelSelected) {
                                                        BorderStroke(0.9.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                                    } else {
                                                        null
                                                    },
                                                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(7.dp)
                                                                .clip(CircleShape)
                                                                .background(
                                                                    if (isModelSelected) MaterialTheme.colorScheme.primary
                                                                    else MaterialTheme.colorScheme.outlineVariant
                                                                )
                                                        )
                                                        Text(
                                                            text = modelName,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = if (isModelSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                            color = if (isModelSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                        if (isModelSelected) {
                                                            Icon(
                                                                imageVector = Icons.Outlined.Check,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(18.dp),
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
                    }
                }
            }

            // 卡片 3：深度思考与推理强度（与 Codex / Antigravity 的推理参数卡统一规范）
            com.kiyori.ui.engines.RuntimeSectionCard(
                title = stringResource(R.string.input_drawer_reasoning_section),
                icon = Icons.Outlined.Psychology,
                accentColor = com.kiyori.design.theme.KiyoriSemanticTone.BLUE.resolveColors().icon,
            ) {
                if (nonReasoningModel) {
                    Text(
                        text = stringResource(R.string.thinking_mode_not_supported),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                } else {
                    val effectiveThinkingEnabled = thinkingRequiredByModel || enableThinkingMode
                    DrawerSwitchRow(
                        title = stringResource(R.string.thinking_mode),
                        subtitle = if (thinkingRequiredByModel) {
                            stringResource(R.string.settings_gpt_required_reasoning)
                        } else {
                            stringResource(R.string.input_drawer_reasoning_subtitle)
                        },
                        checked = effectiveThinkingEnabled,
                        enabled = !thinkingRequiredByModel,
                        scopeBadge = if (thinkingRequiredByModel) {
                            stringResource(R.string.thinking_mode_required_badge)
                        } else {
                            null
                        },
                        onCheckedChange = {
                            if (!thinkingRequiredByModel) {
                                onToggleThinkingMode()
                            }
                        },
                    )
                    if (effectiveThinkingEnabled && thinkingTierOptions.isNotEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.thinking_quality),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val selectedLevel = thinkingQualityLevel.coerceIn(minThinkingQualityLevel, maxThinkingQualityLevel)
                            val activeEffort = currentCapabilityProfile
                                ?.takeIf { it.supportsReasoning }
                                ?.reasoningEffortForQualityLevel(selectedLevel)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                thinkingTierOptions.forEach { option ->
                                    val selected = if (activeEffort != null) {
                                        option.effort == activeEffort
                                    } else {
                                        option.canonicalLevel == selectedLevel
                                    }
                                    Surface(
                                        onClick = { onThinkingQualityLevelChange(option.canonicalLevel) },
                                        shape = KiyoriUiShapes.small,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surface
                                        },
                                        border = BorderStroke(
                                            width = if (selected) 1.dp else 0.75.dp,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                                            },
                                        ),
                                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                                        ) {
                                            Text(
                                                text = stringResource(option.labelRes),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                reasoningToggles.forEach { toggle ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    DrawerPluginToggleRow(toggle = toggle)
                }
            }
        }
    }
}

/**
 * 输入框右下角第 1 个「对话控制」现代底部抽屉：
 * 彻底消除二级手风琴折叠、问号气泡与双重否定文案，按「模式与扩展 / 工具与授权 / 记忆与偏好 / 输出体验」四区清晰呈现。
 */
@Composable
internal fun AgentControlCenterDrawer(
    visible: Boolean,
    preferenceProfiles: List<MemorySpace>,
    currentProfileId: String,
    onSelectMemory: (String) -> Unit,
    onManageMemory: () -> Unit,
    enableMemoryAutoUpdate: Boolean,
    onToggleMemoryAutoUpdate: () -> Unit,
    currentChatId: String?,
    featureStates: Map<String, Boolean>,
    onToggleFeature: (String) -> Unit,
    inputMenuRuntime: String,
    isAutoReadEnabled: Boolean,
    onToggleAutoRead: () -> Unit,
    permissionLevel: PermissionLevel,
    onSetPermissionLevel: (PermissionLevel) -> Unit,
    enableTools: Boolean,
    onToggleTools: () -> Unit,
    disableStreamOutput: Boolean,
    onToggleDisableStreamOutput: () -> Unit,
    disableUserPreferenceDescription: Boolean,
    onToggleDisableUserPreferenceDescription: () -> Unit,
    toolPromptVisibility: Map<String, Boolean>,
    onSaveToolPromptVisibilityMap: (Map<String, Boolean>) -> Unit,
    toolOrder: List<String> = emptyList(),
    onSaveToolOrder: (List<String>) -> Unit = {},
    onNavigateToPackageManager: () -> Unit,
    onManualMemoryUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return

    var showToolPromptManagerDialog by remember { mutableStateOf(false) }
    var memoryAutoSaveDetail by remember(currentProfileId) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val localizedResources = LocalResources.current

    LaunchedEffect(visible, currentProfileId, enableMemoryAutoUpdate) {
        if (!visible) return@LaunchedEffect
        val pendingCount =
            runCatching {
                MemoryAutoSaveCandidateRepository(context, currentProfileId).countPendingAndFailedCandidates()
            }.getOrDefault(0)
        val minutesUntilNext =
            MemoryAutoSaveScheduler.getInstance()?.getMinutesUntilNextRun(currentProfileId)
                ?: MemorySearchSettingsPreferences(context, currentProfileId).loadAutoSaveIntervalMinutes().toLong()
        memoryAutoSaveDetail =
            localizedResources.getString(
                R.string.memory_auto_update_runtime_status,
                pendingCount,
                minutesUntilNext,
            )
    }

    val inputMenuToggles = InputMenuTogglePluginRegistry.changeVersion.collectAsState().value.let {
        InputMenuTogglePluginRegistry.createToggles(
            params = InputMenuToggleHookParams(
                context = context,
                chatId = currentChatId,
                featureStates = featureStates,
                onToggleFeature = onToggleFeature,
                runtime = inputMenuRuntime,
            )
        )
    }
    val inputMenuTogglesBySlot = inputMenuToggles.groupBy { InputMenuToggleSlots.normalize(it.slot) }
    val modeAndPluginToggles = buildList {
        addAll(inputMenuTogglesBySlot[InputMenuToggleSlots.GENERAL].orEmpty())
        addAll(inputMenuTogglesBySlot[InputMenuToggleSlots.DEFAULT].orEmpty())
        addAll(inputMenuTogglesBySlot[InputMenuToggleSlots.TOOLS].orEmpty())
    }.distinctBy { it.id }
    val memorySlotToggles = inputMenuTogglesBySlot[InputMenuToggleSlots.MEMORY].orEmpty()

    if (!showToolPromptManagerDialog) {
        KiyoriModalBottomDrawer(
            onDismissRequest = onDismiss,
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = stringResource(R.string.input_drawer_controls_title),
                onClose = dismissDrawer,
                compact = true,
                showScrollHandle = true,
            ) {
                // 分区 1：模式与扩展（原生计划模式、深度搜索及其他插件开关）
                DrawerSectionCard(
                    title = stringResource(R.string.input_drawer_modes_plugins_section),
                    icon = Icons.Outlined.Extension,
                    trailing = {
                        TextButton(
                            onClick = {
                                dismissDrawer()
                                onNavigateToPackageManager()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 28.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.input_drawer_manage_extensions),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    },
                ) {
                    if (modeAndPluginToggles.isEmpty()) {
                        Text(
                            text = stringResource(R.string.no_plugins_available),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        modeAndPluginToggles.forEachIndexed { index, toggle ->
                            if (index > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            }
                            DrawerPluginToggleRow(
                                toggle = toggle,
                                scopeBadge = if (toggle.id == "plan_mode") {
                                    stringResource(R.string.input_drawer_scope_current_chat)
                                } else null,
                            )
                        }
                    }
                }

                // 分区 2：工具与授权（三段直观选择器 + 内置工具管理入口）
                val effectiveLevel = if (!enableTools) PermissionLevel.FORBID else permissionLevel
                val levelDesc = when (effectiveLevel) {
                    PermissionLevel.FORBID -> stringResource(R.string.input_drawer_tools_forbid_desc)
                    PermissionLevel.ASK -> stringResource(R.string.input_drawer_tools_ask_desc)
                    PermissionLevel.ALLOW -> stringResource(R.string.input_drawer_tools_allow_desc)
                }
                DrawerSectionCard(
                    title = stringResource(R.string.input_drawer_tools_section),
                    icon = Icons.Outlined.Build,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val options = listOf(
                            Triple(PermissionLevel.FORBID, Icons.Outlined.Block, stringResource(R.string.input_drawer_tools_forbid)),
                            Triple(PermissionLevel.ASK, Icons.Outlined.Security, stringResource(R.string.input_drawer_tools_ask)),
                            Triple(PermissionLevel.ALLOW, Icons.Outlined.Whatshot, stringResource(R.string.input_drawer_tools_allow)),
                        )
                        options.forEach { (level, icon, label) ->
                            val selected = effectiveLevel == level
                            Surface(
                                onClick = {
                                    if (!enableTools && level != PermissionLevel.FORBID) onToggleTools()
                                    if (enableTools && level == PermissionLevel.FORBID) onToggleTools()
                                    if (permissionLevel != level) onSetPermissionLevel(level)
                                },
                                shape = KiyoriUiShapes.control,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    width = if (selected) 1.dp else 0.75.dp,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                    },
                                ),
                                modifier = Modifier.weight(1f).heightIn(min = 40.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = levelDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.small)
                            .clickable { showToolPromptManagerDialog = true }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.input_drawer_manage_builtin_tools),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // 分区 3：记忆与偏好（空间横向胶囊 + 正向文案开关 + 一键整理）
                DrawerSectionCard(
                    title = stringResource(R.string.input_drawer_memory_section),
                    icon = Icons.Outlined.Hub,
                    trailing = {
                        TextButton(
                            onClick = {
                                dismissDrawer()
                                onManageMemory()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.heightIn(min = 28.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.manage_config),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    },
                ) {
                    if (preferenceProfiles.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(preferenceProfiles, key = { it.id }) { space ->
                                val selected = space.id == currentProfileId
                                Surface(
                                    onClick = { onSelectMemory(space.id) },
                                    shape = KiyoriUiShapes.pill,
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        width = if (selected) 1.dp else 0.75.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                    ),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Outlined.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                        Text(
                                            text = space.name,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    }

                    DrawerSwitchRow(
                        title = stringResource(R.string.memory_auto_update),
                        subtitle = memoryAutoSaveDetail ?: stringResource(R.string.memory_desc),
                        checked = enableMemoryAutoUpdate,
                        onCheckedChange = { onToggleMemoryAutoUpdate() },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    DrawerSwitchRow(
                        title = stringResource(R.string.input_drawer_inject_preference_title),
                        subtitle = stringResource(R.string.input_drawer_inject_preference_desc),
                        checked = !disableUserPreferenceDescription,
                        onCheckedChange = { onToggleDisableUserPreferenceDescription() },
                    )
                    memorySlotToggles.forEach { toggle ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        DrawerPluginToggleRow(toggle = toggle)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KiyoriUiShapes.small)
                            .clickable {
                                dismissDrawer()
                                onManualMemoryUpdate()
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Save,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.manual_memory_update),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.manual_memory_update_desc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // 分区 4：输出体验（正向文案：流式输出 + 自动朗读）
                DrawerSectionCard(
                    title = stringResource(R.string.input_drawer_output_section),
                    icon = Icons.AutoMirrored.Outlined.VolumeUp,
                ) {
                    DrawerSwitchRow(
                        title = stringResource(R.string.input_drawer_streaming_title),
                        subtitle = stringResource(R.string.input_drawer_streaming_desc),
                        checked = !disableStreamOutput,
                        onCheckedChange = { onToggleDisableStreamOutput() },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    DrawerSwitchRow(
                        title = stringResource(R.string.auto_read_message),
                        subtitle = stringResource(R.string.auto_read_desc),
                        checked = isAutoReadEnabled,
                        onCheckedChange = { onToggleAutoRead() },
                    )
                }
            }
        }
    }

    ToolPromptManagerDialog(
        visible = showToolPromptManagerDialog,
        toolPromptVisibility = toolPromptVisibility,
        toolOrder = toolOrder,
        onSaveToolPromptVisibilityMap = onSaveToolPromptVisibilityMap,
        onSaveToolOrder = onSaveToolOrder,
        onDismissRequest = { showToolPromptManagerDialog = false },
        onManagePackagesClick = {
            showToolPromptManagerDialog = false
            onDismiss()
            onNavigateToPackageManager()
        },
    )
}

@Composable
private fun DrawerSectionCard(
    title: String,
    icon: ImageVector,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    com.kiyori.ui.components.settings.KiyoriSettingsGroupCard(
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun DrawerSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean = true,
    scopeBadge: String? = null,
    icon: ImageVector? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(KiyoriUiShapes.small)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!scopeBadge.isNullOrBlank()) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = scopeBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        com.kiyori.ui.components.KiyoriSwitch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )
    }
}

@Composable
private fun DrawerPluginToggleRow(
    toggle: InputMenuToggleDefinition,
    scopeBadge: String? = null,
) {
    val resolvedIcon = remember(toggle.icon) {
        MaterialIconNameResolver.resolveOutlinedOrDefault(toggle.icon, Icons.Outlined.TipsAndUpdates)
    }
    val resolvedTitle =
        toggle.title?.takeIf { it.isNotBlank() }
            ?: toggle.titleRes.takeIf { it != 0 }?.let { stringResource(it) }
            ?: toggle.id
    val resolvedDescription =
        toggle.description?.takeIf { it.isNotBlank() }
            ?: toggle.descriptionRes.takeIf { it != 0 }?.let { stringResource(it) }
    DrawerSwitchRow(
        title = resolvedTitle,
        subtitle = resolvedDescription,
        checked = toggle.isChecked,
        enabled = toggle.isEnabled,
        scopeBadge = scopeBadge,
        icon = resolvedIcon,
        onCheckedChange = { toggle.onToggle() },
    )
}

private fun formatContextK(value: Float): String {
    return if (value % 1f == 0f) {
        value.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}
