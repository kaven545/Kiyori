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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.toolbox.screens.questionbank.CollectionOutline
import com.kiyori.feature.toolbox.screens.questionbank.LibraryBrowseStyle
import com.kiyori.feature.toolbox.screens.questionbank.LibraryEntry
import com.kiyori.feature.toolbox.screens.questionbank.LibraryTreeNode
import com.kiyori.feature.toolbox.screens.questionbank.MockExamConfig
import com.kiyori.feature.toolbox.screens.questionbank.OutlineQuestionSlot
import com.kiyori.feature.toolbox.screens.questionbank.PracticeMode
import com.kiyori.feature.toolbox.screens.questionbank.PracticeOrderMode
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.StudySubPage
import com.kiyori.feature.toolbox.screens.questionbank.TodayStudySummary
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriChoiceDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriTopBarIconButton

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

    val dirListState = rememberLazyListState()
    val catListState = rememberLazyListState()
    val pageBg = kiyoriSurfaceColors().groupedPage

    Column(Modifier.fillMaxSize().background(pageBg)) {
        QbTopBar(
            title = if (state.currentFolderPath.isNotBlank() && state.browseStyle == LibraryBrowseStyle.DIRECTORY) {
                state.currentFolderPath.substringAfterLast('/')
            } else "题库",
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
                if (state.catalogStats.totalQuestions > 0) {
                    Surface(
                        onClick = { onOpenSubPage(StudySubPage.MOCK_EXAM) },
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier.padding(end = 6.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.Assignment,
                                contentDescription = "智能组卷",
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                "组卷",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                // 目录 / 分类 切换
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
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

        val activeListState = if (state.browseStyle == LibraryBrowseStyle.DIRECTORY) dirListState else catListState
        LazyColumn(
            state = activeListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部紧凑今日统计 + 五个学习入口（进入任意子文件夹后依然稳定展示）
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
                            rootLabel = "全部题库",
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
                // 分类导航：顶层考试等宽多行标签（可展开/收起）→ 题库类型等宽多行标签（可展开/收起）→ 学科纵向折叠 → 章节/最终文件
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
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = if (selected) 1.dp else 0.dp,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

/** 复刻 medical-web-server 紧凑今日统计 + 双进度条 + 五个柔和图标快捷入口。 */
@Composable
private fun TodaySummaryAndQuickEntriesCard(
    summary: TodayStudySummary?,
    onOpenSubPage: (StudySubPage) -> Unit,
) {
    val answered = summary?.todayAnswered ?: 0
    val qTarget = (summary?.goals?.dailyQuestionTarget ?: 20).coerceAtLeast(1)
    val duration = summary?.todayDurationMinutes ?: 0
    val dTarget = (summary?.goals?.dailyDurationTargetMinutes ?: 30).coerceAtLeast(1)
    val accuracy = if (answered > 0) ((summary?.todayCorrect ?: 0) * 100 / answered) else 0
    val qProgress = (answered.toFloat() / qTarget.toFloat()).coerceIn(0f, 1f)
    val dProgress = (duration.toFloat() / dTarget.toFloat()).coerceIn(0f, 1f)
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    ) {
                        Text(
                            text = "连续 ${summary?.streakDays ?: 0} 天",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        text = "正确率 $accuracy%",
                        style = MaterialTheme.typography.labelMedium,
                        color = QbSemanticPalette.correctGreen,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // 双进度条：今日题数目标 + 今日时长目标
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("今日题数", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("$answered / $qTarget", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                    LinearProgressIndicator(
                        progress = { qProgress },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(KiyoriUiShapes.pill),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("今日时长", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${duration}m / ${dTarget}m", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                    LinearProgressIndicator(
                        progress = { dProgress },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(KiyoriUiShapes.pill),
                        color = QbSemanticPalette.correctGreen,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 五个学习入口：错题 / 收藏 / 笔记 / 记录 / 建库
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                QuickEntryTile(
                    icon = Icons.Outlined.ErrorOutline,
                    label = "错题",
                    count = summary?.wrongCount ?: 0,
                    iconBg = if (isDark) QbSemanticPalette.shortcutWrongTint.copy(alpha = 0.18f) else QbSemanticPalette.shortcutWrongBg,
                    tint = QbSemanticPalette.shortcutWrongTint,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.WRONG) },
                )
                QuickEntryTile(
                    icon = Icons.Outlined.BookmarkBorder,
                    label = "收藏",
                    count = summary?.favoriteCount ?: 0,
                    iconBg = if (isDark) QbSemanticPalette.shortcutFavTint.copy(alpha = 0.18f) else QbSemanticPalette.shortcutFavBg,
                    tint = QbSemanticPalette.shortcutFavTint,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.FAVORITES) },
                )
                QuickEntryTile(
                    icon = Icons.Outlined.EditNote,
                    label = "笔记",
                    count = summary?.noteCount ?: 0,
                    iconBg = if (isDark) QbSemanticPalette.shortcutNoteTint.copy(alpha = 0.18f) else QbSemanticPalette.shortcutNoteBg,
                    tint = QbSemanticPalette.shortcutNoteTint,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.NOTES) },
                )
                QuickEntryTile(
                    icon = Icons.Outlined.History,
                    label = "记录",
                    count = summary?.totalSessionCount ?: 0,
                    iconBg = if (isDark) QbSemanticPalette.shortcutHistoryTint.copy(alpha = 0.18f) else QbSemanticPalette.shortcutHistoryBg,
                    tint = QbSemanticPalette.shortcutHistoryTint,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.HISTORY) },
                )
                QuickEntryTile(
                    icon = Icons.Outlined.Add,
                    label = "建库",
                    count = null,
                    iconBg = if (isDark) QbSemanticPalette.shortcutBuildTint.copy(alpha = 0.18f) else QbSemanticPalette.shortcutBuildBg,
                    tint = QbSemanticPalette.shortcutBuildTint,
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
    iconBg: Color,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = KiyoriUiShapes.control,
        color = Color.Transparent,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier.size(36.dp).clip(KiyoriUiShapes.control).background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(19.dp))
            }
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, maxLines = 1)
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
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(56.dp).clip(KiyoriUiShapes.card).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.School,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(30.dp),
                )
            }
            Text("开始构建你的专属题库", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "支持高速导入标准 SQLite 题库文件（catalog.sqlite3）、Excel (.xlsx)、Word (.docx)、JSON/JSONL、CSV、ZIP 多级目录压缩包，以及手动录入与 AI 自动建库。",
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
private fun BreadcrumbBar(
    rootLabel: String,
    currentPath: String,
    onNavigate: (String) -> Unit,
) {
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
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        ) {
            Text(
                rootLabel,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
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
                color = if (idx == segments.lastIndex) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                border = if (idx == segments.lastIndex) null else BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            ) {
                Text(
                    seg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (idx == segments.lastIndex) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (idx == segments.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun LibraryEntryRow(entry: LibraryEntry, onClick: () -> Unit) {
    val progressFrac = if (entry.questionCount > 0) {
        (entry.answeredCount.toFloat() / entry.questionCount.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 仅文件夹显示图标；最终题集左对齐干净展示，不堆砌多余装饰图标
            if (entry.isFolder) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(KiyoriUiShapes.control)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    if (entry.isFolder) append("${entry.collectionCount} 份题集 · ")
                    append("${entry.questionCount} 题")
                    if (entry.answeredCount > 0) append(" · 已刷 ${entry.answeredCount}")
                    if (entry.wrongCount > 0) append(" · 错 ${entry.wrongCount}")
                }
                Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (entry.answeredCount > 0) {
                    LinearProgressIndicator(
                        progress = { progressFrac },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(KiyoriUiShapes.pill),
                        color = QbSemanticPalette.correctGreen,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                }
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
        }
    }
}

/** 分类导航：考试等宽标签（可展开/收起）→ 题库类型等宽标签（可展开/收起）→ 学科手风琴 → 逐级可展开/收起的子文件夹 → 带边框紧凑最小子选项。 */
@Composable
private fun CategoryNavigatorSection(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
) {
    var examsExpanded by rememberSaveable { mutableStateOf(true) }
    var kindsExpanded by rememberSaveable { mutableStateOf(true) }
    val expandedNestedFolders = remember(state.selectedCategoryExam, state.selectedCategoryKind) {
        mutableStateMapOf<String, Boolean>()
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            shape = KiyoriUiShapes.card,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        ) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 1. 顶层分类等宽多行标签（超过 1 行即可折叠/展开）
                EqualWidthTagGroup(
                    title = "顶层分类",
                    items = state.categoryRoots,
                    selectedName = state.selectedCategoryExam,
                    expanded = examsExpanded,
                    onToggleExpanded = { examsExpanded = !examsExpanded },
                    showCount = true,
                    onSelect = { root ->
                        if (root.isFolder) workspace.selectCategoryExam(root.name)
                        else workspace.openCollectionOutline(root.collectionId)
                    },
                )

                // 2. 二级题库类型等宽多行标签（超过 1 行即可折叠/展开）
                val folderKinds = state.categoryKinds.filter { it.isFolder }
                if (folderKinds.isNotEmpty()) {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    EqualWidthTagGroup(
                        title = "题库类型",
                        items = folderKinds,
                        selectedName = state.selectedCategoryKind,
                        expanded = kindsExpanded,
                        onToggleExpanded = { kindsExpanded = !kindsExpanded },
                        showCount = true,
                        onSelect = { kind -> workspace.selectCategoryKind(kind.name) },
                    )
                }
            }
        }

        // 3. 学科 / 三级分支纵向折叠手风琴 + 逐级子目录折叠（包含最后一级文件夹展开/收起）
        state.categorySubjects.forEach { subject ->
            if (!subject.isFolder) {
                CategoryLeafOptionCard(
                    name = subject.name,
                    questionCount = subject.questionCount,
                    answeredCount = subject.answeredCount,
                    onClick = { workspace.openCollectionOutline(subject.collectionId) },
                )
            } else {
                val expanded = subject.path in state.expandedSubjectNodes
                val children = state.expandedSubjectNodes[subject.path].orEmpty()
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        if (expanded) 1.dp else 0.75.dp,
                        if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    ),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { workspace.toggleCategorySubject(subject.path) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(KiyoriUiShapes.small)
                                    .background(
                                        if (expanded) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (expanded) "−" else "+",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    subject.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${subject.collectionCount} 份题集 · ${subject.questionCount} 题" +
                                        if (subject.answeredCount > 0) " · 已刷 ${subject.answeredCount}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = if (expanded) "收起" else "展开",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        if (expanded) {
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                RenderTreeNodes(
                                    nodes = children,
                                    depth = 0,
                                    expandedNestedFolders = expandedNestedFolders,
                                    onToggleFolder = { folderPath ->
                                        val cur = expandedNestedFolders[folderPath] ?: false
                                        expandedNestedFolders[folderPath] = !cur
                                    },
                                    onOpenCollection = { workspace.openCollectionOutline(it) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EqualWidthTagGroup(
    title: String,
    items: List<LibraryEntry>,
    selectedName: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    showCount: Boolean,
    onSelect: (LibraryEntry) -> Unit,
) {
    // 每行 2 项；收起时固定展示 1 行（且确保当前选中项可见）
    val maxCollapsed = 2
    val visible = if (expanded || items.size <= maxCollapsed) {
        items
    } else {
        val base = items.take(maxCollapsed).toMutableList()
        val sel = items.firstOrNull { it.name == selectedName }
        if (sel != null && base.none { it.name == selectedName }) {
            base[base.lastIndex] = sel
        }
        base
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            if (items.size > maxCollapsed) {
                Surface(
                    onClick = onToggleExpanded,
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            if (expanded) "收起" else "展开 (${items.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                        Icon(
                            if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
        visible.chunked(2).forEach { rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowItems.forEach { entry ->
                    val selected = entry.name == selectedName
                    Surface(
                        onClick = { onSelect(entry) },
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            if (selected) 1.1.dp else 0.75.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (showCount) {
                                Text(
                                    text = "${entry.collectionCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp),
                                )
                            }
                        }
                    }
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CategoryLeafOptionCard(
    name: String,
    questionCount: Int,
    answeredCount: Int = 0,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.padding(start = 8.dp),
            ) {
                Text(
                    text = if (answeredCount > 0) "$answeredCount/$questionCount 题" else "$questionCount 题",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }
    }
}

@Composable
private fun RenderTreeNodes(
    nodes: List<LibraryTreeNode>,
    depth: Int,
    expandedNestedFolders: Map<String, Boolean>,
    onToggleFolder: (String) -> Unit,
    onOpenCollection: (String) -> Unit,
) {
    // 每一级嵌套文件夹（包含最后一级文件夹）均支持独立展开与收起；最小子选项统一带清晰边框与紧凑间距
    val indentDp = (depth * 8).coerceAtMost(24).dp
    nodes.forEach { node ->
        if (node.isFolder) {
            val isFolderExpanded = expandedNestedFolders[node.path] ?: false
            Surface(
                shape = KiyoriUiShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    0.8.dp,
                    if (isFolderExpanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                ),
                modifier = Modifier.fillMaxWidth().padding(start = indentDp),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleFolder(node.path) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(KiyoriUiShapes.extraSmall)
                                .background(
                                    if (isFolderExpanded) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (isFolderExpanded) "−" else "+",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isFolderExpanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = node.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${node.collectionCount} 份 · ${node.questionCount} 题",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            if (isFolderExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (isFolderExpanded) "收起" else "展开",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isFolderExpanded && node.children.isNotEmpty()) {
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            RenderTreeNodes(
                                nodes = node.children,
                                depth = depth + 1,
                                expandedNestedFolders = expandedNestedFolders,
                                onToggleFolder = onToggleFolder,
                                onOpenCollection = onOpenCollection,
                            )
                        }
                    }
                }
            }
        } else {
            CategoryLeafOptionCard(
                name = node.name,
                questionCount = node.questionCount,
                modifier = Modifier.padding(start = indentDp),
                onClick = { onOpenCollection(node.collectionId) },
            )
        }
    }
}

// ==================== Collection Outline (Matches library-desktop.png Mobile Adaptation) ====================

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
    var showAddQuestionDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    val pageBg = kiyoriSurfaceColors().groupedPage

    Column(Modifier.fillMaxSize().background(pageBg)) {
        QbTopBar(
            title = when (outline.savedKind) {
                "wrong" -> "${outline.collection.title}（错题）"
                "favorite" -> "${outline.collection.title}（收藏）"
                else -> outline.collection.title
            },
            subtitle = "${outline.collection.displayPath} · ${outline.items.size} 题",
            onBack = onBack,
            actions = {
                if (outline.savedKind.isBlank()) {
                    KiyoriTopBarIconButton(onClick = { showAddQuestionDialog = true }) {
                        Icon(Icons.Outlined.Add, contentDescription = "追加新题")
                    }
                    KiyoriTopBarIconButton(onClick = { showRenameDialog = true }) {
                        Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = "重命名或移动题集")
                    }
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 操作栏 + 完全等宽对齐的模式/排序双分段栏
            item(key = "outline-toolbar-card") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // 操作顺序固定：左「重置练习」 + 右主按钮「开始练习/快刷/测试/背题」
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = { showResetConfirm = true },
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.height(42.dp),
                            ) {
                                Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("重置练习")
                            }
                            Button(
                                onClick = { workspace.startPracticeFromOutline() },
                                enabled = orderedSlots.isNotEmpty(),
                                modifier = Modifier.weight(1f).height(42.dp),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("开始${mode.label.removeSuffix("模式")}", fontWeight = FontWeight.SemiBold)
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

                        // 模式分段栏（与下方排序分段栏总宽、列宽、高度、字号、圆角完全一致）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .clip(KiyoriUiShapes.control)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            PracticeMode.entries.forEach { m ->
                                OutlineSegmentedCell(
                                    label = m.label.removeSuffix("模式"),
                                    selected = mode == m,
                                    modifier = Modifier.weight(1f),
                                    onClick = { workspace.setOutlineMode(m) },
                                )
                            }
                        }

                        // 排序分段栏（当前激活题号/题型/年份仅右侧显示 ↑ / ↓，随机不显示附加文字且每次点击立即重排）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .clip(KiyoriUiShapes.control)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            OutlineSegmentedCell(
                                label = when (orderMode) {
                                    PracticeOrderMode.SEQUENTIAL -> "题号 ↑"
                                    PracticeOrderMode.POSITION_DESC -> "题号 ↓"
                                    else -> "题号"
                                },
                                selected = orderMode == PracticeOrderMode.SEQUENTIAL || orderMode == PracticeOrderMode.POSITION_DESC,
                                modifier = Modifier.weight(1f),
                                onClick = { workspace.selectOutlineSortButton("position") },
                            )
                            OutlineSegmentedCell(
                                label = when (orderMode) {
                                    PracticeOrderMode.TYPE -> "题型 ↑"
                                    PracticeOrderMode.TYPE_DESC -> "题型 ↓"
                                    else -> "题型"
                                },
                                selected = orderMode == PracticeOrderMode.TYPE || orderMode == PracticeOrderMode.TYPE_DESC,
                                modifier = Modifier.weight(1f),
                                onClick = { workspace.selectOutlineSortButton("type") },
                            )
                            OutlineSegmentedCell(
                                label = when (orderMode) {
                                    PracticeOrderMode.YEAR_DESC -> "年份 ↓"
                                    PracticeOrderMode.YEAR_ASC -> "年份 ↑"
                                    else -> "年份"
                                },
                                selected = orderMode == PracticeOrderMode.YEAR_DESC || orderMode == PracticeOrderMode.YEAR_ASC,
                                modifier = Modifier.weight(1f),
                                onClick = { workspace.selectOutlineSortButton("year") },
                            )
                            OutlineSegmentedCell(
                                label = "随机",
                                selected = orderMode == PracticeOrderMode.RANDOM,
                                modifier = Modifier.weight(1f),
                                onClick = { workspace.selectOutlineSortButton("random") },
                            )
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = mode.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "已答 ${outline.answeredCount} · 正确 ${outline.correctCount} · 错误 ${outline.wrongCount} · 未答 ${outline.unansweredCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }

            // 题号网格：题型排序按题型分组（带彩色圆点 + 题型名 + 题数），其他顺序平铺完整排列
            if (orderMode == PracticeOrderMode.TYPE || orderMode == PracticeOrderMode.TYPE_DESC) {
                val grouped = orderedSlots.groupBy { it.typeLabel }.entries.toList()
                grouped.forEachIndexed { idx, (typeLabel, slots) ->
                    item(key = "group:$typeLabel") {
                        OutlineSlotGroupCard(
                            title = typeLabel,
                            count = slots.size,
                            dotColor = QbSemanticPalette.typeDotColors[idx % QbSemanticPalette.typeDotColors.size],
                            slots = slots,
                            onSelectSlot = { workspace.startPracticeFromOutline(it.occurrenceId) },
                        )
                    }
                }
            } else {
                item(key = "flat-slots") {
                    OutlineSlotGroupCard(
                        title = orderMode.label,
                        count = orderedSlots.size,
                        dotColor = MaterialTheme.colorScheme.primary,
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

    if (showAddQuestionDialog) {
        QbQuestionEditorDialog(
            question = null,
            collectionIdForNew = outline.collection.collectionId,
            workspace = workspace,
            onDismiss = { showAddQuestionDialog = false },
        )
    }

    if (showRenameDialog) {
        var newTitle by remember { mutableStateOf(outline.collection.title) }
        var newExam by remember { mutableStateOf(outline.collection.exam) }
        var newKind by remember { mutableStateOf(outline.collection.collectionKind) }
        var newSubject by remember { mutableStateOf(outline.collection.subject) }
        KiyoriAlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("重命名 / 移动题集") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KiyoriOutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("题集名称 *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = newExam,
                        onValueChange = { newExam = it },
                        label = { Text("顶层分类 / 考试") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = newKind,
                        onValueChange = { newKind = it },
                        label = { Text("题库类型（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = newSubject,
                        onValueChange = { newSubject = it },
                        label = { Text("学科（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            dismissButton = { KiyoriDialogDismissButton("取消", onClick = { showRenameDialog = false }) },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = "保存",
                    enabled = newTitle.isNotBlank(),
                    onClick = {
                        workspace.renameOrMoveCollection(
                            collectionId = outline.collection.collectionId,
                            newTitle = newTitle,
                            newExam = newExam,
                            newKind = newKind,
                            newSubject = newSubject,
                        )
                        showRenameDialog = false
                    },
                )
            },
        )
    }
}

@Composable
private fun OutlineSegmentedCell(
    label: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxSize(),
        shape = KiyoriUiShapes.small,
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = if (selected) 1.dp else 0.dp,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
    count: Int,
    dotColor: Color,
    slots: List<OutlineQuestionSlot>,
    onSelectSlot: (OutlineQuestionSlot) -> Unit,
) {
    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("$count 题", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                slots.forEach { slot ->
                    val (bg, border, fg) = when {
                        slot.lastResult == 1 -> Triple(QbSemanticPalette.correctGreenBg, QbSemanticPalette.correctGreenBorder, QbSemanticPalette.correctGreen)
                        slot.lastResult == 0 -> Triple(QbSemanticPalette.wrongRedBg, QbSemanticPalette.wrongRedBorder, QbSemanticPalette.wrongRed)
                        slot.attempts > 0 -> Triple(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimaryContainer)
                        else -> Triple(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f), MaterialTheme.colorScheme.onSurface)
                    }
                    Surface(
                        onClick = { onSelectSlot(slot) },
                        shape = KiyoriUiShapes.control,
                        color = bg,
                        border = BorderStroke(0.9.dp, border),
                        modifier = Modifier.size(46.dp),
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            Text(
                                text = slot.collectionPosition.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = fg,
                                modifier = Modifier.align(Alignment.Center),
                            )
                            if (slot.isFavorite) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(QbSemanticPalette.warmGold),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==================== Personal Study Sub-Pages (Wrong / Favorites Dual View, Notes, History, Mock Exam) ====================

@Composable
internal fun StudyItemsSubPage(
    kind: String, // wrong | favorite
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    // 若用户从目录树点进了某份题集，则复用完整题号大纲页（支持 4 模式 + 4 排序 + 随机洗牌）
    val activeOutline = state.activeOutline
    if (activeOutline != null && activeOutline.savedKind == kind) {
        CollectionOutlineView(
            outline = activeOutline,
            mode = state.outlineMode,
            orderMode = state.outlineOrderMode,
            orderedSlots = state.outlineOrderedSlots,
            workspace = workspace,
            onBack = { workspace.closeCollectionOutline() },
        )
        return
    }

    val isWrong = kind == "wrong"
    val items = if (isWrong) state.wrongItems else state.favorites
    val title = if (isWrong) "错题本" else "收藏夹"
    var viewMode by rememberSaveable(kind) { mutableStateOf(0) } // 0=原路径目录树, 1=按时间平铺列表
    var showClearConfirm by remember { mutableStateOf(false) }
    var showMasteryDialog by remember { mutableStateOf(false) }
    val pageBg = kiyoriSurfaceColors().groupedPage

    Column(Modifier.fillMaxSize().background(pageBg)) {
        QbTopBar(
            title = title,
            subtitle = "共 ${items.size} 道题目" + if (isWrong && state.comfortSettings.wrongAutoRemoveStreak > 0) {
                " · 连续答对 ${state.comfortSettings.wrongAutoRemoveStreak} 次自动移出"
            } else "",
            onBack = {
                if (viewMode == 0 && workspace.navigateUpSavedFolder()) {
                    // handled
                } else {
                    onBack()
                }
            },
            actions = {
                if (isWrong) {
                    KiyoriTopBarIconButton(onClick = { showMasteryDialog = true }) {
                        Icon(Icons.Outlined.Tune, contentDescription = "掌握度自动移出设置")
                    }
                }
                if (items.isNotEmpty()) {
                    TextButton(onClick = { workspace.openSavedItemsSession(kind, PracticeMode.PRACTICE) }) {
                        Text("全部开刷")
                    }
                    KiyoriTopBarIconButton(onClick = { showClearConfirm = true }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "清空", tint = MaterialTheme.colorScheme.error)
                    }
                }
            },
        )

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (isWrong) "暂无错题记录，答错的题目会自动归档到这里" else "暂无收藏题目，刷题或搜题时可随时收藏",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            // 视图切换：原路径目录树 / 按时间列表
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .height(38.dp)
                    .clip(KiyoriUiShapes.control)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlineSegmentedCell(
                    label = "按原路径目录",
                    selected = viewMode == 0,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        viewMode = 0
                        workspace.openSavedFolder(kind, state.savedFolderPath)
                    },
                )
                OutlineSegmentedCell(
                    label = "按时间列表",
                    selected = viewMode == 1,
                    modifier = Modifier.weight(1f),
                    onClick = { viewMode = 1 },
                )
            }

            if (viewMode == 0) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.savedFolderPath.isNotBlank()) {
                        item(key = "saved-breadcrumb") {
                            BreadcrumbBar(
                                rootLabel = title,
                                currentPath = state.savedFolderPath,
                                onNavigate = { workspace.openSavedFolder(kind, it) },
                            )
                        }
                    }
                    items(state.savedLibraryEntries, key = { if (it.isFolder) "sdir:${it.path}" else "scol:${it.collectionId}" }) { entry ->
                        LibraryEntryRow(entry = entry) {
                            if (entry.isFolder) workspace.openSavedFolder(kind, entry.path)
                            else workspace.openCollectionOutline(entry.collectionId, savedKind = kind)
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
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
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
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
                                            Text("错 ${item.wrongCount} 次", style = MaterialTheme.typography.labelSmall, color = QbSemanticPalette.wrongRed, fontWeight = FontWeight.Medium)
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

    if (showClearConfirm) {
        KiyoriConfirmDialog(
            title = "清空全部$title？",
            message = "将移除$title 中的全部 ${items.size} 条记录，历史练习记录与题库本体不受影响。",
            confirmText = "确认清空",
            destructive = true,
            onConfirm = {
                showClearConfirm = false
                workspace.clearAllSavedItems(kind)
            },
            onDismiss = { showClearConfirm = false },
        )
    }

    if (showMasteryDialog) {
        val options = listOf(0, 1, 2, 3)
        KiyoriChoiceDialog(
            title = "错题自动移出规则",
            options = options,
            selected = state.comfortSettings.wrongAutoRemoveStreak,
            optionLabel = { v -> if (v == 0) "关闭（仅手动移出错题本）" else "连续答对 $v 次自动移出错题本" },
            onSelect = { v ->
                workspace.updateComfortSettings { it.copy(wrongAutoRemoveStreak = v) }
                showMasteryDialog = false
            },
            onDismiss = { showMasteryDialog = false },
        )
    }
}

@Composable
internal fun NotesSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(kiyoriSurfaceColors().groupedPage)) {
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
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(note.body, style = MaterialTheme.typography.bodyMedium)
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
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

    Column(Modifier.fillMaxSize().background(kiyoriSurfaceColors().groupedPage)) {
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
                    border = BorderStroke(0.75.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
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
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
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

// ==================== Smart Mock Exam Assembler Sub-Page ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MockExamSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    var title by remember { mutableStateOf("专属模拟考卷") }
    var selectedExam by remember { mutableStateOf("") }
    var selectedSubject by remember { mutableStateOf("") }
    val selectedCollectionIds = remember { mutableStateListOf<String>() }
    var scope by remember { mutableStateOf("all") } // all | unanswered | wrong_first | favorite
    var mode by remember { mutableStateOf(PracticeMode.TEST) }
    var useTypeQuotas by remember { mutableStateOf(false) }
    var totalCountText by remember { mutableStateOf("30") }
    val typeQuotas = remember { mutableStateMapOf<String, String>() }

    val availableExams = remember(state.allCollections) {
        state.allCollections.map { it.exam }.filter { it.isNotBlank() }.distinct()
    }
    val availableSubjects = remember(state.allCollections, selectedExam) {
        state.allCollections
            .filter { selectedExam.isBlank() || it.exam == selectedExam }
            .map { it.subject }.filter { it.isNotBlank() }.distinct()
    }
    val matchingCollections = remember(state.allCollections, selectedExam, selectedSubject) {
        state.allCollections.filter { c ->
            (selectedExam.isBlank() || c.exam == selectedExam) &&
                (selectedSubject.isBlank() || c.subject == selectedSubject)
        }
    }
    val availableTypes = remember(state.catalogStats.byQuestionType) {
        state.catalogStats.byQuestionType.keys.toList()
    }

    Column(Modifier.fillMaxSize().background(kiyoriSurfaceColors().groupedPage)) {
        QbTopBar(title = "智能组卷 / 模拟考场", subtitle = "跨学科自定义题量与题型配额，一键开考", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "mock-basic") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        KiyoriOutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("模拟卷名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("开考模式", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .clip(KiyoriUiShapes.control)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            PracticeMode.entries.forEach { m ->
                                OutlineSegmentedCell(
                                    label = m.label.removeSuffix("模式"),
                                    selected = mode == m,
                                    modifier = Modifier.weight(1f),
                                    onClick = { mode = m },
                                )
                            }
                        }
                        Text("抽题策略", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("all" to "全部题目", "unanswered" to "仅未做题", "wrong_first" to "优先错题", "favorite" to "仅收藏题").forEachIndexed { idx, (k, label) ->
                                QbFilterChipBox(
                                    label = label,
                                    selected = scope == k,
                                    accentColor = QbSemanticPalette.filterChipColors[idx % QbSemanticPalette.filterChipColors.size],
                                    onClick = { scope = k },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "mock-scope") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("选择抽题范围（留空则覆盖全库）", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        if (availableExams.isNotEmpty()) {
                            Text("按分类 / 考试", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                QbFilterChipBox("全部", selectedExam.isBlank(), QbSemanticPalette.filterChipColors[0]) {
                                    selectedExam = ""
                                    selectedSubject = ""
                                    selectedCollectionIds.clear()
                                }
                                availableExams.take(12).forEachIndexed { idx, ex ->
                                    QbFilterChipBox(ex, selectedExam == ex, QbSemanticPalette.filterChipColors[(idx + 1) % 4]) {
                                        selectedExam = if (selectedExam == ex) "" else ex
                                        selectedSubject = ""
                                        selectedCollectionIds.clear()
                                    }
                                }
                            }
                        }
                        if (availableSubjects.isNotEmpty()) {
                            Text("按学科", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                QbFilterChipBox("全部学科", selectedSubject.isBlank(), QbSemanticPalette.filterChipColors[0]) {
                                    selectedSubject = ""
                                    selectedCollectionIds.clear()
                                }
                                availableSubjects.take(16).forEachIndexed { idx, subj ->
                                    QbFilterChipBox(subj, selectedSubject == subj, QbSemanticPalette.filterChipColors[(idx + 1) % 4]) {
                                        selectedSubject = if (selectedSubject == subj) "" else subj
                                        selectedCollectionIds.clear()
                                    }
                                }
                            }
                        }
                        if (matchingCollections.isNotEmpty()) {
                            Text(
                                "精确勾选指定题集（可选，已选 ${selectedCollectionIds.size}/${matchingCollections.size}）",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                matchingCollections.take(12).forEach { col ->
                                    val checked = col.collectionId in selectedCollectionIds
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(KiyoriUiShapes.small)
                                            .clickable {
                                                if (checked) selectedCollectionIds.remove(col.collectionId)
                                                else selectedCollectionIds.add(col.collectionId)
                                            }
                                            .padding(vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Checkbox(checked = checked, onCheckedChange = {
                                            if (it) selectedCollectionIds.add(col.collectionId)
                                            else selectedCollectionIds.remove(col.collectionId)
                                        })
                                        Column(Modifier.weight(1f)) {
                                            Text(col.title, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${col.questionCount} 题", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                                if (matchingCollections.size > 12) {
                                    Text("还有 ${matchingCollections.size - 12} 份题集，不单独勾选时将自动纳入当前分类/学科全部题集", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            item(key = "mock-quota") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("题量与题型配额", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { useTypeQuotas = !useTypeQuotas }) {
                                Text(if (useTypeQuotas) "改用总题量" else "按题型精细配额")
                            }
                        }
                        if (!useTypeQuotas) {
                            KiyoriOutlinedTextField(
                                value = totalCountText,
                                onValueChange = { totalCountText = it.filter(Char::isDigit) },
                                label = { Text("抽题总题量 (1–300)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(10, 20, 30, 50, 100, 165).forEach { preset ->
                                    Surface(
                                        onClick = { totalCountText = preset.toString() },
                                        shape = KiyoriUiShapes.small,
                                        color = if (totalCountText == preset.toString()) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                    ) {
                                        Text("${preset}题", modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        } else {
                            if (availableTypes.isEmpty()) {
                                Text("当前题库暂无可用题型", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                availableTypes.forEach { t ->
                                    val available = state.catalogStats.byQuestionType[t] ?: 0
                                    KiyoriOutlinedTextField(
                                        value = typeQuotas[t].orEmpty(),
                                        onValueChange = { typeQuotas[t] = it.filter(Char::isDigit) },
                                        label = { Text("$t 题数（全库共 $available 题）") },
                                        placeholder = { Text("0 表示不抽此题型") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "mock-launch") {
                Button(
                    onClick = {
                        val parsedQuotas = if (useTypeQuotas) {
                            typeQuotas.mapNotNull { (k, v) ->
                                val n = v.toIntOrNull() ?: 0
                                if (n > 0) k to n else null
                            }.toMap()
                        } else emptyMap()
                        workspace.startMockExam(
                            MockExamConfig(
                                title = title.trim().ifBlank { "智能模拟考卷" },
                                collectionIds = selectedCollectionIds.toList(),
                                examFilter = selectedExam,
                                subjectFilter = selectedSubject,
                                scope = scope,
                                totalCount = (totalCountText.toIntOrNull() ?: 30).coerceIn(1, 300),
                                typeQuotas = parsedQuotas,
                                mode = mode,
                            ),
                            onStarted = onBack,
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("一键生成模拟卷并开始", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
