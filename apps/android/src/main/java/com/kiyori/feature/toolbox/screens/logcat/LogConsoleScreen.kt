package com.kiyori.feature.toolbox.screens.logcat

import android.content.ClipData
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 从 Kiyori 设置直接进入时的标准顶栏包装页，复用唯一日志控制台内容。 */
@Composable
internal fun LogConsoleSettingsPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    com.kiyori.design.theme.KiyoriSettingsTheme {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .heightIn(min = 52.dp)
                        .padding(start = 4.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = "日志控制台",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() },
                    )
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            ) {
                LogConsoleScreen()
            }
        }
    }
}

@Composable
internal fun LogConsoleScreen() {
    val context = LocalContext.current
    val model: LogcatViewModel = viewModel(factory = LogcatViewModel.Factory(context.applicationContext))
    val source by model.source.collectAsState()
    val lines by model.preview.collectAsState()
    val crashLogs by model.crashLogs.collectAsState()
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
    var selectedCrashTitle by remember { mutableStateOf<String?>(null) }
    var selectedCrashContent by remember { mutableStateOf<String?>(null) }
    var loadingCrash by remember { mutableStateOf(false) }

    val records = remember(lines) { parseLogConsoleRecords(lines) }
    val modules = remember(records) { records.map { it.module }.distinct().sorted() }
    val filtered = remember(records, query, module, level) {
        filterLogConsoleRecords(records, query, module, level)
    }
    val errorCount = remember(records) {
        records.count { it.level == "E" || it.level == "F" || it.level == "A" }
    }
    val filteredCrashes = remember(crashLogs, query) {
        val q = query.trim()
        if (q.isEmpty()) crashLogs else crashLogs.filter { it.name.contains(q, ignoreCase = true) }
    }

    val list = rememberLazyListState()
    LaunchedEffect(active, source, live, lifecycle) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                model.refreshPreview()
                if (live && source != LogConsoleSource.READER_CRASH) delay(2_000)
            } while (live && source != LogConsoleSource.READER_CRASH)
        }
    }
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val atEnd by remember {
        derivedStateOf {
            list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let {
                it >= list.layoutInfo.totalItemsCount - 2
            } ?: true
        }
    }
    LogConsoleAutoFollow(list, filtered, enabled = active && live && source != LogConsoleSource.READER_CRASH)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部紧凑固定控制台栏（不占满首屏，主体留给日志流）
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 1. 紧凑 4 源分段栏：应用 · 扩展 · 阅读 · 崩溃
                    LogSourceSegmentedBar(
                        selected = source,
                        enabled = !saving && !clearing,
                        onSelect = {
                            model.selectSource(it)
                            module = null
                            if (it == LogConsoleSource.READER_CRASH) live = false
                        },
                    )

                    // 2. 全宽搜索框（保证窄屏与大字号下输入体验完整不被挤压）
                    KiyoriSearchField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = if (source == LogConsoleSource.READER_CRASH) "搜索崩溃文件名" else "搜索模块、消息或异常",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Outlined.Close, "清空搜索", Modifier.size(18.dp))
                                }
                            }
                        } else null,
                    )

                    // 3. 扩展日志开关（仅在扩展来源下展示一行紧凑条）
                    if (source == LogConsoleSource.EXTENSIONS) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "记录扩展脚本日志",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = packageLogging,
                                enabled = !changingCapture,
                                onCheckedChange = { enabled ->
                                    if (changingCapture) return@Switch
                                    changingCapture = true
                                    scope.launch {
                                        try {
                                            model.setExtensionCapture(enabled)
                                            captureError = null
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            captureError = "扩展日志设置保存失败。"
                                        } finally {
                                            changingCapture = false
                                        }
                                    }.invokeOnCompletion { changingCapture = false }
                                },
                            )
                        }
                    }

                    // 4. 级别 & 模块横向紧凑筛选条（崩溃模式跳过）
                    if (source != LogConsoleSource.READER_CRASH) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf("全部" to "全部", "D" to "D+", "I" to "I+", "W" to "W+", "E" to "E+").forEach { (value, label) ->
                                CompactConsoleChip(
                                    label = label,
                                    selected = level == value,
                                    onClick = { level = value },
                                )
                            }
                            if (modules.isNotEmpty()) {
                                VerticalDivider(
                                    modifier = Modifier.height(16.dp),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )
                                CompactConsoleChip(
                                    label = "全部模块",
                                    selected = module == null,
                                    onClick = { module = null },
                                )
                                modules.forEach { name ->
                                    CompactConsoleChip(
                                        label = name,
                                        selected = module == name,
                                        onClick = { module = if (module == name) null else name },
                                    )
                                }
                            }
                        }
                    }

                    // 5. 状态摘要与快捷操作栏（实时/刷新/复制当前/导出/清理）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = if (source == LogConsoleSource.READER_CRASH) {
                                        "共 ${filteredCrashes.size} 份崩溃记录"
                                    } else {
                                        "${filtered.size}/${records.size} 条 · ${modules.size} 模块" +
                                            if (live) " · 实时" else ""
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (source != LogConsoleSource.READER_CRASH && errorCount > 0) {
                                    Surface(
                                        onClick = { level = if (level == "E") "全部" else "E" },
                                        shape = KiyoriUiShapes.small,
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    ) {
                                        Text(
                                            text = "$errorCount 错误",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            if (source != LogConsoleSource.READER_CRASH && module != null && module !in modules) {
                                Text(
                                    text = "当前模块无记录 · 点此清除",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { module = null },
                                )
                            }
                        }
                        if (source != LogConsoleSource.READER_CRASH) {
                            ConsoleToolbarIcon(
                                icon = if (live) Icons.Outlined.PauseCircleOutline else Icons.Outlined.PlayCircleOutline,
                                contentDescription = if (live) "暂停实时刷新" else "开启实时刷新",
                                highlighted = live,
                                enabled = !clearing,
                                onClick = { live = !live },
                            )
                            ConsoleToolbarIcon(
                                icon = Icons.Outlined.ContentCopy,
                                contentDescription = "复制当前筛选日志",
                                enabled = filtered.isNotEmpty() && !clearing,
                                onClick = {
                                    val snapshotText = filtered.joinToString("\n") { it.text }
                                    scope.launch {
                                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("KiyoriLogs", snapshotText)))
                                        feedback.show("已复制当前 ${filtered.size} 条日志")
                                    }
                                },
                            )
                        }
                        ConsoleToolbarIcon(
                            icon = Icons.Outlined.Refresh,
                            contentDescription = "刷新",
                            enabled = !reading && !clearing,
                            onClick = model::refreshPreview,
                        )
                        ConsoleToolbarIcon(
                            icon = Icons.Outlined.SaveAlt,
                            contentDescription = "完整导出",
                            enabled = !saving && !clearing,
                            onClick = model::saveLogsToFile,
                        )
                        ConsoleToolbarIcon(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = "清理此来源",
                            enabled = !saving && !clearing,
                            destructive = true,
                            onClick = {
                                model.dismissResult()
                                confirmClear = true
                            },
                        )
                    }

                    captureError?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                    result?.let { message ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = model::dismissResult,
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Outlined.Close, "收起提示", Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (reading || saving || clearing || loadingCrash) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
            } else {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
            }

            // 主体内容区域（高密度日志流 / 崩溃列表）
            if (source == LogConsoleSource.READER_CRASH) {
                if (filteredCrashes.isEmpty()) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        KiyoriStateMessage(
                            title = if (reading) "正在扫描崩溃日志…" else "暂无阅读崩溃日志",
                            description = if (crashLogs.isEmpty()) {
                                "内置阅读进程运行正常，尚未产生崩溃转储文件。"
                            } else {
                                "没有匹配的崩溃文件名，请调整搜索关键词。"
                            },
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().imePadding(),
                        contentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(filteredCrashes, key = { it.path }) { crashItem ->
                            ReaderCrashRowCard(
                                item = crashItem,
                                onClick = {
                                    loadingCrash = true
                                    scope.launch {
                                        try {
                                            val text = model.readCrashLogContent(crashItem)
                                            selectedCrashTitle = crashItem.name
                                            selectedCrashContent = text.ifBlank { "日志文件内容为空。" }
                                        } finally {
                                            loadingCrash = false
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().imePadding(),
                    state = list,
                    contentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (filtered.isEmpty()) {
                        item {
                            when {
                                reading && records.isEmpty() -> KiyoriStateMessage("正在读取日志…")
                                records.isEmpty() -> KiyoriStateMessage(
                                    title = "此来源暂无日志",
                                    description = when (source) {
                                        LogConsoleSource.EXTENSIONS -> "需先开启「记录扩展脚本日志」，运行扩展后再刷新。"
                                        LogConsoleSource.READER -> "请先在阅读设置「常规与高级」中开启「记录调试日志」。"
                                        else -> "打开实时刷新或执行操作后再试。"
                                    },
                                )
                                else -> KiyoriStateMessage(
                                    title = "没有匹配的记录",
                                    description = "调整关键词、级别或模块筛选。",
                                    action = {
                                        TextButton(onClick = { query = ""; level = "全部"; module = null }) {
                                            Text("清除全部筛选")
                                        }
                                    },
                                )
                            }
                        }
                    }
                    itemsIndexed(
                        items = filtered,
                        key = { index, record -> "$index:${record.time}:${record.module}" },
                    ) { _, record ->
                        val colors = resolveLogLevelColors(logConsoleLevel(record.level), isDark)
                        Surface(
                            onClick = { selected = record },
                            modifier = Modifier.fillMaxWidth(),
                            shape = KiyoriUiShapes.control,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                0.5.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            ),
                        ) {
                            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .fillMaxHeight()
                                        .background(colors.icon),
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .background(colors.container, KiyoriUiShapes.extraSmall)
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                record.level,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = colors.icon,
                                            )
                                        }
                                        Text(
                                            record.module,
                                            Modifier.weight(1f),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = resolveLogTagColors(record.module, isDark).icon,
                                        )
                                        Text(
                                            record.time.substringAfter(' '),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        record.text,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (source != LogConsoleSource.READER_CRASH && !atEnd && filtered.size > 12) {
            SmallFloatingActionButton(
                onClick = { scope.launch { list.animateScrollToItem(list.layoutInfo.totalItemsCount - 1) } },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .navigationBarsPadding(),
            ) {
                Icon(Icons.Outlined.VerticalAlignBottom, "回到最新")
            }
        }
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )
    }

    if (active && confirmClear) {
        KiyoriAlertDialog(
            onDismissRequest = { if (!clearing) confirmClear = false },
            title = { Text("清理${source.label}日志？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("只清理当前所选来源的日志，筛选不会缩小清理范围。此操作不可撤销，必要时请先完整导出。")
                    result?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = "确认清理",
                    onClick = { model.clearLogs { confirmClear = false } },
                    enabled = !saving,
                    destructive = true,
                    busy = clearing,
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }, enabled = !clearing) {
                    Text("取消")
                }
            },
        )
    }

    if (active) {
        selected?.let { record ->
            KiyoriDetailDialog(
                title = "${record.module} · ${record.level}",
                detail = buildString {
                    if (record.time.isNotBlank()) appendLine("时间：${record.time}")
                    appendLine("模块：${record.module} (${record.level})")
                    appendLine()
                    append(record.text)
                },
                onDismiss = { selected = null },
                monospace = true,
                copyLabel = "Kiyori 日志",
            )
        }
        selectedCrashContent?.let { crashText ->
            KiyoriDetailDialog(
                title = selectedCrashTitle ?: "崩溃日志",
                detail = crashText,
                onDismiss = {
                    selectedCrashTitle = null
                    selectedCrashContent = null
                },
                monospace = true,
                copyLabel = "Kiyori 崩溃堆栈",
            )
        }
    }
}

@Composable
private fun LogSourceSegmentedBar(
    selected: LogConsoleSource,
    enabled: Boolean,
    onSelect: (LogConsoleSource) -> Unit,
) {
    val trackShape = KiyoriUiShapes.control
    val itemShape = KiyoriUiShapes.small
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = trackShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LogConsoleSource.entries.forEach { item ->
                val isSelected = selected == item
                val bg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    label = "logSourceBg",
                )
                val fg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    label = "logSourceFg",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 32.dp)
                        .clip(itemShape)
                        .background(bg, itemShape)
                        .then(
                            if (isSelected) {
                                Modifier.border(
                                    0.5.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                    itemShape,
                                )
                            } else Modifier
                        )
                        .clickable(enabled = enabled, role = Role.Tab) { onSelect(item) }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConsoleToolbarIcon(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean = true,
    highlighted: Boolean = false,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val containerColor = when {
        highlighted -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        highlighted -> MaterialTheme.colorScheme.onPrimaryContainer
        destructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(40.dp),
        shape = KiyoriUiShapes.control,
        color = containerColor,
        contentColor = contentColor,
        tonalElevation = 0.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = contentColor,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
private fun CompactConsoleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = KiyoriUiShapes.small
    Surface(
        onClick = onClick,
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(
            0.5.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        ),
        tonalElevation = 0.dp,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun ReaderCrashRowCard(
    item: ReaderCrashLogItem,
    onClick: () -> Unit,
) {
    val timeText = remember(item.lastModified) {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(item.lastModified))
    }
    val sizeText = remember(item.sizeBytes) {
        if (item.sizeBytes >= 1024) "${item.sizeBytes / 1024} KB" else "${item.sizeBytes} B"
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Description,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$timeText · $sizeText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 跟随意图独立于新快照的布局：追加记录会先改变列表长度，不能据此误判用户主动离开底部。
 * 以快照内容为 key，500 行容量不变时也响应更新；用户滚动阅读旧记录后停止跟随。
 */
@Composable
internal fun LogConsoleAutoFollow(list: LazyListState, records: List<LogConsoleRecord>, enabled: Boolean) {
    var followTail by remember(list) { mutableStateOf(true) }
    LaunchedEffect(list) {
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
            .drop(1)
            .collect {
                followTail = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                    ?.let { it >= list.layoutInfo.totalItemsCount - 2 } ?: true
            }
    }
    LaunchedEffect(list, records, enabled) {
        if (enabled && followTail && records.isNotEmpty()) {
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
