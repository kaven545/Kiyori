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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.questionbank.PracticeMode
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankNormalizer
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.QuestionItem
import com.kiyori.feature.toolbox.screens.questionbank.SearchField
import com.kiyori.feature.toolbox.screens.questionbank.SearchMode
import com.kiyori.ui.components.KiyoriSearchField

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuestionBankSearchTab(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
    onAskAiForQuestion: (QuestionItem) -> Unit,
) {
    val highlightTerms = remember(state.searchLastQuery, state.searchUsedMode) {
        if (state.searchUsedMode != SearchMode.SEMANTIC) {
            QuestionBankNormalizer.extractHighlightTerms(state.searchLastQuery)
        } else emptyList()
    }
    val availableTypes = remember(state.catalogStats.byQuestionType) {
        state.catalogStats.byQuestionType.keys.toList()
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        QbTopBar(title = "搜题", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 搜索栏 + 可折叠四行设置面板（完全对照 medical-web-server 搜索设置布局与配色序列）
            item(key = "search-control-panel") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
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
                                placeholder = { Text("输入题干、选项、题号、考点或解析关键词…") },
                                leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                                trailingIcon = if (state.searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(onClick = { workspace.updateSearchQuery("") }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "清空", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                } else null,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { workspace.executeSearch() }),
                            )
                            Button(
                                onClick = { workspace.executeSearch() },
                                enabled = !state.searchLoading,
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("搜题")
                            }
                        }

                        // 搜索设置标题栏（重置 + 收起/展开）
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("搜索设置", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { workspace.resetSearchSettings() }) {
                                    Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(2.dp))
                                    Text("重置")
                                }
                                TextButton(onClick = { workspace.toggleSearchSettingsExpanded() }) {
                                    Icon(
                                        if (state.searchSettingsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(if (state.searchSettingsExpanded) "收起" else "展开")
                                }
                            }
                        }

                        if (state.searchSettingsExpanded) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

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

                            // 2. 搜索题型（首项固定“全部”，其余直接来自当前题库实际来源题型）
                            if (availableTypes.isNotEmpty()) {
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
                            }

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

            if (state.searchLoading) {
                item(key = "search-loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else if (state.searchLastQuery.isNotBlank()) {
                item(key = "search-result-header") {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("检索结果", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "${state.searchResults.size} 条 · ${state.searchUsedMode.label}",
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
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchFilterRow(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun SearchResultQuestionCard(
    question: QuestionItem,
    displayFields: Set<SearchField>,
    highlightTerms: List<String>,
    workspace: QuestionBankWorkspace,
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
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        question.typeLabel,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(
                        "${question.sourceCount} 个来源",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (question.sourceCode.isNotBlank()) {
                    Text(
                        question.sourceCode,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                )
                QbQuestionImagesRow(question.imageIds, workspace.db)
                if (question.options.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    backgroundColor = QbSemanticPalette.answerBg,
                    borderColor = QbSemanticPalette.answerBorder,
                    titleColor = QbSemanticPalette.answerTitle,
                    bodyColor = QbSemanticPalette.answerText,
                ) {
                    QbMarkdownOrHighlightedText(
                        text = "标准答案：${question.answer}",
                        textColor = QbSemanticPalette.answerText,
                        highlightTerms = highlightTerms,
                    )
                }
            }

            if (showPoint && !question.point.isNullOrBlank()) {
                QbSolutionSectionCard(
                    title = "考点还原",
                    backgroundColor = QbSemanticPalette.pointBg,
                    borderColor = QbSemanticPalette.pointBorder,
                    titleColor = QbSemanticPalette.pointTitle,
                    bodyColor = QbSemanticPalette.pointText,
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
                    backgroundColor = QbSemanticPalette.explainBg,
                    borderColor = QbSemanticPalette.explainBorder,
                    titleColor = QbSemanticPalette.explainTitle,
                    bodyColor = QbSemanticPalette.explainText,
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

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (question.occurrenceId > 0L) {
                    TextButton(onClick = { workspace.toggleFavoriteInSession(question.occurrenceId) }) {
                        Icon(Icons.Outlined.BookmarkBorder, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("收藏")
                    }
                    TextButton(onClick = onPractice) {
                        Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("做此题")
                    }
                }
                TextButton(onClick = onAskAi) {
                    Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("问 AI")
                }
            }
        }
    }
}
