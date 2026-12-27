package com.kiyori.ui.components.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.kiyori.design.theme.KiyoriSearchGeometry
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.kiyoriFloatingLiquidGlass
import com.kiyori.design.theme.kiyoriGlassCardEdge
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kiyori.ui.components.LocalKiyoriCompactTopBar

internal enum class KiyoriSettingsNavigationIcon {
    BACK,
    MENU,
}

internal data class KiyoriCollapsingSettingsHeaderFrame(
    val contentHeightDp: Float,
    val titleStartDp: Float,
    val titleTopDp: Float,
    val titleFontSizeSp: Float,
)

internal const val KIYORI_SETTINGS_HEADER_COLLAPSE_DISTANCE_DP = 72

internal fun calculateKiyoriSettingsHeaderCollapseProgress(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    collapseDistancePx: Float,
): Float {
    require(firstVisibleItemIndex >= 0) { "firstVisibleItemIndex must not be negative" }
    require(firstVisibleItemScrollOffset >= 0) {
        "firstVisibleItemScrollOffset must not be negative"
    }
    require(collapseDistancePx > 0f) { "collapseDistancePx must be positive" }
    return if (firstVisibleItemIndex > 0) {
        1f
    } else {
        (firstVisibleItemScrollOffset / collapseDistancePx).coerceIn(0f, 1f)
    }
}

internal fun calculateKiyoriSettingsHeaderFrame(
    collapseProgress: Float,
): KiyoriCollapsingSettingsHeaderFrame {
    require(collapseProgress in 0f..1f) { "collapseProgress must be within 0..1" }
    return KiyoriCollapsingSettingsHeaderFrame(
        contentHeightDp = lerpFloat(128f, KiyoriSearchGeometry.barHeight.toFloat(), collapseProgress),
        titleStartDp = lerpFloat(32f, 64f, collapseProgress),
        titleTopDp = lerpFloat(60f, 20f, collapseProgress),
        titleFontSizeSp = lerpFloat(26f, 17f, collapseProgress),
    )
}

internal fun calculateKiyoriSettingsHeaderTitleEndPadding(
    headerActionWidth: Dp?,
): Dp {
    require(headerActionWidth == null || headerActionWidth > 0.dp) {
        "headerActionWidth must be positive when an action is present"
    }
    return if (headerActionWidth == null) 16.dp else headerActionWidth + 16.dp
}

@Composable
internal fun KiyoriCollapsingSettingsPage(
    // 必选正文放在首位，避免原有尾随 LazyListScope lambda 调用匹配到此重载。
    body: @Composable ColumnScope.() -> Unit,
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    headerAction: (@Composable () -> Unit)? = null,
    headerActionWidth: Dp = KiyoriTopBarGeometry.action.dp,
) {
    // 连续正文自己持有 ScrollState 或 LazyListState；委托工作台通过 NestedScrollConnection
    // 联动大标题向上收起，确保所有设置子页与设置首页共用同一套大标题收起顶栏效果。
    KiyoriSettingsWorkspacePage(
        title = title,
        onBack = onBack,
        headerAction = headerAction,
        headerActionWidth = headerActionWidth,
        modifier = modifier,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            body()
        }
    }
}

@Composable
internal fun KiyoriCollapsingSettingsPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: KiyoriSettingsNavigationIcon = KiyoriSettingsNavigationIcon.BACK,
    navigationIconVisible: Boolean = true,
    collapseOnScroll: Boolean = true,
    headerAction: (@Composable () -> Unit)? = null,
    headerActionWidth: Dp = KiyoriTopBarGeometry.action.dp,
    listState: LazyListState = rememberLazyListState(),
    snackbarHostState: SnackbarHostState? = null,
    bottomContentPadding: Dp = 0.dp,
    actionMenu: (@Composable (Dp) -> Unit)? = null,
    content: LazyListScope.() -> Unit,
) {
    KiyoriSettingsTheme {
        KiyoriCollapsingSettingsPageContent(
            snackbarHostState = snackbarHostState,
            title = title,
            onBack = onBack,
            navigationIcon = navigationIcon,
            navigationIconVisible = navigationIconVisible,
            collapseOnScroll = collapseOnScroll,
            headerAction = headerAction,
            headerActionWidth = headerActionWidth,
            bottomContentPadding = bottomContentPadding,
            actionMenu = actionMenu,
            modifier = modifier,
            listState = listState,
            content = content,
        )
    }
}

@Composable
private fun KiyoriCollapsingSettingsPageContent(
    snackbarHostState: SnackbarHostState?,
    title: String,
    onBack: () -> Unit,
    navigationIcon: KiyoriSettingsNavigationIcon,
    navigationIconVisible: Boolean,
    collapseOnScroll: Boolean,
    headerAction: (@Composable () -> Unit)?,
    headerActionWidth: Dp,
    bottomContentPadding: Dp,
    actionMenu: (@Composable (Dp) -> Unit)?,
    modifier: Modifier,
    listState: LazyListState,
    content: LazyListScope.() -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    val resolvedAppearance = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
    val density = LocalDensity.current
    val statusBarHeight = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val collapseDistancePx = with(density) {
        KIYORI_SETTINGS_HEADER_COLLAPSE_DISTANCE_DP.dp.toPx()
    }
    val veilDistancePx = with(density) { 24.dp.toPx() }
    val collapseProgress =
        remember(listState, collapseDistancePx, collapseOnScroll) {
            derivedStateOf {
                if (collapseOnScroll) {
                    calculateKiyoriSettingsHeaderCollapseProgress(
                        firstVisibleItemIndex = listState.firstVisibleItemIndex,
                        firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
                        collapseDistancePx = collapseDistancePx,
                    )
                } else {
                    1f
                }
            }
        }
    val scrollVeilAlpha =
        remember(listState, veilDistancePx) {
            derivedStateOf {
                if (listState.firstVisibleItemIndex > 0) {
                    1f
                } else {
                    (listState.firstVisibleItemScrollOffset / veilDistancePx).coerceIn(0f, 1f)
                }
            }
        }
    val expandedHeaderFrame = calculateKiyoriSettingsHeaderFrame(if (collapseOnScroll) 0f else 1f)

    val shouldCaptureGlass = rememberShouldRenderRealtimeLiquidGlass()
    val headerBackdrop = if (shouldCaptureGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
    val overlayHost = remember { com.kiyori.ui.components.KiyoriOverlayHostState() }

    CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onSurface,
        com.kiyori.ui.components.LocalKiyoriOverlayHost provides overlayHost,
    ) {
        Box(modifier = modifier.fillMaxSize()) {
            // 将全屏晨雾基底与滚动列表置于同一兄弟采样层，确保顶栏返回圆钮与右上悬浮按钮
            // 无论在顶部静止还是卡片滚过时，都能实时折射真实的背景与列表内容。
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        // 先铺实色基底再绘全屏晨雾渐变，确保半透明软件底栏与系统导航区永不透出底层页面。
                        .then(if (headerBackdrop != null) Modifier.layerBackdrop(headerBackdrop) else Modifier)
                        .background(MaterialTheme.colorScheme.background)
                        .kiyoriMistBackdrop(mistColors, appearance = resolvedAppearance),
            ) {
                LazyColumn(
                    state = listState,
                    // inset modifier 会扣除父宿主已消费的部分；Shell 页面也必须保护最后一项。
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .imePadding(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item(key = "kiyori_settings_collapsing_header_space") {
                        Spacer(
                            modifier =
                                Modifier.height(
                                    statusBarHeight + expandedHeaderFrame.contentHeightDp.dp,
                                ),
                        )
                    }
                    content()
                    item(key = "kiyori_settings_bottom_space") {
                        Spacer(modifier = Modifier.height(28.dp + bottomContentPadding))
                    }
                }
            }

            CompositionLocalProvider(LocalLiquidGlassBackdrop provides headerBackdrop) {
                KiyoriScrollingSettingsHeader(
                    title = title,
                    onBack = onBack,
                    navigationIcon = navigationIcon,
                    navigationIconVisible = navigationIconVisible,
                    headerAction = headerAction,
                    headerActionWidth = headerActionWidth,
                    statusBarHeight = statusBarHeight,
                    progress = collapseProgress,
                    veilAlpha = scrollVeilAlpha,
                    modifier = Modifier.zIndex(1f),
                )
                // 与标题按钮共享同一采样源，避免跨 Popup 窗口采样错位。
                actionMenu?.invoke(statusBarHeight + KiyoriSearchGeometry.verticalPadding.dp + 48.dp)
                com.kiyori.ui.components.KiyoriOverlayHostLayer(
                    state = overlayHost,
                    modifier = Modifier.zIndex(60f),
                )
            }
            snackbarHostState?.let { host ->
                SnackbarHost(
                    host,
                    Modifier.align(Alignment.BottomCenter).zIndex(2f).navigationBarsPadding().imePadding()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp + bottomContentPadding),
                )
            }
        }
    }
}

/** 高频滚动状态只在标题作用域读取，避免设置列表及 content DSL 每像素重新组合。 */
@Composable
private fun KiyoriScrollingSettingsHeader(
    title: String,
    onBack: () -> Unit,
    navigationIcon: KiyoriSettingsNavigationIcon,
    navigationIconVisible: Boolean,
    headerAction: (@Composable () -> Unit)?,
    headerActionWidth: Dp,
    statusBarHeight: Dp,
    progress: androidx.compose.runtime.State<Float>,
    veilAlpha: androidx.compose.runtime.State<Float>,
    modifier: Modifier,
) {
    KiyoriCollapsingSettingsHeader(title = title, onBack = onBack,
        navigationIcon = navigationIcon, navigationIconVisible = navigationIconVisible,
        headerAction = headerAction, headerActionWidth = headerActionWidth,
        statusBarHeight = statusBarHeight, frame = calculateKiyoriSettingsHeaderFrame(progress.value),
        veilAlpha = veilAlpha.value, modifier = modifier)
}

@Composable
internal fun KiyoriSettingsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val mistColors = kiyoriMistBackdropColors()
    Card(
        modifier = modifier,
        shape = KiyoriUiShapes.groupCard,
        colors =
            CardDefaults.cardColors(
                containerColor = mistColors.cardFill,
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriCollapsingSettingsHeader(
    title: String,
    onBack: () -> Unit,
    navigationIcon: KiyoriSettingsNavigationIcon,
    headerAction: (@Composable () -> Unit)?,
    headerActionWidth: Dp,
    statusBarHeight: androidx.compose.ui.unit.Dp,
    frame: KiyoriCollapsingSettingsHeaderFrame,
    modifier: Modifier = Modifier,
    navigationIconVisible: Boolean = true,
    veilAlpha: Float = 0f,
) {
    val mistColors = kiyoriMistBackdropColors()
    val titleColor = MaterialTheme.colorScheme.onSurface
    val iconInk = com.kiyori.design.theme.kiyoriTopBarIconPrimary()
    val clampedVeil = veilAlpha.coerceIn(0f, 1f)
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(statusBarHeight + frame.contentHeightDp.dp)
                .background(
                    brush = Brush.verticalGradient(
                        0f to mistColors.backdropTop.copy(alpha = clampedVeil * 0.96f),
                        0.78f to mistColors.backdropTop.copy(alpha = clampedVeil * 0.86f),
                        1f to Color.Transparent,
                    ),
                )
                .clipToBounds()
                // 顶栏必须是完整的命中层。仅设置 zIndex 只能覆盖绘制，空白处仍会把触摸
                // 交给下方 LazyColumn，导致点击顶栏空白触发“我的账户”等设置行。
                .pointerInput(Unit) { detectTapGestures(onTap = {}) },
    ) {
        if (navigationIconVisible) {
            val navLabel = when (navigationIcon) {
                KiyoriSettingsNavigationIcon.BACK -> "返回"
                KiyoriSettingsNavigationIcon.MENU -> "菜单"
            }
            com.kiyori.ui.components.KiyoriActionTooltip(navLabel) {
                IconButton(
                    onClick = onBack,
                    modifier =
                        Modifier
                            .offset(x = 8.dp, y = statusBarHeight + KiyoriSearchGeometry.verticalPadding.dp)
                            .size(48.dp),
                ) {
                    val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
                    val glassConfig = resolved?.config?.liquidGlass ?: com.kiyori.design.theme.KiyoriLiquidGlassConfig()
                    val useLiquidGlass = glassConfig.enabled && resolved?.config?.reduceTransparency != true
                    val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
                    Box(
                        modifier = if (useLiquidGlass) {
                            Modifier
                                .size(40.dp)
                                .kiyoriFloatingLiquidGlass(
                                    shape = CircleShape,
                                    containerColor = if (isDark) mistColors.cardFallbackFill else Color.White,
                                    glassConfig = glassConfig,
                                    shadowElevation = 6.dp,
                                    borderWidth = 0.75.dp,
                                )
                        } else {
                            Modifier
                                .size(40.dp)
                                .shadow(
                                    elevation = 6.dp,
                                    shape = CircleShape,
                                    ambientColor = mistColors.chromeShadow,
                                    spotColor = mistColors.chromeShadow,
                                )
                                .clip(CircleShape)
                                .background(mistColors.chromeFill)
                                .border(KiyoriSurfaceTokens.outlineWidth, mistColors.chromeHairline, CircleShape)
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector =
                                when (navigationIcon) {
                                    KiyoriSettingsNavigationIcon.BACK ->
                                        Icons.AutoMirrored.Filled.ArrowBack
                                    KiyoriSettingsNavigationIcon.MENU -> Icons.Default.Menu
                                },
                            contentDescription = navLabel,
                            tint = iconInk,
                            modifier = Modifier.size(KiyoriTopBarGeometry.icon.dp),
                        )
                    }
                }
            }
        }
        Text(
            text = title,
            fontSize = (if (navigationIconVisible) frame.titleFontSizeSp else frame.titleFontSizeSp.coerceAtLeast(20f)).sp,
            fontWeight = FontWeight.SemiBold,
            color = titleColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start =
                            if (navigationIconVisible) {
                                frame.titleStartDp.dp
                            } else {
                                16.dp
                            },
                        end =
                            calculateKiyoriSettingsHeaderTitleEndPadding(
                                headerActionWidth.takeIf { headerAction != null },
                            ),
                    )
                    // 紧凑顶栏居中容纳放大文字，不能把默认20dp顶部偏移叠到两倍行高上。
                    .padding(top = statusBarHeight + (frame.titleTopDp - 20f).coerceAtLeast(0f).dp)
                    .fillMaxHeight()
                    .wrapContentHeight(Alignment.CenterVertically)
                    .semantics { heading() },
        )
        if (headerAction != null) {
            Box(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-KiyoriTopBarGeometry.endPadding).dp, y = statusBarHeight + KiyoriSearchGeometry.verticalPadding.dp)
                        // 外层完整保留 48dp 触控热区，底层居中绘制 40dp 悬浮胶囊与左侧 40dp 返回圆钮严格等高齐平。
                        .width(headerActionWidth)
                        .height(48.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                val resolved = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
                val glassConfig = resolved?.config?.liquidGlass ?: com.kiyori.design.theme.KiyoriLiquidGlassConfig()
                val useLiquidGlass = glassConfig.enabled && resolved?.config?.reduceTransparency != true
                val isDark = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
                Box(
                    modifier = if (useLiquidGlass) {
                        Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .kiyoriFloatingLiquidGlass(
                                shape = CircleShape,
                                containerColor = if (isDark) mistColors.cardFallbackFill else Color.White,
                                glassConfig = glassConfig,
                                shadowElevation = 6.dp,
                                borderWidth = 0.75.dp,
                            )
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .shadow(
                                elevation = 4.dp,
                                shape = CircleShape,
                                ambientColor = mistColors.chromeShadow,
                                spotColor = mistColors.chromeShadow,
                            )
                            .clip(CircleShape)
                            .background(mistColors.chromeFill)
                            .border(KiyoriSurfaceTokens.outlineWidth, mistColors.chromeHairline, CircleShape)
                    },
                )
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    CompositionLocalProvider(
                        LocalKiyoriCompactTopBar provides true,
                        LocalContentColor provides iconInk,
                        LocalMinimumInteractiveComponentSize provides KiyoriTopBarGeometry.action.dp,
                    ) { headerAction() }
                }
            }
        }
    }
}

private fun lerpFloat(
    start: Float,
    end: Float,
    fraction: Float,
): Float = start + (end - start) * fraction
