package com.kiyori.runtime.tools.agent.session

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.ai.assistance.shower.IShowerSession
import com.ai.assistance.showerclient.ShowerSessionClient
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.ScreenControlFinishBehavior
import com.kiyori.runtime.tools.agent.BackgroundAppTaskManager
import com.kiyori.runtime.tools.agent.PhoneAgentJobRegistry
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.ShowerServerManager
import com.kiyori.runtime.tools.agent.computeFreeformVirtualDisplaySpec
import com.kiyori.ui.common.displays.VirtualDisplayOverlay
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 存活虚拟屏实体投影（供顶栏小窗管理器、悬浮小窗与复用逻辑共享同一事实源）。
 */
data class ManagedVirtualDisplay(
    val agentId: String,
    val displayId: Int,
    val sessionHandle: String,
    val serverEpoch: Long,
    val width: Int,
    val height: Int,
    val supportsSemanticTree: Boolean,
    val packageName: String? = null,
    val appLabel: String? = null,
    val activeRunId: String? = null,
    val isFocusedFloating: Boolean = false,
    val isDocked: Boolean = false,
    val lastOutcomeSuccess: Boolean? = null,
    val lastOutcomeSummary: String? = null,
    val autoDockRemainingSec: Int? = null,
    val autoDestroyPending: Boolean = false,
    val createdAtUptimeMs: Long = 0L,
    val lastActiveAtUptimeMs: Long = 0L,
) {
    val isBusy: Boolean get() = !activeRunId.isNullOrBlank()
    val displayTitle: String
        get() = appLabel?.takeIf { it.isNotBlank() }
            ?: packageName?.takeIf { it.isNotBlank() }
            ?: "小窗 #$displayId"
}

/**
 * 全局虚拟屏总控注册表（Single-Owner Registry）：
 * 1. 强制 `agentId` 复用已存活虚拟屏，杜绝同一任务续跑时新建空白屏导致 `NO_CURRENT_WINDOW` 与 displayId 泄漏；
 * 2. 限制全局最大同时存活虚拟屏数（[MAX_VIRTUAL_DISPLAYS] = 3），满额时优先自动回收最久闲置屏；
 * 3. 单焦点小窗策略：同一时间前台至多展开 1 个聚焦悬浮小窗，切换焦点时其余小窗自动收起停流（0% 编码耗电）；
 * 4. 闲置自动回收：已收起且无活跃任务的虚拟屏静置超过 [IDLE_RECLAIM_TIMEOUT_MS]（5 分钟）自动销毁释放底层 VirtualDisplay。
 */
object VirtualDisplayRegistry {

    const val MAX_VIRTUAL_DISPLAYS = 3
    const val IDLE_RECLAIM_TIMEOUT_MS = 5 * 60_000L
    private const val REAPER_INTERVAL_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val autoFinishJobs = ConcurrentHashMap<String, Job>()
    private val _displays = MutableStateFlow<List<ManagedVirtualDisplay>>(emptyList())
    val displays: StateFlow<List<ManagedVirtualDisplay>> = _displays.asStateFlow()

    @Volatile
    private var reaperJob: Job? = null

    @Volatile
    private var appContextRef: Context? = null
    private val reservedSlots = mutableMapOf<String, Slot>()
    private val evictingAgentIds = LinkedHashSet<String>()

    private fun safeUptimeMillis(): Long = runCatching {
        SystemClock.uptimeMillis()
    }.getOrElse {
        System.nanoTime() / 1_000_000L
    }

    fun bindAppContext(context: Context) {
        appContextRef = context.applicationContext
    }

    fun find(agentId: String): ManagedVirtualDisplay? {
        val key = normalizeAgentId(agentId)
        return _displays.value.firstOrNull { it.agentId == key }
    }

    fun findByDisplayId(displayId: Int): ManagedVirtualDisplay? =
        _displays.value.firstOrNull { it.displayId == displayId }

    /**
     * 智能小窗复用解析：
     * - 显式自定义 agentId 直接沿用；
     * - 默认通道（virtual_default）若自身尚无存活屏，优先复用正在运行同一目标应用的空闲小窗
     *   （打通“用户手动在小窗打开计算器 -> 紧接着让 AI 在小窗操作计算器”零重复开屏）
     *   或复用空白空闲小窗，避免创建重复虚拟屏。
     */
    fun findReusableAgentId(
        requestedAgentId: String,
        targetPackageName: String? = null,
    ): String {
        val norm = normalizeAgentId(requestedAgentId)
        if (norm != "virtual_default") return norm
        val current = _displays.value
        if (current.any { it.agentId == norm }) return norm
        val cleanedPkg = targetPackageName?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanedPkg != null) {
            current.firstOrNull { !it.isBusy && it.packageName.equals(cleanedPkg, ignoreCase = true) }
                ?.let { return it.agentId }
        }
        current.firstOrNull { !it.isBusy && it.packageName.isNullOrBlank() }
            ?.let { return it.agentId }
        return norm
    }

    fun registerOrUpdate(display: ManagedVirtualDisplay) {
        synchronized(lock) {
            val now = safeUptimeMillis()
            val normalizedKey = normalizeAgentId(display.agentId)
            check(normalizedKey !in reservedSlots)
            autoFinishJobs.remove(normalizedKey)?.cancel()
            val normalized = display.copy(
                agentId = normalizedKey,
                createdAtUptimeMs = if (display.createdAtUptimeMs > 0L) display.createdAtUptimeMs else now,
                lastActiveAtUptimeMs = if (display.lastActiveAtUptimeMs > 0L) display.lastActiveAtUptimeMs else now,
            )
            _displays.update { list ->
                val filtered = list.filterNot { it.agentId == normalized.agentId }
                val adjusted = if (normalized.isFocusedFloating) {
                    filtered.map { it.copy(isFocusedFloating = false, isDocked = true) }
                } else {
                    filtered
                }
                (adjusted + normalized).sortedBy { it.createdAtUptimeMs }
            }
            ensureReaperRunningLocked()
        }
    }

    /** Identity, not an alias, owns the reservation. A late finally must not free a newer open. */
    internal class Slot(val key: String, private val originalHandle: String? = null) {
        // Reserving capacity or reusing an existing session never creates a Binder sink.
        private val newClient = lazy { ShowerSessionClient() }
        val client by newClient
        private var published = false

        fun publish(display: ManagedVirtualDisplay): Boolean = synchronized(lock) {
            if (reservedSlots[key] !== this || key != display.agentId) return false
            if (originalHandle != null &&
                (originalHandle != display.sessionHandle || find(key)?.sessionHandle != originalHandle)
            ) return false
            if (newClient.isInitialized() && client.sessionHandle != null) {
                if (client.sessionHandle != display.sessionHandle) return false
                ShowerController.registerSessionClient(key, client)
            }
            reservedSlots.remove(key)
            registerOrUpdate(display)
            published = true
            true
        }

        suspend fun close() {
            synchronized(lock) { if (reservedSlots[key] === this) reservedSlots.remove(key) }
            if (!published && newClient.isInitialized() && client.sessionHandle != null) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { client.releaseDisplay() }
            }
        }
    }

    internal fun reserveExisting(key: String, sessionHandle: String): Slot? = synchronized(lock) {
        val item = find(key) ?: return null
        if (item.sessionHandle != sessionHandle || item.isBusy || key in reservedSlots || key in evictingAgentIds) return null
        cancelAutoFinish(key)
        Slot(key, sessionHandle).also { reservedSlots[key] = it }
    }

    internal suspend fun reserveSlot(
        requestingAgentId: String,
        onEvict: suspend (ManagedVirtualDisplay) -> Unit,
    ): Slot? {
        val key = normalizeAgentId(requestingAgentId)
        val slot = Slot(key)
        val victim = synchronized(lock) {
            val current = _displays.value
            if (key in reservedSlots || key in evictingAgentIds) return null
            if (current.any { it.agentId == key && it.isBusy }) return null
            val openings = reservedSlots.keys.count { k -> current.none { it.agentId == k } }
            if (current.any { it.agentId == key } || current.size + openings < MAX_VIRTUAL_DISPLAYS) {
                cancelAutoFinish(key)
                reservedSlots[key] = slot
                return slot
            }
            val item = current.filter {
                !it.isBusy && it.agentId !in evictingAgentIds && it.agentId !in reservedSlots &&
                    PhoneAutomationCoordinator.findActiveRunForAgent(it.agentId) == null
            }.minByOrNull { it.lastActiveAtUptimeMs } ?: return null
            evictingAgentIds.add(item.agentId)
            reservedSlots[key] = slot
            item
        }
        try {
            onEvict(victim)
            removeEntry(victim.agentId, victim.sessionHandle)
            return slot
        } catch (failure: Throwable) {
            slot.close()
            throw failure
        } finally {
            synchronized(lock) { evictingAgentIds.remove(victim.agentId) }
        }
    }

    fun markRunActive(
        agentId: String,
        runId: String,
        packageName: String? = null,
        appLabel: String? = null,
    ) {
        val key = normalizeAgentId(agentId)
        cancelAutoFinish(key)
        val now = safeUptimeMillis()
        _displays.update { list ->
            list.map { item ->
                if (item.agentId == key) {
                    item.copy(
                        activeRunId = runId,
                        packageName = packageName?.takeIf { it.isNotBlank() } ?: item.packageName,
                        appLabel = appLabel?.takeIf { it.isNotBlank() } ?: item.appLabel,
                        lastOutcomeSuccess = null,
                        lastOutcomeSummary = null,
                        autoDockRemainingSec = null,
                        autoDestroyPending = false,
                        lastActiveAtUptimeMs = now,
                    )
                } else item
            }
        }
    }

    fun markRunFinished(
        agentId: String,
        runId: String,
        success: Boolean,
        summary: String,
    ): Boolean = synchronized(lock) {
        val key = normalizeAgentId(agentId)
        if (find(key)?.activeRunId != runId) return false
        val now = safeUptimeMillis()
        _displays.update { list ->
            list.map { item ->
                if (item.agentId == key && item.activeRunId == runId) {
                    item.copy(
                        activeRunId = null,
                        lastOutcomeSuccess = success,
                        lastOutcomeSummary = SafeAutomationEvent.redactSensitiveText(summary, 120),
                        lastActiveAtUptimeMs = now,
                    )
                } else item
            }
        }
        true
    }

    /**
     * 虚拟屏 AI 任务结束收口：写入结果摘要，并按用户偏好触发默认 3 秒自动收起 / 自动销毁 / 保持待命。
     */
    fun onVirtualTaskFinished(
        context: Context,
        agentId: String,
        runId: String,
        success: Boolean,
        summary: String,
    ) {
        bindAppContext(context)
        val key = normalizeAgentId(agentId)
        val behavior = runCatching {
            DisplayPreferencesManager.getInstance(context).getScreenControlFinishBehavior()
        }.getOrDefault(ScreenControlFinishBehavior.AUTO_DOCK)
        synchronized(lock) {
            if (!markRunFinished(key, runId, success, summary)) return
            when (behavior) {
                ScreenControlFinishBehavior.KEEP_OPEN -> cancelAutoFinish(key)
                ScreenControlFinishBehavior.AUTO_DOCK -> scheduleAutoFinishCountdown(context, key, 3, false)
                ScreenControlFinishBehavior.AUTO_DESTROY -> scheduleAutoFinishCountdown(context, key, 2, true)
            }
        }
    }

    internal fun scheduleAutoFinishCountdown(
        context: Context?,
        agentId: String,
        seconds: Int,
        destroyOnZero: Boolean,
        stepDelayMs: Long = 1_000L,
    ): Job? = synchronized(lock) {
        val key = normalizeAgentId(agentId)
        val target = find(key) ?: return null
        if (target.isBusy || key in reservedSlots || key in evictingAgentIds) return null
        cancelAutoFinish(key)
        if (!destroyOnZero && target.isDocked) return null

        // Publish the job before its first tick. An old coroutine must never clear a
        // replacement's countdown or act on the next window reusing this alias.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext[Job]
            for (remaining in seconds.coerceIn(1, 10) downTo 0) {
                val closing = synchronized(lock) {
                    if (autoFinishJobs[key] !== owner) return@launch
                    val current = find(key)
                    if (current == null || current.sessionHandle != target.sessionHandle ||
                        current.isBusy || key in reservedSlots || key in evictingAgentIds ||
                        !destroyOnZero && current.isDocked
                    ) {
                        autoFinishJobs.remove(key)
                        clearCountdownState(key)
                        return@launch
                    }
                    if (remaining > 0) {
                        _displays.update { list ->
                            list.map { item ->
                                if (item.agentId == key) item.copy(
                                    autoDockRemainingSec = remaining, autoDestroyPending = destroyOnZero,
                                ) else item
                            }
                        }
                        null
                    } else {
                        autoFinishJobs.remove(key)
                        if (destroyOnZero) claimClosing(key, target.sessionHandle)
                        else {
                            dockDisplay(context ?: appContextRef, key)
                            null
                        }
                    }
                }
                if (closing != null) {
                    stopAndHide(closing)
                    releaseClosing(closing)
                }
                if (remaining > 0) delay(stepDelayMs)
            }
        }
        autoFinishJobs[key] = job
        job.start()
        job
    }

    /** Keeping an old card must not cancel the new occupant's countdown. */
    fun cancelAutoFinish(agentId: String, expectedHandle: String? = null) = synchronized(lock) {
        val key = normalizeAgentId(agentId)
        if (expectedHandle != null && find(key)?.sessionHandle != expectedHandle) return@synchronized
        autoFinishJobs.remove(key)?.cancel()
        clearCountdownState(key)
    }

    private fun clearCountdownState(key: String) {
        _displays.update { list ->
            list.map { item ->
                if (item.agentId == key && (item.autoDockRemainingSec != null || item.autoDestroyPending)) {
                    item.copy(autoDockRemainingSec = null, autoDestroyPending = false)
                } else item
            }
        }
    }

    fun updateAppInfo(agentId: String, packageName: String?, appLabel: String?) {
        val key = normalizeAgentId(agentId)
        val now = safeUptimeMillis()
        _displays.update { list ->
            list.map { item ->
                if (item.agentId == key) {
                    item.copy(
                        packageName = packageName?.takeIf { it.isNotBlank() } ?: item.packageName,
                        appLabel = appLabel?.takeIf { it.isNotBlank() } ?: item.appLabel,
                        lastActiveAtUptimeMs = now,
                    )
                } else item
            }
        }
    }

    fun touchActivity(agentId: String) {
        val key = normalizeAgentId(agentId)
        cancelAutoFinish(key)
        val now = safeUptimeMillis()
        _displays.update { list ->
            list.map { item ->
                if (item.agentId == key) item.copy(lastActiveAtUptimeMs = now) else item
            }
        }
    }

    /**
     * 单焦点小窗策略：把指定虚拟屏切到前台展示，自动收起其他正在浮窗展示的虚拟屏（停流省电、绝不叠罗汉）。
     */
    fun focusFloatingDisplay(context: Context, agentId: String) {
        bindAppContext(context)
        val key = normalizeAgentId(agentId)
        val target = find(key) ?: return
        cancelAutoFinish(key, target.sessionHandle)
        val othersToDock = _displays.value.filter { it.agentId != key && it.isFocusedFloating }
        othersToDock.forEach { other ->
            runCatching {
                VirtualDisplayOverlay.getInstance(context, other.agentId).collapseToDockedQuietly()
            }
        }
        val now = safeUptimeMillis()
        _displays.update { list ->
            list.map { item ->
                if (item.agentId == key) {
                    item.copy(isFocusedFloating = true, isDocked = false, lastActiveAtUptimeMs = now)
                } else {
                    item.copy(isFocusedFloating = false, isDocked = true)
                }
            }
        }
        runCatching {
            VirtualDisplayOverlay.getInstance(context, key).show(target.displayId)
        }
    }

    fun markFocusedStateOnly(agentId: String) {
        val key = normalizeAgentId(agentId)
        val now = safeUptimeMillis()
        _displays.update { list ->
            list.map { item ->
                if (item.agentId == key) {
                    item.copy(isFocusedFloating = true, isDocked = false, lastActiveAtUptimeMs = now)
                } else {
                    item.copy(isFocusedFloating = false, isDocked = true)
                }
            }
        }
    }

    fun dockDisplay(context: Context?, agentId: String) {
        val key = normalizeAgentId(agentId)
        cancelAutoFinish(key)
        val now = safeUptimeMillis()
        _displays.update { list ->
            list.map { item ->
                if (item.agentId == key) {
                    item.copy(
                        isFocusedFloating = false,
                        isDocked = true,
                        autoDockRemainingSec = null,
                        autoDestroyPending = false,
                        lastActiveAtUptimeMs = now,
                    )
                } else item
            }
        }
        context?.let { ctx ->
            runCatching { VirtualDisplayOverlay.getInstance(ctx, key).collapseToDockedQuietly() }
        }
    }

    fun removeEntry(agentId: String, expectedSessionHandle: String? = null, expectedRunId: String? = null): Boolean {
        val key = normalizeAgentId(agentId)
        return synchronized(lock) {
            val existing = _displays.value.firstOrNull { it.agentId == key } ?: return false
            if (expectedSessionHandle != null && existing.sessionHandle != expectedSessionHandle) return false
            if (expectedRunId != null && existing.activeRunId != null && existing.activeRunId != expectedRunId) return false
            autoFinishJobs.remove(key)?.cancel()
            _displays.update { list -> list.filterNot { it.agentId == key } }
            true
        }
    }

    /**
     * 彻底销毁单个虚拟屏（停止关联任务、关闭悬浮窗、按精确 sessionHandle 释放 Shower 底层 VirtualDisplay）。
     */
    fun destroyDisplay(
        context: Context?,
        agentId: String,
        expectedHandle: String? = null,
        onDone: ((Boolean) -> Unit)? = null,
    ) {
        context?.let(::bindAppContext)
        val key = normalizeAgentId(agentId)
        val item = synchronized(lock) { claimClosing(key, expectedHandle) }
        if (item == null) {
            onDone?.invoke(false)
            return
        }
        stopAndHide(item)
        scope.launch {
            val released = releaseClosing(item)
            onDone?.invoke(released)
        }
    }

    /** Must hold lock. Remove ownership before touching the overlay or the Binder. */
    private fun claimClosing(key: String, expectedHandle: String?): ManagedVirtualDisplay? {
        val existing = find(key) ?: return null
        if (key in evictingAgentIds || !removeEntry(key, expectedHandle ?: existing.sessionHandle)) return null
        reservedSlots.remove(key)
        evictingAgentIds.add(key)
        return existing
    }

    private fun stopAndHide(item: ManagedVirtualDisplay) {
        item.activeRunId?.let { rid ->
            PhoneAutomationCoordinator.stop(rid, StopReason.USER_STOPPED)
            PhoneAgentJobRegistry.cancelRun(rid, "用户关闭并销毁虚拟屏")
        }
        runCatching { VirtualDisplayOverlay.hide(item.agentId, cancelAutomation = false) }
    }

    private suspend fun releaseClosing(item: ManagedVirtualDisplay): Boolean = try {
        releaseUnderlyingDisplay(item.agentId, item.sessionHandle)
    } finally {
        synchronized(lock) { evictingAgentIds.remove(item.agentId) }
    }

    /**
     * 一键关闭并销毁全部存活虚拟屏，逐屏释放后回调真实成功/失败计数，避免发出指令即误报已完成。
     */
    fun destroyAllDisplays(
        context: Context? = null,
        onDone: (() -> Unit)? = null,
    ) {
        destroyAllDisplaysWithReport(context) { _, _ -> onDone?.invoke() }
    }

    fun destroyAllDisplaysWithReport(
        context: Context? = null,
        onComplete: ((destroyedCount: Int, failedCount: Int) -> Unit)? = null,
    ) {
        context?.let(::bindAppContext)
        val snapshot = synchronized(lock) {
            val cur = _displays.value.filterNot { it.agentId in evictingAgentIds }
            cur.forEach { evictingAgentIds.add(it.agentId) }
            autoFinishJobs.values.forEach { it.cancel() }
            autoFinishJobs.clear()
            reservedSlots.clear()
            _displays.value = emptyList()
            cur
        }
        snapshot.forEach(::stopAndHide)
        scope.launch {
            var destroyed = 0
            var failed = 0
            for (item in snapshot) {
                val ok = releaseClosing(item)
                if (ok) destroyed++ else failed++
            }
            onComplete?.invoke(destroyed, failed)
        }
    }

    /**
     * 将虚拟屏内应用移回主屏并销毁该虚拟屏。
     */
    fun moveDisplayToMainAndDestroy(
        context: Context,
        agentId: String,
        expectedHandle: String? = null,
        onComplete: ((Boolean, String) -> Unit)? = null,
    ) {
        bindAppContext(context)
        val key = normalizeAgentId(agentId)
        val item = find(key)
        if (item == null || expectedHandle != null && item.sessionHandle != expectedHandle) {
            onComplete?.invoke(false, "未找到对应的存活虚拟屏")
            return
        }
        if (item.activeRunId != null) {
            PhoneAutomationCoordinator.requestMoveTaskToMain(item.activeRunId) { result ->
                // The coordinator owns cleanup for an active run. A second destruction by alias
                // could close the next window after a successful handover.
                onComplete?.invoke(result.success, result.message)
            }
            return
        }
        val reservation = reserveExisting(key, item.sessionHandle)
        if (reservation == null) {
            onComplete?.invoke(false, "小窗正在切换任务或已关闭。")
            return
        }
        val holder = ScreenLeaseManager.LeaseHolder(
            PhoneAutomationCoordinator.newRunId(), "move:$key", item.packageName, safeUptimeMillis(),
        )
        scope.launch {
            try {
                val target = ScreenTarget.Hosted(item.sessionHandle, item.serverEpoch, item.displayId)
                if (ScreenLeaseManager.acquirePairOrdered(ScreenTarget.Primary, target, holder) != null) {
                    onComplete?.invoke(false, "主屏或小窗正由其他任务控制，未移动应用。")
                    return@launch
                }
                val sessionClient = ShowerController.getSessionClient(key)?.takeIf { it.sessionHandle == item.sessionHandle }
                val pkg = item.packageName
                val moved = if (!pkg.isNullOrBlank() && (sessionClient != null || item.sessionHandle.startsWith("legacy_"))) {
                    BackgroundAppTaskManager.moveVerifiedTaskToMain(
                        context, item.displayId, expectedTaskId = null, expectedPackage = pkg, client = sessionClient,
                    ).success
                } else false
                if (moved) {
                    val closing = synchronized(lock) { claimClosing(key, item.sessionHandle) }
                    val released = if (closing != null) {
                        stopAndHide(closing)
                        releaseClosing(closing)
                    } else false
                    val msg = if (released) "已将 ${item.displayTitle} 移回主屏并销毁虚拟屏"
                        else "应用已移回主屏，小窗释放尚未确认。"
                    onComplete?.invoke(released, msg)
                } else {
                    onComplete?.invoke(false, "无法确认目标应用已移回主屏，未销毁小窗。")
                }
            } finally {
                ScreenLeaseManager.releaseAll(holder.runId)
                reservation.close()
            }
        }
    }

    /**
     * 协程挂起版小窗应用启动（供原生 AI 控屏插件与 UI 启动器共用）。
     */
    suspend fun launchAppInVirtualDisplaySuspend(
        context: Context,
        packageName: String,
        appLabel: String,
        targetAgentId: String? = null,
    ): Pair<Boolean, String> {
        bindAppContext(context)
        val pkg = packageName.trim()
        val label = appLabel.trim().ifEmpty { pkg }
        if (pkg.isEmpty()) {
            return false to "应用包名为空，无法启动"
        }
        val normalizedTarget = targetAgentId?.trim()?.takeIf { it.isNotEmpty() }?.let(::normalizeAgentId)
        val existingRecord = normalizedTarget?.let(::find)
        val existingClient = normalizedTarget?.let { ShowerController.getSessionClient(it) }?.takeIf { it.isAlive() }

        if (normalizedTarget != null && existingRecord != null && existingClient != null) {
            if (existingRecord.isBusy || PhoneAutomationCoordinator.findActiveRunForAgent(normalizedTarget) != null) {
                return false to "小窗 #${existingRecord.displayId} 正在执行控屏任务，请先停止或等待完成后再切换应用"
            }
            val reservation = reserveExisting(normalizedTarget, existingRecord.sessionHandle)
                ?: return false to "小窗正在切换任务或已关闭。"
            try {
                if (existingClient.sessionHandle != existingRecord.sessionHandle) return false to "小窗已更换，未启动应用。"
                val launched = existingClient.launchAppVerified(pkg, "resume", 4_500L)
                val ok = launched != null && launched.optString("status") == "READY"
                if (existingClient.sessionHandle != existingRecord.sessionHandle ||
                    find(normalizedTarget)?.sessionHandle != existingRecord.sessionHandle
                ) return false to "切换应用期间小窗已关闭。"
                if (!ok) {
                    return false to (launched?.optString("message").orEmpty().ifBlank { "无法确认当前小窗中的应用已启动。" })
                }
                runCatching { DisplayPreferencesManager.getInstance(context).recordSmallWindowRecentApp(pkg) }
                updateAppInfo(normalizedTarget, pkg, label)
                runCatching {
                    VirtualDisplayOverlay.getInstance(context, normalizedTarget).updateCurrentAppPackageName(pkg)
                }
                focusFloatingDisplay(context, normalizedTarget)
                delay(120L)
                runCatching { ShowerController.requestSyncFrame(normalizedTarget) }
                return true to "已在小窗 #${existingRecord.displayId} 中打开「$label」"
            } finally {
                reservation.close()
            }
        }

        if (normalizedTarget != null) return false to "指定小窗不可用，请重新选择窗口。"

        // 创建新小窗并立即启动应用
        val agentId = "app_${java.util.UUID.randomUUID().toString().take(12)}"
        val slot = reserveSlot(agentId) { victim ->
            releaseUnderlyingDisplay(victim.agentId, expectedSessionHandle = victim.sessionHandle)
            runCatching { VirtualDisplayOverlay.hide(victim.agentId, cancelAutomation = false) }
        }
        if (slot == null) {
            return false to "已有 $MAX_VIRTUAL_DISPLAYS 个小窗正在执行任务，请先停止或销毁其中一个。"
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
            val spec = computeFreeformVirtualDisplaySpec(physW, physH, context.resources.displayMetrics.densityDpi)
            val bitrate = runCatching {
                DisplayPreferencesManager.getInstance(context).getVirtualDisplayBitrateKbps()
            }.getOrDefault(3000)

            val sessionClient = slot.client
            val opened = sessionClient.openDisplay(context, spec.width, spec.height, spec.dpi, bitrate, "launcher:$agentId")
            if (opened == null || !opened.ok || opened.displayId <= 0) {
                val msg = opened?.message?.ifBlank { "创建小窗失败，请检查 Shizuku 或 Root 授权状态。" }
                    ?: "无法连接小窗后台服务，请确认 Shizuku 或 Root 已授权。"
                return false to msg
            }
            val hasTree = (opened.capabilitiesBitmask and IShowerSession.CAP_SEMANTIC_TREE) != 0L
            if (!slot.publish(
                ManagedVirtualDisplay(
                    agentId = agentId,
                    displayId = opened.displayId,
                    sessionHandle = opened.sessionHandle,
                    serverEpoch = opened.serverEpoch,
                    width = opened.width,
                    height = opened.height,
                    supportsSemanticTree = hasTree,
                    packageName = pkg,
                    appLabel = label,
                    isFocusedFloating = true,
                    isDocked = false,
                ),
            )) return false to "小窗创建已取消。"
            runCatching {
                VirtualDisplayOverlay.getInstance(context, agentId).updateCurrentAppPackageName(pkg)
            }
            focusFloatingDisplay(context, agentId)

            val launchRes = sessionClient.launchAppVerified(pkg, "resume", 4_500L)
            val launchOk = launchRes != null && launchRes.optString("status") == "READY"
            if (!launchOk) {
                return false to "小窗已创建，但未能确认目标应用已启动，请查看窗口。"
            }
            runCatching { DisplayPreferencesManager.getInstance(context).recordSmallWindowRecentApp(pkg) }
            // 静态应用（计算器/设置）启动后主动补一帧同步关键帧，消除首帧黑屏延迟
            delay(120L)
            runCatching { ShowerController.requestSyncFrame(agentId) }
            return true to "已在小窗 #${opened.displayId} 中打开「$label」"
        } finally {
            slot.close()
        }
    }

    /**
     * 在新建或已有独立小窗中直接启动指定应用（彻底替代无意义的黑屏空白小窗）。
     */
    fun launchAppInVirtualDisplay(
        context: Context,
        packageName: String,
        appLabel: String,
        targetAgentId: String? = null,
        onResult: (Boolean, String) -> Unit,
    ) {
        bindAppContext(context)
        scope.launch {
            val (ok, msg) = launchAppInVirtualDisplaySuspend(context, packageName, appLabel, targetAgentId)
            onResult(ok, msg)
        }
    }

    /**
     * 一键重启底层小窗后台服务（清理异常僵尸会话并重新拉起 Shower 守护进程）。
     */
    fun restartShowerService(
        context: Context,
        onResult: (Boolean, String) -> Unit,
    ) {
        bindAppContext(context)
        scope.launch {
            val failed = kotlinx.coroutines.suspendCancellableCoroutine<Int> { cont ->
                destroyAllDisplaysWithReport(context) { _, pending ->
                    if (cont.isActive) cont.resumeWith(Result.success(pending))
                }
            }
            if (!runCatching { ShowerServerManager.stopServer() }.getOrDefault(false)) {
                onResult(false, "未确认旧服务已停止，请检查 Shizuku 或 Root 权限。")
                return@launch
            }
            val ok = runCatching { ShowerServerManager.ensureServerStarted(context) }.getOrDefault(false)
            if (ok) {
                val note = if (failed > 0) "（重启前 $failed 个小窗未确认释放）" else ""
                onResult(true, "小窗后台服务已重启就绪$note")
            } else {
                onResult(false, "重启失败，请确认 Shizuku 或 Root 权限已授权")
            }
        }
    }

    /**
     * 供用户手动打开一个待命小窗（窗口内嵌应用启动面板，不会呈现纯黑空窗）。
     */
    fun openBlankVirtualDisplay(
        context: Context,
        onResult: (Boolean, String) -> Unit,
    ) {
        bindAppContext(context)
        scope.launch {
            val agentId = "manual_${java.util.UUID.randomUUID().toString().take(12)}"
            val slot = reserveSlot(agentId) { victim ->
                releaseUnderlyingDisplay(victim.agentId, expectedSessionHandle = victim.sessionHandle)
                runCatching { VirtualDisplayOverlay.hide(victim.agentId, cancelAutomation = false) }
            }
            if (slot == null) {
                onResult(false, "已有 $MAX_VIRTUAL_DISPLAYS 个小窗正在执行任务，请先停止或关闭其中一个。")
                return@launch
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
                val spec = computeFreeformVirtualDisplaySpec(physW, physH, context.resources.displayMetrics.densityDpi)
                val bitrate = runCatching {
                    DisplayPreferencesManager.getInstance(context).getVirtualDisplayBitrateKbps()
                }.getOrDefault(3000)

                val sessionClient = slot.client
                val opened = sessionClient.openDisplay(context, spec.width, spec.height, spec.dpi, bitrate, "manual:$agentId")
                if (opened == null || !opened.ok || opened.displayId <= 0) {
                    onResult(false, opened?.message?.ifBlank { "创建虚拟屏失败，请检查 Shizuku 或 Root 授权状态。" } ?: "无法连接小窗后台服务。")
                    return@launch
                }
                val hasTree = (opened.capabilitiesBitmask and IShowerSession.CAP_SEMANTIC_TREE) != 0L
                if (!slot.publish(
                    ManagedVirtualDisplay(
                        agentId = agentId,
                        displayId = opened.displayId,
                        sessionHandle = opened.sessionHandle,
                        serverEpoch = opened.serverEpoch,
                        width = opened.width,
                        height = opened.height,
                        supportsSemanticTree = hasTree,
                        appLabel = "选择应用",
                        isFocusedFloating = true,
                        isDocked = false,
                    ),
                )) return@launch onResult(false, "小窗创建已取消。")
                focusFloatingDisplay(context, agentId)
                onResult(true, "已打开独立小窗 #${opened.displayId}")
            } finally {
                slot.close()
            }
        }
    }

    /**
     * 扫描并回收已收起/隐藏且超过 [timeoutMs] 无交互的空闲虚拟屏（纯逻辑可单测）。
     */
    suspend fun reapIdleDisplays(
        nowUptimeMs: Long = safeUptimeMillis(),
        timeoutMs: Long = IDLE_RECLAIM_TIMEOUT_MS,
        onReclaim: suspend (ManagedVirtualDisplay) -> Unit,
    ): List<String> {
        val expired = _displays.value.filter { item ->
            !item.isBusy &&
                item.isDocked &&
                (nowUptimeMs - item.lastActiveAtUptimeMs) >= timeoutMs
        }
        val reclaimedIds = mutableListOf<String>()
        for (item in expired) {
            // Claim only the exact idle snapshot. Focus, reuse, touch or handover invalidates it.
            val claimed = synchronized(lock) {
                _displays.value.contains(item) && item.agentId !in reservedSlots &&
                    claimClosing(item.agentId, item.sessionHandle) != null
            }
            if (!claimed) continue
            try {
                onReclaim(item)
            } finally {
                synchronized(lock) { evictingAgentIds.remove(item.agentId) }
            }
            reclaimedIds += item.agentId
        }
        return reclaimedIds
    }

    private suspend fun releaseUnderlyingDisplay(
        agentId: String,
        expectedSessionHandle: String? = null,
    ): Boolean {
        val sessionClient = ShowerController.removeSessionClientIfHandleMatches(agentId, expectedSessionHandle)
        var ok = false
        if (sessionClient != null) {
            ok = runCatching { sessionClient.releaseDisplay("RELEASE_DISPLAY") }.getOrDefault(false)
        }
        if (expectedSessionHandle?.startsWith("legacy_") == true) {
            val displayId = expectedSessionHandle.substringAfterLast('_').toIntOrNull() ?: return false
            ok = ShowerController.shutdownLegacy(agentId, displayId)
        }
        return ok
    }

    private fun ensureReaperRunningLocked() {
        if (reaperJob?.isActive == true) return
        reaperJob = scope.launch {
            while (isActive) {
                delay(REAPER_INTERVAL_MS)
                if (_displays.value.isEmpty()) break
                reapIdleDisplays { victim ->
                    runCatching { VirtualDisplayOverlay.hide(victim.agentId, cancelAutomation = false) }
                    releaseUnderlyingDisplay(victim.agentId, expectedSessionHandle = victim.sessionHandle)
                }
            }
        }
    }

    internal fun normalizeAgentId(agentId: String): String =
        agentId.trim().ifEmpty { "virtual_default" }

    internal fun clearForTests() {
        reaperJob?.cancel()
        reaperJob = null
        autoFinishJobs.values.forEach { it.cancel() }
        autoFinishJobs.clear()
        synchronized(lock) {
            reservedSlots.clear()
            evictingAgentIds.clear()
        }
        _displays.value = emptyList()
    }
}
