package com.kiyori.feature.chat.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.extensions.plugins.chatmessage.ChatMessageMenuItemDefinition
import com.kiyori.ui.common.icons.MaterialIconNameResolver
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class MessageDrawerActionId {
    QUICK_COPY,
    COPY_PREVIEW,
    SELECT_TEXT,
    READ_ALOUD,
    FAVORITE,
    REPLY,
    REGENERATE,
    ROLLBACK,
    EDIT,
    CREATE_BRANCH,
    INSERT_SUMMARY,
    INFO,
    MULTI_SELECT,
    VIEW_HIDDEN_ORIGINAL,
    DELETE,
}

internal data class MessageDrawerActionItem(
    val id: MessageDrawerActionId,
    val enabled: Boolean = true,
    val isDestructive: Boolean = false,
    val disabledReasonKey: DisabledReason = DisabledReason.NONE,
    val hasSubpage: Boolean = false,
) {
    enum class DisabledReason { NONE, STREAMING_OR_BUSY, NO_TEXT }
}

internal data class MessageActionDrawerLayout(
    val quickActions: List<MessageDrawerActionItem>,
    val flowActions: List<MessageDrawerActionItem>,
    val manageActions: List<MessageDrawerActionItem>,
    val destructiveAction: MessageDrawerActionItem?,
)

/**
 * Pure, deterministic drawer layout policy separating high-frequency quick tiles,
 * conversation-flow items, management items, and isolated destructive delete.
 */
internal fun resolveMessageActionDrawerLayout(
    sender: String,
    isHiddenUserMessage: Boolean,
    isLoading: Boolean,
    isStreamingMessage: Boolean,
    hasReadableText: Boolean,
    canEdit: Boolean = true,
    canDelete: Boolean = true,
    canRegenerate: Boolean = true,
    canRollback: Boolean = true,
    canSpeak: Boolean = true,
    canReply: Boolean = true,
    canFavorite: Boolean = true,
    canInsertSummary: Boolean = true,
    canCreateBranch: Boolean = true,
    canMultiSelect: Boolean = true,
    enableDialogs: Boolean = true,
): MessageActionDrawerLayout {
    if (sender != "ai" && sender != "user") {
        return MessageActionDrawerLayout(emptyList(), emptyList(), emptyList(), null)
    }

    val mutationEnabled = !isLoading && !isStreamingMessage
    val mutationReason =
        if (!mutationEnabled) MessageDrawerActionItem.DisabledReason.STREAMING_OR_BUSY
        else MessageDrawerActionItem.DisabledReason.NONE
    val textReason =
        if (!hasReadableText) MessageDrawerActionItem.DisabledReason.NO_TEXT
        else MessageDrawerActionItem.DisabledReason.NONE

    if (sender == "user" && isHiddenUserMessage) {
        val quick = buildList {
            if (enableDialogs) {
                add(MessageDrawerActionItem(MessageDrawerActionId.VIEW_HIDDEN_ORIGINAL, enabled = true, hasSubpage = true))
            }
            add(MessageDrawerActionItem(MessageDrawerActionId.INFO, enabled = true, hasSubpage = true))
            if (canMultiSelect) {
                add(MessageDrawerActionItem(MessageDrawerActionId.MULTI_SELECT, enabled = true))
            }
        }
        val flow = buildList {
            if (canRollback) {
                add(MessageDrawerActionItem(MessageDrawerActionId.ROLLBACK, enabled = mutationEnabled, disabledReasonKey = mutationReason, hasSubpage = true))
            }
            if (canCreateBranch) {
                add(MessageDrawerActionItem(MessageDrawerActionId.CREATE_BRANCH, enabled = mutationEnabled, disabledReasonKey = mutationReason))
            }
            if (canInsertSummary) {
                add(MessageDrawerActionItem(MessageDrawerActionId.INSERT_SUMMARY, enabled = mutationEnabled, disabledReasonKey = mutationReason))
            }
        }
        val delete =
            if (canDelete) {
                MessageDrawerActionItem(
                    id = MessageDrawerActionId.DELETE,
                    enabled = mutationEnabled,
                    isDestructive = true,
                    disabledReasonKey = mutationReason,
                )
            } else {
                null
            }
        return MessageActionDrawerLayout(quick, flow, emptyList(), delete)
    }

    val quick =
        if (sender == "ai") {
            buildList {
                add(MessageDrawerActionItem(MessageDrawerActionId.QUICK_COPY, enabled = hasReadableText, disabledReasonKey = textReason))
                add(
                    MessageDrawerActionItem(
                        MessageDrawerActionId.SELECT_TEXT,
                        enabled = hasReadableText && !isStreamingMessage,
                        disabledReasonKey = if (isStreamingMessage) MessageDrawerActionItem.DisabledReason.STREAMING_OR_BUSY else textReason,
                    )
                )
                if (canSpeak) {
                    add(MessageDrawerActionItem(MessageDrawerActionId.READ_ALOUD, enabled = hasReadableText, disabledReasonKey = textReason))
                }
                if (canFavorite) {
                    add(MessageDrawerActionItem(MessageDrawerActionId.FAVORITE, enabled = true))
                }
            }
        } else {
            buildList {
                add(MessageDrawerActionItem(MessageDrawerActionId.QUICK_COPY, enabled = hasReadableText, disabledReasonKey = textReason))
                add(
                    MessageDrawerActionItem(
                        MessageDrawerActionId.SELECT_TEXT,
                        enabled = hasReadableText && !isStreamingMessage,
                        disabledReasonKey = if (isStreamingMessage) MessageDrawerActionItem.DisabledReason.STREAMING_OR_BUSY else textReason,
                    )
                )
                if (canReply) {
                    add(
                        MessageDrawerActionItem(
                            MessageDrawerActionId.REPLY,
                            enabled = !isStreamingMessage,
                            disabledReasonKey = if (isStreamingMessage) MessageDrawerActionItem.DisabledReason.STREAMING_OR_BUSY else MessageDrawerActionItem.DisabledReason.NONE,
                        )
                    )
                }
                if (canEdit) {
                    add(MessageDrawerActionItem(MessageDrawerActionId.EDIT, enabled = mutationEnabled, disabledReasonKey = mutationReason, hasSubpage = true))
                }
            }
        }

    val flow = buildList {
        if (sender == "ai" && canReply) {
            add(
                MessageDrawerActionItem(
                    MessageDrawerActionId.REPLY,
                    enabled = !isStreamingMessage,
                    disabledReasonKey = if (isStreamingMessage) MessageDrawerActionItem.DisabledReason.STREAMING_OR_BUSY else MessageDrawerActionItem.DisabledReason.NONE,
                )
            )
        }
        if (sender == "ai" && canRegenerate) {
            add(MessageDrawerActionItem(MessageDrawerActionId.REGENERATE, enabled = mutationEnabled, disabledReasonKey = mutationReason))
        }
        if (sender == "user" && canRollback) {
            add(MessageDrawerActionItem(MessageDrawerActionId.ROLLBACK, enabled = mutationEnabled, disabledReasonKey = mutationReason, hasSubpage = true))
        }
        if (sender == "ai" && canEdit) {
            add(MessageDrawerActionItem(MessageDrawerActionId.EDIT, enabled = mutationEnabled, disabledReasonKey = mutationReason, hasSubpage = true))
        }
        if (sender == "user" && canSpeak) {
            add(MessageDrawerActionItem(MessageDrawerActionId.READ_ALOUD, enabled = hasReadableText, disabledReasonKey = textReason))
        }
        if (sender == "user" && canFavorite) {
            add(MessageDrawerActionItem(MessageDrawerActionId.FAVORITE, enabled = true))
        }
        if (canCreateBranch) {
            add(MessageDrawerActionItem(MessageDrawerActionId.CREATE_BRANCH, enabled = mutationEnabled, disabledReasonKey = mutationReason))
        }
        if (canInsertSummary) {
            add(MessageDrawerActionItem(MessageDrawerActionId.INSERT_SUMMARY, enabled = mutationEnabled, disabledReasonKey = mutationReason))
        }
        if (enableDialogs && hasReadableText) {
            add(MessageDrawerActionItem(MessageDrawerActionId.COPY_PREVIEW, enabled = true, hasSubpage = true))
        }
    }

    val manage = buildList {
        add(MessageDrawerActionItem(MessageDrawerActionId.INFO, enabled = true, hasSubpage = true))
        if (canMultiSelect) {
            add(MessageDrawerActionItem(MessageDrawerActionId.MULTI_SELECT, enabled = true))
        }
    }

    val delete =
        if (canDelete) {
            MessageDrawerActionItem(
                id = MessageDrawerActionId.DELETE,
                enabled = mutationEnabled,
                isDestructive = true,
                disabledReasonKey = mutationReason,
            )
        } else {
            null
        }

    return MessageActionDrawerLayout(quick, flow, manage, delete)
}

/**
 * Modern Material 3 graded bottom drawer replacing the cramped legacy 148..200dp DropdownMenu
 * (fixes BUG-05 / B14).
 */
@Composable
internal fun MessageActionBottomDrawer(
    message: ChatMessage,
    isHiddenUserMessage: Boolean,
    previewSnippet: String,
    cleanCharCount: Int,
    layout: MessageActionDrawerLayout,
    pluginMenuItems: List<ChatMessageMenuItemDefinition>,
    pluginMenuBusy: Boolean,
    onDismiss: () -> Unit,
    onAction: (MessageDrawerActionId) -> Unit,
    onPluginClick: (ChatMessageMenuItemDefinition) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val isAi = message.sender == "ai"
    val timeText =
        remember(message.timestamp, message.completedAt) {
            val ts = if (message.completedAt > 0L) message.completedAt else message.timestamp
            if (ts > 0L) SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts)) else ""
        }
    val drawerTitle =
        stringResource(if (isAi) R.string.chat_drawer_ai_actions_title else R.string.chat_drawer_user_actions_title)

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.64f,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = drawerTitle,
            onClose = dismissDrawer,
            compact = true,
        ) {
            // Header message identity & sanitized snippet card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.card,
                color = colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (isAi) Icons.Outlined.AutoAwesome else Icons.Outlined.Person,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        val roleDisplay =
                            when {
                                isAi -> message.roleName.ifBlank { "AI" }
                                else -> stringResource(R.string.message_role_user)
                            }
                        val metaLine = buildString {
                            append(roleDisplay)
                            if (timeText.isNotEmpty()) append(" · ").append(timeText)
                            if (message.variantCount > 1) {
                                append(" · ")
                                append("${message.selectedVariantIndex + 1}/${message.variantCount}")
                            }
                            if (!isHiddenUserMessage && cleanCharCount > 0) {
                                append(" · ")
                                append("$cleanCharCount")
                            }
                        }
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!isHiddenUserMessage && previewSnippet.isNotBlank()) {
                        Text(
                            text = previewSnippet,
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurface.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (isHiddenUserMessage) {
                        Text(
                            text = stringResource(R.string.chat_hidden_user_message_badge),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // High-frequency quick actions grid (4 columns; automatically wraps to 2x2 on narrow or large font)
            if (layout.quickActions.isNotEmpty()) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val useTwoColumns = maxWidth < 330.dp || fontScale >= 1.35f
                    val columns = if (useTwoColumns) 2 else layout.quickActions.size.coerceAtMost(4)
                    val rows = layout.quickActions.chunked(columns)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { item ->
                                    QuickActionTile(
                                        item = item,
                                        isFavorite = message.isFavorite,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            dismissDrawer()
                                            onAction(item.id)
                                        },
                                    )
                                }
                                repeat(columns - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            // Conversation flow section card
            if (layout.flowActions.isNotEmpty()) {
                DrawerActionGroupCard {
                    layout.flowActions.forEach { item ->
                        DrawerActionRow(
                            item = item,
                            isFavorite = message.isFavorite,
                            onClick = {
                                dismissDrawer()
                                onAction(item.id)
                            },
                        )
                    }
                }
            }

            // Extension / Plugin actions card
            if (pluginMenuItems.isNotEmpty()) {
                DrawerActionGroupCard {
                    pluginMenuItems.forEach { pluginItem ->
                        DrawerSimpleRow(
                            icon =
                                MaterialIconNameResolver.resolveOrDefault(
                                    pluginItem.icon,
                                    Icons.Outlined.Extension,
                                ),
                            label = pluginItem.title,
                            subtitle = null,
                            enabled = !pluginMenuBusy,
                            isDestructive = false,
                            showArrow = true,
                            onClick = {
                                dismissDrawer()
                                onPluginClick(pluginItem)
                            },
                        )
                    }
                }
            }

            // Management & Details section
            if (layout.manageActions.isNotEmpty()) {
                DrawerActionGroupCard {
                    layout.manageActions.forEach { item ->
                        DrawerActionRow(
                            item = item,
                            isFavorite = message.isFavorite,
                            onClick = {
                                dismissDrawer()
                                onAction(item.id)
                            },
                        )
                    }
                }
            }

            // Isolated destructive delete card
            layout.destructiveAction?.let { deleteItem ->
                DrawerActionGroupCard(isDestructiveContainer = true) {
                    DrawerActionRow(
                        item = deleteItem,
                        isFavorite = message.isFavorite,
                        onClick = {
                            dismissDrawer()
                            onAction(deleteItem.id)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    item: MessageDrawerActionItem,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isHighlightedFavorite = item.id == MessageDrawerActionId.FAVORITE && isFavorite
    val containerColor =
        when {
            !item.enabled -> colorScheme.surfaceContainerLow.copy(alpha = 0.55f)
            isHighlightedFavorite -> colorScheme.primaryContainer.copy(alpha = 0.8f)
            else -> colorScheme.surfaceContainerLow
        }
    val contentColor =
        when {
            !item.enabled -> colorScheme.onSurface.copy(alpha = 0.36f)
            isHighlightedFavorite -> colorScheme.onPrimaryContainer
            else -> colorScheme.onSurface
        }
    val iconColor =
        when {
            !item.enabled -> colorScheme.onSurface.copy(alpha = 0.36f)
            isHighlightedFavorite -> colorScheme.primary
            else -> colorScheme.primary
        }

    Surface(
        modifier =
            modifier
                .defaultMinSize(minHeight = 68.dp)
                .clip(KiyoriUiShapes.control)
                .clickable(enabled = item.enabled, role = Role.Button, onClick = onClick),
        shape = KiyoriUiShapes.control,
        color = containerColor,
        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = drawerActionIcon(item.id, isFavorite),
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = drawerActionLabel(item.id, isFavorite),
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DrawerActionGroupCard(
    isDestructiveContainer: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color =
            if (isDestructiveContainer) {
                colorScheme.errorContainer.copy(alpha = 0.22f)
            } else {
                colorScheme.surfaceContainerLow
            },
        border =
            BorderStroke(
                0.75.dp,
                if (isDestructiveContainer) {
                    colorScheme.error.copy(alpha = 0.28f)
                } else {
                    colorScheme.outlineVariant.copy(alpha = 0.42f)
                },
            ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun DrawerActionRow(
    item: MessageDrawerActionItem,
    isFavorite: Boolean,
    onClick: () -> Unit,
) {
    val subtitle =
        when (item.disabledReasonKey) {
            MessageDrawerActionItem.DisabledReason.STREAMING_OR_BUSY ->
                stringResource(R.string.chat_action_disabled_while_busy)
            MessageDrawerActionItem.DisabledReason.NO_TEXT ->
                stringResource(R.string.chat_action_disabled_no_text)
            MessageDrawerActionItem.DisabledReason.NONE -> null
        }
    DrawerSimpleRow(
        icon = drawerActionIcon(item.id, isFavorite),
        label = drawerActionLabel(item.id, isFavorite),
        subtitle = subtitle,
        enabled = item.enabled,
        isDestructive = item.isDestructive,
        showArrow = item.hasSubpage,
        onClick = onClick,
    )
}

@Composable
private fun DrawerSimpleRow(
    icon: ImageVector,
    label: String,
    subtitle: String?,
    enabled: Boolean,
    isDestructive: Boolean,
    showArrow: Boolean,
    onClick: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val contentColor =
        when {
            !enabled -> colorScheme.onSurface.copy(alpha = 0.38f)
            isDestructive -> colorScheme.error
            else -> colorScheme.onSurface
        }
    val iconColor =
        when {
            !enabled -> colorScheme.onSurface.copy(alpha = 0.38f)
            isDestructive -> colorScheme.error
            else -> colorScheme.onSurfaceVariant
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isDestructive) FontWeight.Medium else FontWeight.Normal,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showArrow && enabled) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

private fun drawerActionIcon(id: MessageDrawerActionId, isFavorite: Boolean): ImageVector =
    when (id) {
        MessageDrawerActionId.QUICK_COPY -> Icons.Outlined.ContentCopy
        MessageDrawerActionId.COPY_PREVIEW -> Icons.Outlined.SelectAll
        MessageDrawerActionId.SELECT_TEXT -> Icons.Outlined.TextFields
        MessageDrawerActionId.READ_ALOUD -> Icons.AutoMirrored.Rounded.VolumeUp
        MessageDrawerActionId.FAVORITE -> if (isFavorite) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder
        MessageDrawerActionId.REPLY -> Icons.AutoMirrored.Filled.Reply
        MessageDrawerActionId.REGENERATE -> Icons.Outlined.Refresh
        MessageDrawerActionId.ROLLBACK -> Icons.AutoMirrored.Outlined.Undo
        MessageDrawerActionId.EDIT -> Icons.Outlined.Edit
        MessageDrawerActionId.CREATE_BRANCH -> Icons.Default.AccountTree
        MessageDrawerActionId.INSERT_SUMMARY -> Icons.Outlined.Summarize
        MessageDrawerActionId.INFO -> Icons.Outlined.Info
        MessageDrawerActionId.MULTI_SELECT -> Icons.Outlined.CheckCircle
        MessageDrawerActionId.VIEW_HIDDEN_ORIGINAL -> Icons.Outlined.Visibility
        MessageDrawerActionId.DELETE -> Icons.Outlined.Delete
    }

@Composable
private fun drawerActionLabel(id: MessageDrawerActionId, isFavorite: Boolean): String =
    when (id) {
        MessageDrawerActionId.QUICK_COPY -> stringResource(R.string.chat_menu_quick_copy)
        MessageDrawerActionId.COPY_PREVIEW -> stringResource(R.string.chat_menu_copy_preview)
        MessageDrawerActionId.SELECT_TEXT -> stringResource(R.string.chat_menu_select_text)
        MessageDrawerActionId.READ_ALOUD -> stringResource(R.string.chat_menu_read_aloud)
        MessageDrawerActionId.FAVORITE ->
            stringResource(if (isFavorite) R.string.chat_menu_unfavorite else R.string.chat_menu_favorite)
        MessageDrawerActionId.REPLY -> stringResource(R.string.chat_menu_reply)
        MessageDrawerActionId.REGENERATE -> stringResource(R.string.chat_menu_regenerate)
        MessageDrawerActionId.ROLLBACK -> stringResource(R.string.chat_menu_rollback)
        MessageDrawerActionId.EDIT -> stringResource(R.string.chat_menu_edit)
        MessageDrawerActionId.CREATE_BRANCH -> stringResource(R.string.chat_menu_create_branch)
        MessageDrawerActionId.INSERT_SUMMARY -> stringResource(R.string.chat_menu_insert_summary)
        MessageDrawerActionId.INFO -> stringResource(R.string.chat_menu_info)
        MessageDrawerActionId.MULTI_SELECT -> stringResource(R.string.chat_menu_multi_select)
        MessageDrawerActionId.VIEW_HIDDEN_ORIGINAL -> stringResource(R.string.chat_menu_view_hidden_original)
        MessageDrawerActionId.DELETE -> stringResource(R.string.chat_menu_delete)
    }
