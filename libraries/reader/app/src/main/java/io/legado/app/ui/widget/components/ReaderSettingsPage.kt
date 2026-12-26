package io.legado.app.ui.widget.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.legado.app.R
import io.legado.app.embedded.ReaderMistTokens
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.LocalTopBarBackdrop
import io.legado.app.ui.theme.ReaderMistDimensions
import io.legado.app.ui.theme.readerMistBackdrop
import io.legado.app.ui.theme.rememberReaderMistTokens
import io.legado.app.ui.widget.components.topbar.topBarLiquidGlass
import io.legado.app.ui.widget.components.topbar.topBarLiquidGlassEnabled
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

private const val READER_SETTINGS_COLLAPSE_DISTANCE_DP = 72f
private const val READER_SETTINGS_EXPANDED_HEIGHT_DP = 128f
private const val READER_SETTINGS_COLLAPSED_HEIGHT_DP = 64f

private fun lerpReaderHeader(start: Float, end: Float, fraction: Float): Float =
    start + (end - start) * fraction

@Composable
private fun ReaderCollapsingSettingsTopBar(
    title: String,
    onBack: (() -> Unit)?,
    mistTokens: ReaderMistTokens,
    collapseProgress: Float,
    veilAlpha: Float,
    statusBarHeight: Dp,
    actions: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = collapseProgress.coerceIn(0f, 1f)
    val clampedVeil = veilAlpha.coerceIn(0f, 1f)
    val contentHeightDp = lerpReaderHeader(READER_SETTINGS_EXPANDED_HEIGHT_DP, READER_SETTINGS_COLLAPSED_HEIGHT_DP, progress)
    val titleStartDp = if (onBack != null) lerpReaderHeader(32f, 56f, progress) else 20f
    val titleTopDp = lerpReaderHeader(60f, 20f, progress)
    val titleFontSizeSp = lerpReaderHeader(26f, 20f, progress)
    val barFg = LegadoTheme.colorScheme.onSurface
    val shadowColor = if (LegadoTheme.isDark) Color.Black.copy(alpha = 0.24f) else Color(0x161E293B)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(statusBarHeight + contentHeightDp.dp)
            .background(
                brush = Brush.verticalGradient(
                    0f to mistTokens.backdropTop.copy(alpha = clampedVeil * 0.96f),
                    0.78f to mistTokens.backdropTop.copy(alpha = clampedVeil * 0.86f),
                    1f to Color.Transparent,
                ),
            )
            .clipToBounds()
            .pointerInput(Unit) { detectTapGestures(onTap = {}) },
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .offset(x = 8.dp, y = statusBarHeight + 8.dp)
                    .size(ReaderMistDimensions.touchTargetMin),
            ) {
                val useGlass = topBarLiquidGlassEnabled()
                Box(
                    modifier = if (useGlass) {
                        Modifier
                            .size(ReaderMistDimensions.topBarIconButtonVisualSize)
                            .topBarLiquidGlass(CircleShape)
                    } else {
                        Modifier
                            .size(ReaderMistDimensions.topBarIconButtonVisualSize)
                            .shadow(
                                elevation = 4.dp,
                                shape = CircleShape,
                                ambientColor = shadowColor,
                                spotColor = shadowColor,
                            )
                            .clip(CircleShape)
                            .background(mistTokens.chromeFill)
                            .border(
                                ReaderMistDimensions.outlineWidth,
                                mistTokens.chromeHairline,
                                CircleShape,
                            )
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.legado_md3_back),
                        tint = barFg,
                        modifier = Modifier.size(ReaderMistDimensions.topBarIconSize),
                    )
                }
            }
        }
        Text(
            text = title,
            fontSize = titleFontSizeSp.sp,
            fontWeight = FontWeight.SemiBold,
            color = barFg,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = titleStartDp.dp, end = 64.dp)
                .padding(top = statusBarHeight + (titleTopDp - 20f).coerceAtLeast(0f).dp)
                .fillMaxHeight()
                .wrapContentHeight(Alignment.CenterVertically)
                .semantics { heading() },
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-12).dp, y = statusBarHeight + 12.dp)
                .height(ReaderMistDimensions.topBarIconButtonVisualSize),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides barFg) {
                actions()
            }
        }
    }
}

@Composable
private fun ReaderStandaloneSettingsTopBar(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
) {
    val barFg = LegadoTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().background(LegadoTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .heightIn(min = ReaderMistDimensions.topBarMinHeight)
            .padding(
                start = if (onBack == null) 16.dp else 8.dp,
                end = 16.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(ReaderMistDimensions.touchTargetMin),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.legado_md3_back),
                    tint = barFg,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        Text(
            title,
            Modifier.weight(1f).padding(vertical = 8.dp).semantics { heading() },
            style = LegadoTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = barFg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
    HorizontalDivider(
        thickness = ReaderMistDimensions.outlineWidth,
        color = LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
    )
}

/** 与宿主设置完全一致的大标题上滑收起晨雾顶栏、连续晨雾画布、16dp 内容边距；不持有任何业务状态。 */
@Composable
internal fun ReaderSettingsPage(
    title: String,
    onBack: (() -> Unit)? = null,
    bottomPadding: Dp = 0.dp,
    actions: @Composable RowScope.() -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    if (mistTokens != null) {
        val statusBarHeight = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
        val collapseDistancePx = with(density) { READER_SETTINGS_COLLAPSE_DISTANCE_DP.dp.toPx() }.coerceAtLeast(1f)
        val veilDistancePx = with(density) { 24.dp.toPx() }.coerceAtLeast(1f)
        val collapseProgress by remember(scrollState, collapseDistancePx) {
            derivedStateOf { (scrollState.value / collapseDistancePx).coerceIn(0f, 1f) }
        }
        val veilAlpha by remember(scrollState, veilDistancePx) {
            derivedStateOf { (scrollState.value / veilDistancePx).coerceIn(0f, 1f) }
        }
        val readerFrame = io.legado.app.embedded.LocalReaderFrame.current
        val hostAppearance = io.legado.app.embedded.ReaderDesignOwner.appearance
        val captureGlass = readerFrame?.realtime
            ?: ((hostAppearance?.let { it.liquidGlassEnabled && !it.reduceTransparency } ?: true) &&
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU)
        val readerBg = LegadoTheme.colorScheme.background
        val headerBackdrop = if (captureGlass) rememberLayerBackdrop { drawRect(readerBg); drawContent() } else null
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(LegadoTheme.colorScheme.background)
                    .readerMistBackdrop(mistTokens)
                    .then(if (headerBackdrop != null) Modifier.layerBackdrop(headerBackdrop) else Modifier),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                        .imePadding(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        Modifier
                            .widthIn(max = 840.dp)
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .padding(
                                start = 16.dp,
                                end = 16.dp,
                                top = statusBarHeight + READER_SETTINGS_EXPANDED_HEIGHT_DP.dp + 4.dp,
                                bottom = bottomPadding + 24.dp,
                            ),
                        content = content,
                    )
                }
            }
            CompositionLocalProvider(LocalTopBarBackdrop provides headerBackdrop) {
                ReaderCollapsingSettingsTopBar(
                    title = title,
                    onBack = onBack,
                    mistTokens = mistTokens,
                    collapseProgress = collapseProgress,
                    veilAlpha = veilAlpha,
                    statusBarHeight = statusBarHeight,
                    actions = actions,
                    modifier = Modifier.zIndex(1f),
                )
            }
            Box(Modifier.align(Alignment.BottomCenter).zIndex(2f).navigationBarsPadding().imePadding()) {
                snackbarHost()
            }
        }
        return
    }
    Box(
        Modifier.fillMaxSize().background(
            if (LegadoTheme.isDark) LegadoTheme.colorScheme.background else LegadoTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(Modifier.fillMaxSize()) {
            ReaderStandaloneSettingsTopBar(
                title = title,
                onBack = onBack,
                actions = actions,
            )
            Box(Modifier.weight(1f).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .imePadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().verticalScroll(scrollState)
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding + 24.dp),
                    content = content)
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()) {
            snackbarHost()
        }
    }
}

/** 支持 LazyColumn（动态条目或定向滚动）的统一大标题收起设置页容器，视觉与宿主设置完全一致。 */
@Composable
internal fun ReaderSettingsLazyPage(
    title: String,
    onBack: (() -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    bottomPadding: Dp = 0.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    actions: @Composable RowScope.() -> Unit = {},
    snackbarHost: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val mistTokens = rememberReaderMistTokens()
    val density = LocalDensity.current
    if (mistTokens != null) {
        val statusBarHeight = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
        val collapseDistancePx = with(density) { READER_SETTINGS_COLLAPSE_DISTANCE_DP.dp.toPx() }.coerceAtLeast(1f)
        val veilDistancePx = with(density) { 24.dp.toPx() }.coerceAtLeast(1f)
        val collapseProgress by remember(listState, collapseDistancePx) {
            derivedStateOf {
                if (listState.firstVisibleItemIndex > 0) 1f
                else (listState.firstVisibleItemScrollOffset / collapseDistancePx).coerceIn(0f, 1f)
            }
        }
        val veilAlpha by remember(listState, veilDistancePx) {
            derivedStateOf {
                if (listState.firstVisibleItemIndex > 0) 1f
                else (listState.firstVisibleItemScrollOffset / veilDistancePx).coerceIn(0f, 1f)
            }
        }
        val readerFrame = io.legado.app.embedded.LocalReaderFrame.current
        val hostAppearance = io.legado.app.embedded.ReaderDesignOwner.appearance
        val captureGlass = readerFrame?.realtime
            ?: ((hostAppearance?.let { it.liquidGlassEnabled && !it.reduceTransparency } ?: true) &&
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU)
        val readerBg = LegadoTheme.colorScheme.background
        val headerBackdrop = if (captureGlass) rememberLayerBackdrop { drawRect(readerBg); drawContent() } else null
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(LegadoTheme.colorScheme.background)
                    .readerMistBackdrop(mistTokens)
                    .then(if (headerBackdrop != null) Modifier.layerBackdrop(headerBackdrop) else Modifier),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                        .imePadding(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = statusBarHeight + READER_SETTINGS_EXPANDED_HEIGHT_DP.dp + 4.dp,
                            bottom = bottomPadding + 24.dp,
                        ),
                        verticalArrangement = verticalArrangement,
                        content = content,
                    )
                }
            }
            CompositionLocalProvider(LocalTopBarBackdrop provides headerBackdrop) {
                ReaderCollapsingSettingsTopBar(
                    title = title,
                    onBack = onBack,
                    mistTokens = mistTokens,
                    collapseProgress = collapseProgress,
                    veilAlpha = veilAlpha,
                    statusBarHeight = statusBarHeight,
                    actions = actions,
                    modifier = Modifier.zIndex(1f),
                )
            }
            Box(Modifier.align(Alignment.BottomCenter).zIndex(2f).navigationBarsPadding().imePadding()) {
                snackbarHost()
            }
        }
        return
    }
    Box(
        Modifier.fillMaxSize().background(
            if (LegadoTheme.isDark) LegadoTheme.colorScheme.background else LegadoTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(Modifier.fillMaxSize()) {
            ReaderStandaloneSettingsTopBar(
                title = title,
                onBack = onBack,
                actions = actions,
            )
            Box(Modifier.weight(1f).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .imePadding(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding + 24.dp),
                    verticalArrangement = verticalArrangement,
                    content = content,
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()) {
            snackbarHost()
        }
    }
}
