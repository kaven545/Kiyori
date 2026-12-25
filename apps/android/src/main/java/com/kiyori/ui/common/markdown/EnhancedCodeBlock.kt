package com.kiyori.ui.common.markdown

import android.view.MotionEvent
import android.webkit.WebView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.platform.util.RenderProcessSafeWebViewClient
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.gestures.ownAiContentInteractiveSurface
import com.kiyori.ui.common.gestures.rememberAiContentHorizontalGestureOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CodeBlockPreviewType {
    MERMAID,
    HTML
}

internal const val SYNTAX_HIGHLIGHT_CACHE_MAX_ENTRIES = 2_000

/**
 * Thread-safe bounded LRU cache for syntax-highlighted code lines, keyed by normalized language
 * and raw line content. Prevents unbounded memory growth across long conversations while allowing
 * background highlighting on [Dispatchers.Default].
 */
internal class SyntaxHighlightLruCache(
    private val maxEntries: Int = SYNTAX_HIGHLIGHT_CACHE_MAX_ENTRIES,
) {
    private val lock = Any()
    private val cache =
        object : LinkedHashMap<String, AnnotatedString>(64, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, AnnotatedString>?,
            ): Boolean = size > maxEntries.coerceAtLeast(1)
        }

    private fun cacheKey(language: String, line: String): String {
        return "${language.lowercase()}\u0000$line"
    }

    fun get(language: String, line: String): AnnotatedString? {
        val key = cacheKey(language, line)
        synchronized(lock) {
            return cache[key]
        }
    }

    fun put(language: String, line: String, value: AnnotatedString) {
        val key = cacheKey(language, line)
        synchronized(lock) {
            cache[key] = value
        }
    }

    fun getOrPut(
        language: String,
        line: String,
        compute: () -> AnnotatedString,
    ): AnnotatedString {
        get(language, line)?.let { return it }
        val computed = compute()
        put(language, line, computed)
        return computed
    }

    fun getAllCached(lines: List<String>, language: String): List<AnnotatedString>? {
        val out = ArrayList<AnnotatedString>(lines.size)
        synchronized(lock) {
            for (i in lines.indices) {
                val hit = cache[cacheKey(language, lines[i])] ?: return null
                out.add(hit)
            }
        }
        return out
    }

    fun size(): Int = synchronized(lock) { cache.size }

    fun clear() {
        synchronized(lock) {
            cache.clear()
        }
    }
}

internal object SharedSyntaxHighlightCache {
    val lru = SyntaxHighlightLruCache(SYNTAX_HIGHLIGHT_CACHE_MAX_ENTRIES)
}

/**
 * Append-only incremental line splitter for streaming code blocks.
 *
 * When [code] extends the previously seen string (`code.startsWith(previousCode)`), all completed
 * prefix lines are reused directly without scanning or re-allocating historical [String] lines.
 */
internal class IncrementalCodeLineSplitter {
    private class PrefixTailLineList(
        private val prefix: List<String>,
        private val tail: List<String>,
    ) : AbstractList<String>(), RandomAccess {
        override val size: Int get() = prefix.size + tail.size

        override fun get(index: Int): String {
            return when {
                index in prefix.indices -> prefix[index]
                index - prefix.size in tail.indices -> tail[index - prefix.size]
                else -> throw IndexOutOfBoundsException("Index: $index, Size: $size")
            }
        }
    }

    private var previousCode: String = ""
    private var completedPrefixLines: MutableList<String> = ArrayList()
    private var previousLines: List<String> = emptyList()

    var lastReusedPrefixLineCount: Int = 0
        private set

    fun split(code: String): List<String> {
        if (code == previousCode && previousLines.isNotEmpty()) {
            lastReusedPrefixLineCount = previousLines.size
            return previousLines
        }
        if (code.isEmpty()) {
            val emptyResult = listOf("")
            previousCode = ""
            completedPrefixLines = ArrayList()
            previousLines = emptyResult
            lastReusedPrefixLineCount = 0
            return emptyResult
        }

        if (previousCode.isNotEmpty() && code.length > previousCode.length && code.startsWith(previousCode)) {
            val suffixStart = previousCode.length
            val prefixCount = completedPrefixLines.size
            val prevLastLine = previousLines.last()

            // Handle CRLF split cleanly across consecutive streaming chunks.
            val splitSuffixLines =
                if (previousCode.endsWith('\r') && code[suffixStart] == '\n') {
                    val afterLf = code.substring(suffixStart + 1)
                    if (afterLf.isEmpty()) {
                        listOf(prevLastLine)
                    } else {
                        val parsed = afterLf.lines()
                        if (prevLastLine.isEmpty()) {
                            parsed
                        } else {
                            ArrayList<String>(parsed.size).also { list ->
                                list.add(prevLastLine + parsed[0])
                                for (i in 1 until parsed.size) {
                                    list.add(parsed[i])
                                }
                            }
                        }
                    }
                } else {
                    val suffix = code.substring(suffixStart)
                    if (suffix.indexOf('\n') < 0 && suffix.indexOf('\r') < 0) {
                        listOf(prevLastLine + suffix)
                    } else {
                        (prevLastLine + suffix).lines()
                    }
                }

            lastReusedPrefixLineCount = prefixCount
            previousCode = code

            if (splitSuffixLines.size == 1) {
                val result: List<String> =
                    if (prefixCount == 0) {
                        splitSuffixLines
                    } else {
                        PrefixTailLineList(completedPrefixLines, splitSuffixLines)
                    }
                previousLines = result
                return result
            }

            // Commit newly completed lines into a fresh immutable prefix snapshot for future chunks.
            val nextPrefix = ArrayList<String>(prefixCount + splitSuffixLines.size - 1)
            nextPrefix.addAll(completedPrefixLines)
            for (i in 0 until splitSuffixLines.size - 1) {
                nextPrefix.add(splitSuffixLines[i])
            }
            val newTail = listOf(splitSuffixLines.last())
            completedPrefixLines = nextPrefix
            val result: List<String> = PrefixTailLineList(nextPrefix, newTail)
            previousLines = result
            return result
        }

        // Full split on first call or non-append edit.
        val allLines = code.lines()
        val nextPrefix =
            if (allLines.size > 1) {
                ArrayList<String>(allLines.size - 1).also { list ->
                    for (i in 0 until allLines.size - 1) {
                        list.add(allLines[i])
                    }
                }
            } else {
                ArrayList()
            }
        val tail = listOf(allLines.last())
        completedPrefixLines = nextPrefix
        previousCode = code
        lastReusedPrefixLineCount = 0
        val result: List<String> =
            if (nextPrefix.isEmpty()) {
                tail
            } else {
                PrefixTailLineList(nextPrefix, tail)
            }
        previousLines = result
        return result
    }
}

/**
 * 增强型代码块组件
 *
 * 具有以下功能：
 * 1. 代码语法高亮
 * 2. 复制按钮
 * 3. 行号显示
 * 4. 夜间模式风格
 * 5. 行渲染保护（使用key机制避免重复渲染）
 * 6. 记忆优化（减少不必要的重组）
 * 7. 高效处理流式更新
 * 8. Mermaid图表支持
 */
@Composable
fun EnhancedCodeBlock(code: String, language: String = "", modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showCopiedToast by remember { mutableStateOf(false) }
    var autoWrapEnabled by remember { mutableStateOf(true) }
    val markdownRenderMode = LocalMarkdownRenderMode.current
    val preferStreamingBody = markdownRenderMode == MarkdownRenderMode.STREAMING

    // 检测是否为Mermaid代码
    val isMermaid = language.equals("mermaid", ignoreCase = true)

    // 检测是否为HTML代码
    val isHtml = language.equals("html", ignoreCase = true) || language.equals("htm", ignoreCase = true)

    // Mermaid渲染状态：流式结束后默认呈现图表预览（仿 ChatGPT/Codex 体验），用户随时可一键切回源码
    var showRenderedMermaid by remember(isMermaid) { mutableStateOf(isMermaid && !preferStreamingBody) }
    var mermaidUserToggled by remember(isMermaid) { mutableStateOf(false) }
    LaunchedEffect(isMermaid, preferStreamingBody) {
        if (isMermaid && !preferStreamingBody && !mermaidUserToggled) {
            showRenderedMermaid = true
        }
    }

    // HTML预览状态
    var showRenderedHtml by remember { mutableStateOf(false) }

    var showFullscreenPreview by remember { mutableStateOf(false) }
    var fullscreenPreviewType by remember { mutableStateOf<CodeBlockPreviewType?>(null) }

    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val maxScrollableHeight = (windowHeight * 0.5f).coerceIn(240.dp, 560.dp)

    val isPreviewMode = (isMermaid && showRenderedMermaid) || (isHtml && showRenderedHtml)
    val isDarkTheme = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val useLightEditorialCard = isMermaid && !isDarkTheme

    // 处理复制事件
    val handleCopy: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        context.copyPlainTextToClipboard("Kiyori code", code)
        scope.launch {
            showCopiedToast = true
            delay(1500)
            showCopiedToast = false
        }
    }

    // 处理Mermaid渲染切换
    val handleToggleMermaid: () -> Unit = {
        mermaidUserToggled = true
        showRenderedMermaid = !showRenderedMermaid
    }

    // 处理HTML预览切换
    val handleToggleHtml: () -> Unit = { showRenderedHtml = !showRenderedHtml }

    // Mermaid 卡片在浅色模式下采用 ChatGPT/Codex 柔灰卡片风格；普通代码保持深邃画布
    val codeBlockBackground = if (useLightEditorialCard) Color(0xFFF7F8FA) else Color(0xFF14161A)
    val toolbarBackground = if (useLightEditorialCard) Color(0xFFF7F8FA) else Color(0xFF1B1E24)
    val codeBlockBorder = if (useLightEditorialCard) Color(0x181A1C1F) else Color(0xFF2B303B)
    val toolbarContentTint = if (useLightEditorialCard) Color(0xFF525866) else Color(0xFFAAAAAA)

    // 增量拆分代码行：流式追加时复用已完成前缀行对象，避免每 200ms 对整块多 KB 代码调用 code.lines()。
    val lineSplitter = remember { IncrementalCodeLineSplitter() }
    val codeLines = remember(lineSplitter, code) { lineSplitter.split(code) }

    // 静态超长代码 > 28 行默认柔和折叠，仅对可见行做高亮，展开后再异步补齐全文。
    val isLongCollapsibleCode = !preferStreamingBody && codeLines.size > 28
    var longCodeExpanded by remember(codeLines.size, language) { mutableStateOf(false) }
    val visibleLines =
        if (isLongCollapsibleCode && !longCodeExpanded) {
            remember(codeLines) { codeLines.take(20) }
        } else {
            codeLines
        }

    // 流式阶段跳过正则语法高亮；结束后使用有界 LRU 缓存并在 Dispatchers.Default 异步高亮，绝不阻塞主线程。
    val visibleHighlightedLines by
        produceState<List<AnnotatedString>?>(
            initialValue =
                if (preferStreamingBody) {
                    null
                } else {
                    SharedSyntaxHighlightCache.lru.getAllCached(visibleLines, language)
                },
            key1 = visibleLines,
            key2 = language,
            key3 = preferStreamingBody,
        ) {
            if (preferStreamingBody) {
                value = null
                return@produceState
            }
            val cachedAll = SharedSyntaxHighlightCache.lru.getAllCached(visibleLines, language)
            if (cachedAll != null) {
                value = cachedAll
                return@produceState
            }
            value =
                withContext(Dispatchers.Default) {
                    val coroutineCtx = currentCoroutineContext()
                    ArrayList<AnnotatedString>(visibleLines.size).also { out ->
                        visibleLines.forEachIndexed { idx, line ->
                            if ((idx and 31) == 0) {
                                coroutineCtx.ensureActive()
                            }
                            out.add(
                                SharedSyntaxHighlightCache.lru.getOrPut(language, line) {
                                    highlightSyntaxLine(line, language)
                                },
                            )
                        }
                    }
                }
        }

    // 无障碍朗读描述：只朗读块类型
    val accessibilityDesc = if (language.isNotEmpty()) {
        "$language ${stringResource(R.string.code_block)}"
    } else {
        stringResource(R.string.code_block)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .semantics { contentDescription = accessibilityDesc },
        color = codeBlockBackground,
        shape = KiyoriUiShapes.control,
        border = BorderStroke(0.8.dp, codeBlockBorder)
    ) {
        Column {
            // 顶部工具栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(toolbarBackground)
                    .padding(horizontal = 4.dp, vertical = 0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 语言标记（始终保留 leading weight(1f) 占位，避免 language 为空时右侧按钮左偏）
                if (language.isNotEmpty()) {
                    Text(
                        text = if (isMermaid) "Mermaid" else language,
                        style = MaterialTheme.typography.bodySmall,
                        color = toolbarContentTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp, end = 8.dp)
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                // 工具栏按钮（48dp 无障碍触控热区 + 圆形裁剪 + 按压微缩放）
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    // Mermaid渲染按钮（如果是Mermaid图表则显示）
                    if (isMermaid) {
                        CodeBlockToolbarIconButton(
                            onClick = handleToggleMermaid,
                            enabled = !preferStreamingBody,
                            icon = Icons.Default.PlayArrow,
                            contentDescription =
                                if (showRenderedMermaid) stringResource(R.string.common_show_code) else stringResource(R.string.common_render_mermaid),
                            tint =
                                if (preferStreamingBody)
                                    toolbarContentTint.copy(alpha = 0.45f)
                                else if (showRenderedMermaid)
                                    MaterialTheme.colorScheme.primary
                                else toolbarContentTint,
                        )
                    }

                    // HTML预览按钮（如果是HTML则显示）
                    if (isHtml) {
                        CodeBlockToolbarIconButton(
                            onClick = handleToggleHtml,
                            enabled = !preferStreamingBody,
                            icon = Icons.Default.PlayArrow,
                            contentDescription = if (showRenderedHtml) stringResource(R.string.common_show_code) else stringResource(R.string.common_preview_html),
                            tint =
                                if (preferStreamingBody)
                                    toolbarContentTint.copy(alpha = 0.45f)
                                else if (showRenderedHtml)
                                    MaterialTheme.colorScheme.primary
                                else toolbarContentTint,
                        )
                    }

                    if (isPreviewMode) {
                        CodeBlockToolbarIconButton(
                            onClick = {
                                fullscreenPreviewType =
                                    when {
                                        isMermaid && showRenderedMermaid -> CodeBlockPreviewType.MERMAID
                                        isHtml && showRenderedHtml -> CodeBlockPreviewType.HTML
                                        else -> null
                                    }
                                if (fullscreenPreviewType != null) {
                                    showFullscreenPreview = true
                                }
                            },
                            icon = Icons.Default.Fullscreen,
                            contentDescription = stringResource(R.string.common_fullscreen_preview),
                            tint = toolbarContentTint,
                        )
                    }

                    if (!isPreviewMode) {
                        CodeBlockToolbarIconButton(
                            onClick = { autoWrapEnabled = !autoWrapEnabled },
                            icon = Icons.Default.SwapHoriz,
                            contentDescription = if (autoWrapEnabled) stringResource(R.string.common_disable_autowrap) else stringResource(R.string.common_enable_autowrap),
                            tint = if (!autoWrapEnabled) MaterialTheme.colorScheme.primary else toolbarContentTint,
                        )
                    }

                    // 复制按钮（带 1.5s 绿勾微动效反馈 + 触觉反馈）
                    CodeBlockToolbarIconButton(
                        onClick = handleCopy,
                        icon = if (showCopiedToast) Icons.Rounded.Check else Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.common_copy_code),
                        tint = if (showCopiedToast) Color(0xFF0E9F57) else toolbarContentTint,
                    )
                }
            }

            if (isMermaid && showRenderedMermaid) {
                // 渲染Mermaid图表
                MermaidRenderer(code = code, modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp))
            } else if (isHtml && showRenderedHtml) {
                HtmlPreviewRenderer(
                    code = code,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                )
            } else {
                CanvasMonospaceCodeBlockBody(
                    code = code,
                    codeLines = visibleLines,
                    highlightedLines = visibleHighlightedLines,
                    autoWrapEnabled = autoWrapEnabled,
                    maxScrollableHeight = maxScrollableHeight,
                )
                if (isLongCollapsibleCode) {
                    val remainingLines = (codeLines.size - 20).coerceAtLeast(1)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { longCodeExpanded = !longCodeExpanded },
                        color = toolbarBackground,
                    ) {
                        Text(
                            text =
                                if (longCodeExpanded) {
                                    stringResource(R.string.common_collapse)
                                } else {
                                    stringResource(R.string.code_block_expand_remaining_lines, remainingLines)
                                },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            if (showCopiedToast) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    shape = KiyoriUiShapes.extraSmall
                ) {
                    Text(
                        text = stringResource(R.string.common_copied),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }

    if (showFullscreenPreview) {
        Dialog(
            onDismissRequest = {
                showFullscreenPreview = false
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (fullscreenPreviewType) {
                        CodeBlockPreviewType.MERMAID -> MermaidRenderer(code = code, modifier = Modifier.fillMaxSize())
                        CodeBlockPreviewType.HTML -> HtmlPreviewRenderer(code = code, modifier = Modifier.fillMaxSize())
                        null -> Unit
                    }

                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(12.dp)
                            .size(48.dp)
                    ) {
                        IconButton(
                            onClick = { showFullscreenPreview = false },
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.common_exit_fullscreen),
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeBlockToolbarIconButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = Modifier
            .size(48.dp)
            .kiyoriPressScale(interactionSource = interactionSource, enabled = enabled)
            .clip(CircleShape),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
    }
}

internal fun quoteMermaidSourceForJavaScript(source: String): String {
    return buildString(source.length + 2) {
        append('"')
        source.forEach { character ->
            when (character) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '<' -> append("\\u003c")
                '>' -> append("\\u003e")
                '&' -> append("\\u0026")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                else -> {
                    if (character.code < 0x20) {
                        append("\\u")
                        append(character.code.toString(16).padStart(4, '0'))
                    } else {
                        append(character)
                    }
                }
            }
        }
        append('"')
    }
}

internal fun buildMermaidPreviewHtml(code: String, isDark: Boolean = true): String {
    // The caller supplies the already-normalized fenced payload.  Preserve its
    // leading/trailing whitespace so Mermaid receives exactly the same source as
    // the code card and copy action.
    val quotedSource = quoteMermaidSourceForJavaScript(code)
    val bgHex = if (isDark) "#14161A" else "#F7F8FA"
    val btnBg = if (isDark) "#2B303B" else "#FFFFFF"
    val btnFg = if (isDark) "#E6E1E5" else "#1A1C1F"
    val ctrlBg = if (isDark) "rgba(20, 22, 26, 0.80)" else "rgba(255, 255, 255, 0.88)"
    val mermaidInit =
        if (isDark) {
            """
                mermaid.initialize({
                    startOnLoad: false,
                    theme: 'dark',
                    securityLevel: 'loose',
                    flowchart: {
                        htmlLabels: true,
                        useMaxWidth: false,
                        curve: 'basis'
                    }
                });
            """.trimIndent()
        } else {
            """
                mermaid.initialize({
                    startOnLoad: false,
                    theme: 'base',
                    themeVariables: {
                        background: '#F7F8FA',
                        primaryColor: '#E8F3FF',
                        primaryTextColor: '#1A1C1F',
                        primaryBorderColor: '#9BC5FA',
                        lineColor: '#64748B',
                        secondaryColor: '#F1F5F9',
                        tertiaryColor: '#FFFFFF',
                        fontFamily: '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif'
                    },
                    securityLevel: 'loose',
                    flowchart: {
                        htmlLabels: true,
                        useMaxWidth: false,
                        curve: 'basis'
                    }
                });
            """.trimIndent()
        }
    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <title>Mermaid Diagram</title>
            <script src="https://cdn.jsdelivr.net/npm/mermaid@10.6.1/dist/mermaid.min.js"></script>
            <style>
                html, body {
                    width: 100%;
                    height: 100%;
                    margin: 0;
                    overflow: hidden;
                    background: $bgHex;
                }
                #diagram-viewport {
                    position: absolute;
                    inset: 0;
                    overflow: auto;
                    overscroll-behavior: contain;
                    touch-action: pan-x pan-y;
                    -webkit-overflow-scrolling: touch;
                }
                #diagram-wrapper {
                    position: relative;
                    min-width: 100%;
                    min-height: 100%;
                }
                #diagram {
                    position: absolute;
                    display: block;
                    transform-origin: 0 0;
                    font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
                    font-size: 14px;
                }
                #diagram svg {
                    display: block;
                    max-width: none !important;
                }
                #render-error {
                    box-sizing: border-box;
                    padding: 16px;
                    color: #E03E36;
                    white-space: pre-wrap;
                    overflow-wrap: anywhere;
                }
                .zoom-controls {
                    position: fixed;
                    right: 10px;
                    bottom: 10px;
                    z-index: 10;
                    display: flex;
                    flex-direction: column;
                    padding: 4px;
                    border-radius: 10px;
                    background: $ctrlBg;
                    box-shadow: 0 1px 4px rgba(0,0,0,0.10);
                    touch-action: manipulation;
                }
                .zoom-btn {
                    display: flex;
                    align-items: center;
                    justify-content: center;
                    width: 28px;
                    height: 28px;
                    margin: 2px;
                    border: 0;
                    border-radius: 6px;
                    background: $btnBg;
                    color: $btnFg;
                    font-size: 16px;
                }
            </style>
        </head>
        <body>
            <div id="diagram-viewport">
                <div id="diagram-wrapper">
                    <div id="diagram"></div>
                    <div id="render-error" hidden></div>
                </div>
            </div>
            <div class="zoom-controls">
                <button class="zoom-btn" type="button" onclick="zoomBy(0.2)">+</button>
                <button class="zoom-btn" type="button" onclick="zoomBy(-0.2)">−</button>
                <button class="zoom-btn" type="button" onclick="resetZoom()">↺</button>
            </div>
            <script>
                const diagramSource = $quotedSource;
                const viewport = document.getElementById('diagram-viewport');
                const wrapper = document.getElementById('diagram-wrapper');
                const diagram = document.getElementById('diagram');
                const renderError = document.getElementById('render-error');
                const contentPadding = 16;
                let scale = 1.0;
                let baseWidth = 0;
                let baseHeight = 0;

                function applyZoom() {
                    if (baseWidth <= 0 || baseHeight <= 0) return;
                    const scaledWidth = baseWidth * scale;
                    const scaledHeight = baseHeight * scale;
                    const left = Math.max(contentPadding, (viewport.clientWidth - scaledWidth) / 2);
                    const top = Math.max(contentPadding, (viewport.clientHeight - scaledHeight) / 2);
                    diagram.style.left = left + 'px';
                    diagram.style.top = top + 'px';
                    diagram.style.transform = 'scale(' + scale + ')';
                    wrapper.style.width =
                        Math.max(viewport.clientWidth, left + scaledWidth + contentPadding) + 'px';
                    wrapper.style.height =
                        Math.max(viewport.clientHeight, top + scaledHeight + contentPadding) + 'px';
                }

                function setScale(nextScale) {
                    if (baseWidth <= 0 || baseHeight <= 0) return;
                    const oldScale = scale;
                    const oldLeft = parseFloat(diagram.style.left) || contentPadding;
                    const oldTop = parseFloat(diagram.style.top) || contentPadding;
                    const contentCenterX =
                        (viewport.scrollLeft + viewport.clientWidth / 2 - oldLeft) / oldScale;
                    const contentCenterY =
                        (viewport.scrollTop + viewport.clientHeight / 2 - oldTop) / oldScale;
                    scale = Math.min(Math.max(nextScale, 0.5), 3.0);
                    applyZoom();
                    const nextLeft = parseFloat(diagram.style.left) || contentPadding;
                    const nextTop = parseFloat(diagram.style.top) || contentPadding;
                    viewport.scrollTo(
                        nextLeft + contentCenterX * scale - viewport.clientWidth / 2,
                        nextTop + contentCenterY * scale - viewport.clientHeight / 2
                    );
                }

                function zoomBy(delta) {
                    setScale(scale + delta);
                }

                function resetZoom() {
                    setScale(1.0);
                }

                function measureRenderedDiagram() {
                    const svg = diagram.querySelector('svg');
                    if (!svg) {
                        throw new Error('Mermaid did not produce an SVG element.');
                    }
                    const viewBox = svg.viewBox && svg.viewBox.baseVal;
                    const bounds = svg.getBBox();
                    baseWidth = Math.max(
                        1,
                        Math.ceil((viewBox && viewBox.width) || bounds.width || svg.scrollWidth)
                    );
                    baseHeight = Math.max(
                        1,
                        Math.ceil((viewBox && viewBox.height) || bounds.height || svg.scrollHeight)
                    );
                    svg.setAttribute('width', String(baseWidth));
                    svg.setAttribute('height', String(baseHeight));
                    svg.style.width = baseWidth + 'px';
                    svg.style.height = baseHeight + 'px';
                    svg.style.maxWidth = 'none';
                    applyZoom();
                    document.body.dataset.renderState = 'ready';
                }

                function showRenderError(error) {
                    diagram.hidden = true;
                    renderError.hidden = false;
                    renderError.textContent =
                        'Mermaid render failed: ' + (error && error.message ? error.message : String(error));
                    document.body.dataset.renderState = 'error';
                    console.error(error);
                }

                $mermaidInit
                diagram.textContent = diagramSource;
                mermaid.run({ nodes: [diagram] })
                    .then(function() {
                        requestAnimationFrame(function() {
                            try {
                                measureRenderedDiagram();
                            } catch (error) {
                                showRenderError(error);
                            }
                        });
                    })
                    .catch(showRenderError);

                let pinchStartDistance = 0;
                let pinchStartScale = 1.0;
                viewport.addEventListener('touchstart', function(event) {
                    if (event.touches.length === 2) {
                        pinchStartDistance = Math.hypot(
                            event.touches[0].clientX - event.touches[1].clientX,
                            event.touches[0].clientY - event.touches[1].clientY
                        );
                        pinchStartScale = scale;
                        event.preventDefault();
                    }
                }, { passive: false });
                viewport.addEventListener('touchmove', function(event) {
                    if (event.touches.length === 2 && pinchStartDistance > 0) {
                        const distance = Math.hypot(
                            event.touches[0].clientX - event.touches[1].clientX,
                            event.touches[0].clientY - event.touches[1].clientY
                        );
                        setScale(pinchStartScale * distance / pinchStartDistance);
                        event.preventDefault();
                    }
                }, { passive: false });
                viewport.addEventListener('touchend', function(event) {
                    if (event.touches.length < 2) {
                        pinchStartDistance = 0;
                    }
                }, { passive: true });
                window.addEventListener('resize', applyZoom);
            </script>
        </body>
        </html>
    """.trimIndent()
}

/** Mermaid图表渲染组件 */
@Composable
fun MermaidRenderer(code: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val isDark = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()
    val htmlContent = remember(code, isDark) { buildMermaidPreviewHtml(code, isDark = isDark) }

    // 记住WebView实例以便重用
    val webView = remember(context, horizontalGestureOwner) {
        WebView(context).apply {
            // 基本设置
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true // 允许DOM存储
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.loadWithOverviewMode = false
            settings.useWideViewPort = true

            // 禁用WebView内置缩放：Mermaid 使用页面内自定义缩放/拖拽，避免出现二级缩放
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false

            // 设置混合内容模式
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW

            // 设置WebViewClient来拦截事件
            webViewClient =
                object : RenderProcessSafeWebViewClient("MermaidRenderer") {
                    override fun shouldOverrideUrlLoading(
                        view: android.webkit.WebView,
                        request: android.webkit.WebResourceRequest
                    ): Boolean {
                        // 拦截所有URL导航，保持在当前WebView内
                        return true
                    }

                    override fun onPageFinished(view: android.webkit.WebView, url: String) {
                        super.onPageFinished(view, url)
                        // 页面加载完成后，可以在这里执行JavaScript
                        view.evaluateJavascript(
                            """
                        // 防止长按文本选择
                        document.body.style.webkitUserSelect = 'none';
                        document.body.style.userSelect = 'none';
                    """.trimIndent(),
                            null
                        )
                    }
                }

            // 处理触摸事件
            setOnTouchListener { v, event ->
                horizontalGestureOwner.updateFromMotionEvent(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> v.parent.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP -> {
                        v.parent.requestDisallowInterceptTouchEvent(false)
                        v.performClick()
                    }
                    MotionEvent.ACTION_CANCEL -> v.parent.requestDisallowInterceptTouchEvent(false)
                }
                false
            }

            // 设置背景颜色（跟随浅色/深色主题）
            setBackgroundColor(android.graphics.Color.parseColor(if (isDark) "#14161A" else "#F7F8FA"))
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
            } catch (_: Throwable) {
            }
        }
    }

    // 每次代码变化时更新内容
    LaunchedEffect(htmlContent) {
        webView.loadDataWithBaseURL(
            "https://mermaid.js.org/",
            htmlContent,
            "text/html",
            "UTF-8",
            null
        )
    }

    AndroidView(
        factory = { webView },
        update = { view ->
            view.setBackgroundColor(android.graphics.Color.parseColor(if (isDark) "#14161A" else "#F7F8FA"))
        },
        modifier = modifier.ownAiContentInteractiveSurface(horizontalGestureOwner, enabled = true)
    )
}

@Composable
fun HtmlPreviewRenderer(code: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val horizontalGestureOwner = rememberAiContentHorizontalGestureOwner()

    // Keep the same payload used by the code card and copy action; HTML
    // whitespace is part of the caller's already-normalized source.
    val htmlContent = remember(code) { code }

    val webView = remember(context, horizontalGestureOwner) {
        val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        var downX = 0f
        var downY = 0f
        var horizontalLocked = false

        WebView(context).apply {
            // 用户主动开启 HTML 预览时，在严格离线沙箱（零外网/零存储/零文件/零弹窗）下允许内联交互脚本
            settings.javaScriptEnabled = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            settings.allowUniversalAccessFromFileURLs = false
            settings.blockNetworkLoads = true
            settings.setSupportMultipleWindows(false)
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.loadWithOverviewMode = false
            settings.useWideViewPort = true

            webViewClient =
                object : RenderProcessSafeWebViewClient("HtmlPreviewRenderer") {
                    override fun shouldInterceptRequest(
                        view: android.webkit.WebView?,
                        request: android.webkit.WebResourceRequest?
                    ): android.webkit.WebResourceResponse? {
                        val scheme = request?.url?.scheme?.lowercase(java.util.Locale.ROOT)
                        if (scheme == null || scheme == "data" || scheme == "about" || scheme == "blob") {
                            return null
                        }
                        return android.webkit.WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            403,
                            "Blocked by Kiyori HTML Preview Sandbox",
                            emptyMap(),
                            java.io.ByteArrayInputStream(ByteArray(0))
                        )
                    }

                    override fun shouldOverrideUrlLoading(
                        view: android.webkit.WebView,
                        request: android.webkit.WebResourceRequest
                    ): Boolean {
                        return true
                    }
                }

            setBackgroundColor(android.graphics.Color.WHITE)

            setOnTouchListener { v, event ->
                horizontalGestureOwner.updateFromMotionEvent(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                        horizontalLocked = false
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = kotlin.math.abs(event.x - downX)
                        val dy = kotlin.math.abs(event.y - downY)
                        if (!horizontalLocked && dx > touchSlop && dx >= dy) {
                            horizontalLocked = true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        } else if (!horizontalLocked && dy > touchSlop && dy > dx * 1.2f) {
                            v.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        horizontalLocked = false
                        v.parent?.requestDisallowInterceptTouchEvent(false)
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
            } catch (_: Throwable) {
            }
        }
    }

    LaunchedEffect(htmlContent) {
        webView.loadDataWithBaseURL(
            null,
            htmlContent,
            "text/html",
            "UTF-8",
            null
        )
    }

    AndroidView(
        factory = { webView },
        modifier = modifier.ownAiContentInteractiveSurface(horizontalGestureOwner, enabled = true)
    )
}

/** 处理单行代码的语法高亮 */
internal fun highlightSyntaxLine(line: String, language: String): AnnotatedString {
    // 夜间模式语法高亮颜色
    val keywordColor = Color(0xFF569CD6) // 蓝色 - 关键字
    val stringColor = Color(0xFFCE9178) // 橙红色 - 字符串
    val commentColor = Color(0xFF6A9955) // 绿色 - 注释
    val numberColor = Color(0xFFB5CEA8) // 淡绿色 - 数字
    val typeColor = Color(0xFF4EC9B0) // 青色 - 类型
    val functionColor = Color(0xFFDCDCAA) // 黄色 - 函数
    val textColor = Color(0xFFD4D4D4) // 浅灰色 - 普通文本

    return buildAnnotatedString {
        when (language.lowercase()) {
            "kotlin", "java", "swift", "typescript", "javascript", "dart" -> {
                // 关键字列表
                val keywords =
                    setOf(
                        "fun",
                        "val",
                        "var",
                        "class",
                        "interface",
                        "object",
                        "return",
                        "if",
                        "else",
                        "when",
                        "for",
                        "while",
                        "do",
                        "break",
                        "continue",
                        "package",
                        "import",
                        "public",
                        "private",
                        "protected",
                        "internal",
                        "const",
                        "final",
                        "static",
                        "abstract",
                        "override",
                        "suspend",
                        "true",
                        "false",
                        "null",
                        "function",
                        "let",
                        "const",
                        "export",
                        "import",
                        "async",
                        "await",
                        "void",
                        "int",
                        "double"
                    )

                val types =
                    setOf(
                        "String",
                        "Int",
                        "Double",
                        "Float",
                        "Boolean",
                        "List",
                        "Map",
                        "Set",
                        "Array",
                        "Number",
                        "Object",
                        "Promise",
                        "void",
                        "any",
                        "never"
                    )

                // 处理注释行
                if (line.trim().startsWith("//")) {
                    withStyle(SpanStyle(color = commentColor)) { append(line) }
                    return@buildAnnotatedString
                }

                // 处理包含内联注释的行
                val commentIndex = line.indexOf("//")
                if (commentIndex > 0) {
                    // 处理注释前的代码
                    processCodePart(
                        line.substring(0, commentIndex),
                        keywords,
                        types,
                        keywordColor,
                        typeColor,
                        functionColor,
                        stringColor,
                        numberColor,
                        textColor
                    )

                    // 处理注释部分
                    withStyle(SpanStyle(color = commentColor)) {
                        append(line.substring(commentIndex))
                    }
                } else {
                    // 处理完整行的代码
                    processCodePart(
                        line,
                        keywords,
                        types,
                        keywordColor,
                        typeColor,
                        functionColor,
                        stringColor,
                        numberColor,
                        textColor
                    )
                }
            }

            "mermaid" -> {
                // Mermaid语法高亮
                // 关键字列表
                val mermaidKeywords =
                    setOf(
                        "graph",
                        "flowchart",
                        "sequenceDiagram",
                        "classDiagram",
                        "stateDiagram",
                        "pie",
                        "gantt",
                        "journey",
                        "gitGraph",
                        "LR",
                        "RL",
                        "TB",
                        "BT",
                        "TD",
                        "class",
                        "subgraph",
                        "end",
                        "title",
                        "participant",
                        "actor",
                        "note",
                        "activate",
                        "deactivate",
                        "loop",
                        "alt",
                        "else",
                        "opt",
                        "par",
                        "state",
                        "section"
                    )

                // 特殊语法
                val arrows = setOf("-->", "---", "===", "---|", "--o", "--x", "===>", "->", "=>")
                val arrowPattern = arrows.joinToString("|") { Regex.escape(it) }
                val arrowRegex = Regex("(\\s*)(${arrowPattern})(\\s*)")

                // 是否有箭头
                val arrowMatch = arrowRegex.find(line)
                if (arrowMatch != null) {
                    // 处理箭头前的部分
                    val beforeArrow = line.substring(0, arrowMatch.range.first)
                    val arrow = arrowMatch.groupValues[2]
                    val afterArrow = line.substring(arrowMatch.range.last + 1)

                    // 正常文本颜色
                    withStyle(SpanStyle(color = textColor)) { append(beforeArrow) }
                    // 箭头颜色（突出显示）
                    withStyle(SpanStyle(color = functionColor)) { append(arrow) }
                    // 之后的文本
                    withStyle(SpanStyle(color = textColor)) { append(afterArrow) }
                } else if (line.trim().startsWith("%")) {
                    // 注释行
                    withStyle(SpanStyle(color = commentColor)) { append(line) }
                } else {
                    // 检查是否有关键字
                    var hasKeyword = false
                    for (keyword in mermaidKeywords) {
                        if (line.contains(keyword, ignoreCase = true)) {
                            val regex = Regex("\\b$keyword\\b", RegexOption.IGNORE_CASE)
                            val parts = regex.split(line)
                            if (parts.size > 1) {
                                hasKeyword = true
                                append(parts[0])
                                for (i in 1 until parts.size) {
                                    withStyle(SpanStyle(color = keywordColor)) { append(keyword) }
                                    append(parts[i])
                                }
                                break
                            }
                        }
                    }

                    // 如果没有关键字，则使用默认颜色
                    if (!hasKeyword) {
                        withStyle(SpanStyle(color = textColor)) { append(line) }
                    }
                }
            }

            else -> {
                // 对于未知语言，使用默认颜色
                withStyle(SpanStyle(color = textColor)) { append(line) }
            }
        }
    }
}

/** 处理代码段，保留空格和标点符号 */
private fun AnnotatedString.Builder.processCodePart(
    code: String,
    keywords: Set<String>,
    types: Set<String>,
    keywordColor: Color,
    typeColor: Color,
    functionColor: Color,
    stringColor: Color,
    numberColor: Color,
    textColor: Color
) {
    var inString = false
    var currentWord = ""
    var currentStringContent = ""

    fun appendWord() {
        if (currentWord.isEmpty()) return

        when {
            currentWord in keywords ->
                withStyle(SpanStyle(color = keywordColor)) { append(currentWord) }

            currentWord in types -> withStyle(SpanStyle(color = typeColor)) { append(currentWord) }
            currentWord.matches(Regex("[a-zA-Z_][a-zA-Z0-9_]*\\s*\\(")) -> {
                val functionName = currentWord.substring(0, currentWord.indexOfFirst { it == '(' })
                val params = currentWord.substring(functionName.length)
                withStyle(SpanStyle(color = functionColor)) { append(functionName) }
                withStyle(SpanStyle(color = textColor)) { append(params) }
            }

            currentWord.matches(Regex("\\d+(\\.\\d+)?")) ->
                withStyle(SpanStyle(color = numberColor)) { append(currentWord) }

            else -> withStyle(SpanStyle(color = textColor)) { append(currentWord) }
        }
        currentWord = ""
    }

    for (i in code.indices) {
        val c = code[i]

        // 处理字符串
        if (c == '"' || c == '\'') {
            if (!inString) {
                // 开始字符串
                appendWord()
                inString = true
                currentStringContent = c.toString()
            } else {
                // 结束字符串
                currentStringContent += c
                withStyle(SpanStyle(color = stringColor)) { append(currentStringContent) }
                currentStringContent = ""
                inString = false
            }
            continue
        }

        if (inString) {
            currentStringContent += c
            continue
        }

        // 处理非字符串内容
        when {
            c.isLetterOrDigit() || c == '_' -> currentWord += c
            c.isWhitespace() -> {
                appendWord()
                append(c.toString())
            }

            else -> {
                appendWord()
                withStyle(SpanStyle(color = textColor)) { append(c.toString()) }
            }
        }
    }

    // 处理最后一个单词
    appendWord()

    // 如果有未闭合的字符串
    if (currentStringContent.isNotEmpty()) {
        withStyle(SpanStyle(color = stringColor)) { append(currentStringContent) }
    }
}
