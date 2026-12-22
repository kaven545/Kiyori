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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.capability.engines.PatchProposalState
import com.kiyori.data.engines.PatchProposalRecord
import com.kiyori.design.theme.KiyoriUiShapes

/**
 * Candidate patch review section rendered inside [ConversationChangesTab] whenever Codex
 * has staged patch proposals for the current chat. Strictly separates staged proposals
 * ("not written to disk yet") from actual on-disk workspace changes.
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
    val checkedIds = remember(proposals) {
        mutableStateMapOf<String, Boolean>().apply {
            proposals.filter { it.state == PatchProposalState.PENDING_REVIEW }.forEach { put(it.proposalId, true) }
        }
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
                Text(
                    text = stringResource(R.string.kiyori_engines_patch_not_written),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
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
                                text = "${proposal.explanation} (+${proposal.addedLines} / -${proposal.removedLines} · ${proposal.state.name})",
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
                            OutlinedButton(
                                onClick = { onUndoApplied(proposal) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text(
                                    text = if (proposal.isCreate) "撤销创建" else "恢复上一版本",
                                    modifier = Modifier.padding(start = 6.dp),
                                )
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
