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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.TrackChanges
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
import com.kiyori.feature.toolbox.screens.questionbank.DailyTrendPoint
import com.kiyori.feature.toolbox.screens.questionbank.ImportPreviewReport
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankParsers
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankVectorIndex
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.RawQuestionInput
import com.kiyori.feature.toolbox.screens.questionbank.StudySubPage
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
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

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        QbTopBar(title = "题库管理与构建", subtitle = "导入、建库、语义索引与数据导出", onBack = onBack)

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
                            Text(state.importProgressText.ifBlank { "正在处理…" }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            // 1. 题库总览与近 7 日学习趋势
            item(key = "overview-and-trend") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            StatPill("规范题", state.catalogStats.totalQuestions.toString(), Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            StatPill("原题记录", state.catalogStats.totalOccurrences.toString(), Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            StatPill("题集", state.catalogStats.totalCollections.toString(), Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            StatPill("题图", state.catalogStats.totalImages.toString(), Modifier.weight(1f))
                        }

                        state.todaySummary?.trend7Days?.takeIf { it.isNotEmpty() }?.let { trend ->
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Text("近 7 日刷题趋势", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            SevenDayBarChart(trend)
                        }
                    }
                }
            }

            // 2. 多格式导入中心（含预检卡片）
            item(key = "import-hub") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.FileUpload, null, tint = MaterialTheme.colorScheme.primary)
                            Text("导入外部题库", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "支持直接导入 medical-web-server 生成的 catalog.sqlite3（完整保留全部医学题库、A3/A4病例组与题图），也支持 .xlsx / .docx / .json / .jsonl / .csv 与包含多级目录的 .zip 题库压缩包。",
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
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            ImportPreviewCommitCard(preview = preview, busy = state.importBusy, workspace = workspace)
                        }
                    }
                }
            }

            // 3. 题库构建中心（手动建库 / 智能粘贴 / AI 出题 / 题集管理）
            item(key = "builder-hub") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.LibraryAdd, null, tint = MaterialTheme.colorScheme.primary)
                            Text("自建与管理题库", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "支持逐题精编、粘贴纯文本批量解析建库、或让 Kiyori AI 根据笔记/主题自动命制结构化题库。在聊天中也可直接让 Kiyori AI 调用 question_bank 工具帮你检索、出题与管理。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onOpenSubPage(StudySubPage.BUILDER) },
                                modifier = Modifier.weight(1f),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("打开建库工作台")
                            }
                            OutlinedButton(
                                onClick = { showCollectionManager = !showCollectionManager },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text(if (showCollectionManager) "收起题集" else "管理题集")
                            }
                        }

                        if (showCollectionManager) {
                            val cols = remember(state.revision) { workspace.db.listAllCollections() }
                            if (cols.isEmpty()) {
                                Text("暂无题集", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    cols.take(30).forEach { col ->
                                        Surface(
                                            shape = KiyoriUiShapes.small,
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        ) {
                                            Row(
                                                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(Modifier.weight(1f)) {
                                                    Text(col.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text("${col.displayPath} · ${col.questionCount} 题", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                IconButton(onClick = { workspace.deleteCollection(col.collectionId) }) {
                                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "删除题集", tint = MaterialTheme.colorScheme.error)
                                                }
                                            }
                                        }
                                    }
                                    if (cols.size > 30) {
                                        Text("仅展示前 30 份题集（共 ${cols.size} 份）", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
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
                            "本地 FTS4 关键词搜题无需联网。配置 OpenAI 兼容嵌入模型（如 Qwen/Qwen3-Embedding-0.6B）并构建本地向量索引后，可在搜题页启用“语义”和“混合”检索。",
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

            // 5. 数据导出（题库 JSONL/CSV + 个人学习数据 JSONL/CSV）
            item(key = "export-hub") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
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

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("导入预检：${preview.fileName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        val summary = when {
            preview.isSqliteCatalog -> "检测到 medical-web-server / SQLite 规范题库：${preview.sqliteCollectionCount} 个题集，${preview.sqliteQuestionCount} 道规范题"
            preview.isZipArchive -> "检测到 ZIP 题库目录压缩包：包含 ${preview.validRows} 份可解析题库文件（保留原目录层级）"
            else -> "有效题目 ${preview.validRows} 条 · 跳过/异常 ${preview.errorRows} 条 · 检测字段 ${preview.detectedColumns.size} 列"
        }
        Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)

        if (preview.isSqliteCatalog) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                Text("替换现有题库（不勾选则增量合并；个人学习记录始终保留）", style = MaterialTheme.typography.bodySmall)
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

        if (preview.samples.isNotEmpty()) {
            Text("标准化样例预览（前 ${preview.samples.size} 条）：", style = MaterialTheme.typography.labelMedium)
            preview.samples.take(3).forEach { s ->
                Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("[${s.rawType.ifBlank { "自动识别" }}] ${s.stem}", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("选项 ${s.options.size} 项 · 答案：${s.answer.ifBlank { "无" }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (preview.errors.isNotEmpty()) {
            Text(
                "注意：${preview.errors.take(2).joinToString("；")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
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
    var exam by remember { mutableStateOf("自建题库") }
    var subject by remember { mutableStateOf("综合练习") }
    var title by remember { mutableStateOf("我的自定义题集") }

    // Single question editor state
    var rawType by remember { mutableStateOf("单选题") }
    var sharedCaseStem by remember { mutableStateOf("") }
    var stem by remember { mutableStateOf("") }
    val optionTexts = remember { mutableStateListOf("", "", "", "") }
    var answer by remember { mutableStateOf("A") }
    var point by remember { mutableStateOf("") }
    var explanation by remember { mutableStateOf("") }
    val stagedQuestions = remember { mutableStateListOf<RawQuestionInput>() }

    // Batch paste state
    var rawPaste by remember { mutableStateOf("") }

    // AI generation state
    var aiTopic by remember { mutableStateOf("") }
    var aiCount by remember { mutableStateOf("5") }
    var aiType by remember { mutableStateOf("单选题") }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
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
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("目标题集信息", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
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

            item(key = "mode-tabs") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "逐题录入", 1 to "文本粘贴解析", 2 to "AI 智能出题").forEach { (idx, label) ->
                        Surface(
                            onClick = { builderMode = idx },
                            modifier = Modifier.weight(1f),
                            shape = KiyoriUiShapes.control,
                            color = if (builderMode == idx) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, if (builderMode == idx) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Box(Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (builderMode == idx) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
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
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                            if (optionTexts.size < 10) {
                                                TextButton(onClick = { optionTexts.add("") }) { Text("+ 选项") }
                                            }
                                            if (optionTexts.size > 2) {
                                                TextButton(onClick = { optionTexts.removeAt(optionTexts.lastIndex) }) { Text("- 删除末项") }
                                            }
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
                                    workspace.createCollectionAndAddQuestions(exam, "", subject, title, copy) {
                                        stagedQuestions.clear()
                                    }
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
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                                            workspace.createCollectionAndAddQuestions(exam, "", subject, title, parsedPreview) {
                                                rawPaste = ""
                                            }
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
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
}
