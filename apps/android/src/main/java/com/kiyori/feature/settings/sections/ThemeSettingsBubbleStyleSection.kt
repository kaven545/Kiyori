package com.kiyori.feature.settings.sections

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.chat.components.style.bubble.BubbleImageStyleConfig
import com.kiyori.feature.settings.components.KiyoriSettingsChoiceChipsRow
import com.kiyori.feature.settings.components.KiyoriSettingsColorChip
import com.kiyori.feature.settings.components.KiyoriSettingsRadioRow
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.feature.settings.components.KiyoriSettingsSliderRow
import com.kiyori.feature.settings.components.KiyoriSettingsSwitchRow
import kotlin.math.roundToInt

internal enum class BubbleSurfaceMaterial {
    SOLID,
    LIQUID_GLASS,
    WATER_GLASS,
    IMAGE,
}

internal enum class CursorUserSurfaceMaterial {
    SOLID,
    LIQUID_GLASS,
    WATER_GLASS,
}

@Composable
internal fun ThemeSettingsChatLayoutCard(
    chatStyleInput: String,
    onChatStyleChange: (String) -> Unit,
    bubbleShowAvatarInput: Boolean,
    onBubbleShowAvatarChange: (Boolean) -> Unit,
    bubbleWideLayoutEnabledInput: Boolean,
    onBubbleWideLayoutEnabledChange: (Boolean) -> Unit,
) {
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.chat_style_title),
        subtitle = stringResource(R.string.chat_style_desc),
        icon = Icons.Default.ChatBubble,
        iconTone = KiyoriSemanticTone.PURPLE,
    ) {
        KiyoriSettingsChoiceChipsRow(
            title = stringResource(R.string.theme_chat_layout_mode_title),
            options =
                listOf(
                    UserPreferencesManager.CHAT_STYLE_CURSOR to stringResource(R.string.chat_style_cursor),
                    UserPreferencesManager.CHAT_STYLE_BUBBLE to stringResource(R.string.chat_style_bubble),
                ),
            selected = chatStyleInput,
            onSelect = onChatStyleChange,
        )

        AnimatedVisibility(visible = chatStyleInput == UserPreferencesManager.CHAT_STYLE_BUBBLE) {
            Column {
                KiyoriSettingsSectionDivider()
                KiyoriSettingsSwitchRow(
                    title = stringResource(R.string.chat_style_bubble_show_avatar),
                    description = stringResource(R.string.chat_style_bubble_show_avatar_desc),
                    checked = bubbleShowAvatarInput,
                    onCheckedChange = onBubbleShowAvatarChange,
                )
                KiyoriSettingsSectionDivider()
                KiyoriSettingsSwitchRow(
                    title = stringResource(R.string.chat_style_bubble_wide_layout),
                    description = stringResource(R.string.chat_style_bubble_wide_layout_desc),
                    checked = bubbleWideLayoutEnabledInput,
                    onCheckedChange = onBubbleWideLayoutEnabledChange,
                )
            }
        }
    }
}

@Composable
internal fun ThemeSettingsUserMessageCard(
    isBubbleMode: Boolean,
    showBubble: Boolean,
    onShowBubbleChange: (Boolean) -> Unit,
    fontScale: Float,
    onFontScaleChange: (Float) -> Unit,
    onFontScaleChangeFinished: (Float) -> Unit,
    cursorFollowTheme: Boolean,
    onCursorFollowThemeChange: (Boolean) -> Unit,
    cursorMaterial: CursorUserSurfaceMaterial,
    onCursorMaterialChange: (CursorUserSurfaceMaterial) -> Unit,
    bubbleMaterial: BubbleSurfaceMaterial,
    onBubbleMaterialChange: (BubbleSurfaceMaterial) -> Unit,
    bubbleRoundedCorners: Boolean,
    onBubbleRoundedCornersChange: (Boolean) -> Unit,
    bubbleColor: Color,
    hasCustomBubbleColor: Boolean,
    onPickBubbleColor: () -> Unit,
    onResetBubbleColor: () -> Unit,
    textColor: Color,
    hasCustomTextColor: Boolean,
    onPickTextColor: () -> Unit,
    onResetTextColor: () -> Unit,
    useCustomFont: Boolean,
    onUseCustomFontChange: (Boolean) -> Unit,
    fontType: String,
    onFontTypeChange: (String) -> Unit,
    systemFontName: String,
    onSystemFontNameChange: (String) -> Unit,
    customFontPath: String?,
    onPickFont: () -> Unit,
    onClearFont: () -> Unit,
    imageRenderMode: String,
    onImageRenderModeChange: (String) -> Unit,
    imageUri: String?,
    onPickImage: () -> Unit,
    onClearImage: () -> Unit,
    previewImageStyle: BubbleImageStyleConfig?,
    cropLeft: Float,
    onCropLeftChange: (Float) -> Unit,
    onCropLeftFinished: (Float) -> Unit,
    cropTop: Float,
    onCropTopChange: (Float) -> Unit,
    onCropTopFinished: (Float) -> Unit,
    cropRight: Float,
    onCropRightChange: (Float) -> Unit,
    onCropRightFinished: (Float) -> Unit,
    cropBottom: Float,
    onCropBottomChange: (Float) -> Unit,
    onCropBottomFinished: (Float) -> Unit,
    repeatXStart: Float,
    onRepeatXStartChange: (Float) -> Unit,
    onRepeatXStartFinished: (Float) -> Unit,
    repeatXEnd: Float,
    onRepeatXEndChange: (Float) -> Unit,
    onRepeatXEndFinished: (Float) -> Unit,
    repeatYStart: Float,
    onRepeatYStartChange: (Float) -> Unit,
    onRepeatYStartFinished: (Float) -> Unit,
    repeatYEnd: Float,
    onRepeatYEndChange: (Float) -> Unit,
    onRepeatYEndFinished: (Float) -> Unit,
    imageScale: Float,
    onImageScaleChange: (Float) -> Unit,
    onImageScaleFinished: (Float) -> Unit,
    contentPaddingLeft: Float,
    onContentPaddingLeftChange: (Float) -> Unit,
    onContentPaddingLeftFinished: (Float) -> Unit,
    contentPaddingRight: Float,
    onContentPaddingRightChange: (Float) -> Unit,
    onContentPaddingRightFinished: (Float) -> Unit,
) {
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.theme_user_message_style_title),
        subtitle = stringResource(R.string.theme_user_message_style_desc),
        icon = Icons.Default.Person,
        iconTone = KiyoriSemanticTone.BLUE,
    ) {
        KiyoriSettingsSwitchRow(
            title = stringResource(R.string.chat_style_user_show_bubble),
            description = stringResource(R.string.chat_style_user_show_bubble_desc),
            checked = showBubble,
            onCheckedChange = onShowBubbleChange,
        )

        KiyoriSettingsSectionDivider()

        KiyoriSettingsSliderRow(
            title = stringResource(R.string.chat_style_user_font_size),
            description = stringResource(R.string.chat_style_message_font_size_desc),
            value = fontScale,
            valueRange = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MIN..UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MAX,
            steps = 16,
            valueLabel = "${(fontScale * 100).roundToInt()}%",
            onValueChange = onFontScaleChange,
            onValueChangeFinished = onFontScaleChangeFinished,
            defaultValue = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT,
            onReset = {
                onFontScaleChange(UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT)
                onFontScaleChangeFinished(UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT)
            },
        )

        if (!isBubbleMode) {
            AnimatedVisibility(visible = showBubble) {
                Column {
                    KiyoriSettingsSectionDivider()
                    KiyoriSettingsChoiceChipsRow(
                        title = stringResource(R.string.theme_bubble_material_title),
                        options =
                            listOf(
                                CursorUserSurfaceMaterial.SOLID to stringResource(R.string.theme_bubble_material_solid),
                                CursorUserSurfaceMaterial.LIQUID_GLASS to stringResource(R.string.theme_bubble_material_liquid_glass),
                                CursorUserSurfaceMaterial.WATER_GLASS to stringResource(R.string.theme_bubble_material_water_glass),
                            ),
                        selected = cursorMaterial,
                        onSelect = onCursorMaterialChange,
                    )
                    KiyoriSettingsSectionDivider()
                    KiyoriSettingsSwitchRow(
                        title = stringResource(R.string.chat_style_cursor_user_follow_theme),
                        description = stringResource(R.string.chat_style_cursor_user_follow_theme_desc),
                        checked = cursorFollowTheme,
                        onCheckedChange = onCursorFollowThemeChange,
                    )
                    if (!cursorFollowTheme) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            KiyoriSettingsColorChip(
                                title = stringResource(R.string.chat_style_cursor_user_bubble_color),
                                color = bubbleColor,
                                isCustom = hasCustomBubbleColor,
                                onClick = onPickBubbleColor,
                                onReset = onResetBubbleColor,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        } else {
            AnimatedVisibility(visible = showBubble) {
                Column {
                    KiyoriSettingsSectionDivider()
                    KiyoriSettingsChoiceChipsRow(
                        title = stringResource(R.string.theme_bubble_material_title),
                        options =
                            listOf(
                                BubbleSurfaceMaterial.SOLID to stringResource(R.string.theme_bubble_material_solid),
                                BubbleSurfaceMaterial.LIQUID_GLASS to stringResource(R.string.theme_bubble_material_liquid_glass),
                                BubbleSurfaceMaterial.WATER_GLASS to stringResource(R.string.theme_bubble_material_water_glass),
                                BubbleSurfaceMaterial.IMAGE to stringResource(R.string.theme_bubble_material_image),
                            ),
                        selected = bubbleMaterial,
                        onSelect = onBubbleMaterialChange,
                    )
                    KiyoriSettingsSectionDivider()
                    KiyoriSettingsSwitchRow(
                        title = stringResource(R.string.chat_style_bubble_rounded_corners),
                        description = stringResource(R.string.chat_style_bubble_rounded_corners_desc),
                        checked = bubbleRoundedCorners,
                        onCheckedChange = onBubbleRoundedCornersChange,
                    )
                }
            }

            KiyoriSettingsSectionDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showBubble) {
                    KiyoriSettingsColorChip(
                        title = stringResource(R.string.chat_style_bubble_user_color),
                        color = bubbleColor,
                        isCustom = hasCustomBubbleColor,
                        onClick = onPickBubbleColor,
                        onReset = onResetBubbleColor,
                        modifier = Modifier.weight(1f),
                    )
                }
                KiyoriSettingsColorChip(
                    title = stringResource(R.string.chat_style_bubble_user_text_color),
                    color = textColor,
                    isCustom = hasCustomTextColor,
                    onClick = onPickTextColor,
                    onReset = onResetTextColor,
                    modifier = Modifier.weight(1f),
                )
            }

            AnimatedVisibility(visible = showBubble && bubbleMaterial == BubbleSurfaceMaterial.IMAGE) {
                BubbleImageAdvancedSettingsBlock(
                    renderMode = imageRenderMode,
                    onRenderModeChange = onImageRenderModeChange,
                    imageUri = imageUri,
                    onPickImage = onPickImage,
                    onClearImage = onClearImage,
                    sourcePreviewTitle = stringResource(R.string.chat_style_preview_user_source_title),
                    previewImageStyle = previewImageStyle,
                    cropLeft = cropLeft,
                    onCropLeftChange = onCropLeftChange,
                    onCropLeftFinished = onCropLeftFinished,
                    cropTop = cropTop,
                    onCropTopChange = onCropTopChange,
                    onCropTopFinished = onCropTopFinished,
                    cropRight = cropRight,
                    onCropRightChange = onCropRightChange,
                    onCropRightFinished = onCropRightFinished,
                    cropBottom = cropBottom,
                    onCropBottomChange = onCropBottomChange,
                    onCropBottomFinished = onCropBottomFinished,
                    repeatXStart = repeatXStart,
                    onRepeatXStartChange = onRepeatXStartChange,
                    onRepeatXStartFinished = onRepeatXStartFinished,
                    repeatXEnd = repeatXEnd,
                    onRepeatXEndChange = onRepeatXEndChange,
                    onRepeatXEndFinished = onRepeatXEndFinished,
                    repeatYStart = repeatYStart,
                    onRepeatYStartChange = onRepeatYStartChange,
                    onRepeatYStartFinished = onRepeatYStartFinished,
                    repeatYEnd = repeatYEnd,
                    onRepeatYEndChange = onRepeatYEndChange,
                    onRepeatYEndFinished = onRepeatYEndFinished,
                    imageScale = imageScale,
                    onImageScaleChange = onImageScaleChange,
                    onImageScaleFinished = onImageScaleFinished,
                    contentPaddingLeft = contentPaddingLeft,
                    onContentPaddingLeftChange = onContentPaddingLeftChange,
                    onContentPaddingLeftFinished = onContentPaddingLeftFinished,
                    contentPaddingRight = contentPaddingRight,
                    onContentPaddingRightChange = onContentPaddingRightChange,
                    onContentPaddingRightFinished = onContentPaddingRightFinished,
                )
            }
        }

        KiyoriSettingsSectionDivider()
        MessageSideFontBlock(
            title = stringResource(R.string.chat_style_bubble_user_font_title),
            useCustomFont = useCustomFont,
            onUseCustomFontChange = onUseCustomFontChange,
            fontType = fontType,
            onFontTypeChange = onFontTypeChange,
            systemFontName = systemFontName,
            onSystemFontNameChange = onSystemFontNameChange,
            customFontPath = customFontPath,
            onPickFont = onPickFont,
            onClearFont = onClearFont,
        )
    }
}

@Composable
internal fun ThemeSettingsAiMessageCard(
    isBubbleMode: Boolean,
    showBubble: Boolean,
    onShowBubbleChange: (Boolean) -> Unit,
    fontScale: Float,
    onFontScaleChange: (Float) -> Unit,
    onFontScaleChangeFinished: (Float) -> Unit,
    bubbleMaterial: BubbleSurfaceMaterial,
    onBubbleMaterialChange: (BubbleSurfaceMaterial) -> Unit,
    bubbleRoundedCorners: Boolean,
    onBubbleRoundedCornersChange: (Boolean) -> Unit,
    bubbleColor: Color,
    hasCustomBubbleColor: Boolean,
    onPickBubbleColor: () -> Unit,
    onResetBubbleColor: () -> Unit,
    textColor: Color,
    hasCustomTextColor: Boolean,
    onPickTextColor: () -> Unit,
    onResetTextColor: () -> Unit,
    useCustomFont: Boolean,
    onUseCustomFontChange: (Boolean) -> Unit,
    fontType: String,
    onFontTypeChange: (String) -> Unit,
    systemFontName: String,
    onSystemFontNameChange: (String) -> Unit,
    customFontPath: String?,
    onPickFont: () -> Unit,
    onClearFont: () -> Unit,
    imageRenderMode: String,
    onImageRenderModeChange: (String) -> Unit,
    imageUri: String?,
    onPickImage: () -> Unit,
    onClearImage: () -> Unit,
    previewImageStyle: BubbleImageStyleConfig?,
    cropLeft: Float,
    onCropLeftChange: (Float) -> Unit,
    onCropLeftFinished: (Float) -> Unit,
    cropTop: Float,
    onCropTopChange: (Float) -> Unit,
    onCropTopFinished: (Float) -> Unit,
    cropRight: Float,
    onCropRightChange: (Float) -> Unit,
    onCropRightFinished: (Float) -> Unit,
    cropBottom: Float,
    onCropBottomChange: (Float) -> Unit,
    onCropBottomFinished: (Float) -> Unit,
    repeatXStart: Float,
    onRepeatXStartChange: (Float) -> Unit,
    onRepeatXStartFinished: (Float) -> Unit,
    repeatXEnd: Float,
    onRepeatXEndChange: (Float) -> Unit,
    onRepeatXEndFinished: (Float) -> Unit,
    repeatYStart: Float,
    onRepeatYStartChange: (Float) -> Unit,
    onRepeatYStartFinished: (Float) -> Unit,
    repeatYEnd: Float,
    onRepeatYEndChange: (Float) -> Unit,
    onRepeatYEndFinished: (Float) -> Unit,
    imageScale: Float,
    onImageScaleChange: (Float) -> Unit,
    onImageScaleFinished: (Float) -> Unit,
    contentPaddingLeft: Float,
    onContentPaddingLeftChange: (Float) -> Unit,
    onContentPaddingLeftFinished: (Float) -> Unit,
    contentPaddingRight: Float,
    onContentPaddingRightChange: (Float) -> Unit,
    onContentPaddingRightFinished: (Float) -> Unit,
) {
    KiyoriSettingsSectionCard(
        title = stringResource(R.string.theme_ai_message_style_title),
        subtitle = stringResource(R.string.theme_ai_message_style_desc),
        icon = Icons.Default.Assistant,
        iconTone = KiyoriSemanticTone.PINK,
    ) {
        if (isBubbleMode) {
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.chat_style_ai_show_bubble),
                description = stringResource(R.string.chat_style_ai_show_bubble_desc),
                checked = showBubble,
                onCheckedChange = onShowBubbleChange,
            )
            KiyoriSettingsSectionDivider()
        }

        KiyoriSettingsSliderRow(
            title = stringResource(R.string.chat_style_ai_font_size),
            description = stringResource(R.string.chat_style_message_font_size_desc),
            value = fontScale,
            valueRange = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MIN..UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_MAX,
            steps = 16,
            valueLabel = "${(fontScale * 100).roundToInt()}%",
            onValueChange = onFontScaleChange,
            onValueChangeFinished = onFontScaleChangeFinished,
            defaultValue = UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT,
            onReset = {
                onFontScaleChange(UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT)
                onFontScaleChangeFinished(UserPreferencesManager.CHAT_MESSAGE_FONT_SCALE_DEFAULT)
            },
        )

        if (isBubbleMode) {
            AnimatedVisibility(visible = showBubble) {
                Column {
                    KiyoriSettingsSectionDivider()
                    KiyoriSettingsChoiceChipsRow(
                        title = stringResource(R.string.theme_bubble_material_title),
                        options =
                            listOf(
                                BubbleSurfaceMaterial.SOLID to stringResource(R.string.theme_bubble_material_solid),
                                BubbleSurfaceMaterial.LIQUID_GLASS to stringResource(R.string.theme_bubble_material_liquid_glass),
                                BubbleSurfaceMaterial.WATER_GLASS to stringResource(R.string.theme_bubble_material_water_glass),
                                BubbleSurfaceMaterial.IMAGE to stringResource(R.string.theme_bubble_material_image),
                            ),
                        selected = bubbleMaterial,
                        onSelect = onBubbleMaterialChange,
                    )
                    KiyoriSettingsSectionDivider()
                    KiyoriSettingsSwitchRow(
                        title = stringResource(R.string.chat_style_bubble_rounded_corners),
                        description = stringResource(R.string.chat_style_bubble_rounded_corners_desc),
                        checked = bubbleRoundedCorners,
                        onCheckedChange = onBubbleRoundedCornersChange,
                    )
                }
            }

            KiyoriSettingsSectionDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showBubble) {
                    KiyoriSettingsColorChip(
                        title = stringResource(R.string.chat_style_bubble_ai_color),
                        color = bubbleColor,
                        isCustom = hasCustomBubbleColor,
                        onClick = onPickBubbleColor,
                        onReset = onResetBubbleColor,
                        modifier = Modifier.weight(1f),
                    )
                }
                KiyoriSettingsColorChip(
                    title = stringResource(R.string.chat_style_bubble_ai_text_color),
                    color = textColor,
                    isCustom = hasCustomTextColor,
                    onClick = onPickTextColor,
                    onReset = onResetTextColor,
                    modifier = Modifier.weight(1f),
                )
            }

            AnimatedVisibility(visible = showBubble && bubbleMaterial == BubbleSurfaceMaterial.IMAGE) {
                BubbleImageAdvancedSettingsBlock(
                    renderMode = imageRenderMode,
                    onRenderModeChange = onImageRenderModeChange,
                    imageUri = imageUri,
                    onPickImage = onPickImage,
                    onClearImage = onClearImage,
                    sourcePreviewTitle = stringResource(R.string.chat_style_preview_ai_source_title),
                    previewImageStyle = previewImageStyle,
                    cropLeft = cropLeft,
                    onCropLeftChange = onCropLeftChange,
                    onCropLeftFinished = onCropLeftFinished,
                    cropTop = cropTop,
                    onCropTopChange = onCropTopChange,
                    onCropTopFinished = onCropTopFinished,
                    cropRight = cropRight,
                    onCropRightChange = onCropRightChange,
                    onCropRightFinished = onCropRightFinished,
                    cropBottom = cropBottom,
                    onCropBottomChange = onCropBottomChange,
                    onCropBottomFinished = onCropBottomFinished,
                    repeatXStart = repeatXStart,
                    onRepeatXStartChange = onRepeatXStartChange,
                    onRepeatXStartFinished = onRepeatXStartFinished,
                    repeatXEnd = repeatXEnd,
                    onRepeatXEndChange = onRepeatXEndChange,
                    onRepeatXEndFinished = onRepeatXEndFinished,
                    repeatYStart = repeatYStart,
                    onRepeatYStartChange = onRepeatYStartChange,
                    onRepeatYStartFinished = onRepeatYStartFinished,
                    repeatYEnd = repeatYEnd,
                    onRepeatYEndChange = onRepeatYEndChange,
                    onRepeatYEndFinished = onRepeatYEndFinished,
                    imageScale = imageScale,
                    onImageScaleChange = onImageScaleChange,
                    onImageScaleFinished = onImageScaleFinished,
                    contentPaddingLeft = contentPaddingLeft,
                    onContentPaddingLeftChange = onContentPaddingLeftChange,
                    onContentPaddingLeftFinished = onContentPaddingLeftFinished,
                    contentPaddingRight = contentPaddingRight,
                    onContentPaddingRightChange = onContentPaddingRightChange,
                    onContentPaddingRightFinished = onContentPaddingRightFinished,
                )
            }
        }

        KiyoriSettingsSectionDivider()
        MessageSideFontBlock(
            title = stringResource(R.string.chat_style_bubble_ai_font_title),
            useCustomFont = useCustomFont,
            onUseCustomFontChange = onUseCustomFontChange,
            fontType = fontType,
            onFontTypeChange = onFontTypeChange,
            systemFontName = systemFontName,
            onSystemFontNameChange = onSystemFontNameChange,
            customFontPath = customFontPath,
            onPickFont = onPickFont,
            onClearFont = onClearFont,
        )
    }
}

@Composable
private fun MessageSideFontBlock(
    title: String,
    useCustomFont: Boolean,
    onUseCustomFontChange: (Boolean) -> Unit,
    fontType: String,
    onFontTypeChange: (String) -> Unit,
    systemFontName: String,
    onSystemFontNameChange: (String) -> Unit,
    customFontPath: String?,
    onPickFont: () -> Unit,
    onClearFont: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    KiyoriSettingsSwitchRow(
        title = title,
        description = stringResource(R.string.use_system_or_custom_font),
        checked = useCustomFont,
        onCheckedChange = onUseCustomFontChange,
    )

    AnimatedVisibility(visible = useCustomFont) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = fontType == UserPreferencesManager.FONT_TYPE_SYSTEM,
                    onClick = { onFontTypeChange(UserPreferencesManager.FONT_TYPE_SYSTEM) },
                    label = { Text(stringResource(R.string.system_font)) },
                    shape = KiyoriUiShapes.control,
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.accent.copy(alpha = 0.14f),
                            selectedLabelColor = colors.accent,
                        ),
                )
                FilterChip(
                    selected = fontType == UserPreferencesManager.FONT_TYPE_FILE,
                    onClick = { onFontTypeChange(UserPreferencesManager.FONT_TYPE_FILE) },
                    label = { Text(stringResource(R.string.custom_font_file)) },
                    shape = KiyoriUiShapes.control,
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.accent.copy(alpha = 0.14f),
                            selectedLabelColor = colors.accent,
                        ),
                )
            }

            when (fontType) {
                UserPreferencesManager.FONT_TYPE_SYSTEM -> {
                    listOf(
                        Triple(UserPreferencesManager.SYSTEM_FONT_DEFAULT, stringResource(R.string.theme_font_default), FontFamily.Default),
                        Triple(UserPreferencesManager.SYSTEM_FONT_SERIF, stringResource(R.string.theme_font_serif), FontFamily.Serif),
                        Triple(UserPreferencesManager.SYSTEM_FONT_SANS_SERIF, stringResource(R.string.theme_font_sans_serif), FontFamily.SansSerif),
                        Triple(UserPreferencesManager.SYSTEM_FONT_MONOSPACE, stringResource(R.string.theme_font_monospace), FontFamily.Monospace),
                        Triple(UserPreferencesManager.SYSTEM_FONT_CURSIVE, stringResource(R.string.theme_font_cursive), FontFamily.Cursive),
                    ).forEach { (fontKey, label, previewFamily) ->
                        KiyoriSettingsRadioRow(
                            title = label,
                            selected = systemFontName == fontKey,
                            onClick = { onSystemFontNameChange(fontKey) },
                            previewFontFamily = previewFamily,
                        )
                    }
                }
                UserPreferencesManager.FONT_TYPE_FILE -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onPickFont,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.select_font_file))
                            }
                            if (!customFontPath.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = onClearFont,
                                    shape = KiyoriUiShapes.control,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(stringResource(R.string.clear_font))
                                }
                            }
                        }
                        if (!customFontPath.isNullOrBlank()) {
                            Text(
                                text =
                                    stringResource(
                                        R.string.current_font_file_path,
                                        customFontPath.substringAfterLast("/"),
                                    ),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BubbleImageAdvancedSettingsBlock(
    renderMode: String,
    onRenderModeChange: (String) -> Unit,
    imageUri: String?,
    onPickImage: () -> Unit,
    onClearImage: () -> Unit,
    sourcePreviewTitle: String,
    previewImageStyle: BubbleImageStyleConfig?,
    cropLeft: Float,
    onCropLeftChange: (Float) -> Unit,
    onCropLeftFinished: (Float) -> Unit,
    cropTop: Float,
    onCropTopChange: (Float) -> Unit,
    onCropTopFinished: (Float) -> Unit,
    cropRight: Float,
    onCropRightChange: (Float) -> Unit,
    onCropRightFinished: (Float) -> Unit,
    cropBottom: Float,
    onCropBottomChange: (Float) -> Unit,
    onCropBottomFinished: (Float) -> Unit,
    repeatXStart: Float,
    onRepeatXStartChange: (Float) -> Unit,
    onRepeatXStartFinished: (Float) -> Unit,
    repeatXEnd: Float,
    onRepeatXEndChange: (Float) -> Unit,
    onRepeatXEndFinished: (Float) -> Unit,
    repeatYStart: Float,
    onRepeatYStartChange: (Float) -> Unit,
    onRepeatYStartFinished: (Float) -> Unit,
    repeatYEnd: Float,
    onRepeatYEndChange: (Float) -> Unit,
    onRepeatYEndFinished: (Float) -> Unit,
    imageScale: Float,
    onImageScaleChange: (Float) -> Unit,
    onImageScaleFinished: (Float) -> Unit,
    contentPaddingLeft: Float,
    onContentPaddingLeftChange: (Float) -> Unit,
    onContentPaddingLeftFinished: (Float) -> Unit,
    contentPaddingRight: Float,
    onContentPaddingRightChange: (Float) -> Unit,
    onContentPaddingRightFinished: (Float) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    var showFineTuning by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth()) {
        KiyoriSettingsSectionDivider()
        KiyoriSettingsChoiceChipsRow(
            title = stringResource(R.string.chat_style_bubble_image_render_mode_title),
            description = stringResource(R.string.chat_style_bubble_image_render_mode_desc),
            options =
                listOf(
                    UserPreferencesManager.BUBBLE_IMAGE_RENDER_MODE_NINE_PATCH to
                        stringResource(R.string.chat_style_bubble_image_render_mode_nine_patch),
                    UserPreferencesManager.BUBBLE_IMAGE_RENDER_MODE_TILED_NINE_SLICE to
                        stringResource(R.string.chat_style_bubble_image_render_mode_tiled),
                ),
            selected = renderMode,
            onSelect = onRenderModeChange,
        )

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onPickImage,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.chat_style_bubble_pick_image))
                }
                if (!imageUri.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = onClearImage,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.chat_style_bubble_clear_image))
                    }
                }
            }

            Text(
                text =
                    if (imageUri.isNullOrBlank()) {
                        stringResource(R.string.chat_style_bubble_no_image_selected)
                    } else {
                        stringResource(R.string.chat_style_bubble_image_selected)
                    },
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )

            if (previewImageStyle != null) {
                NineSliceSourcePreviewCard(
                    title = sourcePreviewTitle,
                    imageStyle = previewImageStyle,
                )
            }

            if (!imageUri.isNullOrBlank()) {
                OutlinedButton(
                    onClick = { showFineTuning = !showFineTuning },
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text =
                            if (showFineTuning) {
                                stringResource(R.string.theme_bubble_image_hide_params)
                            } else {
                                stringResource(R.string.theme_bubble_image_show_params)
                            },
                    )
                }
            }
        }

        AnimatedVisibility(visible = !imageUri.isNullOrBlank() && showFineTuning) {
            Column(modifier = Modifier.fillMaxWidth()) {
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_image_scale),
                    value = imageScale,
                    valueRange = 0.2f..3f,
                    valueLabel = "${(imageScale * 100).roundToInt()}%",
                    onValueChange = { onImageScaleChange(it.coerceIn(0.2f, 3f)) },
                    onValueChangeFinished = onImageScaleFinished,
                    defaultValue = 1f,
                    onReset = {
                        onImageScaleChange(1f)
                        onImageScaleFinished(1f)
                    },
                )
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_padding_left),
                    value = contentPaddingLeft,
                    valueRange = 0f..32f,
                    valueLabel = "${contentPaddingLeft.roundToInt()}dp",
                    onValueChange = onContentPaddingLeftChange,
                    onValueChangeFinished = onContentPaddingLeftFinished,
                    defaultValue = 12f,
                    onReset = {
                        onContentPaddingLeftChange(12f)
                        onContentPaddingLeftFinished(12f)
                    },
                )
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_padding_right),
                    value = contentPaddingRight,
                    valueRange = 0f..32f,
                    valueLabel = "${contentPaddingRight.roundToInt()}dp",
                    onValueChange = onContentPaddingRightChange,
                    onValueChangeFinished = onContentPaddingRightFinished,
                    defaultValue = 12f,
                    onReset = {
                        onContentPaddingRightChange(12f)
                        onContentPaddingRightFinished(12f)
                    },
                )
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_crop_left),
                    value = cropLeft,
                    valueRange = 0f..0.45f,
                    valueLabel = "${(cropLeft * 100).roundToInt()}%",
                    onValueChange = { onCropLeftChange(it.coerceIn(0f, 0.45f)) },
                    onValueChangeFinished = onCropLeftFinished,
                )
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_crop_top),
                    value = cropTop,
                    valueRange = 0f..0.45f,
                    valueLabel = "${(cropTop * 100).roundToInt()}%",
                    onValueChange = { onCropTopChange(it.coerceIn(0f, 0.45f)) },
                    onValueChangeFinished = onCropTopFinished,
                )
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_crop_right),
                    value = cropRight,
                    valueRange = 0f..0.45f,
                    valueLabel = "${(cropRight * 100).roundToInt()}%",
                    onValueChange = { onCropRightChange(it.coerceIn(0f, 0.45f)) },
                    onValueChangeFinished = onCropRightFinished,
                )
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_crop_bottom),
                    value = cropBottom,
                    valueRange = 0f..0.45f,
                    valueLabel = "${(cropBottom * 100).roundToInt()}%",
                    onValueChange = { onCropBottomChange(it.coerceIn(0f, 0.45f)) },
                    onValueChangeFinished = onCropBottomFinished,
                )
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_repeat_x_start),
                    value = repeatXStart,
                    valueRange = 0.05f..0.9f,
                    valueLabel = "${(repeatXStart * 100).roundToInt()}%",
                    onValueChange = {
                        val maxValue = (repeatXEnd - 0.01f).coerceAtLeast(0.05f)
                        onRepeatXStartChange(it.coerceIn(0.05f, maxValue))
                    },
                    onValueChangeFinished = onRepeatXStartFinished,
                )
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_repeat_x_end),
                    value = repeatXEnd,
                    valueRange = ((repeatXStart + 0.01f).coerceAtMost(0.95f))..0.95f,
                    valueLabel = "${(repeatXEnd * 100).roundToInt()}%",
                    onValueChange = {
                        val minValue = (repeatXStart + 0.01f).coerceAtMost(0.95f)
                        onRepeatXEndChange(it.coerceIn(minValue, 0.95f))
                    },
                    onValueChangeFinished = onRepeatXEndFinished,
                )
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_repeat_y_start),
                    value = repeatYStart,
                    valueRange = 0.05f..0.9f,
                    valueLabel = "${(repeatYStart * 100).roundToInt()}%",
                    onValueChange = {
                        val maxValue = (repeatYEnd - 0.01f).coerceAtLeast(0.05f)
                        onRepeatYStartChange(it.coerceIn(0.05f, maxValue))
                    },
                    onValueChangeFinished = onRepeatYStartFinished,
                )
                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.chat_style_bubble_repeat_y_end),
                    value = repeatYEnd,
                    valueRange = ((repeatYStart + 0.01f).coerceAtMost(0.95f))..0.95f,
                    valueLabel = "${(repeatYEnd * 100).roundToInt()}%",
                    onValueChange = {
                        val minValue = (repeatYStart + 0.01f).coerceAtMost(0.95f)
                        onRepeatYEndChange(it.coerceIn(minValue, 0.95f))
                    },
                    onValueChangeFinished = onRepeatYEndFinished,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}
