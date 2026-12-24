package com.kiyori.feature.chat.components

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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
import com.kiyori.design.theme.resolveColors

private const val CHAT_HEADER_CHARACTER_NAME_MAX_LENGTH = 12
private val CHAT_HEADER_ICON_SIZE = 18.dp

private fun String.toChatHeaderName(maxLength: Int = CHAT_HEADER_CHARACTER_NAME_MAX_LENGTH): String {
        return if (length <= maxLength) this else take(maxLength) + "…"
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
        onCharacterClick: () -> Unit
) {
        val displayCharacterName = activeCharacterName.toChatHeaderName()
        val historyColors = KiyoriSemanticTone.BLUE.resolveColors()
        val floatingColors = KiyoriSemanticTone.CYAN.resolveColors()
        val characterColors = KiyoriSemanticTone.BLUE.resolveColors()
        val barHeight = KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP.dp
        val historyDescription =
                if (showChatHistorySelector) stringResource(R.string.hide_history) else stringResource(R.string.show_history)
        val pipDescription =
                if (isFloatingMode) stringResource(R.string.close_floating_window) else stringResource(R.string.open_floating_window)

        Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = modifier
        ) {
                // 会话列表与小窗是这一行的固定功能入口，与右侧 SubagentHeaderCapsule 统一采用
                // KIYORI_SECONDARY_BAR_CONTENT_HEIGHT_DP (32dp) + KiyoriUiShapes.control + 18dp Outlined 细描边。
                // 保持语义色常亮：灰色只用于禁用，不用来表达“当前未展开”。
                if (runningTaskCount >= 2) {
                        Surface(
                                onClick = onToggleChatHistorySelector,
                                modifier =
                                        Modifier.height(barHeight).semantics {
                                                contentDescription = historyDescription
                                                role = Role.Button
                                        },
                                shape = KiyoriUiShapes.control,
                                color = historyColors.container.copy(alpha = if (showChatHistorySelector) 0.92f else 0.78f),
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp
                        ) {
                                Row(
                                        modifier = Modifier.height(barHeight).padding(start = 7.dp, end = 9.dp),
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
                } else {
                        Surface(
                                onClick = onToggleChatHistorySelector,
                                modifier =
                                        Modifier.requiredSize(barHeight).semantics {
                                                contentDescription = historyDescription
                                                role = Role.Button
                                        },
                                shape = KiyoriUiShapes.control,
                                color =
                                        if (showChatHistorySelector) {
                                                historyColors.container.copy(alpha = 0.82f)
                                        } else {
                                                Color.Transparent
                                        },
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

                Surface(
                        onClick = onLaunchFloatingWindow,
                        modifier =
                                Modifier.requiredSize(barHeight).semantics {
                                        contentDescription = pipDescription
                                        role = Role.Button
                                },
                        shape = KiyoriUiShapes.control,
                        color =
                                if (isFloatingMode) {
                                        floatingColors.container.copy(alpha = 0.82f)
                                } else {
                                        Color.Transparent
                                },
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

                // 角色切换入口：自适应宽度防挤压，外圈 0.75dp 轻描边 + 尾部轻量下拉箭头暗示可切换
                Row(
                        modifier =
                                Modifier
                                        .weight(1f, fill = false)
                                        .height(barHeight)
                                        .clip(KiyoriUiShapes.control)
                                        .clickable(onClick = onCharacterClick)
                                        .padding(horizontal = 6.dp),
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
                                                                color = kiyoriMistBackdropColors().cardHairline,
                                                        ),
                                                        CircleShape,
                                                ),
                                contentAlignment = Alignment.Center
                        ) {
                                if (activeCharacterAvatarUri != null) {
                                        Image(
                                                painter = rememberAsyncImagePainter(model = Uri.parse(activeCharacterAvatarUri)),
                                                contentDescription = "Character Avatar",
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop
                                        )
                                } else {
                                        Icon(
                                                imageVector = Icons.Outlined.PersonOutline,
                                                contentDescription = "Character Avatar",
                                                modifier = Modifier.size(14.dp),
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
