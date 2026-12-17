package com.kiyori.ui.common.displays

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.ai.assistance.showerclient.ui.ShowerTextureView as CoreShowerTextureView
import com.kiyori.platform.services.ServiceLifecycleOwner
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.tools.agent.BackgroundAppTaskManager
import com.kiyori.runtime.tools.agent.PhoneAgentJobRegistry
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.session.ActionFeedbackGeometry
import com.kiyori.runtime.tools.agent.session.ClosePolicy
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator
import com.kiyori.runtime.tools.agent.session.PreviewState
import com.kiyori.runtime.tools.agent.session.StopReason
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 独立虚拟屏悬浮小窗控制器（模块化 2.0 架构）：
 * - 视图层拆分为 [VirtualDisplayPreviewHost]、[VirtualDisplayFloatingWindowChrome]、
 *   [VirtualDisplayDockedPill]、[AutomationControlBar] 与 [VirtualDisplayTouchMapper]；
 * - 全程直连 [PhoneAutomationCoordinator] 单一状态流，与聊天页卡片、平板双栏内嵌预览天然互斥且实时同步；
 * - 收起或切换到平板内嵌预览时仅摘除预览 Surface（0% H.264 编码开销），绝不误杀底层虚拟屏；
 * - [hideAll] 统一交由 [PhoneAutomationCoordinator.shutdownAllForAppExit] 收口，确保宿主退出零残留。
 */
class VirtualDisplayOverlay private constructor(
    private val context: Context,
    private val agentId: String,
) {
    companion object {
        private const val TAG = "VirtualDisplayOverlay"
        private const val MIN_WIDTH_FRACTION = 0.34f
        private const val DEFAULT_WIDTH_FRACTION = 0.46f
        private const val EXPANDED_WIDTH_FRACTION = 0.78f
        private const val MAX_WIDTH_FRACTION = 0.84f
        private const val COLLAPSE_THRESHOLD_FRACTION = 0.30f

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
            if (cancelAutomation) {
                PhoneAutomationCoordinator.shutdownAllForAppExit()
            }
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

    private val handler = Handler(Looper.getMainLooper())
    private val overlayScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val previewEpochSeq = AtomicLong(1L)
    private val feedbackSeq = AtomicLong(1L)

    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var lifecycleOwner: ServiceLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    @Volatile
    private var textureView: CoreShowerTextureView? = null

    private var boundRunId by mutableStateOf<String?>(null)
    private var displayId by mutableStateOf<Int?>(null)
    private var currentAppPackageName by mutableStateOf<String?>(null)
    private var borderAccentVisible by mutableStateOf(false)
    private var isExpanded by mutableStateOf(false)
    private var isDocked by mutableStateOf(false)
    private var windowWidthFraction by mutableFloatStateOf(DEFAULT_WIDTH_FRACTION)
    private var previewEpoch by mutableLongStateOf(1L)
    private var localFeedback by mutableStateOf<ActionFeedbackGeometry?>(null)

    private var lastWindowX: Int = -1
    private var lastWindowY: Int = -1

    private var legacyOnTogglePauseResume: ((Boolean) -> Unit)? = null
    private var legacyOnToggleTakeOver: ((Boolean) -> Unit)? = null
    private var legacyOnSupplement: ((String) -> Unit)? = null
    private var legacyOnExit: (() -> Unit)? = null

    private val density: Float get() = context.resources.displayMetrics.density

    fun bindRun(runId: String) {
        runOnMainThread {
            boundRunId = runId
            previewEpoch = previewEpochSeq.incrementAndGet()
        }
    }

    fun show(id: Int) {
        runOnMainThread {
            displayId = id
            isDocked = false
            previewEpoch = previewEpochSeq.incrementAndGet()
            ensureOverlayAttachedLocked()
            updateWindowSizeAndFocusLocked(needsKeyboardInput = false)
            boundRunId?.let { rid ->
                PhoneAutomationCoordinator.updatePreviewState(rid, PreviewState.FLOATING)
            }
        }
    }

    /** 仅摘除预览 Surface（收起或切换平板内嵌预览时调用，绝不销毁虚拟屏）。 */
    fun detachPreviewSurfaceOnly() {
        runOnMainThread {
            textureView?.detachPreview()
            textureView = null
            previewEpoch = previewEpochSeq.incrementAndGet()
        }
    }

    fun showAutomationControls(
        totalSteps: Int,
        initialStatus: String,
        onTogglePauseResume: (Boolean) -> Unit,
        onToggleTakeOver: (Boolean) -> Unit,
        onSupplement: (String) -> Unit,
        onExit: () -> Unit,
    ) {
        runOnMainThread {
            legacyOnTogglePauseResume = onTogglePauseResume
            legacyOnToggleTakeOver = onToggleTakeOver
            legacyOnSupplement = onSupplement
            legacyOnExit = onExit
            updateWindowSizeAndFocusLocked(needsKeyboardInput = false)
        }
    }

    fun updateAutomationProgress(currentStep: Int, totalSteps: Int, statusText: String) {
        // 状态已由 PhoneAutomationCoordinator 单一 StateFlow 驱动；此处仅保留兼容空实现。
    }

    fun hideAutomationControls() {
        runOnMainThread {
            legacyOnTogglePauseResume = null
            legacyOnToggleTakeOver = null
            legacyOnSupplement = null
            legacyOnExit = null
            borderAccentVisible = false
            updateWindowSizeAndFocusLocked(needsKeyboardInput = false)
        }
    }

    fun setShowerBorderVisible(visible: Boolean) {
        runOnMainThread {
            borderAccentVisible = visible
        }
    }

    fun updateCurrentAppPackageName(packageName: String?) {
        runOnMainThread {
            currentAppPackageName = packageName?.takeIf { it.isNotBlank() }
        }
    }

    fun showTapFeedback(x: Int, y: Int, isLongPress: Boolean = false) {
        val videoSize = ShowerController.getVideoSize(agentId)
        val w = videoSize?.first?.takeIf { it > 0 } ?: 720
        val h = videoSize?.second?.takeIf { it > 0 } ?: 1600
        runOnMainThread {
            localFeedback = ActionFeedbackGeometry(
                id = feedbackSeq.incrementAndGet(),
                isSwipe = false,
                isLongPress = isLongPress,
                x1 = x,
                y1 = y,
                displayWidth = w,
                displayHeight = h,
            )
        }
    }

    fun showSwipeFeedback(startX: Int, startY: Int, endX: Int, endY: Int) {
        val videoSize = ShowerController.getVideoSize(agentId)
        val w = videoSize?.first?.takeIf { it > 0 } ?: 720
        val h = videoSize?.second?.takeIf { it > 0 } ?: 1600
        runOnMainThread {
            localFeedback = ActionFeedbackGeometry(
                id = feedbackSeq.incrementAndGet(),
                isSwipe = true,
                isLongPress = false,
                x1 = startX,
                y1 = startY,
                x2 = endX,
                y2 = endY,
                displayWidth = w,
                displayHeight = h,
            )
        }
    }

    fun hasRenderedFrame(): Boolean = textureView?.hasRenderedFrame() == true

    suspend fun captureCurrentFramePng(): ByteArray? = textureView?.captureCurrentFramePng()

    fun hide(cancelAutomation: Boolean = false) {
        val rid = boundRunId
        if (cancelAutomation) {
            if (rid != null) {
                PhoneAutomationCoordinator.stop(rid, StopReason.USER_STOPPED)
            } else {
                PhoneAgentJobRegistry.cancelAgent(agentId, "Virtual display overlay closed")
            }
        }
        runOnMainThread {
            detachPreviewSurfaceOnly()
            try {
                overlayView?.let { view ->
                    windowManager?.removeViewImmediate(view)
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "移除虚拟屏悬浮窗失败: ${e.message}")
            }
            overlayView = null
            lifecycleOwner?.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            lifecycleOwner = null
            layoutParams = null
            displayId = null
            isDocked = false
            isExpanded = false
            localFeedback = null
        }
    }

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

    private fun computeWindowSize(docked: Boolean, expanded: Boolean, supplementOpen: Boolean): Pair<Int, Int> {
        if (docked) {
            return WindowManager.LayoutParams.WRAP_CONTENT to WindowManager.LayoutParams.WRAP_CONTENT
        }
        val (screenW, screenH) = screenDimensions()
        val videoSize = ShowerController.getVideoSize(agentId)
        val aspect = if (videoSize != null && videoSize.first > 0 && videoSize.second > 0) {
            (videoSize.second.toFloat() / videoSize.first.toFloat()).coerceIn(0.6f, 2.35f)
        } else {
            (screenH.toFloat() / screenW.toFloat()).coerceIn(1.2f, 2.25f)
        }
        val fraction = if (expanded) EXPANDED_WIDTH_FRACTION else windowWidthFraction.coerceIn(MIN_WIDTH_FRACTION, MAX_WIDTH_FRACTION)
        val targetW = (screenW * fraction).roundToInt().coerceAtLeast((220 * density).roundToInt())
        val chromeH = ((44 + 112 + if (supplementOpen) 88 else 0) * density).roundToInt()
        val maxTotalH = (screenH * if (expanded) 0.86f else 0.76f).roundToInt()
        val videoH = (targetW * aspect).roundToInt()
        val totalH = (videoH + chromeH).coerceAtMost(maxTotalH)
        return targetW to totalH
    }

    private fun resolveAppLabel(pkg: String?): String {
        val cleaned = pkg?.trim()?.takeIf { it.isNotEmpty() } ?: return ""
        return runCatching {
            val info = context.packageManager.getApplicationInfo(cleaned, 0)
            context.packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(cleaned)
    }

    private fun ensureOverlayAttachedLocked() {
        if (overlayView != null) return
        val wm = (windowManager ?: context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) ?: return
        windowManager = wm

        val owner = ServiceLifecycleOwner().apply {
            handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            handleLifecycleEvent(Lifecycle.Event.ON_START)
            handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        lifecycleOwner = owner

        val (screenW, screenH) = screenDimensions()
        val (w, h) = computeWindowSize(docked = isDocked, expanded = isExpanded, supplementOpen = false)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            w,
            h,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (lastWindowX >= 0) lastWindowX else (screenW - w - (16 * density).roundToInt()).coerceAtLeast(16)
            y = if (lastWindowY >= 0) lastWindowY else (screenH * 0.14f).roundToInt()
        }
        layoutParams = params

        val composeView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val dark = isSystemInDarkTheme()
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                    val sessions by PhoneAutomationCoordinator.sessions.collectAsState()
                    val rid = boundRunId
                    val snapshot = rid?.let { sessions[it] }
                        ?: PhoneAutomationCoordinator.findActiveRunForAgent(agentId)

                    // 平板双栏内嵌预览激活时，悬浮小窗主动隐身，保证任意时刻仅有一份 Surface 预览
                    val hiddenByInline = snapshot?.previewState == PreviewState.INLINE
                    val currentDisplayId = displayId ?: snapshot?.displayId
                    val supplementOpen = snapshot?.supplementDraftOpen == true
                    val effectiveDocked = isDocked || snapshot?.previewState == PreviewState.DOCKED

                    LaunchedEffect(effectiveDocked, isExpanded, supplementOpen, hiddenByInline) {
                        if (hiddenByInline) {
                            detachPreviewSurfaceOnly()
                            overlayView?.visibility = android.view.View.GONE
                        } else {
                            overlayView?.visibility = android.view.View.VISIBLE
                            updateWindowSizeAndFocusLocked(needsKeyboardInput = supplementOpen && !effectiveDocked)
                        }
                    }

                    if (!hiddenByInline && currentDisplayId != null && currentDisplayId > 0) {
                        var blockedHintVisible by remember { mutableStateOf(false) }
                        LaunchedEffect(blockedHintVisible) {
                            if (blockedHintVisible) {
                                delay(1_600L)
                                blockedHintVisible = false
                            }
                        }

                        val appLabel = snapshot?.targetAppLabel?.takeIf { it.isNotBlank() }
                            ?: resolveAppLabel(currentAppPackageName ?: snapshot?.targetAppPackage)

                        if (effectiveDocked) {
                            VirtualDisplayDockedPill(
                                appDisplayName = appLabel.ifBlank { "虚拟屏 #$currentDisplayId" },
                                snapshot = snapshot,
                                onExpand = {
                                    isDocked = false
                                    previewEpoch = previewEpochSeq.incrementAndGet()
                                    snapshot?.runId?.let { PhoneAutomationCoordinator.updatePreviewState(it, PreviewState.FLOATING) }
                                },
                                onDragDelta = { dx, dy -> moveWindowBy(dx, dy) },
                            )
                        } else {
                            val videoSize = ShowerController.getVideoSize(agentId)
                            val dispW = videoSize?.first?.takeIf { it > 0 } ?: 720
                            val dispH = videoSize?.second?.takeIf { it > 0 } ?: 1600
                            val activeFeedback = snapshot?.activeFeedback ?: localFeedback

                            VirtualDisplayFloatingWindowChrome(
                                snapshot = snapshot,
                                appDisplayName = appLabel.ifBlank { "虚拟屏 #$currentDisplayId" },
                                displayId = currentDisplayId,
                                isExpanded = isExpanded,
                                showBorderAccent = borderAccentVisible || snapshot?.isActive == true,
                                blockedTouchHintVisible = blockedHintVisible,
                                onDragDelta = { dx, dy -> moveWindowBy(dx, dy) },
                                onResizeDelta = { deltaWidthPx, fromLeft ->
                                    resizeWindowBy(deltaWidthPx, fromLeft)
                                },
                                onResizeEnd = {
                                    if (windowWidthFraction < COLLAPSE_THRESHOLD_FRACTION) {
                                        isDocked = true
                                        windowWidthFraction = DEFAULT_WIDTH_FRACTION
                                        snapshot?.runId?.let { PhoneAutomationCoordinator.updatePreviewState(it, PreviewState.DOCKED) }
                                    }
                                },
                                onCollapseToDocked = {
                                    isDocked = true
                                    detachPreviewSurfaceOnly()
                                    snapshot?.runId?.let { PhoneAutomationCoordinator.updatePreviewState(it, PreviewState.DOCKED) }
                                },
                                onToggleExpand = {
                                    isExpanded = !isExpanded
                                    updateWindowSizeAndFocusLocked(needsKeyboardInput = supplementOpen)
                                },
                                onMoveToMainConfirmed = {
                                    val activeId = snapshot?.runId ?: boundRunId
                                    if (activeId != null) {
                                        PhoneAutomationCoordinator.requestMoveTaskToMain(activeId) { moved ->
                                            if (moved.success) {
                                                hide(cancelAutomation = false)
                                            }
                                        }
                                    } else {
                                        overlayScope.launch {
                                            val moved = BackgroundAppTaskManager.moveDisplayTopTaskToMain(context, currentDisplayId)
                                            if (moved) hide(cancelAutomation = true)
                                        }
                                    }
                                },
                                onStopAndClose = {
                                    val activeId = snapshot?.runId ?: boundRunId
                                    if (activeId != null) {
                                        PhoneAutomationCoordinator.stop(activeId, StopReason.USER_STOPPED)
                                        PhoneAutomationCoordinator.releaseDisplay(activeId, ClosePolicy.RELEASE_DISPLAY)
                                    } else {
                                        legacyOnExit?.invoke()
                                    }
                                    hide(cancelAutomation = false)
                                },
                                onPause = {
                                    val activeId = snapshot?.runId ?: boundRunId
                                    if (activeId != null) PhoneAutomationCoordinator.pause(activeId)
                                    else legacyOnTogglePauseResume?.invoke(true)
                                },
                                onResumeOrHandBack = {
                                    val activeId = snapshot?.runId ?: boundRunId
                                    if (activeId != null) PhoneAutomationCoordinator.resumeOrHandBack(activeId)
                                    else legacyOnTogglePauseResume?.invoke(false)
                                },
                                onTakeOver = {
                                    val activeId = snapshot?.runId ?: boundRunId
                                    if (activeId != null) PhoneAutomationCoordinator.takeOver(activeId)
                                    else legacyOnToggleTakeOver?.invoke(true)
                                },
                                onOpenSupplement = {
                                    val activeId = snapshot?.runId ?: boundRunId
                                    if (activeId != null) PhoneAutomationCoordinator.openSupplement(activeId)
                                },
                                onSubmitSupplement = { text ->
                                    val activeId = snapshot?.runId ?: boundRunId
                                    if (activeId != null) PhoneAutomationCoordinator.submitSupplement(activeId, text, resumeIfPaused = true)
                                    else legacyOnSupplement?.invoke(text)
                                },
                                onCancelSupplement = {
                                    val activeId = snapshot?.runId ?: boundRunId
                                    if (activeId != null) PhoneAutomationCoordinator.cancelSupplement(activeId)
                                },
                                onVirtualBack = {
                                    overlayScope.launch {
                                        val v2 = ShowerController.getV2Client(agentId)
                                        if (v2 != null) {
                                            v2.injectBackKey()
                                        } else {
                                            ShowerController.key(agentId, KeyEvent.KEYCODE_BACK)
                                        }
                                    }
                                },
                                previewContent = {
                                    VirtualDisplayPreviewHost(
                                        agentId = agentId,
                                        displayId = currentDisplayId,
                                        displayWidth = dispW,
                                        displayHeight = dispH,
                                        controlState = snapshot?.controlState ?: ControlState.HUMAN,
                                        previewEpoch = previewEpoch,
                                        activeFeedback = activeFeedback,
                                        onBlockedTouchHint = { blockedHintVisible = true },
                                        onTextureViewReady = { tv -> textureView = tv },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        try {
            wm.addView(composeView, params)
            overlayView = composeView
        } catch (e: Exception) {
            AppLogger.e(TAG, "添加虚拟屏悬浮窗失败", e)
            owner.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            lifecycleOwner = null
        }
    }

    private fun moveWindowBy(dx: Float, dy: Float) {
        val view = overlayView ?: return
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        val (screenW, screenH) = screenDimensions()
        val nextX = (params.x + dx.roundToInt()).coerceIn(0, (screenW - 80).coerceAtLeast(0))
        val nextY = (params.y + dy.roundToInt()).coerceIn(0, (screenH - 80).coerceAtLeast(0))
        params.x = nextX
        params.y = nextY
        lastWindowX = nextX
        lastWindowY = nextY
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun resizeWindowBy(deltaWidthPx: Float, fromLeft: Boolean) {
        val (screenW, _) = screenDimensions()
        if (screenW <= 0) return
        val deltaFraction = deltaWidthPx / screenW.toFloat()
        val prevFraction = windowWidthFraction
        val nextFraction = (prevFraction + deltaFraction).coerceIn(0.24f, MAX_WIDTH_FRACTION)
        windowWidthFraction = nextFraction
        isExpanded = nextFraction >= 0.70f
        if (fromLeft) {
            layoutParams?.let { params ->
                params.x = (params.x - deltaWidthPx.roundToInt()).coerceAtLeast(0)
                lastWindowX = params.x
            }
        }
        updateWindowSizeAndFocusLocked(needsKeyboardInput = false)
    }

    private fun updateWindowSizeAndFocusLocked(needsKeyboardInput: Boolean) {
        val view = overlayView ?: return
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        val (w, h) = computeWindowSize(docked = isDocked, expanded = isExpanded, supplementOpen = needsKeyboardInput)
        params.width = w
        params.height = h
        params.flags = if (needsKeyboardInput) {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun runOnMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            handler.post(block)
        }
    }
}
