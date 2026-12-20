package com.kiyori.feature.knowledge.screens.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ImportStrategy
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryLinkPickerSheet(
    sourceMemory: Memory,
    candidateMemories: List<Memory>,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onConfirmLink: (targetUuid: String, linkType: String, weight: Float, description: String) -> Unit,
) {
    var query by rememberSaveable(sourceMemory.id) { mutableStateOf("") }
    var selectedTargetUuid by rememberSaveable(sourceMemory.id) { mutableStateOf<String?>(null) }
    var linkType by rememberSaveable(sourceMemory.id) { mutableStateOf("related") }
    var weight by rememberSaveable(sourceMemory.id) { mutableFloatStateOf(0.8f) }
    var description by rememberSaveable(sourceMemory.id) { mutableStateOf("") }

    val filtered = remember(candidateMemories, query, sourceMemory.id) {
        candidateMemories
            .filter { it.id != sourceMemory.id }
            .filter { mem ->
                query.isBlank() ||
                    mem.title.contains(query, ignoreCase = true) ||
                    mem.tags.any { it.name.contains(query, ignoreCase = true) }
            }
            .take(50)
    }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !isSaving }) { dismiss ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.library_links_add),
            onClose = dismiss,
            scrollableContent = false,
            footer = {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = dismiss, enabled = !isSaving) {
                        Text(stringResource(R.string.memory_cancel))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !isSaving && selectedTargetUuid != null,
                        onClick = {
                            val targetUuid = selectedTargetUuid ?: return@Button
                            onConfirmLink(targetUuid, linkType, weight, description.trim())
                        },
                    ) {
                        Icon(Icons.Outlined.Link, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.memory_create_link))
                    }
                }
            },
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Text(
                        text = "${stringResource(R.string.memory_from)}: ${sourceMemory.title}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                item {
                    Text(stringResource(R.string.memory_type), style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MemoryCognitivePolicy.standardLinkTypes.forEach { preset ->
                            FilterChip(
                                selected = linkType == preset,
                                onClick = { linkType = preset },
                                enabled = !isSaving,
                                label = { Text(preset) },
                            )
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.memory_weight), style = MaterialTheme.typography.labelLarge)
                        Text(
                            String.format(Locale.US, "%.2f", weight),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(value = weight, onValueChange = { weight = it }, valueRange = 0.1f..1f, enabled = !isSaving)
                    KiyoriCompactTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text(stringResource(R.string.memory_description)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !isSaving,
                        shape = KiyoriUiShapes.field,
                    )
                }
                item {
                    HorizontalDivider()
                    Text(
                        text = stringResource(R.string.library_links_pick_target),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    KiyoriSearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = stringResource(R.string.library_links_search_target),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.library_no_results),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { candidate ->
                        val selected = selectedTargetUuid == candidate.uuid
                        Card(
                            onClick = { selectedTargetUuid = candidate.uuid },
                            shape = KiyoriUiShapes.control,
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(candidate.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        candidate.folderPath.orEmpty().ifBlank { stringResource(R.string.library_folder_root) },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (selected) {
                                    Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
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
internal fun MemoryMoveFolderSheet(
    itemCount: Int,
    folderPaths: List<String>,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onConfirmMove: (targetFolderPath: String) -> Unit,
) {
    var selectedPath by rememberSaveable { mutableStateOf("") }
    var customPath by rememberSaveable { mutableStateOf("") }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !isSaving }) { dismiss ->
        KiyoriDrawerScaffold(
            title = "${stringResource(R.string.library_move_to_folder)} ($itemCount)",
            onClose = dismiss,
            scrollableContent = false,
            footer = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = dismiss, enabled = !isSaving) {
                        Text(stringResource(R.string.memory_cancel))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !isSaving,
                        onClick = {
                            val target = customPath.trim().ifBlank { selectedPath }
                            onConfirmMove(target)
                        },
                    ) {
                        Text(stringResource(R.string.confirm))
                    }
                }
            },
        ) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    KiyoriCompactTextField(
                        value = customPath,
                        onValueChange = { customPath = it },
                        label = { Text(stringResource(R.string.memory_folder_path_label)) },
                        placeholder = { Text(stringResource(R.string.library_folder_root)) },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.field,
                    )
                }
                item {
                    MoveTargetRow(
                        label = stringResource(R.string.library_folder_root),
                        isRoot = true,
                        selected = customPath.isBlank() && selectedPath.isEmpty(),
                        onClick = { customPath = ""; selectedPath = "" },
                    )
                }
                items(folderPaths, key = { it }) { path ->
                    MoveTargetRow(
                        label = path,
                        isRoot = false,
                        selected = customPath.isBlank() && selectedPath == path,
                        onClick = { customPath = ""; selectedPath = path },
                    )
                }
            }
        }
    }
}

@Composable
private fun MoveTargetRow(
    label: String,
    isRoot: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        if (isRoot) {
            Icon(Icons.Outlined.Home, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            KiyoriFolderIcon(Icons.Outlined.Folder, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun MemoryMergeSheet(
    sources: List<Memory>,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onConfirmMerge: (sourceUuids: List<String>, newTitle: String, newContent: String, newTags: List<String>, folderPath: String) -> Unit,
) {
    val defaultTitle = remember(sources) { sources.firstOrNull()?.title.orEmpty() }
    val defaultContent = remember(sources) {
        sources.joinToString("\n\n---\n\n") { item ->
            "【${item.title}】\n${item.content}"
        }
    }
    val defaultFolder = remember(sources) { sources.firstOrNull()?.folderPath.orEmpty() }
    val defaultTags = remember(sources) {
        sources.flatMap { m -> runCatching { m.tags.map { it.name } }.getOrDefault(emptyList()) }.distinct()
    }

    var title by rememberSaveable(defaultTitle) { mutableStateOf(defaultTitle) }
    var content by rememberSaveable(defaultContent) { mutableStateOf(defaultContent) }
    var folderPath by rememberSaveable(defaultFolder) { mutableStateOf(defaultFolder) }

    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, confirmDismiss = { !isSaving }) { dismiss ->
        KiyoriDrawerScaffold(
            title = stringResource(R.string.library_merge_title, sources.size),
            onClose = dismiss,
            footer = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = dismiss, enabled = !isSaving) {
                        Text(stringResource(R.string.memory_cancel))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !isSaving && title.isNotBlank() && content.isNotBlank(),
                        onClick = {
                            onConfirmMerge(
                                sources.map { it.uuid },
                                title.trim(),
                                content.trim(),
                                defaultTags,
                                folderPath.trim(),
                            )
                        },
                    ) {
                        Text(stringResource(if (isSaving) R.string.library_saving else R.string.library_merge_confirm))
                    }
                }
            },
        ) {
            Text(
                text = stringResource(R.string.library_merge_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            KiyoriCompactTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.memory_title)) },
                singleLine = true,
                enabled = !isSaving,
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.field,
            )
            KiyoriCompactTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text(stringResource(R.string.memory_content)) },
                enabled = !isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 340.dp),
                shape = KiyoriUiShapes.field,
            )
            KiyoriCompactTextField(
                value = folderPath,
                onValueChange = { folderPath = it },
                label = { Text(stringResource(R.string.memory_folder_label2)) },
                placeholder = { Text(stringResource(R.string.library_folder_root)) },
                singleLine = true,
                enabled = !isSaving,
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.field,
            )
        }
    }
}

@Composable
internal fun MemoryImportStrategyDialog(
    preview: com.kiyori.data.repository.MemoryRepository.MemoryImportPreview? = null,
    onDismiss: () -> Unit,
    onSelect: (ImportStrategy) -> Unit,
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_import_strategy_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (preview != null) {
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.library_import_preview_summary,
                                preview.version,
                                preview.totalMemories,
                                preview.newUuidCount,
                                preview.existingUuidCount,
                                preview.documentCount,
                                preview.totalLinks,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        ImportStrategy.SKIP to R.string.library_import_strategy_skip,
                        ImportStrategy.UPDATE to R.string.library_import_strategy_update,
                        ImportStrategy.CREATE_NEW to R.string.library_import_strategy_create_new,
                    ).forEach { (strategy, labelRes) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(strategy) }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(labelRes), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.memory_cancel))
            }
        },
    )
}
