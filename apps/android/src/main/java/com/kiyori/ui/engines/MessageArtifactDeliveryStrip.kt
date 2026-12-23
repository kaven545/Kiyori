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
 * Verified persistent file delivery strip anchored directly to `(chatId, messageTimestamp, variantIndex)`
 * via [com.kiyori.data.engines.ArtifactReceiptRepository] (S16 / §6.3 / F01–F04).
 *
 * Unlike legacy in-memory `activeStreamingMessageId` matching, this strip survives new turns,
 * chat switches, configuration changes, and cold process restarts!
 */
@Composable
internal fun MessageArtifactDeliveryStrip(
    messageTimestamp: Long,
    modifier: Modifier = Modifier,
    variantIndex: Int = 0,
) {
    val execution = LocalConversationExecution.current ?: return
    if (!execution.usesHostedRunner && !execution.hasBinding) return
    val chatId = execution.chatId
    val context = LocalContext.current
    val assembly = remember(context) { EngineAssembly.getInstance(context) }

    val receipts by remember(assembly, chatId, messageTimestamp, variantIndex) {
        assembly.artifactReceiptRepository.observeReceiptsForMessage(
            chatId = chatId,
            messageTimestamp = messageTimestamp,
            variantIndex = variantIndex,
        )
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    if (receipts.isEmpty()) return

    val openHandler = LocalWorkspaceOpenRequestHandler.current
    var expanded by remember(chatId, messageTimestamp, variantIndex) { mutableStateOf(false) }

    fun openArtifact(receipt: WorkspaceArtifactReceipt) {
        if (!receipt.verifiedReadback && receipt.rootKey.isBlank()) {
            Toast.makeText(context, "原工作区授权已失效，请重新选择工作区", Toast.LENGTH_SHORT).show()
            return
        }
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
        if (receipts.size <= 2) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                receipts.forEach { receipt ->
                    ArtifactReceiptRow(
                        receipt = receipt,
                        onOpen = { openArtifact(receipt) },
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ArtifactReceiptRow(
                    receipt = receipts.first(),
                    onOpen = { openArtifact(receipts.first()) },
                )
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
                        text = if (expanded) "收起其余 ${receipts.size - 1} 个文件" else "查看全部 ${receipts.size} 个文件",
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
                    receipts.drop(1).forEach { receipt ->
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
    val subtitle = when {
        !receipt.verifiedReadback -> "文件已写入，等待核对 · ${receipt.rootAlias}"
        deleted -> "已删除 · ${receipt.relativePath}"
        else -> {
            val sizeStr = formatCompactBytes(receipt.sizeBytes)
            val statusPrefix = when (receipt.action) {
                WorkspaceArtifactAction.CREATED -> "已核对 · 已新建"
                WorkspaceArtifactAction.UNDONE -> "已恢复"
                else -> "已核对"
            }
            "$statusPrefix · $sizeStr"
        }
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
                text = if (deleted) "查看文件夹" else "打开",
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
