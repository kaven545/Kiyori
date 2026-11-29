package com.kiyori.feature.chat.components

import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveKiyoriIconColors

private const val CHAT_HEADER_CHARACTER_NAME_MAX_LENGTH = 12
private const val CHAT_HEADER_SLOT_LEFT = "chat_header_left"
private const val CHAT_HEADER_SLOT_CENTER = "chat_header_center"
private const val CHAT_HEADER_SLOT_RIGHT = "chat_header_right"

private fun String.toChatHeaderName(maxLength: Int = CHAT_HEADER_CHARACTER_NAME_MAX_LENGTH): String {
    return if (length <= maxLength) this else take(maxLength) + "…"
}

/**
 * 计算顶栏第二行中央“选择角色”胶囊的横向放置位置：
 * 默认严格居中于整行几何中心；当窄屏或左侧任务计数展开导致空间不足时，安全夹紧到左右控件之间以杜绝重叠。
 */
internal fun computeChatHeaderCenterSlotX(
    totalWidth: Int,
    leftWidth: Int,
    rightWidth: Int,
    centerWidth: Int,
    gapPx: Int,
): Int {
    val idealX = (totalWidth - centerWidth) / 2
    val minX = if (leftWidth > 0) leftWidth + gapPx else 0
    val maxX =
        ((if (rightWidth > 0) totalWidth - rightWidth - gapPx else totalWidth) - centerWidth)
            .coerceAtLeast(minX)
    return idealX.coerceIn(minX, maxX)
}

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
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val displayCharacterName =
        activeCharacterName.trim().ifBlank { stringResource(R.string.select_character) }.toChatHeaderName()
    val historyColors = resolveKiyoriIconColors(
        KiyoriIconRole.BROWSER,
        MaterialTheme.colorScheme.background.luminance() < 0.5f,
    )
    val floatingColors = com.kiyori.ui.components.kiyoriIconColors(Icons.Outlined.PictureInPictureAlt)
    val characterColors = com.kiyori.ui.components.kiyoriIconColors(Icons.Rounded.Person)

    val historyBg by animateColorAsState(
        targetValue = if (showChatHistorySelector) historyColors.container else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "chatHeaderHistoryBg",
    )
    val floatingBg by animateColorAsState(
        targetValue = if (isFloatingMode) floatingColors.container else Color.Transparent,
        animationSpec = tween(durationMillis = 180),
        label = "chatHeaderFloatingBg",
    )

    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Row(
                modifier = Modifier.layoutId(CHAT_HEADER_SLOT_LEFT),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (runningTaskCount >= 2) {
                    Surface(
                        onClick = onToggleChatHistorySelector,
                        modifier = Modifier.height(34.dp),
                        shape = KiyoriUiShapes.control,
                        color = historyColors.container,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.height(34.dp).padding(start = 7.dp, end = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription =
                                    if (showChatHistorySelector) stringResource(R.string.hide_history) else stringResource(R.string.show_history),
                                tint = historyIconColor?.let { Color(it) } ?: historyColors.icon,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = runningTaskCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = historyColors.icon,
                                maxLines = 1,
                            )
                        }
                    }
                } else {
                    Box(
                        modifier =
                            Modifier
                                .size(34.dp)
                                .clip(KiyoriUiShapes.control)
                                .background(historyBg),
                    ) {
                        IconButton(
                            onClick = onToggleChatHistorySelector,
                            modifier = Modifier.matchParentSize(),
                        ) {
                            // 会话列表与小窗是这一行的固定功能入口，保持语义色常亮：
                            // 灰色只用于禁用，不用来表达"当前未展开"。
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription =
                                    if (showChatHistorySelector) stringResource(R.string.hide_history) else stringResource(R.string.show_history),
                                tint = historyIconColor?.let { Color(it) } ?: historyColors.icon,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                Box(
                    modifier =
                        Modifier
                            .size(34.dp)
                            .clip(KiyoriUiShapes.control)
                            .background(floatingBg),
                ) {
                    IconButton(
                        onClick = onLaunchFloatingWindow,
                        modifier = Modifier.matchParentSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PictureInPictureAlt,
                            contentDescription =
                                if (isFloatingMode) stringResource(R.string.close_floating_window) else stringResource(R.string.open_floating_window),
                            tint = pipIconColor?.let { Color(it) } ?: floatingColors.icon,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Character Switcher
            Surface(
                onClick = onCharacterClick,
                modifier = Modifier.layoutId(CHAT_HEADER_SLOT_CENTER).heightIn(min = 34.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.52f),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Row(
                    modifier =
                        Modifier
                            .widthIn(max = 188.dp)
                            .padding(start = 5.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(
                                    if (activeCharacterAvatarUri == null) {
                                        characterColors.container
                                    } else {
                                        Color.Transparent
                                    },
                                ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (activeCharacterAvatarUri != null) {
                            Image(
                                painter = rememberAsyncImagePainter(model = Uri.parse(activeCharacterAvatarUri)),
                                contentDescription = stringResource(R.string.select_character),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Icon(
                                Icons.Rounded.Person,
                                contentDescription = stringResource(R.string.select_character),
                                modifier = Modifier.padding(3.dp),
                                tint = characterColors.icon,
                            )
                        }
                    }
                    Text(
                        text = displayCharacterName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 122.dp),
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Box(
                modifier = Modifier.layoutId(CHAT_HEADER_SLOT_RIGHT),
                contentAlignment = Alignment.CenterEnd,
            ) {
                trailingContent?.invoke()
            }
        },
    ) { measurables, constraints ->
        val gapPx = 8.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val leftPlaceable = measurables.first { it.layoutId == CHAT_HEADER_SLOT_LEFT }.measure(loose)
        val rightPlaceable = measurables.first { it.layoutId == CHAT_HEADER_SLOT_RIGHT }.measure(loose)
        val reservedLeft = if (leftPlaceable.width > 0) leftPlaceable.width + gapPx else 0
        val reservedRight = if (rightPlaceable.width > 0) rightPlaceable.width + gapPx else 0
        val maxCenterWidth = (constraints.maxWidth - reservedLeft - reservedRight).coerceAtLeast(0)
        val centerPlaceable =
            measurables.first { it.layoutId == CHAT_HEADER_SLOT_CENTER }.measure(
                loose.copy(maxWidth = maxCenterWidth),
            )
        val layoutWidth = constraints.maxWidth
        val layoutHeight =
            maxOf(
                constraints.minHeight,
                leftPlaceable.height,
                centerPlaceable.height,
                rightPlaceable.height,
            )
        val centerX =
            computeChatHeaderCenterSlotX(
                totalWidth = layoutWidth,
                leftWidth = leftPlaceable.width,
                rightWidth = rightPlaceable.width,
                centerWidth = centerPlaceable.width,
                gapPx = gapPx,
            )
        layout(layoutWidth, layoutHeight) {
            leftPlaceable.placeRelative(0, (layoutHeight - leftPlaceable.height) / 2)
            centerPlaceable.placeRelative(centerX, (layoutHeight - centerPlaceable.height) / 2)
            rightPlaceable.placeRelative(
                (layoutWidth - rightPlaceable.width).coerceAtLeast(0),
                (layoutHeight - rightPlaceable.height) / 2,
            )
        }
    }
}
