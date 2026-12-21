package com.kiyori.feature.browser

import android.os.SystemClock
import android.webkit.WebView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.browser.browser.BrowserConsoleEntry
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private data class ConsoleRun(val id: Int, val source: String, val mode: BrowserConsoleMode,
    val text: String, val type: String, val error: Boolean, val elapsed: Long)

private suspend fun WebView.consoleEvaluate(script: String): String = suspendCancellableCoroutine { continuation ->
    evaluateJavascript(script) { raw -> if (continuation.isActive) continuation.resume(raw ?: "null") }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserConsoleSheet(tools: BrowserPageTools, webView: WebView, documentKey: String,
    consoleEntries: List<BrowserConsoleEntry>, onDismiss: () -> Unit,
) {
    KiyoriBrowserTheme {
        KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { dismiss ->
            BrowserConsoleContent(tools, webView, documentKey, consoleEntries, onDismiss = dismiss)
        }
    }
}

/** 内容与公共模态宿主分开；两者分别持有面板状态与窗口/手势生命周期。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BrowserConsoleContent(tools: BrowserPageTools, webView: WebView, documentKey: String,
    consoleEntries: List<BrowserConsoleEntry>, onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    val reducedMotion = rememberKiyoriReducedMotion()
    var source by remember { mutableStateOf("") }
    var oversizedInput by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(BrowserConsoleMode.EXPRESSION) }
    var tab by remember { mutableIntStateOf(0) }
    var runs by remember { mutableStateOf(emptyList<ConsoleRun>()) }
    var history by remember { mutableStateOf(emptyList<Pair<BrowserConsoleMode, String>>()) }
    var serial by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var showExamples by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var level by remember { mutableStateOf("全部") }
    var hiddenLogIds by remember { mutableStateOf(emptySet<String>()) }
    var followLogs by remember { mutableStateOf(true) }
    val runListState = rememberLazyListState()
    val logListState = rememberLazyListState()
    val logs = consoleEntries.filter { it.id !in hiddenLogIds }
    val filteredLogs = logs.filter { entry ->
        (level == "全部" || when (level) { "错误" -> entry.level == "error"; "警告" -> entry.level in listOf("warning", "warn"); else -> entry.level !in listOf("error", "warning", "warn") }) &&
            (query.isBlank() || entry.message.contains(query, true) || entry.sourceId.orEmpty().contains(query, true))
    }
    // 隐藏集合只保存仍在唯一日志缓冲中的 ID；清空面板不会改写 AI/诊断原始证据。
    LaunchedEffect(consoleEntries) { hiddenLogIds = hiddenLogIds.intersect(consoleEntries.map { it.id }.toSet()) }
    fun currentPage() = tools.host.isAssignedTo(webView) && tools.documentKey == documentKey && tools.selected == BrowserPageTool.CONSOLE
    fun run() {
        if (busy || oversizedInput || source.isBlank() || !currentPage()) return
        val input = source
        val inputMode = mode
        val id = ++serial
        val key = "__kiyoriConsole_" + UUID.randomUUID().toString().replace("-", "")
        val start = SystemClock.elapsedRealtime()
        busy = true
        history = (listOf(inputMode to input) + history.filter { it != (inputMode to input) }).take(20)
        job = scope.launch {
            var result = ConsoleRun(id, input, inputMode, "", "undefined", false, 0)
            try {
                val completed = withTimeoutOrNull(10_000) {
                    check(currentPage()) { "网页已变化，请重新打开控制台" }
                    val accepted = webView.consoleEvaluate(browserConsoleStartScript(key, input, inputMode))
                    check(accepted == "true") { "代码未能编译或网页拒绝执行；请检查语法并查看日志" }
                    while (currentPage()) {
                        val item = JSONObject(webView.consoleEvaluate(browserConsolePollScript(key)))
                        when (item.optString("status")) {
                            "done" -> return@withTimeoutOrNull item
                            "pending" -> delay(100)
                            else -> error("网页执行上下文已失效")
                        }
                    }
                    error("网页已变化，请重新打开控制台")
                }
                result = if (completed == null) result.copy(text = "等待结果超过 10 秒；页面中的代码可能仍在运行。", type = "超时", error = true)
                    else result.copy(text = completed.getString("text").take(BROWSER_CONSOLE_TEXT_LIMIT + 32), type = completed.getString("type"), error = !completed.getBoolean("ok"))
            } catch (cancelled: CancellationException) {
                if (currentPage()) {
                    result = result.copy(text = "已结束等待；页面中的代码可能仍在运行。", type = "已结束等待", error = true)
                    runs = (runs + result.copy(elapsed = SystemClock.elapsedRealtime() - start)).takeLast(100)
                }
                throw cancelled
            } catch (error: Exception) {
                com.kiyori.platform.logging.KiyoriLogger.w("BrowserConsole", "Page evaluation failed: ${error.javaClass.simpleName}")
                result = result.copy(text = error.message ?: "网页执行失败", type = "执行失败", error = true)
            } finally {
                // 释放只撤销结果槽，不宣称取消任意网页副作用；晚到 Promise 不得重新写回。
                try { webView.evaluateJavascript(browserConsoleReleaseScript(key), null) }
                catch (error: Exception) {
                    // 关闭窗口可能已销毁原 WebView；清理失败不能覆盖取消或使宿主崩溃。
                    com.kiyori.platform.logging.KiyoriLogger.w("BrowserConsole", "Result slot release failed: ${error.javaClass.simpleName}")
                }
                busy = false
            }
            if (currentPage()) runs = (runs + result.copy(elapsed = SystemClock.elapsedRealtime() - start)).takeLast(100)
        }
    }
    fun copyOutput() {
        val parts = if (tab == 0) runs.asSequence().map { "> ${it.source}\n${it.type} · ${it.elapsed} ms\n${it.text}" }
            else filteredLogs.asSequence().map { "[${it.level}] ${it.message}\n${it.sourceId.orEmpty()}:${it.lineNumber ?: 0}" }
        val (text, truncated) = browserConsoleClipboardText(parts)
        scope.launch {
            try {
                clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText("控制台", text)))
                snackbarFeedback.show(if (truncated) "内容较长，已复制前 100000 字符" else "已复制当前输出")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                com.kiyori.platform.logging.KiyoriLogger.w("BrowserConsole", "Clipboard failed: ${error.javaClass.simpleName}")
                snackbarFeedback.show("复制失败，请选择较少的输出后重试")
            }
        }
    }
    fun copyText(label: String, text: String) {
        scope.launch {
            try {
                clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(android.content.ClipData.newPlainText(label, text)))
                snackbarFeedback.show("已复制")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                com.kiyori.platform.logging.KiyoriLogger.w("BrowserConsole", "Clipboard failed: ${error.javaClass.simpleName}")
                snackbarFeedback.show("复制失败")
            }
        }
    }
    val errorLogCount = logs.count { it.level == "error" }
    val warnLogCount = logs.count { it.level in listOf("warning", "warn") }
    val infoLogCount = logs.size - errorLogCount - warnLogCount
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 420.dp * LocalDensity.current.fontScale
        Column(Modifier.fillMaxSize()) {
            WebSessionDrawerHeader("控制台", Icons.Outlined.Terminal, WebSessionBrowserMenuTone.TOOLBOX,
                keepActionsWithTitle = true,
                actions = {
                    WebSessionHeaderOutlinedActionButton("复制", enabled = if (tab == 0) runs.isNotEmpty() else filteredLogs.isNotEmpty(), onClick = ::copyOutput)
                    Spacer(Modifier.width(6.dp))
                    WebSessionHeaderOutlinedActionButton("清空", tone = KiyoriSemanticTone.RED,
                        enabled = !busy && if (tab == 0) runs.isNotEmpty() else logs.isNotEmpty(),
                        onClick = { if (tab == 0) runs = emptyList() else hiddenLogIds = consoleEntries.map { it.id }.toSet() })
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭控制台") }
                })
            if (!compact && tools.url.isNotBlank()) Text(tools.url, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SecondaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (runs.isEmpty()) "执行" else "执行 (${runs.size})", Modifier.padding(vertical = 8.dp), maxLines = 1, style = MaterialTheme.typography.labelLarge)
                }
                Tab(selected = tab == 1, onClick = { tab = 1 }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                        Text(if (logs.isEmpty()) "日志" else "日志 (${logs.size})", maxLines = 1, style = MaterialTheme.typography.labelLarge)
                        if (errorLogCount > 0) {
                            val errColors = KiyoriSemanticTone.RED.resolveColors()
                            Text("$errorLogCount", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = errColors.content,
                                modifier = Modifier.background(errColors.container, KiyoriUiShapes.small).padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                }
            }
            if (tab == 0) {
                LaunchedEffect(runs.lastOrNull()?.id, busy) {
                    if (runs.isNotEmpty()) runListState.scrollToItem(runs.lastIndex)
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = runListState, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (runs.isEmpty()) item {
                        if (compact) Text("输入 JavaScript 后点击运行", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else WebSessionEmptyState(Icons.Outlined.Terminal, "JavaScript 控制台", WebSessionBrowserMenuTone.TOOLBOX,
                            message = "在当前页面执行表达式或脚本，支持 await。")
                    }
                    items(runs, key = { it.id }) { record ->
                        Surface(
                            color = if (record.error) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = if (record.error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                            shape = KiyoriUiShapes.control,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("#${record.id}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(record.type, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium,
                                        color = if (record.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                    Text("${record.elapsed}ms", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.weight(1f))
                                    IconButton(onClick = { copyText("控制台结果", record.text) }, modifier = Modifier.size(48.dp)) {
                                        Icon(Icons.Outlined.ContentCopy, "复制结果", Modifier.size(16.dp))
                                    }
                                    TextButton(onClick = { source = record.source; mode = record.mode; oversizedInput = false }, enabled = !busy,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                                        Text("复用", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                SelectionContainer {
                                    Text("> ${record.source}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                                SelectionContainer {
                                    Text(record.text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                AnimatedVisibility(
                    visible = busy,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = com.kiyori.design.theme.KiyoriSemanticTone.BLUE.resolveColors().icon,
                    )
                }
                HorizontalDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BrowserConsoleMode.entries.forEach { item ->
                            FilterChip(selected = mode == item, onClick = { mode = item }, label = { Text(item.label) }, enabled = !busy, shape = KiyoriUiShapes.control)
                        }
                        Box {
                            AssistChip(onClick = { showExamples = true }, enabled = !busy, label = { Text("快捷片段") }, shape = KiyoriUiShapes.control)
                            DropdownMenu(showExamples, onDismissRequest = { showExamples = false }) {
                                listOf(
                                    Triple("页面信息", BrowserConsoleMode.EXPRESSION, "({title: document.title, url: location.href, readyState: document.readyState, charset: document.characterSet})"),
                                    Triple("Cookie", BrowserConsoleMode.EXPRESSION, "document.cookie"),
                                    Triple("LocalStorage", BrowserConsoleMode.EXPRESSION, "Object.fromEntries(Object.entries(localStorage))"),
                                    Triple("所有链接", BrowserConsoleMode.EXPRESSION, "Array.from(document.querySelectorAll('a[href]')).slice(0, 30).map(a => ({text: a.textContent.trim().slice(0, 40), href: a.href}))"),
                                    Triple("所有图片", BrowserConsoleMode.EXPRESSION, "Array.from(document.images).slice(0, 30).map(img => img.currentSrc || img.src)"),
                                    Triple("性能指标", BrowserConsoleMode.EXPRESSION, "performance.getEntriesByType('navigation')[0]?.toJSON?.() ?? performance.timing"),
                                    Triple("多行脚本", BrowserConsoleMode.SCRIPT, "const links = document.querySelectorAll('a');\nconsole.log('链接数量', links.length);\nreturn Array.from(links).slice(0, 5).map(a => a.href);"),
                                ).forEach { (label, snippetMode, code) ->
                                    DropdownMenuItem(text = { Text(label) }, onClick = { source = code; oversizedInput = false; mode = snippetMode; showExamples = false })
                                }
                            }
                        }
                        Box {
                            AssistChip(onClick = { showHistory = true }, enabled = history.isNotEmpty() && !busy,
                                leadingIcon = { Icon(Icons.Outlined.History, null, Modifier.size(16.dp)) },
                                label = { Text("历史") }, shape = KiyoriUiShapes.control)
                            DropdownMenu(showHistory, onDismissRequest = { showHistory = false }) {
                                history.forEach { (savedMode, code) ->
                                    DropdownMenuItem(text = { Text("${savedMode.label} · $code", maxLines = 2, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace) },
                                        onClick = { source = code; oversizedInput = false; mode = savedMode; showHistory = false })
                                }
                            }
                        }
                    }
                    KiyoriOutlinedTextField(
                        value = source,
                        onValueChange = { oversizedInput = it.length > BROWSER_CONSOLE_SOURCE_LIMIT; if (!oversizedInput) source = it },
                        modifier = Modifier.fillMaxWidth().heightIn(max = if (compact) 84.dp else 118.dp).onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && (event.isCtrlPressed || event.isMetaPressed)) { run(); true } else false
                        },
                        enabled = !busy, minLines = 1, maxLines = if (compact) 2 else 4,
                        placeholder = { Text(if (mode == BrowserConsoleMode.EXPRESSION) "输入表达式，如 document.title" else "输入脚本，用 return 返回结果") },
                        isError = oversizedInput,
                        supportingText = if (oversizedInput) { { Text("超出 32000 字符上限") } } else null,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (source.isEmpty()) "支持 await · Ctrl+Enter 运行" else "${source.length} 字符",
                            Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (source.isNotEmpty() && !busy) TextButton(onClick = { source = ""; oversizedInput = false }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("清空输入") }
                        if (busy) OutlinedButton(onClick = { job?.cancel() }, shape = KiyoriUiShapes.control) { Text("停止等待") }
                        else Button(onClick = ::run, enabled = !oversizedInput && source.isNotBlank() && currentPage(), shape = KiyoriUiShapes.control) {
                            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("运行")
                        }
                    }
                }
            } else {
                WebSessionSearchField(query, { query = it }, { query = "" }, "筛选日志或来源", WebSessionBrowserMenuTone.TOOLBOX,
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(
                        "全部" to "全部 (${logs.size})",
                        "错误" to "错误 ($errorLogCount)",
                        "警告" to "警告 ($warnLogCount)",
                        "消息" to "消息 ($infoLogCount)",
                    ).forEach { (key, label) -> WebSessionFilterChip(label, level == key, WebSessionBrowserMenuTone.TOOLBOX, { level = key }) }
                    FilterChip(followLogs, onClick = { followLogs = !followLogs },
                        leadingIcon = { Icon(Icons.Outlined.VerticalAlignBottom, null, Modifier.size(15.dp)) },
                        label = { Text("跟随") }, shape = KiyoriUiShapes.control)
                }
                LaunchedEffect(filteredLogs.lastOrNull()?.id, followLogs, query, level) {
                    if (followLogs && filteredLogs.isNotEmpty()) logListState.scrollToItem(filteredLogs.lastIndex)
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = logListState, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (filteredLogs.isEmpty()) item {
                        if (compact) {
                            Text(if (logs.isEmpty()) "暂无控制台日志" else "无匹配日志",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp))
                        } else {
                            KiyoriStateMessage(
                                title = if (logs.isEmpty()) "暂无控制台日志" else "无匹配日志",
                                icon = Icons.Outlined.Terminal,
                            )
                        }
                    }
                    items(filteredLogs, key = { it.id }) { entry ->
                        val levelColors = when (entry.level) {
                            "error" -> KiyoriSemanticTone.RED
                            "warning", "warn" -> KiyoriSemanticTone.ORANGE
                            else -> KiyoriSemanticTone.BLUE
                        }.resolveColors()
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = KiyoriUiShapes.small) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(entry.level.uppercase(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = levelColors.content,
                                        modifier = Modifier.background(levelColors.container, KiyoriUiShapes.extraSmall).padding(horizontal = 5.dp, vertical = 1.dp))
                                    Text(java.text.DateFormat.getTimeInstance().format(java.util.Date(entry.timestamp)),
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { copyText("控制台日志", entry.message) }, modifier = Modifier.size(48.dp)) {
                                        Icon(Icons.Outlined.ContentCopy, "复制日志", Modifier.size(16.dp))
                                    }
                                }
                                SelectionContainer { Text(entry.message, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                                if (!entry.sourceId.isNullOrBlank()) Text("${entry.sourceId}:${entry.lineNumber ?: 0}",
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarFeedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

/** Android 剪贴板经 Binder 提交；限制聚合文本，避免大量日志引发 TransactionTooLargeException。 */
internal fun browserConsoleClipboardText(parts: Sequence<String>): Pair<String, Boolean> {
    val limit = 100_000
    val output = StringBuilder()
    var truncated = false
    for (part in parts) {
        val separator = if (output.isEmpty()) "" else "\n\n"
        val remaining = limit - output.length
        if (separator.length + part.length > remaining) {
            output.append((separator + part).take(remaining))
            truncated = true
            break
        }
        output.append(separator).append(part)
    }
    if (truncated) output.append("\n… 复制内容已截断")
    return output.toString() to truncated
}
