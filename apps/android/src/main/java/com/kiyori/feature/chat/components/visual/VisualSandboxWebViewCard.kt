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
import androidx.compose.ui.graphics.luminance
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
import com.kiyori.ui.common.gestures.ownAiContentInteractiveSurface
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

    val isDarkTheme = colorScheme.background.luminance() < 0.5f
    val sandboxDocument =
        remember(htmlBody, textColor, colorScheme, isDarkTheme, allowInlineScripts) {
            buildHardenedSandboxHtmlDocument(
                bodyContent = htmlBody,
                textColor = textColor,
                surfaceColor = colorScheme.surfaceContainerLow,
                primaryColor = colorScheme.primary,
                onPrimaryColor = colorScheme.onPrimary,
                onSurfaceVariantColor = colorScheme.onSurfaceVariant,
                outlineVariantColor = colorScheme.outlineVariant,
                errorColor = colorScheme.error,
                isDark = isDarkTheme,
                allowInlineScripts = allowInlineScripts,
            )
        }

    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp)
                .ownAiContentInteractiveSurface(horizontalGestureOwner, enabled = true),
        shape = KiyoriUiShapes.card,
        color = colorScheme.surfaceContainerLowest,
        border = BorderStroke(0.75.dp, colorScheme.outlineVariant.copy(alpha = 0.35f)),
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

            // 智能手势仲裁：DOWN 时先保护 WebView 内的点击与横向滑块/画布不被外层 Pager 截胡；
            // 一旦识别出明确的竖向滑动（|dy| > touchSlop && |dy| > |dx| * 1.2），立即交还外层聊天列表顺滑滚动。
            setOnTouchListener { view, event ->
                horizontalGestureOwner.updateFromMotionEvent(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        horizontalLocked = false
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = abs(event.x - downX)
                        val dy = abs(event.y - downY)
                        if (!horizontalLocked && dx > touchSlop && dx >= dy) {
                            horizontalLocked = true
                            view.parent?.requestDisallowInterceptTouchEvent(true)
                        } else if (!horizontalLocked && dy > touchSlop && dy > dx * 1.2f) {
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
    isDark: Boolean = false,
    allowInlineScripts: Boolean,
): String {
    fun Color.toHex(): String = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and toArgb())

    // 离线沙箱 CSP：完全封锁外网/外链/弹窗/框架源；内联脚本仅在离线零权限沙箱内运行。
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

    val themeAttr = if (isDark) "dark" else "light"
    val bgHex = if (isDark) "#181818" else "#FFFFFF"
    val fgHex = if (isDark) "#FFFFFF" else "#1A1C1F"
    val cardHex = if (isDark) "#232323" else "#F4F5F7"
    val primaryHex = if (isDark) "#83C3FF" else "#339CFF"
    val primaryFgHex = if (isDark) "#0D0D0D" else "#FFFFFF"
    val accentHex = if (isDark) "#0D273F" else "#E5F2FF"
    val mutedFgRgba = if (isDark) "rgba(255,255,255,0.52)" else "rgba(26,28,31,0.50)"
    val borderRgba = if (isDark) "rgba(255,255,255,0.09)" else "rgba(26,28,31,0.08)"
    val inputRgba = if (isDark) "rgba(255,255,255,0.14)" else "rgba(26,28,31,0.12)"
    val series2Hex = if (isDark) "#F59A56" else "#F3883B"
    val series3Hex = if (isDark) "#74D58B" else "#5DC977"
    val series4Hex = if (isDark) "#F08FC0" else "#EB77B1"
    val series5Hex = if (isDark) "#AA91EF" else "#9B79EC"
    val series6Hex = if (isDark) "#5ACBC2" else "#3AB9B1"

    return """
        <!DOCTYPE html>
        <html data-theme="$themeAttr">
        <head>
            <meta charset="UTF-8">
            <meta http-equiv="Content-Security-Policy" content="$csp">
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <style>
                :root {
                    color-scheme: $themeAttr;
                    --background: $bgHex;
                    --foreground: $fgHex;
                    --card: $cardHex;
                    --card-foreground: $fgHex;
                    --primary: $primaryHex;
                    --primary-foreground: $primaryFgHex;
                    --secondary: ${if (isDark) "rgba(54,54,54,0.96)" else "rgba(255,255,255,0.96)"};
                    --secondary-foreground: $fgHex;
                    --muted: ${if (isDark) "rgba(255,255,255,0.10)" else "rgba(26,28,31,0.08)"};
                    --muted-foreground: $mutedFgRgba;
                    --accent: $accentHex;
                    --accent-foreground: $primaryHex;
                    --destructive: ${if (isDark) "#FF8549" else "#E25507"};
                    --border: $borderRgba;
                    --input: $inputRgba;
                    --ring: $primaryHex;
                    --blue: #339CFF;
                    --orange: ${if (isDark) "#FB6A22" else "#E25507"};
                    --green: ${if (isDark) "#40C977" else "#00A240"};
                    --red: ${if (isDark) "#FF6764" else "#E02E2A"};
                    --purple: ${if (isDark) "#AD7BF9" else "#924FF7"};
                    --yellow: ${if (isDark) "#FFD240" else "#FFC300"};
                    --viz-series-1: $primaryHex;
                    --viz-series-2: $series2Hex;
                    --viz-series-3: $series3Hex;
                    --viz-series-4: $series4Hex;
                    --viz-series-5: $series5Hex;
                    --viz-series-6: $series6Hex;
                    --radius: 8px;
                    --radius-sm: 4px;
                    --radius-md: 6px;
                    --radius-lg: 8px;
                    --radius-2xl: 16px;
                    --radius-full: 9999px;
                    --k-text: ${textColor.toHex()};
                    --k-surface: ${surfaceColor.toHex()};
                    --k-primary: ${primaryColor.toHex()};
                    --k-on-primary: ${onPrimaryColor.toHex()};
                    --k-muted: ${onSurfaceVariantColor.toHex()};
                    --k-outline: ${outlineVariantColor.toHex()};
                    --k-error: ${errorColor.toHex()};
                    --k-radius: 14px;
                }
                * { margin: 0; padding: 0; box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
                body {
                    font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Noto Sans CJK SC', sans-serif;
                    font-size: 15px;
                    line-height: 1.55;
                    color: var(--foreground);
                    background: transparent;
                    padding: 12px 14px;
                    word-wrap: break-word;
                    overflow-x: auto;
                    -webkit-font-smoothing: antialiased;
                }
                a { color: var(--primary); text-decoration: none; }
                .tabular-nums { font-variant-numeric: tabular-nums; }
                .text-muted { color: var(--muted-foreground); }
                .material-symbols-rounded, .material-icons {
                    display: inline-block; font-style: normal; font-weight: 600; font-size: 15px;
                    color: var(--primary); vertical-align: middle;
                }
                .viz-grid, .metric-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); gap: 10px; }
                .card, .metric-card {
                    border: 0; border-radius: var(--radius-2xl); padding: 12px 14px;
                    background: var(--card); color: var(--card-foreground);
                }
                .widget {
                    border-radius: var(--radius-lg); box-shadow: 0 0 0 0.75px var(--border);
                    background: var(--background); color: var(--foreground); overflow: hidden;
                }
                .btn {
                    display: inline-flex; align-items: center; justify-content: center; gap: 4px;
                    min-height: 36px; padding: 0 14px; border-radius: var(--radius-full);
                    border: 1px solid var(--border); background: var(--secondary); color: var(--secondary-foreground);
                    font: inherit; font-size: 14px; cursor: pointer; touch-action: manipulation;
                }
                .btn-primary {
                    background: var(--foreground); color: var(--primary-foreground); border-color: transparent;
                }
                .nav { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
                .nav-link {
                    display: inline-flex; align-items: center; min-height: 34px; padding: 0 12px;
                    border-radius: var(--radius-full); border: 0; background: transparent;
                    color: var(--muted-foreground); font: inherit; font-size: 14px; cursor: pointer;
                }
                .nav-link.active { background: var(--primary); color: #FFFFFF; font-weight: 500; }
                input[type="range"], .form-range {
                    appearance: none; -webkit-appearance: none; width: 100%; height: 36px;
                    background: transparent; outline: none; touch-action: pan-x;
                }
                input[type="range"]::-webkit-slider-runnable-track {
                    height: 2px; border-radius: 9999px; background: var(--input);
                }
                input[type="range"]::-webkit-slider-thumb {
                    -webkit-appearance: none; width: 20px; height: 20px; margin-top: -9px;
                    border-radius: 9999px; background: var(--foreground); border: 0;
                    box-shadow: 0 1px 3px rgba(0,0,0,0.18);
                }
                .badge, .viz-badge {
                    display: inline-flex; align-items: center; padding: 3px 8px;
                    border-radius: var(--radius-sm); font-size: 12px; font-weight: 500;
                    background: var(--muted); color: var(--foreground);
                }
                .progress {
                    width: 100%; height: 8px; border-radius: 9999px;
                    background: var(--muted); overflow: hidden;
                }
                .progress > div, .progress-bar { height: 100%; background: var(--viz-series-1); border-radius: 9999px; }
                table { width: 100%; border-collapse: separate; border-spacing: 0; margin: 6px 0; font-size: 14px; }
                th, td { border-bottom: 1px solid var(--border); padding: 9px 10px; text-align: left; }
                thead th { font-weight: 600; border-bottom-color: var(--input); }
                tbody tr:last-child td { border-bottom: 0; }
            </style>
        </head>
        <body>
            $sanitizedBody
            $resizeObserverScript
        </body>
        </html>
    """.trimIndent()
}
