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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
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
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveKiyoriIconColors

private val CHAT_HEADER_ICON_SIZE = 19.dp
private val CHAT_HEADER_TOUCH_TARGET = 48.dp

@OptIn(ExperimentalMaterial3Api::class)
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
        @Suppress("UNUSED_PARAMETER") onNewChat: (() -> Unit)? = null,
) {
        val mist = kiyoriMistBackdropColors()
        val colorScheme = MaterialTheme.colorScheme
        val resolvedAppearance = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
        val useSemanticColor = resolvedAppearance?.config?.topBarIconTintMode == com.kiyori.design.theme.KiyoriTopBarIconTintMode.SEMANTIC_COLOR
        val secondaryInk = com.kiyori.design.theme.kiyoriTopBarIconSecondary()
        val historyColors = resolveKiyoriIconColors(KiyoriIconRole.BROWSER, colorScheme)
        val floatingColors = resolveKiyoriIconColors(KiyoriIconRole.LINK, colorScheme)
        val characterColors = resolveKiyoriIconColors(KiyoriIconRole.ACCOUNT, colorScheme)
        val historyInk = historyIconColor?.let { Color(it) }
            ?: if (showChatHistorySelector) colorScheme.primary
            else if (useSemanticColor) historyColors.icon else secondaryInk
        val pipInk = pipIconColor?.let { Color(it) }
            ?: if (isFloatingMode) colorScheme.primary
            else if (useSemanticColor) floatingColors.icon else secondaryInk
        val characterAvatarInk = if (useSemanticColor) characterColors.icon else secondaryInk
        val barHeight = KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp
        val historyDescription =
                if (showChatHistorySelector) stringResource(R.string.hide_history) else stringResource(R.string.show_history)
        val pipDescription =
                if (isFloatingMode) stringResource(R.string.close_floating_window) else stringResource(R.string.open_floating_window)
        val avatarDescription = stringResource(R.string.character_avatar)

        Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = modifier
        ) {
                // 历史按钮：遵循全站无框主题调和线框风格（蓝雾下呈柔和蓝灰），多任务或展开时亮起轻底板 + 长按名称提示。
                val historySource = remember { MutableInteractionSource() }
                TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                        tooltip = { PlainTooltip { Text(historyDescription) } },
                        state = rememberTooltipState(),
                ) {
                if (runningTaskCount >= 2) {
                        Box(
                                modifier =
                                        Modifier
                                                .heightIn(min = CHAT_HEADER_TOUCH_TARGET)
                                                .testTag("chat_header_history_button")
                                                .clip(KiyoriUiShapes.control)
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
                                        shape = KiyoriUiShapes.control,
                                        color = colorScheme.primaryContainer.copy(alpha = if (showChatHistorySelector) 0.94f else 0.78f),
                                        tonalElevation = 0.dp,
                                        shadowElevation = 0.dp,
                                ) {
                                        Row(
                                                modifier = Modifier.height(barHeight).padding(horizontal = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                                Icon(
                                                        imageVector = Icons.Outlined.History,
                                                        contentDescription = null,
                                                        tint = colorScheme.primary,
                                                        modifier = Modifier.size(CHAT_HEADER_ICON_SIZE),
                                                )
                                                Text(
                                                        text = runningTaskCount.toString(),
                                                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = colorScheme.onPrimaryContainer,
                                                        maxLines = 1,
                                                )
                                        }
                                }
                        }
                } else {
                        Box(
                                modifier =
                                        Modifier
                                                .width(40.dp)
                                                .height(44.dp)
                                                .testTag("chat_header_history_button")
                                                .clip(KiyoriUiShapes.control)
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
                                        shape = KiyoriUiShapes.control,
                                        color = if (showChatHistorySelector) {
                                                colorScheme.primaryContainer.copy(alpha = 0.72f)
                                        } else {
                                                Color.Transparent
                                        },
                                        tonalElevation = 0.dp,
                                        shadowElevation = 0.dp,
                                ) {
                                        Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                        imageVector = Icons.Outlined.History,
                                                        contentDescription = null,
                                                        tint = historyInk,
                                                        modifier = Modifier.size(CHAT_HEADER_ICON_SIZE),
                                                )
                                        }
                                }
                        }
                }
                }

                // 悬浮窗按钮：与历史、虚拟屏幕、子智能体保持统一的无框主题调和线框风格 + 长按名称提示。
                val pipSource = remember { MutableInteractionSource() }
                TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                        tooltip = { PlainTooltip { Text(pipDescription) } },
                        state = rememberTooltipState(),
                ) {
                Box(
                        modifier =
                                Modifier
                                        .width(40.dp)
                                        .height(44.dp)
                                        .testTag("chat_header_pip_button")
                                        .clip(KiyoriUiShapes.control)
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
                                shape = KiyoriUiShapes.control,
                                color = if (isFloatingMode) {
                                        colorScheme.primaryContainer.copy(alpha = 0.72f)
                                } else {
                                        Color.Transparent
                                },
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                        ) {
                                Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                                imageVector = Icons.Outlined.PictureInPictureAlt,
                                                contentDescription = null,
                                                tint = pipInk,
                                                modifier = Modifier.size(CHAT_HEADER_ICON_SIZE),
                                        )
                                }
                        }
                }
                }

                // 角色切换入口：略微向右延长宽度，配合左 2 右 3 图标形成居中略微偏左的均衡排布；
                // 保留晨雾玻璃底 + 0.5dp 发丝边，仅移除了原先角色卡右侧的「+」新建对话图标。
                val characterSource = remember { MutableInteractionSource() }
                Box(
                        modifier =
                                Modifier
                                        .weight(1f)
                                        .padding(start = 6.dp, end = 8.dp)
                                        .heightIn(min = CHAT_HEADER_TOUCH_TARGET)
                                        .testTag("chat_header_character_switcher")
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
                                modifier = Modifier
                                        .fillMaxWidth()
                                        .height(barHeight),
                                shape = KiyoriUiShapes.pill,
                                color = mist.chromeFill,
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.chromeHairline),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp,
                        ) {
                                Row(
                                        modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 6.dp, end = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                        Box(
                                                modifier =
                                                        Modifier
                                                                .size(22.dp)
                                                                .clip(CircleShape)
                                                                .background(
                                                                        if (activeCharacterAvatarUri == null) {
                                                                                characterColors.container.copy(alpha = 0.88f)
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
                                                contentAlignment = Alignment.Center,
                                        ) {
                                                if (activeCharacterAvatarUri != null) {
                                                        Image(
                                                                painter = rememberAsyncImagePainter(model = Uri.parse(activeCharacterAvatarUri)),
                                                                contentDescription = avatarDescription,
                                                                modifier = Modifier.fillMaxSize(),
                                                                contentScale = ContentScale.Crop,
                                                        )
                                                } else {
                                                        Icon(
                                                                imageVector = Icons.Outlined.PersonOutline,
                                                                contentDescription = avatarDescription,
                                                                modifier = Modifier.size(14.dp),
                                                                tint = characterAvatarInk,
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
                                                modifier = Modifier.weight(1f),
                                        )
                                        Icon(
                                                imageVector = Icons.Outlined.KeyboardArrowDown,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                                modifier = Modifier.size(15.dp),
                                        )
                                }
                        }
                }
        }
}
