package com.kiyori.feature.knowledge.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.ui.features.memory.screens.FolderCreateDialog
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.knowledge.viewmodel.MemoryFolderBrowsePolicy
import com.kiyori.feature.knowledge.viewmodel.MemoryUiState
import com.kiyori.feature.knowledge.viewmodel.MemoryViewModel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.rememberDelayedLoading
import java.text.DateFormat
import kotlin.math.roundToInt

@Composable
internal fun memoryCategoryLabel(category: String): String = stringResource(when (category) {
    "preference" -> R.string.library_category_preference
    "fact" -> R.string.library_category_fact
    "decision" -> R.string.library_category_decision
    "experience" -> R.string.library_category_experience
    "event" -> R.string.library_category_event
    else -> R.string.library_category_other
})

@Composable
internal fun memorySourceLabel(source: String): String = when {
    source.startsWith("chat:") -> stringResource(R.string.library_source_chat)
    source == "user_input" -> stringResource(R.string.library_source_manual)
    source == "document_import" -> stringResource(R.string.library_source_document)
    source.isBlank() -> stringResource(R.string.library_source_unknown)
    else -> source
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoryLibraryContent(
    state: MemoryUiState,
    viewModel: MemoryViewModel,
    spaceName: String,
    onFolders: () -> Unit,
    onImport: () -> Unit,
    isImporting: Boolean = false
) {
    var showFilters by remember(viewModel) { mutableStateOf(false) }
    var addMenu by remember(viewModel) { mutableStateOf(false) }
    var showCreateFolder by remember(viewModel) { mutableStateOf(false) }
    var confirmBatchListDelete by remember(viewModel) { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val isCurrentScreen = LocalIsCurrentScreen.current
    LaunchedEffect(isCurrentScreen) {
        if (!isCurrentScreen) {
            showFilters = false
            addMenu = false
            showCreateFolder = false
            confirmBatchListDelete = false
        }
    }
    val setTopBarActions = LocalTopBarActions.current
    val latestState = rememberUpdatedState(state)
    val latestImporting = rememberUpdatedState(isImporting)
    // 壳按 screenKey 保存动作。闭包读取最新状态，空间切换重新绑定 ViewModel，避免旧空间响应点击。
    LaunchedEffect(isCurrentScreen, viewModel) {
        if (isCurrentScreen) setTopBarActions {
            MemoryTopBarActions(
                state = latestState.value,
                isImporting = latestImporting.value,
                onGraph = { keyboard?.hide(); viewModel.setGraphVisible(!latestState.value.showGraph) },
                onFilter = { keyboard?.hide(); showFilters = true },
                onSettings = { keyboard?.hide(); viewModel.showSearchSettingsDialog(true) },
                onRefresh = { keyboard?.hide(); viewModel.refresh() },
            )
        }
    }
    val showLoading = rememberDelayedLoading(state.isLoading)
    val knowledge = state.libraryKind == MemoryLibraryPolicy.KNOWLEDGE
    val diary = state.libraryKind == MemoryLibraryPolicy.DIARY
    val pendingQuery = state.searchQuery.trim() != state.appliedSearchQuery
    val filterCount = listOf(
        state.showArchived,
        state.pinnedOnlyFilter,
        state.categoryFilter != null,
        state.tagFilter != null,
        state.diaryStatusFilter != null,
    ).count { it }
    val filtered = state.appliedSearchQuery.isNotBlank() || filterCount > 0
    val onlyArchive = state.showArchived && filterCount == 1 && state.appliedSearchQuery.isBlank() && state.selectedFolderPath.isBlank()
    val busy = isImporting || state.isSaving
    val search = { keyboard?.hide(); viewModel.searchMemories() }
    val create = { viewModel.startEditing(null) }
    val primaryLabel = stringResource(when {
        knowledge -> R.string.library_import
        diary -> R.string.library_new_diary
        else -> R.string.library_new_memory
    })
    val browsingSearch = state.appliedSearchQuery.isNotBlank() || filterCount > 0

    // Back 优先退出列表多选，其次退目录层级，层级耗尽才交还给壳。
    BackHandler(enabled = isCurrentScreen && state.isListSelectionMode && !busy) {
        viewModel.toggleListSelectionMode(false)
    }
    BackHandler(enabled = isCurrentScreen && !state.isListSelectionMode && !state.showGraph && state.selectedFolderPath.isNotBlank() && !busy) {
        viewModel.selectFolder(MemoryFolderBrowsePolicy.parentOf(state.selectedFolderPath))
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 顶部：空间入口与「记忆 / 日记 / 知识」三段控件
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    onClick = onFolders,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    KiyoriFolderIcon(Icons.Outlined.FolderOpen, null, Modifier.size(20.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.Start) {
                        Text(
                            stringResource(R.string.library_space),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(spaceName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                }
                SingleChoiceSegmentedButtonRow(Modifier.weight(1.6f)) {
                    MemoryLibraryPolicy.kinds.forEachIndexed { index, kind ->
                        SegmentedButton(
                            selected = state.libraryKind == kind,
                            onClick = { viewModel.setLibraryKind(kind) },
                            shape = SegmentedButtonDefaults.itemShape(index, MemoryLibraryPolicy.kinds.size),
                            enabled = !busy,
                            icon = {},
                        ) {
                            Text(
                                stringResource(when (kind) {
                                    MemoryLibraryPolicy.KNOWLEDGE -> R.string.library_knowledge
                                    MemoryLibraryPolicy.DIARY -> R.string.library_diaries
                                    else -> R.string.library_memories
                                }),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 列表多选治理栏 vs 搜索栏
            if (state.isListSelectionMode && !state.showGraph) {
                BatchSelectionToolbar(
                    selectedCount = state.selectedMemoryIds.size,
                    canMerge = state.selectedMemoryIds.size >= 2 && state.libraryKind == MemoryLibraryPolicy.MEMORY,
                    showArchived = state.showArchived,
                    enabled = !busy,
                    onCancel = { viewModel.toggleListSelectionMode(false) },
                    onSelectAll = {
                        val visibleIds = if (browsingSearch) state.memories.map { it.id }
                        else MemoryFolderBrowsePolicy.directEntries(state.memories, state.selectedFolderPath).map { it.id }
                        viewModel.selectAllVisibleMemories(visibleIds)
                    },
                    onPin = { viewModel.batchPinSelected(true) },
                    onMove = { viewModel.openMoveDialog(state.selectedMemoryIds.toList()) },
                    onMerge = {
                        val picked = state.memories.filter { it.id in state.selectedMemoryIds }
                        viewModel.openMergeDialog(picked)
                    },
                    onArchive = { viewModel.batchArchiveSelected(!state.showArchived) },
                    onDelete = { confirmBatchListDelete = true },
                )
            } else {
                KiyoriSearchField(
                    value = state.searchQuery,
                    onValueChange = viewModel::onSearchQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    placeholder = {
                        Text(
                            stringResource(when {
                                knowledge -> R.string.library_search_in_knowledge
                                diary -> R.string.library_search_in_diaries
                                else -> R.string.library_search_in_memories
                            }),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyMedium,
                    singleLine = true,
                    leadingIcon = { IconButton(onClick = search) { Icon(Icons.Outlined.Search, stringResource(R.string.library_search_action)) } },
                    trailingIcon = {
                        if (state.searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onSearchQueryChange(""); viewModel.searchMemories() }) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.library_clear_search))
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                )

                // 认知状态遥测与快速筛选条（健康度/治理洞察 + 核心置顶快捷切换 + 生效筛选条件）
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item(key = "insights-pill") {
                        val alerts = state.insights.governanceAlertCount
                        AssistChip(
                            onClick = { keyboard?.hide(); viewModel.openInsightsSheet(true) },
                            enabled = !busy,
                            leadingIcon = {
                                Icon(
                                    imageVector = if (alerts > 0) Icons.Outlined.WarningAmber else Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = if (alerts > 0) {
                                        "${stringResource(R.string.library_insights_health, state.insights.healthScore)} · ${stringResource(R.string.library_insights_alerts, alerts)}"
                                    } else {
                                        stringResource(R.string.library_insights_health, state.insights.healthScore)
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                            colors = if (alerts > 0) {
                                AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                                    labelColor = MaterialTheme.colorScheme.onErrorContainer,
                                    leadingIconContentColor = MaterialTheme.colorScheme.error,
                                )
                            } else {
                                AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                )
                            },
                        )
                    }
                    item(key = "pinned-quick-filter") {
                        val pinCount = state.insights.pinnedMemories.size
                        FilterChip(
                            selected = state.pinnedOnlyFilter,
                            onClick = { viewModel.setPinnedOnlyFilter(!state.pinnedOnlyFilter) },
                            enabled = !busy,
                            leadingIcon = {
                                Icon(
                                    imageVector = if (state.pinnedOnlyFilter) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = if (pinCount > 0) "${stringResource(R.string.library_pinned_core)} ($pinCount)"
                                    else stringResource(R.string.library_pinned_core),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            },
                        )
                    }
                    if (state.showArchived) {
                        item(key = "filter-archived") {
                            ActiveFilter(stringResource(R.string.library_archived)) { viewModel.setArchivedFilter(false) }
                        }
                    }
                    state.categoryFilter?.let { category ->
                        item(key = "filter-category") {
                            ActiveFilter(memoryCategoryLabel(category)) { viewModel.setCategoryFilter(null) }
                        }
                    }
                    state.tagFilter?.let { tag ->
                        item(key = "filter-tag") {
                            ActiveFilter("# $tag") { viewModel.setTagFilter(null) }
                        }
                    }
                    state.diaryStatusFilter?.let { status ->
                        item(key = "filter-diary") {
                            ActiveFilter(diaryStatusLabel(status)) { viewModel.setDiaryStatusFilter(null) }
                        }
                    }
                }
            }

            if (!state.showGraph) MemoryFolderBreadcrumb(state.selectedFolderPath, enabled = !busy) { viewModel.selectFolder(it) }

            if (!isImporting && state.canRetryImport) {
                Text(
                    state.importFailures.joinToString("\n"),
                    Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 3,
                )
                TextButton(onClick = viewModel::retryImport) { Text(stringResource(R.string.library_import_retry_failed)) }
            }

            when {
                isImporting -> LibraryEmptyState(R.string.library_importing, message = state.importProgress, kind = MemoryLibraryPolicy.KNOWLEDGE) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                    TextButton(onClick = viewModel::cancelImport) { Text(stringResource(R.string.cancel_action)) }
                }
                pendingQuery -> LibraryEmptyState(R.string.library_search_ready, R.string.library_search_ready_hint, search = true) {
                    Button(onClick = search) { Text(stringResource(R.string.library_search_action)) }
                }
                state.error != null -> LibraryEmptyState(R.string.library_load_error, message = state.error, error = true) {
                    Button(onClick = search, enabled = !state.isLoading) { Text(stringResource(R.string.library_retry)) }
                }
                state.isLoading && (state.memories.isEmpty() || state.showGraph) -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (showLoading) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                }
                state.memories.isEmpty() && (state.showGraph || browsingSearch || state.folderPaths.isEmpty()) -> LibraryEmptyState(
                    when {
                        onlyArchive -> R.string.library_archive_empty
                        filtered -> R.string.library_no_results
                        knowledge -> R.string.library_knowledge_empty
                        diary -> R.string.library_diary_empty
                        else -> R.string.library_empty
                    },
                    when {
                        onlyArchive -> R.string.library_archive_hint
                        filtered -> R.string.library_filter_hint
                        knowledge -> R.string.library_knowledge_hint
                        diary -> R.string.library_diary_hint
                        else -> R.string.library_memory_hint
                    },
                    kind = state.libraryKind
                ) {
                    if (filtered) OutlinedButton(onClick = viewModel::resetFilters) { Text(stringResource(R.string.library_reset_filters)) }
                    else {
                        Button(onClick = if (knowledge) onImport else create, enabled = !busy) {
                            Icon(if (knowledge) Icons.Outlined.UploadFile else Icons.Outlined.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(primaryLabel)
                        }
                        if (knowledge) TextButton(onClick = create, enabled = !busy) { Text(stringResource(R.string.library_new_note)) }
                    }
                }
                state.showGraph -> {
                    GraphModeHeaderBanner(state = state)
                    GraphVisualizer(
                        graph = state.graph,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        selectedNodeId = state.selectedNodeId,
                        boxSelectedNodeIds = state.boxSelectedNodeIds,
                        isBoxSelectionMode = state.isBoxSelectionMode,
                        linkingNodeIds = state.linkingNodeIds,
                        selectedEdgeId = state.selectedEdge?.id,
                        onNodeClick = viewModel::selectNode,
                        onEdgeClick = viewModel::selectEdge,
                        onNodesSelected = viewModel::addNodesToSelection,
                    )
                }
                else -> {
                    val locale = LocalConfiguration.current.locales[0]
                    val dateFormat = remember(locale) { DateFormat.getDateInstance(DateFormat.MEDIUM, locale) }
                    MemoryFolderList(
                        state = state,
                        viewModel = viewModel,
                        dateFormat = dateFormat,
                        searching = browsingSearch,
                        onCreateFolder = { showCreateFolder = true },
                    )
                }
            }
        }

        if (showLoading && state.memories.isNotEmpty() && !state.showGraph) {
            CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(16.dp).size(24.dp), strokeWidth = 2.dp)
        }

        if ((state.memories.isNotEmpty() || state.folderPaths.isNotEmpty()) && !state.showGraph && !state.isListSelectionMode && !pendingQuery && state.error == null && !busy) {
            Box(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                ExtendedFloatingActionButton(
                    onClick = { addMenu = true },
                    icon = { Icon(Icons.Outlined.Add, null) },
                    text = { Text(stringResource(R.string.library_add)) },
                )
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    if (knowledge) DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_import)) },
                        leadingIcon = { Icon(Icons.Outlined.UploadFile, null) },
                        onClick = { addMenu = false; onImport() },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(stringResource(when {
                                knowledge -> R.string.library_new_note
                                diary -> R.string.library_new_diary
                                else -> R.string.library_new_memory
                            }))
                        },
                        leadingIcon = {
                            Icon(when {
                                knowledge -> Icons.Outlined.EditNote
                                diary -> Icons.AutoMirrored.Outlined.EventNote
                                else -> Icons.Outlined.Add
                            }, null)
                        },
                        onClick = { addMenu = false; create() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.foldernav_new_folder)) },
                        leadingIcon = { KiyoriFolderIcon(Icons.Outlined.CreateNewFolder, null) },
                        onClick = { addMenu = false; showCreateFolder = true },
                    )
                }
            }
        }
    }

    if (showFilters && isCurrentScreen) MemoryFilterSheet(state, viewModel) { showFilters = false }
    if (showCreateFolder && isCurrentScreen) {
        FolderCreateDialog(
            parentPath = state.selectedFolderPath,
            folderPaths = state.folderPaths,
            onDismiss = { showCreateFolder = false },
            onCreate = { path -> viewModel.createFolder(path) },
        )
    }
    if (confirmBatchListDelete && isCurrentScreen) {
        KiyoriAlertDialog(
            onDismissRequest = { confirmBatchListDelete = false },
            title = { Text(stringResource(R.string.confirm_delete)) },
            text = { Text(stringResource(R.string.memory_delete_confirmation, state.selectedMemoryIds.size)) },
            confirmButton = {
                TextButton(
                    onClick = { confirmBatchListDelete = false; viewModel.batchDeleteSelectedMemories() },
                    enabled = !busy,
                ) { Text(stringResource(R.string.confirm_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchListDelete = false }) { Text(stringResource(R.string.memory_cancel)) }
            },
        )
    }
}

@Composable
private fun GraphModeHeaderBanner(state: MemoryUiState) {
    val statusBanner = when {
        state.isLinkingMode && state.linkingNodeIds.isEmpty() -> stringResource(R.string.library_graph_linking_step1)
        state.isLinkingMode -> stringResource(R.string.library_graph_linking_step2)
        state.isBoxSelectionMode -> stringResource(R.string.library_graph_box_hint, state.boxSelectedNodeIds.size)
        else -> null
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = statusBanner ?: stringResource(R.string.library_graph_limit),
            style = MaterialTheme.typography.labelSmall,
            color = if (statusBanner != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Text(
                text = stringResource(R.string.library_graph_stats, state.graph.nodes.size, state.graph.edges.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun BatchSelectionToolbar(
    selectedCount: Int,
    canMerge: Boolean,
    showArchived: Boolean,
    enabled: Boolean,
    onCancel: () -> Unit,
    onSelectAll: () -> Unit,
    onPin: () -> Unit,
    onMove: () -> Unit,
    onMerge: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onCancel, enabled = enabled) {
                Icon(Icons.Outlined.Close, stringResource(R.string.memory_cancel), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text(
                text = stringResource(R.string.library_batch_selected, selectedCount),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onSelectAll, enabled = enabled) {
                Icon(Icons.Outlined.SelectAll, stringResource(R.string.library_batch_select_all), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            IconButton(onClick = onPin, enabled = enabled) {
                Icon(Icons.Outlined.PushPin, stringResource(R.string.library_pin_action), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            IconButton(onClick = onMove, enabled = enabled) {
                Icon(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.library_move_to_folder), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            if (canMerge) {
                IconButton(onClick = onMerge, enabled = enabled) {
                    Icon(Icons.AutoMirrored.Outlined.MergeType, stringResource(R.string.library_batch_merge), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            IconButton(onClick = onArchive, enabled = enabled) {
                Icon(
                    if (showArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                    stringResource(if (showArchived) R.string.library_restore else R.string.library_archive),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            IconButton(onClick = onDelete, enabled = enabled) {
                Icon(Icons.Outlined.Delete, stringResource(R.string.memory_delete), tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun ActiveFilter(label: String, onRemove: () -> Unit) {
    InputChip(
        selected = true,
        onClick = onRemove,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp)) },
        trailingIcon = { Icon(Icons.Outlined.Close, stringResource(R.string.library_remove_filter), Modifier.size(16.dp)) },
    )
}

@Composable
private fun ColumnScope.LibraryEmptyState(
    title: Int, hint: Int? = null, message: String? = null,
    kind: String? = null, search: Boolean = false, error: Boolean = false,
    actions: @Composable ColumnScope.() -> Unit = {}
) {
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer) {
                Icon(
                    when {
                        error -> Icons.Outlined.ErrorOutline
                        search -> Icons.Outlined.Search
                        kind == MemoryLibraryPolicy.KNOWLEDGE -> Icons.AutoMirrored.Outlined.MenuBook
                        kind == MemoryLibraryPolicy.DIARY -> Icons.AutoMirrored.Outlined.EventNote
                        else -> Icons.Outlined.Psychology
                    },
                    null,
                    Modifier.padding(18.dp).size(28.dp),
                    tint = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(
                message ?: hint?.let { stringResource(it) }.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            actions()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MemoryLibraryCard(
    memory: Memory,
    dateFormat: DateFormat,
    showFolder: Boolean = true,
    linkCount: Int = 0,
    decayHalfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onTogglePin: (() -> Unit)? = null,
    onAddLink: (() -> Unit)? = null,
    onMoveFolder: (() -> Unit)? = null,
    onArchive: (() -> Unit)? = null,
) {
    val cog = remember(memory.id, memory.updatedAt.time, memory.lastAccessedAt.time) { MemoryCognitivePolicy.read(memory) }
    val temporalStatus = remember(cog) { cog.temporalStatus() }
    val activation = remember(memory, cog, decayHalfLifeDays) {
        MemoryCognitivePolicy.computeActivation(memory, halfLifeDays = decayHalfLifeDays, snapshot = cog)
    }
    var cardMenu by remember(memory.id) { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.card)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = KiyoriUiShapes.card,
        border = when {
            selected -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            cog.pinned -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
            else -> null
        },
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selectionMode) {
                    Checkbox(checked = selected, onCheckedChange = null)
                }
                if (cog.pinned) {
                    Icon(Icons.Filled.PushPin, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text(
                    memory.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (memory.isDocumentNode) {
                    Icon(Icons.Outlined.Description, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!selectionMode && (onTogglePin != null || onAddLink != null || onMoveFolder != null || onArchive != null)) {
                    Box {
                        IconButton(onClick = { cardMenu = true }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.MoreVert, stringResource(R.string.library_more), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        DropdownMenu(expanded = cardMenu, onDismissRequest = { cardMenu = false }) {
                            onTogglePin?.let {
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (cog.pinned) R.string.library_unpin_action else R.string.library_pin_action)) },
                                    leadingIcon = { Icon(if (cog.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null) },
                                    onClick = { cardMenu = false; it() },
                                )
                            }
                            onAddLink?.let {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.library_links_add)) },
                                    leadingIcon = { Icon(Icons.Outlined.AddLink, null) },
                                    onClick = { cardMenu = false; it() },
                                )
                            }
                            onMoveFolder?.let {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.library_move_to_folder)) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.DriveFileMove, null) },
                                    onClick = { cardMenu = false; it() },
                                )
                            }
                            onArchive?.let {
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (memory.archived) R.string.library_restore else R.string.library_archive)) },
                                    leadingIcon = { Icon(if (memory.archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, null) },
                                    onClick = { cardMenu = false; it() },
                                )
                            }
                        }
                    }
                }
            }

            Text(
                memory.content.take(400),
                modifier = Modifier.padding(end = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            // 语义元信息条：主题徽章 + 时态状态 + 来源/日期 + 图谱关联数 + 激活度
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(
                        text = memoryCategoryLabel(MemoryLibraryPolicy.category(memory)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (temporalStatus == MemoryCognitivePolicy.TEMPORAL_EXPIRED || temporalStatus == MemoryCognitivePolicy.TEMPORAL_SUPERSEDED) {
                    Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.errorContainer) {
                        Row(
                            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(Icons.Outlined.Schedule, null, Modifier.size(11.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                            Text(
                                text = stringResource(
                                    if (temporalStatus == MemoryCognitivePolicy.TEMPORAL_SUPERSEDED) R.string.library_temporal_superseded
                                    else R.string.library_temporal_expired
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
                Text(
                    listOf(memorySourceLabel(memory.source), dateFormat.format(memory.updatedAt)).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (linkCount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Outlined.Hub, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(linkCount.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                Text(
                    text = "${(activation * 100.0).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (activation >= 0.70) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            val tags = memory.tags.map { it.name }.take(4)
            if (tags.isNotEmpty()) {
                Text(
                    tags.joinToString("  ") { "#$it" },
                    modifier = Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showFolder && !memory.folderPath.isNullOrBlank()) {
                Text(
                    memory.folderPath.orEmpty(),
                    modifier = Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
