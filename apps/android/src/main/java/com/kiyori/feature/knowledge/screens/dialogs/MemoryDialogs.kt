package com.kiyori.feature.knowledge.screens.dialogs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.CloudEmbeddingConfig
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.kiyori.capability.ai.memory.MemoryGraphEdge
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.knowledge.screens.memoryCategoryLabel
import com.kiyori.feature.knowledge.screens.memoryKindLabel
import com.kiyori.feature.knowledge.screens.memorySourceLabel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryInfoDialog(
    memory: Memory,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onArchive: () -> Unit,
    isSaving: Boolean,
    error: String?,
    cloudConfig: CloudEmbeddingConfig,
    neighbors: List<MemoryRepository.MemoryNeighborLink> = emptyList(),
    supersededByMemory: Memory? = null,
    decayHalfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS,
    onTogglePin: () -> Unit = {},
    onReinforce: () -> Unit = {},
    onAddLink: () -> Unit = {},
    onMoveFolder: () -> Unit = {},
    onOpenNeighbor: (Memory) -> Unit = {},
    onDeleteLink: (Long) -> Unit = {},
    onCopiedFeedback: (String) -> Unit = {},
) {
    var confirmDelete by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var metadata by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val dateFormat = remember(locale) { SimpleDateFormat("yyyy-MM-dd HH:mm", locale) }
    val cog = remember(memory, memory.updatedAt.time, memory.lastAccessedAt.time) { MemoryCognitivePolicy.read(memory) }
    val activation = remember(memory, cog, decayHalfLifeDays) {
        MemoryCognitivePolicy.computeActivation(memory, halfLifeDays = decayHalfLifeDays, snapshot = cog)
    }
    val temporalStatus = remember(cog) { cog.temporalStatus() }
    val copiedLabel = stringResource(R.string.library_copied)

    fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        onCopiedFeedback(copiedLabel)
    }

    Dialog(onDismissRequest = { if (!isSaving) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier
                .padding(16.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.92f),
            shape = KiyoriUiShapes.dialog,
        ) {
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        memoryKindLabel(MemoryLibraryPolicy.kind(memory)),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (cog.pinned) {
                        Surface(shape = KiyoriUiShapes.pill, color = MaterialTheme.colorScheme.primaryContainer) {
                            Text(
                                text = stringResource(R.string.library_pinned_core),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onTogglePin, enabled = !isSaving) {
                        Icon(
                            imageVector = if (cog.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = stringResource(if (cog.pinned) R.string.library_unpin_action else R.string.library_pin_action),
                            tint = if (cog.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { copyToClipboard(memory.title, memory.content) }, enabled = !isSaving) {
                        Icon(Icons.Outlined.ContentCopy, stringResource(R.string.library_copy_content))
                    }
                    Box {
                        IconButton(onClick = { menu = true }, enabled = !isSaving) {
                            Icon(Icons.Outlined.MoreVert, stringResource(R.string.library_more))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_reinforce_action)) },
                                leadingIcon = { Icon(Icons.Outlined.Bolt, null) },
                                onClick = { menu = false; onReinforce() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_links_add)) },
                                leadingIcon = { Icon(Icons.Outlined.AddLink, null) },
                                onClick = { menu = false; onAddLink() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_move_to_folder)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null) },
                                onClick = { menu = false; onMoveFolder() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.library_copy_uuid)) },
                                leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                                onClick = { menu = false; copyToClipboard("UUID", memory.uuid) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(if (memory.archived) R.string.library_restore else R.string.library_archive)) },
                                leadingIcon = { Icon(if (memory.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, null) },
                                onClick = { menu = false; onArchive() },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.memory_delete), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                                onClick = { menu = false; confirmDelete = true },
                            )
                        }
                    }
                    IconButton(onClick = onDismiss, enabled = !isSaving) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.memory_close))
                    }
                }

                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    SelectionContainer { Text(memory.title, style = MaterialTheme.typography.headlineSmall) }
                    Text(
                        listOf(
                            memoryCategoryLabel(MemoryLibraryPolicy.category(memory)),
                            memorySourceLabel(memory.source),
                            dateFormat.format(memory.updatedAt),
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    // 认知显著性与激活指标条
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CognitiveStatChip(
                            label = "${stringResource(R.string.library_activation_label)} ${(activation * 100.0).roundToInt()}%",
                            highlighted = activation >= 0.70,
                        )
                        CognitiveStatChip(
                            label = "${stringResource(R.string.memory_importance)} ${(memory.importance * 100f).roundToInt()}%",
                        )
                        CognitiveStatChip(
                            label = "${stringResource(R.string.memory_credibility)} ${(memory.credibility * 100f).roundToInt()}%",
                        )
                        CognitiveStatChip(
                            label = stringResource(R.string.library_recalls_count, cog.recallCount),
                        )
                    }

                    // 双时态与替代链状态提醒
                    if (temporalStatus != MemoryCognitivePolicy.TEMPORAL_ACTIVE || cog.validFromMs != null || cog.validUntilMs != null) {
                        val windowText = buildString {
                            append(cog.validFromMs?.let(MemoryCognitivePolicy::formatDate) ?: "…")
                            append(" → ")
                            append(cog.validUntilMs?.let(MemoryCognitivePolicy::formatDate) ?: "∞")
                        }
                        val isAlert = temporalStatus == MemoryCognitivePolicy.TEMPORAL_EXPIRED ||
                            temporalStatus == MemoryCognitivePolicy.TEMPORAL_SUPERSEDED
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = if (isAlert) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Schedule,
                                        null,
                                        Modifier.size(16.dp),
                                        tint = if (isAlert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    )
                                    val statusText = when (temporalStatus) {
                                        MemoryCognitivePolicy.TEMPORAL_SUPERSEDED -> stringResource(R.string.library_temporal_superseded)
                                        MemoryCognitivePolicy.TEMPORAL_EXPIRED -> stringResource(R.string.library_temporal_expired)
                                        MemoryCognitivePolicy.TEMPORAL_UPCOMING -> stringResource(R.string.library_temporal_upcoming)
                                        else -> stringResource(R.string.library_temporal_window, windowText)
                                    }
                                    Text(
                                        text = if (temporalStatus == MemoryCognitivePolicy.TEMPORAL_ACTIVE) statusText
                                        else "$statusText · $windowText",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isAlert) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                if (supersededByMemory != null) {
                                    TextButton(
                                        onClick = { onOpenNeighbor(supersededByMemory) },
                                        contentPadding = PaddingValues(0.dp),
                                    ) {
                                        Text("${stringResource(R.string.library_temporal_view_replacement)}: ${supersededByMemory.title}")
                                    }
                                }
                            }
                        }
                    }

                    if (memory.archived) {
                        Text(stringResource(R.string.library_archive_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                    SelectionContainer { Text(memory.content, style = MaterialTheme.typography.bodyLarge) }

                    if (memory.tags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            memory.tags.forEach { tag ->
                                Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)) {
                                    Text(
                                        text = "#${tag.name}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }

                    // 关联知识网络（一跳出边与入边，可直接跳转或添加关联）
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Outlined.Hub, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "${stringResource(R.string.library_links_section)} (${neighbors.size})",
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        TextButton(onClick = onAddLink, enabled = !isSaving) {
                            Icon(Icons.Outlined.AddLink, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.library_links_add))
                        }
                    }
                    if (neighbors.isEmpty()) {
                        Text(
                            text = stringResource(R.string.library_links_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            neighbors.forEach { neighbor ->
                                Card(
                                    onClick = { onOpenNeighbor(neighbor.peer) },
                                    shape = KiyoriUiShapes.control,
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (neighbor.outgoing) Icons.AutoMirrored.Outlined.ArrowForward
                                            else Icons.AutoMirrored.Outlined.ArrowBack,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.secondaryContainer) {
                                                    Text(
                                                        text = "${neighbor.type} · ${String.format(Locale.US, "%.1f", neighbor.weight)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                    )
                                                }
                                                Text(
                                                    text = neighbor.peer.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (neighbor.description.isNotBlank()) {
                                                Text(
                                                    text = neighbor.description,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onDeleteLink(neighbor.linkId) },
                                            enabled = !isSaving,
                                        ) {
                                            Icon(
                                                Icons.Outlined.Close,
                                                contentDescription = stringResource(R.string.memory_delete),
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider()
                    TextButton(onClick = { metadata = !metadata }, contentPadding = PaddingValues(0.dp)) {
                        Text(stringResource(R.string.library_details))
                        Spacer(Modifier.width(8.dp))
                        Icon(if (metadata) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                    }
                    if (metadata) {
                        val indexed = remember(memory, cloudConfig) {
                            MemoryLibraryPolicy.compatible(
                                memory.embedding,
                                memory.embeddingModelKey,
                                memory.embeddingContentHash,
                                cloudConfig,
                                "${memory.title}\n${memory.content}",
                            )
                        }
                        Text(
                            stringResource(
                                if (!cloudConfig.enabled) R.string.library_index_local
                                else if (indexed) R.string.library_index_ready
                                else R.string.library_index_pending
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("${stringResource(R.string.memory_folder)}: ${memory.folderPath.orEmpty().ifBlank { stringResource(R.string.library_folder_root) }}", style = MaterialTheme.typography.bodySmall)
                                Text("${stringResource(R.string.memory_source)}: ${memory.source}", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "${stringResource(R.string.memory_uuid)}: ${memory.uuid}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.clickable { copyToClipboard("UUID", memory.uuid) },
                                )
                                Text("${stringResource(R.string.memory_created_at)}: ${dateFormat.format(memory.createdAt)}", style = MaterialTheme.typography.bodySmall)
                                Text("${stringResource(R.string.memory_importance)}: ${String.format(locale, "%.2f", memory.importance)}", style = MaterialTheme.typography.bodySmall)
                                Text("${stringResource(R.string.memory_credibility)}: ${String.format(locale, "%.2f", memory.credibility)}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                HorizontalDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = onReinforce, enabled = !isSaving) {
                        Icon(Icons.Outlined.Bolt, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.library_reinforce_action))
                    }
                    Button(onClick = onEdit, enabled = !isSaving) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.memory_edit))
                    }
                }
            }
        }
    }
    if (confirmDelete) KiyoriAlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.memory_delete)) },
        text = { Text(stringResource(R.string.library_delete_confirm)) },
        confirmButton = {
            TextButton(onClick = { confirmDelete = false; onDelete() }, enabled = !isSaving) {
                Text(stringResource(R.string.memory_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.memory_cancel)) }
        },
    )
}

@Composable
private fun CognitiveStatChip(label: String, highlighted: Boolean = false) {
    Surface(
        shape = KiyoriUiShapes.small,
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EdgeInfoDialog(
    edge: MemoryGraphEdge,
    graph: com.kiyori.feature.knowledge.screens.graph.model.Graph,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val sourceNode = graph.nodes.find { it.id == edge.sourceId }
    val targetNode = graph.nodes.find { it.id == edge.targetId }
    val description = edge.metadata["description"].orEmpty()

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.memory_link_details)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // 端点不在当前图谱里说明范围变了，不是“未分类”；文案必须说明真实原因。
                Text("${stringResource(R.string.memory_from)}: ${sourceNode?.label ?: stringResource(R.string.library_link_node_missing)}")
                Text("${stringResource(R.string.memory_to)}: ${targetNode?.label ?: stringResource(R.string.library_link_node_missing)}")
                HorizontalDivider()
                Text("${stringResource(R.string.memory_type)}: ${edge.label}")
                Text("${stringResource(R.string.memory_weight)}: ${String.format(Locale.US, "%.2f", edge.weight)}")
                if (description.isNotBlank()) {
                    Text("${stringResource(R.string.memory_description)}: $description")
                }
            }
        },
        confirmButton = {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.Center
            ) {
                Button(onClick = onEdit, shape = KiyoriUiShapes.control) { Text(stringResource(R.string.memory_edit)) }
                Button(
                    onClick = onDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = KiyoriUiShapes.control,
                ) { Text(stringResource(R.string.memory_delete)) }
                OutlinedButton(onClick = onDismiss, shape = KiyoriUiShapes.control) { Text(stringResource(R.string.memory_close)) }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditEdgeDialog(
    edge: MemoryGraphEdge,
    onDismiss: () -> Unit,
    onSave: (type: String, weight: Float, description: String) -> Unit
) {
    var type by remember(edge.id) { mutableStateOf(edge.label ?: "related") }
    var weight by remember(edge.id) { mutableFloatStateOf(edge.weight.coerceIn(0f, 1f)) }
    var description by remember(edge.id) { mutableStateOf(edge.metadata["description"].orEmpty()) }

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.memory_edit_link)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MemoryCognitivePolicy.standardLinkTypes.forEach { preset ->
                        FilterChip(selected = type == preset, onClick = { type = preset }, label = { Text(preset) })
                    }
                }
                KiyoriCompactTextField(
                    value = type,
                    onValueChange = { type = it },
                    label = { Text(stringResource(R.string.memory_type)) },
                    shape = KiyoriUiShapes.field,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.memory_weight), style = MaterialTheme.typography.labelLarge)
                    Text(String.format(Locale.US, "%.2f", weight), color = MaterialTheme.colorScheme.primary)
                }
                Slider(value = weight, onValueChange = { weight = it }, valueRange = 0f..1f)
                KiyoriCompactTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.memory_description)) },
                    shape = KiyoriUiShapes.field,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(type.trim().ifBlank { "related" }, weight, description.trim()) },
                shape = KiyoriUiShapes.control,
            ) { Text(stringResource(R.string.memory_save)) }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss, shape = KiyoriUiShapes.control) { Text(stringResource(R.string.memory_cancel)) } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkMemoryDialog(
    sourceNodeLabel: String,
    targetNodeLabel: String,
    onDismiss: () -> Unit,
    onLink: (type: String, weight: Float, description: String) -> Unit
) {
    var type by remember { mutableStateOf("related") }
    var weight by remember { mutableFloatStateOf(0.8f) }
    var description by remember { mutableStateOf("") }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.memory_link_nodes, sourceNodeLabel, targetNodeLabel)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MemoryCognitivePolicy.standardLinkTypes.forEach { preset ->
                        FilterChip(selected = type == preset, onClick = { type = preset }, label = { Text(preset) })
                    }
                }
                KiyoriCompactTextField(
                    value = type,
                    onValueChange = { type = it },
                    label = { Text(stringResource(R.string.memory_type)) },
                    shape = KiyoriUiShapes.field,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.memory_weight), style = MaterialTheme.typography.labelLarge)
                    Text(String.format(Locale.US, "%.2f", weight), color = MaterialTheme.colorScheme.primary)
                }
                Slider(value = weight, onValueChange = { weight = it }, valueRange = 0f..1f)
                KiyoriCompactTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.memory_description)) },
                    shape = KiyoriUiShapes.field,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onLink(type.trim().ifBlank { "related" }, weight, description.trim()) },
                shape = KiyoriUiShapes.control,
            ) { Text(stringResource(R.string.memory_create_link)) }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss, shape = KiyoriUiShapes.control) { Text(stringResource(R.string.memory_cancel)) } }
    )
}

@Composable
fun BatchDeleteConfirmDialog(
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.confirm_delete)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.memory_delete_confirmation, selectedCount),
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = stringResource(R.string.memory_delete_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                ),
                shape = KiyoriUiShapes.control,
            ) {
                Text(stringResource(R.string.confirm_delete))
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss, shape = KiyoriUiShapes.control) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
