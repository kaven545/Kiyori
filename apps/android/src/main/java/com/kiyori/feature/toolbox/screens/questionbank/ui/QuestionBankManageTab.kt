package com.kiyori.feature.toolbox.screens.questionbank.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.toolbox.screens.questionbank.CollectionSummary
import com.kiyori.feature.toolbox.screens.questionbank.ImportRunSummary
import com.kiyori.feature.toolbox.screens.questionbank.LibraryEntry
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.StudySubPage
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriEmptyState
import com.kiyori.ui.components.KiyoriGlassCard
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

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
        QbTopBar(title = "设置", onBack = onBack)

        val bottomClearance = com.kiyori.ui.components.LocalKiyoriFloatingBottomBarClearance.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 12.dp, bottom = 12.dp + bottomClearance),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.importBusy) {
                item(key = "home-import-busy") {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        QbActiveImportTaskBanner(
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
                                Text(
                                    "本地题库概览",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.semantics { heading() },
                                )
                                Text(
                                    formatQbStorageBytes(state.storageStats.totalBytes),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.secondaryText,
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QbStatPill("规范题", state.catalogStats.totalQuestions.toString(), Modifier.weight(1f))
                                QbStatPill("原题记录", state.catalogStats.totalOccurrences.toString(), Modifier.weight(1f))
                                QbStatPill("题集", state.catalogStats.totalCollections.toString(), Modifier.weight(1f))
                                QbStatPill("题图", state.catalogStats.totalImages.toString(), Modifier.weight(1f))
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
                        value = formatQbStorageBytes(state.storageStats.totalBytes),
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

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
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
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            "删除(${targetIds.size})",
                            color = if (targetIds.isNotEmpty()) MaterialTheme.colorScheme.error else colors.secondaryText,
                        )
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
                        TextButton(
                            onClick = { multiSelectMode = true },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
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
                .background(kiyoriMistBackdropColors().sunkenFill)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            QbManageSegmentedTab("按文件夹管理", managerTab == 0, Modifier.weight(1f)) {
                managerTab = 0
                exitMultiSelect()
            }
            QbManageSegmentedTab("按导入来源 (${state.importRuns.size})", managerTab == 1, Modifier.weight(1f)) {
                managerTab = 1
                exitMultiSelect()
            }
        }

        if (state.allCollections.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(20.dp),
                ) {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriEmptyState(
                            title = "暂无本地题库",
                            message = "你可以导入外部题库文件，或在建库工作台手动创建。",
                            icon = Icons.Outlined.Folder,
                            tone = KiyoriSemanticTone.BLUE,
                            compact = true,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onOpenImport,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("导入题库") }
                            OutlinedButton(
                                onClick = onOpenBuilder,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text("自建题库") }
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
                                IconButton(
                                    onClick = { searchKeyword = "" },
                                    modifier = Modifier.size(48.dp),
                                ) {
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
                            KiyoriGlassCard(
                                onClick = {
                                    if (multiSelectMode) {
                                        if (checked) selectedFolderPaths.remove(entry.path) else selectedFolderPaths.add(entry.path)
                                    } else {
                                        workspace.openManageFolder(entry.path)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 16.dp,
                                containerColor = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f) else null,
                                borderColor = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else null,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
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
                            KiyoriEmptyState(
                                title = "未找到匹配题集",
                                message = "没有名称或路径包含「$trimmedQuery」的题集",
                                icon = Icons.Outlined.Search,
                                tone = KiyoriSemanticTone.BLUE,
                                compact = true,
                            )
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
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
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
                if (state.importRuns.isEmpty()) {
                    item(key = "runs-empty") {
                        KiyoriEmptyState(
                            title = "暂无导入批次记录",
                            message = "通过「导入题库」导入的文件将按批次展示在此。",
                            icon = Icons.Outlined.Inventory2,
                            tone = KiyoriSemanticTone.BLUE,
                            compact = true,
                        )
                    }
                }
                items(state.importRuns, key = { it.runId }) { run ->
                    KiyoriGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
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
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = KiyoriUiShapes.control,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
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
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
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
            message = "将立即删除所有已导入和自建的题库文件（共 ${state.catalogStats.totalCollections} 份题集、${state.catalogStats.totalQuestions} 道规范题）与派生索引，并立刻释放约 ${formatQbStorageBytes(state.storageStats.catalogBytes + state.storageStats.vectorBytes)} 存储空间。个人学习历史、笔记不受影响。",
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

// ==================== 包内共享管理辅助组件 ====================

@Composable
internal fun QbManageSegmentedTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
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
                overflow = TextOverflow.Ellipsis,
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
    val mistColors = kiyoriMistBackdropColors()
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Surface(
            onClick = { onNavigate("") },
            shape = KiyoriUiShapes.pill,
            color = mistColors.sunkenFill,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
        ) {
            Box(Modifier.heightIn(min = 36.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text("全部题库", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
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
                border = if (idx == segments.lastIndex) null else BorderStroke(KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
            ) {
                Box(Modifier.heightIn(min = 36.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                    Text(
                        seg,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (idx == segments.lastIndex) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (idx == segments.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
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
    KiyoriGlassCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        containerColor = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f) else null,
        borderColor = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.50f) else null,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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

@Composable
internal fun QbActiveImportTaskBanner(
    progressText: String,
    onCancel: () -> Unit,
) {
    KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
        contentPadding = PaddingValues(14.dp),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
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
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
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
                            .heightIn(min = 48.dp)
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
                Row(
                    modifier = Modifier.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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
internal fun QbStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = KiyoriUiShapes.control, color = kiyoriMistBackdropColors().sunkenFill) {
        Column(Modifier.padding(vertical = 8.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

internal fun formatQbStorageBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    return if (mb < 1024.0) "%.1f MB".format(mb) else "%.2f GB".format(mb / 1024.0)
}
