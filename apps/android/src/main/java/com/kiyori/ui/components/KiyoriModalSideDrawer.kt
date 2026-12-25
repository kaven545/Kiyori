package com.kiyori.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.calculateKiyoriDrawerWidthDp
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriSurfaceTier
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriIsDarkSurface
import kotlinx.coroutines.launch

/** 供 AI 对话内嵌会话历史抽屉感知宿主 AI 功能抽屉的打开态，互斥关闭以杜绝双遮罩叠层。 */
internal val LocalKiyoriAiDrawerOpen = compositionLocalOf { false }

private val KiyoriSideDrawerShape = RoundedCornerShape(
    topStart = 0.dp,
    topEnd = 28.dp,
    bottomEnd = 28.dp,
    bottomStart = 0.dp,
)

/**
 * 全应用四个主左抽屉（AI 功能、AI 会话历史、文件存储、音乐导航）与扩展侧栏共享的唯一表面基元：
 * - 背景与材质全高连续延伸至状态栏与底部导航栏背后，消除顶部状态栏露黑条；
 * - 无系统实时模糊时统一采用不透明 [KiyoriSurfaceTier.SHEET] 回退底 + 柔和晨雾渐变光晕与主题包底纹；
 * - 统一 28dp 末端圆角、RTL 镜像顶缘高光（rim）、0.5dp 尾侧发丝描边及单源投影高度；
 * - 可选在表面内部消费一次 [statusBarsPadding]，避免调用方外层裁切抽屉背景或重复加顶部留白。
 */
@Composable
internal fun KiyoriDrawerSurface(
    modifier: Modifier = Modifier,
    applyInternalStatusBarPadding: Boolean = true,
    content: @Composable () -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isDarkSurface = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)
    val sheet = kiyoriSurfaceTier(KiyoriSurfaceTier.SHEET)
    val mist = kiyoriMistBackdropColors()
    val resolvedAppearance = LocalKiyoriResolvedAppearance.current

    Surface(
        modifier = modifier
            .fillMaxSize()
            .drawWithContent {
                drawContent()
                val strokePx = KiyoriSurfaceTokens.outlineWidth.toPx().coerceAtLeast(0.5.dp.toPx())
                val cornerPx = 28.dp.toPx()
                val edge = if (rtl) strokePx / 2f else size.width - strokePx / 2f
                drawLine(
                    color = sheet.hairline,
                    start = Offset(edge, cornerPx),
                    end = Offset(edge, (size.height - cornerPx).coerceAtLeast(cornerPx)),
                    strokeWidth = strokePx,
                )
                if (sheet.rim.alpha > 0f && size.width > cornerPx) {
                    val rimStart = if (rtl) size.width else 0f
                    val rimEnd = if (rtl) cornerPx else (size.width - cornerPx).coerceAtLeast(0f)
                    drawLine(
                        brush = Brush.horizontalGradient(
                            0f to sheet.rim,
                            0.85f to sheet.rim.copy(alpha = sheet.rim.alpha * 0.4f),
                            1f to Color.Transparent,
                            startX = rimStart,
                            endX = rimEnd,
                        ),
                        start = Offset(rimStart, strokePx / 2f),
                        end = Offset(rimEnd, strokePx / 2f),
                        strokeWidth = maxOf(strokePx, 0.8.dp.toPx()),
                    )
                }
            },
        shape = KiyoriSideDrawerShape,
        color = sheet.fallbackFill,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        shadowElevation = KiyoriSurfaceTokens.drawerShadowElevation(isDarkSurface),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .kiyoriMistBackdrop(mist, glow = true, appearance = resolvedAppearance)
                .then(if (applyInternalStatusBarPadding) Modifier.statusBarsPadding() else Modifier),
        ) {
            content()
        }
    }
}

/** 计算 RTL 感知的侧栏拖动关闭进度（0f 保持打开，1f 完全关闭）。 */
internal fun resolveKiyoriSideDrawerDragProgress(
    cumulativeDeltaPx: Float,
    drawerWidthPx: Float,
    isRtl: Boolean,
): Float {
    if (drawerWidthPx <= 0f) return 0f
    // LTR 向左（负 delta）关闭；RTL 向右（正 delta）关闭。
    val closingDistancePx = if (isRtl) cumulativeDeltaPx else -cumulativeDeltaPx
    return (closingDistancePx / drawerWidthPx).coerceIn(0f, 1f)
}

/** 判断手势释放时是否应当关闭侧栏（支持距离阈值与关闭方向快滑速度阈值）。 */
internal fun shouldDismissKiyoriSideDrawerOnRelease(
    dragProgress: Float,
    thresholdFraction: Float = 0.28f,
    closingVelocityPxPerSec: Float = 0f,
    velocityThresholdPxPerSec: Float = 900f,
): Boolean = dragProgress >= thresholdFraction || (dragProgress > 0.05f && closingVelocityPxPerSec >= velocityThresholdPxPerSec)

/** 计算基于窗格边界与布局方向（LTR/RTL）的有效折叠屏避让宽度（dp）。 */
internal fun resolveKiyoriDrawerFoldLimitDp(
    windowWidthDp: Float,
    foldLeftDp: Float?,
    foldRightDp: Float?,
    isRtl: Boolean,
): Float? {
    return if (isRtl) {
        foldRightDp?.let { right -> (windowWidthDp - right).takeIf { it > 0f } }
    } else {
        foldLeftDp?.takeIf { it > 0f }
    }
}

/**
 * AI 功能、AI 会话历史、文件存储、音乐导航、图片生成与角色卡共用的统一模态侧抽屉宿主：
 * - 共享连续无断崖宽度几何与 LTR/RTL 双向折叠屏竖向铰链避让；
 * - 表面全高延伸至系统状态栏背后，内部单次消费状态栏安全区；
 * - 对照 dsh-Go `drawer_drag.dart` 实现不抢占点击与列表竖向滚动的跟手滑动关闭、外部协同拖动进度与单一 Back 所有权。
 */
@Composable
internal fun KiyoriModalSideDrawer(
    isOpen: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    backHandlerEnabled: Boolean = true,
    dismissLabel: String? = null,
    swipeToDismissEnabled: Boolean = true,
    applyInternalStatusBarPadding: Boolean = true,
    overrideWidth: Dp? = null,
    externalDragProgressProvider: (() -> Float)? = null,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reducedMotion = rememberKiyoriReducedMotion()
    val viewConfiguration = LocalViewConfiguration.current
    val scope = rememberCoroutineScope()
    val separatingFoldBoundsPx = rememberSeparatingVerticalFoldBoundsPx()
    val visibilityFraction by
        animateFloatAsState(
            targetValue = if (isOpen) 1f else 0f,
            animationSpec = KiyoriMotion.emphasizedEffectsSpec(reducedMotion),
            label = "kiyoriSideDrawerVisibility",
        )
    var isDragging by remember { mutableStateOf(false) }
    var dragCloseFraction by remember { mutableFloatStateOf(0f) }
    val snapBackAnim = remember { Animatable(0f) }

    LaunchedEffect(isOpen) {
        if (!isOpen) {
            isDragging = false
            dragCloseFraction = 0f
            snapBackAnim.snapTo(0f)
        }
    }

    val isVisible = isOpen || visibilityFraction > 0.001f

    if (backHandlerEnabled) {
        BackHandler(enabled = isVisible) {
            if (isOpen) {
                onDismiss()
            }
        }
    }

    if (!isVisible) {
        return
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val foldLimitDp =
            separatingFoldBoundsPx?.let { (leftPx, rightPx) ->
                resolveKiyoriDrawerFoldLimitDp(
                    windowWidthDp = maxWidth.value,
                    foldLeftDp = leftPx / density.density,
                    foldRightDp = rightPx / density.density,
                    isRtl = rtl,
                )
            }
        val drawerWidth =
            overrideWidth?.let { custom ->
                foldLimitDp?.let { minOf(custom, it.dp) } ?: custom
            }
                ?: calculateKiyoriDrawerWidthDp(
                    windowWidthDp = maxWidth.value,
                    separatingFoldLeftDp = foldLimitDp,
                ).dp
        val drawerWidthPx = with(density) { drawerWidth.toPx() }.coerceAtLeast(1f)
        val horizontalSlopPx = with(density) { 8.dp.toPx() }.coerceAtLeast(viewConfiguration.touchSlop * 0.5f)
        val verticalYieldSlopPx = viewConfiguration.touchSlop
        val backgroundInteractionSource = remember { MutableInteractionSource() }
        val drawerInteractionSource = remember { MutableInteractionSource() }
        val isDarkSurface = resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)

        val activeDragClose = if (isDragging) dragCloseFraction else snapBackAnim.value
        val effectiveOpenFraction = (visibilityFraction * (1f - activeDragClose)).coerceIn(0f, 1f)

        // 对照 dsh-Go drawer_drag.dart：pointer down 绝不表态，轻点与竖向列表滚动优先放行；
        // 仅当横向位移过 slop 且朝关闭方向时才接管该手势，并保留 slop 期间累计位移防止起手跳变。
        val swipeDismissModifier =
            if (swipeToDismissEnabled && isOpen) {
                Modifier.pointerInput(rtl, drawerWidthPx, isOpen, horizontalSlopPx, verticalYieldSlopPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var accumDx = 0f
                        var accumDy = 0f
                        var dragAccepted = false
                        var yieldedToVertical = false
                        val velocityTracker = VelocityTracker()
                        velocityTracker.addPosition(down.uptimeMillis, down.position)

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (dragAccepted) {
                                    val velocityX = velocityTracker.calculateVelocity().x
                                    val closingVelocity = if (rtl) velocityX else -velocityX
                                    val current = dragCloseFraction
                                    isDragging = false
                                    if (
                                        shouldDismissKiyoriSideDrawerOnRelease(
                                            dragProgress = current,
                                            closingVelocityPxPerSec = closingVelocity,
                                        )
                                    ) {
                                        dragCloseFraction = 0f
                                        scope.launch { snapBackAnim.snapTo(0f) }
                                        onDismiss()
                                    } else {
                                        dragCloseFraction = 0f
                                        scope.launch {
                                            snapBackAnim.snapTo(current)
                                            snapBackAnim.animateTo(0f, KiyoriMotion.standardEffectsSpec(reducedMotion))
                                        }
                                    }
                                }
                                break
                            }

                            val delta = change.positionChange()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)

                            if (!dragAccepted) {
                                if (yieldedToVertical || change.isConsumed) continue
                                accumDx += delta.x
                                accumDy += delta.y
                                if (abs(accumDy) > verticalYieldSlopPx && abs(accumDy) > abs(accumDx)) {
                                    yieldedToVertical = true
                                    continue
                                }
                                if (abs(accumDx) >= horizontalSlopPx && abs(accumDx) > abs(accumDy)) {
                                    val closingSignal = if (rtl) accumDx else -accumDx
                                    if (closingSignal > 0f) {
                                        dragAccepted = true
                                        isDragging = true
                                        scope.launch { snapBackAnim.stop() }
                                        dragCloseFraction =
                                            resolveKiyoriSideDrawerDragProgress(
                                                cumulativeDeltaPx = accumDx,
                                                drawerWidthPx = drawerWidthPx,
                                                isRtl = rtl,
                                            )
                                        change.consume()
                                    }
                                }
                            } else {
                                accumDx += delta.x
                                dragCloseFraction =
                                    resolveKiyoriSideDrawerDragProgress(
                                        cumulativeDeltaPx = accumDx,
                                        drawerWidthPx = drawerWidthPx,
                                        isRtl = rtl,
                                    )
                                change.consume()
                            }
                        }
                    }
                }
            } else {
                Modifier
            }

        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val externalProgress = externalDragProgressProvider?.invoke()?.coerceIn(0f, 1f) ?: 0f
                        alpha = (effectiveOpenFraction * (1f - externalProgress)).coerceIn(0f, 1f)
                    }
                    .background(
                        MaterialTheme.colorScheme.scrim.copy(
                            alpha = KiyoriSurfaceTokens.modalScrimAlphaFor(isDarkSurface),
                        ),
                    )
                    .then(
                        if (dismissLabel != null) {
                            Modifier.semantics {
                                contentDescription = dismissLabel
                                role = Role.Button
                            }
                        } else {
                            Modifier
                        },
                    )
                    .clickable(
                        interactionSource = backgroundInteractionSource,
                        indication = null,
                        onClick = { if (isOpen) onDismiss() },
                    )
                    .then(swipeDismissModifier),
        )

        Box(
            modifier =
                Modifier
                    .width(drawerWidth)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val externalProgress = externalDragProgressProvider?.invoke()?.coerceIn(0f, 1f) ?: 0f
                        val combinedClose = (1f - effectiveOpenFraction + externalProgress).coerceIn(0f, 1f)
                        translationX = (if (rtl) 1f else -1f) * drawerWidthPx * combinedClose
                        if (externalProgress > 0f) {
                            alpha = (1f - externalProgress * 0.85f).coerceIn(0f, 1f)
                        }
                    }
                    .clickable(
                        interactionSource = drawerInteractionSource,
                        indication = null,
                        onClick = {},
                    )
                    .then(swipeDismissModifier)
                    .zIndex(1f),
        ) {
            KiyoriDrawerSurface(
                applyInternalStatusBarPadding = applyInternalStatusBarPadding,
                content = content,
            )
        }
    }
}

@Composable
internal fun rememberSeparatingVerticalFoldBoundsPx(): Pair<Int, Int>? {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivityOrNull() } ?: return null
    val foldBoundsPx by
        produceState<Pair<Int, Int>?>(initialValue = null, activity) {
            WindowInfoTracker.getOrCreate(context)
                .windowLayoutInfo(activity)
                .collect { layoutInfo ->
                    value =
                        layoutInfo.displayFeatures
                            .filterIsInstance<FoldingFeature>()
                            .filter { feature ->
                                feature.isSeparating &&
                                    feature.orientation == FoldingFeature.Orientation.VERTICAL &&
                                    feature.bounds.left > 0
                            }
                            .minByOrNull { feature -> feature.bounds.left }
                            ?.let { it.bounds.left to it.bounds.right }
                }
        }
    return foldBoundsPx
}

@Composable
internal fun rememberSeparatingVerticalFoldLeftPx(): Int? =
    rememberSeparatingVerticalFoldBoundsPx()?.first

private tailrec fun Context.findActivityOrNull(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivityOrNull()
        else -> null
    }
