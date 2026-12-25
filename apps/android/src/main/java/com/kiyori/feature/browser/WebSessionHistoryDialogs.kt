package com.kiyori.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryActionKind
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntry
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSemanticIconBadge

@Composable
internal fun WebSessionHistoryActionDialog(
    entry: WebSessionHistoryEntry,
    actionKind: WebSessionHistoryActionKind,
    sourcePageUrl: String?,
    onDismiss: () -> Unit,
    onOpenEntry: () -> Unit,
    onOpenSourcePage: () -> Unit,
    onAddBookmark: () -> Unit,
    onCopyLink: () -> Unit,
    onCopyTitle: () -> Unit,
    onDeleteEntry: () -> Unit,
    onStartBatchDelete: () -> Unit,
) {
    val destructiveColor = KiyoriSemanticTone.RED.resolveColors().content
    WebSessionBrowserModalDialog(onDismissRequest = onDismiss) {
        WebSessionBrowserDialogSurface(
            icon =
                when (actionKind) {
                    WebSessionHistoryActionKind.WEB_PAGE -> Icons.Filled.Language
                    WebSessionHistoryActionKind.VIDEO -> Icons.Filled.PlayArrow
                },
            tone = WebSessionBrowserMenuTone.HISTORY,
            title =
                stringResource(
                    when (actionKind) {
                        WebSessionHistoryActionKind.WEB_PAGE ->
                            R.string.web_session_history_web_actions_title
                        WebSessionHistoryActionKind.VIDEO ->
                            R.string.web_session_history_video_actions_title
                    },
                ),
            modifier = Modifier.fillMaxWidth().widthIn(max = 380.dp),
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                HistoryActionTarget(entry = entry, sourcePageUrl = sourcePageUrl)
                when (actionKind) {
                    WebSessionHistoryActionKind.WEB_PAGE -> {
                        HistoryActionRow(
                            icon = Icons.Filled.OpenInBrowser,
                            title = stringResource(R.string.web_session_history_open_web),
                            tone = KiyoriSemanticTone.BLUE,
                            onClick = onOpenEntry,
                        )
                        HistoryActionRow(
                            icon = Icons.Filled.Bookmark,
                            title = stringResource(R.string.web_session_history_add_bookmark),
                            tone = KiyoriSemanticTone.GREEN,
                            onClick = onAddBookmark,
                        )
                        HistoryActionRow(
                            icon = Icons.Outlined.ContentCopy,
                            title = stringResource(R.string.web_session_history_copy_link),
                            tone = KiyoriSemanticTone.PURPLE,
                            onClick = onCopyLink,
                        )
                    }
                    WebSessionHistoryActionKind.VIDEO -> {
                        HistoryActionRow(
                            icon = Icons.Filled.PlayArrow,
                            title = stringResource(R.string.web_session_history_play_video),
                            tone = KiyoriSemanticTone.BLUE,
                            onClick = onOpenEntry,
                        )
                        if (sourcePageUrl != null) {
                            HistoryActionRow(
                                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                                title = stringResource(R.string.web_session_history_open_source_page),
                                tone = KiyoriSemanticTone.GREEN,
                                onClick = onOpenSourcePage,
                            )
                        }
                        HistoryActionRow(
                            icon = Icons.Outlined.ContentCopy,
                            title = stringResource(R.string.web_session_history_copy_video_link),
                            tone = KiyoriSemanticTone.PURPLE,
                            onClick = onCopyLink,
                        )
                    }
                }
                HistoryActionRow(
                    icon = Icons.Filled.TextFields,
                    title = stringResource(R.string.web_session_history_copy_title),
                    tone = KiyoriSemanticTone.CYAN,
                    onClick = onCopyTitle,
                )
                HistoryActionRow(
                    icon = Icons.Outlined.Delete,
                    title = stringResource(R.string.web_session_history_delete_entry),
                    tone = KiyoriSemanticTone.RED,
                    titleColor = destructiveColor,
                    onClick = onDeleteEntry,
                )
                HistoryActionRow(
                    icon = Icons.Filled.SelectAll,
                    title = stringResource(R.string.web_session_history_batch_delete),
                    tone = KiyoriSemanticTone.ORANGE,
                    onClick = onStartBatchDelete,
                    drawDivider = false,
                )
            }
        }
    }
}

@Composable
private fun HistoryActionTarget(
    entry: WebSessionHistoryEntry,
    sourcePageUrl: String?,
) {
    val mist = kiyoriMistBackdropColors()
    Surface(
        shape = KiyoriUiShapes.card,
        color = mist.cardFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = entry.title,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.url,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            sourcePageUrl?.let { sourceUrl ->
                Text(
                    text = stringResource(R.string.web_session_history_source_page_value, sourceUrl),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    HorizontalDivider(
        thickness = KiyoriSurfaceTokens.outlineWidth,
        color = mist.rowDivider,
    )
}

@Composable
private fun HistoryActionRow(
    icon: ImageVector,
    title: String,
    tone: KiyoriSemanticTone,
    onClick: () -> Unit,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    drawDivider: Boolean = true,
) {
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = interaction,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = tone,
                contentDescription = null,
                containerSize = 32.dp,
                iconSize = 17.dp,
                shape = KiyoriUiShapes.small,
            )
            Text(
                text = title,
                color = titleColor,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        if (drawDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 60.dp),
                thickness = KiyoriSurfaceTokens.outlineWidth,
                color = mist.rowDivider,
            )
        }
    }
}

@Composable
internal fun WebSessionHistoryDeleteConfirmationDialog(
    entryTitle: String?,
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    titleOverride: String? = null,
    messageOverride: String? = null,
    deleting: Boolean = false,
    failed: Boolean = false,
) {
    val mist = kiyoriMistBackdropColors()
    WebSessionBrowserModalDialog(onDismissRequest = { if (!deleting) onDismiss() }) {
        WebSessionBrowserDialogSurface(
            icon = Icons.Filled.Warning,
            tone = WebSessionBrowserMenuTone.HISTORY,
            title =
                titleOverride ?: stringResource(
                    if (entryTitle == null) {
                        R.string.web_session_history_batch_delete_confirm_title
                    } else {
                        R.string.web_session_history_delete_entry_confirm_title
                    },
                ),
            modifier = Modifier.fillMaxWidth().widthIn(max = 380.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text =
                            messageOverride ?: if (entryTitle == null) {
                                pluralStringResource(
                                    R.plurals.web_session_history_batch_delete_confirm_message,
                                    selectedCount,
                                    selectedCount,
                                )
                            } else {
                                stringResource(
                                    R.string.web_session_history_delete_entry_confirm_message,
                                    entryTitle,
                                )
                            },
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (failed) {
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                            border = BorderStroke(
                                KiyoriSurfaceTokens.outlineWidth,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                            ),
                            tonalElevation = 0.dp,
                            shadowElevation = 0.dp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "移除失败，请检查存储状态后重试",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                if (deleting) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = KiyoriSemanticTone.RED.resolveColors().icon,
                        trackColor = mist.sunkenFill,
                    )
                }
                HorizontalDivider(
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.rowDivider,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !deleting,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.web_session_history_delete_cancel))
                    }
                    KiyoriPrimaryButton(
                        text = titleOverride ?: stringResource(R.string.web_session_history_delete_confirm),
                        destructive = true,
                        enabled = !deleting,
                        onClick = onConfirm,
                    )
                }
            }
        }
    }
}
