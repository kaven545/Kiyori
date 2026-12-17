package com.kiyori.runtime.tools.agent.session

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.ai.assistance.shower.IShowerSessionV2
import com.ai.assistance.showerclient.ShowerSessionV2Client
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.runtime.tools.agent.BackgroundAppTaskManager
import com.kiyori.runtime.tools.agent.PhoneAgentJobRegistry
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.ShowerServerManager
import com.kiyori.runtime.tools.agent.computeFreeformVirtualDisplaySpec
import com.kiyori.ui.common.displays.VirtualDisplayOverlay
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
    private val _displays = MutableStateFlow<List<ManagedVirtualDisplay>>(emptyList())
    val displays: StateFlow<List<ManagedVirtualDisplay>> = _displays.asStateFlow()

    @Volatile
    private var reaperJob: Job? = null

    @Volatile
    private var appContextRef: Context? = null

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

    fun registerOrUpdate(display: ManagedVirtualDisplay) {
        synchronized(lock) {
            val now = safeUptimeMillis()
            val normalized = display.copy(
                agentId = normalizeAgentId(display.agentId),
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

    /**
     * 在创建全新虚拟屏前检查并发槽位上限（<= 3）：
     * - 未满额直接放行；
     * - 满额时优先驱逐最久未活跃的空闲屏（`activeRunId == null`）；
     * - 若 3 个屏都在执行 AI 任务则拒绝创建，避免显存爆掉。
     */
    suspend fun ensureSlotAvailable(
        requestingAgentId: String,
        onEvict: suspend (ManagedVirtualDisplay) -> Unit,
    ): Boolean {
        val key = normalizeAgentId(requestingAgentId)
        val victim: ManagedVirtualDisplay? = synchronized(lock) {
            val current = _displays.value
            if (current.any { it.agentId == key } || current.size < MAX_VIRTUAL_DISPLAYS) {
                return true
            }
            current.filter { !it.isBusy }
                .minByOrNull { it.lastActiveAtUptimeMs }
        }
        if (victim == null) {
            return false
        }
        runCatching { onEvict(victim) }
        removeEntry(victim.agentId)
        return true
    }

    fun markRunActive(
        agentId: String,
        runId: String,
        packageName: String? = null,
        appLabel: String? = null,
    ) {
        val key = normalizeAgentId(agentId)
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
        val now = safeUptimeMillis()
        _displays.update { list ->
            list.map { item ->
                if (item.agentId == key) {
                    item.copy(isFocusedFloating = false, isDocked = true, lastActiveAtUptimeMs = now)
                } else item
            }
        }
        context?.let { ctx ->
            runCatching { VirtualDisplayOverlay.getInstance(ctx, key).collapseToDockedQuietly() }
        }
    }

    fun removeEntry(agentId: String) {
        val key = normalizeAgentId(agentId)
        _displays.update { list -> list.filterNot { it.agentId == key } }
    }

    /**
     * 彻底销毁单个虚拟屏（停止关联任务、关闭悬浮窗、释放 Shower V2/V1 底层 VirtualDisplay）。
     */
    fun destroyDisplay(context: Context?, agentId: String, onDone: (() -> Unit)? = null) {
        val key = normalizeAgentId(agentId)
        val item = find(key)
        removeEntry(key)

        item?.activeRunId?.let { rid ->
            PhoneAutomationCoordinator.stop(rid, StopReason.USER_STOPPED)
        }
        PhoneAgentJobRegistry.cancelAgent(key, "用户关闭并销毁虚拟屏")
        runCatching { VirtualDisplayOverlay.hide(key, cancelAutomation = false) }

        scope.launch {
            releaseUnderlyingDisplay(key)
            onDone?.invoke()
        }
    }

    /**
     * 一键关闭并销毁全部存活虚拟屏，彻底消除资源残留。
     */
    fun destroyAllDisplays(context: Context? = null, onDone: (() -> Unit)? = null) {
        val snapshot = _displays.value
        _displays.value = emptyList()
        snapshot.forEach { item ->
            item.activeRunId?.let { rid ->
                PhoneAutomationCoordinator.stop(rid, StopReason.USER_STOPPED)
            }
            PhoneAgentJobRegistry.cancelAgent(item.agentId, "批量销毁全部虚拟屏")
            runCatching { VirtualDisplayOverlay.hide(item.agentId, cancelAutomation = false) }
        }
        scope.launch {
            snapshot.forEach { item ->
                releaseUnderlyingDisplay(item.agentId)
            }
            onDone?.invoke()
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
     * 供用户从顶栏小窗管理器手动新建一个空白待命虚拟屏（便于自检权限或提前打开小窗）。
     */
    fun openBlankVirtualDisplay(
        context: Context,
        onResult: (Boolean, String) -> Unit,
    ) {
        bindAppContext(context)
        scope.launch {
            val agentId = "manual_${System.currentTimeMillis() % 10000}"
            val slotOk = ensureSlotAvailable(agentId) { victim ->
                releaseUnderlyingDisplay(victim.agentId)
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
                onResult(false, opened?.message?.ifBlank { "创建虚拟屏失败，请检查 Shizuku 或 Root 授权状态。" } ?: "无法连接 Shower 虚拟屏服务。")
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
                    appLabel = "空白小窗",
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

    private suspend fun releaseUnderlyingDisplay(agentId: String) {
        val v2 = ShowerController.removeV2Client(agentId)
        if (v2 != null) {
            runCatching { v2.releaseDisplay("RELEASE_DISPLAY") }
        }
        runCatching { ShowerController.shutdown(agentId) }
    }

    private fun ensureReaperRunningLocked() {
        if (reaperJob?.isActive == true) return
        reaperJob = scope.launch {
            while (isActive) {
                delay(REAPER_INTERVAL_MS)
                if (_displays.value.isEmpty()) break
                reapIdleDisplays { victim ->
                    runCatching { VirtualDisplayOverlay.hide(victim.agentId, cancelAutomation = false) }
                    releaseUnderlyingDisplay(victim.agentId)
                }
            }
        }
    }

    internal fun normalizeAgentId(agentId: String): String =
        agentId.trim().ifEmpty { "virtual_default" }

    internal fun clearForTests() {
        reaperJob?.cancel()
        reaperJob = null
        _displays.value = emptyList()
    }
}
