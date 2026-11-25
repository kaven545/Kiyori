package com.kiyori.feature.toolbox.screens.logcat

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.*
import com.kiyori.ui.components.KiyoriAlertDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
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
    val feedback = rememberKiyoriSnackbarFeedback()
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
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    // 快照按时间升序，最新记录在列表末尾；只有已经停在底部附近时才跟随刷新，
    // 否则用户正在阅读旧记录时会被实时刷新拉走。
    val atEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 2 } ?: true } }
    LogConsoleAutoFollow(list, filtered, enabled = active && live)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyColumn(Modifier.fillMaxSize().imePadding(), state = list,
            contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 88.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                ToolboxSection("日志控制台", Icons.Outlined.BugReport) {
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
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = model::saveLogsToFile, enabled = !saving && !clearing, shape = KiyoriUiShapes.control) {
                            Icon(Icons.Outlined.SaveAlt, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("完整导出")
                        }
                        OutlinedButton(onClick = model::refreshPreview, enabled = !reading && !clearing, shape = KiyoriUiShapes.control) {
                            Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("刷新")
                        }
                        TextButton(onClick = { model.dismissResult(); confirmClear = true }, enabled = !saving && !clearing) {
                            Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("清理此来源")
                        }
                    }
                    if (reading || saving || clearing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    result?.let { message ->
                        Text(message, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = model::dismissResult) { Text("收起提示") }
                    }
                }
            }
            item {
                KiyoriSearchField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("搜索模块、消息或异常") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(20.dp)) },
                    trailingIcon = if (query.isNotEmpty()) { { IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "清空搜索") } } } else null)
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
                when {
                    reading && records.isEmpty() -> KiyoriStateMessage("正在读取日志…")
                    records.isEmpty() -> KiyoriStateMessage("此来源暂无日志", "打开实时刷新或稍后再试；扩展日志需先开启记录。")
                    else -> KiyoriStateMessage("没有匹配的记录", "调整关键词、级别或模块筛选。", action = {
                        TextButton(onClick = { query = ""; level = "全部"; module = null }) { Text("清除全部筛选") }
                    })
                }
            }
            itemsIndexed(filtered) { _, record ->
                val colors = resolveLogLevelColors(logConsoleLevel(record.level), isDark)
                Surface(onClick = { selected = record }, modifier = Modifier.fillMaxWidth(), shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.background(colors.container, KiyoriUiShapes.extraSmall).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                Text(record.level, style = MaterialTheme.typography.labelSmall, color = colors.icon)
                            }
                            Text(record.module, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, color = resolveLogTagColors(record.module, isDark).icon)
                            Text(record.time.substringAfter(' '), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(record.text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), maxLines = 5,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (!atEnd && filtered.size > 20) SmallFloatingActionButton(
            onClick = { scope.launch { list.animateScrollToItem(list.layoutInfo.totalItemsCount - 1) } },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).navigationBarsPadding(),
        ) { Icon(Icons.Outlined.VerticalAlignBottom, "回到最新") }
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }
    if (active && confirmClear) KiyoriAlertDialog(onDismissRequest = { if (!clearing) confirmClear = false },
        title = { Text("清理${source.label}日志？") }, text = { Column {
            Text("只清理所选来源的日志，筛选不会缩小清理范围。此操作不可撤销，必要时先完整导出。")
            result?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { KiyoriDialogConfirmButton("确认清理", { model.clearLogs { confirmClear = false } }, enabled = !saving, destructive = true, busy = clearing) },
        dismissButton = { TextButton(onClick = { confirmClear = false }, enabled = !clearing) { Text("取消") } })
    if (active) selected?.let { record -> KiyoriAlertDialog(onDismissRequest = { selected = null }, title = { Text(record.module) },
        text = { SelectionContainer { ToolboxTextOutput(record.text) } },
        confirmButton = { TextButton(onClick = {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Kiyori", record.text)))
                feedback.show("已复制完整日志记录")
            }
        }) { Text("复制完整记录") } },
        dismissButton = { TextButton(onClick = { selected = null }) { Text("关闭") } }) }
}

/**
 * 跟随意图独立于新快照的布局：追加记录会先改变列表长度，不能据此误判用户主动离开底部。
 * 以快照内容为 key，500 行容量不变时也响应更新；用户滚动阅读旧记录后停止跟随。
 */
@Composable
internal fun LogConsoleAutoFollow(list: LazyListState, records: List<LogConsoleRecord>, enabled: Boolean) {
    var followTail by remember(list) { mutableStateOf(true) }
    LaunchedEffect(list) {
        // 位置变化也覆盖无动画的无障碍/键盘滚动；这类滚动可能在一帧内结束，
        // 仅监听 isScrollInProgress 会漏掉用户已经移到旧记录的事实。
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
            .drop(1) // 初始视口还在顶部，不能把首次测量误当作用户主动停止跟随。
            .collect {
                followTail = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                    ?.let { it >= list.layoutInfo.totalItemsCount - 2 } ?: true
            }
    }
    LaunchedEffect(list, records, enabled) {
        if (enabled && followTail && records.isNotEmpty()) {
            // 等新快照参与一次测量后再取索引，避免按上一帧的条数滚到倒数第二项。
            withFrameNanos { }
            snapshotFlow { list.layoutInfo.totalItemsCount }.first { it > 0 }
            if (followTail && !list.isScrollInProgress) list.scrollToItem(list.layoutInfo.totalItemsCount - 1)
        }
    }
}

/** 控制台记录的单字母级别映射到日志级别身份，颜色仍由宿主语义色解析。 */
internal fun logConsoleLevel(symbol: String): LogLevel = when (symbol) {
    "V" -> LogLevel.VERBOSE
    "D" -> LogLevel.DEBUG
    "I" -> LogLevel.INFO
    "W" -> LogLevel.WARNING
    "E" -> LogLevel.ERROR
    "A", "F" -> LogLevel.FATAL
    else -> LogLevel.UNKNOWN
}
