package com.kiyori.feature.knowledge.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.MemorySearchPreset
import com.ai.assistance.operit.data.model.memoryExcerpt
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemorySearchSort
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.knowledge.viewmodel.MemoryFolderBrowsePolicy
import com.kiyori.feature.knowledge.viewmodel.MemoryUiState
import com.kiyori.feature.knowledge.viewmodel.MemoryViewModel
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriStateMessage
import java.text.DateFormat

/**
 * 逐级浏览：面包屑固定在内容上方，返回上级与进入子目录使用同一份目录事实。
 * 搜索或筛选生效时改为整棵子树的平铺结果，与文件管理器的“在当前位置搜索”一致。
 */
@Composable
internal fun MemoryFolderBreadcrumb(
    currentPath: String,
    enabled: Boolean,
    onNavigate: (String) -> Unit,
) {
    val crumbs = remember(currentPath) { MemoryFolderBrowsePolicy.breadcrumb(currentPath) }
    val parent = remember(currentPath) { MemoryFolderBrowsePolicy.parentOf(currentPath) }
    val atRoot = crumbs.isEmpty()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onNavigate(parent) }, enabled = enabled && !atRoot) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.library_folder_up), Modifier.size(20.dp))
        }
        LazyRow(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "crumb-root", contentType = "crumb") {
                CrumbChip(stringResource(R.string.library_folder_root), atRoot, enabled) { onNavigate("") }
            }
            items(crumbs, key = { it.path }, contentType = { "crumb" }) { crumb ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        null,
                        Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CrumbChip(crumb.name, crumb.path == currentPath, enabled) { onNavigate(crumb.path) }
                }
            }
        }
    }
}

@Composable
private fun CrumbChip(label: String, current: Boolean, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        enabled = enabled && !current,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        colors = ButtonDefaults.textButtonColors(
            contentColor = MaterialTheme.colorScheme.primary,
            disabledContentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Text(
            label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.widthIn(max = 160.dp),
        )
    }
}

internal fun MemorySearchPreset.labelResource(): Int = when (this) {
    MemorySearchPreset.EVERYDAY -> R.string.memory_preset_everyday
    MemorySearchPreset.PRECISE -> R.string.memory_preset_precise
    MemorySearchPreset.CONTINUITY -> R.string.memory_preset_continuity
    MemorySearchPreset.SEMANTIC -> R.string.memory_preset_semantic
}

@Composable
internal fun ColumnScope.MemoryFolderList(
    state: MemoryUiState,
    viewModel: MemoryViewModel,
    dateFormat: DateFormat,
    searching: Boolean,
    activeDetailId: Long? = null,
    onCreateFolder: () -> Unit,
) {
    val childFolders = remember(state.folderPaths, state.selectedFolderPath) {
        MemoryFolderBrowsePolicy.childFolders(state.folderPaths, state.selectedFolderPath)
    }
    val entries = remember(state.memories, state.selectedFolderPath, searching) {
        if (searching) state.memories else MemoryFolderBrowsePolicy.directEntries(state.memories, state.selectedFolderPath)
    }
    val folders = if (searching) emptyList() else childFolders
    val isAllView = state.libraryKind == MemoryLibraryPolicy.ALL
    val isDiaryView = state.libraryKind == MemoryLibraryPolicy.DIARY
    val diaryGroups = isDiaryView && !searching && !state.sortByTitle

    // 全部视图（非搜索、非归档、位于根目录）顶部最多预展 2 条置顶核心锚点，主列表自动去重避免重复呈现。
    val showPinnedSection = isAllView && !searching && !state.showArchived && state.selectedFolderPath.isBlank()
    val allPinnedEntries = remember(entries, showPinnedSection, state.cardCognition) {
        if (showPinnedSection) entries.filter { state.cardCognition.getValue(it.id).pinned } else emptyList()
    }
    val previewPinned = remember(allPinnedEntries) { allPinnedEntries.take(2) }
    val previewPinnedIds = remember(previewPinned) { previewPinned.map { it.id }.toSet() }
    val mainEntries = remember(entries, previewPinnedIds) {
        if (previewPinnedIds.isEmpty()) entries else entries.filterNot { it.id in previewPinnedIds }
    }

    val dayGroups = remember(diaryGroups, mainEntries, state.diaryPreviews) {
        if (!diaryGroups) emptyList()
        else mainEntries.filter { it.id in state.diaryPreviews }
            .groupBy { state.diaryPreviews.getValue(it.id).firstDay }
            .toList().sortedByDescending { it.first }
    }

    // 范围切换回到结果起点，单纯刷新数据保持阅读位置。
    key(
        state.libraryKind,
        state.appliedSearchQuery,
        state.selectedFolderPath,
        state.showArchived,
        state.pinnedOnlyFilter,
        state.aiDisabledOnlyFilter,
        state.categoryFilter,
        state.tagFilter,
        state.diaryStatusFilter,
        state.sortByTitle,
        state.sortMode,
    ) {
        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "list-summary-header", contentType = "summary") {
                val effectiveSort = if (state.sortByTitle) MemorySearchSort.TITLE else state.sortMode
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = if (searching || folders.isEmpty()) stringResource(R.string.library_count, entries.size)
                        else stringResource(R.string.library_folder_count, folders.size, entries.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(
                            when (effectiveSort) {
                                MemorySearchSort.TITLE -> R.string.library_sort_title
                                MemorySearchSort.IMPORTANCE -> R.string.library_sort_importance
                                MemorySearchSort.ACTIVATION -> R.string.library_sort_activation
                                MemorySearchSort.RECENT -> R.string.library_sort_recent
                                MemorySearchSort.RELEVANCE ->
                                    if (state.appliedSearchQuery.isNotBlank()) R.string.library_sort_relevance
                                    else R.string.library_sort_recent
                            }
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (searching && state.appliedSearchQuery.isNotBlank()) {
                item(key = "search-policy", contentType = "policy") {
                    TextButton(onClick = { viewModel.showSearchSettingsDialog(true) }) {
                        Text(stringResource(R.string.memory_preset_title))
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp))
                        Text(stringResource(MemorySearchPreset.matching(state.searchConfig)?.labelResource()
                            ?: R.string.memory_preset_custom), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (previewPinned.isNotEmpty()) {
                item(key = "pinned-section-header", contentType = "section-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Filled.PushPin, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = stringResource(R.string.library_pinned_section),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (allPinnedEntries.size > 2) {
                            TextButton(
                                onClick = { viewModel.setPinnedOnlyFilter(true) },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.library_pinned_view_all, allPinnedEntries.size),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }
                }
                items(previewPinned, key = { "pin-preview:${it.id}" }, contentType = { "card" }) { memory ->
                    val linkCount = state.linkCountByMemoryId[memory.id] ?: 0
                    val isSelected = memory.id in state.selectedMemoryIds
                    val isDetailActive = !state.isListSelectionMode && activeDetailId == memory.id
                    MemoryLibraryCard(
                        memory = memory,
                        cog = state.cardCognition.getValue(memory.id),
                        previewText = (state.diaryPreviews[memory.id]?.text ?: memory.content).memoryExcerpt(260),
                        dateFormat = dateFormat,
                        showFolder = false,
                        showKindBadge = true,
                        linkCount = linkCount,
                        decayHalfLifeDays = state.searchConfig.decayHalfLifeDays,
                        selectionMode = state.isListSelectionMode,
                        selected = isSelected,
                        highlighted = isDetailActive,
                        onClick = {
                            if (state.isListSelectionMode) viewModel.toggleSelectMemoryId(memory.id)
                            else viewModel.selectMemory(memory)
                        },
                        onLongClick = { viewModel.toggleSelectMemoryId(memory.id) },
                        onTogglePin = { viewModel.togglePinMemory(memory) },
                        onToggleAiEnabled = { viewModel.toggleAiEnabled(memory) },
                        onAddLink = { viewModel.openLinkPicker(memory) },
                        onMoveFolder = { viewModel.openMoveDialog(listOf(memory.id)) },
                        onArchive = { viewModel.archiveMemory(memory) },
                    )
                }
                if (folders.isNotEmpty() || mainEntries.isNotEmpty()) {
                    item(key = "main-section-header", contentType = "section-header") {
                        Text(
                            text = stringResource(R.string.library_recent_section),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }

            items(folders, key = { "folder:$it" }, contentType = { "folder" }) { path ->
                FolderRow(
                    path = path,
                    count = state.childFolderCounts[path] ?: 0,
                    onOpen = { viewModel.selectFolder(path) },
                )
            }

            // 日记按开篇日期分组：一天可以写多篇，日期抬头才是找回某次工作的入口。
            if (diaryGroups) {
                diaryDayGroups(
                    groups = dayGroups,
                    diaries = state.diaryPreviews,
                    cognition = state.cardCognition,
                    dateFormat = dateFormat,
                    linkCounts = state.linkCountByMemoryId,
                    selectionMode = state.isListSelectionMode,
                    selectedIds = state.selectedMemoryIds,
                    onToggleSelect = viewModel::toggleSelectMemoryId,
                    onOpen = viewModel::selectMemory,
                )
            } else {
                items(mainEntries, key = { it.id }, contentType = { MemoryLibraryPolicy.kind(it) }) { memory ->
                    val linkCount = state.linkCountByMemoryId[memory.id] ?: 0
                    val isSelected = memory.id in state.selectedMemoryIds
                    val isDetailActive = !state.isListSelectionMode && activeDetailId == memory.id
                    val entryKind = MemoryLibraryPolicy.kind(memory)
                    if (entryKind == MemoryLibraryPolicy.DIARY && !isAllView) {
                        MemoryDiaryCard(
                            memory = memory,
                            diary = state.diaryPreviews.getValue(memory.id),
                            pinned = state.cardCognition.getValue(memory.id).pinned,
                            dateFormat = dateFormat,
                            showFolder = searching,
                            linkCount = linkCount,
                            selectionMode = state.isListSelectionMode,
                            selected = isSelected,
                            onClick = {
                                if (state.isListSelectionMode) viewModel.toggleSelectMemoryId(memory.id)
                                else viewModel.selectMemory(memory)
                            },
                            onLongClick = { viewModel.toggleSelectMemoryId(memory.id) },
                        )
                    } else {
                        MemoryLibraryCard(
                            memory = memory,
                            cog = state.cardCognition.getValue(memory.id),
                            previewText = (state.diaryPreviews[memory.id]?.text ?: memory.content).memoryExcerpt(260),
                            dateFormat = dateFormat,
                            showFolder = searching,
                            showKindBadge = isAllView,
                            linkCount = linkCount,
                            decayHalfLifeDays = state.searchConfig.decayHalfLifeDays,
                            selectionMode = state.isListSelectionMode,
                            selected = isSelected,
                            highlighted = isDetailActive,
                            onClick = {
                                if (state.isListSelectionMode) viewModel.toggleSelectMemoryId(memory.id)
                                else viewModel.selectMemory(memory)
                            },
                            onLongClick = { viewModel.toggleSelectMemoryId(memory.id) },
                            onTogglePin = { viewModel.togglePinMemory(memory) },
                            onToggleAiEnabled = { viewModel.toggleAiEnabled(memory) },
                            onAddLink = { viewModel.openLinkPicker(memory) },
                            onMoveFolder = { viewModel.openMoveDialog(listOf(memory.id)) },
                            onArchive = { viewModel.archiveMemory(memory) },
                        )
                    }
                }
            }

            if (folders.isEmpty() && entries.isEmpty()) item(key = "empty-folder-notice", contentType = "empty-state") {
                EmptyFolderNotice(searching = searching, onCreateFolder = onCreateFolder)
            }
        }
    }
}

@Composable
private fun FolderRow(path: String, count: Int, onOpen: () -> Unit) {
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(KiyoriUiShapes.small)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                KiyoriFolderIcon(Icons.Outlined.Folder, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Text(
                path.substringAfterLast('/'),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Surface(
                shape = KiyoriUiShapes.pill,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    stringResource(R.string.library_count, count),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                null,
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyFolderNotice(searching: Boolean, onCreateFolder: () -> Unit) {
    KiyoriStateMessage(
        title = stringResource(if (searching) R.string.library_no_results else R.string.library_folder_empty),
        description = stringResource(if (searching) R.string.library_filter_hint else R.string.library_folder_empty_hint),
        icon = if (searching) Icons.Outlined.Home else Icons.Outlined.Folder,
        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
        iconContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        action = if (!searching) {
            { TextButton(onClick = onCreateFolder) { Text(stringResource(R.string.foldernav_new_folder)) } }
        } else {
            null
        },
    )
}
