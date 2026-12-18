package com.kiyori.ui.common.displays

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.services.ServiceLifecycleOwner
import com.kiyori.platform.services.floating.applyIndicatorTouchPolicy
import com.kiyori.platform.services.floating.nonBlockingIndicatorAlpha
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.agent.session.AutomationSessionSnapshot
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.StopReason
import com.kiyori.runtime.tools.agent.session.TaskState
import com.kiyori.ui.chat.screenObservationLabel
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

/**
 * PhoneAgent UI 自动化底部悬浮进度卡片。
 * 呈现每一步自然语言操作标题、柔光虹彩外晕，以及「补充」「接管」「暂停/继续」「停止」控制栏。
 */
class UIAutomationProgressOverlay private constructor(private val context: Context) {
    private val TAG = "UIAutomationProgressOverlay"

    companion object {
        @Volatile
        private var instance: UIAutomationProgressOverlay? = null

        fun getInstance(context: Context): UIAutomationProgressOverlay {
            return instance ?: synchronized(this) {
                instance ?: UIAutomationProgressOverlay(context.applicationContext).also { instance = it }
            }
        }
    }

    enum class PauseState {
        RUNNING,
        PAUSED,
        TAKING_OVER,
    }

    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var borderView: ComposeView? = null
    private var lifecycleOwner: ServiceLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var borderLayoutParams: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())

    data class ProgressInfo(
        val currentStep: Int,
        val totalSteps: Int,
        val statusText: String,
    )

    private var progressInfo by mutableStateOf<ProgressInfo?>(null)
    private var pauseState by mutableStateOf(PauseState.RUNNING)
    private var isSupplementOpen by mutableStateOf(false)
    private var supplementDraft by mutableStateOf("")
    private var pausedBeforeSupplement: PauseState = PauseState.RUNNING
    private var boundRunId by mutableStateOf<String?>(null)

    fun bindRun(runId: String?) {
        runOnMainThread {
            boundRunId = runId
        }
    }

    private var cancelCallback: (() -> Unit)? = null
    private var takeOverToggleCallback: ((Boolean) -> Unit)? = null
    private var pauseToggleCallback: ((Boolean) -> Unit)? = null
    private var supplementCallback: ((String) -> Unit)? = null
    private var borderEnabled = false

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            handler.post {
                try {
                    action()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error executing on main thread", e)
                }
            }
        }
    }

    private fun ensureOverlay() {
        try {
            ensureOverlayInfrastructure()

            if (overlayView == null) {
                val params = WindowManager.LayoutParams().apply {
                    width = WindowManager.LayoutParams.MATCH_PARENT
                    height = WindowManager.LayoutParams.WRAP_CONTENT
                    type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    // 默认不获取输入焦点，仅在用户展开「补充」输入框时临时放开以拉起输入法
                    flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    format = PixelFormat.TRANSLUCENT
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = (18 * context.resources.displayMetrics.density).toInt()
                }

                layoutParams = params

                overlayView = ComposeView(context).apply {
                    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                    setViewTreeLifecycleOwner(lifecycleOwner)
                    setViewTreeViewModelStoreOwner(lifecycleOwner)
                    setViewTreeSavedStateRegistryOwner(lifecycleOwner)

                    setContent {
                        val info = progressInfo
                        val currentPauseState = pauseState
                        val supplementOpen = isSupplementOpen
                        val sessions by PhoneAutomationCoordinator.sessions.collectAsState()
                        val coordSnapshot = boundRunId?.let { sessions[it] }
                        val effectiveInfo = if (coordSnapshot != null) {
                            ProgressInfo(
                                currentStep = coordSnapshot.executedSteps.coerceAtLeast(1),
                                totalSteps = coordSnapshot.maxSteps,
                                statusText = coordSnapshot.currentStatusText,
                            )
                        } else info
                        val effectivePauseState = when (coordSnapshot?.controlState) {
                            ControlState.HUMAN -> PauseState.TAKING_OVER
                            ControlState.PAUSED, ControlState.REVOKING -> PauseState.PAUSED
                            ControlState.AI -> PauseState.RUNNING
                            else -> currentPauseState
                        }
                        val effectiveSupplementOpen = coordSnapshot?.supplementDraftOpen ?: supplementOpen
                        LaunchedEffect(effectiveSupplementOpen) {
                            setOverlayFocusable(effectiveSupplementOpen)
                        }
                        LaunchedEffect(coordSnapshot?.controlState, coordSnapshot != null, currentPauseState, borderEnabled) {
                            updateBorderVisibilityForState()
                        }
                        val draft = supplementDraft
                        val darkTheme = isSystemInDarkTheme()
                        MaterialTheme(
                            colorScheme = kiyoriOverlayColorScheme(darkTheme),
                        ) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (effectiveInfo != null) {
                                    AutomationBottomPillCard(
                                        info = effectiveInfo,
                                        coordSnapshot = coordSnapshot,
                                        pauseState = effectivePauseState,
                                        isSupplementOpen = effectiveSupplementOpen,
                                        supplementDraft = draft,
                                        darkTheme = darkTheme,
                                        onSupplementDraftChange = { supplementDraft = it },
                                        onOpenSupplement = {
                                            if (coordSnapshot != null) PhoneAutomationCoordinator.openSupplement(coordSnapshot.runId)
                                            else openSupplementEditor()
                                        },
                                        onCancelSupplement = {
                                            if (coordSnapshot != null) PhoneAutomationCoordinator.cancelSupplement(coordSnapshot.runId)
                                            else closeSupplementEditor(resumeIfNeeded = true)
                                        },
                                        onSubmitSupplement = { text ->
                                            if (coordSnapshot != null) {
                                                PhoneAutomationCoordinator.submitSupplement(
                                                    coordSnapshot.runId,
                                                    text,
                                                    resumeIfPaused = true,
                                                )
                                            } else {
                                                submitSupplement()
                                            }
                                        },
                                        onToggleTakeOver = {
                                            if (coordSnapshot != null) {
                                                if (coordSnapshot.controlState == ControlState.HUMAN) {
                                                    PhoneAutomationCoordinator.resumeOrHandBack(coordSnapshot.runId)
                                                } else {
                                                    PhoneAutomationCoordinator.takeOver(coordSnapshot.runId)
                                                }
                                            } else handleTakeOverClick()
                                        },
                                        onTogglePause = {
                                            if (coordSnapshot != null) {
                                                if (coordSnapshot.controlState == ControlState.AI) {
                                                    PhoneAutomationCoordinator.pause(coordSnapshot.runId)
                                                } else {
                                                    PhoneAutomationCoordinator.resumeOrHandBack(coordSnapshot.runId)
                                                }
                                            } else handlePauseClick()
                                        },
                                        onCancel = {
                                            if (coordSnapshot != null) {
                                                PhoneAutomationCoordinator.stop(coordSnapshot.runId, StopReason.USER_STOPPED)
                                            } else {
                                                cancelCallback?.invoke()
                                            }
                                        },
                                        onDragBy = { dy -> moveOverlayBy(dy) },
                                    )
                                }
                            }
                        }
                    }
                }

                windowManager?.addView(overlayView, params)
            }

            if (borderEnabled) {
                ensureBorderOverlay()
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error creating UIAutomationProgressOverlay", e)
            overlayView = null
            borderView = null
            lifecycleOwner = null
            windowManager = null
        }
    }

    private fun openSupplementEditor() {
        runOnMainThread {
            if (isSupplementOpen) {
                closeSupplementEditor(resumeIfNeeded = true)
                return@runOnMainThread
            }
            pausedBeforeSupplement = pauseState
            isSupplementOpen = true
            if (pauseState == PauseState.RUNNING) {
                pauseState = PauseState.PAUSED
                notifyPauseCallback(paused = true, isTakeOver = false)
            }
            setOverlayFocusable(true)
        }
    }

    private fun closeSupplementEditor(resumeIfNeeded: Boolean) {
        runOnMainThread {
            isSupplementOpen = false
            supplementDraft = ""
            setOverlayFocusable(false)
            if (resumeIfNeeded && pausedBeforeSupplement == PauseState.RUNNING && pauseState == PauseState.PAUSED) {
                pauseState = PauseState.RUNNING
                notifyPauseCallback(paused = false, isTakeOver = false)
            }
        }
    }

    private fun isCurrentlyTakingOver(): Boolean {
        val coord = boundRunId?.let { PhoneAutomationCoordinator.findSession(it) }
        return if (coord != null) coord.controlState == ControlState.HUMAN else pauseState == PauseState.TAKING_OVER
    }

    private fun submitSupplement() {
        runOnMainThread {
            val content = supplementDraft.trim()
            if (content.isEmpty()) {
                closeSupplementEditor(resumeIfNeeded = true)
                return@runOnMainThread
            }
            val wasTakingOver = pausedBeforeSupplement == PauseState.TAKING_OVER || isCurrentlyTakingOver()
            isSupplementOpen = false
            supplementDraft = ""
            setOverlayFocusable(false)
            supplementCallback?.invoke(content)
            // Keep human takeover intact when submitting a supplement; only resume if AI was running before draft opened.
            if (!wasTakingOver) {
                pauseState = PauseState.RUNNING
                updateBorderVisibilityForState()
                progressInfo = progressInfo?.copy(statusText = "已收到补充，正在调整计划…")
                notifyPauseCallback(paused = false, isTakeOver = false)
            }
        }
    }

    private fun handleTakeOverClick() {
        runOnMainThread {
            if (isSupplementOpen) {
                isSupplementOpen = false
                supplementDraft = ""
                setOverlayFocusable(false)
            }
            val next = if (pauseState == PauseState.TAKING_OVER) PauseState.RUNNING else PauseState.TAKING_OVER
            pauseState = next
            updateBorderVisibilityForState()
            notifyPauseCallback(paused = next != PauseState.RUNNING, isTakeOver = next == PauseState.TAKING_OVER)
        }
    }

    private fun handlePauseClick() {
        runOnMainThread {
            if (isSupplementOpen) {
                isSupplementOpen = false
                supplementDraft = ""
                setOverlayFocusable(false)
            }
            val next = if (pauseState == PauseState.RUNNING) PauseState.PAUSED else PauseState.RUNNING
            pauseState = next
            updateBorderVisibilityForState()
            notifyPauseCallback(paused = next != PauseState.RUNNING, isTakeOver = false)
        }
    }

    private fun notifyPauseCallback(paused: Boolean, isTakeOver: Boolean) {
        if (isTakeOver) {
            takeOverToggleCallback?.invoke(true)
        } else if (paused) {
            val pauseHandler = pauseToggleCallback
            if (pauseHandler != null) pauseHandler.invoke(true) else takeOverToggleCallback?.invoke(true)
        } else {
            pauseToggleCallback?.invoke(false)
            takeOverToggleCallback?.invoke(false)
        }
    }

    private fun updateBorderVisibilityForState() {
        val border = borderView ?: return
        val hasActiveSession = progressInfo != null || boundRunId?.let { PhoneAutomationCoordinator.findSession(it)?.isActive } == true
        val shouldShow = borderEnabled && hasActiveSession && !isCurrentlyTakingOver()
        border.visibility = if (shouldShow) View.VISIBLE else View.GONE
        border.alpha = if (shouldShow) 1f else 0f
        borderLayoutParams?.let { params ->
            params.alpha = if (shouldShow) nonBlockingIndicatorAlpha(context) else 0f
            try {
                windowManager?.updateViewLayout(border, params)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error updating border visibility for pause state", e)
            }
        }
    }

    private fun setOverlayFocusable(focusable: Boolean) {
        val view = overlayView ?: return
        val wm = windowManager ?: return
        val params = (view.layoutParams as? WindowManager.LayoutParams) ?: layoutParams ?: return
        params.flags = if (focusable) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        try {
            wm.updateViewLayout(view, params)
            layoutParams = params
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error toggling overlay focusability", e)
        }
    }

    private fun ensureOverlayInfrastructure() {
        if (windowManager == null) {
            windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        }
        if (lifecycleOwner == null) {
            lifecycleOwner = ServiceLifecycleOwner().apply {
                handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
                handleLifecycleEvent(Lifecycle.Event.ON_START)
                handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
        }
    }

    private fun ensureBorderOverlay() {
        if (borderView != null) return

        val wm = windowManager ?: return
        ensureOverlayInfrastructure()

        @Suppress("DEPRECATION")
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_FULLSCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
            }
        }

        borderLayoutParams = params
        applyIndicatorTouchPolicy(context, params)
        borderView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                FullscreenRainbowBorder()
            }
            val visible = progressInfo != null && pauseState != PauseState.TAKING_OVER
            visibility = if (visible) View.VISIBLE else View.GONE
            alpha = if (visible) 1f else 0f
        }

        wm.addView(borderView, params)
    }

    fun setBorderEnabled(enabled: Boolean) {
        runOnMainThread {
            borderEnabled = enabled
            if (enabled) {
                try {
                    ensureOverlay()
                    updateBorderVisibilityForState()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error enabling rainbow border overlay", e)
                }
            } else {
                borderView?.let { view ->
                    try {
                        windowManager?.removeView(view)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error removing rainbow border overlay", e)
                    }
                }
                borderView = null
                borderLayoutParams = null
            }
        }
    }

    fun show(
        totalSteps: Int,
        initialStatus: String,
        onCancel: () -> Unit,
        onToggleTakeOver: (Boolean) -> Unit,
        onTogglePause: ((Boolean) -> Unit)? = null,
        onSupplement: ((String) -> Unit)? = null,
    ) {
        runOnMainThread {
            ensureOverlay()
            cancelCallback = onCancel
            takeOverToggleCallback = onToggleTakeOver
            pauseToggleCallback = onTogglePause
            supplementCallback = onSupplement
            pauseState = PauseState.RUNNING
            isSupplementOpen = false
            supplementDraft = ""
            setOverlayFocusable(false)
            progressInfo = ProgressInfo(currentStep = 1, totalSteps = totalSteps, statusText = initialStatus)
            if (borderEnabled) {
                ensureBorderOverlay()
                updateBorderVisibilityForState()
            }
            overlayView?.visibility = View.VISIBLE
            overlayView?.alpha = 1f
        }
    }

    fun updateProgress(currentStep: Int, totalSteps: Int, statusText: String) {
        runOnMainThread {
            if (overlayView == null) return@runOnMainThread
            val safeCurrent = if (currentStep <= 0) 1 else currentStep
            progressInfo = ProgressInfo(currentStep = safeCurrent, totalSteps = totalSteps, statusText = statusText)
        }
    }

    fun hide() {
        runOnMainThread {
            try {
                progressInfo = null
                cancelCallback = null
                takeOverToggleCallback = null
                pauseToggleCallback = null
                supplementCallback = null
                pauseState = PauseState.RUNNING
                isSupplementOpen = false
                supplementDraft = ""

                overlayView?.let { view ->
                    lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                    lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                    lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)

                    try {
                        windowManager?.removeView(view)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error removing progress overlay view", e)
                    }
                }

                borderView?.let { view ->
                    try {
                        windowManager?.removeView(view)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error removing progress border overlay view", e)
                    }
                }

                overlayView = null
                borderView = null
                lifecycleOwner = null
                windowManager = null
                layoutParams = null
                borderLayoutParams = null
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error hiding UIAutomationProgressOverlay", e)
            }
        }
    }

    /**
     * 在截图或实际 UI 操作期间临时隐藏卡片与边框。
     */
    suspend fun setOverlayVisible(visible: Boolean) {
        try {
            withContext(Dispatchers.Main) {
                val shouldHide = !visible || (progressInfo == null && boundRunId?.let { PhoneAutomationCoordinator.findSession(it)?.isActive } != true)
                val shouldHideBorder = shouldHide || !borderEnabled || isCurrentlyTakingOver()
                // 独立处理边框；卡片被释放/尚未创建时也必须隐藏实际窗口，不能提前返回。
                borderView?.let { border ->
                    border.visibility = if (shouldHideBorder) View.GONE else View.VISIBLE
                    border.alpha = if (shouldHideBorder) 0f else 1f
                    borderLayoutParams?.let { params ->
                        params.alpha = if (shouldHideBorder) 0f else nonBlockingIndicatorAlpha(context)
                        try {
                            windowManager?.updateViewLayout(border, params)
                        } catch (failure: Exception) {
                            // 边框可能已被系统移除；仍须继续隐藏卡片，不能让装饰窗口中断输入准备。
                            AppLogger.e(TAG, "Error updating border visibility", failure)
                        }
                    }
                }
                val view = overlayView ?: return@withContext
                val wm = windowManager ?: return@withContext
                val params = (view.layoutParams as? WindowManager.LayoutParams) ?: layoutParams ?: return@withContext

                if (shouldHide) {
                    params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                } else {
                    params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                }

                view.alpha = if (shouldHide) 0f else 1f
                view.visibility = if (shouldHide) View.GONE else View.VISIBLE
                params.alpha = if (shouldHide) 0f else 1f

                try {
                    wm.updateViewLayout(view, params)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error updating overlay layout", e)
                }

                layoutParams = params
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error setting overlay visibility", e)
        }
    }

    private fun moveOverlayBy(dy: Float) {
        runOnMainThread {
            val wm = windowManager ?: return@runOnMainThread
            val view = overlayView ?: return@runOnMainThread
            val params = (view.layoutParams as? WindowManager.LayoutParams) ?: layoutParams ?: return@runOnMainThread

            val displayMetrics = context.resources.displayMetrics
            val screenHeight = displayMetrics.heightPixels
            val viewHeight = if (view.height > 0) view.height else params.height
            if (viewHeight <= 0) return@runOnMainThread

            val statusBarHeight = getStatusBarHeight()
            val bottomMarginPx = (16 * displayMetrics.density).toInt()

            val currentTop = screenHeight - params.y - viewHeight
            var newTop = currentTop + dy.toInt()
            val minTop = statusBarHeight
            val maxTop = (screenHeight - viewHeight - bottomMarginPx).coerceAtLeast(minTop)
            newTop = newTop.coerceIn(minTop, maxTop)

            params.y = screenHeight - newTop - viewHeight

            try {
                wm.updateViewLayout(view, params)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error moving progress overlay", e)
            }

            layoutParams = params
        }
    }

    private fun getStatusBarHeight(): Int {
        val resourceId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resourceId > 0) context.resources.getDimensionPixelSize(resourceId) else 0
    }
}

@Composable
private fun FullscreenRainbowBorder() {
    val reducedMotion = rememberKiyoriReducedMotion()
    val alpha = if (reducedMotion) {
        0.55f
    } else {
        val transition = rememberInfiniteTransition(label = "primary_takeover_border")
        val anim by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.78f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "amber_pulse",
        )
        anim
    }
    val borderColor = if (isSystemInDarkTheme()) Color(0xFFFFB74D) else Color(0xFFE07A1F)
    Canvas(modifier = Modifier.fillMaxSize()) {
        val strokePx = 2.5.dp.toPx()
        val inset = strokePx / 2f
        drawRoundRect(
            color = borderColor.copy(alpha = alpha),
            topLeft = Offset(inset, inset),
            size = Size(
                width = (size.width - strokePx).coerceAtLeast(1f),
                height = (size.height - strokePx).coerceAtLeast(1f),
            ),
            cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
            style = Stroke(width = strokePx),
        )
    }
}

@Composable
private fun AutomationBottomPillCard(
    info: UIAutomationProgressOverlay.ProgressInfo,
    coordSnapshot: AutomationSessionSnapshot?,
    pauseState: UIAutomationProgressOverlay.PauseState,
    isSupplementOpen: Boolean,
    supplementDraft: String,
    darkTheme: Boolean,
    onSupplementDraftChange: (String) -> Unit,
    onOpenSupplement: () -> Unit,
    onCancelSupplement: () -> Unit,
    onSubmitSupplement: (String) -> Unit,
    onToggleTakeOver: () -> Unit,
    onTogglePause: () -> Unit,
    onCancel: () -> Unit,
    onDragBy: (Float) -> Unit,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    var userExpanded by remember { mutableStateOf(false) }
    val expanded = userExpanded ||
        isSupplementOpen ||
        pauseState != UIAutomationProgressOverlay.PauseState.RUNNING ||
        coordSnapshot?.taskState == TaskState.WAITING_USER

    val amberAccent = if (darkTheme) Color(0xFFFFB74D) else Color(0xFFD97706)
    val amberBadgeBg = if (darkTheme) Color(0xFF452C0A) else Color(0xFFFEF3C7)
    val amberBadgeFg = if (darkTheme) Color(0xFFFFD699) else Color(0xFF92400E)
    val cardBg = if (darkTheme) Color(0xF51D1B18) else Color(0xFCFFFFFF)
    val borderStrokeColor = if (darkTheme) amberAccent.copy(alpha = 0.55f) else amberAccent.copy(alpha = 0.45f)
    val titleColor = if (darkTheme) Color(0xFFF5F3EF) else Color(0xFF1F1C18)
    val mutedTextColor = if (darkTheme) Color(0xFFB6ADA0) else Color(0xFF6B6359)
    val pillBg = if (darkTheme) Color(0xFF2E2A25) else Color(0xFFF4F1EC)
    val pillText = if (darkTheme) Color(0xFFEDE8E0) else Color(0xFF2B2620)
    val activePillBg = amberBadgeBg
    val activePillText = amberBadgeFg
    val stopBg = if (darkTheme) Color(0xFF691E1E) else Color(0xFFFEE2E2)
    val stopFg = if (darkTheme) Color(0xFFFFDAD6) else Color(0xFFB91C1C)

    val modeLabel = when {
        coordSnapshot?.taskState == TaskState.WAITING_USER -> "等待确认"
        coordSnapshot?.controlState == ControlState.REVOKING -> "暂停中"
        coordSnapshot?.taskState == TaskState.VERIFYING && pauseState == UIAutomationProgressOverlay.PauseState.RUNNING -> "核验中"
        pauseState == UIAutomationProgressOverlay.PauseState.TAKING_OVER -> "由你操作"
        pauseState == UIAutomationProgressOverlay.PauseState.PAUSED -> "已暂停"
        else -> "主屏接管"
    }
    val displayTitle = when {
        isSupplementOpen -> "补充指令或纠正方向"
        coordSnapshot?.taskState == TaskState.WAITING_USER -> coordSnapshot.waitingReason?.ifBlank { info.statusText } ?: info.statusText
        pauseState == UIAutomationProgressOverlay.PauseState.TAKING_OVER -> "由你操作主屏，完成后点「交还 AI」"
        pauseState == UIAutomationProgressOverlay.PauseState.PAUSED -> "已暂停 · ${info.statusText}"
        else -> info.statusText
    }

    // 主屏接管专属暖琥珀紧凑悬浮胶囊：默认极简单行 + 醒目红色急停，支持上下自由拖动避让外部 App 底栏
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDragBy(dragAmount.y)
                    },
                )
            },
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = if (expanded) KiyoriUiShapes.card else KiyoriUiShapes.pill,
            color = cardBg,
            shadowElevation = 6.dp,
            border = BorderStroke(1.2.dp, borderStrokeColor),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = if (expanded) 12.dp else 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 第一行（常驻紧凑单行）：暖琥珀模式徽标 + 当前步骤 + 步数 + 展开/收起 + 一级红色急停
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        shape = KiyoriUiShapes.pill,
                        color = amberBadgeBg,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(amberAccent),
                            )
                            Text(
                                text = modeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = amberBadgeFg,
                                maxLines = 1,
                            )
                        }
                    }

                    Text(
                        text = displayTitle,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { userExpanded = !userExpanded },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = titleColor,
                        maxLines = if (expanded) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Text(
                        text = "${info.currentStep}/${info.totalSteps}",
                        style = MaterialTheme.typography.labelSmall,
                        color = mutedTextColor,
                    )

                    // 展开 / 折叠控制项按钮
                    Surface(
                        modifier = Modifier
                            .heightIn(min = 34.dp)
                            .clip(KiyoriUiShapes.pill)
                            .clickable(role = Role.Button) { userExpanded = !userExpanded },
                        shape = KiyoriUiShapes.pill,
                        color = pillBg,
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (expanded) "收起" else "控制",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = pillText,
                            )
                        }
                    }

                    // 始终一级可见的高对比红色「急停」按钮
                    val stopDesc = stringResource(R.string.common_cancel)
                    Surface(
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .semantics {
                                contentDescription = stopDesc
                                role = Role.Button
                            }
                            .clip(KiyoriUiShapes.pill)
                            .clickable(onClick = onCancel),
                        shape = KiyoriUiShapes.pill,
                        color = stopBg,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(KiyoriUiShapes.extraSmall)
                                    .background(stopFg),
                            )
                            Text(
                                text = "急停",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = stopFg,
                            )
                        }
                    }
                }

                // 展开后的主屏接管控制区：绑定 Coordinator 时直接复用共享 AutomationControlBar（单源仲裁 + 保留接管态补充）
                if (coordSnapshot != null) {
                    AnimatedVisibility(
                        visible = expanded,
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (coordSnapshot.observationChannel != null || coordSnapshot.confirmedKeys != null) {
                                Text(
                                    text = listOfNotNull(
                                        coordSnapshot.observationChannel?.let { screenObservationLabel(it) },
                                        coordSnapshot.confirmedKeys?.let { stringResource(R.string.screen_control_keys, it) },
                                    ).joinToString("  ·  "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = mutedTextColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            AutomationControlBar(
                                snapshot = coordSnapshot,
                                onPause = { PhoneAutomationCoordinator.pause(coordSnapshot.runId) },
                                onResumeOrHandBack = { PhoneAutomationCoordinator.resumeOrHandBack(coordSnapshot.runId) },
                                onTakeOver = { PhoneAutomationCoordinator.takeOver(coordSnapshot.runId) },
                                onOpenSupplement = onOpenSupplement,
                                onSubmitSupplement = onSubmitSupplement,
                                onCancelSupplement = onCancelSupplement,
                                onStop = onCancel,
                                compact = true,
                                showStatusHeader = false,
                                showStopButton = false,
                                autoFocusSupplement = true,
                                modifier = Modifier.padding(horizontal = 0.dp),
                            )
                        }
                    }
                } else {
                    // 兼容无 Coordinator 绑定时的轻量本地控制路径
                    AnimatedVisibility(
                        visible = isSupplementOpen,
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion),
                    ) {
                        SupplementInputBar(
                            draft = supplementDraft,
                            darkTheme = darkTheme,
                            onDraftChange = onSupplementDraftChange,
                            onCancel = onCancelSupplement,
                            onSubmit = { onSubmitSupplement(supplementDraft) },
                        )
                    }

                    AnimatedVisibility(
                        visible = expanded,
                        enter = KiyoriMotion.panelEnter(reducedMotion),
                        exit = KiyoriMotion.panelExit(reducedMotion),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val isPausedOnly = pauseState == UIAutomationProgressOverlay.PauseState.PAUSED
                            ControlCapsuleButton(
                                icon = if (isPausedOnly) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                label = if (isPausedOnly) "继续" else "暂停",
                                containerColor = if (isPausedOnly) activePillBg else pillBg,
                                contentColor = if (isPausedOnly) activePillText else pillText,
                                onClick = onTogglePause,
                            )

                            val isTakingOver = pauseState == UIAutomationProgressOverlay.PauseState.TAKING_OVER
                            ControlCapsuleButton(
                                icon = if (isTakingOver) Icons.Rounded.PlayArrow else Icons.Outlined.TouchApp,
                                label = if (isTakingOver) "交还 AI" else "我来操作",
                                containerColor = if (isTakingOver) activePillBg else pillBg,
                                contentColor = if (isTakingOver) activePillText else pillText,
                                onClick = onToggleTakeOver,
                            )

                            ControlCapsuleButton(
                                icon = Icons.Outlined.ChatBubbleOutline,
                                label = "补充",
                                containerColor = if (isSupplementOpen) activePillBg else pillBg,
                                contentColor = if (isSupplementOpen) activePillText else pillText,
                                onClick = onOpenSupplement,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlCapsuleButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(KiyoriUiShapes.pill)
            .clickable(role = Role.Button, onClick = onClick),
        shape = KiyoriUiShapes.pill,
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SupplementInputBar(
    draft: String,
    darkTheme: Boolean,
    onDraftChange: (String) -> Unit,
    onCancel: () -> Unit,
    onSubmit: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (_: Exception) {
        }
    }

    val fieldBg = if (darkTheme) Color(0xFF282C3A) else Color(0xFFF3F4F7)
    val textColor = if (darkTheme) Color(0xFFF3F5FA) else Color(0xFF1A1D26)
    val hintColor = if (darkTheme) Color(0xFF8C94A8) else Color(0xFF8C93A1)
    val sendBg = if (draft.isNotBlank()) Color(0xFF3B82F6) else fieldBg
    val sendFg = if (draft.isNotBlank()) Color.White else hintColor

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(KiyoriUiShapes.field)
                .background(fieldBg)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (draft.isEmpty()) {
                Text(
                    text = "输入补充要求，例如“这个就是最新视频，直接完成”",
                    style = MaterialTheme.typography.bodySmall,
                    color = hintColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = textColor,
                    fontWeight = FontWeight.Normal,
                ),
                cursorBrush = SolidColor(Color(0xFF3B82F6)),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSubmit() }),
            )
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(enabled = draft.isNotBlank(), role = Role.Button, onClick = onSubmit),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = CircleShape,
                color = sendBg,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "发送补充",
                        tint = sendFg,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(KiyoriUiShapes.small)
                .clickable(role = Role.Button, onClick = onCancel)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.cancel),
                style = MaterialTheme.typography.labelMedium,
                color = hintColor,
            )
        }
    }
}
