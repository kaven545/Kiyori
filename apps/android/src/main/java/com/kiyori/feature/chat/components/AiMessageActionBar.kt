package com.kiyori.feature.chat.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.messageTokenStatistics
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Clean, unobtrusive permanent action bar rendered below completed AI replies.
 *
 * Provides one-tap Copy (with green check feedback; long-press opens Copy Preview),
 * Regenerate, Read Aloud, Favorite toggle, More (opens [MessageActionBottomDrawer]),
 * accessible 48dp-target variant switcher pill (`‹ 2 / 3 ›`), and compact clickable metadata.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun AiMessageActionBar(
    message: ChatMessage,
    isLoading: Boolean,
    hasReadableText: Boolean,
    showMessageTokenStats: Boolean,
    showMessageTimingStats: Boolean,
    showMessageTimestamp: Boolean,
    onQuickCopy: () -> Unit,
    onOpenCopyPreview: () -> Unit,
    onRegenerate: (() -> Unit)?,
    onReadAloud: (() -> Unit)?,
    onToggleFavorite: (() -> Unit)?,
    onOpenMoreActions: () -> Unit,
    onOpenMessageInfo: () -> Unit,
    onSelectVariant: ((Int) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val colorScheme = MaterialTheme.colorScheme
    var copiedRecently by remember(message.timestamp, message.selectedVariantIndex) {
        mutableStateOf(false)
    }

    LaunchedEffect(copiedRecently) {
        if (copiedRecently) {
            delay(1500)
            copiedRecently = false
        }
    }

    val iconTint = colorScheme.onSurfaceVariant.copy(alpha = 0.74f)
    val disabledTint = colorScheme.onSurfaceVariant.copy(alpha = 0.30f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 8.dp, top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                // 1. One-tap Copy (long-press opens Copy Preview sheet)
                val quickCopyDescription = stringResource(R.string.chat_menu_quick_copy)
                val copyInteractionSource = remember { MutableInteractionSource() }
                val copyTint by animateColorAsState(
                    targetValue =
                        when {
                            !hasReadableText -> disabledTint
                            copiedRecently -> colorScheme.primary
                            else -> iconTint
                        },
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "aiCopyTint",
                )
                Box(
                    modifier =
                        Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .kiyoriPressScale(copyInteractionSource, enabled = hasReadableText)
                            .clip(CircleShape)
                            .combinedClickable(
                                interactionSource = copyInteractionSource,
                                indication = LocalIndication.current,
                                enabled = hasReadableText,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    copiedRecently = true
                                    onQuickCopy()
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onOpenCopyPreview()
                                },
                            )
                            .semantics {
                                role = Role.Button
                                contentDescription = quickCopyDescription
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        targetState = copiedRecently,
                        transitionSpec = { KiyoriMotion.badgeContentTransform(reducedMotion) },
                        label = "aiCopyIcon",
                    ) { isCopied ->
                        Icon(
                            imageVector = if (isCopied) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            tint = copyTint,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }

                // 2. Regenerate
                if (onRegenerate != null) {
                    CompactActionBarIconButton(
                        icon = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.chat_menu_regenerate),
                        enabled = !isLoading,
                        tint = if (!isLoading) iconTint else disabledTint,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onRegenerate()
                        },
                    )
                }

                // 3. Read Aloud
                if (onReadAloud != null) {
                    CompactActionBarIconButton(
                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = stringResource(R.string.chat_menu_read_aloud),
                        enabled = hasReadableText,
                        tint = if (hasReadableText) iconTint else disabledTint,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onReadAloud()
                        },
                    )
                }

                // 4. Favorite Toggle
                if (onToggleFavorite != null) {
                    val isFav = message.isFavorite
                    val favTint by animateColorAsState(
                        targetValue = if (isFav) colorScheme.primary else iconTint,
                        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                        label = "aiFavTint",
                    )
                    CompactActionBarIconButton(
                        icon = if (isFav) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription =
                            stringResource(
                                if (isFav) R.string.chat_menu_unfavorite else R.string.chat_menu_favorite,
                            ),
                        enabled = true,
                        tint = favTint,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleFavorite()
                        },
                    )
                }

                // 5. More Actions (opens MessageActionBottomDrawer)
                CompactActionBarIconButton(
                    icon = Icons.Outlined.MoreHoriz,
                    contentDescription = stringResource(R.string.chat_menu_more_actions),
                    enabled = true,
                    tint = iconTint,
                    onClick = onOpenMoreActions,
                )
            }

            // Right-aligned accessible variant switcher pill (‹ 2 / 3 ›)
            if (message.variantCount > 1 && onSelectVariant != null) {
                VariantSwitcherPill(
                    selectedIndex = message.selectedVariantIndex,
                    variantCount = message.variantCount,
                    enabled = !isLoading,
                    onSelectVariant = onSelectVariant,
                )
            }
        }

        // Compact single-line metadata summary (tokens · timing · timestamp), tappable for details
        val metadataLine =
            rememberCompactMessageMetadataLine(
                message = message,
                showTokenStats = showMessageTokenStats,
                showTimingStats = showMessageTimingStats,
                showTimestamp = showMessageTimestamp,
            )
        if (metadataLine.isNotEmpty()) {
            Text(
                text = metadataLine,
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                color = colorScheme.onSurfaceVariant.copy(alpha = 0.62f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .padding(start = 10.dp, bottom = 2.dp)
                        .clip(KiyoriUiShapes.extraSmall)
                        .clickable(onClick = onOpenMessageInfo)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun CompactActionBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    tint: Color,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier =
            Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .kiyoriPressScale(interactionSource, enabled = enabled)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(17.dp),
        )
    }
}

@Composable
private fun VariantSwitcherPill(
    selectedIndex: Int,
    variantCount: Int,
    enabled: Boolean,
    onSelectVariant: (Int) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val colorScheme = MaterialTheme.colorScheme
    val hasPrev = enabled && selectedIndex > 0
    val hasNext = enabled && selectedIndex < variantCount - 1
    val prevInteractionSource = remember { MutableInteractionSource() }
    val nextInteractionSource = remember { MutableInteractionSource() }

    Surface(
        shape = KiyoriUiShapes.pill,
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .kiyoriPressScale(prevInteractionSource, enabled = hasPrev)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = prevInteractionSource,
                            indication = LocalIndication.current,
                            enabled = hasPrev,
                            role = Role.Button,
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectVariant(selectedIndex - 1)
                        },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.chat_previous_variant),
                    tint =
                        if (hasPrev) colorScheme.onSurfaceVariant
                        else colorScheme.onSurfaceVariant.copy(alpha = 0.30f),
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = stringResource(R.string.chat_message_variant_counter, selectedIndex + 1, variantCount),
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                fontWeight = FontWeight.Medium,
                color = colorScheme.onSurfaceVariant,
            )
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .kiyoriPressScale(nextInteractionSource, enabled = hasNext)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = nextInteractionSource,
                            indication = LocalIndication.current,
                            enabled = hasNext,
                            role = Role.Button,
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectVariant(selectedIndex + 1)
                        },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.chat_next_variant),
                    tint =
                        if (hasNext) colorScheme.onSurfaceVariant
                        else colorScheme.onSurfaceVariant.copy(alpha = 0.30f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun rememberCompactMessageMetadataLine(
    message: ChatMessage,
    showTokenStats: Boolean,
    showTimingStats: Boolean,
    showTimestamp: Boolean,
): String {
    val config = LocalConfiguration.current
    return remember(
        config,
        message.timestamp,
        message.selectedVariantIndex,
        message.completedAt,
        message.outputDurationMs,
        message.waitDurationMs,
        message.inputTokens,
        message.outputTokens,
        message.providerTotalInputTokens,
        message.providerOutputTokens,
        showTokenStats,
        showTimingStats,
        showTimestamp,
    ) {
        val parts = mutableListOf<String>()
        if (showTokenStats) {
            val stats = message.messageTokenStatistics()
            val total = stats.total ?: stats.output ?: stats.input
            if (total != null && total > 0L) {
                parts += "$total tok"
            }
        }
        if (showTimingStats && (message.waitDurationMs > 0L || message.outputDurationMs > 0L)) {
            val totalMs = message.waitDurationMs + message.outputDurationMs
            val sec = totalMs / 1000.0
            parts += String.format(Locale.getDefault(), "%.1fs", sec)
        }
        if (showTimestamp && message.completedAt > 0L) {
            parts += SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.completedAt))
        }
        parts.joinToString(" · ")
    }
}
