package com.kiyori.feature.help.screens

import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.feature.token.webview.WebViewConfig
import com.kiyori.platform.util.RenderProcessSafeWebViewClient
import com.kiyori.ui.components.KiyoriStateMessage

@Composable
fun HelpScreen(onBackPressed: () -> Unit = {}) {
    val context = LocalContext.current
    val reducedMotion = rememberKiyoriReducedMotion()
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val helpUrl = "https://github.com/Kiyori-CN/Kiyori"
    val focusRequester = remember { FocusRequester() }

    // 创建WebView实例
    val webView = remember {
        WebViewConfig.createWebView(context).apply {
            webViewClient = object : RenderProcessSafeWebViewClient("HelpScreen") {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    isLoading = true
                    loadError = null
                }
                
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    isLoading = false
                }
                
                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        isLoading = false
                        loadError = error?.description?.toString()?.takeIf { it.isNotBlank() } ?: helpUrl
                    }
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    // 让WebView处理所有链接
                    return false
                }
            }
        }
    }
    // 确保WebView获取焦点，避免滑动时被父级拦截
    DisposableEffect(webView) {
        webView.post {
            webView.requestFocus()
            webView.requestFocusFromTouch()
        }
        onDispose {
            webView.stopLoading()
            webView.webViewClient = WebViewClient()
            webView.removeAllViews()
            webView.destroy()
        }
    }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        webView.loadUrl(helpUrl)
    }

    BackHandler {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            onBackPressed()
        }
    }

    val mist = kiyoriMistBackdropColors()
    Box(modifier = Modifier.fillMaxSize()) {
        // WebView
        AndroidView(
            factory = { webView },
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusable()
        )

        AnimatedVisibility(
            visible = loadError != null && !isLoading,
            enter = KiyoriMotion.panelEnter(reducedMotion),
            exit = KiyoriMotion.panelExit(reducedMotion),
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .kiyoriMistBackdrop(mist),
                contentAlignment = Alignment.Center,
            ) {
                KiyoriStateMessage(
                    title = stringResource(R.string.common_load_failed),
                    description = loadError.orEmpty(),
                    icon = Icons.Outlined.CloudOff,
                    action = {
                        FilledTonalButton(
                            onClick = {
                                loadError = null
                                isLoading = true
                                webView.reload()
                            },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(stringResource(R.string.toolbox_retry))
                        }
                    },
                )
            }
            }
        }
        
        // 加载指示器
        AnimatedVisibility(
            visible = isLoading,
            enter = KiyoriMotion.panelEnter(reducedMotion),
            exit = KiyoriMotion.panelExit(reducedMotion),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                    .pointerInput(Unit) {},
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(48.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.help_loading_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}
