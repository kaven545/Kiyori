package com.kiyori.feature.toolbox.screens.questionbank.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.toolbox.screens.questionbank.CollectionSummary
import com.kiyori.feature.toolbox.screens.questionbank.DailyTrendPoint
import com.kiyori.feature.toolbox.screens.questionbank.ImportPreviewReport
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuestionBankManageTab(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
    onPickImportFile: () -> Unit,
    onOpenSubPage: (StudySubPage) -> Unit,
) {
    var showGoalDialog by remember { mutableStateOf(false) }
    var showVectorDialog by remember { mutableStateOf(false) }
    var showClearVectorConfirm by remember { mutableStateOf(false) }
    var showCollectionManager by remember { mutableStateOf(false) }
    var collectionFilter by remember { mutableStateOf("") }
    var renamingCollection by remember { mutableStateOf<CollectionSummary?>(null) }
    var deletingCollection by remember { mutableStateOf<CollectionSummary?>(null) }
    var showMergeDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(kiyoriSurfaceColors().groupedPage)) {
        QbTopBar(title = "管理", subtitle = "导入、索引、建库与导出", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.importBusy) {
                item(key = "busy-progress") {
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
                                    state.importProgressText.ifBlank { "正在处理…" },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { workspace.cancelImport() }) {
                                    Text("取消任务", color = MaterialTheme.colorScheme.error)
                                }
                            }
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            if (state.searchIndexStatus.engine == "fts4_building" || state.searchIndexStatus.engine == "fts4_pending") {
                item(key = "manage-fts-banner") {
                    QbSearchIndexProgressBanner(
                        status = state.searchIndexStatus,
                        onResume = { workspace.startBackgroundFtsIndex(reset = false) },
                        onPause = { workspace.cancelBackgroundFtsIndex() },
                    )
                }
            }

            // 1. 本地题库运行概览与近 7 日学习趋势
            item(key = "overview-and-trend") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("本地题库概览", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            TextButton(onClick = { showGoalDialog = true }) {
                                Icon(Icons.Outlined.TrackChanges, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("每日目标")
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatPill("规范题", state.catalogStats.totalQuestions.toString(), Modifier.weight(1f))
                            StatPill("原题记录", state.catalogStats.totalOccurrences.toString(), Modifier.weight(1f))
                            StatPill("题集", state.catalogStats.totalCollections.toString(), Modifier.weight(1f))
                            StatPill("题图", state.catalogStats.totalImages.toString(), Modifier.weight(1f))
                        }

                        // 全文检索引擎状态行
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.Speed, null, modifier = Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                                val idxLabel = when (state.searchIndexStatus.engine) {
                                    "fts5_native" -> "FTS5 原生极速索引已零耗时启用"
                                    "fts4_ready" -> "FTS4 全文索引已就绪 (${state.searchIndexStatus.indexedCount}题)"
                                    "fts4_building" -> "后台优化中 (${state.searchIndexStatus.indexedCount}/${state.searchIndexStatus.totalQuestions})"
                                    "fts4_pending" -> "待续建 (${state.searchIndexStatus.indexedCount}/${state.searchIndexStatus.totalQuestions})"
                                    else -> "暂无索引"
                                }
                                Text(idxLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (state.catalogStats.totalQuestions > 0 && state.searchIndexStatus.engine != "fts5_native") {
                                TextButton(onClick = {
                                    if (state.searchIndexStatus.building) workspace.cancelBackgroundFtsIndex()
                                    else workspace.startBackgroundFtsIndex(reset = state.searchIndexStatus.isReady)
                                }) {
                                    Text(
                                        when {
                                            state.searchIndexStatus.building -> "暂停"
                                            state.searchIndexStatus.isReady -> "重建"
                                            else -> "继续构建"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                        }

                        state.todaySummary?.trend7Days?.takeIf { it.isNotEmpty() }?.let { trend ->
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Text("近 7 日刷题趋势", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            SevenDayBarChart(trend)
                        }
                    }
                }
            }

            // 2. 多格式导入中心（秒级 catalog.sqlite3 + 交互式字段映射预检）
            item(key = "import-hub") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.FileUpload, null, tint = MaterialTheme.colorScheme.primary)
                            Text("导入外部题库", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "支持秒级原子导入 medical-web-server 的 catalog.sqlite3（7 万+ 题数秒可用，绝不覆盖个人错题/收藏/笔记），也支持 .xlsx / .docx / .json / .jsonl / .csv（含自定义列映射预检）及多级目录 .zip。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            ImportPreviewCommitCard(preview = preview, busy = state.importBusy, workspace = workspace)
                        }
                    }
                }
            }

            // 3. 题库构建与题集管理（支持筛选、重命名/移动、合并与删除，零 UI 线程 DB 查询）
            item(key = "builder-hub") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.LibraryAdd, null, tint = MaterialTheme.colorScheme.primary)
                            Text("自建与管理题库", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "支持逐题精编、粘贴文本批量解析、AI 自动命制结构化题库，以及题集重命名、目录移动与多题集合并。聊天中也可直接让 Kiyori AI 调用 question_bank 工具协助建库与组卷。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onOpenSubPage(StudySubPage.BUILDER) },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("建库工作台")
                            }
                            OutlinedButton(
                                onClick = { showCollectionManager = !showCollectionManager },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text(if (showCollectionManager) "收起题集" else "管理题集 (${state.allCollections.size})")
                            }
                            if (state.allCollections.size >= 2) {
                                OutlinedButton(
                                    onClick = { showMergeDialog = true },
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.MergeType, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("合并题集")
                                }
                            }
                        }

                        if (showCollectionManager) {
                            val filteredCols = remember(state.allCollections, collectionFilter) {
                                val kw = collectionFilter.trim()
                                if (kw.isEmpty()) state.allCollections
                                else state.allCollections.filter {
                                    it.title.contains(kw, ignoreCase = true) || it.displayPath.contains(kw, ignoreCase = true)
                                }
                            }
                            if (state.allCollections.size > 8) {
                                KiyoriOutlinedTextField(
                                    value = collectionFilter,
                                    onValueChange = { collectionFilter = it },
                                    placeholder = { Text("筛选题集名称或路径…") },
                                    leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            if (filteredCols.isEmpty()) {
                                Text("无匹配题集", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    filteredCols.take(40).forEach { col ->
                                        Surface(
                                            shape = KiyoriUiShapes.small,
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        ) {
                                            Row(
                                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(col.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text("${col.displayPath} · ${col.questionCount} 题", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                IconButton(onClick = { renamingCollection = col }) {
                                                    Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = "重命名/移动", modifier = Modifier.size(18.dp))
                                                }
                                                IconButton(onClick = { deletingCollection = col }) {
                                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除题集", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                        }
                                    }
                                    if (filteredCols.size > 40) {
                                        Text("展示前 40 份（共匹配 ${filteredCols.size} 份），请用上方搜索框定位", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. 语义向量搜索配置与构建
            item(key = "vector-hub") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.Hub, null, tint = MaterialTheme.colorScheme.primary)
                                Text("语义与混合检索索引", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                if (state.vectorStatus.ready) "已就绪 (${state.vectorStatus.indexedCount}题)" else "未构建",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (state.vectorStatus.ready) QbSemanticPalette.correctGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "本地关键词搜题无需联网。配置 OpenAI 兼容嵌入模型（如 Qwen/Qwen3-Embedding-0.6B）并构建本地向量索引后，可在搜题页启用“语义”和“混合”检索。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (state.vectorStatus.building) {
                            Text(state.vectorStatus.progressMessage, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            LinearProgressIndicator(
                                progress = {
                                    if (state.vectorStatus.totalQuestions > 0) {
                                        state.vectorStatus.progressCount.toFloat() / state.vectorStatus.totalQuestions.toFloat()
                                    } else 0f
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedButton(onClick = { workspace.cancelBuildVectorIndex() }, shape = KiyoriUiShapes.control) {
                                Text("取消构建")
                            }
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { showVectorDialog = true }, shape = KiyoriUiShapes.control) {
                                    Text("配置嵌入服务")
                                }
                                FilledTonalButton(
                                    onClick = { workspace.startBuildVectorIndex() },
                                    enabled = state.vectorConfig.baseUrl.isNotBlank() && state.catalogStats.totalQuestions > 0,
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text(if (state.vectorStatus.ready) "增量更新索引" else "构建语义索引")
                                }
                                if (state.vectorStatus.ready) {
                                    TextButton(onClick = { showClearVectorConfirm = true }) {
                                        Text("删除索引", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. 数据导出
            item(key = "export-hub") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.FileDownload, null, tint = MaterialTheme.colorScheme.primary)
                            Text("导出数据 (Download/Kiyori/QuestionBank)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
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
        }
    }

    if (showGoalDialog) {
        val goals = state.todaySummary?.goals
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

    if (showVectorDialog) {
        var baseUrl by remember { mutableStateOf(state.vectorConfig.baseUrl) }
        var apiKey by remember { mutableStateOf("") }
        var model by remember { mutableStateOf(state.vectorConfig.model.ifBlank { "Qwen/Qwen3-Embedding-0.6B" }) }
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
                        Text("派生请求地址：$derivedPreview", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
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
                        onValueChange = { apiKey = it },
                        label = { Text(if (state.vectorConfig.hasApiKey) "API 密钥（留空保持已存 ${state.vectorConfig.apiKeyMasked}）" else "API 密钥") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                KiyoriDialogConfirmButton("保存配置", onClick = {
                    workspace.saveVectorConfig(baseUrl, apiKey.takeIf { it.isNotBlank() }, model)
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
                    KiyoriOutlinedTextField(value = newExam, onValueChange = { newExam = it }, label = { Text("顶层分类/考试") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    KiyoriOutlinedTextField(value = newKind, onValueChange = { newKind = it }, label = { Text("题库类型") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    KiyoriOutlinedTextField(value = newSubject, onValueChange = { newSubject = it }, label = { Text("学科") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                collections.take(20).forEach { col ->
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
                collections.filter { it.collectionId != targetId }.take(20).forEach { col ->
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
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    "image_ids" to "题目图片",
)

@Composable
private fun ImportPreviewCommitCard(
    preview: ImportPreviewReport,
    busy: Boolean,
    workspace: QuestionBankWorkspace,
) {
    var exam by remember(preview.fileName) { mutableStateOf(if (preview.isSqliteCatalog) "" else "导入题库") }
    var kind by remember(preview.fileName) { mutableStateOf("") }
    var subject by remember(preview.fileName) { mutableStateOf("") }
    var title by remember(preview.fileName) { mutableStateOf(preview.fileName.substringBeforeLast('.')) }
    var replaceExisting by remember(preview.fileName) { mutableStateOf(false) }
    var showMappingEditor by remember(preview.fileName) { mutableStateOf(false) }
    var pickingFieldKey by remember { mutableStateOf<String?>(null) }
    var showErrorDetails by remember { mutableStateOf(false) }

    val customMapping = remember(preview.fileName, preview.suggestedMapping) {
        mutableStateMapOf<String, String>().apply { putAll(preview.suggestedMapping) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("导入预检：${preview.fileName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        val summary = when {
            preview.isSqliteCatalog -> buildString {
                append("检测到 SQLite 规范题库：${preview.sqliteCollectionCount} 个题集，${preview.sqliteQuestionCount} 道规范题")
                if (preview.sqliteOccurrenceCount > 0) append("，${preview.sqliteOccurrenceCount} 条原题")
                if (preview.sqliteImageCount > 0) append("，${preview.sqliteImageCount} 张题图")
            }
            preview.isZipArchive -> "检测到 ZIP 题库目录压缩包：包含 ${preview.validRows} 份可解析题库文件（保留原目录层级）"
            else -> "有效题目 ${preview.validRows} 条 · 异常/跳过 ${preview.errorRows} 条 · 检测字段 ${preview.detectedColumns.size} 列"
        }
        Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)

        if (preview.isSqliteCatalog) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                Text(
                    "替换现有题库（原子替换秒级完成；不勾选则 SQL 批量合并；个人学习记录始终保留）",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KiyoriOutlinedTextField(
                    value = exam,
                    onValueChange = { exam = it },
                    label = { Text("顶层分类/考试") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                KiyoriOutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("学科/子目录") },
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

        // 交互式自定义字段映射（XLSX / CSV / JSON / JSONL）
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
            Text("标准化样例预览（前 ${preview.samples.size} 条）：", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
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
                enabled = !busy && (preview.isSqliteCatalog || preview.validRows > 0),
                modifier = Modifier.weight(1f),
                shape = KiyoriUiShapes.control,
            ) {
                Text("确认导入题库")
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

    Column(Modifier.fillMaxSize().background(kiyoriSurfaceColors().groupedPage)) {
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
                                    label = { Text("分类 / 考试") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                KiyoriOutlinedTextField(
                                    value = subject,
                                    onValueChange = { subject = it },
                                    label = { Text("学科 / 章节") },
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
                        .height(40.dp)
                        .clip(KiyoriUiShapes.control)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(0 to "逐题录入", 1 to "文本粘贴解析", 2 to "AI 智能出题").forEach { (idx, label) ->
                        Surface(
                            onClick = { builderMode = idx },
                            modifier = Modifier.weight(1f).fillMaxSize(),
                            shape = KiyoriUiShapes.small,
                            color = if (builderMode == idx) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent,
                            shadowElevation = if (builderMode == idx) 1.dp else 0.dp,
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (builderMode == idx) FontWeight.Bold else FontWeight.Normal,
                                    color = if (builderMode == idx) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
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
                                        label = { Text("共用病例题干（可选）") },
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
                                        Text("示例：\n1.[A1型题] 正常成人静息心率范围是？\nA. 40-60次/分\nB. 60-100次/分\nC. 100-120次/分\n答案：B\n解析：正常窦性心律为60-100次/分。")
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
