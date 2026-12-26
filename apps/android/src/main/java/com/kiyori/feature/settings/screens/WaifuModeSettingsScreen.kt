package com.kiyori.feature.settings.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.kiyori.data.preferences.ActivePromptManager
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.CharacterGroupCardManager
import com.kiyori.data.preferences.WaifuPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.AssistantSections
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.settings.KiyoriSettingsSliderRow
import com.kiyori.ui.components.settings.KiyoriSettingsSwitchRow
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaifuModeSettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToCustomEmoji: () -> Unit = {}
) {
    val context = LocalContext.current
    val settingsColors = LocalKiyoriSettingsColors.current
    val operationFailedMessage = stringResource(R.string.kiyori_settings_operation_failed)
    val savedMessage = stringResource(R.string.settings_saved_message)
    val snackbarHostState = remember { SnackbarHostState() }
    val waifuPreferences = remember { WaifuPreferences.getInstance(context) }
    val characterCardManager = remember { CharacterCardManager.getInstance(context) }
    val characterGroupCardManager = remember { CharacterGroupCardManager.getInstance(context) }
    val activePromptManager = remember { ActivePromptManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    val isCurrentScreen = LocalIsCurrentScreen.current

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
    val activeTargetName = activeCharacterGroup?.name ?: activeCharacterCard?.name ?: ""

    val isWaifuModeEnabled = waifuPreferences.enableWaifuModeFlow.collectAsState(initial = false).value
    val savedCharDelay = waifuPreferences.waifuCharDelayFlow.collectAsState(initial = 250).value
    val removePunctuation = waifuPreferences.waifuRemovePunctuationFlow.collectAsState(initial = false).value
    val enableEmoticons = waifuPreferences.waifuEnableEmoticonsFlow.collectAsState(initial = false).value
    val enableSelfie = waifuPreferences.waifuEnableSelfieFlow.collectAsState(initial = false).value
    val enableMergeSend = waifuPreferences.waifuEnableMergeSendFlow.collectAsState(initial = false).value
    val savedMergeSendDelayMs =
        waifuPreferences.waifuMergeSendDelayMsFlow.collectAsState(
            initial = WaifuPreferences.DEFAULT_WAIFU_MERGE_SEND_DELAY_MS
        ).value
    val waifuCustomPrompt = waifuPreferences.waifuCustomPromptFlow.collectAsState(initial = "").value
    val selfiePrompt = waifuPreferences.waifuSelfiePromptFlow.collectAsState(initial = "").value

    var characterDelayDraft by remember { mutableStateOf<Float?>(null) }
    var mergeDelayDraft by remember { mutableStateOf<Float?>(null) }
    val charDelay = characterDelayDraft?.toInt() ?: savedCharDelay
    val mergeSendDelayMs = mergeDelayDraft?.toInt() ?: savedMergeSendDelayMs
    var section by rememberSaveable { mutableIntStateOf(0) }
    var leaving by remember { mutableStateOf(false) }
    val saveMutex = remember { Mutex() }

    val saveSettings: (Boolean, suspend () -> Unit) -> Unit = { notifySaved, saveAction ->
        val targetSnapshot = activePrompt
        scope.launch {
            try {
                saveMutex.withLock {
                    saveAction()
                    when (targetSnapshot) {
                        is ActivePrompt.CharacterGroup -> waifuPreferences.saveCurrentWaifuSettingsToCharacterGroup(targetSnapshot.id)
                        is ActivePrompt.CharacterCard -> waifuPreferences.saveCurrentWaifuSettingsToCharacterCard(targetSnapshot.id)
                    }
                }
                if (notifySaved) {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(savedMessage)
                }
            } catch (cancelled: CancellationException) { throw cancelled } catch (error: Exception) {
                AppLogger.e("WaifuModeSettings", "Unable to save reply settings", error)
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(operationFailedMessage)
            }
        }
    }

    // 文本输入保留本地草稿，避免逐键写入 DataStore 后旧 Flow 值回流覆盖光标/字符。
    var customPromptText by remember(activePrompt) { mutableStateOf(waifuCustomPrompt) }
    var selfiePromptText by remember(activePrompt) { mutableStateOf(selfiePrompt) }
    var customPromptDirty by remember(activePrompt) { mutableStateOf(false) }
    var selfiePromptDirty by remember(activePrompt) { mutableStateOf(false) }

    LaunchedEffect(waifuCustomPrompt) {
        when {
            waifuCustomPrompt == customPromptText -> customPromptDirty = false
            !customPromptDirty -> customPromptText = waifuCustomPrompt
        }
    }
    LaunchedEffect(selfiePrompt) {
        when {
            selfiePrompt == selfiePromptText -> selfiePromptDirty = false
            !selfiePromptDirty -> selfiePromptText = selfiePrompt
        }
    }
    LaunchedEffect(customPromptText, customPromptDirty) {
        if (!customPromptDirty) return@LaunchedEffect
        delay(400)
        if (customPromptText != waifuCustomPrompt) {
            val pending = customPromptText
            saveSettings(false) { waifuPreferences.saveWaifuCustomPrompt(pending) }
        } else {
            customPromptDirty = false
        }
    }
    LaunchedEffect(selfiePromptText, selfiePromptDirty) {
        if (!selfiePromptDirty) return@LaunchedEffect
        delay(400)
        if (selfiePromptText != selfiePrompt) {
            val pending = selfiePromptText
            saveSettings(false) { waifuPreferences.saveWaifuSelfiePrompt(pending) }
        } else {
            selfiePromptDirty = false
        }
    }

    // 返回时先落盘尚在防抖窗口内的草稿，再执行导航；保存后仍沿用现有“同步到当前角色目标”的语义。
    fun flushPromptDraftsAndThen(onDone: () -> Unit) {
        if (leaving) return
        val custom = customPromptText
        val selfie = selfiePromptText
        val saveCustom = customPromptDirty && custom != waifuCustomPrompt
        val saveSelfie = selfiePromptDirty && selfie != selfiePrompt
        if (!saveCustom && !saveSelfie && !saveMutex.isLocked) {
            onDone()
            return
        }
        val targetSnapshot = activePrompt
        leaving = true
        scope.launch {
            try {
                saveMutex.withLock {
                    if (saveCustom) waifuPreferences.saveWaifuCustomPrompt(custom)
                    if (saveSelfie) waifuPreferences.saveWaifuSelfiePrompt(selfie)
                    when (targetSnapshot) {
                        is ActivePrompt.CharacterGroup -> waifuPreferences.saveCurrentWaifuSettingsToCharacterGroup(targetSnapshot.id)
                        is ActivePrompt.CharacterCard -> waifuPreferences.saveCurrentWaifuSettingsToCharacterCard(targetSnapshot.id)
                    }
                }
                if (customPromptText != custom || selfiePromptText != selfie) return@launch
                customPromptDirty = false
                selfiePromptDirty = false
                onDone()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                AppLogger.e("WaifuModeSettings", "Unable to flush reply prompt drafts", error)
                scope.launch { snackbarHostState.showSnackbar(operationFailedMessage) }
            } finally {
                leaving = false
            }
        }
    }
    BackHandler(enabled = isCurrentScreen) {
        flushPromptDraftsAndThen(onNavigateBack)
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_reply_expression),
        onBack = { flushPromptDraftsAndThen(onNavigateBack) },
        snackbarHostState = snackbarHostState,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. 绑定作用域与主开关
            KiyoriSettingsSectionCard(
                title = activeTargetName.ifBlank { stringResource(R.string.kiyori_ai_settings_reply_expression) },
                subtitle = stringResource(R.string.waifu_mode_description),
                icon = Icons.Outlined.Forum,
                iconTone = KiyoriSemanticTone.CYAN,
                footerNote = stringResource(R.string.waifu_mode_explanation)
            ) {
                KiyoriSettingsSwitchRow(
                    title = stringResource(R.string.enable_waifu_mode),
                    description = stringResource(R.string.waifu_mode_toggle_desc),
                    checked = isWaifuModeEnabled,
                    onCheckedChange = { enabled ->
                        saveSettings(true) { waifuPreferences.saveEnableWaifuMode(enabled) }
                    }
                )
            }

            AssistantSections(
                titles = listOf(
                    stringResource(R.string.assistant_ws_pace),
                    stringResource(R.string.assistant_ws_emoji),
                    stringResource(R.string.assistant_ws_selfie),
                    stringResource(R.string.assistant_ws_instructions),
                ),
                selected = section,
            ) { section = it }

            AnimatedVisibility(visible = !isWaifuModeEnabled) {
                AssistantInlineBanner(
                    message = stringResource(R.string.assistant_ws_waifu_locked),
                )
            }

            if (section == 0) {
                KiyoriSettingsSectionCard(
                    title = stringResource(R.string.typing_speed_settings),
                    subtitle = stringResource(R.string.typing_speed_desc),
                    icon = Icons.Outlined.Tune,
                    iconTone = KiyoriSemanticTone.BLUE,
                ) {
                    val charsPerSecond = if (charDelay > 0) 1000f / charDelay else 0f
                    KiyoriSettingsSliderRow(
                        title = stringResource(R.string.typing_speed_settings),
                        description = stringResource(R.string.current_speed_format, charsPerSecond),
                        value = charDelay.toFloat(),
                        valueRange = 200f..1000f,
                        valueLabel = stringResource(R.string.current_delay_format, charDelay),
                        steps = 39,
                        defaultValue = 250f,
                        enabled = isWaifuModeEnabled,
                        onValueChange = { characterDelayDraft = it },
                        onValueChangeFinished = { committed ->
                            characterDelayDraft = null
                            saveSettings(true) { waifuPreferences.saveWaifuCharDelay(committed.toInt()) }
                        },
                        onReset = {
                            characterDelayDraft = null
                            saveSettings(true) { waifuPreferences.saveWaifuCharDelay(250) }
                        }
                    )

                    KiyoriSettingsSectionDivider()

                    KiyoriSettingsSwitchRow(
                        title = stringResource(R.string.waifu_merge_send),
                        description = stringResource(R.string.waifu_merge_send_desc),
                        checked = enableMergeSend,
                        enabled = isWaifuModeEnabled,
                        onCheckedChange = { enabled ->
                            saveSettings(true) { waifuPreferences.saveWaifuEnableMergeSend(enabled) }
                        }
                    )

                    if (enableMergeSend) {
                        KiyoriSettingsSectionDivider()
                        KiyoriSettingsSliderRow(
                            title = stringResource(R.string.waifu_merge_send_delay),
                            description = stringResource(R.string.waifu_merge_send_delay_desc),
                            value = mergeSendDelayMs.toFloat(),
                            valueRange = 500f..10000f,
                            valueLabel = stringResource(R.string.waifu_merge_send_delay_format, mergeSendDelayMs),
                            steps = 94,
                            defaultValue = WaifuPreferences.DEFAULT_WAIFU_MERGE_SEND_DELAY_MS.toFloat(),
                            enabled = isWaifuModeEnabled,
                            onValueChange = { mergeDelayDraft = it },
                            onValueChangeFinished = { committed ->
                                mergeDelayDraft = null
                                saveSettings(true) { waifuPreferences.saveWaifuMergeSendDelayMs(committed.toInt()) }
                            },
                            onReset = {
                                mergeDelayDraft = null
                                saveSettings(true) {
                                    waifuPreferences.saveWaifuMergeSendDelayMs(
                                        WaifuPreferences.DEFAULT_WAIFU_MERGE_SEND_DELAY_MS
                                    )
                                }
                            }
                        )
                    }

                    KiyoriSettingsSectionDivider()

                    KiyoriSettingsSwitchRow(
                        title = stringResource(R.string.remove_punctuation),
                        description = stringResource(R.string.remove_punctuation_desc),
                        checked = removePunctuation,
                        enabled = isWaifuModeEnabled,
                        onCheckedChange = { enabled ->
                            saveSettings(true) { waifuPreferences.saveWaifuRemovePunctuation(enabled) }
                        }
                    )
                }
            } else {
                val title = when (section) {
                    1 -> R.string.assistant_ws_emoji
                    2 -> R.string.enable_selfie_feature
                    else -> R.string.waifu_custom_prompt
                }
                val description = when (section) {
                    1 -> R.string.custom_emoji_desc
                    2 -> R.string.selfie_feature_desc
                    else -> R.string.waifu_custom_prompt_desc
                }
                KiyoriSettingsSectionCard(
                    title = stringResource(title),
                    subtitle = stringResource(description),
                    icon = Icons.Outlined.AutoAwesome,
                    iconTone = KiyoriSemanticTone.PURPLE,
                ) {
                    if (section == 1) {
                        KiyoriSettingsSwitchRow(
                            title = stringResource(R.string.enable_emoticons),
                            description = stringResource(R.string.emoticons_desc),
                            checked = enableEmoticons,
                            enabled = isWaifuModeEnabled,
                            onCheckedChange = { enabled ->
                                saveSettings(true) { waifuPreferences.saveWaifuEnableEmoticons(enabled) }
                            }
                        )

                        KiyoriSettingsSectionDivider()

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .alpha(if (isWaifuModeEnabled) 1f else 0.45f)
                                .clickable(enabled = isWaifuModeEnabled && !leaving) {
                                    flushPromptDraftsAndThen(onNavigateToCustomEmoji)
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            KiyoriSemanticIconBadge(
                                imageVector = Icons.Outlined.EmojiEmotions,
                                tone = KiyoriSemanticTone.PINK,
                                contentDescription = null,
                                containerSize = 32.dp,
                                iconSize = 18.dp,
                                toneIsAuthoritative = true,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = stringResource(R.string.manage_custom_emoji),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = settingsColors.primaryText
                                )
                                Text(
                                    text = stringResource(R.string.custom_emoji_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = settingsColors.secondaryText,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = stringResource(R.string.manage_custom_emoji),
                                tint = settingsColors.secondaryText
                            )
                        }
                    } else if (section == 2) {
                        KiyoriSettingsSwitchRow(
                            title = stringResource(R.string.enable_selfie_feature),
                            description = stringResource(R.string.selfie_feature_desc),
                            checked = enableSelfie,
                            enabled = isWaifuModeEnabled,
                            onCheckedChange = { enabled ->
                                saveSettings(true) { waifuPreferences.saveWaifuEnableSelfie(enabled) }
                            }
                        )

                        if (enableSelfie) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                KiyoriOutlinedTextField(
                                    value = selfiePromptText,
                                    onValueChange = { newText ->
                                        selfiePromptText = newText
                                        selfiePromptDirty = true
                                    },
                                    enabled = isWaifuModeEnabled,
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(stringResource(R.string.appearance_description_label)) },
                                    placeholder = { Text(stringResource(R.string.appearance_prompt_placeholder)) },
                                    minLines = 3,
                                    maxLines = 6,
                                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                                )
                                Text(
                                    text = stringResource(R.string.appearance_prompt_tip),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = settingsColors.secondaryText
                                )
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            KiyoriOutlinedTextField(
                                value = customPromptText,
                                onValueChange = { newText ->
                                    customPromptText = newText
                                    customPromptDirty = true
                                },
                                enabled = isWaifuModeEnabled,
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.waifu_custom_prompt)) },
                                placeholder = { Text(stringResource(R.string.waifu_custom_prompt_placeholder)) },
                                minLines = 3,
                                maxLines = 8,
                                colors = kiyoriSettingsOutlinedTextFieldColors(),
                            )
                            Text(
                                text = stringResource(R.string.waifu_custom_prompt_tip),
                                style = MaterialTheme.typography.bodySmall,
                                color = settingsColors.secondaryText
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
