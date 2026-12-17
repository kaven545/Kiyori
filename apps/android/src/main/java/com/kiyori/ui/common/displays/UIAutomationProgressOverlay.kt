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
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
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
                                currentStep = coordSnapshot.executedSteps,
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
                        val draft = supplementDraft
                        val darkTheme = isSystemInDarkTheme()
                        MaterialTheme(
                            colorScheme = if (darkTheme) {
                                androidx.compose.material3.darkColorScheme()
                            } else {
                                androidx.compose.material3.lightColorScheme()
                            },
                        ) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                if (effectiveInfo != null) {
                                    AutomationBottomPillCard(
                                        info = effectiveInfo,
                                        pauseState = effectivePauseState,
                                        isSupplementOpen = supplementOpen,
                                        supplementDraft = draft,
                                        darkTheme = darkTheme,
                                        onSupplementDraftChange = { supplementDraft = it },
                                        onOpenSupplement = { openSupplementEditor() },
                                        onCancelSupplement = { closeSupplementEditor(resumeIfNeeded = true) },
                                        onSubmitSupplement = { submitSupplement() },
                                        onToggleTakeOver = { handleTakeOverClick() },
                                        onTogglePause = { handlePauseClick() },
                                        onCancel = { cancelCallback?.invoke() },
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

    private fun submitSupplement() {
        runOnMainThread {
            val content = supplementDraft.trim()
            if (content.isEmpty()) {
                closeSupplementEditor(resumeIfNeeded = true)
                return@runOnMainThread
            }
            isSupplementOpen = false
            supplementDraft = ""
            setOverlayFocusable(false)
            pauseState = PauseState.RUNNING
            updateBorderVisibilityForState()
            progressInfo = progressInfo?.copy(statusText = "已收到补充，正在调整计划…")
            supplementCallback?.invoke(content)
            notifyPauseCallback(paused = false, isTakeOver = false)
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
        val shouldShow = borderEnabled && progressInfo != null && pauseState != PauseState.TAKING_OVER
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
                val shouldHide = !visible || progressInfo == null
                val shouldHideBorder = shouldHide || !borderEnabled || pauseState == PauseState.TAKING_OVER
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
    RainbowBorderOverlay()
}

@Composable
private fun AutomationBottomPillCard(
    info: UIAutomationProgressOverlay.ProgressInfo,
    pauseState: UIAutomationProgressOverlay.PauseState,
    isSupplementOpen: Boolean,
    supplementDraft: String,
    darkTheme: Boolean,
    onSupplementDraftChange: (String) -> Unit,
    onOpenSupplement: () -> Unit,
    onCancelSupplement: () -> Unit,
    onSubmitSupplement: () -> Unit,
    onToggleTakeOver: () -> Unit,
    onTogglePause: () -> Unit,
    onCancel: () -> Unit,
    onDragBy: (Float) -> Unit,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val auraAngle = if (reducedMotion) {
        0f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "automation_card_aura")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 6.2831855f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 5200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "aura_phase",
        )
        animated
    }

    val cardBg = if (darkTheme) Color(0xF51D202A) else Color(0xFCFFFFFF)
    val titleColor = if (darkTheme) Color(0xFFF3F5FA) else Color(0xFF1A1D26)
    val mutedTextColor = if (darkTheme) Color(0xFF9EA5B8) else Color(0xFF6B7280)
    val pillBg = if (darkTheme) Color(0xFF2C3040) else Color(0xFFF2F3F6)
    val pillText = if (darkTheme) Color(0xFFE6E9F2) else Color(0xFF1F232E)
    val activePillBg = if (darkTheme) Color(0xFF3A4D8F) else Color(0xFFEBF2FF)
    val activePillText = if (darkTheme) Color(0xFFBFD4FF) else Color(0xFF2563EB)
    val stopBorderColor = if (darkTheme) Color(0xFF474D61) else Color(0xFF374151)
    val stopFillColor = if (darkTheme) Color(0xFFE6E9F2) else Color(0xFF1F232E)

    val auraColors = when (pauseState) {
        UIAutomationProgressOverlay.PauseState.RUNNING -> listOf(
            Color(0xFFFF7EB3),
            Color(0xFFC084FC),
            Color(0xFF60A5FA),
            Color(0xFF67E8F9),
            Color(0xFFF472B6),
            Color(0xFFFF7EB3),
        )
        UIAutomationProgressOverlay.PauseState.PAUSED -> listOf(
            Color(0xFFFBBF24),
            Color(0xFFF59E0B),
            Color(0xFFFB923C),
            Color(0xFFFBBF24),
        )
        UIAutomationProgressOverlay.PauseState.TAKING_OVER -> listOf(
            Color(0xFF60A5FA),
            Color(0xFF38BDF8),
            Color(0xFF818CF8),
            Color(0xFF60A5FA),
        )
    }

    val displayTitle = when {
        isSupplementOpen -> "补充指令或纠正方向"
        pauseState == UIAutomationProgressOverlay.PauseState.TAKING_OVER -> "正在人工接管，完成后点击继续"
        pauseState == UIAutomationProgressOverlay.PauseState.PAUSED -> "已暂停 · ${info.statusText}"
        else -> info.statusText
    }

    val leadingIcon: ImageVector = when (pauseState) {
        UIAutomationProgressOverlay.PauseState.RUNNING -> Icons.Rounded.AutoAwesome
        UIAutomationProgressOverlay.PauseState.PAUSED -> Icons.Rounded.Pause
        UIAutomationProgressOverlay.PauseState.TAKING_OVER -> Icons.Outlined.TouchApp
    }

    val leadingTint = when (pauseState) {
        UIAutomationProgressOverlay.PauseState.RUNNING -> Color(0xFF8B7CFF)
        UIAutomationProgressOverlay.PauseState.PAUSED -> Color(0xFFF59E0B)
        UIAutomationProgressOverlay.PauseState.TAKING_OVER -> Color(0xFF3B82F6)
    }

    // 预留外发光扩散空间，同时支持按住卡片上下轻拖避免遮挡目标按钮
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDragBy(dragAmount.y)
                    },
                )
            },
    ) {
        // 多层柔光霓虹扩散外晕（像素级还原参考图粉紫-蓝青柔和光晕效果）
        Canvas(modifier = Modifier.matchParentSize()) {
            val inset = 10.dp.toPx()
            val radius = 24.dp.toPx()
            val dx = cos(auraAngle) * size.width * 0.25f
            val dy = sin(auraAngle) * size.height * 0.25f
            val glowBrush = Brush.linearGradient(
                colors = auraColors,
                start = Offset(size.width * 0.15f + dx, dy),
                end = Offset(size.width * 0.85f - dx, size.height - dy),
            )
            val layers = 8
            for (i in 0 until layers) {
                val t = i / (layers - 1f)
                val expand = inset * (1f - t)
                val alpha = (0.045f + 0.19f * t * t).coerceIn(0f, 0.28f)
                drawRoundRect(
                    brush = glowBrush,
                    topLeft = Offset(inset - expand, inset - expand),
                    size = Size(
                        width = (size.width - (inset - expand) * 2f).coerceAtLeast(1f),
                        height = (size.height - (inset - expand) * 2f).coerceAtLeast(1f),
                    ),
                    cornerRadius = CornerRadius(radius + expand * 0.55f),
                    alpha = alpha,
                )
            }
            // 贴合卡片边缘的柔光细描边
            drawRoundRect(
                brush = glowBrush,
                topLeft = Offset(inset, inset),
                size = Size(
                    width = (size.width - inset * 2f).coerceAtLeast(1f),
                    height = (size.height - inset * 2f).coerceAtLeast(1f),
                ),
                cornerRadius = CornerRadius(radius),
                style = Stroke(width = 1.2.dp.toPx()),
                alpha = 0.72f,
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            shape = KiyoriUiShapes.card,
            color = cardBg,
            shadowElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 15.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 第一行：左侧动态操作图标 + 当前步骤自然语言标题 + 右侧轻量步数角标
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        leadingTint.copy(alpha = 0.18f),
                                        Color(0xFFFF7EB3).copy(alpha = 0.14f),
                                    ),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = leadingTint,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    Text(
                        text = displayTitle,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = titleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Text(
                        text = "${info.currentStep}/${info.totalSteps}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = mutedTextColor,
                    )
                }

                // 可展开的「补充」指令内联输入栏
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
                        onSubmit = onSubmitSupplement,
                    )
                }

                // 第二行：左侧胶囊动作按钮组（补充 / 接管 / 暂停）+ 右侧圆形停止键
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ControlCapsuleButton(
                            icon = Icons.Outlined.ChatBubbleOutline,
                            label = "补充",
                            containerColor = if (isSupplementOpen) activePillBg else pillBg,
                            contentColor = if (isSupplementOpen) activePillText else pillText,
                            onClick = onOpenSupplement,
                        )

                        val isTakingOver = pauseState == UIAutomationProgressOverlay.PauseState.TAKING_OVER
                        ControlCapsuleButton(
                            icon = if (isTakingOver) Icons.Rounded.PlayArrow else Icons.Outlined.TouchApp,
                            label = if (isTakingOver) stringResource(R.string.stream_markdown_resume) else "接管",
                            containerColor = if (isTakingOver) activePillBg else pillBg,
                            contentColor = if (isTakingOver) activePillText else pillText,
                            onClick = onToggleTakeOver,
                        )

                        val isPausedOnly = pauseState == UIAutomationProgressOverlay.PauseState.PAUSED
                        ControlCapsuleButton(
                            icon = if (isPausedOnly) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            label = if (isPausedOnly) stringResource(R.string.stream_markdown_resume) else stringResource(R.string.pause),
                            containerColor = if (isPausedOnly) activePillBg else pillBg,
                            contentColor = if (isPausedOnly) activePillText else pillText,
                            onClick = onTogglePause,
                        )
                    }

                    // 右下角圆形停止按钮（48dp 命中区包裹视觉圆环）
                    val stopDesc = stringResource(R.string.common_cancel)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .semantics {
                                contentDescription = stopDesc
                                role = Role.Button
                            }
                            .clip(CircleShape)
                            .clickable(onClick = onCancel),
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            modifier = Modifier.size(36.dp),
                            shape = CircleShape,
                            color = Color.Transparent,
                            border = BorderStroke(1.4.dp, stopBorderColor),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Box(
                                    modifier = Modifier
                                        .size(11.dp)
                                        .clip(KiyoriUiShapes.extraSmall)
                                        .background(stopFillColor),
                                )
                            }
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
