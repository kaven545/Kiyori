package com.kiyori.feature.knowledge.screens.dialogs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.Memory
import com.kiyori.data.repository.MemorySpaceInsights
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSegmentedOption
import com.kiyori.ui.components.KiyoriSegmentedPill
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MemoryInsightsSheet(
    insights: MemorySpaceInsights,
    isLoading: Boolean,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onOpenMemory: (Memory) -> Unit,
    onUnpinMemory: (Memory) -> Unit,
    onArchiveAllExpired: () -> Unit,
    onMergeGroup: (List<Memory>) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: () -> Unit,
) {
    var activeTab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(
        R.string.library_insights_overview,
        R.string.library_insights_governance,
        R.string.library_insights_hubs,
        R.string.library_insights_backup,
    )

    val mist = kiyoriMistBackdropColors()
    val tabOptions = tabs.mapIndexed { index, labelRes ->
        KiyoriSegmentedOption(value = index, label = stringResource(labelRes))
    }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.library_insights_title),
            onClose = dismissDrawer,
            scrollableContent = false,
            footer = {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = dismissDrawer,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.library_done))
                    }
                }
            },
        ) {
            KiyoriSegmentedPill(
                options = tabOptions,
                selectedValue = activeTab,
                onSelect = { activeTab = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )

            if (isLoading) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (activeTab) {
                        0 -> {
                            item {
                                HealthHeroCard(insights = insights)
                            }
                            item {
                                SectionHeader(
                                    title = "${stringResource(R.string.library_pinned_core)} (${insights.pinnedMemories.size})",
                                    icon = Icons.Outlined.PushPin,
                                )
                            }
                            if (insights.pinnedMemories.isEmpty()) {
                                item {
                                    Text(
                                        text = stringResource(R.string.library_insights_core_empty),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                items(insights.pinnedMemories, key = { "pin:${it.id}" }) { memory ->
                                    InsightMemoryRow(
                                        memory = memory,
                                        trailingActionLabel = stringResource(R.string.library_unpin_action),
                                        onClick = { dismissDrawer(); onOpenMemory(memory) },
                                        onTrailingAction = { onUnpinMemory(memory) },
                                        enabled = !isSaving,
                                    )
                                }
                            }
                            if (insights.activeDiaries.isNotEmpty()) {
                                item {
                                    Spacer(Modifier.height(4.dp))
                                    SectionHeader(
                                        title = stringResource(R.string.library_insights_active_diaries, insights.activeDiaries.size),
                                        icon = Icons.AutoMirrored.Outlined.EventNote,
                                    )
                                }
                                items(insights.activeDiaries.take(6), key = { "diary:${it.id}" }) { diary ->
                                    InsightMemoryRow(
                                        memory = diary,
                                        onClick = { dismissDrawer(); onOpenMemory(diary) },
                                        enabled = !isSaving,
                                    )
                                }
                            }
                        }

                        1 -> {
                            val totalExpired = insights.expiredMemories.size + insights.supersededMemories.size
                            if (insights.governanceAlertCount == 0 && insights.staleMemories.isEmpty()) {
                                item {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = KiyoriUiShapes.groupCard,
                                        color = mist.cardFill,
                                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                                    ) {
                                        Row(
                                            Modifier.padding(16.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Icon(Icons.Outlined.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                                            Text(
                                                text = stringResource(R.string.library_insights_no_issues),
                                                style = MaterialTheme.typography.bodyMedium,
                                            )
                                        }
                                    }
                                }
                            }

                            if (totalExpired > 0) {
                                item {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        SectionHeader(
                                            title = stringResource(R.string.library_insights_expired, totalExpired),
                                            icon = Icons.Outlined.Schedule,
                                        )
                                        TextButton(onClick = onArchiveAllExpired, enabled = !isSaving) {
                                            Icon(Icons.Outlined.Archive, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(stringResource(R.string.library_insights_archive_all_expired))
                                        }
                                    }
                                }
                                val allExpired = (insights.expiredMemories + insights.supersededMemories).distinctBy { it.id }
                                items(allExpired.take(10), key = { "exp:${it.id}" }) { memory ->
                                    InsightMemoryRow(
                                        memory = memory,
                                        onClick = { dismissDrawer(); onOpenMemory(memory) },
                                        enabled = !isSaving,
                                    )
                                }
                            }

                            if (insights.duplicateGroups.isNotEmpty()) {
                                item {
                                    SectionHeader(
                                        title = stringResource(R.string.library_insights_duplicates, insights.duplicateGroups.size),
                                        icon = Icons.AutoMirrored.Outlined.MergeType,
                                    )
                                }
                                items(insights.duplicateGroups, key = { "dup:${it.normalizedKey}" }) { group ->
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = KiyoriUiShapes.groupCard,
                                        color = mist.cardFill,
                                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                                    ) {
                                        Column(
                                            Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Text(
                                                    text = group.memories.first().title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                OutlinedButton(
                                                    onClick = { dismissDrawer(); onMergeGroup(group.memories) },
                                                    enabled = !isSaving,
                                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                ) {
                                                    Text(stringResource(R.string.library_insights_merge_group), style = MaterialTheme.typography.labelMedium)
                                                }
                                            }
                                            group.memories.forEach { item ->
                                                Text(
                                                    text = "• ${item.folderPath.orEmpty().ifBlank { stringResource(R.string.library_folder_root) }} · ${item.content.take(80)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable { dismissDrawer(); onOpenMemory(item) }
                                                        .padding(vertical = 2.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (insights.conflictAlerts.isNotEmpty()) {
                                item {
                                    SectionHeader(
                                        title = stringResource(R.string.library_insights_conflicts, insights.conflictAlerts.size),
                                        icon = Icons.Outlined.WarningAmber,
                                    )
                                }
                                items(insights.conflictAlerts, key = { "conflict:${it.linkId}" }) { alert ->
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = KiyoriUiShapes.groupCard,
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f),
                                        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.error.copy(alpha = 0.28f)),
                                    ) {
                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = "${alert.source.title}  ↔  ${alert.target.title}",
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            if (alert.description.isNotBlank()) {
                                                Text(alert.description, style = MaterialTheme.typography.bodySmall)
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                TextButton(onClick = { dismissDrawer(); onOpenMemory(alert.source) }) {
                                                    Text(alert.source.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                TextButton(onClick = { dismissDrawer(); onOpenMemory(alert.target) }) {
                                                    Text(alert.target.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (insights.staleMemories.isNotEmpty()) {
                                item {
                                    SectionHeader(
                                        title = stringResource(R.string.library_insights_stale, insights.staleMemories.size),
                                        icon = Icons.Outlined.Schedule,
                                    )
                                }
                                items(insights.staleMemories.take(10), key = { "stale:${it.id}" }) { memory ->
                                    InsightMemoryRow(
                                        memory = memory,
                                        onClick = { dismissDrawer(); onOpenMemory(memory) },
                                        enabled = !isSaving,
                                    )
                                }
                            }
                        }

                        2 -> {
                            item {
                                SectionHeader(
                                    title = stringResource(R.string.library_insights_hubs),
                                    icon = Icons.Outlined.Hub,
                                )
                            }
                            if (insights.hubEntries.isEmpty()) {
                                item {
                                    Text(
                                        text = stringResource(R.string.library_links_empty),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                items(insights.hubEntries, key = { "hub:${it.memory.id}" }) { hub ->
                                    InsightMemoryRow(
                                        memory = hub.memory,
                                        badgeText = stringResource(R.string.library_links_count, hub.degree),
                                        onClick = { dismissDrawer(); onOpenMemory(hub.memory) },
                                        enabled = !isSaving,
                                    )
                                }
                            }
                        }

                        3 -> {
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.groupCard,
                                    color = mist.cardFill,
                                    border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                                ) {
                                    Column(
                                        Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.library_insights_backup),
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.library_insights_orphan_stat,
                                                insights.orphanCount,
                                                insights.totalLinks,
                                                (insights.averageActivation * 100f).roundToInt(),
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        HorizontalDivider(thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                                        Button(
                                            onClick = { dismissDrawer(); onExportJson() },
                                            enabled = !isSaving,
                                            shape = KiyoriUiShapes.control,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) {
                                            Icon(Icons.Outlined.Upload, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(R.string.library_export_json))
                                        }
                                        OutlinedButton(
                                            onClick = { dismissDrawer(); onImportJson() },
                                            enabled = !isSaving,
                                            shape = KiyoriUiShapes.control,
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) {
                                            Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(R.string.library_import_json))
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HealthHeroCard(insights: MemorySpaceInsights) {
    val mist = kiyoriMistBackdropColors()
    val healthColor = when {
        insights.healthScore >= 85 -> MaterialTheme.colorScheme.primary
        insights.healthScore >= 60 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.error
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.groupCard,
        color = mist.cardFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.library_insights_health, insights.healthScore),
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.titleLarge),
                    fontWeight = FontWeight.SemiBold,
                    color = healthColor,
                )
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = if (insights.governanceAlertCount > 0) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = if (insights.governanceAlertCount > 0) {
                            stringResource(R.string.library_insights_alerts, insights.governanceAlertCount)
                        } else {
                            stringResource(R.string.library_insights_healthy)
                        },
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                        color = if (insights.governanceAlertCount > 0) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            LinearProgressIndicator(
                progress = { (insights.healthScore / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = healthColor,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MetricPill("${stringResource(R.string.library_memories)} ${insights.memoryCount}")
                MetricPill("${stringResource(R.string.library_diaries)} ${insights.diaryCount}")
                MetricPill("${stringResource(R.string.library_knowledge)} ${insights.knowledgeCount}")
                MetricPill("${stringResource(R.string.library_pinned_core)} ${insights.pinnedMemories.size}")
                MetricPill("${stringResource(R.string.library_archived)} ${insights.archivedCount}")
            }
            Text(
                text = stringResource(
                    R.string.library_insights_orphan_stat,
                    insights.orphanCount,
                    insights.totalLinks,
                    (insights.averageActivation * 100f).roundToInt(),
                ),
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MetricPill(text: String) {
    val mist = kiyoriMistBackdropColors()
    Surface(
        shape = KiyoriUiShapes.pill,
        color = mist.sunkenFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
    ) {
        Text(
            text = text,
            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SectionHeader(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun InsightMemoryRow(
    memory: Memory,
    badgeText: String? = null,
    trailingActionLabel: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onTrailingAction: (() -> Unit)? = null,
) {
    val mist = kiyoriMistBackdropColors()
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = Modifier
            .fillMaxWidth()
            .kiyoriPressScale(interactionSource, enabled = enabled),
        shape = KiyoriUiShapes.control,
        color = mist.cardFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = memory.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = memory.content.take(100),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!badgeText.isNullOrBlank()) {
                Surface(shape = KiyoriUiShapes.pill, color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        text = badgeText,
                        style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            if (trailingActionLabel != null && onTrailingAction != null) {
                TextButton(
                    onClick = onTrailingAction,
                    enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(trailingActionLabel, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
