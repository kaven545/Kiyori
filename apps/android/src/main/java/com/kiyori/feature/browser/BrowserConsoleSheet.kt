package com.kiyori.feature.browser

import android.os.SystemClock
import android.webkit.WebView
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.browser.browser.BrowserConsoleEntry
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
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
    val context = LocalContext.current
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
                android.widget.Toast.makeText(context, if (truncated) "内容较长，已复制前 100000 字符" else "已复制当前输出", android.widget.Toast.LENGTH_SHORT).show()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                com.kiyori.platform.logging.KiyoriLogger.w("BrowserConsole", "Clipboard failed: ${error.javaClass.simpleName}")
                android.widget.Toast.makeText(context, "复制失败，请选择较少的输出后重试", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 420.dp * LocalDensity.current.fontScale
        Column(Modifier.fillMaxSize()) {
            WebSessionDrawerHeader("控制台", Icons.Outlined.Code, WebSessionBrowserMenuTone.TOOLBOX,
                keepActionsWithTitle = true,
                actions = {
                    WebSessionHeaderOutlinedActionButton("复制", enabled = if (tab == 0) runs.isNotEmpty() else filteredLogs.isNotEmpty(), onClick = ::copyOutput)
                    Spacer(Modifier.width(6.dp))
                    WebSessionHeaderOutlinedActionButton("清空", tone = KiyoriSemanticTone.RED,
                        enabled = !busy && if (tab == 0) runs.isNotEmpty() else logs.isNotEmpty(),
                        onClick = { if (tab == 0) runs = emptyList() else hiddenLogIds = consoleEntries.map { it.id }.toSet() })
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭控制台") }
                })
            if (!compact) Text(tools.url, Modifier.fillMaxWidth().padding(horizontal = 20.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SecondaryTabRow(selectedTabIndex = tab) {
                listOf("执行", "日志").forEachIndexed { index, title ->
                    Tab(selected = tab == index, onClick = { tab = index }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(title, Modifier.padding(horizontal = 4.dp, vertical = 12.dp), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            if (tab == 0) {
                // 使用稳定记录 ID；满 100 条后列表长度不变，仍须把新结果带入视口。
                LaunchedEffect(runs.lastOrNull()?.id, busy) {
                    if (runs.isNotEmpty()) runListState.scrollToItem(if (busy) runs.size else runs.lastIndex)
                }
                LazyColumn(Modifier.weight(if (compact) 0.65f else 1f).fillMaxWidth(), state = runListState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (runs.isEmpty()) item {
                        if (compact) Text("运行后在这里查看结果", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else WebSessionEmptyState(Icons.Outlined.Code, "在当前网页中运行 JavaScript", WebSessionBrowserMenuTone.TOOLBOX,
                            message = "输入表达式或脚本后点击运行。示例与历史只填入代码，不会自动执行。")
                    }
                    items(runs, key = { it.id }) { record ->
                        Surface(color = if (record.error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            contentColor = if (record.error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                            shape = KiyoriUiShapes.card) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("#${record.id} · ${record.mode.label} · ${record.elapsed} ms", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                                    TextButton(onClick = { source = record.source; mode = record.mode; oversizedInput = false }, enabled = !busy) { Text("复用") }
                                }
                                SelectionContainer { Text(record.source, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 5, overflow = TextOverflow.Ellipsis) }
                                Text(record.type, style = MaterialTheme.typography.labelSmall, color = if (record.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                                SelectionContainer { Text(record.text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    }
                    if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("正在等待网页结果…", style = MaterialTheme.typography.bodySmall) }
                }
                HorizontalDivider()
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BrowserConsoleMode.entries.forEach { item -> FilterChip(selected = mode == item, onClick = { mode = item }, label = { Text(item.label) }, enabled = !busy, shape = KiyoriUiShapes.control) }
                        Box {
                            TextButton(onClick = { showExamples = true }, enabled = !busy) { Text("示例") }
                            DropdownMenu(showExamples, onDismissRequest = { showExamples = false }) {
                                listOf("网页标题" to "document.title", "链接数量" to "document.querySelectorAll('a').length", "等待异步结果" to "await Promise.resolve({title: document.title, url: location.href})").forEach { (label, code) ->
                                    DropdownMenuItem(text = { Text(label) }, onClick = { source = code; oversizedInput = false; mode = BrowserConsoleMode.EXPRESSION; showExamples = false })
                                }
                                DropdownMenuItem(text = { Text("多行脚本") }, onClick = { source = "const links = document.querySelectorAll('a');\nconsole.log('链接数量', links.length);\nreturn Array.from(links).slice(0, 5).map(a => a.href);"; oversizedInput = false; mode = BrowserConsoleMode.SCRIPT; showExamples = false })
                            }
                        }
                        Box {
                            TextButton(onClick = { showHistory = true }, enabled = history.isNotEmpty() && !busy) { Text("历史") }
                            DropdownMenu(showHistory, onDismissRequest = { showHistory = false }) {
                                history.forEach { (savedMode, code) -> DropdownMenuItem(text = { Text("${savedMode.label} · $code", maxLines = 2, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace) }, onClick = { source = code; oversizedInput = false; mode = savedMode; showHistory = false }) }
                            }
                        }
                    }
                    KiyoriOutlinedTextField(value = source, onValueChange = { oversizedInput = it.length > BROWSER_CONSOLE_SOURCE_LIMIT; if (!oversizedInput) source = it },
                        modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp).onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && (event.isCtrlPressed || event.isMetaPressed)) { run(); true } else false
                        }, enabled = !busy, minLines = if (compact) 1 else 2, maxLines = 5,
                        label = { Text("JavaScript") }, placeholder = { Text(if (mode == BrowserConsoleMode.EXPRESSION) "document.title" else "console.log('Hello');\nreturn document.title;") },
                        isError = oversizedInput, supportingText = if (oversizedInput) { { Text("输入超过 32000 字符，已保留原内容") } } else null,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii))
                    if (!compact) Text(if (mode == BrowserConsoleMode.EXPRESSION) "表达式自动显示结果，支持 await。" else "脚本用 return 返回结果；局部变量仅本次运行有效。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (compact) "${source.length} 字符" else "${source.length} / $BROWSER_CONSOLE_SOURCE_LIMIT · Ctrl+Enter",
                            Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
                        if (busy) OutlinedButton(onClick = { job?.cancel() }) { Text("结束等待") }
                        else Button(onClick = ::run, enabled = !oversizedInput && source.isNotBlank() && currentPage(), shape = KiyoriUiShapes.control) {
                            Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("运行")
                        }
                    }
            } else {
                WebSessionSearchField(query, { query = it }, { query = "" }, "筛选日志或来源", WebSessionBrowserMenuTone.TOOLBOX,
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("全部", "错误", "警告", "消息").forEach { item -> WebSessionFilterChip(item, level == item, WebSessionBrowserMenuTone.TOOLBOX, { level = item }) }
                    FilterChip(followLogs, onClick = { followLogs = !followLogs }, label = { Text("跟随最新") }, shape = KiyoriUiShapes.control)
                }
                LaunchedEffect(filteredLogs.lastOrNull()?.id, followLogs, query, level) {
                    if (followLogs && filteredLogs.isNotEmpty()) logListState.scrollToItem(filteredLogs.lastIndex)
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = logListState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (filteredLogs.isEmpty()) item { Text(if (logs.isEmpty()) "当前页面暂无日志。运行 console.log() 后可在这里查看。" else "没有符合筛选条件的日志。", style = MaterialTheme.typography.bodyMedium) }
                    items(filteredLogs, key = { it.id }) { entry ->
                        Column {
                            Text("${entry.level.uppercase()} · ${java.text.DateFormat.getTimeInstance().format(java.util.Date(entry.timestamp))}", style = MaterialTheme.typography.labelSmall, color = when (entry.level) { "error" -> MaterialTheme.colorScheme.error; "warning", "warn" -> MaterialTheme.colorScheme.tertiary; else -> MaterialTheme.colorScheme.primary })
                            SelectionContainer { Text(entry.message, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium) }
                            if (!entry.sourceId.isNullOrBlank()) Text("${entry.sourceId}:${entry.lineNumber ?: 0}", style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            HorizontalDivider(Modifier.padding(top = 8.dp))
                        }
                    }
                }
                if (!compact) Text("当前文档 ${logs.size}/${com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools.MAX_EVENT_LOG_ENTRIES} 条 · 清空仅影响本面板", Modifier.padding(16.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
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
