package com.kiyori.feature.chat.components.style.input.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriOutlinedTextField

enum class PendingQueueItemStatus {
    QUEUED,
    SUBMITTING,
    REJECTED,
    UNCONFIRMED,
}

data class PendingQueueMessageItem(
    val id: Long,
    val text: String,
    val attachments: List<AttachmentInfo> = emptyList(),
    val replyToMessage: ChatMessage? = null,
    val status: PendingQueueItemStatus = PendingQueueItemStatus.QUEUED,
    val statusMessage: String? = null,
    val selectionStamp: com.kiyori.capability.engines.SelectionStamp? = null,
    val requiresManualConfirm: Boolean = false,
)

@Composable
fun PendingMessageQueuePanel(
    queuedMessages: List<PendingQueueMessageItem>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onDeleteMessage: (Long) -> Unit,
    onEditMessage: (Long) -> Unit,
    onUpdateMessage: ((Long, String) -> Unit)? = null,
    onSendMessage: (Long) -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant,
    itemColor: Color = MaterialTheme.colorScheme.surface,
    modifier: Modifier = Modifier
) {
    if (queuedMessages.isEmpty()) return
    val actionIconTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.9f)
    var editingItemId by remember { mutableStateOf<Long?>(null) }
    var editingDraftText by remember { mutableStateOf("") }

    com.kiyori.ui.components.KiyoriGlassCard(
        modifier = modifier.fillMaxWidth(),
        tier = com.kiyori.design.theme.KiyoriSurfaceTier.CARD,
        cornerRadius = 16.dp,
        containerColor = containerColor,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onExpandedChange(!expanded) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.chat_pending_queue_title, queuedMessages.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription =
                        if (expanded) {
                            stringResource(R.string.collapse)
                        } else {
                            stringResource(R.string.expand)
                        },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expanded) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = queuedMessages,
                        key = { item -> item.id }
                    ) { item ->
                        val isEditingThis = editingItemId == item.id && onUpdateMessage != null
                        val isUnconfirmed = item.status == PendingQueueItemStatus.UNCONFIRMED
                        val isSubmitting = item.status == PendingQueueItemStatus.SUBMITTING
                        com.kiyori.ui.components.KiyoriGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            tier = com.kiyori.design.theme.KiyoriSurfaceTier.CARD,
                            cornerRadius = 12.dp,
                            containerColor = itemColor,
                        ) {
                            if (isEditingThis) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    KiyoriOutlinedTextField(
                                        value = editingDraftText,
                                        onValueChange = { editingDraftText = it },
                                        label = { Text(stringResource(R.string.edit)) },
                                        singleLine = false,
                                        maxLines = 4,
                                        modifier = Modifier.fillMaxWidth(),
                                        textStyle = MaterialTheme.typography.bodyMedium,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        QueueIconAction(
                                            onClick = { editingItemId = null },
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = stringResource(R.string.cancel),
                                            tint = actionIconTint
                                        )
                                        QueueIconAction(
                                            onClick = {
                                                val trimmed = editingDraftText.trim()
                                                if (trimmed.isNotEmpty() || item.attachments.isNotEmpty()) {
                                                    onUpdateMessage?.invoke(item.id, trimmed)
                                                    editingItemId = null
                                                }
                                            },
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = stringResource(R.string.save),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (!isUnconfirmed && !isSubmitting) {
                                            QueueIconAction(
                                                onClick = {
                                                    if (onUpdateMessage != null) {
                                                        editingItemId = item.id
                                                        editingDraftText = item.text
                                                    } else {
                                                        onEditMessage(item.id)
                                                    }
                                                },
                                                imageVector = Icons.Outlined.Edit,
                                                contentDescription = stringResource(R.string.edit),
                                                tint = actionIconTint
                                            )
                                        }
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(vertical = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            val displayText = item.text.ifBlank {
                                                if (item.attachments.isNotEmpty()) {
                                                    "[${item.attachments.size} 个附件]"
                                                } else ""
                                            }
                                            Text(
                                                text = displayText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val metaParts = buildList {
                                                if (item.attachments.isNotEmpty()) {
                                                    add("${item.attachments.size} 个附件")
                                                }
                                                if (item.replyToMessage != null) {
                                                    val preview = item.replyToMessage.content.trim().take(24)
                                                    add("回复: $preview")
                                                }
                                            }
                                            if (metaParts.isNotEmpty()) {
                                                Text(
                                                    text = metaParts.joinToString(" · "),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (!item.statusMessage.isNullOrBlank()) {
                                                Text(
                                                    text = item.statusMessage,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (item.status == PendingQueueItemStatus.REJECTED || isUnconfirmed) {
                                                        MaterialTheme.colorScheme.error
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            // CHAT-06：结果待核对（UNCONFIRMED）禁止再次自动或手动盲目重发
                                            if (!isUnconfirmed && !isSubmitting) {
                                                QueueIconAction(
                                                    onClick = { onSendMessage(item.id) },
                                                    imageVector = Icons.AutoMirrored.Outlined.Send,
                                                    contentDescription = stringResource(R.string.send),
                                                    tint = actionIconTint
                                                )
                                            }
                                            QueueIconAction(
                                                onClick = {
                                                    if (editingItemId == item.id) editingItemId = null
                                                    onDeleteMessage(item.id)
                                                },
                                                imageVector = Icons.Outlined.Delete,
                                                contentDescription = stringResource(R.string.delete),
                                                tint = actionIconTint
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueIconAction(
    onClick: () -> Unit,
    imageVector: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
    }
}
