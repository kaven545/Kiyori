package com.kiyori.runtime.tools.agent.session

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import android.view.KeyEvent
import com.ai.assistance.shower.IShowerSession
import com.ai.assistance.showerclient.ShowerSessionClient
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 托管虚拟屏执行会话（displayId > 0）：
 * - 优先协商 Shower 托管会话（逐屏语义树 + 零抖动静态截屏 + 无剪贴板 SetNodeText + 独立快速 revoke + 按需 H.264 / 原生镜像）；
 * - 若连接旧版服务端，明确降级为兼容视觉通道并准确下调能力位；
 * - **绝对零主屏回退红线**：虚拟屏断连、displayId <= 0 或服务死亡时，所有截图、观察和动作均立即返回 SESSION_LOST，
 *   绝不调用任何主屏工具或向 displayId=0 发送输入（彻底根治 B02 / B03 / B08 / B09 / B11）。
 */
class HostedShowerSession private constructor(
    private val context: Context,
    override val runId: String,
    override val owner: OwnerIdentity,
    private val arbiter: ControlArbiter,
    val sessionClient: ShowerSessionClient?,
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

        private fun buildSessionCapabilities(mask: Long, localImeConfigured: Boolean): UiCapabilities {
            val targetVerified = (mask and IShowerSession.CAP_TARGET_VERIFIED) != 0L
            val hasTree = (mask and IShowerSession.CAP_SEMANTIC_TREE) != 0L
            val hasNodeActions = (mask and IShowerSession.CAP_NODE_ACTIONS) != 0L
            val hasNodeSetText = (mask and IShowerSession.CAP_NODE_SET_TEXT) != 0L
            return UiCapabilities(
                targetVerified = targetVerified,
                inspectTree = hasTree,
                nodeClick = hasNodeActions,
                nodeSetText = hasNodeSetText,
                nodeScroll = hasNodeActions,
                captureStill = true,
                touch = targetVerified,
                multiTouch = targetVerified && ((mask and IShowerSession.CAP_MULTI_TOUCH) != 0L),
                keys = targetVerified,
                localIme = localImeConfigured,
                moveTask = (mask and IShowerSession.CAP_MOVE_TASK_VERIFIED) != 0L,
                preview = true,
                interactivePreview = targetVerified,
                degradationReasons = buildMap {
                    if (!targetVerified) put("targetVerified", "系统缺少虚拟屏目标绑定能力，已关闭不安全的坐标/按键注入，保留查看与人工接管")
                    if (!hasTree) put("inspectTree", "当前设备或系统版本未启用虚拟屏语义树，使用视觉定位模式")
                },
            )
        }

        /** The same identity contract applies to dispatch, receipt lookup and direct controls. */
        internal fun receiptProblem(
            raw: JSONObject,
            requestId: String,
            sessionHandle: String,
            displayId: Int,
            controlEpoch: Long,
        ): String? {
            val status = raw.optString("status").trim()
            return when {
                raw.optInt("protocolVersion", -1) != ShowerSessionClient.PROTOCOL_VERSION -> "PROTOCOL_VERSION_INVALID"
                requestId.isBlank() || raw.optString("requestId") != requestId -> "RECEIPT_REQUEST_ID_MISMATCH"
                sessionHandle.isBlank() || raw.optString("sessionHandle") != sessionHandle -> "RECEIPT_SESSION_MISMATCH"
                raw.optInt("boundDisplayId", -1) != displayId -> "RECEIPT_DISPLAY_MISMATCH"
                ReceiptStatus.entries.none { it.name == status } -> "INVALID_RECEIPT_STATUS"
                status != "REVOKED" && raw.optLong("controlEpoch", -1) != controlEpoch -> "RECEIPT_EPOCH_MISMATCH"
                status == "REJECTED_BEFORE_SEND" && raw.optInt("eventsSent", -1) != 0 -> "RECEIPT_EVENT_COUNT_INVALID"
                else -> null
            }
        }

        internal fun resolveDispatchPageKey(
            ticketSourcePageKey: String?,
            ticketSnapshotId: String,
            lastObservedSnapshotId: String,
            lastObservedPageKey: String,
        ): String {
            val explicit = ticketSourcePageKey?.trim().orEmpty()
            if (explicit.isNotEmpty()) {
                return explicit
            }
            // 若本次观察本身没有产出服务端页面键，严禁回退复用上一页/旧快照遗留的页面键。
            if (ticketSnapshotId.isNotBlank() && ticketSnapshotId == lastObservedSnapshotId) {
                return lastObservedPageKey.trim()
            }
            return ""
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

            // 0. 优先复用同 agentId 已存活的 Shower 虚拟屏，并执行显式控制代次交接（彻底根治跨任务 CONTROL_EPOCH_REVOKED）
            val existingClient = ShowerController.getSessionClient(normalizedAgentId)
            if (existingClient != null && existingClient.isAlive()) {
                val existingDisplayId = existingClient.displayId ?: -1
                val existingHandle = existingClient.sessionHandle.orEmpty()
                val existingSize = existingClient.displaySize
                if (existingDisplayId > 0 && existingHandle.isNotBlank() && existingSize != null) {
                    val reservation = VirtualDisplayRegistry.reserveExisting(normalizedAgentId, existingHandle)
                        ?: return@withContext OpenOutcome(
                            reasonCode = "SESSION_BUSY",
                            message = "小窗正在切换任务或已关闭，未更改控制权。",
                        )
                    try {
                        val syncedEpoch = existingClient.handoverControlEpoch(arbiter.currentEpoch)
                            ?: return@withContext OpenOutcome(
                                reasonCode = "SESSION_HANDOVER_FAILED",
                                message = "复用小窗 #$existingDisplayId 时控制权交接失败，已拒绝写入，请重新打开小窗或重试。",
                            )
                        arbiter.syncEpochAtLeast(syncedEpoch)
                        val caps = buildSessionCapabilities(existingClient.capabilitiesBitmask, existingClient.localImeConfigured)
                        val existingRecord = VirtualDisplayRegistry.find(normalizedAgentId)
                        val published = reservation.publish(
                            ManagedVirtualDisplay(
                                agentId = normalizedAgentId,
                                displayId = existingDisplayId,
                                sessionHandle = existingHandle,
                                serverEpoch = existingClient.serverEpoch,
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
                        if (!published) return@withContext OpenOutcome(
                            reasonCode = "SESSION_LOST",
                            message = "交接期间小窗已关闭，未恢复旧窗口。",
                        )
                        return@withContext OpenOutcome(
                            session = HostedShowerSession(
                                context = context.applicationContext,
                                runId = runId,
                                owner = owner.copy(ownerKey = existingClient.boundOwnerKey.ifBlank { owner.ownerKey }),
                                arbiter = arbiter,
                                sessionClient = existingClient,
                                legacyAgentId = normalizedAgentId,
                                target = ScreenTarget.Hosted(
                                    sessionHandle = existingHandle,
                                    serverEpoch = existingClient.serverEpoch,
                                    displayId = existingDisplayId,
                                ),
                                displayWidth = existingSize.first,
                                displayHeight = existingSize.second,
                                initialCaps = caps,
                            ),
                            message = "已复用小窗虚拟屏 (#$existingDisplayId)",
                        )
                    } finally {
                        reservation.close()
                    }
                }
            }

            // 创建新虚拟屏前执行全局并发上限检查（<= 3；满额时自动驱逐最久闲置屏，且按精确 sessionHandle 释放）
            val slot = VirtualDisplayRegistry.reserveSlot(normalizedAgentId) { victim ->
                val victimClient = ShowerController.removeSessionClientIfHandleMatches(victim.agentId, victim.sessionHandle)
                if (victimClient != null) {
                    runCatching { victimClient.releaseDisplay("RELEASE_DISPLAY") }
                }
                if (victim.sessionHandle.startsWith("legacy_")) {
                    ShowerController.shutdownLegacy(victim.agentId, victim.displayId)
                }
                runCatching { com.kiyori.ui.common.displays.VirtualDisplayOverlay.hide(victim.agentId, cancelAutomation = false) }
            }
            if (slot == null) {
                return@withContext OpenOutcome(
                    reasonCode = "VIRTUAL_DISPLAY_LIMIT_REACHED",
                    message = "同时运行的虚拟屏已达上限（${VirtualDisplayRegistry.MAX_VIRTUAL_DISPLAYS} 个），请先在顶栏小窗管理器停止或关闭其中一个。",
                )
            }

            try {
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

                // 1. 优先协商并创建 Shower 托管会话（含常驻零拷贝 GPU 消费 + 逐屏语义引擎）
                val client = slot.client
                val openedDisplay = client.openDisplay(
                    context = context,
                    width = spec.width,
                    height = spec.height,
                    dpi = spec.dpi,
                    bitrateKbps = bitrateKbps,
                    ownerKey = owner.ownerKey,
                )
                if (openedDisplay != null && openedDisplay.ok && openedDisplay.displayId > 0) {
                    val caps = buildSessionCapabilities(openedDisplay.capabilitiesBitmask, openedDisplay.localImeConfigured)
                    if (!slot.publish(
                        ManagedVirtualDisplay(
                            agentId = normalizedAgentId,
                            displayId = openedDisplay.displayId,
                            sessionHandle = openedDisplay.sessionHandle,
                            serverEpoch = openedDisplay.serverEpoch,
                            width = openedDisplay.width,
                            height = openedDisplay.height,
                            supportsSemanticTree = caps.inspectTree,
                            activeRunId = runId,
                            isFocusedFloating = true,
                            isDocked = false,
                        ),
                    )) return@withContext OpenOutcome(reasonCode = "OPEN_CANCELLED", message = "小窗创建已取消。")
                    return@withContext OpenOutcome(
                        session = HostedShowerSession(
                            context = context.applicationContext,
                            runId = runId,
                            owner = owner,
                            arbiter = arbiter,
                            sessionClient = client,
                            legacyAgentId = normalizedAgentId,
                            target = ScreenTarget.Hosted(
                                sessionHandle = openedDisplay.sessionHandle,
                                serverEpoch = openedDisplay.serverEpoch,
                                displayId = openedDisplay.displayId,
                            ),
                            displayWidth = openedDisplay.width,
                            displayHeight = openedDisplay.height,
                            initialCaps = caps,
                        ),
                        message = "小窗虚拟屏已就绪 (#${openedDisplay.displayId})",
                    )
                }

                // 2. 兼容降级：仅当连接旧版 Shower 服务时启用兼容视觉会话（绝不静默切回主屏）
                if (client.openFailure != "LEGACY_SERVER_ONLY") {
                    val reason = client.openFailure ?: openedDisplay?.reasonCode ?: "DISPLAY_OPEN_REJECTED"
                    return@withContext OpenOutcome(
                        reasonCode = reason,
                        message = "小窗服务未能确认连接或创建结果（$reason），已停止，未另开窗口。请检查授权与服务状态。",
                    )
                }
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
                if (!slot.publish(
                    ManagedVirtualDisplay(
                        agentId = normalizedAgentId,
                        displayId = legacyDisplayId,
                        sessionHandle = "legacy_${normalizedAgentId}_$legacyDisplayId",
                        serverEpoch = 0L,
                        width = spec.width,
                        height = spec.height,
                        supportsSemanticTree = false,
                        activeRunId = runId,
                        isFocusedFloating = true,
                        isDocked = false,
                    ),
                )) {
                    ShowerController.shutdownLegacy(normalizedAgentId, legacyDisplayId)
                    return@withContext OpenOutcome(reasonCode = "OPEN_CANCELLED", message = "小窗创建已取消。")
                }
                OpenOutcome(
                    session = HostedShowerSession(
                        context = context.applicationContext,
                        runId = runId,
                        owner = owner,
                        arbiter = arbiter,
                        sessionClient = null,
                        legacyAgentId = agentId,
                        target = ScreenTarget.Hosted(
                            sessionHandle = "legacy_${normalizedAgentId}_$legacyDisplayId",
                            serverEpoch = 0L,
                            displayId = legacyDisplayId,
                        ),
                        displayWidth = spec.width,
                        displayHeight = spec.height,
                        initialCaps = legacyCaps,
                    ),
                    message = "兼容小窗虚拟屏已就绪 (#$legacyDisplayId)",
                )
            } finally {
                slot.close()
            }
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
    private var lastObservedSnapshotId: String = ""
    @Volatile
    private var lastObservedPageKey: String = ""
    @Volatile
    private var lastActionDispatchedAtUptimeMs: Long = 0L
    private val releaseLock = Mutex()
    @Volatile
    private var releaseResult: ReleaseResult? = null

    val hasSessionClient: Boolean get() = sessionClient != null

    fun isSessionAlive(): Boolean {
        if (releaseResult != null) return false
        return if (sessionClient != null) {
            sessionClient.isAlive()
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
                val windows = sessionClient?.listOwnedWindows()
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

        if (sessionClient != null) {
            val effectiveMode = if (movedExistingTaskId != null) "current" else launchMode.wireValue
            val res = sessionClient.launchAppVerified(targetApp, effectiveMode, timeoutMs)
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

        // 兼容路径：仍必须等待并验证虚拟屏捕获到有效非空帧，绝不无条件报 true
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

    @Volatile private var imeEpoch = 0L

    // Only the multi-step owner acquires this policy. A manual preview and a read-only
    // observation must not change the keyboard on this or any other display.
    internal suspend fun prepareAutomationInput(epoch: Long): Boolean {
        val client = sessionClient ?: return true
        if (!_capabilities.value.nodeSetText ||
            (client.capabilitiesBitmask and IShowerSession.CAP_AUTOMATION_IME) == 0L
        ) return true
        if (!arbiter.isEpochCurrent(epoch)) return false
        if (imeEpoch == epoch) return true
        imeEpoch = epoch // Also restore when the response is lost after a successful write.
        return updateImePolicy(client, epoch, acquire = true)
    }

    private suspend fun updateImePolicy(client: ShowerSessionClient, epoch: Long, acquire: Boolean): Boolean {
        val requestId = "ime_${runId}_${System.nanoTime()}"
        val ticket = JSONObject().apply {
            put("requestId", requestId)
            put("ownerKey", owner.ownerKey)
            put("serverEpoch", target.serverEpoch)
            put("controlEpoch", epoch)
            put("expectedDisplayId", target.displayId)
            put("deadlineUptimeMs", SystemClock.uptimeMillis() + 3_000L)
        }
        val action = if (acquire) "AcquireAutomationIme" else "ReleaseAutomationIme"
        val result = client.perform(ticket, JSONObject().put("action", action)) ?: return false
        return result.optInt("protocolVersion") == ShowerSessionClient.PROTOCOL_VERSION && result.optString("requestId") == requestId &&
            result.optString("sessionHandle") == target.sessionHandle && result.optInt("boundDisplayId") == target.displayId &&
            result.optLong("controlEpoch") == epoch && result.optString("status") == "ACCEPTED"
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

        if (sessionClient != null) {
            // 动作后自适应稳定等待：80ms 轻量轮询，连续两次顶窗一致即提前结束，缩短静止页面等待同时保留转场保护
            if (request.waitForSettling && lastActionDispatchedAtUptimeMs > 0L) {
                val sinceAction = now - lastActionDispatchedAtUptimeMs
                if (sinceAction in 0L..900L) {
                    val settleDeadline = SystemClock.uptimeMillis() + (480L - sinceAction).coerceIn(80L, 420L)
                    var previousTopKey: String? = null
                    var stableStreak = 0
                    var firstSample = true
                    while (SystemClock.uptimeMillis() < settleDeadline && isSessionAlive()) {
                        if (arbiter.currentState != ControlState.AI) break
                        if (!firstSample || sinceAction < 60L) {
                            delay(80L)
                        }
                        firstSample = false
                        if (!_capabilities.value.inspectTree) break
                        val windows = sessionClient.listOwnedWindows()
                        val top = windows.optJSONObject(0)
                        val curTopKey = if (top != null) {
                            "${top.optString("packageName")}:${top.optInt("windowId", -1)}:${top.optString("bounds")}"
                        } else ""
                        if (curTopKey.isNotEmpty() && curTopKey == previousTopKey) {
                            stableStreak++
                            if (stableStreak >= 1) break
                        } else {
                            stableStreak = 0
                            previousTopKey = curTopKey
                        }
                    }
                }
            }

            val deadline = SystemClock.uptimeMillis() + 5_000L
            val payload = sessionClient.observe(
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
                    evidenceQuality = "OBSERVE_FAILED",
                    diagnostic = payload?.diagnostic?.ifBlank { payload.reasonCode.orEmpty() }
                        ?: "VIRTUAL_OBSERVE_FAILED: 无法从虚拟屏采集画面或语义树",
                )
            }

            if (payload.displayWidth > 0 && payload.displayHeight > 0) {
                displayWidth = payload.displayWidth
                displayHeight = payload.displayHeight
            }
            lastGeometryRevision = payload.geometryRevision
            // 每次观察同步刷新快照与服务端派发页面键；本次无服务端键时显式清空，避免旧页键串用
            lastObservedSnapshotId = payload.snapshotId
            lastObservedPageKey = payload.pageKey.trim()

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
            if (!payload.windowFromCache) {
                lastBoundWindow = bw
            }

            return ObservationBundle(
                snapshotId = payload.snapshotId,
                target = target,
                boundWindow = bw,
                coordinateSpace = FrameCoordinateSpace(
                    displayWidth = displayWidth,
                    displayHeight = displayHeight,
                    frameWidth = registered?.frameWidth ?: displayWidth,
                    frameHeight = registered?.frameHeight ?: displayHeight,
                    rotation = payload.rotation,
                    geometryRevision = payload.geometryRevision,
                ),
                imageLink = registered?.imageLink,
                accessibilityObservation = null,
                nodeSummary = payload.nodeSummary.takeIf { payload.treeAvailable && it.isNotBlank() },
                capturedAtUptimeMs = payload.capturedAtUptimeMs,
                truncatedNodeCount = payload.truncatedNodeCount,
                diagnostic = payload.diagnostic,
                pageKey = payload.pageKey,
                evidenceQuality = payload.evidenceQuality,
                screenshotCapturedAtUptimeMs = payload.screenshotCapturedAtUptimeMs,
                treeCapturedAtUptimeMs = payload.treeCapturedAtUptimeMs,
                treeFrameSkewMs = payload.treeFrameSkewMs,
                windowFromCache = payload.windowFromCache,
                boundsSettled = payload.boundsSettled,
                frameContentDigest = registered?.contentDigest.orEmpty(),
            )
        }

        // 兼容通道仅静态截图观察（零主屏回退）；若刚派发动作先短等转场收敛
        if (request.waitForSettling && lastActionDispatchedAtUptimeMs > 0L) {
            val sinceAction = now - lastActionDispatchedAtUptimeMs
            if (sinceAction in 0L..420L) {
                delay((420L - sinceAction).coerceIn(80L, 380L))
            }
        }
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
        registered?.let { reg ->
            if (reg.sourceWidth > 0 && reg.sourceHeight > 0) {
                displayWidth = reg.sourceWidth
                displayHeight = reg.sourceHeight
            }
        }
        return ObservationBundle(
            snapshotId = "compat_${target.displayId}_$now",
            target = target,
            boundWindow = lastBoundWindow,
            coordinateSpace = FrameCoordinateSpace(
                displayWidth = displayWidth,
                displayHeight = displayHeight,
                frameWidth = registered?.frameWidth ?: displayWidth,
                frameHeight = registered?.frameHeight ?: displayHeight,
            ),
            imageLink = registered?.imageLink,
            accessibilityObservation = null,
            nodeSummary = null,
            capturedAtUptimeMs = now,
            diagnostic = if (registered?.imageLink == null) "VIRTUAL_SCREENSHOT_UNAVAILABLE" else "LEGACY_SERVER_ONLY",
            evidenceQuality = "COMPAT_VISUAL",
            frameContentDigest = registered?.contentDigest.orEmpty(),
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

        if (sessionClient != null) {
            val expectedWindow = ticket.boundWindow ?: lastBoundWindow
            val dispatchPageKey = resolveDispatchPageKey(
                ticketSourcePageKey = ticket.sourcePageKey,
                ticketSnapshotId = ticket.snapshotId,
                lastObservedSnapshotId = lastObservedSnapshotId,
                lastObservedPageKey = lastObservedPageKey,
            )
            val ticketJson = JSONObject().apply {
                put("requestId", ticket.requestId)
                put("ownerKey", ticket.ownerKey)
                put("controlEpoch", ticket.controlEpoch)
                put("serverEpoch", target.serverEpoch)
                put("snapshotId", ticket.snapshotId)
                put("deadlineUptimeMs", ticket.deadlineUptimeMs)
                put("observedAtUptimeMs", ticket.observedAtUptimeMs)
                put("expectedDisplayId", target.displayId)
                put("expectedGeometryRevision", ticket.geometryRevision.takeIf { it > 0L } ?: lastGeometryRevision)
                expectedWindow?.packageName?.takeIf { it.isNotBlank() }?.let { put("expectedPackage", it) }
                expectedWindow?.windowId?.takeIf { it > 0 }?.let { put("expectedWindowId", it) }
                if (dispatchPageKey.isNotBlank()) put("sourcePageKey", dispatchPageKey)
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
                    TypedUiAction.Home,
                    is TypedUiAction.Launch,
                    is TypedUiAction.Wait,
                    is TypedUiAction.TakeOver,
                    -> Unit
                }
            }

            val raw = sessionClient.perform(ticketJson, actionJson)
                ?: return ActionReceipt(
                    requestId = ticket.requestId,
                    status = ReceiptStatus.OUTCOME_UNKNOWN,
                    dispatchedAtUptimeMs = dispatchedAt,
                    reasonCode = "IPC_DISCONNECTED",
                    eventsSent = -1,
                    humanMessage = "操作请求发出后与虚拟屏服务断线，无法确认是否生效，已禁止自动重试。",
                    shouldFinish = true,
                )

            // 严格核验协议版本、requestId、sessionHandle、目标 displayId 与 status，绝不静默把缺省/异常回执当成功
            val problem = receiptProblem(raw, ticket.requestId, target.sessionHandle, target.displayId, ticket.controlEpoch)
            if (problem != null) {
                return ActionReceipt(
                    requestId = ticket.requestId,
                    status = ReceiptStatus.OUTCOME_UNKNOWN,
                    dispatchedAtUptimeMs = raw.optLong("dispatchedAtUptimeMs", dispatchedAt),
                    reasonCode = problem,
                    humanMessage = "虚拟屏回执校验失败，已停止输入并等待只读核对。",
                    refreshRequired = true,
                    eventsSent = -1,
                )
            }

            val status = ReceiptStatus.valueOf(raw.getString("status").trim())
            if (status == ReceiptStatus.ACCEPTED || status == ReceiptStatus.EFFECT_OBSERVED) {
                lastActionDispatchedAtUptimeMs = SystemClock.uptimeMillis()
            }

            // 等待返回后复核控制权：若控制权已在发送途中变更，抑制波纹并强制重新观察
            val epochStillCurrent = arbiter.isEpochCurrent(ticket.controlEpoch)
            val echoedServerPageKey = raw.optString("sourcePageKey", "").trim().ifBlank { dispatchPageKey }
            val feedbackPageKey = echoedServerPageKey.ifBlank { ticket.feedbackPageKey.orEmpty() }
            val feedback = if (epochStillCurrent && (status == ReceiptStatus.ACCEPTED || status == ReceiptStatus.EFFECT_OBSERVED)) {
                buildFeedbackGeometry(action, ticket, raw, feedbackPageKey)
            } else null

            val reasonCode = raw.optString("reasonCode").takeIf { it.isNotBlank() }
            val humanMsg = raw.optString("humanMessage").ifBlank { "虚拟屏动作已返回状态 $status" }
            val eventsSent = raw.optInt("eventsSent", -1)
            val emittedX = if (raw.has("emittedX")) raw.optInt("emittedX") else null
            val emittedY = if (raw.has("emittedY")) raw.optInt("emittedY") else null
            val boundDisplay = if (raw.has("boundDisplayId")) raw.optInt("boundDisplayId") else target.displayId

            return ActionReceipt(
                requestId = ticket.requestId,
                status = status,
                dispatchedAtUptimeMs = raw.optLong("dispatchedAtUptimeMs", dispatchedAt),
                reasonCode = reasonCode,
                humanMessage = humanMsg,
                refreshRequired = raw.optBoolean("refreshRequired", false) || !epochStillCurrent || reasonCode == "NODE_CLICK_REJECTED_USE_TAP",
                feedbackGeometry = feedback,
                targetKind = raw.optString("targetKind", ""),
                boundDisplayId = boundDisplay,
                eventsSent = eventsSent,
                firstFailureStage = raw.optString("firstFailureStage").takeIf { it.isNotBlank() },
                emittedX = emittedX,
                emittedY = emittedY,
                executedOnAncestor = raw.optBoolean("executedOnAncestor", false),
                dispatchDurationMs = raw.optLong("dispatchDurationMs", (SystemClock.uptimeMillis() - dispatchedAt).coerceAtLeast(0L)),
                sourcePageKey = echoedServerPageKey,
            )
        }

        // 兼容通道：仅发向已绑定的虚拟屏，断连绝不回退主屏！
        return performCompatAction(ticket, action, dispatchedAt)
    }

    private suspend fun performCompatAction(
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
                reasonCode = "COMPAT_NO_NODES",
                humanMessage = "兼容虚拟屏不支持节点动作，请使用视觉坐标。",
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
        if (ok) {
            lastActionDispatchedAtUptimeMs = SystemClock.uptimeMillis()
        }
        val fb = if (ok && arbiter.isEpochCurrent(ticket.controlEpoch)) {
            buildFeedbackGeometry(action, ticket, null, ticket.feedbackPageKey ?: ticket.sourcePageKey.orEmpty())
        } else null
        return ActionReceipt(
            requestId = ticket.requestId,
            status = if (ok) ReceiptStatus.ACCEPTED else ReceiptStatus.REJECTED_BY_SYSTEM,
            dispatchedAtUptimeMs = dispatchedAt,
            reasonCode = if (ok) null else "LEGACY_ACTION_FAILED",
            eventsSent = -1, // Compat server exposes no event count. Never turn this into zero-send evidence.
            humanMessage = if (ok) "虚拟屏动作已发送（正在等待下一帧确认效果）。" else "虚拟屏动作执行失败（未回退主屏）。",
            feedbackGeometry = fb,
            boundDisplayId = target.displayId,
            dispatchDurationMs = (SystemClock.uptimeMillis() - dispatchedAt).coerceAtLeast(0L),
            sourcePageKey = ticket.sourcePageKey,
        )
    }

    /**
     * 修复 B11：即使虚拟屏处于纯视觉模式，也必须验证显示存活、包名与窗口连续性！
     */
    override suspend fun isWindowContinuous(boundWindow: BoundWindow?): Boolean {
        if (!isSessionAlive()) return false
        val expected = boundWindow ?: lastBoundWindow ?: return false
        if (expected.displayId != target.displayId) return false
        if (sessionClient != null && _capabilities.value.inspectTree) {
            val windows = sessionClient.listOwnedWindows()
            if (windows.length() == 0) return false
            val top = windows.optJSONObject(0) ?: return false
            val topPkg = top.optString("packageName", "")
            val topWinId = top.optInt("windowId", -1)
            if (expected.packageName.isBlank() || topPkg != expected.packageName) {
                return false
            }
            if (expected.windowId > 0 && topWinId != expected.windowId) {
                return false
            }
            return true
        }
        // 纯视觉模式下核查虚拟屏任务栈中目标包仍处于该 displayId
        val pkg = expected.packageName.takeIf { it.isNotBlank() } ?: return false
        val running = BackgroundAppTaskManager.findRunningTask(context, pkg)
        return running?.displayId == target.displayId
    }

    override suspend fun queryReceipt(requestId: String): ActionReceipt? {
        val client = sessionClient ?: return null
        if (requestId.isBlank() || !client.isAlive()) return null
        val raw = client.queryReceipt(requestId) ?: return null
        if (receiptProblem(raw, requestId, target.sessionHandle, target.displayId, arbiter.currentEpoch) != null) return null
        val parsedStatus = ReceiptStatus.valueOf(raw.getString("status").trim())
        return ActionReceipt(
            requestId = requestId,
            status = parsedStatus,
            dispatchedAtUptimeMs = raw.optLong("dispatchedAtUptimeMs", 0L).takeIf { it > 0L },
            reasonCode = raw.optString("reasonCode").takeIf { it.isNotBlank() },
            humanMessage = raw.optString("humanMessage").ifBlank { "回执查询返回 $parsedStatus" },
            refreshRequired = raw.optBoolean("refreshRequired", false),
            targetKind = raw.optString("targetKind", ""),
            boundDisplayId = if (raw.has("boundDisplayId")) raw.optInt("boundDisplayId") else target.displayId,
            eventsSent = raw.optInt("eventsSent", -1),
            firstFailureStage = raw.optString("firstFailureStage").takeIf { it.isNotBlank() },
            sourcePageKey = raw.optString("sourcePageKey").takeIf { it.isNotBlank() },
        )
    }

    override suspend fun revoke(controlEpoch: Long, reason: StopReason): DrainResult {
        if (sessionClient != null) {
            val res = sessionClient.revoke(controlEpoch)
            if (res != null) {
                val confirmedEpoch = res.optLong("revokedEpoch", -1L)
                val restored = res.optBoolean("imeRestored", imeEpoch == 0L)
                if (restored && confirmedEpoch > imeEpoch) imeEpoch = 0L
                arbiter.syncEpochAtLeast(confirmedEpoch)
                return DrainResult(
                    revokedEpoch = confirmedEpoch,
                    hadInFlightAction = res.optBoolean("hadInFlightAction", false),
                    pointersCancelled = res.optBoolean("pointersCancelled", false),
                    confirmed = restored && confirmedEpoch >= controlEpoch,
                )
            }
            // 撤销无回执时不伪造“无在途动作”，明确标记未确认
            return DrainResult(
                revokedEpoch = controlEpoch,
                hadInFlightAction = true,
                pointersCancelled = false,
                confirmed = false,
            )
        }
        return DrainResult(controlEpoch, hadInFlightAction = false, pointersCancelled = false, confirmed = true)
    }

    override suspend fun moveTaskToMain(boundWindow: BoundWindow?): MoveTaskResult {
        val window = boundWindow ?: lastBoundWindow
        val pkg = window?.packageName?.takeIf { it.isNotBlank() }
        if (window?.target != target || window.displayId != target.displayId || !isSessionAlive() ||
            sessionClient != null && sessionClient.sessionHandle != target.sessionHandle
        ) return MoveTaskResult(false, "SESSION_LOST", "未能确认目标小窗，未移动应用。")
        return BackgroundAppTaskManager.moveVerifiedTaskToMain(
            context = context,
            sourceDisplayId = target.displayId,
            expectedTaskId = window.taskId,
            expectedPackage = pkg,
            client = sessionClient,
            expectedUserId = window.userId,
        )
    }

    // A user close, a move and the agent's finally may converge. All observers see
    // the same terminal release, including failure. A keep/detach is not terminal.
    override suspend fun release(policy: ClosePolicy): ReleaseResult = releaseLock.withLock {
        releaseResult ?: withContext(kotlinx.coroutines.NonCancellable) {
            releaseLocked(policy).also {
                if (policy == ClosePolicy.RELEASE_DISPLAY || policy == ClosePolicy.FORCE_SHUTDOWN_ALL) releaseResult = it
            }
        }
    }

    private suspend fun releaseLocked(policy: ClosePolicy): ReleaseResult {
        val epoch = imeEpoch
        if (epoch > 0 && sessionClient != null &&
            (policy == ClosePolicy.KEEP_DISPLAY_IF_DRAFT || policy == ClosePolicy.DETACH_PREVIEW_ONLY)
        ) {
            val restored = withContext(kotlinx.coroutines.NonCancellable) {
                updateImePolicy(sessionClient, epoch, acquire = false)
            }
            if (!restored && imeEpoch == epoch) {
                return ReleaseResult(CleanupState.FAILED, "未能确认小窗已恢复本地键盘。")
            }
            imeEpoch = 0L
        }
        if (policy == ClosePolicy.KEEP_DISPLAY_IF_DRAFT) {
            return ReleaseResult(CleanupState.NOT_NEEDED, "小窗进入待命状态，可继续查看、移回主屏或手动销毁。")
        }
        if (policy == ClosePolicy.DETACH_PREVIEW_ONLY) {
            sessionClient?.detachPreview(0L)
            return ReleaseResult(CleanupState.NOT_NEEDED, "已卸载预览，虚拟屏保持后台待命。")
        }
        if (!VirtualDisplayRegistry.removeEntry(legacyAgentId, target.sessionHandle, runId)) {
            return ReleaseResult(CleanupState.NOT_NEEDED, "小窗已交接或释放。")
        }
        val ok = if (sessionClient != null) {
            ShowerController.removeSessionClientIfHandleMatches(legacyAgentId, target.sessionHandle)
            sessionClient.releaseDisplay(policy.name)
        } else {
            runCatching { ShowerController.shutdownLegacy(legacyAgentId, target.displayId) }.getOrDefault(false)
        }
        return ReleaseResult(
            cleanupState = if (ok) CleanupState.RELEASED else CleanupState.FAILED,
            message = if (ok) "虚拟屏资源已回收。" else "任务已停止，但虚拟屏关闭未能确认。",
        )
    }

    private fun buildFeedbackGeometry(
        action: TypedUiAction,
        ticket: ActionTicket,
        serverRaw: JSONObject?,
        sourcePageKey: String,
    ): ActionFeedbackGeometry? {
        val now = SystemClock.uptimeMillis()
        val geomRev = ticket.geometryRevision.takeIf { it > 0L } ?: lastGeometryRevision
        val isNodeAction = action is TypedUiAction.ClickNode || action is TypedUiAction.LongClickNode
        if (isNodeAction && serverRaw != null && serverRaw.has("boundsLeft") && serverRaw.has("boundsRight")) {
            val bl = serverRaw.optInt("boundsLeft", 0)
            val bt = serverRaw.optInt("boundsTop", 0)
            val br = serverRaw.optInt("boundsRight", 0)
            val bb = serverRaw.optInt("boundsBottom", 0)
            if (br > bl && bb > bt) {
                return ActionFeedbackGeometry(
                    id = feedbackSeq.incrementAndGet(),
                    isSwipe = false,
                    isLongPress = action is TypedUiAction.LongClickNode,
                    x1 = (bl + br) / 2,
                    y1 = (bt + bb) / 2,
                    displayWidth = displayWidth,
                    displayHeight = displayHeight,
                    runId = runId,
                    requestId = ticket.requestId,
                    controlEpoch = ticket.controlEpoch,
                    sourcePageKey = sourcePageKey,
                    geometryRevision = geomRev,
                    createdAtUptimeMs = now,
                    isNodeHighlight = true,
                    boundsLeft = bl,
                    boundsTop = bt,
                    boundsRight = br,
                    boundsBottom = bb,
                )
            }
        }
        val emittedX = if (serverRaw != null && serverRaw.has("emittedX")) serverRaw.optInt("emittedX", -1) else -1
        val emittedY = if (serverRaw != null && serverRaw.has("emittedY")) serverRaw.optInt("emittedY", -1) else -1
        return when (action) {
            is TypedUiAction.Tap -> ActionFeedbackGeometry(
                id = feedbackSeq.incrementAndGet(),
                isSwipe = false,
                isLongPress = false,
                x1 = if (emittedX >= 0) emittedX else action.x,
                y1 = if (emittedY >= 0) emittedY else action.y,
                displayWidth = displayWidth,
                displayHeight = displayHeight,
                runId = runId,
                requestId = ticket.requestId,
                controlEpoch = ticket.controlEpoch,
                sourcePageKey = sourcePageKey,
                geometryRevision = geomRev,
                createdAtUptimeMs = now,
                isNodeHighlight = false,
            )
            is TypedUiAction.LongPress -> ActionFeedbackGeometry(
                id = feedbackSeq.incrementAndGet(),
                isSwipe = false,
                isLongPress = true,
                x1 = if (emittedX >= 0) emittedX else action.x,
                y1 = if (emittedY >= 0) emittedY else action.y,
                displayWidth = displayWidth,
                displayHeight = displayHeight,
                runId = runId,
                requestId = ticket.requestId,
                controlEpoch = ticket.controlEpoch,
                sourcePageKey = sourcePageKey,
                geometryRevision = geomRev,
                createdAtUptimeMs = now,
                isNodeHighlight = false,
            )
            is TypedUiAction.Swipe -> ActionFeedbackGeometry(
                id = feedbackSeq.incrementAndGet(),
                isSwipe = true,
                isLongPress = false,
                x1 = action.startX,
                y1 = action.startY,
                x2 = action.endX,
                y2 = action.endY,
                displayWidth = displayWidth,
                displayHeight = displayHeight,
                runId = runId,
                requestId = ticket.requestId,
                controlEpoch = ticket.controlEpoch,
                sourcePageKey = sourcePageKey,
                geometryRevision = geomRev,
                createdAtUptimeMs = now,
                isNodeHighlight = false,
            )
            else -> null
        }
    }

    private data class RegisteredFrame(
        val imageLink: String?,
        val sourceWidth: Int,
        val sourceHeight: Int,
        val frameWidth: Int,
        val frameHeight: Int,
        val contentDigest: String,
    )

    private fun registerCompressedBitmap(bitmap: Bitmap): RegisteredFrame? {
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
            val contentDigest = VisualFrameDigest.computeFromBitmap(bitmap)
            val id = ImagePoolManager.addImageFromBitmap(
                bitmap = bitmap,
                mimeType = if (bitmap.hasAlpha()) "image/png" else "image/jpeg",
                options = options,
            )
            if (id == "error") {
                null
            } else {
                val encodedW = ((bitmap.width * scalePercent) / 100).coerceAtLeast(1)
                val encodedH = ((bitmap.height * scalePercent) / 100).coerceAtLeast(1)
                RegisteredFrame(
                    imageLink = "<link type=\"image\" id=\"$id\"></link>",
                    sourceWidth = bitmap.width,
                    sourceHeight = bitmap.height,
                    frameWidth = encodedW,
                    frameHeight = encodedH,
                    contentDigest = contentDigest,
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
