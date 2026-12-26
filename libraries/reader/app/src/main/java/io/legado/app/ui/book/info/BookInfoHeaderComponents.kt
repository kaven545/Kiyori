package io.legado.app.ui.book.info

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.size.Size
import io.legado.app.R
import io.legado.app.constant.BookType
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalAppUiConfiguration
import io.legado.app.ui.theme.LocalHazeState
import io.legado.app.ui.theme.ReaderMistDimensions
import io.legado.app.ui.theme.ThemeResolver
import io.legado.app.ui.theme.fadingEdge
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.theme.responsiveHazeEffectFixedStyle
import io.legado.app.ui.widget.components.card.HighlightTagRow
import io.legado.app.ui.widget.components.card.TextCard
import io.legado.app.ui.widget.components.icon.AppIcons
import io.legado.app.ui.widget.components.image.cover.BookCoverImage
import io.legado.app.ui.widget.components.image.cover.CoilBookCover
import io.legado.app.ui.widget.components.image.cover.cachedCoverAspectRatio
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenu
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuItem
import io.legado.app.ui.widget.components.privacy.PrivateLockedCover
import io.legado.app.ui.widget.components.privacy.PrivateMaskLine
import io.legado.app.ui.widget.components.text.AnimatedTextLine
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarScrollBehavior
import io.legado.app.ui.widget.components.topbar.M3GlassScrollBehavior
import io.legado.app.ui.widget.components.topbar.MiuixGlassScrollBehavior
import io.legado.app.ui.widget.components.topbar.TopBarActionButton
import io.legado.app.ui.widget.components.topbar.TopBarActionsRow
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton
import io.legado.app.ui.widget.components.topbar.miuixTopBarActionsEndPadding
import io.legado.app.ui.widget.components.topbar.miuixTopBarSlotPadding
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BookInfoTransparentTopAppBar(
    state: BookInfoUiState,
    onMenuAction: (BookInfoMenuAction) -> Unit,
    onBackPressed: () -> Unit,
    scrollBehavior: GlassTopAppBarScrollBehavior,
) {
    val hazeState = LocalHazeState.current
    val isMiuix = ThemeResolver.isMiuixEngine(LegadoTheme.composeEngine)
    val mistTokens = rememberReaderMistTokens()
    val scrollFraction = maxOf(
        scrollBehavior.collapsedFraction,
        scrollBehavior.overlappedFraction,
    ).coerceIn(0f, 1f)
    val collapsedColor = when {
        mistTokens != null -> mistTokens.chromeFill
        isMiuix -> GlassTopAppBarDefaults.getMiuixAppBarColor()
        else -> GlassTopAppBarDefaults.scrolledContainerColor()
    }
    val resolvedColor = if (mistTokens != null) {
        lerp(Color.Transparent, collapsedColor, scrollFraction)
    } else if (scrollFraction <= 0.001f) {
        Color.Transparent
    } else {
        collapsedColor
    }
    val contentColor = LegadoTheme.colorScheme.onSurface
    val topBarColors = TopAppBarDefaults.topAppBarColors(
        containerColor = resolvedColor,
        scrolledContainerColor = resolvedColor,
        titleContentColor = contentColor,
        navigationIconContentColor = contentColor,
        actionIconContentColor = contentColor,
    )

    Column {
        if (isMiuix) {
            MiuixTopAppBar(
                modifier = hazeState?.let { Modifier.responsiveHazeEffectFixedStyle(it) } ?: Modifier,
                title = "",
                subtitle = "",
                navigationIcon = {
                    TopBarNavigationButton(onClick = onBackPressed)
                },
                actions = {
                    TopBarActionsRow(
                        modifier = Modifier.padding(
                            end = miuixTopBarActionsEndPadding()
                        )
                    ) {
                        BookInfoTopBarActions(
                            state = state,
                            onMenuAction = onMenuAction,
                        )
                    }
                },
                color = resolvedColor,
                navigationIconPadding = miuixTopBarSlotPadding(),
                actionIconPadding = miuixTopBarSlotPadding(),
                scrollBehavior = (scrollBehavior as? MiuixGlassScrollBehavior)?.miuixBehavior,
            )
        } else {
            MediumFlexibleTopAppBar(
                modifier = hazeState?.let { Modifier.responsiveHazeEffectFixedStyle(it) } ?: Modifier,
                title = { AppText(text = "", maxLines = 1) },
                navigationIcon = {
                    TopBarNavigationButton(onClick = onBackPressed)
                },
                actions = {
                    Box(modifier = Modifier.padding(end = 12.dp)) {
                        TopBarActionsRow {
                            BookInfoTopBarActions(
                                state = state,
                                onMenuAction = onMenuAction,
                            )
                        }
                    }
                },
                scrollBehavior = (scrollBehavior as? M3GlassScrollBehavior)?.m3Behavior,
                colors = topBarColors,
            )
        }
        if (mistTokens != null && scrollFraction > 0.05f) {
            HorizontalDivider(
                thickness = ReaderMistDimensions.outlineWidth,
                color = mistTokens.chromeHairline.copy(alpha = mistTokens.chromeHairline.alpha * scrollFraction),
            )
        }
    }
}

@Composable
private fun BookInfoTopBarActions(
    state: BookInfoUiState,
    onMenuAction: (BookInfoMenuAction) -> Unit,
) {
    // 未验证时只留返回：编辑/分享/更多都会导出真实书信息
    if (state.privateLocked) return
    if (state.inBookshelf) {
        TopBarActionButton(
            onClick = { onMenuAction(BookInfoMenuAction.Edit) },
            imageVector = Icons.Default.Edit,
            contentDescription = stringResource(R.string.legado_md3_edit)
        )
    }
    TopBarActionButton(
        onClick = { onMenuAction(BookInfoMenuAction.Share) },
        imageVector = Icons.Default.Share,
        contentDescription = stringResource(R.string.share)
    )
    BookInfoOverflowAction(
        state = state,
        onMenuAction = onMenuAction,
    )
}

@Composable
private fun BookInfoOverflowAction(
    state: BookInfoUiState,
    onMenuAction: (BookInfoMenuAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        TopBarActionButton(
            onClick = { expanded = true },
            imageVector = AppIcons.MoreVert,
            contentDescription = stringResource(R.string.more_actions),
        )
        BookInfoOverflowMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            state = state,
            onMenuAction = {
                expanded = false
                onMenuAction(it)
            },
        )
    }
}

@Composable
internal fun BookInfoBackdrop(
    book: BookInfoBookUi,
    style: BookInfoBackdropStyle,
    usesDefaultCover: Boolean,
    accentBackdropTint: Color,
    onNetworkCoverLoadError: (String?) -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    val fadeSurface = mistTokens?.backdropBottom ?: LegadoTheme.colorScheme.surface
    val animatedSeedOverlay by animateColorAsState(
        targetValue = accentBackdropTint,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "book_info_backdrop_tint",
    )
    val backdropState = remember(
        book.name,
        book.author,
        book.coverPath,
        book.origin,
        usesDefaultCover,
        style,
    ) {
        BookInfoBackdropState(
            name = book.name,
            author = book.author,
            coverPath = if (usesDefaultCover) null else book.coverPath,
            sourceOrigin = if (usesDefaultCover) null else book.origin,
            style = style,
        )
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clearAndSetSemantics { }
    ) {
        Crossfade(
            targetState = backdropState,
            animationSpec = tween(600),
            label = "BackdropCrossfade"
        ) { currentBook ->
            if (currentBook.style.showCover) {
                BookCoverImage(
                    name = currentBook.name,
                    author = currentBook.author,
                    path = currentBook.coverPath,
                    sourceOrigin = currentBook.sourceOrigin,
                    memoryCacheKey = currentBook.coverPath?.let { "$it#book-info-backdrop" },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(440.dp)
                        .then(
                            if (currentBook.style.blurCover) {
                                Modifier.blur(24.dp)
                            } else {
                                Modifier
                            }
                        ),
                    contentScale = ContentScale.Crop,
                    showLoadingPlaceholder = false,
                    onError = { onNetworkCoverLoadError(currentBook.coverPath) },
                    requestBuilder = {
                        size(Size(384, 384))
                    }
                )
            }
        }
        if (style.applySeedOverlay) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(animatedSeedOverlay.copy(alpha = if (mistTokens != null) 0.24f else 0.34f))
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.Transparent,
                            0.20f to if (style.applySeedOverlay) {
                                animatedSeedOverlay.copy(alpha = 0.10f)
                            } else {
                                Color.Transparent
                            },
                            0.40f to if (style.applySeedOverlay) {
                                animatedSeedOverlay.copy(alpha = 0.18f)
                            } else {
                                fadeSurface.copy(alpha = 0.35f)
                            },
                            0.58f to fadeSurface.copy(alpha = 0.86f),
                            0.78f to if (mistTokens != null) fadeSurface.copy(alpha = 0.92f) else fadeSurface,
                            1f to if (mistTokens != null) Color.Transparent else fadeSurface,
                        )
                    )
                )
        )
    }
}

private data class BookInfoBackdropState(
    val name: String,
    val author: String,
    val coverPath: String?,
    val sourceOrigin: String?,
    val style: BookInfoBackdropStyle,
)

@Composable
private fun BookInfoOverflowMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    state: BookInfoUiState,
    onMenuAction: (BookInfoMenuAction) -> Unit,
) {
    val book = state.book
    RoundDropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest) {
        if (state.bookSourceUi?.hasCustomButton == true) {
            RoundDropdownMenuItem(
                text = stringResource(R.string.custom_button),
                onClick = { onMenuAction(BookInfoMenuAction.CustomButton) }
            )
        }
        if (state.inBookshelf) {
            RoundDropdownMenuItem(
                text = stringResource(R.string.legado_md3_edit),
                onClick = { onMenuAction(BookInfoMenuAction.Edit) }
            )
            if (book != null && (book.type and BookType.video) == 0) {
                RoundDropdownMenuItem(
                    text = "导出书籍",
                    onClick = { onMenuAction(BookInfoMenuAction.ExportBook) }
                )
            }
        }
        RoundDropdownMenuItem(
            text = stringResource(R.string.legado_md3_refresh),
            onClick = { onMenuAction(BookInfoMenuAction.Refresh) }
        )
        RoundDropdownMenuItem(
            text = stringResource(R.string.read_record),
            onClick = { onMenuAction(BookInfoMenuAction.ReadRecord) }
        )
        if (state.inBookshelf && book != null) {
            RoundDropdownMenuItem(
                text = stringResource(R.string.book_disable_read_record),
                onClick = { onMenuAction(BookInfoMenuAction.ToggleReadRecordDisabled) },
                isSelected = book.disableReadRecord,
            )
        }
        if (book?.isLocal == true) {
            RoundDropdownMenuItem(
                text = stringResource(R.string.re_sync_webdav),
                onClick = { onMenuAction(BookInfoMenuAction.SyncRemote) }
            )
            RoundDropdownMenuItem(
                text = stringResource(R.string.upload_to_remote),
                onClick = { onMenuAction(BookInfoMenuAction.Upload) }
            )
        }
        if (state.bookSourceUi?.hasLogin == true) {
            RoundDropdownMenuItem(
                text = stringResource(R.string.login),
                onClick = { onMenuAction(BookInfoMenuAction.Login) }
            )
        }
        if (state.bookSourceUi != null) {
            RoundDropdownMenuItem(
                text = stringResource(R.string.set_source_variable),
                onClick = { onMenuAction(BookInfoMenuAction.SetSourceVariable) }
            )
            RoundDropdownMenuItem(
                text = stringResource(R.string.set_book_variable),
                onClick = { onMenuAction(BookInfoMenuAction.SetBookVariable) }
            )
            RoundDropdownMenuItem(
                text = stringResource(R.string.copy_book_url),
                onClick = { onMenuAction(BookInfoMenuAction.CopyBookUrl) }
            )
            RoundDropdownMenuItem(
                text = stringResource(R.string.copy_toc_url),
                onClick = { onMenuAction(BookInfoMenuAction.CopyTocUrl) }
            )
        }
        RoundDropdownMenuItem(
            text = stringResource(R.string.to_top),
            onClick = { onMenuAction(BookInfoMenuAction.Top) }
        )
        if (book?.isLocal == false) {
            RoundDropdownMenuItem(
                text = stringResource(R.string.allow_update),
                onClick = { onMenuAction(BookInfoMenuAction.ToggleCanUpdate) },
                isSelected = book.canUpdate
            )
        }
        if (book?.isLocal == true && book.type and BookType.text > 0) {
            RoundDropdownMenuItem(
                text = stringResource(R.string.split_long_chapter),
                onClick = { onMenuAction(BookInfoMenuAction.ToggleSplitLongChapter) },
                isSelected = book.splitLongChapter
            )
        }
        RoundDropdownMenuItem(
            text = stringResource(R.string.delete_alert),
            onClick = { onMenuAction(BookInfoMenuAction.ToggleDeleteAlert) },
            isSelected = state.deleteAlertEnabled
        )
        RoundDropdownMenuItem(
            text = stringResource(R.string.clear_cache),
            onClick = { onMenuAction(BookInfoMenuAction.ClearCache) }
        )
        RoundDropdownMenuItem(
            text = stringResource(R.string.log),
            onClick = { onMenuAction(BookInfoMenuAction.ShowLog) }
        )
        RoundDropdownMenuItem(
            text = stringResource(
                if (state.bookPrivate) R.string.private_unmark_book else R.string.private_mark_book
            ),
            onClick = { onMenuAction(BookInfoMenuAction.TogglePrivate) },
            isSelected = state.bookPrivate
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalSharedTransitionApi::class)
@Composable
internal fun BookInfoHeader(
    book: BookInfoBookUi,
    highlightedTags: List<HighlightedTag>,
    kindLabels: List<String>,
    groupNames: String?,
    onKindClick: (String, String) -> Unit,
    onCoverClick: () -> Unit,
    onCoverLongClick: () -> Unit,
    onAuthorClick: (Boolean, String?) -> Unit,
    onBookNameClick: (Boolean) -> Unit,
    onOriginClick: () -> Unit,
    onNetworkCoverLoadError: () -> Unit,
    usesDefaultCover: Boolean,
    applySeedOverlay: Boolean,
    accentBackdropTint: Color,
    accentEmphasisColor: Color,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    sharedCoverKey: String?,
    // 未验证时就地脱敏：保留同一套布局与共享元素，只把封面模糊、文字换成占位条
    locked: Boolean = false,
) {
    val mistTokens = rememberReaderMistTokens()
    val animatedTint by animateColorAsState(
        targetValue = accentBackdropTint,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "book_info_header_tint",
    )
    val animatedEmphasis by animateColorAsState(
        targetValue = accentEmphasisColor,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "book_info_header_emphasis",
    )
    val coverDescription = stringResource(R.string.a11y_book_cover_actions, book.name)
    val hiddenDescription = stringResource(R.string.private_hidden_label)
    val coverPath = if (usesDefaultCover) null else book.coverPath
    // “限制封面比例”设置开启（默认）时固定 5:7，与旧版一致；关闭后按原图比例自适应
    val allowCoverRatioAdapt =
        !LocalAppUiConfiguration.current.cover.restrictCoverRatio
    // 初始值优先取该封面已加载过的比例缓存，重进详情页不必先回弹 5:7 再等图重载
    val coverAspectRatioState = remember(allowCoverRatioAdapt, book.bookUrl, coverPath) {
        mutableFloatStateOf(
            if (allowCoverRatioAdapt) {
                cachedCoverAspectRatio(coverPath) ?: BOOK_INFO_COVER_DEFAULT_ASPECT_RATIO
            } else {
                BOOK_INFO_COVER_DEFAULT_ASPECT_RATIO
            }
        )
    }
    val coverHeightDp = bookInfoCoverHeightDp(
        if (allowCoverRatioAdapt) coverAspectRatioState.floatValue
        else BOOK_INFO_COVER_DEFAULT_ASPECT_RATIO
    )
    // 比例合法性已在 BookCoverImage 上报前校验，这里直接写入
    val onCoverImageAspectRatio: ((Float) -> Unit)? = if (allowCoverRatioAdapt) {
        { aspectRatio -> coverAspectRatioState.floatValue = aspectRatio }
    } else null
    val surfaceFadeColor = mistTokens?.backdropBottom ?: LegadoTheme.colorScheme.surface
    val headerBgModifier = if (mistTokens != null) {
        Modifier.background(
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    if (applySeedOverlay) {
                        lerp(surfaceFadeColor, animatedTint, 0.12f).copy(alpha = 0.35f)
                    } else {
                        surfaceFadeColor.copy(alpha = 0.25f)
                    },
                    Color.Transparent,
                )
            )
        )
    } else {
        Modifier.background(
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    if (applySeedOverlay) {
                        lerp(LegadoTheme.colorScheme.surface, animatedTint, 0.08f)
                            .copy(alpha = 0.5f)
                    } else {
                        LegadoTheme.colorScheme.surface.copy(alpha = 0.5f)
                    },
                    LegadoTheme.colorScheme.surface,
                )
            )
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(headerBgModifier)
            .padding(top = 16.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .width(BOOK_INFO_COVER_WIDTH_DP.dp)
                        .height(coverHeightDp.dp)
                        .then(
                            // 脱敏时封面不可点：点开大图等于直接泄漏
                            if (locked) {
                                Modifier
                            } else {
                                Modifier.combinedClickable(
                                    onClick = onCoverClick,
                                    onLongClick = onCoverLongClick
                                )
                            }
                        )
                        .semantics {
                            role = Role.Button
                            contentDescription = if (locked) hiddenDescription else coverDescription
                        }
                ) {
                    if (locked) {
                        PrivateLockedCover(
                            name = null,
                            author = null,
                            path = coverPath,
                            sourceOrigin = if (usesDefaultCover) null else book.origin,
                            bookUrl = book.bookUrl,
                            modifier = Modifier.fillMaxSize(),
                            // 同一个 key + 同一个 scope：共享元素动画在脱敏态下依然连续
                            sharedCoverKey = sharedCoverKey,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            onImageAspectRatio = onCoverImageAspectRatio,
                        )
                    } else {
                        CoilBookCover(
                            name = book.name,
                            author = book.author,
                            path = coverPath,
                            sourceOrigin = if (usesDefaultCover) null else book.origin,
                            bookUrl = book.bookUrl,
                            onError = onNetworkCoverLoadError,
                            modifier = Modifier.fillMaxSize(),
                            showLoadingPlaceholder = sharedCoverKey == null,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            sharedCoverKey = sharedCoverKey,
                            onImageAspectRatio = onCoverImageAspectRatio,
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .align(Alignment.CenterVertically)
                        .padding(top = 6.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (locked) {
                        // 书名 / 作者 / 来源全部换成占位条：不渲染任何真实字符串，也不响应点击
                        PrivateMaskLine(widthFraction = 0.72f, thickness = 20.dp)
                        PrivateMaskLine(
                            modifier = Modifier.padding(top = 6.dp),
                            widthFraction = 0.42f,
                            thickness = 12.dp
                        )
                        PrivateMaskLine(
                            modifier = Modifier.padding(top = 6.dp),
                            widthFraction = 0.3f,
                            thickness = 9.dp
                        )
                    } else {
                        var showTitleMenu by remember { mutableStateOf(false) }
                        var isTitleExpanded by rememberSaveable { mutableStateOf(false) }
                        Box {
                            AnimatedTextLine(
                                text = book.name,
                                style = LegadoTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = if (isTitleExpanded) Int.MAX_VALUE else 2,
                                modifier = Modifier.combinedClickable(
                                    onClick = { onBookNameClick(false) },
                                    onLongClick = { showTitleMenu = true }
                                )
                            )
                            RoundDropdownMenu(
                                expanded = showTitleMenu,
                                onDismissRequest = { showTitleMenu = false }
                            ) {
                                RoundDropdownMenuItem(
                                    text = stringResource(R.string.legado_md3_search),
                                    onClick = {
                                        showTitleMenu = false
                                        onBookNameClick(true)
                                    }
                                )
                                RoundDropdownMenuItem(
                                    text = stringResource(if (isTitleExpanded) R.string.legado_md3_collapse else R.string.legado_md3_expand),
                                    onClick = {
                                        showTitleMenu = false
                                        isTitleExpanded = !isTitleExpanded
                                    }
                                )
                            }
                        }
                        val authorLabels = remember(book.realAuthor) {
                            book.realAuthor.split(",", "，")
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                        }
                        val authorActionLabel = stringResource(R.string.action_search)
                        if (authorLabels.size > 1) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                authorLabels.forEach { author ->
                                    Box(
                                        modifier = Modifier
                                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                            .combinedClickable(
                                                onClickLabel = authorActionLabel,
                                                onLongClickLabel = authorActionLabel,
                                                onClick = { onAuthorClick(false, author) },
                                                onLongClick = { onAuthorClick(true, author) },
                                            ),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        AnimatedTextLine(
                                            text = author,
                                            style = LegadoTheme.typography.bodyLarge,
                                            color = LegadoTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                    .combinedClickable(
                                        onClickLabel = authorActionLabel,
                                        onLongClickLabel = authorActionLabel,
                                        onClick = { onAuthorClick(false, null) },
                                        onLongClick = { onAuthorClick(true, null) },
                                    ),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                AnimatedTextLine(
                                    text = stringResource(R.string.author_show, book.realAuthor),
                                    style = LegadoTheme.typography.bodyLarge,
                                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .clickable(onClick = onOriginClick),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            AnimatedTextLine(
                                text = stringResource(R.string.origin_show, book.originName),
                                style = LegadoTheme.typography.labelMedium,
                                color = animatedEmphasis,
                            )
                        }
                    }
                }
            }
            if (locked) {
                PrivateMaskLine(widthFraction = 0.5f, thickness = 24.dp)
            } else if (highlightedTags.isNotEmpty()) {
                HighlightTagRow(tags = highlightedTags)
            }
            if (locked) {
                PrivateMaskLine(
                    modifier = Modifier.padding(top = 2.dp),
                    widthFraction = 0.34f,
                    thickness = 20.dp
                )
            } else if (kindLabels.isNotEmpty() || !groupNames.isNullOrBlank()) {
                val kindListState = rememberLazyListState()
                LazyRow(
                    state = kindListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fadingEdge(kindListState),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    groupNames?.takeIf { it.isNotBlank() }?.let {
                        item(key = "group-$it") {
                            TextCard(
                                text = stringResource(R.string.group_s, it),
                                textStyle = LegadoTheme.typography.labelLargeEmphasized,
                                backgroundColor = mistTokens?.cardFill ?: LegadoTheme.colorScheme.surfaceContainer,
                                contentColor = LegadoTheme.colorScheme.onSurfaceVariant,
                                cornerRadius = 10.dp,
                            )
                        }
                    }
                    itemsIndexed(
                        items = kindLabels,
                        key = { index, label -> "kind-$index-$label" }
                    ) { _, label ->
                        val (labelText, labelUrl) = parseKindTagLabel(label)
                        TextCard(
                            text = labelText,
                            textStyle = LegadoTheme.typography.labelLargeEmphasized,
                            backgroundColor = mistTokens?.cardFill ?: LegadoTheme.colorScheme.surfaceContainer,
                            contentColor = LegadoTheme.colorScheme.onSurfaceVariant,
                            cornerRadius = 10.dp,
                            onClick = labelUrl?.let { url -> { onKindClick(labelText, url) } },
                        )
                    }
                }
            }
        }
    }
}
