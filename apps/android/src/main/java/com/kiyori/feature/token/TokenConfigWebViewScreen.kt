package com.kiyori.feature.token

import com.kiyori.platform.network.isServiceWebsiteUrl
import com.kiyori.platform.network.serviceWebsiteTabMatches

import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.features.token.model.NavDestination
import com.ai.assistance.operit.ui.features.token.model.getIconForIndex
import com.kiyori.app.ai.components.LocalAppBarContentColor
import com.kiyori.app.ai.navigation.LocalTopBarActions
import com.kiyori.data.serviceconsole.serviceConsoleIdentity
import com.kiyori.data.serviceconsole.serviceConsoleOptions
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSemanticToneForStableId
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.token.components.UrlConfigDialog
import com.kiyori.feature.token.preferences.UrlConfigManager
import com.kiyori.feature.token.webview.WebViewConfig
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.RenderProcessSafeWebViewClient
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriBottomBarItem
import com.kiyori.ui.components.KiyoriBottomBarRow
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** Token配置屏幕 */
@Composable
fun TokenConfigWebViewScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()
    val reducedMotion = rememberKiyoriReducedMotion()
    val surfaces = kiyoriSurfaceColors()
    val urlConfigManager = remember { UrlConfigManager(context) }
    val uriHandler = LocalUriHandler.current
    
    var configFailure by remember { mutableStateOf<String?>(null) }
    var pageFailure by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var reloadConfig by remember { mutableIntStateOf(0) }
    val configFlow = remember(urlConfigManager, reloadConfig) {
        urlConfigManager.urlConfigFlow.catch { failure ->
            if (failure is CancellationException) throw failure
            AppLogger.e("TokenConfigWebView", "Unable to read service website configuration", failure)
            configFailure = "无法读取服务商配置，原配置尚未覆盖。"
        }
    }
    // 等到真实配置读出后才导航，避免先访问默认站点再跳转用户站点。
    val urlConfig by configFlow.collectAsState(initial = null)
    val customConfig by remember(urlConfigManager, reloadConfig) {
        urlConfigManager.customConfigFlow.catch { failure ->
            if (failure is CancellationException) throw failure
            AppLogger.e("TokenConfigWebView", "Unable to read custom console", failure)
        }
    }.collectAsState(initial = null)
    val isCurrentScreen = LocalIsCurrentScreen.current

    // State
    var isLoading by remember { mutableStateOf(true) }
    var currentPageUrl by remember { mutableStateOf("") }
    var canWebGoBack by remember { mutableStateOf(false) }
    var canWebGoForward by remember { mutableStateOf(false) }
    var clearHistoryAfterNavigation by remember { mutableStateOf(false) }
    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var showConfigDialog by remember { mutableStateOf(false) }

    // 创建WebView实例
    val webView = remember { WebViewConfig.createWebView(context) }

    fun selectProvider(configuration: com.ai.assistance.operit.ui.features.token.model.UrlConfig) {
        if (saving || configuration == urlConfig) return
        saving = true
        scope.launch {
            try {
                urlConfigManager.selectPreset(configuration.takeIf { it in urlConfigManager.presets })
                // 不把前一平台历史混入新平台返回链；站点凭据仍归 WebView 原 owner。
                webView.stopLoading()
                selectedTabIndex = 0
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                AppLogger.e("TokenConfigWebView", "Unable to select provider", failure)
                feedback.show("切换服务商失败，请重试。")
            } finally { saving = false }
        }
    }

    // 根据配置创建导航目标
    val navDestinations = remember(urlConfig) {
        urlConfig?.tabs.orEmpty().take(4).mapIndexed { index, tabConfig ->
            NavDestination(
                title = tabConfig.title,
                url = tabConfig.url,
                icon = getIconForIndex(index)
            )
        }
    }

    // 导航到指定URL
    fun navigateTo(url: String, index: Int) {
        if (!isServiceWebsiteUrl(url)) { pageFailure = true; isLoading = false; return }
        isLoading = true
        pageFailure = false
        webView.loadUrl(url)
        selectedTabIndex = index
    }

    // 简化的WebViewClient
    val webViewClient = remember(context, resources, navDestinations, feedback) {
        object : RenderProcessSafeWebViewClient("TokenConfigWebView") {
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                isLoading = true
                pageFailure = false
                if (!url.isNullOrBlank()) currentPageUrl = url
                canWebGoBack = view?.canGoBack() == true
                canWebGoForward = view?.canGoForward() == true
            }

            override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
            ): Boolean {
                request?.url?.let { uri ->
                    val url = uri.toString()
                    
                    // 只拦截明确需要外部应用处理的协议
                    if (url.startsWith("alipays:") || 
                        url.startsWith("alipay:") || 
                        url.startsWith("weixin:") ||
                        url.startsWith("weixins:")) {
                        
                        try {
                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
                            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                            return true
                        } catch (e: Exception) {
                            AppLogger.e("TokenConfigWebView", "Unable to open external application", e)
                            feedback.show(
                                resources.getString(
                                    R.string.web_session_external_open_failed,
                                    url,
                                ),
                            )
                            return true
                        }
                    }
                    
                    // 对于http/https链接，让WebView正常加载
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        return false
                    }
                    
                    // 对于其他协议（如javascript:, about:等），也让WebView处理
                    // 不要尝试用外部应用打开
                }
                return false
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true && request.url.toString() == view?.url) {
                    isLoading = false
                    pageFailure = true
                }
            }

            override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceResponse?) {
                super.onReceivedHttpError(view, request, error)
                if (request?.isForMainFrame == true && request.url.toString() == view?.url) {
                    isLoading = false
                    pageFailure = true
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                // 切换栏目后，旧主文档可能才结束；不能清除新页面的加载状态或改选栏目。
                if (url == null || url != view?.url) return
                isLoading = false
                currentPageUrl = url
                if (clearHistoryAfterNavigation) {
                    view.clearHistory()
                    clearHistoryAfterNavigation = false
                }
                canWebGoBack = view.canGoBack()
                canWebGoForward = view.canGoForward()
                
                // 更新选中的标签
                url.let { finishedUrl ->
                    navDestinations.forEachIndexed { index, destination ->
                        if (serviceWebsiteTabMatches(finishedUrl, destination.url)) {
                            selectedTabIndex = index
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(webView, webViewClient) {
        webView.webViewClient = webViewClient
        onDispose { }
    }

    LaunchedEffect(isCurrentScreen, webView) { if (isCurrentScreen) webView.onResume() else webView.onPause() }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.removeAllViews()
            webView.destroy()
        }
    }

    LaunchedEffect(webView, urlConfig?.signInUrl) {
        val signInUrl = urlConfig?.signInUrl ?: return@LaunchedEffect
        if (signInUrl.isNotEmpty() && webView.url != signInUrl) {
            clearHistoryAfterNavigation = true
            navigateTo(signInUrl, 0)
        }
    }

    RegisterRouteBackGuard {
        if (clearHistoryAfterNavigation) true
        else if (webView.canGoBack()) { webView.goBack(); false } else true
    }
    BackHandler(enabled = isCurrentScreen && !showConfigDialog) {
        if (clearHistoryAfterNavigation) { onNavigateBack(); return@BackHandler }
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            onNavigateBack()
        }
    }

    // 从CompositionLocal获取设置TopBar Actions的函数
    val setTopBarActions = LocalTopBarActions.current
    val appBarContentColor = LocalAppBarContentColor.current
    // 使用DisposableEffect来设置和清理TopBar按钮，避免竞争条件
    LaunchedEffect(isCurrentScreen, appBarContentColor) {
        if (isCurrentScreen) {
            setTopBarActions {
                // 设置按钮
                KiyoriTopBarIconButton(
                    onClick = { showConfigDialog = true }, enabled = urlConfig != null
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.settings_config),
                        tint = appBarContentColor
                    )
                }
            }
        }
    }

    // 配置对话框
    if (isCurrentScreen && showConfigDialog) urlConfig?.let { configuration ->
        UrlConfigDialog(
            currentConfig = configuration,
            saving = saving,
            error = saveError,
            onSave = { newConfig ->
                if (!saving) {
                    saving = true
                    saveError = null
                    scope.launch {
                        try { urlConfigManager.saveUrlConfig(newConfig); showConfigDialog = false }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) {
                            AppLogger.e("TokenConfigWebView", "Unable to save service website configuration", failure)
                            saveError = "保存失败，请检查配置后重试。"
                        } finally { saving = false }
                    }
                }
            },
            onDismiss = { if (!saving) showConfigDialog = false }
        )
    }

    // UI布局（顶栏由工具路由宿主绘制，不再嵌套 CustomScaffold）
    Box(modifier = Modifier.fillMaxSize().background(surfaces.groupedPage)) {
        Column(modifier = Modifier.fillMaxSize()) {
            Surface(color = surfaces.card) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val options = remember(customConfig) {
                        serviceConsoleOptions(customConfig, urlConfigManager.presets)
                    }
                    options.forEach { provider ->
                        FilterChip(
                            selected = urlConfig?.let(::serviceConsoleIdentity) == serviceConsoleIdentity(provider),
                            enabled = !saving,
                            onClick = { selectProvider(provider) },
                            shape = KiyoriUiShapes.control,
                            label = { Text(provider.name, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                        )
                    }
                }
            }
            Surface(color = MaterialTheme.colorScheme.surface) {
                val displayHost = remember(currentPageUrl, urlConfig?.name) {
                    val host = runCatching { android.net.Uri.parse(currentPageUrl).host }.getOrNull().orEmpty()
                    if (host.isNotBlank()) host else urlConfig?.name ?: "正在加载…"
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { if (webView.canGoBack()) webView.goBack() }, enabled = canWebGoBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "后退", Modifier.size(20.dp))
                    }
                    IconButton(onClick = { if (webView.canGoForward()) webView.goForward() }, enabled = canWebGoForward, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, "前进", Modifier.size(20.dp))
                    }
                    Text(
                        displayHost,
                        Modifier.weight(1f).padding(horizontal = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = {
                            val url = webView.url?.takeIf(::isServiceWebsiteUrl) ?: urlConfig?.signInUrl
                            if (url != null) {
                                context.copyPlainTextToClipboard("服务商网址", url)
                                feedback.show("已复制当前网址")
                            }
                        },
                        enabled = urlConfig != null,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Outlined.ContentCopy, "复制网址", Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            if (isLoading) { webView.stopLoading(); isLoading = false }
                            else { pageFailure = false; isLoading = true; webView.reload() }
                        },
                        enabled = urlConfig != null,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(if (isLoading) Icons.Outlined.Close else Icons.Outlined.Refresh, if (isLoading) "停止" else "刷新", Modifier.size(20.dp))
                    }
                    IconButton(
                        onClick = {
                            val url = webView.url?.takeIf(::isServiceWebsiteUrl) ?: urlConfig?.signInUrl
                            if (url != null) {
                                try { uriHandler.openUri(url) }
                                catch (failure: Exception) {
                                    AppLogger.e("TokenConfigWebView", "Unable to open console externally", failure)
                                    feedback.show("无法打开外部浏览器")
                                }
                            }
                        },
                        enabled = urlConfig != null,
                        modifier = Modifier.size(48.dp),
                    ) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, "外部打开", Modifier.size(19.dp)) }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                AndroidView(
                    factory = { webView },
                    modifier = Modifier.fillMaxSize(),
                )
                androidx.compose.animation.AnimatedVisibility(
                    visible = configFailure != null || pageFailure,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                configFailure ?: "网页加载失败，请检查网络或服务商地址。",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                if (configFailure != null) { configFailure = null; reloadConfig++ }
                                else { pageFailure = false; isLoading = true; webView.reload() }
                            }) { Text("重试") }
                        }
                    }
                }
                // 加载指示器
                androidx.compose.animation.AnimatedVisibility(
                    visible = isLoading && configFailure == null && !pageFailure,
                    enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                    exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                    modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.Transparent,
                    )
                }
            }
            if (navDestinations.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = surfaces.card,
                ) {
                    KiyoriBottomBarRow {
                        navDestinations.forEachIndexed { index, destination ->
                            val isSelected = selectedTabIndex == index
                            val semanticColors = kiyoriSemanticToneForStableId(destination.url).resolveColors()
                            KiyoriBottomBarItem(
                                contentDescription = destination.title,
                                label = destination.title,
                                selected = isSelected,
                                role = Role.Tab,
                                contentColor = if (isSelected) semanticColors.icon else MaterialTheme.colorScheme.onSurfaceVariant,
                                onClick = { navigateTo(destination.url, index) },
                            ) { modifier ->
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = null,
                                    modifier = modifier,
                                )
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }
}
