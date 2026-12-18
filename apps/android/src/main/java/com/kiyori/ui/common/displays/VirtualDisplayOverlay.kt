package com.kiyori.ui.common.displays

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Outline
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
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
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.SmallWindowSizePreset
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
import com.kiyori.runtime.tools.agent.session.VirtualDisplayRegistry
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * AI 控屏独立虚拟屏悬浮小窗控制器：
 * - 视图层拆分为 [VirtualDisplayPreviewHost]、[VirtualDisplayFloatingWindowChrome]、
 *   [VirtualDisplayDockedPill] 与 [VirtualDisplayTouchMapper]；
 * - 全程直连 [PhoneAutomationCoordinator] 与 [VirtualDisplayRegistry] 单一状态流，与聊天页卡片、平板双栏内嵌预览天然互斥且实时同步；
 * - 收起或切换到平板内嵌预览时仅摘除预览 Surface（0% H.264 编码开销），绝不误杀底层虚拟屏；
 * - [hideAll] 统一交由 [PhoneAutomationCoordinator.shutdownAllForAppExit] 收口，确保宿主退出零残留。
 */
class VirtualDisplayOverlay private constructor(
    private val context: Context,
    private val agentId: String,
) {
    companion object {
        private const val TAG = "VirtualDisplayOverlay"
        private const val MIN_WIDTH_FRACTION = 0.44f
        private const val DEFAULT_WIDTH_FRACTION = 0.60f
        private const val EXPANDED_WIDTH_FRACTION = 0.80f
        private const val MAX_WIDTH_FRACTION = 0.86f
        private const val COLLAPSE_THRESHOLD_FRACTION = 0.36f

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
    private var windowWidthFraction by mutableFloatStateOf(
        runCatching {
            DisplayPreferencesManager.getInstance(context).getSmallWindowSizePreset().widthFraction
        }.getOrDefault(DEFAULT_WIDTH_FRACTION),
    )
    private var userManuallyResized by mutableStateOf(false)
    private var launcherKeyboardFocused by mutableStateOf(false)
    private var previewEpoch by mutableLongStateOf(1L)
    private var localFeedback by mutableStateOf<ActionFeedbackGeometry?>(null)

    private var lastWindowX: Int = -1
    private var lastWindowY: Int = -1

    // 原生屏幕绝对坐标拖拽 / 缩放锚点 + Choreographer VSYNC 帧同步状态（零重组、零间隔抖动）
    private var dragStartRawX: Float = 0f
    private var dragStartRawY: Float = 0f
    private var dragStartWinX: Int = 0
    private var dragStartWinY: Int = 0

    private var resizeActive: Boolean = false
    private var resizeFromLeft: Boolean = false
    private var resizeStartRawX: Float = 0f
    private var resizeStartRawY: Float = 0f
    private var resizeStartWinX: Int = 0
    private var resizeStartWinW: Int = 0
    private var resizeRightEdge: Int = 0
    private var resizeAspect: Float = 1.556f
    private var latestResizeFraction: Float = DEFAULT_WIDTH_FRACTION

    private var layoutFramePending: Boolean = false
    private val vsyncLayoutCallback = Choreographer.FrameCallback {
        layoutFramePending = false
        val view = overlayView ?: return@FrameCallback
        val params = layoutParams ?: return@FrameCallback
        val wm = windowManager ?: return@FrameCallback
        runCatching { wm.updateViewLayout(view, params) }
    }

    private var legacyOnTogglePauseResume: ((Boolean) -> Unit)? = null
    private var legacyOnToggleTakeOver: ((Boolean) -> Unit)? = null
    private var legacyOnSupplement: ((String) -> Unit)? = null
    private var legacyOnExit: (() -> Unit)? = null

    private val density: Float get() = context.resources.displayMetrics.density

    fun bindRun(runId: String) {
        runOnMainThread {
            boundRunId = runId
            localFeedback = null
            previewEpoch = ShowerController.nextPreviewEpoch(agentId)
        }
    }

    fun show(id: Int) {
        runOnMainThread {
            displayId = id
            isDocked = false
            previewEpoch = ShowerController.nextPreviewEpoch(agentId)
            ensureOverlayAttachedLocked()
            overlayView?.visibility = android.view.View.VISIBLE
            updateWindowSizeAndFocusLocked(needsKeyboardInput = false)
            VirtualDisplayRegistry.markFocusedStateOnly(agentId)
            boundRunId?.let { rid ->
                PhoneAutomationCoordinator.updatePreviewState(rid, PreviewState.FLOATING)
            }
        }
    }

    /** 供单焦点策略静默收起非焦点小窗：摘除编码流预览并隐藏悬浮窗，绝不取消任务或销毁虚拟屏。 */
    fun collapseToDockedQuietly() {
        runOnMainThread {
            isDocked = true
            localFeedback = null
            detachPreviewSurfaceOnly()
            overlayView?.visibility = android.view.View.GONE
            boundRunId?.let { rid ->
                PhoneAutomationCoordinator.updatePreviewState(rid, PreviewState.DOCKED)
            }
        }
    }

    /** 仅摘除预览 Surface（收起或切换平板内嵌预览时调用，绝不销毁虚拟屏）。 */
    fun detachPreviewSurfaceOnly() {
        runOnMainThread {
            localFeedback = null
            textureView?.detachPreview()
            textureView = null
            previewEpoch = ShowerController.nextPreviewEpoch(agentId)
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
            if (layoutFramePending) {
                runCatching { Choreographer.getInstance().removeFrameCallback(vsyncLayoutCallback) }
                layoutFramePending = false
            }
            resizeActive = false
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

    private fun currentAspectRatio(): Float {
        val videoSize = ShowerController.getVideoSize(agentId)
        return if (videoSize != null && videoSize.first > 0 && videoSize.second > 0) {
            (videoSize.second.toFloat() / videoSize.first.toFloat()).coerceIn(0.6f, 1.72f)
        } else {
            1.556f
        }
    }

    private fun computeWindowSize(docked: Boolean, expanded: Boolean, supplementOpen: Boolean): Pair<Int, Int> {
        if (docked) {
            return WindowManager.LayoutParams.WRAP_CONTENT to WindowManager.LayoutParams.WRAP_CONTENT
        }
        val (screenW, screenH) = screenDimensions()
        val aspect = currentAspectRatio()
        val fraction = if (expanded) EXPANDED_WIDTH_FRACTION else windowWidthFraction.coerceIn(MIN_WIDTH_FRACTION, MAX_WIDTH_FRACTION)
        // 极薄 28dp 系统一体化顶条，且宽高按 aspect 双向联动钳制，保证任意尺寸下画面四边严丝合缝零留白
        val chromeH = (28 * density).roundToInt()
        val maxTotalH = (screenH * if (expanded) 0.84f else 0.66f).roundToInt()
        val maxVideoH = (maxTotalH - chromeH).coerceAtLeast((160 * density).roundToInt())
        val maxWByHeight = (maxVideoH / aspect).roundToInt()
        val desiredW = (screenW * fraction).roundToInt().coerceAtLeast((210 * density).roundToInt())
        val clampedW = desiredW.coerceAtMost(maxWByHeight).coerceAtMost((screenW * MAX_WIDTH_FRACTION).roundToInt())
        val exactTotalH = (clampedW * aspect).roundToInt() + chromeH
        return clampedW to exactTotalH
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
            x = if (lastWindowX >= 0) lastWindowX else (screenW - w - (12 * density).roundToInt()).coerceAtLeast(12)
            y = if (lastWindowY >= 0) lastWindowY else (screenH * 0.08f).roundToInt()
        }
        layoutParams = params

        val composeView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            // Android 硬件合成层锁死四角 22dp 真圆角并彻底取消窗口级阴影，避免 TextureView 穿透直角与脏暗框
            elevation = 0f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                outlineSpotShadowColor = AndroidColor.TRANSPARENT
                outlineAmbientShadowColor = AndroidColor.TRANSPARENT
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val radius = if (isDocked) view.height / 2f else 22f * density
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
            }
            clipToOutline = true
            setContent {
                val dark = isSystemInDarkTheme()
                MaterialTheme(colorScheme = kiyoriOverlayColorScheme(dark)) {
                    val prefsManager = remember { DisplayPreferencesManager.getInstance(context) }
                    val sizePreset by prefsManager.smallWindowSizePreset.collectAsState(initial = SmallWindowSizePreset.STANDARD)
                    val auraGlowEnabled by prefsManager.enableSmallWindowAuraGlow.collectAsState(initial = true)
                    val sessions by PhoneAutomationCoordinator.sessions.collectAsState()
                    val managedDisplays by VirtualDisplayRegistry.displays.collectAsState()
                    val managedDisplay = remember(managedDisplays, agentId) {
                        val norm = VirtualDisplayRegistry.normalizeAgentId(agentId)
                        managedDisplays.firstOrNull { it.agentId == norm }
                    }
                    val rid = boundRunId
                    val snapshot = rid?.let { sessions[it] }
                        ?: PhoneAutomationCoordinator.findActiveRunForAgent(agentId)

                    // 用户在设置中切换默认小窗尺寸预设时实时同步（未手动拉伸时生效）
                    LaunchedEffect(sizePreset) {
                        if (!userManuallyResized && !isExpanded) {
                            windowWidthFraction = sizePreset.widthFraction
                            updateWindowSizeAndFocusLocked(needsKeyboardInput = false)
                        }
                    }

                    // 平板双栏内嵌预览激活或被单焦点策略收起到顶栏管理器时，悬浮小窗主动隐身并停流
                    val hiddenByInline = snapshot?.previewState == PreviewState.INLINE
                    val hiddenByManagerDock = managedDisplay?.isDocked == true && managedDisplay.isFocusedFloating.not()
                    val currentDisplayId = displayId ?: managedDisplay?.displayId ?: snapshot?.displayId
                    val supplementOpen = snapshot?.supplementDraftOpen == true
                    val needsIme = (supplementOpen || launcherKeyboardFocused) && !isDocked
                    val effectiveDocked = isDocked || snapshot?.previewState == PreviewState.DOCKED || hiddenByManagerDock

                    LaunchedEffect(effectiveDocked, isExpanded, needsIme, hiddenByInline, hiddenByManagerDock) {
                        if (hiddenByInline || hiddenByManagerDock) {
                            detachPreviewSurfaceOnly()
                            overlayView?.visibility = android.view.View.GONE
                        } else {
                            overlayView?.visibility = android.view.View.VISIBLE
                            updateWindowSizeAndFocusLocked(needsKeyboardInput = needsIme)
                        }
                    }

                    if (!hiddenByInline && !hiddenByManagerDock && currentDisplayId != null && currentDisplayId > 0) {
                        var blockedHintVisible by remember { mutableStateOf(false) }
                        LaunchedEffect(blockedHintVisible) {
                            if (blockedHintVisible) {
                                delay(1_600L)
                                blockedHintVisible = false
                            }
                        }

                        val activePkg = currentAppPackageName ?: managedDisplay?.packageName ?: snapshot?.targetAppPackage
                        val appLabel = snapshot?.targetAppLabel?.takeIf { it.isNotBlank() }
                            ?: managedDisplay?.appLabel?.takeIf { it.isNotBlank() }
                            ?: resolveAppLabel(activePkg)

                        if (effectiveDocked) {
                            VirtualDisplayDockedPill(
                                appDisplayName = appLabel.ifBlank { "小窗 #$currentDisplayId" },
                                snapshot = snapshot,
                                onExpand = {
                                    isDocked = false
                                    previewEpoch = ShowerController.nextPreviewEpoch(agentId)
                                    VirtualDisplayRegistry.focusFloatingDisplay(context, agentId)
                                    snapshot?.runId?.let { PhoneAutomationCoordinator.updatePreviewState(it, PreviewState.FLOATING) }
                                },
                                onDragDelta = { dx, dy -> moveWindowBy(dx, dy) },
                            )
                        } else {
                            val videoSize = ShowerController.getVideoSize(agentId)
                            val dispW = videoSize?.first?.takeIf { it > 0 } ?: managedDisplay?.width ?: 720
                            val dispH = videoSize?.second?.takeIf { it > 0 } ?: managedDisplay?.height ?: 1120
                            // 活跃任务期严格单源读取 Coordinator 反馈（彻底杜绝与本地反馈竞态重复回放）
                            val activeFeedback = if (snapshot != null && snapshot.isActive) {
                                snapshot.activeFeedback
                            } else {
                                localFeedback
                            }

                            VirtualDisplayFloatingWindowChrome(
                                snapshot = snapshot,
                                appDisplayName = appLabel.ifBlank { "小窗 #$currentDisplayId" },
                                currentPackageName = activePkg,
                                displayId = currentDisplayId,
                                isExpanded = isExpanded,
                                showAuraGlow = auraGlowEnabled && (borderAccentVisible || snapshot?.isActive == true),
                                blockedTouchHintVisible = blockedHintVisible,
                                autoDockRemainingSec = managedDisplay?.autoDockRemainingSec,
                                autoDestroyPending = managedDisplay?.autoDestroyPending == true,
                                standbyOutcomeSuccess = managedDisplay?.lastOutcomeSuccess,
                                standbyOutcomeSummary = managedDisplay?.lastOutcomeSummary,
                                onKeyboardFocusChanged = { focused -> launcherKeyboardFocused = focused },
                                onDragStart = { rx, ry -> startRawDrag(rx, ry) },
                                onDragMove = { rx, ry -> updateRawDrag(rx, ry) },
                                onDragEnd = { endRawDrag() },
                                onResizeStart = { rx, ry, fromLeft -> startRawResize(rx, ry, fromLeft) },
                                onResizeMove = { rx, ry -> updateRawResize(rx, ry) },
                                onResizeEnd = {
                                    val shouldDock = endRawResize()
                                    if (shouldDock) {
                                        isDocked = true
                                        userManuallyResized = false
                                        windowWidthFraction = sizePreset.widthFraction
                                        VirtualDisplayRegistry.dockDisplay(context, agentId)
                                        snapshot?.runId?.let { PhoneAutomationCoordinator.updatePreviewState(it, PreviewState.DOCKED) }
                                    }
                                },
                                onCollapseToDocked = {
                                    isDocked = true
                                    detachPreviewSurfaceOnly()
                                    VirtualDisplayRegistry.dockDisplay(context, agentId)
                                    snapshot?.runId?.let { PhoneAutomationCoordinator.updatePreviewState(it, PreviewState.DOCKED) }
                                },
                                onToggleExpand = {
                                    isExpanded = !isExpanded
                                    updateWindowSizeAndFocusLocked(needsKeyboardInput = needsIme)
                                },
                                onMoveToMainConfirmed = {
                                    VirtualDisplayRegistry.moveDisplayToMainAndDestroy(
                                        context,
                                        agentId,
                                        expectedHandle = managedDisplay?.sessionHandle,
                                    )
                                },
                                onStopTask = {
                                    val activeId = snapshot?.runId ?: boundRunId
                                    if (activeId != null) PhoneAutomationCoordinator.stop(activeId, StopReason.USER_STOPPED)
                                    else legacyOnExit?.invoke()
                                },
                                onStopAndClose = {
                                    VirtualDisplayRegistry.destroyDisplay(
                                        context,
                                        agentId,
                                        expectedHandle = managedDisplay?.sessionHandle,
                                    )
                                },
                                onCancelAutoFinish = {
                                    VirtualDisplayRegistry.cancelAutoFinish(agentId, managedDisplay?.sessionHandle)
                                },
                                onLaunchAppInThisWindow = { pkg, label, done ->
                                    VirtualDisplayRegistry.launchAppInVirtualDisplay(
                                        context = context,
                                        packageName = pkg,
                                        appLabel = label,
                                        targetAgentId = agentId,
                                    ) { _, _ ->
                                        runOnMainThread { done() }
                                    }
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
                                        val sessionClient = ShowerController.getSessionClient(agentId)
                                        if (sessionClient != null) {
                                            sessionClient.injectBackKey()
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
                                        currentPageKey = snapshot?.currentPageKey.orEmpty(),
                                        currentControlEpoch = snapshot?.controlEpoch ?: 0L,
                                        currentGeometryRevision = snapshot?.currentGeometryRevision ?: 1L,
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

    private fun scheduleVsyncLayoutUpdate() {
        if (layoutFramePending) return
        layoutFramePending = true
        Choreographer.getInstance().postFrameCallback(vsyncLayoutCallback)
    }

    private fun startRawDrag(rawX: Float, rawY: Float) {
        val params = layoutParams ?: return
        dragStartRawX = rawX
        dragStartRawY = rawY
        dragStartWinX = params.x
        dragStartWinY = params.y
    }

    private fun updateRawDrag(rawX: Float, rawY: Float) {
        val params = layoutParams ?: return
        val (screenW, screenH) = screenDimensions()
        val winW = params.width.takeIf { it > 0 } ?: (screenW * DEFAULT_WIDTH_FRACTION).roundToInt()
        val winH = params.height.takeIf { it > 0 } ?: (screenH * 0.45f).roundToInt()
        val minX = -(winW * 0.25f).roundToInt()
        val maxX = (screenW - winW * 0.75f).roundToInt().coerceAtLeast(0)
        val maxY = (screenH - winH * 0.35f).roundToInt().coerceAtLeast(0)
        val nextX = (dragStartWinX + (rawX - dragStartRawX).roundToInt()).coerceIn(minX, maxX)
        val nextY = (dragStartWinY + (rawY - dragStartRawY).roundToInt()).coerceIn(0, maxY)
        params.x = nextX
        params.y = nextY
        lastWindowX = nextX
        lastWindowY = nextY
        scheduleVsyncLayoutUpdate()
    }

    private fun endRawDrag() {
        val view = overlayView ?: return
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        lastWindowX = params.x
        lastWindowY = params.y
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun startRawResize(rawX: Float, rawY: Float, fromLeft: Boolean) {
        val params = layoutParams ?: return
        val (screenW, _) = screenDimensions()
        resizeActive = true
        resizeFromLeft = fromLeft
        resizeStartRawX = rawX
        resizeStartRawY = rawY
        resizeStartWinX = params.x
        resizeStartWinW = params.width.takeIf { it > 0 } ?: (screenW * windowWidthFraction).roundToInt()
        resizeRightEdge = resizeStartWinX + resizeStartWinW
        resizeAspect = currentAspectRatio()
        latestResizeFraction = (resizeStartWinW.toFloat() / screenW.coerceAtLeast(1).toFloat())
    }

    /**
     * 120fps 丝滑等比缩放：
     * 基于屏幕绝对坐标锚点 + 沿 (1, aspect) 对角线投影直接计算目标宽高与 X，
     * 拖动过程中绝不写 Compose State 触发重组，经 Choreographer 每帧同步一次至 WindowManager。
     */
    private fun updateRawResize(rawX: Float, rawY: Float) {
        if (!resizeActive) return
        val params = layoutParams ?: return
        val (screenW, screenH) = screenDimensions()
        if (screenW <= 0 || screenH <= 0) return

        val dx = if (resizeFromLeft) (resizeStartRawX - rawX) else (rawX - resizeStartRawX)
        val dy = rawY - resizeStartRawY
        val aspect = resizeAspect
        val projectedDeltaW = (dx + dy * aspect) / (1f + aspect * aspect)

        val chromeH = (28 * density).roundToInt()
        val minW = (screenW * 0.28f).roundToInt().coerceAtLeast((136 * density).roundToInt())
        val maxTotalH = (screenH * 0.84f).roundToInt()
        val maxWByHeight = ((maxTotalH - chromeH).coerceAtLeast(160) / aspect).roundToInt()
        val globalMaxW = minOf((screenW * MAX_WIDTH_FRACTION).roundToInt(), maxWByHeight)
        val edgeBoundedMaxW = if (resizeFromLeft) {
            minOf(globalMaxW, resizeRightEdge)
        } else {
            minOf(globalMaxW, screenW - resizeStartWinX)
        }.coerceAtLeast(minW)

        val nextW = (resizeStartWinW + projectedDeltaW).roundToInt().coerceIn(minW, edgeBoundedMaxW)
        val nextH = (nextW * aspect).roundToInt() + chromeH
        val nextX = if (resizeFromLeft) (resizeRightEdge - nextW).coerceAtLeast(0) else resizeStartWinX

        params.x = nextX
        params.width = nextW
        params.height = nextH
        lastWindowX = nextX
        latestResizeFraction = nextW.toFloat() / screenW.toFloat()
        scheduleVsyncLayoutUpdate()
    }

    private fun endRawResize(): Boolean {
        if (!resizeActive) return false
        resizeActive = false
        val view = overlayView
        val params = layoutParams
        val wm = windowManager
        if (view != null && params != null && wm != null) {
            runCatching { wm.updateViewLayout(view, params) }
        }
        if (latestResizeFraction < COLLAPSE_THRESHOLD_FRACTION) {
            return true
        }
        userManuallyResized = true
        windowWidthFraction = latestResizeFraction.coerceIn(MIN_WIDTH_FRACTION, MAX_WIDTH_FRACTION)
        isExpanded = windowWidthFraction >= 0.70f
        return false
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

    private fun updateWindowSizeAndFocusLocked(needsKeyboardInput: Boolean) {
        val view = overlayView ?: return
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        val (screenW, _) = screenDimensions()
        val (w, h) = computeWindowSize(docked = isDocked, expanded = isExpanded, supplementOpen = needsKeyboardInput)
        params.width = w
        params.height = h
        if (w > 0 && params.x + w > screenW) {
            params.x = (screenW - w - (10 * density).roundToInt()).coerceAtLeast(0)
            lastWindowX = params.x
        }
        params.flags = if (needsKeyboardInput) {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        view.invalidateOutline()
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
