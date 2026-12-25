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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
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
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal const val LOG_CENTER_PAGE_TITLE = "日志"
internal const val LOG_CENTER_PRIVACY_FOOTER =
    "现场诊断仅在对应会话可用，无痕与隐私内容不自动汇总。导出前请检查所选来源与敏感内容。"

private data class LogLevelFilterOption(
    val value: String,
    val label: String,
    val levelForTint: LogLevel?,
)

private val logLevelFilterOptions = listOf(
    LogLevelFilterOption(value = "全部", label = "全部", levelForTint = null),
    LogLevelFilterOption(value = "D", label = "Debug+", levelForTint = LogLevel.DEBUG),
    LogLevelFilterOption(value = "I", label = "Info+", levelForTint = LogLevel.INFO),
    LogLevelFilterOption(value = "W", label = "Warning+", levelForTint = LogLevel.WARNING),
    LogLevelFilterOption(value = "E", label = "Error+", levelForTint = LogLevel.ERROR),
)

private data class LogModuleFacet(
    val name: String,
    val count: Int,
    val hasError: Boolean,
)

private fun LogConsoleSource.supportsLiveStreaming(): Boolean =
    this == LogConsoleSource.APPLICATION ||
        this == LogConsoleSource.EXTENSIONS ||
        this == LogConsoleSource.READER

/** 从 Kiyori 设置直接进入时的标准顶栏包装页，复用唯一统一日志中心内容。 */
@Composable
internal fun LogConsoleSettingsPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    hasActiveWebSession: Boolean = false,
    onOpenWebDebug: (() -> Unit)? = null,
    hasActivePlayerSession: Boolean = false,
    onOpenPlayerDiagnostics: (() -> Unit)? = null,
    onOpenImageGenerationWorkbench: (() -> Unit)? = null,
) {
    com.kiyori.design.theme.KiyoriSettingsTheme {
        val mist = kiyoriMistBackdropColors()
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .kiyoriMistBackdrop(mist),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = mist.chromeFill,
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
                            text = LOG_CENTER_PAGE_TITLE,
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
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                    color = mist.chromeHairline,
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                ) {
                    LogConsoleScreen(
                        hasActiveWebSession = hasActiveWebSession,
                        onOpenWebDebug = onOpenWebDebug,
                        hasActivePlayerSession = hasActivePlayerSession,
                        onOpenPlayerDiagnostics = onOpenPlayerDiagnostics,
                        onOpenImageGenerationWorkbench = onOpenImageGenerationWorkbench,
                    )
                }
            }
        }
    }
}

@Composable
internal fun LogConsoleScreen(
    hasActiveWebSession: Boolean = false,
    onOpenWebDebug: (() -> Unit)? = null,
    hasActivePlayerSession: Boolean = false,
    onOpenPlayerDiagnostics: (() -> Unit)? = null,
    onOpenImageGenerationWorkbench: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val model: LogcatViewModel = viewModel(factory = LogcatViewModel.Factory(context.applicationContext))
    val source by model.source.collectAsState()
    val lines by model.preview.collectAsState()
    val crashLogs by model.crashLogs.collectAsState()
    val imageSessions by model.imageGenerationSessions.collectAsState()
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
    var showSourceSheet by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingClearImageTask by remember { mutableStateOf<ImageGenerationLogSession?>(null) }
    var pendingExportImageTask by remember { mutableStateOf<ImageGenerationLogSession?>(null) }
    var confirmExport by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<LogConsoleRecord?>(null) }
    var selectedCrashTitle by remember { mutableStateOf<String?>(null) }
    var selectedCrashContent by remember { mutableStateOf<String?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }
    var selectedImageSession by remember { mutableStateOf<ImageGenerationLogSession?>(null) }
    var selectedImageEntries by remember { mutableStateOf<List<ImageGenerationLogEntry>>(emptyList()) }

    val records = remember(lines) { parseLogConsoleRecords(lines) }
    val levelCounts = remember(records, query, module) {
        logLevelFilterOptions.associate { option ->
            option.value to filterLogConsoleRecords(records, query, module, option.value).size
        }
    }
    val recordsAtCurrentLevelAndQuery = remember(records, query, level) {
        filterLogConsoleRecords(records, query, null, level)
    }
    val moduleFacets = remember(records, recordsAtCurrentLevelAndQuery) {
        val allNames = records.map { it.module }.distinct().sorted()
        val byModule = recordsAtCurrentLevelAndQuery.groupBy { it.module }
        allNames.map { name ->
            val items = byModule[name].orEmpty()
            LogModuleFacet(
                name = name,
                count = items.size,
                hasError = items.any { it.level == "E" || it.level == "F" || it.level == "A" },
            )
        }
    }
    val modules = remember(moduleFacets) { moduleFacets.map(LogModuleFacet::name) }
    val filtered = remember(records, query, module, level) {
        filterLogConsoleRecords(records, query, module, level)
    }
    val keyedFiltered = remember(filtered) {
        val seen = HashMap<String, Int>(filtered.size)
        filtered.map { record ->
            val base = "${record.time}|${record.level}|${record.module}|${record.text.hashCode()}"
            val seq = seen.getOrDefault(base, 0)
            seen[base] = seq + 1
            "$base#$seq" to record
        }
    }
    val filteredCrashes = remember(crashLogs, query) {
        val q = query.trim()
        if (q.isEmpty()) crashLogs else crashLogs.filter { it.name.contains(q, ignoreCase = true) }
    }
    val filteredImageSessions = remember(imageSessions, query) {
        val q = query.trim()
        if (q.isEmpty()) {
            imageSessions
        } else {
            imageSessions.filter { session ->
                session.title.contains(q, ignoreCase = true) ||
                    session.taskId.contains(q, ignoreCase = true) ||
                    session.status.contains(q, ignoreCase = true) ||
                    session.redactedSummary.contains(q, ignoreCase = true)
            }
        }
    }
    val hasActiveFilter = query.isNotBlank() || level != "全部" || module != null

    val list = rememberLazyListState()
    LaunchedEffect(active, source, live, lifecycle) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                model.refreshPreview()
                if (live && source.supportsLiveStreaming()) delay(2_000)
            } while (live && source.supportsLiveStreaming())
        }
    }
    val isDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val atEnd by remember {
        derivedStateOf {
            list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let {
                it >= list.layoutInfo.totalItemsCount - 2
            } ?: true
        }
    }
    LogConsoleAutoFollow(list, filtered, enabled = active && live && source.supportsLiveStreaming())

    fun switchSource(nextSource: LogConsoleSource) {
        model.selectSource(nextSource)
        module = null
        if (!nextSource.supportsLiveStreaming()) live = false
    }

    fun triggerWebDebug() {
        if (hasActiveWebSession && onOpenWebDebug != null) {
            onOpenWebDebug()
        } else {
            scope.launch {
                feedback.show("当前没有可调试的非无痕网页会话，无痕内容不会汇入日志。")
            }
        }
    }

    fun triggerPlayerDiagnostics() {
        if (hasActivePlayerSession && onOpenPlayerDiagnostics != null) {
            onOpenPlayerDiagnostics()
        } else {
            scope.launch {
                feedback.show("当前没有活动播放会话，请在播放视频或音频时打开播放诊断。")
            }
        }
    }

    val activeExportScopePreview = remember(source, pendingExportImageTask, filteredCrashes.size, filteredImageSessions.size, filtered.size) {
        val count = when (source) {
            LogConsoleSource.READER_CRASH -> filteredCrashes.size
            LogConsoleSource.IMAGE_GENERATION -> filteredImageSessions.size
            else -> filtered.size
        }
        LogcatExportHelper.describeExportScope(
            source = source,
            selectedImageSession = pendingExportImageTask,
            itemCount = count,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 1. 5 源横向可滚选择栏 + 来源面板按钮（窄屏/大字体绝不截断）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LogSourceSelectorBar(
                            selected = source,
                            enabled = !saving && !clearing,
                            extensionCaptureOn = packageLogging,
                            onSelect = ::switchSource,
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleToolbarIcon(
                            icon = Icons.Outlined.Layers,
                            contentDescription = "选择来源与现场诊断",
                            enabled = !saving && !clearing,
                            onClick = { showSourceSheet = true },
                        )
                    }

                    // 2. 全宽搜索框
                    KiyoriSearchField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = when (source) {
                            LogConsoleSource.READER_CRASH -> "搜索阅读崩溃文件名"
                            LogConsoleSource.IMAGE_GENERATION -> "搜索图片生成任务标题、状态或编号"
                            else -> "搜索模块、消息或异常堆栈"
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

                    // 3. 扩展日志采集开关（仅扩展来源展示，明确说明保留范围）
                    if (source == LogConsoleSource.EXTENSIONS) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(KiyoriUiShapes.control)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = "记录扩展脚本日志",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "仅保存在本机私有日志目录并自动脱敏，随时可在此清空",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            KiyoriSwitch(
                                checked = packageLogging,
                                enabled = !changingCapture,
                                onCheckedChange = { enabled ->
                                    if (changingCapture) return@KiyoriSwitch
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

                    // 4. 级别与模块筛选条（流式文本来源）
                    if (source.supportsLiveStreaming()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                logLevelFilterOptions.forEach { option ->
                                    val count = levelCounts[option.value] ?: 0
                                    val accentDotColor = option.levelForTint?.let { lv ->
                                        resolveLogLevelColors(lv, isDark).icon
                                    }
                                    val isErrorHighlight = option.value == "E" && count > 0
                                    ConsoleFilterChip(
                                        label = option.label,
                                        count = count,
                                        selected = level == option.value,
                                        indicatorColor = accentDotColor,
                                        emphasizeError = isErrorHighlight,
                                        onClick = { level = option.value },
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ConsoleFilterChip(
                                    label = "全部模块",
                                    count = recordsAtCurrentLevelAndQuery.size,
                                    selected = module == null,
                                    onClick = { module = null },
                                )
                                moduleFacets.forEach { facet ->
                                    val tagColor = resolveLogTagColors(facet.name, isDark).icon
                                    ConsoleFilterChip(
                                        label = facet.name,
                                        count = facet.count,
                                        selected = module == facet.name,
                                        indicatorColor = if (facet.hasError) MaterialTheme.colorScheme.error else tagColor,
                                        emphasizeError = facet.hasError,
                                        onClick = { module = if (module == facet.name) null else facet.name },
                                    )
                                }
                            }
                        }
                    }

                    // 5. 状态摘要与快捷操作栏
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = when (source) {
                                        LogConsoleSource.READER_CRASH -> "共 ${filteredCrashes.size} 份阅读崩溃记录"
                                        LogConsoleSource.IMAGE_GENERATION -> "共 ${filteredImageSessions.size} 个图片生成任务（只读）"
                                        else -> "显示 ${filtered.size} / ${records.size} 条 · ${modules.size} 模块"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (source.supportsLiveStreaming() && live) {
                                    KiyoriStatusBadge(
                                        label = "实时",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                            if (source.supportsLiveStreaming() && hasActiveFilter) {
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(KiyoriUiShapes.small)
                                        .clickable(role = Role.Button) {
                                            query = ""
                                            level = "全部"
                                            module = null
                                        }
                                        .padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.FilterAltOff,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp),
                                    )
                                    Text(
                                        text = if (module != null && module !in modules) {
                                            "当前模块无记录 · 重置筛选"
                                        } else {
                                            "重置筛选"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                        if (source.supportsLiveStreaming()) {
                            ConsoleToolbarIcon(
                                icon = if (live) Icons.Outlined.PauseCircleOutline else Icons.Outlined.PlayCircleOutline,
                                contentDescription = if (live) "暂停实时刷新" else "开启实时刷新",
                                highlighted = live,
                                enabled = !clearing,
                                onClick = { live = !live },
                            )
                            ConsoleToolbarIcon(
                                icon = Icons.Outlined.ContentCopy,
                                contentDescription = "复制脱敏后的筛选日志",
                                enabled = filtered.isNotEmpty() && !clearing,
                                onClick = {
                                    val snapshotText = filtered.joinToString("\n") {
                                        LogcatExportHelper.redactSensitiveLogText(it.text)
                                    }
                                    scope.launch {
                                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("KiyoriLogs", snapshotText)))
                                        feedback.show("已复制当前 ${filtered.size} 条脱敏日志")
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
                            contentDescription = "导出预览",
                            enabled = !saving && !clearing,
                            onClick = {
                                pendingExportImageTask = null
                                confirmExport = true
                            },
                        )
                        ConsoleToolbarIcon(
                            icon = Icons.Outlined.DeleteOutline,
                            contentDescription = if (source == LogConsoleSource.IMAGE_GENERATION) "清理已结束任务" else "清理此来源",
                            enabled = !saving && !clearing,
                            destructive = true,
                            onClick = {
                                model.dismissResult()
                                pendingClearImageTask = null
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
                            shape = KiyoriUiShapes.control,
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
                                IconButton(onClick = model::dismissResult) {
                                    Icon(Icons.Outlined.Close, "收起提示", Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (reading || saving || clearing || loadingDetail) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp))
            } else {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
            }

            // 主体内容区域（高密度日志流 / 阅读崩溃 / 图片生成任务 / 当前会话诊断与隐私说明）
            when (source) {
                LogConsoleSource.READER_CRASH -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().imePadding(),
                        contentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (filteredCrashes.isEmpty()) {
                            item(key = "reader_crash_empty") {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    KiyoriStateMessage(
                                        title = if (reading) "正在扫描阅读崩溃日志…" else "暂无阅读崩溃日志",
                                        description = if (crashLogs.isEmpty()) {
                                            "内置阅读进程运行正常，尚未产生崩溃转储文件。"
                                        } else {
                                            "没有匹配的阅读崩溃文件名，请调整搜索关键词。"
                                        },
                                    )
                                }
                            }
                        } else {
                            items(filteredCrashes, key = { it.path }) { crashItem ->
                                ReaderCrashRowCard(
                                    item = crashItem,
                                    onClick = {
                                        loadingDetail = true
                                        scope.launch {
                                            try {
                                                val text = model.readCrashLogContent(crashItem)
                                                selectedCrashTitle = crashItem.name
                                                selectedCrashContent = text.ifBlank { "日志文件内容为空。" }
                                            } finally {
                                                loadingDetail = false
                                            }
                                        }
                                    },
                                )
                            }
                        }
                        item(key = "live_session_diagnostics_card") {
                            LiveSessionDiagnosticsPanel(
                                hasActiveWebSession = hasActiveWebSession && onOpenWebDebug != null,
                                hasActivePlayerSession = hasActivePlayerSession && onOpenPlayerDiagnostics != null,
                                onClickWebDebug = ::triggerWebDebug,
                                onClickPlayerDiagnostics = ::triggerPlayerDiagnostics,
                            )
                        }
                    }
                }
                LogConsoleSource.IMAGE_GENERATION -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().imePadding(),
                        contentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (filteredImageSessions.isEmpty()) {
                            item(key = "image_gen_empty") {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    KiyoriStateMessage(
                                        title = if (reading) "正在扫描图片生成日志…" else "暂无图片生成日志",
                                        description = if (imageSessions.isEmpty()) {
                                            "由 Nightmare 图片生成进程按任务独立记录；此处仅只读检视并默认隐藏提示词参数。"
                                        } else {
                                            "没有匹配的图片生成任务，请调整搜索关键词。"
                                        },
                                        action = onOpenImageGenerationWorkbench?.let { openWorkbench ->
                                            {
                                                TextButton(onClick = openWorkbench) {
                                                    Text("前往图片生成工作台")
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        } else {
                            items(filteredImageSessions, key = { it.path }) { session ->
                                ImageGenerationSessionRow(
                                    session = session,
                                    onClick = {
                                        loadingDetail = true
                                        scope.launch {
                                            try {
                                                selectedImageEntries = model.readImageGenerationSessionEntries(session)
                                                selectedImageSession = session
                                            } finally {
                                                loadingDetail = false
                                            }
                                        }
                                    },
                                )
                            }
                        }
                        item(key = "live_session_diagnostics_card") {
                            LiveSessionDiagnosticsPanel(
                                hasActiveWebSession = hasActiveWebSession && onOpenWebDebug != null,
                                hasActivePlayerSession = hasActivePlayerSession && onOpenPlayerDiagnostics != null,
                                onClickWebDebug = ::triggerWebDebug,
                                onClickPlayerDiagnostics = ::triggerPlayerDiagnostics,
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth().imePadding(),
                        state = list,
                        contentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 84.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (filtered.isEmpty()) {
                            item(key = "stream_empty") {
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
                                        description = "当前筛选条件下暂无日志，可尝试切换级别、模块或清除关键词。",
                                        action = {
                                            TextButton(onClick = { query = ""; level = "全部"; module = null }) {
                                                Text("清除全部筛选")
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        items(
                            items = keyedFiltered,
                            key = { it.first },
                        ) { (_, record) ->
                            LogConsoleRecordCard(
                                record = record,
                                isDark = isDark,
                                onClick = { selected = record },
                            )
                        }
                        item(key = "live_session_diagnostics_card") {
                            LiveSessionDiagnosticsPanel(
                                hasActiveWebSession = hasActiveWebSession && onOpenWebDebug != null,
                                hasActivePlayerSession = hasActivePlayerSession && onOpenPlayerDiagnostics != null,
                                onClickWebDebug = ::triggerWebDebug,
                                onClickPlayerDiagnostics = ::triggerPlayerDiagnostics,
                            )
                        }
                    }
                }
            }
        }

        if (source.supportsLiveStreaming() && !atEnd && filtered.size > 12) {
            SmallFloatingActionButton(
                onClick = { scope.launch { list.animateScrollToItem((list.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) } },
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

    if (active && showSourceSheet) {
        LogSourceAndDiagnosticsSheet(
            selected = source,
            extensionCaptureOn = packageLogging,
            hasActiveWebSession = hasActiveWebSession && onOpenWebDebug != null,
            hasActivePlayerSession = hasActivePlayerSession && onOpenPlayerDiagnostics != null,
            onSelectSource = { chosen ->
                showSourceSheet = false
                switchSource(chosen)
            },
            onOpenWebDebug = {
                showSourceSheet = false
                triggerWebDebug()
            },
            onOpenPlayerDiagnostics = {
                showSourceSheet = false
                triggerPlayerDiagnostics()
            },
            onDismiss = { showSourceSheet = false },
        )
    }

    if (active && confirmExport) {
        KiyoriAlertDialog(
            onDismissRequest = { if (!saving) confirmExport = false },
            title = { Text(activeExportScopePreview.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "包含来源：${activeExportScopePreview.includedSource}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "导出字段：${activeExportScopePreview.includedFields.joinToString("；")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "自动排除与脱敏：${activeExportScopePreview.excludedSensitiveItems.joinToString("；")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = activeExportScopePreview.summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = "确认导出",
                    onClick = {
                        val targetTask = pendingExportImageTask
                        confirmExport = false
                        pendingExportImageTask = null
                        model.saveLogsToFile(selectedImageSession = targetTask)
                    },
                    enabled = !clearing,
                    busy = saving,
                )
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        confirmExport = false
                        pendingExportImageTask = null
                    },
                    enabled = !saving,
                ) {
                    Text("取消")
                }
            },
        )
    }

    if (active && confirmClear) {
        val targetImageTask = pendingClearImageTask
        val clearTitle = when {
            targetImageTask != null -> "清理任务「${targetImageTask.title}」日志？"
            source == LogConsoleSource.IMAGE_GENERATION -> "清理已结束的图片生成日志？"
            else -> "清理${source.label}日志？"
        }
        val clearBody = when {
            targetImageTask != null ->
                "仅清理所选已结束任务（${targetImageTask.taskId.take(8)}）的归档日志，不影响其他任务与生成作品。"
            source == LogConsoleSource.IMAGE_GENERATION ->
                "只清理已结束的图片生成归档日志；正在运行的任务会自动跳过并受保护。此操作不可撤销。"
            else ->
                "只清理当前所选来源（${source.label}）的日志，筛选条件不会缩小清理范围。此操作不可撤销，必要时请先导出。"
        }
        KiyoriAlertDialog(
            onDismissRequest = { if (!clearing) confirmClear = false },
            title = { Text(clearTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(clearBody)
                    result?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                KiyoriDialogConfirmButton(
                    text = "确认清理",
                    onClick = {
                        val taskId = targetImageTask?.taskId
                        model.clearLogs(targetImageTaskId = taskId) {
                            confirmClear = false
                            pendingClearImageTask = null
                            if (taskId != null && selectedImageSession?.taskId == taskId) {
                                selectedImageSession = null
                                selectedImageEntries = emptyList()
                            }
                        }
                    },
                    enabled = !saving,
                    destructive = true,
                    busy = clearing,
                )
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        pendingClearImageTask = null
                    },
                    enabled = !clearing,
                ) {
                    Text("取消")
                }
            },
        )
    }

    if (active) {
        selected?.let { record ->
            KiyoriDetailDialog(
                title = "${record.module} · ${logConsoleLevelFullName(record.level)}",
                detail = buildString {
                    if (record.time.isNotBlank()) appendLine("时间：${record.time}")
                    appendLine("模块：${record.module} (${logConsoleLevelFullName(record.level)})")
                    appendLine()
                    append(LogcatExportHelper.redactSensitiveLogText(record.text))
                },
                onDismiss = { selected = null },
                monospace = true,
                copyLabel = "Kiyori 日志",
            )
        }
        selectedCrashContent?.let { crashText ->
            KiyoriDetailDialog(
                title = selectedCrashTitle ?: "阅读崩溃日志",
                detail = crashText,
                onDismiss = {
                    selectedCrashTitle = null
                    selectedCrashContent = null
                },
                monospace = true,
                copyLabel = "Kiyori 阅读崩溃堆栈",
            )
        }
        selectedImageSession?.let { session ->
            ImageGenerationSessionDetailDialog(
                session = session,
                entries = selectedImageEntries,
                onDismiss = {
                    selectedImageSession = null
                    selectedImageEntries = emptyList()
                },
                onCopyRedacted = {
                    val text = buildString {
                        appendLine("任务：${session.title} (${session.taskId})")
                        appendLine("状态：${session.status} · 节点：${session.nodeCount} · 时间：${session.timestamp}")
                        appendLine()
                        selectedImageEntries.forEach { entry ->
                            val nodePart = if (entry.node.isNotBlank()) " [${entry.node}]" else ""
                            appendLine("${entry.time} ${entry.source}$nodePart: ${entry.message}")
                        }
                    }
                    scope.launch {
                        clipboard.setClipEntry(
                            ClipEntry(ClipData.newPlainText("KiyoriImageGenerationLog", LogcatExportHelper.redactSensitiveLogText(text))),
                        )
                        feedback.show("已复制该任务的脱敏时间线")
                    }
                },
                onExportTask = {
                    pendingExportImageTask = session
                    confirmExport = true
                },
                onClearTask = if (!session.isRunning) {
                    {
                        pendingClearImageTask = session
                        confirmClear = true
                    }
                } else null,
            )
        }
    }
}

@Composable
private fun LiveSessionDiagnosticsPanel(
    hasActiveWebSession: Boolean,
    hasActivePlayerSession: Boolean,
    onClickWebDebug: () -> Unit,
    onClickPlayerDiagnostics: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "当前会话诊断",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .semantics { heading() },
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.control,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            tonalElevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                SessionDiagnosticJumpRow(
                    icon = Icons.Outlined.Language,
                    title = "网页调试",
                    subtitle = "前往当前普通网页会话的网络与控制台现场",
                    status = if (hasActiveWebSession) "本次会话" else "无活动普通网页",
                    active = hasActiveWebSession,
                    onClick = onClickWebDebug,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                )
                SessionDiagnosticJumpRow(
                    icon = Icons.Outlined.PlayCircleOutline,
                    title = "播放诊断",
                    subtitle = "前往当前音视频播放会话的解码与帧率诊断",
                    status = if (hasActivePlayerSession) "本次会话" else "无活动播放",
                    active = hasActivePlayerSession,
                    onClick = onClickPlayerDiagnostics,
                )
            }
        }
        Text(
            text = LOG_CENTER_PRIVACY_FOOTER,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun SessionDiagnosticJumpRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    status: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = status,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun LogSourceAndDiagnosticsSheet(
    selected: LogConsoleSource,
    extensionCaptureOn: Boolean,
    hasActiveWebSession: Boolean,
    hasActivePlayerSession: Boolean,
    onSelectSource: (LogConsoleSource) -> Unit,
    onOpenWebDebug: () -> Unit,
    onOpenPlayerDiagnostics: () -> Unit,
    onDismiss: () -> Unit,
) {
    KiyoriModalBottomDrawer(
        onDismissRequest = onDismiss,
        partialVisibleFraction = 0.72f,
    ) { dismissDrawer ->
        KiyoriDrawerScaffold(
            title = "日志来源与现场诊断",
            onClose = dismissDrawer,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "已保存的日志",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = KiyoriUiShapes.control,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LogConsoleSource.entries.forEachIndexed { index, item ->
                            val isSelected = item == selected
                            val statusText = when (item) {
                                LogConsoleSource.EXTENSIONS -> if (extensionCaptureOn) "记录已开启" else "记录已关闭"
                                LogConsoleSource.IMAGE_GENERATION -> "按任务只读查看"
                                else -> if (isSelected) "当前查看" else ""
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .clickable(role = Role.Tab) { onSelectSource(item) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                if (statusText.isNotEmpty()) {
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            if (index != LogConsoleSource.entries.lastIndex) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                )
                            }
                        }
                    }
                }
                LiveSessionDiagnosticsPanel(
                    hasActiveWebSession = hasActiveWebSession,
                    hasActivePlayerSession = hasActivePlayerSession,
                    onClickWebDebug = onOpenWebDebug,
                    onClickPlayerDiagnostics = onOpenPlayerDiagnostics,
                )
            }
        }
    }
}

@Composable
private fun ImageGenerationSessionRow(
    session: ImageGenerationLogSession,
    onClick: () -> Unit,
) {
    val sizeText = remember(session.bytes) {
        if (session.bytes >= 1024) "${session.bytes / 1024} KB" else "${session.bytes} B"
    }
    val badgeColors = when {
        session.isRunning -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        session.errorCount > 0 || session.status.contains("失败") ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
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
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = if (session.isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    KiyoriStatusBadge(
                        label = session.status,
                        containerColor = badgeColors.first,
                        contentColor = badgeColors.second,
                    )
                }
                Text(
                    text = "${session.timestamp} · ${session.nodeCount} 节点 · $sizeText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = session.redactedSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ImageGenerationSessionDetailDialog(
    session: ImageGenerationLogSession,
    entries: List<ImageGenerationLogEntry>,
    onDismiss: () -> Unit,
    onCopyRedacted: () -> Unit,
    onExportTask: () -> Unit,
    onClearTask: (() -> Unit)?,
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = session.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "任务 ${session.taskId.take(8)} · ${session.status} · ${session.nodeCount} 节点",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (session.isRunning) {
                    Text(
                        text = "该任务当前正在运行，已由日志中心自动保护且仅以只读方式展示。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (entries.isEmpty()) {
                    Text(
                        text = "该任务暂无可展示的时间线事件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(entries, key = { "${it.sequence}_${it.time}_${it.source}" }) { entry ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.small,
                                color = when {
                                    entry.isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                                    entry.isWarning -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
                                    else -> MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                tonalElevation = 0.dp,
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    val header = buildString {
                                        append(entry.source)
                                        if (entry.node.isNotBlank()) append(" · ${entry.node}")
                                        if (entry.time.isNotBlank()) append(" · ${entry.time.substringAfter(' ')}")
                                    }
                                    Text(
                                        text = header,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (entry.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = entry.message,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onCopyRedacted) {
                    Text("复制脱敏")
                }
                TextButton(onClick = onExportTask) {
                    Text("导出任务")
                }
                if (onClearTask != null) {
                    TextButton(
                        onClick = onClearTask,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("清理")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

@Composable
private fun LogConsoleRecordCard(
    record: LogConsoleRecord,
    isDark: Boolean,
    onClick: () -> Unit,
) {
    val colors = resolveLogLevelColors(logConsoleLevel(record.level), isDark)
    val tagColors = resolveLogTagColors(record.module, isDark)
    val levelName = remember(record.level) { logConsoleLevelFullName(record.level) }
    val timeOnly = remember(record.time) { record.time.substringAfter(' ').ifBlank { record.time } }
    val displayMessage = remember(record.text, record.time, record.module) {
        extractLogConsoleDisplayBody(record)
    }
    Surface(
        onClick = onClick,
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
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier
                            .background(colors.container, KiyoriUiShapes.extraSmall)
                            .padding(horizontal = 6.dp, vertical = 1.5.dp),
                    ) {
                        Text(
                            levelName,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.icon,
                        )
                    }
                    Text(
                        record.module,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = tagColors.icon,
                    )
                    if (timeOnly.isNotBlank()) {
                        Text(
                            timeOnly,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    displayMessage,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun extractLogConsoleDisplayBody(record: LogConsoleRecord): String {
    val lines = record.text.split('\n')
    val firstLine = lines.firstOrNull().orEmpty()
    val strippedFirst =
        if (record.time.isNotBlank() && firstLine.startsWith(record.time)) {
            val afterPrefix = firstLine.removePrefix(record.time).trimStart()
            val afterColon = afterPrefix.substringAfter(": ", missingDelimiterValue = afterPrefix)
            afterColon.ifBlank { firstLine }
        } else {
            firstLine
        }
    return if (lines.size == 1) strippedFirst else buildString {
        append(strippedFirst)
        for (idx in 1 until lines.size) {
            append('\n')
            append(lines[idx])
        }
    }
}

@Composable
private fun LogSourceSelectorBar(
    selected: LogConsoleSource,
    enabled: Boolean,
    extensionCaptureOn: Boolean,
    onSelect: (LogConsoleSource) -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackShape = KiyoriUiShapes.control
    val itemShape = KiyoriUiShapes.small
    val reducedMotion = rememberKiyoriReducedMotion()
    Surface(
        modifier = modifier,
        shape = trackShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LogConsoleSource.entries.forEach { item ->
                val isSelected = selected == item
                val bg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "logSourceBg",
                )
                val fg by animateColorAsState(
                    targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "logSourceFg",
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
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
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                        )
                        if (item == LogConsoleSource.EXTENSIONS && extensionCaptureOn) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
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
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(KiyoriUiShapes.control)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.size(38.dp),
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
}

@Composable
private fun ConsoleFilterChip(
    label: String,
    count: Int,
    selected: Boolean,
    indicatorColor: Color? = null,
    emphasizeError: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = KiyoriUiShapes.small
    val containerColor = when {
        selected && emphasizeError -> MaterialTheme.colorScheme.errorContainer
        selected -> MaterialTheme.colorScheme.primaryContainer
        emphasizeError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val labelColor = when {
        selected && emphasizeError -> MaterialTheme.colorScheme.onErrorContainer
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        emphasizeError -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val countColor = when {
        selected && emphasizeError -> MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
        selected -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
        emphasizeError -> MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    }
    val borderColor = when {
        selected && emphasizeError -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        emphasizeError -> MaterialTheme.colorScheme.error.copy(alpha = 0.28f)
        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }
    Surface(
        onClick = onClick,
        shape = shape,
        color = containerColor,
        contentColor = labelColor,
        border = BorderStroke(0.5.dp, borderColor),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (indicatorColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(indicatorColor),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = labelColor,
                maxLines = 1,
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                fontWeight = FontWeight.SemiBold,
                color = countColor,
                maxLines = 1,
            )
        }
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

internal fun logConsoleLevelFullName(symbol: String): String = when (symbol) {
    "V" -> "Verbose"
    "D" -> "Debug"
    "I" -> "Info"
    "W" -> "Warning"
    "E" -> "Error"
    "A", "F" -> "Fatal"
    else -> "Unknown"
}
