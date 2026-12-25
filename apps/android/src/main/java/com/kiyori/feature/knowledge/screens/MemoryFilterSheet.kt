package com.kiyori.feature.knowledge.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.MemorySearchSort
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.knowledge.viewmodel.MemoryUiState
import com.kiyori.feature.knowledge.viewmodel.MemoryViewModel
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSwitch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MemoryFilterSheet(state: MemoryUiState, viewModel: MemoryViewModel, onDismiss: () -> Unit) {
    var tagQuery by remember { mutableStateOf("") }
    val diary = state.libraryKind == MemoryLibraryPolicy.DIARY
    val tagOptions = remember(state.availableTags, state.tagFilter) {
        // 已选标签在当前查询变成空结果时仍可查看和取消，不能突然从选择器消失。
        (state.availableTags + listOfNotNull(state.tagFilter)).distinct().sorted()
    }
    val matchingTags = remember(tagOptions, tagQuery) { tagOptions.filter { it.contains(tagQuery, ignoreCase = true) } }
    val title = stringResource(R.string.library_organize)
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss, modifier = Modifier.semantics { paneTitle = title }) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = title,
            onClose = dismissDrawer,
            scrollableContent = false,
            footer = {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { viewModel.resetOrganizationFilters(); tagQuery = "" }) { Text(stringResource(R.string.library_reset_filters)) }
                    Button(onClick = dismissDrawer) { Text(stringResource(R.string.library_done)) }
                }
            },
        ) {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    val effectiveSort = if (state.sortByTitle) MemorySearchSort.TITLE else state.sortMode
                    Text(stringResource(R.string.library_sort), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KiyoriCapsuleChip(
                            label = stringResource(if (state.appliedSearchQuery.isBlank()) R.string.library_sort_recent else R.string.library_sort_relevance),
                            selected = effectiveSort == MemorySearchSort.RELEVANCE || effectiveSort == MemorySearchSort.RECENT,
                            onClick = { viewModel.setSortMode(MemorySearchSort.RELEVANCE) },
                            compact = true,
                        )
                        KiyoriCapsuleChip(
                            label = stringResource(R.string.library_sort_activation),
                            selected = effectiveSort == MemorySearchSort.ACTIVATION,
                            onClick = { viewModel.setSortMode(MemorySearchSort.ACTIVATION) },
                            compact = true,
                        )
                        KiyoriCapsuleChip(
                            label = stringResource(R.string.library_sort_importance),
                            selected = effectiveSort == MemorySearchSort.IMPORTANCE,
                            onClick = { viewModel.setSortMode(MemorySearchSort.IMPORTANCE) },
                            compact = true,
                        )
                        KiyoriCapsuleChip(
                            label = stringResource(R.string.library_sort_title),
                            selected = effectiveSort == MemorySearchSort.TITLE,
                            onClick = { viewModel.setSortMode(MemorySearchSort.TITLE) },
                            compact = true,
                        )
                    }
                }
                // 主题是记忆的分类语义；日记按推进状态筛选，知识按主题归类仍然成立。
                // 给日记也列一遍“偏好/事实/决策”只会提供一组永远筛不出东西的条件。
                if (!diary) item {
                    Text(stringResource(R.string.library_category), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KiyoriCapsuleChip(label = stringResource(R.string.library_all_categories), selected = state.categoryFilter == null, onClick = { viewModel.setCategoryFilter(null) }, compact = true)
                        MemoryLibraryPolicy.categories.forEach { category ->
                            KiyoriCapsuleChip(label = memoryCategoryLabel(category), selected = state.categoryFilter == category, onClick = { viewModel.setCategoryFilter(category) }, compact = true)
                        }
                    }
                }
                if (diary) item {
                    Text(stringResource(R.string.library_diary_status), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KiyoriCapsuleChip(label = stringResource(R.string.library_diary_status_all), selected = state.diaryStatusFilter == null, onClick = { viewModel.setDiaryStatusFilter(null) }, compact = true)
                        listOf(MemoryDiaryPolicy.STATUS_ACTIVE, MemoryDiaryPolicy.STATUS_CLOSED).forEach { status ->
                            KiyoriCapsuleChip(label = diaryStatusLabel(status), selected = state.diaryStatusFilter == status, onClick = { viewModel.setDiaryStatusFilter(status) }, compact = true)
                        }
                    }
                }
                item {
                    HorizontalDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = state.pinnedOnlyFilter, role = Role.Switch, onClick = { viewModel.setPinnedOnlyFilter(!state.pinnedOnlyFilter) })
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f).padding(end = 16.dp)) {
                            Text(stringResource(R.string.library_pinned_only), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.library_pin_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        KiyoriSwitch(checked = state.pinnedOnlyFilter, onCheckedChange = null)
                    }
                    HorizontalDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = state.aiDisabledOnlyFilter, role = Role.Switch, onClick = { viewModel.setAiDisabledOnlyFilter(!state.aiDisabledOnlyFilter) })
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f).padding(end = 16.dp)) {
                            Text(stringResource(R.string.library_ai_disabled_only), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.library_ai_use_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        KiyoriSwitch(checked = state.aiDisabledOnlyFilter, onCheckedChange = null)
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().selectable(selected = state.showArchived, role = Role.Switch, onClick = { viewModel.setArchivedFilter(!state.showArchived) }).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 16.dp)) {
                            Text(stringResource(R.string.library_archive_only), style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.library_archive_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        KiyoriSwitch(checked = state.showArchived, onCheckedChange = null)
                    }
                    HorizontalDivider()
                }
                item { Text(stringResource(R.string.memory_tags), style = MaterialTheme.typography.titleSmall) }
                if (tagOptions.size > 8 || tagQuery.isNotEmpty()) item {
                    KiyoriSearchField(value = tagQuery, onValueChange = { tagQuery = it }, placeholder = stringResource(R.string.library_find_tag), singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item { TagChoice(stringResource(R.string.library_all_tags), state.tagFilter == null) { viewModel.setTagFilter(null) } }
                items(matchingTags, key = { it }) { tag ->
                    TagChoice(tag, state.tagFilter == tag) { viewModel.setTagFilter(tag) }
                }
                if (matchingTags.isEmpty()) item {
                    Text(stringResource(if (tagQuery.isBlank()) R.string.library_no_tags else R.string.library_no_results),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun TagChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}
