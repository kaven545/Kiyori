package com.kiyori.feature.toolbox.screens.logcat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.content.ClipData
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.ui.components.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun LogConsoleScreen() {
    val context = LocalContext.current
    val model: LogcatViewModel = viewModel(factory = LogcatViewModel.Factory(context.applicationContext))
    val source by model.source.collectAsState()
    val lines by model.preview.collectAsState()
    val reading by model.isReading.collectAsState()
    val saving by model.isSaving.collectAsState()
    val clearing by model.isClearing.collectAsState()
    val result by model.saveResult.collectAsState()
    val packageLogging by model.packageLoggingEnabled.collectAsState()
    var changingCapture by remember { mutableStateOf(false) }
    var captureError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val active = LocalIsCurrentScreen.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val clipboard = LocalClipboard.current
    var query by rememberSaveable { mutableStateOf("") }
    var module by rememberSaveable(source) { mutableStateOf<String?>(null) }
    var level by rememberSaveable { mutableStateOf("全部") }
    var live by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<LogConsoleRecord?>(null) }
    val records = remember(lines) { parseLogConsoleRecords(lines) }
    val modules = remember(records) { records.map { it.module }.distinct().sorted() }
    val filtered = remember(records, query, module, level) { filterLogConsoleRecords(records, query, module, level) }
    val list = rememberLazyListState()
    LaunchedEffect(active, source, live, lifecycle) {
        if (!active) return@LaunchedEffect
        // 导航可见不等于应用前台；退到后台后停止定时读盘，恢复时取一次新快照。
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do { model.refreshPreview(); if (live) delay(2_000) } while (live)
        }
    }
    CustomScaffold { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(), state = list,
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                ToolboxSection("日志控制台") {
                    Text("集中查看应用各模块与扩展脚本日志。预览最近 500 行 / 128 KiB；完整导出保留所选来源，不受筛选影响。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        LogConsoleSource.entries.forEachIndexed { index, item ->
                            SegmentedButton(selected = source == item, onClick = { model.selectSource(item); module = null },
                                enabled = !saving && !clearing, shape = SegmentedButtonDefaults.itemShape(index, 2)) { Text(item.label) }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("每 2 秒刷新快照", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        Switch(checked = live, onCheckedChange = { live = it })
                    }
                    if (source == LogConsoleSource.EXTENSIONS) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("记录扩展脚本日志", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            Switch(packageLogging, enabled = !changingCapture, onCheckedChange = { enabled ->
                                if (changingCapture) return@Switch
                                changingCapture = true
                                scope.launch {
                                    try { model.setExtensionCapture(enabled); captureError = null }
                                    catch (cancelled: CancellationException) { throw cancelled }
                                    catch (error: Exception) { captureError = "扩展日志设置保存失败。" }
                                    finally { changingCapture = false }
                                }.invokeOnCompletion { changingCapture = false }
                            })
                        }
                        Text("扩展日志按原日志策略轮转，停用记录会保留历史。", style = MaterialTheme.typography.bodySmall)
                    }
                    captureError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = model::saveLogsToFile, enabled = !saving && !clearing) { Text("完整导出") }
                        OutlinedButton(onClick = model::refreshPreview, enabled = !reading && !clearing) { Text("刷新") }
                        TextButton(onClick = { model.dismissResult(); confirmClear = true }, enabled = !saving && !clearing) { Text("清理此来源") }
                    }
                    if (reading || saving || clearing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    result?.let { message ->
                        Text(message, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = model::dismissResult) { Text("收起提示") }
                    }
                }
            }
            item {
                KiyoriCompactTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("搜索模块、消息或异常") }, singleLine = true)
            }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("全部", "I", "W", "E").forEach { value ->
                        FilterChip(selected = level == value, onClick = { level = value }, label = { Text(when (value) { "I" -> "信息及以上"; "W" -> "警告及以上"; "E" -> "错误及以上"; else -> "所有级别" }) })
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = module == null, onClick = { module = null }, label = { Text("全部模块") })
                    modules.forEach { name -> FilterChip(selected = module == name, onClick = { module = name }, label = { Text(name) }) }
                }
                Text("${filtered.size} / ${records.size} 条记录 · ${modules.size} 个模块", style = MaterialTheme.typography.labelSmall)
                if (module != null && module !in modules) TextButton(onClick = { module = null }) { Text("当前快照中无此模块，清除模块筛选") }
            }
            if (filtered.isEmpty()) item {
                ToolboxSection { Text(if (reading) "正在读取日志…" else if (records.isEmpty()) "此来源暂无日志" else "没有匹配的记录", style = MaterialTheme.typography.bodySmall) }
            }
            itemsIndexed(filtered) { _, record ->
                OutlinedCard(onClick = { selected = record }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${record.level} · ${record.module} · ${record.time}", style = MaterialTheme.typography.labelSmall,
                            color = if (record.level in listOf("E", "A", "F")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                        Text(record.text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), maxLines = 5,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    if (active && confirmClear) AlertDialog(onDismissRequest = { if (!clearing) confirmClear = false },
        title = { Text("清理${source.label}日志？") }, text = { Column {
            Text("只清理所选来源的日志，筛选不会缩小清理范围。此操作不可撤销，必要时先完整导出。")
            result?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { TextButton(onClick = { model.clearLogs { confirmClear = false } }, enabled = !clearing && !saving) { Text("确认清理") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }, enabled = !clearing) { Text("取消") } })
    if (active) selected?.let { record -> AlertDialog(onDismissRequest = { selected = null }, title = { Text(record.module) },
        text = { SelectionContainer { ToolboxTextOutput(record.text) } },
        confirmButton = { TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", record.text))) } }) { Text("复制完整记录") } },
        dismissButton = { TextButton(onClick = { selected = null }) { Text("关闭") } }) }
}
