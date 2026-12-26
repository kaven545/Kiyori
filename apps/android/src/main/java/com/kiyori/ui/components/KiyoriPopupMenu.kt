package com.kiyori.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.kiyori.design.theme.KiyoriLiquidGlassConfig
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriThemeSurfacePreset
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.LocalLiquidGlassBackdrop
import com.kiyori.design.theme.kiyoriFloatingLiquidGlass
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.rememberShouldRenderRealtimeLiquidGlass
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import kotlin.math.roundToInt

internal const val KIYORI_MENU_MIN_WIDTH_DP = 156
internal const val KIYORI_MENU_MAX_HEIGHT_DP = 360

/** 先沿按钮的末端边缘对齐。底部空间不足时向上展开，超长菜单留在可视窗口内滚动。 */
internal class KiyoriMenuPosition(
    private val gap: Int,
    private val margin: Int,
    private val onOriginResolved: ((TransformOrigin) -> Unit)? = null,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val right = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val bottom = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        val dx = minOf(margin, right / 2)
        val dy = minOf(margin, bottom / 2)
        val x = if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - popupContentSize.width
            else anchorBounds.left
        val below = anchorBounds.bottom + gap
        val above = anchorBounds.top - gap - popupContentSize.height
        val y = when {
            below <= bottom - dy -> below
            above >= dy -> above
            anchorBounds.center.y < windowSize.height / 2 -> bottom - dy
            else -> dy
        }
        val clampedX = x.coerceIn(dx, right - dx)
        val clampedY = y.coerceIn(dy, bottom - dy)
        onOriginResolved?.invoke(
            TransformOrigin(
                pivotFractionX = ((anchorBounds.center.x - clampedX).toFloat() / popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                pivotFractionY = if (clampedY + popupContentSize.height <= anchorBounds.top) 1f else 0f,
            ),
        )
        return IntOffset(clampedX, clampedY)
    }
}

/**
 * 全软件 A 类轻量锚点菜单：
 * - 页面存在同窗 `LocalKiyoriOverlayHost` 与真实 `LocalLiquidGlassBackdrop` 时，优先在同窗口顶层渲染，
 *   获得与设置首页主题菜单一致的 L1 真液态玻璃折射；
 * - 处于独立 Dialog、WebView/SurfaceView 或单测环境时，自动回退独立 `Popup` 窗口并采用 L2 零透字晨雾磨砂。
 */
@Composable
internal fun KiyoriPopupMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = expanded
    val mounted = expanded || state.currentState || !state.isIdle
    val host = LocalKiyoriOverlayHost.current
    val backdrop = LocalLiquidGlassBackdrop.current
    val realtimeGlass = rememberShouldRenderRealtimeLiquidGlass()
    var anchorBounds by remember { mutableStateOf<IntRect?>(null) }

    // 锚点坐标系始终跟随父级 Box，不占布局体积，也不受滚动容器裁切。
    if (host != null) {
        Spacer(
            Modifier.size(0.dp).onGloballyPositioned { coords ->
                val parent = coords.parentLayoutCoordinates ?: coords
                val rect = parent.boundsInWindow()
                val next = IntRect(
                    left = rect.left.roundToInt(),
                    top = rect.top.roundToInt(),
                    right = rect.right.roundToInt(),
                    bottom = rect.bottom.roundToInt(),
                )
                if (anchorBounds != next) anchorBounds = next
            },
        )
    }

    val entryId = remember { Any() }
    val useSameWindowOverlay = host != null && backdrop != null && realtimeGlass &&
        anchorBounds != null && host.hostBoundsInWindow != null

    if (host != null && !useSameWindowOverlay) {
        host.remove(entryId)
    }
    DisposableEffect(host, entryId) {
        onDispose { host?.remove(entryId) }
    }

    if (!mounted) {
        host?.remove(entryId)
        return
    }

    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var origin by remember(rtl) { mutableStateOf(TransformOrigin(if (rtl) 0f else 1f, 0f)) }
    val position = remember(density) {
        with(density) {
            KiyoriMenuPosition(4.dp.roundToPx(), 8.dp.roundToPx()) { resolved ->
                if (origin != resolved) origin = resolved
            }
        }
    }
    val dismissLatest by rememberUpdatedState(onDismissRequest)
    val contentLatest by rememberUpdatedState(content)
    val modifierLatest by rememberUpdatedState(modifier)

    if (useSameWindowOverlay && host != null) {
        val capturedAnchor = anchorBounds!!
        host.upsert(
            KiyoriOverlayEntry(
                id = entryId,
                onDismiss = { dismissLatest() },
                content = { hostBounds ->
                    val layoutDirection = LocalLayoutDirection.current
                    val localAnchor = IntRect(
                        left = capturedAnchor.left - hostBounds.left,
                        top = capturedAnchor.top - hostBounds.top,
                        right = capturedAnchor.right - hostBounds.left,
                        bottom = capturedAnchor.bottom - hostBounds.top,
                    )
                    val safeTop = WindowInsets.safeDrawing.getTop(density)
                    val safeBottom = WindowInsets.safeDrawing.getBottom(density)
                    val safeLeft = WindowInsets.safeDrawing.getLeft(density, layoutDirection)
                    val safeRight = WindowInsets.safeDrawing.getRight(density, layoutDirection)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) { detectTapGestures { dismissLatest() } },
                    ) {
                        Layout(
                            content = {
                                Box(Modifier.pointerInput(Unit) {}) {
                                    KiyoriMenuVisibility(expanded, state = state, transformOrigin = origin) { motion ->
                                        KiyoriMenuPanel(modifierLatest.then(motion)) { contentLatest() }
                                    }
                                }
                            },
                        ) { measurables, constraints ->
                            val usableW = (constraints.maxWidth - safeLeft - safeRight).coerceAtLeast(1)
                            val usableH = (constraints.maxHeight - safeTop - safeBottom).coerceAtLeast(1)
                            val childConstraints = Constraints(
                                minWidth = 0,
                                maxWidth = usableW,
                                minHeight = 0,
                                maxHeight = usableH,
                            )
                            val placeable = measurables.firstOrNull()?.measure(childConstraints)
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                if (placeable != null) {
                                    val safeAnchor = IntRect(
                                        left = localAnchor.left - safeLeft,
                                        top = localAnchor.top - safeTop,
                                        right = localAnchor.right - safeLeft,
                                        bottom = localAnchor.bottom - safeTop,
                                    )
                                    val offset = position.calculatePosition(
                                        anchorBounds = safeAnchor,
                                        windowSize = IntSize(usableW, usableH),
                                        layoutDirection = layoutDirection,
                                        popupContentSize = IntSize(placeable.width, placeable.height),
                                    )
                                    placeable.placeRelative(safeLeft + offset.x, safeTop + offset.y)
                                }
                            }
                        }
                    }
                },
            ),
        )
        return
    }

    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        // Popup 与宿主不是同一个渲染窗口，禁止跨窗口采样宿主的图层；无采样层时自动走 L2 零透字晨雾磨砂。
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides null) {
            KiyoriMenuVisibility(expanded, state = state, transformOrigin = origin) { motion ->
                KiyoriMenuPanel(modifier.then(motion), content)
            }
        }
    }
}

/** 同窗口的设置菜单只缩放面板，外部点击区域保持全屏。 */
@Composable
internal fun KiyoriMenuVisibility(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    state: MutableTransitionState<Boolean> = remember { MutableTransitionState(false) },
    transformOrigin: TransformOrigin = TransformOrigin(
        if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 1f,
        0f,
    ),
    content: @Composable (Modifier) -> Unit,
) {
    val reduced = rememberKiyoriReducedMotion()
    state.targetState = expanded
    AnimatedVisibility(
        visibleState = state,
        modifier = modifier,
        enter = if (reduced) EnterTransition.None else fadeIn(tween(140)),
        exit = if (reduced) ExitTransition.None else fadeOut(tween(90)),
    ) {
        val motion = if (reduced) Modifier else Modifier.animateEnterExit(
            enter = scaleIn(tween(140), initialScale = 0.94f, transformOrigin = transformOrigin),
            exit = ExitTransition.None,
        )
        content(motion)
    }
}

/**
 * 与主题快捷菜单一致的三级自适应浮层材质：
 * - L1（同窗且具备实时液态玻璃采样源）：真液态玻璃折射模糊 + 切面高光；
 * - L2（跨窗/无采样源/WebView/省电回退）：高实度晨雾磨砂底（零透字重影）+ 0.5dp 发丝描边 + 顶缘高光 + 8dp 投影；
 * - L3（降低透明度/关闭玻璃/SOLID 预设）：纯净高对比主题表面 + 0.5dp 描边 + 8dp 投影。
 */
@Composable
internal fun Modifier.kiyoriPopupPanelSurface(
    shape: CornerBasedShape = KiyoriUiShapes.popupMenu,
): Modifier {
    val scheme = MaterialTheme.colorScheme
    val isDark = resolveKiyoriIsDarkSurface(scheme)
    val resolved = LocalKiyoriResolvedAppearance.current
    val config = resolved?.config
    val glass = config?.liquidGlass ?: KiyoriLiquidGlassConfig()
    val solidOnly = config?.reduceTransparency == true ||
        !glass.enabled ||
        (resolved != null && resolved.surfacePreset != KiyoriThemeSurfacePreset.GLASS)
    val realtimeEnabled = !solidOnly && rememberShouldRenderRealtimeLiquidGlass(glass)
    val backdrop = if (realtimeEnabled) LocalLiquidGlassBackdrop.current else null

    if (backdrop != null) {
        return this
            .kiyoriFloatingLiquidGlass(
                shape = shape,
                containerColor = if (isDark) scheme.surfaceContainerHigh else Color.White,
                shadowElevation = 8.dp,
                glassConfig = glass.copy(opacityPercent = glass.opacityPercent.coerceAtLeast(56)),
                backdropOverride = backdrop,
            )
            .clip(shape)
    }

    if (solidOnly) {
        return this
            .shadow(8.dp, shape)
            .background(scheme.surfaceContainerHigh, shape)
            .border(KiyoriSurfaceTokens.outlineWidth, scheme.outlineVariant.copy(alpha = 0.60f), shape)
            .clip(shape)
    }

    // L2 零透字晨雾磨砂：绝不用低透明无模糊白层导致底层文字重影穿帮。
    val mist = kiyoriMistBackdropColors()
    val shadowColor = if (isDark) Color.Black.copy(alpha = 0.30f) else mist.chromeShadow
    val sheenTop = if (isDark) Color.White.copy(alpha = 0.05f) else mist.backdropTop.copy(alpha = 0.28f)
    return this
        .shadow(
            elevation = 8.dp,
            shape = shape,
            clip = false,
            ambientColor = shadowColor,
            spotColor = shadowColor,
        )
        .clip(shape)
        .background(mist.sheetFallbackFill, shape)
        .drawWithCache {
            val outline = shape.createOutline(size, layoutDirection, this)
            val strokePx = maxOf(KiyoriSurfaceTokens.outlineWidth.toPx(), 0.5.dp.toPx())
            val rimPx = maxOf(strokePx, 0.9.dp.toPx())
            val sheenBrush = Brush.verticalGradient(
                0f to sheenTop,
                0.42f to Color.Transparent,
                startY = 0f,
                endY = size.height.coerceAtLeast(1f),
            )
            val rimBrush = if (mist.sheetRim.alpha > 0f) {
                Brush.verticalGradient(
                    0f to mist.sheetRim,
                    0.26f to Color.Transparent,
                    startY = 0f,
                    endY = minOf(size.height, 96.dp.toPx()).coerceAtLeast(1f),
                )
            } else null
            onDrawWithContent {
                drawOutline(outline = outline, brush = sheenBrush)
                drawContent()
                drawOutline(outline = outline, color = mist.sheetHairline, style = Stroke(width = strokePx))
                if (rimBrush != null) {
                    drawOutline(outline = outline, brush = rimBrush, style = Stroke(width = rimPx))
                }
            }
        }
}

@Composable
internal fun KiyoriMenuPanel(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
        Column(
            modifier.widthIn(min = KIYORI_MENU_MIN_WIDTH_DP.dp, max = 260.dp)
                .heightIn(max = KIYORI_MENU_MAX_HEIGHT_DP.dp)
                .width(IntrinsicSize.Max).kiyoriPopupPanelSurface()
                .verticalScroll(rememberScrollState()).padding(6.dp),
            content = content,
        )
    }
}

/** 表单锚定下拉菜单统一外壳：沿用 22dp 圆角与 L2 零透字晨雾表面，保留表单输入框原有焦点与宽度同步行为。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExposedDropdownMenuBoxScope.KiyoriExposedDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    matchAnchorWidth: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val scheme = MaterialTheme.colorScheme
    val resolved = LocalKiyoriResolvedAppearance.current
    val solidOnly = resolved?.config?.reduceTransparency == true ||
        (resolved != null && resolved.surfacePreset != KiyoriThemeSurfacePreset.GLASS) ||
        resolved?.config?.liquidGlass?.enabled == false
    val container = if (solidOnly) scheme.surfaceContainerHigh else mist.sheetFallbackFill
    val border = BorderStroke(
        KiyoriSurfaceTokens.outlineWidth,
        if (solidOnly) scheme.outlineVariant.copy(alpha = 0.60f) else mist.sheetHairline,
    )
    ExposedDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.heightIn(max = KIYORI_MENU_MAX_HEIGHT_DP.dp),
        matchAnchorWidth = matchAnchorWidth,
        shape = KiyoriUiShapes.popupMenu,
        containerColor = container,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        border = border,
    ) {
        Column(Modifier.padding(horizontal = 6.dp), content = content)
    }
}

/** selected 用于互斥单选，checked 用于独立多选开关；普通导航和命令不预留勾选列。 */
@Composable
internal fun KiyoriMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    selected: Boolean? = null,
    destructive: Boolean = false,
    checked: Boolean? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val active = selected == true || checked == true
    val ink = when {
        !enabled -> scheme.onSurface.copy(alpha = 0.38f)
        destructive -> scheme.error
        active -> scheme.primary
        else -> scheme.onSurface
    }
    val action = when {
        checked != null -> Modifier.toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onClick() })
        selected != null -> Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        else -> Modifier.clickable(enabled, role = Role.Button, onClick = onClick)
    }
    Row(
        modifier.fillMaxWidth().clip(KiyoriUiShapes.control)
            .background(if (active) scheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .then(action).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides ink) {
            leadingIcon?.invoke()
            Box(Modifier.weight(1f)) {
                val style = MaterialTheme.typography.bodyMedium
                ProvideTextStyle(if (active) style.copy(fontWeight = FontWeight.SemiBold) else style, text)
            }
            when {
                active -> Icon(Icons.Default.Check, null, Modifier.size(18.dp))
                selected != null || checked != null -> Spacer(Modifier.size(18.dp))
                trailingContent != null -> trailingContent()
            }
        }
    }
}
