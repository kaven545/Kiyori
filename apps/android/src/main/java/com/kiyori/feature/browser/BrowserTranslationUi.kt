package com.kiyori.feature.browser

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import com.kiyori.runtime.browser.browser.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

@Composable
internal fun BrowserTranslationUi(tools: BrowserPageTools, webView: WebView, documentKey: String) {
    val context = LocalContext.current
    val store = remember(context) { BrowserTranslationConfigStore(context) }
    val client = remember { BrowserTranslationClient() }
    val scope = rememberCoroutineScope()
    val token = remember(documentKey) { UUID.randomUUID().toString() }
    var config by remember { mutableStateOf<BrowserTranslationConfig?>(null) }
    var showSettings by remember { mutableStateOf(true) }
    var configError by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("选择语言与服务后开始翻译") }
    var running by remember { mutableStateOf(false) }
    var translated by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(store) {
        try { config = store.load() }
        catch (_: Exception) { configError = "翻译配置无法解密或读取，请清除后重新配置" }
    }
    fun sameDocument() = tools.documentKey == documentKey && tools.host.isAssignedTo(webView)
    fun restore() {
        job?.cancel(); running = false
        webView.evaluateJavascript(browserTranslationRestoreScript(token), null)
        translated = false; status = "已恢复原文"
    }
    BackHandler(enabled = LocalWebSessionBrowserSystemBackEnabled.current && !showSettings) {
        restore(); tools.selected = null
    }
    DisposableEffect(webView, documentKey) {
        onDispose { job?.cancel(); webView.evaluateJavascript(browserTranslationRestoreScript(token), null) }
    }
    fun translate() {
        val frozen = config ?: return
        job = scope.launch {
            running = true; progress = 0
            try {
                validateTranslationConfig(frozen)
                check(sameDocument()) { "网页已变化，请重新打开翻译" }
                // 同一配置再次运行只提取新增文字；配置变更在保存时先恢复原文。
                val raw = webView.translationEvaluate(browserTranslationCaptureScript(token))
                val capture = JSONObject(raw)
                val array = capture.getJSONArray("texts")
                if (array.length() == 0) {
                    status = "没有新的可翻译文字；表单、代码及跨域框架不参与翻译"
                    return@launch
                }
                val results = mutableListOf<Pair<String, String>>()
                // 按节点分段，不切 UTF-16 代理对；单次请求和总提取都有明确上限。
                val fragments = mutableListOf<Pair<String, String>>()
                for (i in 0 until array.length()) {
                    val node = array.getJSONObject(i)
                    var remaining = node.getString("text")
                    while (remaining.isNotEmpty()) {
                        var end = minOf(1200, remaining.length)
                        if (end < remaining.length && remaining[end - 1].isHighSurrogate()) end--
                        fragments += node.getString("id") to remaining.take(end)
                        remaining = remaining.drop(end)
                    }
                }
                var index = 0
                while (index < fragments.size) {
                    check(sameDocument()) { "网页已变化，翻译已停止" }
                    val batch = mutableListOf<Pair<String, String>>()
                    var size = 0
                    while (index < fragments.size && batch.size < 20 && size + fragments[index].second.length <= 1600) {
                        val item = fragments[index++]; batch += item; size += item.second.length
                    }
                    val values = client.translate(frozen, batch.map { it.second })
                    check(results.sumOf { it.second.length } + values.sumOf { it.length } <= 240000) { "本批译文超过大小限制" }
                    results += batch.map { it.first }.zip(values)
                    progress = index * 100 / fragments.size
                    status = "翻译中 · $progress%"
                    if (frozen.provider == BrowserTranslationProvider.BAIDU && index < fragments.size) delay(1100)
                }
                check(sameDocument()) { "网页已变化，结果未应用" }
                val joined = results.groupBy({ it.first }, { it.second }).map { it.key to it.value.joinToString("") }
                val applied = webView.translationEvaluate(browserTranslationApplyScript(token, joined)).toIntOrNull() ?: -1
                check(applied >= 0) { "网页文档已更新，结果未应用" }
                translated = translated || applied > 0
                status = "已翻译 $applied 段" + if (capture.optBoolean("more")) " · 本页较长，仅处理本批内容" else ""
                if (capture.optInt("skipped") > 0) status += " · 已跳过超长文本"
                if (applied < array.length()) status += " · 页面更新部分未覆盖"
            } catch (cancelled: CancellationException) {
                webView.evaluateJavascript(browserTranslationDiscardPendingScript(token), null)
                status = "已取消，本批原文保留"
                throw cancelled
            } catch (error: Exception) {
                // 不显示/记录原始响应、正文、URL 或异常消息，避免供应商回显凭据。
                status = when (error) {
                    is BrowserTranslationException -> error.message ?: "翻译服务失败"
                    is IllegalArgumentException -> "配置或响应格式有误，请检查服务、语言和接口设置"
                    else -> "翻译失败，原文保留；请检查网络、服务额度或响应格式"
                }
                webView.evaluateJavascript(browserTranslationDiscardPendingScript(token), null)
            } finally { running = false }
        }
    }
    if (showSettings) BrowserTranslationSettingsSheet(
        config = config, loadError = configError, busy = running || saving,
        onSave = { candidate ->
            scope.launch {
                saving = true
                try {
                    validateTranslationConfig(candidate); store.save(candidate)
                    if (candidate != config && translated) restore()
                    config = candidate; configError = null; showSettings = false
                } catch (_: Exception) { configError = "保存失败，请检查接口、语言、必填项或设备安全存储" }
                finally { saving = false }
            }
        },
        onClear = { scope.launch {
            try {
                store.clear()
                // 清除后当前服务也会改变，先恢复旧译文，避免后续翻译混用两份配置。
                if (translated) restore()
                config = BrowserTranslationConfig(); configError = null
            }
            catch (_: Exception) { configError = "清除配置失败" }
        } },
        onDismiss = { showSettings = false },
    )
    if (!showSettings) Popup(alignment = Alignment.BottomCenter) {
        Surface(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 76.dp), shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp, shadowElevation = 6.dp) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    val active = config
                    TextButton(onClick = { showSettings = true }, enabled = !running) {
                        Text("${browserTranslationLanguages[active?.source] ?: "自动"} → ${browserTranslationLanguages[active?.target] ?: "中文简体"}")
                    }
                    if (running) TextButton(onClick = { job?.cancel() }) { Text("取消") }
                    else {
                        TextButton(onClick = { confirm = true }, enabled = active != null && configError == null && !saving) { Text(if (translated) "翻译新增内容" else "翻译网页") }
                        if (translated) TextButton(onClick = { restore() }) { Text("恢复原文") }
                    }
                    IconButton(onClick = { showSettings = true }, enabled = !running) { Icon(Icons.Outlined.Settings, "翻译设置") }
                    IconButton(onClick = { restore(); tools.selected = null }) { Icon(Icons.Outlined.Close, "关闭翻译并恢复原文") }
                }
                Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (running) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("翻译当前网页") }, text = {
        Text("将本次提取的网页可见文字发送至 ${config?.provider?.label}（${config?.endpoint?.let { android.net.Uri.parse(it).host }.orEmpty()}）。不发送 Cookie、表单或密码。最多 800 段 / 60000 字符；服务可能按字符或 Token 收费，请先核对额度。不会自动重试。")
    }, confirmButton = { TextButton(onClick = { confirm = false; translate() }) { Text("开始翻译") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })
}
