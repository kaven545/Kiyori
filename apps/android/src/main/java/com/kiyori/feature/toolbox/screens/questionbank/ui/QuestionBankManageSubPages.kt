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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.settings.hub.KiyoriSettingsDivider
import com.kiyori.ui.components.settings.hub.KiyoriSettingsGroupSection
import com.kiyori.ui.components.settings.hub.KiyoriSettingsRow
import com.kiyori.ui.components.settings.hub.KiyoriSettingsRowKind
import com.kiyori.ui.components.settings.hub.KiyoriSettingsSelection
import com.kiyori.ui.components.settings.hub.KiyoriSettingsSelectionOption
import com.kiyori.ui.components.settings.hub.KiyoriSettingsSelectionSheet
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.toolbox.screens.questionbank.DailyTrendPoint
import com.kiyori.feature.toolbox.screens.questionbank.ImportPreviewReport
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankParsers
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankVectorIndex
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.RawQuestionInput
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriChoiceDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDetailDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard

// ==================== 3. 子页面：导入外部题库 ====================

@Composable
internal fun QbImportSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
    onPickImportFile: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
        QbTopBar(title = "导入题库", subtitle = "支持多格式本地文件与 SQLite 题库包", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.importBusy) {
                item(key = "import-busy") {
                    QbActiveImportTaskBanner(
                        progressText = state.importProgressText,
                        onCancel = { workspace.cancelImport() },
                    )
                }
            }

            item(key = "import-entry-card") {
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(16.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.FileUpload, null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                "从本地文件导入",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.semantics { heading() },
                            )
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
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("选择文件导入")
                            }
                            FilledTonalButton(
                                onClick = { workspace.loadBuiltInDemoBank() },
                                enabled = !state.importBusy,
                                modifier = Modifier.heightIn(min = 48.dp),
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
internal fun QbIndexOptimizationSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    var showVectorDialog by remember { mutableStateOf(false) }
    var showClearVectorConfirm by remember { mutableStateOf(false) }

    val fts = state.searchIndexStatus
    val vec = state.vectorStatus

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
        QbTopBar(title = "索引与搜索优化", subtitle = "本地全文索引与语义向量索引管理", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. 本地全文索引 (FTS)
            item(key = "fts-card") {
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(16.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.Speed, null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    "本地全文检索引擎",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.semantics { heading() },
                                )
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
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = KiyoriUiShapes.control,
                                    ) {
                                        Icon(Icons.Outlined.Pause, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("暂停构建")
                                    }
                                    OutlinedButton(
                                        onClick = { workspace.cancelBackgroundFtsIndex() },
                                        modifier = Modifier.heightIn(min = 48.dp),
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
                                            modifier = Modifier.heightIn(min = 48.dp),
                                            shape = KiyoriUiShapes.control,
                                        ) {
                                            Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (fts.indexedCount > 0) "继续构建" else "开始构建索引")
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { workspace.startBackgroundFtsIndex(reset = true) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = KiyoriUiShapes.control,
                                    ) {
                                        Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("从头重建")
                                    }
                                    if (fts.indexedCount > 0) {
                                        TextButton(
                                            onClick = { workspace.cancelBackgroundFtsIndex() },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        ) {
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
                        } else {
                            Text(
                                "当前暂无题目，导入或新建题库后可自动建立本地全文检索索引。",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.secondaryText,
                            )
                        }
                    }
                }
            }

            // 2. 语义向量索引
            item(key = "vector-card") {
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(16.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.Hub, null, tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    "语义与混合检索索引",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.semantics { heading() },
                                )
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
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Icon(Icons.Outlined.Pause, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("暂停并保存进度")
                                }
                                OutlinedButton(
                                    onClick = { workspace.cancelBuildVectorIndex() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = KiyoriUiShapes.control,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                ) {
                                    Text("取消构建")
                                }
                            }
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showVectorDialog = true },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text("配置嵌入服务")
                                }
                                if (state.vectorConfig.baseUrl.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = { workspace.testVectorConnection() },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = KiyoriUiShapes.control,
                                    ) {
                                        Text("测试连通")
                                    }
                                }
                                FilledTonalButton(
                                    onClick = { workspace.startBuildVectorIndex() },
                                    enabled = state.vectorConfig.baseUrl.isNotBlank() && state.catalogStats.totalQuestions > 0,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text(if (vec.ready || vec.indexedCount > 0) "增量续建索引" else "极速构建索引")
                                }
                                if (vec.ready || vec.indexedCount > 0) {
                                    TextButton(
                                        onClick = { showClearVectorConfirm = true },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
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
                        Row(
                            modifier = Modifier.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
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
internal fun QbPracticePrefsSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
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

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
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
                                Text(
                                    "近 7 日刷题趋势",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.semantics { heading() },
                                )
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
internal fun QbDataStorageSubPage(
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onBack: () -> Unit,
) {
    var showClearCatalogConfirm by remember { mutableStateOf(false) }
    var showClearWrongConfirm by remember { mutableStateOf(false) }
    var showClearFavConfirm by remember { mutableStateOf(false) }
    var showClearArchiveConfirm by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().kiyoriMistBackdrop(kiyoriMistBackdropColors())) {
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
                        QbStatPill("题库文件", formatQbStorageBytes(state.storageStats.catalogBytes), Modifier.weight(1f))
                        QbStatPill("学习记录", formatQbStorageBytes(state.storageStats.stateBytes), Modifier.weight(1f))
                        QbStatPill("语义索引", formatQbStorageBytes(state.storageStats.vectorBytes), Modifier.weight(1f))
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
                            OutlinedButton(
                                onClick = { workspace.exportCatalog("jsonl") },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("导出题库 JSONL")
                            }
                            OutlinedButton(
                                onClick = { workspace.exportCatalog("csv") },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("导出题库 CSV")
                            }
                            OutlinedButton(
                                onClick = { workspace.exportStudyData("jsonl") },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("导出学习记录 JSONL")
                            }
                            OutlinedButton(
                                onClick = { workspace.exportStudyData("csv") },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = KiyoriUiShapes.control,
                            ) {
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
            message = "将立即删除全部 ${state.catalogStats.totalCollections} 份题集（${state.catalogStats.totalQuestions} 道规范题）与索引文件，释放约 ${formatQbStorageBytes(state.storageStats.catalogBytes + state.storageStats.vectorBytes)} 空间。个人学习记录与笔记不受影响。",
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

// ==================== 趋势图与导入预检卡片 ====================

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
)

@Composable
internal fun ImportPreviewCommitCard(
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
            Row(
                modifier = Modifier.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
            KiyoriGlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 14.dp,
                contentPadding = PaddingValues(10.dp),
            ) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.Tune, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("字段列映射 (${customMapping.size} 项已匹配)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(
                            onClick = { showMappingEditor = !showMappingEditor },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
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
                                        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 8.dp),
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
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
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
                Surface(shape = KiyoriUiShapes.small, color = kiyoriMistBackdropColors().sunkenFill) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                TextButton(
                    onClick = { showErrorDetails = true },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("查看详情", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { workspace.clearStagedImport() },
                enabled = !busy,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = KiyoriUiShapes.control,
            ) {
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
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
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

// ==================== 7. 独立自建题库工作台子页 ====================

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
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "目标题集",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.semantics { heading() },
                            )
                            if (state.allCollections.isNotEmpty()) {
                                TextButton(
                                    onClick = { appendToExisting = !appendToExisting },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(if (appendToExisting) "改为新建题集" else "追加到已有题集")
                                }
                            }
                        }
                        if (appendToExisting && state.allCollections.isNotEmpty()) {
                            Surface(
                                onClick = { showPickExistingDialog = true },
                                shape = KiyoriUiShapes.control,
                                color = kiyoriMistBackdropColors().sunkenFill,
                                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 10.dp),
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
                        .background(kiyoriMistBackdropColors().sunkenFill)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(0 to "逐题录入", 1 to "文本粘贴解析", 2 to "AI 智能出题").forEach { (idx, label) ->
                        QbManageSegmentedTab(label, builderMode == idx, Modifier.weight(1f)) { builderMode = idx }
                    }
                }
            }

            when (builderMode) {
                0 -> {
                    item(key = "manual-editor") {
                        KiyoriGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 20.dp,
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("题型", style = MaterialTheme.typography.labelMedium, modifier = Modifier.semantics { heading() })
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    listOf("单选题", "多选题", "判断题", "填空题", "简答题", "A1型题", "A2型题", "A3/A4型题", "X型题").forEach { t ->
                                        KiyoriCapsuleChip(
                                            label = t,
                                            selected = rawType == t,
                                            onClick = { rawType = t },
                                            compact = true,
                                        )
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
                                            if (optionTexts.size < 10) {
                                                TextButton(
                                                    onClick = { optionTexts.add("") },
                                                    modifier = Modifier.heightIn(min = 48.dp),
                                                ) { Text("+ 选项") }
                                            }
                                            if (optionTexts.size > 2) {
                                                TextButton(
                                                    onClick = { optionTexts.removeAt(optionTexts.lastIndex) },
                                                    modifier = Modifier.heightIn(min = 48.dp),
                                                ) { Text("- 删末项") }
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
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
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
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("保存到题库（共 ${stagedQuestions.size} 题）")
                            }
                        }
                    }
                }
                1 -> {
                    item(key = "batch-paste") {
                        KiyoriGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 20.dp,
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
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
                        KiyoriGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 20.dp,
                            contentPadding = PaddingValues(14.dp),
                        ) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        "AI 自动命制结构化题库",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.semantics { heading() },
                                    )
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
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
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
