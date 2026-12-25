package com.kiyori.feature.settings.sections

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.chat.components.style.bubble.BubbleImageStyleConfig
import com.kiyori.feature.settings.components.KiyoriSettingsChoiceChipsRow
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import com.kiyori.ui.components.settings.KiyoriSettingsSwitchRow
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal typealias SaveThemeSettingsAction = (suspend () -> Unit) -> Unit

private enum class ThemeModeChoice {
    SYSTEM,
    LIGHT,
    DARK,
}

@Composable
internal fun ThemeSettingsCharacterBindingInfoCard(
    aiAvatarUri: String?,
    activeCharacterName: String?,
    isGroupTarget: Boolean,
    cardColors: CardColors,
) {
    val colors = LocalKiyoriSettingsColors.current
    KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (!aiAvatarUri.isNullOrBlank()) {
                    Image(
                        painter = rememberAsyncImagePainter(Uri.parse(aiAvatarUri)),
                        contentDescription = stringResource(R.string.character_avatar),
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Icon(
                        Icons.Default.Person,
                        contentDescription = stringResource(R.string.character_card_default_avatar),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text =
                        if (isGroupTarget) {
                            stringResource(R.string.current_character_group, activeCharacterName ?: "")
                        } else {
                            stringResource(R.string.current_character, activeCharacterName ?: "")
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent,
                )
                Text(
                    text =
                        if (isGroupTarget) {
                            stringResource(R.string.theme_auto_bind_character_group)
                        } else {
                            stringResource(R.string.theme_auto_bind_character_card)
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }

            Icon(
                Icons.Default.Link,
                contentDescription = stringResource(R.string.bind),
                tint = kiyoriIconColor(Icons.Default.Link),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun ThemeSettingsThemeModeSection(
    useSystemThemeInput: Boolean,
    onUseSystemThemeInputChange: (Boolean) -> Unit,
    themeModeInput: String,
    onThemeModeInputChange: (String) -> Unit,
    saveThemeSettingsWithCharacterCard: SaveThemeSettingsAction,
    preferencesManager: UserPreferencesManager,
) {
    val selectedChoice =
        when {
            useSystemThemeInput -> ThemeModeChoice.SYSTEM
            themeModeInput == UserPreferencesManager.THEME_MODE_DARK -> ThemeModeChoice.DARK
            else -> ThemeModeChoice.LIGHT
        }

    KiyoriSettingsSectionCard(
        title = stringResource(R.string.theme_title_mode),
        subtitle = stringResource(R.string.theme_follow_system_desc),
        icon = Icons.Default.Brightness4,
        iconTone = KiyoriSemanticTone.BLUE,
    ) {
        KiyoriSettingsChoiceChipsRow(
            title = stringResource(R.string.theme_select),
            options =
                listOf(
                    ThemeModeChoice.SYSTEM to stringResource(R.string.theme_follow_system),
                    ThemeModeChoice.LIGHT to stringResource(R.string.theme_light),
                    ThemeModeChoice.DARK to stringResource(R.string.theme_dark),
                ),
            selected = selectedChoice,
            onSelect = { choice ->
                when (choice) {
                    ThemeModeChoice.SYSTEM -> {
                        onUseSystemThemeInputChange(true)
                        saveThemeSettingsWithCharacterCard {
                            preferencesManager.saveThemeSettings(useSystemTheme = true)
                        }
                    }
                    ThemeModeChoice.LIGHT -> {
                        onUseSystemThemeInputChange(false)
                        onThemeModeInputChange(UserPreferencesManager.THEME_MODE_LIGHT)
                        saveThemeSettingsWithCharacterCard {
                            preferencesManager.saveThemeSettings(
                                useSystemTheme = false,
                                themeMode = UserPreferencesManager.THEME_MODE_LIGHT,
                            )
                        }
                    }
                    ThemeModeChoice.DARK -> {
                        onUseSystemThemeInputChange(false)
                        onThemeModeInputChange(UserPreferencesManager.THEME_MODE_DARK)
                        saveThemeSettingsWithCharacterCard {
                            preferencesManager.saveThemeSettings(
                                useSystemTheme = false,
                                themeMode = UserPreferencesManager.THEME_MODE_DARK,
                            )
                        }
                    }
                }
            },
        )
    }
}

@Composable
internal fun ThemeSettingsDisplayOptionsSection(
    showThinkingProcessInput: Boolean,
    onShowThinkingProcessInputChange: (Boolean) -> Unit,
    showStatusTagsInput: Boolean,
    onShowStatusTagsInputChange: (Boolean) -> Unit,
    showModelProviderInput: Boolean,
    onShowModelProviderInputChange: (Boolean) -> Unit,
    showModelNameInput: Boolean,
    onShowModelNameInputChange: (Boolean) -> Unit,
    showRoleNameInput: Boolean,
    onShowRoleNameInputChange: (Boolean) -> Unit,
    showUserNameInput: Boolean,
    onShowUserNameInputChange: (Boolean) -> Unit,
    showMessageTokenStatsInput: Boolean,
    onShowMessageTokenStatsInputChange: (Boolean) -> Unit,
    showMessageTimingStatsInput: Boolean,
    onShowMessageTimingStatsInputChange: (Boolean) -> Unit,
    showMessageTimestampInput: Boolean,
    onShowMessageTimestampInputChange: (Boolean) -> Unit,
    showInputProcessingStatusInput: Boolean,
    onShowInputProcessingStatusInputChange: (Boolean) -> Unit,
    showChatFloatingDotsAnimationInput: Boolean,
    onShowChatFloatingDotsAnimationInputChange: (Boolean) -> Unit,
    saveThemeSettingsWithCharacterCard: SaveThemeSettingsAction,
    preferencesManager: UserPreferencesManager,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        KiyoriSettingsSectionCard(
            title = stringResource(R.string.theme_display_group_identity_title),
            subtitle = stringResource(R.string.theme_display_group_identity_desc),
            icon = Icons.Default.Visibility,
            iconTone = KiyoriSemanticTone.GREEN,
        ) {
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_role_name),
                description = stringResource(R.string.show_role_name_description),
                checked = showRoleNameInput,
                onCheckedChange = {
                    onShowRoleNameInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showRoleName = it)
                    }
                },
            )
            KiyoriSettingsSectionDivider()
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_user_name),
                description = stringResource(R.string.show_user_name_description),
                checked = showUserNameInput,
                onCheckedChange = {
                    onShowUserNameInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showUserName = it)
                    }
                },
            )
            KiyoriSettingsSectionDivider()
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_model_name),
                description = stringResource(R.string.show_model_name_description),
                checked = showModelNameInput,
                onCheckedChange = {
                    onShowModelNameInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showModelName = it)
                    }
                },
            )
            KiyoriSettingsSectionDivider()
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_model_provider),
                description = stringResource(R.string.show_model_provider_description),
                checked = showModelProviderInput,
                onCheckedChange = {
                    onShowModelProviderInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showModelProvider = it)
                    }
                },
            )
        }

        KiyoriSettingsSectionCard(
            title = stringResource(R.string.theme_display_group_status_title),
            subtitle = stringResource(R.string.theme_display_group_status_desc),
            icon = Icons.Default.Info,
            iconTone = KiyoriSemanticTone.CYAN,
        ) {
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_thinking_process),
                description = stringResource(R.string.show_thinking_process_desc),
                checked = showThinkingProcessInput,
                onCheckedChange = {
                    onShowThinkingProcessInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showThinkingProcess = it)
                    }
                },
            )
            KiyoriSettingsSectionDivider()
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_status_tags),
                description = stringResource(R.string.show_status_tags_desc),
                checked = showStatusTagsInput,
                onCheckedChange = {
                    onShowStatusTagsInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showStatusTags = it)
                    }
                },
            )
            KiyoriSettingsSectionDivider()
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_message_token_stats),
                description = stringResource(R.string.show_message_token_stats_description),
                checked = showMessageTokenStatsInput,
                onCheckedChange = {
                    onShowMessageTokenStatsInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showMessageTokenStats = it)
                    }
                },
            )
            KiyoriSettingsSectionDivider()
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_message_timing_stats),
                description = stringResource(R.string.show_message_timing_stats_description),
                checked = showMessageTimingStatsInput,
                onCheckedChange = {
                    onShowMessageTimingStatsInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showMessageTimingStats = it)
                    }
                },
            )
            KiyoriSettingsSectionDivider()
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_message_timestamp),
                description = stringResource(R.string.show_message_timestamp_description),
                checked = showMessageTimestampInput,
                onCheckedChange = {
                    onShowMessageTimestampInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showMessageTimestamp = it)
                    }
                },
            )
            KiyoriSettingsSectionDivider()
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_input_processing_status),
                description = stringResource(R.string.show_input_processing_status_desc),
                checked = showInputProcessingStatusInput,
                onCheckedChange = {
                    onShowInputProcessingStatusInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showInputProcessingStatus = it)
                    }
                },
            )
            KiyoriSettingsSectionDivider()
            KiyoriSettingsSwitchRow(
                title = stringResource(R.string.show_chat_floating_dots_animation),
                description = stringResource(R.string.show_chat_floating_dots_animation_desc),
                checked = showChatFloatingDotsAnimationInput,
                onCheckedChange = {
                    onShowChatFloatingDotsAnimationInputChange(it)
                    saveThemeSettingsWithCharacterCard {
                        preferencesManager.saveThemeSettings(showChatFloatingDotsAnimation = it)
                    }
                },
            )
        }
    }
}

@Composable
internal fun NineSliceSourcePreviewCard(
    title: String,
    imageStyle: BubbleImageStyleConfig,
) {
    val bitmap = rememberSourcePreviewBitmap(imageStyle.imageUri)
    // 裁剪/重复参考线叠在任意底图上，使用语义 error 色保持与主题一致的对比度。
    val guideColor = MaterialTheme.colorScheme.error

    com.kiyori.ui.components.KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        tier = com.kiyori.design.theme.KiyoriSurfaceTier.CARD,
        cornerRadius = 12.dp,
        containerColor = LocalKiyoriSettingsColors.current.pageBackground,
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = LocalKiyoriSettingsColors.current.secondaryText,
            )

            bitmap?.let { previewBitmap ->
                Canvas(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .height(84.dp),
                ) {
                    val srcWidth = previewBitmap.width.coerceAtLeast(1)
                    val srcHeight = previewBitmap.height.coerceAtLeast(1)
                    val fitScale =
                        min(
                            size.width / srcWidth.toFloat(),
                            size.height / srcHeight.toFloat(),
                        )

                    val drawWidth = max(1, (srcWidth * fitScale).roundToInt())
                    val drawHeight = max(1, (srcHeight * fitScale).roundToInt())
                    val drawLeft = ((size.width - drawWidth.toFloat()) / 2f).roundToInt()
                    val drawTop = ((size.height - drawHeight.toFloat()) / 2f).roundToInt()

                    drawImage(
                        image = previewBitmap,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(srcWidth, srcHeight),
                        dstOffset = IntOffset(drawLeft, drawTop),
                        dstSize = IntSize(drawWidth, drawHeight),
                    )

                    val cropLeft = imageStyle.cropLeftRatio.coerceIn(0f, 0.45f)
                    val cropTop = imageStyle.cropTopRatio.coerceIn(0f, 0.45f)
                    val cropRight = imageStyle.cropRightRatio.coerceIn(0f, 0.45f)
                    val cropBottom = imageStyle.cropBottomRatio.coerceIn(0f, 0.45f)
                    val repeatXStart = imageStyle.repeatXStartRatio.coerceIn(0.05f, 0.9f)
                    val repeatXEnd = imageStyle.repeatXEndRatio.coerceIn(repeatXStart + 0.01f, 0.95f)
                    val repeatYStart = imageStyle.repeatYStartRatio.coerceIn(0.05f, 0.9f)
                    val repeatYEnd = imageStyle.repeatYEndRatio.coerceIn(repeatYStart + 0.01f, 0.95f)

                    val srcLeft = (srcWidth * cropLeft).roundToInt().coerceIn(0, srcWidth - 1)
                    val srcTop = (srcHeight * cropTop).roundToInt().coerceIn(0, srcHeight - 1)
                    val srcRight = (srcWidth * (1f - cropRight)).roundToInt().coerceIn(srcLeft + 1, srcWidth)
                    val srcBottom = (srcHeight * (1f - cropBottom)).roundToInt().coerceIn(srcTop + 1, srcHeight)
                    val croppedWidth = (srcRight - srcLeft).coerceAtLeast(1)
                    val croppedHeight = (srcBottom - srcTop).coerceAtLeast(1)

                    val repeatStartXPx =
                        if (croppedWidth < 3) 0
                        else (croppedWidth * repeatXStart).roundToInt().coerceIn(1, croppedWidth - 2)
                    val repeatEndXPx =
                        if (croppedWidth < 3) croppedWidth
                        else (croppedWidth * repeatXEnd).roundToInt().coerceIn(repeatStartXPx + 1, croppedWidth - 1)
                    val repeatStartYPx =
                        if (croppedHeight < 3) 0
                        else (croppedHeight * repeatYStart).roundToInt().coerceIn(1, croppedHeight - 2)
                    val repeatEndYPx =
                        if (croppedHeight < 3) croppedHeight
                        else (croppedHeight * repeatYEnd).roundToInt().coerceIn(repeatStartYPx + 1, croppedHeight - 1)

                    val cropLeftX = drawLeft + srcLeft * fitScale
                    val cropRightX = drawLeft + srcRight * fitScale
                    val cropTopY = drawTop + srcTop * fitScale
                    val cropBottomY = drawTop + srcBottom * fitScale
                    val leftX = drawLeft + (srcLeft + repeatStartXPx) * fitScale
                    val rightX = drawLeft + (srcLeft + repeatEndXPx) * fitScale
                    val topY = drawTop + (srcTop + repeatStartYPx) * fitScale
                    val bottomY = drawTop + (srcTop + repeatEndYPx) * fitScale
                    val lineColor = guideColor.copy(alpha = 0.9f)
                    val borderColor = guideColor.copy(alpha = 0.4f)
                    val strokeWidth = 1.dp.toPx().coerceAtLeast(1f)

                    drawLine(borderColor, Offset(cropLeftX, cropTopY), Offset(cropRightX, cropTopY), strokeWidth)
                    drawLine(borderColor, Offset(cropLeftX, cropBottomY), Offset(cropRightX, cropBottomY), strokeWidth)
                    drawLine(borderColor, Offset(cropLeftX, cropTopY), Offset(cropLeftX, cropBottomY), strokeWidth)
                    drawLine(borderColor, Offset(cropRightX, cropTopY), Offset(cropRightX, cropBottomY), strokeWidth)

                    drawLine(lineColor, Offset(leftX, cropTopY), Offset(leftX, cropBottomY), strokeWidth)
                    drawLine(lineColor, Offset(rightX, cropTopY), Offset(rightX, cropBottomY), strokeWidth)
                    drawLine(lineColor, Offset(cropLeftX, topY), Offset(cropRightX, topY), strokeWidth)
                    drawLine(lineColor, Offset(cropLeftX, bottomY), Offset(cropRightX, bottomY), strokeWidth)
                }
            }
        }
    }
}

@Composable
private fun rememberSourcePreviewBitmap(uriString: String): ImageBitmap? {
    val context = LocalContext.current
    var bitmap by remember(uriString) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(context, uriString) {
        if (uriString.isBlank()) {
            bitmap = null
            return@LaunchedEffect
        }
        bitmap =
            withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(uriString))?.use { input ->
                        BitmapFactory.decodeStream(input)?.asImageBitmap()
                    }
                }.getOrNull()
            }
    }

    return bitmap
}
