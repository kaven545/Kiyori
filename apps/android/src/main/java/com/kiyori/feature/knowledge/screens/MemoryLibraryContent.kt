package com.kiyori.feature.knowledge.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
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
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.ui.features.memory.screens.FolderCreateDialog
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.knowledge.viewmodel.MemoryFolderBrowsePolicy
import com.kiyori.feature.knowledge.viewmodel.MemoryUiState
import com.kiyori.feature.knowledge.viewmodel.MemoryViewModel
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.rememberDelayedLoading
import java.text.DateFormat
import kotlin.math.roundToInt

internal const val EXPANDED_MASTER_DETAIL_BREAKPOINT_DP = 720

@Composable
internal fun memoryCategoryLabel(category: String): String = stringResource(
    when (category) {
        "preference" -> R.string.library_category_preference
        "fact" -> R.string.library_category_fact
        "decision" -> R.string.library_category_decision
        "experience" -> R.string.library_category_experience
        "event" -> R.string.library_category_event
        else -> R.string.library_category_other
    }
)

@Composable
internal fun memorySourceLabel(source: String): String = when {
    source.startsWith("chat:") -> stringResource(R.string.library_source_chat)
    source == "user_input" -> stringResource(R.string.library_source_manual)
    source == "document_import" -> stringResource(R.string.library_source_document)
    source == "ai_created" -> stringResource(R.string.library_origin_ai_created)
    source == "merged_from_memory" -> stringResource(R.string.library_origin_merged)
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
    onCopiedFeedback: (String) -> Unit = {},
    isImporting: Boolean = false,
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
                onReview = { keyboard?.hide(); viewModel.openReviewSheet(true, initialTab = 0) },
                onGraph = { keyboard?.hide(); viewModel.setGraphVisible(!latestState.value.showGraph) },
                onInsights = { keyboard?.hide(); viewModel.openInsightsSheet(true) },
                onSettings = { keyboard?.hide(); viewModel.showSearchSettingsDialog(true) },
            )
        }
    }

    val showLoading = rememberDelayedLoading(state.isLoading)
    val isAll = state.libraryKind == MemoryLibraryPolicy.ALL
    val knowledge = state.libraryKind == MemoryLibraryPolicy.KNOWLEDGE
    val diary = state.libraryKind == MemoryLibraryPolicy.DIARY
    val pendingQuery = state.searchQuery.trim() != state.appliedSearchQuery
    val filterCount = listOf(
        state.showArchived,
        state.pinnedOnlyFilter,
        state.aiDisabledOnlyFilter,
        state.categoryFilter != null,
        state.tagFilter != null,
        state.diaryStatusFilter != null,
    ).count { it }
    val filtered = state.appliedSearchQuery.isNotBlank() || filterCount > 0
    val onlyArchive = state.showArchived && filterCount == 1 && state.appliedSearchQuery.isBlank() && state.selectedFolderPath.isBlank()
    val busy = isImporting || state.isSaving
    val search = { keyboard?.hide(); viewModel.searchMemories() }
    val createInCurrentKind = { viewModel.startEditing(null) }
    val primaryLabel = stringResource(
        when {
            knowledge -> R.string.library_import
            diary -> R.string.library_new_diary
            else -> R.string.library_new_memory
        }
    )
    val browsingSearch = state.appliedSearchQuery.isNotBlank() || filterCount > 0

    // 仅允许合并同为活跃、非文档的普通记忆（排除已归档、日记与文档）
    val selectedListMemories = remember(state.memories, state.selectedMemoryIds) {
        state.memories.filter { it.id in state.selectedMemoryIds }
    }
    val canMergeSelected = selectedListMemories.size >= 2 &&
        selectedListMemories.all { !it.archived && !it.isDocumentNode && MemoryLibraryPolicy.kind(it) == MemoryLibraryPolicy.MEMORY }

    // Back 优先退出列表多选，其次退目录层级，层级耗尽才交还给壳。
    BackHandler(enabled = isCurrentScreen && state.isListSelectionMode && !busy) {
        viewModel.toggleListSelectionMode(false)
    }
    BackHandler(enabled = isCurrentScreen && !state.isListSelectionMode && !state.showGraph && state.selectedFolderPath.isNotBlank() && !busy) {
        viewModel.selectFolder(MemoryFolderBrowsePolicy.parentOf(state.selectedFolderPath))
    }

    val mist = kiyoriMistBackdropColors()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isExpandedLayout = maxWidth >= EXPANDED_MASTER_DETAIL_BREAKPOINT_DP.dp && !state.showGraph

        Row(Modifier.fillMaxSize()) {
            // 左侧主内容栏（窄屏全宽，宽屏 46% 与右侧详情栏同屏）
            Box(
                modifier = if (isExpandedLayout) Modifier.weight(0.46f).fillMaxHeight()
                else Modifier.fillMaxSize()
            ) {
                Column(Modifier.fillMaxSize()) {
                    // 1. 范围与快捷操作行：空间/文件夹选择 + 筛选（带计数徽标）+ 刷新
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Surface(
                                onClick = onFolders,
                                enabled = !busy,
                                shape = KiyoriUiShapes.pill,
                                color = mist.pillFill,
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
                            ) {
                                Row(
                                    modifier = Modifier.heightIn(min = 40.dp).padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    KiyoriFolderIcon(Icons.Outlined.FolderOpen, null, Modifier.size(17.dp))
                                    Text(
                                        text = if (state.selectedFolderPath.isBlank()) spaceName
                                        else "$spaceName / ${state.selectedFolderPath.substringAfterLast('/')}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Icon(
                                        Icons.Outlined.ExpandMore,
                                        null,
                                        Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { keyboard?.hide(); showFilters = true },
                            enabled = !busy,
                        ) {
                            BadgedBox(
                                badge = {
                                    if (filterCount > 0) {
                                        Badge { Text(filterCount.toString()) }
                                    }
                                }
                            ) {
                                Icon(
                                    Icons.Outlined.Tune,
                                    contentDescription = stringResource(R.string.library_organize),
                                    tint = if (filterCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        IconButton(
                            onClick = { keyboard?.hide(); viewModel.refresh() },
                            enabled = !busy && !state.isLoading,
                        ) {
                            Icon(
                                Icons.Outlined.Refresh,
                                contentDescription = stringResource(R.string.library_refresh),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    // 2. 列表多选治理栏 vs 统一搜索框 + 4 视图页签
                    if (state.isListSelectionMode && !state.showGraph) {
                        BatchSelectionToolbar(
                            selectedCount = state.selectedMemoryIds.size,
                            canMerge = canMergeSelected,
                            showArchived = state.showArchived,
                            enabled = !busy,
                            onCancel = { viewModel.toggleListSelectionMode(false) },
                            onSelectAll = {
                                val visibleIds = if (browsingSearch) state.memories.map { it.id }
                                else MemoryFolderBrowsePolicy.directEntries(state.memories, state.selectedFolderPath).map { it.id }
                                viewModel.selectAllVisibleMemories(visibleIds)
                            },
                            onPin = { viewModel.batchPinSelected(true) },
                            onPauseAi = { viewModel.batchSetAiEnabledSelected(false) },
                            onEnableAi = { viewModel.batchSetAiEnabledSelected(true) },
                            onMove = { viewModel.openMoveDialog(state.selectedMemoryIds.toList()) },
                            onMerge = { viewModel.openMergeDialog(selectedListMemories) },
                            onArchive = { viewModel.batchArchiveSelected(!state.showArchived) },
                            onDelete = { confirmBatchListDelete = true },
                        )
                    } else {
                        KiyoriSearchField(
                            value = state.searchQuery,
                            onValueChange = viewModel::onSearchQueryChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            placeholder = stringResource(
                                when {
                                    isAll -> R.string.library_search_in_all
                                    knowledge -> R.string.library_search_in_knowledge
                                    diary -> R.string.library_search_in_diaries
                                    else -> R.string.library_search_in_memories
                                }
                            ),
                            textStyle = MaterialTheme.typography.bodyMedium,
                            singleLine = true,
                            leadingIcon = {
                                IconButton(onClick = search) {
                                    Icon(Icons.Outlined.Search, stringResource(R.string.library_search_action))
                                }
                            },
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

                        // 非破坏性待提交搜索条：输入新词时不抹白原列表，提供一键提交
                        AnimatedVisibility(visible = pendingQuery) {
                            Surface(
                                onClick = search,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                shape = KiyoriUiShapes.control,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Text(
                                        text = stringResource(R.string.library_search_pending_bar, state.searchQuery.trim()),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                        }

                        // 3. 四视图水平页签条（全部 / 记忆 / 日记 / 知识）— 200% 字体下自然横向滚动不裁字
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items(
                                count = MemoryLibraryPolicy.browseTabs.size,
                                key = { MemoryLibraryPolicy.browseTabs[it] },
                                contentType = { "browse-tab" },
                            ) { idx ->
                                val tabKey = MemoryLibraryPolicy.browseTabs[idx]
                                val selected = state.libraryKind == tabKey
                                val (labelRes, icon) = when (tabKey) {
                                    MemoryLibraryPolicy.ALL -> R.string.library_all to Icons.Outlined.Layers
                                    MemoryLibraryPolicy.DIARY -> R.string.library_diaries to Icons.AutoMirrored.Outlined.EventNote
                                    MemoryLibraryPolicy.KNOWLEDGE -> R.string.library_knowledge to Icons.AutoMirrored.Outlined.MenuBook
                                    else -> R.string.library_memories to Icons.Outlined.Psychology
                                }
                                FilterChip(
                                    selected = selected,
                                    onClick = { viewModel.setLibraryKind(tabKey) },
                                    enabled = !busy,
                                    leadingIcon = {
                                        Icon(icon, null, Modifier.size(16.dp))
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(labelRes),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    ),
                                )
                            }
                        }

                        // 3.5 认知快捷治理条：空间健康度直达 + 核心置顶 / 停用 AI / 已归档一键切换
                        if (!state.showGraph && (state.insights.totalActive > 0 || state.insights.archivedCount > 0 || filterCount > 0)) {
                            MemoryQuickControlStrip(
                                state = state,
                                filterCount = filterCount,
                                enabled = !busy,
                                onOpenInsights = { keyboard?.hide(); viewModel.openInsightsSheet(true) },
                                onTogglePinned = { viewModel.setPinnedOnlyFilter(!state.pinnedOnlyFilter) },
                                onToggleAiDisabled = { viewModel.setAiDisabledOnlyFilter(!state.aiDisabledOnlyFilter) },
                                onToggleArchived = { viewModel.setArchivedFilter(!state.showArchived) },
                                onResetFilters = { viewModel.resetFilters() },
                            )
                        }

                        // 4. 待确认建议提示条（无待审时不占任何空间）
                        AnimatedVisibility(visible = state.pendingProposals.isNotEmpty() && !state.showGraph) {
                            val topProposal = state.pendingProposals.firstOrNull()
                            Surface(
                                onClick = { keyboard?.hide(); viewModel.openReviewSheet(true, initialTab = 0) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                shape = KiyoriUiShapes.groupCard,
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.52f),
                                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.28f)),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            text = stringResource(R.string.library_review_banner_title, state.pendingProposals.size),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        )
                                        if (topProposal != null) {
                                            Text(
                                                text = topProposal.proposedTitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Text(
                                        text = stringResource(R.string.library_review_banner_action),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.tertiary,
                                    )
                                    Icon(
                                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                        null,
                                        Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.tertiary,
                                    )
                                }
                            }
                        }

                        // 5. 已生效次级筛选条件条（置顶/停用AI/归档已在快捷条呈现，此处仅展示额外条件或图谱模式筛选）
                        val showQuickStrip = !state.showGraph && (state.insights.totalActive > 0 || state.insights.archivedCount > 0 || filterCount > 0)
                        val hasExtraActiveFilters =
                            state.categoryFilter != null ||
                                state.tagFilter != null ||
                                state.diaryStatusFilter != null ||
                                (!showQuickStrip && filterCount > 0)
                        if (hasExtraActiveFilters) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (!showQuickStrip && state.pinnedOnlyFilter) {
                                    item(key = "filter-pinned", contentType = "active-filter") {
                                        ActiveFilter(stringResource(R.string.library_pinned_core)) { viewModel.setPinnedOnlyFilter(false) }
                                    }
                                }
                                if (!showQuickStrip && state.aiDisabledOnlyFilter) {
                                    item(key = "filter-ai-disabled", contentType = "active-filter") {
                                        ActiveFilter(stringResource(R.string.library_ai_disabled_badge)) { viewModel.setAiDisabledOnlyFilter(false) }
                                    }
                                }
                                if (!showQuickStrip && state.showArchived) {
                                    item(key = "filter-archived", contentType = "active-filter") {
                                        ActiveFilter(stringResource(R.string.library_archived)) { viewModel.setArchivedFilter(false) }
                                    }
                                }
                                state.categoryFilter?.let { category ->
                                    item(key = "filter-category", contentType = "active-filter") {
                                        ActiveFilter(memoryCategoryLabel(category)) { viewModel.setCategoryFilter(null) }
                                    }
                                }
                                state.tagFilter?.let { tag ->
                                    item(key = "filter-tag", contentType = "active-filter") {
                                        ActiveFilter("# $tag") { viewModel.setTagFilter(null) }
                                    }
                                }
                                state.diaryStatusFilter?.let { status ->
                                    item(key = "filter-diary", contentType = "active-filter") {
                                        ActiveFilter(diaryStatusLabel(status)) { viewModel.setDiaryStatusFilter(null) }
                                    }
                                }
                            }
                        }
                    }

                    if (!state.showGraph && state.selectedFolderPath.isNotBlank()) {
                        MemoryFolderBreadcrumb(state.selectedFolderPath, enabled = !busy) { viewModel.selectFolder(it) }
                    }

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
                        state.error != null -> LibraryEmptyState(R.string.library_load_error, message = state.error, error = true) {
                            Button(onClick = search, enabled = !state.isLoading) { Text(stringResource(R.string.library_retry)) }
                        }
                        state.isLoading && (state.memories.isEmpty() || state.showGraph) -> Box(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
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
                            if (filtered) {
                                OutlinedButton(onClick = viewModel::resetFilters) { Text(stringResource(R.string.library_reset_filters)) }
                            } else {
                                Button(onClick = if (knowledge) onImport else createInCurrentKind, enabled = !busy) {
                                    Icon(if (knowledge) Icons.Outlined.UploadFile else Icons.Outlined.Add, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(primaryLabel)
                                }
                                if (knowledge || isAll) {
                                    TextButton(
                                        onClick = { if (knowledge) createInCurrentKind() else onImport() },
                                        enabled = !busy,
                                    ) {
                                        Text(stringResource(if (knowledge) R.string.library_new_note else R.string.library_import))
                                    }
                                }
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
                                activeDetailId = if (isExpandedLayout) state.selectedMemory?.id else null,
                                onCreateFolder = { showCreateFolder = true },
                            )
                        }
                    }
                }

                if (showLoading && state.memories.isNotEmpty() && !state.showGraph) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(2.5.dp),
                    )
                }

                // 唯一主操作扩展 FAB（窄屏与宽屏均保留清晰入口）
                if ((state.memories.isNotEmpty() || state.folderPaths.isNotEmpty()) && !state.showGraph && !state.isListSelectionMode && state.error == null && !busy) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(16.dp)
                    ) {
                        ExtendedFloatingActionButton(
                            onClick = { addMenu = true },
                            icon = { Icon(Icons.Outlined.Add, null) },
                            text = { Text(stringResource(R.string.library_add)) },
                        )
                        DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                            if (isAll || state.libraryKind == MemoryLibraryPolicy.MEMORY) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.library_new_memory)) },
                                    leadingIcon = { Icon(Icons.Outlined.Psychology, null) },
                                    onClick = { addMenu = false; viewModel.startEditing(null, MemoryLibraryPolicy.MEMORY) },
                                )
                            }
                            if (isAll || diary) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.library_new_diary)) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.EventNote, null) },
                                    onClick = { addMenu = false; viewModel.startEditing(null, MemoryLibraryPolicy.DIARY) },
                                )
                            }
                            if (isAll || knowledge) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.library_import)) },
                                    leadingIcon = { Icon(Icons.Outlined.UploadFile, null) },
                                    onClick = { addMenu = false; onImport() },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.library_new_note)) },
                                    leadingIcon = { Icon(Icons.Outlined.EditNote, null) },
                                    onClick = { addMenu = false; viewModel.startEditing(null, MemoryLibraryPolicy.KNOWLEDGE) },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.foldernav_new_folder)) },
                                leadingIcon = { KiyoriFolderIcon(Icons.Outlined.CreateNewFolder, null) },
                                onClick = { addMenu = false; showCreateFolder = true },
                            )
                        }
                    }
                }
            }

            // 宽屏双栏右侧常驻详情窗格（>= 720dp 且非图谱模式）
            if (isExpandedLayout) {
                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                Box(
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    val selected = state.selectedMemory
                    if (selected != null &&
                        !state.isDocumentViewOpen &&
                        MemoryLibraryPolicy.kind(selected) != MemoryLibraryPolicy.DIARY
                    ) {
                        MemoryDetailInspectorContent(
                            memory = selected,
                            isSaving = state.isSaving,
                            error = state.error,
                            cloudConfig = state.cloudEmbeddingConfig,
                            neighbors = state.selectedMemoryNeighbors,
                            supersedesMemory = state.supersedesMemory,
                            supersededByMemory = state.supersededByMemory,
                            decayHalfLifeDays = state.searchConfig.decayHalfLifeDays,
                            showCloseButton = true,
                            onDismiss = { viewModel.clearSelection() },
                            onEdit = { viewModel.startEditing(selected) },
                            onDelete = { viewModel.deleteMemory(selected.id) },
                            onArchive = { viewModel.archiveMemory(selected) },
                            onTogglePin = { viewModel.togglePinMemory(selected) },
                            onToggleAiEnabled = { viewModel.toggleAiEnabled(selected) },
                            onReinforce = { viewModel.reinforceMemory(selected) },
                            onAddLink = { viewModel.openLinkPicker(selected) },
                            onMoveFolder = { viewModel.openMoveDialog(listOf(selected.id)) },
                            onOpenNeighbor = { peer -> viewModel.selectMemory(peer) },
                            onDeleteLink = { linkId -> viewModel.deleteEdge(linkId) },
                            onCopiedFeedback = onCopiedFeedback,
                        )
                    } else {
                        MemoryDetailEmptyWorkspacePane(
                            spaceName = spaceName,
                            insights = state.insights,
                            pendingProposalCount = state.pendingProposals.size,
                            onOpenReview = { viewModel.openReviewSheet(true, initialTab = 0) },
                            onCreateMemory = { viewModel.startEditing(null, MemoryLibraryPolicy.MEMORY) },
                            onCreateDiary = { viewModel.startEditing(null, MemoryLibraryPolicy.DIARY) },
                            onImportDocument = onImport,
                            onOpenMemory = { viewModel.selectMemory(it) },
                        )
                    }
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
        KiyoriConfirmDialog(
            title = stringResource(R.string.confirm_delete),
            message = stringResource(R.string.memory_delete_confirmation, state.selectedMemoryIds.size),
            onConfirm = {
                confirmBatchListDelete = false
                viewModel.batchDeleteSelectedMemories()
            },
            onDismiss = { confirmBatchListDelete = false },
            confirmText = stringResource(R.string.confirm_delete),
            dismissText = stringResource(R.string.memory_cancel),
            destructive = true,
            busy = busy,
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

/**
 * 窄屏（320dp）与 200% 字体下无裁切的多选操作栏：
 * 常显「关闭、计数、全选、移动、更多」，其余高频与危险操作统一收敛入更多菜单。
 */
@Composable
private fun BatchSelectionToolbar(
    selectedCount: Int,
    canMerge: Boolean,
    showArchived: Boolean,
    enabled: Boolean,
    onCancel: () -> Unit,
    onSelectAll: () -> Unit,
    onPin: () -> Unit,
    onPauseAi: () -> Unit,
    onEnableAi: () -> Unit,
    onMove: () -> Unit,
    onMerge: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    var moreExpanded by remember { mutableStateOf(false) }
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
                .padding(horizontal = 4.dp, vertical = 2.dp),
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
            IconButton(onClick = onMove, enabled = enabled) {
                Icon(Icons.AutoMirrored.Outlined.DriveFileMove, stringResource(R.string.library_move_to_folder), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Box {
                IconButton(onClick = { moreExpanded = true }, enabled = enabled) {
                    Icon(Icons.Outlined.MoreVert, stringResource(R.string.library_more), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                DropdownMenu(expanded = moreExpanded, onDismissRequest = { moreExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_pin_action)) },
                        leadingIcon = { Icon(Icons.Outlined.PushPin, null) },
                        onClick = { moreExpanded = false; onPin() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_ai_disable_action)) },
                        leadingIcon = { Icon(Icons.Outlined.PauseCircleOutline, null) },
                        onClick = { moreExpanded = false; onPauseAi() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_ai_enable_action)) },
                        leadingIcon = { Icon(Icons.Outlined.PlayCircleOutline, null) },
                        onClick = { moreExpanded = false; onEnableAi() },
                    )
                    if (canMerge) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_batch_merge)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.MergeType, null) },
                            onClick = { moreExpanded = false; onMerge() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(if (showArchived) R.string.library_restore else R.string.library_archive)) },
                        leadingIcon = { Icon(if (showArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive, null) },
                        onClick = { moreExpanded = false; onArchive() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.memory_delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { moreExpanded = false; onDelete() },
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoryQuickControlStrip(
    state: MemoryUiState,
    filterCount: Int,
    enabled: Boolean,
    onOpenInsights: () -> Unit,
    onTogglePinned: () -> Unit,
    onToggleAiDisabled: () -> Unit,
    onToggleArchived: () -> Unit,
    onResetFilters: () -> Unit,
) {
    val insights = state.insights
    val alertCount = insights.governanceAlertCount
    val healthTint = when {
        alertCount > 0 && insights.healthScore < 60 -> MaterialTheme.colorScheme.error
        alertCount > 0 || insights.healthScore < 80 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    val healthBg = when {
        alertCount > 0 && insights.healthScore < 60 -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        alertCount > 0 || insights.healthScore < 80 -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    }

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (insights.totalActive > 0) {
            item(key = "quick-health", contentType = "health-pill") {
                Surface(
                    onClick = onOpenInsights,
                    enabled = enabled,
                    shape = KiyoriUiShapes.pill,
                    color = healthBg,
                    border = BorderStroke(0.75.dp, healthTint.copy(alpha = 0.28f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.HealthAndSafety,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = healthTint,
                        )
                        Text(
                            text = if (alertCount > 0) {
                                stringResource(R.string.library_insights_alerts, alertCount)
                            } else {
                                stringResource(R.string.library_insights_health, insights.healthScore)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = healthTint,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        item(key = "quick-pinned", contentType = "quick-toggle") {
            QuickCognitivePill(
                label = stringResource(R.string.library_pinned_core),
                selected = state.pinnedOnlyFilter,
                enabled = enabled,
                onClick = onTogglePinned,
            )
        }
        item(key = "quick-ai-disabled", contentType = "quick-toggle") {
            QuickCognitivePill(
                label = stringResource(R.string.library_ai_disabled_badge),
                selected = state.aiDisabledOnlyFilter,
                enabled = enabled,
                onClick = onToggleAiDisabled,
            )
        }
        item(key = "quick-archived", contentType = "quick-toggle") {
            QuickCognitivePill(
                label = stringResource(R.string.library_archived),
                selected = state.showArchived,
                enabled = enabled,
                onClick = onToggleArchived,
            )
        }
        if (filterCount > 0) {
            item(key = "quick-reset", contentType = "quick-reset") {
                Surface(
                    onClick = onResetFilters,
                    enabled = enabled,
                    shape = KiyoriUiShapes.pill,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.library_reset_filters),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickCognitivePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = KiyoriUiShapes.pill,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 0.75.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.48f)
            },
        ),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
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
    title: Int,
    hint: Int? = null,
    message: String? = null,
    kind: String? = null,
    search: Boolean = false,
    error: Boolean = false,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    Box(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center,
    ) {
        KiyoriStateMessage(
            title = stringResource(title),
            description = message ?: hint?.let { stringResource(it) }.orEmpty(),
            icon = when {
                error -> Icons.Outlined.ErrorOutline
                search -> Icons.Outlined.Search
                kind == MemoryLibraryPolicy.KNOWLEDGE -> Icons.AutoMirrored.Outlined.MenuBook
                kind == MemoryLibraryPolicy.DIARY -> Icons.AutoMirrored.Outlined.EventNote
                else -> Icons.Outlined.Psychology
            },
            iconTint = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
            iconContainerColor = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
            action = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = actions,
                )
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MemoryLibraryCard(
    memory: Memory,
    cog: MemoryCognitivePolicy.Snapshot,
    previewText: String,
    dateFormat: DateFormat,
    showFolder: Boolean = true,
    showKindBadge: Boolean = false,
    linkCount: Int = 0,
    decayHalfLifeDays: Int = MemoryCognitivePolicy.DEFAULT_DECAY_HALF_LIFE_DAYS,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onTogglePin: (() -> Unit)? = null,
    onToggleAiEnabled: (() -> Unit)? = null,
    onAddLink: (() -> Unit)? = null,
    onMoveFolder: (() -> Unit)? = null,
    onArchive: (() -> Unit)? = null,
) {
    val temporalStatus = remember(cog) { cog.temporalStatus() }
    val origin = remember(memory, cog) { MemoryCognitivePolicy.inferOrigin(memory, cog) }
    val kind = remember(memory.id, memory.libraryKind, memory.isDocumentNode) { MemoryLibraryPolicy.kind(memory) }
    val activation = remember(memory, cog, decayHalfLifeDays) {
        MemoryCognitivePolicy.computeActivation(memory, halfLifeDays = decayHalfLifeDays, snapshot = cog)
    }
    var cardMenu by remember(memory.id) { mutableStateOf(false) }

    val kindIcon = when (kind) {
        MemoryLibraryPolicy.DIARY -> Icons.AutoMirrored.Outlined.EventNote
        MemoryLibraryPolicy.KNOWLEDGE -> if (memory.isDocumentNode) Icons.Outlined.Description else Icons.AutoMirrored.Outlined.MenuBook
        else -> Icons.Outlined.Psychology
    }
    val kindTint = when (kind) {
        MemoryLibraryPolicy.DIARY -> MaterialTheme.colorScheme.tertiary
        MemoryLibraryPolicy.KNOWLEDGE -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.card)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = KiyoriUiShapes.card,
        border = when {
            selected || highlighted -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            cog.pinned -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
            !cog.aiEnabled -> BorderStroke(0.75.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f))
            else -> BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.38f))
        },
        colors = CardDefaults.cardColors(
            containerColor = when {
                selected || highlighted -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
    ) {
        Column(
            Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selectionMode) {
                    Checkbox(checked = selected, onCheckedChange = null)
                } else {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(KiyoriUiShapes.small)
                            .background(kindTint.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (cog.pinned) Icons.Filled.PushPin else kindIcon,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = if (cog.pinned) MaterialTheme.colorScheme.primary else kindTint,
                        )
                    }
                }
                Text(
                    text = memory.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!selectionMode && (onTogglePin != null || onToggleAiEnabled != null || onAddLink != null || onMoveFolder != null || onArchive != null)) {
                    Box {
                        IconButton(onClick = { cardMenu = true }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Outlined.MoreVert,
                                stringResource(R.string.library_more),
                                Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        DropdownMenu(expanded = cardMenu, onDismissRequest = { cardMenu = false }) {
                            onTogglePin?.let {
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (cog.pinned) R.string.library_unpin_action else R.string.library_pin_action)) },
                                    leadingIcon = { Icon(if (cog.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, null) },
                                    onClick = { cardMenu = false; it() },
                                )
                            }
                            onToggleAiEnabled?.let {
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (cog.aiEnabled) R.string.library_ai_disable_action else R.string.library_ai_enable_action)) },
                                    leadingIcon = {
                                        Icon(
                                            if (cog.aiEnabled) Icons.Outlined.PauseCircleOutline else Icons.Outlined.PlayCircleOutline,
                                            null,
                                        )
                                    },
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

            if (previewText.isNotBlank()) {
                Text(
                    text = previewText,
                    modifier = Modifier.padding(end = 10.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 精炼的第三层元信息：类型/主题 + 状态徽章（停用AI / 过期 / 替代）+ 来源与日期 + 关联数
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(
                        text = if (showKindBadge && kind != MemoryLibraryPolicy.MEMORY) memoryKindLabel(kind)
                        else memoryCategoryLabel(MemoryLibraryPolicy.category(memory)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (!cog.aiEnabled) {
                    Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.tertiaryContainer) {
                        Text(
                            text = stringResource(R.string.library_ai_disabled_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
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
                    text = listOf(memoryOriginLabel(origin), dateFormat.format(memory.updatedAt)).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (cog.aiEnabled && !memory.archived) {
                    val activationPercent = (activation * 100.0).roundToInt().coerceIn(0, 100)
                    val activationColor = when {
                        activation >= 0.70 -> MaterialTheme.colorScheme.primary
                        activation >= 0.35 -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(activationColor),
                        )
                        Text(
                            text = "$activationPercent%",
                            style = MaterialTheme.typography.labelSmall,
                            color = activationColor,
                        )
                    }
                }
                if (linkCount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(Icons.Outlined.Hub, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(linkCount.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            val tags = remember(memory.id, memory.tags) { memory.tags.map { it.name }.take(4) }
            if (tags.isNotEmpty() || (showFolder && !memory.folderPath.isNullOrBlank())) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (tags.isNotEmpty()) {
                        Text(
                            text = tags.joinToString("  ") { "#$it" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (showFolder && !memory.folderPath.isNullOrBlank()) {
                        Text(
                            text = memory.folderPath.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
