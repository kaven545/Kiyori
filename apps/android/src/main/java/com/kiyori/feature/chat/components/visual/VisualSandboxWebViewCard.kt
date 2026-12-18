package com.kiyori.feature.chat.components.visual

import android.annotation.SuppressLint
import android.net.Uri
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.RenderProcessSafeWebViewClient
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner
import java.io.ByteArrayInputStream
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.delay

/**
 * Hardened, strictly offline sandboxed WebView container used to safely render legacy `<html>`
 * inline blocks in AI responses.
 *
 * Security & UX guarantees (A07 / BUG-03):
 * - Zero network egress: `blockNetworkLoads = true`, `shouldInterceptRequest` blocks all external
 *   subresources with empty 403 responses, and strict CSP meta tag blocks external scripts/styles/fonts.
 * - Zero popups / storage / file access: `javaScriptCanOpenWindowsAutomatically = false`,
 *   `domStorageEnabled = false`, `allowFileAccess = false`, `allowContentAccess = false`.
 * - Navigation interception: `shouldOverrideUrlLoading` prevents leaving sandbox and forwards
 *   `http`/`https` links safely to `onLinkClick`.
 * - MD3 theme injection: injects Kiyori `MaterialTheme.colorScheme` CSS custom properties and
 *   strips external Google Fonts CDN links.
 * - Smart touch gesture arbitration: vertical scroll is ALWAYS returned to the parent chat list;
 *   horizontal drag only claims touch when `|dx| > |dy|` exceeds touch slop.
 */
@Composable
fun VisualSandboxWebViewCard(
    htmlBody: String,
    rawSource: String = htmlBody,
    title: String = "",
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    allowInlineScripts: Boolean = false,
    enableDialogs: Boolean = true,
    onLinkClick: ((String) -> Unit)? = null,
    minHeight: Dp = 64.dp,
    maxInlineHeight: Dp = 420.dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val reducedMotion = rememberKiyoriReducedMotion()
    var showSource by remember { mutableStateOf(false) }
    var showFullscreen by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1500)
            copiedFeedback = false
        }
    }

    val sandboxDocument =
        remember(htmlBody, textColor, colorScheme, allowInlineScripts) {
            buildHardenedSandboxHtmlDocument(
                bodyContent = htmlBody,
                textColor = textColor,
                surfaceColor = colorScheme.surfaceContainerLow,
                primaryColor = colorScheme.primary,
                onPrimaryColor = colorScheme.onPrimary,
                onSurfaceVariantColor = colorScheme.onSurfaceVariant,
                outlineVariantColor = colorScheme.outlineVariant,
                errorColor = colorScheme.error,
                allowInlineScripts = allowInlineScripts,
            )
        }

    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = KiyoriUiShapes.card,
        color = colorScheme.surfaceContainerLow,
        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (enableDialogs || title.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = title.ifBlank { stringResource(R.string.visual_html_card_label) },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (enableDialogs) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { showSource = !showSource },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Code,
                                    contentDescription = stringResource(R.string.visual_view_source),
                                    tint = if (showSource) colorScheme.primary else colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    context.copyPlainTextToClipboard("Kiyori HTML", rawSource)
                                    copiedFeedback = true
                                },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                                    contentDescription = stringResource(R.string.copy),
                                    tint = if (copiedFeedback) colorScheme.primary else colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = { showFullscreen = true },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Fullscreen,
                                    contentDescription = stringResource(R.string.visual_fullscreen),
                                    tint = colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }

            if (showSource) {
                SelectionContainer {
                    Text(
                        text = rawSource,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                    )
                }
            } else {
                HardenedSandboxWebView(
                    fullHtml = sandboxDocument,
                    allowInlineScripts = allowInlineScripts,
                    onLinkClick = onLinkClick,
                    minHeight = minHeight,
                    maxHeight = maxInlineHeight,
                    reducedMotion = reducedMotion,
                )
            }
        }
    }

    if (showFullscreen && enableDialogs) {
        Dialog(
            onDismissRequest = { showFullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = colorScheme.surface,
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = title.ifBlank { stringResource(R.string.visual_html_card_label) },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { showFullscreen = false }) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.close),
                            )
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = colorScheme.outlineVariant)
                    Box(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        HardenedSandboxWebView(
                            fullHtml = sandboxDocument,
                            allowInlineScripts = allowInlineScripts,
                            onLinkClick = onLinkClick,
                            minHeight = 240.dp,
                            maxHeight = 1600.dp,
                            reducedMotion = reducedMotion,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun HardenedSandboxWebView(
    fullHtml: String,
    allowInlineScripts: Boolean,
    onLinkClick: ((String) -> Unit)?,
    minHeight: Dp,
    maxHeight: Dp,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    var reportedHeightDp by remember { mutableIntStateOf(0) }

    val webView = remember(context, horizontalGestureOwner, allowInlineScripts) {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        var downX = 0f
        var downY = 0f
        var horizontalLocked = false

        WebView(context).apply {
            settings.apply {
                javaScriptEnabled = allowInlineScripts
                javaScriptCanOpenWindowsAutomatically = false
                domStorageEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                blockNetworkLoads = true
                blockNetworkImage = false
                loadWithOverviewMode = false
                useWideViewPort = true
                builtInZoomControls = false
                displayZoomControls = false
                setSupportMultipleWindows(false)
                cacheMode = WebSettings.LOAD_NO_CACHE
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            isVerticalScrollBarEnabled = false

            if (allowInlineScripts) {
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onHeightChanged(heightCssPx: Int) {
                            if (heightCssPx > 0) {
                                post { reportedHeightDp = heightCssPx }
                            }
                        }
                    },
                    "KiyoriSandboxBridge",
                )
            }

            webViewClient =
                object : RenderProcessSafeWebViewClient("VisualSandboxWebView") {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val scheme = request?.url?.scheme?.lowercase(Locale.ROOT)
                        if (scheme == null || scheme == "data" || scheme == "about" || scheme == "blob") {
                            return null
                        }
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            403,
                            "Blocked by Kiyori Sandbox",
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0)),
                        )
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val uri = request?.url ?: return true
                        val scheme = uri.scheme?.lowercase(Locale.ROOT)
                        if ((scheme == "http" || scheme == "https") && onLinkClick != null) {
                            onLinkClick.invoke(uri.toString())
                        }
                        return true
                    }
                }

            // 智能手势仲裁：普通竖向滑动交还外层聊天列表，仅水平手势超过阈值才独占。
            setOnTouchListener { view, event ->
                horizontalGestureOwner.updateFromMotionEvent(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        horizontalLocked = false
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = abs(event.x - downX)
                        val dy = abs(event.y - downY)
                        if (!horizontalLocked && dx > touchSlop && dx > dy * 1.25f) {
                            horizontalLocked = true
                            view.parent?.requestDisallowInterceptTouchEvent(true)
                        } else if (!horizontalLocked && dy > touchSlop) {
                            view.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        horizontalLocked = false
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            try {
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.clearHistory()
                webView.removeAllViews()
                webView.destroy()
            } catch (error: Throwable) {
                AppLogger.e("VisualSandboxWebView", "销毁沙箱 WebView 失败", error)
            }
        }
    }

    LaunchedEffect(webView, fullHtml) {
        webView.loadDataWithBaseURL(null, fullHtml, "text/html", "UTF-8", null)
    }

    val targetHeightModifier =
        if (reportedHeightDp > 0) {
            val clamped = reportedHeightDp.dp.coerceIn(minHeight, maxHeight)
            val animatedHeight by animateDpAsState(
                targetValue = clamped,
                animationSpec = KiyoriMotion.spatialSpringSpec(reducedMotion),
                label = "sandboxWebViewHeight",
            )
            Modifier.height(animatedHeight)
        } else {
            Modifier
        }

    AndroidView(
        modifier = modifier.fillMaxWidth().then(targetHeightModifier),
        factory = { webView },
    )
}

internal fun buildHardenedSandboxHtmlDocument(
    bodyContent: String,
    textColor: Color,
    surfaceColor: Color,
    primaryColor: Color,
    onPrimaryColor: Color,
    onSurfaceVariantColor: Color,
    outlineVariantColor: Color,
    errorColor: Color,
    allowInlineScripts: Boolean,
): String {
    fun Color.toHex(): String = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and toArgb())

    // 静态安全模式禁用所有脚本；即使允许内联脚本也彻底封锁一切网络/外链/弹窗/框架源。
    val csp =
        if (allowInlineScripts) {
            "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:;"
        } else {
            "default-src 'none'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:;"
        }

    // 清理可能残留的外部 <script src=...> / <link href="http...">，确保离线与零外联
    val sanitizedBody =
        bodyContent
            .replace(Regex("""(?is)<script[^>]*\bsrc\s*=[^>]*>.*?</script>"""), "")
            .replace(Regex("""(?is)<link[^>]*\bhref\s*=\s*["']https?://[^>]*>"""), "")
            .let { body ->
                if (allowInlineScripts) body
                else body.replace(Regex("""(?is)<script\b[^>]*>.*?</script>"""), "")
            }

    val resizeObserverScript =
        if (allowInlineScripts) {
            """
            <script>
            (function() {
                function report() {
                    if (window.KiyoriSandboxBridge && document.documentElement) {
                        var h = Math.ceil(Math.max(document.body.scrollHeight, document.documentElement.scrollHeight));
                        window.KiyoriSandboxBridge.onHeightChanged(h);
                    }
                }
                if (typeof ResizeObserver !== 'undefined') {
                    new ResizeObserver(report).observe(document.documentElement);
                }
                window.addEventListener('load', report);
                setTimeout(report, 60);
            })();
            </script>
            """.trimIndent()
        } else {
            ""
        }

    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="UTF-8">
            <meta http-equiv="Content-Security-Policy" content="$csp">
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <style>
                :root {
                    --k-text: ${textColor.toHex()};
                    --k-surface: ${surfaceColor.toHex()};
                    --k-primary: ${primaryColor.toHex()};
                    --k-on-primary: ${onPrimaryColor.toHex()};
                    --k-muted: ${onSurfaceVariantColor.toHex()};
                    --k-outline: ${outlineVariantColor.toHex()};
                    --k-error: ${errorColor.toHex()};
                    --k-radius: 12px;
                }
                * { margin: 0; padding: 0; box-sizing: border-box; }
                body {
                    font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Noto Sans CJK SC', sans-serif;
                    font-size: 14px;
                    line-height: 1.5;
                    color: var(--k-text);
                    background: transparent;
                    padding: 10px 12px;
                    word-wrap: break-word;
                    overflow-x: auto;
                }
                a { color: var(--k-primary); text-decoration: underline; }
                .material-symbols-rounded, .material-icons {
                    display: inline-block;
                    font-style: normal;
                    font-weight: 600;
                    font-size: 15px;
                    color: var(--k-primary);
                    vertical-align: middle;
                }
                .metric-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); gap: 8px; }
                .metric-card, .card {
                    border: 1px solid var(--k-outline);
                    border-radius: var(--k-radius);
                    padding: 10px 12px;
                    background: var(--k-surface);
                }
                .badge {
                    display: inline-block;
                    padding: 2px 8px;
                    border-radius: 999px;
                    font-size: 11px;
                    font-weight: 600;
                    background: var(--k-primary);
                    color: var(--k-on-primary);
                }
                .progress {
                    width: 100%;
                    height: 6px;
                    border-radius: 999px;
                    background: var(--k-outline);
                    overflow: hidden;
                }
                .progress > div {
                    height: 100%;
                    background: var(--k-primary);
                }
                table { width: 100%; border-collapse: collapse; margin: 6px 0; }
                th, td { border: 1px solid var(--k-outline); padding: 6px 8px; text-align: left; }
            </style>
        </head>
        <body>
            $sanitizedBody
            $resizeObserverScript
        </body>
        </html>
    """.trimIndent()
}
