package com.kiyori.runtime.tools.agent.session

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.services.FloatingChatService
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.repository.AccessibilityReadiness
import com.kiyori.data.repository.UIHierarchyManager
import com.kiyori.platform.accessibility.AccessibilityObservation
import com.kiyori.platform.util.ImageOutputFormat
import com.kiyori.platform.util.ImagePoolManager
import com.kiyori.platform.util.ImageRegistrationOptions
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.agent.PhoneAgentLaunchMode
import com.kiyori.runtime.tools.agent.PhoneAgentStepTitleFormatter
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.ToolImplementations
import com.kiyori.runtime.tools.agent.captureAndRegisterAgentScreenshot
import com.kiyori.runtime.tools.agent.collectPhoneAgentObservation
import com.kiyori.ui.common.displays.UIAutomationProgressOverlay
import com.kiyori.ui.common.displays.UIOperationOverlay
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 主屏执行会话（displayId == 0）：
 * - 实时探测内置无障碍在线连接状态（区分“已启用”与“已连接”），修复 B07；
 * - 使用 Choreographer 帧提交回调替代固定 100ms 盲等隐藏浮层；
 * - 严格校验 controlEpoch 与快照连续性，绝不隐式降级节点动作为坐标点击。
 */
class PrimaryAccessibilitySession(
    private val context: Context,
    override val runId: String,
    override val owner: OwnerIdentity,
    private val toolImplementations: ToolImplementations,
    private val arbiter: ControlArbiter,
    private val screenWidthInitial: Int,
    private val screenHeightInitial: Int,
    private val useShowerFallbackInput: Boolean = false,
) : PhoneExecutionSession {

    override val target: ScreenTarget = ScreenTarget.Primary

    private val aiToolManager: AIToolHandler by lazy { AIToolHandler.getInstance(context) }
    private val _capabilities = MutableStateFlow(probeCapabilities())
    override val capabilities: StateFlow<UiCapabilities> = _capabilities.asStateFlow()

    private val feedbackSeq = AtomicLong(0L)
    private val windowRevision = AtomicLong(1L)
    private val geometryRevision = AtomicLong(1L)
    @Volatile
    private var currentWidth: Int = screenWidthInitial.coerceAtLeast(1)
    @Volatile
    private var currentHeight: Int = screenHeightInitial.coerceAtLeast(1)
    @Volatile
    private var lastFrameWidth: Int = screenWidthInitial.coerceAtLeast(1)
    @Volatile
    private var lastFrameHeight: Int = screenHeightInitial.coerceAtLeast(1)
    @Volatile
    private var lastFrameContentDigest: String = ""
    @Volatile
    private var lastObservation: AccessibilityObservation? = null
    @Volatile
    private var lastBoundWindow: BoundWindow? = null
    @Volatile
    private var launchedTargetPackage: String? = null

    private fun probeCapabilities(): UiCapabilities {
        val readiness = UIHierarchyManager.inspectReadiness(context)
        val a11yConnected = readiness == AccessibilityReadiness.READY ||
            readiness == AccessibilityReadiness.SCREENSHOT_UNSUPPORTED
        val reasons = linkedMapOf<String, String>()
        if (!a11yConnected) {
            reasons["inspectTree"] = readiness.userMessage
        }
        if (readiness == AccessibilityReadiness.SCREENSHOT_UNSUPPORTED) {
            reasons["captureStill"] = readiness.userMessage
        }
        val canCaptureStill = readiness == AccessibilityReadiness.READY || useShowerFallbackInput
        return UiCapabilities(
            targetVerified = true,
            inspectTree = a11yConnected && !useShowerFallbackInput,
            nodeClick = a11yConnected && !useShowerFallbackInput,
            nodeSetText = a11yConnected && !useShowerFallbackInput,
            nodeScroll = a11yConnected && !useShowerFallbackInput,
            captureStill = canCaptureStill,
            touch = a11yConnected || useShowerFallbackInput,
            multiTouch = false,
            keys = a11yConnected || useShowerFallbackInput,
            localIme = true,
            moveTask = false,
            preview = false,
            interactivePreview = false,
            degradationReasons = reasons,
        )
    }

    fun refreshCapabilities(): UiCapabilities {
        val next = probeCapabilities()
        _capabilities.value = next
        return next
    }

    override suspend fun verifyOrLaunchTarget(
        targetApp: String?,
        launchMode: PhoneAgentLaunchMode,
        timeoutMs: Long,
    ): LaunchVerificationResult {
        refreshCapabilities()
        if (launchMode == PhoneAgentLaunchMode.CURRENT || targetApp.isNullOrBlank()) {
            val obs = if (_capabilities.value.inspectTree) toolImplementations.observeUi() else null
            val bw = BoundWindow(
                target = ScreenTarget.Primary,
                displayId = 0,
                windowId = obs?.windowId ?: 0,
                taskId = null,
                userId = null,
                packageName = obs?.packageName.orEmpty(),
                activityName = null,
                geometryRevision = 1L,
                windowRevision = windowRevision.get(),
                contentRevision = 1L,
            )
            lastObservation = obs
            lastBoundWindow = bw
            return LaunchVerificationResult(
                status = LaunchVerificationStatus.READY,
                boundWindow = bw,
                resumedExisting = true,
                message = "已绑定当前主屏页面",
            )
        }

        val result = aiToolManager.executeTool(
            AITool(
                "start_app",
                listOf(
                    ToolParameter("package_name", targetApp),
                    ToolParameter("launch_mode", launchMode.wireValue),
                ),
            ),
        )
        if (!result.success) {
            return LaunchVerificationResult(
                status = LaunchVerificationStatus.BLOCKED,
                reasonCode = "PRIMARY_LAUNCH_FAILED",
                message = result.error ?: "无法在主屏打开目标应用: $targetApp",
            )
        }
        launchedTargetPackage = targetApp
        val obs = if (_capabilities.value.inspectTree) {
            UIHierarchyManager.awaitPackage(context, targetApp, timeoutMs.coerceIn(1_500L, 6_000L))
            toolImplementations.observeUi()
        } else {
            delay(800L)
            null
        }
        val observedPkg = obs?.packageName.orEmpty()
        if (obs != null && observedPkg.isNotBlank() && observedPkg != targetApp) {
            return LaunchVerificationResult(
                status = LaunchVerificationStatus.WRONG_TARGET,
                reasonCode = "PRIMARY_WRONG_TARGET",
                message = "主屏当前前台为 $observedPkg，未观察到目标应用 $targetApp。",
            )
        }
        val bw = BoundWindow(
            target = ScreenTarget.Primary,
            displayId = 0,
            windowId = obs?.windowId ?: 0,
            taskId = null,
            userId = null,
            packageName = observedPkg.ifBlank { targetApp },
            activityName = null,
            geometryRevision = 1L,
            windowRevision = windowRevision.incrementAndGet(),
            contentRevision = 1L,
        )
        lastObservation = obs
        lastBoundWindow = bw
        return LaunchVerificationResult(
            status = LaunchVerificationStatus.READY,
            boundWindow = bw,
            resumedExisting = launchMode == PhoneAgentLaunchMode.RESUME,
            message = result.result.toString().ifBlank { "已在主屏打开目标应用 $targetApp" },
        )
    }

    override suspend fun observe(request: ObservationRequest): ObservationBundle {
        val caps = refreshCapabilities()
        val floatingService = FloatingChatService.getInstance()
        val progressOverlay = UIAutomationProgressOverlay.getInstance(context)

        var evidenceImage: String? = null
        var evidenceDims: Pair<Int, Int>? = null
        var evidenceNodes: AccessibilityObservation? = null
        var diagnostic = ""

        try {
            if (request.includeScreenshot) {
                floatingService?.setFloatingWindowVisible(false)
                floatingService?.setStatusIndicatorVisible(false)
                progressOverlay.setOverlayVisible(false)
                UIOperationOverlay.getInstance(context).hideImmediately()
                awaitOverlayDrawCommit(maxWaitMs = 120L)
            }

            val requiresNodes = request.includeTree && caps.inspectTree
            val collected = collectPhoneAgentObservation(toolImplementations, requiresNodes, request.includeScreenshot) {
                if (useShowerFallbackInput) {
                    capturePrimaryViaShower()
                } else {
                    captureAndRegisterAgentScreenshot(
                        capture = { toolImplementations.captureScreenshotBitmap(AITool("capture_screenshot", emptyList())) },
                        register = ::registerCompressedBitmap,
                    )
                }
            }
            evidenceImage = collected.image
            evidenceDims = collected.dimensions
            evidenceNodes = collected.nodes
            diagnostic = collected.diagnostic
        } finally {
            if (request.includeScreenshot) {
                floatingService?.setStatusIndicatorVisible(true)
                progressOverlay.setOverlayVisible(true)
            }
        }

        if (evidenceDims != null && evidenceDims.first > 0 && evidenceDims.second > 0) {
            if (evidenceDims.first != currentWidth || evidenceDims.second != currentHeight) {
                geometryRevision.incrementAndGet()
            }
            currentWidth = evidenceDims.first
            currentHeight = evidenceDims.second
        }
        lastObservation = evidenceNodes

        val capturedAt = SystemClock.uptimeMillis()
        val pkg = evidenceNodes?.packageName.orEmpty().ifBlank { launchedTargetPackage.orEmpty() }
        val currentGeomRev = geometryRevision.get()
        val bw = BoundWindow(
            target = ScreenTarget.Primary,
            displayId = 0,
            windowId = evidenceNodes?.windowId ?: 0,
            taskId = null,
            userId = null,
            packageName = pkg,
            activityName = null,
            geometryRevision = currentGeomRev,
            windowRevision = windowRevision.get(),
            contentRevision = capturedAt,
        )
        lastBoundWindow = bw

        return ObservationBundle(
            snapshotId = evidenceNodes?.token ?: "primary_$capturedAt",
            target = ScreenTarget.Primary,
            boundWindow = bw,
            coordinateSpace = FrameCoordinateSpace(
                displayWidth = currentWidth,
                displayHeight = currentHeight,
                frameWidth = lastFrameWidth.coerceAtLeast(1),
                frameHeight = lastFrameHeight.coerceAtLeast(1),
                geometryRevision = currentGeomRev,
            ),
            imageLink = evidenceImage,
            accessibilityObservation = evidenceNodes,
            nodeSummary = evidenceNodes?.agentSummary,
            truncatedNodeCount = evidenceNodes?.truncatedNodeCount ?: 0,
            evidenceQuality = if (evidenceNodes == null) "VISUAL_ONLY" else "LIVE",
            capturedAtUptimeMs = capturedAt,
            diagnostic = diagnostic,
            frameContentDigest = if (evidenceImage == null) "" else lastFrameContentDigest,
        )
    }

    override suspend fun perform(ticket: ActionTicket, action: TypedUiAction): ActionReceipt {
        if (!arbiter.isEpochCurrent(ticket.controlEpoch)) {
            return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REVOKED,
                reasonCode = "CONTROL_EPOCH_STALE",
                humanMessage = "控制权已变更（暂停或接管），旧提案已作废。",
                refreshRequired = true,
            )
        }
        if (ticket.deadlineUptimeMs > 0L && SystemClock.uptimeMillis() > ticket.deadlineUptimeMs) {
            return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REJECTED_BEFORE_SEND,
                reasonCode = "DEADLINE_EXCEEDED",
                humanMessage = "动作票据已过期，未执行。",
                refreshRequired = true,
            )
        }

        val dispatchedAt = SystemClock.uptimeMillis()
        return when (action) {
            is TypedUiAction.Wait -> {
                delay(action.durationMs.coerceIn(0L, 10_000L))
                ActionReceipt(ticket.requestId, ReceiptStatus.ACCEPTED, dispatchedAt, humanMessage = "已完成等待。")
            }
            is TypedUiAction.TakeOver -> ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REJECTED_BEFORE_SEND,
                dispatchedAtUptimeMs = dispatchedAt,
                reasonCode = "TAKE_OVER_REQUESTED",
                humanMessage = action.reason.ifBlank { "需要人工接管操作。" },
                shouldFinish = true,
            )
            is TypedUiAction.Launch -> {
                val mode = runCatching { PhoneAgentLaunchMode.parse(action.launchMode, true) }
                    .getOrDefault(PhoneAgentLaunchMode.RESUME)
                val res = verifyOrLaunchTarget(action.app, mode)
                ActionReceipt(
                    requestId = ticket.requestId,
                    status = if (res.isReady) ReceiptStatus.EFFECT_OBSERVED else ReceiptStatus.REJECTED_BY_SYSTEM,
                    dispatchedAtUptimeMs = dispatchedAt,
                    reasonCode = res.reasonCode,
                    humanMessage = res.message,
                )
            }
            is TypedUiAction.ClickNode,
            is TypedUiAction.LongClickNode,
            is TypedUiAction.SetNodeText,
            is TypedUiAction.ScrollNode,
            -> performPrimaryNodeAction(ticket, action, dispatchedAt)

            is TypedUiAction.Tap,
            is TypedUiAction.LongPress,
            is TypedUiAction.Swipe,
            is TypedUiAction.Type,
            TypedUiAction.Back,
            TypedUiAction.Home,
            -> performPrimaryRawAction(ticket, action, dispatchedAt)
        }
    }

    private suspend fun performPrimaryNodeAction(
        ticket: ActionTicket,
        action: TypedUiAction,
        dispatchedAt: Long,
    ): ActionReceipt {
        val current = lastObservation ?: return ActionReceipt(
            requestId = ticket.requestId,
            status = ReceiptStatus.REJECTED_BEFORE_SEND,
            reasonCode = "NO_OBSERVATION",
            humanMessage = "节点动作需要有效的当前无障碍观察。",
            refreshRequired = true,
        )
        val (nodeId, a11yAction, text) = when (action) {
            is TypedUiAction.ClickNode -> Triple(action.nodeId, AccessibilityNodeInfo.ACTION_CLICK, null)
            is TypedUiAction.LongClickNode -> Triple(action.nodeId, AccessibilityNodeInfo.ACTION_LONG_CLICK, null)
            is TypedUiAction.SetNodeText -> Triple(action.nodeId, AccessibilityNodeInfo.ACTION_SET_TEXT, action.text)
            is TypedUiAction.ScrollNode -> Triple(
                action.nodeId,
                if (action.forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
                null,
            )
            else -> return ActionReceipt(ticket.requestId, ReceiptStatus.REJECTED_BEFORE_SEND, reasonCode = "UNSUPPORTED", humanMessage = "不支持的节点动作")
        }
        if (!nodeId.startsWith("${current.token}/")) {
            return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REJECTED_BEFORE_SEND,
                reasonCode = "SNAPSHOT_STALE",
                humanMessage = "节点引用不属于当前快照，已拒绝。",
                refreshRequired = true,
            )
        }
        val ok = withOverlaysHiddenForAction {
            toolImplementations.nodeAction(nodeId, a11yAction, text)
        }
        var geometry: ActionFeedbackGeometry? = null
        if (ok) {
            val rect = PhoneAgentStepTitleFormatter.extractNodeMeta(current.agentSummary, nodeId)?.bounds
            if (rect != null && !rect.isEmpty) {
                geometry = ActionFeedbackGeometry(
                    id = feedbackSeq.incrementAndGet(),
                    isSwipe = false,
                    isLongPress = action is TypedUiAction.LongClickNode,
                    x1 = rect.centerX(),
                    y1 = rect.centerY(),
                    displayWidth = currentWidth,
                    displayHeight = currentHeight,
                )
                if (action is TypedUiAction.ClickNode || action is TypedUiAction.LongClickNode) {
                    val overlay = UIOperationOverlay.getInstance(context)
                    if (action is TypedUiAction.LongClickNode) overlay.showLongPress(rect.centerX(), rect.centerY())
                    else overlay.showTap(rect.centerX(), rect.centerY())
                }
            }
            toolImplementations.awaitUiStable()
        }
        return if (ok) {
            ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.ACCEPTED,
                dispatchedAtUptimeMs = dispatchedAt,
                humanMessage = "主屏节点动作已受理。",
                feedbackGeometry = geometry,
            )
        } else {
            val stillCurrent = toolImplementations.isUiObservationWindowCurrent(current.token)
            val rect = if (action is TypedUiAction.ClickNode || action is TypedUiAction.LongClickNode) {
                PhoneAgentStepTitleFormatter.extractNodeMeta(current.agentSummary, nodeId)?.bounds
                    ?.takeIf { !it.isEmpty }
            } else null
            ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REJECTED_BY_SYSTEM,
                dispatchedAtUptimeMs = dispatchedAt,
                reasonCode = if (stillCurrent) "NODE_REJECTED" else "SNAPSHOT_STALE",
                humanMessage = if (stillCurrent) {
                    "目标控件拒绝了语义点击，未自动重试，请结合最新画面考虑改用坐标 Tap 或选择其他控件。"
                } else {
                    "页面快照已过期，节点动作未执行，请重新观察当前页面。"
                },
                refreshRequired = !stillCurrent,
                emittedX = rect?.centerX(),
                emittedY = rect?.centerY(),
            )
        }
    }

    private suspend fun performPrimaryRawAction(
        ticket: ActionTicket,
        action: TypedUiAction,
        dispatchedAt: Long,
    ): ActionReceipt {
        val currentObs = lastObservation
        // 使用窗口级连续性而非内容级快照校验：动态应用（如外卖/视频/计时器）的局部内容刷新
        // 会持续触发 TYPE_WINDOW_CONTENT_CHANGED，但只要同一窗口未切换、未滚动、无弹窗/输入法变更，
        // 坐标手势与全局导航仍处于有效页面上下文。
        if (currentObs != null && !toolImplementations.isUiObservationWindowCurrent(currentObs.token)) {
            return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REJECTED_BEFORE_SEND,
                reasonCode = "SCREEN_CHANGED",
                humanMessage = "窗口在规划期间已切换或滚动，已拒绝旧坐标输入。",
                refreshRequired = true,
            )
        }

        val snapParam = currentObs?.let { listOf(ToolParameter("snapshot", it.token)) } ?: emptyList()
        val feedbackPageKey = ticket.feedbackPageKey ?: ticket.sourcePageKey.orEmpty()
        var feedback: ActionFeedbackGeometry? = null

        val result = withOverlaysHiddenForAction {
            when (action) {
                is TypedUiAction.Tap -> {
                    feedback = ActionFeedbackGeometry(
                        id = feedbackSeq.incrementAndGet(),
                        isSwipe = false,
                        isLongPress = false,
                        x1 = action.x,
                        y1 = action.y,
                        x2 = action.x,
                        y2 = action.y,
                        displayWidth = currentWidth,
                        displayHeight = currentHeight,
                        runId = ticket.runId,
                        requestId = ticket.requestId,
                        controlEpoch = ticket.controlEpoch,
                        sourcePageKey = feedbackPageKey,
                        geometryRevision = ticket.geometryRevision,
                        createdAtUptimeMs = dispatchedAt,
                    )
                    if (useShowerFallbackInput) {
                        ShowerController.tap("default", action.x, action.y) to "Shower TAP"
                    } else {
                        val r = toolImplementations.tap(AITool("tap", listOf(ToolParameter("x", action.x.toString()), ToolParameter("y", action.y.toString())) + snapParam))
                        r.success to (r.error ?: "Tap")
                    }
                }
                is TypedUiAction.LongPress -> {
                    feedback = ActionFeedbackGeometry(
                        id = feedbackSeq.incrementAndGet(),
                        isSwipe = false,
                        isLongPress = true,
                        x1 = action.x,
                        y1 = action.y,
                        x2 = action.x,
                        y2 = action.y,
                        displayWidth = currentWidth,
                        displayHeight = currentHeight,
                        runId = ticket.runId,
                        requestId = ticket.requestId,
                        controlEpoch = ticket.controlEpoch,
                        sourcePageKey = feedbackPageKey,
                        geometryRevision = ticket.geometryRevision,
                        createdAtUptimeMs = dispatchedAt,
                    )
                    if (useShowerFallbackInput) {
                        ShowerController.swipe("default", action.x, action.y, action.x, action.y, action.durationMs) to "Shower LongPress"
                    } else {
                        val r = toolImplementations.longPress(AITool("long_press", listOf(ToolParameter("x", action.x.toString()), ToolParameter("y", action.y.toString())) + snapParam))
                        r.success to (r.error ?: "Long Press")
                    }
                }
                is TypedUiAction.Swipe -> {
                    feedback = ActionFeedbackGeometry(
                        id = feedbackSeq.incrementAndGet(),
                        isSwipe = true,
                        isLongPress = false,
                        x1 = action.startX,
                        y1 = action.startY,
                        x2 = action.endX,
                        y2 = action.endY,
                        displayWidth = currentWidth,
                        displayHeight = currentHeight,
                        runId = ticket.runId,
                        requestId = ticket.requestId,
                        controlEpoch = ticket.controlEpoch,
                        sourcePageKey = feedbackPageKey,
                        geometryRevision = ticket.geometryRevision,
                        createdAtUptimeMs = dispatchedAt,
                    )
                    if (useShowerFallbackInput) {
                        ShowerController.swipe("default", action.startX, action.startY, action.endX, action.endY, action.durationMs) to "Shower Swipe"
                    } else {
                        val r = toolImplementations.swipe(
                            AITool(
                                "swipe",
                                listOf(
                                    ToolParameter("start_x", action.startX.toString()),
                                    ToolParameter("start_y", action.startY.toString()),
                                    ToolParameter("end_x", action.endX.toString()),
                                    ToolParameter("end_y", action.endY.toString()),
                                ) + snapParam,
                            ),
                        )
                        r.success to (r.error ?: "Swipe")
                    }
                }
                is TypedUiAction.Type -> {
                    val r = toolImplementations.setInputText(AITool("set_input_text", listOf(ToolParameter("text", action.text)) + snapParam))
                    r.success to (r.error ?: "Type")
                }
                TypedUiAction.Back -> {
                    if (useShowerFallbackInput) {
                        ShowerController.key("default", KeyEvent.KEYCODE_BACK) to "Shower Back"
                    } else {
                        val r = toolImplementations.pressKey(AITool("press_key", listOf(ToolParameter("key_code", "KEYCODE_BACK")) + snapParam))
                        r.success to (r.error ?: "Back")
                    }
                }
                TypedUiAction.Home -> {
                    if (useShowerFallbackInput) {
                        ShowerController.key("default", KeyEvent.KEYCODE_HOME) to "Shower Home"
                    } else {
                        val r = toolImplementations.pressKey(AITool("press_key", listOf(ToolParameter("key_code", "KEYCODE_HOME")) + snapParam))
                        r.success to (r.error ?: "Home")
                    }
                }
                else -> false to "Unsupported action"
            }
        }

        if (result.first) {
            // 仅在无语义树视觉模式下短等转场；启用语义树时由下一轮观察统一执行一次稳定收敛，消除双重 awaitUiStable 等待
            if (!_capabilities.value.inspectTree) delay(280L)
            return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.ACCEPTED,
                dispatchedAtUptimeMs = dispatchedAt,
                humanMessage = "主屏动作已受理。",
                feedbackGeometry = feedback,
            )
        }
        return ActionReceipt(
            requestId = ticket.requestId,
            status = ReceiptStatus.REJECTED_BY_SYSTEM,
            dispatchedAtUptimeMs = dispatchedAt,
            reasonCode = "ACTION_REJECTED",
            humanMessage = result.second.ifBlank { "主屏动作未成功执行。" },
        )
    }

    override suspend fun isWindowContinuous(boundWindow: BoundWindow?): Boolean {
        val currentObs = lastObservation
        if (currentObs != null) {
            return toolImplementations.isUiObservationWindowCurrent(currentObs.token)
        }
        val expected = boundWindow ?: lastBoundWindow ?: return false
        return expected.displayId == 0 && expected.target == ScreenTarget.Primary
    }

    override suspend fun revoke(controlEpoch: Long, reason: StopReason): DrainResult {
        lastObservation = null
        return DrainResult(revokedEpoch = controlEpoch, hadInFlightAction = false, pointersCancelled = false)
    }

    override suspend fun moveTaskToMain(boundWindow: BoundWindow?): MoveTaskResult =
        MoveTaskResult(false, "ALREADY_ON_MAIN", "当前任务已在主屏执行。")

    override suspend fun release(policy: ClosePolicy): ReleaseResult =
        ReleaseResult(CleanupState.NOT_NEEDED, "主屏会话已结束。")

    private suspend fun <T> withOverlaysHiddenForAction(block: suspend () -> T): T {
        val floatingService = FloatingChatService.getInstance()
        val progressOverlay = UIAutomationProgressOverlay.getInstance(context)
        return try {
            floatingService?.setStatusIndicatorVisible(false)
            progressOverlay.setOverlayVisible(false)
            awaitOverlayDrawCommit(maxWaitMs = 90L)
            block()
        } finally {
            floatingService?.setStatusIndicatorVisible(true)
            progressOverlay.setOverlayVisible(true)
        }
    }

    /**
     * 使用 Choreographer 两次帧同步替代固定盲等，确保浮层已从 SurfaceFlinger 提交隐藏且等待有界。
     */
    private suspend fun awaitOverlayDrawCommit(maxWaitMs: Long) {
        withTimeoutOrNull(maxWaitMs.coerceIn(32L, 120L)) {
            withContext(Dispatchers.Main.immediate) {
                repeat(2) {
                    suspendCancellableCoroutine<Unit> { cont ->
                        val cb = Choreographer.FrameCallback {
                            if (cont.isActive) cont.resume(Unit)
                        }
                        Choreographer.getInstance().postFrameCallback(cb)
                        cont.invokeOnCancellation {
                            runCatching { Choreographer.getInstance().removeFrameCallback(cb) }
                        }
                    }
                }
            }
        }
    }

    private suspend fun capturePrimaryViaShower(): Pair<String?, Pair<Int, Int>?> = withContext(Dispatchers.IO) {
        val bytes = try {
            ShowerController.requestScreenshot("default")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return@withContext null to null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null to null
        try {
            registerCompressedBitmap(bmp)
        } finally {
            bmp.recycle()
        }
    }

    private fun registerCompressedBitmap(bitmap: Bitmap): Pair<String?, Pair<Int, Int>?> {
        return try {
            val prefs = DisplayPreferencesManager.getInstance(context)
            val format = prefs.getScreenshotFormat().uppercase(Locale.US)
            val scalePercent = prefs.getScreenshotScalePercent().coerceIn(1, 100)
            val options = ImageRegistrationOptions(
                scalePercent = scalePercent,
                outputFormat = if (format == "JPG" || format == "JPEG") ImageOutputFormat.JPEG else ImageOutputFormat.PNG,
                jpegQuality = prefs.getScreenshotQuality().coerceIn(1, 100),
                normalizeExif = true,
                maxLongEdge = 0,
            )
            lastFrameContentDigest = VisualFrameDigest.computeFromBitmap(bitmap)
            val id = ImagePoolManager.addImageFromBitmap(
                bitmap = bitmap,
                mimeType = if (bitmap.hasAlpha()) "image/png" else "image/jpeg",
                options = options,
            )
            if (id == "error") {
                null to null
            } else {
                lastFrameWidth = ((bitmap.width * scalePercent) / 100).coerceAtLeast(1)
                lastFrameHeight = ((bitmap.height * scalePercent) / 100).coerceAtLeast(1)
                "<link type=\"image\" id=\"$id\"></link>" to (bitmap.width to bitmap.height)
            }
        } catch (_: Exception) {
            null to null
        }
    }
}
