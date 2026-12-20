package com.kiyori.feature.knowledge.screens.dialogs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.kiyori.data.repository.memory.MemoryActivityEvent
import com.kiyori.data.repository.memory.MemoryActivityType
import com.kiyori.data.repository.memory.MemoryProposal
import com.kiyori.data.repository.memory.MemoryProposalAction
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.knowledge.screens.memoryCategoryLabel
import com.kiyori.feature.knowledge.screens.memoryOriginLabel
import com.kiyori.feature.knowledge.screens.memorySourceLabel
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriStateMessage
import java.text.SimpleDateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MemoryReviewSheet(
    pendingProposals: List<MemoryProposal>,
    activities: List<MemoryActivityEvent>,
    initialTab: Int = 0,
    isSaving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onApproveProposal: (
        proposalId: String,
        overrideTitle: String?,
        overrideContent: String?,
        overrideCategory: String?,
        overrideFolderPath: String?,
        keepHistory: Boolean,
    ) -> Unit,
    onRejectProposal: (String) -> Unit,
    onBatchApproveNew: () -> Unit,
    onOpenMemoryByUuid: (String) -> Unit,
    onUndoActivity: (String) -> Unit,
) {
    var activeTab by rememberSaveable(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) { SimpleDateFormat("MM-dd HH:mm", locale) }
    val createProposalCount = remember(pendingProposals) {
        pendingProposals.count { it.action == MemoryProposalAction.CREATE }
    }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.library_review_center),
            onClose = dismissDrawer,
            scrollableContent = false,
            footer = {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (activeTab == 0 && createProposalCount >= 2) {
                        FilledTonalButton(
                            onClick = onBatchApproveNew,
                            enabled = !isSaving,
                        ) {
                            Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.library_review_batch_approve_new, createProposalCount),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Button(onClick = dismissDrawer) {
                        Text(stringResource(R.string.library_done))
                    }
                }
            },
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            ) {
                SegmentedButton(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = {},
                ) {
                    Text(
                        text = stringResource(R.string.library_review_tab_pending, pendingProposals.size),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SegmentedButton(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    icon = {},
                ) {
                    Text(
                        text = stringResource(R.string.library_review_tab_activity),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (!error.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (activeTab == 0) {
                    if (pendingProposals.isEmpty()) {
                        item(key = "pending-empty") {
                            KiyoriStateMessage(
                                title = stringResource(R.string.library_review_empty_title),
                                description = stringResource(R.string.library_review_empty_hint),
                                icon = Icons.Outlined.CheckCircle,
                                iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                                iconContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            )
                        }
                    } else {
                        items(pendingProposals, key = { it.proposalId }) { proposal ->
                            ProposalReviewCard(
                                proposal = proposal,
                                formattedTime = dateFormat.format(Date(proposal.createdAtMs)),
                                isSaving = isSaving,
                                onApprove = { title, content, category, folder, keepHistory ->
                                    onApproveProposal(proposal.proposalId, title, content, category, folder, keepHistory)
                                },
                                onReject = { onRejectProposal(proposal.proposalId) },
                                onOpenTarget = { uuid ->
                                    dismissDrawer()
                                    onOpenMemoryByUuid(uuid)
                                },
                            )
                        }
                    }
                } else {
                    if (activities.isEmpty()) {
                        item(key = "activity-empty") {
                            KiyoriStateMessage(
                                title = stringResource(R.string.library_activity_empty_title),
                                description = stringResource(R.string.library_activity_empty_hint),
                                icon = Icons.Outlined.History,
                                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                iconContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                        }
                    } else {
                        items(activities, key = { it.eventId }) { event ->
                            ActivityTimelineCard(
                                event = event,
                                formattedTime = dateFormat.format(Date(event.timestampMs)),
                                isSaving = isSaving,
                                onOpenMemory = { uuid ->
                                    dismissDrawer()
                                    onOpenMemoryByUuid(uuid)
                                },
                                onUndo = { onUndoActivity(event.eventId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProposalReviewCard(
    proposal: MemoryProposal,
    formattedTime: String,
    isSaving: Boolean,
    onApprove: (
        overrideTitle: String?,
        overrideContent: String?,
        overrideCategory: String?,
        overrideFolderPath: String?,
        keepHistory: Boolean,
    ) -> Unit,
    onReject: () -> Unit,
    onOpenTarget: (String) -> Unit,
) {
    var editing by rememberSaveable(proposal.proposalId) { mutableStateOf(false) }
    var draftTitle by rememberSaveable(proposal.proposalId) { mutableStateOf(proposal.proposedTitle) }
    var draftContent by rememberSaveable(proposal.proposalId) { mutableStateOf(proposal.proposedContent) }
    var draftCategory by rememberSaveable(proposal.proposalId) { mutableStateOf(proposal.proposedCategory) }
    var draftFolder by rememberSaveable(proposal.proposalId) { mutableStateOf(proposal.proposedFolderPath) }
    var keepHistory by rememberSaveable(proposal.proposalId) { mutableStateOf(true) }

    val (actionLabelRes, actionIcon, badgeContainer, badgeContent) = when (proposal.action) {
        MemoryProposalAction.CREATE -> Quadruple(
            R.string.library_review_action_create,
            Icons.Outlined.AddCircleOutline,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        MemoryProposalAction.UPDATE -> Quadruple(
            R.string.library_review_action_update,
            Icons.Outlined.SwapHoriz,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        MemoryProposalAction.SUPERSEDE -> Quadruple(
            R.string.library_review_action_supersede,
            Icons.Outlined.SwapHoriz,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        MemoryProposalAction.MERGE -> Quadruple(
            R.string.library_review_action_merge,
            Icons.AutoMirrored.Outlined.MergeType,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部元数据：动作类型徽章 + 来源 + 时间
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(shape = KiyoriUiShapes.pill, color = badgeContainer) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(actionIcon, null, Modifier.size(14.dp), tint = badgeContent)
                        Text(
                            text = stringResource(actionLabelRes),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeContent,
                        )
                    }
                }
                Text(
                    text = listOf(memorySourceLabel(proposal.sourceRef), formattedTime).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            // 标题与目标定位
            Text(
                text = if (editing) draftTitle else proposal.proposedTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            if (proposal.reason.isNotBlank()) {
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            Icons.Outlined.AutoAwesome,
                            null,
                            Modifier
                                .padding(top = 2.dp)
                                .size(15.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "${stringResource(R.string.library_review_reason_label)}：${proposal.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 差异对比区（宽屏并排，窄屏上下；使用 −/+ 语义符号而非仅靠红绿颜色）
            if (!editing) {
                val hasPrevious = !proposal.targetContentSnapshot.isNullOrBlank()
                if (hasPrevious) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val sideBySide = maxWidth >= 520.dp
                        if (sideBySide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                DiffComparisonBlock(
                                    marker = "−",
                                    label = stringResource(R.string.library_review_current_label),
                                    content = proposal.targetContentSnapshot.orEmpty(),
                                    isAddition = false,
                                    modifier = Modifier.weight(1f),
                                )
                                DiffComparisonBlock(
                                    marker = "+",
                                    label = stringResource(R.string.library_review_proposed_label),
                                    content = proposal.proposedContent,
                                    isAddition = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                DiffComparisonBlock(
                                    marker = "−",
                                    label = stringResource(R.string.library_review_current_label),
                                    content = proposal.targetContentSnapshot.orEmpty(),
                                    isAddition = false,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                DiffComparisonBlock(
                                    marker = "+",
                                    label = stringResource(R.string.library_review_proposed_label),
                                    content = proposal.proposedContent,
                                    isAddition = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (proposal.mergeSourceTitles.isNotEmpty()) {
                                Text(
                                    text = proposal.mergeSourceTitles.joinToString(" + "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Text(
                                text = proposal.proposedContent,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // 内联编辑区
            AnimatedVisibility(visible = editing) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    KiyoriCompactTextField(
                        value = draftTitle,
                        onValueChange = { draftTitle = it },
                        label = { Text(stringResource(R.string.memory_title)) },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.field,
                    )
                    KiyoriCompactTextField(
                        value = draftContent,
                        onValueChange = { draftContent = it },
                        label = { Text(stringResource(R.string.memory_content)) },
                        minLines = 3,
                        maxLines = 8,
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.field,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        MemoryLibraryPolicy.categories.forEach { cat ->
                            FilterChip(
                                selected = draftCategory == cat,
                                onClick = { draftCategory = cat },
                                enabled = !isSaving,
                                label = { Text(memoryCategoryLabel(cat), style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    KiyoriCompactTextField(
                        value = draftFolder,
                        onValueChange = { draftFolder = it },
                        label = { Text(stringResource(R.string.library_folders)) },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.field,
                    )
                }
            }

            // 保留旧版本开关（适用于更新/替代提案）
            if (proposal.action == MemoryProposalAction.UPDATE || proposal.action == MemoryProposalAction.SUPERSEDE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(R.string.library_review_keep_history),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        proposal.targetUuid?.let { uuid ->
                            TextButton(
                                onClick = { onOpenTarget(uuid) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.library_version_previous),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                    Switch(
                        checked = keepHistory,
                        onCheckedChange = { keepHistory = it },
                        enabled = !isSaving,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 底部动作行：忽略 | 编辑 | 确认应用
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onReject,
                    enabled = !isSaving,
                ) {
                    Icon(Icons.Outlined.Close, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.library_review_reject))
                }
                OutlinedButton(
                    onClick = { editing = !editing },
                    enabled = !isSaving,
                ) {
                    Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.library_review_edit))
                }
                Button(
                    onClick = {
                        onApprove(
                            if (editing) draftTitle else null,
                            if (editing) draftContent else null,
                            if (editing) draftCategory else null,
                            if (editing) draftFolder else null,
                            keepHistory,
                        )
                    },
                    enabled = !isSaving && (!editing || (draftTitle.isNotBlank() && draftContent.isNotBlank())),
                ) {
                    Icon(Icons.Outlined.Check, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.library_review_confirm))
                }
            }
        }
    }
}

@Composable
private fun DiffComparisonBlock(
    marker: String,
    label: String,
    content: String,
    isAddition: Boolean,
    modifier: Modifier = Modifier,
) {
    val accentColor = if (isAddition) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val containerColor = if (isAddition) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    Surface(
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = containerColor,
        border = BorderStroke(
            width = 1.dp,
            color = if (isAddition) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.extraSmall,
                    color = accentColor.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = marker,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = accentColor,
                )
            }
            Text(
                text = content,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ActivityTimelineCard(
    event: MemoryActivityEvent,
    formattedTime: String,
    isSaving: Boolean,
    onOpenMemory: (String) -> Unit,
    onUndo: () -> Unit,
) {
    val (icon, typeRes, tint) = when (event.type) {
        MemoryActivityType.CREATED -> Triple(Icons.Outlined.AddCircleOutline, R.string.library_activity_type_created, MaterialTheme.colorScheme.primary)
        MemoryActivityType.UPDATED -> Triple(Icons.Outlined.Edit, R.string.library_activity_type_updated, MaterialTheme.colorScheme.primary)
        MemoryActivityType.SUPERSEDED -> Triple(Icons.Outlined.SwapHoriz, R.string.library_activity_type_superseded, MaterialTheme.colorScheme.tertiary)
        MemoryActivityType.MERGED -> Triple(Icons.AutoMirrored.Outlined.MergeType, R.string.library_activity_type_merged, MaterialTheme.colorScheme.secondary)
        MemoryActivityType.ARCHIVED -> Triple(Icons.Outlined.Archive, R.string.library_activity_type_archived, MaterialTheme.colorScheme.onSurfaceVariant)
        MemoryActivityType.RESTORED -> Triple(Icons.Outlined.Unarchive, R.string.library_activity_type_restored, MaterialTheme.colorScheme.primary)
        MemoryActivityType.DELETED -> Triple(Icons.Outlined.DeleteOutline, R.string.library_activity_type_deleted, MaterialTheme.colorScheme.error)
        MemoryActivityType.AI_DISABLED -> Triple(Icons.Outlined.PauseCircleOutline, R.string.library_activity_type_ai_disabled, MaterialTheme.colorScheme.tertiary)
        MemoryActivityType.AI_ENABLED -> Triple(Icons.Outlined.PlayCircleOutline, R.string.library_activity_type_ai_enabled, MaterialTheme.colorScheme.primary)
        MemoryActivityType.PROPOSAL_CREATED -> Triple(Icons.Outlined.AutoAwesome, R.string.library_activity_type_proposal_created, MaterialTheme.colorScheme.tertiary)
        MemoryActivityType.PROPOSAL_APPROVED -> Triple(Icons.Outlined.CheckCircle, R.string.library_activity_type_proposal_approved, MaterialTheme.colorScheme.primary)
        MemoryActivityType.PROPOSAL_REJECTED -> Triple(Icons.Outlined.Close, R.string.library_activity_type_proposal_rejected, MaterialTheme.colorScheme.onSurfaceVariant)
        MemoryActivityType.IMPORTED -> Triple(Icons.Outlined.Download, R.string.library_activity_type_imported, MaterialTheme.colorScheme.secondary)
        MemoryActivityType.UNDONE -> Triple(Icons.AutoMirrored.Outlined.Undo, R.string.library_activity_type_undone, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    val clickableUuid = event.targetUuid?.takeIf { it.isNotBlank() && event.type != MemoryActivityType.DELETED }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (clickableUuid != null) Modifier.clickable { onOpenMemory(clickableUuid) }
                else Modifier
            ),
        shape = KiyoriUiShapes.control,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, Modifier.size(18.dp), tint = tint)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(typeRes),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tint,
                    )
                    Text(
                        text = "· ${memoryOriginLabel(event.origin)} · $formattedTime",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (event.targetTitle.isNotBlank()) {
                    Text(
                        text = event.targetTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (event.summary.isNotBlank()) {
                    Text(
                        text = event.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (event.undone) {
                Text(
                    text = stringResource(R.string.library_activity_undone),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (event.reversible) {
                TextButton(
                    onClick = onUndo,
                    enabled = !isSaving,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(stringResource(R.string.library_activity_undo))
                }
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
