package com.kiyori.feature.assistant.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.assistant.viewmodel.AssistantConfigViewModel
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.avatar.common.control.AvatarController
import com.kiyori.runtime.avatar.common.control.AvatarSettingKeys
import com.kiyori.runtime.avatar.common.state.AvatarEmotion
import com.kiyori.runtime.avatar.common.view.AvatarView
import com.kiyori.runtime.avatar.impl.factory.AvatarRendererFactoryImpl
import com.kiyori.ui.components.KiyoriStateMessage

@Composable
fun AvatarPreviewSection(
    modifier: Modifier = Modifier,
    uiState: AssistantConfigViewModel.UiState,
    avatarController: AvatarController?,
    showPreviewContent: Boolean = true,
    onPreviewError: (String) -> Unit,
) {
    val rendererFactory = remember { AvatarRendererFactoryImpl() }
    val colors = LocalKiyoriSettingsColors.current
    val avatarPreviewErrorLogTemplate = stringResource(R.string.avatar_preview_error_log)
    val avatarPreviewFailedMessage = stringResource(R.string.avatar_preview_failed)

    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
        border = BorderStroke(width = 0.8.dp, color = colors.divider),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        if (showPreviewContent) {
            Box(modifier = Modifier.fillMaxSize()) {
                val currentModel = uiState.currentAvatarModel
                if (currentModel != null) {
                    if (avatarController != null) {
                        val lastEmotionAnimationMappingState =
                            remember(avatarController) {
                                mutableStateOf<Map<AvatarEmotion, String>>(emptyMap())
                            }
                        val emotionMappingInitializedState =
                            remember(avatarController) {
                                mutableStateOf(false)
                            }

                        LaunchedEffect(avatarController, uiState.emotionAnimationMapping) {
                            val latestMapping = uiState.emotionAnimationMapping
                            val previousMapping = lastEmotionAnimationMappingState.value

                            avatarController.updateEmotionAnimationMapping(latestMapping)

                            if (emotionMappingInitializedState.value) {
                                val changedEmotion =
                                    latestMapping.keys.firstOrNull { emotion ->
                                        previousMapping[emotion] != latestMapping[emotion]
                                    } ?: previousMapping.keys.firstOrNull { emotion ->
                                        !latestMapping.containsKey(emotion)
                                    }

                                changedEmotion?.let { emotion ->
                                    avatarController.setEmotion(emotion)
                                }
                            } else {
                                emotionMappingInitializedState.value = true
                            }

                            lastEmotionAnimationMappingState.value = latestMapping
                        }

                        LaunchedEffect(avatarController, uiState.moodAnimationMapping) {
                            avatarController.updateTriggerAnimationMapping(
                                uiState.moodAnimationMapping
                            )
                        }

                        val runtimeSettings =
                            remember(uiState.config) {
                                uiState.config?.let { settings ->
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

                        LaunchedEffect(avatarController, runtimeSettings) {
                            runtimeSettings?.let { avatarController.updateSettings(it) }
                        }

                        AvatarView(
                            modifier = Modifier.fillMaxSize(),
                            model = currentModel,
                            controller = avatarController,
                            rendererFactory = rendererFactory,
                            onError = { error ->
                                AppLogger.e(
                                    "AvatarPreviewSection",
                                    avatarPreviewErrorLogTemplate.format(error)
                                )
                                onPreviewError(
                                    avatarPreviewFailedMessage,
                                )
                            }
                        )

                    } else {
                        KiyoriStateMessage(
                            title =
                                stringResource(
                                    R.string.unsupported_model_type,
                                    currentModel.type.name
                                ),
                            icon = Icons.Outlined.WarningAmber,
                            iconTint = MaterialTheme.colorScheme.error,
                            iconContainerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                } else {
                    KiyoriStateMessage(
                        title =
                            if (uiState.avatarConfigs.isEmpty()) {
                                stringResource(R.string.no_models_available)
                            } else {
                                stringResource(R.string.please_select_model)
                            },
                        icon = Icons.Outlined.Face,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

            }
        }
    }
}
