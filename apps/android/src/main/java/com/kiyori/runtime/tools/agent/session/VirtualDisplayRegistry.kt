package com.kiyori.runtime.tools.agent.session

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.ai.assistance.shower.IShowerSessionV2
import com.ai.assistance.showerclient.ShowerSessionV2Client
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
    private val reservedSlots = LinkedHashSet<String>()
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
            reservedSlots.remove(normalizedKey)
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

    /** 释放已预留但创建失败的槽位（例如 openDisplay 失败或取消时调用）。 */
    fun releaseSlotReservation(agentId: String) {
        val key = normalizeAgentId(agentId)
        synchronized(lock) {
            reservedSlots.remove(key)
        }
    }

    /**
     * 在创建全新虚拟屏前原子检查并预留并发槽位上限（<= 3）：
     * - 锁内同时计入存活屏与创建中预留槽位，消除两屏并发抢占最后一槽的竞争窗口；
     * - 满额时仅驱逐空闲且无活跃任务、无人工操作中的最久未活跃屏；
     * - 锁外执行异步驱逐 IPC，按精确 sessionHandle 移除受害者，避免误杀同名新屏。
     */
    suspend fun ensureSlotAvailable(
        requestingAgentId: String,
        onEvict: suspend (ManagedVirtualDisplay) -> Unit,
    ): Boolean {
        val key = normalizeAgentId(requestingAgentId)
        val victim: ManagedVirtualDisplay? = synchronized(lock) {
            val current = _displays.value
            if (current.any { it.agentId == key } || reservedSlots.contains(key)) {
                reservedSlots.add(key)
                return true
            }
            val occupied = current.size + reservedSlots.size
            if (occupied < MAX_VIRTUAL_DISPLAYS) {
                reservedSlots.add(key)
                return true
            }
            val candidate = current
                .filter { item ->
                    !item.isBusy &&
                        !evictingAgentIds.contains(item.agentId) &&
                        PhoneAutomationCoordinator.findActiveRunForAgent(item.agentId) == null
                }
                .minByOrNull { it.lastActiveAtUptimeMs }
            if (candidate != null) {
                evictingAgentIds.add(candidate.agentId)
                reservedSlots.add(key)
            }
            candidate
        }
        if (victim == null) {
            return false
        }
        try {
            runCatching { onEvict(victim) }
            removeEntry(victim.agentId, expectedSessionHandle = victim.sessionHandle)
            return true
        } finally {
            synchronized(lock) {
                evictingAgentIds.remove(victim.agentId)
            }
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
    ) {
        val key = normalizeAgentId(agentId)
        val now = safeUptimeMillis()
        _displays.update { list ->
            list.map { item ->
                if (item.agentId == key && (item.activeRunId == null || item.activeRunId == runId)) {
                    item.copy(
                        activeRunId = null,
                        lastOutcomeSuccess = success,
                        lastOutcomeSummary = SafeAutomationEvent.redactSensitiveText(summary, 120),
                        lastActiveAtUptimeMs = now,
                    )
                } else item
            }
        }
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
        markRunFinished(key, runId, success, summary)
        val behavior = runCatching {
            DisplayPreferencesManager.getInstance(context).getScreenControlFinishBehavior()
        }.getOrDefault(ScreenControlFinishBehavior.AUTO_DOCK)
        when (behavior) {
            ScreenControlFinishBehavior.KEEP_OPEN -> cancelAutoFinish(key)
            ScreenControlFinishBehavior.AUTO_DOCK -> {
                val item = find(key) ?: return
                if (!item.isDocked) {
                    scheduleAutoFinishCountdown(context, key, seconds = 3, destroyOnZero = false)
                }
            }
            ScreenControlFinishBehavior.AUTO_DESTROY -> {
                scheduleAutoFinishCountdown(context, key, seconds = 2, destroyOnZero = true)
            }
        }
    }

    internal fun scheduleAutoFinishCountdown(
        context: Context?,
        agentId: String,
        seconds: Int,
        destroyOnZero: Boolean,
        stepDelayMs: Long = 1_000L,
    ) {
        val key = normalizeAgentId(agentId)
        autoFinishJobs.remove(key)?.cancel()
        val total = seconds.coerceIn(1, 10)
        val job = scope.launch {
            for (rem in total downTo 1) {
                val current = find(key)
                if (current == null || current.isBusy || (!destroyOnZero && current.isDocked)) {
                    clearCountdownState(key)
                    return@launch
                }
                _displays.update { list ->
                    list.map { item ->
                        if (item.agentId == key) {
                            item.copy(autoDockRemainingSec = rem, autoDestroyPending = destroyOnZero)
                        } else item
                    }
                }
                delay(stepDelayMs)
            }
            val latest = find(key)
            clearCountdownState(key)
            if (latest == null || latest.isBusy) return@launch
            if (destroyOnZero) {
                destroyDisplay(context ?: appContextRef, key)
            } else if (!latest.isDocked) {
                dockDisplay(context ?: appContextRef, key)
            }
        }
        autoFinishJobs[key] = job
    }

    /** 取消当前小窗的自动收起/销毁倒计时（用户点击「保持」或直接触摸小窗时立即触发）。 */
    fun cancelAutoFinish(agentId: String) {
        val key = normalizeAgentId(agentId)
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

    fun removeEntry(agentId: String, expectedSessionHandle: String? = null) {
        val key = normalizeAgentId(agentId)
        synchronized(lock) {
            val existing = _displays.value.firstOrNull { it.agentId == key }
            if (expectedSessionHandle != null && existing != null && existing.sessionHandle != expectedSessionHandle) {
                return
            }
            autoFinishJobs.remove(key)?.cancel()
            reservedSlots.remove(key)
            _displays.update { list ->
                list.filterNot { item ->
                    item.agentId == key && (expectedSessionHandle == null || item.sessionHandle == expectedSessionHandle)
                }
            }
        }
    }

    /**
     * 彻底销毁单个虚拟屏（停止关联任务、关闭悬浮窗、按精确 sessionHandle 释放 Shower V2/V1 底层 VirtualDisplay）。
     */
    fun destroyDisplay(context: Context?, agentId: String, onDone: (() -> Unit)? = null) {
        val key = normalizeAgentId(agentId)
        val item = find(key)
        val expectedHandle = item?.sessionHandle
        removeEntry(key, expectedSessionHandle = expectedHandle)

        item?.activeRunId?.let { rid ->
            PhoneAutomationCoordinator.stop(rid, StopReason.USER_STOPPED)
        }
        PhoneAgentJobRegistry.cancelAgent(key, "用户关闭并销毁虚拟屏")
        runCatching { VirtualDisplayOverlay.hide(key, cancelAutomation = false) }

        scope.launch {
            releaseUnderlyingDisplay(key, expectedSessionHandle = expectedHandle)
            onDone?.invoke()
        }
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
        val snapshot = synchronized(lock) {
            val cur = _displays.value
            autoFinishJobs.values.forEach { it.cancel() }
            autoFinishJobs.clear()
            reservedSlots.clear()
            _displays.value = emptyList()
            cur
        }
        snapshot.forEach { item ->
            item.activeRunId?.let { rid ->
                PhoneAutomationCoordinator.stop(rid, StopReason.USER_STOPPED)
            }
            PhoneAgentJobRegistry.cancelAgent(item.agentId, "批量销毁全部虚拟屏")
            runCatching { VirtualDisplayOverlay.hide(item.agentId, cancelAutomation = false) }
        }
        scope.launch {
            var destroyed = 0
            var failed = 0
            for (item in snapshot) {
                val ok = releaseUnderlyingDisplay(item.agentId, expectedSessionHandle = item.sessionHandle)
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
        onComplete: ((Boolean, String) -> Unit)? = null,
    ) {
        bindAppContext(context)
        val key = normalizeAgentId(agentId)
        val item = find(key)
        if (item == null) {
            onComplete?.invoke(false, "未找到对应的存活虚拟屏")
            return
        }
        if (item.activeRunId != null) {
            PhoneAutomationCoordinator.requestMoveTaskToMain(item.activeRunId) { res ->
                if (res.success) {
                    destroyDisplay(context, key)
                }
                onComplete?.invoke(res.success, res.message)
            }
            return
        }
        scope.launch {
            val v2 = ShowerController.getV2Client(key)
            var moved = false
            val pkg = item.packageName
            if (!pkg.isNullOrBlank()) {
                val running = BackgroundAppTaskManager.findRunningTask(context, pkg)
                val taskId = running?.takeIf { it.displayId == item.displayId }?.taskId
                if (taskId != null && taskId > 0) {
                    moved = if (v2 != null) {
                        v2.moveTaskVerified(taskId, 0, pkg, 0)?.optBoolean("success", false) == true
                    } else {
                        BackgroundAppTaskManager.moveVerifiedTaskToMain(context, item.displayId, taskId, pkg).success
                    }
                }
            }
            if (!moved) {
                moved = BackgroundAppTaskManager.moveDisplayTopTaskToMain(context, item.displayId)
            }
            if (moved) {
                destroyDisplay(context, key)
                onComplete?.invoke(true, "已将 ${item.displayTitle} 移回主屏并销毁虚拟屏")
            } else {
                onComplete?.invoke(false, "当前虚拟屏内没有可移回主屏的应用窗口")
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
        val existingV2 = normalizedTarget?.let { ShowerController.getV2Client(it) }?.takeIf { it.isAlive() }

        if (normalizedTarget != null && existingRecord != null && existingV2 != null) {
            if (existingRecord.isBusy || PhoneAutomationCoordinator.findActiveRunForAgent(normalizedTarget) != null) {
                return false to "小窗 #${existingRecord.displayId} 正在执行控屏任务，请先停止或等待完成后再切换应用"
            }
            cancelAutoFinish(normalizedTarget)
            val launched = existingV2.launchAppVerified(pkg, "resume", 4_500L)
            val ok = launched != null && launched.optString("status") == "READY"
            if (!ok) {
                val fallbackOk = runCatching { ShowerController.launchApp(normalizedTarget, pkg) }.getOrDefault(false)
                if (!fallbackOk) {
                    val reason = launched?.optString("message").orEmpty().ifBlank { "无法在当前小窗中启动「$label」" }
                    return false to reason
                }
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
        }

        // 创建新小窗并立即启动应用
        val agentId = "app_${System.currentTimeMillis() % 100000}"
        val slotOk = ensureSlotAvailable(agentId) { victim ->
            releaseUnderlyingDisplay(victim.agentId, expectedSessionHandle = victim.sessionHandle)
            runCatching { VirtualDisplayOverlay.hide(victim.agentId, cancelAutomation = false) }
        }
        if (!slotOk) {
            return false to "已有 $MAX_VIRTUAL_DISPLAYS 个小窗正在执行任务，请先停止或销毁其中一个。"
        }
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

        val v2 = ShowerSessionV2Client()
        val opened = v2.openDisplay(context, spec.width, spec.height, spec.dpi, bitrate, "launcher:$agentId")
        if (opened == null || !opened.ok || opened.displayId <= 0) {
            releaseSlotReservation(agentId)
            val msg = opened?.message?.ifBlank { "创建小窗失败，请检查 Shizuku 或 Root 授权状态。" }
                ?: "无法连接小窗后台服务，请确认 Shizuku 或 Root 已授权。"
            return false to msg
        }
        ShowerController.registerV2Client(agentId, v2)
        val hasTree = (opened.capabilitiesBitmask and IShowerSessionV2.CAP_SEMANTIC_TREE) != 0L
        registerOrUpdate(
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
        )
        runCatching {
            VirtualDisplayOverlay.getInstance(context, agentId).updateCurrentAppPackageName(pkg)
        }
        focusFloatingDisplay(context, agentId)

        val launchRes = v2.launchAppVerified(pkg, "resume", 4_500L)
        val launchOk = launchRes != null && launchRes.optString("status") == "READY"
        if (!launchOk) {
            runCatching { ShowerController.launchApp(agentId, pkg) }
        }
        runCatching { DisplayPreferencesManager.getInstance(context).recordSmallWindowRecentApp(pkg) }
        // 静态应用（计算器/设置）启动后主动补一帧同步关键帧，消除首帧黑屏延迟
        delay(120L)
        runCatching { ShowerController.requestSyncFrame(agentId) }
        return true to "已在小窗 #${opened.displayId} 中打开「$label」"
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
            destroyAllDisplays(context)
            runCatching { ShowerServerManager.stopServer() }
            delay(250L)
            val ok = runCatching { ShowerServerManager.ensureServerStarted(context) }.getOrDefault(false)
            if (ok) {
                onResult(true, "小窗后台服务已重启就绪")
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
            val agentId = "manual_${System.currentTimeMillis() % 10000}"
            val slotOk = ensureSlotAvailable(agentId) { victim ->
                releaseUnderlyingDisplay(victim.agentId, expectedSessionHandle = victim.sessionHandle)
                runCatching { VirtualDisplayOverlay.hide(victim.agentId, cancelAutomation = false) }
            }
            if (!slotOk) {
                onResult(false, "已有 $MAX_VIRTUAL_DISPLAYS 个小窗正在执行任务，请先停止或关闭其中一个。")
                return@launch
            }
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

            val v2 = ShowerSessionV2Client()
            val opened = v2.openDisplay(context, spec.width, spec.height, spec.dpi, bitrate, "manual:$agentId")
            if (opened == null || !opened.ok || opened.displayId <= 0) {
                releaseSlotReservation(agentId)
                onResult(false, opened?.message?.ifBlank { "创建虚拟屏失败，请检查 Shizuku 或 Root 授权状态。" } ?: "无法连接小窗后台服务。")
                return@launch
            }
            ShowerController.registerV2Client(agentId, v2)
            val hasTree = (opened.capabilitiesBitmask and IShowerSessionV2.CAP_SEMANTIC_TREE) != 0L
            registerOrUpdate(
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
            )
            focusFloatingDisplay(context, agentId)
            onResult(true, "已打开独立小窗 #${opened.displayId}")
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
            runCatching { onReclaim(item) }
            removeEntry(item.agentId)
            reclaimedIds += item.agentId
        }
        return reclaimedIds
    }

    private suspend fun releaseUnderlyingDisplay(
        agentId: String,
        expectedSessionHandle: String? = null,
    ): Boolean {
        val v2 = ShowerController.removeV2ClientIfHandleMatches(agentId, expectedSessionHandle)
        var ok = true
        if (v2 != null) {
            ok = runCatching { v2.releaseDisplay("RELEASE_DISPLAY") }.getOrDefault(false)
        }
        if (expectedSessionHandle.isNullOrBlank() || ShowerController.getV2Client(agentId) == null) {
            runCatching { ShowerController.shutdown(agentId) }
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
