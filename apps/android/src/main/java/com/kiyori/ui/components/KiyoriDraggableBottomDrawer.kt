package com.kiyori.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.onConsumedWindowInsetsChanged
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal enum class KiyoriBottomDrawerValue {
    HIDDEN,
    PARTIAL,
    EXPANDED,
}

internal const val KIYORI_BOTTOM_DRAWER_HANDLE_HEIGHT_DP = 28

private fun kiyoriBottomDrawerAnimationSpec(reducedMotion: Boolean): FiniteAnimationSpec<Float> =
    if (reducedMotion) {
        snap()
    } else {
        spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
        )
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriDraggableBottomDrawer(
    isVisible: Boolean,
    partialVisibleFraction: Float,
    onDismissRequest: () -> Unit,
    onHidden: () -> Unit,
    modifier: Modifier = Modifier,
    gesturesEnabled: Boolean = true,
    confirmDismiss: () -> Boolean = { true },
    scrimAlpha: Float = KiyoriSurfaceTokens.modalScrimAlphaFor(resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)),
    surfaceBorder: androidx.compose.foundation.BorderStroke? = null,
    dismissal: KiyoriSheetDismissal = KiyoriSheetDismissal.BOTH,
    maxWidth: Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    require(partialVisibleFraction in 0f..1f) {
        "partialVisibleFraction must be between 0 and 1"
    }

    val effectiveGesturesEnabled = gesturesEnabled && dismissal != KiyoriSheetDismissal.BUTTON
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val drawerAnimationSpec = remember(reducedMotion) { kiyoriBottomDrawerAnimationSpec(reducedMotion) }
    val scope = rememberCoroutineScope()
    val offsetFraction = remember { Animatable(1f) }
    var drawerValue by remember { mutableStateOf(KiyoriBottomDrawerValue.HIDDEN) }
    var dragStartFraction by remember { mutableFloatStateOf(1f) }
    var dragDistancePx by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var draggedFraction by remember { mutableFloatStateOf(1f) }
    var thresholdHapticFired by remember { mutableStateOf(false) }
    val presentedFraction = if (isDragging) draggedFraction else offsetFraction.value

    // 同窗抽屉可能已由宿主避开键盘或系统栏，独立 Dialog 则从自己的窗口开始计算。
    var consumed by remember { mutableStateOf(WindowInsets(0, 0, 0, 0)) }
    val sheetMaxWidth = maxWidth ?: 600.dp
    BoxWithConstraints(modifier = modifier.fillMaxSize().onConsumedWindowInsetsChanged { consumed = it }) {
        val topInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top)
        val bottomInsets = kiyoriBottomActionInsets()
        val sideInsets = bottomInsets.only(WindowInsetsSides.Horizontal)
        val remainingTop = with(density) { topInsets.exclude(consumed).getTop(this).toDp() }
        val drawerHeight = (maxHeight - remainingTop).coerceAtLeast(1.dp)
        val drawerHeightPx = with(density) { drawerHeight.toPx() }.coerceAtLeast(1f)
        // 键盘显示时提高部分展开锚点，给 Header / Footer 留出真实视口；不能仅在屏幕外 padding。
        val imeHeightPx = WindowInsets.ime.exclude(consumed).getBottom(density)
        val minimumVisibleFraction = if (imeHeightPx > 0) {
            (imeHeightPx + with(density) { 240.dp.toPx() }) / drawerHeightPx
        } else 0f
        val partialOffsetFraction = 1f - maxOf(partialVisibleFraction, minimumVisibleFraction).coerceAtMost(1f)
        val contentViewportHeight =
            resolveKiyoriBottomDrawerContentViewportHeight(
                drawerHeightDp = drawerHeight.value,
                offsetFraction = presentedFraction.coerceIn(0f, 1f),
            ).dp

        LaunchedEffect(isVisible, partialOffsetFraction) {
            if (isDragging) { offsetFraction.snapTo(draggedFraction); isDragging = false }
            if (isVisible) {
                val opening = drawerValue == KiyoriBottomDrawerValue.HIDDEN
                if (opening) {
                    drawerValue = KiyoriBottomDrawerValue.PARTIAL
                }
                offsetFraction.animateTo(
                    targetValue = drawerValue.offsetFraction(partialOffsetFraction),
                    animationSpec = if (opening) KiyoriMotion.sheetEnterSpec(reducedMotion) else drawerAnimationSpec,
                )
            } else {
                drawerValue = KiyoriBottomDrawerValue.HIDDEN
                offsetFraction.animateTo(1f, KiyoriMotion.sheetExitSpec(reducedMotion))
                onHidden()
            }
        }

        val visibleFraction = 1f - presentedFraction.coerceIn(0f, 1f)
        // 编辑器类抽屉在半展开时保持轻遮罩以不破坏实时画布原色，上拉到全展开区间平滑过渡到标准模态遮罩。
        val expandedExtraProgress =
            if (partialOffsetFraction > 0.01f) {
                ((partialOffsetFraction - presentedFraction) / partialOffsetFraction).coerceIn(0f, 1f)
            } else {
                0f
            }
        val isDarkSurface = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
        val themeModalScrim = KiyoriSurfaceTokens.modalScrimAlphaFor(isDarkSurface)
        val effectiveMaxScrim =
            scrimAlpha + (themeModalScrim - scrimAlpha).coerceAtLeast(0f) * expandedExtraProgress
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        MaterialTheme.colorScheme.scrim.copy(alpha = effectiveMaxScrim * visibleFraction),
                    )
                    .clickable(
                        enabled = isVisible && effectiveGesturesEnabled,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { if (confirmDismiss()) onDismissRequest() },
                    ),
        )

        val dragState =
            rememberDraggableState { deltaPx ->
                dragDistancePx += deltaPx
                // 每个触摸事件同步累加，不为每个像素启动协程，避免动画与拖动互相覆盖。
                draggedFraction = (dragStartFraction + dragDistancePx / drawerHeightPx).coerceIn(0f, 1f)
                val crossedThreshold = abs(dragDistancePx) >= drawerHeightPx * 0.08f
                if (crossedThreshold && !thresholdHapticFired) {
                    thresholdHapticFired = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                } else if (!crossedThreshold && thresholdHapticFired) {
                    thresholdHapticFired = false
                }
            }
        val dragModifier =
            Modifier.draggable(
                state = dragState,
                orientation = Orientation.Vertical,
                enabled = isVisible && effectiveGesturesEnabled,
                onDragStarted = {
                    dragStartFraction = offsetFraction.value
                    dragDistancePx = 0f
                    draggedFraction = dragStartFraction
                    thresholdHapticFired = false
                    isDragging = true
                    scope.launch { offsetFraction.stop() }
                },
                onDragStopped = { velocityPxPerSecond ->
                    val startValue =
                        nearestKiyoriBottomDrawerValue(
                            fraction = dragStartFraction,
                            partialOffsetFraction = partialOffsetFraction,
                        )
                    val movedEnough = abs(dragDistancePx) >= drawerHeightPx * 0.08f
                    val flungEnough = abs(velocityPxPerSecond) >= 900f
                    val direction = kiyoriBottomDrawerDragDirection(dragDistancePx, velocityPxPerSecond)
                    val movingUp = direction < 0
                    val movingDown = direction > 0
                    val targetValue =
                        when {
                            !movedEnough && !flungEnough ->
                                nearestKiyoriBottomDrawerValue(
                                    fraction = draggedFraction,
                                    partialOffsetFraction = partialOffsetFraction,
                                )
                            movingUp -> KiyoriBottomDrawerValue.EXPANDED
                            movingDown && startValue == KiyoriBottomDrawerValue.EXPANDED ->
                                KiyoriBottomDrawerValue.PARTIAL
                            movingDown -> KiyoriBottomDrawerValue.HIDDEN
                            else ->
                                nearestKiyoriBottomDrawerValue(
                                    fraction = draggedFraction,
                                    partialOffsetFraction = partialOffsetFraction,
                                )
                        }
                    // 先由宿主确认关闭；带未保存内容的页面可以拒绝，不能先隐藏后困住用户。
                    val settledValue = if (targetValue == KiyoriBottomDrawerValue.HIDDEN && !confirmDismiss()) {
                        KiyoriBottomDrawerValue.PARTIAL
                    } else targetValue
                    drawerValue = settledValue
                    scope.launch {
                        offsetFraction.stop()
                        offsetFraction.snapTo(draggedFraction)
                        isDragging = false
                        offsetFraction.animateTo(
                            settledValue.offsetFraction(partialOffsetFraction),
                            drawerAnimationSpec,
                        )
                        if (settledValue == KiyoriBottomDrawerValue.HIDDEN) onDismissRequest()
                    }
                    dragDistancePx = 0f
                },
            )

        val mistColors = kiyoriMistBackdropColors()
        val resolvedAppearance = LocalKiyoriResolvedAppearance.current
        val direction = LocalLayoutDirection.current
        val sides = sideInsets.exclude(consumed)
        val safeWidthPx = constraints.maxWidth - sides.getLeft(density, direction) - sides.getRight(density, direction)
        val constrained = sheetMaxWidth != Dp.Unspecified && safeWidthPx > with(density) { sheetMaxWidth.roundToPx() }
        // 对齐 dsh-Go SlidingGlass(tier = sheet) 降级与边缘高光纪律：
        // 无系统实时模糊时使用实润 sheetFallbackFill 叠晨雾竖向渐变，防底层正文透字，
        // 同时绘制顶部 28dp 连续圆角发丝描边与柔和顶缘高光（rim）。宽屏自动居中限宽 600dp。
        Surface(
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .consumeWindowInsets(topInsets)
                    .then(
                        if (constrained) {
                            // 先让出两侧再限宽，使面板在非对称安全区内居中。
                            Modifier.windowInsetsPadding(sideInsets).widthIn(max = sheetMaxWidth).fillMaxWidth()
                        } else {
                            Modifier.fillMaxWidth()
                        },
                    )
                    .height(drawerHeight)
                    .offset {
                        IntOffset(
                            x = 0,
                            y = (presentedFraction * drawerHeightPx).roundToInt(),
                        )
                    }
                    .drawWithContent {
                        drawContent()
                        if (surfaceBorder == null) {
                            val strokePx = KiyoriSurfaceTokens.outlineWidth.toPx().coerceAtLeast(0.5.dp.toPx())
                            val half = strokePx / 2f
                            val radiusPx = 28.dp.toPx()
                            drawRoundRect(
                                color = mistColors.sheetHairline,
                                topLeft = Offset(half, half),
                                size = Size(size.width - strokePx, size.height + radiusPx),
                                cornerRadius = CornerRadius(radiusPx, radiusPx),
                                style = Stroke(width = strokePx),
                            )
                            if (mistColors.sheetRim.alpha > 0f) {
                                val rimPx = maxOf(strokePx, 0.9.dp.toPx())
                                drawRoundRect(
                                    brush = Brush.verticalGradient(
                                        0f to mistColors.sheetRim,
                                        0.18f to Color.Transparent,
                                        startY = 0f,
                                        endY = minOf(size.height, 140.dp.toPx()),
                                    ),
                                    topLeft = Offset(half, half),
                                    size = Size(size.width - strokePx, size.height + radiusPx),
                                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                                    style = Stroke(width = rimPx),
                                )
                            }
                        }
                    },
            shape = KiyoriUiShapes.sheet,
            color = mistColors.sheetFallbackFill,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = surfaceBorder,
            tonalElevation = 0.dp,
            shadowElevation = KiyoriSurfaceTokens.bottomSheetShadowElevation(isDarkSurface),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .kiyoriMistBackdrop(mistColors, glow = false, appearance = resolvedAppearance)
                    // 窄窗背景铺到边缘，拉柄与正文在内侧避让。限宽面板此处已消费。
                    .windowInsetsPadding(sideInsets),
            ) {
                if (dismissal != KiyoriSheetDismissal.BUTTON) {
                    val handleDescription =
                        "${stringResource(R.string.expand_verb)} / ${stringResource(R.string.collapse_verb)}"
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(KIYORI_BOTTOM_DRAWER_HANDLE_HEIGHT_DP.dp)
                                .then(dragModifier)
                                .clickable(enabled = isVisible && effectiveGesturesEnabled, role = Role.Button) {
                                    val targetValue =
                                        if (drawerValue == KiyoriBottomDrawerValue.EXPANDED) {
                                            KiyoriBottomDrawerValue.PARTIAL
                                        } else {
                                            KiyoriBottomDrawerValue.EXPANDED
                                        }
                                    drawerValue = targetValue
                                    scope.launch {
                                        offsetFraction.stop()
                                        offsetFraction.animateTo(
                                            targetValue.offsetFraction(partialOffsetFraction),
                                            drawerAnimationSpec,
                                        )
                                    }
                                }
                                .semantics {
                                    contentDescription = handleDescription
                                    role = Role.Button
                                },
                        contentAlignment = Alignment.Center,
                    ) {
                        Spacer(
                            modifier =
                                Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .background(
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
                                        shape = KiyoriUiShapes.pill,
                                    ),
                        )
                    }
                } else {
                    Spacer(Modifier.height(10.dp))
                }

                CompositionLocalProvider(
                    LocalKiyoriSheetDismissal provides dismissal,
                    LocalKiyoriSheetDragModifier provides if (effectiveGesturesEnabled) dragModifier else Modifier,
                ) {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                // 抽屉 Surface 保持完整高度以稳定偏移动画；内容视口必须跟随实际可见高度，
                                // 否则部分展开时列表会测量到屏幕外，末尾项目与固定操作区无法触达。
                                .height(contentViewportHeight)
                                .windowInsetsPadding(bottomInsets.only(WindowInsetsSides.Bottom))
                                .imePadding(),
                        content = content,
                    )
                }
            }
        }
    }
}

internal fun resolveKiyoriBottomDrawerContentViewportHeight(
    drawerHeightDp: Float,
    offsetFraction: Float,
): Float {
    require(drawerHeightDp > 0f) { "drawerHeightDp must be positive" }
    require(offsetFraction in 0f..1f) { "offsetFraction must be between 0 and 1" }
    val visibleDrawerHeightDp = drawerHeightDp * (1f - offsetFraction)
    return (visibleDrawerHeightDp - KIYORI_BOTTOM_DRAWER_HANDLE_HEIGHT_DP).coerceAtLeast(0f)
}

/** 快速反向甩动以松手速度为准，慢拖才以总位移决定方向。 */
internal fun kiyoriBottomDrawerDragDirection(distancePx: Float, velocityPxPerSecond: Float): Int =
    when {
        abs(velocityPxPerSecond) >= 900f -> if (velocityPxPerSecond < 0f) -1 else 1
        distancePx < 0f -> -1
        distancePx > 0f -> 1
        else -> 0
    }

internal fun resolveKiyoriBottomDrawerPartialFraction(
    widthDp: Float,
    heightDp: Float,
    fontScale: Float = 1f,
): Float {
    require(widthDp > 0f) { "widthDp must be positive" }
    require(heightDp > 0f) { "heightDp must be positive" }
    // Unified full-height promotion when ultra-short landscape or very large font cannot fit
    // header + action area + at least one content row at partial height.
    if (heightDp < 400f || (fontScale >= 1.8f && heightDp < 620f)) {
        return 1f
    }
    return when {
        widthDp < 600f -> if (widthDp > heightDp) 0.78f else 0.64f
        widthDp < 840f -> 0.68f
        else -> 0.72f
    }
}

private fun KiyoriBottomDrawerValue.offsetFraction(partialOffsetFraction: Float): Float =
    when (this) {
        KiyoriBottomDrawerValue.HIDDEN -> 1f
        KiyoriBottomDrawerValue.PARTIAL -> partialOffsetFraction
        KiyoriBottomDrawerValue.EXPANDED -> 0f
    }

private fun nearestKiyoriBottomDrawerValue(
    fraction: Float,
    partialOffsetFraction: Float,
): KiyoriBottomDrawerValue =
    KiyoriBottomDrawerValue.entries.minBy { value ->
        abs(fraction - value.offsetFraction(partialOffsetFraction))
    }
