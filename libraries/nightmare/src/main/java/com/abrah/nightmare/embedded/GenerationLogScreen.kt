package com.abrah.nightmare.embedded

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@Composable
fun GenerationLogButton(onClick: () -> Unit, selected: Boolean = false) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    IconButton({ focus.clearFocus(force = true); keyboard?.hide(); onClick() }, Modifier.size(48.dp).semantics { this.selected = selected },
        colors = IconButtonDefaults.iconButtonColors(containerColor = if (selected)
            MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)) {
        Icon(Icons.AutoMirrored.Outlined.Article, "日志", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

/** 只呈现原 owner 的日志；共享工作台顶栏与任务，不创建第二个窗口或生成 owner。 */
@Composable
fun GenerationLogScreen(store: GenerationLogStore) = GenerationLogContent(store)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GenerationLogContent(store: GenerationLogStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val snackbar = remember { SnackbarHostState() }
    var feedbackHeight by remember { mutableIntStateOf(0) }
    val feedbackBottom = with(LocalDensity.current) { feedbackHeight.toDp() }
    var sessions by remember { mutableStateOf(emptyList<GenerationLogSession>()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var picker by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var errors by rememberSaveable { mutableStateOf(false) }
    var limit by rememberSaveable(selected, tab, query, errors) { mutableIntStateOf(200) }
    // 筛选或任务变化不能短暂显示旧任务内容；分页与实时刷新则保留原列表和稳定条目 key。
    var page by remember(selected, tab, query, errors) { mutableStateOf(GenerationLogPage(emptyList(), 0)) }
    var loading by remember(selected, tab, query, errors) { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var exporting by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<GenerationLogSession?>(null) }
    var clearDialog by remember { mutableStateOf(false) }
    var managementError by remember { mutableStateOf<String?>(null) }
    var summaryExpanded by rememberSaveable(selected) { mutableStateOf(false) }
    var exportDialog by remember { mutableStateOf(false) }
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    val failure by store.failure.collectAsState()
    val list = key(selected, tab, query, errors) { rememberLazyListState() }
    val current = sessions.firstOrNull { it.id == selected }
    val busy = exporting || pendingPath != null || deleting

    fun notify(message: String) { scope.launch { snackbar.showSnackbar(message) } }
    fun showFailure(error: Exception) {
        if (error is CancellationException) throw error
        notify(GenerationLogRedactor.redact(error.message ?: "操作失败，请重试"))
    }
    fun copy(text: String, label: String) {
        // Binder 有大小上限，超限明确引导文件导出，绝不把截断内容冒充完整复制。
        check(text.toByteArray(Charsets.UTF_8).size <= 300_000) { "日志较长，请导出或分享完整文件" }
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText(label, text))
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val path = pendingPath
        pendingPath = null
        if (path != null) scope.launch {
            exporting = true
            try {
                if (uri != null) {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                            File(path).inputStream().use { it.copyTo(output) }
                        } ?: error("无法写入所选文件")
                    }
                    notify("日志已保存")
                }
            } catch (error: Exception) { showFailure(error) }
            finally { withContext(Dispatchers.IO) { File(path).delete() }; exporting = false }
        }
    }

    suspend fun snapshot(id: String, jsonl: Boolean): File {
        val root = File(NightmareContext.wrap(context).cacheDir, "share/generation-logs")
        return store.snapshot(id, File(root,
            "kiyori-generation-${id.take(8)}-${UUID.randomUUID().toString().take(8)}.${if (jsonl) "jsonl" else "md"}"), jsonl)
    }

    fun export(jsonl: Boolean, share: Boolean) {
        val id = selected ?: return
        exportDialog = false
        exporting = true
        scope.launch {
            var file: File? = null
            try {
                file = snapshot(id, jsonl)
                if (share) {
                    val uri = FileProvider.getUriForFile(NightmareContext.wrap(context),
                        context.packageName + ".nightmare.share", file)
                    val intent = Intent(Intent.ACTION_SEND).setType(if (jsonl) "application/x-ndjson" else "text/markdown")
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    intent.clipData = ClipData.newRawUri("生图日志", uri)
                    context.startActivity(Intent.createChooser(intent, "分享生图日志"))
                } else {
                    pendingPath = file.absolutePath
                    save.launch(file.name)
                }
            } catch (error: Exception) {
                pendingPath = null
                withContext(Dispatchers.IO) { file?.delete() }
                showFailure(error)
            } finally { exporting = false }
        }
    }

    fun copyAll() {
        val id = selected ?: return
        exporting = true
        scope.launch {
            var file: File? = null
            try {
                file = snapshot(id, false)
                val text = withContext(Dispatchers.IO) {
                    check(file.length() <= 300_000) { "日志较长，请导出或分享完整文件" }
                    file.readText(Charsets.UTF_8)
                }
                copy(text, "生图日志")
                notify("已复制完整记录，可直接发送给 AI 分析")
            } catch (error: Exception) { showFailure(error) }
            finally { withContext(Dispatchers.IO) { file?.delete() }; exporting = false }
        }
    }

    LaunchedEffect(store, lifecycle, selected, tab, query, errors, limit, refresh) {
        loading = true
        try {
            // StateFlow 合并高频事件；仅在详情可见时读盘，不为每条后端输出重组页面。
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                store.changes.collect {
                    delay(250)
                    sessions = store.sessions()
                    if (sessions.none { it.id == selected }) selected = sessions.firstOrNull()?.id
                    page = selected?.let { store.page(it, query, tab, errors, limit) } ?: GenerationLogPage(emptyList(), 0)
                    loadError = null
                    loading = false
                }
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            loadError = GenerationLogRedactor.redact(error.message ?: "日志加载失败")
            loading = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 提示条必须占用实际空间，不能遮挡长条目底部的收起、复制或浮动定位操作。
        Column(Modifier.fillMaxSize().padding(bottom = feedbackBottom)) {
            // 压缩视觉间距而不压缩触控目标：选择记录和两个常用操作共用一行。
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ picker = true }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = sessions.isNotEmpty(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(current?.title ?: "暂无运行记录", style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(current?.let { "${it.date.take(19)} · ${android.text.format.Formatter.formatFileSize(context, it.bytes)}" }
                            ?: "生成后自动记录", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Outlined.ExpandMore, "选择运行记录", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LogAction("复制全部", Icons.Outlined.ContentCopy, current != null && !busy, onClick = ::copyAll)
                LogAction("导出分享", Icons.Outlined.IosShare, current != null && !busy) { exportDialog = true }
            }
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf("时间线", "完整日志", "参数与环境").forEachIndexed { index, title ->
                    Tab(tab == index, onClick = { tab = index }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(title, Modifier.padding(horizontal = 2.dp, vertical = 12.dp), maxLines = 2,
                            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ImageGenerationDesign.requireChrome().SearchField(query, { query = it }, Modifier.weight(1f), "搜索日志")
                TooltipBox(positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                    tooltip = { PlainTooltip { Text("仅错误") } }, state = rememberTooltipState()) {
                    IconToggleButton(errors, { errors = it }, Modifier.size(48.dp),
                        colors = IconButtonDefaults.iconToggleButtonColors(checkedContainerColor = MaterialTheme.colorScheme.errorContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onErrorContainer)) {
                        Icon(Icons.Outlined.ErrorOutline, "仅错误", Modifier.size(22.dp))
                    }
                }
            }
            if (failure != null || loadError != null) Surface(color = MaterialTheme.colorScheme.errorContainer) {
                Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(failure ?: loadError.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall)
                    TextButton({ refresh++ }) { Text("重载") }
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 24.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (loading) "正在读取…" else "${page.matches} 条${if (query.isNotBlank() || errors) "匹配记录" else "记录"}",
                    Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (busy || loading) CircularProgressIndicator(Modifier.padding(end = 12.dp).size(16.dp), strokeWidth = 2.dp)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("generation-log-list"), state = list,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 76.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (tab == 2 && page.summary.isNotEmpty()) item(key = "summary") {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.small) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                            TextButton({ summaryExpanded = !summaryExpanded }, Modifier.fillMaxWidth()) {
                                Text("运行摘要", Modifier.weight(1f), textAlign = TextAlign.Start)
                                Icon(if (summaryExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    if (summaryExpanded) "收起运行摘要" else "展开运行摘要")
                            }
                            if (summaryExpanded) {
                                page.summary.forEach { (label, value) ->
                                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    SelectionContainer { Text(value, style = MaterialTheme.typography.bodySmall) }
                                    Spacer(Modifier.height(8.dp))
                                }
                            }
                        }
                    }
                }
                if (page.matches > page.entries.size) item(key = "older") {
                    TextButton({ limit += 200 }, Modifier.fillMaxWidth(), enabled = !loading) {
                        Text("加载更早记录（还有 ${page.matches - page.entries.size} 条）")
                    }
                }
                if (!loading && page.entries.isEmpty()) item(key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (sessions.isEmpty()) Icons.AutoMirrored.Outlined.Article else Icons.Outlined.SearchOff,
                            null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(if (sessions.isEmpty()) "还没有运行记录" else "没有匹配的日志", style = MaterialTheme.typography.titleSmall)
                        Text(if (sessions.isEmpty()) "开始生成后，这里会记录参数和执行详情。" else "试试其他关键词、视图或关闭错误筛选。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (query.isNotEmpty() || errors) TextButton({ query = ""; errors = false }) { Text("清除筛选") }
                    }
                }
                items(page.entries, key = { "$selected-${it.sequence}" }, contentType = { "log" }) { entry ->
                    GenerationLogRow(entry, onCollapse = {
                        // 长条目从底部收起时，旧像素偏移会让缩短后的条目移出视口；同次重测锚定其顶部。
                        list.requestScrollToItem(page.entries.indexOf(entry) +
                            (if (page.matches > page.entries.size) 1 else 0) +
                            (if (tab == 2 && page.summary.isNotEmpty()) 1 else 0))
                    }) {
                        try {
                            copy("[${entry.time}] ${entry.source}${entry.node.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()}" +
                                "${if (entry.error) " [错误]" else ""}\n${entry.message}", "日志条目")
                            notify("已复制此条日志及时间、来源")
                        } catch (error: Exception) { showFailure(error) }
                    }
                }
            }
        }
        if (list.canScrollForward && page.entries.isNotEmpty() && !loading) {
            FilledTonalButton(onClick = { scope.launch {
                val end = list.layoutInfo.totalItemsCount - 1
                if (end >= 0) list.scrollToItem(end)
            } }, modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = feedbackBottom).padding(12.dp).heightIn(min = 48.dp)
                .semantics { contentDescription = "到最新" }) {
                Icon(Icons.Outlined.VerticalAlignBottom, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("到最新")
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).onSizeChanged { feedbackHeight = it.height })
    }
    if (picker) ImageGenerationDesign.requireChrome().Sheet(onDismiss = { picker = false }, overlay = {}, onMenu = null) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("选择运行记录", style = MaterialTheme.typography.titleMedium)
                Text("${sessions.size} 条 · ${android.text.format.Formatter.formatFileSize(context, sessions.sumOf { it.bytes })}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton({ managementError = null; clearDialog = true }, enabled = !busy && sessions.any { !it.running }) { Text("清空记录") }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("generation-log-sessions"), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(sessions, key = { it.id }) { session ->
                Surface(
                    modifier = Modifier.fillMaxWidth()
                        .semantics { this.selected = session.id == selected },
                    color = if (session.id == selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ selected = session.id; picker = false }, Modifier.weight(1f).testTag("generation-log-session-${session.id}"), enabled = !deleting,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(session.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("${session.date.take(19)} · ${android.text.format.Formatter.formatFileSize(context, session.bytes)} · ${session.id.take(8)}",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (session.running) Text("正在运行 · 暂不可删除", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            if (session.id == selected) Icon(Icons.Outlined.Check, "当前记录", Modifier.padding(start = 8.dp).size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        LogAction("删除记录 ${session.id.take(8)}", Icons.Outlined.DeleteOutline, !busy && !session.running) {
                            managementError = null; deleteTarget = session
                        }
                    }
                }
            }
        }
    }
    if (deleteTarget != null || clearDialog) {
        val target = deleteTarget
        NightmareAlertDialog(
            onDismissRequest = { if (!deleting) { deleteTarget = null; clearDialog = false } },
            title = { Text(if (target != null) "删除这条运行记录？" else "清空运行记录？") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (target != null) "${target.title}\n${target.date.take(19)} · ${target.id.take(8)}\n删除后无法恢复，已保存的作品和模型不受影响。"
                    else "删除所有已归档的运行记录，正在执行的任务记录会保留。删除后无法恢复，已保存的作品和模型不受影响。")
                managementError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            } },
            dismissButton = { TextButton({ deleteTarget = null; clearDialog = false }, enabled = !deleting) { Text("取消") } },
            confirmButton = { Button({
                deleting = true
                scope.launch {
                    try {
                        if (target != null) { store.delete(target.id); notify("运行记录已删除") }
                        else notify("已清空 ${store.clearArchived()} 条运行记录")
                        deleteTarget = null; clearDialog = false; refresh++
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        // 管理动作位于独立窗口，错误必须留在当前弹窗，不能藏到抽屉背后的 Snackbar。
                        managementError = GenerationLogRedactor.redact(error.message ?: "删除失败，请重试")
                    }
                    finally { deleting = false }
                }
            }, enabled = !busy, colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            )) {
                Text(if (deleting) "正在删除…" else if (target != null) "删除" else "清空")
            } },
        )
    }
    if (exportDialog) NightmareAlertDialog(
        onDismissRequest = { exportDialog = false },
        title = { Text("导出完整记录") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("包含所选任务全部日志、提示词与工作流参数，不受搜索、筛选或折叠影响。常见凭据自动脱敏，分享前请检查内容。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExportOptionRow(Icons.Outlined.SaveAlt, "保存 Markdown (.md)", "适合阅读和发送给 AI 分析") { export(false, false) }
            ExportOptionRow(Icons.Outlined.SaveAlt, "保存 JSONL (.jsonl)", "保留完整结构化事件记录") { export(true, false) }
            ExportOptionRow(Icons.Outlined.IosShare, "分享 Markdown 文件", "调用系统分享发送 .md 文件") { export(false, true) }
            ExportOptionRow(Icons.Outlined.IosShare, "分享 JSONL 文件", "调用系统分享发送 .jsonl 文件") { export(true, true) }
        } },
        confirmButton = { TextButton({ exportDialog = false }) { Text("关闭") } },
    )
}

@Composable
private fun ExportOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogAction(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    TooltipBox(positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(label) } }, state = rememberTooltipState()) {
        IconButton(onClick, Modifier.size(48.dp), enabled = enabled) { Icon(icon, label, Modifier.size(20.dp)) }
    }
}

@Composable
private fun GenerationLogRow(entry: GenerationLogEntry, onCollapse: () -> Unit, onCopy: () -> Unit) {
    var expanded by rememberSaveable(entry.sequence) { mutableStateOf(false) }
    var overflow by remember(entry.message) { mutableStateOf(false) }
    val preview = if (expanded) entry.message else entry.message.take(1600)
    val foreground = if (entry.error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
    Surface(color = if (entry.error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text("${entry.time.substringAfter(' ').substringBefore(' ')} · ${entry.source}${if (entry.error) " · 错误" else if (entry.warning) " · 告警" else ""}",
                    style = MaterialTheme.typography.labelSmall, color = foreground.copy(alpha = 0.8f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (entry.node.isNotBlank()) Text(entry.node, style = MaterialTheme.typography.labelSmall,
                    color = foreground.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                SelectionContainer {
                    Text(preview, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace, color = foreground,
                        maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow || entry.message.length > preview.length })
                }
                if (overflow || expanded) TextButton({
                    expanded = !expanded
                    if (!expanded) onCollapse()
                }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                    Text(if (expanded) "收起" else "展开全文（${entry.message.length} 字符）", style = MaterialTheme.typography.labelMedium)
                }
            }
            LogAction("复制此条日志", Icons.Outlined.ContentCopy, onClick = onCopy)
        }
    }
}
