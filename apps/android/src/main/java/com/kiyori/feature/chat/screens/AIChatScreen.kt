package com.kiyori.feature.chat.screens

import android.content.ClipboardManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CodeOff
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.kiyori.ui.engines.LocalConversationExecution
import com.kiyori.ui.engines.rememberConversationExecution
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.CharacterCardChatModelBindingMode
import com.ai.assistance.operit.data.model.CharacterCardMemoryProfileBindingMode
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.app.ai.AiHomeQuickAction
import com.kiyori.app.ai.PendingAiHomeActionHandler
import com.kiyori.app.ai.PendingChatDraftHandler
import com.kiyori.app.ai.SharedFileHandler
import com.kiyori.app.ai.components.LocalKiyoriAiHostSystemBackEnabled
import com.kiyori.app.ai.components.LocalSetScreenSoftInputMode
import com.kiyori.app.ai.components.LocalSetUseScreenImePadding
import com.kiyori.app.ai.navigation.LocalOpenBrowser
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.preferences.WaifuPreferences
import com.kiyori.data.repository.ChatGroupScope
import com.kiyori.data.repository.matchesBinding
import com.kiyori.design.theme.AppBackgroundLayer
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.LocalWaterGlassState
import com.kiyori.design.theme.getTextColorForBackground
import com.kiyori.design.theme.isLiquidGlassSupported
import com.kiyori.design.theme.isWaterGlassSupported
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.design.theme.resolveColors
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.github.fletchmckee.liquid.liquefiable
import io.github.fletchmckee.liquid.rememberLiquidState
import com.kiyori.feature.chat.components.*
import com.kiyori.feature.chat.components.AndroidExportDialog
import com.kiyori.feature.chat.components.CharacterSelectorPanel
import com.kiyori.feature.chat.components.CharacterSelectorTarget
import com.kiyori.feature.chat.components.ChatHistorySelectorPanel
import com.kiyori.feature.chat.components.ChatScreenContent
import com.kiyori.feature.chat.components.ChatStyle
import com.kiyori.feature.chat.components.ChatToastHost
import com.kiyori.feature.chat.components.ExportCompleteDialog
import com.kiyori.feature.chat.components.ExportPlatformDialog
import com.kiyori.feature.chat.components.ExportProgressDialog
import com.kiyori.feature.chat.components.MemoryFolderSelectionDialog
import com.kiyori.feature.chat.components.SharedIncomingContentHandler
import com.kiyori.feature.chat.components.WindowsExportDialog
import com.kiyori.feature.chat.components.exportAndroidApp
import com.kiyori.feature.chat.components.exportWindowsApp
import com.kiyori.feature.chat.components.extractLongClipboardPaste
import com.kiyori.feature.chat.components.style.bubble.BubbleImageStyleConfig
import com.kiyori.feature.chat.components.style.input.agent.AgentChatInputSection
import com.kiyori.feature.chat.components.style.input.classic.ClassicChatInputSection
import com.kiyori.feature.chat.components.style.input.classic.ClassicChatSettingsBar
import com.kiyori.feature.chat.components.style.input.common.ChatInputEvents
import com.kiyori.feature.chat.components.style.input.common.ChatInputHookContext
import com.kiyori.feature.chat.components.style.input.common.ChatInputHookRegistry
import com.kiyori.feature.chat.components.style.input.common.ChatInputSubmitActions
import com.kiyori.feature.chat.components.style.input.common.PendingQueueMessageItem
import com.kiyori.feature.chat.components.style.input.common.launchPendingQueueSubmission
import com.kiyori.feature.chat.details.ConversationDetailsScreen
import com.kiyori.feature.chat.viewmodel.ChatHistoryDisplayMode
import com.kiyori.feature.chat.viewmodel.ChatViewModel
import com.kiyori.feature.chat.viewmodel.PendingMessageQueueState
import com.kiyori.feature.chat.webview.MentionSuggestionPanel
import com.kiyori.feature.chat.webview.computer.ComputerScreen
import com.kiyori.feature.chat.webview.workspace.WorkspaceScreen
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.extensions.plugins.chatview.ChatViewEvent
import com.kiyori.runtime.extensions.plugins.chatview.ChatViewHookParams
import com.kiyori.runtime.extensions.plugins.chatview.ChatViewHookPluginRegistry
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.common.rememberLocal
import com.kiyori.ui.components.CustomScaffold
import com.kiyori.ui.components.ErrorDialog
import com.kiyori.ui.components.KiyoriActionRole
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriToolbarAction
import com.kiyori.ui.components.LocalIsCurrentScreen
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/** AI 主栈与项目入口共享同一个宿主 ViewModel。 */
@Composable
internal fun mainChatViewModel(): ChatViewModel {
    val context = LocalContext.current.applicationContext
    return viewModel { ChatViewModel(context = context, savedStateHandle = createSavedStateHandle()) }
}

@RequiresApi(Build.VERSION_CODES.O)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
@Preview(showBackground = true)
fun AIChatScreen(
        padding: PaddingValues = PaddingValues(),
        viewModel: ChatViewModel? = null,
        isFloatingMode: Boolean = false,
        onLoading: (Boolean) -> Unit = {},
        onError: (String) -> Unit = {},
        hasBackgroundImage: Boolean = false,
        onNavigateToSettings: () -> Unit = {},
        onNavigateToUserPreferences: () -> Unit = {},
        onNavigateToModelConfig: () -> Unit = {},
        onNavigateToModelPrompts: () -> Unit = {},
        onNavigateToPackageManager: () -> Unit = {},
        onGestureConsumed: (Boolean) -> Unit = {}
) {
    // 同一聊天宿主覆盖输入面板及其在外层挂载的角色、记忆等弹窗，避免分支重新回到灰色。
    // 同时将执行轨迹详情抽屉宿主提升到 AIChatScreen 稳定层，避免流转静态或滚动回收重建 Dialog。
    val traceDrawerHostState = com.kiyori.feature.chat.components.part.rememberChatTraceDrawerHostState()
    CompositionLocalProvider(
        com.kiyori.design.theme.LocalKiyoriPopupContainerColor provides MaterialTheme.colorScheme.background,
    ) {
        com.kiyori.feature.chat.components.part.ChatTraceDrawerHostProvider(state = traceDrawerHostState) {
            AIChatScreenContent(
                padding = padding,
                viewModel = viewModel,
                isFloatingMode = isFloatingMode,
                onLoading = onLoading,
                onError = onError,
                hasBackgroundImage = hasBackgroundImage,
                onNavigateToSettings = onNavigateToSettings,
                onNavigateToUserPreferences = onNavigateToUserPreferences,
                onNavigateToModelConfig = onNavigateToModelConfig,
                onNavigateToModelPrompts = onNavigateToModelPrompts,
                onNavigateToPackageManager = onNavigateToPackageManager,
                onGestureConsumed = onGestureConsumed,
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.O)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AIChatScreenContent(
    padding: PaddingValues,
    viewModel: ChatViewModel?,
    isFloatingMode: Boolean,
    onLoading: (Boolean) -> Unit,
    onError: (String) -> Unit,
    hasBackgroundImage: Boolean,
    onNavigateToSettings: () -> Unit,
    onNavigateToUserPreferences: () -> Unit,
    onNavigateToModelConfig: () -> Unit,
    onNavigateToModelPrompts: () -> Unit,
    onNavigateToPackageManager: () -> Unit,
    onGestureConsumed: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val density = LocalDensity.current
    val colorScheme = MaterialTheme.colorScheme
    val uiTokens = rememberKiyoriUiTokens()
    val isCurrentScreen = LocalIsCurrentScreen.current
    val aiHostSystemBackEnabled = LocalKiyoriAiHostSystemBackEnabled.current
    val screenFocusManager = LocalFocusManager.current
    val screenKeyboardController = LocalSoftwareKeyboardController.current
    val actualViewModel = viewModel ?: mainChatViewModel()
    val stableTraceHost = com.kiyori.feature.chat.components.part.LocalChatTraceDrawerHost.current
    val observedCurrentChatIdForTrace by actualViewModel.currentChatId.collectAsState()
    LaunchedEffect(observedCurrentChatIdForTrace) {
        stableTraceHost?.closeIfChatChanged(observedCurrentChatIdForTrace)
    }

    val chatOpenRequest = com.kiyori.integration.ai.navigation.LocalChatOpenRequest.current
    val consumeChatOpenRequest = com.kiyori.integration.ai.navigation.LocalConsumeChatOpenRequest.current
    LaunchedEffect(chatOpenRequest?.requestId) {
        chatOpenRequest?.let { request ->
            if (!actualViewModel.switchChatAwait(request.chatId)) {
                onError(localizedResources.getString(R.string.chat_selection_failed))
            }
            consumeChatOpenRequest(request.requestId)
        }
    }

    // 设置权限系统的颜色方案
    val permissionTypography = MaterialTheme.typography
    LaunchedEffect(colorScheme, permissionTypography) {
        actualViewModel.setPermissionSystemColorScheme(colorScheme, permissionTypography)
    }

    // Monitor shared files from external apps
    val sharedFiles by SharedFileHandler.sharedFiles.collectAsState()
    val sharedFileText by SharedFileHandler.sharedFileText.collectAsState()
    val sharedText by SharedFileHandler.sharedText.collectAsState()

    // 添加麦克风权限请求启动器
    val requestMicrophonePermissionLauncher =
            rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
            ) { isGranted ->
                if (isGranted) {
                    // This launcher is now used inside the ViewModel's permission check flow
                    // It's kept here because it's tied to the composable lifecycle.
                    // The actual logic is now triggered from within the ViewModel after the check.
                } else {
                    // 权限被拒绝
                    actualViewModel.showToast(
                        localizedResources.getString(R.string.microphone_permission_denied)
                    )
                }
            }

    // Get background image state
    val preferencesManager = remember { UserPreferencesManager.getInstance(context) }
    val displayPreferencesManager = remember { DisplayPreferencesManager.getInstance(context) }
    val useBackgroundImage by preferencesManager.useBackgroundImage.collectAsState(initial = false)
    val backgroundImageUri by preferencesManager.backgroundImageUri.collectAsState(initial = null)
    val backgroundImageOpacity by
        preferencesManager.backgroundImageOpacity.collectAsState(initial = 0.3f)
    val backgroundMediaType by
        preferencesManager.backgroundMediaType.collectAsState(
            initial = UserPreferencesManager.MEDIA_TYPE_IMAGE,
        )
    val videoBackgroundMuted by
        preferencesManager.videoBackgroundMuted.collectAsState(initial = true)
    val videoBackgroundLoop by
        preferencesManager.videoBackgroundLoop.collectAsState(initial = true)
    val useBackgroundBlur by
        preferencesManager.useBackgroundBlur.collectAsState(initial = false)
    val backgroundBlurRadius by
        preferencesManager.backgroundBlurRadius.collectAsState(initial = 10f)
    val chatHeaderTransparent by preferencesManager.chatHeaderTransparent.collectAsState(initial = false)
    val chatInputTransparent by preferencesManager.chatInputTransparent.collectAsState(initial = false)
    val chatInputFloating by preferencesManager.chatInputFloating.collectAsState(initial = false)
    val chatInputLiquidGlassRaw by
        preferencesManager.chatInputLiquidGlass.collectAsState(initial = false)
    val chatInputWaterGlass by
        preferencesManager.chatInputWaterGlass.collectAsState(initial = false)
    val chatInputLiquidGlass = chatInputLiquidGlassRaw && !chatInputWaterGlass
    val chatHeaderHistoryIconColor by preferencesManager.chatHeaderHistoryIconColor.collectAsState(
            initial = null
    )
    val chatHeaderPipIconColor by preferencesManager.chatHeaderPipIconColor.collectAsState(initial = null)
    val chatHeaderOverlayMode by preferencesManager.chatHeaderOverlayMode.collectAsState(initial = false)
    val showInputProcessingStatus by preferencesManager.showInputProcessingStatus.collectAsState(initial = true)
    val enableEnterToSend by displayPreferencesManager.enableEnterToSend.collectAsState(initial = false)
    val showChatFloatingDotsAnimation by
        preferencesManager.showChatFloatingDotsAnimation.collectAsState(initial = true)
    val hasBackgroundImageFromPrefs = useBackgroundImage && backgroundImageUri != null
    val effectiveHasBackgroundImage = hasBackgroundImage || hasBackgroundImageFromPrefs
    val isDarkTheme = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)

    // Collect chat style from preferences
    val chatStyleSetting by preferencesManager.chatStyle.collectAsState(initial = UserPreferencesManager.CHAT_STYLE_CURSOR)
    val chatStyle = remember(chatStyleSetting) {
        when (chatStyleSetting) {
            UserPreferencesManager.CHAT_STYLE_BUBBLE -> ChatStyle.BUBBLE
            else -> ChatStyle.CURSOR
        }
    }
    val inputStyle by
        preferencesManager.inputStyle.collectAsState(
            initial = UserPreferencesManager.INPUT_STYLE_AGENT,
        )
    val cursorUserBubbleFollowTheme by
        preferencesManager.cursorUserBubbleFollowTheme.collectAsState(initial = true)
    val cursorUserBubbleLiquidGlassRaw by
        preferencesManager.cursorUserBubbleLiquidGlass.collectAsState(initial = false)
    val cursorUserBubbleWaterGlass by
        preferencesManager.cursorUserBubbleWaterGlass.collectAsState(initial = false)
    val cursorUserBubbleLiquidGlass = cursorUserBubbleLiquidGlassRaw && !cursorUserBubbleWaterGlass
    val bubbleUserBubbleLiquidGlassRaw by
        preferencesManager.bubbleUserBubbleLiquidGlass.collectAsState(initial = false)
    val bubbleUserBubbleWaterGlass by
        preferencesManager.bubbleUserBubbleWaterGlass.collectAsState(initial = false)
    val bubbleUserBubbleLiquidGlass =
        bubbleUserBubbleLiquidGlassRaw && !bubbleUserBubbleWaterGlass
    val bubbleAiBubbleLiquidGlassRaw by
        preferencesManager.bubbleAiBubbleLiquidGlass.collectAsState(initial = false)
    val bubbleAiBubbleWaterGlass by
        preferencesManager.bubbleAiBubbleWaterGlass.collectAsState(initial = false)
    val bubbleAiBubbleLiquidGlass =
        bubbleAiBubbleLiquidGlassRaw && !bubbleAiBubbleWaterGlass
    val cursorUserBubbleColorValue by
        preferencesManager.cursorUserBubbleColor.collectAsState(initial = null)
    val bubbleUserBubbleColorValue by
        preferencesManager.bubbleUserBubbleColor.collectAsState(initial = null)
    val bubbleAiBubbleColorValue by
        preferencesManager.bubbleAiBubbleColor.collectAsState(initial = null)
    val bubbleUserTextColorValue by
        preferencesManager.bubbleUserTextColor.collectAsState(initial = null)
    val bubbleAiTextColorValue by
        preferencesManager.bubbleAiTextColor.collectAsState(initial = null)
    val bubbleUserShowBubble by
        preferencesManager.bubbleUserShowBubble.collectAsState(initial = true)
    val bubbleAiShowBubble by
        preferencesManager.bubbleAiShowBubble.collectAsState(initial = true)
    val bubbleUserUseImage by
        preferencesManager.bubbleUserUseImage.collectAsState(initial = false)
    val bubbleAiUseImage by
        preferencesManager.bubbleAiUseImage.collectAsState(initial = false)
    val bubbleUserImageUri by preferencesManager.bubbleUserImageUri.collectAsState(initial = null)
    val bubbleAiImageUri by preferencesManager.bubbleAiImageUri.collectAsState(initial = null)
    val bubbleUserImageCropLeft by
        preferencesManager.bubbleUserImageCropLeft.collectAsState(initial = 0f)
    val bubbleUserImageCropTop by
        preferencesManager.bubbleUserImageCropTop.collectAsState(initial = 0f)
    val bubbleUserImageCropRight by
        preferencesManager.bubbleUserImageCropRight.collectAsState(initial = 0f)
    val bubbleUserImageCropBottom by
        preferencesManager.bubbleUserImageCropBottom.collectAsState(initial = 0f)
    val bubbleUserImageRepeatStart by
        preferencesManager.bubbleUserImageRepeatStart.collectAsState(initial = 0.35f)
    val bubbleUserImageRepeatEnd by
        preferencesManager.bubbleUserImageRepeatEnd.collectAsState(initial = 0.65f)
    val bubbleUserImageRepeatYStart by
        preferencesManager.bubbleUserImageRepeatYStart.collectAsState(initial = 0.35f)
    val bubbleUserImageRepeatYEnd by
        preferencesManager.bubbleUserImageRepeatYEnd.collectAsState(initial = 0.65f)
    val bubbleUserImageScale by
        preferencesManager.bubbleUserImageScale.collectAsState(initial = 1f)
    val bubbleAiImageCropLeft by
        preferencesManager.bubbleAiImageCropLeft.collectAsState(initial = 0f)
    val bubbleAiImageCropTop by
        preferencesManager.bubbleAiImageCropTop.collectAsState(initial = 0f)
    val bubbleAiImageCropRight by
        preferencesManager.bubbleAiImageCropRight.collectAsState(initial = 0f)
    val bubbleAiImageCropBottom by
        preferencesManager.bubbleAiImageCropBottom.collectAsState(initial = 0f)
    val bubbleAiImageRepeatStart by
        preferencesManager.bubbleAiImageRepeatStart.collectAsState(initial = 0.35f)
    val bubbleAiImageRepeatEnd by
        preferencesManager.bubbleAiImageRepeatEnd.collectAsState(initial = 0.65f)
    val bubbleAiImageRepeatYStart by
        preferencesManager.bubbleAiImageRepeatYStart.collectAsState(initial = 0.35f)
    val bubbleAiImageRepeatYEnd by
        preferencesManager.bubbleAiImageRepeatYEnd.collectAsState(initial = 0.65f)
    val bubbleAiImageScale by
        preferencesManager.bubbleAiImageScale.collectAsState(initial = 1f)
    val bubbleImageRenderMode by
        preferencesManager.bubbleImageRenderMode.collectAsState(
            initial = UserPreferencesManager.BUBBLE_IMAGE_RENDER_MODE_TILED_NINE_SLICE,
        )
    val bubbleUserRoundedCornersEnabled by
        preferencesManager.bubbleUserRoundedCornersEnabled.collectAsState(initial = true)
    val bubbleAiRoundedCornersEnabled by
        preferencesManager.bubbleAiRoundedCornersEnabled.collectAsState(initial = true)
    val bubbleUserContentPaddingLeft by
        preferencesManager.bubbleUserContentPaddingLeft.collectAsState(initial = 12f)
    val bubbleUserContentPaddingRight by
        preferencesManager.bubbleUserContentPaddingRight.collectAsState(initial = 12f)
    val bubbleAiContentPaddingLeft by
        preferencesManager.bubbleAiContentPaddingLeft.collectAsState(initial = 12f)
    val bubbleAiContentPaddingRight by
        preferencesManager.bubbleAiContentPaddingRight.collectAsState(initial = 12f)
    // Collect chat area horizontal padding from preferences
    val chatAreaHorizontalPadding by preferencesManager.chatAreaHorizontalPadding.collectAsState(initial = 16f)

    // 添加编辑按钮和编辑状态
    val editingMessageIndex = remember { mutableStateOf<Int?>(null) }
    val editingMessageContent = remember { mutableStateOf("") }

    // Collect state from ViewModel
    val modelName by actualViewModel.modelName.collectAsState()
    val chatHistory by actualViewModel.chatHistory.collectAsState()
    // 仅对当前会话显示处理中状态（影响“停止/发送”按钮）
    val isLoading by actualViewModel.currentChatIsLoading.collectAsState()
    val errorMessage by actualViewModel.errorMessage.collectAsState()
    // 按会话隔离的输入处理状态（用于进度条文案）
    val inputProcessingState by actualViewModel.currentChatInputProcessingState.collectAsState()

    val featureStates by actualViewModel.featureToggles.collectAsState()
    val enableThinkingMode by actualViewModel.enableThinkingMode.collectAsState() // 收集思考模式状态
    val thinkingQualityLevel by actualViewModel.thinkingQualityLevel.collectAsState()
    val enableMemoryAutoUpdate by actualViewModel.enableMemoryAutoUpdate.collectAsState()
    val enableTools by actualViewModel.enableTools.collectAsState()
    val toolPromptVisibility by actualViewModel.toolPromptVisibility.collectAsState()
    val toolPromptOrder by actualViewModel.toolPromptOrder.collectAsState()
    val disableStreamOutput by actualViewModel.disableStreamOutput.collectAsState()
    val disableUserPreferenceDescription by
            actualViewModel.disableUserPreferenceDescription.collectAsState()
    val summaryTokenThreshold by actualViewModel.summaryTokenThreshold.collectAsState()
    val isAutoReadEnabled by actualViewModel.isAutoReadEnabled.collectAsState()
    val showChatHistorySelector by actualViewModel.showChatHistorySelector.collectAsState()
    val chatHistories by actualViewModel.chatHistories.collectAsState()
    val currentChatId by actualViewModel.currentChatId.collectAsState()
    val hasNewerDisplayHistory by actualViewModel.hasNewerDisplayHistory.collectAsState()
    val isLoadingDisplayWindow by actualViewModel.isLoadingDisplayWindow.collectAsState()
    val popupMessage by actualViewModel.popupMessage.collectAsState()
    val chatViewRuntime = if (isFloatingMode) "floating" else "main"
    val chatViewId = rememberSaveable { UUID.randomUUID().toString() }
    val currentChatView = remember(chatHistories, currentChatId) {
        chatHistories.find { it.id == currentChatId }
    }
    val latestChatViewParams by rememberUpdatedState(
        ChatViewHookParams(
            context = context,
            viewId = chatViewId,
            chatId = currentChatId,
            workspacePath = currentChatView?.workspace,
            workspaceEnv = currentChatView?.workspaceEnv,
            runtime = chatViewRuntime,
            title = currentChatView?.title
        )
    )
    var hasDispatchedChatViewOpen by remember(chatViewId) { mutableStateOf(false) }
    LaunchedEffect(
        chatViewId,
        currentChatId,
        currentChatView?.workspace,
        currentChatView?.workspaceEnv,
        currentChatView?.title,
        chatViewRuntime
    ) {
        val event =
            if (hasDispatchedChatViewOpen) {
                ChatViewEvent.VIEW_UPDATED
            } else {
                hasDispatchedChatViewOpen = true
                ChatViewEvent.VIEW_OPENED
            }
        ChatViewHookPluginRegistry.dispatchAsync(event, latestChatViewParams)
    }
    DisposableEffect(chatViewId) {
        onDispose {
            ChatViewHookPluginRegistry.dispatchAsync(
                ChatViewEvent.VIEW_CLOSED,
                latestChatViewParams
            )
        }
    }
    // 收集滚动事件
    val scrollToBottomEvent = actualViewModel.scrollToBottomEvent
    // 从ViewModel收集新的状态
    val isWorkspaceOpen by actualViewModel.isWorkspaceOpen.collectAsState()
    val isWorkspacePreparing by actualViewModel.isWorkspacePreparing.collectAsState()

    // 添加模型建议对话框状态
    var showModelSuggestionDialog by remember { mutableStateOf(false) }
    
    // 添加记忆文件夹选择对话框状态
    var showMemoryFolderDialog by remember { mutableStateOf(false) }

    // 当模型名称加载后，检查是否为建议更换的模型
    LaunchedEffect(modelName) {
        if (modelName.isNotBlank() && modelName.contains("deepseek-r1-0528-qwen3-8b:free", ignoreCase = true)) {
            showModelSuggestionDialog = true
        }
    }

    // 模型建议对话框
    if (showModelSuggestionDialog) {
        KiyoriAlertDialog(
            onDismissRequest = { showModelSuggestionDialog = false },
            title = { Text(stringResource(R.string.model_suggestion_title)) },
            text = { Text(stringResource(R.string.model_suggestion_message)) },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        showModelSuggestionDialog = false
                        // 如果用户已输入token，直接保存配置
                        actualViewModel.updateApiKey("")
                        actualViewModel.updateApiEndpoint(ApiPreferences.DEFAULT_API_ENDPOINT)
                        actualViewModel.updateModelName(ApiPreferences.DEFAULT_MODEL_NAME)
                        actualViewModel.updateApiProviderType(ApiProviderType.DEEPSEEK)
                        actualViewModel.saveApiSettings()

                    }) {
                        Text(stringResource(R.string.change_model))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showModelSuggestionDialog = false }) {
                    Text(stringResource(R.string.ignore))
                }
            },
        )
    }

    SharedIncomingContentHandler(
        sharedFiles = sharedFiles,
        sharedFileText = sharedFileText,
        sharedText = sharedText,
        chatHistories = chatHistories,
        currentChatId = currentChatId,
        onHandleSharedFiles = actualViewModel::handleSharedFiles,
        onHandleSharedText = actualViewModel::handleSharedText,
        onClearSharedFiles = SharedFileHandler::clearSharedFiles,
        onClearSharedText = SharedFileHandler::clearSharedText
    )

    val pendingChatDraftRequest by PendingChatDraftHandler.pendingRequest.collectAsState()
    LaunchedEffect(pendingChatDraftRequest?.requestId, isCurrentScreen) {
        if (!isCurrentScreen) return@LaunchedEffect
        val request = pendingChatDraftRequest ?: return@LaunchedEffect
        if (request.text.isBlank()) {
            PendingChatDraftHandler.clearPendingDraftIfMatches(request.requestId)
            return@LaunchedEffect
        }
        // CHAT-11：交由 ViewModel 拿到真实新建 ID 后定向写入草稿并 compare-and-clear 原请求。
        actualViewModel.createNewChatWithDraft(request)
    }

    // 添加WebView刷新相关状态
    val webViewRefreshCounter by actualViewModel.webViewRefreshCounter.collectAsState()

    // Floating window mode state
    val isFloatingMode by actualViewModel.isFloatingMode.collectAsState()
    val canDrawOverlays = remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    // UI state
    val scrollState = rememberScrollState()
    val historyListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val characterGroupCardManager = remember { CharacterGroupCardManager.getInstance(context) }
    val activePromptManager = remember { ActivePromptManager.getInstance(context) }
    val activePrompt by activePromptManager.activePromptFlow.collectAsState(
        initial = ActivePrompt.CharacterCard(CharacterCardManager.DEFAULT_CHARACTER_CARD_ID)
    )
    val activeCharacterCard by remember(activePrompt) {
        when (val prompt = activePrompt) {
            is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCardFlow(prompt.id)
            is ActivePrompt.CharacterGroup -> flowOf(null)
        }
    }.collectAsState(initial = null)
    val activeCharacterGroup by remember(activePrompt) {
        when (val prompt = activePrompt) {
            is ActivePrompt.CharacterGroup -> characterGroupCardManager.getCharacterGroupCardFlow(prompt.id)
            is ActivePrompt.CharacterCard -> flowOf(null)
        }
    }.collectAsState(initial = null)
    var historyDisplayMode by rememberLocal(
        "chat_history_display_mode",
        ChatHistoryDisplayMode.BY_FOLDER
    )
    var autoSwitchCharacterCard by rememberLocal(
        "chat_history_auto_switch_character_card",
        false
    )
    var autoSwitchChatOnCharacterSelect by rememberLocal(
        "chat_history_auto_switch_chat_on_character_select",
        false
    )
    val displayedChatHistories = remember(
        chatHistories,
        activePrompt,
        activeCharacterCard,
        activeCharacterGroup,
        historyDisplayMode
    ) {
        val primaryChatHistories = chatHistories.filterNot { it.isSubagent }
        when (historyDisplayMode) {
            ChatHistoryDisplayMode.CURRENT_CHARACTER_ONLY -> {
                when (activePrompt) {
                    is ActivePrompt.CharacterGroup -> {
                        val group = activeCharacterGroup ?: return@remember emptyList()
                        primaryChatHistories.filter { history ->
                            ChatGroupScope.Group(group.id).matchesBinding(history.characterCardName, history.characterGroupId)
                        }
                    }
                    is ActivePrompt.CharacterCard -> {
                        val activeCard = activeCharacterCard ?: return@remember emptyList()
                        primaryChatHistories.filter { history ->
                            ChatGroupScope.Card(activeCard.name, activeCard.isDefault)
                                .matchesBinding(history.characterCardName, history.characterGroupId)
                        }
                    }
                }
            }
            else -> primaryChatHistories
        }
    }
    LaunchedEffect(autoSwitchCharacterCard) {
        actualViewModel.setAutoSwitchCharacterCard(autoSwitchCharacterCard)
    }
    LaunchedEffect(autoSwitchChatOnCharacterSelect) {
        actualViewModel.setAutoSwitchChatOnCharacterSelect(autoSwitchChatOnCharacterSelect)
    }
    LaunchedEffect(
        activePrompt,
        activeCharacterCard,
        activeCharacterGroup,
        displayedChatHistories,
        currentChatId,
        chatHistories,
        historyDisplayMode
    ) {
        if (historyDisplayMode != ChatHistoryDisplayMode.CURRENT_CHARACTER_ONLY) {
            return@LaunchedEffect
        }
        val hasActiveTarget = when (activePrompt) {
            is ActivePrompt.CharacterGroup -> activeCharacterGroup != null
            is ActivePrompt.CharacterCard -> activeCharacterCard != null
        }
        if (!hasActiveTarget || displayedChatHistories.isEmpty()) {
            return@LaunchedEffect
        }
        val currentId = currentChatId ?: ""
        if (currentId.isBlank()) {
            actualViewModel.switchChat(displayedChatHistories.first().id)
        }
    }
    val characterCardBoundChatModelConfigId =
        activeCharacterCard
            ?.takeIf {
                activePrompt is ActivePrompt.CharacterCard &&
                    CharacterCardChatModelBindingMode.normalize(it.chatModelBindingMode) ==
                    CharacterCardChatModelBindingMode.FIXED_CONFIG &&
                    !it.chatModelConfigId.isNullOrBlank()
            }
            ?.chatModelConfigId
    val characterCardBoundChatModelIndex =
        activeCharacterCard?.chatModelIndex?.coerceAtLeast(0) ?: 0
    val characterCardBoundMemoryProfileId =
        activeCharacterCard
            ?.takeIf {
                activePrompt is ActivePrompt.CharacterCard &&
                    CharacterCardMemoryProfileBindingMode.normalize(it.memoryProfileBindingMode) ==
                    CharacterCardMemoryProfileBindingMode.FIXED_PROFILE &&
                    !it.memoryProfileId.isNullOrBlank()
            }
            ?.memoryProfileId
    


    val defaultUserMessageColor = MaterialTheme.colorScheme.primaryContainer
    val defaultAiMessageColor = MaterialTheme.colorScheme.surface
    val cursorCustomUserMessageColor = cursorUserBubbleColorValue?.let(::Color)
    val bubbleCustomUserMessageColor = bubbleUserBubbleColorValue?.let(::Color)
    val bubbleCustomAiMessageColor = bubbleAiBubbleColorValue?.let(::Color)
    val bubbleCustomUserTextColor = bubbleUserTextColorValue?.let(::Color)
    val bubbleCustomAiTextColor = bubbleAiTextColorValue?.let(::Color)

    val userMessageColor =
        when (chatStyle) {
            ChatStyle.CURSOR -> {
                if (cursorUserBubbleFollowTheme) {
                    defaultUserMessageColor
                } else {
                    cursorCustomUserMessageColor ?: defaultUserMessageColor
                }
            }

            ChatStyle.BUBBLE -> bubbleCustomUserMessageColor ?: defaultUserMessageColor
        }
    val aiMessageColor =
        when (chatStyle) {
            ChatStyle.BUBBLE -> bubbleCustomAiMessageColor ?: defaultAiMessageColor
            ChatStyle.CURSOR -> defaultAiMessageColor
        }
    val userTextColor =
        when {
            !bubbleUserShowBubble && chatStyle == ChatStyle.BUBBLE && bubbleCustomUserTextColor != null ->
                bubbleCustomUserTextColor
            !bubbleUserShowBubble ->
                MaterialTheme.colorScheme.onSurface
            chatStyle == ChatStyle.CURSOR && cursorUserBubbleFollowTheme ->
                MaterialTheme.colorScheme.onPrimaryContainer
            chatStyle == ChatStyle.BUBBLE && bubbleCustomUserTextColor != null ->
                bubbleCustomUserTextColor
            else -> getTextColorForBackground(userMessageColor.copy(alpha = 1f))
        }
    val aiTextColor =
        when {
            !bubbleAiShowBubble && chatStyle == ChatStyle.BUBBLE && bubbleCustomAiTextColor != null ->
                bubbleCustomAiTextColor
            !bubbleAiShowBubble ->
                MaterialTheme.colorScheme.onSurface
            chatStyle == ChatStyle.BUBBLE && bubbleCustomAiTextColor != null ->
                bubbleCustomAiTextColor
            chatStyle == ChatStyle.BUBBLE ->
                getTextColorForBackground(aiMessageColor.copy(alpha = 1f))
            else -> MaterialTheme.colorScheme.onSurface
        }
    val systemMessageColor = MaterialTheme.colorScheme.surfaceVariant
    val systemTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    val thinkingBackgroundColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    val thinkingTextColor = MaterialTheme.colorScheme.onSurfaceVariant

    val bubbleUserImageStyle =
        remember(
            chatStyle,
            bubbleUserBubbleLiquidGlass,
            bubbleUserBubbleWaterGlass,
            bubbleUserUseImage,
            bubbleUserImageUri,
            bubbleUserImageCropLeft,
            bubbleUserImageCropTop,
            bubbleUserImageCropRight,
            bubbleUserImageCropBottom,
            bubbleUserImageRepeatStart,
            bubbleUserImageRepeatEnd,
            bubbleUserImageRepeatYStart,
            bubbleUserImageRepeatYEnd,
            bubbleUserImageScale,
            bubbleImageRenderMode,
        ) {
            val imageUri = bubbleUserImageUri
            if (
                chatStyle == ChatStyle.BUBBLE &&
                    !bubbleUserBubbleLiquidGlass &&
                    !bubbleUserBubbleWaterGlass &&
                    bubbleUserUseImage &&
                    !imageUri.isNullOrBlank()
            ) {
                BubbleImageStyleConfig(
                    imageUri = imageUri,
                    cropLeftRatio = bubbleUserImageCropLeft,
                    cropTopRatio = bubbleUserImageCropTop,
                    cropRightRatio = bubbleUserImageCropRight,
                    cropBottomRatio = bubbleUserImageCropBottom,
                    repeatXStartRatio = bubbleUserImageRepeatStart,
                    repeatXEndRatio = bubbleUserImageRepeatEnd,
                    repeatYStartRatio = bubbleUserImageRepeatYStart,
                    repeatYEndRatio = bubbleUserImageRepeatYEnd,
                    imageScale = bubbleUserImageScale,
                    renderMode = bubbleImageRenderMode,
                )
            } else {
                null
            }
        }

    val bubbleAiImageStyle =
        remember(
            chatStyle,
            bubbleAiUseImage,
            bubbleAiBubbleLiquidGlass,
            bubbleAiBubbleWaterGlass,
            bubbleAiImageUri,
            bubbleAiImageCropLeft,
            bubbleAiImageCropTop,
            bubbleAiImageCropRight,
            bubbleAiImageCropBottom,
            bubbleAiImageRepeatStart,
            bubbleAiImageRepeatEnd,
            bubbleAiImageRepeatYStart,
            bubbleAiImageRepeatYEnd,
            bubbleAiImageScale,
            bubbleImageRenderMode,
        ) {
            val imageUri = bubbleAiImageUri
            if (
                chatStyle == ChatStyle.BUBBLE &&
                    !bubbleAiBubbleLiquidGlass &&
                    !bubbleAiBubbleWaterGlass &&
                    bubbleAiUseImage &&
                    !imageUri.isNullOrBlank()
            ) {
                BubbleImageStyleConfig(
                    imageUri = imageUri,
                    cropLeftRatio = bubbleAiImageCropLeft,
                    cropTopRatio = bubbleAiImageCropTop,
                    cropRightRatio = bubbleAiImageCropRight,
                    cropBottomRatio = bubbleAiImageCropBottom,
                    repeatXStartRatio = bubbleAiImageRepeatStart,
                    repeatXEndRatio = bubbleAiImageRepeatEnd,
                    repeatYStartRatio = bubbleAiImageRepeatYStart,
                    repeatYEndRatio = bubbleAiImageRepeatYEnd,
                    imageScale = bubbleAiImageScale,
                    renderMode = bubbleImageRenderMode,
                )
            } else {
                null
            }
        }

    // 滚动状态
    var autoScrollToBottom by remember { mutableStateOf(true) }
    val onAutoScrollToBottomChange = remember { { it: Boolean -> autoScrollToBottom = it } }
    val requestAutoScrollToBottom = remember { { autoScrollToBottom = true } }
    val latestChatHistory by rememberUpdatedState(chatHistory)
    val latestAutoScrollToBottom by rememberUpdatedState(autoScrollToBottom)
    val latestHasNewerDisplayHistory by rememberUpdatedState(hasNewerDisplayHistory)
    val latestIsLoadingDisplayWindow by rememberUpdatedState(isLoadingDisplayWindow)

    // 处理来自ViewModel的滚动事件（流式输出时）：
    // 1. 仅在用户未拖拽且未处于惯性滚动时跟随，避免劫持用户的历史浏览手势；
    // 2. 永远不吞掉 CancellationException（在 collectLatest 子协程内重抛可保留主收集器并遵守结构化并发）。
    LaunchedEffect(scrollState, scrollToBottomEvent) {
        var isUserDragging = false
        var activeDragCount = 0
        launch {
            scrollState.interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is DragInteraction.Start -> {
                        activeDragCount += 1
                        isUserDragging = true
                    }
                    is DragInteraction.Stop,
                    is DragInteraction.Cancel -> {
                        activeDragCount = (activeDragCount - 1).coerceAtLeast(0)
                        isUserDragging = activeDragCount > 0
                    }
                }
            }
        }

        var isProgrammaticScrollActive = false
        scrollToBottomEvent.collectLatest {
            val userFlingActive = scrollState.isScrollInProgress && !isProgrammaticScrollActive
            val targetBottom = scrollState.maxValue
            if (
                latestChatHistory.isNotEmpty() &&
                    ChatAutoFollowPolicy.shouldExecuteAutoFollow(
                        isAutoFollowEnabled = latestAutoScrollToBottom,
                        hasNewerDisplayHistory = latestHasNewerDisplayHistory,
                        isLoadingDisplayWindow = latestIsLoadingDisplayWindow,
                        isUserDragging = isUserDragging,
                        isUserFlingActive = userFlingActive,
                        scrollValue = scrollState.value,
                        maxValue = targetBottom,
                    )
            ) {
                isProgrammaticScrollActive = true
                try {
                    scrollState.animateScrollTo(targetBottom)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.w("AIChatScreen", "自动滚动失败", e)
                } finally {
                    isProgrammaticScrollActive = false
                }
            }
        }
    }

    // 移除原有的 snackbar 错误处理
    val snackbarHostState = remember { SnackbarHostState() }

    // 用新的错误弹窗替换原有的错误显示逻辑
    errorMessage?.let { message ->
        ErrorDialog(errorMessage = message, onDismiss = { actualViewModel.dismissErrorDialog() })
    }

    val toastEvent by actualViewModel.toastEvent.collectAsState()

    // Save chat on app exit
    DisposableEffect(Unit) {
        onDispose {
            // This is handled by the ViewModel
        }
    }

    // 添加手势状态
    var chatScreenGestureConsumed by remember { mutableStateOf(false) }
    val onChatScreenGestureConsumedChange = remember {
        { it: Boolean -> chatScreenGestureConsumed = it }
    }
    val onSwitchCharacter = remember(actualViewModel) {
        { target: CharacterSelectorTarget ->
            actualViewModel.switchActiveCharacterTarget(target)
        }
    }

    // 收集WebView显示状态
    val showWebView by actualViewModel.showWebView.collectAsState()
    // 收集AI电脑显示状态
    val showAiComputer by actualViewModel.showAiComputer.collectAsState()
    val showConversationDetails by actualViewModel.showConversationDetails.collectAsState()
    val conversationAudit by actualViewModel.currentConversationAudit.collectAsState()
    val conversationAuditStateChatId by actualViewModel.conversationAuditStateChatId.collectAsState()
    val conversationAuditLoadError by actualViewModel.conversationAuditLoadError.collectAsState()
    val isLoadingConversationAudit by actualViewModel.isLoadingConversationAudit.collectAsState()
    val isLoadingConversationMessages by actualViewModel.isLoadingConversationMessages.collectAsState()
    val conversationMessagesLoadError by actualViewModel.conversationMessagesLoadError.collectAsState()
    val detailsMaxWindowSizeInK by actualViewModel.maxWindowSizeInK.collectAsState()
    val conversationAuditEvents by
        actualViewModel.currentConversationAuditEvents.collectAsState()
    val conversationAuditMessages by
        actualViewModel.currentConversationAuditMessages.collectAsState()
    val hasOlderConversationAuditEvents by
        actualViewModel.hasOlderConversationAuditEvents.collectAsState()
    val isLoadingOlderConversationAuditEvents by
        actualViewModel.isLoadingOlderConversationAuditEvents.collectAsState()
    val conversationAuditStoredBytes by
        actualViewModel.currentConversationAuditStoredBytes.collectAsState()
    val hasConversationAuditWarning =
        conversationAudit?.completenessStatus?.let { status ->
            status != "COMPLETE" && status != "IN_PROGRESS"
        } == true
    val shouldUseChatLocalImeHandling =
        inputStyle == UserPreferencesManager.INPUT_STYLE_AGENT &&
            !showWebView &&
            !showAiComputer &&
            !showConversationDetails
    var hasEverShownWebView by remember { mutableStateOf(false) }
    LaunchedEffect(showWebView, isWorkspacePreparing) {
        if (showWebView || isWorkspacePreparing) {
            hasEverShownWebView = true
        }
    }
    val latestOnGestureConsumed by rememberUpdatedState(onGestureConsumed)
    val externalGestureBlocked =
        resolveAiChatExternalGestureBlocked(
            chatScreenGestureConsumed = chatScreenGestureConsumed,
            showChatHistorySelector = showChatHistorySelector,
            showAiComputer = showAiComputer,
            showConversationDetails = showConversationDetails,
            showWebView = showWebView,
            isCurrentScreen = isCurrentScreen && aiHostSystemBackEnabled,
        )
    LaunchedEffect(externalGestureBlocked) {
        // 仅当 AI 对话页处于前台可见且任一覆盖层展开时，锁定外层软件首页 Pager；
        // 离屏或退回软件首页时自动释放手势锁，避免锁死首页左右滑动。
        latestOnGestureConsumed(externalGestureBlocked)
    }
    DisposableEffect(Unit) {
        onDispose { latestOnGestureConsumed(false) }
    }

    // 处理文件选择器请求
    val fileChooserRequest by actualViewModel.uiStateDelegate.fileChooserRequest.collectAsState()
    val fileChooserLauncher =
            rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
            ) { result ->
                // 处理文件选择结果
                actualViewModel.handleFileChooserResult(result.resultCode, result.data)
                // 清除请求
                actualViewModel.uiStateDelegate.clearFileChooserRequest()
            }

    // 启动文件选择器
    LaunchedEffect(fileChooserRequest) {
        fileChooserRequest?.let { fileChooserLauncher.launch(it) }
    }

    // 从CompositionLocal获取设置TopBar Actions的函数
    val setTopBarActions = LocalTopBarActions.current
    val openBrowser = LocalOpenBrowser.current
    val setScreenSoftInputMode = LocalSetScreenSoftInputMode.current
    val setUseScreenImePadding = LocalSetUseScreenImePadding.current
    // The embedded terminal owns its viewport resize. Keeping the host window in ADJUST_NOTHING
    // prevents Android from moving the whole chat window (including the app bar) when the
    // terminal input receives focus, while global imePadding would resize the terminal twice.
    val imePolicy = resolveAiChatImePolicy(
        shouldUseChatLocalImeHandling = shouldUseChatLocalImeHandling,
        showAiComputer = showAiComputer,
    )
    val requestedSoftInputMode = imePolicy.requestedSoftInputMode
    val shouldUseGlobalImePadding = imePolicy.useGlobalImePadding
    val hasBoundWorkspace = !currentChatView?.workspace.isNullOrBlank()

    SideEffect {
        if (isCurrentScreen) {
            setScreenSoftInputMode(requestedSoftInputMode)
            setUseScreenImePadding(shouldUseGlobalImePadding)
        }
    }


    // 四个入口保持固定顺序；面板状态由 ChatViewModel 的单一 owner 驱动。
    // 使用DisposableEffect确保当AIChatScreen离开组合时，actions被清空
    LaunchedEffect(
        isCurrentScreen,
        showWebView,
        showAiComputer,
        showConversationDetails,
        hasConversationAuditWarning,
        isWorkspacePreparing,
        hasBoundWorkspace,
    ) {
        if (isCurrentScreen) {
            setTopBarActions {
                // 共享浏览器入口：进入 Browser Home 时只转挂现有 WebSession，不创建第二个 WebView。
                KiyoriToolbarAction(Icons.Outlined.Language, stringResource(R.string.kiyori_shell_browser_home),
                    KiyoriActionRole.NAVIGATE, enabled = !isWorkspacePreparing, onClick = openBrowser)
                val openFileManager = com.kiyori.app.ai.components.LocalKiyoriOpenFileManager.current
                KiyoriToolbarAction(Icons.Outlined.Folder, stringResource(R.string.file_manager_title), KiyoriActionRole.ORGANIZE,
                    enabled = openFileManager != null, onClick = { openFileManager?.invoke() })
                KiyoriToolbarAction(Icons.Outlined.Terminal, stringResource(R.string.ai_computer),
                    KiyoriActionRole.EXECUTE, enabled = !isWorkspacePreparing, selected = showAiComputer, onClick = {
                        screenFocusManager.clearFocus(force = true)
                        screenKeyboardController?.hide()
                        actualViewModel.onAiComputerButtonClick()
                    })
                KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Article, stringResource(R.string.conversation_details_title),
                    KiyoriActionRole.CONFIGURE, enabled = !isWorkspacePreparing, selected = showConversationDetails,
                    badge = hasConversationAuditWarning, onClick = {
                        screenFocusManager.clearFocus(force = true)
                        screenKeyboardController?.hide()
                        actualViewModel.onConversationDetailsButtonClick()
                    })
            }
        }
    }

    // 导出相关状态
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
    var showCharacterSelector by remember { mutableStateOf(false) }

    var bottomBarHeightPx by remember { mutableIntStateOf(0) }
    val bottomBarHeightDp = with(density) { bottomBarHeightPx.toDp() }
    val classicSettingsBarBottomPadding =
        if (bottomBarHeightDp > 36.dp) {
            bottomBarHeightDp - 6.dp
        } else {
            18.dp
        }
    // 延迟到 graphicsLayer 阶段读取 IME 底部像素，避免输入法升降动画每帧（60-120fps）触发整屏重组。
    val imeInsets = WindowInsets.ime
    val latestShouldUseChatLocalImeHandling by rememberUpdatedState(shouldUseChatLocalImeHandling)
    val imeTranslationYPxProvider: () -> Float =
        remember(imeInsets, density) {
            {
                if (latestShouldUseChatLocalImeHandling) {
                    imeInsets.getBottom(density).coerceAtLeast(0).toFloat()
                } else {
                    0f
                }
            }
        }
    val backdropBaseColor = MaterialTheme.colorScheme.background
    val glassSamplingPlan =
        remember(
            chatStyle,
            chatInputTransparent,
            chatInputLiquidGlass,
            chatInputWaterGlass,
            cursorUserBubbleLiquidGlass,
            cursorUserBubbleWaterGlass,
            bubbleUserBubbleLiquidGlass,
            bubbleUserBubbleWaterGlass,
            bubbleAiBubbleLiquidGlass,
            bubbleAiBubbleWaterGlass,
            showWebView,
            showAiComputer,
            showConversationDetails,
        ) {
            resolveChatGlassSamplingPlan(
                chatStyle = chatStyle,
                chatInputTransparent = chatInputTransparent,
                chatInputLiquidGlass = chatInputLiquidGlass,
                chatInputWaterGlass = chatInputWaterGlass,
                cursorUserBubbleLiquidGlass = cursorUserBubbleLiquidGlass,
                cursorUserBubbleWaterGlass = cursorUserBubbleWaterGlass,
                bubbleUserBubbleLiquidGlass = bubbleUserBubbleLiquidGlass,
                bubbleUserBubbleWaterGlass = bubbleUserBubbleWaterGlass,
                bubbleAiBubbleLiquidGlass = bubbleAiBubbleLiquidGlass,
                bubbleAiBubbleWaterGlass = bubbleAiBubbleWaterGlass,
                liquidGlassSupported = isLiquidGlassSupported(),
                waterGlassSupported = isWaterGlassSupported(),
                isOccludedByFullscreenOverlay =
                    showWebView || showAiComputer || showConversationDetails,
            )
        }
    // 严格按兄弟层级提供玻璃采样源，禁止把 layerBackdrop / liquefiable 挂在包含消费者自身的祖先上：
    // Sibling 0（背景层）仅提供给消息气泡与输入框采样；
    // Sibling 1（消息视口）仅录制给输入框采样，内部气泡只消费 Sibling 0，形成无环 DAG，避免 RenderNode 自引用栈溢出。
    val backgroundLiquidBackdrop =
        if (glassSamplingPlan.captureBackgroundForLiquidGlass) {
            rememberLayerBackdrop()
        } else {
            null
        }
    val chatContentLiquidBackdrop =
        if (glassSamplingPlan.captureChatContentForLiquidGlass) {
            rememberLayerBackdrop()
        } else {
            null
        }
    val inputLiquidBackdrop =
        if (backgroundLiquidBackdrop != null && chatContentLiquidBackdrop != null) {
            rememberCombinedBackdrop(backgroundLiquidBackdrop, chatContentLiquidBackdrop)
        } else {
            backgroundLiquidBackdrop
        }
    val bubbleWaterGlassState =
        if (glassSamplingPlan.captureBackgroundForBubbleWaterGlass) {
            rememberLiquidState()
        } else {
            null
        }
    val inputWaterGlassState =
        if (glassSamplingPlan.captureForInputWaterGlass) {
            rememberLiquidState()
        } else {
            null
        }
    Box(modifier = Modifier.fillMaxSize()) {
        if (hasBackgroundImageFromPrefs || glassSamplingPlan.needsBackgroundSamplingLayer) {
            Box(
                modifier =
                    Modifier
                        .matchParentSize()
                        .then(
                            if (backgroundLiquidBackdrop != null) {
                                Modifier.layerBackdrop(backgroundLiquidBackdrop)
                            } else {
                                Modifier
                            },
                        )
                        .then(
                            if (inputWaterGlassState != null) {
                                Modifier.liquefiable(inputWaterGlassState)
                            } else {
                                Modifier
                            },
                        )
                        .then(
                            if (bubbleWaterGlassState != null) {
                                Modifier.liquefiable(bubbleWaterGlassState)
                            } else {
                                Modifier
                            },
                        )
                        .background(backdropBaseColor),
            ) {
                if (hasBackgroundImageFromPrefs) {
                    AppBackgroundLayer(
                        darkTheme = isDarkTheme,
                        useBackgroundImage = useBackgroundImage,
                        backgroundImageUri = backgroundImageUri,
                        backgroundImageOpacity = backgroundImageOpacity,
                        backgroundMediaType = backgroundMediaType,
                        videoBackgroundMuted = videoBackgroundMuted,
                        videoBackgroundLoop = videoBackgroundLoop,
                        useBackgroundBlur = useBackgroundBlur,
                        backgroundBlurRadius = backgroundBlurRadius,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
        }
        CustomScaffold(
                containerColor = Color.Transparent,
                snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { paddingValues ->
            Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(paddingValues)
                            .clipToBounds()
                ) {
                    Box(
                        modifier =
                            Modifier
                                .matchParentSize()
                                .graphicsLayer { translationY = -imeTranslationYPxProvider() }
                                .then(
                                    if (chatContentLiquidBackdrop != null) {
                                        Modifier.layerBackdrop(chatContentLiquidBackdrop)
                                    } else {
                                        Modifier
                                    },
                                )
                                .then(
                                    if (inputWaterGlassState != null) {
                                        Modifier.liquefiable(inputWaterGlassState)
                                    } else {
                                        Modifier
                                    },
                                )
                    ) {
                        val currentSubagentRepo = remember(context) {
                            com.kiyori.runtime.extensions.plugins.subagent.SubagentRuntimeCoordinator.getInstance(context).repository
                        }
                        val activeSubagentLineage by remember(currentChatId, currentSubagentRepo) {
                            currentSubagentRepo.observeLineageForChat(currentChatId)
                        }.collectAsState(initial = null)
                        val activeSubagentParentId = activeSubagentLineage?.parentChatId

                        // 子对话返回父对话只作为最低优先级兜底：先让消息选择、编辑、
                        // 多选、角色面板及各类抽屉处理自己的返回，再由这里回父对话。
                        BackHandler(
                            enabled = aiHostSystemBackEnabled &&
                                !showChatHistorySelector &&
                                !showConversationDetails &&
                                !showAiComputer &&
                                !showCharacterSelector &&
                                !activeSubagentParentId.isNullOrBlank(),
                        ) {
                            activeSubagentParentId?.let(actualViewModel::switchChat)
                        }

                        CompositionLocalProvider(
                            LocalLiquidGlassBackdrop provides backgroundLiquidBackdrop,
                            LocalWaterGlassState provides bubbleWaterGlassState,
                        ) {
                        ChatScreenContent(
                            modifier = Modifier.fillMaxSize(),
                            paddingValues =
                                    PaddingValues(), // Padding is already handled by the parent Box
                            bottomInset = bottomBarHeightDp,
                            actualViewModel = actualViewModel,
                            enableMessageDialogs = !isFloatingMode,
                            showChatHistorySelector = showChatHistorySelector,
                            chatHistory = chatHistory,
                            isLoading = isLoading,
                            userMessageColor = userMessageColor,
                            aiMessageColor = aiMessageColor,
                            userTextColor = userTextColor,
                            aiTextColor = aiTextColor,
                            systemMessageColor = systemMessageColor,
                            systemTextColor = systemTextColor,
                            thinkingBackgroundColor = thinkingBackgroundColor,
                            thinkingTextColor = thinkingTextColor,
                            hasBackgroundImage = effectiveHasBackgroundImage,
                            editingMessageIndex = editingMessageIndex,
                            editingMessageContent = editingMessageContent,
                            chatScreenGestureConsumed = chatScreenGestureConsumed,
                            onChatScreenGestureConsumed = onChatScreenGestureConsumedChange,
                            scrollState = scrollState,
                            autoScrollToBottom = autoScrollToBottom,
                            onAutoScrollToBottomChange = onAutoScrollToBottomChange,
                            coroutineScope = coroutineScope,
                            chatHistories = chatHistories,
                            currentChatId = currentChatId ?: "",
                            chatHeaderTransparent = chatHeaderTransparent,
                            chatHeaderHistoryIconColor = chatHeaderHistoryIconColor,
                            chatHeaderPipIconColor = chatHeaderPipIconColor,
                            chatHeaderOverlayMode = chatHeaderOverlayMode,
                            chatStyle = chatStyle, // Pass chat style
                            cursorUserBubbleLiquidGlass = cursorUserBubbleLiquidGlass,
                            cursorUserBubbleWaterGlass = cursorUserBubbleWaterGlass,
                            bubbleUserBubbleLiquidGlass = bubbleUserBubbleLiquidGlass,
                            bubbleUserBubbleWaterGlass = bubbleUserBubbleWaterGlass,
                            bubbleAiBubbleLiquidGlass = bubbleAiBubbleLiquidGlass,
                            bubbleAiBubbleWaterGlass = bubbleAiBubbleWaterGlass,
                            historyListState = historyListState,
                            showCharacterSelector = showCharacterSelector,
                            onShowCharacterSelectorChange = { showCharacterSelector = it },
                            onSwitchCharacter = onSwitchCharacter,
                            onOpenCharacterSettings = onNavigateToModelPrompts,
                            chatAreaHorizontalPadding = chatAreaHorizontalPadding,
                            bubbleUserImageStyle = bubbleUserImageStyle,
                            bubbleAiImageStyle = bubbleAiImageStyle,
                            bubbleUserRoundedCornersEnabled = bubbleUserRoundedCornersEnabled,
                            bubbleAiRoundedCornersEnabled = bubbleAiRoundedCornersEnabled,
                            bubbleUserContentPaddingLeft = bubbleUserContentPaddingLeft,
                            bubbleUserContentPaddingRight = bubbleUserContentPaddingRight,
                            bubbleAiContentPaddingLeft = bubbleAiContentPaddingLeft,
                            bubbleAiContentPaddingRight = bubbleAiContentPaddingRight,
                            showChatFloatingDotsAnimation = showChatFloatingDotsAnimation,
                        )

                        if (inputStyle == UserPreferencesManager.INPUT_STYLE_CLASSIC) {
                            ClassicChatSettingsBar(
                                    modifier =
                                            Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(
                                                            end = 4.dp,
                                                            bottom = classicSettingsBarBottomPadding,
                                                    )
                                                    .graphicsLayer {
                                                        translationY = -imeTranslationYPxProvider()
                                                    },
                                    currentChatId = currentChatId,
                                    featureStates = featureStates,
                                    onToggleFeature = { featureKey ->
                                        actualViewModel.toggleFeature(featureKey)
                                    },
                                    inputMenuRuntime = chatViewRuntime,
                                    permissionLevel =
                                            actualViewModel.masterPermissionLevel
                                                    .collectAsState()
                                                    .value,
                                    onSetPermissionLevel = actualViewModel::setMasterPermissionLevel,
                                    enableThinkingMode = enableThinkingMode,
                                    onToggleThinkingMode = { actualViewModel.toggleThinkingMode() },
                                    thinkingQualityLevel = thinkingQualityLevel,
                                    onThinkingQualityLevelChange = {
                                        actualViewModel.updateThinkingQualityLevel(it)
                                    },
                                    maxWindowSizeInK =
                                            actualViewModel.maxWindowSizeInK.collectAsState().value,
                                    baseContextLengthInK =
                                            actualViewModel.baseContextLengthInK.collectAsState().value,
                                    maxContextLengthInK =
                                            actualViewModel.maxContextLengthInK.collectAsState().value,
                                    onContextLengthChange = {
                                        actualViewModel.updateContextLength(it)
                                    },
                                    enableMemoryAutoUpdate = enableMemoryAutoUpdate,
                                    onToggleMemoryAutoUpdate = {
                                        actualViewModel.toggleMemoryAutoUpdate()
                                    },
                                    summaryTokenThreshold = summaryTokenThreshold,
                                    onSummaryTokenThresholdChange = {
                                        actualViewModel.updateSummaryTokenThreshold(it)
                                    },
                                    onNavigateToUserPreferences = onNavigateToUserPreferences,
                                    onNavigateToModelConfig = onNavigateToModelConfig,
                                    onNavigateToModelPrompts = onNavigateToModelPrompts,
                                    onNavigateToPackageManager = onNavigateToPackageManager,
                                    isAutoReadEnabled = isAutoReadEnabled,
                                    onToggleAutoRead = { actualViewModel.toggleAutoRead() },
                                    enableTools = enableTools,
                                    onToggleTools = { actualViewModel.toggleTools() },
                                    toolPromptVisibility = toolPromptVisibility,
                                    onSaveToolPromptVisibilityMap = { visibilityMap ->
                                        actualViewModel.saveToolPromptVisibilityMap(visibilityMap)
                                    },
                                    toolOrder = toolPromptOrder,
                                    onSaveToolOrder = { order ->
                                        actualViewModel.saveToolPromptOrder(order)
                                    },
                                    disableStreamOutput = disableStreamOutput,
                                    onToggleDisableStreamOutput = {
                                        actualViewModel.toggleDisableStreamOutput()
                                    },
                                    disableUserPreferenceDescription =
                                            disableUserPreferenceDescription,
                                    onToggleDisableUserPreferenceDescription = {
                                        actualViewModel.toggleDisableUserPreferenceDescription()
                                    },
                                    onManualMemoryUpdate = {
                                        actualViewModel.manuallyUpdateMemory()
                                    },
                                    characterCardBoundChatModelConfigId = characterCardBoundChatModelConfigId,
                                    characterCardBoundChatModelIndex = characterCardBoundChatModelIndex,
                                    characterCardBoundMemoryProfileId = characterCardBoundMemoryProfileId
                            )
                        }
                        }
                    }

                    val conversationDragController = rememberConversationDragController { payload ->
                        actualViewModel.attachConversationReference(payload.chatId, payload.title)
                        actualViewModel.showChatHistorySelector(false)
                    }
                    LaunchedEffect(showChatHistorySelector, currentChatId) {
                        conversationDragController.cancelDrag()
                    }
                    // 用 Animatable + snapshotFlow 将抽屉拖拽进度隔离在绘制层，拖拽时零重组聊天视口与输入栏。
                    val drawerDragAnimatable = remember(conversationDragController) { Animatable(0f) }
                    LaunchedEffect(conversationDragController) {
                        snapshotFlow { conversationDragController.isDragging }
                            .distinctUntilChanged()
                            .collectLatest { isDragging ->
                                drawerDragAnimatable.animateTo(
                                    targetValue = if (isDragging) 1f else 0f,
                                    animationSpec = tween(durationMillis = 180),
                                )
                            }
                    }
                    val drawerDragProgressProvider: () -> Float =
                        remember(drawerDragAnimatable) { { drawerDragAnimatable.value } }

                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .graphicsLayer { translationY = -imeTranslationYPxProvider() }
                                .onGloballyPositioned {
                                    bottomBarHeightPx = it.size.height
                                    conversationDragController.updateDropZoneBounds(it.boundsInRoot())
                                }
                    ) {
                        CompositionLocalProvider(
                            LocalLiquidGlassBackdrop provides inputLiquidBackdrop,
                            LocalWaterGlassState provides inputWaterGlassState,
                        ) {
                        ChatInputBottomBar(
                                actualViewModel = actualViewModel,
                                inputStyle = inputStyle,
                                currentChatId = currentChatId,
                                inputMenuRuntime = chatViewRuntime,
                                enableEnterToSend = enableEnterToSend,
                                isLoading = isLoading,
                                inputState = inputProcessingState,
                                hasBackgroundImage = effectiveHasBackgroundImage,
                                chatInputTransparent = chatInputTransparent,
                                chatInputFloating = chatInputFloating,
                                chatInputLiquidGlass = chatInputLiquidGlass,
                                chatInputWaterGlass = chatInputWaterGlass,
                                showInputProcessingStatus = showInputProcessingStatus,
                                enableTools = enableTools,
                                isWorkspaceOpen = isWorkspaceOpen,
                                enableThinkingMode = enableThinkingMode,
                                thinkingQualityLevel = thinkingQualityLevel,
                                featureStates = featureStates,
                                enableMemoryAutoUpdate = enableMemoryAutoUpdate,
                                isAutoReadEnabled = isAutoReadEnabled,
                                disableStreamOutput = disableStreamOutput,
                                disableUserPreferenceDescription =
                                        disableUserPreferenceDescription,
                                onNavigateToUserPreferences = onNavigateToUserPreferences,
                                onNavigateToPackageManager = onNavigateToPackageManager,
                                toolPromptVisibility = toolPromptVisibility,
                                toolPromptOrder = toolPromptOrder,
                                onSaveToolOrder = { order ->
                                    actualViewModel.saveToolPromptOrder(order)
                                },
                                onNavigateToModelConfig = onNavigateToModelConfig,
                                characterCardBoundChatModelConfigId =
                                        characterCardBoundChatModelConfigId,
                                characterCardBoundChatModelIndex =
                                        characterCardBoundChatModelIndex,
                                characterCardBoundMemoryProfileId =
                                        characterCardBoundMemoryProfileId,
                                onShowMemoryFolderDialog = {
                                    showMemoryFolderDialog = true
                                },
                                onRequestAutoScrollToBottom = requestAutoScrollToBottom,
                        )
                        }
                        ConversationDropZoneOverlay(
                            controller = conversationDragController,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    CharacterSelectorPanel(
                        isVisible = showCharacterSelector,
                        onDismiss = { showCharacterSelector = false },
                        onSelectCharacter = onSwitchCharacter,
                        onOpenCharacterSettings = onNavigateToModelPrompts
                    )

                    // 抽屉展开时先由它消费返回手势，再轮到页面栈；否则用户必须先精确点中遮罩。
                    // 同时跟随可见的 pager 页：AI 宿主在其他页面时仍在组合中，不能抢占前台 Back。
                    BackHandler(enabled = aiHostSystemBackEnabled && showChatHistorySelector) {
                        actualViewModel.showChatHistorySelector(false)
                    }

                    val reducedMotion = rememberKiyoriReducedMotion()
                    val historyScrimDescription = stringResource(R.string.chat_history_collapse)
                    AnimatedVisibility(
                        visible = showChatHistorySelector,
                        enter = fadeIn(animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion)),
                        exit = fadeOut(animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion)),
                        modifier = Modifier.matchParentSize()
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = 1f - drawerDragProgressProvider() }
                                .background(
                                    MaterialTheme.colorScheme.scrim
                                        .copy(alpha = KiyoriSurfaceTokens.modalScrimAlpha)
                                )
                                .semantics {
                                    contentDescription = historyScrimDescription
                                    role = Role.Button
                                }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    actualViewModel.showChatHistorySelector(false)
                                }
                                .pointerInput(Unit) {
                                    var totalDragX = 0f
                                    val dismissThresholdPx = with(density) { 48.dp.toPx() }
                                    detectHorizontalDragGestures(
                                        onDragStart = { totalDragX = 0f },
                                        onDragCancel = { totalDragX = 0f },
                                        onDragEnd = { totalDragX = 0f },
                                    ) { _, dragAmount ->
                                        totalDragX += dragAmount
                                        if (totalDragX <= -dismissThresholdPx) {
                                            totalDragX = 0f
                                            actualViewModel.showChatHistorySelector(false)
                                        }
                                    }
                                }
                        )
                    }

                    // 动画容器必须只包住面板本身。此前它铺满整屏，滑入偏移按屏宽计算，
                    // 面板要等动画走完大半才出现，看起来像是延迟响应。
                    Box(
                        modifier = Modifier.matchParentSize(),
                        contentAlignment = Alignment.TopStart
                    ) {
                        AnimatedVisibility(
                            visible = showChatHistorySelector,
                            enter =
                                if (reducedMotion) {
                                    fadeIn(animationSpec = KiyoriMotion.standardEffectsSpec(true))
                                } else {
                                    slideInHorizontally(
                                        initialOffsetX = { -it },
                                        animationSpec = KiyoriMotion.emphasizedEffectsSpec(false)
                                    ) + fadeIn(animationSpec = KiyoriMotion.fastEffectsSpec(false))
                                },
                            exit =
                                if (reducedMotion) {
                                    fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(true))
                                } else {
                                    slideOutHorizontally(
                                        targetOffsetX = { -it },
                                        animationSpec = KiyoriMotion.standardEffectsSpec(false)
                                    ) + fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(false))
                                }
                        ) {
                            val chatHistorySearchQuery by actualViewModel.chatHistorySearchQuery.collectAsState()
                            CompositionLocalProvider(
                                LocalConversationDragController provides conversationDragController,
                            ) {
                                Box(
                                    modifier = Modifier.graphicsLayer {
                                        val progress = drawerDragProgressProvider()
                                        translationX = -size.width * progress
                                        alpha = 1f - progress * 0.85f
                                    }
                                ) {
                                    ChatHistorySelectorPanel(
                                            actualViewModel = actualViewModel,
                                            chatHistories = displayedChatHistories,
                                            currentChatId = currentChatId ?: "",
                                            showChatHistorySelector = showChatHistorySelector,
                                            historyListState = historyListState,
                                            onChatScreenGestureConsumed = onChatScreenGestureConsumedChange,
                                            searchQuery = chatHistorySearchQuery,
                                            onSearchQueryChange = actualViewModel::onChatHistorySearchQueryChange,
                                            activePrompt = activePrompt,
                                            historyDisplayMode = historyDisplayMode,
                                            onDisplayModeChange = { historyDisplayMode = it },
                                            autoSwitchCharacterCard = autoSwitchCharacterCard,
                                            onAutoSwitchCharacterCardChange = { autoSwitchCharacterCard = it },
                                            autoSwitchChatOnCharacterSelect = autoSwitchChatOnCharacterSelect,
                                            onAutoSwitchChatOnCharacterSelectChange = {
                                                autoSwitchChatOnCharacterSelect = it
                                            },
                                    )
                                }
                            }
                        }
                    }

                    ConversationDragGhostOverlay(
                        controller = conversationDragController,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }

        MentionSuggestionOverlay(
            actualViewModel = actualViewModel,
            bottomBarHeightPx = bottomBarHeightPx,
            inputBarTranslationYPxProvider = imeTranslationYPxProvider,
            characterCardBoundChatModelConfigId = characterCardBoundChatModelConfigId,
        )

        val workspaceOverlayModifier =
            if (showWebView) {
                Modifier
                    .fillMaxSize()
                    .clipToBounds()
            } else {
                Modifier
                    .size(0.dp)
                    .clearAndSetSemantics {}
            }

        // Web开发模式作为浮层，现在位于Scaffold外部，可以覆盖整个屏幕
        Layout(
            modifier = workspaceOverlayModifier,
            content = {
                // The content is composed unconditionally, keeping it "alive"
                val currentChat = chatHistories.find { it.id == currentChatId }
                if (hasEverShownWebView && currentChat != null) {
                    WorkspaceScreen(
                        actualViewModel = actualViewModel,
                        currentChat = currentChat,
                        isVisible = showWebView, // Pass visibility state
                        systemBackEnabled = aiHostSystemBackEnabled,
                        onClose = { actualViewModel.closeWorkspacePanel() },
                        onExportClick = { workDir ->
                            webContentDir = workDir
                            AppLogger.d(
                                "AIChatScreen",
                                "正在导出工作区: ${workDir.absolutePath}, 聊天ID: $currentChatId"
                            )
                            showExportPlatformDialog = true
                        }
                    )
                }
            }
        ) { measurables, constraints ->
            if (measurables.isEmpty()) {
                layout(0, 0) {}
            } else {
                if (showWebView) {
                    val placeable = measurables.first().measure(constraints)
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                } else {
                    // 当不可见时，我们让布局大小为0，并且完全不测量或放置子项。
                    // 这可以跳过子项昂贵的测量/布局过程，从而解决性能问题，
                    // 同时由于它仍在组合中，因此可以保持其状态。
                    layout(0, 0) {}
                }
            }
        }

        // AI电脑模式作为浮层：关闭时完全移出组合，确保 SurfaceView 被释放，避免机型相关残影
        if (showAiComputer) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            ) {
                ComputerScreen(
                    systemBackEnabled = aiHostSystemBackEnabled,
                    onClose = { actualViewModel.closeActiveChatPanel() },
                )
            }
        }

        if (showConversationDetails) {
            val detailsChatId = currentChatId
            val hasCurrentAuditState = detailsChatId == conversationAuditStateChatId
            key(detailsChatId) {
                ConversationDetailsScreen(
                    chatId = detailsChatId,
                    workspaceRepository = actualViewModel.conversationWorkspace,
                    audit = conversationAudit?.takeIf { it.chatId == detailsChatId },
                    events = if (hasCurrentAuditState) conversationAuditEvents else emptyList(),
                    messages = if (hasCurrentAuditState) conversationAuditMessages else emptyList(),
                    storedPayloadBytes = if (hasCurrentAuditState) conversationAuditStoredBytes else 0L,
                    hasOlderEvents = hasCurrentAuditState && hasOlderConversationAuditEvents,
                    isLoadingOlderEvents = hasCurrentAuditState && isLoadingOlderConversationAuditEvents,
                    isLoading = !hasCurrentAuditState || isLoadingConversationAudit,
                    loadError = if (hasCurrentAuditState) conversationAuditLoadError else null,
                    isLoadingMessages = !hasCurrentAuditState || isLoadingConversationMessages,
                    messagesLoadError = if (hasCurrentAuditState) conversationMessagesLoadError else null,
                    maxContextTokens = detailsMaxWindowSizeInK.toLong().coerceAtLeast(0L) * 1024L,
                    onRetryLoading = actualViewModel::retryConversationAuditLoading,
                    isGenerating = isLoading,
                    onEditMessage = { original, content ->
                        detailsChatId != null && actualViewModel.reviseConversationAuditMessage(detailsChatId, original, content)
                    },
                    onLoadPayloads = actualViewModel::loadConversationAuditPayloads,
                    onSearchEvents = { query, cursor ->
                        actualViewModel.searchConversationAudit(requireNotNull(detailsChatId), query, cursor)
                    },
                    onLoadOlderEvents = actualViewModel::loadOlderConversationAuditEvents,
                    onExport = { format, progress ->
                        detailsChatId != null && actualViewModel.exportCurrentConversationAudit(detailsChatId, format, progress)
                    },
                    onAddAnnotation = { text ->
                        detailsChatId != null && actualViewModel.addConversationAuditAnnotation(detailsChatId, text)
                    },
                    onClose = { actualViewModel.closeActiveChatPanel() },
                    onSelectSubagentChat = { targetChatId ->
                        actualViewModel.closeActiveChatPanel()
                        actualViewModel.switchChat(targetChatId)
                    },
                    chatTitle = currentChatView?.title,
                    chatCreatedAtMillis = currentChatView?.createdAt
                        ?.atZone(java.time.ZoneId.systemDefault())
                        ?.toInstant()
                        ?.toEpochMilli(),
                    chatUpdatedAtMillis = currentChatView?.updatedAt
                        ?.atZone(java.time.ZoneId.systemDefault())
                        ?.toInstant()
                        ?.toEpochMilli(),
                    chatPinned = currentChatView?.pinned == true,
                    chatLocked = currentChatView?.locked == true,
                    chatArchived = currentChatView?.archived == true,
                    onRenameChat = detailsChatId?.let { cid ->
                        { newTitle -> actualViewModel.updateChatTitle(cid, newTitle) }
                    },
                    onOpenWorkspace = { actualViewModel.onWorkspaceButtonClick() },
                    onUnbindWorkspace = detailsChatId?.let { cid ->
                        { ws, env -> actualViewModel.unbindChatFromWorkspace(cid, ws, env) }
                    },
                    onSwitchWorkspace = detailsChatId?.let { cid ->
                        { ws, env -> actualViewModel.bindChatToWorkspace(cid, ws, env) }
                    },
                    codeEditorSlot = { code, fileName, onCodeChange, editorModifier ->
                        com.ai.assistance.operit.ui.features.chat.webview.workspace.WorkspaceInlineCodeEditor(
                            code = code,
                            fileName = fileName,
                            onCodeChange = onCodeChange,
                            modifier = editorModifier,
                        )
                    },
                    diffEditorSlot = { fileName, diffCode, diffRowsEncoded, editorModifier ->
                        com.ai.assistance.operit.ui.features.chat.webview.workspace.WorkspaceInlineDiffEditor(
                            fileName = fileName,
                            diffCode = diffCode,
                            diffRowsEncoded = diffRowsEncoded,
                            modifier = editorModifier,
                        )
                    },
                    systemBackEnabled = aiHostSystemBackEnabled,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .clipToBounds(),
                )
            }
        }

        val workspacePreparingReducedMotion = rememberKiyoriReducedMotion()
        AnimatedVisibility(
            visible = isWorkspacePreparing,
            enter = fadeIn(animationSpec = KiyoriMotion.fastEffectsSpec(workspacePreparingReducedMotion)),
            exit = fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(workspacePreparingReducedMotion))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {},
                contentAlignment = Alignment.Center
            ) {
                ElevatedCard {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = stringResource(R.string.workspace_opening),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = stringResource(R.string.workspace_opening_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 导出平台选择对话框
        if (showExportPlatformDialog) {
            ExportPlatformDialog(
                    onDismiss = { showExportPlatformDialog = false },
                    onSelectAndroid = {
                        showExportPlatformDialog = false
                        showAndroidExportDialog = true
                    },
                    onSelectWindows = {
                        showExportPlatformDialog = false
                        showWindowsExportDialog = true
                    }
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
                        exportStatus = localizedResources.getString(R.string.export_starting)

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
                        exportStatus = localizedResources.getString(R.string.export_starting)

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
                    onOpenFile = { path ->
                        val tool = AITool(
                            name = if (path.endsWith(".apk", ignoreCase = true)) "install_app" else "open_file",
                            parameters = listOf(ToolParameter("path", path))
                        )
                        AIToolHandler.getInstance(context).executeTool(tool)
                    }
            )
        }

        ChatToastHost(
            event = toastEvent,
            onDismiss = actualViewModel::clearToastEvent,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(
                    start = 16.dp,
                    top = padding.calculateTopPadding() + 50.dp,
                    end = 16.dp
                ),
            maxHeight = 280.dp
        )
    }

    // Show popup message dialog when needed
    popupMessage?.let { message ->
        KiyoriAlertDialog(
                onDismissRequest = { actualViewModel.clearPopupMessage() },
                title = { Text(stringResource(R.string.dialog_title_prompt)) },
                text = { Text(message) },
                confirmButton = {
                    TextButton(onClick = { actualViewModel.clearPopupMessage() }) { Text(stringResource(R.string.ok)) }
                },
        )
    }

    // Check for overlay permission on resume
    LaunchedEffect(Unit) {
        canDrawOverlays.value = Settings.canDrawOverlays(context)

        // If floating mode is on but no permission, turn it off
        if (isFloatingMode && !canDrawOverlays.value) {
            actualViewModel.toggleFloatingMode()
            actualViewModel.showToast(
                localizedResources.getString(R.string.floating_window_permission_denied)
            )
        }
    }
    
    // 记忆文件夹选择对话框
    MemoryFolderSelectionDialog(
        visible = showMemoryFolderDialog,
        onDismiss = { showMemoryFolderDialog = false },
        onConfirm = { selectedFolders ->
            actualViewModel.captureMemoryFolders(selectedFolders)
        }
    )
}

internal data class AiChatImePolicy(
    val requestedSoftInputMode: Int?,
    val useGlobalImePadding: Boolean,
)

internal fun resolveAiChatExternalGestureBlocked(
    chatScreenGestureConsumed: Boolean,
    showChatHistorySelector: Boolean = false,
    showAiComputer: Boolean = false,
    showConversationDetails: Boolean = false,
    showWebView: Boolean = false,
    isCurrentScreen: Boolean = true,
): Boolean =
    isCurrentScreen &&
        (
            chatScreenGestureConsumed ||
                showChatHistorySelector ||
                showAiComputer ||
                showConversationDetails ||
                showWebView
            )

internal fun resolveAiChatImePolicy(
    shouldUseChatLocalImeHandling: Boolean,
    showAiComputer: Boolean,
): AiChatImePolicy = AiChatImePolicy(
    requestedSoftInputMode =
        if (shouldUseChatLocalImeHandling || showAiComputer) {
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        } else {
            null
        },
    useGlobalImePadding = !shouldUseChatLocalImeHandling && !showAiComputer,
)

@Composable
private fun ChatInputBottomBar(
    actualViewModel: ChatViewModel,
    inputStyle: String,
    currentChatId: String?,
    inputMenuRuntime: String,
    enableEnterToSend: Boolean,
    isLoading: Boolean,
    inputState: InputProcessingState,
    hasBackgroundImage: Boolean,
    chatInputTransparent: Boolean,
    chatInputFloating: Boolean,
    chatInputLiquidGlass: Boolean,
    chatInputWaterGlass: Boolean,
    showInputProcessingStatus: Boolean,
    enableTools: Boolean,
    isWorkspaceOpen: Boolean,
    enableThinkingMode: Boolean,
    thinkingQualityLevel: Int,
    featureStates: Map<String, Boolean>,
    enableMemoryAutoUpdate: Boolean,
    isAutoReadEnabled: Boolean,
    disableStreamOutput: Boolean,
    disableUserPreferenceDescription: Boolean,
    onNavigateToUserPreferences: () -> Unit,
    onNavigateToPackageManager: () -> Unit,
    toolPromptVisibility: Map<String, Boolean>,
    toolPromptOrder: List<String> = emptyList(),
    onSaveToolOrder: (List<String>) -> Unit = {},
    onNavigateToModelConfig: () -> Unit,
    characterCardBoundChatModelConfigId: String?,
    characterCardBoundChatModelIndex: Int,
    characterCardBoundMemoryProfileId: String?,
    onShowMemoryFolderDialog: () -> Unit,
    onRequestAutoScrollToBottom: () -> Unit,
) {
    val context = LocalContext.current
    val observableResources = LocalResources.current
    val isCurrentScreen = LocalIsCurrentScreen.current
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val waifuPreferences = remember(context) { WaifuPreferences.getInstance(context) }
    val userPreferences = remember(context) { UserPreferencesManager.getInstance(context) }
    val clipboardManager = remember(context) {
        context.getSystemService(ClipboardManager::class.java)
    }

    val userMessage by actualViewModel.userMessage.collectAsState()
    val attachments by actualViewModel.attachments.collectAsState()
    val attachmentPanelState by actualViewModel.attachmentPanelState.collectAsState()
    val pendingAiHomeAction by PendingAiHomeActionHandler.pendingAction.collectAsState()
    val readyAiHomeAction =
        pendingAiHomeAction?.takeIf { pending -> pending.isAiHomeReady && isCurrentScreen }
    LaunchedEffect(readyAiHomeAction?.requestId, isCurrentScreen) {
        val pending = readyAiHomeAction ?: return@LaunchedEffect
        when (pending.action) {
            AiHomeQuickAction.FOCUS_INPUT -> Unit
            AiHomeQuickAction.OPEN_ATTACHMENTS -> {
                actualViewModel.updateAttachmentPanelState(true)
                PendingAiHomeActionHandler.consume(pending.requestId)
            }
            AiHomeQuickAction.CAPTURE_PHOTO -> actualViewModel.updateAttachmentPanelState(true)
            AiHomeQuickAction.START_VOICE_SESSION -> Unit
        }
    }
    val replyToMessage by actualViewModel.replyToMessage.collectAsState()
    val permissionLevel by actualViewModel.masterPermissionLevel.collectAsState()
    val isSummarizing by actualViewModel.isSummarizing.collectAsState()
    val isSendTriggeredSummarizing by actualViewModel.isSendTriggeredSummarizing.collectAsState()
    val isWaifuModeEnabled by waifuPreferences.enableWaifuModeFlow.collectAsState(initial = false)
    val isWaifuMergeSendEnabled by
        waifuPreferences.waifuEnableMergeSendFlow.collectAsState(initial = false)
    val waifuMergeSendDelayMs by
        waifuPreferences.waifuMergeSendDelayMsFlow.collectAsState(
            initial = WaifuPreferences.DEFAULT_WAIFU_MERGE_SEND_DELAY_MS
        )
    val convertLongPastedTextToFile by
        userPreferences.convertLongPastedTextToFile.collectAsState(initial = true)
    val longPastedTextFileThreshold by
        userPreferences.longPastedTextFileThreshold.collectAsState(
            initial = UserPreferencesManager.DEFAULT_LONG_PASTED_TEXT_FILE_THRESHOLD
        )

    val isMessageProcessing =
        isLoading ||
            inputState is InputProcessingState.Connecting ||
            inputState is InputProcessingState.ExecutingTool ||
            inputState is InputProcessingState.ToolProgress ||
            inputState is InputProcessingState.Processing ||
            inputState is InputProcessingState.ProcessingToolResult ||
            inputState is InputProcessingState.Summarizing ||
            inputState is InputProcessingState.Receiving
    val isQueueBlocked = isMessageProcessing || isSummarizing || isSendTriggeredSummarizing

    val pendingQueueStates by actualViewModel.pendingMessageQueueStates.collectAsState()
    val pendingQueueState =
        currentChatId?.let { chatId -> pendingQueueStates[chatId] }
            ?: PendingMessageQueueState()
    val pendingQueueMessages = pendingQueueState.messages
    val isPendingQueueExpanded = pendingQueueState.isExpanded
    val waifuMergeBatches by actualViewModel.waifuMergeBatchesByChatId.collectAsState()
    val currentWaifuMergeBatch = currentChatId?.let { waifuMergeBatches[it] }.orEmpty()
    val latestQueueBlocked = rememberUpdatedState(isQueueBlocked)
    val latestCurrentChatId = rememberUpdatedState(currentChatId)
    var submitHookJob by remember(currentChatId) { mutableStateOf<Job?>(null) }
    val queuedSubmitJobs = remember(currentChatId) { mutableSetOf<Job>() }
    DisposableEffect(currentChatId) {
        onDispose {
            submitHookJob?.cancel()
            queuedSubmitJobs.toList().forEach { it.cancel() }
        }
    }

    fun buildChatInputHookContext(
        eventName: String,
        text: String = userMessage.text,
        selectionStart: Int = userMessage.selection.start,
        selectionEnd: Int = userMessage.selection.end,
        source: String = inputStyle,
        submitSource: String = "",
        chatId: String? = currentChatId,
        attachmentCountOverride: Int? = null,
    ): ChatInputHookContext {
        val normalizedSelectionStart = selectionStart.coerceIn(0, text.length)
        val normalizedSelectionEnd = selectionEnd.coerceIn(0, text.length)
        val effectiveAttachmentCount = attachmentCountOverride ?: attachments.size
        return ChatInputHookContext(
            context = context,
            eventName = eventName,
            chatId = chatId,
            text = text,
            selectionStart = normalizedSelectionStart,
            selectionEnd = normalizedSelectionEnd,
            hasAttachments = effectiveAttachmentCount > 0,
            attachmentCount = effectiveAttachmentCount,
            isProcessing = isMessageProcessing,
            inputStyle = inputStyle,
            source = source,
            submitSource = submitSource
        )
    }

    fun commitUserMessageChange(value: TextFieldValue) {
        actualViewModel.updateUserMessage(value)
        ChatInputHookRegistry.dispatchNotification(
            buildChatInputHookContext(
                eventName = ChatInputEvents.INPUT_CHANGED,
                text = value.text,
                selectionStart = value.selection.start,
                selectionEnd = value.selection.end
            )
        )
    }

    fun handleUserMessageChange(value: TextFieldValue, textOnly: Boolean) {
        val pastedText =
            // A long paste must remain editable when this engine cannot send file attachments.
            if (!textOnly && convertLongPastedTextToFile && !currentChatId.isNullOrBlank()) {
                extractLongClipboardPaste(userMessage, value, longPastedTextFileThreshold) {
                    clipboardManager.primaryClip?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)?.text?.toString()
                }
            } else {
                null
            }

        if (pastedText != null) {
            coroutineScope.launch {
                // 附件创建成功前保留原草稿，避免 I/O 失败导致粘贴内容丢失。
                if (!actualViewModel.attachPastedText(pastedText)) {
                    commitUserMessageChange(value)
                }
            }
            return
        }

        commitUserMessageChange(value)
    }

    fun showChatInputHookMessage(message: String?) {
        val normalizedMessage = message?.trim().orEmpty()
        if (normalizedMessage.isNotBlank()) {
            actualViewModel.showToast(normalizedMessage)
        }
    }

    LaunchedEffect(
        currentChatId,
        currentWaifuMergeBatch.lastOrNull()?.timestamp,
        isWaifuModeEnabled,
        isWaifuMergeSendEnabled,
        waifuMergeSendDelayMs
    ) {
        val chatId = currentChatId ?: return@LaunchedEffect
        if (!isWaifuModeEnabled || !isWaifuMergeSendEnabled) {
            // CHAT-09：关闭合并功能时若仍有待提交消息，立即尝试以已落库末条提交或明示用户，不静默丢弃状态。
            val pending = actualViewModel.clearWaifuMergeBatch(chatId)
            if (pending.isNotEmpty()) {
                actualViewModel.showToast("已关闭合并发送，此前 ${pending.size} 条消息已保留在对话历史中")
            }
            return@LaunchedEffect
        }
        val expectedLastTimestamp = currentWaifuMergeBatch.lastOrNull()?.timestamp ?: return@LaunchedEffect

        delay(waifuMergeSendDelayMs.toLong())
        snapshotFlow { latestQueueBlocked.value }.first { blocked -> !blocked }

        val batch = actualViewModel.consumeWaifuMergeBatchIfMatches(chatId, expectedLastTimestamp)
            ?: return@LaunchedEffect
        val triggerMessage = batch.last()

        focusManager.clearFocus()
        // CHAT-09：不再删除最后一条可见用户消息，而是直接将已持久化的 triggerMessage 交给本轮受理。
        val submission = actualViewModel.submitPersistedMergedMessage(chatId, triggerMessage)
        if (submission is com.kiyori.platform.services.core.ChatTurnSubmissionResult.Accepted) {
            if (latestCurrentChatId.value == chatId) {
                onRequestAutoScrollToBottom()
            }
            ChatInputHookRegistry.dispatchNotification(
                buildChatInputHookContext(
                    eventName = ChatInputEvents.SUBMITTED,
                    text = triggerMessage.content,
                    selectionStart = triggerMessage.content.length,
                    selectionEnd = triggerMessage.content.length,
                    source = "waifu_merge",
                    submitSource = "waifu_merge",
                    chatId = chatId,
                    attachmentCountOverride = 0,
                )
            )
        } else {
            // 明确未受理时保留已入库消息（历史零丢失），提示用户手动重试或继续发送。
            val reason = when (submission) {
                is com.kiyori.platform.services.core.ChatTurnSubmissionResult.Busy -> "上一轮仍在进行，合并消息已保留在历史中"
                is com.kiyori.platform.services.core.ChatTurnSubmissionResult.Rejected -> "合并发送未受理：${submission.reason}"
                else -> ""
            }
            if (reason.isNotBlank() && latestCurrentChatId.value == chatId) {
                actualViewModel.showToast(reason)
            }
        }
    }

    val latestQueuedExecutionRef = remember {
        java.util.concurrent.atomic.AtomicReference<com.kiyori.ui.engines.ConversationExecution?>(null)
    }

    fun restorePendingQueueItem(
        chatId: String,
        item: PendingQueueMessageItem,
        status: com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus =
            com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus.QUEUED,
        statusMessage: String? = null,
    ) {
        actualViewModel.restorePendingQueueMessage(chatId, item, status, statusMessage)
    }

    fun removePendingQueueMessageById(id: Long): PendingQueueMessageItem? {
        val chatId = currentChatId ?: return null
        return actualViewModel.removePendingQueueMessage(chatId, id)
    }

    val sendQueuedItemNow: (String, PendingQueueMessageItem, Boolean) -> Unit =
        { queueChatId, item, cancelCurrentConversation ->
            val job = launchPendingQueueSubmission(
                scope = coroutineScope,
                restore = { restorePendingQueueItem(queueChatId, item) },
                onFailure = { failure, dispatched ->
                    AppLogger.e("AIChatScreen", "Queued submission failed (dispatched=$dispatched): ${failure.javaClass.simpleName}")
                    if (dispatched) {
                        // CHAT-06：已越过派发边界发生异常，保留为 UNCONFIRMED 待核对记录，禁止自动重发。
                        restorePendingQueueItem(
                            queueChatId,
                            item,
                            status = com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus.UNCONFIRMED,
                            statusMessage = observableResources.getString(R.string.chat_queue_dispatch_result_unconfirmed),
                        )
                    }
                    if (latestCurrentChatId.value == queueChatId) {
                        actualViewModel.showToast(observableResources.getString(
                            if (dispatched) R.string.chat_queue_dispatch_result_unconfirmed
                            else R.string.chat_input_hook_failed
                        ))
                    }
                },
            ) { markDispatched ->
                if (latestCurrentChatId.value != queueChatId) return@launchPendingQueueSubmission
                // CHAT-05：校验冻结附件的本地文件是否仍有效，失效时明确退回并提示重新选择文件。
                val missingLocalAttachment = item.attachments.firstOrNull { attachment ->
                    val path = attachment.filePath
                    !path.startsWith("conversation_ref:") &&
                        !path.startsWith("package:") &&
                        !path.startsWith("workspace_mention:") &&
                        !path.startsWith("content://") &&
                        attachment.content.isNullOrEmpty() &&
                        !java.io.File(path).exists()
                }
                if (missingLocalAttachment != null) {
                    markDispatched()
                    restorePendingQueueItem(
                        queueChatId,
                        item,
                        status = com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus.REJECTED,
                        statusMessage = "附件「${missingLocalAttachment.fileName}」已失效，请重新选择文件",
                    )
                    if (latestCurrentChatId.value == queueChatId) {
                        actualViewModel.showToast("附件已失效，请重新选择文件")
                    }
                    return@launchPendingQueueSubmission
                }
                // CHAT-05：Hook 看到的是队列项自身冻结的附件数，而非当前输入区的共享附件数。
                val submitDecision =
                    ChatInputHookRegistry.dispatchSubmitRequested(
                        buildChatInputHookContext(
                            eventName = ChatInputEvents.SUBMIT_REQUESTED,
                            text = item.text,
                            selectionStart = item.text.length,
                            selectionEnd = item.text.length,
                            source = "queue",
                            submitSource = "queue",
                            chatId = queueChatId,
                            attachmentCountOverride = item.attachments.size,
                        )
                    )
                currentCoroutineContext().ensureActive()
                if (latestCurrentChatId.value != queueChatId) return@launchPendingQueueSubmission
                when (submitDecision.action) {
                    ChatInputSubmitActions.BLOCK -> {
                        showChatInputHookMessage(submitDecision.message)
                        return@launchPendingQueueSubmission
                    }
                    ChatInputSubmitActions.CONSUME -> {
                        markDispatched()
                        showChatInputHookMessage(submitDecision.message)
                        return@launchPendingQueueSubmission
                    }
                }
                showChatInputHookMessage(submitDecision.noticeMessage)
                val finalText = submitDecision.text ?: item.text
                val shouldWaitForCancel = cancelCurrentConversation && latestQueueBlocked.value
                if (shouldWaitForCancel) {
                    actualViewModel.suppressNextPendingQueueAutoDequeue(queueChatId)
                }
                if (cancelCurrentConversation) {
                    actualViewModel.cancelMessage(queueChatId)
                }
                if (shouldWaitForCancel) {
                    snapshotFlow { latestQueueBlocked.value }.first { !it }
                }

                currentCoroutineContext().ensureActive()
                if (latestCurrentChatId.value != queueChatId) return@launchPendingQueueSubmission
                focusManager.clearFocus()
                markDispatched()
                // CHAT-06 / S10：走真实受理回执，外部引擎队列携带冻结且已复验的执行身份与绑定戳。
                val queuedExec = latestQueuedExecutionRef.get()
                if (queuedExec?.isQuarantined == true) {
                    restorePendingQueueItem(
                        queueChatId,
                        item.copy(text = finalText),
                        status = com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus.REJECTED,
                        statusMessage = queuedExec.quarantinedReason ?: "登录来源需要核对，队列已暂停",
                    )
                    return@launchPendingQueueSubmission
                }
                val result = actualViewModel.submitQueuedMessage(
                    chatId = queueChatId,
                    text = finalText,
                    attachments = item.attachments,
                    replyToMessage = item.replyToMessage,
                    codex = queuedExec?.selection,
                    externalSelection = queuedExec?.externalSelection,
                    selectionStamp = queuedExec?.selectionStamp,
                    execution = queuedExec?.choice,
                    entryOrigin = com.kiyori.capability.engines.EntryOrigin.QUEUED_USER_CONFIRMED,
                )
                when (result) {
                    is com.kiyori.platform.services.core.ChatTurnSubmissionResult.Accepted -> {
                        if (latestCurrentChatId.value == queueChatId) {
                            onRequestAutoScrollToBottom()
                        }
                        ChatInputHookRegistry.dispatchNotification(
                            buildChatInputHookContext(
                                eventName = ChatInputEvents.SUBMITTED,
                                text = finalText,
                                selectionStart = finalText.length,
                                selectionEnd = finalText.length,
                                source = "queue",
                                submitSource = "queue",
                                chatId = queueChatId,
                                attachmentCountOverride = item.attachments.size,
                            )
                        )
                    }
                    is com.kiyori.platform.services.core.ChatTurnSubmissionResult.Busy -> {
                        restorePendingQueueItem(
                            queueChatId,
                            item.copy(text = finalText),
                            status = com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus.REJECTED,
                            statusMessage = "上一轮仍在进行，尚未发送，可稍后重试",
                        )
                    }
                    is com.kiyori.platform.services.core.ChatTurnSubmissionResult.Rejected -> {
                        restorePendingQueueItem(
                            queueChatId,
                            item.copy(text = finalText),
                            status = com.kiyori.feature.chat.components.style.input.common.PendingQueueItemStatus.REJECTED,
                            statusMessage = "未能发送：${result.reason}",
                        )
                    }
                }
            }
            queuedSubmitJobs.add(job)
            job.invokeOnCompletion { queuedSubmitJobs.remove(job) }
        }

    // CHAT-07：去抖期间保留自动出队资格，真正领取时由 store 原子校验并出队，避免 250ms 内改队列/切页导致永久停滞。
    LaunchedEffect(isQueueBlocked, pendingQueueMessages.size, currentChatId) {
        val queueChatId = currentChatId ?: return@LaunchedEffect
        if (actualViewModel.syncPendingQueueAutoDequeueEligibility(queueChatId, isQueueBlocked)) {
            delay(250)
            if (latestCurrentChatId.value == queueChatId && !latestQueueBlocked.value) {
                actualViewModel.claimHeadPendingQueueMessageForAutoDequeue(
                    chatId = queueChatId,
                    isQueueBlocked = latestQueueBlocked.value,
                )?.let { item ->
                    sendQueuedItemNow(queueChatId, item, false)
                }
            }
        }
    }

    val engineBinding by key(currentChatId) {
        remember(currentChatId) {
            com.ai.assistance.operit.data.db.AppDatabase.getDatabase(context).engineDao()
                .observeBindingByChatId(currentChatId.orEmpty())
        }.collectAsState(initial = null)
    }
    val chatMessages by actualViewModel.chatHistory.collectAsState()
    val historiesForEngine by actualViewModel.chatHistories.collectAsState()
    val execution = rememberConversationExecution(
        chatId = currentChatId,
        binding = engineBinding,
        history = chatMessages.isNotEmpty(),
        locked = isWaifuModeEnabled || characterCardBoundChatModelConfigId != null ||
            historiesForEngine.any { it.id == currentChatId && !it.characterGroupId.isNullOrBlank() },
        editable = !isLoading && submitHookJob?.isActive != true && pendingQueueMessages.isEmpty(),
        workspace = historiesForEngine.firstOrNull { it.id == currentChatId }?.workspace,
        messages = chatMessages,
        branch = { choice, draft -> currentChatId?.let { actualViewModel.createExecutionBranch(it, choice, draft) } },
        navigate = actualViewModel::switchChat,
        titles = remember(historiesForEngine) { historiesForEngine.associate { it.id to it.title } },
        isRunning = isLoading || submitHookJob?.isActive == true,
        pendingQueueCount = pendingQueueMessages.size,
    )
    // S03: `bound` alone does NOT imply external hosted runner (`KIYORI + chatgpt_plan` binds as KIYORI).
    val externalChat = execution?.usesHostedRunner == true ||
        (engineBinding != null && engineBinding!!.engineId != com.kiyori.capability.engines.EngineId.KIYORI.value)
    val executionNow by rememberUpdatedState(execution)
    SideEffect { latestQueuedExecutionRef.set(execution) }

    fun enqueueDraftToPendingQueue() {
        val currentExec = execution
        if (currentExec?.ready != true || currentExec.isQuarantined || (currentExec.usesHostedRunner && currentExec.locked)) {
            actualViewModel.showToast(observableResources.getString(R.string.engine_blocked))
            return
        }
        val chatId = currentChatId ?: return
        val rawText = actualViewModel.userMessage.value.text
        val draftText = rawText.trim()
        val draftAttachments = actualViewModel.attachments.value.toList()
        val draftReply = actualViewModel.replyToMessage.value
        if (draftText.isBlank() && draftAttachments.isEmpty()) return
        if (!actualViewModel.matchesComposerSnapshot(chatId, rawText, draftAttachments, draftReply)) {
            actualViewModel.showToast(observableResources.getString(R.string.chat_draft_changed_before_send))
            return
        }

        // CHAT-05：入队冻结完整输入（正文 + 附件 + 回复引用），并同步消费该会话的当前草稿。
        actualViewModel.enqueuePendingQueueMessage(
            chatId = chatId,
            text = draftText,
            isQueueBlocked = isQueueBlocked,
            attachments = draftAttachments,
            replyToMessage = draftReply,
        )
        actualViewModel.consumeStoredDraft(chatId, rawText)
        if (draftAttachments.isNotEmpty() && actualViewModel.clearAttachmentsForChat(chatId, draftAttachments) &&
            actualViewModel.currentChatId.value == chatId
        ) {
            actualViewModel.resetAttachmentPanelState()
        }
        if (draftReply != null) {
            actualViewModel.clearReplyToMessage(chatId)
        }
        actualViewModel.showToast(observableResources.getString(R.string.chat_queue_added))
    }

    val sendMessage: () -> Unit = send@{
        // 插件可以挂起提交。期间的重复点击不能再次调用插件，旧结果也不能修改新草稿。
        if (submitHookJob?.isActive == true) return@send
        val submittedChatId = actualViewModel.currentChatId.value
        if (submittedChatId != currentChatId) return@send
        val submittedBinding = engineBinding
        val frozenExecution = execution
        if (frozenExecution?.ready != true || (frozenExecution.external && frozenExecution.locked)) {
            actualViewModel.showToast(observableResources.getString(R.string.ex_changed))
            return@send
        }
        val submittedSelection = frozenExecution.selection
        val submittedExternalSelection = frozenExecution.externalSelection
        val submittedDraft = actualViewModel.userMessage.value.text
        val submittedAttachments = actualViewModel.attachments.value.toList()
        val submittedReply = actualViewModel.replyToMessage.value
        if (submittedDraft.isBlank() && submittedAttachments.isEmpty()) return@send
        submitHookJob = coroutineScope.launch {
            if (submittedChatId.isNullOrBlank()) {
                actualViewModel.showToast(
                    observableResources.getString(R.string.chat_please_create_new_chat)
                )
                return@launch
            }

            fun stillCurrent() = engineBinding == submittedBinding && executionNow?.choice == frozenExecution.choice && executionNow?.ready == true &&
                actualViewModel.matchesComposerSnapshot(
                submittedChatId, submittedDraft, submittedAttachments, submittedReply,
            )
            if (!stillCurrent()) {
                actualViewModel.showToast(observableResources.getString(R.string.chat_draft_changed_before_send))
                return@launch
            }

            val submitDecision = try {
                ChatInputHookRegistry.dispatchSubmitRequested(
                    buildChatInputHookContext(
                        eventName = ChatInputEvents.SUBMIT_REQUESTED,
                        text = submittedDraft,
                        chatId = submittedChatId,
                        submitSource = "send",
                        attachmentCountOverride = submittedAttachments.size,
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AppLogger.e("AIChatScreen", "Input submission preparation failed: ${failure.javaClass.simpleName}")
                actualViewModel.showToast(observableResources.getString(R.string.chat_input_hook_failed))
                return@launch
            }
            currentCoroutineContext().ensureActive()
            if (!stillCurrent()) {
                actualViewModel.showToast(observableResources.getString(R.string.chat_draft_changed_before_send))
                return@launch
            }
            when (submitDecision.action) {
                ChatInputSubmitActions.BLOCK -> {
                    showChatInputHookMessage(submitDecision.message)
                    return@launch
                }
                ChatInputSubmitActions.CONSUME -> {
                    if (submitDecision.clearInput) {
                        actualViewModel.updateUserMessage(TextFieldValue(""))
                        actualViewModel.resetAttachmentPanelState()
                    }
                    showChatInputHookMessage(submitDecision.message)
                    return@launch
                }
            }
            showChatInputHookMessage(submitDecision.noticeMessage)

            val finalText = submitDecision.text ?: submittedDraft
            if (finalText != submittedDraft) {
                actualViewModel.updateUserMessage(
                    TextFieldValue(
                        text = finalText,
                        selection = TextRange(finalText.length)
                    )
                )
            }
            val shouldUseWaifuMergeSend =
                !externalChat && isWaifuModeEnabled &&
                    isWaifuMergeSendEnabled &&
                    submittedAttachments.isEmpty() &&
                    submittedReply == null &&
                    finalText.isNotBlank()
            if (shouldUseWaifuMergeSend) {
                val visibleText = finalText.trim()
                val persistedMessage = actualViewModel.addVisibleUserMessageToChat(submittedChatId, visibleText)
                if (persistedMessage != null) {
                    actualViewModel.appendWaifuMergeMessage(submittedChatId, persistedMessage)
                    actualViewModel.consumeStoredDraft(submittedChatId, finalText)
                    if (actualViewModel.matchesComposerSnapshot(submittedChatId, "", emptyList(), null)) {
                        actualViewModel.resetAttachmentPanelState()
                        focusManager.clearFocus()
                    }
                    if (actualViewModel.currentChatId.value == submittedChatId) {
                        onRequestAutoScrollToBottom()
                    }
                }
                return@launch
            }
            focusManager.clearFocus()
            // CHAT-02 / CHAT-06：以不可变冻结快照提交并等待真实受理回执后再通知 SUBMITTED。
            val frozenSubmission = com.kiyori.platform.services.core.FrozenComposerSubmission(
                chatId = submittedChatId,
                text = finalText,
                attachments = submittedAttachments,
                replyToMessage = submittedReply,
                consumeComposerDraftOnAccept = true,
                codex = submittedSelection,
                externalSelection = submittedExternalSelection,
                execution = frozenExecution.choice.takeIf { it.revision > 0 },
                entryOrigin = com.kiyori.capability.engines.EntryOrigin.FOREGROUND_COMPOSER,
                selectionStamp = submittedBinding?.let {
                    com.kiyori.capability.engines.SelectionStamp(
                        bindingId = com.kiyori.capability.engines.BindingId(it.bindingId),
                        revision = it.revision,
                        engineId = com.kiyori.capability.engines.EngineId(it.engineId),
                        fundingKind = it.fundingKind,
                        modelId = frozenExecution.choice.modelId ?: it.modelLabel,
                        choiceRevision = frozenExecution.choice.revision,
                        grantEpoch = frozenExecution.choice.grantEpoch,
                    )
                },
            )
            val result = actualViewModel.submitComposerMessage(frozenSubmission)
            if (result is com.kiyori.platform.services.core.ChatTurnSubmissionResult.Accepted) {
                if (actualViewModel.currentChatId.value == submittedChatId) {
                    onRequestAutoScrollToBottom()
                }
                ChatInputHookRegistry.dispatchNotification(
                    buildChatInputHookContext(
                        eventName = ChatInputEvents.SUBMITTED,
                        text = finalText,
                        selectionStart = finalText.length,
                        selectionEnd = finalText.length,
                        submitSource = "send",
                        chatId = submittedChatId,
                        attachmentCountOverride = submittedAttachments.size,
                    )
                )
            }
        }
    }

    val engineAssemblyForStatus = remember(context) { com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context) }
    val externalActivities by engineAssemblyForStatus.externalTurnRunner.activityByChat.collectAsState()
    val hostConfirmation by engineAssemblyForStatus.tools.confirmation.collectAsState()
    val currentExternalRun = currentChatId?.let { externalActivities[it] }
    val currentHostConfirmation = hostConfirmation?.takeIf { it.chatId == currentChatId }
    val ownsExternalProgress = execution?.usesHostedRunner == true && (
        (currentExternalRun != null && !currentExternalRun.phase.isTerminal) ||
            currentHostConfirmation != null ||
            currentExternalRun?.phase == com.kiyori.capability.engines.EngineRunPhase.UNCERTAIN ||
            currentExternalRun?.stoppingOutcome == "VERIFY_REQUIRED"
        )
    val effectiveShowInputProcessingStatus = showInputProcessingStatus && !ownsExternalProgress

    CompositionLocalProvider(LocalConversationExecution provides execution) {
    androidx.compose.foundation.layout.Column {
    com.kiyori.ui.engines.ConversationActivity(execution, showInputProcessingStatus)
    if (inputStyle == UserPreferencesManager.INPUT_STYLE_AGENT) {
        AgentChatInputSection(
                actualViewModel = actualViewModel,
                userMessage = userMessage,
                onUserMessageChange = { value -> handleUserMessageChange(value, textOnly = execution?.isAntigravity == true) },
                enableEnterToSend = enableEnterToSend,
                onSendMessage = sendMessage,
                onQueueMessage = { enqueueDraftToPendingQueue() },
                onCancelMessage = actualViewModel::cancelCurrentMessage,
                isLoading = isLoading,
                inputState = inputState,
                allowTextInputWhileProcessing = true,
                onAttachmentRequest = actualViewModel::handleAttachment,
                attachments = attachments,
                onRemoveAttachment = actualViewModel::removeAttachment,
                onInsertAttachment = actualViewModel::insertAttachmentReference,
                onAttachScreenContent = actualViewModel::captureScreenContent,
                onAttachNotifications = actualViewModel::captureNotifications,
                onAttachLocation = actualViewModel::captureLocation,
                onAttachMemory = onShowMemoryFolderDialog,
                onAttachPackage = actualViewModel::attachPackage,
                photoChatId = currentChatId,
                hasBackgroundImage = hasBackgroundImage,
                chatInputTransparent = chatInputTransparent,
                chatInputFloating = chatInputFloating,
                chatInputLiquidGlass = chatInputLiquidGlass,
                chatInputWaterGlass = chatInputWaterGlass,
                externalAttachmentPanelState = attachmentPanelState,
                onAttachmentPanelStateChange = actualViewModel::updateAttachmentPanelState,
                externalInputFocusRequestId =
                    readyAiHomeAction
                        ?.takeIf { pending -> pending.action == AiHomeQuickAction.FOCUS_INPUT }
                        ?.requestId,
                externalVoiceRequestId =
                    readyAiHomeAction
                        ?.takeIf { pending ->
                            pending.action == AiHomeQuickAction.START_VOICE_SESSION
                        }
                        ?.requestId,
                externalCameraCaptureRequestId =
                    readyAiHomeAction
                        ?.takeIf { pending -> pending.action == AiHomeQuickAction.CAPTURE_PHOTO }
                        ?.requestId,
                onExternalQuickActionHandled = PendingAiHomeActionHandler::consume,
                showInputProcessingStatus = effectiveShowInputProcessingStatus,
                enableTools = enableTools,
                replyToMessage = replyToMessage,
                onClearReply = actualViewModel::clearReplyToMessage,
                isWorkspaceOpen = isWorkspaceOpen,
                enableThinkingMode = enableThinkingMode,
                onToggleThinkingMode = actualViewModel::toggleThinkingMode,
                thinkingQualityLevel = thinkingQualityLevel,
                onThinkingQualityLevelChange = actualViewModel::updateThinkingQualityLevel,
                currentChatId = currentChatId,
                featureStates = featureStates,
                onToggleFeature = actualViewModel::toggleFeature,
                inputMenuRuntime = inputMenuRuntime,
                permissionLevel = permissionLevel,
                onSetPermissionLevel = actualViewModel::setMasterPermissionLevel,
                enableMemoryAutoUpdate = enableMemoryAutoUpdate,
                onToggleMemoryAutoUpdate = actualViewModel::toggleMemoryAutoUpdate,
                isAutoReadEnabled = isAutoReadEnabled,
                onToggleAutoRead = actualViewModel::toggleAutoRead,
                onToggleTools = actualViewModel::toggleTools,
                disableStreamOutput = disableStreamOutput,
                onToggleDisableStreamOutput = actualViewModel::toggleDisableStreamOutput,
                disableUserPreferenceDescription = disableUserPreferenceDescription,
                onToggleDisableUserPreferenceDescription =
                    actualViewModel::toggleDisableUserPreferenceDescription,
                onNavigateToUserPreferences = onNavigateToUserPreferences,
                onNavigateToPackageManager = onNavigateToPackageManager,
                toolPromptVisibility = toolPromptVisibility,
                onSaveToolPromptVisibilityMap = actualViewModel::saveToolPromptVisibilityMap,
                toolOrder = toolPromptOrder,
                onSaveToolOrder = actualViewModel::saveToolPromptOrder,
                onManualMemoryUpdate = actualViewModel::manuallyUpdateMemory,
                onNavigateToModelConfig = onNavigateToModelConfig,
                characterCardBoundChatModelConfigId = characterCardBoundChatModelConfigId,
                characterCardBoundChatModelIndex = characterCardBoundChatModelIndex,
                characterCardBoundMemoryProfileId = characterCardBoundMemoryProfileId,
                pendingQueueMessages = pendingQueueMessages,
                isPendingQueueExpanded = isPendingQueueExpanded,
                onPendingQueueExpandedChange = { expanded ->
                    currentChatId?.let { chatId ->
                        actualViewModel.setPendingQueueExpanded(chatId, expanded)
                    }
                },
                onDeletePendingQueueMessage = { id ->
                    removePendingQueueMessageById(id)
                },
                onUpdatePendingQueueMessage = { id, newText ->
                    currentChatId?.let { chatId ->
                        actualViewModel.updatePendingQueueMessageText(chatId, id, newText)
                    }
                },
                onSendPendingQueueMessage = { id ->
                    removePendingQueueMessageById(id)?.let { queueItem ->
                        currentChatId?.let { chatId ->
                            sendQueuedItemNow(chatId, queueItem, true)
                        }
                    }
                },
        )
    } else {
        ClassicChatInputSection(
                actualViewModel = actualViewModel,
                userMessage = userMessage,
                onUserMessageChange = { value -> handleUserMessageChange(value, textOnly = execution?.isAntigravity == true) },
                enableEnterToSend = enableEnterToSend,
                onSendMessage = sendMessage,
                onQueueMessage = { enqueueDraftToPendingQueue() },
                onCancelMessage = actualViewModel::cancelCurrentMessage,
                isLoading = isLoading,
                inputState = inputState,
                allowTextInputWhileProcessing = true,
                onAttachmentRequest = actualViewModel::handleAttachment,
                attachments = attachments,
                onRemoveAttachment = actualViewModel::removeAttachment,
                onInsertAttachment = actualViewModel::insertAttachmentReference,
                onAttachScreenContent = actualViewModel::captureScreenContent,
                onAttachNotifications = actualViewModel::captureNotifications,
                onAttachLocation = actualViewModel::captureLocation,
                onAttachMemory = onShowMemoryFolderDialog,
                onAttachPackage = actualViewModel::attachPackage,
                photoChatId = currentChatId,
                hasBackgroundImage = hasBackgroundImage,
                chatInputTransparent = chatInputTransparent,
                chatInputFloating = chatInputFloating,
                chatInputLiquidGlass = chatInputLiquidGlass,
                chatInputWaterGlass = chatInputWaterGlass,
                externalAttachmentPanelState = attachmentPanelState,
                onAttachmentPanelStateChange = actualViewModel::updateAttachmentPanelState,
                externalInputFocusRequestId =
                    readyAiHomeAction
                        ?.takeIf { pending -> pending.action == AiHomeQuickAction.FOCUS_INPUT }
                        ?.requestId,
                externalVoiceRequestId =
                    readyAiHomeAction
                        ?.takeIf { pending ->
                            pending.action == AiHomeQuickAction.START_VOICE_SESSION
                        }
                        ?.requestId,
                externalCameraCaptureRequestId =
                    readyAiHomeAction
                        ?.takeIf { pending -> pending.action == AiHomeQuickAction.CAPTURE_PHOTO }
                        ?.requestId,
                onExternalQuickActionHandled = PendingAiHomeActionHandler::consume,
                showInputProcessingStatus = effectiveShowInputProcessingStatus,
                enableTools = enableTools,
                replyToMessage = replyToMessage,
                onClearReply = actualViewModel::clearReplyToMessage,
                isWorkspaceOpen = isWorkspaceOpen,
                pendingQueueMessages = pendingQueueMessages,
                isPendingQueueExpanded = isPendingQueueExpanded,
                onPendingQueueExpandedChange = { expanded ->
                    currentChatId?.let { chatId ->
                        actualViewModel.setPendingQueueExpanded(chatId, expanded)
                    }
                },
                onDeletePendingQueueMessage = { id ->
                    removePendingQueueMessageById(id)
                },
                onUpdatePendingQueueMessage = { id, newText ->
                    currentChatId?.let { chatId ->
                        actualViewModel.updatePendingQueueMessageText(chatId, id, newText)
                    }
                },
                onSendPendingQueueMessage = { id ->
                    removePendingQueueMessageById(id)?.let { queueItem ->
                        currentChatId?.let { chatId ->
                            sendQueuedItemNow(chatId, queueItem, true)
                        }
                    }
                },
        )
    }
    }
    }
}

@Composable
private fun MentionSuggestionOverlay(
    actualViewModel: ChatViewModel,
    bottomBarHeightPx: Int,
    inputBarTranslationYPxProvider: () -> Float,
    characterCardBoundChatModelConfigId: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val showMentionSuggestionPanel by actualViewModel.showMentionSuggestionPanel.collectAsState()
    val currentChatId by actualViewModel.currentChatId.collectAsState()
    val chatMessages by actualViewModel.chatHistory.collectAsState()
    val chatHistories by actualViewModel.chatHistories.collectAsState()
    val isLoading by actualViewModel.isLoading.collectAsState()
    val pendingQueueStates by actualViewModel.pendingMessageQueueStates.collectAsState()
    val slashPendingQueueCount = currentChatId?.let { pendingQueueStates[it]?.messages?.size } ?: 0
    val waifuPreferences = remember(context) { WaifuPreferences.getInstance(context) }
    val isWaifuModeEnabled by waifuPreferences.enableWaifuModeFlow.collectAsState(initial = false)
    val slashLocked = isWaifuModeEnabled ||
        characterCardBoundChatModelConfigId != null ||
        chatHistories.any { it.id == currentChatId && !it.characterGroupId.isNullOrBlank() }
    val bottomPaddingForSelector = with(density) { bottomBarHeightPx.toDp() }
    val engineAssembly = remember(context) { com.kiyori.integration.ai.engines.EngineAssembly.getInstance(context) }

    val binding by remember(currentChatId, context) {
        if (currentChatId.isNullOrBlank()) flowOf(null)
        else com.ai.assistance.operit.data.db.AppDatabase.getDatabase(context).engineDao()
            .observeBindingByChatId(currentChatId!!)
    }.collectAsState(initial = null)
    val slashExecution = com.kiyori.ui.engines.rememberConversationExecution(
        chatId = currentChatId,
        binding = binding,
        history = chatMessages.isNotEmpty(),
        locked = slashLocked,
        editable = !isLoading && slashPendingQueueCount == 0,
        workspace = chatHistories.firstOrNull { it.id == currentChatId }?.workspace,
        messages = chatMessages,
        branch = { choice, draft -> currentChatId?.let { actualViewModel.createExecutionBranch(it, choice, draft) } },
        navigate = actualViewModel::switchChat,
        titles = remember(chatHistories) { chatHistories.associate { it.id to it.title } },
        isRunning = isLoading,
        pendingQueueCount = slashPendingQueueCount,
    )

    var showSlashPermissionDrawer by remember { mutableStateOf(false) }
    var showSlashModelDrawer by remember { mutableStateOf(false) }

    if (showSlashPermissionDrawer && slashExecution != null && slashExecution.isCodex) {
        com.kiyori.ui.engines.CodexPermissionDrawer(
            visible = true,
            execution = slashExecution,
            onDismiss = { showSlashPermissionDrawer = false },
        )
    }
    if (showSlashModelDrawer && slashExecution != null) {
        var tabEngine by remember(slashExecution.chatId) { mutableStateOf(slashExecution.engineId) }
        val modelConfigManager = remember(context) { com.kiyori.data.preferences.ModelConfigManager(context) }
        val functionalConfigManager = remember(context) { com.ai.assistance.operit.data.preferences.FunctionalConfigManager(context) }
        val slashConfigSummaries by remember(modelConfigManager) {
            modelConfigManager.configSummariesFlow
        }.collectAsState(initial = emptyList())
        val slashMappings by remember(functionalConfigManager) {
            functionalConfigManager.functionConfigMappingWithIndexFlow
        }.collectAsState(initial = emptyMap())
        val slashMapping = slashMappings[com.ai.assistance.operit.data.model.FunctionType.CHAT]
            ?: com.ai.assistance.operit.data.preferences.FunctionConfigMapping(
                com.ai.assistance.operit.data.preferences.FunctionalConfigManager.DEFAULT_CONFIG_ID,
                0,
            )
        com.kiyori.ui.components.KiyoriModalBottomDrawer(
            onDismissRequest = { showSlashModelDrawer = false },
        ) { dismissDrawer ->
            KiyoriDrawerScaffold(
                title = stringResource(R.string.ex_title),
                onClose = dismissDrawer,
                compact = true,
                showScrollHandle = true,
                headerAction = {
                    com.kiyori.ui.components.KiyoriActiveRuntimeChip(
                        engineId = slashExecution.engineId,
                    )
                },
            ) {
                com.kiyori.ui.engines.EngineTabs(
                    execution = slashExecution,
                    selectedEngine = tabEngine,
                    onSelectEngine = { tabEngine = it },
                    close = dismissDrawer,
                )
                if (tabEngine == com.kiyori.capability.engines.EngineId.KIYORI &&
                    !slashExecution.isQuarantined && !slashExecution.unknownEngine
                ) {
                    val effectiveMap = slashExecution.mapping ?: slashMapping
                    val isActiveKiyoriStandard = slashExecution.isKiyori && slashExecution.choice.fundingKind != "chatgpt_plan"
                    val canSwitchToKiyori = slashExecution.editable || (!isActiveKiyoriStandard && slashExecution.branch != null)
                    val totalSlashModels = slashConfigSummaries.sumOf {
                        com.ai.assistance.operit.data.model.getModelList(it.modelName).size
                    }
                    com.kiyori.ui.engines.RuntimeSectionCard(
                        title = stringResource(R.string.model),
                        icon = Icons.Outlined.AutoAwesome,
                        accentColor = com.kiyori.design.theme.KiyoriSemanticTone.BLUE.resolveColors().icon,
                        badgeText = if (totalSlashModels > 0) "$totalSlashModels" else null,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            slashConfigSummaries.forEach { cfg ->
                                val models = com.ai.assistance.operit.data.model.getModelList(cfg.modelName)
                                val validIdx = com.ai.assistance.operit.data.model.getValidModelIndex(cfg.modelName, effectiveMap.modelIndex)
                                models.forEachIndexed { idx, modelName ->
                                    val isSel = isActiveKiyoriStandard &&
                                        cfg.id == effectiveMap.configId &&
                                        idx == validIdx
                                    com.kiyori.ui.engines.UnifiedModelRowItem(
                                        title = modelName,
                                        subtitle = cfg.name,
                                        iconKind = if (cfg.apiProviderType == com.ai.assistance.operit.data.model.ApiProviderType.MNN ||
                                            cfg.apiProviderType == com.ai.assistance.operit.data.model.ApiProviderType.LLAMA_CPP
                                        ) {
                                            com.kiyori.capability.engines.ModelRowIconKind.DEVICE
                                        } else {
                                            com.kiyori.capability.engines.ModelRowIconKind.CLOUD
                                        },
                                        selected = isSel,
                                        enabled = canSwitchToKiyori,
                                        engineId = com.kiyori.capability.engines.EngineId.KIYORI,
                                        onClick = {
                                            if (isSel) {
                                                dismissDrawer()
                                            } else {
                                                slashExecution.native(cfg.id, idx, modelName) { dismissDrawer() }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    AnimatedVisibility(
        visible = showMentionSuggestionPanel,
        enter = fadeIn(animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion)),
        exit = fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion)),
    ) {
        CompositionLocalProvider(com.kiyori.ui.engines.LocalConversationExecution provides slashExecution) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier =
                    Modifier
                        .matchParentSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = actualViewModel::hideMentionSuggestionPanel,
                        ),
            )
            MentionSuggestionPanel(
                modifier =
                    Modifier
                        .padding(start = 12.dp, end = 12.dp, bottom = bottomPaddingForSelector + 8.dp)
                        .graphicsLayer { translationY = -inputBarTranslationYPxProvider() }
                        .then(
                            if (reducedMotion) {
                                Modifier
                            } else {
                                Modifier.animateEnterExit(
                                    enter = slideInVertically(
                                        animationSpec = KiyoriMotion.standardEffectsSpec(false),
                                    ) { it / 4 },
                                    exit = slideOutVertically(
                                        animationSpec = KiyoriMotion.fastEffectsSpec(false),
                                    ) { it / 4 },
                                )
                            }
                        ),
                viewModel = actualViewModel,
                onFileSelected = { relativePath ->
                    actualViewModel.selectMentionWorkspaceEntry(relativePath)
                },
                onPackageSelected = actualViewModel::selectMentionPackage,
                onEngineSlashCommandSelected = { cmd ->
                    // Consume only the active `/query` fragment, keeping surrounding text and attachments.
                    val currentVal = actualViewModel.userMessage.value
                    val (updatedText, newCursor) = com.kiyori.feature.chat.components.style.input.common.EngineSlashCommands
                        .consumeSlashToken(currentVal.text, currentVal.selection.start)
                    actualViewModel.updateUserMessage(
                        currentVal.copy(
                            text = updatedText,
                            selection = androidx.compose.ui.text.TextRange(newCursor),
                        ),
                    )
                    actualViewModel.hideMentionSuggestionPanel()
                    when (cmd.action) {
                        com.kiyori.feature.chat.components.style.input.common.EngineSlashActionKind.OPEN_MODEL_PANEL -> {
                            showSlashModelDrawer = true
                        }
                        com.kiyori.feature.chat.components.style.input.common.EngineSlashActionKind.OPEN_PERMISSION_DRAWER -> {
                            showSlashPermissionDrawer = true
                        }
                        com.kiyori.feature.chat.components.style.input.common.EngineSlashActionKind.OPEN_CONTEXT_STATS -> {
                            actualViewModel.showToast("请点击顶栏右上角统计图标查看完整上下文与压缩记录")
                        }
                        com.kiyori.feature.chat.components.style.input.common.EngineSlashActionKind.COMPACT_THREAD -> {
                            val chatId = currentChatId
                            if (!chatId.isNullOrBlank()) {
                                scope.launch {
                                    val rec = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        engineAssembly.compactCodexChatDetailed(chatId)
                                    }
                                    val msg = when (rec?.phase) {
                                        com.kiyori.runtime.engines.codex.CompactionPhase.COMPLETED -> "Codex 上下文压缩已完成"
                                        com.kiyori.runtime.engines.codex.CompactionPhase.UNVERIFIED -> "压缩状态待核对"
                                        com.kiyori.runtime.engines.codex.CompactionPhase.REJECTED,
                                        com.kiyori.runtime.engines.codex.CompactionPhase.FAILED -> rec.detail ?: "当前无法压缩"
                                        else -> "当前无法压缩，请稍后重试"
                                    }
                                    actualViewModel.showToast(msg)
                                }
                            }
                        }
                    }
                },
            )
        }
        }
    }
}

internal data class ChatGlassSamplingPlan(
    val captureBackgroundForLiquidGlass: Boolean,
    val captureChatContentForLiquidGlass: Boolean,
    val captureBackgroundForBubbleWaterGlass: Boolean,
    val captureForInputWaterGlass: Boolean,
) {
    val needsBackgroundSamplingLayer: Boolean
        get() =
            captureBackgroundForLiquidGlass ||
                captureBackgroundForBubbleWaterGlass ||
                captureForInputWaterGlass
}

internal fun resolveChatGlassSamplingPlan(
    chatStyle: ChatStyle,
    chatInputTransparent: Boolean,
    chatInputLiquidGlass: Boolean,
    chatInputWaterGlass: Boolean,
    cursorUserBubbleLiquidGlass: Boolean,
    cursorUserBubbleWaterGlass: Boolean,
    bubbleUserBubbleLiquidGlass: Boolean,
    bubbleUserBubbleWaterGlass: Boolean,
    bubbleAiBubbleLiquidGlass: Boolean,
    bubbleAiBubbleWaterGlass: Boolean,
    liquidGlassSupported: Boolean,
    waterGlassSupported: Boolean,
    isOccludedByFullscreenOverlay: Boolean = false,
): ChatGlassSamplingPlan {
    if (isOccludedByFullscreenOverlay) {
        return ChatGlassSamplingPlan(
            captureBackgroundForLiquidGlass = false,
            captureChatContentForLiquidGlass = false,
            captureBackgroundForBubbleWaterGlass = false,
            captureForInputWaterGlass = false,
        )
    }

    val effectiveInputWaterGlass =
        waterGlassSupported && chatInputTransparent && chatInputWaterGlass
    val effectiveInputLiquidGlass =
        liquidGlassSupported &&
            chatInputTransparent &&
            chatInputLiquidGlass &&
            !chatInputWaterGlass

    val effectiveBubbleWaterGlass =
        waterGlassSupported &&
            when (chatStyle) {
                ChatStyle.CURSOR -> cursorUserBubbleWaterGlass
                ChatStyle.BUBBLE -> bubbleUserBubbleWaterGlass || bubbleAiBubbleWaterGlass
            }
    val effectiveBubbleLiquidGlass =
        liquidGlassSupported &&
            when (chatStyle) {
                ChatStyle.CURSOR -> cursorUserBubbleLiquidGlass && !cursorUserBubbleWaterGlass
                ChatStyle.BUBBLE ->
                    (bubbleUserBubbleLiquidGlass && !bubbleUserBubbleWaterGlass) ||
                        (bubbleAiBubbleLiquidGlass && !bubbleAiBubbleWaterGlass)
            }

    return ChatGlassSamplingPlan(
        captureBackgroundForLiquidGlass = effectiveBubbleLiquidGlass || effectiveInputLiquidGlass,
        captureChatContentForLiquidGlass = effectiveInputLiquidGlass,
        captureBackgroundForBubbleWaterGlass = effectiveBubbleWaterGlass,
        captureForInputWaterGlass = effectiveInputWaterGlass,
    )
}
