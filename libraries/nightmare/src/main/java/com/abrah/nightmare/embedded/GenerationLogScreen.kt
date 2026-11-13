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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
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
        Icon(Icons.AutoMirrored.Outlined.Article, "日志", Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.primary)
    }
}

/** 嵌入工作台顶栏下方，与对话详情一致；不创建第二个窗口或生成 owner。 */
@Composable
fun GenerationLogScreen(store: GenerationLogStore) = GenerationLogContent(store)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GenerationLogContent(store: GenerationLogStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val snackbar = remember { SnackbarHostState() }
    var sessions by remember { mutableStateOf(emptyList<GenerationLogSession>()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var picker by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var errors by rememberSaveable { mutableStateOf(false) }
    var limit by rememberSaveable(selected, tab, query, errors) { mutableIntStateOf(200) }
    var page by remember { mutableStateOf(GenerationLogPage(emptyList(), 0)) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var exporting by remember { mutableStateOf(false) }
    var exportDialog by remember { mutableStateOf(false) }
    var pendingPath by rememberSaveable { mutableStateOf<String?>(null) }
    val failure by store.failure.collectAsState()
    val list = rememberLazyListState()
    val current = sessions.firstOrNull { it.id == selected }

    fun notify(message: String) { scope.launch { snackbar.showSnackbar(message) } }
    fun showFailure(error: Exception) {
        if (error is CancellationException) throw error
        notify(GenerationLogRedactor.redact(error.message ?: "操作失败，请重试"))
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

    suspend fun snapshot(jsonl: Boolean): File {
        val id = requireNotNull(selected) { "请先选择记录" }
        val root = File(NightmareContext.wrap(context).cacheDir, "share/generation-logs")
        return store.snapshot(id, File(root, "kiyori-generation-${id.take(8)}-${UUID.randomUUID().toString().take(8)}.${if (jsonl) "jsonl" else "md"}"), jsonl)
    }

    fun export(jsonl: Boolean, share: Boolean) {
        exportDialog = false
        exporting = true
        scope.launch {
            try {
                val file = snapshot(jsonl)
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
            } catch (error: Exception) { showFailure(error) }
            finally { exporting = false }
        }
    }

    LaunchedEffect(store, lifecycle, selected, tab, query, errors, limit, refresh) {
        loading = true
        try {
            // StateFlow 合并高频事件；只在详情可见时读盘，不为每一条后端输出重组页面。
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                store.changes.collect {
                    delay(350)
                    sessions = store.sessions()
                    if (selected == null && sessions.isNotEmpty()) selected = sessions.first().id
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

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box {
                TextButton({ picker = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(current?.title ?: "暂无运行记录", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall)
                        if (current != null) Text("${current.date} · ${android.text.format.Formatter.formatFileSize(context, current.bytes)}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Outlined.ExpandMore, "选择运行记录")
                }
                DropdownMenu(picker, { picker = false }, Modifier.heightIn(max = 360.dp).widthIn(max = 360.dp)) {
                    sessions.forEach { session -> DropdownMenuItem(
                        text = { Column { Text(session.title); Text(session.date, style = MaterialTheme.typography.bodySmall) } },
                        trailingIcon = { if (session.id == selected) Icon(Icons.Outlined.Check, "当前记录") },
                        onClick = { selected = session.id; picker = false }) }
                }
            }
            Text("记录含提示词与工作流参数，分享前请检查。常见凭据自动脱敏；没有终态事件的记录可能中断。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    enabled = current != null && !exporting, onClick = {
                    exporting = true
                    scope.launch {
                        var file: File? = null
                        try {
                            file = snapshot(false)
                            // Binder 有大小上限，超限明确引导文件导出，绝不把截断内容冒充完整复制。
                            val text = withContext(Dispatchers.IO) {
                                check(file.length() <= 300_000) { "日志较长，请导出或分享完整文件" }
                                file.readText(Charsets.UTF_8)
                            }
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                .setPrimaryClip(ClipData.newPlainText("生图日志", text))
                            notify("已复制完整记录，可直接发送给 AI 分析")
                        } catch (error: Exception) { showFailure(error) }
                        finally { withContext(Dispatchers.IO) { file?.delete() }; exporting = false }
                    }
                }) { Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("复制全部") }
                OutlinedButton(modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    enabled = current != null && !exporting, onClick = { exportDialog = true }) {
                    Icon(Icons.Outlined.FileDownload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("导出分享")
                }
            }
            if (exporting) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failure != null || loadError != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(failure ?: loadError.orEmpty(), Modifier.weight(1f), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall)
                TextButton({ refresh++ }) { Text("重载") }
            }
        }
        PrimaryTabRow(selectedTabIndex = tab) {
            listOf("时间线", "完整日志", "参数与环境").forEachIndexed { index, title ->
                Tab(tab == index, onClick = { tab = index }, text = { Text(title) })
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("搜索日志", maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Outlined.Close, "清除搜索") } })
            FilterChip(errors, { errors = !errors }, label = { Text("仅错误") })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${page.matches} 条${if (query.isNotBlank() || errors) "匹配记录" else "记录"}", Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { scope.launch { if (page.entries.isNotEmpty()) list.scrollToItem(page.entries.lastIndex + if (page.matches > page.entries.size) 1 else 0) } }) { Text("到最新") }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (page.matches > page.entries.size) item {
                TextButton({ limit += 200 }, Modifier.fillMaxWidth()) { Text("加载更早记录（还有 ${page.matches - page.entries.size} 条）") }
            }
            if (!loading && page.entries.isEmpty()) item {
                Text(if (sessions.isEmpty()) "尚未记录任务。开始生成后会自动记录执行详情；更新前的历史日志无法补录。" else "此视图没有匹配记录。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(page.entries, key = { "$selected-${it.sequence}" }) { entry ->
                Surface(color = if (entry.error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${entry.time}\n${entry.source}${entry.node.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}",
                                Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                                color = if (entry.error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                            IconButton(onClick = {
                                try {
                                    check(entry.message.toByteArray(Charsets.UTF_8).size <= 300_000) { "此条记录较长，请导出完整文件" }
                                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                        .setPrimaryClip(ClipData.newPlainText("日志条目", entry.message))
                                } catch (error: Exception) { scope.launch { showFailure(error) } }
                            }) { Icon(Icons.Outlined.ContentCopy, "复制此条日志", Modifier.size(18.dp)) }
                        }
                        SelectionContainer { Text(entry.message, style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = if (entry.error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface) }
                    }
                }
            }
        }
        SnackbarHost(snackbar)
    }
    if (exportDialog) AlertDialog(onDismissRequest = { exportDialog = false }, title = { Text("导出完整记录") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("导出所选任务的全部记录，包含搜索条件之外的内容。Markdown 便于阅读和发给 AI；JSONL 保留结构化事件。",
                style = MaterialTheme.typography.bodyMedium)
            TextButton({ export(false, false) }) { Text("保存 Markdown (.md)") }
            TextButton({ export(true, false) }) { Text("保存 JSONL (.jsonl)") }
            TextButton({ export(false, true) }) { Text("分享 Markdown 文件") }
            TextButton({ export(true, true) }) { Text("分享 JSONL 文件") }
        } }, confirmButton = { TextButton({ exportDialog = false }) { Text("关闭") } })
}
