package com.kiyori.feature.settings.sections

import android.content.Context
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveConfiguredFontFamily
import com.kiyori.feature.settings.components.AvatarPicker
import com.kiyori.feature.settings.components.KiyoriSettingsChoiceChipsRow
import com.kiyori.feature.settings.components.KiyoriSettingsRadioRow
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.feature.settings.components.KiyoriSettingsSliderRow
import com.kiyori.feature.settings.components.KiyoriSettingsSwitchRow
import com.kiyori.feature.settings.screens.theme.GlobalFontLivePreviewCard
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
internal fun ThemeSettingsFontSection(
    context: Context,
    preferencesManager: UserPreferencesManager,
    saveThemeSettingsWithCharacterCard: SaveThemeSettingsAction,
    useCustomFontInput: Boolean,
    onUseCustomFontInputChange: (Boolean) -> Unit,
    fontTypeInput: String,
    onFontTypeInputChange: (String) -> Unit,
    systemFontNameInput: String,
    onSystemFontNameInputChange: (String) -> Unit,
    customFontPathInput: String?,
    onCustomFontPathInputChange: (String?) -> Unit,
    fontScaleInput: Float,
    onFontScaleInputChange: (Float) -> Unit,
    onPickFont: () -> Unit,
) {
    val currentLocale = LocalConfiguration.current.locales[0]
    val colors = LocalKiyoriSettingsColors.current
    val previewFontFamily =
        remember(context, useCustomFontInput, fontTypeInput, systemFontNameInput, customFontPathInput) {
            resolveConfiguredFontFamily(
                context = context,
                useCustomFont = useCustomFontInput,
                fontType = fontTypeInput,
                systemFontName = systemFontNameInput,
                customFontPath = customFontPathInput,
            )
        }

    KiyoriSettingsSectionCard(
        title = stringResource(R.string.theme_font_settings),
        subtitle = stringResource(R.string.use_system_or_custom_font),
        icon = Icons.Default.TextFields,
        iconTone = KiyoriSemanticTone.PURPLE,
    ) {
        GlobalFontLivePreviewCard(
            fontFamily = previewFontFamily,
            fontScale = fontScaleInput,
        )

        KiyoriSettingsSectionDivider()

        // 全局字号始终可见，不再隐藏在“启用自定义字体”开关之内。
        KiyoriSettingsSliderRow(
            title = stringResource(R.string.theme_global_font_scale_title),
            description = stringResource(R.string.theme_global_font_scale_desc),
            value = fontScaleInput,
            valueRange = 0.8f..1.5f,
            steps = 6,
            valueLabel = "${String.format(currentLocale, "%.1f", fontScaleInput)}x",
            onValueChange = onFontScaleInputChange,
            onValueChangeFinished = { committed ->
                saveThemeSettingsWithCharacterCard {
                    preferencesManager.saveThemeSettings(fontScale = committed)
                }
            },
            defaultValue = 1.0f,
            onReset = {
                onFontScaleInputChange(1.0f)
                saveThemeSettingsWithCharacterCard {
                    preferencesManager.saveThemeSettings(fontScale = 1.0f)
                }
            },
        )

        KiyoriSettingsSectionDivider()

        KiyoriSettingsSwitchRow(
            title = stringResource(R.string.enable_custom_font),
            description = stringResource(R.string.use_system_or_custom_font),
            checked = useCustomFontInput,
            onCheckedChange = {
                onUseCustomFontInputChange(it)
                saveThemeSettingsWithCharacterCard {
                    preferencesManager.saveThemeSettings(useCustomFont = it)
                }
            },
        )

        AnimatedVisibility(visible = useCustomFontInput) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                KiyoriSettingsSectionDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = fontTypeInput == UserPreferencesManager.FONT_TYPE_SYSTEM,
                        onClick = {
                            onFontTypeInputChange(UserPreferencesManager.FONT_TYPE_SYSTEM)
                            saveThemeSettingsWithCharacterCard {
                                preferencesManager.saveThemeSettings(
                                    fontType = UserPreferencesManager.FONT_TYPE_SYSTEM,
                                )
                            }
                        },
                        label = { Text(stringResource(R.string.system_font)) },
                        shape = KiyoriUiShapes.control,
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.accent.copy(alpha = 0.14f),
                                selectedLabelColor = colors.accent,
                            ),
                    )
                    FilterChip(
                        selected = fontTypeInput == UserPreferencesManager.FONT_TYPE_FILE,
                        onClick = {
                            onFontTypeInputChange(UserPreferencesManager.FONT_TYPE_FILE)
                            saveThemeSettingsWithCharacterCard {
                                preferencesManager.saveThemeSettings(
                                    fontType = UserPreferencesManager.FONT_TYPE_FILE,
                                )
                            }
                        },
                        label = { Text(stringResource(R.string.custom_font_file)) },
                        shape = KiyoriUiShapes.control,
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.accent.copy(alpha = 0.14f),
                                selectedLabelColor = colors.accent,
                            ),
                    )
                }

                when (fontTypeInput) {
                    UserPreferencesManager.FONT_TYPE_SYSTEM -> {
                        listOf(
                            Triple(UserPreferencesManager.SYSTEM_FONT_DEFAULT, stringResource(R.string.theme_font_default), FontFamily.Default),
                            Triple(UserPreferencesManager.SYSTEM_FONT_SERIF, stringResource(R.string.theme_font_serif), FontFamily.Serif),
                            Triple(UserPreferencesManager.SYSTEM_FONT_SANS_SERIF, stringResource(R.string.theme_font_sans_serif), FontFamily.SansSerif),
                            Triple(UserPreferencesManager.SYSTEM_FONT_MONOSPACE, stringResource(R.string.theme_font_monospace), FontFamily.Monospace),
                            Triple(UserPreferencesManager.SYSTEM_FONT_CURSIVE, stringResource(R.string.theme_font_cursive), FontFamily.Cursive),
                        ).forEach { (fontName, displayName, previewFamily) ->
                            KiyoriSettingsRadioRow(
                                title = displayName,
                                selected = systemFontNameInput == fontName,
                                previewFontFamily = previewFamily,
                                onClick = {
                                    onSystemFontNameInputChange(fontName)
                                    saveThemeSettingsWithCharacterCard {
                                        preferencesManager.saveThemeSettings(systemFontName = fontName)
                                    }
                                },
                            )
                        }
                    }

                    UserPreferencesManager.FONT_TYPE_FILE -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.font_file_support_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = onPickFont,
                                    shape = KiyoriUiShapes.control,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        Icons.Outlined.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.select_font_file))
                                }

                                if (!customFontPathInput.isNullOrEmpty()) {
                                    OutlinedButton(
                                        onClick = {
                                            onCustomFontPathInputChange(null)
                                            saveThemeSettingsWithCharacterCard {
                                                preferencesManager.saveThemeSettings(customFontPath = "")
                                            }
                                        },
                                        shape = KiyoriUiShapes.control,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Clear,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(stringResource(R.string.clear_font))
                                    }
                                }
                            }

                            if (!customFontPathInput.isNullOrEmpty()) {
                                Text(
                                    text =
                                        stringResource(
                                            R.string.current_font_file_path,
                                            customFontPathInput.substringAfterLast("/"),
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
}

@Composable
internal fun ThemeSettingsAvatarSection(
    scope: CoroutineScope,
    preferencesManager: UserPreferencesManager,
    displayPreferencesManager: DisplayPreferencesManager,
    saveThemeSettingsWithCharacterCard: SaveThemeSettingsAction,
    userAvatarUriInput: String?,
    onUserAvatarUriInputChange: (String?) -> Unit,
    globalUserAvatarUriInput: String?,
    onGlobalUserAvatarUriInputChange: (String?) -> Unit,
    savedGlobalUserName: String?,
    globalUserNameInput: String?,
    onGlobalUserNameInputChange: (String?) -> Unit,
    avatarShapeInput: String,
    onAvatarShapeInputChange: (String) -> Unit,
    avatarCornerRadiusInput: Float,
    onAvatarCornerRadiusInputChange: (Float) -> Unit,
    avatarImagePicker: ManagedActivityResultLauncher<String, Uri?>,
    onAvatarPickerModeChange: (String) -> Unit,
    onFeedback: (String) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val currentDraftName = globalUserNameInput.orEmpty()
    val persistedName = savedGlobalUserName.orEmpty()
    val isNameDirty = currentDraftName != persistedName
    val savedToast = stringResource(R.string.theme_saved)

    KiyoriSettingsSectionCard(
        title = stringResource(R.string.avatar_customization_title),
        subtitle = stringResource(R.string.theme_avatar_description),
        icon = Icons.Default.Person,
        iconTone = KiyoriSemanticTone.ORANGE,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            AvatarPicker(
                label = stringResource(R.string.user_avatar_label),
                avatarUri = userAvatarUriInput,
                onAvatarChange = {
                    onAvatarPickerModeChange("user")
                    avatarImagePicker.launch("image/*")
                },
                onAvatarReset = {
                    onUserAvatarUriInputChange(null)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(customUserAvatarUri = "")
                    }
                },
            )

            AvatarPicker(
                label = stringResource(R.string.global_user_avatar_label),
                avatarUri = globalUserAvatarUriInput,
                onAvatarChange = {
                    onAvatarPickerModeChange("global_user")
                    avatarImagePicker.launch("image/*")
                },
                onAvatarReset = {
                    onGlobalUserAvatarUriInputChange(null)
                    scope.launch {
                        displayPreferencesManager.saveDisplaySettings(globalUserAvatarUri = "")
                    }
                },
            )
        }

        KiyoriSettingsSectionDivider()

        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.global_user_name_title),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.primaryText,
            )
            KiyoriOutlinedTextField(
                value = currentDraftName,
                onValueChange = { onGlobalUserNameInputChange(it) },
                label = { Text(stringResource(R.string.global_user_name_label)) },
                placeholder = { Text(stringResource(R.string.global_user_name_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (currentDraftName.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    onGlobalUserNameInputChange("")
                                    scope.launch {
                                        displayPreferencesManager.saveDisplaySettings(globalUserName = "")
                                        onFeedback(savedToast)
                                    }
                                },
                            ) {
                                Icon(
                                    Icons.Outlined.Clear,
                                    contentDescription = stringResource(R.string.clear_action),
                                )
                            }
                        }
                        if (isNameDirty) {
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        displayPreferencesManager.saveDisplaySettings(
                                            globalUserName = currentDraftName,
                                        )
                                        onFeedback(savedToast)
                                    }
                                },
                            ) {
                                Icon(
                                    Icons.Outlined.Save,
                                    contentDescription = stringResource(R.string.save_action),
                                    tint = colors.accent,
                                )
                            }
                        }
                    }
                },
            )
            Text(
                text = stringResource(R.string.global_user_name_desc),
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }

        KiyoriSettingsSectionDivider()

        KiyoriSettingsChoiceChipsRow(
            title = stringResource(R.string.avatar_shape_title),
            options =
                listOf(
                    UserPreferencesManager.AVATAR_SHAPE_CIRCLE to stringResource(R.string.avatar_shape_circle),
                    UserPreferencesManager.AVATAR_SHAPE_SQUARE to stringResource(R.string.avatar_shape_square),
                ),
            selected = avatarShapeInput,
            onSelect = { shape ->
                onAvatarShapeInputChange(shape)
                saveThemeSettingsWithCharacterCard {
                    preferencesManager.saveThemeSettings(avatarShape = shape)
                }
            },
        )

        AnimatedVisibility(visible = avatarShapeInput == UserPreferencesManager.AVATAR_SHAPE_SQUARE) {
            Column(modifier = Modifier.fillMaxWidth()) {
                KiyoriSettingsSectionDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.avatar_corner_radius),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = colors.primaryText,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val newValue = (avatarCornerRadiusInput - 1f).coerceIn(0f, 16f)
                                onAvatarCornerRadiusInputChange(newValue)
                                saveThemeSettingsWithCharacterCard {
                                    preferencesManager.saveThemeSettings(avatarCornerRadius = newValue)
                                }
                            },
                            enabled = avatarCornerRadiusInput > 0f,
                            shape = CircleShape,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                Icons.Default.Remove,
                                contentDescription = stringResource(R.string.avatar_corner_decrease),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = "${avatarCornerRadiusInput.toInt()} dp",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.accent,
                        )
                        OutlinedButton(
                            onClick = {
                                val newValue = (avatarCornerRadiusInput + 1f).coerceIn(0f, 16f)
                                onAvatarCornerRadiusInputChange(newValue)
                                saveThemeSettingsWithCharacterCard {
                                    preferencesManager.saveThemeSettings(avatarCornerRadius = newValue)
                                }
                            },
                            enabled = avatarCornerRadiusInput < 16f,
                            shape = CircleShape,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Add,
                                contentDescription = stringResource(R.string.avatar_corner_increase),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
