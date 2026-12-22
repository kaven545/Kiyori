package com.kiyori.ui.engines

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kiyori.capability.engines.WorkspaceAction
import com.kiyori.capability.engines.WorkspaceArtifactAction
import com.kiyori.capability.engines.WorkspaceArtifactReceipt
import com.kiyori.capability.engines.WorkspaceFileRef
import com.kiyori.capability.engines.WorkspaceOpenRequest
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.integration.ai.navigation.LocalWorkspaceOpenRequestHandler
import com.kiyori.integration.ai.navigation.WorkspaceOpenResult
import java.util.UUID

/**
 * Verified file delivery strip rendered directly on the assistant message that produced
 * workspace file writes/edits/deletions (instead of a persistent bottom card stack).
 */
@Composable
internal fun MessageArtifactDeliveryStrip(
    messageTimestamp: Long,
    modifier: Modifier = Modifier,
) {
    val execution = LocalConversationExecution.current ?: return
    if (!execution.usesHostedRunner) return
    val context = LocalContext.current
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val activities by assembly.externalTurnRunner.activityByChat.collectAsStateWithLifecycle()
    val run = activities[execution.chatId] ?: return
    if (run.activeStreamingMessageId != messageTimestamp.toString()) return

    val receipts = run.artifactReceipts
    if (receipts.isEmpty()) return

    val openHandler = LocalWorkspaceOpenRequestHandler.current
    var expanded by remember(run.runId) { mutableStateOf(false) }

    fun openArtifact(receipt: WorkspaceArtifactReceipt) {
        val handler = openHandler
        if (handler == null) {
            Toast.makeText(context, "请在右上角工作台「变更」页查看文件", Toast.LENGTH_SHORT).show()
            return
        }
        val action = if (receipt.action == WorkspaceArtifactAction.DELETED) {
            WorkspaceAction.BROWSE
        } else {
            WorkspaceAction.REVEAL
        }
        val result = handler(
            WorkspaceOpenRequest(
                requestId = "msg_${UUID.randomUUID().toString().take(8)}",
                ref = WorkspaceFileRef(
                    chatId = receipt.chatId,
                    rootKey = receipt.rootKey,
                    environmentKey = receipt.environmentKey,
                    relativePath = receipt.relativePath,
                    fileGeneration = receipt.fileGeneration,
                    expectedDigest = receipt.digest,
                    proposalId = receipt.proposalId,
                ),
                action = action,
                originKey = "assistant_message",
            ),
        )
        if (result is WorkspaceOpenResult.Unavailable) {
            Toast.makeText(context, "无法定位该文件（${result.reason}）", Toast.LENGTH_SHORT).show()
        }
    }

    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        if (receipts.size == 1) {
            ArtifactReceiptRow(
                receipt = receipts.first(),
                onOpen = { openArtifact(receipts.first()) },
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "本轮修改 ${receipts.size} 个文件",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (expanded) {
                    receipts.forEach { receipt ->
                        ArtifactReceiptRow(
                            receipt = receipt,
                            onOpen = { openArtifact(receipt) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtifactReceiptRow(
    receipt: WorkspaceArtifactReceipt,
    onOpen: () -> Unit,
) {
    val deleted = receipt.action == WorkspaceArtifactAction.DELETED
    val fileName = receipt.fileName.ifBlank { receipt.relativePath.substringAfterLast('/').ifBlank { receipt.relativePath } }
    val subtitle = if (deleted) {
        "已删除 · ${receipt.relativePath}"
    } else {
        val sizeStr = formatCompactBytes(receipt.sizeBytes)
        val statusPrefix = when (receipt.action) {
            WorkspaceArtifactAction.CREATED -> "已新建"
            WorkspaceArtifactAction.UNDONE -> "已恢复"
            else -> "已保存"
        }
        "$statusPrefix · $sizeStr"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (deleted) Icons.Outlined.DeleteOutline else Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint = if (deleted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = fileName,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onOpen) {
            Text(
                text = if (deleted) "查看记录" else "查看",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

private fun formatCompactBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024.0)
    else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
}
