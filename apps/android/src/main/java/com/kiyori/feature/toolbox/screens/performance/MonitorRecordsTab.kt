package com.kiyori.feature.toolbox.screens.performance

import android.content.ClipData
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriLayoutTokens
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.performance.monitor.MonitorRecord
import com.kiyori.runtime.performance.monitor.MonitorRecordDetail
import com.kiyori.runtime.performance.monitor.MonitorState
import com.kiyori.runtime.performance.monitor.PerformanceMonitor
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.KiyoriTextInputDialog
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MonitorRecordsTab(
    monitor: PerformanceMonitor,
    state: MonitorState,
    selected: MonitorRecord?,
    onSelect: (MonitorRecord?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val feedback = rememberKiyoriSnackbarFeedback()

    var records by remember { mutableStateOf<List<MonitorRecord>>(emptyList()) }
    var recordsLoading by remember { mutableStateOf(true) }
    var recordsError by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }

    var detail by remember { mutableStateOf<MonitorRecordDetail?>(null) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var analysisGeneration by remember { mutableIntStateOf(0) }

    var renaming by remember { mutableStateOf<MonitorRecord?>(null) }
    var deleting by remember { mutableStateOf<MonitorRecord?>(null) }
    var exportingId by rememberSaveable { mutableStateOf<String?>(null) }

    val csvExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val id = exportingId
        exportingId = null
        if (uri != null && id != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "无法打开导出目标" }
                            .use { monitor.records.exportCsv(id, it) }
                    }
                    feedback.show("CSV 监控记录已导出")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    KiyoriLogger.e("PerformanceMonitor", "记录导出失败", error)
                    feedback.show("导出失败：${error.message}")
                }
            }
        }
    }

    LaunchedEffect(revision, state.recording) {
        recordsLoading = true
        recordsError = null
        try {
            records = withContext(Dispatchers.IO) { monitor.records.list() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            KiyoriLogger.e("PerformanceMonitor", "记录读取失败", error)
            recordsError = "读取记录失败：${error.message}"
        } finally {
            recordsLoading = false
        }
    }

    LaunchedEffect(selected?.id, analysisGeneration) {
        detail = null
        detailError = null
        selected?.let { record ->
            try {
                detail = withContext(Dispatchers.IO) { monitor.records.loadDetail(record.id) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                KiyoriLogger.e("PerformanceMonitor", "记录分析失败", error)
                detailError = "分析失败：${error.message}"
            }
        }
    }

    BackHandler(enabled = selected != null) { onSelect(null) }

    val filteredRecords = remember(records, query) {
        if (query.isBlank()) records
        else records.filter { r ->
            (r.title?.contains(query, true) == true) ||
                (r.packageName?.contains(query, true) == true) ||
                r.id.contains(query, true)
        }
    }

    val totalBytes = remember(records) { records.sumOf { it.bytes } }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        if (selected != null) {
            RecordDetailAnalyzerView(
                record = selected,
                detail = detail,
                detailError = detailError,
                onBack = { onSelect(null) },
                onRetry = { analysisGeneration++ },
                onRename = { renaming = selected },
                onExportCsv = {
                    exportingId = selected.id
                    csvExporter.launch("Kiyori-perf-${selected.id.take(8)}.csv")
                },
                onCopyReport = {
                    scope.launch {
                        try {
                            val report = withContext(Dispatchers.IO) { monitor.records.exportMarkdownReport(selected.id) }
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori Performance Report", report)))
                            feedback.show("已复制 Markdown 性能分析报告")
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            KiyoriLogger.e("PerformanceMonitor", "复制报告失败", error)
                            feedback.show("复制失败：${error.message}")
                        }
                    }
                },
                onDelete = { deleting = selected },
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = KiyoriLayoutTokens.formMaxWidth)
                    .fillMaxSize()
                    .padding(horizontal = KiyoriLayoutTokens.pagePadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
            ) {
                // 顶部汇总栏 + 搜索
                item(key = "header") {
                    ToolboxSection(
                        title = "本机监控档案",
                        icon = Icons.Outlined.History,
                        trailing = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                KiyoriStatusBadge(
                                    label = "${records.size} 条 · ${formatFileSizeBytes(totalBytes)}",
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                IconButton(
                                    onClick = { revision++ },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Outlined.Refresh, "刷新记录", Modifier.size(18.dp))
                                }
                            }
                        },
                    ) {
                        KiyoriSearchField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = "搜索备注名称、包名或记录 ID",
                            leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                            trailingIcon = if (query.isNotEmpty()) {
                                {
                                    IconButton(onClick = { query = "" }) {
                                        Icon(Icons.Outlined.Close, "清空", Modifier.size(18.dp))
                                    }
                                }
                            } else null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "记录私有保存在本机，不自动上传；支持时间轴交互式回放、CSV 原始导出与基准摘要复制。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (recordsLoading) {
                    item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                }

                recordsError?.let { error ->
                    item(key = "error") {
                        Surface(
                            shape = KiyoriUiShapes.card,
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(error, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { revision++ }) { Text("重试") }
                            }
                        }
                    }
                }

                if (!recordsLoading && recordsError == null && filteredRecords.isEmpty()) {
                    item(key = "empty") {
                        Surface(
                            shape = KiyoriUiShapes.card,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    Icons.Outlined.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(36.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                )
                                Text(
                                    text = if (query.isNotBlank()) "未找到匹配的记录" else "尚无保存的性能记录",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (query.isNotBlank()) "请尝试更换关键词。" else "点击顶部「开始记录」，切换到游戏或应用运行后结束保存，即可在此深度分析。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                items(filteredRecords, key = { it.id }) { record ->
                    val isActive = record.id == state.recordId
                    RecordSessionCard(
                        record = record,
                        isActive = isActive,
                        onOpenDetail = { onSelect(record) },
                        onRename = { renaming = record },
                        onExportCsv = {
                            exportingId = record.id
                            csvExporter.launch("Kiyori-perf-${record.id.take(8)}.csv")
                        },
                        onDelete = { deleting = record },
                    )
                }

                item(key = "bottom_spacer") { Spacer(Modifier.height(12.dp)) }
            }
        }

        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    renaming?.let { target ->
        KiyoriTextInputDialog(
            title = "编辑记录备注",
            initialValue = target.title.orEmpty(),
            label = "备注标题（留空恢复默认）",
            placeholder = "例如：原神须弥跑图 60帧高画质",
            validate = { text -> if (text.trim().length > 80) "最多 80 个字符" else null },
            onDismiss = { renaming = null },
            onConfirm = { newTitle ->
                renaming = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { monitor.records.rename(target.id, newTitle) }
                        if (selected?.id == target.id) {
                            onSelect(selected.copy(title = newTitle.trim().takeIf { it.isNotEmpty() }))
                        }
                        revision++
                        feedback.show("记录备注已更新")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        KiyoriLogger.e("PerformanceMonitor", "记录重命名失败", error)
                        feedback.show("更新失败：${error.message}")
                    }
                }
            },
        )
    }

    deleting?.let { target ->
        KiyoriConfirmDialog(
            title = "删除此性能记录？",
            message = "将永久删除本机记录「${target.title ?: target.packageName ?: "设备概览"}」（${formatFileSizeBytes(target.bytes)}），无法撤销。",
            confirmText = "确认删除",
            destructive = true,
            onDismiss = { deleting = null },
            onConfirm = {
                deleting = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { monitor.records.delete(target.id) }
                        if (selected?.id == target.id) onSelect(null)
                        revision++
                        feedback.show("已删除记录")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        KiyoriLogger.e("PerformanceMonitor", "记录删除失败", error)
                        feedback.show("删除失败：${error.message}")
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordSessionCard(
    record: MonitorRecord,
    isActive: Boolean,
    onOpenDetail: () -> Unit,
    onRename: () -> Unit,
    onExportCsv: () -> Unit,
    onDelete: () -> Unit,
) {
    val canInspect = !isActive && record.error == null
    val statusLabel = when {
        isActive -> "正在记录"
        record.error != null -> "损坏"
        record.interrupted -> "中断恢复"
        else -> "完整保存"
    }
    val statusTone = when {
        isActive -> performanceToneColors(KiyoriSemanticTone.GREEN)
        record.error != null -> performanceToneColors(KiyoriSemanticTone.RED)
        record.interrupted -> performanceToneColors(KiyoriSemanticTone.ORANGE)
        else -> performanceToneColors(KiyoriSemanticTone.BLUE)
    }

    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.card)
            .clickable(enabled = canInspect, onClick = onOpenDetail),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = record.title ?: record.packageName ?: "设备综合概览",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(record.startedMs)))
                            record.durationMs?.let { append(" · ${formatDurationClock(it)}") }
                            append(" · ${formatFileSizeBytes(record.bytes)}")
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                KiyoriStatusBadge(
                    label = statusLabel,
                    containerColor = statusTone.container,
                    contentColor = statusTone.icon,
                )
            }

            // 如果记录有缓存的封口摘要 KPI，直接在列表卡片上亮出核心指标
            if (record.avgFps != null || record.avgCpu != null || record.maxTemp != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    record.avgFps?.let {
                        KiyoriStatusBadge(
                            label = "FPS ${monitorNumber(it)}",
                            containerColor = performanceToneColors(KiyoriSemanticTone.GREEN).container,
                            contentColor = performanceToneColors(KiyoriSemanticTone.GREEN).icon,
                        )
                    }
                    record.onePercentLow?.let {
                        KiyoriStatusBadge(
                            label = "1%L ${monitorNumber(it)}",
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    record.avgCpu?.let {
                        KiyoriStatusBadge(
                            label = "CPU ${monitorNumber(it, 0)}%",
                            containerColor = performanceToneColors(KiyoriSemanticTone.BLUE).container,
                            contentColor = performanceToneColors(KiyoriSemanticTone.BLUE).icon,
                        )
                    }
                    record.avgGpu?.let {
                        KiyoriStatusBadge(
                            label = "GPU ${monitorNumber(it, 0)}%",
                            containerColor = performanceToneColors(KiyoriSemanticTone.PURPLE).container,
                            contentColor = performanceToneColors(KiyoriSemanticTone.PURPLE).icon,
                        )
                    }
                    record.maxTemp?.let {
                        KiyoriStatusBadge(
                            label = "峰值 ${monitorNumber(it)}°C",
                            containerColor = thermalToneForCelsius(it).container,
                            contentColor = thermalToneForCelsius(it).icon,
                        )
                    }
                }
            }

            record.error?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilledTonalButton(
                    onClick = onOpenDetail,
                    enabled = canInspect,
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.Analytics, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("分析详情")
                }
                OutlinedButton(
                    onClick = onExportCsv,
                    enabled = canInspect,
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.Download, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("导出 CSV")
                }
                if (canInspect) {
                    TextButton(onClick = onRename) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("备注")
                    }
                }
                TextButton(
                    onClick = onDelete,
                    enabled = !isActive,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("删除")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordDetailAnalyzerView(
    record: MonitorRecord,
    detail: MonitorRecordDetail?,
    detailError: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRename: () -> Unit,
    onExportCsv: () -> Unit,
    onCopyReport: () -> Unit,
    onDelete: () -> Unit,
) {
    var chartMetric by rememberSaveable(record.id) { mutableStateOf("fps") }

    // 若本条记录无帧数据，自动聚焦到 CPU 曲线
    LaunchedEffect(detail) {
        if (detail != null && detail.summary.frameCount == 0 && chartMetric == "fps") {
            chartMetric = "cpu"
        }
    }

    LazyColumn(
        modifier = Modifier
            .widthIn(max = KiyoriLayoutTokens.formMaxWidth)
            .fillMaxSize()
            .padding(horizontal = KiyoriLayoutTokens.pagePadding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        // 顶部返回与操作区
        item(key = "detail_header") {
            ToolboxSection(
                title = record.title ?: record.packageName ?: "设备综合概览",
                icon = Icons.Outlined.Analytics,
                trailing = {
                    TextButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("返回列表")
                    }
                },
            ) {
                Text(
                    text = buildString {
                        append(DateFormat.getDateTimeInstance().format(Date(record.startedMs)))
                        record.packageName?.let { append("\n目标包名：$it") }
                        record.layer?.let { append("\n绑定图层：${shortenLayerName(it)}") }
                        record.deviceModel?.let { append("\n设备型号：$it") }
                    },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(onClick = onExportCsv, shape = KiyoriUiShapes.control) {
                        Icon(Icons.Outlined.Download, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("导出 CSV")
                    }
                    OutlinedButton(onClick = onCopyReport, shape = KiyoriUiShapes.control) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("复制报告")
                    }
                    OutlinedButton(onClick = onRename, shape = KiyoriUiShapes.control) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("编辑备注")
                    }
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("删除")
                    }
                }
            }
        }

        if (detail == null && detailError == null) {
            item(key = "detail_loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }

        if (detailError != null) {
            item(key = "detail_error") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(detailError, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = onRetry) { Text("重新分析") }
                    }
                }
            }
        }

        detail?.let { loaded ->
            val s = loaded.summary
            val f = s.frames

            // 1. 帧率分析成绩单（如有帧数据）
            if (s.frameCount > 0) {
                item(key = "fps_scorecard") {
                    val tone = fpsToneForValue(f.fps)
                    ToolboxSection(
                        title = "整段帧率与稳帧评估（${s.frameCount} 帧）",
                        icon = Icons.Outlined.Speed,
                        trailing = {
                            KiyoriStatusBadge(
                                label = "稳帧 ${monitorNumber(f.stabilityScore, 0)} 分",
                                containerColor = tone.container,
                                contentColor = tone.icon,
                            )
                        },
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactKpiTile("平均 FPS", monitorNumber(f.fps), accent = tone.icon, modifier = Modifier.weight(1f))
                            CompactKpiTile("1% Low", monitorNumber(f.onePercentLow), modifier = Modifier.weight(1f))
                            CompactKpiTile("0.1% Low", monitorNumber(f.pointOnePercentLow), modifier = Modifier.weight(1f))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactKpiTile("帧时间 P95", "${monitorNumber(f.p95Ms)} ms", modifier = Modifier.weight(1f))
                            CompactKpiTile("最长帧", "${monitorNumber(f.longestMs)} ms", modifier = Modifier.weight(1f))
                            CompactKpiTile(
                                "卡顿次数",
                                "${f.jankCount} 次",
                                supporting = "严重 ${f.bigJankCount} 次",
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 2. 硬件资源统计成绩单
            item(key = "hw_scorecard") {
                ToolboxSection(
                    title = "硬件负载与功耗统计",
                    icon = Icons.Outlined.BarChart,
                    trailing = {
                        Text(
                            text = "${s.samples} 点 · ${formatDurationClock(s.elapsedMs)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactKpiTile(
                            label = "CPU 平均 / 峰值",
                            value = "${monitorNumber(s.cpu?.avg, 0)}% / ${monitorNumber(s.cpu?.max, 0)}%",
                            accent = performanceToneColors(KiyoriSemanticTone.BLUE).icon,
                            modifier = Modifier.weight(1f),
                        )
                        CompactKpiTile(
                            label = "GPU 平均 / 峰值",
                            value = "${monitorNumber(s.gpu?.avg, 0)}% / ${monitorNumber(s.gpu?.max, 0)}%",
                            accent = performanceToneColors(KiyoriSemanticTone.PURPLE).icon,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactKpiTile(
                            label = "电池温度 平均 / 最高",
                            value = "${monitorNumber(s.temperature?.avg)} / ${monitorNumber(s.temperature?.max)} °C",
                            accent = thermalToneForCelsius(s.temperature?.max).icon,
                            modifier = Modifier.weight(1f),
                        )
                        CompactKpiTile(
                            label = "电池功率 平均",
                            value = formatPowerWatts(s.powerW?.avg),
                            supporting = s.powerW?.let { "极值 ${formatPowerWatts(it.min)}" },
                            accent = performanceToneColors(KiyoriSemanticTone.PINK).icon,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (s.appCpu != null || s.appRssMiB != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactKpiTile(
                                label = "目标进程 CPU 平均",
                                value = "${monitorNumber(s.appCpu?.avg)}% / 核",
                                modifier = Modifier.weight(1f),
                            )
                            CompactKpiTile(
                                label = "目标进程 RSS 峰值",
                                value = formatMemorySize(s.appRssMiB?.max),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 3. 交互式时间轴回放图
            item(key = "timeline_chart") {
                ToolboxSection(
                    title = "全程时间轴回放",
                    icon = Icons.AutoMirrored.Outlined.ShowChart,
                ) {
                    val availableKeys = buildList {
                        if (s.frameCount > 0) add("fps")
                        add("cpu")
                        add("gpu")
                        add("temperature")
                        add("power")
                        add("memory")
                        if (s.appCpu != null) add("app_cpu")
                        if (s.appRssMiB != null) add("app_rss")
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        availableKeys.forEach { key ->
                            val spec = PerformanceMetricCatalog.spec(key)
                            KiyoriCapsuleChip(
                                label = spec.shortLabel,
                                selected = chartMetric == key,
                                onClick = { chartMetric = key },
                                compact = true,
                            )
                        }
                    }

                    val spec = PerformanceMetricCatalog.spec(chartMetric)
                    val values = remember(loaded.timeline, chartMetric) {
                        loaded.timeline.map { pt ->
                            when (chartMetric) {
                                "fps" -> pt.fps
                                "cpu" -> pt.cpu
                                "gpu" -> pt.gpu
                                "temperature" -> pt.temperature
                                "power" -> pt.powerW
                                "memory" -> pt.memoryMiB
                                "app_cpu" -> pt.appCpu
                                "app_rss" -> pt.appRssMiB
                                else -> pt.cpu
                            }
                        }
                    }
                    val offsets = remember(loaded.timeline) { loaded.timeline.map { it.offsetMs } }

                    InteractiveTelemetryChart(
                        values = values,
                        timestampsMs = offsets,
                        unit = spec.unit,
                        accentColor = performanceToneColors(spec.tone).icon,
                        minimumPeak = spec.defaultPeak,
                        allowNegative = chartMetric == "power",
                        referenceLine = spec.referenceLine,
                        height = 176.dp,
                    )
                }
            }

            // 4. 整段帧时间直方图
            if (s.frameCount > 0) {
                item(key = "detail_histogram") {
                    ToolboxSection(title = "整段帧时间分布", icon = Icons.Outlined.BarChart) {
                        FrameTimeHistogramView(f.histogram)
                        Text(
                            text = "仅基于实际捕获的帧时间重新计算，缺测及暂停区间不作插值推断。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "detail_bottom") { Spacer(Modifier.height(12.dp)) }
    }
}
