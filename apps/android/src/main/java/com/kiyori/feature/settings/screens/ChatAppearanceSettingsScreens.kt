package com.kiyori.feature.settings.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardReturn
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsRow
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsSection
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.ToolCollapseMode
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.settings.workspace.AssistantSections
import com.kiyori.ui.components.settings.workspace.KiyoriSettingsChoiceChipsRow
import com.kiyori.feature.settings.screens.theme.ThemeSettingsBackgroundTab
import com.kiyori.feature.settings.screens.theme.ThemeSettingsChatTab
import com.kiyori.feature.settings.screens.theme.ThemeSettingsFontTab
import com.kiyori.feature.settings.screens.theme.ThemeSettingsFooter
import com.kiyori.feature.settings.screens.theme.ThemeSettingsInputTab
import com.kiyori.feature.settings.screens.theme.ThemeSettingsInterfaceTab
import com.kiyori.feature.settings.screens.theme.ThemeSettingsSchemesTab
import com.kiyori.feature.settings.screens.theme.ThemeSettingsShared
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Composable
private fun rememberChatAppearanceShared(
    onFeedback: (String) -> Unit,
): Pair<ThemeSettingsShared, () -> Unit> {
    val context = LocalContext.current
    val resources = LocalResources.current
    val preferencesManager = remember(context) { UserPreferencesManager.getInstance(context) }
    val displayPreferencesManager = remember(context) { DisplayPreferencesManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    val characterCardManager = remember(context) { CharacterCardManager.getInstance(context) }
    val characterGroupCardManager = remember(context) { CharacterGroupCardManager.getInstance(context) }
    val activePromptManager = remember(context) { ActivePromptManager.getInstance(context) }

    val activePrompt by activePromptManager.activePromptFlow.collectAsState(
        initial = ActivePrompt.CharacterCard(CharacterCardManager.DEFAULT_CHARACTER_CARD_ID),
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
        activeCharacterCard?.id?.let { preferencesManager.getAiAvatarForCharacterCardFlow(it) }
            ?: flowOf(null)
    }.collectAsState(initial = null)
    val activeGroupAvatarUri by remember(activeCharacterGroup?.id) {
        activeCharacterGroup?.id?.let { preferencesManager.getAiAvatarForCharacterGroupFlow(it) }
            ?: flowOf(null)
    }.collectAsState(initial = null)

    val writes = remember { Mutex() }
    var showResetConfirmation by remember(activePrompt) { mutableStateOf(false) }
    var resetInProgress by remember { mutableStateOf(false) }
    var resetFailed by remember { mutableStateOf(false) }

    // 防止延迟回调（如选图器返回）误写到已切换的新角色/群组上。
    suspend fun requireCurrentTarget() {
        check(activePromptManager.activePromptFlow.first() == activePrompt)
    }

    fun saveThemeSettingsWithCharacterCard(saveAction: suspend () -> Unit) {
        if (resetInProgress) return
        scope.launch {
            try {
                writes.withLock {
                    requireCurrentTarget()
                    saveAction()
                    requireCurrentTarget()
                    when (val prompt = activePrompt) {
                        is ActivePrompt.CharacterGroup ->
                            preferencesManager.saveCurrentThemeToCharacterGroup(prompt.id)
                        is ActivePrompt.CharacterCard ->
                            preferencesManager.saveCurrentThemeToCharacterCard(prompt.id)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e("ChatAppearance", "Theme write failed (${error.javaClass.simpleName})")
                onFeedback(resources.getString(R.string.kiyori_settings_operation_failed))
            }
        }
    }

    val shared = ThemeSettingsShared(
        context = context,
        preferencesManager = preferencesManager,
        displayPreferencesManager = displayPreferencesManager,
        scope = scope,
        activePrompt = activePrompt,
        activeCharacterCard = activeCharacterCard,
        activeCharacterGroup = activeCharacterGroup,
        activeThemeTargetName = activeCharacterGroup?.name ?: activeCharacterCard?.name,
        activeThemeTargetAvatarUri = activeGroupAvatarUri ?: activeCardAvatarUri,
        isGroupThemeTarget = activePrompt is ActivePrompt.CharacterGroup,
        saveThemeSettingsWithCharacterCard = ::saveThemeSettingsWithCharacterCard,
        onFeedback = onFeedback,
    )

    if (showResetConfirmation) {
        KiyoriConfirmDialog(
            onDismiss = { if (!resetInProgress) showResetConfirmation = false },
            title = stringResource(R.string.theme_reset),
            message = stringResource(
                if (resetFailed) R.string.kiyori_settings_operation_failed
                else R.string.kiyori_theme_reset_confirm,
            ),
            destructive = true,
            busy = resetInProgress,
            confirmText = stringResource(R.string.reset),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                resetInProgress = true
                resetFailed = false
                scope.launch {
                    try {
                        writes.withLock {
                            requireCurrentTarget()
                            preferencesManager.resetThemeSettings()
                            when (val prompt = activePrompt) {
                                is ActivePrompt.CharacterGroup -> preferencesManager.deleteCharacterGroupTheme(prompt.id)
                                is ActivePrompt.CharacterCard -> preferencesManager.deleteCharacterCardTheme(prompt.id)
                            }
                        }
                        showResetConfirmation = false
                        onFeedback(resources.getString(R.string.theme_saved))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        AppLogger.e("ChatAppearance", "Theme reset failed", error)
                        resetFailed = true
                    } finally {
                        resetInProgress = false
                    }
                }
            },
        )
    }

    return shared to {
        resetFailed = false
        showResetConfirmation = true
    }
}

/**
 * 对话样式（对齐定稿 §4.4）：
 * - 样式：气泡/经典样式、配色与头像（按角色/群组隔离）+ 「所有对话」工具调用折叠三态（DisplayPreferencesManager）；
 * - 方案库：预览与应用方案（默认仅应用对话样式，可选同时应用全局明暗与字号）。
 */
@Composable
fun ChatStyleSettingsScreen(
    onBackPressed: () -> Unit,
    initialAnchor: KiyoriSettingsAnchor? = null,
) {
    val feedback = rememberKiyoriSnackbarFeedback()
    val (shared, onRequestReset) = rememberChatAppearanceShared(feedback::show)
    val cardColors = CardDefaults.cardColors(containerColor = kiyoriMistBackdropColors().cardFill)
    var selectedTab by rememberSaveable {
        mutableIntStateOf(if (initialAnchor == KiyoriSettingsAnchor.STYLE_SCHEMES) 1 else 0)
    }
    val scrollState = rememberScrollState()
    val toolCollapseMode by shared.displayPreferencesManager.toolCollapseMode.collectAsState(initial = ToolCollapseMode.ALL)

    LaunchedEffect(initialAnchor) {
        when (initialAnchor) {
            KiyoriSettingsAnchor.STYLE_TOOL_COLLAPSE -> {
                selectedTab = 0
                scrollState.animateScrollTo(scrollState.maxValue)
            }
            KiyoriSettingsAnchor.STYLE_SCHEMES -> {
                selectedTab = 1
                scrollState.animateScrollTo(0)
            }
            else -> Unit
        }
    }

    KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.agent_row_chat_style),
        onBack = onBackPressed,
        snackbarHostState = feedback.hostState,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            AssistantSections(
                titles = listOf("样式", "方案库"),
                selected = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                key(shared.activePrompt) {
                    if (selectedTab == 0) {
                        ThemeSettingsChatTab(shared, cardColors, scrollState, footerContent = {})
                        KiyoriHubSettingsSection(
                            title = "所有对话",
                            footer = "工具调用折叠策略对所有对话生效，不随角色卡单独隔离。",
                            modifier = Modifier
                                .padding(horizontal = 0.dp)
                                .kiyoriSpotAnchor(KiyoriSettingsAnchor.STYLE_TOOL_COLLAPSE),
                        ) {
                            KiyoriSettingsChoiceChipsRow(
                                title = stringResource(R.string.tool_collapse_mode_title),
                                description = stringResource(R.string.tool_collapse_mode_desc),
                                options = listOf(
                                    ToolCollapseMode.READ_ONLY to stringResource(R.string.tool_collapse_mode_read_only),
                                    ToolCollapseMode.ALL to stringResource(R.string.tool_collapse_mode_all),
                                    ToolCollapseMode.FULL to stringResource(R.string.tool_collapse_mode_full),
                                ),
                                selected = toolCollapseMode,
                                onSelect = { selectedMode ->
                                    shared.scope.launch {
                                        shared.displayPreferencesManager.saveDisplaySettings(toolCollapseMode = selectedMode)
                                    }
                                },
                            )
                        }
                        ThemeSettingsFooter(onReset = onRequestReset)
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .kiyoriSpotAnchor(KiyoriSettingsAnchor.STYLE_SCHEMES),
                        ) {
                            ThemeSettingsSchemesTab(shared)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    }
}

/**
 * 对话背景（对齐定稿 §4.4）：图片/视频背景、循环播放、透明度与玻璃质感，保留角色绑定与 ExoPlayer 生命周期清理。
 */
@Composable
fun ChatBackgroundSettingsScreen(
    onBackPressed: () -> Unit,
) {
    val resources = LocalResources.current
    val feedback = rememberKiyoriSnackbarFeedback()
    val (shared, _) = rememberChatAppearanceShared(feedback::show)
    val cardColors = CardDefaults.cardColors(containerColor = kiyoriMistBackdropColors().cardFill)
    val scrollState = rememberScrollState()
    val showSaved = { feedback.show(resources.getString(R.string.theme_saved)) }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.agent_row_chat_background),
        onBack = onBackPressed,
        snackbarHostState = feedback.hostState,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            key(shared.activePrompt) {
                ThemeSettingsBackgroundTab(shared, cardColors, scrollState, showSaved)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/**
 * 输入框与顶栏（对齐定稿 §4.4）：复用 ThemeSettingsInputTab 与 ThemeSettingsInterfaceTab，并提供回车发送快捷跳转。
 */
@Composable
fun ChatChromeSettingsScreen(
    onBackPressed: () -> Unit,
    initialAnchor: KiyoriSettingsAnchor? = null,
    onOpenInteraction: () -> Unit = {},
) {
    val feedback = rememberKiyoriSnackbarFeedback()
    val (shared, _) = rememberChatAppearanceShared(feedback::show)
    val cardColors = CardDefaults.cardColors(containerColor = kiyoriMistBackdropColors().cardFill)
    var selectedTab by rememberSaveable {
        mutableIntStateOf(if (initialAnchor == KiyoriSettingsAnchor.CHROME_TOPBAR) 1 else 0)
    }
    val scrollState = rememberScrollState()

    LaunchedEffect(initialAnchor) {
        when (initialAnchor) {
            KiyoriSettingsAnchor.CHROME_INPUT -> {
                selectedTab = 0
                scrollState.animateScrollTo(0)
            }
            KiyoriSettingsAnchor.CHROME_TOPBAR -> {
                selectedTab = 1
                scrollState.animateScrollTo(0)
            }
            else -> Unit
        }
    }

    KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.agent_row_chat_chrome),
        onBack = onBackPressed,
        snackbarHostState = feedback.hostState,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            AssistantSections(
                titles = listOf("输入框", "顶栏与消息信息"),
                selected = selectedTab,
                onSelect = { selectedTab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                key(shared.activePrompt) {
                    if (selectedTab == 0) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .kiyoriSpotAnchor(KiyoriSettingsAnchor.CHROME_INPUT),
                        ) {
                            ThemeSettingsInputTab(shared)
                        }
                        KiyoriHubSettingsSection(
                            title = "相关交互",
                            footer = "回车键发送、长粘贴转文件与新对话启动位于「对话与输入」。",
                        ) {
                            KiyoriHubSettingsRow(
                                title = stringResource(R.string.agent_row_interaction),
                                subtitle = "管理回车发送与粘贴行为",
                                icon = Icons.Outlined.KeyboardReturn,
                                tinted = false,
                                onClick = onOpenInteraction,
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .kiyoriSpotAnchor(KiyoriSettingsAnchor.CHROME_TOPBAR),
                        ) {
                            ThemeSettingsInterfaceTab(shared, cardColors)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
    }
}

/**
 * 全局字体（对齐定稿 §2.3）：仅写入全局字体家族、自定义字体文件与全局字号缩放，不进入角色卡主题。
 */
@Composable
fun GlobalFontSettingsScreen(
    onBackPressed: () -> Unit,
) {
    val resources = LocalResources.current
    val feedback = rememberKiyoriSnackbarFeedback()
    val (shared, _) = rememberChatAppearanceShared(feedback::show)
    val scrollState = rememberScrollState()
    val showSaved = { feedback.show(resources.getString(R.string.theme_saved)) }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.appearance_row_global_font),
        onBack = onBackPressed,
        snackbarHostState = feedback.hostState,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ThemeSettingsFontTab(shared, showSaved)
            Spacer(Modifier.height(12.dp))
        }
    }
}
