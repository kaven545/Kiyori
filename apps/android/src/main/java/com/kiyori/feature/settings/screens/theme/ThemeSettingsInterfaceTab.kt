package com.kiyori.feature.settings.screens.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CardColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.feature.settings.components.ColorPickerDialog
import com.kiyori.feature.settings.components.KiyoriSettingsColorChip
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.feature.settings.components.KiyoriSettingsSwitchRow
import com.kiyori.feature.settings.sections.ThemeSettingsCharacterBindingInfoCard
import kotlinx.coroutines.launch

@Composable
internal fun ThemeSettingsInterfaceTab(
    shared: ThemeSettingsShared,
    cardColors: CardColors,
    onShowSaveSuccessMessage: () -> Unit,
) {
    val preferencesManager = shared.preferencesManager
    val chatHeaderTransparent by
        preferencesManager.chatHeaderTransparent.collectAsState(initial = false)
    val chatHeaderOverlayMode by
        preferencesManager.chatHeaderOverlayMode.collectAsState(initial = false)
    val historyIconColor by
        preferencesManager.chatHeaderHistoryIconColor.collectAsState(initial = null)
    val pipIconColor by preferencesManager.chatHeaderPipIconColor.collectAsState(initial = null)
    val recentColors by preferencesManager.recentColorsFlow.collectAsState(initial = emptyList())
    val defaultHeaderIconColor = MaterialTheme.colorScheme.onSurface.toArgb()

    var chatHeaderTransparentInput by remember { mutableStateOf(chatHeaderTransparent) }
    var chatHeaderOverlayModeInput by remember { mutableStateOf(chatHeaderOverlayMode) }
    var historyIconColorInput by
        remember { mutableIntStateOf(historyIconColor ?: defaultHeaderIconColor) }
    var pipIconColorInput by remember { mutableIntStateOf(pipIconColor ?: defaultHeaderIconColor) }
    var currentColorPickerMode by remember { mutableStateOf("historyIcon") }
    var showColorPicker by remember { mutableStateOf(false) }

    LaunchedEffect(
        chatHeaderTransparent,
        chatHeaderOverlayMode,
        historyIconColor,
        pipIconColor,
        defaultHeaderIconColor,
    ) {
        chatHeaderTransparentInput = chatHeaderTransparent
        chatHeaderOverlayModeInput = chatHeaderOverlayMode
        historyIconColorInput = historyIconColor ?: defaultHeaderIconColor
        pipIconColorInput = pipIconColor ?: defaultHeaderIconColor
    }

    ThemeSettingsCharacterBindingInfoCard(
        aiAvatarUri = shared.activeThemeTargetAvatarUri,
        activeCharacterName = shared.activeThemeTargetName,
        isGroupTarget = shared.isGroupThemeTarget,
        cardColors = cardColors,
    )

    KiyoriSettingsSectionCard(
        title = stringResource(R.string.theme_tab_interface),
        subtitle = stringResource(R.string.theme_chat_header_transparent_desc),
        icon = Icons.Outlined.Tune,
        iconTone = KiyoriSemanticTone.ORANGE,
    ) {
        KiyoriSettingsSwitchRow(
            title = stringResource(R.string.theme_chat_header_transparent),
            description = stringResource(R.string.theme_chat_header_transparent_desc),
            checked = chatHeaderTransparentInput,
            onCheckedChange = {
                chatHeaderTransparentInput = it
                shared.saveThemeSettingsWithCharacterCard {
                    preferencesManager.saveThemeSettings(chatHeaderTransparent = it)
                }
                onShowSaveSuccessMessage()
            },
        )

        AnimatedVisibility(visible = chatHeaderTransparentInput) {
            Column {
                KiyoriSettingsSectionDivider()
                KiyoriSettingsSwitchRow(
                    title = stringResource(R.string.theme_chat_header_overlay_mode),
                    description = stringResource(R.string.theme_chat_header_overlay_mode_desc),
                    checked = chatHeaderOverlayModeInput,
                    onCheckedChange = {
                        chatHeaderOverlayModeInput = it
                        shared.saveThemeSettingsWithCharacterCard {
                            preferencesManager.saveThemeSettings(chatHeaderOverlayMode = it)
                        }
                        onShowSaveSuccessMessage()
                    },
                )
            }
        }
    }

    KiyoriSettingsSectionCard(
        title = stringResource(R.string.theme_chat_header_icons_color_title),
        icon = Icons.Outlined.Palette,
        iconTone = KiyoriSemanticTone.PINK,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KiyoriSettingsColorChip(
                title = stringResource(R.string.theme_chat_header_history_icon_color),
                color = Color(historyIconColorInput),
                isCustom = historyIconColor != null,
                onClick = {
                    currentColorPickerMode = "historyIcon"
                    showColorPicker = true
                },
                onReset = {
                    historyIconColorInput = defaultHeaderIconColor
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.clearThemeColors(clearChatHeaderHistoryIconColor = true)
                    }
                    onShowSaveSuccessMessage()
                },
                modifier = Modifier.fillMaxWidth(),
            )
            KiyoriSettingsColorChip(
                title = stringResource(R.string.theme_chat_header_pip_icon_color),
                color = Color(pipIconColorInput),
                isCustom = pipIconColor != null,
                onClick = {
                    currentColorPickerMode = "pipIcon"
                    showColorPicker = true
                },
                onReset = {
                    pipIconColorInput = defaultHeaderIconColor
                    shared.saveThemeSettingsWithCharacterCard {
                        preferencesManager.clearThemeColors(clearChatHeaderPipIconColor = true)
                    }
                    onShowSaveSuccessMessage()
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showColorPicker) {
        ColorPickerDialog(
            showColorPicker = showColorPicker,
            currentColorPickerMode = currentColorPickerMode,
            primaryColorInput = MaterialTheme.colorScheme.primary.toArgb(),
            secondaryColorInput = MaterialTheme.colorScheme.secondary.toArgb(),
            appBarColorInput = MaterialTheme.colorScheme.surface.toArgb(),
            historyIconColorInput = historyIconColorInput,
            pipIconColorInput = pipIconColorInput,
            cursorUserBubbleColorInput = MaterialTheme.colorScheme.primaryContainer.toArgb(),
            bubbleUserBubbleColorInput = MaterialTheme.colorScheme.primaryContainer.toArgb(),
            bubbleAiBubbleColorInput = MaterialTheme.colorScheme.surface.toArgb(),
            bubbleUserTextColorInput = MaterialTheme.colorScheme.onPrimaryContainer.toArgb(),
            bubbleAiTextColorInput = MaterialTheme.colorScheme.onSurface.toArgb(),
            recentColors = recentColors,
            onColorSelected = { _, _, _, historyIcon, pipIcon, _, _, _, _, _ ->
                val selectedColor =
                    if (currentColorPickerMode == "historyIcon") historyIcon else pipIcon
                selectedColor?.let { color ->
                    shared.scope.launch { preferencesManager.addRecentColor(color) }
                    if (currentColorPickerMode == "historyIcon") {
                        historyIconColorInput = color
                    } else {
                        pipIconColorInput = color
                    }
                    shared.saveThemeSettingsWithCharacterCard {
                        if (currentColorPickerMode == "historyIcon") {
                            preferencesManager.saveThemeSettings(chatHeaderHistoryIconColor = color)
                        } else {
                            preferencesManager.saveThemeSettings(chatHeaderPipIconColor = color)
                        }
                    }
                    onShowSaveSuccessMessage()
                }
            },
            onDismiss = { showColorPicker = false },
        )
    }
}
