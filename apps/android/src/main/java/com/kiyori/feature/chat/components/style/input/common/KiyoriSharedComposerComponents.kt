package com.kiyori.feature.chat.components.style.input.common

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.isLiquidGlassSupported
import com.kiyori.design.theme.isWaterGlassSupported
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressableScale
import com.kiyori.design.theme.liquidGlass
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kiyori.design.theme.waterGlass
import com.kiyori.feature.chat.components.AttachmentChip
import com.kiyori.feature.chat.components.SimpleLinearProgressIndicator
import com.kiyori.feature.chat.components.cleanMessageContentForReplyPreview
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.services.core.ConversationSubmitCoordinator
import com.kiyori.platform.services.core.FollowUpSubmitResult
import com.kiyori.platform.services.core.FrozenFollowUpDraft
import com.kiyori.platform.services.core.InTurnFollowUpAction
import com.kiyori.ui.common.animations.SimpleAnimatedVisibility
import com.kiyori.ui.engines.ConversationExecution
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Shared composer metrics aligned with dsh-Go `composer.dart` and Kiyori layout specs.
 */
object KiyoriComposerMetrics {
    val VisualKeySize: Dp = 36.dp
    val MinTouchTarget: Dp = 48.dp
    val KeyGap: Dp = 6.dp
    val InputFontSize: TextUnit = 15.sp
    val InputLineHeight: TextUnit = 22.sp
    val IconSize: Dp = 20.dp
    val PrimaryActionIconSize: Dp = 18.dp
    val DefaultCornerRadius: Dp = 24.dp
    val MinCornerRadius: Dp = 22.dp
    val MaxCornerRadius: Dp = 26.dp
    val SurfaceHorizontalPadding: Dp = 12.dp
    val SurfaceVerticalPadding: Dp = 8.dp
}

/**
 * Primary composer action button states shared by Agent and Classic modes.
 */
enum class KiyoriComposerPrimaryMode {
    IDLE_MIC,
    READY_SEND,
    PROCESSING_STOP,
    PROCESSING_QUEUE_OR_STEER,
}

fun resolveKiyoriComposerPrimaryMode(
    isProcessing: Boolean,
    hasDraftOrAttachments: Boolean,
): KiyoriComposerPrimaryMode =
    when {
        isProcessing && hasDraftOrAttachments -> KiyoriComposerPrimaryMode.PROCESSING_QUEUE_OR_STEER
        isProcessing -> KiyoriComposerPrimaryMode.PROCESSING_STOP
        hasDraftOrAttachments -> KiyoriComposerPrimaryMode.READY_SEND
        else -> KiyoriComposerPrimaryMode.IDLE_MIC
    }

/**
 * Aligned with dsh-Go `Composer.linesFor`: adapts visible input line budget to keyboard state
 * and font scale while preserving at least 2 editable lines.
 */
fun resolveKiyoriComposerMaxLines(
    imeVisible: Boolean,
    fontScale: Float,
): Int {
    val safeFontScale = fontScale.coerceIn(0.75f, 3.0f)
    return if (imeVisible) {
        when {
            safeFontScale <= 1.05f -> 4
            safeFontScale <= 1.30f -> 3
            else -> 2
        }
    } else {
        when {
            safeFontScale <= 1.15f -> 6
            safeFontScale <= 1.45f -> 5
            safeFontScale <= 1.80f -> 4
            else -> 3
        }
    }
}

fun shouldShowKiyoriComposerFullscreenButton(
    text: String,
    measuredLineCount: Int = 1,
): Boolean {
    if (text.isBlank()) return false
    return measuredLineCount > 1 || text.contains('\n') || text.length >= 48
}

fun resolveKiyoriComposerCornerRadius(cornerScale: Float = 1.0f): Dp {
    val scaled = (KiyoriComposerMetrics.DefaultCornerRadius.value * cornerScale.coerceIn(0.85f, 1.15f))
    return scaled.dp.coerceIn(KiyoriComposerMetrics.MinCornerRadius, KiyoriComposerMetrics.MaxCornerRadius)
}

/**
 * Unified single rounded composer surface (22dp-26dp scaled by theme), supporting Mist chrome
 * fill + 0.5dp hairline + top rim, or liquid/water glass when configured.
 */
@Composable
fun KiyoriComposerSurface(
    chatInputTransparent: Boolean,
    chatInputFloating: Boolean,
    chatInputLiquidGlass: Boolean,
    chatInputWaterGlass: Boolean,
    hasBackgroundImage: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val appearance = LocalKiyoriResolvedAppearance.current
    val cornerScale = appearance?.config?.cornerScale ?: 1.0f
    val reduceTransparency = appearance?.config?.reduceTransparency == true
    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val cornerRadius = resolveKiyoriComposerCornerRadius(cornerScale)
    val shape = RoundedCornerShape(cornerRadius)

    val waterGlassEnabled =
        !reduceTransparency &&
            chatInputTransparent &&
            chatInputWaterGlass &&
            isWaterGlassSupported()
    val liquidGlassEnabled =
        !reduceTransparency &&
            chatInputTransparent &&
            chatInputLiquidGlass &&
            !chatInputWaterGlass &&
            isLiquidGlassSupported()

    val fillColor = when {
        waterGlassEnabled || liquidGlassEnabled -> Color.Transparent
        chatInputTransparent && !reduceTransparency -> mist.chromeFill.copy(alpha = if (isDark) 0.54f else 0.62f)
        reduceTransparency -> mist.chromeFallbackFill
        hasBackgroundImage -> mist.chromeFill
        else -> mist.chromeFallbackFill
    }

    val outerMargin = if (chatInputFloating) {
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
    } else {
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
    }

    val glassSurfaceModifier =
        Modifier
            .fillMaxWidth()
            .then(outerMargin)
            .waterGlass(
                enabled = waterGlassEnabled,
                shape = shape,
                containerColor = MaterialTheme.colorScheme.surface,
                shadowElevation = if (chatInputFloating) 10.dp else 14.dp,
                borderWidth = 0.7.dp,
                overlayAlphaBoost = if (chatInputFloating) 0.04f else 0.08f,
            )
            .liquidGlass(
                enabled = liquidGlassEnabled,
                shape = shape,
                containerColor = MaterialTheme.colorScheme.surface,
                shadowElevation = if (chatInputFloating) 10.dp else 14.dp,
                borderWidth = 0.42.dp,
                blurRadius = if (chatInputFloating) 16.dp else 20.dp,
                overlayAlphaBoost = if (chatInputFloating) 0.06f else 0.10f,
            )

    val edgeModifier =
        if (waterGlassEnabled || liquidGlassEnabled) {
            Modifier
        } else {
            Modifier.kiyoriGlassCardEdge(cornerRadius = cornerRadius, colors = mist)
        }

    Surface(
        modifier = modifier
            .then(glassSurfaceModifier)
            .then(edgeModifier),
        shape = shape,
        color = fillColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = if (!waterGlassEnabled && !liquidGlassEnabled && chatInputFloating) 3.dp else 0.dp,
        border = if (waterGlassEnabled || liquidGlassEnabled) {
            null
        } else {
            BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline)
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = KiyoriComposerMetrics.SurfaceHorizontalPadding,
                    vertical = KiyoriComposerMetrics.SurfaceVerticalPadding,
                ),
            content = content,
        )
    }
}

/**
 * Shared reply-to-message preview bar with Mist pill surface and 48dp dismiss target.
 */
@Composable
fun KiyoriComposerReplyBanner(
    replyToMessage: ChatMessage?,
    onClearReply: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val message = replyToMessage ?: return
    val mist = kiyoriMistBackdropColors()
    val replyLabel = stringResource(R.string.reply_message)
    val cancelReplyLabel = stringResource(R.string.cancel_reply)
    val previewText = remember(message.content) {
        cleanMessageContentForReplyPreview(content = message.content, maxLength = 50)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        color = mist.pillFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
        shape = KiyoriUiShapes.control,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .clip(KiyoriUiShapes.pill)
                    .background(MaterialTheme.colorScheme.primary),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Reply,
                contentDescription = replyLabel,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "$replyLabel: $previewText",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            KiyoriComposerActionButton(
                icon = Icons.Outlined.Close,
                contentDescription = cancelReplyLabel,
                onClick = { onClearReply?.invoke() },
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                showBorder = false,
                iconSize = 18.dp,
            )
        }
    }
}

/**
 * Shared removable attachment preview LazyRow for both Agent and Classic composers.
 */
@Composable
fun KiyoriComposerAttachmentStrip(
    attachments: List<AttachmentInfo>,
    onRemoveAttachment: (String) -> Unit,
    onInsertAttachment: (AttachmentInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (attachments.isEmpty()) return
    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(KiyoriComposerMetrics.KeyGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(attachments, key = { it.filePath }) { attachment ->
            AttachmentChip(
                attachmentInfo = attachment,
                onRemove = { onRemoveAttachment(attachment.filePath) },
                onInsert = { onInsertAttachment(attachment) },
            )
        }
    }
}

/**
 * Shared processing status & token-limit warning banner above/inside the composer.
 */
@Composable
fun KiyoriComposerStatusBanner(
    showProcessingStatus: Boolean,
    processingMessage: String,
    processingColor: Color,
    determinateProgress: Float?,
    showLinearProgress: Boolean = false,
    tokenLimitWarningMessage: String? = null,
    modifier: Modifier = Modifier,
) {
    val mist = kiyoriMistBackdropColors()
    Column(modifier = modifier.fillMaxWidth()) {
        SimpleAnimatedVisibility(visible = showProcessingStatus) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (showLinearProgress) {
                    SimpleLinearProgressIndicator(
                        progress = determinateProgress,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        color = processingColor,
                    )
                }
                if (processingMessage.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = KiyoriUiShapes.pill,
                            color = mist.pillFill,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(processingColor),
                                )
                                Text(
                                    text = processingMessage,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!tokenLimitWarningMessage.isNullOrBlank()) {
            Text(
                text = tokenLimitWarningMessage,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 3.dp),
            )
        }
    }
}

/**
 * Shared Zone 1 text input field with 15.sp typography, real line measurement, and dynamic
 * fullscreen toggle that appears only when text lines/length warrant it.
 */
@Composable
fun KiyoriComposerTextFieldZone(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholderText: String,
    enabled: Boolean,
    maxLines: Int,
    enableEnterToSend: Boolean,
    onEnterSubmit: () -> Unit,
    onPreviewKeyEvent: (KeyEvent) -> Boolean,
    focusRequester: FocusRequester,
    visualTransformation: VisualTransformation,
    showFullscreenButton: Boolean,
    onOpenFullscreen: () -> Unit,
    onTextLayout: (TextLayoutResult) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val inputStyle = TextStyle(
        fontSize = KiyoriComposerMetrics.InputFontSize,
        lineHeight = KiyoriComposerMetrics.InputLineHeight,
        color = MaterialTheme.colorScheme.onSurface,
    )
    val fullscreenLabel = stringResource(R.string.chat_fullscreen_input)

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 36.dp)
                .focusRequester(focusRequester)
                .onPreviewKeyEvent(onPreviewKeyEvent),
            textStyle = inputStyle,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            visualTransformation = visualTransformation,
            onTextLayout = onTextLayout,
            maxLines = maxLines,
            minLines = 1,
            keyboardOptions = KeyboardOptions(
                imeAction = if (enableEnterToSend) ImeAction.Send else ImeAction.Default,
            ),
            keyboardActions = if (enableEnterToSend) {
                KeyboardActions(onSend = { onEnterSubmit() })
            } else {
                KeyboardActions()
            },
            enabled = enabled,
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.text.isEmpty()) {
                        Text(
                            text = placeholderText,
                            style = inputStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
        )

        AnimatedVisibility(
            visible = showFullscreenButton,
            enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) + expandHorizontally(),
            exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) + shrinkHorizontally(),
        ) {
            KiyoriComposerActionButton(
                icon = Icons.Outlined.OpenInFull,
                contentDescription = fullscreenLabel,
                onClick = onOpenFullscreen,
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                showBorder = false,
                iconSize = 18.dp,
                testTag = "composer_fullscreen_button",
            )
        }
    }
}

/**
 * Unified 36dp visual / 48dp touch circular icon button for composer tool actions.
 */
@Composable
fun KiyoriComposerActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    rotationDegrees: Float = 0f,
    badgeColor: Color? = null,
    containerColor: Color? = null,
    contentColor: Color? = null,
    showBorder: Boolean = true,
    iconSize: Dp = KiyoriComposerMetrics.IconSize,
    touchTargetSize: Dp = KiyoriComposerMetrics.MinTouchTarget,
    testTag: String? = null,
) {
    val mist = kiyoriMistBackdropColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }
    val animatedRotation by animateFloatAsState(
        targetValue = rotationDegrees,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "composerActionRotation",
    )
    val resolvedBg by animateColorAsState(
        targetValue = containerColor ?: when {
            active -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.84f)
            else -> mist.pillFill
        },
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "composerActionBg",
    )
    val resolvedFg by animateColorAsState(
        targetValue = contentColor ?: when {
            active -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "composerActionFg",
    )

    Box(
        modifier = modifier
            .size(touchTargetSize)
            .let { if (testTag != null) it.testTag(testTag) else it }
            .alpha(if (enabled) 1f else 0.42f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                this.contentDescription = contentDescription
                this.role = Role.Button
                if (active) this.selected = true
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .size(KiyoriComposerMetrics.VisualKeySize)
                .kiyoriPressableScale(interactionSource = interaction, enabled = enabled)
                .clip(CircleShape)
                .indication(interaction, ripple(bounded = true)),
            shape = CircleShape,
            color = resolvedBg,
            border = if (showBorder) {
                BorderStroke(
                    KiyoriSurfaceTokens.outlineWidth,
                    if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.36f) else mist.pillHairline,
                )
            } else {
                null
            },
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = resolvedFg,
                    modifier = Modifier
                        .size(iconSize)
                        .graphicsLayer { rotationZ = animatedRotation },
                )
                if (badgeColor != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 6.dp)
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(badgeColor),
                    )
                }
            }
        }
    }
}

/**
 * Dedicated sibling Stop button shown beside Queue/Steer while generating with a non-empty draft.
 */
@Composable
fun KiyoriComposerStopButton(
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val cancelLabel = stringResource(R.string.cancel)
    KiyoriComposerActionButton(
        icon = Icons.Rounded.Stop,
        contentDescription = cancelLabel,
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onStop()
        },
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        showBorder = false,
        iconSize = KiyoriComposerMetrics.PrimaryActionIconSize,
        testTag = "composer_stop_button",
        modifier = modifier,
    )
}

/**
 * Unified morphing Send / Stop / Queue-Steer / Mic button with explicit long-press send options,
 * optional progress ring, disabled state, and haptic feedback.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun KiyoriComposerPrimarySendButton(
    mode: KiyoriComposerPrimaryMode,
    isOverTokenLimit: Boolean = false,
    enabled: Boolean = true,
    showProcessingProgress: Boolean = false,
    processingColor: Color = MaterialTheme.colorScheme.primary,
    determinateProgress: Float? = null,
    onClick: () -> Unit,
    onLongPressSendOptions: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val mist = kiyoriMistBackdropColors()
    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val interaction = remember { MutableInteractionSource() }

    val targetBg = when (mode) {
        KiyoriComposerPrimaryMode.PROCESSING_STOP -> MaterialTheme.colorScheme.error
        KiyoriComposerPrimaryMode.PROCESSING_QUEUE_OR_STEER -> MaterialTheme.colorScheme.tertiary
        KiyoriComposerPrimaryMode.READY_SEND ->
            if (isOverTokenLimit) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
        KiyoriComposerPrimaryMode.IDLE_MIC -> mist.pillFill
    }
    val targetFg = when (mode) {
        KiyoriComposerPrimaryMode.PROCESSING_STOP -> MaterialTheme.colorScheme.onError
        KiyoriComposerPrimaryMode.PROCESSING_QUEUE_OR_STEER -> MaterialTheme.colorScheme.onTertiary
        KiyoriComposerPrimaryMode.READY_SEND ->
            if (isOverTokenLimit) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary
        KiyoriComposerPrimaryMode.IDLE_MIC -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val bg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "composerPrimaryBg",
    )
    val fg by animateColorAsState(
        targetValue = targetFg,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "composerPrimaryFg",
    )

    val actionDesc = when (mode) {
        KiyoriComposerPrimaryMode.PROCESSING_STOP -> stringResource(R.string.cancel)
        KiyoriComposerPrimaryMode.PROCESSING_QUEUE_OR_STEER -> stringResource(R.string.chat_queue_add_message)
        KiyoriComposerPrimaryMode.READY_SEND -> stringResource(R.string.send)
        KiyoriComposerPrimaryMode.IDLE_MIC -> stringResource(R.string.voice_input)
    }

    val allowLongClick = enabled && mode == KiyoriComposerPrimaryMode.READY_SEND && onLongPressSendOptions != null

    Box(
        modifier = modifier
            .size(KiyoriComposerMetrics.MinTouchTarget)
            .testTag("composer_primary_button")
            .alpha(if (enabled) 1f else 0.42f)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    when (mode) {
                        KiyoriComposerPrimaryMode.PROCESSING_STOP,
                        KiyoriComposerPrimaryMode.IDLE_MIC,
                        -> haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        KiyoriComposerPrimaryMode.READY_SEND,
                        KiyoriComposerPrimaryMode.PROCESSING_QUEUE_OR_STEER,
                        -> haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onClick()
                },
                onLongClick = if (allowLongClick) {
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPressSendOptions?.invoke()
                    }
                } else {
                    null
                },
            )
            .semantics {
                contentDescription = actionDesc
                role = Role.Button
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(KiyoriComposerMetrics.VisualKeySize + 4.dp)
                .kiyoriPressableScale(interactionSource = interaction, enabled = enabled),
            contentAlignment = Alignment.Center,
        ) {
            if (showProcessingProgress) {
                if (determinateProgress != null) {
                    CircularProgressIndicator(
                        progress = { determinateProgress },
                        modifier = Modifier.fillMaxSize(),
                        color = processingColor,
                        trackColor = processingColor.copy(alpha = 0.2f),
                        strokeWidth = 2.dp,
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.fillMaxSize(),
                        color = processingColor,
                        trackColor = processingColor.copy(alpha = 0.2f),
                        strokeWidth = 2.dp,
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .size(KiyoriComposerMetrics.VisualKeySize)
                    .clip(CircleShape)
                    .indication(interaction, ripple(bounded = true)),
                shape = CircleShape,
                color = bg,
                border = if (mode == KiyoriComposerPrimaryMode.IDLE_MIC) {
                    BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline)
                } else {
                    null
                },
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AnimatedContent(
                        targetState = mode,
                        transitionSpec = { KiyoriMotion.badgeContentTransform(reducedMotion) },
                        label = "composerPrimaryIcon",
                    ) { targetMode ->
                        Icon(
                            imageVector = when (targetMode) {
                                KiyoriComposerPrimaryMode.PROCESSING_STOP -> Icons.Rounded.Stop
                                KiyoriComposerPrimaryMode.PROCESSING_QUEUE_OR_STEER -> Icons.AutoMirrored.Outlined.PlaylistAdd
                                KiyoriComposerPrimaryMode.READY_SEND -> Icons.AutoMirrored.Outlined.Send
                                KiyoriComposerPrimaryMode.IDLE_MIC -> Icons.Outlined.Mic
                            },
                            contentDescription = null,
                            tint = fg,
                            modifier = Modifier.size(
                                if (targetMode == KiyoriComposerPrimaryMode.IDLE_MIC) {
                                    KiyoriComposerMetrics.IconSize
                                } else {
                                    KiyoriComposerMetrics.PrimaryActionIconSize
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Long-press send options popup menu shared by Agent and Classic composers.
 */
@Composable
fun KiyoriComposerSendOptionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    hasText: Boolean,
    onSendNow: () -> Unit,
    onQueueMessage: () -> Unit,
    onOpenFullscreen: () -> Unit,
    onClearDraft: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = KiyoriUiShapes.control,
        containerColor = mist.sheetFallbackFill,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.sheetHairline),
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.send)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            onClick = {
                onDismiss()
                onSendNow()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_queue_add_message)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.PlaylistAdd,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            onClick = {
                onDismiss()
                onQueueMessage()
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_fullscreen_input)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Fullscreen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            onClick = {
                onDismiss()
                onOpenFullscreen()
            },
        )
        if (hasText) {
            DropdownMenuItem(
                text = { Text("清空草稿") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    onDismiss()
                    onClearDraft()
                },
            )
        }
    }
}

/**
 * Shared in-turn follow-up dispatcher (Live Steer vs Queue) eliminating duplication between
 * Agent and Classic input sections.
 */
internal fun dispatchComposerInTurnFollowUp(
    context: Context,
    scope: CoroutineScope,
    activeChatId: String?,
    execution: ConversationExecution?,
    userMessageText: String,
    attachments: List<AttachmentInfo>,
    currentChatIdProvider: () -> String?,
    currentMessageTextProvider: () -> String,
    onUserMessageChange: (TextFieldValue) -> Unit,
    onQueueMessage: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val assembly = EngineAssembly.getInstance(context)
    val runner = assembly.externalTurnRunner
    val activity = activeChatId?.let { runner.activityByChat.value[it] }
    val hasBlocking = activity?.pendingApproval != null || activity?.phase == EngineRunPhase.UNCERTAIN
    val liveSteerSupported = !activeChatId.isNullOrBlank() && runner.supportsLiveSteer(activeChatId)
    val followUpAction = assembly.submitCoordinator.resolveInTurnAction(
        followUpMode = execution?.choice?.followUpMode ?: "queue",
        isExternalHosted = execution?.usesHostedRunner == true,
        isLiveRunning = !activeChatId.isNullOrBlank() && runner.isRunningLive(activeChatId),
        hasAttachments = attachments.isNotEmpty(),
        hasPendingInteractionOrUncertain = hasBlocking,
        supportsLiveSteer = liveSteerSupported,
    )
    when (followUpAction) {
        InTurnFollowUpAction.BLOCKED_WAIT_INTERACTION_OR_VERIFY -> {
            onShowToast("请先处理当前请求或核对本轮状态")
        }
        InTurnFollowUpAction.STEER_CURRENT_TURN -> {
            val frozenChatId = activeChatId ?: return
            val frozenRawText = userMessageText
            val expectedRunId = runner.activeRunId(frozenChatId)
            val snapshot = FrozenFollowUpDraft(
                chatId = frozenChatId,
                expectedRunId = expectedRunId,
                rawText = frozenRawText,
                hasAttachments = false,
                draftVersion = System.nanoTime(),
            )
            scope.launch {
                when (
                    val res = assembly.submitCoordinator.submitSteer(
                        snapshot = snapshot,
                        dispatchSteer = { cid, txt, runId ->
                            runner.steerDetailed(cid, txt, runId)
                        },
                        draftStillMatches = {
                            currentChatIdProvider() == frozenChatId &&
                                currentMessageTextProvider() == frozenRawText
                        },
                    )
                ) {
                    is FollowUpSubmitResult.SteeredAndClearDraft -> {
                        onUserMessageChange(TextFieldValue(""))
                        onShowToast("已补充本轮")
                    }
                    is FollowUpSubmitResult.SteeredKeepModifiedDraft -> {
                        onShowToast("已补充本轮，新草稿已保留")
                    }
                    is FollowUpSubmitResult.SteerUnknownKeepDraft -> {
                        onShowToast("未确认是否送达，已保留草稿，请勿重复发送")
                    }
                    is FollowUpSubmitResult.SteerRejectedKeepDraft -> {
                        onShowToast(ConversationSubmitCoordinator.formatSteerRejectionMessage(res.reason))
                    }
                    is FollowUpSubmitResult.RouteToQueue -> {
                        onQueueMessage()
                    }
                    else -> Unit
                }
            }
        }
        InTurnFollowUpAction.QUEUE_FOR_NEXT_TURN -> {
            if (execution?.usesHostedRunner == true && attachments.isNotEmpty() && execution.choice.followUpMode == "steer") {
                onShowToast("附件将在下一轮发送")
            } else if (execution?.usesHostedRunner == true && !liveSteerSupported && execution.choice.followUpMode == "steer") {
                onShowToast("已加入发送队列，将在本轮结束后自动发送")
            }
            onQueueMessage()
        }
    }
}
