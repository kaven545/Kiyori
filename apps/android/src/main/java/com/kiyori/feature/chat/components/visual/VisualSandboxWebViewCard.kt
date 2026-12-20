package com.kiyori.feature.chat.components.visual

import android.annotation.SuppressLint
import android.util.JsonReader
import android.util.JsonToken
import androidx.core.view.doOnLayout
import java.io.IOException
import java.io.StringReader
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.kiyori.ui.common.markdown.LocalXmlRenderHostContext
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.platform.util.RenderProcessSafeWebViewClient
import com.kiyori.ui.common.gestures.ownAiContentInteractiveSurface
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner
import java.io.ByteArrayInputStream
import java.util.Locale
import kotlin.math.abs

// An array envelope allows scalars on Android versions that require a container at the root.
internal fun isWidgetState(value: String): Boolean {
    if (value.length !in 1..16384) return false
    return try {
        JsonReader(StringReader("[$value]")).use { reader ->
            reader.beginArray()
            if (!reader.hasNext()) return false
            reader.skipValue()
            if (reader.hasNext()) return false
            reader.endArray()
            reader.peek() == JsonToken.END_DOCUMENT
        }
    } catch (_: IOException) {
        false
    } catch (_: IllegalStateException) {
        false
    }
}

/** One isolated document per card, reparented rather than reloaded when entering a dialog. */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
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
    index: Int = -1,
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val sessions = LocalVisualSessions.current
    val host = LocalXmlRenderHostContext.current
    val occurrence = LocalMessageOccurrence.current
    val session = remember(sessions, host, occurrence, index, rawSource) {
        if (index < 0 || sessions == null) VisualAnswerSession(null)
        else sessions.session(host, occurrence, index, rawSource, null)
    }
    val palette = rememberVisualEditorialPalette()
    val latestLink by rememberUpdatedState(onLinkClick)
    val full = session.fullScreen && enableDialogs
    val showingDialog by rememberUpdatedState(full)
    val isDarkTheme = palette.isDark
    val sandboxDocument =
        remember(session, htmlBody, textColor, colorScheme, isDarkTheme, allowInlineScripts) {
            buildHardenedSandboxHtmlDocument(
                bodyContent = htmlBody,
                savedState = session.widgetState,
                textColor = if (index >= 0) palette.foreground else textColor,
                surfaceColor = palette.canvas,
                primaryColor = palette.primaryBlue,
                onPrimaryColor = palette.onPrimaryBlue,
                onSurfaceVariantColor = palette.mutedForeground,
                outlineVariantColor = colorScheme.outlineVariant,
                errorColor = colorScheme.error,
                isDark = isDarkTheme,
                allowInlineScripts = allowInlineScripts,
            )
        }

    val cardOwner = rememberAiContentHorizontalGestureOwner()
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    var reportedHeightDp by remember(session) { mutableIntStateOf(160) }
    val origin = remember(session, sandboxDocument) { "https://${java.util.UUID.randomUUID()}.kiyori.invalid" }
    val supported = !allowInlineScripts || WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
    var failed by remember(origin) { mutableStateOf(!supported) }
    var terminated by remember(origin) { mutableStateOf(false) }
    val webView = remember(context, horizontalGestureOwner, origin, session) {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        var downX = 0f
        var downY = 0f
        var horizontalLocked = false
        var verticalLocked = false

        WebView(context).apply {
            settings.apply {
                javaScriptEnabled = allowInlineScripts && supported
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

            // Never expose Java objects to generated content. Only accept narrow, bounded UI events
            // from this document's main frame. A new document gets a new opaque random host.
            if (allowInlineScripts && supported) {
                WebViewCompat.addWebMessageListener(this, "VisualEvents", setOf(origin)) { view, message, source, main, _ ->
                    if (!main || source.toString().trimEnd('/') != origin || view !== this ||
                        terminated || message.type != WebMessageCompat.TYPE_STRING) return@addWebMessageListener
                    val payload = message.data ?: return@addWebMessageListener
                    if (payload.length > 16390) return@addWebMessageListener
                    when {
                        payload.startsWith("h:") -> payload.drop(2).toIntOrNull()?.takeIf { it > 0 }?.let {
                            if (!showingDialog) reportedHeightDp = it.coerceAtMost(8192)
                        }
                        payload.startsWith("s:") -> {
                            val candidate = payload.drop(2)
                            if (isWidgetState(candidate)) session.widgetState = candidate
                            else android.util.Log.w("VisualSandbox", "invalid_widget_state")
                        }
                        payload == "error" -> failed = true
                    }
                }
            }

            webViewClient =
                object : RenderProcessSafeWebViewClient("VisualSandboxWebView") {
                    override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                        terminated = true
                        failed = true
                        horizontalGestureOwner.release()
                        return super.onRenderProcessGone(view, detail)
                    }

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
                        if (request.hasGesture() && request.isForMainFrame && (scheme == "http" || scheme == "https")) {
                            latestLink?.invoke(uri.toString())
                        }
                        return true
                    }
                }

            // 智能手势仲裁：DOWN 时先保护 WebView 内的点击与横向滑块/画布不被外层 Pager 截胡；
            // 一旦识别出明确的竖向滑动（|dy| > touchSlop && |dy| >= |dx|），立即交还外层聊天列表顺滑滚动。
            setOnTouchListener { view, event ->
                horizontalGestureOwner.updateFromMotionEvent(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        horizontalLocked = false
                        verticalLocked = false
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = abs(event.x - downX)
                        val dy = abs(event.y - downY)
                        if (!verticalLocked && !horizontalLocked && dx > touchSlop && dx > dy) {
                            horizontalLocked = true
                            view.parent?.requestDisallowInterceptTouchEvent(true)
                        } else if (!horizontalLocked && dy > touchSlop && dy >= dx) {
                            verticalLocked = true
                            view.parent?.requestDisallowInterceptTouchEvent(showingDialog || view.canScrollVertically(if (event.y > downY) -1 else 1))
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        horizontalLocked = false
                        verticalLocked = false
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                    }
                }
                false
            }
        }
    }

    DisposableEffect(webView) {
        if (supported) webView.loadDataWithBaseURL("$origin/", sandboxDocument, "text/html", "UTF-8", null)
        onDispose {
            horizontalGestureOwner.release()
            if (!terminated) {
                terminated = true
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.stopLoading()
                webView.destroy()
            }
        }
    }
    val inlineHeight = reportedHeightDp.dp.coerceIn(minHeight, maxInlineHeight)
    @Composable fun Content(expanded: Boolean) {
        Column(Modifier.fillMaxWidth()) {
            VisualToolbar(title.ifBlank { stringResource(R.string.visual_html_card_label) },
                session.dataVisible, expanded, enableDialogs,
                onSwitch = { session.dataVisible = !session.dataVisible },
                onExpand = { session.fullScreen = !expanded }, source = true,
            ) { rawSource }
            when {
                session.dataVisible -> SelectionContainer {
                    Text(rawSource, Modifier.fillMaxWidth()
                        .then(if (expanded) Modifier else Modifier.heightIn(max = maxInlineHeight))
                        .verticalScroll(rememberScrollState()).padding(16.dp),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                }
                failed -> Text(stringResource(R.string.visual_render_failed), Modifier.padding(16.dp), color = palette.red)
                !expanded && full -> Box(Modifier.height(inlineHeight))
                else -> key(webView) {
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().then(if (expanded) Modifier.weight(1f) else Modifier.height(inlineHeight)),
                        factory = { ctx ->
                            FrameLayout(ctx).apply {
                                (webView.parent as? ViewGroup)?.removeView(webView)
                                addView(webView, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                webView.onResume()
                                if (!expanded && allowInlineScripts && supported) {
                                    val frame = this
                                    frame.doOnLayout {
                                        if (!terminated && !showingDialog && webView.parent === frame && frame.width > 0) {
                                            webView.evaluateJavascript(
                                                "window.dispatchEvent(new Event('kiyori:measure'))",
                                                null,
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        onRelease = { frame ->
                            if (webView.parent === frame) {
                                frame.removeView(webView)
                                if (!terminated) webView.onPause()
                            }
                        },
                    )
                }
            }
        }
    }
    Surface(modifier.fillMaxWidth().padding(vertical = 10.dp).ownAiContentInteractiveSurface(cardOwner, onInteraction = LocalVisualInteractionStart.current),
        shape = EditorialCardShape, color = palette.canvas, border = BorderStroke(1.dp, palette.hairlineBorder)) {
        Content(false)
    }
    if (full) Dialog(onDismissRequest = { session.fullScreen = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = palette.canvas) {
            Box(Modifier.fillMaxSize().safeDrawingPadding()) { Content(true) }
        }
    }
}

internal fun buildHardenedSandboxHtmlDocument(
    bodyContent: String,
    savedState: String = "null",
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
            "default-src 'none'; base-uri 'none'; form-action 'none'; frame-src 'none'; connect-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:;"
        } else {
            "default-src 'none'; base-uri 'none'; form-action 'none'; frame-src 'none'; connect-src 'none'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:;"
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

    val runtime = if (allowInlineScripts) widgetBootstrap(savedState) else ""

    val themeAttr = if (isDark) "dark" else "light"
    val bgHex = surfaceColor.toHex()
    val fgHex = textColor.toHex()
    val cardHex = if (isDark) "#242424" else "#F4F4F4"
    val primaryHex = primaryColor.toHex()
    val primaryFgHex = onPrimaryColor.toHex()
    val accentHex = if (isDark) "#0D273F" else "#E5F2FF"
    val mutedFgRgba = onSurfaceVariantColor.toHex()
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
                    display: flow-root;
                    -webkit-font-smoothing: antialiased;
                }
                a { color: var(--foreground); text-decoration-color: var(--primary); }
                :focus-visible { outline: 2px solid var(--ring); outline-offset: 2px; }
                @media (prefers-reduced-motion: reduce) {
                    *, *::before, *::after { animation: none !important; transition: none !important; }
                }
                [hidden] { display: none !important; }
                button, input, select, textarea { font: inherit; color: inherit; }
                img, svg, canvas { max-width: 100%; }
                .table-responsive { max-width: 100%; overflow-x: auto; }
                .viz-row, .viz-controls { display:flex; gap:12px; align-items:center; flex-wrap:wrap; }
                .viz-controls > label { flex:1 1 140px; min-width:0; }
                .viz-stat-value { font-size:1.45em; font-weight:600; font-variant-numeric:tabular-nums; }
                .text-small { font-size:.86em; }
                .text-end { text-align:end; }
                .btn:active, .nav-link:active { opacity:.72; }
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
                    min-height: 48px; padding: 0 14px; border-radius: var(--radius-full);
                    border: 1px solid var(--border); background: var(--secondary); color: var(--secondary-foreground);
                    font: inherit; font-size: 14px; cursor: pointer; touch-action: manipulation;
                }
                .btn-primary {
                    background: var(--foreground); color: var(--background); border-color: transparent;
                }
                .nav { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
                .nav-link {
                    display: inline-flex; align-items: center; min-height: 48px; padding: 0 12px;
                    border-radius: var(--radius-full); border: 0; background: transparent;
                    color: var(--muted-foreground); font: inherit; font-size: 14px; cursor: pointer;
                }
                .nav-link.active, [role="tab"][aria-selected="true"] { background: var(--muted); color: var(--foreground); font-weight: 500; }
                input[type="range"], .form-range {
                    appearance: none; -webkit-appearance: none; width: 100%; height: 48px;
                    background: transparent; touch-action: pan-y;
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
            $runtime
            $sanitizedBody
        </body>
        </html>
    """.trimIndent()
}
