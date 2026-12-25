package com.kiyori.feature.knowledge.screens.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.CloudEmbeddingConfig
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.kiyori.capability.ai.memory.MemoryGraphEdge
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriConfirmDialog
import java.util.Locale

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
    supersedesMemory: Memory? = null,
    supersededByMemory: Memory? = null,
    decayHalfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS,
    onTogglePin: () -> Unit = {},
    onToggleAiEnabled: () -> Unit = {},
    onReinforce: () -> Unit = {},
    onAddLink: () -> Unit = {},
    onMoveFolder: () -> Unit = {},
    onOpenNeighbor: (Memory) -> Unit = {},
    onDeleteLink: (Long) -> Unit = {},
    onCopiedFeedback: (String) -> Unit = {},
) {
    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isSaving,
            dismissOnClickOutside = !isSaving,
        ),
    ) {
        Surface(
            Modifier
                .padding(16.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.92f),
            shape = KiyoriUiShapes.dialog,
            color = kiyoriSurfaceColors().popup,
        ) {
            com.kiyori.feature.knowledge.screens.MemoryDetailInspectorContent(
                memory = memory,
                isSaving = isSaving,
                error = error,
                cloudConfig = cloudConfig,
                neighbors = neighbors,
                supersedesMemory = supersedesMemory,
                supersededByMemory = supersededByMemory,
                decayHalfLifeDays = decayHalfLifeDays,
                showCloseButton = true,
                onDismiss = onDismiss,
                onEdit = onEdit,
                onDelete = onDelete,
                onArchive = onArchive,
                onTogglePin = onTogglePin,
                onToggleAiEnabled = onToggleAiEnabled,
                onReinforce = onReinforce,
                onAddLink = onAddLink,
                onMoveFolder = onMoveFolder,
                onOpenNeighbor = onOpenNeighbor,
                onDeleteLink = onDeleteLink,
                onCopiedFeedback = onCopiedFeedback,
            )
        }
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
                        com.kiyori.ui.components.KiyoriCapsuleChip(label = preset, selected = type == preset, onClick = { type = preset }, compact = true)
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
                com.kiyori.ui.components.KiyoriSlider(value = weight, onValueChange = { weight = it }, valueRange = 0f..1f)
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
                        com.kiyori.ui.components.KiyoriCapsuleChip(label = preset, selected = type == preset, onClick = { type = preset }, compact = true)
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
                com.kiyori.ui.components.KiyoriSlider(value = weight, onValueChange = { weight = it }, valueRange = 0f..1f)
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
    KiyoriConfirmDialog(
        title = stringResource(R.string.confirm_delete),
        message = stringResource(R.string.memory_delete_confirmation, selectedCount),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        confirmText = stringResource(R.string.confirm_delete),
        dismissText = stringResource(R.string.cancel),
        destructive = true,
        extraContent = {
            Text(
                text = stringResource(R.string.memory_delete_warning),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
        }
    )
}
