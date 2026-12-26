package com.kiyori.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

internal const val KIYORI_SETTINGS_WORKSPACE_TOP_BAR_HEIGHT_DP = 56
internal const val KIYORI_SETTINGS_WORKSPACE_HORIZONTAL_PADDING_DP = 16
internal const val KIYORI_SETTINGS_WORKSPACE_VERTICAL_PADDING_DP = 12
internal const val KIYORI_SETTINGS_WORKSPACE_COLLAPSE_DISTANCE_DP =
    KIYORI_SETTINGS_HEADER_COLLAPSE_DISTANCE_DP

internal fun calculateKiyoriSettingsWorkspaceHeaderOffset(
    currentOffsetPx: Float,
    availableDeltaY: Float,
    collapseDistancePx: Float,
): Float {
    require(currentOffsetPx >= 0f) { "currentOffsetPx must not be negative" }
    require(collapseDistancePx > 0f) { "collapseDistancePx must be positive" }
    return (currentOffsetPx - availableDeltaY).coerceIn(0f, collapseDistancePx)
}

/**
 * 长表单、编辑器、统计和多标签页面使用的设置工作台。
 *
 * 页面继续持有自己的滚动与输入状态；工作台通过嵌套滚动读取真实的纵向滚动增量，复用
 * KiyoriCollapsingSettingsPage 的标题帧。这样不会再出现固定顶栏，也不需要给每个页面套第二个列表。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KiyoriSettingsWorkspacePage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: KiyoriSettingsNavigationIcon = KiyoriSettingsNavigationIcon.BACK,
    snackbarHostState: SnackbarHostState? = null,
    headerAction: (@Composable () -> Unit)? = null,
    headerActionWidth: Dp = KiyoriTopBarGeometry.action.dp,
    floatingActionButton: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    KiyoriSettingsTheme {
        val colors = LocalKiyoriSettingsColors.current
        val mistColors = kiyoriMistBackdropColors()
        val resolvedAppearance = com.kiyori.design.theme.LocalKiyoriResolvedAppearance.current
        val density = LocalDensity.current
        val statusBarHeight = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
        val collapseDistancePx = with(density) {
            KIYORI_SETTINGS_WORKSPACE_COLLAPSE_DISTANCE_DP.dp.toPx()
        }
        var headerOffsetPx by remember { mutableFloatStateOf(0f) }
        val nestedScrollConnection = remember(collapseDistancePx) {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    // 输入框 bringIntoView / IME 自动滚动不能改变标题及内容起点。
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    if (available.y >= 0f) return Offset.Zero
                    val previousOffset = headerOffsetPx
                    val nextOffset = calculateKiyoriSettingsWorkspaceHeaderOffset(
                        currentOffsetPx = previousOffset,
                        availableDeltaY = available.y,
                        collapseDistancePx = collapseDistancePx,
                    )
                    headerOffsetPx = nextOffset
                    return Offset(x = 0f, y = previousOffset - nextOffset)
                }

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    if (available.y <= 0f) return Offset.Zero
                    val previousOffset = headerOffsetPx
                    val nextOffset = calculateKiyoriSettingsWorkspaceHeaderOffset(
                        currentOffsetPx = previousOffset,
                        availableDeltaY = available.y,
                        collapseDistancePx = collapseDistancePx,
                    )
                    headerOffsetPx = nextOffset
                    return Offset(x = 0f, y = previousOffset - nextOffset)
                }
            }
        }
        val collapseProgress by remember(headerOffsetPx, collapseDistancePx) {
            derivedStateOf {
                (headerOffsetPx / collapseDistancePx).coerceIn(0f, 1f)
            }
        }
        val headerFrame = calculateKiyoriSettingsHeaderFrame(collapseProgress)
        val shouldCaptureGlass = rememberShouldRenderRealtimeLiquidGlass()
        val headerBackdrop = if (shouldCaptureGlass) com.kiyori.design.theme.rememberKiyoriSolidLayerBackdrop() else null
        val overlayHost = remember { com.kiyori.ui.components.KiyoriOverlayHostState() }
        CompositionLocalProvider(com.kiyori.ui.components.LocalKiyoriOverlayHost provides overlayHost) {
        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .nestedScroll(nestedScrollConnection),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (headerBackdrop != null) Modifier.layerBackdrop(headerBackdrop) else Modifier)
                    .background(androidx.compose.material3.MaterialTheme.colorScheme.background)
                    .kiyoriMistBackdrop(mistColors, appearance = resolvedAppearance)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    topBar = {},
                    snackbarHost = {
                        snackbarHostState?.let { state ->
                            SnackbarHost(hostState = state)
                        }
                    },
                    floatingActionButton = {
                        floatingActionButton?.invoke()
                    },
                    containerColor = Color.Transparent,
                    contentColor = colors.primaryText,
                    // AppContent 已通过 inset modifier 消费导航栏和 IME。这里不能再把
                    // safeDrawing（包含 IME）转成未消费的普通 padding，制造第二块空白。
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                ) { innerPadding ->
                    content(
                        PaddingValues(
                            top = statusBarHeight + headerFrame.contentHeightDp.dp,
                            bottom = innerPadding.calculateBottomPadding(),
                        ),
                    )
                }
            }
            CompositionLocalProvider(LocalLiquidGlassBackdrop provides headerBackdrop) {
                KiyoriCollapsingSettingsHeader(
                    title = title,
                    onBack = onBack,
                    navigationIcon = navigationIcon,
                    headerAction = headerAction,
                    headerActionWidth = headerActionWidth,
                    statusBarHeight = statusBarHeight,
                    frame = headerFrame,
                    veilAlpha = (collapseProgress * 1.4f).coerceIn(0f, 1f),
                    modifier = Modifier.zIndex(1f),
                )
                com.kiyori.ui.components.KiyoriOverlayHostLayer(
                    state = overlayHost,
                    modifier = Modifier.zIndex(60f),
                )
            }
        }
        }
    }
}
