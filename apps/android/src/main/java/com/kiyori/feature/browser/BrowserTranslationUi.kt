package com.kiyori.feature.browser

import android.os.SystemClock
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.runtime.browser.browser.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
    var config by remember { mutableStateOf<BrowserTranslationConfig?>(null) }
    val token = remember(config, documentKey) { UUID.randomUUID().toString() }
    val cache = remember(token) { BrowserTranslationTextCache() }
    var loaded by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var configError by remember { mutableStateOf<String?>(null) }
    var error by remember(token) { mutableStateOf<String?>(null) }
    var enabled by remember { mutableStateOf(true) }
    var running by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var startAfterSettings by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var dirty by remember(token) { mutableIntStateOf(0) }
    var monitorFailed by remember(token) { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var collapsed by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<BrowserTranslationLanguageMenu?>(null) }
    val requestClock = remember { longArrayOf(0L) }
    fun sameDocument() = tools.documentKey == documentKey && tools.host.isAssignedTo(webView)
    fun foreground() = webView.isShown && webView.windowVisibility == android.view.View.VISIBLE && webView.hasWindowFocus()
    LaunchedEffect(store) {
        try { config = store.loadSaved() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { configError = "翻译配置无法解密，请在设置中清除后重新配置" }
        finally { loaded = true }
    }
    DisposableEffect(webView, token) {
        webView.evaluateJavascript(browserTranslationObserveScript(token), null)
        onDispose { webView.evaluateJavascript(browserTranslationRestoreScript(token), null) }
    }
    // 轮询只取变化/手势计数，不取正文；与 HTTP 分开，长请求期间也能即时收起控件。
    LaunchedEffect(webView, token) {
        var scroll = 0
        while (isActive && sameDocument()) {
            if (!webView.isShown || webView.windowVisibility != android.view.View.VISIBLE) { delay(500); continue }
            try {
                val state = JSONObject(webView.translationEvaluate(browserTranslationPollScript(token)))
                if (!state.optBoolean("valid")) throw BrowserTranslationException("文档监听失效")
                if (state.optBoolean("dirty")) dirty++
                val next = state.optInt("scroll")
                if (next != scroll) { scroll = next; collapsed = true; menu = null }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { monitorFailed = true; error = "网页翻译监听已停止（DOCUMENT），请重新打开翻译"; break }
            delay(250)
        }
    }
    // 只有配置/显示模式会取消旧任务；DOM 连续变化只合并 dirty，不能反复取消收费请求。
    LaunchedEffect(token, loaded, enabled, revision) {
        running = false; progress = 0f; error = null
        if (!sameDocument()) return@LaunchedEffect
        val frozen = config
        try {
            val mode = webView.translationEvaluate(browserTranslationSetEnabledScript(token, enabled))
            if (mode != "true") throw BrowserTranslationException("网页翻译状态已变化，请重新打开翻译")
            if (!loaded || frozen == null || !enabled) return@LaunchedEffect
            validateTranslationConfig(frozen)
            var scanned = -1
            while (isActive && sameDocument()) {
                if (monitorFailed) throw BrowserTranslationException("网页翻译监听已停止（DOCUMENT），请重新打开翻译")
                if (scanned == dirty || !foreground()) { delay(350); continue }
                // 短暂合并连续变更，首屏不等待；记录扫描前的版本，处理中新增内容留给下一轮。
                if (scanned >= 0) delay(350)
                scanned = dirty
                val capture = JSONObject(webView.translationEvaluate(browserTranslationCaptureScript(token)))
                if (!capture.optBoolean("valid")) throw BrowserTranslationException("网页文档已更新，翻译已停止")
                val array = capture.getJSONArray("texts")
                val nodes = List(array.length()) { index -> array.getJSONObject(index).let { it.getString("id") to it.getString("text") } }
                if (nodes.isNotEmpty()) {
                    running = true; progress = 0f
                    runBrowserTranslationBatches(nodes,
                        translate = { texts ->
                            if (frozen.provider == BrowserTranslationProvider.BAIDU) delay((1100L - (SystemClock.elapsedRealtime() - requestClock[0])).coerceAtLeast(0))
                            while (sameDocument() && !monitorFailed && !foreground()) delay(350)
                            if (!sameDocument()) throw BrowserTranslationException("网页已变化，翻译已停止")
                            if (monitorFailed) throw BrowserTranslationException("网页翻译监听已停止（DOCUMENT），请重新打开翻译")
                            requestClock[0] = SystemClock.elapsedRealtime()
                            client.translate(frozen, texts)
                        },
                        apply = { values ->
                            if (!sameDocument()) throw BrowserTranslationException("网页已变化，结果未应用")
                            val applied = webView.translationEvaluate(browserTranslationApplyScript(token, values, discardUnapplied = false)).toIntOrNull() ?: -1
                            if (applied < 0) throw BrowserTranslationException("网页文档已更新，结果未应用")
                        }, progress = { done, total -> progress = done.toFloat() / total }, cache = cache)
                    running = false
                }
                if (capture.optInt("skipped") > 0) error = "超长段落未发送，其他新增正文继续翻译"
                if (capture.optBoolean("more")) { error = "已达本次 800 段 / 60000 字符上限，新增翻译已停止"; break }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            error = when (failure) {
                is BrowserTranslationException -> failure.message
                is IllegalArgumentException -> "翻译配置无效，请点击设置检查语言和接口"
                else -> "网页正文读取或应用失败（DOCUMENT），请重新打开翻译"
            }
            // 失败退出监听执行循环，保留成功缓存；只有用户再次点翻译才会重试。
        } finally {
            webView.evaluateJavascript(browserTranslationDiscardPendingScript(token), null)
            running = false
        }
    }
    BackHandler(enabled = LocalWebSessionBrowserSystemBackEnabled.current && !showSettings) {
        if (menu != null) menu = null else tools.selected = null
    }
    fun selectLanguage(source: Boolean, code: String) {
        val old = config ?: return
        val candidate = if (source) old.copy(source = code) else old.copy(target = code)
        menu = null
        if (candidate == old) return
        enabled = false; saving = true
        scope.launch {
            try {
                validateTranslationConfig(candidate); store.save(candidate)
                config = candidate; configError = null
                if (!showSettings) { enabled = true; revision++ }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { configError = "语言设置保存失败，请在设置中检查配置" }
            finally { saving = false }
        }
    }
    fun swapLanguages() {
        val old = config ?: return
        if (old.source == "auto" || old.source == old.target) return
        val candidate = old.copy(source = old.target, target = old.source)
        menu = null
        enabled = false; saving = true
        scope.launch {
            try {
                validateTranslationConfig(candidate); store.save(candidate)
                config = candidate; configError = null
                if (!showSettings) { enabled = true; revision++ }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { configError = "切换语言失败" }
            finally { saving = false }
        }
    }
    if (showSettings) BrowserTranslationSettingsSheet(config, configError, saving,
        onSave = { candidate ->
            try {
                validateTranslationConfig(candidate); store.save(candidate)
                config = candidate; configError = null; startAfterSettings = true; true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { configError = "保存失败，请检查接口、语言或密钥"; false }
        },
        onClear = {
            try { store.clear(); config = null; configError = null; enabled = false; startAfterSettings = false; true }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { configError = "清除配置失败"; false }
        },
        onDismiss = {
            showSettings = false
            if (startAfterSettings) { startAfterSettings = false; enabled = true; revision++ }
        })
    if (!showSettings) BrowserTranslationBar(config, menu, running, progress, enabled, collapsed,
        canChoose = config != null && loaded && !saving && configError == null,
        message = configError ?: error ?: if (loaded && config == null) "尚未配置翻译服务，请先设置" else null,
        hasError = configError != null || error != null,
        onMenu = { menu = if (menu == it) null else it }, onSelect = ::selectLanguage,
        onSwapLanguages = ::swapLanguages,
        onRetry = { error = null; monitorFailed = false; enabled = true; revision++ },
        onToggle = { enabled = !enabled; menu = null }, onExpand = { collapsed = false },
        onCollapse = { collapsed = true; menu = null },
        onSettings = { enabled = false; menu = null; showSettings = true },
        onClose = { tools.selected = null }, onDismissMenu = { menu = null })
}

@Composable
private fun BrowserTranslationBar(
    config: BrowserTranslationConfig?, menu: BrowserTranslationLanguageMenu?, running: Boolean, progress: Float,
    enabled: Boolean, collapsed: Boolean, canChoose: Boolean, message: String?, hasError: Boolean,
    onMenu: (BrowserTranslationLanguageMenu) -> Unit, onSelect: (Boolean, String) -> Unit,
    onSwapLanguages: () -> Unit, onRetry: () -> Unit,
    onToggle: () -> Unit, onExpand: () -> Unit, onCollapse: () -> Unit, onSettings: () -> Unit, onClose: () -> Unit, onDismissMenu: () -> Unit,
) {
    val density = LocalDensity.current
    val windowSize = LocalWindowInfo.current.containerSize
    val windowWidth = with(density) { windowSize.width.toDp() }
    val windowHeight = with(density) { windowSize.height.toDp() }
    val accent = resolveKiyoriIconColors(KiyoriIconRole.AI, MaterialTheme.colorScheme.background.luminance() < 0.5f)
    val bottom = with(density) { maxOf(76.dp.roundToPx(), WindowInsets.ime.getBottom(this) + 12.dp.roundToPx()) }
    val gap = with(density) { 8.dp.roundToPx() }
    val actionWidth = (82.dp * density.fontScale.coerceAtLeast(1f)).coerceAtMost(112.dp)
    val canSwap = canChoose && config != null && config.source != "auto" && config.source != config.target
    var barSize by remember { mutableStateOf(IntSize.Zero) }
    var sourceCenter by remember { mutableIntStateOf(0) }
    var targetCenter by remember { mutableIntStateOf(0) }
    val barPosition = remember(bottom, collapsed) { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
            browserTranslationBarOffset(windowSize, popupContentSize, bottom, collapsed)
    } }
    // 此窗口始终不抢焦点，语言菜单另开窗口；打开菜单不会改动横条尺寸、属性或动画。
    Popup(popupPositionProvider = barPosition, properties = PopupProperties(focusable = false)) {
        if (collapsed) Surface(shape = KiyoriUiShapes.pill,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f), shadowElevation = 5.dp,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Box(Modifier.size(48.dp).clickable(onClick = onExpand), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Translate, "展开网页翻译", tint = if (hasError) MaterialTheme.colorScheme.error else accent.icon, modifier = Modifier.size(24.dp))
                if (running) CircularProgressIndicator(progress = { progress }, modifier = Modifier.size(37.dp), strokeWidth = 2.dp, color = accent.icon)
            }
        } else Surface(Modifier.width((windowWidth - 24.dp).coerceIn(0.dp, 560.dp)).onSizeChanged { barSize = it },
            shape = if (message != null) KiyoriUiShapes.card else KiyoriUiShapes.pill,
            color = MaterialTheme.colorScheme.surface, shadowElevation = 7.dp,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
            Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        LanguageAnchor(config?.source ?: "auto", menu == BrowserTranslationLanguageMenu.SOURCE, "源语言", canChoose,
                            Modifier.weight(1f).onGloballyPositioned { sourceCenter = (it.positionInParent().x + it.size.width / 2).toInt() + with(density) { 8.dp.roundToPx() } },
                            { onMenu(BrowserTranslationLanguageMenu.SOURCE) })
                        Box(
                            Modifier.size(28.dp).clickable(enabled = canSwap, onClick = onSwapLanguages),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (canSwap) Icons.Outlined.SwapHoriz else Icons.AutoMirrored.Outlined.ArrowForward,
                                if (canSwap) "互换语言" else "翻译为",
                                Modifier.size(18.dp),
                                tint = if (canSwap) accent.icon else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        LanguageAnchor(config?.target ?: "zh-Hans", menu == BrowserTranslationLanguageMenu.TARGET, "目标语言", canChoose,
                            Modifier.weight(1f).onGloballyPositioned { targetCenter = (it.positionInParent().x + it.size.width / 2).toInt() + with(density) { 8.dp.roundToPx() } },
                            { onMenu(BrowserTranslationLanguageMenu.TARGET) })
                    }
                    Button(onClick = onToggle, enabled = canChoose, modifier = Modifier.width(actionWidth).heightIn(min = 34.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = accent.icon, contentColor = MaterialTheme.colorScheme.surface),
                        contentPadding = PaddingValues(horizontal = 8.dp), shape = KiyoriUiShapes.pill) {
                        Text(
                            when {
                                running && progress > 0f -> "${(progress * 100).toInt()}%"
                                enabled && config != null -> "恢复原文"
                                else -> "翻译"
                            },
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onCollapse, modifier = Modifier.size(34.dp)) { Icon(Icons.Outlined.ChevronRight, "收起翻译条", Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    IconButton(onClick = onSettings, modifier = Modifier.size(34.dp)) { Icon(Icons.Outlined.Settings, "翻译设置", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) { Icon(Icons.Outlined.Close, "关闭翻译", Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (running) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp), color = accent.icon)
                if (message != null) Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        message,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = if (hasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (hasError && config != null) {
                        TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(26.dp)) {
                            Text("重试", style = MaterialTheme.typography.labelSmall)
                        }
                    } else if (config == null) {
                        TextButton(onClick = onSettings, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp), modifier = Modifier.height(26.dp)) {
                            Text("去配置", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
    if (menu != null && !collapsed) {
        val center = if (menu == BrowserTranslationLanguageMenu.SOURCE) sourceCenter else targetCenter
        val position = remember(barSize, bottom, center, gap) { object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
                browserTranslationMenuOffset(windowSize, popupContentSize, barSize, bottom, center, gap)
        } }
        Popup(popupPositionProvider = position, onDismissRequest = onDismissMenu, properties = PopupProperties(focusable = true)) {
            Surface(Modifier.width(172.dp).heightIn(max = minOf(260.dp, windowHeight * 0.34f)),
                shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                    val source = menu == BrowserTranslationLanguageMenu.SOURCE
                    val selected = if (source) config?.source else config?.target
                    browserTranslationLanguages.filterKeys { if (source) it != config?.target else it != "auto" && it != config?.source }.forEach { (code, title) ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { onSelect(source, code) }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (code == "auto") "自动" else title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                color = if (selected == code) accent.icon else MaterialTheme.colorScheme.onSurface)
                            if (selected == code) Icon(Icons.Outlined.Check, "已选择", Modifier.size(18.dp), tint = accent.icon)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageAnchor(code: String, expanded: Boolean, label: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.heightIn(min = 48.dp).clickable(enabled = enabled, onClick = onClick)
        .semantics { contentDescription = "$label：${browserTranslationLanguages.getValue(code)}，${if (expanded) "已展开" else "已收起"}" },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Text(browserTranslationBarLanguage(code), Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        Icon(if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, null, Modifier.size(14.dp))
    }
}
