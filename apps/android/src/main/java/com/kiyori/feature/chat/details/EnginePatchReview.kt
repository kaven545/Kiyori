package com.kiyori.feature.chat.details

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.capability.engines.PatchProposalState
import com.kiyori.capability.engines.WorkspaceAction
import com.kiyori.capability.engines.WorkspaceFileRef
import com.kiyori.capability.engines.WorkspaceOpenRequest
import com.kiyori.data.engines.PatchProposalRecord
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.integration.ai.navigation.LocalWorkspaceOpenRequestHandler

/**
 * Candidate patch review section rendered inside [ConversationChangesTab] whenever Codex
 * has staged or applied patch proposals for the current chat.
 *
 * Guarantees:
 * - Preserves user checkbox selections by `proposalId` across live list updates; newly arriving
 *   proposals are NOT auto-checked once the user has already started reviewing.
 * - Uses localized Chinese state labels instead of raw enum names.
 * - Disables Undo honestly when the target file was subsequently deleted.
 * - Supports revealing the target file directly via [LocalWorkspaceOpenRequestHandler].
 */
@Composable
internal fun EnginePatchReviewSection(
    proposals: List<PatchProposalRecord>,
    onApplySelected: (List<PatchProposalRecord>) -> Unit,
    onReject: (PatchProposalRecord) -> Unit,
    onUndoApplied: (PatchProposalRecord) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (proposals.isEmpty()) return
    val openHandler = LocalWorkspaceOpenRequestHandler.current
    val checkedIds = remember { mutableStateMapOf<String, Boolean>() }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(proposals) {
        val currentIds = proposals.map { it.proposalId }.toSet()
        checkedIds.keys.retainAll(currentIds)
        proposals.filter { it.state == PatchProposalState.PENDING_REVIEW }.forEach { proposal ->
            if (proposal.proposalId !in checkedIds) {
                // Only default-check on the initial batch; newly arriving proposals stay unchecked until reviewed.
                checkedIds[proposal.proposalId] = !initialized
            }
        }
        initialized = true
    }

    val pendingSelected = proposals.filter {
        it.state == PatchProposalState.PENDING_REVIEW && checkedIds[it.proposalId] == true
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.kiyori_engines_patch_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                val hasPending = proposals.any { it.state == PatchProposalState.PENDING_REVIEW }
                if (hasPending) {
                    Text(
                        text = stringResource(R.string.kiyori_engines_patch_not_written),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }

            proposals.forEachIndexed { idx, proposal ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (proposal.state == PatchProposalState.PENDING_REVIEW) {
                            Checkbox(
                                checked = checkedIds[proposal.proposalId] == true,
                                onCheckedChange = { checkedIds[proposal.proposalId] = it },
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${proposal.rootAlias}/${proposal.relativePath}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${proposal.explanation} (+${proposal.addedLines} / -${proposal.removedLines} · ${patchStateLabel(proposal)})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val boundedPreview = remember(proposal.proposalId, proposal.updatedAtMillis) {
                            extractBoundedDiffPreview(proposal.unifiedDiff, maxLines = 24, maxChars = 4096)
                        }
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (proposal.diffTruncated) {
                                Text(
                                    text = "差异未完整计算（已按性能预算截断）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }
                            Text(
                                text = boundedPreview,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 24,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (proposal.state == PatchProposalState.PENDING_REVIEW) {
                            OutlinedButton(
                                onClick = { onReject(proposal) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.kiyori_engines_approval_decline))
                            }
                        } else if (proposal.state == PatchProposalState.APPLIED) {
                            val undoDisabled = proposal.fileDeletedAfterApply
                            OutlinedButton(
                                enabled = !undoDisabled,
                                onClick = { onUndoApplied(proposal) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(
                                    text = when {
                                        undoDisabled -> "目标已删除，无法撤销"
                                        proposal.isCreate -> "撤销创建"
                                        else -> "恢复上一版本"
                                    },
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                        if (openHandler != null && !proposal.fileDeletedAfterApply) {
                            OutlinedButton(
                                onClick = {
                                    openHandler(
                                        WorkspaceOpenRequest(
                                            requestId = "patch_${proposal.proposalId}",
                                            ref = WorkspaceFileRef(
                                                chatId = proposal.chatId,
                                                rootKey = proposal.targetFile.parent ?: proposal.rootAlias,
                                                environmentKey = "android",
                                                relativePath = proposal.targetFile.name,
                                                proposalId = proposal.proposalId,
                                            ),
                                            action = WorkspaceAction.REVEAL,
                                            originKey = "patch_review",
                                        ),
                                    )
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text("定位文件", modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                }
                if (idx != proposals.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }

            if (pendingSelected.isNotEmpty()) {
                Button(
                    onClick = { onApplySelected(pendingSelected) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.kiyori_engines_apply_checked_changes))
                }
            }
        }
    }
}

private fun patchStateLabel(proposal: PatchProposalRecord): String = when {
    proposal.fileDeletedAfterApply -> "已应用（后被删除）"
    proposal.state == PatchProposalState.PENDING_REVIEW -> "待审阅"
    proposal.state == PatchProposalState.APPLIED -> "已应用"
    proposal.state == PatchProposalState.REJECTED -> "已拒绝"
    proposal.state == PatchProposalState.UNDONE -> "已撤销"
    proposal.state == PatchProposalState.CONFLICT -> "存在冲突"
    proposal.state == PatchProposalState.EXPIRED -> "已过期"
    else -> proposal.state.name
}

/**
 * Extracts at most [maxLines] lines and [maxChars] characters from a unified diff without
 * splitting the entire backing string into a List<String> on the UI thread.
 */
internal fun extractBoundedDiffPreview(
    diff: String,
    maxLines: Int = 24,
    maxChars: Int = 4096,
): String {
    if (diff.isEmpty()) return ""
    val limit = minOf(diff.length, maxChars)
    var lines = 0
    var endIndex = limit
    for (i in 0 until limit) {
        if (diff[i] == '\n') {
            lines++
            if (lines >= maxLines) {
                endIndex = i
                break
            }
        }
    }
    val snippet = diff.substring(0, endIndex)
    return if (endIndex < diff.length) "$snippet\n…" else snippet
}
