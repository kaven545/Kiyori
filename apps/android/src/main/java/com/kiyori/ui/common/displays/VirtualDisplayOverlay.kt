package com.kiyori.ui.common.displays

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Minimize
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.services.ServiceLifecycleOwner
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.agent.BackgroundAppTaskManager
import com.kiyori.runtime.tools.agent.PhoneAgentJobRegistry
import com.kiyori.runtime.tools.agent.ShowerController
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 独立虚拟屏悬浮小窗（PiP）：
 * - 应用在独立虚拟显示屏内运行，主屏所有触摸与输入法与小窗完全互不干涉；
 * - 默认以精致圆角小窗呈现（可自由拖动、缩放、贴边收起、全屏查看或一键移回主屏）；
 * - 支持小窗内直接触摸交互、AI 实时点击/滑动波纹反馈，以及补充指令、人工接管、暂停/继续与停止。
 */
class VirtualDisplayOverlay private constructor(private val context: Context, private val agentId: String) {

    companion object {
        private const val TAG = "VirtualDisplayOverlay"
        private const val MIN_WINDOW_WIDTH_FRACTION = 0.30f
        private const val DEFAULT_WINDOW_WIDTH_FRACTION = 0.42f
        private const val MAX_WINDOW_WIDTH_FRACTION = 0.72f

        private val instances = ConcurrentHashMap<String, VirtualDisplayOverlay>()

        fun getInstance(context: Context): VirtualDisplayOverlay = getInstance(context, "default")

        fun getInstance(context: Context, agentId: String): VirtualDisplayOverlay {
            val key = if (agentId.isBlank()) "default" else agentId
            return instances.getOrPut(key) { VirtualDisplayOverlay(context.applicationContext, key) }
        }

        fun hasActiveInstance(agentId: String): Boolean {
            val key = if (agentId.isBlank()) "default" else agentId
            return instances.containsKey(key)
        }

        fun activeAgentIds(): List<String> = instances.keys.toList()

        fun hide(agentId: String, cancelAutomation: Boolean = false) {
            val key = if (agentId.isBlank()) "default" else agentId
            instances.remove(key)?.hide(cancelAutomation = cancelAutomation)
        }

        fun hideAll(cancelAutomation: Boolean = true) {
            val overlays = instances.values.toList()
            instances.clear()
            overlays.forEach { overlay ->
                try {
                    overlay.hide(cancelAutomation = cancelAutomation)
                } catch (error: Exception) {
                    AppLogger.w(TAG, "批量关闭虚拟显示层失败", error)
                }
            }
        }
    }

    private enum class AutomationPauseState {
        RUNNING,
        PAUSED,
        TAKING_OVER,
    }

    private data class RemoteTouchFeedback(
        val id: Long,
        val isSwipe: Boolean,
        val isLongPress: Boolean,
        val x1: Int,
        val y1: Int,
        val x2: Int,
        val y2: Int,
    )

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var lifecycleOwner: ServiceLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var displayId by mutableStateOf<Int?>(null)

    @Volatile
    private var textureView: ShowerTextureView? = null

    private var isFullscreen by mutableStateOf(false)
    private var isSnapped by mutableStateOf(false)
    private var snappedToRight by mutableStateOf(true)
    private var windowWidthFraction by mutableFloatStateOf(DEFAULT_WINDOW_WIDTH_FRACTION)

    private var animator: android.animation.ValueAnimator? = null
    private var lastWindowX: Int = -1
    private var lastWindowY: Int = -1

    private var currentAppPackageName by mutableStateOf<String?>(null)
    private var rainbowBorderVisible by mutableStateOf(false)
    private var automationCurrentStep by mutableStateOf<Int?>(null)
    private var automationTotalSteps by mutableStateOf<Int?>(null)
    private var automationStatusText by mutableStateOf<String?>(null)
    private var automationPauseState by mutableStateOf(AutomationPauseState.RUNNING)
    private var automationVisible by mutableStateOf(false)
    private var isSupplementOpen by mutableStateOf(false)
    private var supplementDraft by mutableStateOf("")
    private var pausedBeforeSupplement: AutomationPauseState = AutomationPauseState.RUNNING

    private var touchFeedback by mutableStateOf<RemoteTouchFeedback?>(null)
    private var feedbackSeq: Long = 0L

    private var automationOnTogglePauseResume: ((Boolean) -> Unit)? = null
    private var automationOnToggleTakeOver: ((Boolean) -> Unit)? = null
    private var automationOnSupplement: ((String) -> Unit)? = null
    private var automationOnExit: (() -> Unit)? = null

    private val density: Float get() = context.resources.displayMetrics.density
    private val topBarHeightPx: Int get() = (42 * density).roundToInt()
    private val bottomBarHeightPx: Int get() = (48 * density).roundToInt()
    private val supplementBarHeightPx: Int get() = (56 * density).roundToInt()

    private fun screenDimensions(): Pair<Int, Int> {
        val wm = windowManager ?: context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            if (bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val metrics = context.resources.displayMetrics
        return metrics.widthPixels.coerceAtLeast(320) to metrics.heightPixels.coerceAtLeast(320)
    }

    private fun computeSmallWindowSize(): Pair<Int, Int> {
        val (screenW, screenH) = screenDimensions()
        val videoSize = ShowerController.getVideoSize(agentId)
        val aspectRatio = if (videoSize != null && videoSize.first > 0 && videoSize.second > 0) {
            videoSize.second.toFloat() / videoSize.first.toFloat()
        } else {
            screenH.toFloat() / screenW.toFloat()
        }.coerceIn(0.6f, 2.5f)

        val clampedFraction = windowWidthFraction.coerceIn(MIN_WINDOW_WIDTH_FRACTION, MAX_WINDOW_WIDTH_FRACTION)
        val extraChromeH = topBarHeightPx +
            (if (automationVisible) bottomBarHeightPx else 0) +
            (if (isSupplementOpen) supplementBarHeightPx else 0)
        val maxWindowH = (screenH * 0.78f).roundToInt()
        val rawVideoW = (screenW * clampedFraction).roundToInt().coerceAtLeast((136 * density).roundToInt())
        val rawVideoH = (rawVideoW * aspectRatio).roundToInt()
        val totalH = (rawVideoH + extraChromeH).coerceAtMost(maxWindowH)
        val adjustedVideoH = (totalH - extraChromeH).coerceAtLeast((160 * density).roundToInt())
        val adjustedVideoW = (adjustedVideoH / aspectRatio).roundToInt().coerceIn(
            (136 * density).roundToInt(),
            (screenW * MAX_WINDOW_WIDTH_FRACTION).roundToInt(),
        )
        return adjustedVideoW to (adjustedVideoH + extraChromeH)
    }

    private fun mapOffsetToRemote(offset: Offset, surfaceSize: IntSize, videoSize: Pair<Int, Int>?): Pair<Int, Int>? {
        val (vw, vh) = videoSize ?: return null
        if (surfaceSize.width <= 0 || surfaceSize.height <= 0 || vw <= 1 || vh <= 1) return null
        val normX = (offset.x / surfaceSize.width.toFloat()).coerceIn(0f, 1f)
        val normY = (offset.y / surfaceSize.height.toFloat()).coerceIn(0f, 1f)
        val devX = (normX * (vw - 1)).roundToInt()
        val devY = (normY * (vh - 1)).roundToInt()
        return devX to devY
    }

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            handler.post {
                try {
                    action()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error on main thread", e)
                }
            }
        }
    }

    private fun setOverlayFocusable(focusable: Boolean) {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val params = layoutParams ?: return
        val baseFlags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        val newFlags = if (focusable) {
            baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            baseFlags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (params.flags != newFlags) {
            params.flags = newFlags
            try {
                wm.updateViewLayout(view, params)
            } catch (e: Exception) {
                AppLogger.w(TAG, "Failed to update focusable flag", e)
            }
        }
    }

    private fun ensureOverlay() {
        if (overlayView != null) return
        try {
            windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val params = WindowManager.LayoutParams().apply {
                width = WindowManager.LayoutParams.WRAP_CONTENT
                height = WindowManager.LayoutParams.WRAP_CONTENT
                type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
                format = PixelFormat.TRANSLUCENT
                gravity = Gravity.TOP or Gravity.START
            }
            layoutParams = params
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
                    val darkTheme = isSystemInDarkTheme()
                    MaterialTheme(
                        colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme(),
                    ) {
                        val id = displayId
                        if (id != null) {
                            OverlayRoot(id = id, darkTheme = darkTheme)
                        }
                    }
                }
            }
            windowManager?.addView(overlayView, params)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error creating VirtualDisplayOverlay", e)
            overlayView = null
            lifecycleOwner = null
            windowManager = null
            layoutParams = null
        }
    }

    fun show(displayId: Int) {
        runOnMainThread {
            val hadView = overlayView != null
            this.displayId = displayId
            AppLogger.d(TAG, "show: agentId=$agentId displayId=$displayId")
            ensureOverlay()
            overlayView?.visibility = View.VISIBLE
            if (!hadView) {
                // 默认以悬浮小窗打开，用户可直接观察自动化全过程并正常操作手机主屏。
                isFullscreen = false
                isSnapped = false
            }
            updateLayoutParams()
        }
    }

    fun updateCurrentAppPackageName(packageName: String?) {
        runOnMainThread {
            currentAppPackageName = packageName
        }
    }

    fun hasRenderedFrame(): Boolean = textureView?.hasRenderedFrame() == true

    suspend fun captureCurrentFramePng(): ByteArray? = textureView?.captureCurrentFramePng()

    fun showTapFeedback(x: Int, y: Int, isLongPress: Boolean = false) {
        runOnMainThread {
            val seq = ++feedbackSeq
            touchFeedback = RemoteTouchFeedback(seq, isSwipe = false, isLongPress = isLongPress, x1 = x, y1 = y, x2 = x, y2 = y)
            handler.postDelayed({
                if (touchFeedback?.id == seq) {
                    touchFeedback = null
                }
            }, if (isLongPress) 900L else 550L)
        }
    }

    fun showSwipeFeedback(startX: Int, startY: Int, endX: Int, endY: Int) {
        runOnMainThread {
            val seq = ++feedbackSeq
            touchFeedback = RemoteTouchFeedback(seq, isSwipe = true, isLongPress = false, x1 = startX, y1 = startY, x2 = endX, y2 = endY)
            handler.postDelayed({
                if (touchFeedback?.id == seq) {
                    touchFeedback = null
                }
            }, 700L)
        }
    }

    fun showAutomationControls(
        totalSteps: Int,
        initialStatus: String,
        onTogglePauseResume: (Boolean) -> Unit,
        onExit: () -> Unit,
        onToggleTakeOver: ((Boolean) -> Unit)? = null,
        onSupplement: ((String) -> Unit)? = null,
    ) {
        runOnMainThread {
            automationTotalSteps = totalSteps
            automationCurrentStep = 1
            automationStatusText = initialStatus
            automationPauseState = AutomationPauseState.RUNNING
            isSupplementOpen = false
            supplementDraft = ""
            automationOnTogglePauseResume = onTogglePauseResume
            automationOnToggleTakeOver = onToggleTakeOver
            automationOnSupplement = onSupplement
            automationOnExit = onExit
            automationVisible = true
            updateLayoutParams()
        }
    }

    fun updateAutomationProgress(currentStep: Int, totalSteps: Int, statusText: String) {
        runOnMainThread {
            automationTotalSteps = totalSteps
            automationCurrentStep = if (currentStep <= 0) 1 else currentStep
            automationStatusText = statusText
        }
    }

    fun hideAutomationControls() {
        runOnMainThread {
            automationVisible = false
            isSupplementOpen = false
            supplementDraft = ""
            setOverlayFocusable(false)
            automationOnTogglePauseResume = null
            automationOnToggleTakeOver = null
            automationOnSupplement = null
            automationOnExit = null
            automationCurrentStep = null
            automationTotalSteps = null
            automationStatusText = null
            automationPauseState = AutomationPauseState.RUNNING
            updateLayoutParams()
        }
    }

    fun setShowerBorderVisible(visible: Boolean) {
        runOnMainThread {
            rainbowBorderVisible = visible
        }
    }

    fun hide(cancelAutomation: Boolean = false, cancelReason: String = "User closed virtual screen") {
        Companion.instances.remove(agentId, this)
        runOnMainThread {
            try {
                animator?.cancel()
                animator = null
                setOverlayFocusable(false)
                if (cancelAutomation) {
                    PhoneAgentJobRegistry.cancelAgent(agentId, cancelReason)
                }
                ShowerController.shutdown(agentId)
                overlayView?.let { view ->
                    lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                    lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                    lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
                    try {
                        windowManager?.removeView(view)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error removing overlay view", e)
                    }
                }
                overlayView = null
                lifecycleOwner = null
                layoutParams = null
                windowManager = null
                displayId = null
                currentAppPackageName = null
                textureView = null
                touchFeedback = null
                isSupplementOpen = false
                supplementDraft = ""
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error hiding overlay", e)
            }
        }
    }

    private fun openSupplementEditor() {
        runOnMainThread {
            if (isSupplementOpen) {
                closeSupplementEditor(resumeIfNeeded = true)
                return@runOnMainThread
            }
            pausedBeforeSupplement = automationPauseState
            isSupplementOpen = true
            if (automationPauseState == AutomationPauseState.RUNNING) {
                automationPauseState = AutomationPauseState.PAUSED
                automationOnTogglePauseResume?.invoke(true)
            }
            setOverlayFocusable(true)
            updateLayoutParams()
        }
    }

    private fun closeSupplementEditor(resumeIfNeeded: Boolean) {
        runOnMainThread {
            isSupplementOpen = false
            supplementDraft = ""
            setOverlayFocusable(false)
            if (resumeIfNeeded && pausedBeforeSupplement == AutomationPauseState.RUNNING &&
                automationPauseState == AutomationPauseState.PAUSED
            ) {
                automationPauseState = AutomationPauseState.RUNNING
                automationOnTogglePauseResume?.invoke(false)
            }
            updateLayoutParams()
        }
    }

    private fun submitSupplement() {
        runOnMainThread {
            val text = supplementDraft.trim()
            if (text.isEmpty()) {
                closeSupplementEditor(resumeIfNeeded = true)
                return@runOnMainThread
            }
            automationOnSupplement?.invoke(text)
            automationStatusText = "已收到补充：$text"
            isSupplementOpen = false
            supplementDraft = ""
            setOverlayFocusable(false)
            if (automationPauseState != AutomationPauseState.RUNNING) {
                automationPauseState = AutomationPauseState.RUNNING
                automationOnTogglePauseResume?.invoke(false)
            }
            updateLayoutParams()
        }
    }

    private fun handleTakeOverClick() {
        runOnMainThread {
            if (isSupplementOpen) {
                isSupplementOpen = false
                supplementDraft = ""
                setOverlayFocusable(false)
            }
            val nextTakeOver = automationPauseState != AutomationPauseState.TAKING_OVER
            automationPauseState = if (nextTakeOver) AutomationPauseState.TAKING_OVER else AutomationPauseState.RUNNING
            if (automationOnToggleTakeOver != null) {
                automationOnToggleTakeOver?.invoke(nextTakeOver)
            } else {
                automationOnTogglePauseResume?.invoke(nextTakeOver)
            }
            updateLayoutParams()
        }
    }

    private fun handlePauseClick() {
        runOnMainThread {
            if (isSupplementOpen) {
                isSupplementOpen = false
                supplementDraft = ""
                setOverlayFocusable(false)
            }
            val nextPaused = automationPauseState == AutomationPauseState.RUNNING
            automationPauseState = if (nextPaused) AutomationPauseState.PAUSED else AutomationPauseState.RUNNING
            automationOnTogglePauseResume?.invoke(nextPaused)
            updateLayoutParams()
        }
    }

    private fun toggleFullScreen() {
        runOnMainThread {
            isFullscreen = !isFullscreen
            isSnapped = false
            updateLayoutParams()
        }
    }

    private fun snapToEdge() {
        runOnMainThread {
            val params = layoutParams ?: return@runOnMainThread
            if (isSupplementOpen) {
                closeSupplementEditor(resumeIfNeeded = false)
            }
            val (screenW, screenH) = screenDimensions()
            val statusBarH = getStatusBarHeight()
            isFullscreen = false
            isSnapped = true
            lastWindowX = params.x
            lastWindowY = params.y

            val centerX = params.x + params.width / 2
            snappedToRight = centerX >= screenW / 2

            val pillW = (46 * density).roundToInt()
            val pillH = (56 * density).roundToInt()
            val targetX = if (snappedToRight) screenW - pillW else 0
            val targetY = params.y.coerceIn(statusBarH + (12 * density).roundToInt(), (screenH - pillH - (24 * density).roundToInt()).coerceAtLeast(statusBarH))
            animateToRect(targetX, targetY, pillW, pillH)
        }
    }

    private fun expandFromSnap() {
        runOnMainThread {
            isSnapped = false
            val (screenW, screenH) = screenDimensions()
            val statusBarH = getStatusBarHeight()
            val (targetW, targetH) = computeSmallWindowSize()
            val margin = (10 * density).roundToInt()
            val maxX = (screenW - targetW - margin).coerceAtLeast(margin)
            val maxY = (screenH - targetH - margin).coerceAtLeast(statusBarH + margin)
            val defaultX = if (lastWindowX >= 0) lastWindowX else maxX
            val defaultY = if (lastWindowY >= 0) lastWindowY else statusBarH + (44 * density).roundToInt()
            val targetX = defaultX.coerceIn(margin, maxX)
            val targetY = defaultY.coerceIn(statusBarH + margin, maxY)
            lastWindowX = targetX
            lastWindowY = targetY
            animateToRect(targetX, targetY, targetW, targetH)
        }
    }

    private fun animateToRect(targetX: Int, targetY: Int, targetW: Int, targetH: Int) {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val params = layoutParams ?: return
        val startX = params.x
        val startY = params.y
        val startW = params.width
        val startH = params.height
        animator?.cancel()
        animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 240L
            addUpdateListener { anim ->
                val f = anim.animatedFraction
                params.x = (startX + (targetX - startX) * f).roundToInt()
                params.y = (startY + (targetY - startY) * f).roundToInt()
                params.width = (startW + (targetW - startW) * f).roundToInt().coerceAtLeast(1)
                params.height = (startH + (targetH - startH) * f).roundToInt().coerceAtLeast(1)
                try {
                    wm.updateViewLayout(view, params)
                } catch (_: Exception) {
                }
            }
            start()
        }
    }

    private fun updateLayoutParams() {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val params = layoutParams ?: return
        val (screenW, screenH) = screenDimensions()
        val statusBarH = getStatusBarHeight()
        val margin = (10 * density).roundToInt()

        if (isFullscreen) {
            params.width = screenW
            params.height = screenH
            params.x = 0
            params.y = 0
        } else if (isSnapped) {
            val pillW = (46 * density).roundToInt()
            val pillH = (56 * density).roundToInt()
            params.width = pillW
            params.height = pillH
            params.x = if (snappedToRight) screenW - pillW else 0
            val maxY = (screenH - pillH - margin).coerceAtLeast(statusBarH + margin)
            params.y = (if (lastWindowY >= 0) lastWindowY else statusBarH + (120 * density).roundToInt()).coerceIn(statusBarH + margin, maxY)
        } else {
            val (w, h) = computeSmallWindowSize()
            params.width = w
            params.height = h
            val maxX = (screenW - w - margin).coerceAtLeast(margin)
            val maxY = (screenH - h - margin).coerceAtLeast(statusBarH + margin)
            if (lastWindowX < 0 || lastWindowY < 0) {
                // 首次打开定位在右上方，避开底部键盘与导航栏，方便主屏自由操作。
                lastWindowX = maxX
                lastWindowY = (statusBarH + (48 * density).roundToInt()).coerceIn(statusBarH + margin, maxY)
            }
            params.x = lastWindowX.coerceIn(margin, maxX)
            params.y = lastWindowY.coerceIn(statusBarH + margin, maxY)
            lastWindowX = params.x
            lastWindowY = params.y
        }
        try {
            wm.updateViewLayout(view, params)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error updating layout params", e)
        }
    }

    private fun moveWindowBy(dx: Float, dy: Float) {
        val wm = windowManager ?: return
        val view = overlayView ?: return
        val params = layoutParams ?: return
        if (isFullscreen) return
        val (screenW, screenH) = screenDimensions()
        val statusBarH = getStatusBarHeight()
        val margin = (6 * density).roundToInt()
        if (isSnapped) {
            val maxY = (screenH - params.height - margin).coerceAtLeast(statusBarH + margin)
            params.y = (params.y + dy.roundToInt()).coerceIn(statusBarH + margin, maxY)
            params.x = if (snappedToRight) screenW - params.width else 0
            lastWindowY = params.y
        } else {
            val maxX = (screenW - params.width - margin).coerceAtLeast(margin)
            val maxY = (screenH - params.height - margin).coerceAtLeast(statusBarH + margin)
            params.x = (params.x + dx.roundToInt()).coerceIn(margin, maxX)
            params.y = (params.y + dy.roundToInt()).coerceIn(statusBarH + margin, maxY)
            lastWindowX = params.x
            lastWindowY = params.y
        }
        try {
            wm.updateViewLayout(view, params)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error moving overlay", e)
        }
    }

    private fun resizeWindowBy(dx: Float) {
        if (isFullscreen || isSnapped) return
        val (screenW, _) = screenDimensions()
        if (screenW <= 0) return
        val deltaFraction = dx / screenW.toFloat()
        val updated = (windowWidthFraction + deltaFraction).coerceIn(MIN_WINDOW_WIDTH_FRACTION, MAX_WINDOW_WIDTH_FRACTION)
        if (kotlin.math.abs(updated - windowWidthFraction) > 0.005f) {
            windowWidthFraction = updated
            updateLayoutParams()
        }
    }

    @Composable
    @OptIn(ExperimentalComposeUiApi::class)
    private fun OverlayRoot(id: Int, darkTheme: Boolean) {
        val scope = rememberCoroutineScope()
        val touchForwardMutex = remember { Mutex() }
        var videoSurfaceSize by remember { mutableStateOf(IntSize.Zero) }
        var hasShowerDisplay by remember { mutableStateOf(ShowerController.getVideoSize(agentId) != null) }

        LaunchedEffect(agentId) {
            var lastReady = hasShowerDisplay
            while (true) {
                val ready = ShowerController.getVideoSize(agentId) != null
                if (lastReady && !ready) {
                    AppLogger.w(TAG, "Shower 虚拟屏已断开，取消自动化任务 agentId=$agentId")
                    PhoneAgentJobRegistry.cancelAgent(agentId, "Virtual screen closed")
                }
                if (hasShowerDisplay != ready) {
                    hasShowerDisplay = ready
                    if (ready) updateLayoutParams()
                }
                lastReady = ready
                delay(400)
            }
        }

        val appIconBitmap: ImageBitmap? by produceState<ImageBitmap?>(
            initialValue = null,
            key1 = currentAppPackageName,
        ) {
            val pkg = currentAppPackageName
            value = if (pkg.isNullOrBlank()) null else {
                withContext(Dispatchers.IO) {
                    try {
                        val px = (28 * density).roundToInt().coerceAtLeast(1)
                        context.packageManager.getApplicationIcon(pkg).toBitmap(px, px).asImageBitmap()
                    } catch (_: Exception) {
                        null
                    }
                }
            }
        }

        val borderColor = when {
            !rainbowBorderVisible && !automationVisible ->
                if (darkTheme) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.12f)
            automationPauseState == AutomationPauseState.TAKING_OVER -> Color(0xFF3B82F6)
            automationPauseState == AutomationPauseState.PAUSED -> Color(0xFFF59E0B)
            else -> Color(0xFF8B7CFF)
        }
        val surfaceBg = if (darkTheme) Color(0xF2151822) else Color(0xF5FFFFFF)
        val contentPrimary = if (darkTheme) Color(0xFFF4F6FB) else Color(0xFF151823)
        val contentSecondary = if (darkTheme) Color(0xFFB5BCD0) else Color(0xFF5D657A)

        if (isSnapped) {
            // 贴边收起态：仍保持 ShowerTextureView 1dp 存活，确保后台截图与解码管线不中断。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(id) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            moveWindowBy(0f, dragAmount.y)
                        }
                    }
                    .pointerInput(id) {
                        detectTapGestures(onTap = { expandFromSnap() })
                    },
            ) {
                if (hasShowerDisplay) {
                    Box(modifier = Modifier.size(1.dp).align(Alignment.Center)) {
                        ShowerVideoSurfaceNode(
                            interactive = false,
                            touchForwardMutex = touchForwardMutex,
                            onSizeMeasured = {},
                        )
                    }
                }
                val pillShape = if (snappedToRight) {
                    RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
                } else {
                    RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
                }
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = pillShape,
                    color = surfaceBg,
                    border = BorderStroke(1.5.dp, borderColor),
                    shadowElevation = 6.dp,
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (appIconBitmap != null) {
                            Image(
                                bitmap = appIconBitmap!!,
                                contentDescription = "展开虚拟屏",
                                modifier = Modifier.size(24.dp).clip(KiyoriUiShapes.small),
                            )
                        } else {
                            Icon(
                                imageVector = if (snappedToRight) Icons.Filled.ChevronLeft else Icons.Filled.ChevronRight,
                                contentDescription = "展开虚拟屏",
                                tint = contentPrimary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        val step = automationCurrentStep
                        val total = automationTotalSteps
                        if (automationVisible && step != null && total != null) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "$step/$total",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = borderColor,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            return
        }

        val reducedMotion = rememberKiyoriReducedMotion()
        val cardShape = if (isFullscreen) RoundedCornerShape(0.dp) else KiyoriUiShapes.card
        val headerActionSize = if (isFullscreen) 48.dp else 32.dp
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = cardShape,
            color = surfaceBg,
            border = if (isFullscreen) null else BorderStroke(if (rainbowBorderVisible || automationVisible) 2.dp else 1.dp, borderColor),
            shadowElevation = if (isFullscreen) 0.dp else 10.dp,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 1. 顶栏（小窗拖动手柄 + 应用图标 + 步骤标题 + 移回主屏/收起/全屏/关闭）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (isFullscreen) 48.dp else 42.dp)
                        .background(if (darkTheme) Color(0xFF1D2230) else Color(0xFFF2F4FA))
                        .then(
                            if (!isFullscreen) {
                                Modifier.pointerInput(id) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        moveWindowBy(dragAmount.x, dragAmount.y)
                                    }
                                }
                            } else Modifier,
                        )
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (appIconBitmap != null) {
                        Image(
                            bitmap = appIconBitmap!!,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp).clip(KiyoriUiShapes.extraSmall),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = borderColor,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    val headerText = buildString {
                        val step = automationCurrentStep
                        val total = automationTotalSteps
                        if (automationVisible && step != null && total != null) {
                            append("$step/$total ")
                        }
                        append(
                            when {
                                automationPauseState == AutomationPauseState.TAKING_OVER -> "接管中"
                                automationPauseState == AutomationPauseState.PAUSED -> "已暂停"
                                !automationStatusText.isNullOrBlank() -> automationStatusText
                                !currentAppPackageName.isNullOrBlank() -> "虚拟屏小窗"
                                else -> "虚拟屏"
                            },
                        )
                    }
                    Text(
                        text = headerText,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = contentPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (id > 0) {
                        TinyHeaderAction(
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            description = "移回主屏",
                            tint = contentSecondary,
                            targetSize = headerActionSize,
                            onClick = {
                                val targetDisplay = displayId ?: return@TinyHeaderAction
                                val pkg = currentAppPackageName
                                scope.launch(Dispatchers.IO) {
                                    val moved = BackgroundAppTaskManager.moveDisplayTopTaskToMain(
                                        context = context,
                                        virtualDisplayId = targetDisplay,
                                        preferredPackage = pkg,
                                    )
                                    if (moved) {
                                        hide(cancelAutomation = true, cancelReason = "User moved app back to main screen")
                                    }
                                }
                            },
                        )
                    }
                    TinyHeaderAction(
                        icon = Icons.Outlined.Minimize,
                        description = "贴边收起",
                        tint = contentSecondary,
                        targetSize = headerActionSize,
                        onClick = { snapToEdge() },
                    )
                    TinyHeaderAction(
                        icon = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                        description = if (isFullscreen) "退出全屏" else "全屏查看",
                        tint = contentSecondary,
                        targetSize = headerActionSize,
                        onClick = { toggleFullScreen() },
                    )
                    TinyHeaderAction(
                        icon = Icons.Outlined.Close,
                        description = "关闭虚拟屏",
                        tint = Color(0xFFEF4444),
                        targetSize = headerActionSize,
                        onClick = { hide(cancelAutomation = true) },
                    )
                }

                // 2. 中央虚拟屏实时画面（小窗与全屏均支持直接触摸交互 + AI 操作实时波纹反馈 + 右下角缩放手柄）
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.Black)
                        .onSizeChanged { size -> videoSurfaceSize = size },
                    contentAlignment = Alignment.Center,
                ) {
                    if (hasShowerDisplay) {
                        ShowerVideoSurfaceNode(
                            interactive = true,
                            touchForwardMutex = touchForwardMutex,
                            onSizeMeasured = { videoSurfaceSize = it },
                        )
                    } else {
                        Text(
                            text = "虚拟屏连接中…",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                    }

                    // 实时绘制 AI 在虚拟屏中的点击/滑动轨迹，让用户直观观察每一步操作
                    val activeFeedback = touchFeedback
                    val remoteSize = ShowerController.getVideoSize(agentId)
                    if (activeFeedback != null && remoteSize != null && videoSurfaceSize.width > 0 && videoSurfaceSize.height > 0) {
                        VirtualTouchFeedbackCanvas(
                            feedback = activeFeedback,
                            remoteSize = remoteSize,
                            surfaceSize = videoSurfaceSize,
                        )
                    }

                    // 运行态柔光描边
                    if (rainbowBorderVisible) {
                        VirtualStatusGlowOverlay(color = borderColor)
                    }

                    // 小窗右下角缩放拖拽角标
                    if (!isFullscreen) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(24.dp)
                                .pointerInput(id) {
                                    detectDragGestures { change, dragAmount ->
                                        change.consume()
                                        resizeWindowBy(dragAmount.x)
                                    }
                                },
                            contentAlignment = Alignment.BottomEnd,
                        ) {
                            Canvas(modifier = Modifier.size(12.dp).padding(2.dp)) {
                                drawLine(
                                    color = Color.White.copy(alpha = 0.65f),
                                    start = Offset(size.width * 0.25f, size.height),
                                    end = Offset(size.width, size.height * 0.25f),
                                    strokeWidth = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                                drawLine(
                                    color = Color.White.copy(alpha = 0.65f),
                                    start = Offset(size.width * 0.6f, size.height),
                                    end = Offset(size.width, size.height * 0.6f),
                                    strokeWidth = 2.dp.toPx(),
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                    }
                }

                // 3. 底部实时补充输入框（仅在用户展开“补充”时临时获取焦点）
                AnimatedVisibility(
                    visible = automationVisible && isSupplementOpen,
                    enter = KiyoriMotion.panelEnter(reducedMotion),
                    exit = KiyoriMotion.panelExit(reducedMotion),
                ) {
                    val focusRequester = remember { FocusRequester() }
                    LaunchedEffect(isSupplementOpen) {
                        if (isSupplementOpen) {
                            delay(80)
                            runCatching { focusRequester.requestFocus() }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .background(if (darkTheme) Color(0xFF1A1F2D) else Color(0xFFF5F7FC))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 40.dp)
                                .clip(KiyoriUiShapes.control)
                                .background(if (darkTheme) Color(0xFF262D40) else Color.White)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (supplementDraft.isEmpty()) {
                                Text(
                                    text = "补充指令…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = contentSecondary,
                                    maxLines = 1,
                                )
                            }
                            BasicTextField(
                                value = supplementDraft,
                                onValueChange = { supplementDraft = it },
                                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(color = contentPrimary),
                                cursorBrush = SolidColor(borderColor),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { submitSupplement() }),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { submitSupplement() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(borderColor),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = "发送补充",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                // 4. 底部紧凑控制条（补充 / 接管 / 暂停 / 虚拟返回键 / 停止）
                if (automationVisible) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .background(if (darkTheme) Color(0xFF191E2B) else Color(0xFFF2F4FA))
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        if (automationOnSupplement != null) {
                            CompactFooterAction(
                                icon = Icons.Outlined.ChatBubbleOutline,
                                label = "补充",
                                tint = if (isSupplementOpen) borderColor else contentSecondary,
                                onClick = { openSupplementEditor() },
                            )
                        }
                        CompactFooterAction(
                            icon = Icons.Outlined.TouchApp,
                            label = if (automationPauseState == AutomationPauseState.TAKING_OVER) "交回" else "接管",
                            tint = if (automationPauseState == AutomationPauseState.TAKING_OVER) Color(0xFF3B82F6) else contentSecondary,
                            onClick = { handleTakeOverClick() },
                        )
                        CompactFooterAction(
                            icon = if (automationPauseState == AutomationPauseState.RUNNING) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            label = if (automationPauseState == AutomationPauseState.RUNNING) stringResource(R.string.pause) else stringResource(R.string.stream_markdown_resume),
                            tint = if (automationPauseState == AutomationPauseState.PAUSED) Color(0xFFF59E0B) else contentSecondary,
                            onClick = { handlePauseClick() },
                        )
                        CompactFooterAction(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            label = "返回",
                            tint = contentSecondary,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    ShowerController.key(agentId, KeyEvent.KEYCODE_BACK)
                                }
                            },
                        )
                        CompactFooterAction(
                            icon = Icons.Rounded.Stop,
                            label = "停止",
                            tint = Color(0xFFEF4444),
                            onClick = { automationOnExit?.invoke() },
                        )
                    }
                }
            }
        }
    }

    @Composable
    @OptIn(ExperimentalComposeUiApi::class)
    private fun ShowerVideoSurfaceNode(
        interactive: Boolean,
        touchForwardMutex: Mutex,
        onSizeMeasured: (IntSize) -> Unit,
    ) {
        val touchScope = rememberCoroutineScope()
        var surfaceBoxSize by remember { mutableStateOf(IntSize.Zero) }

        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged {
                    surfaceBoxSize = it
                    onSizeMeasured(it)
                }
                .then(
                    if (interactive) {
                        Modifier.pointerInteropFilter { event ->
                            val action = event.actionMasked
                            if (event.pointerCount != 1) return@pointerInteropFilter false
                            if (action != MotionEvent.ACTION_DOWN &&
                                action != MotionEvent.ACTION_MOVE &&
                                action != MotionEvent.ACTION_UP &&
                                action != MotionEvent.ACTION_CANCEL
                            ) {
                                return@pointerInteropFilter false
                            }

                            val os = surfaceBoxSize
                            val vs = ShowerController.getVideoSize(agentId) ?: return@pointerInteropFilter false
                            if (os.width <= 0 || os.height <= 0) return@pointerInteropFilter false

                            val copied = MotionEvent.obtain(event)
                            val vw = vs.first
                            val vh = vs.second
                            val xPrec = copied.xPrecision * (vw - 1).toFloat() / os.width.toFloat()
                            val yPrec = copied.yPrecision * (vh - 1).toFloat() / os.height.toFloat()

                            touchScope.launch(Dispatchers.IO) {
                                try {
                                    touchForwardMutex.withLock {
                                        if (action == MotionEvent.ACTION_MOVE) {
                                            for (i in 0 until copied.historySize) {
                                                val hx = copied.getHistoricalX(0, i)
                                                val hy = copied.getHistoricalY(0, i)
                                                val pt = mapOffsetToRemote(Offset(hx, hy), os, vs) ?: continue
                                                ShowerController.injectTouchEvent(
                                                    agentId = agentId,
                                                    action = MotionEvent.ACTION_MOVE,
                                                    x = pt.first.toFloat(),
                                                    y = pt.second.toFloat(),
                                                    downTime = copied.downTime,
                                                    eventTime = copied.getHistoricalEventTime(i),
                                                    pressure = copied.getHistoricalPressure(0, i),
                                                    size = copied.getHistoricalSize(0, i),
                                                    metaState = copied.metaState,
                                                    xPrecision = xPrec,
                                                    yPrecision = yPrec,
                                                    deviceId = copied.deviceId,
                                                    edgeFlags = copied.edgeFlags,
                                                )
                                            }
                                        }
                                        val pt = mapOffsetToRemote(Offset(copied.getX(0), copied.getY(0)), os, vs)
                                        if (pt != null) {
                                            ShowerController.injectTouchEvent(
                                                agentId = agentId,
                                                action = action,
                                                x = pt.first.toFloat(),
                                                y = pt.second.toFloat(),
                                                downTime = copied.downTime,
                                                eventTime = copied.eventTime,
                                                pressure = copied.getPressure(0),
                                                size = copied.getSize(0),
                                                metaState = copied.metaState,
                                                xPrecision = xPrec,
                                                yPrecision = yPrec,
                                                deviceId = copied.deviceId,
                                                edgeFlags = copied.edgeFlags,
                                            )
                                        }
                                    }
                                } finally {
                                    copied.recycle()
                                }
                            }
                            true
                        }
                    } else Modifier,
                ),
            factory = { ctx ->
                ShowerTextureView(ctx).also { view ->
                    try {
                        view.bindController(ShowerController.getInstance(agentId))
                    } catch (error: Exception) {
                        AppLogger.e(TAG, "绑定虚拟显示控制器失败: $agentId", error)
                    }
                    textureView = view
                }
            },
            update = { view ->
                textureView = view
                try {
                    view.bindController(ShowerController.getInstance(agentId))
                } catch (error: Exception) {
                    AppLogger.e(TAG, "更新虚拟显示控制器失败: $agentId", error)
                }
            },
        )
    }

    @Composable
    private fun TinyHeaderAction(
        icon: ImageVector,
        description: String,
        tint: Color,
        targetSize: androidx.compose.ui.unit.Dp = 32.dp,
        onClick: () -> Unit,
    ) {
        Box(
            modifier = Modifier
                .size(targetSize)
                .clip(CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
        }
    }

    @Composable
    private fun CompactFooterAction(
        icon: ImageVector,
        label: String,
        tint: Color,
        onClick: () -> Unit,
    ) {
        Column(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(KiyoriUiShapes.extraSmall)
                .clickable(onClick = onClick)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                maxLines = 1,
            )
        }
    }

    @Composable
    private fun VirtualTouchFeedbackCanvas(
        feedback: RemoteTouchFeedback,
        remoteSize: Pair<Int, Int>,
        surfaceSize: IntSize,
    ) {
        val (rw, rh) = remoteSize
        if (rw <= 0 || rh <= 0) return
        val sx = (feedback.x1.toFloat() / rw.toFloat()) * surfaceSize.width
        val sy = (feedback.y1.toFloat() / rh.toFloat()) * surfaceSize.height
        val ex = (feedback.x2.toFloat() / rw.toFloat()) * surfaceSize.width
        val ey = (feedback.y2.toFloat() / rh.toFloat()) * surfaceSize.height

        Canvas(modifier = Modifier.fillMaxSize()) {
            val accent = if (feedback.isLongPress) Color(0xFFF59E0B) else Color(0xFF7C6CFF)
            if (feedback.isSwipe) {
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(accent.copy(alpha = 0.25f), accent),
                        start = Offset(sx, sy),
                        end = Offset(ex, ey),
                    ),
                    start = Offset(sx, sy),
                    end = Offset(ex, ey),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(color = accent, radius = 6.dp.toPx(), center = Offset(ex, ey))
            } else {
                drawCircle(
                    color = accent.copy(alpha = 0.26f),
                    radius = (if (feedback.isLongPress) 18.dp else 14.dp).toPx(),
                    center = Offset(sx, sy),
                )
                drawCircle(
                    color = accent,
                    radius = (if (feedback.isLongPress) 18.dp else 14.dp).toPx(),
                    center = Offset(sx, sy),
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawCircle(color = Color.White, radius = 3.dp.toPx(), center = Offset(sx, sy))
            }
        }
    }

    @Composable
    private fun VirtualStatusGlowOverlay(color: Color) {
        val reducedMotion = rememberKiyoriReducedMotion()
        val pulse = if (reducedMotion) {
            0.65f
        } else {
            val transition = rememberInfiniteTransition(label = "virtual_glow")
            val animated by transition.animateFloat(
                initialValue = 0.35f,
                targetValue = 0.85f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1400, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "virtual_glow_alpha",
            )
            animated
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                color = color.copy(alpha = pulse),
                style = Stroke(width = 3.dp.toPx()),
            )
        }
    }

    private fun getStatusBarHeight(): Int {
        val resourceId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resourceId > 0) context.resources.getDimensionPixelSize(resourceId) else 0
    }
}
