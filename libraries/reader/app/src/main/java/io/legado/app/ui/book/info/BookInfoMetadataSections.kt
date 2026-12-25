package io.legado.app.ui.book.info

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.legado.app.R
import io.legado.app.data.entities.BaseSource
import io.legado.app.data.entities.BookCharacterProfile
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.SearchBook
import io.legado.app.help.WebCacheManager
import io.legado.app.help.http.handleRenderProcessGone
import io.legado.app.help.webView.WebJsExtensions
import io.legado.app.ui.association.OnLineImportActivity
import io.legado.app.ui.main.homepage.HomepageBookItemUi
import io.legado.app.ui.main.homepage.modules.BannerModule
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.ReaderMistDimensions
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.widget.components.WebViewContainerCompose
import io.legado.app.ui.widget.components.button.series.SmallTonalButton
import io.legado.app.ui.widget.components.card.GlassCard
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.image.cover.buildCoverImageRequest
import io.legado.app.ui.widget.components.text.AnimatedTextLine
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.text.HtmlContent
import io.legado.app.ui.widget.components.text.MarkdownBlock
import io.legado.app.utils.ColorUtils
import io.legado.app.utils.HtmlFormatter
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
internal fun BookInfoSummary(
    book: BookInfoBookUi,
    tocLoadFailed: Boolean,
    accentEmphasisColor: Color,
    onRemarkClick: () -> Unit,
    bookSource: BookSource?,
    onJumpToAnotherApp: (Uri) -> Unit,
    onIntroButtonClick: (name: String, click: String) -> Unit,
    onIntroImageClick: (click: String) -> Unit,
    onIntroImageLongClick: (source: String) -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    val animatedEmphasis by animateColorAsState(
        targetValue = accentEmphasisColor,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "book_info_summary_emphasis",
    )
    val tabularLabelStyle = LegadoTheme.typography.labelMedium.copy(
        fontFeatureSettings = "tnum",
    )
    val sectionBg = if (mistTokens != null) Color.Transparent else LegadoTheme.colorScheme.surface

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(sectionBg)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val statusContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (mistTokens != null) Modifier.padding(14.dp) else Modifier),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AnimatedTextLine(
                    text = stringResource(R.string.toc_s, book.durChapterTitle ?: stringResource(R.string.legado_md3_loading)),
                    style = LegadoTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                AnimatedTextLine(
                    text = stringResource(R.string.lasted_show, book.latestChapterTitle ?: ""),
                    style = LegadoTheme.typography.bodyMedium,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedTextLine(
                        text = stringResource(R.string.read_chapter_total, book.totalChapterNum),
                        style = tabularLabelStyle,
                        color = animatedEmphasis,
                        fontWeight = FontWeight.Bold,
                    )
                    AppText(
                        text = "|",
                        color = LegadoTheme.colorScheme.secondary
                    )
                    AnimatedTextLine(
                        text = when {
                            book.durChapterIndex == 0 && book.durChapterPos == 0 -> stringResource(R.string.is_unread)
                            book.durChapterIndex + 1 == book.totalChapterNum && book.totalChapterNum > 0 -> "已读完"
                            else -> stringResource(R.string.read_chapter_index, book.durChapterIndex + 1)
                        },
                        style = tabularLabelStyle,
                        color = LegadoTheme.colorScheme.secondary,
                    )
                    if (tocLoadFailed) {
                        AppText(
                            text = " · ",
                            color = LegadoTheme.colorScheme.secondary
                        )
                        AnimatedTextLine(
                            text = stringResource(R.string.error_load_toc),
                            style = tabularLabelStyle,
                            color = LegadoTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        if (mistTokens != null) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = ReaderMistDimensions.groupCardRadius,
                containerColor = LegadoTheme.colorScheme.surfaceContainerLow,
            ) {
                statusContent()
            }
        } else {
            statusContent()
        }

        book.remark?.takeIf { it.isNotBlank() }?.let { remark ->
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = if (mistTokens != null) ReaderMistDimensions.controlCardRadius else 12.dp,
                onClick = onRemarkClick,
                containerColor = LegadoTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AnimatedTextLine(
                        text = remark,
                        style = LegadoTheme.typography.labelMediumEmphasized
                    )
                }
            }
        }

        val introContent: @Composable () -> Unit = {
            BookInfoIntro(
                intro = book.intro,
                baseUrl = book.bookUrl
                    .takeIf { it.startsWith("http", true) }
                    ?.substringBefore(","),
                bookSource = bookSource,
                onJumpToAnotherApp = onJumpToAnotherApp,
                onButtonClick = onIntroButtonClick,
                onImageClick = onIntroImageClick,
                onImageLongClick = onIntroImageLongClick,
            )
        }
        if (mistTokens != null) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = ReaderMistDimensions.groupCardRadius,
                containerColor = LegadoTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    introContent()
                }
            }
        } else {
            introContent()
        }
    }
}

/**
 * 上游书籍详情页的简介渲染：
 * - `<useweb>...<` 用 WebView 渲染（注入缓存/书源/Java 桥接 JS，处理 legado/yuedu 等 scheme）
 * - `<usehtml>...<` 用 HTML 渲染（含行内图片/链接/样式）
 * - `<md>...<` 用 Markdown 渲染
 * - 其余纯文本
 */
@Composable
private fun BookInfoIntro(
    intro: String?,
    baseUrl: String?,
    bookSource: BookSource?,
    onJumpToAnotherApp: (Uri) -> Unit,
    onButtonClick: (name: String, click: String) -> Unit,
    onImageClick: (click: String) -> Unit,
    onImageLongClick: (source: String) -> Unit,
) {
    val context = LocalContext.current
    val content = remember(intro) { parseBookInfoIntro(intro) }
    if (content == null) {
        AnimatedTextLine(
            text = stringResource(R.string.intro_show_null),
            style = LegadoTheme.typography.bodyMedium,
        )
        return
    }
    when (val c = content) {
        is BookInfoIntroContent.Web -> BookInfoWebIntro(
            html = c.html,
            baseUrl = baseUrl,
            bookSource = bookSource,
            onJumpToAnotherApp = onJumpToAnotherApp,
        )

        is BookInfoIntroContent.Html -> HtmlContent(
            html = c.html,
            interactive = true,
            onButtonClick = onButtonClick,
            onImageClick = onImageClick,
            onImageLongClick = onImageLongClick,
            imageModel = { imageUrl ->
                buildCoverImageRequest(
                    context = context,
                    data = imageUrl,
                    sourceOrigin = bookSource?.bookSourceUrl,
                    loadOnlyWifi = false,
                )
            },
        )

        is BookInfoIntroContent.Markdown -> MarkdownBlock(
            content = c.markdown,
            imageModel = { imageUrl ->
                buildCoverImageRequest(
                    context = context,
                    data = imageUrl,
                    sourceOrigin = bookSource?.bookSourceUrl,
                    loadOnlyWifi = false,
                )
            },
            onImageClick = onImageClick,
            onImageLongClick = onImageLongClick,
        )

        is BookInfoIntroContent.Plain -> AnimatedTextLine(
            text = c.text,
            style = LegadoTheme.typography.bodyMedium,
        )
    }
}

private sealed interface BookInfoIntroContent {
    data class Web(val html: String) : BookInfoIntroContent
    data class Html(val html: String) : BookInfoIntroContent
    data class Markdown(val markdown: String) : BookInfoIntroContent
    data class Plain(val text: String) : BookInfoIntroContent
}

/**
 * 解析简介前缀，与上游 showBookIntro 一致：
 * 前缀 `<useweb>`/`<usehtml>`/`<md>`（忽略大小写）后直到最后一个 `<` 之间的内容为待渲染文本；
 * 前缀残缺时按纯文本回退。
 */
private fun parseBookInfoIntro(intro: String?): BookInfoIntroContent? {
    if (intro.isNullOrBlank()) return null
    return when {
        intro.startsWith("<useweb>", ignoreCase = true) -> {
            val lastIndex = intro.lastIndexOf("<")
            if (lastIndex < 8) {
                BookInfoIntroContent.Plain(HtmlFormatter.formatDisplayText(intro))
            } else {
                BookInfoIntroContent.Web(intro.substring(8, lastIndex))
            }
        }

        intro.startsWith("<usehtml>", ignoreCase = true) -> {
            val lastIndex = intro.lastIndexOf("<")
            if (lastIndex < 9) {
                BookInfoIntroContent.Plain(HtmlFormatter.formatDisplayText(intro))
            } else {
                BookInfoIntroContent.Html(intro.substring(9, lastIndex))
            }
        }

        intro.startsWith("<md>", ignoreCase = true) -> {
            val lastIndex = intro.lastIndexOf("<")
            if (lastIndex < 4) {
                BookInfoIntroContent.Plain(HtmlFormatter.formatDisplayText(intro))
            } else {
                BookInfoIntroContent.Markdown(intro.substring(4, lastIndex))
            }
        }

        else -> BookInfoIntroContent.Plain(HtmlFormatter.formatDisplayText(intro))
    }
}

/**
 * `<useweb>` 简介：用 WebView 渲染，注入与上游一致的 JS 桥接
 * （WebCacheManager 缓存、书源对象、WebJsExtensions），
 * 并处理 legado/yuedu scheme（导入）与其他 scheme（确认后跳转）。
 */
@Composable
private fun BookInfoWebIntro(
    html: String,
    baseUrl: String?,
    bookSource: BookSource?,
    onJumpToAnotherApp: (Uri) -> Unit,
) {
    val context = LocalContext.current
    val pageHeight = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp()
    }.coerceAtLeast(320.dp)
    val textColor = LegadoTheme.colorScheme.onSurface
    val textColorHex = remember(textColor) {
        ColorUtils.intToString(textColor.toArgb())
    }
    val wrappedHtml = remember(html, textColorHex) {
        buildBookInfoWebIntroHtml(html, textColorHex)
    }
    val loadKey = remember(baseUrl, wrappedHtml) { "${baseUrl.orEmpty()}\n$wrappedHtml" }
    val contentHeightState = remember(loadKey) { mutableStateOf<Dp?>(null) }
    val loadedKeyState = remember { mutableStateOf<String?>(null) }
    val isCurrentLoad = { loadedKeyState.value == loadKey }
    val jumpToAnotherApp by rememberUpdatedState(onJumpToAnotherApp)
    val pendingCssHeightState = remember(loadKey) { mutableStateOf<Float?>(null) }
    val onCssHeight: (Float) -> Unit = { cssHeight ->
        if (contentHeightState.value == null) {
            contentHeightState.value = cssHeight.dp
        } else {
            pendingCssHeightState.value = cssHeight
        }
    }
    LaunchedEffect(pendingCssHeightState.value) {
        val cssHeight = pendingCssHeightState.value ?: return@LaunchedEffect
        delay(400)
        val next = cssHeight.dp
        val current = contentHeightState.value
        if (current == null || abs(current.value - next.value) > 8f) {
            contentHeightState.value = next
        }
    }
    key(bookSource?.bookSourceUrl) {
        WebViewContainerCompose(
            modifier = Modifier
                .fillMaxWidth()
                .height(contentHeightState.value ?: pageHeight),
            createWebView = { ctx ->
                createBookInfoWebIntroWebView(ctx, bookSource)
            },
            update = { webView ->
                if (loadedKeyState.value != loadKey) {
                    loadedKeyState.value = loadKey
                    webView.webViewClient = buildBookInfoWebIntroClient(
                        context = context,
                        isCurrentLoad = isCurrentLoad,
                        onCssHeight = onCssHeight,
                        onJumpToAnotherApp = { jumpToAnotherApp(it) },
                    )
                    webView.setOnTouchListener { _, event ->
                        if (
                            event.action == MotionEvent.ACTION_UP ||
                            event.action == MotionEvent.ACTION_CANCEL
                        ) {
                            scheduleBookInfoWebIntroHeightMeasure(
                                webView = webView,
                                isCurrentLoad = isCurrentLoad,
                                onCssHeight = onCssHeight,
                                delays = bookInfoWebIntroTouchMeasureDelays,
                            )
                        }
                        false
                    }
                    webView.stopLoading()
                    webView.loadDataWithBaseURL(baseUrl, wrappedHtml, "text/html", "utf-8", baseUrl)
                }
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createBookInfoWebIntroWebView(context: Context, bookSource: BookSource?): WebView =
    WebView(context).apply {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = true
            blockNetworkImage = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            mediaPlaybackRequiresUserGesture = false
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
        }
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        webChromeClient = buildBookInfoWebChromeClient()
        addJavascriptInterface(WebCacheManager, WebJsExtensions.nameCache)
        bookSource?.let { source ->
            addJavascriptInterface(source as BaseSource, WebJsExtensions.nameSource)
            addJavascriptInterface(
                WebJsExtensions(source, null, this),
                WebJsExtensions.nameJava
            )
        }
    }

private fun buildBookInfoWebIntroHtml(html: String, textColorHex: String): String = """
    <html>
    <head>
      <meta name="viewport" content="width=device-width, initial-scale=1">
      <style>
        html, body {
          background: transparent !important;
          color: $textColorHex;
          margin: 0;
          padding: 0;
          font-size: 14px;
          line-height: 1.7;
          word-break: break-word;
          -webkit-user-select: text !important;
          user-select: text !important;
        }
        body * {
          -webkit-user-select: text !important;
          user-select: text !important;
        }
        img, video, iframe {
          max-width: 100%;
          height: auto;
        }
      </style>
    </head>
    <body>$html</body>
    </html>
""".trimIndent()

@SuppressLint("MissingOnRenderProcessGone")
private fun buildBookInfoWebIntroClient(
    context: Context,
    isCurrentLoad: () -> Boolean,
    onCssHeight: (Float) -> Unit,
    onJumpToAnotherApp: (Uri) -> Unit,
): WebViewClient = object : WebViewClient() {

    private val injectionString = WebJsExtensions.getInjectionString

    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?,
    ): Boolean {
        val url = request?.url ?: return super.shouldOverrideUrlLoading(view, request)
        return when (url.scheme) {
            "http", "https" -> false
            "legado", "yuedu" -> {
                context.startActivity(
                    Intent(context, OnLineImportActivity::class.java).apply {
                        data = url
                    }
                )
                true
            }

            else -> {
                onJumpToAnotherApp(url)
                true
            }
        }
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean =
        view.handleRenderProcessGone()

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        view?.let { runCatching { it.evaluateJavascript(injectionString, null) } }
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        val webView = view ?: return
        runCatching { webView.evaluateJavascript(injectionString, null) }
        scheduleBookInfoWebIntroHeightMeasure(
            webView = webView,
            isCurrentLoad = isCurrentLoad,
            onCssHeight = onCssHeight,
            delays = bookInfoWebIntroPageLoadMeasureDelays,
        )
    }
}

@SuppressLint("SetJavaScriptEnabled", "MissingOnRenderProcessGone")
private fun buildBookInfoWebChromeClient(): WebChromeClient = object : WebChromeClient() {

    override fun onCreateWindow(
        view: WebView?,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message?,
    ): Boolean {
        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
        val host = view ?: return false
        val popup = WebView(host.context).apply {
            settings.javaScriptEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail,
                ): Boolean = view.handleRenderProcessGone()

                override fun shouldOverrideUrlLoading(
                    popupView: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    request?.url?.let { host.loadUrl(it.toString()) }
                    popupView?.post { popupView.destroy() }
                    return true
                }
            }
        }
        transport.webView = popup
        resultMsg.sendToTarget()
        return true
    }
}

private val bookInfoWebIntroPageLoadMeasureDelays = longArrayOf(0L, 120L, 360L, 720L, 1200L)

private val bookInfoWebIntroTouchMeasureDelays = longArrayOf(120L, 360L, 720L)

private val bookInfoWebIntroHeightJs = """
    (function() {
      var body = document.body;
      var doc = document.documentElement;
      var bottom = 0;
      if (body) {
        Array.prototype.forEach.call(body.children || [], function(el) {
          var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
          if (style && (style.display === 'none' || style.visibility === 'hidden')) return;
          var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
          if (!rect) return;
          bottom = Math.max(bottom, rect.bottom + window.pageYOffset);
        });
      }
      var documentHeight = Math.max(
        body ? body.scrollHeight || 0 : 0,
        body ? body.offsetHeight || 0 : 0,
        doc ? doc.scrollHeight || 0 : 0,
        doc ? doc.offsetHeight || 0 : 0
      );
      return bottom > 1 ? bottom : documentHeight;
    })();
""".trimIndent()

private fun scheduleBookInfoWebIntroHeightMeasure(
    webView: WebView,
    isCurrentLoad: () -> Boolean,
    onCssHeight: (Float) -> Unit,
    delays: LongArray,
) {
    if (!isCurrentLoad()) return
    delays.forEach { delayMillis ->
        webView.postDelayed({
            if (!isCurrentLoad() || webView.handler == null || !webView.isAttachedToWindow) {
                return@postDelayed
            }
            runCatching {
                webView.evaluateJavascript(bookInfoWebIntroHeightJs) { result ->
                    if (!isCurrentLoad()) return@evaluateJavascript
                    val cssHeight = result?.trim()?.trim('"')?.toFloatOrNull()
                        ?: return@evaluateJavascript
                    if (cssHeight > 1f) {
                        onCssHeight(cssHeight)
                    }
                }
            }
        }, delayMillis)
    }
}

@Composable
internal fun RelatedBooksBanner(
    title: String,
    books: ImmutableList<SearchBook>,
    onBookClick: (SearchBook, String?) -> Unit,
    onMoreClick: () -> Unit,
    showMore: Boolean = true,
) {
    val bannerBooks = remember(books) {
        books.map { HomepageBookItemUi(book = it) }.toImmutableList()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
    ) {
        if (title.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppText(
                    text = title,
                    style = LegadoTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (showMore) {
                    SmallTonalButton(
                        onClick = onMoreClick,
                        icon = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = stringResource(R.string.a11y_related_books_more, title),
                    )
                }
            }
        }
        BannerModule(
            books = bannerBooks,
            onClick = onBookClick,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
    }
}

@Composable
internal fun BookInfoCharacters(
    characters: ImmutableList<BookInfoCharacterUi>,
    onCharacterClick: (String) -> Unit,
    onNetworkClick: () -> Unit,
    onViewAllClick: () -> Unit,
    onKnowledgeClick: () -> Unit,
    onEventsClick: () -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    val sectionBg = if (mistTokens != null) Color.Transparent else LegadoTheme.colorScheme.surface
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(sectionBg)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppText(
                text = stringResource(R.string.book_info_knowledge),
                style = LegadoTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            SmallTonalButton(
                onClick = onViewAllClick,
                icon = Icons.AutoMirrored.Outlined.FormatListBulleted,
                contentDescription = stringResource(R.string.book_characters),
            )
            Spacer(modifier = Modifier.width(4.dp))
            SmallTonalButton(
                onClick = onNetworkClick,
                icon = Icons.Default.Group,
                contentDescription = stringResource(R.string.character_network),
            )
            Spacer(modifier = Modifier.width(4.dp))
            SmallTonalButton(
                onClick = onKnowledgeClick,
                icon = Icons.Default.Book,
                contentDescription = stringResource(R.string.book_knowledge),
            )
            Spacer(modifier = Modifier.width(4.dp))
            SmallTonalButton(
                onClick = onEventsClick,
                icon = Icons.Default.Timeline,
                contentDescription = stringResource(R.string.plot_events),
            )
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = characters,
                key = { it.id },
                contentType = { "character_card" },
            ) { character ->
                CharacterEntryCard(
                    character = character,
                    onClick = { onCharacterClick(character.id) },
                )
            }
        }
    }
}

@Composable
private fun CharacterEntryCard(
    character: BookInfoCharacterUi,
    onClick: () -> Unit,
) {
    val avatarLoadFailed = remember(character.avatarUri) { mutableStateOf(false) }
    val roleDisplayName = when (character.role) {
        BookCharacterProfile.ROLE_MALE_LEAD -> stringResource(R.string.role_male_lead)
        BookCharacterProfile.ROLE_FEMALE_LEAD -> stringResource(R.string.role_female_lead)
        BookCharacterProfile.ROLE_MALE_SUPPORTING -> stringResource(R.string.role_male_supporting)
        BookCharacterProfile.ROLE_FEMALE_SUPPORTING -> stringResource(R.string.role_female_supporting)
        else -> ""
    }

    GlassCard(
        modifier = Modifier.width(160.dp),
        onClick = onClick,
        containerColor = LegadoTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(LegadoTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!character.avatarUri.isNullOrBlank() && !avatarLoadFailed.value) {
                        AsyncImage(
                            model = character.avatarUri,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop,
                            onError = { avatarLoadFailed.value = true },
                        )
                    } else {
                        AppIcon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = LegadoTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    AnimatedTextLine(
                        text = character.name,
                        style = LegadoTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                    if (roleDisplayName.isNotBlank()) {
                        AnimatedTextLine(
                            text = roleDisplayName,
                            style = LegadoTheme.typography.labelSmall,
                            color = LegadoTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (character.tags.isNotBlank()) {
                AnimatedTextLine(
                    text = character.tags,
                    style = LegadoTheme.typography.labelSmall,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun BookInfoKnowledge(
    entries: ImmutableList<BookInfoKnowledgeUi>,
    onViewAllClick: () -> Unit,
) {
    if (entries.isEmpty()) return
    val mistTokens = rememberReaderMistTokens()
    val sectionBg = if (mistTokens != null) Color.Transparent else LegadoTheme.colorScheme.surface
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(sectionBg)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppText(
                text = stringResource(R.string.book_knowledge),
                style = LegadoTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            SmallTonalButton(
                onClick = onViewAllClick,
                icon = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = stringResource(R.string.view_all),
            )
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = entries,
                key = { it.id },
                contentType = { "knowledge_card" },
            ) { entry ->
                KnowledgeInfoCard(
                    title = entry.title,
                    summary = entry.summary,
                )
            }
        }
    }
}

@Composable
private fun KnowledgeInfoCard(
    title: String,
    summary: String,
) {
    GlassCard(
        modifier = Modifier.width(140.dp),
        containerColor = LegadoTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AnimatedTextLine(
                text = title,
                style = LegadoTheme.typography.titleSmall,
                maxLines = 1,
            )
            AnimatedTextLine(
                text = summary.ifBlank { stringResource(R.string.knowledge_content) },
                style = LegadoTheme.typography.bodySmall,
                color = LegadoTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

@Composable
internal fun BookInfoEvents(
    events: ImmutableList<BookInfoEventUi>,
    onViewAllClick: () -> Unit,
) {
    if (events.isEmpty()) return
    val mistTokens = rememberReaderMistTokens()
    val sectionBg = if (mistTokens != null) Color.Transparent else LegadoTheme.colorScheme.surface
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(sectionBg)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppText(
                text = stringResource(R.string.plot_events),
                style = LegadoTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            SmallTonalButton(
                onClick = onViewAllClick,
                icon = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = stringResource(R.string.view_all),
            )
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = events,
                key = { it.id },
                contentType = { "event_card" },
            ) { event ->
                EventInfoCard(
                    title = listOfNotNull(
                        event.characterName.takeIf { it.isNotBlank() },
                        event.chapterTitle.takeIf { it.isNotBlank() },
                    ).joinToString(" · ").ifBlank { stringResource(R.string.event_detail) },
                    content = event.content,
                )
            }
        }
    }
}

@Composable
private fun EventInfoCard(
    title: String,
    content: String,
) {
    GlassCard(
        modifier = Modifier.width(160.dp),
        containerColor = LegadoTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AnimatedTextLine(
                text = title,
                style = LegadoTheme.typography.titleSmall,
                maxLines = 1,
            )
            AnimatedTextLine(
                text = content.ifBlank { stringResource(R.string.event_content) },
                style = LegadoTheme.typography.bodySmall,
                color = LegadoTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}
