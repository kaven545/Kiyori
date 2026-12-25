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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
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
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.DayOfWeek
import java.time.LocalDate
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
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
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriChoiceDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriEmptyState
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriTopBarActionPill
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
    // 将列表滚动状态提升至大纲判断之上，确保进入题集大纲再返回后精准保留滚动位置
    val dirListState = rememberLazyListState()
    val catListState = rememberLazyListState()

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

    var showGoalsDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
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
                    KiyoriTopBarActionPill(
                        label = "组卷",
                        icon = Icons.AutoMirrored.Outlined.Assignment,
                        onClick = { onOpenSubPage(StudySubPage.MOCK_EXAM) },
                        modifier = Modifier.padding(end = 4.dp),
                    )
                }
                // 精致紧凑的 目录 / 分类 分段切换器
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = kiyoriMistBackdropColors().sunkenFill,
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    Row(Modifier.padding(2.5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        BrowseStyleToggleChip(
                            label = "目录",
                            icon = Icons.Outlined.GridView,
                            selected = state.browseStyle == LibraryBrowseStyle.DIRECTORY,
                            onClick = { workspace.setBrowseStyle(LibraryBrowseStyle.DIRECTORY) },
                        )
                        BrowseStyleToggleChip(
                            label = "分类",
                            icon = Icons.AutoMirrored.Outlined.FormatListBulleted,
                            selected = state.browseStyle == LibraryBrowseStyle.CATEGORY,
                            onClick = { workspace.setBrowseStyle(LibraryBrowseStyle.CATEGORY) },
                        )
                    }
                }
            },
        )

        val activeListState = if (state.browseStyle == LibraryBrowseStyle.DIRECTORY) dirListState else catListState
        val bottomClearance = com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance.current
        LazyColumn(
            state = activeListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 12.dp + bottomClearance),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶部统计卡 + 独立五学习入口卡（还原设计稿层级，支持首页直达「设置目标」）
            item(key = "today-summary-and-shortcuts") {
                TodaySummaryAndQuickEntriesCard(
                    summary = state.todaySummary,
                    onOpenSubPage = onOpenSubPage,
                    onEditGoals = { showGoalsDialog = true },
                )
            }

            if (!state.catalogLoaded) {
                item(key = "library-loading") {
                    KiyoriGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(24.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (state.initializationError == null) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                Text("正在读取题库…", style = MaterialTheme.typography.bodyMedium)
                            } else {
                                Text(state.initializationError, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                                TextButton(
                                    onClick = { workspace.initializeAsync() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) { Text("重试") }
                            }
                        }
                    }
                }
            } else if (state.allCollections.isEmpty()) {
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
                } else {
                    item(key = "all-banks-label") {
                        Text(
                            text = "全部题库",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp, top = 2.dp).semantics { heading() },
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
                // 分类导航：顶层分类两列勾选卡片（可折叠）→ 题库类型两列勾选卡片（可折叠）→ 学科手风琴 → 逐级子文件夹 → 紧凑双行章节选项
                item(key = "category-navigator") {
                    CategoryNavigatorSection(
                        state = state,
                        workspace = workspace,
                    )
                }
            }
        }
    }

    if (showGoalsDialog) {
        val goals = state.todaySummary?.goals
        var qTargetText by remember(goals) { mutableStateOf((goals?.dailyQuestionTarget ?: 20).toString()) }
        var dTargetText by remember(goals) { mutableStateOf((goals?.dailyDurationTargetMinutes ?: 30).toString()) }
        KiyoriAlertDialog(
            onDismissRequest = { showGoalsDialog = false },
            title = { Text("设置每日学习目标") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    KiyoriOutlinedTextField(
                        value = qTargetText,
                        onValueChange = { qTargetText = it.filter(Char::isDigit).take(4) },
                        label = { Text("每日做题目标（题）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = dTargetText,
                        onValueChange = { dTargetText = it.filter(Char::isDigit).take(3) },
                        label = { Text("每日学习时长目标（分钟）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            dismissButton = { KiyoriDialogDismissButton("取消", onClick = { showGoalsDialog = false }) },
            confirmButton = {
                KiyoriDialogConfirmButton("保存", onClick = {
                    val qVal = (qTargetText.toIntOrNull() ?: 20).coerceIn(5, 1000)
                    val dVal = (dTargetText.toIntOrNull() ?: 30).coerceIn(5, 480)
                    workspace.updateStudyGoals(qVal, dVal)
                    showGoalsDialog = false
                })
            },
        )
    }
}

@Composable
private fun BrowseStyleToggleChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val chipShape = KiyoriUiShapes.small
    Surface(
        shape = chipShape,
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .clip(chipShape)
                .clickable(onClick = onClick)
                .heightIn(min = 34.dp)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

/** 还原设计稿双卡层次：上「今日统计（五指标 + 双无圆点进度条 + 近 7 日活跃条 + 设置目标）」+ 下独立「五快捷入口白卡」。 */
@Composable
private fun TodaySummaryAndQuickEntriesCard(
    summary: TodayStudySummary?,
    onOpenSubPage: (StudySubPage) -> Unit,
    onEditGoals: () -> Unit,
) {
    val answered = summary?.todayAnswered ?: 0
    val qTarget = (summary?.goals?.dailyQuestionTarget ?: 20).coerceAtLeast(1)
    val duration = summary?.todayDurationMinutes ?: 0
    val dTarget = (summary?.goals?.dailyDurationTargetMinutes ?: 30).coerceAtLeast(1)
    val accuracy = if (answered > 0) ((summary?.todayCorrect ?: 0) * 100 / answered) else 0
    val estimatedScore = if (answered > 0) accuracy else 0
    val streak = summary?.streakDays ?: 0
    val qProgress = (answered.toFloat() / qTarget.toFloat()).coerceIn(0f, 1f)
    val dProgress = (duration.toFloat() / dTarget.toFloat()).coerceIn(0f, 1f)
    val isDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val mist = kiyoriMistBackdropColors()
    val cardBg = mist.cardFill
    val cardBorder = mist.cardHairline

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 卡片一：今日统计 + 五核心指标 + 双进度条 + 近 7 日
        Surface(
            shape = KiyoriUiShapes.card,
            color = cardBg,
            border = BorderStroke(0.6.dp, cardBorder),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(
                            "今日统计",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        summary?.updatedAt?.takeIf { it.isNotBlank() }?.let { t ->
                            Text("更新 $t", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(KiyoriUiShapes.control)
                            .clickable(onClick = onEditGoals)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "设置目标",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                // 五项核心统计指标（对齐 1.jpg 比例）
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "$estimatedScore",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    "预估分",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    TodayMetricCell(value = "${duration}m", label = "答题时长", modifier = Modifier.weight(1f))
                    TodayMetricCell(value = "$answered", label = "做题数量", modifier = Modifier.weight(1f))
                    TodayMetricCell(value = "$accuracy%", label = "总正确率", modifier = Modifier.weight(1f))
                    TodayMetricCell(value = "${streak}天", label = "连续学习", modifier = Modifier.weight(1f))
                }

                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                // 双进度条：每日题数 + 每日时长（无 M3 stop 圆点）
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("每日题数", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                            Text("$answered / $qTarget", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        QbLinearProgressBar(
                            progress = qProgress,
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(KiyoriUiShapes.pill),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("每日时长", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                            Text("$duration / $dTarget 分钟", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        QbLinearProgressBar(
                            progress = dProgress,
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(KiyoriUiShapes.pill),
                            color = QbSemanticPalette.correctGreen,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                    }
                }

                // 近 7 日活跃条（直接消费数据库已算好的 trend7Days）
                val trend = summary?.trend7Days.orEmpty()
                if (trend.isNotEmpty()) {
                    val maxAnswered = trend.maxOfOrNull { it.answeredCount }?.coerceAtLeast(1) ?: 1
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("近 7 日", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text("按本地时间统计", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            trend.forEachIndexed { idx, pt ->
                                val isToday = idx == trend.lastIndex
                                val weekdayLabel = formatWeekdayShort(pt.date, pt.label)
                                val frac = if (pt.answeredCount > 0) (pt.answeredCount.toFloat() / maxAnswered.toFloat()).coerceIn(0.25f, 1f) else 0f
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Box(
                                        modifier = Modifier.height(14.dp).fillMaxWidth(),
                                        contentAlignment = Alignment.BottomCenter,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(12.dp)
                                                .height(if (frac > 0f) (3f + 11f * frac).dp else 2.dp)
                                                .clip(KiyoriUiShapes.extraSmall)
                                                .background(
                                                    if (frac > 0f) MaterialTheme.colorScheme.primary.copy(alpha = if (isToday) 0.92f else 0.55f)
                                                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                                                ),
                                        )
                                    }
                                    Text(
                                        text = weekdayLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 卡片二：独立五学习入口白卡（列间极细竖分割线，与设计稿一致）
        Surface(
            shape = KiyoriUiShapes.card,
            color = cardBg,
            border = BorderStroke(0.6.dp, cardBorder),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QuickEntryTile(
                    icon = Icons.Outlined.ErrorOutline,
                    label = "错题",
                    count = summary?.wrongCount ?: 0,
                    iconBg = if (isDark) QbSemanticPalette.shortcutWrongTint.copy(alpha = 0.18f) else QbSemanticPalette.shortcutWrongBg,
                    tint = QbSemanticPalette.shortcutWrongTint,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.WRONG) },
                )
                VerticalDivider(modifier = Modifier.height(38.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                QuickEntryTile(
                    icon = Icons.Outlined.BookmarkBorder,
                    label = "收藏",
                    count = summary?.favoriteCount ?: 0,
                    iconBg = if (isDark) QbSemanticPalette.shortcutFavTint.copy(alpha = 0.18f) else QbSemanticPalette.shortcutFavBg,
                    tint = QbSemanticPalette.shortcutFavTint,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.FAVORITES) },
                )
                VerticalDivider(modifier = Modifier.height(38.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                QuickEntryTile(
                    icon = Icons.Outlined.EditNote,
                    label = "笔记",
                    count = summary?.noteCount ?: 0,
                    iconBg = if (isDark) QbSemanticPalette.shortcutNoteTint.copy(alpha = 0.18f) else QbSemanticPalette.shortcutNoteBg,
                    tint = QbSemanticPalette.shortcutNoteTint,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.NOTES) },
                )
                VerticalDivider(modifier = Modifier.height(38.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                QuickEntryTile(
                    icon = Icons.Outlined.History,
                    label = "记录",
                    count = summary?.totalSessionCount ?: 0,
                    iconBg = if (isDark) QbSemanticPalette.shortcutHistoryTint.copy(alpha = 0.18f) else QbSemanticPalette.shortcutHistoryBg,
                    tint = QbSemanticPalette.shortcutHistoryTint,
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenSubPage(StudySubPage.HISTORY) },
                )
                VerticalDivider(modifier = Modifier.height(38.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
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
private fun TodayMetricCell(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

private fun formatWeekdayShort(dateStr: String, fallback: String): String =
    runCatching {
        when (LocalDate.parse(dateStr).dayOfWeek) {
            DayOfWeek.MONDAY -> "一"
            DayOfWeek.TUESDAY -> "二"
            DayOfWeek.WEDNESDAY -> "三"
            DayOfWeek.THURSDAY -> "四"
            DayOfWeek.FRIDAY -> "五"
            DayOfWeek.SATURDAY -> "六"
            DayOfWeek.SUNDAY -> "日"
        }
    }.getOrElse { fallback }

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
    val tileShape = KiyoriUiShapes.control
    Column(
        modifier = modifier
            .clip(tileShape)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier.size(34.dp).clip(KiyoriUiShapes.control).background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
        }
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        Text(
            text = count?.toString() ?: "新建",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun EmptyLibraryOnboardingCard(
    busy: Boolean,
    onPickImportFile: () -> Unit,
    onLoadDemo: () -> Unit,
    onOpenBuilder: () -> Unit,
) {
    KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(22.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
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
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("导入题库")
                }
                FilledTonalButton(
                    onClick = onLoadDemo,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    shape = KiyoriUiShapes.control,
                ) {
                    Text("载入示例")
                }
            }
            OutlinedButton(
                onClick = onOpenBuilder,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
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
    val isDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val cardBg = kiyoriMistBackdropColors().cardFill
    val progressFrac = if (entry.questionCount > 0) {
        (entry.answeredCount.toFloat() / entry.questionCount.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val rowShape = KiyoriUiShapes.card

    Surface(
        shape = rowShape,
        color = cardBg,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(rowShape)
                .clickable(onClick = onClick)
                .padding(horizontal = 13.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 仅文件夹显示图标；最终题集左对齐干净展示，不堆砌多余装饰图标
            if (entry.isFolder) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(KiyoriUiShapes.control)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.5f else 0.65f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    if (entry.isFolder) append("${formatIntWithCommas(entry.collectionCount)} 份题集 · ")
                    append("${formatIntWithCommas(entry.questionCount)} 题")
                    if (entry.answeredCount > 0) append(" · 已刷 ${formatIntWithCommas(entry.answeredCount)}")
                    if (entry.wrongCount > 0) append(" · 错 ${formatIntWithCommas(entry.wrongCount)}")
                }
                Text(meta, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (entry.answeredCount > 0) {
                    QbLinearProgressBar(
                        progress = progressFrac,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp).height(3.dp).clip(KiyoriUiShapes.pill),
                        color = QbSemanticPalette.correctGreen,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    )
                }
            }
            Icon(Icons.Outlined.ChevronRight, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f))
        }
    }
}

/** 分类导航（深度还原设计稿）：带勾选方框的两列等宽顶层/题库标签（紧凑 7dp 行距，无 48dp 外扩）→ 学科手风琴 → 逐级可展开子文件夹 → 双行带边框紧凑章节选项。 */
@Composable
private fun CategoryNavigatorSection(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
) {
    val isDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val cardBg = kiyoriMistBackdropColors().cardFill
    val accentColor = MaterialTheme.colorScheme.primary
    var examsExpanded by rememberSaveable { mutableStateOf(true) }
    var kindsExpanded by rememberSaveable { mutableStateOf(true) }
    val expandedNestedFolders = state.expandedNestedCategoryFolders

    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Surface(
            shape = KiyoriUiShapes.card,
            color = cardBg,
            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.58f)),
        ) {
            Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // 顶部标题栏：分类导航 + 分类总数胶囊
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "分类导航",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() },
                    )
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = accentColor.copy(alpha = if (isDark) 0.2f else 0.10f),
                    ) {
                        Text(
                            text = "${state.categoryRoots.size} 个分类",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accentColor,
                        )
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // 1. 顶层分类两列等宽勾选标签（超过 1 行可收起/展开）
                EqualWidthTagGroup(
                    title = "顶层分类",
                    items = state.categoryRoots,
                    selectedName = state.selectedCategoryExam,
                    expanded = examsExpanded,
                    accentColor = accentColor,
                    onToggleExpanded = { examsExpanded = !examsExpanded },
                    onSelect = { root ->
                        if (root.isFolder) workspace.selectCategoryExam(root.name)
                        else workspace.openCollectionOutline(root.collectionId)
                    },
                )

                // 2. 二级题库类型两列等宽勾选标签（超过 1 行可收起/展开）
                val folderKinds = state.categoryKinds.filter { it.isFolder }
                if (folderKinds.isNotEmpty()) {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    EqualWidthTagGroup(
                        title = "题库类型",
                        items = folderKinds,
                        selectedName = state.selectedCategoryKind,
                        expanded = kindsExpanded,
                        accentColor = accentColor,
                        onToggleExpanded = { kindsExpanded = !kindsExpanded },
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
                    color = cardBg,
                    border = BorderStroke(
                        if (expanded) 0.9.dp else 0.65.dp,
                        if (expanded) accentColor.copy(alpha = 0.42f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.62f),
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
                                    .size(24.dp)
                                    .clip(KiyoriUiShapes.small)
                                    .background(
                                        if (expanded) accentColor.copy(alpha = if (isDark) 0.25f else 0.12f)
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (expanded) "−" else "+",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (expanded) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    subject.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${formatIntWithCommas(subject.collectionCount)} 份题集 · ${formatIntWithCommas(subject.questionCount)} 题" +
                                        if (subject.answeredCount > 0) " · 已刷 ${formatIntWithCommas(subject.answeredCount)}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                contentDescription = if (expanded) "收起" else "展开",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        if (expanded) {
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                RenderTreeNodes(
                                    nodes = children,
                                    depth = 0,
                                    expandedNestedFolders = expandedNestedFolders,
                                    onToggleFolder = { folderPath ->
                                        workspace.toggleNestedCategoryFolder(folderPath)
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
    accentColor: Color,
    onToggleExpanded: () -> Unit,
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

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (items.size > maxCollapsed) {
                val toggleShape = KiyoriUiShapes.small
                Row(
                    modifier = Modifier
                        .clip(toggleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable(onClick = onToggleExpanded)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        if (expanded) "收起" else "展开 (${items.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Icon(
                        if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        visible.chunked(2).forEach { rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { entry ->
                    QbFilterChipBox(
                        label = entry.name,
                        selected = entry.name == selectedName,
                        accentColor = accentColor,
                        modifier = Modifier.weight(1f),
                        onClick = { onSelect(entry) },
                    )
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
    val shape = KiyoriUiShapes.control
    val mist = kiyoriMistBackdropColors()
    Surface(
        shape = shape,
        color = mist.cardFill,
        border = BorderStroke(0.65.dp, mist.cardHairline),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (answeredCount > 0) "${formatIntWithCommas(questionCount)} 题 · 已刷 ${formatIntWithCommas(answeredCount)}"
                    else "${formatIntWithCommas(questionCount)} 题",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                modifier = Modifier.padding(start = 8.dp).size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            )
        }
    }
}

@Composable
private fun RenderTreeNodes(
    nodes: List<LibraryTreeNode>,
    depth: Int,
    expandedNestedFolders: Set<String>,
    onToggleFolder: (String) -> Unit,
    onOpenCollection: (String) -> Unit,
) {
    val isDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val accentColor = MaterialTheme.colorScheme.primary
    // 每一级嵌套文件夹（包含最后一级文件夹）均支持独立展开与收起；最小子选项带细腻边框与 6dp 紧凑间距
    val indentDp = (depth * 6).coerceAtMost(18).dp
    nodes.forEach { node ->
        if (node.isFolder) {
            val isFolderExpanded = node.path in expandedNestedFolders
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(
                    0.7.dp,
                    if (isFolderExpanded) accentColor.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.68f),
                ),
                modifier = Modifier.fillMaxWidth().padding(start = indentDp),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleFolder(node.path) }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(KiyoriUiShapes.small)
                                .background(
                                    if (isFolderExpanded) accentColor.copy(alpha = if (isDark) 0.24f else 0.12f)
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (isFolderExpanded) "−" else "+",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (isFolderExpanded) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = node.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${node.collectionCount} 份",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            if (isFolderExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (isFolderExpanded) "收起" else "展开",
                            modifier = Modifier.size(17.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isFolderExpanded && node.children.isNotEmpty()) {
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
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

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
        QbTopBar(
            title = when (outline.savedKind) {
                "wrong" -> "错题题集"
                "favorite" -> "收藏题集"
                else -> "题集大纲"
            },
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

        val isDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
        val cardBg = kiyoriMistBackdropColors().cardFill
        val trackBg = MaterialTheme.colorScheme.surfaceContainerHigh
        val displayTitle = when (outline.savedKind) {
            "wrong" -> "${outline.collection.title}（错题）"
            "favorite" -> "${outline.collection.title}（收藏）"
            else -> outline.collection.title
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 像素级还原设计稿 1.jpg 顶部标题区：左大号题集标题 + 完整换行路径，右「重置练习」+「开始练习」双按钮
            item(key = "outline-hero-header") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = "${outline.collection.displayPath} · ${outline.items.size} 题",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        val resetShape = KiyoriUiShapes.control
                        Surface(
                            shape = resetShape,
                            color = cardBg,
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.78f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(resetShape)
                                    .clickable { showResetConfirm = true }
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 13.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "重置练习",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                        val startShape = KiyoriUiShapes.control
                        val startEnabled = orderedSlots.isNotEmpty()
                        Surface(
                            shape = startShape,
                            color = if (startEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(startShape)
                                    .clickable(enabled = startEnabled) { workspace.startPracticeFromOutline() }
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "开始${mode.label.removeSuffix("模式")}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (startEnabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            if (!outline.activeSessionId.isNullOrBlank()) {
                item(key = "outline-resume-banner") {
                    val resumeShape = KiyoriUiShapes.control
                    Surface(
                        shape = resumeShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDark) 0.45f else 0.62f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(resumeShape)
                                .clickable { workspace.resumePracticeSession(outline.activeSessionId) }
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "继续上次未完成的${outline.activeSessionMode?.label ?: "练习"}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Icon(
                                Icons.Outlined.ChevronRight,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }

            // 像素级还原设计稿 1.jpg 主白卡：48dp 扎实双分段栏 + 简洁单行统计 + 近正方形 6 列等宽题号网格
            item(key = "outline-toolbar-card") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = cardBg,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        // 模式分段栏（48dp 高 + 清晰浅灰槽 + 纯白高质感滑块）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(KiyoriUiShapes.control)
                                .background(trackBg)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            PracticeMode.entries.forEach { m ->
                                OutlineSegmentedCell(
                                    label = m.label,
                                    selected = mode == m,
                                    modifier = Modifier.weight(1f),
                                    onClick = { workspace.setOutlineMode(m) },
                                )
                            }
                        }

                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                        // 排序分段栏（与模式分段栏完全等宽、等高、等圆角）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(KiyoriUiShapes.control)
                                .background(trackBg)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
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

                        Text(
                            text = "已答 ${outline.answeredCount} · 正确 ${outline.correctCount} · 错误 ${outline.wrongCount} · 未答 ${outline.unansweredCount}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 1.dp),
                        )

                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.48f))

                        // 题号网格：统一在同卡内严格 6 列近正方形排列，左右边缘完全贴齐
                        if (orderedSlots.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = when (outline.savedKind) {
                                        "wrong" -> "当前题集下的错题已全部掌握并移出"
                                        "favorite" -> "当前题集下暂无已收藏题目"
                                        else -> "当前题集暂无题目，可点击右上角 + 追加新题"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else if (orderMode == PracticeOrderMode.TYPE || orderMode == PracticeOrderMode.TYPE_DESC) {
                            val grouped = orderedSlots.groupBy { it.typeLabel }.entries.toList()
                            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                grouped.forEachIndexed { idx, (typeLabel, slots) ->
                                    OutlineSlotGroupSection(
                                        title = typeLabel,
                                        count = slots.size,
                                        dotColor = QbSemanticPalette.typeDotColors[idx % QbSemanticPalette.typeDotColors.size],
                                        slots = slots,
                                        onSelectSlot = { workspace.startPracticeFromOutline(it.occurrenceId) },
                                    )
                                }
                            }
                        } else {
                            OutlineSlotGroupSection(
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
    val cellShape = KiyoriUiShapes.small
    Surface(
        modifier = modifier.fillMaxSize(),
        shape = cellShape,
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        shadowElevation = if (selected) 2.dp else 0.dp,
    ) {
        Box(
            Modifier.fillMaxSize().clip(cellShape).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 严格 6 列近正方形题号网格（像素级还原设计稿 1.jpg，无 M3 48dp 外扩，左右与卡片边界严丝合缝）。 */
@Composable
private fun OutlineSlotGroupSection(
    title: String,
    count: Int,
    dotColor: Color,
    slots: List<OutlineQuestionSlot>,
    onSelectSlot: (OutlineQuestionSlot) -> Unit,
) {
    val cellShape = KiyoriUiShapes.control
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Text("$count 题", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            slots.chunked(6).forEach { rowSlots ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowSlots.forEach { slot ->
                        val (bg, border, fg) = when {
                            slot.lastResult == 1 -> Triple(QbSemanticPalette.correctGreenBg, QbSemanticPalette.correctGreenBorder, QbSemanticPalette.correctGreen)
                            slot.lastResult == 0 -> Triple(QbSemanticPalette.wrongRedBg, QbSemanticPalette.wrongRedBorder, QbSemanticPalette.wrongRed)
                            slot.attempts > 0 -> Triple(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimaryContainer)
                            else -> Triple(
                                MaterialTheme.colorScheme.surfaceContainerLow,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.68f),
                                MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Surface(
                            shape = cellShape,
                            color = bg,
                            border = BorderStroke(0.75.dp, border),
                            modifier = Modifier.weight(1f).height(50.dp),
                        ) {
                            Box(
                                Modifier.fillMaxSize().clip(cellShape).clickable { onSelectSlot(slot) },
                            ) {
                                Text(
                                    text = slot.collectionPosition.toString(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                    color = fg,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                                if (slot.isFavorite) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(5.dp)
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(QbSemanticPalette.warmGold),
                                    )
                                }
                            }
                        }
                    }
                    repeat(6 - rowSlots.size) {
                        Spacer(Modifier.weight(1f))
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
    viewMode: Int,
    onViewModeChange: (Int) -> Unit,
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
    var showClearConfirm by remember { mutableStateOf(false) }
    var showMasteryDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
        QbTopBar(
            title = title,
            subtitle = "共 ${items.size} 道题目" + if (isWrong && state.comfortSettings.wrongAutoRemoveStreak > 0) {
                " · 连续答对 ${state.comfortSettings.wrongAutoRemoveStreak} 次自动移出"
            } else "",
            onBack = {
                if (items.isNotEmpty() && viewMode == 0 && workspace.navigateUpSavedFolder()) {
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
                KiyoriEmptyState(
                    title = if (isWrong) "暂无错题记录" else "暂无收藏题目",
                    message = if (isWrong) "答错的题目会自动归档到这里，方便针对性巩固" else "刷题或搜题时点击收藏，即可在此集中回顾",
                    icon = if (isWrong) Icons.Outlined.ErrorOutline else Icons.Outlined.BookmarkBorder,
                    tone = if (isWrong) KiyoriSemanticTone.RED else KiyoriSemanticTone.ORANGE,
                )
            }
        } else {
            // 视图切换：原路径目录树 / 按时间列表
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .height(48.dp)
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
                        onViewModeChange(0)
                        workspace.openSavedFolder(kind, state.savedFolderPath)
                    },
                )
                OutlineSegmentedCell(
                    label = "按时间列表",
                    selected = viewMode == 1,
                    modifier = Modifier.weight(1f),
                    onClick = { onViewModeChange(1) },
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
                        KiyoriGlassCard(
                            onClick = {
                                workspace.openSingleQuestionStudy(
                                    occurrenceId = item.occurrenceId,
                                    title = "$title · 第 ${item.collectionPosition} 题",
                                    mode = PracticeMode.PRACTICE,
                                    savedKind = kind,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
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
                                IconButton(
                                    onClick = {
                                        if (isWrong) workspace.removeWrongInSession(item.occurrenceId)
                                        else workspace.toggleFavoriteInSession(item.occurrenceId)
                                    },
                                    modifier = Modifier.size(48.dp),
                                ) {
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
    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
        QbTopBar(title = "我的笔记", subtitle = "共 ${state.notes.size} 条私有笔记", onBack = onBack)
        if (state.notes.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                KiyoriEmptyState(
                    title = "暂无题目笔记",
                    message = "可在刷题查看解析后记录个人心得与易错点",
                    icon = Icons.Outlined.EditNote,
                    tone = KiyoriSemanticTone.PURPLE,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.notes, key = { it.occurrenceId }) { note ->
                    KiyoriGlassCard(
                        onClick = {
                            workspace.openSingleQuestionStudy(
                                occurrenceId = note.occurrenceId,
                                title = "笔记 · 第 ${note.collectionPosition} 题",
                                mode = PracticeMode.MEMORIZE,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(14.dp),
                    ) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
    var archiveAllConfirm by remember { mutableStateOf(false) }
    var restoreAllConfirm by remember { mutableStateOf(false) }
    val unarchivedCount = remember(state.sessionHistory) { state.sessionHistory.count { it.archivedAt == null } }

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
        QbTopBar(
            title = "练习记录",
            subtitle = "恢复上次进度、复盘或归档管理",
            onBack = onBack,
            actions = {
                if (state.historyFilter == "archived" && state.sessionHistory.isNotEmpty()) {
                    TextButton(
                        onClick = { restoreAllConfirm = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("全部恢复")
                    }
                    TextButton(
                        onClick = { clearArchivedConfirm = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("清空归档", color = MaterialTheme.colorScheme.error)
                    }
                } else if (state.historyFilter != "archived" && unarchivedCount > 0) {
                    TextButton(
                        onClick = { archiveAllConfirm = true },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Outlined.Archive, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("全部归档")
                    }
                }
            },
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(listOf("all" to "全部", "active" to "进行中", "complete" to "已完成", "archived" to "已归档"), key = { it.first }) { (key, label) ->
                KiyoriCapsuleChip(
                    label = label,
                    selected = state.historyFilter == key,
                    onClick = { workspace.loadStudySubPageData(key) },
                    compact = true,
                )
            }
        }

        if (state.sessionHistory.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                KiyoriEmptyState(
                    title = "暂无此类练习记录",
                    message = "开始一次刷题或模拟考后，作答进度与成绩会保存在这里",
                    icon = Icons.Outlined.History,
                    tone = KiyoriSemanticTone.GREEN,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.sessionHistory, key = { it.sessionId }) { session ->
                    val archived = session.archivedAt != null
                    KiyoriGlassCard(
                        onClick = if (!archived) ({ workspace.resumePracticeSession(session.sessionId) }) else null,
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(14.dp),
                    ) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                                        TextButton(
                                            onClick = { workspace.archiveSession(session.sessionId, false) },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
                                            Icon(Icons.Outlined.Unarchive, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("恢复")
                                        }
                                        TextButton(
                                            onClick = { workspace.deleteArchivedSession(session.sessionId) },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
                                            Text("永久删除", color = MaterialTheme.colorScheme.error)
                                        }
                                    } else {
                                        TextButton(
                                            onClick = { workspace.archiveSession(session.sessionId, true) },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
                                            Icon(Icons.Outlined.Archive, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("归档")
                                        }
                                        TextButton(
                                            onClick = { workspace.resumePracticeSession(session.sessionId) },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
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

    if (archiveAllConfirm) {
        val scopeDesc = when (state.historyFilter) {
            "active" -> "全部进行中的"
            "complete" -> "全部已完成的"
            else -> "全部未归档的"
        }
        KiyoriConfirmDialog(
            title = "一键归档练习记录？",
            message = "将${scopeDesc}练习记录（当前列表共 $unarchivedCount 条）全部移入「已归档」。归档后可随时在「已归档」中恢复，收藏、错题、笔记与题库进度均不受影响。",
            confirmText = "全部归档",
            onConfirm = {
                archiveAllConfirm = false
                workspace.archiveAllSessions(state.historyFilter)
            },
            onDismiss = { archiveAllConfirm = false },
        )
    }

    if (restoreAllConfirm) {
        KiyoriConfirmDialog(
            title = "恢复全部已归档记录？",
            message = "将所有已归档的练习记录恢复至常规列表。",
            confirmText = "全部恢复",
            onConfirm = {
                restoreAllConfirm = false
                workspace.restoreAllArchivedSessions()
            },
            onDismiss = { restoreAllConfirm = false },
        )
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

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
        QbTopBar(title = "智能组卷 / 模拟考场", subtitle = "跨学科自定义题量与题型配额，一键开考", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "mock-basic") {
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        KiyoriOutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("模拟卷名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("开考模式", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(KiyoriUiShapes.control)
                                .background(kiyoriMistBackdropColors().sunkenFill)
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
                        Text("抽题策略", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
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
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("选择抽题范围（留空则覆盖全库）", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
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
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("题量与题型配额", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                            TextButton(
                                onClick = { useTypeQuotas = !useTypeQuotas },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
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
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                listOf(10, 20, 30, 50, 100, 165).forEach { preset ->
                                    KiyoriCapsuleChip(
                                        label = "${preset}题",
                                        selected = totalCountText == preset.toString(),
                                        onClick = { totalCountText = preset.toString() },
                                        compact = true,
                                    )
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
