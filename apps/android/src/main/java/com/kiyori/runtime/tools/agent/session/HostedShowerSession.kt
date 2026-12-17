package com.kiyori.runtime.tools.agent.session

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import android.view.KeyEvent
import com.ai.assistance.shower.IShowerSessionV2
import com.ai.assistance.showerclient.ShowerSessionV2Client
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.platform.util.ImageOutputFormat
import com.kiyori.platform.util.ImagePoolManager
import com.kiyori.platform.util.ImageRegistrationOptions
import com.kiyori.runtime.tools.agent.BackgroundAppTaskManager
import com.kiyori.runtime.tools.agent.PhoneAgentLaunchMode
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.ShowerServerManager
import com.kiyori.runtime.tools.agent.computeFreeformVirtualDisplaySpec
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 托管虚拟屏执行会话（displayId > 0）：
 * - 优先协商 Shower V2（逐屏语义树 + 零抖动静态截屏 + 无剪贴板 SetNodeText + 独立快速 revoke + 按需 H.264 / M5 原生镜像）；
 * - 若连接旧版服务端，明确降级为 V1 兼容通道并准确下调能力位；
 * - **绝对零主屏回退红线**：虚拟屏断连、displayId <= 0 或服务死亡时，所有截图、观察和动作均立即返回 SESSION_LOST，
 *   绝不调用任何主屏工具或向 displayId=0 发送输入（彻底根治 B02 / B03 / B08 / B09 / B11）。
 */
class HostedShowerSession private constructor(
    private val context: Context,
    override val runId: String,
    override val owner: OwnerIdentity,
    private val arbiter: ControlArbiter,
    val v2Client: ShowerSessionV2Client?,
    private val legacyAgentId: String,
    override val target: ScreenTarget.Hosted,
    private var displayWidth: Int,
    private var displayHeight: Int,
    initialCaps: UiCapabilities,
) : PhoneExecutionSession {

    companion object {
        data class OpenOutcome(
            val session: HostedShowerSession? = null,
            val reasonCode: String? = null,
            val message: String = "",
        )

        private fun buildV2Capabilities(mask: Long, localImeConfigured: Boolean): UiCapabilities {
            val hasTree = (mask and IShowerSessionV2.CAP_SEMANTIC_TREE) != 0L
            val hasNodeActions = (mask and IShowerSessionV2.CAP_NODE_ACTIONS) != 0L
            val hasNodeSetText = (mask and IShowerSessionV2.CAP_NODE_SET_TEXT) != 0L
            return UiCapabilities(
                targetVerified = (mask and IShowerSessionV2.CAP_TARGET_VERIFIED) != 0L,
                inspectTree = hasTree,
                nodeClick = hasNodeActions,
                nodeSetText = hasNodeSetText,
                nodeScroll = hasNodeActions,
                captureStill = true,
                touch = true,
                multiTouch = (mask and IShowerSessionV2.CAP_MULTI_TOUCH) != 0L,
                keys = true,
                localIme = localImeConfigured,
                moveTask = (mask and IShowerSessionV2.CAP_MOVE_TASK_VERIFIED) != 0L,
                preview = true,
                interactivePreview = true,
                degradationReasons = buildMap {
                    if (!hasTree) put("inspectTree", "当前设备或系统版本未启用虚拟屏语义树，使用视觉定位模式")
                },
            )
        }

        suspend fun open(
            context: Context,
            runId: String,
            owner: OwnerIdentity,
            arbiter: ControlArbiter,
            agentId: String,
        ): OpenOutcome = withContext(Dispatchers.IO) {
            VirtualDisplayRegistry.bindAppContext(context)
            val normalizedAgentId = VirtualDisplayRegistry.normalizeAgentId(agentId)

            // 0. 优先复用同 agentId 已存活的 Shower V2 虚拟屏（支持连续多轮/续跑，彻底根治 NO_CURRENT_WINDOW 与 displayId 泄漏）
            val existingV2 = ShowerController.getV2Client(normalizedAgentId)
            if (existingV2 != null && existingV2.isAlive()) {
                val existingDisplayId = existingV2.displayId ?: -1
                val existingHandle = existingV2.sessionHandle.orEmpty()
                val existingSize = existingV2.displaySize
                if (existingDisplayId > 0 && existingHandle.isNotBlank() && existingSize != null) {
                    val caps = buildV2Capabilities(existingV2.capabilitiesBitmask, existingV2.localImeConfigured)
                    val existingRecord = VirtualDisplayRegistry.find(normalizedAgentId)
                    VirtualDisplayRegistry.registerOrUpdate(
                        ManagedVirtualDisplay(
                            agentId = normalizedAgentId,
                            displayId = existingDisplayId,
                            sessionHandle = existingHandle,
                            serverEpoch = existingV2.serverEpoch,
                            width = existingSize.first,
                            height = existingSize.second,
                            supportsSemanticTree = caps.inspectTree,
                            packageName = existingRecord?.packageName,
                            appLabel = existingRecord?.appLabel,
                            activeRunId = runId,
                            isFocusedFloating = true,
                            isDocked = false,
                        ),
                    )
                    return@withContext OpenOutcome(
                        session = HostedShowerSession(
                            context = context.applicationContext,
                            runId = runId,
                            owner = owner.copy(ownerKey = existingV2.boundOwnerKey.ifBlank { owner.ownerKey }),
                            arbiter = arbiter,
                            v2Client = existingV2,
                            legacyAgentId = normalizedAgentId,
                            target = ScreenTarget.Hosted(
                                sessionHandle = existingHandle,
                                serverEpoch = existingV2.serverEpoch,
                                displayId = existingDisplayId,
                            ),
                            displayWidth = existingSize.first,
                            displayHeight = existingSize.second,
                            initialCaps = caps,
                        ),
                        message = "已复用小窗虚拟屏 (#$existingDisplayId)",
                    )
                }
            }

            // 创建新虚拟屏前执行全局并发上限检查（<= 3；满额时自动驱逐最久闲置屏）
            val slotAvailable = VirtualDisplayRegistry.ensureSlotAvailable(normalizedAgentId) { victim ->
                val victimV2 = ShowerController.removeV2Client(victim.agentId)
                if (victimV2 != null) {
                    runCatching { victimV2.releaseDisplay("RELEASE_DISPLAY") }
                }
                runCatching { ShowerController.shutdown(victim.agentId) }
                runCatching { com.kiyori.ui.common.displays.VirtualDisplayOverlay.hide(victim.agentId, cancelAutomation = false) }
            }
            if (!slotAvailable) {
                return@withContext OpenOutcome(
                    reasonCode = "VIRTUAL_DISPLAY_LIMIT_REACHED",
                    message = "同时运行的虚拟屏已达上限（${VirtualDisplayRegistry.MAX_VIRTUAL_DISPLAYS} 个），请先在顶栏小窗管理器停止或关闭其中一个。",
                )
            }

            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
            val (physW, physH) = if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val b = wm.maximumWindowMetrics.bounds
                b.width() to b.height()
            } else {
                val m = context.resources.displayMetrics
                m.widthPixels to m.heightPixels
            }
            val spec = computeFreeformVirtualDisplaySpec(
                physicalWidth = physW,
                physicalHeight = physH,
                physicalDpi = context.resources.displayMetrics.densityDpi,
            )
            val bitrateKbps = runCatching {
                DisplayPreferencesManager.getInstance(context).getVirtualDisplayBitrateKbps()
            }.getOrDefault(3000)

            // 1. 优先协商并创建 Shower V2 会话（含常驻零拷贝 GPU 消费 + 逐屏语义引擎）
            val v2 = ShowerSessionV2Client()
            val v2Display = v2.openDisplay(
                context = context,
                width = spec.width,
                height = spec.height,
                dpi = spec.dpi,
                bitrateKbps = bitrateKbps,
                ownerKey = owner.ownerKey,
            )
            if (v2Display != null && v2Display.ok && v2Display.displayId > 0) {
                ShowerController.registerV2Client(normalizedAgentId, v2)
                val caps = buildV2Capabilities(v2Display.capabilitiesBitmask, v2Display.localImeConfigured)
                VirtualDisplayRegistry.registerOrUpdate(
                    ManagedVirtualDisplay(
                        agentId = normalizedAgentId,
                        displayId = v2Display.displayId,
                        sessionHandle = v2Display.sessionHandle,
                        serverEpoch = v2Display.serverEpoch,
                        width = v2Display.width,
                        height = v2Display.height,
                        supportsSemanticTree = caps.inspectTree,
                        activeRunId = runId,
                        isFocusedFloating = true,
                        isDocked = false,
                    ),
                )
                return@withContext OpenOutcome(
                    session = HostedShowerSession(
                        context = context.applicationContext,
                        runId = runId,
                        owner = owner,
                        arbiter = arbiter,
                        v2Client = v2,
                        legacyAgentId = normalizedAgentId,
                        target = ScreenTarget.Hosted(
                            sessionHandle = v2Display.sessionHandle,
                            serverEpoch = v2Display.serverEpoch,
                            displayId = v2Display.displayId,
                        ),
                        displayWidth = v2Display.width,
                        displayHeight = v2Display.height,
                        initialCaps = caps,
                    ),
                    message = "小窗虚拟屏已就绪 (#${v2Display.displayId})",
                )
            }

            // 2. 兼容降级：仅当连接旧版 V1 Shower 服务时启用 V1 视觉会话（绝不静默切回主屏）
            val serverStarted = runCatching { ShowerServerManager.ensureServerStarted(context) }.getOrDefault(false)
            if (!serverStarted) {
                return@withContext OpenOutcome(
                    reasonCode = "SHOWER_START_FAILED",
                    message = "无法启动虚拟屏服务，请确认 Shizuku 或 Root 已连接授权（未向主屏发送任何操作）。",
                )
            }
            val okLegacy = runCatching {
                ShowerController.ensureDisplay(agentId, context, spec.width, spec.height, spec.dpi, bitrateKbps)
            }.getOrDefault(false)
            val legacyDisplayId = runCatching { ShowerController.getDisplayId(agentId) }.getOrNull()
            if (!okLegacy || legacyDisplayId == null || legacyDisplayId <= 0) {
                return@withContext OpenOutcome(
                    reasonCode = "VIRTUAL_DISPLAY_CREATE_FAILED",
                    message = "无法创建独立虚拟屏，操作已终止且未影响主屏。",
                )
            }
            val legacyCaps = UiCapabilities(
                targetVerified = false,
                inspectTree = false,
                nodeClick = false,
                nodeSetText = false,
                nodeScroll = false,
                captureStill = true,
                touch = true,
                multiTouch = false,
                keys = true,
                localIme = true,
                moveTask = true,
                preview = true,
                interactivePreview = true,
                degradationReasons = mapOf(
                    "protocol" to "兼容视觉通道模式（仅视觉坐标定位）",
                ),
            )
            OpenOutcome(
                session = HostedShowerSession(
                    context = context.applicationContext,
                    runId = runId,
                    owner = owner,
                    arbiter = arbiter,
                    v2Client = null,
                    legacyAgentId = agentId,
                    target = ScreenTarget.Hosted(
                        sessionHandle = "legacy_$agentId",
                        serverEpoch = 0L,
                        displayId = legacyDisplayId,
                    ),
                    displayWidth = spec.width,
                    displayHeight = spec.height,
                    initialCaps = legacyCaps,
                ),
                message = "兼容小窗虚拟屏已就绪 (#$legacyDisplayId)",
            )
        }
    }

    private val _capabilities = MutableStateFlow(initialCaps)
    override val capabilities: StateFlow<UiCapabilities> = _capabilities.asStateFlow()

    private val feedbackSeq = AtomicLong(0L)
    @Volatile
    private var lastBoundWindow: BoundWindow? = null
    @Volatile
    private var lastGeometryRevision: Long = 1L
    @Volatile
    private var released: Boolean = false

    val isV2Session: Boolean get() = v2Client != null

    fun isSessionAlive(): Boolean {
        if (released) return false
        return if (v2Client != null) {
            v2Client.isAlive()
        } else {
            val id = runCatching { ShowerController.getDisplayId(legacyAgentId) }.getOrNull()
            id != null && id == target.displayId && id > 0
        }
    }

    override suspend fun verifyOrLaunchTarget(
        targetApp: String?,
        launchMode: PhoneAgentLaunchMode,
        timeoutMs: Long,
    ): LaunchVerificationResult {
        if (!isSessionAlive()) {
            return LaunchVerificationResult(
                status = LaunchVerificationStatus.ERROR,
                reasonCode = "SESSION_LOST",
                message = "虚拟屏连接已断开，已停止启动（未触碰主屏）。",
            )
        }
        if (targetApp.isNullOrBlank()) {
            if (launchMode == PhoneAgentLaunchMode.CURRENT) {
                val windows = v2Client?.listOwnedWindows()
                if (windows != null && windows.length() > 0) {
                    val top = windows.optJSONObject(0)
                    val bw = BoundWindow(
                        target = target,
                        displayId = target.displayId,
                        windowId = top?.optInt("windowId", 0) ?: 0,
                        taskId = null,
                        userId = null,
                        packageName = top?.optString("packageName").orEmpty(),
                        activityName = null,
                        geometryRevision = lastGeometryRevision,
                        windowRevision = 1L,
                        contentRevision = SystemClock.uptimeMillis(),
                    )
                    lastBoundWindow = bw
                    return LaunchVerificationResult(LaunchVerificationStatus.READY, bw, resumedExisting = true, message = "已绑定当前虚拟屏窗口")
                }
            }
            return LaunchVerificationResult(
                status = LaunchVerificationStatus.WRONG_TARGET,
                reasonCode = "NO_CURRENT_WINDOW",
                message = "当前虚拟屏为空白窗口，请指定要打开的应用。",
            )
        }

        // resume 模式优先检查是否已有后台任务可精确迁移至该虚拟屏
        var movedExistingTaskId: Int? = null
        if (launchMode == PhoneAgentLaunchMode.RESUME) {
            val existing = BackgroundAppTaskManager.findRunningTask(context, targetApp)
            val tid = existing?.taskId
            if (tid != null && tid > 0) {
                if (existing.displayId == target.displayId) {
                    movedExistingTaskId = tid
                } else {
                    val moved = BackgroundAppTaskManager.moveExistingTaskToDisplay(tid, target.displayId)
                    if (moved) {
                        movedExistingTaskId = tid
                    }
                }
            }
        }

        if (v2Client != null) {
            val effectiveMode = if (movedExistingTaskId != null) "current" else launchMode.wireValue
            val res = v2Client.launchAppVerified(targetApp, effectiveMode, timeoutMs)
            if (res == null) {
                return LaunchVerificationResult(
                    status = LaunchVerificationStatus.ERROR,
                    reasonCode = "SESSION_LOST",
                    message = "虚拟屏启动核验通信中断，未向主屏发送操作。",
                )
            }
            val status = when (res.optString("status")) {
                "READY" -> LaunchVerificationStatus.READY
                "WRONG_TARGET" -> LaunchVerificationStatus.WRONG_TARGET
                "BLOCKED" -> LaunchVerificationStatus.BLOCKED
                "TIMEOUT" -> LaunchVerificationStatus.TIMEOUT
                else -> LaunchVerificationStatus.ERROR
            }
            val bwJson = res.optJSONObject("boundWindow")
            val bw = if (bwJson != null) {
                BoundWindow(
                    target = target,
                    displayId = bwJson.optInt("displayId", target.displayId),
                    windowId = bwJson.optInt("windowId", 0),
                    taskId = movedExistingTaskId ?: BackgroundAppTaskManager.findRunningTask(context, targetApp)
                        ?.takeIf { it.displayId == target.displayId }?.taskId,
                    userId = null,
                    packageName = bwJson.optString("packageName", targetApp),
                    activityName = null,
                    geometryRevision = bwJson.optLong("geometryRevision", lastGeometryRevision),
                    windowRevision = bwJson.optLong("windowRevision", 1L),
                    contentRevision = SystemClock.uptimeMillis(),
                )
            } else null

            if (status == LaunchVerificationStatus.READY && bw != null) {
                lastBoundWindow = bw
                lastGeometryRevision = bw.geometryRevision
            }
            return LaunchVerificationResult(
                status = status,
                boundWindow = bw,
                resumedExisting = movedExistingTaskId != null || res.optBoolean("resumedExisting", false),
                reasonCode = res.optString("reasonCode").takeIf { it.isNotBlank() },
                message = res.optString("message").ifBlank { "虚拟屏启动结果: $status" },
            )
        }

        // Legacy V1 路径：仍必须等待并验证虚拟屏捕获到有效非空帧，绝不无条件报 true
        if (movedExistingTaskId == null) {
            val hasLaunchable = context.packageManager.getLaunchIntentForPackage(targetApp) != null
            if (!hasLaunchable) {
                return LaunchVerificationResult(
                    status = LaunchVerificationStatus.BLOCKED,
                    reasonCode = "APP_NOT_LAUNCHABLE",
                    message = "应用未安装或无启动入口: $targetApp",
                )
            }
            val launched = ShowerController.launchApp(legacyAgentId, targetApp)
            if (!launched) {
                return LaunchVerificationResult(
                    status = LaunchVerificationStatus.ERROR,
                    reasonCode = "LEGACY_LAUNCH_FAILED",
                    message = "无法在虚拟屏启动 $targetApp",
                )
            }
        }
        val deadline = SystemClock.uptimeMillis() + timeoutMs.coerceIn(1_500L, 6_000L)
        while (SystemClock.uptimeMillis() < deadline && isSessionAlive()) {
            val frame = ShowerController.requestScreenshot(legacyAgentId, 1_500L)
            if (frame != null && frame.size > 512) {
                val bw = BoundWindow(
                    target = target,
                    displayId = target.displayId,
                    windowId = 0,
                    taskId = movedExistingTaskId,
                    userId = null,
                    packageName = targetApp,
                    activityName = null,
                    geometryRevision = 1L,
                    windowRevision = 1L,
                    contentRevision = SystemClock.uptimeMillis(),
                )
                lastBoundWindow = bw
                return LaunchVerificationResult(
                    status = LaunchVerificationStatus.READY,
                    boundWindow = bw,
                    resumedExisting = movedExistingTaskId != null,
                    message = "目标应用已在兼容虚拟屏就绪",
                )
            }
            delay(200L)
        }
        return LaunchVerificationResult(
            status = LaunchVerificationStatus.TIMEOUT,
            reasonCode = "LEGACY_FIRST_FRAME_TIMEOUT",
            message = "等待虚拟屏首帧超时，未向主屏发送任何操作。",
        )
    }

    override suspend fun observe(request: ObservationRequest): ObservationBundle {
        val now = SystemClock.uptimeMillis()
        if (!isSessionAlive()) {
            return ObservationBundle(
                snapshotId = "lost_$now",
                target = target,
                boundWindow = null,
                coordinateSpace = FrameCoordinateSpace(displayWidth, displayHeight),
                imageLink = null,
                accessibilityObservation = null,
                nodeSummary = null,
                capturedAtUptimeMs = now,
                diagnostic = "SESSION_LOST: 虚拟屏已断开，已拒绝回退主屏截图。",
            )
        }

        if (v2Client != null) {
            val deadline = now + 5_000L
            val payload = v2Client.observe(
                includeScreenshot = request.includeScreenshot,
                includeTree = request.includeTree && _capabilities.value.inspectTree,
                maxImageBytes = 4 * 1024 * 1024,
                expectedGeometryRevision = request.expectedGeometryRevision ?: 0L,
                deadlineUptimeMs = deadline,
            )
            if (payload == null || !payload.ok) {
                return ObservationBundle(
                    snapshotId = "err_$now",
                    target = target,
                    boundWindow = lastBoundWindow,
                    coordinateSpace = FrameCoordinateSpace(displayWidth, displayHeight),
                    imageLink = null,
                    accessibilityObservation = null,
                    nodeSummary = null,
                    capturedAtUptimeMs = now,
                    diagnostic = payload?.diagnostic?.ifBlank { payload.reasonCode.orEmpty() }
                        ?: "VIRTUAL_OBSERVE_FAILED: 无法从虚拟屏采集画面或语义树",
                )
            }

            if (payload.displayWidth > 0 && payload.displayHeight > 0) {
                displayWidth = payload.displayWidth
                displayHeight = payload.displayHeight
            }
            lastGeometryRevision = payload.geometryRevision

            val registered = payload.imageBase64?.let { b64 ->
                withContext(Dispatchers.IO) {
                    val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return@withContext null
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
                    try {
                        registerCompressedBitmap(bmp)
                    } finally {
                        bmp.recycle()
                    }
                }
            }

            val bw = BoundWindow(
                target = target,
                displayId = payload.displayId,
                windowId = payload.windowId,
                taskId = lastBoundWindow?.taskId,
                userId = lastBoundWindow?.userId,
                packageName = payload.packageName.ifBlank { lastBoundWindow?.packageName.orEmpty() },
                activityName = null,
                geometryRevision = payload.geometryRevision,
                windowRevision = payload.windowRevision,
                contentRevision = payload.capturedAtUptimeMs,
            )
            lastBoundWindow = bw

            return ObservationBundle(
                snapshotId = payload.snapshotId,
                target = target,
                boundWindow = bw,
                coordinateSpace = FrameCoordinateSpace(
                    displayWidth = displayWidth,
                    displayHeight = displayHeight,
                    frameWidth = registered?.second?.first ?: displayWidth,
                    frameHeight = registered?.second?.second ?: displayHeight,
                    rotation = payload.rotation,
                    geometryRevision = payload.geometryRevision,
                ),
                imageLink = registered?.first,
                accessibilityObservation = null,
                nodeSummary = payload.nodeSummary.takeIf { payload.treeAvailable && it.isNotBlank() },
                capturedAtUptimeMs = payload.capturedAtUptimeMs,
                truncatedNodeCount = payload.truncatedNodeCount,
                diagnostic = payload.diagnostic,
            )
        }

        // Legacy V1 仅静态截图观察（零主屏回退）
        val pngBytes = ShowerController.requestScreenshot(legacyAgentId, 3_000L)
        val registered = if (pngBytes != null && pngBytes.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                val bmp = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size) ?: return@withContext null
                try {
                    registerCompressedBitmap(bmp)
                } finally {
                    bmp.recycle()
                }
            }
        } else null
        registered?.second?.let { (w, h) ->
            if (w > 0 && h > 0) {
                displayWidth = w
                displayHeight = h
            }
        }
        return ObservationBundle(
            snapshotId = "v1_${target.displayId}_$now",
            target = target,
            boundWindow = lastBoundWindow,
            coordinateSpace = FrameCoordinateSpace(displayWidth, displayHeight),
            imageLink = registered?.first,
            accessibilityObservation = null,
            nodeSummary = null,
            capturedAtUptimeMs = now,
            diagnostic = if (registered?.first == null) "VIRTUAL_SCREENSHOT_UNAVAILABLE" else "",
        )
    }

    override suspend fun perform(ticket: ActionTicket, action: TypedUiAction): ActionReceipt {
        if (!isSessionAlive()) {
            return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REJECTED_BEFORE_SEND,
                reasonCode = "SESSION_LOST",
                humanMessage = "虚拟屏连接已断开，动作已拦截且未回退至主屏。",
                shouldFinish = true,
            )
        }
        if (!arbiter.isEpochCurrent(ticket.controlEpoch)) {
            return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REVOKED,
                reasonCode = "CONTROL_EPOCH_STALE",
                humanMessage = "控制权已变更，旧动作提案已作废。",
                refreshRequired = true,
            )
        }

        val dispatchedAt = SystemClock.uptimeMillis()
        if (action is TypedUiAction.Wait) {
            delay(action.durationMs.coerceIn(0L, 10_000L))
            return ActionReceipt(ticket.requestId, ReceiptStatus.ACCEPTED, dispatchedAt, humanMessage = "已完成等待。")
        }
        if (action is TypedUiAction.TakeOver) {
            return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REJECTED_BEFORE_SEND,
                dispatchedAtUptimeMs = dispatchedAt,
                reasonCode = "TAKE_OVER_REQUESTED",
                humanMessage = action.reason.ifBlank { "需要人工接管小窗操作。" },
                shouldFinish = true,
            )
        }
        if (action is TypedUiAction.Home) {
            return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REJECTED_BEFORE_SEND,
                dispatchedAtUptimeMs = dispatchedAt,
                reasonCode = "HOSTED_HOME_DISABLED",
                humanMessage = "虚拟屏隔离模式下禁用全局 Home 键，请使用 Launch 或 Back。",
            )
        }
        if (action is TypedUiAction.Launch) {
            val mode = runCatching { PhoneAgentLaunchMode.parse(action.launchMode, true) }
                .getOrDefault(PhoneAgentLaunchMode.RESUME)
            val res = verifyOrLaunchTarget(action.app, mode)
            return ActionReceipt(
                requestId = ticket.requestId,
                status = if (res.isReady) ReceiptStatus.EFFECT_OBSERVED else ReceiptStatus.REJECTED_BY_SYSTEM,
                dispatchedAtUptimeMs = dispatchedAt,
                reasonCode = res.reasonCode,
                humanMessage = res.message,
            )
        }

        if (v2Client != null) {
            val ticketJson = JSONObject().apply {
                put("requestId", ticket.requestId)
                put("ownerKey", ticket.ownerKey)
                put("controlEpoch", ticket.controlEpoch)
                put("serverEpoch", target.serverEpoch)
                put("snapshotId", ticket.snapshotId)
                put("deadlineUptimeMs", ticket.deadlineUptimeMs)
            }
            val actionJson = JSONObject().apply {
                put("action", action.actionName)
                when (action) {
                    is TypedUiAction.ClickNode -> put("nodeId", action.nodeId)
                    is TypedUiAction.LongClickNode -> put("nodeId", action.nodeId)
                    is TypedUiAction.SetNodeText -> {
                        put("nodeId", action.nodeId)
                        put("text", action.text)
                        put("textMode", action.mode.wireValue)
                    }
                    is TypedUiAction.ScrollNode -> {
                        put("nodeId", action.nodeId)
                        put("direction", if (action.forward) "forward" else "backward")
                    }
                    is TypedUiAction.Tap -> {
                        put("x", action.x)
                        put("y", action.y)
                    }
                    is TypedUiAction.LongPress -> {
                        put("x", action.x)
                        put("y", action.y)
                        put("durationMs", action.durationMs)
                    }
                    is TypedUiAction.Swipe -> {
                        put("startX", action.startX)
                        put("startY", action.startY)
                        put("endX", action.endX)
                        put("endY", action.endY)
                        put("durationMs", action.durationMs)
                    }
                    is TypedUiAction.Type -> {
                        put("text", action.text)
                        put("textMode", action.mode.wireValue)
                    }
                    TypedUiAction.Back -> put("keyCode", KeyEvent.KEYCODE_BACK)
                    else -> Unit
                }
            }

            val raw = v2Client.perform(ticketJson, actionJson)
                ?: return ActionReceipt(
                    requestId = ticket.requestId,
                    status = ReceiptStatus.OUTCOME_UNKNOWN,
                    dispatchedAtUptimeMs = dispatchedAt,
                    reasonCode = "IPC_DISCONNECTED",
                    humanMessage = "操作请求发出后与虚拟屏服务断线，无法确认是否生效，已禁止自动重试。",
                    shouldFinish = true,
                )

            val status = runCatching { ReceiptStatus.valueOf(raw.optString("status")) }
                .getOrDefault(ReceiptStatus.OUTCOME_UNKNOWN)
            val feedback = buildFeedbackGeometry(action, raw)
            if (status == ReceiptStatus.ACCEPTED || status == ReceiptStatus.EFFECT_OBSERVED) {
                delay(320L)
            }
            val reasonCode = raw.optString("reasonCode").takeIf { it.isNotBlank() }
            var humanMsg = raw.optString("humanMessage").ifBlank { "虚拟屏动作已返回状态 $status" }
            // 当复合列表卡片节点拒绝 ClickNode/LongClickNode 时，附带精确归一化坐标提示，引导 AI 下一轮直接精准 Tap/Long Press
            if (reasonCode == "NODE_CLICK_REJECTED_USE_TAP" && feedback != null && displayWidth > 1 && displayHeight > 1) {
                val normU = ((feedback.x1.toLong() * 1000L) / (displayWidth - 1)).coerceIn(0L, 1000L)
                val normV = ((feedback.y1.toLong() * 1000L) / (displayHeight - 1)).coerceIn(0L, 1000L)
                val suggested = if (action is TypedUiAction.LongClickNode) "Long Press" else "Tap"
                humanMsg = "$humanMsg 请勿重复对同一节点调用 ${action.actionName}，下一步请直接执行 do(action=\"$suggested\", element=\"[$normU,$normV]\")。"
            }
            return ActionReceipt(
                requestId = raw.optString("requestId", ticket.requestId),
                status = status,
                dispatchedAtUptimeMs = raw.optLong("dispatchedAtUptimeMs", dispatchedAt),
                reasonCode = reasonCode,
                humanMessage = humanMsg,
                refreshRequired = raw.optBoolean("refreshRequired", false),
                feedbackGeometry = if (status == ReceiptStatus.ACCEPTED || status == ReceiptStatus.EFFECT_OBSERVED) feedback else null,
            )
        }

        // Legacy V1 路径：仅发向已绑定的虚拟屏，断连绝不回退主屏！
        return performLegacyV1Action(ticket, action, dispatchedAt)
    }

    private suspend fun performLegacyV1Action(
        ticket: ActionTicket,
        action: TypedUiAction,
        dispatchedAt: Long,
    ): ActionReceipt {
        val ok = when (action) {
            is TypedUiAction.Tap -> ShowerController.tap(legacyAgentId, action.x, action.y)
            is TypedUiAction.LongPress -> ShowerController.swipe(legacyAgentId, action.x, action.y, action.x, action.y, action.durationMs)
            is TypedUiAction.Swipe -> ShowerController.swipe(legacyAgentId, action.startX, action.startY, action.endX, action.endY, action.durationMs)
            TypedUiAction.Back -> ShowerController.key(legacyAgentId, KeyEvent.KEYCODE_BACK)
            is TypedUiAction.ClickNode,
            is TypedUiAction.LongClickNode,
            is TypedUiAction.SetNodeText,
            is TypedUiAction.ScrollNode,
            -> return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REJECTED_BEFORE_SEND,
                reasonCode = "LEGACY_V1_NO_NODES",
                humanMessage = "兼容 V1 虚拟屏不支持节点动作，请使用视觉坐标。",
            )
            is TypedUiAction.Type -> return ActionReceipt(
                requestId = ticket.requestId,
                status = ReceiptStatus.REJECTED_BEFORE_SEND,
                reasonCode = "CLIPBOARD_PROTECTED",
                humanMessage = "当前兼容虚拟屏无法无剪贴板写入文本，请接管输入以免覆盖主屏剪贴板。",
                shouldFinish = true,
            )
            else -> false
        }
        val fb = if (ok) buildFeedbackGeometry(action, null) else null
        if (ok) delay(420L)
        return ActionReceipt(
            requestId = ticket.requestId,
            status = if (ok) ReceiptStatus.ACCEPTED else ReceiptStatus.REJECTED_BY_SYSTEM,
            dispatchedAtUptimeMs = dispatchedAt,
            reasonCode = if (ok) null else "LEGACY_ACTION_FAILED",
            humanMessage = if (ok) "虚拟屏动作已执行。" else "虚拟屏动作执行失败（未回退主屏）。",
            feedbackGeometry = fb,
        )
    }

    /**
     * 修复 B11：即使虚拟屏处于纯视觉模式，也必须验证显示存活、包名与窗口连续性！
     */
    override suspend fun isWindowContinuous(boundWindow: BoundWindow?): Boolean {
        if (!isSessionAlive()) return false
        val expected = boundWindow ?: lastBoundWindow ?: return false
        if (expected.displayId != target.displayId) return false
        if (v2Client != null && _capabilities.value.inspectTree) {
            val windows = v2Client.listOwnedWindows()
            if (windows.length() == 0) return false
            val top = windows.optJSONObject(0) ?: return false
            val topPkg = top.optString("packageName", "")
            val topWinId = top.optInt("windowId", -1)
            if (expected.packageName.isNotBlank() && topPkg.isNotBlank() && topPkg != expected.packageName) {
                return false
            }
            if (expected.windowId > 0 && topWinId > 0 && topWinId != expected.windowId) {
                return false
            }
            return true
        }
        // 纯视觉模式下核查虚拟屏任务栈中目标包仍处于该 displayId
        val pkg = expected.packageName.takeIf { it.isNotBlank() } ?: return isSessionAlive()
        val running = BackgroundAppTaskManager.findRunningTask(context, pkg)
        return running == null || running.displayId == target.displayId
    }

    override suspend fun revoke(controlEpoch: Long, reason: StopReason): DrainResult {
        if (v2Client != null) {
            val res = v2Client.revoke(controlEpoch)
            if (res != null) {
                return DrainResult(
                    revokedEpoch = res.optLong("revokedEpoch", controlEpoch),
                    hadInFlightAction = res.optBoolean("hadInFlightAction", false),
                    pointersCancelled = res.optBoolean("pointersCancelled", false),
                )
            }
        }
        return DrainResult(controlEpoch, hadInFlightAction = false, pointersCancelled = false)
    }

    override suspend fun moveTaskToMain(boundWindow: BoundWindow?): MoveTaskResult {
        val window = boundWindow ?: lastBoundWindow
        val pkg = window?.packageName?.takeIf { it.isNotBlank() }
        val exactTaskId = window?.taskId
        if (v2Client != null && exactTaskId != null && exactTaskId > 0 && pkg != null) {
            val res = v2Client.moveTaskVerified(exactTaskId, window.userId ?: 0, pkg, 0)
            if (res != null && res.optBoolean("success", false)) {
                return MoveTaskResult(
                    success = true,
                    message = res.optString("message", "已将任务移回主屏。"),
                    targetDisplayId = 0,
                    verifiedTaskId = exactTaskId,
                )
            }
        }
        return BackgroundAppTaskManager.moveVerifiedTaskToMain(
            context = context,
            sourceDisplayId = target.displayId,
            expectedTaskId = exactTaskId,
            expectedPackage = pkg,
        )
    }

    override suspend fun release(policy: ClosePolicy): ReleaseResult {
        if (policy == ClosePolicy.KEEP_DISPLAY_IF_DRAFT) {
            return ReleaseResult(CleanupState.NOT_NEEDED, "小窗进入待命状态，可继续查看、移回主屏或手动销毁。")
        }
        if (policy == ClosePolicy.DETACH_PREVIEW_ONLY) {
            v2Client?.detachPreview(0L)
            return ReleaseResult(CleanupState.NOT_NEEDED, "已卸载预览，虚拟屏保持后台待命。")
        }
        if (released) {
            VirtualDisplayRegistry.removeEntry(legacyAgentId)
            return ReleaseResult(CleanupState.RELEASED, "虚拟屏已释放。")
        }
        released = true
        VirtualDisplayRegistry.removeEntry(legacyAgentId)
        val ok = if (v2Client != null) {
            ShowerController.removeV2Client(legacyAgentId)
            v2Client.releaseDisplay(policy.name)
        } else {
            runCatching { ShowerController.shutdown(legacyAgentId) }.isSuccess
        }
        return ReleaseResult(
            cleanupState = if (ok) CleanupState.RELEASED else CleanupState.FAILED,
            message = if (ok) "虚拟屏资源已回收。" else "任务已停止，但虚拟屏关闭未能确认。",
        )
    }

    private fun buildFeedbackGeometry(action: TypedUiAction, serverRaw: JSONObject?): ActionFeedbackGeometry? {
        if (serverRaw != null && serverRaw.has("feedbackX") && serverRaw.has("feedbackY")) {
            val fx = serverRaw.optInt("feedbackX", -1)
            val fy = serverRaw.optInt("feedbackY", -1)
            if (fx >= 0 && fy >= 0) {
                return ActionFeedbackGeometry(
                    id = feedbackSeq.incrementAndGet(),
                    isSwipe = false,
                    isLongPress = serverRaw.optBoolean("feedbackLongPress", false),
                    x1 = fx,
                    y1 = fy,
                    displayWidth = displayWidth,
                    displayHeight = displayHeight,
                )
            }
        }
        return when (action) {
            is TypedUiAction.Tap -> ActionFeedbackGeometry(feedbackSeq.incrementAndGet(), false, false, action.x, action.y, action.x, action.y, displayWidth, displayHeight)
            is TypedUiAction.LongPress -> ActionFeedbackGeometry(feedbackSeq.incrementAndGet(), false, true, action.x, action.y, action.x, action.y, displayWidth, displayHeight)
            is TypedUiAction.Swipe -> ActionFeedbackGeometry(feedbackSeq.incrementAndGet(), true, false, action.startX, action.startY, action.endX, action.endY, displayWidth, displayHeight)
            else -> null
        }
    }

    private fun registerCompressedBitmap(bitmap: Bitmap): Pair<String?, Pair<Int, Int>?> {
        return try {
            val prefs = DisplayPreferencesManager.getInstance(context)
            val format = prefs.getScreenshotFormat().uppercase(Locale.US)
            val options = ImageRegistrationOptions(
                scalePercent = prefs.getScreenshotScalePercent().coerceIn(1, 100),
                outputFormat = if (format == "JPG" || format == "JPEG") ImageOutputFormat.JPEG else ImageOutputFormat.PNG,
                jpegQuality = prefs.getScreenshotQuality().coerceIn(1, 100),
                normalizeExif = true,
                maxLongEdge = 0,
            )
            val id = ImagePoolManager.addImageFromBitmap(
                bitmap = bitmap,
                mimeType = if (bitmap.hasAlpha()) "image/png" else "image/jpeg",
                options = options,
            )
            if (id == "error") null to null else "<link type=\"image\" id=\"$id\"></link>" to (bitmap.width to bitmap.height)
        } catch (_: Exception) {
            null to null
        }
    }
}
