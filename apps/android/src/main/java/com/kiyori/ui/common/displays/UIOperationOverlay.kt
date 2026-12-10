package com.kiyori.ui.common.displays

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.services.ServiceLifecycleOwner
import com.kiyori.platform.services.floating.applyIndicatorTouchPolicy
import com.kiyori.platform.util.AppLogger
import java.util.UUID
import kotlin.math.roundToInt

/**
 * 将全屏物理像素坐标映射为覆盖层视图内的局部画布坐标。
 * 通过实时减去覆盖层视图的真实屏幕原点，消除状态栏、刘海/挖孔屏与多窗口带来的像素偏移。
 */
internal fun mapScreenPointToOverlayLocal(
    screenX: Int,
    screenY: Int,
    overlayOriginX: Int,
    overlayOriginY: Int,
): Offset = Offset(
    x = (screenX - overlayOriginX).toFloat(),
    y = (screenY - overlayOriginY).toFloat(),
)

/**
 * 显示 UI 操作视觉反馈的全屏非交互悬浮窗。
 * 支持点击、长按、滑动和文本输入的零偏移精准动效指示，并遵守 Android 12+ 触摸穿透规则。
 */
class UIOperationOverlay private constructor(private val context: Context) {
    private val TAG = "UIOperationOverlay"

    companion object {
        @Volatile
        private var instance: UIOperationOverlay? = null

        fun getInstance(context: Context): UIOperationOverlay {
            return instance ?: synchronized(this) {
                instance ?: UIOperationOverlay(context.applicationContext).also { instance = it }
            }
        }

        private const val TAP_DURATION_MS = 580L
        private const val LONG_PRESS_DURATION_MS = 780L
        private const val SWIPE_DURATION_MS = 820L
        private const val TEXT_INPUT_DURATION_MS = 1400L
        private const val AUTO_CLEANUP_DELAY_MS = 320L
    }

    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var lifecycleOwner: ServiceLifecycleOwner? = null

    data class TapEvent(
        val x: Int,
        val y: Int,
        val isLongPress: Boolean = false,
        val id: UUID = UUID.randomUUID(),
    )

    data class SwipeEvent(
        val startX: Int,
        val startY: Int,
        val endX: Int,
        val endY: Int,
        val id: UUID = UUID.randomUUID(),
    )

    data class TextInputEvent(
        val x: Int,
        val y: Int,
        val text: String,
        val id: UUID = UUID.randomUUID(),
    )

    private val tapEvents = mutableStateListOf<TapEvent>()
    private val swipeEvents = mutableStateListOf<SwipeEvent>()
    private val textInputEvents = mutableStateListOf<TextInputEvent>()

    private val handler = Handler(Looper.getMainLooper())
    private val cleanupRunnable = Runnable {
        if (tapEvents.isEmpty() && swipeEvents.isEmpty() && textInputEvents.isEmpty()) {
            dismissOverlayNow()
        }
    }

    private fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(context)

    fun requestOverlayPermission() {
        if (!hasOverlayPermission()) {
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(intent)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error requesting overlay permission", e)
            }
        }
    }

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            handler.post {
                try {
                    action()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error executing action on main thread", e)
                }
            }
        }
    }

    private fun initOverlay() {
        if (overlayView != null) return

        // 视觉反馈是纯装饰层，无权限时静默跳过，不强行弹出权限页面打断当前目标应用。
        if (!hasOverlayPermission()) {
            AppLogger.d(TAG, "Overlay permission unavailable; skipping touch visual feedback")
            return
        }

        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnMainThread { initOverlay() }
            return
        }

        try {
            windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

            @Suppress("DEPRECATION")
            val params = WindowManager.LayoutParams().apply {
                width = WindowManager.LayoutParams.MATCH_PARENT
                height = WindowManager.LayoutParams.MATCH_PARENT
                type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_FULLSCREEN
                format = PixelFormat.TRANSLUCENT
                gravity = Gravity.TOP or Gravity.START
                windowAnimations = 0
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        } else {
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                        }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    fitInsetsTypes = 0
                }
            }
            applyIndicatorTouchPolicy(context, params)

            lifecycleOwner = ServiceLifecycleOwner().apply {
                handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
                handleLifecycleEvent(Lifecycle.Event.ON_START)
                handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }

            overlayView = ComposeView(context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setViewTreeLifecycleOwner(lifecycleOwner)
                setViewTreeViewModelStoreOwner(lifecycleOwner)
                setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                setContent {
                    MaterialTheme {
                        OperationFeedbackContent(
                            tapEvents = tapEvents,
                            swipeEvents = swipeEvents,
                            textInputEvents = textInputEvents,
                        )
                    }
                }
            }

            windowManager?.addView(overlayView, params)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error adding overlay view", e)
            lifecycleOwner = null
            overlayView = null
            windowManager = null
        }
    }

    /** 显示精确坐标的点击波纹反馈（物理全屏坐标）。 */
    fun showTap(x: Int, y: Int, autoHideDelayMs: Long = TAP_DURATION_MS + 60L) {
        val event = TapEvent(x = x, y = y, isLongPress = false)
        runOnMainThread {
            handler.removeCallbacks(cleanupRunnable)
            initOverlay()
            if (overlayView == null) return@runOnMainThread
            tapEvents.add(event)
            handler.postDelayed({
                tapEvents.remove(event)
                scheduleAutoCleanup()
            }, autoHideDelayMs.coerceAtLeast(TAP_DURATION_MS))
        }
    }

    /** 显示精确坐标的长按蓄力反馈（物理全屏坐标）。 */
    fun showLongPress(x: Int, y: Int, autoHideDelayMs: Long = LONG_PRESS_DURATION_MS + 60L) {
        val event = TapEvent(x = x, y = y, isLongPress = true)
        runOnMainThread {
            handler.removeCallbacks(cleanupRunnable)
            initOverlay()
            if (overlayView == null) return@runOnMainThread
            tapEvents.add(event)
            handler.postDelayed({
                tapEvents.remove(event)
                scheduleAutoCleanup()
            }, autoHideDelayMs.coerceAtLeast(LONG_PRESS_DURATION_MS))
        }
    }

    /** 显示精确坐标的滑动流光轨迹反馈（物理全屏坐标）。 */
    fun showSwipe(startX: Int, startY: Int, endX: Int, endY: Int, autoHideDelayMs: Long = SWIPE_DURATION_MS + 60L) {
        val event = SwipeEvent(startX = startX, startY = startY, endX = endX, endY = endY)
        runOnMainThread {
            handler.removeCallbacks(cleanupRunnable)
            initOverlay()
            if (overlayView == null) return@runOnMainThread
            swipeEvents.add(event)
            handler.postDelayed({
                swipeEvents.remove(event)
                scheduleAutoCleanup()
            }, autoHideDelayMs.coerceAtLeast(SWIPE_DURATION_MS))
        }
    }

    /** 显示文本输入反馈气泡（物理全屏坐标）。 */
    fun showTextInput(x: Int, y: Int, text: String, autoHideDelayMs: Long = TEXT_INPUT_DURATION_MS) {
        val sanitized = text.trim()
        if (sanitized.isEmpty()) return
        val event = TextInputEvent(x = x, y = y, text = sanitized)
        runOnMainThread {
            handler.removeCallbacks(cleanupRunnable)
            initOverlay()
            if (overlayView == null) return@runOnMainThread
            textInputEvents.add(event)
            handler.postDelayed({
                textInputEvents.remove(event)
                scheduleAutoCleanup()
            }, autoHideDelayMs.coerceAtLeast(600L))
        }
    }

    private fun scheduleAutoCleanup() {
        handler.removeCallbacks(cleanupRunnable)
        if (tapEvents.isEmpty() && swipeEvents.isEmpty() && textInputEvents.isEmpty()) {
            handler.postDelayed(cleanupRunnable, AUTO_CLEANUP_DELAY_MS)
        }
    }

    /** 等待当前活跃动效播放结束后自动回收窗口，避免提前斩断动画。 */
    fun hide() {
        runOnMainThread {
            scheduleAutoCleanup()
        }
    }

    /** 立即移除反馈悬浮窗，确保截屏与下一次手势注入无任何视觉残留。 */
    fun hideImmediately() {
        runOnMainThread {
            dismissOverlayNow()
        }
    }

    private fun dismissOverlayNow() {
        try {
            handler.removeCallbacksAndMessages(null)
            tapEvents.clear()
            swipeEvents.clear()
            textInputEvents.clear()

            if (overlayView != null) {
                lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)

                try {
                    windowManager?.removeView(overlayView)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error removing overlay view", e)
                }

                overlayView = null
                lifecycleOwner = null
                windowManager = null
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error dismissing overlay view", e)
        }
    }
}

@Composable
private fun OperationFeedbackContent(
    tapEvents: List<UIOperationOverlay.TapEvent>,
    swipeEvents: List<UIOperationOverlay.SwipeEvent>,
    textInputEvents: List<UIOperationOverlay.TextInputEvent>,
) {
    val hostView = LocalView.current
    var originX by remember { mutableIntStateOf(0) }
    var originY by remember { mutableIntStateOf(0) }
    val locationBuffer = remember { IntArray(2) }

    fun syncWindowOrigin() {
        hostView.getLocationOnScreen(locationBuffer)
        if (originX != locationBuffer[0]) originX = locationBuffer[0]
        if (originY != locationBuffer[1]) originY = locationBuffer[1]
    }

    LaunchedEffect(tapEvents.size, swipeEvents.size, textInputEvents.size) {
        syncWindowOrigin()
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { syncWindowOrigin() },
        color = Color.Transparent,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            tapEvents.forEach { event ->
                key(event.id) {
                    val center = mapScreenPointToOverlayLocal(event.x, event.y, originX, originY)
                    if (event.isLongPress) {
                        LongPressIndicator(center = center)
                    } else {
                        TapIndicator(center = center)
                    }
                }
            }

            swipeEvents.forEach { event ->
                key(event.id) {
                    val start = mapScreenPointToOverlayLocal(event.startX, event.startY, originX, originY)
                    val end = mapScreenPointToOverlayLocal(event.endX, event.endY, originX, originY)
                    SwipeIndicator(start = start, end = end)
                }
            }

            textInputEvents.forEach { event ->
                key(event.id) {
                    val anchor = mapScreenPointToOverlayLocal(event.x, event.y, originX, originY)
                    TextInputIndicator(anchor = anchor, text = event.text)
                }
            }
        }
    }
}

private val SmoothDecelEasing = CubicBezierEasing(0.18f, 1.0f, 0.32f, 1.0f)

@Composable
private fun TapIndicator(center: Offset) {
    val density = LocalDensity.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val progress = remember { Animatable(0f) }

    LaunchedEffect(reducedMotion) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = if (reducedMotion) snap() else tween(durationMillis = 560, easing = SmoothDecelEasing),
        )
    }

    val p = progress.value
    val primaryColor = Color(0xFF4F8BFF)
    val accentColor = Color(0xFFA86BFF)

    Canvas(modifier = Modifier.fillMaxSize()) {
        with(density) {
            // 1. 柔和外发光底晕
            val haloRadius = lerp(12.dp, 38.dp, p).toPx()
            val haloAlpha = ((1f - p) * 0.28f).coerceIn(0f, 1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor.copy(alpha = haloAlpha), Color.Transparent),
                    center = center,
                    radius = haloRadius.coerceAtLeast(1f),
                ),
                radius = haloRadius,
                center = center,
            )

            // 2. 主水波纹光环
            val ring1Radius = lerp(7.dp, 34.dp, p).toPx()
            val ring1Stroke = lerp(3.2.dp, 0.6.dp, p).toPx()
            val ring1Alpha = ((1f - p) * 0.95f).coerceIn(0f, 1f)
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(primaryColor, accentColor, Color(0xFF38D9F5), primaryColor),
                    center = center,
                ),
                radius = ring1Radius,
                center = center,
                style = Stroke(width = ring1Stroke),
                alpha = ring1Alpha,
            )

            // 3. 次级延迟涟漪
            val p2 = ((p - 0.14f) / 0.86f).coerceIn(0f, 1f)
            if (p2 > 0f) {
                val ring2Radius = lerp(10.dp, 46.dp, p2).toPx()
                val ring2Stroke = lerp(2.0.dp, 0.3.dp, p2).toPx()
                val ring2Alpha = ((1f - p2) * 0.55f).coerceIn(0f, 1f)
                drawCircle(
                    color = accentColor,
                    radius = ring2Radius,
                    center = center,
                    style = Stroke(width = ring2Stroke),
                    alpha = ring2Alpha,
                )
            }

            // 4. 中心精准落点光核（前段清晰锁点，后段平滑淡出）
            val coreAlpha = ((1f - p / 0.68f)).coerceIn(0f, 1f)
            if (coreAlpha > 0f) {
                val coreScale = if (p < 0.22f) 1f - 0.22f * (p / 0.22f) else 0.78f + 0.35f * ((p - 0.22f) / 0.46f)
                val coreRadius = (7.5.dp.toPx() * coreScale).coerceAtLeast(2f)
                drawCircle(
                    color = primaryColor,
                    radius = coreRadius,
                    center = center,
                    alpha = coreAlpha * 0.9f,
                )
                drawCircle(
                    color = Color.White,
                    radius = coreRadius * 0.46f,
                    center = center,
                    alpha = coreAlpha,
                )
            }
        }
    }
}

@Composable
private fun LongPressIndicator(center: Offset) {
    val density = LocalDensity.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val progress = remember { Animatable(0f) }

    LaunchedEffect(reducedMotion) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = if (reducedMotion) snap() else tween(durationMillis = 760, easing = FastOutSlowInEasing),
        )
    }

    val p = progress.value
    val charge = (p / 0.72f).coerceIn(0f, 1f)
    val fade = if (p <= 0.72f) 1f else (1f - (p - 0.72f) / 0.28f).coerceIn(0f, 1f)
    val ringColor = Color(0xFF7B61FF)
    val coreColor = Color(0xFF4F8BFF)

    Canvas(modifier = Modifier.fillMaxSize()) {
        with(density) {
            val arcRadius = 22.dp.toPx()
            val arcStroke = 3.2.dp.toPx()

            // 背景轨道环
            drawCircle(
                color = ringColor.copy(alpha = 0.22f * fade),
                radius = arcRadius,
                center = center,
                style = Stroke(width = arcStroke),
            )

            // 顺时针蓄力进度弧
            drawArc(
                brush = Brush.sweepGradient(
                    colors = listOf(coreColor, ringColor, Color(0xFFFF6B9D), coreColor),
                    center = center,
                ),
                startAngle = -90f,
                sweepAngle = 360f * charge,
                useCenter = false,
                topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = arcStroke, cap = StrokeCap.Round),
                alpha = fade,
            )

            // 中心稳态触点
            drawCircle(
                color = coreColor,
                radius = 8.dp.toPx(),
                center = center,
                alpha = fade * 0.92f,
            )
            drawCircle(
                color = Color.White,
                radius = 3.5.dp.toPx(),
                center = center,
                alpha = fade,
            )

            // 释放扩散光波
            if (p > 0.72f) {
                val releaseT = ((p - 0.72f) / 0.28f).coerceIn(0f, 1f)
                drawCircle(
                    color = ringColor,
                    radius = lerp(22.dp, 42.dp, releaseT).toPx(),
                    center = center,
                    style = Stroke(width = lerp(2.5.dp, 0.5.dp, releaseT).toPx()),
                    alpha = (1f - releaseT) * 0.8f,
                )
            }
        }
    }
}

@Composable
private fun SwipeIndicator(start: Offset, end: Offset) {
    val density = LocalDensity.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val progress = remember { Animatable(0f) }

    LaunchedEffect(reducedMotion) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = if (reducedMotion) snap() else tween(durationMillis = 780, easing = SmoothDecelEasing),
        )
    }

    val p = progress.value
    val travel = (p / 0.76f).coerceIn(0f, 1f)
    val fade = if (p <= 0.62f) 1f else (1f - (p - 0.62f) / 0.38f).coerceIn(0f, 1f)
    val current = Offset(
        x = start.x + (end.x - start.x) * travel,
        y = start.y + (end.y - start.y) * travel,
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        with(density) {
            // 1. 起点锚环（随滑动迅速收淡）
            val startAlpha = fade * (1f - travel * 0.7f)
            drawCircle(
                color = Color(0xFF4F8BFF),
                radius = 7.dp.toPx(),
                center = start,
                style = Stroke(width = 2.dp.toPx()),
                alpha = startAlpha,
            )

            // 2. 流光渐变轨迹线
            if ((current - start).getDistance() > 1f) {
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0x224F8BFF),
                            Color(0xCC4F8BFF),
                            Color(0xFFA86BFF),
                        ),
                        start = start,
                        end = current,
                    ),
                    start = start,
                    end = current,
                    strokeWidth = 6.dp.toPx(),
                    cap = StrokeCap.Round,
                    alpha = fade,
                )
            }

            // 3. 移动中的触控光球
            drawCircle(
                color = Color(0xFF7B61FF),
                radius = 12.dp.toPx(),
                center = current,
                alpha = fade * 0.32f,
            )
            drawCircle(
                color = Color(0xFF4F8BFF),
                radius = 7.5.dp.toPx(),
                center = current,
                alpha = fade * 0.95f,
            )
            drawCircle(
                color = Color.White,
                radius = 3.5.dp.toPx(),
                center = current,
                alpha = fade,
            )
        }
    }
}

@Composable
private fun TextInputIndicator(anchor: Offset, text: String) {
    val density = LocalDensity.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val progress = remember { Animatable(0f) }

    LaunchedEffect(reducedMotion) {
        progress.animateTo(1f, animationSpec = KiyoriMotion.standardEffectsSpec(reducedMotion))
    }

    val yOffsetPx = with(density) { (anchor.y - 54.dp.toPx()).coerceAtLeast(16.dp.toPx()).roundToInt() }
    val xOffsetPx = with(density) { (anchor.x - 100.dp.toPx()).coerceAtLeast(12.dp.toPx()).roundToInt() }

    Surface(
        modifier = Modifier
            .offset { IntOffset(xOffsetPx, yOffsetPx) }
            .widthIn(max = 220.dp)
            .alpha(progress.value * 0.94f),
        shape = KiyoriUiShapes.control,
        color = Color(0xE61A1C24),
        shadowElevation = 4.dp,
    ) {
        Text(
            text = "输入：$text",
            color = Color.White,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
