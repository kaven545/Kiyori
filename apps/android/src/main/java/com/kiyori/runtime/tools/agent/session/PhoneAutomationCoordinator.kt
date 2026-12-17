package com.kiyori.runtime.tools.agent.session

import android.os.SystemClock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 手机自动化 2.0 全局唯一会话与状态所有者（Single-Owner State）。
 *
 * 职责：
 * 1. 持有全部活跃会话的五维正交状态快照（Task / Control / Display / Preview / Outcome + Cleanup）；
 * 2. 所有 UI（聊天活动卡片、顶栏胶囊、虚拟屏小窗、主屏进度条、平板双栏预览）只订阅同一只读 StateFlow；
 * 3. 所有控制命令（暂停、接管、补充、交还、停止、移回主屏、摘除/重挂预览）经此仲裁并同步递增 controlEpoch；
 * 4. 终态 Write-Once 串行提交：停止与核验竞态时只提交一次，且清理失败绝不覆写已核验成功的结果。
 */
object PhoneAutomationCoordinator {

    private const val MAX_RETAINED_ENDED_SESSIONS = 24
    private const val MAX_STEPS_IN_SNAPSHOT = 60

    internal class ActiveRunHandle(
        val runId: String,
        val owner: OwnerIdentity,
        val arbiter: ControlArbiter,
        val onSupplementEnqueued: (String) -> Unit,
        val onRevokeSession: suspend (Long, StopReason) -> DrainResult,
        val onMoveTaskToMain: suspend () -> MoveTaskResult,
        val onCancelJob: (String) -> Unit,
        val onDetachPreview: (Long) -> Unit,
        val onReleaseDisplay: suspend (ClosePolicy) -> ReleaseResult,
    ) {
        val outcomeLock = Any()
        val commandSeq = AtomicLong(0L)
        @Volatile
        var outcomeCommitted: Boolean = false
        @Volatile
        var previewEpoch: Long = 0L
        @Volatile
        var boundSession: PhoneExecutionSession? = null
        @Volatile
        var boundWindow: BoundWindow? = null
    }

    private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val revisionCounter = AtomicLong(0L)
    private val handles = ConcurrentHashMap<String, ActiveRunHandle>()
    private val _sessions = MutableStateFlow<Map<String, AutomationSessionSnapshot>>(emptyMap())
    val sessions: StateFlow<Map<String, AutomationSessionSnapshot>> = _sessions.asStateFlow()

    // 同步事件回调（供 PhoneAutomationTaskLogStore 消费脱敏事件，不让本类直接依赖 KiyoriLogger）
    @Volatile
    var safeEventSink: ((SafeAutomationEvent) -> Unit)? = null

    fun newRunId(): String = UUID.randomUUID().toString()

    internal fun registerRun(
        runId: String,
        owner: OwnerIdentity,
        intentSummary: String,
        targetAppPackage: String?,
        targetAppLabel: String?,
        isHostedDisplay: Boolean,
        maxSteps: Int,
        arbiter: ControlArbiter,
        onSupplementEnqueued: (String) -> Unit = {},
        onRevokeSession: suspend (Long, StopReason) -> DrainResult = { epoch, _ ->
            DrainResult(epoch, hadInFlightAction = false, pointersCancelled = false)
        },
        onMoveTaskToMain: suspend () -> MoveTaskResult = {
            MoveTaskResult(false, "NO_HOSTED_TASK", "当前没有可移回主屏的虚拟屏任务")
        },
        onCancelJob: (String) -> Unit = {},
        onDetachPreview: (Long) -> Unit = {},
        onReleaseDisplay: suspend (ClosePolicy) -> ReleaseResult = {
            ReleaseResult(CleanupState.NOT_NEEDED, "无需释放显示")
        },
    ): ActiveRunHandle {
        val handle = ActiveRunHandle(
            runId = runId,
            owner = owner,
            arbiter = arbiter,
            onSupplementEnqueued = onSupplementEnqueued,
            onRevokeSession = onRevokeSession,
            onMoveTaskToMain = onMoveTaskToMain,
            onCancelJob = onCancelJob,
            onDetachPreview = onDetachPreview,
            onReleaseDisplay = onReleaseDisplay,
        )
        handles[runId] = handle
        val snapshot = AutomationSessionSnapshot(
            runId = runId,
            stateRevision = revisionCounter.incrementAndGet(),
            controlEpoch = arbiter.currentEpoch,
            owner = owner,
            intentSummary = SafeAutomationEvent.redactSensitiveText(intentSummary, 160),
            targetAppPackage = targetAppPackage,
            targetAppLabel = targetAppLabel ?: targetAppPackage,
            isHostedDisplay = isHostedDisplay,
            displayId = if (isHostedDisplay) null else 0,
            taskState = TaskState.PREPARING,
            controlState = arbiter.currentState,
            displayState = if (isHostedDisplay) DisplayState.CREATING else DisplayState.READY,
            previewState = PreviewState.NONE,
            outcomeState = OutcomeState.PENDING,
            cleanupState = CleanupState.NOT_NEEDED,
            capabilities = UiCapabilities(),
            executedSteps = 0,
            maxSteps = maxSteps,
            currentStatusText = "正在检查权限与执行环境…",
            startedAtUptimeMs = safeUptimeMillis(),
        )
        _sessions.update { current -> pruneEndedLocked(current + (runId to snapshot)) }
        emitEvent(
            SafeAutomationEvent(
                runId = runId,
                stage = "REGISTER",
                screenKind = if (isHostedDisplay) "hosted" else "primary",
                backend = if (isHostedDisplay) "shower" else "accessibility",
            ),
        )
        return handle
    }

    internal fun updateSnapshot(
        runId: String,
        transform: (AutomationSessionSnapshot) -> AutomationSessionSnapshot,
    ) {
        _sessions.update { current ->
            val existing = current[runId] ?: return@update current
            val updated = transform(existing).copy(stateRevision = revisionCounter.incrementAndGet())
            current + (runId to updated)
        }
    }

    internal fun appendStep(runId: String, step: AutomationStepSummary) {
        updateSnapshot(runId) { current ->
            val isRealAction = step.action !in setOf("观察", "核验", "Wait") &&
                (step.status == ReceiptStatus.ACCEPTED || step.status == ReceiptStatus.EFFECT_OBSERVED || step.eventsSent > 0)
            current.copy(
                executedSteps = maxOf(current.executedSteps, step.stepNumber),
                executedActionCount = current.executedActionCount + if (isRealAction) 1 else 0,
                currentStatusText = step.title.ifBlank { current.currentStatusText },
                steps = (current.steps + step).takeLast(MAX_STEPS_IN_SNAPSHOT),
            )
        }
    }

    internal fun publishFeedback(runId: String, feedback: ActionFeedbackGeometry?) {
        updateSnapshot(runId) { current ->
            // 绝不接受过期 controlEpoch 或已结束会话的延迟波纹反馈
            if (feedback != null && (current.outcomeState != OutcomeState.PENDING ||
                    (feedback.controlEpoch > 0L && feedback.controlEpoch != current.controlEpoch))
            ) {
                current
            } else {
                current.copy(activeFeedback = feedback)
            }
        }
    }

    internal fun updateCurrentPageKey(runId: String, pageKey: String) {
        if (pageKey.isBlank()) return
        updateSnapshot(runId) { current ->
            val pageChanged = current.currentPageKey.isNotBlank() && current.currentPageKey != pageKey
            val clearedFeedback = if (pageChanged ||
                (current.activeFeedback != null &&
                    current.activeFeedback.sourcePageKey.isNotBlank() &&
                    current.activeFeedback.sourcePageKey != pageKey)
            ) null else current.activeFeedback
            current.copy(
                currentPageKey = pageKey,
                activeFeedback = clearedFeedback,
            )
        }
    }

    internal fun bindWindow(runId: String, window: BoundWindow, appLabel: String? = null) {
        handles[runId]?.boundWindow = window
        updateSnapshot(runId) { current ->
            val geomChanged = window.geometryRevision > 0L && current.currentGeometryRevision != window.geometryRevision
            current.copy(
                displayId = window.displayId,
                displayState = DisplayState.READY,
                targetAppPackage = window.packageName.ifBlank { current.targetAppPackage },
                targetAppLabel = appLabel ?: current.targetAppLabel ?: window.packageName,
                currentGeometryRevision = if (window.geometryRevision > 0L) window.geometryRevision else current.currentGeometryRevision,
                activeFeedback = if (geomChanged) null else current.activeFeedback,
            )
        }
    }

    internal fun updateCapabilities(runId: String, capabilities: UiCapabilities) {
        updateSnapshot(runId) { current -> current.copy(capabilities = capabilities) }
    }

    /**
     * Write-Once 终态提交器：
     * 停止与核验并发到达时，以首个进入锁的终态为准，防止晚到的 verified 覆盖用户停止，
     * 也防止释放/清理失败覆盖已经确认的 Verified 结果。
     */
    internal fun commitOutcomeOnce(
        runId: String,
        outcome: OutcomeState,
        statusText: String,
        lastVerifiedFact: String? = null,
        reasonCode: String? = null,
    ): Boolean {
        val handle = handles[runId] ?: return false
        synchronized(handle.outcomeLock) {
            if (handle.outcomeCommitted) return false
            handle.outcomeCommitted = true
            handle.arbiter.stop()
        }
        updateSnapshot(runId) { current ->
            current.copy(
                taskState = TaskState.ENDED,
                controlState = ControlState.NONE,
                controlEpoch = handle.arbiter.currentEpoch,
                outcomeState = outcome,
                currentStatusText = statusText,
                lastVerifiedFact = lastVerifiedFact ?: current.lastVerifiedFact,
                reasonCode = reasonCode ?: current.reasonCode,
                supplementDraftOpen = false,
                activeFeedback = null,
                finishedAtMs = System.currentTimeMillis(),
            )
        }
        emitEvent(
            SafeAutomationEvent(
                runId = runId,
                stage = "OUTCOME",
                screenKind = if (_sessions.value[runId]?.isHostedDisplay == true) "hosted" else "primary",
                backend = if (_sessions.value[runId]?.isHostedDisplay == true) "shower" else "accessibility",
                outcome = outcome.wireValue,
                reasonCode = reasonCode,
                step = _sessions.value[runId]?.executedSteps ?: 0,
            ),
        )
        return true
    }

    internal fun updateCleanupState(runId: String, cleanupState: CleanupState, displayState: DisplayState? = null) {
        updateSnapshot(runId) { current ->
            current.copy(
                cleanupState = cleanupState,
                displayState = displayState ?: current.displayState,
            )
        }
    }

    internal fun finishRunCleanup(runId: String) {
        handles.remove(runId)
        ScreenLeaseManager.releaseAll(runId)
    }

    // ── 面向所有 UI 的统一控制命令 ─────────────────────────────────────────────

    fun findSession(runId: String): AutomationSessionSnapshot? = _sessions.value[runId]

    fun findActiveRunForAgent(agentId: String): AutomationSessionSnapshot? =
        _sessions.value.values.firstOrNull { it.isActive && it.isHostedDisplay && it.owner.legacyAgentId == agentId }

    fun findActiveRunForPrimary(): AutomationSessionSnapshot? =
        _sessions.value.values.firstOrNull { it.isActive && !it.isHostedDisplay }

    fun activeSessionsForChat(chatId: String?): List<AutomationSessionSnapshot> {
        if (chatId.isNullOrBlank()) return emptyList()
        return _sessions.value.values.filter { it.isActive && it.owner.callerChatId == chatId }
            .sortedByDescending { it.startedAtUptimeMs }
    }

    fun otherActiveSessions(currentChatId: String?): List<AutomationSessionSnapshot> =
        _sessions.value.values.filter { it.isActive && it.owner.callerChatId != currentChatId }
            .sortedByDescending { it.startedAtUptimeMs }

    fun pause(runId: String): Boolean {
        val handle = handles[runId] ?: return false
        val cmdSeq = handle.commandSeq.incrementAndGet()
        val newEpoch = handle.arbiter.beginRevoking()
        updateSnapshot(runId) { current ->
            if (current.outcomeState != OutcomeState.PENDING) current
            else current.copy(
                controlState = ControlState.REVOKING,
                controlEpoch = newEpoch,
                currentStatusText = "正在暂停…",
                supplementDraftOpen = false,
                activeFeedback = null,
            )
        }
        coordinatorScope.launch {
            val drain = runCatching { handle.onRevokeSession(newEpoch, StopReason.USER_STOPPED) }.getOrNull()
            // 严禁迟到撤销回调覆盖后续更新的控制命令（如用户连续点击暂停->接管->停止）或已提交终态
            if (handle.commandSeq.get() != cmdSeq || handle.outcomeCommitted) return@launch
            if (drain != null && drain.revokedEpoch > 0L) {
                handle.arbiter.syncEpochAtLeast(drain.revokedEpoch)
            }
            val settledEpoch = handle.arbiter.pause()
            val confirmed = drain?.confirmed == true
            updateSnapshot(runId) { current ->
                if (current.outcomeState != OutcomeState.PENDING || handle.commandSeq.get() != cmdSeq) current
                else current.copy(
                    controlState = ControlState.PAUSED,
                    controlEpoch = settledEpoch,
                    currentStatusText = if (confirmed) {
                        "已暂停，可补充、接管或继续"
                    } else {
                        "输入尚未确认停止，已冻结自动派发"
                    },
                )
            }
        }
        return true
    }

    fun takeOver(runId: String): Boolean {
        val handle = handles[runId] ?: return false
        val cmdSeq = handle.commandSeq.incrementAndGet()
        val newEpoch = handle.arbiter.beginRevoking()
        updateSnapshot(runId) { current ->
            if (current.outcomeState != OutcomeState.PENDING) current
            else current.copy(
                controlState = ControlState.REVOKING,
                controlEpoch = newEpoch,
                currentStatusText = "正在移交控制权…",
                supplementDraftOpen = false,
                activeFeedback = null,
            )
        }
        coordinatorScope.launch {
            val drain = runCatching { handle.onRevokeSession(newEpoch, StopReason.USER_STOPPED) }.getOrNull()
            if (handle.commandSeq.get() != cmdSeq || handle.outcomeCommitted) return@launch
            if (drain != null && drain.revokedEpoch > 0L) {
                handle.arbiter.syncEpochAtLeast(drain.revokedEpoch)
            }
            val settledEpoch = handle.arbiter.takeOver()
            val confirmed = drain?.confirmed == true
            updateSnapshot(runId) { current ->
                if (current.outcomeState != OutcomeState.PENDING || handle.commandSeq.get() != cmdSeq) current
                else current.copy(
                    controlState = ControlState.HUMAN,
                    controlEpoch = settledEpoch,
                    currentStatusText = if (confirmed) {
                        "由你操作，完成后可交还 AI"
                    } else {
                        "输入尚未确认停止，已交由你接管"
                    },
                )
            }
        }
        return true
    }

    fun resumeOrHandBack(runId: String): Boolean {
        val handle = handles[runId] ?: return false
        handle.commandSeq.incrementAndGet()
        val newEpoch = handle.arbiter.resumeToAi()
        updateSnapshot(runId) { current ->
            if (current.outcomeState != OutcomeState.PENDING) current
            else current.copy(
                controlState = ControlState.AI,
                controlEpoch = newEpoch,
                supplementDraftOpen = false,
                currentStatusText = "正在重新观察当前页面…",
            )
        }
        return true
    }

    fun openSupplement(runId: String): Boolean {
        val handle = handles[runId] ?: return false
        handle.commandSeq.incrementAndGet()
        val newEpoch = handle.arbiter.openSupplement()
        val state = handle.arbiter.currentState
        updateSnapshot(runId) { current ->
            current.copy(
                controlState = state,
                controlEpoch = newEpoch,
                supplementDraftOpen = true,
            )
        }
        return true
    }

    fun submitSupplement(runId: String, text: String, resumeIfPaused: Boolean = true): Boolean {
        val handle = handles[runId] ?: return false
        handle.commandSeq.incrementAndGet()
        val cleaned = text.trim()
        val (newEpoch, nextControlState) = handle.arbiter.submitSupplement(cleaned, resumeIfPaused)
        if (cleaned.isNotEmpty()) {
            handle.onSupplementEnqueued(cleaned)
        }
        val safeNotice = if (cleaned.isNotEmpty()) "已记录补充指令" else null
        updateSnapshot(runId) { current ->
            current.copy(
                controlState = nextControlState,
                controlEpoch = newEpoch,
                supplementDraftOpen = false,
                lastSupplementNotice = safeNotice ?: current.lastSupplementNotice,
                currentStatusText = when {
                    nextControlState == ControlState.HUMAN -> "已保存补充，当前仍由你操作"
                    nextControlState == ControlState.PAUSED && cleaned.isNotEmpty() -> "已保存补充，任务仍保持暂停"
                    cleaned.isNotEmpty() -> "已收到补充，正在重新观察页面…"
                    else -> current.currentStatusText
                },
            )
        }
        return true
    }

    fun cancelSupplement(runId: String): Boolean {
        val handle = handles[runId] ?: return false
        handle.commandSeq.incrementAndGet()
        val (newEpoch, restoredState) = handle.arbiter.cancelSupplement()
        updateSnapshot(runId) { current ->
            current.copy(
                controlState = restoredState,
                controlEpoch = newEpoch,
                supplementDraftOpen = false,
            )
        }
        return true
    }

    fun stop(runId: String, reason: StopReason = StopReason.USER_STOPPED): Boolean {
        val handle = handles[runId] ?: return false
        handle.commandSeq.incrementAndGet()
        val newEpoch = handle.arbiter.stop()
        updateSnapshot(runId) { current ->
            if (current.outcomeState != OutcomeState.PENDING) current
            else current.copy(
                taskState = TaskState.STOPPING,
                controlState = ControlState.NONE,
                controlEpoch = newEpoch,
                supplementDraftOpen = false,
                currentStatusText = "正在停止…",
            )
        }
        commitOutcomeOnce(
            runId = runId,
            outcome = OutcomeState.CANCELLED,
            statusText = reason.userMessage,
            reasonCode = reason.wireValue.uppercase(),
        )
        coordinatorScope.launch {
            runCatching { handle.onRevokeSession(newEpoch, reason) }
            runCatching { handle.onCancelJob(reason.userMessage) }
        }
        return true
    }

    fun requestMoveTaskToMain(runId: String, onResult: ((MoveTaskResult) -> Unit)? = null) {
        val handle = handles[runId]
        if (handle == null) {
            onResult?.invoke(MoveTaskResult(false, "SESSION_NOT_FOUND", "当前会话已结束，无法移回主屏"))
            return
        }
        val newEpoch = handle.arbiter.pause()
        updateSnapshot(runId) { current ->
            current.copy(
                controlState = ControlState.PAUSED,
                controlEpoch = newEpoch,
                currentStatusText = "正在核对任务并移回主屏…",
            )
        }
        coordinatorScope.launch {
            runCatching { handle.onRevokeSession(newEpoch, StopReason.USER_MOVED_TO_MAIN) }
            val result = try {
                handle.onMoveTaskToMain()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                MoveTaskResult(false, SafeAutomationEvent.classifyExceptionReason(e), "移回主屏失败，原小窗已保留。")
            }
            if (result.success) {
                stop(runId, StopReason.USER_MOVED_TO_MAIN)
                val release = runCatching { handle.onReleaseDisplay(ClosePolicy.RELEASE_DISPLAY) }
                    .getOrElse { ReleaseResult(CleanupState.FAILED, "清理虚拟屏失败") }
                updateCleanupState(
                    runId,
                    release.cleanupState,
                    if (release.cleanupState == CleanupState.RELEASED) DisplayState.RELEASED else DisplayState.LOST,
                )
            } else {
                updateSnapshot(runId) { current ->
                    current.copy(
                        controlState = ControlState.PAUSED,
                        currentStatusText = result.message,
                        reasonCode = result.reasonCode,
                    )
                }
            }
            onResult?.invoke(result)
        }
    }

    /**
     * 预览挂载/卸载仅改变 PreviewState 与 previewEpoch，绝不销毁虚拟屏会话。
     */
    fun updatePreviewState(runId: String, nextPreviewState: PreviewState): Long {
        val handle = handles[runId]
        val nextEpoch = if (handle != null) {
            synchronized(handle) {
                handle.previewEpoch += 1L
                handle.previewEpoch
            }
        } else {
            0L
        }
        updateSnapshot(runId) { current ->
            current.copy(previewState = nextPreviewState)
        }
        return nextEpoch
    }

    fun detachPreview(runId: String, expectedPreviewEpoch: Long? = null) {
        val handle = handles[runId] ?: return
        val currentEpoch = synchronized(handle) { handle.previewEpoch }
        if (expectedPreviewEpoch != null && expectedPreviewEpoch != currentEpoch) {
            return
        }
        handle.onDetachPreview(currentEpoch)
        updateSnapshot(runId) { current ->
            current.copy(previewState = PreviewState.DETACHED)
        }
    }

    fun releaseDisplay(runId: String, policy: ClosePolicy = ClosePolicy.RELEASE_DISPLAY) {
        val handle = handles[runId] ?: return
        if (findSession(runId)?.isActive == true) {
            stop(runId, StopReason.USER_STOPPED)
        }
        updateSnapshot(runId) { current ->
            current.copy(displayState = DisplayState.RELEASING, cleanupState = CleanupState.PENDING)
        }
        coordinatorScope.launch {
            val result = runCatching { handle.onReleaseDisplay(policy) }
                .getOrElse { ReleaseResult(CleanupState.FAILED, "释放虚拟屏时发生异常") }
            updateCleanupState(
                runId = runId,
                cleanupState = result.cleanupState,
                displayState = if (result.cleanupState == CleanupState.RELEASED) DisplayState.RELEASED else DisplayState.LOST,
            )
        }
    }

    /**
     * 宿主最后一个 Activity 销毁退出时统一回收所有活跃会话（由 VirtualDisplayOverlay.hideAll / ShowerController.shutdown 触发）。
     */
    fun shutdownAllForAppExit() {
        val activeRunIds = handles.keys.toList()
        activeRunIds.forEach { runId ->
            stop(runId, StopReason.HOST_EXIT)
            releaseDisplay(runId, ClosePolicy.FORCE_SHUTDOWN_ALL)
        }
        VirtualDisplayRegistry.destroyAllDisplays()
    }

    internal fun clearForTests() {
        handles.clear()
        _sessions.value = emptyMap()
        ScreenLeaseManager.clearForTests()
    }

    private fun safeUptimeMillis(): Long = runCatching {
        SystemClock.uptimeMillis()
    }.getOrElse {
        System.nanoTime() / 1_000_000L
    }

    private fun emitEvent(event: SafeAutomationEvent) {
        runCatching { safeEventSink?.invoke(event) }
    }

    private fun pruneEndedLocked(map: Map<String, AutomationSessionSnapshot>): Map<String, AutomationSessionSnapshot> {
        val ended = map.values.filter { !it.isActive }.sortedByDescending { it.finishedAtMs ?: 0L }
        if (ended.size <= MAX_RETAINED_ENDED_SESSIONS) return map
        val toRemove = ended.drop(MAX_RETAINED_ENDED_SESSIONS).map { it.runId }.toSet()
        return map.filterKeys { it !in toRemove }
    }
}
