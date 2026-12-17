package com.kiyori.feature.floating.ui.fullscreen.screen

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.preferences.SpeechServicesPreferences
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.AvatarRepository
import com.kiyori.data.repository.AvatarSettings
import com.kiyori.data.repository.getEmotionAnimationMapping
import com.kiyori.data.repository.getMoodAnimationMapping
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.floating.FloatContext
import com.kiyori.feature.floating.FloatingMode
import com.kiyori.feature.floating.ui.fullscreen.components.BottomControlBar
import com.kiyori.feature.floating.ui.fullscreen.components.EditPanel
import com.kiyori.feature.floating.ui.fullscreen.components.MessageDisplay
import com.kiyori.feature.floating.ui.fullscreen.components.WaveVisualizerSection
import com.kiyori.feature.floating.ui.fullscreen.viewmodel.VoiceSessionPhase
import com.kiyori.feature.floating.ui.fullscreen.viewmodel.rememberFloatingFullscreenModeViewModel
import com.kiyori.runtime.avatar.common.control.AvatarSettingKeys
import com.kiyori.runtime.avatar.common.state.AvatarEmotion
import com.kiyori.runtime.avatar.common.view.AvatarView
import com.kiyori.runtime.avatar.impl.factory.AvatarControllerFactoryImpl
import com.kiyori.runtime.avatar.impl.factory.AvatarModelFactoryImpl
import com.kiyori.runtime.avatar.impl.factory.AvatarRendererFactoryImpl
import java.util.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOf

/**
 * 全屏语音对话主屏幕
 */
@Composable
fun FloatingFullscreenMode(floatContext: FloatContext) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val service = floatContext.chatService
    val autoEnterVoiceChat = remember(service) { service?.consumeAutoEnterVoiceChat() == true }
    var autoEnteringVoice by remember(autoEnterVoiceChat) { mutableStateOf(autoEnterVoiceChat) }
    val viewModel = rememberFloatingFullscreenModeViewModel(context, floatContext, coroutineScope, initialWaveActive = autoEnterVoiceChat)

    // 偏好设置
    val preferencesManager = UserPreferencesManager.getInstance(context)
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
    val activeCardAvatarUri by remember(activeCharacterCard?.id) {
        activeCharacterCard?.id?.let { preferencesManager.getAiAvatarForCharacterCardFlow(it) } ?: flowOf(null)
    }.collectAsState(initial = null)
    val activeGroupAvatarUri by remember(activeCharacterGroup?.id) {
        activeCharacterGroup?.id?.let { preferencesManager.getAiAvatarForCharacterGroupFlow(it) } ?: flowOf(null)
    }.collectAsState(initial = null)
    val activeGroupFallbackMemberCardId = remember(activeCharacterGroup?.members) {
        val sortedMembers = activeCharacterGroup?.members?.sortedBy { it.orderIndex }.orEmpty()
        sortedMembers.firstOrNull()?.characterCardId
    }
    val activeGroupFallbackMemberAvatarUri by remember(activeGroupFallbackMemberCardId) {
        activeGroupFallbackMemberCardId?.let { preferencesManager.getAiAvatarForCharacterCardFlow(it) }
            ?: flowOf(null)
    }.collectAsState(initial = null)
    val activeCharacterAvatarUri =
        when (activePrompt) {
            is ActivePrompt.CharacterGroup -> activeGroupAvatarUri ?: activeGroupFallbackMemberAvatarUri
            is ActivePrompt.CharacterCard -> activeCardAvatarUri
        }
    val globalAiAvatarUri by preferencesManager.customAiAvatarUri.collectAsState(initial = null)
    val aiAvatarUri = activeCharacterAvatarUri ?: globalAiAvatarUri

    val avatarModelFactory = remember { AvatarModelFactoryImpl() }
    val avatarRepository = remember { AvatarRepository.getInstance(context, avatarModelFactory) }
    val avatarControllerFactory = remember { AvatarControllerFactoryImpl() }
    val avatarRendererFactory = remember { AvatarRendererFactoryImpl() }
    val currentAvatarModel by avatarRepository.currentAvatar.collectAsState(initial = null)
    val avatarSettings by avatarRepository.settings.collectAsState(initial = AvatarSettings())
    val avatarConfigs by avatarRepository.configs.collectAsState(initial = emptyList())
    val avatarInstanceSettings by avatarRepository.instanceSettings.collectAsState(initial = emptyMap())
    val currentAvatarConfig = remember(avatarConfigs, currentAvatarModel?.id) {
        currentAvatarModel?.let { avatar -> avatarConfigs.find { it.id == avatar.id } }
    }
    val currentAvatarEmotionMapping = remember(currentAvatarConfig) {
        currentAvatarConfig?.getEmotionAnimationMapping().orEmpty()
    }
    val currentAvatarMoodAnimationMapping = remember(currentAvatarConfig) {
        currentAvatarConfig?.getMoodAnimationMapping().orEmpty()
    }
    val currentAvatarSettings = remember(currentAvatarModel?.id, avatarInstanceSettings) {
        currentAvatarModel?.id?.let { avatarId -> avatarInstanceSettings[avatarId] }
    }
    val currentAvatarRuntimeSettings = remember(currentAvatarSettings) {
        currentAvatarSettings?.let { settings ->
            mutableMapOf<String, Any>(
                AvatarSettingKeys.SCALE to settings.scale,
                AvatarSettingKeys.TRANSLATE_X to settings.translateX,
                AvatarSettingKeys.TRANSLATE_Y to settings.translateY
            ).apply {
                settings.customSettings.forEach { (key, value) ->
                    this[key] = value
                }
            }
        }
    }
    val voiceAvatarController = currentAvatarModel?.let { avatarControllerFactory.createController(it) }
    val isVoiceAvatarEnabled =
        avatarSettings.isVoiceCallAvatarEnabled &&
            currentAvatarModel != null &&
            voiceAvatarController != null

    val speechServicesPrefs = remember { SpeechServicesPreferences(context) }
    val ttsCleanerRegexs by speechServicesPrefs.ttsCleanerRegexsFlow.collectAsState(initial = emptyList())

    val wakePrefs = remember { WakeWordPreferences(context.applicationContext) }
    val autoNewChatGroup by wakePrefs.autoNewChatGroupFlow.collectAsState(initial = WakeWordPreferences.DEFAULT_AUTO_NEW_CHAT_GROUP)

    val volumeLevel by viewModel.volumeLevelFlow.collectAsState()

    var pendingSpeechPreview by remember { mutableStateOf<String?>(null) }
    var lastUserMessageTimestampBeforeSpeech by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(viewModel.isRecording, viewModel.userMessage) {
        if (viewModel.isRecording && viewModel.userMessage.isNotBlank()) {
            pendingSpeechPreview = viewModel.userMessage
        }
    }

    LaunchedEffect(viewModel.isRecording) {
        if (viewModel.isRecording) {
            lastUserMessageTimestampBeforeSpeech = floatContext.messages.lastOrNull { it.sender == "user" }?.timestamp
        }
    }

    LaunchedEffect(viewModel.isRecording) {
        if (!viewModel.isRecording && pendingSpeechPreview != null) {
            val snapshot = pendingSpeechPreview
            delay(1500)
            if (pendingSpeechPreview == snapshot) {
                pendingSpeechPreview = null
            }
        }
    }

    LaunchedEffect(floatContext.messages.lastOrNull()?.timestamp, viewModel.isRecording) {
        if (viewModel.isRecording) return@LaunchedEffect
        if (pendingSpeechPreview == null) return@LaunchedEffect
        val lastUser = floatContext.messages.lastOrNull { it.sender == "user" } ?: return@LaunchedEffect
        val beforeTs = lastUserMessageTimestampBeforeSpeech
        if (beforeTs != null && lastUser.timestamp != beforeTs) {
            pendingSpeechPreview = null
        }
    }

    // 监听语音识别结果
    LaunchedEffect(Unit) {
        viewModel.recognitionResultFlow.collectLatest { result ->
            viewModel.handleRecognitionResult(result.text, result.isFinal)
        }
    }

    // 初始化
    LaunchedEffect(Unit) {
        viewModel.initialize(
            autoEnterVoiceChat = autoEnterVoiceChat,
            wakeLaunched = service?.isWakeLaunched() == true
        )
    }

    LaunchedEffect(viewModel.isWaveActive) {
        if (viewModel.isWaveActive) {
            autoEnteringVoice = false
        }
    }

    val latestMessage = floatContext.messages.lastOrNull()

    // 监听最新的AI消息
    LaunchedEffect(latestMessage?.timestamp) {
        viewModel.processAndSpeakAiMessage(
            latestMessage,
            ttsCleanerRegexs
        )
    }

    LaunchedEffect(latestMessage?.timestamp, latestMessage?.contentStream == null) {
        viewModel.handleVoiceAvatarMessage(latestMessage)
    }

    LaunchedEffect(floatContext.inputProcessingState.value, latestMessage?.timestamp, latestMessage?.contentStream == null) {
        viewModel.syncVoiceAvatarWithProcessingState(
            state = floatContext.inputProcessingState.value,
            latestMessage = latestMessage
        )
    }

    LaunchedEffect(voiceAvatarController, currentAvatarEmotionMapping) {
        voiceAvatarController?.updateEmotionAnimationMapping(currentAvatarEmotionMapping)
    }

    LaunchedEffect(voiceAvatarController, currentAvatarMoodAnimationMapping) {
        voiceAvatarController?.updateTriggerAnimationMapping(currentAvatarMoodAnimationMapping)
    }

    LaunchedEffect(voiceAvatarController, currentAvatarRuntimeSettings) {
        currentAvatarRuntimeSettings?.let { settings ->
            voiceAvatarController?.updateSettings(settings)
        }
    }

    LaunchedEffect(voiceAvatarController, isVoiceAvatarEnabled, viewModel.voiceAvatarMotionRequest.sequence) {
        val controller = voiceAvatarController ?: return@LaunchedEffect
        if (!isVoiceAvatarEnabled) {
            return@LaunchedEffect
        }

        val request = viewModel.voiceAvatarMotionRequest
        val triggerName = request.triggerName?.trim().orEmpty()
        if (triggerName.isNotEmpty()) {
            val handled = controller.playTrigger(triggerName, loop = if (request.playOnce) 1 else 0)
            if (handled) {
                if (request.playOnce) {
                    val durationMillis =
                        controller.estimateTriggerDurationMillis(triggerName)
                            ?: controller.estimateEmotionDurationMillis(request.emotion)
                    durationMillis?.let {
                        delay(durationMillis)
                        controller.setEmotion(AvatarEmotion.IDLE)
                    }
                }
                return@LaunchedEffect
            }
        }

        if (request.playOnce) {
            controller.playEmotion(request.emotion, loop = 1)
            controller.estimateEmotionDurationMillis(request.emotion)?.let { durationMillis ->
                delay(durationMillis)
                controller.setEmotion(AvatarEmotion.IDLE)
            }
        } else {
            controller.setEmotion(request.emotion)
        }
    }

    // 清理资源
    DisposableEffect(Unit) {
        onDispose {
            viewModel.cleanup()
        }
    }

    // 监听是否需要自动勾选"圈选识别" (来自圈选识别返回)
    LaunchedEffect(floatContext.currentMode, floatContext.pendingScreenSelection) {
        if (floatContext.currentMode == FloatingMode.FULLSCREEN && floatContext.pendingScreenSelection) {
            viewModel.hasOcrSelection = true
            floatContext.pendingScreenSelection = false
        }
    }

    // ===== 现代化晨雾白（浅色）/ 柔灰暗色（深色）高对比毛玻璃背景 =====
    val effectiveWaveActive = viewModel.isWaveActive || autoEnteringVoice
    val voicePhase = viewModel.voicePhase
    val colorScheme = MaterialTheme.colorScheme
    val isLightSurface = colorScheme.surface.luminance() > 0.5f
    val reducedMotion = rememberKiyoriReducedMotion()
    val systemBlurActive = floatContext.windowState?.fullscreenSystemBlurActive?.value ?: false

    val backdropScrimAlpha by animateFloatAsState(
        targetValue = when {
            autoEnteringVoice -> if (isLightSurface) 0.86f else 0.72f
            systemBlurActive -> if (isLightSurface) 0.84f else 0.74f
            else -> if (isLightSurface) 0.96f else 0.92f
        },
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "fullscreen_scrim_alpha"
    )

    val ambientTint by animateColorAsState(
        targetValue = when (voicePhase) {
            VoiceSessionPhase.LISTENING -> colorScheme.primary
            VoiceSessionPhase.SPEAKING -> colorScheme.secondary
            VoiceSessionPhase.THINKING, VoiceSessionPhase.RECOGNIZING, VoiceSessionPhase.PREPARING -> colorScheme.tertiary
            VoiceSessionPhase.ERROR -> colorScheme.error
            VoiceSessionPhase.PAUSED, VoiceSessionPhase.IDLE -> colorScheme.surfaceVariant
        },
        animationSpec = KiyoriMotion.emphasizedEffectsSpec(reducedMotion),
        label = "voice_ambient_tint"
    )

    val chromeContainer = if (isLightSurface) Color.White.copy(alpha = 0.88f) else Color(0xFF1E2430).copy(alpha = 0.86f)
    val chromeBorder = if (isLightSurface) colorScheme.outlineVariant.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.16f)
    val chromeContent = if (isLightSurface) Color(0xFF141923) else Color(0xFFF2F5FA)
    val chromeMutedContent = if (isLightSurface) Color(0xFF5A6475) else Color(0xFFB4BECE)
    val baseBackdropColor = if (isLightSurface) Color(0xFFF6F8FC) else Color(0xFF11151E)
    val bottomFadeColor = if (isLightSurface) Color(0xFFFFFFFF) else Color(0xFF0A0D14)

    val noiseBitmap = rememberNoiseBitmap()
    val topInsetPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val isBottomBarVisible = viewModel.showBottomControls && !viewModel.isEditMode && !effectiveWaveActive
    val liveCaptionText = if (viewModel.isRecording) viewModel.userMessage else pendingSpeechPreview.orEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(baseBackdropColor.copy(alpha = backdropScrimAlpha))
    ) {
        // 顶部柔和氛围光晕 + 底部柔白/柔暗渐变承托
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to ambientTint.copy(alpha = if (isLightSurface) (if (effectiveWaveActive) 0.14f else 0.08f) else (if (effectiveWaveActive) 0.24f else 0.14f)),
                            0.42f to Color.Transparent,
                            0.85f to bottomFadeColor.copy(alpha = if (isLightSurface) 0.45f else 0.42f),
                            1.0f to bottomFadeColor.copy(alpha = if (isLightSurface) 0.82f else 0.72f)
                        )
                    )
                )
        )

        if (!systemBlurActive && !isLightSurface) {
            Image(
                bitmap = noiseBitmap,
                contentDescription = null,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = 0.04f },
                contentScale = ContentScale.Crop
            )
        }

        // 顶部毛玻璃导航栏：左新建对话 / 中实时状态与引擎胶囊 / 右窗口切换与关闭
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .zIndex(10f)
                .padding(start = 16.dp, end = 16.dp, top = topInsetPadding + 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassHeaderIconButton(
                icon = Icons.Outlined.AddComment,
                contentDescription = stringResource(R.string.new_chat),
                containerColor = chromeContainer,
                borderColor = chromeBorder,
                contentColor = chromeContent,
                onClick = {
                    val group = autoNewChatGroup.trim().ifBlank {
                        WakeWordPreferences.DEFAULT_AUTO_NEW_CHAT_GROUP
                    }
                    floatContext.chatService?.getChatCore()?.createNewChat(
                        group = group,
                        inheritGroupFromCurrent = false
                    )
                    viewModel.onNewChatStarted()
                }
            )

            VoiceStatusHeaderPill(
                phase = voicePhase,
                profileName = viewModel.activeSttProfileName,
                accentColor = ambientTint,
                containerColor = chromeContainer,
                borderColor = chromeBorder,
                contentColor = chromeContent,
                mutedContentColor = chromeMutedContent,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = 8.dp)
            )

            // 右侧胶囊分组按钮
            Surface(
                shape = CircleShape,
                color = chromeContainer,
                border = BorderStroke(1.dp, chromeBorder),
                shadowElevation = if (isLightSurface) 2.dp else 0.dp,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                ) {
                    IconButton(
                        onClick = { floatContext.onModeChange(FloatingMode.WINDOW) },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.floating_back_to_window),
                            tint = chromeContent,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    IconButton(
                        onClick = { floatContext.onModeChange(FloatingMode.VOICE_BALL) },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Chat,
                            contentDescription = stringResource(R.string.floating_shrink_to_ball),
                            tint = chromeContent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            viewModel.cleanup()
                            floatContext.onClose()
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.floating_close_floating_window),
                            tint = chromeContent,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }

        // 主内容区（语音通话模式 vs 文本/按住说话模式）
        AnimatedContent(
            targetState = effectiveWaveActive,
            transitionSpec = {
                fadeIn(animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion)) togetherWith
                    fadeOut(animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion))
            },
            label = "FullscreenModeContent",
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topInsetPadding + 62.dp)
        ) { targetIsWaveActive ->
            if (targetIsWaveActive) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 错误提示卡片（出现识别失败、麦克风异常或配置问题时明确展示并给出操作出口）
                    VoiceErrorBanner(
                        errorMessage = viewModel.voiceErrorMessage,
                        onRetry = { viewModel.retryVoiceCapture() },
                        onSwitchToKeyboard = { viewModel.exitWaveMode() },
                        onDismiss = { viewModel.dismissVoiceError() },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )

                    // 上半部分：动态声波球与虚拟形象
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(if (isVoiceAvatarEnabled) 0.50f else 0.42f),
                        contentAlignment = Alignment.Center
                    ) {
                        val activeWaveSize = if (isVoiceAvatarEnabled) 320.dp else 236.dp
                        val activeAvatarSize = if (isVoiceAvatarEnabled) 250.dp else 112.dp
                        val centerTapTargetSize = if (isVoiceAvatarEnabled) 200.dp else 136.dp

                        WaveVisualizerSection(
                            isWaveActive = viewModel.isWaveActive,
                            isRecording = viewModel.isRecording,
                            showAiLoadingEffect = viewModel.isVoiceCapturePausedForAi && !viewModel.isRecording,
                            volumeLevelFlow = if (viewModel.isWaveActive && viewModel.isRecording) {
                                viewModel.volumeLevelFlow
                            } else {
                                null
                            },
                            aiAvatarUri = aiAvatarUri,
                            avatarContent = if (isVoiceAvatarEnabled) {
                                {
                                    AvatarView(
                                        modifier = Modifier.fillMaxSize(),
                                        model = currentAvatarModel!!,
                                        controller = voiceAvatarController,
                                        rendererFactory = avatarRendererFactory
                                    )
                                }
                            } else {
                                null
                            },
                            clipAvatarContent = false,
                            avatarShape = CircleShape,
                            activeWaveSize = activeWaveSize,
                            activeAvatarSize = activeAvatarSize,
                            voicePhase = voicePhase,
                            onToggleActive = { viewModel.onCenterAvatarClick() },
                            modifier = Modifier.align(Alignment.Center)
                        )

                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(centerTapTargetSize)
                                .zIndex(4f)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    viewModel.onCenterAvatarClick()
                                }
                        )

                        Text(
                            text = stringResource(R.string.voice_call_tap_orb_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = chromeMutedContent,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 4.dp)
                        )
                    }

                    // 中下部：对话消息流
                    MessageDisplay(
                        messages = floatContext.messages,
                        speechPreviewText = "",
                        showSpeechOverlay = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(if (isVoiceAvatarEnabled) 0.50f else 0.58f)
                            .padding(horizontal = 12.dp)
                    )

                    // 独立非遮挡实时识别字幕条
                    AnimatedVisibility(
                        visible = liveCaptionText.isNotBlank(),
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion)
                    ) {
                        LiveSpeechCaptionCard(
                            text = liveCaptionText,
                            canFinishNow = viewModel.isRecording,
                            onFinishNow = { viewModel.finishCurrentUtterance() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }

                    // 空闲退出前 3 秒温和倒计时提示：轻触或说话即可续期，避免突兀退出。
                    val countdownSec = viewModel.inactivityCountdownSeconds
                    AnimatedVisibility(
                        visible = countdownSec != null,
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion)
                    ) {
                        countdownSec?.let { sec ->
                            Surface(
                                onClick = { viewModel.keepSessionAlive() },
                                shape = CircleShape,
                                color = chromeContainer,
                                border = BorderStroke(1.dp, chromeBorder),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "${sec} 秒后自动结束通话 · 说话或轻触继续",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = chromeContent,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }

                    // 语音通话底部控制坞
                    VoiceCallBottomDock(
                        phase = voicePhase,
                        isTtsMuted = viewModel.isStreamingTtsMuted,
                        isMicPaused = viewModel.isMicPaused,
                        onToggleTtsMute = { viewModel.toggleStreamingTtsMuted() },
                        onPrimaryMicAction = {
                            when (voicePhase) {
                                VoiceSessionPhase.ERROR -> viewModel.retryVoiceCapture()
                                VoiceSessionPhase.THINKING, VoiceSessionPhase.SPEAKING -> viewModel.interruptAiAndListen()
                                else -> viewModel.toggleMicPause()
                            }
                        },
                        onSwitchToKeyboard = { viewModel.exitWaveMode() },
                        onEndCall = {
                            viewModel.cleanup()
                            floatContext.onClose()
                        },
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                    )
                }
            } else {
                // 文本 / 按住说话模式
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = if (isBottomBarVisible) 128.dp else 16.dp)
                ) {
                    VoiceErrorBanner(
                        errorMessage = viewModel.voiceErrorMessage,
                        onRetry = { viewModel.enterWaveMode(enableAutoTimeout = false) },
                        onSwitchToKeyboard = null,
                        onDismiss = { viewModel.dismissVoiceError() },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )

                    MessageDisplay(
                        messages = floatContext.messages,
                        speechPreviewText = "",
                        showSpeechOverlay = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    )

                    AnimatedVisibility(
                        visible = liveCaptionText.isNotBlank(),
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion)
                    ) {
                        LiveSpeechCaptionCard(
                            text = liveCaptionText,
                            canFinishNow = false,
                            onFinishNow = {},
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // 编辑面板
        EditPanel(
            visible = viewModel.isEditMode,
            editableText = viewModel.editableText,
            onTextChange = { viewModel.editableText = it },
            onCancel = { viewModel.exitEditMode() },
            onSend = { viewModel.sendEditedMessage() },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        // 底部控制栏（文本 / 按住说话模式）
        BottomControlBar(
            visible = isBottomBarVisible,
            isRecording = viewModel.isRecording,
            isProcessingSpeech = viewModel.isProcessingSpeech,
            showDragHints = viewModel.showDragHints,
            floatContext = floatContext,
            onStartVoiceCapture = { viewModel.startVoiceCapture(autoEndOnSilence = false) },
            onStopVoiceCapture = { isCancel -> viewModel.stopVoiceCapture(isCancel) },
            isWaveActive = viewModel.isWaveActive,
            onToggleWaveMode = {
                if (viewModel.isWaveActive) {
                    viewModel.exitWaveMode()
                } else {
                    viewModel.enterWaveMode(enableAutoTimeout = false)
                }
            },
            onEnterEditMode = { text -> viewModel.enterEditMode(text) },
            onShowDragHintsChange = { viewModel.showDragHints = it },
            userMessage = viewModel.inputText,
            onUserMessageChange = { viewModel.inputText = it },
            attachScreenContent = viewModel.attachScreenContent,
            onAttachScreenContentChange = { viewModel.attachScreenContent = it },
            attachNotifications = viewModel.attachNotifications,
            onAttachNotificationsChange = { viewModel.attachNotifications = it },
            attachLocation = viewModel.attachLocation,
            onAttachLocationChange = { viewModel.attachLocation = it },
            hasOcrSelection = viewModel.hasOcrSelection,
            onHasOcrSelectionChange = { viewModel.hasOcrSelection = it },
            isTtsMuted = viewModel.isStreamingTtsMuted,
            onToggleTtsMute = { viewModel.toggleStreamingTtsMuted() },
            onSendClick = { viewModel.sendInputMessage() },
            isPreparingMessage = viewModel.isPreparingMessage,
            volumeLevel = volumeLevel,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun GlassHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    borderColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = if (containerColor.luminance() > 0.5f) 2.dp else 0.dp,
        modifier = modifier.size(42.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun VoiceStatusHeaderPill(
    phase: VoiceSessionPhase,
    profileName: String,
    accentColor: Color,
    containerColor: Color,
    borderColor: Color,
    contentColor: Color,
    mutedContentColor: Color,
    modifier: Modifier = Modifier
) {
    val label = when (phase) {
        VoiceSessionPhase.IDLE -> stringResource(R.string.voice_call_phase_idle)
        VoiceSessionPhase.PREPARING -> stringResource(R.string.voice_call_phase_preparing)
        VoiceSessionPhase.LISTENING -> stringResource(R.string.voice_call_phase_listening)
        VoiceSessionPhase.RECOGNIZING -> stringResource(R.string.voice_call_phase_recognizing)
        VoiceSessionPhase.THINKING -> stringResource(R.string.voice_call_phase_thinking)
        VoiceSessionPhase.SPEAKING -> stringResource(R.string.voice_call_phase_speaking)
        VoiceSessionPhase.PAUSED -> stringResource(R.string.voice_call_phase_paused)
        VoiceSessionPhase.ERROR -> stringResource(R.string.voice_call_phase_error)
    }

    val isLivePulse = phase == VoiceSessionPhase.LISTENING ||
        phase == VoiceSessionPhase.SPEAKING ||
        phase == VoiceSessionPhase.THINKING ||
        phase == VoiceSessionPhase.PREPARING ||
        phase == VoiceSessionPhase.RECOGNIZING

    val reducedMotion = rememberKiyoriReducedMotion()
    val dotAlpha = if (reducedMotion || !isLivePulse) {
        0.85f
    } else {
        val transition = rememberInfiniteTransition(label = "voice_status_dot")
        val animated by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "status_dot_alpha"
        )
        animated
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = if (containerColor.luminance() > 0.5f) 2.dp else 0.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(if (isLivePulse) dotAlpha else 0.85f)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 132.dp)
            )
            if (profileName.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(10.dp)
                        .background(borderColor)
                )
                Text(
                    text = profileName,
                    style = MaterialTheme.typography.labelSmall,
                    color = mutedContentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 88.dp)
                )
            }
        }
    }
}

@Composable
private fun VoiceErrorBanner(
    errorMessage: String?,
    onRetry: () -> Unit,
    onSwitchToKeyboard: (() -> Unit)?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    AnimatedVisibility(
        visible = !errorMessage.isNullOrBlank(),
        enter = KiyoriMotion.panelEnter(reducedMotion),
        exit = KiyoriMotion.panelExit(reducedMotion),
        modifier = modifier
    ) {
        val colors = MaterialTheme.colorScheme
        Surface(
            shape = KiyoriUiShapes.card,
            color = colors.errorContainer.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, colors.error.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = colors.onErrorContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.speech_stt_error_dismiss),
                            tint = colors.onErrorContainer,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                ) {
                    if (onSwitchToKeyboard != null) {
                        TextButton(onClick = onSwitchToKeyboard) {
                            Text(
                                text = stringResource(R.string.voice_call_action_keyboard),
                                color = colors.onErrorContainer
                            )
                        }
                    }
                    FilledTonalButton(onClick = onRetry, shape = KiyoriUiShapes.control) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.voice_call_action_retry))
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSpeechCaptionCard(
    text: String,
    canFinishNow: Boolean,
    onFinishNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val isLight = colors.surface.luminance() > 0.5f
    Surface(
        shape = KiyoriUiShapes.card,
        color = if (isLight) Color.White.copy(alpha = 0.94f) else Color(0xFF1F2633).copy(alpha = 0.92f),
        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.42f)),
        shadowElevation = if (isLight) 3.dp else 0.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.voice_call_live_caption),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isLight) Color(0xFF141923) else Color(0xFFF2F5FA),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (canFinishNow) {
                Surface(
                    onClick = onFinishNow,
                    shape = CircleShape,
                    color = colors.primary,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Send,
                            contentDescription = stringResource(R.string.voice_call_action_done_speaking),
                            tint = colors.onPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceCallBottomDock(
    phase: VoiceSessionPhase,
    isTtsMuted: Boolean,
    isMicPaused: Boolean,
    onToggleTtsMute: () -> Unit,
    onPrimaryMicAction: () -> Unit,
    onSwitchToKeyboard: () -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val isLight = colors.surface.luminance() > 0.5f
    val reducedMotion = rememberKiyoriReducedMotion()

    val idleButtonBg = if (isLight) Color(0xFFF0F3F9) else Color.White.copy(alpha = 0.14f)
    val idleButtonFg = if (isLight) Color(0xFF1A202C) else Color(0xFFF2F5FA)

    val primaryBg by animateColorAsState(
        targetValue = when (phase) {
            VoiceSessionPhase.ERROR -> colors.errorContainer
            VoiceSessionPhase.PAUSED -> idleButtonBg
            VoiceSessionPhase.THINKING, VoiceSessionPhase.SPEAKING -> colors.secondaryContainer
            else -> colors.primary
        },
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "voice_dock_primary_bg"
    )
    val primaryTint by animateColorAsState(
        targetValue = when (phase) {
            VoiceSessionPhase.ERROR -> colors.onErrorContainer
            VoiceSessionPhase.PAUSED -> idleButtonFg
            VoiceSessionPhase.THINKING, VoiceSessionPhase.SPEAKING -> colors.onSecondaryContainer
            else -> colors.onPrimary
        },
        animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion),
        label = "voice_dock_primary_tint"
    )
    val primaryIcon = when (phase) {
        VoiceSessionPhase.ERROR -> Icons.Outlined.Refresh
        VoiceSessionPhase.THINKING, VoiceSessionPhase.SPEAKING -> Icons.Outlined.Stop
        VoiceSessionPhase.PAUSED -> Icons.Outlined.MicOff
        else -> Icons.Outlined.Mic
    }
    val primaryLabel = when (phase) {
        VoiceSessionPhase.ERROR -> stringResource(R.string.voice_call_action_retry)
        VoiceSessionPhase.THINKING, VoiceSessionPhase.SPEAKING -> stringResource(R.string.voice_call_action_interrupt)
        VoiceSessionPhase.PAUSED -> stringResource(R.string.voice_call_action_resume_mic)
        else -> stringResource(R.string.voice_call_action_pause_mic)
    }

    Surface(
        shape = KiyoriUiShapes.pill,
        color = if (isLight) Color.White.copy(alpha = 0.92f) else Color(0xFF1E2430).copy(alpha = 0.90f),
        border = BorderStroke(1.dp, if (isLight) colors.outlineVariant.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.14f)),
        shadowElevation = if (isLight) 4.dp else 0.dp,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 1. 静音/开启 AI 播报
            DockCircularAction(
                icon = if (isTtsMuted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                contentDescription = stringResource(
                    if (isTtsMuted) R.string.voice_call_action_unmute_tts else R.string.voice_call_action_mute_tts
                ),
                containerColor = if (isTtsMuted) colors.primaryContainer else idleButtonBg,
                contentColor = if (isTtsMuted) colors.onPrimaryContainer else idleButtonFg,
                size = 48.dp,
                onClick = onToggleTtsMute
            )

            // 2. 切换文字/按住说话输入
            DockCircularAction(
                icon = Icons.Outlined.Keyboard,
                contentDescription = stringResource(R.string.voice_call_action_keyboard),
                containerColor = idleButtonBg,
                contentColor = idleButtonFg,
                size = 48.dp,
                onClick = onSwitchToKeyboard
            )

            // 3. 核心语音主控按钮（收音 / 暂停 / 打断 / 重试）
            DockCircularAction(
                icon = primaryIcon,
                contentDescription = primaryLabel,
                containerColor = primaryBg,
                contentColor = primaryTint,
                size = 58.dp,
                iconSize = 26.dp,
                borderColor = if (isMicPaused) colors.outline.copy(alpha = 0.45f) else Color.Transparent,
                onClick = onPrimaryMicAction
            )

            // 4. 挂断并关闭语音对话
            DockCircularAction(
                icon = Icons.Outlined.CallEnd,
                contentDescription = stringResource(R.string.voice_call_action_end_call),
                containerColor = colors.error,
                contentColor = colors.onError,
                size = 48.dp,
                onClick = onEndCall
            )
        }
    }
}

@Composable
private fun DockCircularAction(
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    contentColor: Color,
    size: androidx.compose.ui.unit.Dp,
    iconSize: androidx.compose.ui.unit.Dp = 22.dp,
    borderColor: Color = Color.Transparent,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = containerColor,
        border = if (borderColor != Color.Transparent) BorderStroke(1.dp, borderColor) else null,
        modifier = Modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = contentColor,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun rememberNoiseBitmap(size: Int = 120): ImageBitmap {
    return remember(size) {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val random = Random(0)
        val pixels = IntArray(size * size)
        for (i in pixels.indices) {
            val alpha = 8 + random.nextInt(20)
            pixels[i] = AndroidColor.argb(alpha, 255, 255, 255)
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        bitmap.asImageBitmap()
    }
}
