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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind
import com.kiyori.app.ai.shell.KiyoriSettingsSelection
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionOption
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionSheet
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.toolbox.screens.questionbank.CollectionSummary
import com.kiyori.feature.toolbox.screens.questionbank.DailyTrendPoint
import com.kiyori.feature.toolbox.screens.questionbank.ImportPreviewReport
import com.kiyori.feature.toolbox.screens.questionbank.ImportRunSummary
import com.kiyori.feature.toolbox.screens.questionbank.LibraryEntry
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankParsers
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankVectorIndex
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.RawQuestionInput
import com.kiyori.feature.toolbox.screens.questionbank.StudySubPage
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriChoiceDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDetailDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriTextInputDialog
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard

internal enum class QbSettingsSubPage {
    HOME,
    BANK_MANAGER,
    IMPORT,
    INDEX_OPTIMIZATION,
    PRACTICE_PREFS,
    DATA_STORAGE,
}

@Composable
internal fun QuestionBankManageTab(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    activeSubPage: QbSettingsSubPage,
    onNavigateSubPage: (QbSettingsSubPage) -> Unit,
    onRegisterBackHandler: (() -> Boolean) -> () -> Unit,
    onBack: () -> Unit,
    onPickImportFile: () -> Unit,
    onOpenStudySubPage: (StudySubPage) -> Unit,
    onOpenCollectionInLibrary: (String) -> Unit,
) {
    KiyoriSettingsTheme {
        when (activeSubPage) {
            QbSettingsSubPage.HOME -> QbSettingsHomePage(
                state = state,
                workspace = workspace,
                onBack = onBack,
                onNavigateSubPage = onNavigateSubPage,
                onOpenStudySubPage = onOpenStudySubPage,
            )
            QbSettingsSubPage.BANK_MANAGER -> QbBankFolderManagerSubPage(
                state = state,
                workspace = workspace,
                onRegisterBackHandler = onRegisterBackHandler,
                onBack = { onNavigateSubPage(QbSettingsSubPage.HOME) },
                onOpenBuilder = { onOpenStudySubPage(StudySubPage.BUILDER) },
                onOpenImport = { onNavigateSubPage(QbSettingsSubPage.IMPORT) },
                onOpenCollectionInLibrary = onOpenCollectionInLibrary,
            )
            QbSettingsSubPage.IMPORT -> QbImportSubPage(
                state = state,
                workspace = workspace,
                onBack = { onNavigateSubPage(QbSettingsSubPage.HOME) },
                onPickImportFile = onPickImportFile,
            )
            QbSettingsSubPage.INDEX_OPTIMIZATION -> QbIndexOptimizationSubPage(
                state = state,
                workspace = workspace,
                onBack = { onNavigateSubPage(QbSettingsSubPage.HOME) },
            )
            QbSettingsSubPage.PRACTICE_PREFS -> QbPracticePrefsSubPage(
                state = state,
                workspace = workspace,
                onBack = { onNavigateSubPage(QbSettingsSubPage.HOME) },
            )
            QbSettingsSubPage.DATA_STORAGE -> QbDataStorageSubPage(
                state = state,
                workspace = workspace,
                onBack = { onNavigateSubPage(QbSettingsSubPage.HOME) },
            )
        }
    }
}

// ==================== 1. 设置主页（对齐软件「设置」视觉与分组架构） ====================

@Composable
private fun QbSettingsHomePage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
    onNavigateSubPage: (QbSettingsSubPage) -> Unit,
    onOpenStudySubPage: (StudySubPage) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val idxValue = when (state.searchIndexStatus.engine) {
        "fts5_native" -> "FTS5 已就绪"
        "fts4_ready" -> "已就绪"
        "fts4_building" -> "构建中 ${(state.searchIndexStatus.progressFraction * 100).toInt()}%"
        "fts4_paused" -> if (state.searchIndexStatus.indexedCount > 0) "已暂停" else "未构建"
        "fts4_pending" -> "待构建"
        else -> "空题库"
    }
    val fontLabel = when (state.comfortSettings.fontScaleLevel) {
        0 -> "小"
        2 -> "大"
        3 -> "特大"
        else -> "标准"
    }

    Column(Modifier.fillMaxSize().background(colors.pageBackground)) {
        QbTopBar(title = "设置", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.importBusy) {
                item(key = "home-import-busy") {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        ActiveImportTaskBanner(
                            progressText = state.importProgressText,
                            onCancel = { workspace.cancelImport() },
                        )
                    }
                }
            }

            if (state.searchIndexStatus.building || state.searchIndexStatus.engine == "fts4_pending") {
                item(key = "home-fts-progress") {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        QbSearchIndexProgressBanner(
                            status = state.searchIndexStatus,
                            onResume = { workspace.startBackgroundFtsIndex(reset = false) },
                            onPause = { workspace.pauseBackgroundFtsIndex() },
                            onCancel = { workspace.cancelBackgroundFtsIndex() },
                        )
                    }
                }
            }

            // 顶部紧凑数据概览卡
            item(key = "home-overview-strip") {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("本地题库概览", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    formatStorageBytes(state.storageStats.totalBytes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.secondaryText,
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatPill("规范题", state.catalogStats.totalQuestions.toString(), Modifier.weight(1f))
                                StatPill("原题记录", state.catalogStats.totalOccurrences.toString(), Modifier.weight(1f))
                                StatPill("题集", state.catalogStats.totalCollections.toString(), Modifier.weight(1f))
                                StatPill("题图", state.catalogStats.totalImages.toString(), Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 分组一：题库与内容管理
            item(key = "group-bank-content") {
                KiyoriSettingsGroupSection(
                    title = "题库与内容",
                    description = "按文件夹层级整理题库，支持整目录或按导入批次快速管理与清理",
                ) {
                    KiyoriSettingsRow(
                        title = "管理题库",
                        description = "按文件夹与导入批次浏览、重命名、移动、合并或批量删除",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.Folder,
                        iconTone = KiyoriSemanticTone.BLUE,
                        value = "${state.catalogStats.totalCollections} 份",
                        onClick = {
                            workspace.openManageFolder("")
                            onNavigateSubPage(QbSettingsSubPage.BANK_MANAGER)
                        },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "导入题库",
                        description = "导入 SQLite 题库文件、Excel、Word、JSON、CSV 或 ZIP 压缩包",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.FileUpload,
                        iconTone = KiyoriSemanticTone.GREEN,
                        value = if (state.importPreview != null) "有待确认" else "多格式",
                        onClick = { onNavigateSubPage(QbSettingsSubPage.IMPORT) },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "自建题库工作台",
                        description = "手动逐题录入、粘贴纯文本自动识别解析或 AI 辅助命题建库",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.LibraryAdd,
                        iconTone = KiyoriSemanticTone.PURPLE,
                        value = "新建 / 追加",
                        onClick = { onOpenStudySubPage(StudySubPage.BUILDER) },
                    )
                }
            }

            // 分组二：检索与索引优化
            item(key = "group-index-search") {
                KiyoriSettingsGroupSection(
                    title = "检索与索引",
                    description = "全文索引与向量索引均支持随时暂停、断点续建与取消",
                ) {
                    KiyoriSettingsRow(
                        title = "索引与搜索优化",
                        description = "管理本地全文索引与语义向量索引的构建、暂停、取消与服务配置",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.Speed,
                        iconTone = KiyoriSemanticTone.BLUE,
                        value = idxValue,
                        onClick = { onNavigateSubPage(QbSettingsSubPage.INDEX_OPTIMIZATION) },
                    )
                }
            }

            // 分组三：刷题与学习偏好
            item(key = "group-practice-prefs") {
                KiyoriSettingsGroupSection(
                    title = "学习体验",
                    description = "自定义刷题排版、切题手势、错题自动移出策略与每日学习目标",
                ) {
                    KiyoriSettingsRow(
                        title = "刷题与显示设置",
                        description = "字号缩放、滑动切题、快刷切题延迟、错题掌握度与学习目标",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.Tune,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        value = "字号 $fontLabel",
                        onClick = { onNavigateSubPage(QbSettingsSubPage.PRACTICE_PREFS) },
                    )
                }
            }

            // 分组四：数据与存储
            item(key = "group-data-storage") {
                KiyoriSettingsGroupSection(
                    title = "数据与存储",
                    description = "导出题库与个人学习记录，查看磁盘占用或一键清空题库数据",
                ) {
                    KiyoriSettingsRow(
                        title = "导出与存储管理",
                        description = "导出 JSONL / CSV、查看存储占用、清空全部题库或个人记录",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.Storage,
                        iconTone = KiyoriSemanticTone.GREEN,
                        value = formatStorageBytes(state.storageStats.totalBytes),
                        onClick = { onNavigateSubPage(QbSettingsSubPage.DATA_STORAGE) },
                    )
                }
            }
        }
    }
}

// ==================== 2. 子页面：题库管理（文件夹层级 + 导入来源批次管理） ====================

@Composable
private fun QbBankFolderManagerSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onRegisterBackHandler: (() -> Boolean) -> () -> Unit,
    onBack: () -> Unit,
    onOpenBuilder: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenCollectionInLibrary: (String) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    var managerTab by rememberSaveable { mutableStateOf(0) } // 0=按文件夹管理, 1=按导入来源管理
    var searchKeyword by rememberSaveable { mutableStateOf("") }
    var multiSelectMode by remember { mutableStateOf(false) }
    val selectedFolderPaths = remember { mutableStateListOf<String>() }
    val selectedCollectionIds = remember { mutableStateListOf<String>() }

    var renamingFolder by remember { mutableStateOf<LibraryEntry?>(null) }
    var deletingFolder by remember { mutableStateOf<LibraryEntry?>(null) }
    var renamingCollection by remember { mutableStateOf<CollectionSummary?>(null) }
    var deletingCollection by remember { mutableStateOf<CollectionSummary?>(null) }
    var deletingImportRun by remember { mutableStateOf<ImportRunSummary?>(null) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showClearAllCatalogConfirm by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        workspace.openManageFolder(state.manageFolderPath)
    }

    val collectionsById = remember(state.allCollections) {
        state.allCollections.associateBy { it.collectionId }
    }
    val trimmedQuery = searchKeyword.trim()
    val searchMatchedCols = remember(state.allCollections, trimmedQuery) {
        if (trimmedQuery.isEmpty()) emptyList()
        else state.allCollections.filter {
            it.title.contains(trimmedQuery, ignoreCase = true) ||
                it.displayPath.contains(trimmedQuery, ignoreCase = true)
        }
    }

    fun exitMultiSelect() {
        multiSelectMode = false
        selectedFolderPaths.clear()
        selectedCollectionIds.clear()
    }

    // 统一顶栏返回与系统返回优先级：退出多选 -> 清空搜索词 -> 文件夹模式下返回上级 -> 交回设置主页
    fun consumeManagerInternalBack(): Boolean = when {
        multiSelectMode -> {
            exitMultiSelect()
            true
        }
        managerTab == 0 && searchKeyword.isNotEmpty() -> {
            searchKeyword = ""
            true
        }
        managerTab == 0 && state.allCollections.isNotEmpty() && workspace.navigateUpManageFolder() -> true
        else -> false
    }

    DisposableEffect(Unit) {
        val unregister = onRegisterBackHandler { consumeManagerInternalBack() }
        onDispose { unregister() }
    }

    fun resolveBatchCollectionIds(): List<String> {
        val result = linkedSetOf<String>()
        result.addAll(selectedCollectionIds)
        selectedFolderPaths.forEach { folder ->
            val prefix = "$folder/"
            state.allCollections.forEach { col ->
                val dp = col.displayPath.trim('/')
                if (dp == folder || dp.startsWith(prefix)) result += col.collectionId
            }
        }
        return result.toList()
    }

    Column(Modifier.fillMaxSize().background(colors.pageBackground)) {
        QbTopBar(
            title = when {
                multiSelectMode -> "已选 ${selectedFolderPaths.size + selectedCollectionIds.size} 项"
                managerTab == 0 && state.manageFolderPath.isNotBlank() -> state.manageFolderPath.substringAfterLast('/')
                else -> "管理题库"
            },
            subtitle = when {
                multiSelectMode -> "勾选文件夹或题集进行批量删除"
                managerTab == 0 && state.manageFolderPath.isNotBlank() -> state.manageFolderPath
                else -> "${state.catalogStats.totalCollections} 份题集 · ${state.catalogStats.totalQuestions} 道题"
            },
            onBack = {
                if (!consumeManagerInternalBack()) {
                    onBack()
                }
            },
            actions = {
                if (multiSelectMode) {
                    val targetIds = resolveBatchCollectionIds()
                    TextButton(
                        onClick = { if (targetIds.isNotEmpty()) showBatchDeleteConfirm = true },
                        enabled = targetIds.isNotEmpty(),
                    ) {
                        Text("删除(${targetIds.size})", color = if (targetIds.isNotEmpty()) MaterialTheme.colorScheme.error else colors.secondaryText)
                    }
                    KiyoriTopBarIconButton(onClick = ::exitMultiSelect) {
                        Icon(Icons.Outlined.Close, contentDescription = "退出多选")
                    }
                } else {
                    if (state.allCollections.size >= 2) {
                        KiyoriTopBarIconButton(onClick = { showMergeDialog = true }) {
                            Icon(Icons.AutoMirrored.Outlined.MergeType, contentDescription = "合并题集")
                        }
                    }
                    if (state.allCollections.isNotEmpty() && managerTab == 0) {
                        TextButton(onClick = { multiSelectMode = true }) {
                            Text("多选")
                        }
                    }
                }
            },
        )

        // 视图切换：按文件夹管理 / 按导入批次管理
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
            ManageSegmentedTab("按文件夹管理", managerTab == 0, Modifier.weight(1f)) {
                managerTab = 0
                exitMultiSelect()
            }
            ManageSegmentedTab("按导入来源 (${state.importRuns.size})", managerTab == 1, Modifier.weight(1f)) {
                managerTab = 1
                exitMultiSelect()
            }
        }

        if (state.allCollections.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                        Text("暂无本地题库", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("你可以导入外部题库文件，或在建库工作台手动创建。", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onOpenImport, shape = KiyoriUiShapes.control) { Text("导入题库") }
                            OutlinedButton(onClick = onOpenBuilder, shape = KiyoriUiShapes.control) { Text("自建题库") }
                        }
                    }
                }
            }
        } else if (managerTab == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // 搜索筛选框
                item(key = "manager-search") {
                    KiyoriSearchField(
                        value = searchKeyword,
                        onValueChange = { searchKeyword = it },
                        placeholder = "搜索题集名称或目录路径…",
                        leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = if (searchKeyword.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchKeyword = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "清空", modifier = Modifier.size(18.dp))
                                }
                            }
                        } else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (trimmedQuery.isEmpty()) {
                    // 文件夹面包屑
                    if (state.manageFolderPath.isNotBlank()) {
                        item(key = "manager-breadcrumb") {
                            ManageFolderBreadcrumb(
                                currentPath = state.manageFolderPath,
                                onNavigate = { workspace.openManageFolder(it) },
                            )
                        }
                    }

                    // 严格按当前文件夹层级展示子文件夹和题集，绝不打乱混在一起
                    items(
                        state.manageFolderEntries,
                        key = { if (it.isFolder) "mdir:${it.path}" else "mcol:${it.collectionId}" },
                    ) { entry ->
                        if (entry.isFolder) {
                            val checked = entry.path in selectedFolderPaths
                            Surface(
                                onClick = {
                                    if (multiSelectMode) {
                                        if (checked) selectedFolderPaths.remove(entry.path) else selectedFolderPaths.add(entry.path)
                                    } else {
                                        workspace.openManageFolder(entry.path)
                                    }
                                },
                                shape = KiyoriUiShapes.card,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    if (checked) 1.2.dp else 0.7.dp,
                                    if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (multiSelectMode) {
                                        Icon(
                                            if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                            contentDescription = null,
                                            tint = if (checked) MaterialTheme.colorScheme.primary else colors.secondaryText,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(KiyoriUiShapes.control)
                                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(19.dp))
                                        }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(entry.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${entry.collectionCount} 份题集 · ${entry.questionCount} 题", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                                    }
                                    if (!multiSelectMode) {
                                        IconButton(onClick = { renamingFolder = entry }, modifier = Modifier.size(48.dp)) {
                                            Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = "重命名文件夹", modifier = Modifier.size(18.dp), tint = colors.secondaryText)
                                        }
                                        IconButton(onClick = { deletingFolder = entry }, modifier = Modifier.size(48.dp)) {
                                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除文件夹", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                                        }
                                        Icon(Icons.Outlined.ChevronRight, null, tint = colors.mutedIcon, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        } else {
                            val col = collectionsById[entry.collectionId]
                            val checked = entry.collectionId in selectedCollectionIds
                            ManageCollectionRowCard(
                                title = entry.name,
                                subtitle = "${entry.questionCount} 题" + if (entry.answeredCount > 0) " · 已刷 ${entry.answeredCount}" else "",
                                multiSelectMode = multiSelectMode,
                                checked = checked,
                                onClick = {
                                    if (multiSelectMode) {
                                        if (checked) selectedCollectionIds.remove(entry.collectionId) else selectedCollectionIds.add(entry.collectionId)
                                    } else {
                                        onOpenCollectionInLibrary(entry.collectionId)
                                    }
                                },
                                onRename = { col?.let { renamingCollection = it } },
                                onDelete = { col?.let { deletingCollection = it } },
                            )
                        }
                    }
                } else {
                    // 搜索匹配态
                    if (searchMatchedCols.isEmpty()) {
                        item(key = "manager-search-empty") {
                            Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                                Text("未找到匹配「$trimmedQuery」的题集", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                            }
                        }
                    } else {
                        items(searchMatchedCols.take(80), key = { "search:${it.collectionId}" }) { col ->
                            val checked = col.collectionId in selectedCollectionIds
                            ManageCollectionRowCard(
                                title = col.title,
                                subtitle = "${col.displayPath} · ${col.questionCount} 题",
                                multiSelectMode = multiSelectMode,
                                checked = checked,
                                onClick = {
                                    if (multiSelectMode) {
                                        if (checked) selectedCollectionIds.remove(col.collectionId) else selectedCollectionIds.add(col.collectionId)
                                    } else {
                                        onOpenCollectionInLibrary(col.collectionId)
                                    }
                                },
                                onRename = { renamingCollection = col },
                                onDelete = { deletingCollection = col },
                            )
                        }
                    }
                }

                // 底部快捷清空全部题库入口
                item(key = "manager-footer-clear") {
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { showClearAllCatalogConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.control,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("一键清空全部本地题库 (${state.catalogStats.totalCollections} 份)")
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        } else {
            // 按导入来源批次管理：支持将整个导入的 catalog.sqlite3 或 ZIP 批次一键全部删除
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "runs-hint") {
                    Text(
                        "按来源批次管理题库。导入的 SQLite 题库文件或批量压缩包可在此整批一键删除，无需逐个清理文件夹。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
                items(state.importRuns, key = { it.runId }) { run ->
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(KiyoriUiShapes.control)
                                    .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Inventory2, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(20.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(run.sourceName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${run.collectionCount} 份题集 · ${run.questionCount} 道题" +
                                        if (run.startedAt.length >= 10) " · ${run.startedAt.take(10)}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.secondaryText,
                                )
                            }
                            OutlinedButton(
                                onClick = { deletingImportRun = run },
                                shape = KiyoriUiShapes.control,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text("整批删除", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                item(key = "runs-clear-all") {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = { showClearAllCatalogConfirm = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = KiyoriUiShapes.control,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Outlined.DeleteSweep, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("清空全部题库并释放磁盘空间")
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }

    renamingFolder?.let { folder ->
        KiyoriTextInputDialog(
            title = "重命名文件夹",
            initialValue = folder.name,
            label = "文件夹名称",
            onConfirm = { newName ->
                workspace.renameFolder(folder.path, newName)
                renamingFolder = null
            },
            onDismiss = { renamingFolder = null },
            validate = { if (it.isBlank()) "名称不能为空" else null },
        )
    }

    deletingFolder?.let { folder ->
        KiyoriConfirmDialog(
            title = "删除文件夹「${folder.name}」？",
            message = "将一并删除该文件夹下的全部 ${folder.collectionCount} 份题集（共 ${folder.questionCount} 题）及其独有题目。个人练习记录、收藏与笔记不受影响。",
            confirmText = "确认删除",
            destructive = true,
            onConfirm = {
                workspace.deleteFolder(folder.path)
                deletingFolder = null
            },
            onDismiss = { deletingFolder = null },
        )
    }

    renamingCollection?.let { col ->
        var newTitle by remember(col.collectionId) { mutableStateOf(col.title) }
        var newExam by remember(col.collectionId) { mutableStateOf(col.exam) }
        var newKind by remember(col.collectionId) { mutableStateOf(col.collectionKind) }
        var newSubject by remember(col.collectionId) { mutableStateOf(col.subject) }
        KiyoriAlertDialog(
            onDismissRequest = { renamingCollection = null },
            title = { Text("重命名 / 移动题集") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KiyoriOutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("题集名称 *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    KiyoriOutlinedTextField(value = newExam, onValueChange = { newExam = it }, label = { Text("顶层目录") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    KiyoriOutlinedTextField(value = newKind, onValueChange = { newKind = it }, label = { Text("二级目录（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    KiyoriOutlinedTextField(value = newSubject, onValueChange = { newSubject = it }, label = { Text("三级目录 / 学科（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            dismissButton = { KiyoriDialogDismissButton("取消", onClick = { renamingCollection = null }) },
            confirmButton = {
                KiyoriDialogConfirmButton("保存", enabled = newTitle.isNotBlank(), onClick = {
                    workspace.renameOrMoveCollection(col.collectionId, newTitle, newExam, newKind, newSubject)
                    renamingCollection = null
                })
            },
        )
    }

    deletingCollection?.let { col ->
        KiyoriConfirmDialog(
            title = "删除题集「${col.title}」？",
            message = "将从本地题库删除该题集及其独有题目（共 ${col.questionCount} 题）。个人历史练习记录不受影响。",
            confirmText = "确认删除",
            destructive = true,
            onConfirm = {
                workspace.deleteCollection(col.collectionId)
                deletingCollection = null
            },
            onDismiss = { deletingCollection = null },
        )
    }

    deletingImportRun?.let { run ->
        KiyoriConfirmDialog(
            title = "整批删除「${run.sourceName}」？",
            message = "将一次性移除该导入批次的全部 ${run.collectionCount} 份题集（共 ${run.questionCount} 道题）并自动清理独有题目。个人历史练习记录不受影响。",
            confirmText = "确认整批删除",
            destructive = true,
            onConfirm = {
                workspace.deleteImportRun(run.runId, run.sourceName)
                deletingImportRun = null
            },
            onDismiss = { deletingImportRun = null },
        )
    }

    if (showBatchDeleteConfirm) {
        val targetIds = resolveBatchCollectionIds()
        KiyoriConfirmDialog(
            title = "批量删除 ${targetIds.size} 份题集？",
            message = "将移除所选文件夹和题集包含的全部 ${targetIds.size} 份题集及其独有题目。个人学习记录与笔记不受影响。",
            confirmText = "确认删除",
            destructive = true,
            onConfirm = {
                workspace.deleteCollectionsBatch(targetIds)
                exitMultiSelect()
                showBatchDeleteConfirm = false
            },
            onDismiss = { showBatchDeleteConfirm = false },
        )
    }

    if (showClearAllCatalogConfirm) {
        KiyoriConfirmDialog(
            title = "清空全部本地题库？",
            message = "将立即删除所有已导入和自建的题库文件（共 ${state.catalogStats.totalCollections} 份题集、${state.catalogStats.totalQuestions} 道规范题）与派生索引，并立刻释放约 ${formatStorageBytes(state.storageStats.catalogBytes + state.storageStats.vectorBytes)} 存储空间。个人学习历史、笔记不受影响。",
            confirmText = "确认清空",
            destructive = true,
            onConfirm = {
                showClearAllCatalogConfirm = false
                exitMultiSelect()
                workspace.clearAllCatalog()
            },
            onDismiss = { showClearAllCatalogConfirm = false },
        )
    }

    if (showMergeDialog) {
        MergeCollectionsDialog(
            collections = state.allCollections,
            onConfirm = { sources, target, deleteSources ->
                workspace.mergeCollections(sources, target, deleteSources)
                showMergeDialog = false
            },
            onDismiss = { showMergeDialog = false },
        )
    }
}

@Composable
private fun ManageSegmentedTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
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

@Composable
private fun ManageFolderBreadcrumb(
    currentPath: String,
    onNavigate: (String) -> Unit,
) {
    val segments = currentPath.split('/').filter { it.isNotBlank() }
    val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            onClick = { onNavigate("") },
            shape = KiyoriUiShapes.pill,
            color = mistColors.sunkenFill,
            border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
        ) {
            Text("全部题库", modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        var acc = ""
        segments.forEachIndexed { idx, seg ->
            acc = if (acc.isEmpty()) seg else "$acc/$seg"
            val target = acc
            Icon(Icons.Outlined.ChevronRight, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(
                onClick = { onNavigate(target) },
                shape = KiyoriUiShapes.pill,
                color = if (idx == segments.lastIndex) MaterialTheme.colorScheme.primaryContainer else mistColors.sunkenFill,
                border = if (idx == segments.lastIndex) null else BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
            ) {
                Text(
                    seg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (idx == segments.lastIndex) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (idx == segments.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun ManageCollectionRowCard(
    title: String,
    subtitle: String,
    multiSelectMode: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
    Surface(
        onClick = onClick,
        shape = KiyoriUiShapes.groupCard,
        color = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f) else mistColors.cardFill,
        border = BorderStroke(
            com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
            if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.50f) else mistColors.cardHairline,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (multiSelectMode) {
                Icon(
                    if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                    contentDescription = null,
                    tint = if (checked) MaterialTheme.colorScheme.primary else colors.secondaryText,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!multiSelectMode) {
                IconButton(onClick = onRename, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = "重命名或移动", modifier = Modifier.size(18.dp), tint = colors.secondaryText)
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除题集", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

// ==================== 3. 子页面：导入外部题库 ====================

@Composable
private fun QbImportSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
    onPickImportFile: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current

    Column(Modifier.fillMaxSize().background(colors.pageBackground)) {
        QbTopBar(title = "导入题库", subtitle = "支持多格式本地文件与 SQLite 题库包", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.importBusy) {
                item(key = "import-busy") {
                    ActiveImportTaskBanner(
                        progressText = state.importProgressText,
                        onCancel = { workspace.cancelImport() },
                    )
                }
            }

            item(key = "import-entry-card") {
                KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.FileUpload, null, tint = MaterialTheme.colorScheme.primary)
                            Text("从本地文件导入", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "支持高速导入标准 SQLite 题库文件（.sqlite3 / .sqlite / .db，替换与增量合并均不覆盖个人错题、收藏与笔记），也支持 Excel (.xlsx)、Word (.docx)、JSON / JSONL、CSV（可自定义表头列映射）以及多级目录 ZIP 压缩包。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onPickImportFile,
                                enabled = !state.importBusy,
                                modifier = Modifier.weight(1f),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("选择文件导入")
                            }
                            FilledTonalButton(
                                onClick = { workspace.loadBuiltInDemoBank() },
                                enabled = !state.importBusy,
                                shape = KiyoriUiShapes.control,
                            ) {
                                Icon(Icons.Outlined.Science, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("载入示例")
                            }
                        }

                        state.importPreview?.let { preview ->
                            HorizontalDivider(thickness = 0.6.dp, color = colors.divider)
                            ImportPreviewCommitCard(preview = preview, busy = state.importBusy, workspace = workspace)
                        }
                    }
                }
            }
        }
    }
}

// ==================== 4. 子页面：检索与索引优化（完整支持构建、暂停、取消、重建） ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QbIndexOptimizationSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    var showVectorDialog by remember { mutableStateOf(false) }
    var showClearVectorConfirm by remember { mutableStateOf(false) }

    val fts = state.searchIndexStatus
    val vec = state.vectorStatus

    Column(Modifier.fillMaxSize().background(colors.pageBackground)) {
        QbTopBar(title = "索引与搜索优化", subtitle = "本地全文索引与语义向量索引管理", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. 本地全文索引 (FTS)
            item(key = "fts-card") {
                KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.Speed, null, tint = MaterialTheme.colorScheme.primary)
                                Text("本地全文检索引擎", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            val statusText = when (fts.engine) {
                                "fts5_native" -> "FTS5 原生就绪"
                                "fts4_ready" -> "FTS4 已就绪"
                                "fts4_building" -> "构建中 ${(fts.progressFraction * 100).toInt()}%"
                                "fts4_paused" -> if (fts.indexedCount > 0) "已暂停" else "未构建"
                                "fts4_pending" -> "待构建"
                                else -> "空题库"
                            }
                            Text(
                                statusText,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (fts.isReady) QbSemanticPalette.correctGreen else MaterialTheme.colorScheme.primary,
                            )
                        }

                        Text(
                            "基于行号主键分批构建，暂停或取消均可在毫秒内响应。暂停会保留已完成进度且绝不自动重启；未构建或构建期间关键词搜题仍可正常使用。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )

                        if (fts.totalQuestions > 0 && fts.engine != "fts5_native") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("索引进度", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                                    Text("${fts.indexedCount} / ${fts.totalQuestions} 题", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                }
                                QbLinearProgressBar(
                                    progress = fts.progressFraction,
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(KiyoriUiShapes.pill),
                                )
                            }

                            fts.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                                Text("上次异常：$err", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }

                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (fts.building) {
                                    FilledTonalButton(
                                        onClick = { workspace.pauseBackgroundFtsIndex() },
                                        shape = KiyoriUiShapes.control,
                                    ) {
                                        Icon(Icons.Outlined.Pause, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("暂停构建")
                                    }
                                    OutlinedButton(
                                        onClick = { workspace.cancelBackgroundFtsIndex() },
                                        shape = KiyoriUiShapes.control,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                    ) {
                                        Text("取消并清除进度")
                                    }
                                } else {
                                    if (!fts.isReady) {
                                        Button(
                                            onClick = { workspace.startBackgroundFtsIndex(reset = false) },
                                            shape = KiyoriUiShapes.control,
                                        ) {
                                            Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (fts.indexedCount > 0) "继续构建" else "开始构建索引")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { workspace.startBackgroundFtsIndex(reset = true) },
                                        shape = KiyoriUiShapes.control,
                                    ) {
                                        Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("从头重建")
                                    }
                                    if (fts.indexedCount > 0) {
                                        TextButton(onClick = { workspace.cancelBackgroundFtsIndex() }) {
                                            Text("清除索引", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        } else if (fts.engine == "fts5_native") {
                            Text(
                                "已直接启用题库内建的 FTS5 原生索引（${fts.totalQuestions} 题），无需重复构建。",
                                style = MaterialTheme.typography.labelMedium,
                                color = QbSemanticPalette.correctGreen,
                            )
                        }
                    }
                }
            }

            // 2. 语义向量索引
            item(key = "vector-card") {
                KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.Hub, null, tint = MaterialTheme.colorScheme.primary)
                                Text("语义与混合检索索引", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                when {
                                    vec.building -> "构建中 ${vec.progressCount}/${vec.totalQuestions}"
                                    vec.ready -> "已就绪 (${vec.indexedCount}题)"
                                    vec.paused && vec.indexedCount > 0 -> "已暂停 (${vec.indexedCount}题)"
                                    else -> "未构建"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (vec.ready) QbSemanticPalette.correctGreen else colors.secondaryText,
                            )
                        }
                        Text(
                            "本地关键词搜题无需联网。配置 OpenAI 兼容嵌入模型并构建本地向量索引后，可在搜题页启用“语义”和“混合”检索。构建过程中随时可暂停（自动保存已算向量）或取消。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        if (state.vectorConfig.baseUrl.isNotBlank()) {
                            Text(
                                "当前模型：${state.vectorConfig.model} · ${state.vectorConfig.concurrency}x 并发 × ${state.vectorConfig.batchSize} 题/批 · ${state.vectorConfig.baseUrl}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.secondaryText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (vec.building) {
                            Text(vec.progressMessage, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            QbLinearProgressBar(
                                progress = if (vec.totalQuestions > 0) (vec.progressCount.toFloat() / vec.totalQuestions.toFloat()).coerceIn(0f, 1f) else 0f,
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(KiyoriUiShapes.pill),
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { workspace.pauseBuildVectorIndex() },
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Icon(Icons.Outlined.Pause, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("暂停并保存进度")
                                }
                                OutlinedButton(
                                    onClick = { workspace.cancelBuildVectorIndex() },
                                    shape = KiyoriUiShapes.control,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                ) {
                                    Text("取消构建")
                                }
                            }
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { showVectorDialog = true }, shape = KiyoriUiShapes.control) {
                                    Text("配置嵌入服务")
                                }
                                if (state.vectorConfig.baseUrl.isNotBlank()) {
                                    OutlinedButton(onClick = { workspace.testVectorConnection() }, shape = KiyoriUiShapes.control) {
                                        Text("测试连通")
                                    }
                                }
                                FilledTonalButton(
                                    onClick = { workspace.startBuildVectorIndex() },
                                    enabled = state.vectorConfig.baseUrl.isNotBlank() && state.catalogStats.totalQuestions > 0,
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text(if (vec.ready || vec.indexedCount > 0) "增量续建索引" else "极速构建索引")
                                }
                                if (vec.ready || vec.indexedCount > 0) {
                                    TextButton(onClick = { showClearVectorConfirm = true }) {
                                        Text("删除索引", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showVectorDialog) {
        var baseUrl by remember { mutableStateOf(state.vectorConfig.baseUrl) }
        var apiKey by remember { mutableStateOf("") }
        var model by remember { mutableStateOf(state.vectorConfig.model.ifBlank { "Qwen/Qwen3-Embedding-0.6B" }) }
        var concurrency by remember { mutableStateOf(state.vectorConfig.concurrency) }
        var batchSize by remember { mutableStateOf(state.vectorConfig.batchSize) }
        var clearSavedKey by remember { mutableStateOf(false) }
        val endpointChanged = state.vectorConfig.baseUrl.isNotBlank() &&
            !state.vectorConfig.baseUrl.trim().equals(baseUrl.trim(), ignoreCase = true)
        val derivedPreview = remember(baseUrl) {
            runCatching { QuestionBankVectorIndex.deriveEmbeddingsUrl(baseUrl) }.getOrElse { "" }
        }
        KiyoriAlertDialog(
            onDismissRequest = { showVectorDialog = false },
            title = { Text("配置语义嵌入服务") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    KiyoriOutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text("基础网址 (OpenAI 兼容)") },
                        placeholder = { Text("https://api.example.com/v1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (derivedPreview.isNotBlank()) {
                        Text("请求地址：$derivedPreview", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (endpointChanged && state.vectorConfig.hasApiKey && apiKey.isBlank()) {
                        Text(
                            "服务地址已变更：留空保存将自动清除旧服务密钥，防止凭据发往新服务。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    KiyoriOutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text("嵌入模型名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = apiKey,
                        onValueChange = {
                            apiKey = it
                            if (it.isNotBlank()) clearSavedKey = false
                        },
                        label = {
                            Text(
                                when {
                                    clearSavedKey -> "API 密钥（保存时将清除已存密钥）"
                                    endpointChanged -> "新服务 API 密钥（可选，留空不沿用旧密钥）"
                                    state.vectorConfig.hasApiKey -> "API 密钥（留空保持已存 ${state.vectorConfig.apiKeyMasked}）"
                                    else -> "API 密钥"
                                },
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (state.vectorConfig.hasApiKey && !endpointChanged) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = clearSavedKey, onCheckedChange = { checked ->
                                clearSavedKey = checked
                                if (checked) apiKey = ""
                            })
                            Text("移除已保存密钥", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text("并发通道（越多构建越快，限流自动退避）", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2, 4, 6).forEach { c ->
                            QbFilterChipBox(
                                label = "${c}x 并发",
                                selected = concurrency == c,
                                modifier = Modifier.weight(1f),
                                onClick = { concurrency = c },
                            )
                        }
                    }
                    Text("单批题量（超上游限制自动二分拆批）", style = MaterialTheme.typography.labelSmall, color = colors.secondaryText)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(32, 64, 128).forEach { b ->
                            QbFilterChipBox(
                                label = "$b 题/批",
                                selected = batchSize == b,
                                modifier = Modifier.weight(1f),
                                onClick = { batchSize = b },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                KiyoriDialogConfirmButton("保存配置", onClick = {
                    workspace.saveVectorConfig(
                        baseUrl = baseUrl,
                        apiKey = apiKey.takeIf { it.isNotBlank() },
                        model = model,
                        batchSize = batchSize,
                        concurrency = concurrency,
                        clearApiKey = clearSavedKey,
                    )
                    showVectorDialog = false
                })
            },
            dismissButton = { KiyoriDialogDismissButton("取消", onClick = { showVectorDialog = false }) },
        )
    }

    if (showClearVectorConfirm) {
        KiyoriConfirmDialog(
            title = "删除语义向量索引？",
            message = "只删除本地派生向量矩阵文件，题库原题、收藏、错题与学习记录不受影响。",
            confirmText = "确认删除",
            destructive = true,
            onConfirm = {
                showClearVectorConfirm = false
                workspace.deleteVectorIndex()
            },
            onDismiss = { showClearVectorConfirm = false },
        )
    }
}

// ==================== 5. 子页面：刷题与学习偏好 ====================

@Composable
private fun QbPracticePrefsSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val comfort = state.comfortSettings
    val goals = state.todaySummary?.goals
    var activeSelection by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    var showGoalDialog by remember { mutableStateOf(false) }

    val fontLabels = listOf(0 to "小 (90%)", 1 to "标准 (100%)", 2 to "大 (112%)", 3 to "特大 (125%)")
    val speedDelays = listOf(0L to "立即切题", 350L to "0.35 秒", 800L to "0.8 秒")
    val streakOptions = listOf(0 to "关闭（仅手动移出）", 1 to "连续答对 1 次", 2 to "连续答对 2 次", 3 to "连续答对 3 次")

    val currentFontLabel = fontLabels.firstOrNull { it.first == comfort.fontScaleLevel }?.second ?: "标准 (100%)"
    val currentSpeedLabel = speedDelays.firstOrNull { it.first == comfort.speedAdvanceDelayMs }?.second ?: "0.35 秒"
    val currentStreakLabel = streakOptions.firstOrNull { it.first == comfort.wrongAutoRemoveStreak }?.second ?: "关闭"

    Column(Modifier.fillMaxSize().background(colors.pageBackground)) {
        QbTopBar(title = "刷题与显示设置", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "prefs-display") {
                KiyoriSettingsGroupSection(
                    title = "排版与交互",
                    description = "控制刷题界面字号、滑动切题手势与快刷节奏",
                ) {
                    KiyoriSettingsRow(
                        title = "刷题字号",
                        description = "调整题干、选项与答案解析的阅读字号",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        value = currentFontLabel,
                        onClick = {
                            activeSelection = KiyoriSettingsSelection(
                                title = "刷题字号",
                                currentValue = currentFontLabel,
                                options = fontLabels.map { (lvl, label) ->
                                    KiyoriSettingsSelectionOption(
                                        label = label,
                                        selected = comfort.fontScaleLevel == lvl,
                                        onSelect = { workspace.updateComfortSettings { it.copy(fontScaleLevel = lvl) } },
                                    )
                                },
                            )
                        },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "允许左右滑动切题",
                        description = "关闭后仅通过底栏按钮或题号目录切题，减少误触",
                        kind = KiyoriSettingsRowKind.TOGGLE,
                        checked = comfort.swipeEnabled,
                        onClick = { workspace.updateComfortSettings { it.copy(swipeEnabled = !it.swipeEnabled) } },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "快刷答对后自动切题延迟",
                        description = "在快刷模式下选中正确答案后的停留时长",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        value = currentSpeedLabel,
                        onClick = {
                            activeSelection = KiyoriSettingsSelection(
                                title = "快刷自动切题延迟",
                                currentValue = currentSpeedLabel,
                                options = speedDelays.map { (ms, label) ->
                                    KiyoriSettingsSelectionOption(
                                        label = label,
                                        selected = comfort.speedAdvanceDelayMs == ms,
                                        onSelect = { workspace.updateComfortSettings { it.copy(speedAdvanceDelayMs = ms) } },
                                    )
                                },
                            )
                        },
                    )
                }
            }

            item(key = "prefs-study") {
                KiyoriSettingsGroupSection(
                    title = "错题与学习目标",
                    description = "自定义错题巩固移出策略与每日打卡目标",
                ) {
                    KiyoriSettingsRow(
                        title = "错题自动移出规则",
                        description = "重复练习同一错题并连续答对达到设定次数后自动移出错题本",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        value = currentStreakLabel,
                        onClick = {
                            activeSelection = KiyoriSettingsSelection(
                                title = "错题自动移出规则",
                                currentValue = currentStreakLabel,
                                options = streakOptions.map { (v, label) ->
                                    KiyoriSettingsSelectionOption(
                                        label = label,
                                        selected = comfort.wrongAutoRemoveStreak == v,
                                        onSelect = { workspace.updateComfortSettings { it.copy(wrongAutoRemoveStreak = v) } },
                                    )
                                },
                            )
                        },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "每日学习目标",
                        description = "设置每日刷题数与学习时长目标",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.TrackChanges,
                        iconTone = KiyoriSemanticTone.ORANGE,
                        value = "${goals?.dailyQuestionTarget ?: 20} 题 · ${goals?.dailyDurationTargetMinutes ?: 30} 分",
                        onClick = { showGoalDialog = true },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "重置搜题默认筛选",
                        description = "恢复关键词搜索模式、全部题型与全部显示字段",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        onClick = {
                            workspace.resetSearchSettings()
                            workspace.emitBanner("已重置搜题筛选条件")
                        },
                    )
                }
            }

            state.todaySummary?.trend7Days?.takeIf { it.isNotEmpty() }?.let { trend ->
                item(key = "prefs-trend") {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("近 7 日刷题趋势", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                SevenDayBarChart(trend)
                            }
                        }
                    }
                }
            }
        }
    }

    activeSelection?.let { selection ->
        KiyoriSettingsSelectionSheet(
            selection = selection,
            onDismiss = { activeSelection = null },
            onSelect = { opt -> opt.onSelect() },
        )
    }

    if (showGoalDialog) {
        var qStr by remember { mutableStateOf((goals?.dailyQuestionTarget ?: 20).toString()) }
        var dStr by remember { mutableStateOf((goals?.dailyDurationTargetMinutes ?: 30).toString()) }
        KiyoriAlertDialog(
            onDismissRequest = { showGoalDialog = false },
            title = { Text("设置每日学习目标") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    KiyoriOutlinedTextField(
                        value = qStr,
                        onValueChange = { qStr = it.filter(Char::isDigit) },
                        label = { Text("每日题数目标 (1–1000)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    KiyoriOutlinedTextField(
                        value = dStr,
                        onValueChange = { dStr = it.filter(Char::isDigit) },
                        label = { Text("每日时长目标 (分钟, 1–1440)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                KiyoriDialogConfirmButton("保存", onClick = {
                    workspace.updateStudyGoals(qStr.toIntOrNull() ?: 20, dStr.toIntOrNull() ?: 30)
                    showGoalDialog = false
                })
            },
            dismissButton = { KiyoriDialogDismissButton("取消", onClick = { showGoalDialog = false }) },
        )
    }
}

// ==================== 6. 子页面：导出与存储清理 ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QbDataStorageSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    var showClearCatalogConfirm by remember { mutableStateOf(false) }
    var showClearWrongConfirm by remember { mutableStateOf(false) }
    var showClearFavConfirm by remember { mutableStateOf(false) }
    var showClearArchiveConfirm by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(colors.pageBackground)) {
        QbTopBar(title = "导出与存储管理", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "storage-breakdown") {
                KiyoriSettingsGroupSection(
                    title = "存储占用",
                    description = "题库内容与个人学习状态分库存储，清理题库不会影响个人历史记录",
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatPill("题库文件", formatStorageBytes(state.storageStats.catalogBytes), Modifier.weight(1f))
                        StatPill("学习记录", formatStorageBytes(state.storageStats.stateBytes), Modifier.weight(1f))
                        StatPill("语义索引", formatStorageBytes(state.storageStats.vectorBytes), Modifier.weight(1f))
                    }
                }
            }

            item(key = "data-export") {
                KiyoriSettingsGroupSection(
                    title = "数据导出",
                    description = "导出目录：Download/Kiyori/QuestionBank",
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.FileDownload, null, tint = MaterialTheme.colorScheme.primary)
                            Text("导出到本地文件", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { workspace.exportCatalog("jsonl") }, shape = KiyoriUiShapes.control) {
                                Text("导出题库 JSONL")
                            }
                            OutlinedButton(onClick = { workspace.exportCatalog("csv") }, shape = KiyoriUiShapes.control) {
                                Text("导出题库 CSV")
                            }
                            OutlinedButton(onClick = { workspace.exportStudyData("jsonl") }, shape = KiyoriUiShapes.control) {
                                Text("导出学习记录 JSONL")
                            }
                            OutlinedButton(onClick = { workspace.exportStudyData("csv") }, shape = KiyoriUiShapes.control) {
                                Text("导出学习记录 CSV")
                            }
                        }
                    }
                }
            }

            item(key = "data-cleanup") {
                KiyoriSettingsGroupSection(
                    title = "数据清理",
                    description = "清理操作不可撤销，重要题库与记录建议先导出备份",
                ) {
                    KiyoriSettingsRow(
                        title = "清空全部本地题库",
                        description = "删除所有导入和自建的题库及派生索引并立即释放磁盘空间",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.DeleteSweep,
                        iconTone = KiyoriSemanticTone.RED,
                        value = "${state.catalogStats.totalCollections} 份",
                        enabled = state.catalogStats.totalCollections > 0 || state.catalogStats.totalQuestions > 0,
                        onClick = { showClearCatalogConfirm = true },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "清空错题本",
                        description = "移除全部错题归档条目，不影响历史练习试卷",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        value = "${state.todaySummary?.wrongCount ?: 0} 题",
                        enabled = (state.todaySummary?.wrongCount ?: 0) > 0,
                        onClick = { showClearWrongConfirm = true },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "清空收藏夹",
                        description = "移除全部题目收藏记录",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        value = "${state.todaySummary?.favoriteCount ?: 0} 题",
                        enabled = (state.todaySummary?.favoriteCount ?: 0) > 0,
                        onClick = { showClearFavConfirm = true },
                    )
                    KiyoriSettingsDivider()
                    KiyoriSettingsRow(
                        title = "清空已归档练习记录",
                        description = "永久删除所有已归档的历史练习会话",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        onClick = { showClearArchiveConfirm = true },
                    )
                }
            }
        }
    }

    if (showClearCatalogConfirm) {
        KiyoriConfirmDialog(
            title = "清空全部本地题库？",
            message = "将立即删除全部 ${state.catalogStats.totalCollections} 份题集（${state.catalogStats.totalQuestions} 道规范题）与索引文件，释放约 ${formatStorageBytes(state.storageStats.catalogBytes + state.storageStats.vectorBytes)} 空间。个人学习记录与笔记不受影响。",
            confirmText = "确认清空",
            destructive = true,
            onConfirm = {
                showClearCatalogConfirm = false
                workspace.clearAllCatalog()
            },
            onDismiss = { showClearCatalogConfirm = false },
        )
    }
    if (showClearWrongConfirm) {
        KiyoriConfirmDialog(
            title = "清空全部错题本？",
            message = "将移除错题本中的全部记录，历史试卷与题库本体不受影响。",
            confirmText = "确认清空",
            destructive = true,
            onConfirm = {
                showClearWrongConfirm = false
                workspace.clearAllSavedItems("wrong")
            },
            onDismiss = { showClearWrongConfirm = false },
        )
    }
    if (showClearFavConfirm) {
        KiyoriConfirmDialog(
            title = "清空全部收藏夹？",
            message = "将移除收藏夹中的全部题目记录，历史试卷与题库本体不受影响。",
            confirmText = "确认清空",
            destructive = true,
            onConfirm = {
                showClearFavConfirm = false
                workspace.clearAllSavedItems("favorite")
            },
            onDismiss = { showClearFavConfirm = false },
        )
    }
    if (showClearArchiveConfirm) {
        KiyoriConfirmDialog(
            title = "清空全部已归档记录？",
            message = "将永久删除所有已归档练习会话及作答明细。",
            confirmText = "确认清空",
            destructive = true,
            onConfirm = {
                showClearArchiveConfirm = false
                workspace.clearAllArchivedSessions()
            },
            onDismiss = { showClearArchiveConfirm = false },
        )
    }
}

// ==================== 共用组件：导入任务进度条 / 合并题集 / 统计 / 导入预检 / 建库工作台 ====================

@Composable
private fun ActiveImportTaskBanner(
    progressText: String,
    onCancel: () -> Unit,
) {
    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    progressText.ifBlank { "正在处理…" },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCancel) {
                    Text("取消任务", color = MaterialTheme.colorScheme.error)
                }
            }
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun MergeCollectionsDialog(
    collections: List<CollectionSummary>,
    onConfirm: (sources: List<String>, targetId: String, deleteSources: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedSources = remember { mutableStateListOf<String>() }
    var targetId by remember { mutableStateOf(collections.firstOrNull()?.collectionId.orEmpty()) }
    var deleteSources by remember { mutableStateOf(false) }

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("合并题集") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("1. 选择合并目标题集：", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                collections.take(30).forEach { col ->
                    val isTarget = col.collectionId == targetId
                    Surface(
                        onClick = {
                            targetId = col.collectionId
                            selectedSources.remove(col.collectionId)
                        },
                        shape = KiyoriUiShapes.small,
                        color = if (isTarget) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "${col.title} (${col.questionCount}题)",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text("2. 勾选要并入的源题集：", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                collections.filter { it.collectionId != targetId }.take(30).forEach { col ->
                    val checked = col.collectionId in selectedSources
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selectedSources.remove(col.collectionId) else selectedSources.add(col.collectionId)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = {
                            if (it) selectedSources.add(col.collectionId) else selectedSources.remove(col.collectionId)
                        })
                        Text("${col.title} (${col.questionCount}题)", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = deleteSources, onCheckedChange = { deleteSources = it })
                    Text("合并后删除源题集", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        dismissButton = { KiyoriDialogDismissButton("取消", onClick = onDismiss) },
        confirmButton = {
            KiyoriDialogConfirmButton(
                text = "执行合并",
                enabled = targetId.isNotBlank() && selectedSources.isNotEmpty(),
                onClick = { onConfirm(selectedSources.toList(), targetId, deleteSources) },
            )
        },
    )
}

@Composable
private fun StatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(vertical = 8.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun SevenDayBarChart(points: List<DailyTrendPoint>) {
    val maxVal = (points.maxOfOrNull { it.answeredCount } ?: 1).coerceAtLeast(1)
    Row(
        modifier = Modifier.fillMaxWidth().height(92.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        points.forEach { pt ->
            val frac = (pt.answeredCount.toFloat() / maxVal.toFloat()).coerceIn(0.06f, 1f)
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(
                    pt.answeredCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.58f)
                        .height((52f * frac).dp)
                        .clip(KiyoriUiShapes.extraSmall)
                        .background(
                            if (pt.answeredCount > 0) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                )
                Spacer(Modifier.height(4.dp))
                Text(pt.label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

private fun formatStorageBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    return if (mb < 1024.0) "%.1f MB".format(mb) else "%.2f GB".format(mb / 1024.0)
}

private val IMPORT_FIELD_DISPLAY_LABELS = listOf(
    "stem" to "题干 *",
    "raw_type" to "题型",
    "source_code" to "题目编号",
    "answer" to "答案",
    "point" to "考点还原",
    "explanation" to "答案解析",
    "options" to "选项集合",
    "option_a" to "选项 A",
    "option_b" to "选项 B",
    "option_c" to "选项 C",
    "option_d" to "选项 D",
    "option_e" to "选项 E",
    "option_f" to "选项 F",
    "option_g" to "选项 G",
    "option_h" to "选项 H",
    "option_i" to "选项 I",
    "option_j" to "选项 J",
)

@Composable
private fun ImportPreviewCommitCard(
    preview: ImportPreviewReport,
    busy: Boolean,
    workspace: QuestionBankWorkspace,
) {
    val uiState by workspace.state.collectAsState()
    val existingCollectionCount = uiState.catalogStats.totalCollections
    // BANK-05: 以每次预检唯一 previewId 绑定状态，选择同名新文件绝不继承旧文件的“替换现有题库”勾选。
    var exam by remember(preview.previewId) { mutableStateOf("导入题库") }
    var kind by remember(preview.previewId) { mutableStateOf("") }
    var subject by remember(preview.previewId) { mutableStateOf("") }
    var title by remember(preview.previewId) { mutableStateOf(preview.fileName.substringBeforeLast('.')) }
    var replaceExisting by remember(preview.previewId) { mutableStateOf(false) }
    var showMappingEditor by remember(preview.previewId) { mutableStateOf(false) }
    var pickingFieldKey by remember(preview.previewId) { mutableStateOf<String?>(null) }
    var showErrorDetails by remember(preview.previewId) { mutableStateOf(false) }
    val customMapping = remember(preview.previewId, preview.suggestedMapping) {
        mutableStateMapOf<String, String>().apply { putAll(preview.suggestedMapping) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("导入预检：${preview.fileName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        val summaryLine = when {
            preview.isSqliteCatalog -> buildString {
                append("标准 SQLite 题库 · ${preview.sqliteCollectionCount} 个题集 · ${preview.sqliteQuestionCount} 道规范题")
                if (preview.sqliteOccurrenceCount > 0) append(" · ${preview.sqliteOccurrenceCount} 条原题")
                if (preview.sqliteImageCount > 0) append(" · ${preview.sqliteImageCount} 张题图")
            }
            preview.extension in setOf(".sqlite3", ".sqlite", ".db") -> "无效 SQLite 文件（缺少标准题库表或列结构，无法导入）"
            // BANK-04: ZIP 预检准确展示候选文件数，不冒充为已解析有效题数。
            preview.isZipArchive -> "ZIP 题库归档 · 发现 ${preview.totalRows} 份候选文件（导入时解析题数）"
            else -> "有效 ${preview.validRows} 题 / 共 ${preview.totalRows} 行 · 异常 ${preview.errorRows} 行"
        }
        Text(
            summaryLine,
            style = MaterialTheme.typography.bodySmall,
            color = if (!preview.isSqliteCatalog && preview.extension in setOf(".sqlite3", ".sqlite", ".db")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )

        if (preview.isSqliteCatalog) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                Text(
                    if (existingCollectionCount > 0) {
                        "替换现有 $existingCollectionCount 份题集（保留独立学习库记录，按原题身份匹配）；取消勾选则为增量合并"
                    } else {
                        "导入为当前题库（增量合并与替换在空库时等价）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KiyoriOutlinedTextField(
                    value = exam,
                    onValueChange = { exam = it },
                    label = { Text("顶层分类") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                KiyoriOutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("二级目录（可选）") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            if (!preview.isZipArchive) {
                KiyoriOutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("题集名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (!preview.isSqliteCatalog && !preview.isZipArchive && preview.detectedColumns.isNotEmpty()) {
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            ) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Tune, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("字段列映射 (${customMapping.size} 项已匹配)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = { showMappingEditor = !showMappingEditor }) {
                            Text(if (showMappingEditor) "收起映射" else "自定义映射")
                        }
                    }
                    if (showMappingEditor) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            IMPORT_FIELD_DISPLAY_LABELS.forEach { (fieldKey, fieldLabel) ->
                                val currentCol = customMapping[fieldKey].orEmpty()
                                Surface(
                                    onClick = { pickingFieldKey = fieldKey },
                                    shape = KiyoriUiShapes.small,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(fieldLabel, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                        Text(
                                            text = currentCol.ifBlank { "未映射（点击选择）" },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (currentCol.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            FilledTonalButton(
                                onClick = { workspace.reanalyzeStagedImport(customMapping.toMap()) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("应用映射并重新预检")
                            }
                        }
                    }
                }
            }
        }

        if (preview.samples.isNotEmpty()) {
            Text("样例预览（前 ${preview.samples.size} 条）：", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            preview.samples.take(10).forEach { s ->
                Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("[${s.location}] [${s.rawType.ifBlank { "自动" }}] ${s.stem}", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("选项 ${s.options.size} 项 · 答案：${s.answer.ifBlank { "无" }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (preview.errors.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "异常行 (${preview.errorRows})：${preview.errors.first()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showErrorDetails = true }) {
                    Text("查看详情", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { workspace.clearStagedImport() }, enabled = !busy, shape = KiyoriUiShapes.control) {
                Text("取消")
            }
            Button(
                onClick = {
                    workspace.commitStagedImport(
                        exam = exam,
                        collectionKind = kind,
                        subject = subject,
                        title = title,
                        customMapping = customMapping.toMap(),
                        replaceExistingSqlite = replaceExisting,
                    )
                },
                enabled = !busy && (preview.isSqliteCatalog || (preview.validRows > 0 && preview.extension !in setOf(".sqlite3", ".sqlite", ".db"))),
                colors = if (preview.isSqliteCatalog && replaceExisting && existingCollectionCount > 0) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier.weight(1f),
                shape = KiyoriUiShapes.control,
            ) {
                Text(
                    if (preview.isSqliteCatalog && replaceExisting && existingCollectionCount > 0) {
                        "替换现有 $existingCollectionCount 份题集"
                    } else {
                        "确认导入题库"
                    },
                )
            }
        }
    }

    pickingFieldKey?.let { key ->
        val label = IMPORT_FIELD_DISPLAY_LABELS.firstOrNull { it.first == key }?.second ?: key
        val choices = listOf("") + preview.detectedColumns
        KiyoriChoiceDialog(
            title = "映射「$label」对应的源列",
            options = choices,
            selected = customMapping[key].orEmpty(),
            optionLabel = { col -> col.ifBlank { "（不映射）" } },
            onSelect = { col ->
                if (col.isBlank()) customMapping.remove(key) else customMapping[key] = col
                pickingFieldKey = null
            },
            onDismiss = { pickingFieldKey = null },
        )
    }

    if (showErrorDetails) {
        KiyoriDetailDialog(
            title = "导入预检异常明细 (${preview.errorRows})",
            detail = preview.errors.joinToString("\n"),
            onDismiss = { showErrorDetails = false },
            monospace = true,
            copyLabel = "预检错误",
        )
    }
}

// ==================== Dedicated Question Bank Builder Sub-Page ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuestionBankBuilderSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    var builderMode by remember { mutableStateOf(0) } // 0=逐题录入, 1=文本批量导入, 2=AI自动出题
    var appendToExisting by remember { mutableStateOf(false) }
    var selectedExistingColId by remember { mutableStateOf(state.allCollections.firstOrNull()?.collectionId.orEmpty()) }
    var showPickExistingDialog by remember { mutableStateOf(false) }

    var exam by remember { mutableStateOf("自建题库") }
    var subject by remember { mutableStateOf("综合练习") }
    var title by remember { mutableStateOf("我的自定义题集") }

    var rawType by remember { mutableStateOf("单选题") }
    var sharedCaseStem by remember { mutableStateOf("") }
    var stem by remember { mutableStateOf("") }
    val optionTexts = remember { mutableStateListOf("", "", "", "") }
    var answer by remember { mutableStateOf("A") }
    var point by remember { mutableStateOf("") }
    var explanation by remember { mutableStateOf("") }
    val stagedQuestions = remember { mutableStateListOf<RawQuestionInput>() }

    var rawPaste by remember { mutableStateOf("") }

    var aiTopic by remember { mutableStateOf("") }
    var aiCount by remember { mutableStateOf("5") }
    var aiType by remember { mutableStateOf("单选题") }

    val selectedExistingCol = state.allCollections.firstOrNull { it.collectionId == selectedExistingColId }

    fun saveQuestions(list: List<RawQuestionInput>, onCleared: () -> Unit) {
        if (appendToExisting && selectedExistingCol != null) {
            list.forEach { q -> workspace.addManualQuestionToCollection(selectedExistingCol.collectionId, q) }
            onCleared()
        } else {
            workspace.createCollectionAndAddQuestions(exam, "", subject, title, list) { onCleared() }
        }
    }

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
        QbTopBar(title = "题库构建工作台", subtitle = "手动录入 · 文本解析 · AI 智能出题", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "target-meta") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("目标题集", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (state.allCollections.isNotEmpty()) {
                                TextButton(onClick = { appendToExisting = !appendToExisting }) {
                                    Text(if (appendToExisting) "改为新建题集" else "追加到已有题集")
                                }
                            }
                        }
                        if (appendToExisting && state.allCollections.isNotEmpty()) {
                            Surface(
                                onClick = { showPickExistingDialog = true },
                                shape = KiyoriUiShapes.control,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(selectedExistingCol?.title ?: "点击选择已有题集", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text(selectedExistingCol?.displayPath.orEmpty(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text("更换", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                KiyoriOutlinedTextField(
                                    value = exam,
                                    onValueChange = { exam = it },
                                    label = { Text("顶层目录") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                KiyoriOutlinedTextField(
                                    value = subject,
                                    onValueChange = { subject = it },
                                    label = { Text("子目录 / 学科") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            KiyoriOutlinedTextField(
                                value = title,
                                onValueChange = { title = it },
                                label = { Text("题集名称") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            item(key = "mode-tabs") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(KiyoriUiShapes.control)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(0 to "逐题录入", 1 to "文本粘贴解析", 2 to "AI 智能出题").forEach { (idx, label) ->
                        ManageSegmentedTab(label, builderMode == idx, Modifier.weight(1f)) { builderMode = idx }
                    }
                }
            }

            when (builderMode) {
                0 -> {
                    item(key = "manual-editor") {
                        Surface(
                            shape = KiyoriUiShapes.card,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("题型", style = MaterialTheme.typography.labelMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("单选题", "多选题", "判断题", "填空题", "简答题", "A1型题", "A2型题", "A3/A4型题", "X型题").forEach { t ->
                                        Surface(
                                            onClick = { rawType = t },
                                            shape = KiyoriUiShapes.small,
                                            color = if (rawType == t) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                            border = BorderStroke(1.dp, if (rawType == t) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                                        ) {
                                            Text(t, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                if (rawType == "A3/A4型题") {
                                    KiyoriOutlinedTextField(
                                        value = sharedCaseStem,
                                        onValueChange = { sharedCaseStem = it },
                                        label = { Text("共用题干（可选）") },
                                        minLines = 2,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                                KiyoriOutlinedTextField(
                                    value = stem,
                                    onValueChange = { stem = it },
                                    label = { Text("题干 *") },
                                    minLines = 2,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (rawType !in setOf("填空题", "简答题", "判断题")) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("选项 (支持 A–J)", style = MaterialTheme.typography.labelMedium)
                                        Row {
                                            if (optionTexts.size < 10) TextButton(onClick = { optionTexts.add("") }) { Text("+ 选项") }
                                            if (optionTexts.size > 2) TextButton(onClick = { optionTexts.removeAt(optionTexts.lastIndex) }) { Text("- 删末项") }
                                        }
                                    }
                                    optionTexts.forEachIndexed { idx, optVal ->
                                        val label = ('A'.code + idx).toChar().toString()
                                        KiyoriOutlinedTextField(
                                            value = optVal,
                                            onValueChange = { optionTexts[idx] = it },
                                            label = { Text("选项 $label") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                                KiyoriOutlinedTextField(
                                    value = answer,
                                    onValueChange = { answer = it },
                                    label = { Text("标准答案（如 A / ABC / 正确 / 填空文本）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                KiyoriOutlinedTextField(
                                    value = point,
                                    onValueChange = { point = it },
                                    label = { Text("考点 / 知识点（可选）") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                KiyoriOutlinedTextField(
                                    value = explanation,
                                    onValueChange = { explanation = it },
                                    label = { Text("标准解析（可选，支持 Markdown/LaTeX）") },
                                    minLines = 2,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    onClick = {
                                        if (stem.isBlank()) {
                                            workspace.emitBanner("请先填写题干")
                                            return@Button
                                        }
                                        val finalStem = if (rawType == "A3/A4型题" && sharedCaseStem.isNotBlank()) {
                                            "共用题干: ${sharedCaseStem.trim()} 问题: ${stem.trim()}"
                                        } else stem.trim()
                                        val opts = if (rawType in setOf("填空题", "简答题", "判断题")) emptyList()
                                        else optionTexts.map { it.trim() }.filter { it.isNotEmpty() }
                                        stagedQuestions.add(
                                            RawQuestionInput(
                                                rawType = rawType,
                                                stem = finalStem,
                                                options = opts,
                                                answer = answer.trim(),
                                                point = point.trim(),
                                                explanation = explanation.trim(),
                                            ),
                                        )
                                        stem = ""
                                        for (i in optionTexts.indices) optionTexts[i] = ""
                                        point = ""
                                        explanation = ""
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text("加入待保存列表 (${stagedQuestions.size} 题)")
                                }
                            }
                        }
                    }
                    if (stagedQuestions.isNotEmpty()) {
                        item(key = "commit-staged-manual") {
                            Button(
                                onClick = {
                                    val copy = stagedQuestions.toList()
                                    saveQuestions(copy) { stagedQuestions.clear() }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("保存到题库（共 ${stagedQuestions.size} 题）")
                            }
                        }
                    }
                }
                1 -> {
                    item(key = "batch-paste") {
                        Surface(
                            shape = KiyoriUiShapes.card,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("粘贴任意格式化题目文本（自动识别题号、A–J 选项、答案、考点与解析）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                KiyoriOutlinedTextField(
                                    value = rawPaste,
                                    onValueChange = { rawPaste = it },
                                    placeholder = {
                                        Text("示例：\n1.[单选题] TCP 三次握手中第三次报文段的标志位是？\nA. SYN=1\nB. ACK=1\nC. FIN=1\n答案：B\n解析：第三次握手由客户端向服务端发送 ACK=1 确认。")
                                    },
                                    minLines = 8,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                val parsedPreview = remember(rawPaste) { QuestionBankParsers.parsePlainTextQuestions(rawPaste) }
                                Text("已实时识别出 ${parsedPreview.size} 道题目", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Button(
                                    onClick = {
                                        if (parsedPreview.isEmpty()) {
                                            workspace.emitBanner("未识别到有效题目，请检查格式")
                                        } else {
                                            saveQuestions(parsedPreview) { rawPaste = "" }
                                        }
                                    },
                                    enabled = parsedPreview.isNotEmpty(),
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text("立即构建并写入题库 (${parsedPreview.size} 题)")
                                }
                            }
                        }
                    }
                }
                else -> {
                    item(key = "ai-generator") {
                        Surface(
                            shape = KiyoriUiShapes.card,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                                    Text("AI 自动命制结构化题库", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                }
                                Text("输入知识点主题、教材段落或复习笔记，Kiyori AI 自动生成含标准答案、考点与详细解析的题目并直接入库。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                KiyoriOutlinedTextField(
                                    value = aiTopic,
                                    onValueChange = { aiTopic = it },
                                    label = { Text("出题主题或学习资料 *") },
                                    minLines = 4,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KiyoriOutlinedTextField(
                                        value = aiCount,
                                        onValueChange = { aiCount = it.filter(Char::isDigit) },
                                        label = { Text("题量 (1–20)") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                    KiyoriOutlinedTextField(
                                        value = aiType,
                                        onValueChange = { aiType = it },
                                        label = { Text("推荐题型") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Button(
                                    onClick = {
                                        workspace.generateQuestionsWithAi(
                                            topic = aiTopic,
                                            count = aiCount.toIntOrNull() ?: 5,
                                            preferredType = aiType.ifBlank { "单选题" },
                                            targetExam = exam,
                                            targetSubject = subject,
                                            targetTitle = title,
                                        )
                                    },
                                    enabled = !state.importBusy && aiTopic.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (state.importBusy) "AI 正在生成…" else "开始 AI 智能出题")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPickExistingDialog) {
        KiyoriChoiceDialog(
            title = "选择目标已有题集",
            options = state.allCollections.take(50),
            selected = selectedExistingCol,
            optionLabel = { "${it.title} (${it.questionCount}题)" },
            optionDescription = { it.displayPath },
            onSelect = { col ->
                selectedExistingColId = col.collectionId
                showPickExistingDialog = false
            },
            onDismiss = { showPickExistingDialog = false },
        )
    }
}
