package com.kiyori.feature.settings.screens.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.feature.settings.components.KiyoriSettingsChoiceChipsRow
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.feature.settings.components.KiyoriSettingsSwitchRow

private enum class InputGlassMaterial {
    NONE,
    LIQUID_GLASS,
    WATER_GLASS,
}

@Composable
internal fun ThemeSettingsInputTab(
    shared: ThemeSettingsShared,
    onShowSaveSuccessMessage: () -> Unit,
) {
    val preferencesManager = shared.preferencesManager
    val inputStyle by preferencesManager.inputStyle.collectAsState(
        initial = UserPreferencesManager.INPUT_STYLE_AGENT,
    )
    val chatInputTransparent by preferencesManager.chatInputTransparent.collectAsState(initial = false)
    val chatInputFloating by preferencesManager.chatInputFloating.collectAsState(initial = false)
    val chatInputLiquidGlassRaw by preferencesManager.chatInputLiquidGlass.collectAsState(initial = false)
    val chatInputWaterGlass by preferencesManager.chatInputWaterGlass.collectAsState(initial = false)
    val chatInputLiquidGlass = chatInputLiquidGlassRaw && !chatInputWaterGlass

    var inputStyleInput by remember { mutableStateOf(inputStyle) }
    var chatInputTransparentInput by remember { mutableStateOf(chatInputTransparent) }
    var chatInputFloatingInput by remember { mutableStateOf(chatInputFloating) }
    var chatInputLiquidGlassInput by remember { mutableStateOf(chatInputLiquidGlass) }
    var chatInputWaterGlassInput by remember { mutableStateOf(chatInputWaterGlass) }

    LaunchedEffect(
        inputStyle,
        chatInputTransparent,
        chatInputFloating,
        chatInputLiquidGlass,
        chatInputWaterGlass,
    ) {
        inputStyleInput = inputStyle
        chatInputTransparentInput = chatInputTransparent
        chatInputFloatingInput = chatInputFloating
        chatInputLiquidGlassInput = chatInputLiquidGlass
        chatInputWaterGlassInput = chatInputWaterGlass
    }

    val selectedGlassMaterial =
        when {
            chatInputWaterGlassInput -> InputGlassMaterial.WATER_GLASS
            chatInputLiquidGlassInput -> InputGlassMaterial.LIQUID_GLASS
            else -> InputGlassMaterial.NONE
        }

    InputBarLivePreviewCard(
        inputStyle = inputStyleInput,
        transparent = chatInputTransparentInput,
        floating = chatInputFloatingInput,
        liquidGlass = chatInputLiquidGlassInput,
        waterGlass = chatInputWaterGlassInput,
    )

    KiyoriSettingsSectionCard(
        title = stringResource(R.string.input_style_title),
        subtitle = stringResource(R.string.input_style_desc),
        icon = Icons.Default.Keyboard,
        iconTone = KiyoriSemanticTone.CYAN,
    ) {
        KiyoriSettingsChoiceChipsRow(
            title = stringResource(R.string.input_style_title),
            options =
                listOf(
                    UserPreferencesManager.INPUT_STYLE_CLASSIC to stringResource(R.string.input_style_classic),
                    UserPreferencesManager.INPUT_STYLE_AGENT to stringResource(R.string.input_style_agent),
                ),
            selected = inputStyleInput,
            onSelect = { style ->
                inputStyleInput = style
                shared.saveThemeSettingsWithCharacterCard {
                    preferencesManager.saveThemeSettings(inputStyle = style)
                }
                onShowSaveSuccessMessage()
            },
        )
    }

    KiyoriSettingsSectionCard(
        title = stringResource(R.string.theme_chat_input_transparent_title),
        subtitle = stringResource(R.string.theme_chat_input_floating_desc),
        icon = Icons.Outlined.Layers,
        iconTone = KiyoriSemanticTone.BLUE,
    ) {
        KiyoriSettingsSwitchRow(
            title = stringResource(R.string.theme_chat_input_transparent),
            description = stringResource(R.string.theme_chat_input_transparent_desc),
            checked = chatInputTransparentInput,
            onCheckedChange = {
                chatInputTransparentInput = it
                shared.saveThemeSettingsWithCharacterCard {
                    preferencesManager.saveThemeSettings(chatInputTransparent = it)
                }
                onShowSaveSuccessMessage()
            },
        )
        KiyoriSettingsSectionDivider()
        KiyoriSettingsSwitchRow(
            title = stringResource(R.string.theme_chat_input_floating),
            description = stringResource(R.string.theme_chat_input_floating_desc),
            checked = chatInputFloatingInput,
            onCheckedChange = {
                chatInputFloatingInput = it
                shared.saveThemeSettingsWithCharacterCard {
                    preferencesManager.saveThemeSettings(chatInputFloating = it)
                }
                onShowSaveSuccessMessage()
            },
        )

        AnimatedVisibility(visible = chatInputTransparentInput) {
            Column {
                KiyoriSettingsSectionDivider()
                KiyoriSettingsChoiceChipsRow(
                    title = stringResource(R.string.theme_input_glass_material_title),
                    description = stringResource(R.string.theme_chat_input_liquid_glass_desc),
                    options =
                        listOf(
                            InputGlassMaterial.NONE to stringResource(R.string.theme_bubble_material_none),
                            InputGlassMaterial.LIQUID_GLASS to stringResource(R.string.theme_bubble_material_liquid_glass),
                            InputGlassMaterial.WATER_GLASS to stringResource(R.string.theme_bubble_material_water_glass),
                        ),
                    selected = selectedGlassMaterial,
                    onSelect = { material ->
                        val liquid = material == InputGlassMaterial.LIQUID_GLASS
                        val water = material == InputGlassMaterial.WATER_GLASS
                        chatInputLiquidGlassInput = liquid
                        chatInputWaterGlassInput = water
                        shared.saveThemeSettingsWithCharacterCard {
                            preferencesManager.saveThemeSettings(
                                chatInputLiquidGlass = liquid,
                                chatInputWaterGlass = water,
                            )
                        }
                        onShowSaveSuccessMessage()
                    },
                )
            }
        }
    }
}
