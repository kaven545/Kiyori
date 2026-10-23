package com.kiyori.feature.browser

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.kiyori.runtime.browser.browser.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

internal enum class BrowserTranslationLanguageMenu { SOURCE, TARGET }

internal fun browserTranslationBarLanguage(code: String): String = when (code) {
    "auto" -> "自动"; "zh-Hans" -> "中文"; "zh-Hant" -> "繁中"; "en" -> "英文"
    else -> browserTranslationLanguages.getValue(code)
}

@Composable
internal fun BrowserTranslationUi(tools: BrowserPageTools, webView: WebView, documentKey: String) {
    val context = LocalContext.current
    val store = remember(context) { BrowserTranslationConfigStore(context) }
    val client = remember { BrowserTranslationClient() }
    val scope = rememberCoroutineScope()
    val token = remember(documentKey) { UUID.randomUUID().toString() }
    var config by remember { mutableStateOf<BrowserTranslationConfig?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var configError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var enabled by remember { mutableStateOf(true) }
    var translated by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var startAfterSettings by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var progress by remember { mutableFloatStateOf(0f) }
    var menu by remember { mutableStateOf<BrowserTranslationLanguageMenu?>(null) }
    fun sameDocument() = tools.documentKey == documentKey && tools.host.isAssignedTo(webView)
    LaunchedEffect(store) {
        try { config = store.loadSaved() }
        catch (_: Exception) { configError = "翻译配置无法解密，请在设置中清除后重新配置" }
        finally { loaded = true }
    }
    // LaunchedEffect 串行取消并等待旧任务，再启动新语言/配置；旧回调不能覆盖新一次状态。
    LaunchedEffect(config, loaded, enabled, revision, documentKey) {
        running = false; translated = false; error = null; progress = 0f
        webView.evaluateJavascript(browserTranslationRestoreScript(token), null)
        val frozen = config
        if (!loaded || frozen == null || !enabled) return@LaunchedEffect
        try {
            validateTranslationConfig(frozen)
            if (!sameDocument()) throw BrowserTranslationException("网页已变化，请重新打开翻译")
            running = true
            val capture = JSONObject(webView.translationEvaluate(browserTranslationCaptureScript(token)))
            val array = capture.getJSONArray("texts")
            val nodes = List(array.length()) { index -> array.getJSONObject(index).let { it.getString("id") to it.getString("text") } }
            if (nodes.isEmpty()) { error = "此页没有可翻译正文"; return@LaunchedEffect }
            runBrowserTranslationBatches(nodes,
                translate = { texts ->
                    if (!sameDocument()) throw BrowserTranslationException("网页已变化，翻译已停止")
                    client.translate(frozen, texts)
                },
                apply = { values ->
                    if (!sameDocument()) throw BrowserTranslationException("网页已变化，结果未应用")
                    val applied = webView.translationEvaluate(browserTranslationApplyScript(token, values, discardUnapplied = false)).toIntOrNull() ?: -1
                    if (applied < 0) throw BrowserTranslationException("网页文档已更新，结果未应用")
                    translated = translated || applied > 0
                },
                progress = { done, total -> progress = done.toFloat() / total },
                betweenBatches = { if (frozen.provider == BrowserTranslationProvider.BAIDU) delay(1100) },
            )
            if (capture.optBoolean("more") || capture.optInt("skipped") > 0) error = "已处理本次可翻译范围，超长内容未发送"
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            error = when (failure) {
                is BrowserTranslationException -> failure.message
                is IllegalArgumentException -> "翻译配置无效，请点击设置检查语言和接口"
                else -> "网页正文读取或应用失败（DOCUMENT），请重新打开翻译"
            }
        } finally {
            webView.evaluateJavascript(browserTranslationDiscardPendingScript(token), null)
            running = false
        }
    }
    BackHandler(enabled = LocalWebSessionBrowserSystemBackEnabled.current && !showSettings) {
        if (menu != null) menu = null else tools.selected = null
    }
    DisposableEffect(webView, documentKey) {
        onDispose { webView.evaluateJavascript(browserTranslationRestoreScript(token), null) }
    }
    fun selectLanguage(source: Boolean, code: String) {
        val old = config ?: return
        val candidate = if (source) old.copy(source = code) else old.copy(target = code)
        menu = null; enabled = false; saving = true
        scope.launch {
            try {
                validateTranslationConfig(candidate); store.save(candidate)
                config = candidate; configError = null
                if (!showSettings) { enabled = true; revision++ }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { configError = "语言设置保存失败，请在设置中检查配置" }
            finally { saving = false }
        }
    }
    if (showSettings) BrowserTranslationSettingsSheet(
        config = config, loadError = configError, busy = saving,
        onSave = { candidate ->
            try {
                validateTranslationConfig(candidate); store.save(candidate)
                config = candidate; configError = null; startAfterSettings = true
                true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { configError = "保存失败，请检查接口、语言、必填项或设备安全存储"; false }
        },
        onClear = {
            try { store.clear(); config = null; configError = null; enabled = false; startAfterSettings = false; true }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { configError = "清除配置失败"; false }
        },
        onDismiss = {
            showSettings = false
            if (startAfterSettings) { startAfterSettings = false; enabled = true; revision++ }
        },
    )
    if (!showSettings) BrowserTranslationBar(
        config = config, menu = menu, running = running, progress = progress,
        canRestore = translated || running, canChoose = config != null && loaded && !saving && configError == null,
        message = configError ?: error ?: if (loaded && config == null) "尚未配置翻译服务，请点击设置" else null,
        onMenu = { menu = if (menu == it) null else it }, onSelect = ::selectLanguage,
        onRestore = { enabled = false; menu = null },
        onSettings = { enabled = false; menu = null; showSettings = true },
        onClose = { tools.selected = null }, onDismissMenu = { menu = null },
    )
}

@Composable
private fun BrowserTranslationBar(
    config: BrowserTranslationConfig?, menu: BrowserTranslationLanguageMenu?, running: Boolean, progress: Float,
    canRestore: Boolean, canChoose: Boolean, message: String?,
    onMenu: (BrowserTranslationLanguageMenu) -> Unit, onSelect: (Boolean, String) -> Unit,
    onRestore: () -> Unit, onSettings: () -> Unit, onClose: () -> Unit, onDismissMenu: () -> Unit,
) {
    val density = LocalDensity.current
    val menuMaxHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.45f).coerceAtMost(360.dp)
    var sourceX by remember { mutableFloatStateOf(0f) }
    var targetX by remember { mutableFloatStateOf(0f) }
    Popup(alignment = Alignment.BottomCenter, onDismissRequest = onDismissMenu,
        properties = PopupProperties(focusable = menu != null, dismissOnBackPress = true, dismissOnClickOutside = menu != null)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 76.dp)) {
            if (menu != null) BoxWithConstraints(Modifier.fillMaxWidth()) {
                val width = minOf(220.dp, maxWidth)
                val left = with(density) { (if (menu == BrowserTranslationLanguageMenu.SOURCE) sourceX else targetX).toDp() }
                    .coerceIn(0.dp, (maxWidth - width).coerceAtLeast(0.dp))
                Surface(Modifier.offset(x = left).width(width).heightIn(max = menuMaxHeight),
                    shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp, shadowElevation = 8.dp) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        val source = menu == BrowserTranslationLanguageMenu.SOURCE
                        val selected = if (source) config?.source else config?.target
                        browserTranslationLanguages.filterKeys { if (source) it != config?.target else it != "auto" && it != config?.source }.forEach { (code, title) ->
                            Row(Modifier.fillMaxWidth().clickable { onSelect(source, code) }.padding(horizontal = 20.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (code == "auto") "自动" else title, Modifier.weight(1f), color = if (selected == code) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                if (selected == code) Icon(Icons.Outlined.Check, "已选择", tint = MaterialTheme.colorScheme.primary)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                        }
                    }
                }
            }
            if (menu != null) Spacer(Modifier.height(8.dp))
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), tonalElevation = 6.dp, shadowElevation = 8.dp) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        LanguageAnchor(config?.source ?: "auto", menu == BrowserTranslationLanguageMenu.SOURCE, "源语言", canChoose,
                            Modifier.weight(1f).onGloballyPositioned { sourceX = it.positionInParent().x }, { onMenu(BrowserTranslationLanguageMenu.SOURCE) })
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, "翻译为", Modifier.size(20.dp))
                        LanguageAnchor(config?.target ?: "zh-Hans", menu == BrowserTranslationLanguageMenu.TARGET, "目标语言", canChoose,
                            Modifier.weight(1f).onGloballyPositioned { targetX = it.positionInParent().x }, { onMenu(BrowserTranslationLanguageMenu.TARGET) })
                        Button(onClick = onRestore, enabled = canRestore, shape = RoundedCornerShape(24.dp), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)) { Text("恢复原文", maxLines = 1) }
                        IconButton(onClick = onSettings, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.Settings, "翻译设置", Modifier.size(20.dp)) }
                        IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.Close, "关闭翻译并恢复原文", Modifier.size(20.dp)) }
                    }
                    if (running) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp))
                    if (message != null) Text(message, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun LanguageAnchor(code: String, expanded: Boolean, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.heightIn(min = 48.dp).clickable(enabled = enabled, onClick = onClick)
        .semantics { contentDescription = "$label：${browserTranslationLanguages.getValue(code)}，${if (expanded) "已展开" else "已收起"}" }
        .padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(browserTranslationBarLanguage(code), Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        Icon(if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, null, Modifier.size(16.dp))
    }
}
