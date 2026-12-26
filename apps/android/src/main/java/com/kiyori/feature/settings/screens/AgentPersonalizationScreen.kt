package com.kiyori.feature.settings.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.kiyori.ui.components.settings.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.ui.components.settings.hub.KiyoriHubRowDivider
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsRow
import com.kiyori.ui.components.settings.hub.KiyoriHubSettingsSection
import com.kiyori.ui.components.settings.hub.KiyoriHubSwitchRow
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.VisualAnswerDensity
import com.kiyori.data.preferences.WaifuPreferences
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.settings.workspace.KiyoriSettingsChoiceChipsRow
import com.kiyori.platform.util.FileUtils
import com.kiyori.runtime.extensions.plugins.visualanswer.NativeVisualAnswerPlugin
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * 个性化聚合页（对齐定稿 §4.2）：
 * - 关于你：称呼（DisplayPreferencesManager.globalUserName）、全局头像（globalUserAvatarUri）、个人偏好文档（user.md）；
 * - 回答表现：可视化回答开关与密度（委托 NativeVisualAnswerPlugin 可观察串行写入，保留单聊覆盖语义）、拟人回复与表情；
 * - 角色与形象：角色卡与提示词、虚拟形象。
 */
@Composable
internal fun AgentPersonalizationScreen(
    onOpenUserProfileDoc: () -> Unit,
    onOpenWaifuMode: () -> Unit,
    onOpenModelPrompts: () -> Unit,
    onOpenAvatar: () -> Unit,
    initialAnchor: KiyoriSettingsAnchor? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val colors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val displayPrefs = remember(context) { DisplayPreferencesManager.getInstance(context.applicationContext) }
    val waifuPrefs = remember(context) { WaifuPreferences.getInstance(context.applicationContext) }
    val activePromptManager = remember(context) { ActivePromptManager.getInstance(context.applicationContext) }
    val characterCardManager = remember(context) { CharacterCardManager.getInstance(context.applicationContext) }
    val characterGroupCardManager = remember(context) { CharacterGroupCardManager.getInstance(context.applicationContext) }

    val globalUserName by displayPrefs.globalUserName.collectAsState(initial = null)
    val globalUserAvatarUri by displayPrefs.globalUserAvatarUri.collectAsState(initial = null)
    val enableVisualAnswers by displayPrefs.enableVisualAnswers.collectAsState(initial = true)
    val visualAnswerDensity by displayPrefs.visualAnswerDensity.collectAsState(initial = VisualAnswerDensity.AUTO)
    val waifuEnabled by waifuPrefs.enableWaifuModeFlow.collectAsState(initial = false)
    val activePrompt by activePromptManager.activePromptFlow.collectAsState(
        initial = ActivePrompt.CharacterCard(CharacterCardManager.DEFAULT_CHARACTER_CARD_ID),
    )
    val activeCharacter by remember(activePrompt) {
        when (val p = activePrompt) {
            is ActivePrompt.CharacterCard -> characterCardManager.getCharacterCardFlow(p.id)
            is ActivePrompt.CharacterGroup -> flowOf(null)
        }
    }.collectAsState(initial = null)
    val activeGroup by remember(activePrompt) {
        when (val p = activePrompt) {
            is ActivePrompt.CharacterGroup -> characterGroupCardManager.getCharacterGroupCardFlow(p.id)
            is ActivePrompt.CharacterCard -> flowOf(null)
        }
    }.collectAsState(initial = null)
    val activePromptName = (activeGroup?.name ?: activeCharacter?.name)?.takeIf(String::isNotBlank)

    var userNameInput by rememberSaveable { mutableStateOf("") }
    var userNameDirty by rememberSaveable { mutableStateOf(false) }
    var savingUserName by remember { mutableStateOf(false) }
    var savingVisual by remember { mutableStateOf(false) }

    LaunchedEffect(globalUserName) {
        val persisted = globalUserName.orEmpty()
        if (!userNameDirty) {
            userNameInput = persisted
        } else if (persisted == userNameInput) {
            userNameDirty = false
        }
    }

    val savedMsg = stringResource(R.string.settings_saved_message)
    val failedMsg = stringResource(R.string.kiyori_settings_operation_failed)

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    val internal = FileUtils.copyFileToInternalStorage(context, uri, "global_user_avatar")
                    if (internal != null) {
                        displayPrefs.saveDisplaySettings(globalUserAvatarUri = internal.toString())
                        snackbarHostState.showSnackbar(savedMsg)
                    } else {
                        snackbarHostState.showSnackbar(failedMsg)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    snackbarHostState.showSnackbar(failedMsg)
                }
            }
        }
    }

    var anchorScrolled by rememberSaveable(initialAnchor) { mutableStateOf(false) }
    LaunchedEffect(initialAnchor, anchorScrolled) {
        if (!anchorScrolled && initialAnchor != null) {
            anchorScrolled = true
            val index = when (initialAnchor) {
                KiyoriSettingsAnchor.PERSONALIZATION_USER_NAME -> 0
                KiyoriSettingsAnchor.PERSONALIZATION_VISUAL_ANSWERS -> 1
                else -> -1
            }
            if (index >= 0) {
                listState.animateScrollToItem(index)
            }
        }
    }

    val isUserNameChanged = userNameInput != globalUserName.orEmpty()

    KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.agent_row_personalization),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        snackbarHostState = snackbarHostState,
        listState = listState,
        modifier = modifier,
    ) {
        item(key = "persona_about_you") {
            KiyoriHubSettingsSection(
                title = "关于你",
                footer = "称呼与全局头像用于未单独指定头像的对话；个人偏好文档（user.md）独立保存，不会与称呼互相覆盖。",
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .kiyoriSpotAnchor(KiyoriSettingsAnchor.PERSONALIZATION_USER_NAME)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    KiyoriOutlinedTextField(
                        value = userNameInput,
                        onValueChange = {
                            userNameInput = it
                            userNameDirty = true
                        },
                        label = { Text(stringResource(R.string.global_user_name)) },
                        supportingText = if (isUserNameChanged) {
                            { Text(stringResource(R.string.ki_display_unsaved_hint)) }
                        } else {
                            null
                        },
                        singleLine = true,
                        enabled = !savingUserName,
                        modifier = Modifier.fillMaxWidth(),
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                        trailingIcon = {
                            if (isUserNameChanged) {
                                IconButton(
                                    enabled = !savingUserName,
                                    onClick = {
                                        savingUserName = true
                                        scope.launch {
                                            try {
                                                displayPrefs.saveDisplaySettings(globalUserName = userNameInput)
                                                userNameDirty = false
                                                snackbarHostState.showSnackbar(savedMsg)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                snackbarHostState.showSnackbar(failedMsg)
                                            } finally {
                                                savingUserName = false
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.Save, contentDescription = stringResource(R.string.save))
                                }
                            } else if (userNameInput.isNotEmpty()) {
                                IconButton(
                                    enabled = !savingUserName,
                                    onClick = {
                                        savingUserName = true
                                        scope.launch {
                                            try {
                                                displayPrefs.saveDisplaySettings(globalUserName = "")
                                                userNameInput = ""
                                                userNameDirty = false
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                snackbarHostState.showSnackbar(failedMsg)
                                            } finally {
                                                savingUserName = false
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.Clear, contentDescription = stringResource(R.string.clear))
                                }
                            }
                        },
                    )
                }
                KiyoriHubRowDivider(hasLeadingIcon = false)
                KiyoriHubSettingsRow(
                    title = "全局头像",
                    subtitle = "用于未单独指定头像的对话",
                    icon = Icons.Outlined.AccountCircle,
                    tinted = false,
                    value = if (globalUserAvatarUri.isNullOrBlank()) null else "已设置",
                    onClick = { avatarPicker.launch("image/*") },
                )
                if (!globalUserAvatarUri.isNullOrBlank()) {
                    KiyoriHubRowDivider(hasLeadingIcon = true)
                    KiyoriHubSettingsRow(
                        title = "清除全局头像",
                        icon = Icons.Outlined.Clear,
                        tinted = false,
                        danger = true,
                        chevron = false,
                        onClick = {
                            scope.launch {
                                try {
                                    displayPrefs.saveDisplaySettings(globalUserAvatarUri = "")
                                    snackbarHostState.showSnackbar(savedMsg)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    snackbarHostState.showSnackbar(failedMsg)
                                }
                            }
                        },
                    )
                }
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = stringResource(R.string.kiyori_ai_settings_user_profile),
                    subtitle = stringResource(R.string.kiyori_ai_settings_user_profile_desc),
                    icon = Icons.Outlined.Description,
                    tinted = false,
                    onClick = onOpenUserProfileDoc,
                )
            }
        }

        item(key = "persona_replies") {
            KiyoriHubSettingsSection(
                title = "回答表现",
                footer = "此处设置可视化回答的全局默认值；单个对话内仍可单独切换纯文本或图示模式。",
            ) {
                KiyoriHubSwitchRow(
                    title = stringResource(R.string.visual_answers_title),
                    subtitle = stringResource(R.string.visual_answers_desc),
                    icon = Icons.Outlined.AutoAwesome,
                    tinted = false,
                    checked = enableVisualAnswers,
                    enabled = !savingVisual,
                    modifier = Modifier.kiyoriSpotAnchor(KiyoriSettingsAnchor.PERSONALIZATION_VISUAL_ANSWERS),
                    onCheckedChange = { enabled ->
                        if (savingVisual) return@KiyoriHubSwitchRow
                        savingVisual = true
                        scope.launch {
                            try {
                                val result = NativeVisualAnswerPlugin.setEnabled(context, enabled)
                                if (result.isFailure) {
                                    snackbarHostState.showSnackbar(failedMsg)
                                }
                            } finally {
                                savingVisual = false
                            }
                        }
                    },
                )
                AnimatedVisibility(visible = enableVisualAnswers) {
                    Column {
                        KiyoriHubRowDivider(hasLeadingIcon = true)
                        KiyoriSettingsChoiceChipsRow(
                            title = stringResource(R.string.visual_answers_density_title),
                            description = stringResource(R.string.visual_answers_density_desc),
                            options = listOf(
                                VisualAnswerDensity.COMPACT to stringResource(R.string.visual_answers_density_compact),
                                VisualAnswerDensity.AUTO to stringResource(R.string.visual_answers_density_auto),
                                VisualAnswerDensity.RICH to stringResource(R.string.visual_answers_density_rich),
                            ),
                            selected = visualAnswerDensity,
                            enabled = !savingVisual,
                            onSelect = { density ->
                                if (savingVisual) return@KiyoriSettingsChoiceChipsRow
                                savingVisual = true
                                scope.launch {
                                    try {
                                        val result = NativeVisualAnswerPlugin.setDensity(context, density)
                                        if (result.isFailure) {
                                            snackbarHostState.showSnackbar(failedMsg)
                                        }
                                    } finally {
                                        savingVisual = false
                                    }
                                }
                            },
                        )
                    }
                }
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = stringResource(R.string.kiyori_ai_settings_reply_expression),
                    subtitle = stringResource(R.string.kiyori_ai_settings_reply_expression_desc),
                    icon = Icons.Outlined.Forum,
                    tinted = false,
                    value = if (waifuEnabled) stringResource(R.string.kiyori_ai_settings_value_enabled) else null,
                    onClick = onOpenWaifuMode,
                )
            }
        }

        item(key = "persona_roles_avatar") {
            KiyoriHubSettingsSection(
                title = "角色与形象",
            ) {
                KiyoriHubSettingsRow(
                    title = stringResource(R.string.kiyori_ai_settings_prompts_roles),
                    subtitle = stringResource(R.string.kiyori_ai_settings_prompts_roles_desc),
                    icon = Icons.AutoMirrored.Outlined.Chat,
                    tinted = false,
                    value = activePromptName,
                    onClick = onOpenModelPrompts,
                )
                KiyoriHubRowDivider(hasLeadingIcon = true)
                KiyoriHubSettingsRow(
                    title = stringResource(R.string.kiyori_ai_settings_avatar),
                    subtitle = stringResource(R.string.kiyori_ai_settings_avatar_desc),
                    icon = Icons.Outlined.Face,
                    tinted = false,
                    onClick = onOpenAvatar,
                )
            }
        }

        item(key = "persona_spacer") {
            Spacer(Modifier.height(12.dp))
        }
    }
    }
}
