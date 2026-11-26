package com.kiyori.feature.toolbox.screens.questionbank.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.toolbox.screens.questionbank.PracticeMode
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankNormalizer
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.QuestionItem
import com.kiyori.feature.toolbox.screens.questionbank.SearchField
import com.kiyori.feature.toolbox.screens.questionbank.SearchMode
import com.kiyori.ui.components.KiyoriDetailDialog
import com.kiyori.ui.components.KiyoriSearchField

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuestionBankSearchTab(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
    onAskAiForQuestion: (QuestionItem) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var editingQuestion by remember { mutableStateOf<QuestionItem?>(null) }
    var viewingSourcesFor by remember { mutableStateOf<QuestionItem?>(null) }

    val highlightTerms = remember(state.searchLastQuery, state.searchUsedMode) {
        if (state.searchUsedMode != SearchMode.SEMANTIC) {
            QuestionBankNormalizer.extractHighlightTerms(state.searchLastQuery)
        } else emptyList()
    }
    val availableTypes = remember(state.catalogStats.byQuestionType) {
        state.catalogStats.byQuestionType.keys.toList()
    }

    Column(Modifier.fillMaxSize().background(kiyoriSurfaceColors().groupedPage)) {
        // 切换至搜题 Tab 不自动聚焦、不弹出输入法；顶栏简洁不叠冗余大标题
        QbTopBar(title = "搜题", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.searchIndexStatus.engine == "fts4_building" || state.searchIndexStatus.engine == "fts4_pending" || state.searchIndexStatus.engine == "fts4_paused") {
                item(key = "search-index-progress") {
                    QbSearchIndexProgressBanner(
                        status = state.searchIndexStatus,
                        onResume = { workspace.startBackgroundFtsIndex(reset = false) },
                        onPause = { workspace.pauseBackgroundFtsIndex() },
                        onCancel = { workspace.cancelBackgroundFtsIndex() },
                    )
                }
            }

            // 复刻 search-desktop.png 移动适配版：搜索栏 + 内嵌圆角可折叠四行「搜索设置」面板
            item(key = "search-control-panel") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KiyoriSearchField(
                                value = state.searchQuery,
                                onValueChange = { workspace.updateSearchQuery(it) },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("输入题干、选项、题号、考点或解析…") },
                                leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                                trailingIcon = if (state.searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { workspace.updateSearchQuery("") }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "清空", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                } else null,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    focusManager.clearFocus()
                                    workspace.executeSearch()
                                }),
                            )
                            Button(
                                onClick = {
                                    focusManager.clearFocus()
                                    workspace.executeSearch()
                                },
                                enabled = !state.searchLoading,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.height(48.dp),
                            ) {
                                Text("搜题", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        // 可折叠「搜索设置」内框（右上角依次为 重置 + 收起/展开）
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.7f))
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("搜索设置", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            onClick = { workspace.resetSearchSettings() },
                                            shape = KiyoriUiShapes.small,
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(13.dp))
                                                Text("重置", style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                        Surface(
                                            onClick = { workspace.toggleSearchSettingsExpanded() },
                                            shape = KiyoriUiShapes.small,
                                            color = MaterialTheme.colorScheme.surface,
                                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Icon(
                                                    if (state.searchSettingsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                                    null,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                                Text(
                                                    if (state.searchSettingsExpanded) "收起" else "展开",
                                                    style = MaterialTheme.typography.labelSmall,
                                                )
                                            }
                                        }
                                    }
                                }

                                if (state.searchSettingsExpanded) {
                                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        // 1. 搜索模式
                                        SearchFilterRow("搜索模式") {
                                            SearchMode.entries.forEachIndexed { idx, mode ->
                                                val enabled = mode == SearchMode.KEYWORD || state.vectorStatus.ready
                                                QbFilterChipBox(
                                                    label = mode.label,
                                                    selected = state.searchMode == mode,
                                                    accentColor = QbSemanticPalette.filterChipColors[idx % QbSemanticPalette.filterChipColors.size],
                                                    enabled = enabled,
                                                    onClick = { workspace.setSearchMode(mode) },
                                                )
                                            }
                                        }

                                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                                        // 2. 搜索题型（首项固定“全部” + 来自当前 catalog 实际来源题型）
                                        SearchFilterRow("搜索题型") {
                                            val isAll = state.selectedQuestionTypes.isEmpty()
                                            QbFilterChipBox(
                                                label = "全部",
                                                selected = isAll,
                                                accentColor = QbSemanticPalette.filterChipColors[0],
                                                onClick = { workspace.toggleSearchType(null) },
                                            )
                                            availableTypes.forEachIndexed { idx, typeLabel ->
                                                QbFilterChipBox(
                                                    label = typeLabel,
                                                    selected = !isAll && typeLabel in state.selectedQuestionTypes,
                                                    accentColor = QbSemanticPalette.filterChipColors[(idx + 1) % QbSemanticPalette.filterChipColors.size],
                                                    onClick = { workspace.toggleSearchType(typeLabel) },
                                                )
                                            }
                                        }

                                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                                        // 3. 搜索范围
                                        SearchFilterRow("搜索范围") {
                                            val isAll = state.searchFields == SearchField.ALL
                                            QbFilterChipBox(
                                                label = "全部",
                                                selected = isAll,
                                                accentColor = QbSemanticPalette.filterChipColors[0],
                                                onClick = { workspace.toggleSearchField(null) },
                                            )
                                            SearchField.entries.forEachIndexed { idx, field ->
                                                QbFilterChipBox(
                                                    label = field.label,
                                                    selected = !isAll && field in state.searchFields,
                                                    accentColor = QbSemanticPalette.filterChipColors[idx % QbSemanticPalette.filterChipColors.size],
                                                    onClick = { workspace.toggleSearchField(field) },
                                                )
                                            }
                                        }

                                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                                        // 4. 显示内容
                                        SearchFilterRow("显示内容") {
                                            val isAll = state.displayFields == SearchField.ALL
                                            QbFilterChipBox(
                                                label = "全部",
                                                selected = isAll,
                                                accentColor = QbSemanticPalette.filterChipColors[0],
                                                onClick = { workspace.toggleDisplayField(null) },
                                            )
                                            SearchField.entries.forEachIndexed { idx, field ->
                                                QbFilterChipBox(
                                                    label = field.label,
                                                    selected = !isAll && field in state.displayFields,
                                                    accentColor = QbSemanticPalette.filterChipColors[idx % QbSemanticPalette.filterChipColors.size],
                                                    onClick = { workspace.toggleDisplayField(field) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.searchLoading) {
                item(key = "search-loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else if (state.searchLastQuery.isNotBlank()) {
                item(key = "search-result-header") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("检索结果", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "${state.searchResults.size} 条 · ${state.searchUsedMode.wire}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (state.searchResults.isEmpty()) {
                    item(key = "search-empty") {
                        Surface(
                            shape = KiyoriUiShapes.card,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                        ) {
                            Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                                Text("未找到匹配题目，可尝试缩短关键词或调整搜索范围", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                } else {
                    items(state.searchResults, key = { it.questionId }) { item ->
                        SearchResultQuestionCard(
                            question = item,
                            displayFields = state.displayFields,
                            highlightTerms = highlightTerms,
                            workspace = workspace,
                            onShowSources = { viewingSourcesFor = item },
                            onEdit = { editingQuestion = item },
                            onPractice = {
                                if (item.occurrenceId > 0L) {
                                    workspace.openSingleQuestionStudy(
                                        occurrenceId = item.occurrenceId,
                                        title = "搜题精练",
                                        mode = PracticeMode.PRACTICE,
                                    )
                                }
                            },
                            onAskAi = { onAskAiForQuestion(item) },
                        )
                    }
                }
            }
        }
    }

    editingQuestion?.let { q ->
        QbQuestionEditorDialog(
            question = q,
            workspace = workspace,
            onDismiss = { editingQuestion = null },
        )
    }

    viewingSourcesFor?.let { q ->
        val detailText = buildString {
            q.sources.forEachIndexed { idx, src ->
                appendLine("${idx + 1}. ${src.displayPath}")
                appendLine("   第 ${src.collectionPosition} 题 (${src.sheetName}!${src.rowNumber})")
            }
            if (q.sourceCount > q.sources.size) {
                appendLine("… 共出现在 ${q.sourceCount} 个来源文件中")
            }
        }
        KiyoriDetailDialog(
            title = "题目全部来源 (${q.sourceCount})",
            detail = detailText.trim(),
            onDismiss = { viewingSourcesFor = null },
            copyLabel = "题目来源",
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchFilterRow(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchResultQuestionCard(
    question: QuestionItem,
    displayFields: Set<SearchField>,
    highlightTerms: List<String>,
    workspace: QuestionBankWorkspace,
    onShowSources: () -> Unit,
    onEdit: () -> Unit,
    onPractice: () -> Unit,
    onAskAi: () -> Unit,
) {
    val showStem = SearchField.STEM in displayFields
    val showAnswer = SearchField.ANSWER in displayFields
    val showPoint = SearchField.POINT in displayFields
    val showExplain = SearchField.EXPLANATION in displayFields
    val correctLabels = remember(question.normalizedAnswer) {
        question.normalizedAnswer.orEmpty().uppercase().filter { it in 'A'..'J' }.toSet()
    }

    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)) {
                    Text(
                        question.typeLabel,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Surface(
                    onClick = onShowSources,
                    shape = KiyoriUiShapes.extraSmall,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        "${question.sourceCount} 个来源",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (question.versionCount > 1 || question.hasConflict) {
                    Surface(
                        onClick = { workspace.loadQuestionVersions(question.questionId) },
                        shape = KiyoriUiShapes.extraSmall,
                        color = if (question.hasConflict) QbSemanticPalette.pointBg else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, if (question.hasConflict) QbSemanticPalette.pointBorder else MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.CompareArrows,
                                null,
                                modifier = Modifier.size(12.dp),
                                tint = if (question.hasConflict) QbSemanticPalette.pointTitle else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                if (question.hasConflict) "多版本冲突 (${question.versionCount})" else "${question.versionCount} 版本",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (question.hasConflict) QbSemanticPalette.pointTitle else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (question.sourceCode.isNotBlank()) {
                    Text(
                        question.sourceCode,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 3.dp),
                    )
                }
            }

            if (showStem) {
                question.groups.firstOrNull()?.let { grp ->
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "共用题干：${grp.sharedStem}",
                            modifier = Modifier.padding(10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                QbMarkdownOrHighlightedText(
                    text = question.stem,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    highlightTerms = highlightTerms,
                    bold = true,
                )
                QbQuestionImagesRow(question.imageIds, workspace.db)
                if (question.options.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        question.options.forEach { opt ->
                            val isCorrect = showAnswer && opt.label.firstOrNull()?.uppercaseChar() in correctLabels
                            QbOptionRow(
                                label = opt.label,
                                text = opt.text,
                                state = if (isCorrect) QbOptionVisualState.CORRECT else QbOptionVisualState.NEUTRAL,
                                highlightTerms = highlightTerms,
                                enabled = false,
                            )
                        }
                    }
                }
            }

            if (showAnswer && !question.answer.isNullOrBlank()) {
                QbSolutionSectionCard(
                    title = "答案",
                    headerColor = QbSemanticPalette.answerHeaderBg,
                    bodyColor = QbSemanticPalette.answerBodyBg,
                    borderColor = QbSemanticPalette.answerBorder,
                    titleColor = QbSemanticPalette.answerTitle,
                ) {
                    QbMarkdownOrHighlightedText(
                        text = "标准答案：${question.answer}",
                        textColor = QbSemanticPalette.answerText,
                        highlightTerms = highlightTerms,
                        bold = true,
                    )
                }
            }

            if (showPoint && !question.point.isNullOrBlank()) {
                QbSolutionSectionCard(
                    title = "考点还原",
                    headerColor = QbSemanticPalette.pointHeaderBg,
                    bodyColor = QbSemanticPalette.pointBodyBg,
                    borderColor = QbSemanticPalette.pointBorder,
                    titleColor = QbSemanticPalette.pointTitle,
                ) {
                    QbMarkdownOrHighlightedText(
                        text = question.point,
                        textColor = QbSemanticPalette.pointText,
                        highlightTerms = highlightTerms,
                    )
                }
            }

            if (showExplain && !question.explanation.isNullOrBlank()) {
                QbSolutionSectionCard(
                    title = "标准解析",
                    headerColor = QbSemanticPalette.explainHeaderBg,
                    bodyColor = QbSemanticPalette.explainBodyBg,
                    borderColor = QbSemanticPalette.explainBorder,
                    titleColor = QbSemanticPalette.explainTitle,
                ) {
                    QbMarkdownOrHighlightedText(
                        text = question.explanation,
                        textColor = QbSemanticPalette.explainText,
                        highlightTerms = highlightTerms,
                        useMarkdown = true,
                    )
                }
            }

            question.sources.firstOrNull()?.let { src ->
                Text(
                    text = "来源：${src.displayPath} · 第 ${src.collectionPosition} 题",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (question.occurrenceId > 0L) {
                    TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("编辑", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = { workspace.toggleFavoriteInSession(question.occurrenceId) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Outlined.BookmarkBorder, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("收藏", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = onPractice, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("做此题", style = MaterialTheme.typography.labelMedium)
                    }
                }
                TextButton(onClick = onAskAi, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("问 AI", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
