package com.kiyori.feature.toolbox.screens.questionbank.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.questionbank.CollectionOutline
import com.kiyori.feature.toolbox.screens.questionbank.LibraryBrowseStyle
import com.kiyori.feature.toolbox.screens.questionbank.LibraryEntry
import com.kiyori.feature.toolbox.screens.questionbank.LibraryTreeNode
import com.kiyori.feature.toolbox.screens.questionbank.OutlineQuestionSlot
import com.kiyori.feature.toolbox.screens.questionbank.PracticeMode
import com.kiyori.feature.toolbox.screens.questionbank.PracticeOrderMode
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.StudySubPage
import com.kiyori.feature.toolbox.screens.questionbank.TodayStudySummary
import com.kiyori.ui.components.KiyoriConfirmDialog

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuestionBankLibraryTab(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
    onOpenSubPage: (StudySubPage) -> Unit,
    onPickImportFile: () -> Unit,
) {
    val outline = state.activeOutline
    if (outline != null) {
        CollectionOutlineView(
            outline = outline,
            mode = state.outlineMode,
            orderMode = state.outlineOrderMode,
            orderedSlots = state.outlineOrderedSlots,
            workspace = workspace,
            onBack = { workspace.closeCollectionOutline() },
        )
        return
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        QbTopBar(
            title = "题库",
            subtitle = if (state.currentFolderPath.isNotBlank() && state.browseStyle == LibraryBrowseStyle.DIRECTORY) {
                state.currentFolderPath
            } else null,
            onBack = {
                if (state.browseStyle == LibraryBrowseStyle.DIRECTORY && workspace.navigateUpFolder()) {
                    // handled
                } else {
                    onBack()
                }
            },
            actions = {
                // 目录 / 分类 切换
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(Modifier.padding(2.dp)) {
                        BrowseStyleToggleChip(
                            label = "目录",
                            selected = state.browseStyle == LibraryBrowseStyle.DIRECTORY,
                            onClick = { workspace.setBrowseStyle(LibraryBrowseStyle.DIRECTORY) },
                        )
                        BrowseStyleToggleChip(
                            label = "分类",
                            selected = state.browseStyle == LibraryBrowseStyle.CATEGORY,
                            onClick = { workspace.setBrowseStyle(LibraryBrowseStyle.CATEGORY) },
                        )
                    }
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部紧凑今日统计 + 五个学习入口（进入子文件夹后依然保持显示）
            item(key = "today-summary-and-shortcuts") {
                TodaySummaryAndQuickEntriesCard(
                    summary = state.todaySummary,
                    onOpenSubPage = onOpenSubPage,
                )
            }

            if (state.catalogStats.totalCollections == 0) {
                item(key = "empty-library-card") {
                    EmptyLibraryOnboardingCard(
                        busy = state.importBusy,
                        onPickImportFile = onPickImportFile,
                        onLoadDemo = { workspace.loadBuiltInDemoBank() },
                        onOpenBuilder = { onOpenSubPage(StudySubPage.BUILDER) },
                    )
                }
            } else if (state.browseStyle == LibraryBrowseStyle.DIRECTORY) {
                if (state.currentFolderPath.isNotBlank()) {
                    item(key = "breadcrumb-bar") {
                        BreadcrumbBar(
                            currentPath = state.currentFolderPath,
                            onNavigate = { workspace.openFolder(it) },
                        )
                    }
                }
                items(state.libraryEntries, key = { if (it.isFolder) "dir:${it.path}" else "col:${it.collectionId}" }) { entry ->
                    LibraryEntryRow(
                        entry = entry,
                        onClick = {
                            if (entry.isFolder) workspace.openFolder(entry.path)
                            else workspace.openCollectionOutline(entry.collectionId)
                        },
                    )
                }
            } else {
                // 分类导航：考试多行标签 → 题库类型多行标签 → 学科纵向折叠 → 章节/最终文件
                item(key = "category-navigator") {
                    CategoryNavigatorSection(
                        state = state,
                        workspace = workspace,
                    )
                }
            }
        }
    }
}

@Composable
private fun BrowseStyleToggleChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.small,
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun TodaySummaryAndQuickEntriesCard(
    summary: TodayStudySummary?,
    onOpenSubPage: (StudySubPage) -> Unit,
) {
    val answered = summary?.todayAnswered ?: 0
    val target = summary?.goals?.dailyQuestionTarget ?: 20
    val accuracy = if (answered > 0) ((summary?.todayCorrect ?: 0) * 100 / answered) else 0
    val progress = (answered.toFloat() / target.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("今日统计", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    summary?.updatedAt?.takeIf { it.isNotBlank() }?.let { t ->
                        Text(t, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    text = "连续 ${summary?.streakDays ?: 0} 天 · 正确率 $accuracy%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        "今日刷题 $answered / $target 题",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "用时 ${summary?.todayDurationMinutes ?: 0} / ${summary?.goals?.dailyDurationTargetMinutes ?: 30} 分钟",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(KiyoriUiShapes.pill),
                )
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                QuickEntryTile(
                    icon = Icons.Outlined.ErrorOutline,
                    label = "错题",
                    count = summary?.wrongCount ?: 0,
                    tint = QbSemanticPalette.wrongRed,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.WRONG) },
                )
                QuickEntryTile(
                    icon = Icons.Outlined.BookmarkBorder,
                    label = "收藏",
                    count = summary?.favoriteCount ?: 0,
                    tint = Color(0xFFC07A12),
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.FAVORITES) },
                )
                QuickEntryTile(
                    icon = Icons.Outlined.EditNote,
                    label = "笔记",
                    count = summary?.noteCount ?: 0,
                    tint = Color(0xFF2563B0),
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.NOTES) },
                )
                QuickEntryTile(
                    icon = Icons.Outlined.History,
                    label = "记录",
                    count = summary?.totalSessionCount ?: 0,
                    tint = QbSemanticPalette.correctGreen,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.HISTORY) },
                )
                QuickEntryTile(
                    icon = Icons.Outlined.Add,
                    label = "建库",
                    count = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.BUILDER) },
                )
            }
        }
    }
}

@Composable
private fun QuickEntryTile(
    icon: ImageVector,
    label: String,
    count: Int?,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            Text(
                text = count?.toString() ?: "新建",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun EmptyLibraryOnboardingCard(
    busy: Boolean,
    onPickImportFile: () -> Unit,
    onLoadDemo: () -> Unit,
    onOpenBuilder: () -> Unit,
) {
    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.School,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp),
            )
            Text("开始构建你的专属题库", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "完美兼容医学题库（306/699/执业医师/主治/三基）与任意学科题库。支持直接导入 catalog.sqlite3、Excel (.xlsx)、Word (.docx)、JSON/JSONL、CSV 或 ZIP 题库包，也可以手动/用 AI 创建题库。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onPickImportFile,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导入题库")
                }
                FilledTonalButton(
                    onClick = onLoadDemo,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    shape = KiyoriUiShapes.control,
                ) {
                    Text("载入示例")
                }
            }
            OutlinedButton(
                onClick = onOpenBuilder,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("手动 / AI 构建新题库")
            }
        }
    }
}

@Composable
private fun BreadcrumbBar(currentPath: String, onNavigate: (String) -> Unit) {
    val segments = currentPath.split('/').filter { it.isNotBlank() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            onClick = { onNavigate("") },
            shape = KiyoriUiShapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Text(
                "全部题库",
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        var acc = ""
        segments.forEachIndexed { idx, seg ->
            acc = if (acc.isEmpty()) seg else "$acc/$seg"
            val target = acc
            Icon(Icons.Outlined.ChevronRight, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(
                onClick = { onNavigate(target) },
                shape = KiyoriUiShapes.small,
                color = if (idx == segments.lastIndex) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Text(
                    seg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (idx == segments.lastIndex) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun LibraryEntryRow(entry: LibraryEntry, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (entry.isFolder) {
                Box(
                    modifier = Modifier.size(38.dp).clip(KiyoriUiShapes.control).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    if (entry.isFolder) {
                        append("${entry.collectionCount} 份题集 · ")
                    }
                    append("${entry.questionCount} 题")
                    if (entry.answeredCount > 0) {
                        append(" · 已刷 ${entry.answeredCount}")
                    }
                    if (entry.wrongCount > 0) {
                        append(" · 错 ${entry.wrongCount}")
                    }
                }
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryNavigatorSection(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 1. 顶层考试/大类多行标签
        Surface(
            shape = KiyoriUiShapes.card,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("题库分类", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.categoryRoots.forEach { root ->
                        val selected = root.name == state.selectedCategoryExam
                        Surface(
                            onClick = {
                                if (root.isFolder) workspace.selectCategoryExam(root.name)
                                else workspace.openCollectionOutline(root.collectionId)
                            },
                            shape = KiyoriUiShapes.control,
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = root.name,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }

                // 2. 题库类型/二级分类多行标签
                val folderKinds = state.categoryKinds.filter { it.isFolder }
                if (folderKinds.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        folderKinds.forEach { kind ->
                            val selected = kind.name == state.selectedCategoryKind
                            Surface(
                                onClick = { workspace.selectCategoryKind(kind.name) },
                                shape = KiyoriUiShapes.control,
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Text(
                                    text = "${kind.name} (${kind.collectionCount})",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. 学科纵向折叠列表
        state.categorySubjects.forEach { subject ->
            if (!subject.isFolder) {
                LibraryEntryRow(subject) { workspace.openCollectionOutline(subject.collectionId) }
            } else {
                val expanded = subject.path in state.expandedSubjectNodes
                val children = state.expandedSubjectNodes[subject.path].orEmpty()
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { workspace.toggleCategorySubject(subject.path) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(subject.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${subject.collectionCount} 份题集 · ${subject.questionCount} 题",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                        }
                        if (expanded) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                RenderTreeNodes(children, depth = 0, onOpenCollection = { workspace.openCollectionOutline(it) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderTreeNodes(
    nodes: List<LibraryTreeNode>,
    depth: Int,
    onOpenCollection: (String) -> Unit,
) {
    nodes.forEach { node ->
        if (node.isFolder) {
            Text(
                text = "${node.name} (${node.questionCount}题)",
                modifier = Modifier.padding(start = (depth * 12).dp, top = 6.dp, bottom = 2.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            RenderTreeNodes(node.children, depth + 1, onOpenCollection)
        } else {
            Surface(
                onClick = { onOpenCollection(node.collectionId) },
                shape = KiyoriUiShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth().padding(start = (depth * 10).dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = node.name,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${node.questionCount}题",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ==================== Collection Outline (Modes + 4 Sort Buttons + Question Grid) ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CollectionOutlineView(
    outline: CollectionOutline,
    mode: PracticeMode,
    orderMode: PracticeOrderMode,
    orderedSlots: List<OutlineQuestionSlot>,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    var showResetConfirm by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        QbTopBar(
            title = outline.collection.title,
            subtitle = "${outline.collection.displayPath} · ${outline.items.size} 题",
            onBack = onBack,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 操作栏：重置练习 → 开始当前模式（以及继续未完成会话入口）
            item(key = "outline-actions") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = { showResetConfirm = true },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("重置练习")
                            }
                            Button(
                                onClick = { workspace.startPracticeFromOutline() },
                                enabled = orderedSlots.isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("开始${mode.label.removeSuffix("模式")}")
                            }
                        }

                        if (!outline.activeSessionId.isNullOrBlank()) {
                            FilledTonalButton(
                                onClick = { workspace.resumePracticeSession(outline.activeSessionId) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("继续上次未完成的${outline.activeSessionMode?.label ?: "练习"}")
                            }
                        }

                        // 四种学习模式分段
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PracticeMode.entries.forEach { m ->
                                val selected = mode == m
                                Surface(
                                    onClick = { workspace.setOutlineMode(m) },
                                    modifier = Modifier.weight(1f),
                                    shape = KiyoriUiShapes.small,
                                    color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                                    shadowElevation = if (selected) 1.dp else 0.dp,
                                ) {
                                    Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            text = m.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }

                        // 四个排序按钮（题号 / 题型 / 年份 / 随机；仅激活项右侧显示 ↑ / ↓，随机不显示附加文字）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            OutlineSortButton(
                                label = when (orderMode) {
                                    PracticeOrderMode.SEQUENTIAL -> "题号 ↑"
                                    PracticeOrderMode.POSITION_DESC -> "题号 ↓"
                                    else -> "题号"
                                },
                                selected = orderMode == PracticeOrderMode.SEQUENTIAL || orderMode == PracticeOrderMode.POSITION_DESC,
                                modifier = Modifier.weight(1f),
                                onClick = { workspace.selectOutlineSortButton("position") },
                            )
                            OutlineSortButton(
                                label = when (orderMode) {
                                    PracticeOrderMode.TYPE -> "题型 ↑"
                                    PracticeOrderMode.TYPE_DESC -> "题型 ↓"
                                    else -> "题型"
                                },
                                selected = orderMode == PracticeOrderMode.TYPE || orderMode == PracticeOrderMode.TYPE_DESC,
                                modifier = Modifier.weight(1f),
                                onClick = { workspace.selectOutlineSortButton("type") },
                            )
                            OutlineSortButton(
                                label = when (orderMode) {
                                    PracticeOrderMode.YEAR_DESC -> "年份 ↓"
                                    PracticeOrderMode.YEAR_ASC -> "年份 ↑"
                                    else -> "年份"
                                },
                                selected = orderMode == PracticeOrderMode.YEAR_DESC || orderMode == PracticeOrderMode.YEAR_ASC,
                                modifier = Modifier.weight(1f),
                                onClick = { workspace.selectOutlineSortButton("year") },
                            )
                            OutlineSortButton(
                                label = "随机",
                                selected = orderMode == PracticeOrderMode.RANDOM,
                                modifier = Modifier.weight(1f),
                                onClick = { workspace.selectOutlineSortButton("random") },
                            )
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                text = mode.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "已答 ${outline.answeredCount} · 对 ${outline.correctCount} · 错 ${outline.wrongCount} · 未答 ${outline.unansweredCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // 题号目录（题型排序时按题型分组，其他顺序平铺完整题号排列）
            if (orderMode == PracticeOrderMode.TYPE || orderMode == PracticeOrderMode.TYPE_DESC) {
                val grouped = orderedSlots.groupBy { it.typeLabel }
                grouped.forEach { (typeLabel, slots) ->
                    item(key = "group:$typeLabel") {
                        OutlineSlotGroupCard(
                            title = "$typeLabel · ${slots.size} 题",
                            slots = slots,
                            onSelectSlot = { workspace.startPracticeFromOutline(it.occurrenceId) },
                        )
                    }
                }
            } else {
                item(key = "flat-slots") {
                    OutlineSlotGroupCard(
                        title = "${orderMode.label} · 共 ${orderedSlots.size} 题",
                        slots = orderedSlots,
                        onSelectSlot = { workspace.startPracticeFromOutline(it.occurrenceId) },
                    )
                }
            }
        }
    }

    if (showResetConfirm) {
        KiyoriConfirmDialog(
            title = "重置当前题集练习进度？",
            message = "只清除当前题集已答/对错标记，历史练习试卷、收藏夹、错题本与私有笔记均保留不受影响。",
            confirmText = "确认重置",
            destructive = true,
            onConfirm = {
                showResetConfirm = false
                workspace.resetActiveCollectionProgress()
            },
            onDismiss = { showResetConfirm = false },
        )
    }
}

@Composable
private fun OutlineSortButton(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = KiyoriUiShapes.small,
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = if (selected) 1.dp else 0.dp,
    ) {
        Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutlineSlotGroupCard(
    title: String,
    slots: List<OutlineQuestionSlot>,
    onSelectSlot: (OutlineQuestionSlot) -> Unit,
) {
    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                slots.forEach { slot ->
                    val (bg, border, fg) = when {
                        slot.lastResult == 1 -> Triple(QbSemanticPalette.correctGreenBg, QbSemanticPalette.correctGreen, QbSemanticPalette.correctGreen)
                        slot.lastResult == 0 -> Triple(QbSemanticPalette.wrongRedBg, QbSemanticPalette.wrongRed, QbSemanticPalette.wrongRed)
                        slot.attempts > 0 -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimaryContainer)
                        else -> Triple(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.colorScheme.onSurface)
                    }
                    Surface(
                        onClick = { onSelectSlot(slot) },
                        shape = KiyoriUiShapes.small,
                        color = bg,
                        border = BorderStroke(1.dp, border),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = slot.collectionPosition.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = fg,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ==================== Personal Study Sub-Pages (Wrong / Favorites / Notes / History) ====================

@Composable
internal fun StudyItemsSubPage(
    kind: String, // wrong | favorite
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    val isWrong = kind == "wrong"
    val items = if (isWrong) state.wrongItems else state.favorites
    val title = if (isWrong) "错题本" else "收藏夹"

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        QbTopBar(
            title = title,
            subtitle = "共 ${items.size} 道题目",
            onBack = onBack,
            actions = {
                if (items.isNotEmpty()) {
                    TextButton(onClick = { workspace.openSavedItemsSession(kind, PracticeMode.PRACTICE) }) {
                        Text("开始刷题")
                    }
                }
            },
        )
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (isWrong) "暂无错题记录，答错的题目会自动归档到这里" else "暂无收藏题目，刷题或搜题时可随时收藏",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items, key = { it.itemKey }) { item ->
                    Surface(
                        onClick = {
                            workspace.openSingleQuestionStudy(
                                occurrenceId = item.occurrenceId,
                                title = "$title · 第 ${item.collectionPosition} 题",
                                mode = PracticeMode.PRACTICE,
                                savedKind = kind,
                            )
                        },
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.primaryContainer) {
                                        Text(
                                            item.typeLabel.ifBlank { "题目" },
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                    if (isWrong && item.wrongCount > 0) {
                                        Text("错 ${item.wrongCount} 次", style = MaterialTheme.typography.labelSmall, color = QbSemanticPalette.wrongRed)
                                    }
                                }
                                Text(item.stemPreview.ifBlank { "（原题已更新）" }, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.displayPath} · 第 ${item.collectionPosition} 题",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = {
                                if (isWrong) workspace.removeWrongInSession(item.occurrenceId)
                                else workspace.toggleFavoriteInSession(item.occurrenceId)
                            }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "移除", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun NotesSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        QbTopBar(title = "我的笔记", subtitle = "共 ${state.notes.size} 条私有笔记", onBack = onBack)
        if (state.notes.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("暂无笔记，可在刷题查看解析后记录个人心得", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.notes, key = { it.occurrenceId }) { note ->
                    Surface(
                        onClick = {
                            workspace.openSingleQuestionStudy(
                                occurrenceId = note.occurrenceId,
                                title = "笔记 · 第 ${note.collectionPosition} 题",
                                mode = PracticeMode.MEMORIZE,
                            )
                        },
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(note.body, style = MaterialTheme.typography.bodyMedium)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            Text(note.stemPreview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${note.displayPath} · 第 ${note.collectionPosition} 题",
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
}

@Composable
internal fun PracticeHistorySubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    var clearArchivedConfirm by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        QbTopBar(
            title = "练习记录",
            subtitle = "恢复上次进度、复盘或归档管理",
            onBack = onBack,
            actions = {
                if (state.historyFilter == "archived" && state.sessionHistory.isNotEmpty()) {
                    TextButton(onClick = { clearArchivedConfirm = true }) {
                        Text("清空归档", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("all" to "全部", "active" to "进行中", "complete" to "已完成", "archived" to "已归档").forEach { (key, label) ->
                val selected = state.historyFilter == key
                Surface(
                    onClick = { workspace.loadStudySubPageData(key) },
                    shape = KiyoriUiShapes.control,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        label,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (state.sessionHistory.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("暂无此类练习记录", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.sessionHistory, key = { it.sessionId }) { session ->
                    val archived = session.archivedAt != null
                    Surface(
                        onClick = { if (!archived) workspace.resumePracticeSession(session.sessionId) },
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(session.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Surface(shape = KiyoriUiShapes.extraSmall, color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text(
                                        "${session.mode.label} · ${if (session.status == "complete") "已完成" else "进行中"}",
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                            val scoreText = if (session.correctCount == null) {
                                "已答 ${session.answeredCount}/${session.totalQuestions} · 测试交卷后显示成绩"
                            } else {
                                "已答 ${session.answeredCount}/${session.totalQuestions} · 对 ${session.correctCount} · 错 ${session.wrongCount ?: 0} · 用时 ${formatElapsedMmSs(session.durationMs)}"
                            }
                            Text(scoreText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "上次停留在第 ${session.lastQuestionNumber ?: session.lastPosition} 题",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (archived) {
                                        TextButton(onClick = { workspace.archiveSession(session.sessionId, false) }) {
                                            Icon(Icons.Outlined.Unarchive, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("恢复")
                                        }
                                        TextButton(onClick = { workspace.deleteArchivedSession(session.sessionId) }) {
                                            Text("永久删除", color = MaterialTheme.colorScheme.error)
                                        }
                                    } else {
                                        TextButton(onClick = { workspace.archiveSession(session.sessionId, true) }) {
                                            Icon(Icons.Outlined.Archive, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("归档")
                                        }
                                        TextButton(onClick = { workspace.resumePracticeSession(session.sessionId) }) {
                                            Text(if (session.status == "complete") "复盘" else "继续")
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

    if (clearArchivedConfirm) {
        KiyoriConfirmDialog(
            title = "清空全部已归档记录？",
            message = "永久删除所有已归档练习会话及逐题作答明细。收藏、错题、笔记与题库进度均不受影响。",
            confirmText = "永久清空",
            destructive = true,
            onConfirm = {
                clearArchivedConfirm = false
                workspace.clearAllArchivedSessions()
            },
            onDismiss = { clearArchivedConfirm = false },
        )
    }
}
