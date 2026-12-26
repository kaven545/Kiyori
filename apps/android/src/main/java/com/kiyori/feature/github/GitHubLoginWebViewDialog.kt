package com.kiyori.feature.github

import com.kiyori.ui.components.accounts.rememberBrowserChoice

import android.annotation.SuppressLint
import android.net.Uri
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.GitHubAuthPreferences
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.integration.ai.github.*
import com.kiyori.platform.util.RenderProcessSafeWebViewClient
import com.kiyori.ui.components.CustomScaffold
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriTopBarActions
import com.kiyori.ui.components.KiyoriTopBarIconButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun GitHubLoginWebViewDialog(onDismissRequest: () -> Unit, onLoginSuccess: (() -> Unit)? = null) {
    val context = LocalContext.current
    val auth = remember(context) { GitHubAuthPreferences.getInstance(context) }
    var embedded by remember { mutableStateOf(false) }
    var device by remember { mutableStateOf(auth.deviceLoginState.value.running) }
    if (device) GitHubDeviceLoginDialog(onDismissRequest, onLoginSuccess)
    else if (embedded) GitHubEmbeddedLoginWebViewDialog(onDismissRequest, onLoginSuccess)
    else GitHubLoginMethodDialog(onDismissRequest, onLoginSuccess,
        onUseEmbeddedLogin = { embedded = true }, onUseDeviceLogin = { device = true })
}

@Composable
private fun GitHubLoginMethodDialog(onDismissRequest: () -> Unit, onLoginSuccess: (() -> Unit)?, onUseEmbeddedLogin: () -> Unit, onUseDeviceLogin: () -> Unit) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val coordinator = remember(context) { GitHubOAuthCoordinator(context) }
    val auth = remember(context) { GitHubAuthPreferences.getInstance(context) }
    val state by auth.accountState.collectAsState(initial = GitHubAccountState())
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberKiyoriReducedMotion()
    var launching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val chooseBrowser = rememberBrowserChoice()
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var tokenMode by remember { mutableStateOf(false) }
    // 凭据仅留在当前输入会话，不能进入 SavedState、日志或剪贴板回显。
    var token by remember { mutableStateOf("") }
    val baselineLoginAt = remember { state.loginAt }
    val configured = GitHubAuthPreferences.isOAuthConfigured
    val deviceConfigured = GitHubAuthPreferences.isDeviceFlowConfigured

    LaunchedEffect(statusMessage, state.loginAt, state.connected) {
        if (statusMessage != null && state.connected && state.loginAt > baselineLoginAt) {
            onLoginSuccess?.invoke()
            onDismissRequest()
        }
    }

    KiyoriAlertDialog(
        onDismissRequest = { if (!launching) { token = ""; onDismissRequest() } },
        properties = DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn,
            dismissOnBackPress = !launching, dismissOnClickOutside = !launching),
        modifier = Modifier.imePadding(),
        title = { Text(stringResource(R.string.login_github), fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.user?.let { Text("当前账号：@${it.login}。新账号验证成功后才会替换；取消或失败保留原账号。", style = MaterialTheme.typography.bodySmall) }
                Text("在 GitHub 官方页面登录并授权。可使用密码、两步验证或通行密钥；Kiyori 不读取 GitHub 密码。")
                Text("授权用于个人资料、邮箱、公开仓库和通知。请核对 GitHub 页面显示的应用与权限。", style = MaterialTheme.typography.bodySmall)
                if (!configured && !deviceConfigured) Text(GitHubAccountProblem.CONFIGURATION.publicMessage, color = MaterialTheme.colorScheme.error)
                Button(
                    enabled = deviceConfigured && !launching,
                    shape = KiyoriUiShapes.control,
                    onClick = {
                        launching = true
                        scope.launch {
                            try { coordinator.startDeviceLogin(); onUseDeviceLogin() }
                            finally { launching = false }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("使用验证码授权（推荐）")
                }
                Text("获取一次性验证码，在 GitHub 官方页面输入并确认；返回 Kiyori 后自动显示登录结果，无需创建个人令牌。", style = MaterialTheme.typography.bodySmall)
                if (configured) {
                    OutlinedButton(
                        enabled = !launching,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        onClick = {
                            chooseBrowser { browser ->
                                launching = true; error = null; statusMessage = null
                                scope.launch {
                                    var authorization: GitHubAuthorization? = null
                                    var opened = false
                                    try {
                                        authorization = coordinator.begin(external = true)
                                        context.startActivity(browser.intent(authorization.url))
                                        opened = true
                                        statusMessage = localizedResources.getString(R.string.github_login_external_waiting)
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (failure: Exception) { error = if (failure is GitHubAccountException) githubAccountError(failure) else "无法打开浏览器，请检查浏览器是否可用" }
                                    finally {
                                        if (!opened && authorization != null) withContext(NonCancellable) {
                                            try { coordinator.cancel(authorization.state) } catch (_: GitHubAccountException) { error = GitHubAccountProblem.STORAGE.publicMessage }
                                        }
                                        launching = false
                                    }
                                }
                            }
                        },
                    ) { Text("使用网页回调授权") }
                    OutlinedButton(
                        onClick = onUseEmbeddedLogin,
                        enabled = !launching,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("使用内嵌页面授权") }
                    Text("网页授权成功后会返回 Kiyori。", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                TextButton(enabled = !launching, onClick = { tokenMode = !tokenMode; token = ""; error = null }) {
                    Text(if (tokenMode) "收起令牌登录" else "使用个人访问令牌登录")
                }
                AnimatedVisibility(
                    visible = tokenMode,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("使用 GitHub Personal access token（classic），勾选 notifications、public_repo、user:email、read:user，并设置到期时间。此入口独立于 OAuth 应用配置，不支持细粒度令牌。", style = MaterialTheme.typography.bodySmall)
                        TextButton(enabled = !launching, onClick = {
                            chooseBrowser { browser ->
                                try { context.startActivity(browser.intent("https://github.com/settings/tokens/new")) }
                                catch (_: RuntimeException) { error = "无法打开浏览器，请访问 GitHub 设置中的 Personal access tokens（classic）" }
                            }
                        }) { Text("前往 GitHub 创建令牌") }
                        KiyoriOutlinedTextField(
                            value = token,
                            onValueChange = { if (it.length <= 512) token = it },
                            label = { Text("个人访问令牌（classic）") },
                            enabled = !launching,
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                        )
                        Button(
                            enabled = token.isNotBlank() && !launching,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            onClick = {
                                launching = true; error = null; statusMessage = null
                                val candidate = token
                                token = ""
                                scope.launch {
                                    try {
                                        coordinator.loginWithPersonalToken(candidate).fold(
                                            onSuccess = { onLoginSuccess?.invoke(); onDismissRequest() },
                                            onFailure = { error = githubAccountError(it) },
                                        )
                                    } finally { launching = false }
                                }
                            },
                        ) { Text("验证并登录") }
                        Text("令牌视同密码，仅用于 GitHub API 并在本机加密保存，不进入备份。请只授予列出的必要权限。", style = MaterialTheme.typography.bodySmall)
                    }
                }
                AnimatedVisibility(
                    visible = launching,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                AnimatedVisibility(
                    visible = statusMessage != null,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    statusMessage?.let { message ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
                AnimatedVisibility(
                    visible = error != null,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    error?.let { message ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            KiyoriDialogDismissButton(
                text = if (launching) "取消" else "关闭",
                onClick = { token = ""; onDismissRequest() },
            )
        },
    )
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GitHubEmbeddedLoginWebViewDialog(onDismissRequest: () -> Unit, onLoginSuccess: (() -> Unit)?) {
    val context = LocalContext.current
    val coordinator = remember(context) { GitHubOAuthCoordinator(context) }
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberKiyoriReducedMotion()
    var authorization by remember { mutableStateOf<GitHubAuthorization?>(null) }
    var restart by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var completing by remember { mutableStateOf(false) }
    var handled by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var rendererGone by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 不使用通用 token WebView 的控制台记录器，防止授权 URL/网页错误携带 code 或 state 进入日志。
    val webView = remember(context) {
        WebView(context).apply {
            com.kiyori.platform.network.KiyoriNetworkProxyManager.getInstance(context).ensureNonBrowserWebViewProxyReady()
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowContentAccess = false
                allowFileAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                safeBrowsingEnabled = true
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = false
                builtInZoomControls = true
                displayZoomControls = false
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage?) = true
            }
        }
    }

    fun fail(message: String) { loading = false; error = message }
    fun redirect(uri: Uri): Boolean {
        if (uri.scheme != "kiyori") return false
        val current = authorization ?: return true
        if (handled) return true
        handled = true; completing = true; loading = true; error = null
        scope.launch {
            try {
                coordinator.completeEmbeddedLogin(uri, current.state).fold(
                    onSuccess = { onLoginSuccess?.invoke(); onDismissRequest() },
                    onFailure = { fail(githubAccountError(it)) },
                )
            } finally { completing = false; loading = false }
        }
        return true
    }

    DisposableEffect(webView) {
        webView.webViewClient = object : RenderProcessSafeWebViewClient("GitHubLogin") {
            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                rendererGone = true
                fail("登录页进程已停止，请关闭后重新打开，或选择浏览器授权")
                return super.onRenderProcessGone(view, detail)
            }
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return true
                if (!request.isForMainFrame) return false
                if (redirect(uri)) return true
                if (uri.scheme == "https" && uri.host == "github.com" && uri.userInfo == null) return false
                fail("此登录页仅允许 GitHub 官方站点，请关闭后使用浏览器授权")
                return true
            }
            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                loading = true
                if (url != null && redirect(Uri.parse(url))) view?.stopLoading()
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                if (!completing) loading = false
                canGoBack = view?.canGoBack() == true
            }
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, failure: WebResourceError?) {
                if (request?.isForMainFrame == true) fail("GitHub 页面加载失败，请检查网络后重试或使用浏览器授权")
            }
            override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, response: WebResourceResponse?) {
                if (request?.isForMainFrame == true) fail("GitHub 页面暂不可用，请稍后重试或使用浏览器授权")
            }
            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, failure: SslError?) {
                handler?.cancel()
                fail("GitHub 页面安全连接失败，请检查网络与设备时间")
            }
        }
        onDispose {
            if (!rendererGone) {
                webView.stopLoading()
                webView.webViewClient = RenderProcessSafeWebViewClient("GitHubLoginDisposal")
                webView.webChromeClient = null
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.removeAllViews()
                webView.destroy()
            }
        }
    }

    LaunchedEffect(restart) {
        var current: GitHubAuthorization? = null
        try {
            webView.stopLoading(); webView.clearHistory()
            authorization = null; error = null; handled = false; loading = true; canGoBack = false
            current = coordinator.begin(external = false)
            authorization = current
            webView.loadUrl(current.url)
            awaitCancellation()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { fail(githubAccountError(failure)) }
        finally {
            current?.let { attempt -> withContext(NonCancellable) {
                try { coordinator.cancel(attempt.state) } catch (_: GitHubAccountException) { /* 下次访问时显示存储失败。 */ }
            } }
        }
    }
    Dialog(
        onDismissRequest = { if (!completing) onDismissRequest() },
        properties = DialogProperties(
            securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = !completing,
            dismissOnClickOutside = false,
        ),
    ) {
        KiyoriDialogOwnsScrim()
        BackHandler(enabled = canGoBack && !completing && !handled && !rendererGone) { webView.goBack() }
        val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
        Surface(Modifier.fillMaxSize(), color = mist.backdropTop) {
            CustomScaffold(topBar = {
                Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = mist.chromeFill,
                        scrolledContainerColor = mist.chromeFill,
                    ),
                    title = {
                        Column {
                            Text("登录 GitHub", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (completing) "正在验证账号…" else "github.com · 安全授权",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = { if (!completing) onDismissRequest() },
                            enabled = !completing,
                        ) {
                            Icon(Icons.Outlined.Close, "关闭")
                        }
                    },
                    actions = {
                        KiyoriTopBarActions {
                            KiyoriTopBarIconButton(onClick = { restart++ }, enabled = !completing && !rendererGone) {
                                Icon(Icons.Outlined.Refresh, "重新发起授权")
                            }
                        }
                    },
                )
                HorizontalDivider(thickness = com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, color = mist.chromeHairline)
                }
            }) { padding ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    AnimatedVisibility(
                        visible = loading,
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion),
                    ) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    AnimatedVisibility(
                        visible = error != null,
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion),
                    ) {
                        error?.let { message ->
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                                Text("请重新发起授权，或关闭后选择浏览器。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Button(
                                    onClick = { restart++ },
                                    enabled = !completing && !rendererGone,
                                    shape = KiyoriUiShapes.control,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("重新授权")
                                }
                            }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (!rendererGone) AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}
