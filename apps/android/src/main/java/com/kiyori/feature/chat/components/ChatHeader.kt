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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerActionButton
import com.kiyori.feature.chat.components.style.input.common.KiyoriComposerMetrics
import com.kiyori.ui.components.KiyoriActionTooltip

/** 保留顶栏配色与长按说明，尺寸、描边、选中底色和按压反馈沿用输入框。 */
@Composable
internal fun ChatHeaderAction(
    icon: ImageVector,
    description: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) {
    KiyoriActionTooltip(description) {
        KiyoriComposerActionButton(
            icon = icon,
            contentDescription = description,
            onClick = onClick,
            modifier = modifier,
            active = active,
            contentColor = tint,
            containerColor = if (active) null else Color.Transparent,
            showBorder = false,
        )
    }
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
                (if (showChatHistorySelector) stringResource(R.string.hide_history) else stringResource(R.string.show_history)) +
                    if (runningTaskCount > 0) " · " + stringResource(R.string.chat_running_conversations, runningTaskCount) else ""
        val pipDescription =
                if (isFloatingMode) stringResource(R.string.close_floating_window) else stringResource(R.string.open_floating_window)
        val avatarDescription = stringResource(R.string.character_avatar)

        Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = modifier
        ) {
                if (runningTaskCount > 0) {
                    val historySource = remember { MutableInteractionSource() }
                    KiyoriActionTooltip(historyDescription) {
                        Box(
                                modifier =
                                        Modifier
                                                .heightIn(min = KiyoriComposerMetrics.MinTouchTarget)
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
                                        color = colorScheme.primaryContainer.copy(alpha = if (showChatHistorySelector) 0.82f else 0.32f),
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
                                                        modifier = Modifier.size(KiyoriComposerMetrics.IconSize),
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
                    }
                } else {
                    ChatHeaderAction(
                        icon = Icons.Outlined.History,
                        description = historyDescription,
                        tint = historyInk,
                        onClick = onToggleChatHistorySelector,
                        modifier = Modifier.testTag("chat_header_history_button"),
                        active = showChatHistorySelector,
                    )
                }
                ChatHeaderAction(
                    icon = Icons.Outlined.PictureInPictureAlt,
                    description = pipDescription,
                    tint = pipInk,
                    onClick = onLaunchFloatingWindow,
                    modifier = Modifier.testTag("chat_header_pip_button"),
                    active = isFloatingMode,
                )

                // 角色切换入口只占剩余空间。窄屏保留头像和完整读屏名称，避免只剩一个省略号。
                val characterSource = remember { MutableInteractionSource() }
                Box(
                        modifier =
                                Modifier
                                        .weight(1f)
                                        .heightIn(min = KiyoriComposerMetrics.MinTouchTarget)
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
                                BoxWithConstraints(contentAlignment = Alignment.Center) {
                                    val compact = maxWidth < 88.dp
                                    val showArrow = maxWidth >= 44.dp
                                    val avatarLabel = if (compact) activeCharacterName.ifBlank { avatarDescription } else avatarDescription
                                    Row(
                                        modifier = if (compact) Modifier else Modifier.fillMaxWidth().padding(horizontal = 6.dp),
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
                                                                contentDescription = avatarLabel,
                                                                modifier = Modifier.fillMaxSize(),
                                                                contentScale = ContentScale.Crop,
                                                        )
                                                } else {
                                                        Icon(
                                                                imageVector = Icons.Outlined.PersonOutline,
                                                                contentDescription = avatarLabel,
                                                                modifier = Modifier.size(14.dp),
                                                                tint = characterAvatarInk,
                                                        )
                                                }
                                        }
                                        if (!compact) {
                                            Text(
                                                text = activeCharacterName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        if (showArrow) {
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
        }
}
