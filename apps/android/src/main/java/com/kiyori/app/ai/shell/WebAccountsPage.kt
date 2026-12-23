package com.kiyori.app.ai.shell

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.capability.accounts.ProductRegistry
import com.kiyori.platform.accounts.web.BrowserProfileManager
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private fun isolatedProfilesSupported() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

@Composable
internal fun WebAccountsPage(product: String, onDetail: (String) -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val manager = remember(context) { BrowserProfileManager.get(context) }
    val directory by manager.directory.collectAsStateWithLifecycle()
    val target = ProductRegistry.web(product)
    val supported = remember { isolatedProfilesSupported() }
    val scope = rememberCoroutineScope()
    var failed by remember(product) { mutableStateOf(false) }
    var adding by remember(product) { mutableStateOf(false) }
    var opening by remember(product) { mutableStateOf(false) }
    LaunchedEffect(manager) { failed = runCatching { manager.load() }.isFailure }
    fun launchSpace(create: suspend () -> String) {
        if (opening) return
        opening = true
        scope.launch {
            try {
                failed = false
                onOpen(create())
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { failed = true }
            finally { opening = false }
        }
    }
    val slots = directory?.slots.orEmpty().filter { it.product == product }
    val current = directory?.current?.get(product)
    val default = directory?.defaults?.get(product)
    val primary = slots.firstOrNull { it.id == default }
    KiyoriCollapsingSettingsPage(title = target?.title ?: "网页会话", onBack = navigation.onClick, navigationIcon = navigation.icon) {
        item {
            AccountHint("每个网页空间单独保存网站数据。登录状态以网页为准，网页不会接入 AI 对话。部分网站可能限制内嵌浏览器登录。")
            if (!supported) AccountHint("此设备的 WebView 不支持多配置文件。请更新系统 WebView 后重试。", true)
            if (failed) AccountHint("无法读取或保存本机网页空间，请检查设备存储状态。", true)
            if (primary != null && supported) {
                OutlinedButton(onClick = { launchSpace { manager.open(primary); primary.id } }, enabled = !opening,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("打开默认空间 · ${primary.note}") }
            }
            if (slots.isNotEmpty()) AccountHeading("本机网页空间")
        }
        items(slots, key = { it.id }) { slot ->
            val status = listOfNotNull(
                if (slot.profile == null) "已清除" else "网页会话",
                "默认".takeIf { slot.id == default }, "最近使用".takeIf { slot.id == current },
            ).joinToString(" · ")
            ProductAccountRow(slot.note, status,
                (if (slot.profile == null) "重新登录" else "打开").takeIf { supported && !opening },
                { launchSpace { manager.open(slot); slot.id } }, { onDetail(slot.id) })
        }
        item {
            Button(onClick = { adding = true }, enabled = supported && target != null && directory != null && !opening,
                modifier = Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 48.dp)) { Text("添加网页账号") }
        }
    }
    if (adding && target != null) AccountLabelDialog("", "为网页空间命名", onDismiss = { adding = false }) { label ->
        adding = false
        launchSpace { manager.add(target, label) }
    }
}

@Composable
internal fun WebAccountDetailPage(product: String, id: String, onRemoved: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val manager = remember(context) { BrowserProfileManager.get(context) }
    val directory by manager.directory.collectAsStateWithLifecycle()
    val slot = directory?.slots?.firstOrNull { it.id == id && it.product == product }
    val scope = rememberCoroutineScope()
    var editing by remember(id) { mutableStateOf(false) }
    var busy by remember(id) { mutableStateOf(false) }
    var remove by remember(id) { mutableStateOf<Boolean?>(null) }
    var failed by remember(id) { mutableStateOf(false) }
    LaunchedEffect(manager) { failed = runCatching { manager.load() }.isFailure }
    fun change(done: () -> Unit = {}, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                failed = false
                action()
                done()
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
    KiyoriCollapsingSettingsPage(title = "网页账号详情", onBack = navigation.onClick, navigationIcon = navigation.icon) {
        item {
            if (failed) AccountHint("操作未完成。请关闭使用该空间的网页，并确认系统 WebView 支持隔离后重试。", true)
            if (slot == null) AccountHint("网页空间不可用。")
            else {
                AccountHeading(slot.note)
                AccountHint("${ProductRegistry.web(product)?.webHost} · 本机独立存储")
                KiyoriSettingsGroupSection("", "") {
                    KiyoriSettingsActionRow(if (slot.profile == null) "重新登录" else "打开网页",
                        enabled = !busy && isolatedProfilesSupported()) { change(onOpen) { manager.open(slot) } }
                    KiyoriSettingsDivider()
                    if (slot.profile != null && directory?.defaults?.get(product) != id) {
                        KiyoriSettingsActionRow("设为默认空间", enabled = !busy) { change { manager.setDefault(slot) } }
                        KiyoriSettingsDivider()
                    }
                    KiyoriSettingsActionRow("编辑备注", enabled = !busy) { editing = true }
                }
                KiyoriSettingsGroupSection("", "清除本机网站数据不会撤销其他设备上的登录。") {
                    if (slot.profile != null) {
                        KiyoriSettingsActionRow("退出登录", "清除此空间的网站数据", enabled = !busy) { remove = false }
                        KiyoriSettingsDivider()
                    }
                    KiyoriSettingsActionRow("移除账号", destructive = true, enabled = !busy) { remove = true }
                }
            }
        }
    }
    if (slot != null && editing) AccountLabelDialog(slot.note, "编辑备注", onDismiss = { editing = false }) {
        editing = false
        change { manager.rename(slot, it) }
    }
    if (slot != null) remove?.let { delete ->
        AccountRemovalDialog(delete, slot.note, "将清除此空间的 Cookie、缓存和站点数据。", { remove = null }) {
            remove = null
            change({ if (delete) onRemoved() }) {
                manager.clear(slot, delete) { name ->
                    check(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
                    ProfileStore.getInstance().deleteProfile(name)
                }
            }
        }
    }
}

/** Isolated, user-only surface. No host JavaScript bridge, AI tools, cookie export or URL persistence. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun AccountBrowserPage(product: String, id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { BrowserProfileManager.get(context) }
    val directory by manager.directory.collectAsStateWithLifecycle()
    val slot = directory?.slots?.firstOrNull { it.product == product && it.id == id }
    val host = ProductRegistry.web(product)?.webHost
    val profile = slot?.profileName
    var location by remember(id) { mutableStateOf(host) }
    var view by remember(id) { mutableStateOf<WebView?>(null) }
    var failed by remember(id) { mutableStateOf(false) }
    var blocked by remember(id) { mutableStateOf(false) }
    LaunchedEffect(manager) { failed = runCatching { manager.load() }.isFailure }
    val goBack = {
        val browser = view
        if (browser != null && browser.canGoBack()) browser.goBack() else onBack()
    }
    BackHandler(onBack = goBack)
    KiyoriSettingsWorkspacePage(title = slot?.note ?: "网页会话", onBack = goBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (failed || !isolatedProfilesSupported() || host == null || (directory != null && profile == null)) {
                AccountHint("无法打开隔离空间。请返回检查账号与系统 WebView。", true)
            } else if (profile != null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(location.orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { view?.reload() }) { Text("刷新") }
                    TextButton(onClick = onBack) { Text("关闭") }
                }
                if (blocked) AccountHint("此空间只允许 HTTPS 网页，已阻止外部跳转。")
                key(profile) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val browser = WebView(ctx)
                            try {
                                // Must precede settings, navigation and all other WebView access.
                                check(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
                                WebViewCompat.setProfile(browser, profile)
                                browser.settings.apply {
                                    allowFileAccess = false
                                    allowContentAccess = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    domStorageEnabled = true
                                    javaScriptEnabled = true
                                }
                                browser.webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                        val reject = request.url.scheme != "https" || request.url.host.isNullOrBlank()
                                        if (request.isForMainFrame) blocked = reject
                                        return reject
                                    }
                                    override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                        location = android.net.Uri.parse(url).host
                                    }
                                }
                                view = browser
                                browser.loadUrl("https://$host/")
                            } catch (_: RuntimeException) { failed = true }
                            browser
                        },
                        onReset = null,
                        onRelease = { browser ->
                            view = null
                            browser.stopLoading()
                            browser.destroy()
                        },
                        update = {},
                    )
                }
            }
        }
    }
}
