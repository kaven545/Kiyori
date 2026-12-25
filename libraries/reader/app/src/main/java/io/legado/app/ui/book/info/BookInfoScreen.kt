package io.legado.app.ui.book.info

import android.net.Uri
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import io.legado.app.R
import io.legado.app.data.entities.BookGroup
import io.legado.app.help.coil.CoverExtras
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.ThemeResolver
import io.legado.app.ui.theme.rememberImageSeedColor
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.widget.components.AppPullToRefresh
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.icon.AppIcon
import io.legado.app.ui.widget.components.image.cover.usesDefaultBookCover
import io.legado.app.ui.widget.components.privacy.PrivateLockedHint
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.M3GlassScrollBehavior
import io.legado.app.ui.widget.components.topbar.MiuixGlassScrollBehavior
import io.legado.app.utils.openUrl
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import kotlin.math.max
import kotlin.math.min
import io.legado.app.model.BookCover as BookCoverModel

/**
 * 书籍详情页的局部封面取色结果。
 * 严禁通过 staticCompositionLocalOf 覆写整棵 ColorScheme（400ms 逐帧动画会引发整页反复重排）；
 * 仅在背景氛围渐变、局部强调色和主阅读 FAB 上做轻量的局部色彩平滑过渡。
 */
@Immutable
internal data class BookInfoCoverAccent(
    val backdropTint: Color,
    val emphasisColor: Color,
    val fabContainerColor: Color,
    val fabContentColor: Color,
)

internal fun resolveBookInfoCoverAccent(
    seedColor: Color?,
    fallbackPrimary: Color,
    fallbackContainer: Color,
    fallbackOnContainer: Color,
    fallbackBackdropTint: Color,
    isDark: Boolean,
): BookInfoCoverAccent {
    if (seedColor == null || seedColor == Color.Unspecified) {
        return BookInfoCoverAccent(
            backdropTint = fallbackBackdropTint,
            emphasisColor = fallbackPrimary,
            fabContainerColor = fallbackContainer,
            fabContentColor = fallbackOnContainer,
        )
    }
    val backdropTint = lerp(fallbackBackdropTint, seedColor, 0.42f)
    val emphasisColor = lerp(fallbackPrimary, seedColor, if (isDark) 0.28f else 0.35f)
    val candidateContainer = lerp(fallbackContainer, seedColor, if (isDark) 0.32f else 0.24f)
    val darkInk = Color(0xFF0B152D)
    val lightInk = Color.White
    val candidateContent = if (contrastRatio(lightInk, candidateContainer) >= contrastRatio(darkInk, candidateContainer)) {
        lightInk
    } else {
        darkInk
    }
    return if (contrastRatio(candidateContent, candidateContainer) >= 4.5f) {
        BookInfoCoverAccent(
            backdropTint = backdropTint,
            emphasisColor = emphasisColor,
            fabContainerColor = candidateContainer,
            fabContentColor = candidateContent,
        )
    } else {
        BookInfoCoverAccent(
            backdropTint = backdropTint,
            emphasisColor = emphasisColor,
            fabContainerColor = fallbackContainer,
            fabContentColor = fallbackOnContainer,
        )
    }
}

private fun contrastRatio(foreground: Color, background: Color): Float {
    val l1 = foreground.luminance()
    val l2 = background.luminance()
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return (lighter + 0.05f) / (darker + 0.05f)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookInfoScreen(
    state: BookInfoUiState,
    groups: ImmutableList<BookGroup>,
    onIntent: (BookInfoIntent) -> Unit,
    onBack: () -> Unit,
    onOpenExplore: (title: String, url: String) -> Unit = { _, _ -> },
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    sharedCoverKey: String? = null,
) {
    val waitForSharedTransition = sharedCoverKey != null && animatedVisibilityScope != null
    val transition = animatedVisibilityScope?.transition
    val transitionSettled = transition?.let {
        it.currentState == EnterExitState.Visible &&
            it.targetState == EnterExitState.Visible &&
            !it.isRunning
    } == true
    val sharedTransitionFinished = !waitForSharedTransition || transitionSettled
    var canApplyCoverTheme by remember(
        sharedCoverKey,
        state.book?.bookUrl,
        waitForSharedTransition,
    ) {
        mutableStateOf(!waitForSharedTransition)
    }
    LaunchedEffect(sharedTransitionFinished) {
        if (sharedTransitionFinished) {
            canApplyCoverTheme = true
        }
    }
    val initiallyUsesDefaultCover = state.book?.let { usesDefaultBookCover(it.coverPath) } ?: true
    var usesDefaultCover by remember(
        state.book?.bookUrl,
        state.book?.coverPath,
        initiallyUsesDefaultCover,
    ) {
        mutableStateOf(initiallyUsesDefaultCover)
    }
    val backdropStyle = state.book?.let {
        resolveBookInfoBackdropStyle(
            book = it,
            usesDefaultCover = usesDefaultCover,
            defaultCoverBackground = state.bookInfoDefaultCoverBackground,
            networkCoverBackground = state.bookInfoNetworkCoverBackground,
        )
    }
    val coverSeedColor = rememberBookInfoCoverSeedColor(
        book = state.book,
        enabled = backdropStyle?.showCover == true,
        usesDefaultCover = usesDefaultCover,
        followCoverColor = state.bookInfoFollowCoverColor,
        defaultCover = state.defaultCover,
        defaultCoverDark = state.defaultCoverDark,
        loadCoverOnlyOnWifi = state.loadCoverOnlyOnWifi,
    )
    val effectiveSeedColor = coverSeedColor.takeIf {
        canApplyCoverTheme && backdropStyle?.showCover == true
    }
    val scheme = LegadoTheme.colorScheme
    val isDark = LegadoTheme.isDark
    val coverAccent = remember(
        effectiveSeedColor,
        scheme.primary,
        scheme.primaryContainer,
        scheme.onPrimaryContainer,
        scheme.secondaryContainer,
        isDark,
    ) {
        resolveBookInfoCoverAccent(
            seedColor = effectiveSeedColor,
            fallbackPrimary = scheme.primary,
            fallbackContainer = scheme.primaryContainer,
            fallbackOnContainer = scheme.onPrimaryContainer,
            fallbackBackdropTint = scheme.secondaryContainer,
            isDark = isDark,
        )
    }

    BookInfoScreenContent(
        state = state,
        groups = groups,
        onIntent = onIntent,
        onBack = onBack,
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        sharedCoverKey = sharedCoverKey,
        backdropStyle = backdropStyle,
        usesDefaultCover = usesDefaultCover,
        coverAccent = coverAccent,
        onOpenExplore = onOpenExplore,
        onNetworkCoverLoadError = { failedCoverPath ->
            if (failedCoverPath == state.book?.coverPath) {
                usesDefaultCover = true
            }
        },
    )

    BookInfoPrivatePasswordDialog(
        show = state.showPrivatePasswordDialog,
        onIntent = onIntent,
    )
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalSharedTransitionApi::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
private fun BookInfoScreenContent(
    state: BookInfoUiState,
    groups: ImmutableList<BookGroup>,
    onIntent: (BookInfoIntent) -> Unit,
    onBack: () -> Unit,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    sharedCoverKey: String?,
    backdropStyle: BookInfoBackdropStyle?,
    usesDefaultCover: Boolean,
    coverAccent: BookInfoCoverAccent,
    onNetworkCoverLoadError: (String?) -> Unit,
    onOpenExplore: (title: String, url: String) -> Unit,
) {
    val isMiuix = ThemeResolver.isMiuixEngine(LegadoTheme.composeEngine)
    val mistTokens = rememberReaderMistTokens()
    val scrollBehavior = if (isMiuix) {
        MiuixGlassScrollBehavior(MiuixScrollBehavior())
    } else {
        M3GlassScrollBehavior(TopAppBarDefaults.exitUntilCollapsedScrollBehavior())
    }
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val jumpToAnotherAppMessage = stringResource(R.string.jump_to_another_app)
    val confirmLabel = stringResource(R.string.legado_md3_confirm)
    val readingLabel = stringResource(R.string.reading)
    val jumpToAnotherApp: (Uri) -> Unit = { uri ->
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = jumpToAnotherAppMessage,
                actionLabel = confirmLabel,
            )
            if (result == SnackbarResult.ActionPerformed) {
                context.openUrl(uri)
            }
        }
    }
    val animatedFabContainer by animateColorAsState(
        targetValue = coverAccent.fabContainerColor,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "book_info_fab_container",
    )
    val animatedFabContent by animateColorAsState(
        targetValue = coverAccent.fabContentColor,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "book_info_fab_content",
    )

    AppScaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            BookInfoTransparentTopAppBar(
                state = state,
                onMenuAction = { onIntent(BookInfoIntent.MenuAction(it)) },
                onBackPressed = onBack,
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        floatingActionButton = {
            // 未验证时不提供"直接开始阅读"的入口，避免绕过验证
            if (!state.privateLocked) {
                ExtendedFloatingActionButton(
                    onClick = { onIntent(BookInfoIntent.ReadClick) },
                    modifier = Modifier.semantics {
                        contentDescription = readingLabel
                    },
                    containerColor = animatedFabContainer,
                    contentColor = animatedFabContent,
                    icon = { AppIcon(Icons.Default.Book, null) },
                    text = { AppText(stringResource(R.string.reading)) },
                )
            }
        },
        alwaysDrawBehindBars = true,
    ) { paddingValues ->
        val book = state.book
        if (book == null) {
            Box(modifier = Modifier.fillMaxSize())
        } else {
            // 脱敏 ⇄ 解锁用交叉淡化过渡，刻意不在整页上加模糊以保护封面圆角与低端机性能。
            Crossfade(
                targetState = state.privateLocked,
                modifier = Modifier.fillMaxSize(),
                animationSpec = tween(320),
            ) { locked ->
                if (locked) {
                    BookInfoLockedContent(
                        book = book,
                        hasLocalPassword = state.privateAccess.hasPassword,
                        paddingValues = paddingValues,
                        usesDefaultCover = usesDefaultCover,
                        applySeedOverlay = backdropStyle?.applySeedOverlay == true,
                        coverAccent = coverAccent,
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = animatedVisibilityScope,
                        sharedCoverKey = sharedCoverKey.takeIf { state.privateLocked },
                        onVerify = { onIntent(BookInfoIntent.RequestPrivateUnlock) },
                    )
                } else {
                    val resolvedBackdropStyle = requireNotNull(backdropStyle)
                    val bodyBackground = if (mistTokens != null) {
                        Color.Transparent
                    } else {
                        LegadoTheme.colorScheme.surface
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        BookInfoBackdrop(
                            book = book,
                            style = resolvedBackdropStyle,
                            usesDefaultCover = usesDefaultCover,
                            accentBackdropTint = coverAccent.backdropTint,
                            onNetworkCoverLoadError = onNetworkCoverLoadError,
                        )
                        AppPullToRefresh(
                            modifier = Modifier.fillMaxSize(),
                            isRefreshing = state.isTocLoading,
                            onRefresh = { onIntent(BookInfoIntent.MenuAction(BookInfoMenuAction.Refresh)) },
                            topPadding = paddingValues.calculateTopPadding(),
                            scrollBehavior = scrollBehavior
                        ) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    top = paddingValues.calculateTopPadding() + 8.dp,
                                    bottom = paddingValues.calculateBottomPadding() + 88.dp,
                                ),
                            ) {
                                item(key = "header", contentType = "book_header") {
                                    BookInfoHeader(
                                        book = book,
                                        highlightedTags = state.highlightedTags,
                                        kindLabels = state.kindLabels,
                                        groupNames = state.groupNames,
                                        onKindClick = onOpenExplore,
                                        onCoverClick = { onIntent(BookInfoIntent.CoverClick) },
                                        onCoverLongClick = { onIntent(BookInfoIntent.CoverLongClick) },
                                        onAuthorClick = { longClick, author ->
                                            onIntent(BookInfoIntent.AuthorClick(longClick, author))
                                        },
                                        onBookNameClick = { onIntent(BookInfoIntent.BookNameClick(it)) },
                                        onOriginClick = { onIntent(BookInfoIntent.OriginClick) },
                                        onNetworkCoverLoadError = {
                                            onNetworkCoverLoadError(book.coverPath)
                                        },
                                        usesDefaultCover = usesDefaultCover,
                                        applySeedOverlay = resolvedBackdropStyle.applySeedOverlay,
                                        accentBackdropTint = coverAccent.backdropTint,
                                        accentEmphasisColor = coverAccent.emphasisColor,
                                        sharedTransitionScope = sharedTransitionScope,
                                        animatedVisibilityScope = animatedVisibilityScope,
                                        sharedCoverKey = sharedCoverKey.takeIf { !state.privateLocked },
                                    )
                                }
                                item(key = "body", contentType = "book_body") {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(color = bodyBackground)
                                            .padding(bottom = 24.dp)
                                    ) {
                                        BookInfoActions(
                                            inBookshelf = state.inBookshelf,
                                            hasShelfDuplicates = state.shelfDuplicates.isNotEmpty(),
                                            onShelfClick = { onIntent(BookInfoIntent.ShelfClick) },
                                            onTocClick = { onIntent(BookInfoIntent.TocClick) },
                                            onGroupClick = { onIntent(BookInfoIntent.GroupClick) },
                                            onSourceClick = { onIntent(BookInfoIntent.ChangeSourceClick) },
                                            onReadRecordClick = { onIntent(BookInfoIntent.ReadRecordClick) },
                                        )
                                        if (
                                            state.characters.isNotEmpty() ||
                                            state.knowledgeEntries.isNotEmpty() ||
                                            state.recentEvents.isNotEmpty()
                                        ) {
                                            BookInfoCharacters(
                                                characters = state.characters,
                                                onCharacterClick = {
                                                    onIntent(BookInfoIntent.CharacterClick(it))
                                                },
                                                onNetworkClick = {
                                                    onIntent(BookInfoIntent.CharacterNetworkClick)
                                                },
                                                onViewAllClick = {
                                                    onIntent(BookInfoIntent.CharacterListClick)
                                                },
                                                onKnowledgeClick = {
                                                    onIntent(BookInfoIntent.KnowledgeListClick)
                                                },
                                                onEventsClick = {
                                                    onIntent(BookInfoIntent.EventListClick)
                                                },
                                            )
                                        }
                                        BookInfoSummary(
                                            book = book,
                                            tocLoadFailed = state.tocLoadFailed,
                                            accentEmphasisColor = coverAccent.emphasisColor,
                                            onRemarkClick = { onIntent(BookInfoIntent.RemarkClick) },
                                            bookSource = state.bookSource,
                                            onJumpToAnotherApp = jumpToAnotherApp,
                                            onIntroButtonClick = { name, click ->
                                                onIntent(BookInfoIntent.IntroButtonClick(name, click))
                                            },
                                            onIntroImageClick = { click ->
                                                onIntent(BookInfoIntent.IntroImageClick(click))
                                            },
                                            onIntroImageLongClick = { source ->
                                                onIntent(BookInfoIntent.IntroImageLongClick(source))
                                            },
                                        )
                                        state.relatedBooks.forEach { module ->
                                            RelatedBooksBanner(
                                                title = module.title,
                                                books = module.books,
                                                showMore = module.resolvedUrl.isNotBlank(),
                                                onBookClick = { relatedBook, _ ->
                                                    onIntent(BookInfoIntent.RelatedBookClick(relatedBook))
                                                },
                                                onMoreClick = {
                                                    onIntent(
                                                        BookInfoIntent.RelatedBooksMore(
                                                            module.title,
                                                            module.resolvedUrl
                                                        )
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    BookInfoSheetsHost(state = state, groups = groups, onIntent = onIntent)
    BookInfoDialogs(state = state, onIntent = onIntent)
}

@Composable
private fun rememberBookInfoCoverSeedColor(
    book: BookInfoBookUi?,
    enabled: Boolean,
    usesDefaultCover: Boolean,
    followCoverColor: Boolean,
    defaultCover: String,
    defaultCoverDark: String,
    loadCoverOnlyOnWifi: Boolean,
): Color? {
    if (book == null || !enabled || !followCoverColor) {
        return null
    }

    val imageLoader = koinInject<ImageLoader>()
    val isNight = LegadoTheme.isDark
    val defaultCoverPaths = if (isNight) defaultCoverDark else defaultCover
    val coverPath = remember(
        book.name,
        book.author,
        book.coverPath,
        usesDefaultCover,
        isNight,
        defaultCoverPaths,
    ) {
        if (usesDefaultCover) {
            BookCoverModel.getRandomDefaultPath(
                seed = book.name,
                isNight = isNight,
            )
        } else {
            book.coverPath
        }
    } ?: return null
    val sourceOrigin = if (usesDefaultCover) null else book.origin
    val loadOnlyWifi = !usesDefaultCover && loadCoverOnlyOnWifi
    val requestKey = remember(coverPath, sourceOrigin, loadOnlyWifi) {
        listOf(coverPath, sourceOrigin, loadOnlyWifi)
    }

    return rememberImageSeedColor(
        imageLoader = imageLoader,
        data = coverPath,
        requestKey = requestKey,
    ) {
        extras[CoverExtras.SourceOrigin] = sourceOrigin
        extras[CoverExtras.LoadOnlyWifi] = loadOnlyWifi
    }
}

private fun resolveBookInfoBackdropStyle(
    book: BookInfoBookUi,
    usesDefaultCover: Boolean,
    defaultCoverBackground: String,
    networkCoverBackground: String,
): BookInfoBackdropStyle {
    val backgroundMode = if (usesDefaultCover) {
        defaultCoverBackground
    } else {
        networkCoverBackground
    }
    return resolveBookInfoBackdropStyle(backgroundMode)
}

/**
 * 未验证时的详情页：**沿用正常详情页的同一套布局**，只是封面模糊、文字全部换成占位条。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun BookInfoLockedContent(
    book: BookInfoBookUi,
    hasLocalPassword: Boolean,
    paddingValues: PaddingValues,
    usesDefaultCover: Boolean,
    applySeedOverlay: Boolean,
    coverAccent: BookInfoCoverAccent,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    sharedCoverKey: String?,
    onVerify: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = paddingValues.calculateTopPadding() + 8.dp,
            bottom = paddingValues.calculateBottomPadding() + 96.dp,
        ),
    ) {
        item(key = "locked_header", contentType = "locked_header") {
            BookInfoHeader(
                book = book,
                highlightedTags = emptyList(),
                kindLabels = emptyList(),
                groupNames = null,
                onKindClick = { _, _ -> },
                onCoverClick = {},
                onCoverLongClick = {},
                onAuthorClick = { _, _ -> },
                onBookNameClick = {},
                onOriginClick = {},
                onNetworkCoverLoadError = {},
                usesDefaultCover = usesDefaultCover,
                applySeedOverlay = applySeedOverlay,
                accentBackdropTint = coverAccent.backdropTint,
                accentEmphasisColor = coverAccent.emphasisColor,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
                sharedCoverKey = sharedCoverKey,
                locked = true,
            )
        }
        item(key = "locked_hint", contentType = "locked_hint") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                PrivateLockedHint(
                    title = stringResource(R.string.private_locked_book_title),
                    description = stringResource(
                        if (hasLocalPassword) {
                            R.string.private_locked_book_desc
                        } else {
                            R.string.private_content_no_password
                        }
                    ),
                    actionText = stringResource(
                        if (hasLocalPassword) {
                            R.string.private_verify_and_open
                        } else {
                            R.string.set_local_password
                        }
                    ),
                    onAction = onVerify,
                )
            }
        }
    }
}

/**
 * kind 标签支持「显示名|链接」编码，链接必须是 http(s) 绝对地址或根相对路径；
 * 后半段不像链接时整段按普通文本展示，避免存量 kind 里合法的 `|` 被误拆或误跳转。
 */
internal fun parseKindTagLabel(label: String): Pair<String, String?> {
    val separator = label.indexOf('|')
    if (separator <= 0 || separator == label.lastIndex) return label to null
    val text = label.substring(0, separator)
    val url = label.substring(separator + 1).trim()
    val isLink = url.startsWith("http://", ignoreCase = true) ||
        url.startsWith("https://", ignoreCase = true) ||
        url.startsWith("/")
    return if (isLink) text to url else label to null
}
