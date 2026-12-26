package com.abrah.nightmare.embedded

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.abrah.nightmare.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@Composable
private fun logText(@StringRes id: Int, vararg args: Any): String {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val confirmedTags = NightmareLocales.rememberConfirmedTags()
    return remember(context, configuration, confirmedTags, id, args.contentHashCode()) {
        val localized = NightmareContext.wrap(context)
        if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
    }
}

@Composable
fun GenerationLogButton(onClick: () -> Unit, selected: Boolean = false) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val label = logText(R.string.kiyori_gen_log_button)
    IconButton(
        { focus.clearFocus(force = true); keyboard?.hide(); onClick() },
        Modifier.size(48.dp).semantics { this.selected = selected },
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent,
        ),
    ) {
        Icon(Icons.AutoMirrored.Outlined.Article, label, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

/** 只呈现原 owner 的日志；共享工作台顶栏与任务，不创建第二个窗口或生成 owner。 */
@Composable
fun GenerationLogScreen(store: GenerationLogStore) = GenerationLogContent(store)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GenerationLogContent(store: GenerationLogStore) {
    val context = LocalContext.current
    val localizedContext = remember(context, LocalConfiguration.current, NightmareLocales.rememberConfirmedTags()) {
        NightmareContext.wrap(context)
    }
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

    // 组合域预先解析回调与列表使用的全部模块文案，严格跟随模块独立语言。
    val actionFailedText = logText(R.string.kiyori_gen_log_action_failed)
    val tooLargeText = logText(R.string.kiyori_gen_log_too_large)
    val writeFailedText = logText(R.string.kiyori_gen_log_write_failed)
    val logSavedText = logText(R.string.kiyori_gen_log_saved)
    val clipLabelText = logText(R.string.kiyori_gen_log_clip_label)
    val shareChooserText = logText(R.string.kiyori_gen_log_share_chooser)
    val copiedAllText = logText(R.string.kiyori_gen_log_copied_all)
    val loadFailedText = logText(R.string.kiyori_gen_log_load_failed)
    val noRecordsText = logText(R.string.kiyori_gen_log_no_records)
    val autoRecordHintText = logText(R.string.kiyori_gen_log_auto_record_hint)
    val selectSessionText = logText(R.string.kiyori_gen_log_select_session)
    val copyAllText = logText(R.string.kiyori_gen_log_copy_all)
    val exportShareText = logText(R.string.kiyori_gen_log_export_share)
    val tabTitles = listOf(
        logText(R.string.kiyori_gen_log_tab_timeline),
        logText(R.string.kiyori_gen_log_tab_full),
        logText(R.string.kiyori_gen_log_tab_params),
    )
    val searchPlaceholderText = logText(R.string.kiyori_gen_log_search)
    val errorsOnlyText = logText(R.string.kiyori_gen_log_errors_only)
    val reloadText = logText(R.string.kiyori_gen_log_reload)
    val readingText = logText(R.string.kiyori_gen_log_reading)
    val countText = if (loading) {
        readingText
    } else if (query.isNotBlank() || errors) {
        logText(R.string.kiyori_gen_log_count_matched, page.matches)
    } else {
        logText(R.string.kiyori_gen_log_count, page.matches)
    }
    val summaryTitleText = logText(R.string.kiyori_gen_log_summary)
    val summaryCollapseText = logText(R.string.kiyori_gen_log_summary_collapse)
    val summaryExpandText = logText(R.string.kiyori_gen_log_summary_expand)
    val emptyTitleText = if (sessions.isEmpty()) logText(R.string.kiyori_gen_log_empty_title) else logText(R.string.kiyori_gen_log_empty_filtered_title)
    val emptyHintText = if (sessions.isEmpty()) logText(R.string.kiyori_gen_log_empty_hint) else logText(R.string.kiyori_gen_log_empty_filtered_hint)
    val clearFiltersText = logText(R.string.kiyori_gen_log_clear_filters)
    val entryErrorTagText = logText(R.string.kiyori_gen_log_entry_error_tag)
    val entryClipLabelText = logText(R.string.kiyori_gen_log_entry_clip_label)
    val entryCopiedText = logText(R.string.kiyori_gen_log_entry_copied)
    val toLatestText = logText(R.string.kiyori_gen_log_to_latest)
    val clearRecordsText = logText(R.string.kiyori_gen_log_clear_records)
    val sessionRunningText = logText(R.string.kiyori_gen_log_session_running)
    val sessionCurrentText = logText(R.string.kiyori_gen_log_session_current)
    val deleteTitleText = logText(R.string.kiyori_gen_log_delete_title)
    val clearTitleText = logText(R.string.kiyori_gen_log_clear_title)
    val clearBodyText = logText(R.string.kiyori_gen_log_clear_body)
    val cancelText = logText(R.string.kiyori_gen_log_cancel)
    val deletedText = logText(R.string.kiyori_gen_log_deleted)
    val deleteFailedText = logText(R.string.kiyori_gen_log_delete_failed)
    val deletingText = logText(R.string.kiyori_gen_log_deleting)
    val deleteText = logText(R.string.kiyori_gen_log_delete)
    val clearText = logText(R.string.kiyori_gen_log_clear)
    val exportTitleText = logText(R.string.kiyori_gen_log_export_title)
    val exportDescText = logText(R.string.kiyori_gen_log_export_desc)
    val saveMdTitleText = logText(R.string.kiyori_gen_log_export_save_md_title)
    val saveMdSubText = logText(R.string.kiyori_gen_log_export_save_md_sub)
    val saveJsonlTitleText = logText(R.string.kiyori_gen_log_export_save_jsonl_title)
    val saveJsonlSubText = logText(R.string.kiyori_gen_log_export_save_jsonl_sub)
    val shareMdTitleText = logText(R.string.kiyori_gen_log_export_share_md_title)
    val shareMdSubText = logText(R.string.kiyori_gen_log_export_share_md_sub)
    val shareJsonlTitleText = logText(R.string.kiyori_gen_log_export_share_jsonl_title)
    val shareJsonlSubText = logText(R.string.kiyori_gen_log_export_share_jsonl_sub)
    val exportCloseText = logText(R.string.kiyori_gen_log_export_close)

    fun notify(message: String) { scope.launch { snackbar.showSnackbar(message) } }
    fun showFailure(error: Exception) {
        if (error is CancellationException) throw error
        notify(GenerationLogRedactor.redact(error.message ?: actionFailedText))
    }
    fun copy(text: String, label: String) {
        // Binder 有大小上限，超限明确引导文件导出，绝不把截断内容冒充完整复制。
        check(text.toByteArray(Charsets.UTF_8).size <= 300_000) { tooLargeText }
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
                        } ?: error(writeFailedText)
                    }
                    notify(logSavedText)
                }
            } catch (error: Exception) { showFailure(error) }
            finally { withContext(Dispatchers.IO) { File(path).delete() }; exporting = false }
        }
    }

    suspend fun snapshot(id: String, jsonl: Boolean): File {
        val root = File(NightmareContext.wrap(context).cacheDir, "share/generation-logs")
        return store.snapshot(
            id,
            File(root, "kiyori-generation-${id.take(8)}-${UUID.randomUUID().toString().take(8)}.${if (jsonl) "jsonl" else "md"}"),
            jsonl,
        )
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
                    val uri = FileProvider.getUriForFile(
                        NightmareContext.wrap(context),
                        context.packageName + ".nightmare.share",
                        file,
                    )
                    val intent = Intent(Intent.ACTION_SEND).setType(if (jsonl) "application/x-ndjson" else "text/markdown")
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    intent.clipData = ClipData.newRawUri(clipLabelText, uri)
                    context.startActivity(Intent.createChooser(intent, shareChooserText))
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
                    check(file.length() <= 300_000) { tooLargeText }
                    file.readText(Charsets.UTF_8)
                }
                copy(text, clipLabelText)
                notify(copiedAllText)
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
            loadError = GenerationLogRedactor.redact(error.message ?: loadFailedText)
            loading = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 提示条必须占用实际空间，不能遮挡长条目底部的收起、复制或浮动定位操作。
        Column(Modifier.fillMaxSize().padding(bottom = feedbackBottom)) {
            // 压缩视觉间距而不压缩触控目标：选择记录和两个常用操作共用一行。
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    { picker = true },
                    Modifier.weight(1f).heightIn(min = 48.dp),
                    enabled = sessions.isNotEmpty(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            current?.title ?: noRecordsText,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            current?.let { "${it.date.take(19)} · ${android.text.format.Formatter.formatFileSize(context, it.bytes)}" }
                                ?: autoRecordHintText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(Icons.Outlined.ExpandMore, selectSessionText, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LogAction(copyAllText, Icons.Outlined.ContentCopy, current != null && !busy, onClick = ::copyAll)
                LogAction(exportShareText, Icons.Outlined.IosShare, current != null && !busy) { exportDialog = true }
            }
            PrimaryTabRow(selectedTabIndex = tab) {
                tabTitles.forEachIndexed { index, title ->
                    Tab(tab == index, onClick = { tab = index }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(
                            title,
                            Modifier.padding(horizontal = 2.dp, vertical = 12.dp),
                            maxLines = 2,
                            textAlign = TextAlign.Center,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ImageGenerationDesign.requireChrome().SearchField(query, { query = it }, Modifier.weight(1f), searchPlaceholderText)
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                    tooltip = { PlainTooltip { Text(errorsOnlyText) } },
                    state = rememberTooltipState(),
                ) {
                    IconToggleButton(
                        errors,
                        { errors = it },
                        Modifier.size(48.dp),
                        colors = IconButtonDefaults.iconToggleButtonColors(
                            checkedContainerColor = MaterialTheme.colorScheme.errorContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    ) {
                        Icon(Icons.Outlined.ErrorOutline, errorsOnlyText, Modifier.size(22.dp))
                    }
                }
            }
            if (failure != null || loadError != null) Surface(color = MaterialTheme.colorScheme.errorContainer) {
                Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        failure ?: loadError.orEmpty(),
                        Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton({ refresh++ }) { Text(reloadText) }
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 24.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    countText,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (busy || loading) CircularProgressIndicator(Modifier.padding(end = 12.dp).size(16.dp), strokeWidth = 2.dp)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().testTag("generation-log-list"),
                state = list,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 76.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (tab == 2 && page.summary.isNotEmpty()) item(key = "summary") {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.small) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                            TextButton({ summaryExpanded = !summaryExpanded }, Modifier.fillMaxWidth()) {
                                Text(summaryTitleText, Modifier.weight(1f), textAlign = TextAlign.Start)
                                Icon(
                                    if (summaryExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                    if (summaryExpanded) summaryCollapseText else summaryExpandText,
                                )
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
                    val remaining = page.matches - page.entries.size
                    val olderLabel = localizedContext.getString(R.string.kiyori_gen_log_load_older, remaining)
                    TextButton({ limit += 200 }, Modifier.fillMaxWidth(), enabled = !loading) {
                        Text(olderLabel)
                    }
                }
                if (!loading && page.entries.isEmpty()) item(key = "empty") {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            if (sessions.isEmpty()) Icons.AutoMirrored.Outlined.Article else Icons.Outlined.SearchOff,
                            null,
                            Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(emptyTitleText, style = MaterialTheme.typography.titleSmall)
                        Text(emptyHintText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (query.isNotEmpty() || errors) TextButton({ query = ""; errors = false }) { Text(clearFiltersText) }
                    }
                }
                items(page.entries, key = { "$selected-${it.sequence}" }, contentType = { "log" }) { entry ->
                    GenerationLogRow(
                        entry = entry,
                        onCollapse = {
                            // 长条目从底部收起时，旧像素偏移会让缩短后的条目移出视口；同次重测锚定其顶部。
                            list.requestScrollToItem(
                                page.entries.indexOf(entry) +
                                    (if (page.matches > page.entries.size) 1 else 0) +
                                    (if (tab == 2 && page.summary.isNotEmpty()) 1 else 0),
                            )
                        },
                    ) {
                        try {
                            copy(
                                "[${entry.time}] ${entry.source}${entry.node.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()}" +
                                    "${if (entry.error) " $entryErrorTagText" else ""}\n${entry.message}",
                                entryClipLabelText,
                            )
                            notify(entryCopiedText)
                        } catch (error: Exception) { showFailure(error) }
                    }
                }
            }
        }
        if (list.canScrollForward && page.entries.isNotEmpty() && !loading) {
            FilledTonalButton(
                onClick = {
                    scope.launch {
                        val end = list.layoutInfo.totalItemsCount - 1
                        if (end >= 0) list.scrollToItem(end)
                    }
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = feedbackBottom).padding(12.dp)
                    .heightIn(min = 48.dp).semantics { contentDescription = toLatestText },
            ) {
                Icon(Icons.Outlined.VerticalAlignBottom, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(toLatestText)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).onSizeChanged { feedbackHeight = it.height })
    }
    if (picker) ImageGenerationDesign.requireChrome().Sheet(onDismiss = { picker = false }, overlay = {}, onMenu = null) {
        val totalSize = android.text.format.Formatter.formatFileSize(context, sessions.sumOf { it.bytes })
        val sessionsSummaryText = logText(R.string.kiyori_gen_log_sessions_summary, sessions.size, totalSize)
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(selectSessionText, style = MaterialTheme.typography.titleMedium)
                Text(sessionsSummaryText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton({ managementError = null; clearDialog = true }, enabled = !busy && sessions.any { !it.running }) {
                Text(clearRecordsText)
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f).testTag("generation-log-sessions"),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(sessions, key = { it.id }) { session ->
                val deleteCd = localizedContext.getString(R.string.kiyori_gen_log_delete_record_cd, session.id.take(8))
                Surface(
                    modifier = Modifier.fillMaxWidth().semantics { this.selected = session.id == selected },
                    color = if (session.id == selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                ) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            { selected = session.id; picker = false },
                            Modifier.weight(1f).testTag("generation-log-session-${session.id}"),
                            enabled = !deleting,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    session.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${session.date.take(19)} · ${android.text.format.Formatter.formatFileSize(context, session.bytes)} · ${session.id.take(8)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (session.running) Text(
                                    sessionRunningText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (session.id == selected) Icon(
                                Icons.Outlined.Check,
                                sessionCurrentText,
                                Modifier.padding(start = 8.dp).size(20.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        LogAction(deleteCd, Icons.Outlined.DeleteOutline, !busy && !session.running) {
                            managementError = null
                            deleteTarget = session
                        }
                    }
                }
            }
        }
    }
    if (deleteTarget != null || clearDialog) {
        val target = deleteTarget
        val bodyText = if (target != null) {
            logText(R.string.kiyori_gen_log_delete_body, target.title, target.date.take(19), target.id.take(8))
        } else {
            clearBodyText
        }
        NightmareAlertDialog(
            onDismissRequest = { if (!deleting) { deleteTarget = null; clearDialog = false } },
            title = { Text(if (target != null) deleteTitleText else clearTitleText) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(bodyText)
                    managementError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            dismissButton = {
                TextButton({ deleteTarget = null; clearDialog = false }, enabled = !deleting) { Text(cancelText) }
            },
            confirmButton = {
                Button(
                    {
                        deleting = true
                        scope.launch {
                            try {
                                if (target != null) {
                                    store.delete(target.id)
                                    notify(deletedText)
                                } else {
                                    val clearedCount = store.clearArchived()
                                    notify(localizedContext.getString(R.string.kiyori_gen_log_cleared, clearedCount))
                                }
                                deleteTarget = null
                                clearDialog = false
                                refresh++
                            } catch (error: Exception) {
                                if (error is CancellationException) throw error
                                // 管理动作位于独立窗口，错误必须留在当前弹窗，不能藏到抽屉背后的 Snackbar。
                                managementError = GenerationLogRedactor.redact(error.message ?: deleteFailedText)
                            } finally { deleting = false }
                        }
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(if (deleting) deletingText else if (target != null) deleteText else clearText)
                }
            },
        )
    }
    if (exportDialog) NightmareAlertDialog(
        onDismissRequest = { exportDialog = false },
        title = { Text(exportTitleText) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(exportDescText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // 严格保留导出四项与 export(jsonl, share) 参数顺序：false/false, true/false, false/true, true/true。
                ExportOptionRow(Icons.Outlined.SaveAlt, saveMdTitleText, saveMdSubText) { export(false, false) }
                ExportOptionRow(Icons.Outlined.SaveAlt, saveJsonlTitleText, saveJsonlSubText) { export(true, false) }
                ExportOptionRow(Icons.Outlined.IosShare, shareMdTitleText, shareMdSubText) { export(false, true) }
                ExportOptionRow(Icons.Outlined.IosShare, shareJsonlTitleText, shareJsonlSubText) { export(true, true) }
            }
        },
        confirmButton = { TextButton({ exportDialog = false }) { Text(exportCloseText) } },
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
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        IconButton(onClick, Modifier.size(48.dp), enabled = enabled) { Icon(icon, label, Modifier.size(20.dp)) }
    }
}

@Composable
private fun GenerationLogRow(entry: GenerationLogEntry, onCollapse: () -> Unit, onCopy: () -> Unit) {
    var expanded by rememberSaveable(entry.sequence) { mutableStateOf(false) }
    var overflow by remember(entry.message) { mutableStateOf(false) }
    val preview = if (expanded) entry.message else entry.message.take(1600)
    val foreground = if (entry.error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
    val errorSuffix = logText(R.string.kiyori_gen_log_row_error)
    val warningSuffix = logText(R.string.kiyori_gen_log_row_warning)
    val collapseText = logText(R.string.kiyori_gen_log_row_collapse)
    val expandText = logText(R.string.kiyori_gen_log_row_expand, entry.message.length)
    val copyRowText = logText(R.string.kiyori_gen_log_row_copy)
    Surface(
        color = if (entry.error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(
                    "${entry.time.substringAfter(' ').substringBefore(' ')} · ${entry.source}${if (entry.error) " · $errorSuffix" else if (entry.warning) " · $warningSuffix" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = foreground.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.node.isNotBlank()) Text(
                    entry.node,
                    style = MaterialTheme.typography.labelSmall,
                    color = foreground.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                SelectionContainer {
                    Text(
                        preview,
                        Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = foreground,
                        maxLines = if (expanded) Int.MAX_VALUE else 5,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow || entry.message.length > preview.length },
                    )
                }
                if (overflow || expanded) TextButton(
                    {
                        expanded = !expanded
                        if (!expanded) onCollapse()
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                    Text(if (expanded) collapseText else expandText, style = MaterialTheme.typography.labelMedium)
                }
            }
            LogAction(copyRowText, Icons.Outlined.ContentCopy, onClick = onCopy)
        }
    }
}
