@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.kiyori.feature.settings.sections

import android.content.Context
import android.net.Uri
import android.os.Build
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Loop
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.components.KiyoriSettingsChoiceChipsRow
import com.kiyori.feature.settings.components.KiyoriSettingsSectionCard
import com.kiyori.feature.settings.components.KiyoriSettingsSectionDivider
import com.kiyori.feature.settings.components.KiyoriSettingsSliderRow
import com.kiyori.feature.settings.components.KiyoriSettingsSwitchRow
import com.kiyori.ui.components.kiyoriIconColor
import kotlin.math.roundToInt

private fun calculateLuminance(color: Color): Float {
    return 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
}

@Composable
internal fun ThemeSettingsBackgroundSection(
    context: Context,
    preferencesManager: UserPreferencesManager,
    saveThemeSettingsWithCharacterCard: SaveThemeSettingsAction,
    exoPlayer: ExoPlayer,
    launchImageCrop: (Uri) -> Unit,
    mediaPickerLauncher: ManagedActivityResultLauncher<Array<String>, Uri?>,
    scrollState: ScrollState,
    useBackgroundImageInput: Boolean,
    onUseBackgroundImageInputChange: (Boolean) -> Unit,
    backgroundMediaTypeInput: String,
    onBackgroundMediaTypeInputChange: (String) -> Unit,
    backgroundImageUriInput: String?,
    onClearBackgroundMedia: () -> Unit,
    backgroundImageOpacityInput: Float,
    onBackgroundImageOpacityInputChange: (Float) -> Unit,
    videoBackgroundMutedInput: Boolean,
    onVideoBackgroundMutedInputChange: (Boolean) -> Unit,
    videoBackgroundLoopInput: Boolean,
    onVideoBackgroundLoopInputChange: (Boolean) -> Unit,
    useBackgroundBlurInput: Boolean,
    onUseBackgroundBlurInputChange: (Boolean) -> Unit,
    backgroundBlurRadiusInput: Float,
    onBackgroundBlurRadiusInputChange: (Float) -> Unit,
    onFeedback: (String) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current

    KiyoriSettingsSectionCard(
        title = stringResource(R.string.theme_title_background),
        subtitle = stringResource(R.string.theme_custom_bg_desc),
        icon = Icons.Default.Image,
        iconTone = KiyoriSemanticTone.PINK,
    ) {
        KiyoriSettingsSwitchRow(
            title = stringResource(R.string.theme_use_custom_bg),
            description = stringResource(R.string.theme_custom_bg_desc),
            checked = useBackgroundImageInput,
            onCheckedChange = {
                onUseBackgroundImageInputChange(it)
                saveThemeSettingsWithCharacterCard {
                    preferencesManager.saveThemeSettings(useBackgroundImage = it)
                }
            },
        )

        AnimatedVisibility(visible = useBackgroundImageInput) {
            Column(modifier = Modifier.fillMaxWidth()) {
                KiyoriSettingsSectionDivider()

                KiyoriSettingsChoiceChipsRow(
                    title = stringResource(R.string.theme_media_type),
                    options =
                        listOf(
                            UserPreferencesManager.MEDIA_TYPE_IMAGE to stringResource(R.string.theme_media_image),
                            UserPreferencesManager.MEDIA_TYPE_VIDEO to stringResource(R.string.theme_media_video),
                        ),
                    selected = backgroundMediaTypeInput,
                    onSelect = { type ->
                        onBackgroundMediaTypeInputChange(type)
                        if (!backgroundImageUriInput.isNullOrEmpty()) {
                            saveThemeSettingsWithCharacterCard {
                                preferencesManager.saveThemeSettings(backgroundMediaType = type)
                            }
                        }
                    },
                )

                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!backgroundImageUriInput.isNullOrEmpty()) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(200.dp)
                                    .clip(KiyoriUiShapes.control)
                                    .border(1.dp, colors.divider, KiyoriUiShapes.control)
                                    .background(MaterialTheme.colorScheme.background),
                        ) {
                            if (backgroundMediaTypeInput == UserPreferencesManager.MEDIA_TYPE_IMAGE) {
                                val blurModifier =
                                    if (useBackgroundBlurInput && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        Modifier.blur(backgroundBlurRadiusInput.coerceIn(1f, 30f).dp)
                                    } else {
                                        Modifier
                                    }
                                Image(
                                    painter = rememberAsyncImagePainter(Uri.parse(backgroundImageUriInput)),
                                    contentDescription = stringResource(R.string.theme_background_preview),
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .then(blurModifier)
                                            .alpha(backgroundImageOpacityInput.coerceIn(0.1f, 1f)),
                                    contentScale = ContentScale.Crop,
                                )

                                IconButton(
                                    onClick = { launchImageCrop(Uri.parse(backgroundImageUriInput)) },
                                    modifier =
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(8.dp)
                                            .background(
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                                                CircleShape,
                                            ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Crop,
                                        contentDescription = stringResource(R.string.theme_recrop),
                                        tint = kiyoriIconColor(Icons.Default.Crop),
                                    )
                                }
                            } else {
                                val backgroundColor = MaterialTheme.colorScheme.background.toArgb()
                                val isLightTheme =
                                    calculateLuminance(MaterialTheme.colorScheme.background) > 0.5f

                                AndroidView(
                                    factory = { ctx ->
                                        (LayoutInflater.from(ctx).inflate(
                                            R.layout.view_background_texture_player,
                                            null,
                                            false,
                                        ) as PlayerView).apply {
                                            player = exoPlayer
                                            useController = false
                                            layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                            setBackgroundColor(backgroundColor)
                                            setShutterBackgroundColor(backgroundColor)
                                            setKeepContentOnPlayerReset(true)
                                            foreground =
                                                android.graphics.drawable.ColorDrawable(
                                                    android.graphics.Color.argb(
                                                        ((1f - backgroundImageOpacityInput) * 255).toInt(),
                                                        if (isLightTheme) 255 else 0,
                                                        if (isLightTheme) 255 else 0,
                                                        if (isLightTheme) 255 else 0,
                                                    ),
                                                )
                                        }
                                    },
                                    update = { view ->
                                        view.setBackgroundColor(backgroundColor)
                                        view.setShutterBackgroundColor(backgroundColor)
                                        view.setKeepContentOnPlayerReset(true)
                                        view.foreground =
                                            android.graphics.drawable.ColorDrawable(
                                                android.graphics.Color.argb(
                                                    ((1f - backgroundImageOpacityInput) * 255).toInt(),
                                                    if (isLightTheme) 255 else 0,
                                                    if (isLightTheme) 255 else 0,
                                                    if (isLightTheme) 255 else 0,
                                                ),
                                            )
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )

                                Row(
                                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    IconButton(
                                        onClick = {
                                            val newMuted = !videoBackgroundMutedInput
                                            onVideoBackgroundMutedInputChange(newMuted)
                                            saveThemeSettingsWithCharacterCard {
                                                preferencesManager.saveThemeSettings(
                                                    videoBackgroundMuted = newMuted,
                                                )
                                            }
                                        },
                                        modifier =
                                            Modifier.background(
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                                                CircleShape,
                                            ),
                                    ) {
                                        Icon(
                                            imageVector =
                                                if (videoBackgroundMutedInput) {
                                                    Icons.AutoMirrored.Outlined.VolumeOff
                                                } else {
                                                    Icons.AutoMirrored.Rounded.VolumeUp
                                                },
                                            contentDescription =
                                                if (videoBackgroundMutedInput) {
                                                    stringResource(R.string.theme_unmute)
                                                } else {
                                                    stringResource(R.string.theme_mute)
                                                },
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            val newLoop = !videoBackgroundLoopInput
                                            onVideoBackgroundLoopInputChange(newLoop)
                                            saveThemeSettingsWithCharacterCard {
                                                preferencesManager.saveThemeSettings(
                                                    videoBackgroundLoop = newLoop,
                                                )
                                            }
                                            onFeedback(
                                                if (newLoop) context.getString(R.string.theme_loop_enabled)
                                                else context.getString(R.string.theme_loop_disabled),
                                            )
                                        },
                                        modifier =
                                            Modifier.background(
                                                if (videoBackgroundLoopInput) {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                                } else {
                                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                                                },
                                                CircleShape,
                                            ),
                                    ) {
                                        Icon(
                                            if (videoBackgroundLoopInput) Icons.Default.Loop else Icons.Outlined.Loop,
                                            contentDescription =
                                                if (videoBackgroundLoopInput) {
                                                    stringResource(R.string.theme_loop_on)
                                                } else {
                                                    stringResource(R.string.theme_loop_off)
                                                },
                                            tint =
                                                if (videoBackgroundLoopInput) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.primary
                                                },
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .clip(KiyoriUiShapes.control)
                                    .border(1.dp, colors.divider, KiyoriUiShapes.control)
                                    .background(colors.pageBackground),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.theme_no_bg_selected),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryText,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                if (backgroundMediaTypeInput == UserPreferencesManager.MEDIA_TYPE_VIDEO) {
                                    mediaPickerLauncher.launch(arrayOf("video/*"))
                                } else {
                                    mediaPickerLauncher.launch(arrayOf("image/*"))
                                }
                            },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                if (backgroundMediaTypeInput == UserPreferencesManager.MEDIA_TYPE_VIDEO) {
                                    stringResource(R.string.theme_select_video)
                                } else {
                                    stringResource(R.string.theme_select_image)
                                },
                            )
                        }
                        if (!backgroundImageUriInput.isNullOrEmpty()) {
                            OutlinedButton(
                                onClick = onClearBackgroundMedia,
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text(stringResource(R.string.theme_bg_clear))
                            }
                        }
                    }
                }

                KiyoriSettingsSectionDivider()

                KiyoriSettingsSliderRow(
                    title = stringResource(R.string.theme_bg_opacity_label),
                    value = backgroundImageOpacityInput,
                    valueRange = 0.1f..1f,
                    valueLabel = "${(backgroundImageOpacityInput * 100).roundToInt()}%",
                    onValueChange = onBackgroundImageOpacityInputChange,
                    onValueChangeFinished = { committed ->
                        saveThemeSettingsWithCharacterCard {
                            preferencesManager.saveThemeSettings(backgroundImageOpacity = committed)
                        }
                    },
                    defaultValue = 0.3f,
                    onReset = {
                        onBackgroundImageOpacityInputChange(0.3f)
                        saveThemeSettingsWithCharacterCard {
                            preferencesManager.saveThemeSettings(backgroundImageOpacity = 0.3f)
                        }
                    },
                )

                KiyoriSettingsSectionDivider()

                KiyoriSettingsSwitchRow(
                    title = stringResource(R.string.theme_background_blur),
                    description = stringResource(R.string.theme_background_blur_desc),
                    checked = useBackgroundBlurInput,
                    onCheckedChange = {
                        onUseBackgroundBlurInputChange(it)
                        saveThemeSettingsWithCharacterCard {
                            preferencesManager.saveThemeSettings(useBackgroundBlur = it)
                        }
                    },
                )

                AnimatedVisibility(visible = useBackgroundBlurInput) {
                    KiyoriSettingsSliderRow(
                        title = stringResource(R.string.theme_background_blur_radius),
                        value = backgroundBlurRadiusInput,
                        valueRange = 1f..30f,
                        valueLabel = "${backgroundBlurRadiusInput.roundToInt()}",
                        onValueChange = onBackgroundBlurRadiusInputChange,
                        onValueChangeFinished = { committed ->
                            saveThemeSettingsWithCharacterCard {
                                preferencesManager.saveThemeSettings(backgroundBlurRadius = committed)
                            }
                        },
                        defaultValue = 10f,
                        onReset = {
                            onBackgroundBlurRadiusInputChange(10f)
                            saveThemeSettingsWithCharacterCard {
                                preferencesManager.saveThemeSettings(backgroundBlurRadius = 10f)
                            }
                        },
                    )
                }
            }
        }
    }
}
