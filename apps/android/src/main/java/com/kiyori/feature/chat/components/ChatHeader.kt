package com.kiyori.feature.chat.components

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveColors

private val CHAT_HEADER_ICON_SIZE = 18.dp
private val CHAT_HEADER_TOUCH_TARGET = 48.dp

@Composable
fun ChatHeader(
        showChatHistorySelector: Boolean,
        onToggleChatHistorySelector: () -> Unit,
        modifier: Modifier = Modifier,
        onLaunchFloatingWindow: () -> Unit = {},
        isFloatingMode: Boolean = false,
        historyIconColor: Int? = null,
        pipIconColor: Int? = null,
        runningTaskCount: Int = 0,
        activeCharacterName: String,
        activeCharacterAvatarUri: String?,
        onCharacterClick: () -> Unit,
        onNewChat: (() -> Unit)? = null,
) {
        val mist = kiyoriMistBackdropColors()
        val haptic = LocalHapticFeedback.current
        val historyColors = KiyoriSemanticTone.BLUE.resolveColors()
        val floatingColors = KiyoriSemanticTone.CYAN.resolveColors()
        val characterColors = KiyoriSemanticTone.BLUE.resolveColors()
        val newChatColors = KiyoriSemanticTone.GREEN.resolveColors()
        val barHeight = KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp
        val historyDescription =
                if (showChatHistorySelector) stringResource(R.string.hide_history) else stringResource(R.string.show_history)
        val pipDescription =
                if (isFloatingMode) stringResource(R.string.close_floating_window) else stringResource(R.string.open_floating_window)
        val newChatDescription = stringResource(R.string.new_chat)
        val avatarDescription = stringResource(R.string.character_avatar)

        Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = modifier
        ) {
                // 对齐 dsh-Go 悬浮玻璃顶栏件：保留 48dp 圆形/胶囊触控热区与 36dp 晨雾玻璃视觉体，
                // 历史按钮使用轻蓝语义容器与主导航汉堡菜单形成明确视觉层级区分。
                val historySource = remember { MutableInteractionSource() }
                if (runningTaskCount >= 2) {
                        Box(
                                modifier =
                                        Modifier
                                                .heightIn(min = CHAT_HEADER_TOUCH_TARGET)
                                                .clip(KiyoriUiShapes.pill)
                                                .kiyoriPressScale(historySource)
                                                .clickable(
                                                        interactionSource = historySource,
                                                        indication = ripple(bounded = true),
                                                        role = Role.Button,
                                                        onClick = onToggleChatHistorySelector,
                                                )
                                                .semantics {
                                                        contentDescription = historyDescription
                                                        role = Role.Button
                                                },
                                contentAlignment = Alignment.Center,
                        ) {
                                Surface(
                                        modifier = Modifier.height(barHeight),
                                        shape = KiyoriUiShapes.pill,
                                        color = historyColors.container.copy(alpha = if (showChatHistorySelector) 0.94f else 0.82f),
                                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, historyColors.icon.copy(alpha = 0.28f)),
                                        tonalElevation = 0.dp,
                                        shadowElevation = 0.dp
                                ) {
                                        Row(
                                                modifier = Modifier.height(barHeight).padding(start = 9.dp, end = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                                Icon(
                                                        imageVector = Icons.Outlined.History,
                                                        contentDescription = null,
                                                        tint = historyIconColor?.let { Color(it) } ?: historyColors.icon,
                                                        modifier = Modifier.size(CHAT_HEADER_ICON_SIZE)
                                                )
                                                Text(
                                                        text = runningTaskCount.toString(),
                                                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = historyColors.content,
                                                        maxLines = 1
                                                )
                                        }
                                }
                        }
                } else {
                        Box(
                                modifier =
                                        Modifier
                                                .size(CHAT_HEADER_TOUCH_TARGET)
                                                .clip(CircleShape)
                                                .kiyoriPressScale(historySource)
                                                .clickable(
                                                        interactionSource = historySource,
                                                        indication = ripple(bounded = true),
                                                        role = Role.Button,
                                                        onClick = onToggleChatHistorySelector,
                                                )
                                                .semantics {
                                                        contentDescription = historyDescription
                                                        role = Role.Button
                                                },
                                contentAlignment = Alignment.Center,
                        ) {
                                Surface(
                                        modifier = Modifier.size(barHeight),
                                        shape = CircleShape,
                                        color =
                                                if (showChatHistorySelector) {
                                                        historyColors.container.copy(alpha = 0.92f)
                                                } else {
                                                        historyColors.container.copy(alpha = 0.42f)
                                                },
                                        border =
                                                BorderStroke(
                                                        KiyoriSurfaceTokens.outlineWidth,
                                                        if (showChatHistorySelector) {
                                                                historyColors.icon.copy(alpha = 0.36f)
                                                        } else {
                                                                mist.chromeHairline
                                                        },
                                                ),
                                        tonalElevation = 0.dp,
                                        shadowElevation = 0.dp
                                ) {
                                        Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                        imageVector = Icons.Outlined.History,
                                                        contentDescription = null,
                                                        tint = historyIconColor?.let { Color(it) } ?: historyColors.icon,
                                                        modifier = Modifier.size(CHAT_HEADER_ICON_SIZE)
                                                )
                                        }
                                }
                        }
                }

                val pipSource = remember { MutableInteractionSource() }
                Box(
                        modifier =
                                Modifier
                                        .size(CHAT_HEADER_TOUCH_TARGET)
                                        .clip(CircleShape)
                                        .kiyoriPressScale(pipSource)
                                        .clickable(
                                                interactionSource = pipSource,
                                                indication = ripple(bounded = true),
                                                role = Role.Button,
                                                onClick = onLaunchFloatingWindow,
                                        )
                                        .semantics {
                                                contentDescription = pipDescription
                                                role = Role.Button
                                        },
                        contentAlignment = Alignment.Center,
                ) {
                        Surface(
                                modifier = Modifier.size(barHeight),
                                shape = CircleShape,
                                color =
                                        if (isFloatingMode) {
                                                floatingColors.container.copy(alpha = 0.84f)
                                        } else {
                                                mist.chromeFill
                                        },
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp
                        ) {
                                Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                                imageVector = Icons.Outlined.PictureInPictureAlt,
                                                contentDescription = null,
                                                tint = pipIconColor?.let { Color(it) } ?: floatingColors.icon,
                                                modifier = Modifier.size(CHAT_HEADER_ICON_SIZE)
                                        )
                                }
                        }
                }

                // 角色切换入口：按可用宽度自然省略，晨雾玻璃底 + 0.5dp 发丝边 + 轻下拉箭头暗示可切换
                val characterSource = remember { MutableInteractionSource() }
                Box(
                        modifier =
                                Modifier
                                        .weight(1f, fill = false)
                                        .heightIn(min = CHAT_HEADER_TOUCH_TARGET)
                                        .clip(KiyoriUiShapes.pill)
                                        .kiyoriPressScale(characterSource)
                                        .clickable(
                                                interactionSource = characterSource,
                                                indication = ripple(bounded = true),
                                                role = Role.Button,
                                                onClick = onCharacterClick,
                                        ),
                        contentAlignment = Alignment.CenterStart,
                ) {
                        Surface(
                                modifier = Modifier.height(barHeight),
                                shape = KiyoriUiShapes.pill,
                                color = mist.chromeFill,
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                        ) {
                                Row(
                                        modifier = Modifier.padding(start = 5.dp, end = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                        Box(
                                                modifier =
                                                        Modifier
                                                                .size(22.dp)
                                                                .clip(CircleShape)
                                                                .background(
                                                                        if (activeCharacterAvatarUri == null) {
                                                                                characterColors.container.copy(alpha = 0.82f)
                                                                        } else {
                                                                                Color.Transparent
                                                                        }
                                                                )
                                                                .border(
                                                                        BorderStroke(
                                                                                width = KiyoriSurfaceTokens.outlineWidth,
                                                                                color = mist.cardHairline,
                                                                        ),
                                                                        CircleShape,
                                                                ),
                                                contentAlignment = Alignment.Center
                                        ) {
                                                if (activeCharacterAvatarUri != null) {
                                                        Image(
                                                                painter = rememberAsyncImagePainter(model = Uri.parse(activeCharacterAvatarUri)),
                                                                contentDescription = avatarDescription,
                                                                modifier = Modifier.fillMaxSize(),
                                                                contentScale = ContentScale.Crop
                                                        )
                                                } else {
                                                        Icon(
                                                                imageVector = Icons.Outlined.PersonOutline,
                                                                contentDescription = avatarDescription,
                                                                modifier = Modifier.size(14.dp),
                                                                tint = characterColors.icon,
                                                        )
                                                }
                                        }
                                        Text(
                                                text = activeCharacterName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Icon(
                                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                                modifier = Modifier.size(14.dp),
                                        )
                                }
                        }
                }

                if (onNewChat != null) {
                        val newChatSource = remember { MutableInteractionSource() }
                        Box(
                                modifier =
                                        Modifier
                                                .size(CHAT_HEADER_TOUCH_TARGET)
                                                .clip(CircleShape)
                                                .kiyoriPressScale(newChatSource)
                                                .clickable(
                                                        interactionSource = newChatSource,
                                                        indication = ripple(bounded = true),
                                                        role = Role.Button,
                                                        onClick = {
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                onNewChat()
                                                        },
                                                )
                                                .semantics {
                                                        contentDescription = newChatDescription
                                                        role = Role.Button
                                                },
                                contentAlignment = Alignment.Center,
                        ) {
                                Surface(
                                        modifier = Modifier.size(barHeight),
                                        shape = CircleShape,
                                        color = mist.chromeFill,
                                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
                                        tonalElevation = 0.dp,
                                        shadowElevation = 0.dp,
                                ) {
                                        Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                        imageVector = Icons.Outlined.Add,
                                                        contentDescription = null,
                                                        tint = newChatColors.icon,
                                                        modifier = Modifier.size(CHAT_HEADER_ICON_SIZE),
                                                )
                                        }
                                }
                        }
                }
        }
}
