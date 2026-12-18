package com.kiyori.runtime.extensions.plugins.subagent

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.PromptFunctionType
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentApprovalMode
import com.kiyori.data.agent.SubagentChatUsageSnapshot
import com.kiyori.runtime.config.SystemToolPrompts
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.data.agent.SubagentBusyReason
import com.kiyori.data.agent.SubagentLivePhase
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentModelRoute
import com.kiyori.data.agent.SubagentOnBusyPolicy
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.data.agent.SubagentRepository
import com.kiyori.data.agent.SubagentRunStatus
import com.kiyori.data.agent.SubagentSessionEntity
import com.kiyori.data.agent.SubagentSpawnType
import com.kiyori.data.agent.serializeToolNameListJson
import com.kiyori.data.audit.ConversationAuditEventRequest
import com.kiyori.data.audit.ConversationAuditPayloadInput
import com.kiyori.data.audit.ConversationAuditRepository
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.services.ChatServiceCore
import com.kiyori.platform.services.core.ChatTurnSubmissionReceipt
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.storage.WorkspaceEnvironment
import com.kiyori.platform.util.ChatUtils
import com.kiyori.runtime.api.chat.ChatRuntimeHolder
import com.kiyori.runtime.api.chat.ChatRuntimeSlot
import com.kiyori.runtime.tools.ToolExecutionLimits
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

enum class SubagentApprovalDecision {
    ALLOW,
    ALWAYS_ALLOW,
    DENY,
}

data class PendingSubagentApproval(
    val requestId: String,
    val childChatId: String,
    val rootChatId: String,
    val taskLabel: String,
    val tool: AITool,
    val operationDescription: String,
    val createdAt: Long = System.currentTimeMillis(),
)

data class ResolvedSubagentModelOption(
    val route: SubagentModelRoute,
    val configName: String,
    val modelName: String,
    val providerName: String,
    val available: Boolean,
)

data class SubagentEffectivePolicy(
    val profile: SubagentPermissionProfile,
    val approvalMode: SubagentApprovalMode,
    val allowedTools: Set<String> = emptySet(),
    val deniedTools: Set<String> = emptySet(),
    val allowDelegation: Boolean = false,
    val workspacePath: String? = null,
    val workspaceEnv: String? = null,
    val askWritesOnlyReadExempt: Boolean = false,
)

/**
 * 携带结构化繁忙诊断码的异常，供 `SubagentTools.executeMessage` 投影精确冲突原因。
 */
internal class SubagentBusyException(
    val subagentId: String,
    val currentStatus: String,
    val busyReason: SubagentBusyReason,
    message: String,
) : IllegalStateException(message)

/** 核心发送在独立 scope 受理。即使调用方在 await 途中中断，也要认领这一次提交的回执。 */
internal suspend fun awaitSubagentReceipt(
    submit: suspend () -> Deferred<ChatTurnSubmissionResult>,
    onAccepted: (ChatTurnSubmissionReceipt) -> Unit,
): ChatTurnSubmissionReceipt {
    var busyRetries = 0
    while (true) {
        currentCoroutineContext().ensureActive()
        val pending = submit()
        when (val result = withContext(NonCancellable) { pending.await() }) {
            is ChatTurnSubmissionResult.Accepted -> {
                onAccepted(result.receipt)
                if (!currentCoroutineContext().isActive) {
                    runCatching {
                        KiyoriLogger.w(
                            "SubagentRuntime",
                            "Claimed late subagent receipt turnId=${result.receipt.turnId} after caller cancellation (busyRetries=$busyRetries)",
                        )
                    }
                }
                currentCoroutineContext().ensureActive()
                return result.receipt
            }
            is ChatTurnSubmissionResult.Busy -> {
                // 仅全局摘要压缩等未受理的短暂占用允许重试，不能中断另一个真实回合。
                check(result.activeTurnId == 0L) { "Subagent chat already has an active turn." }
                busyRetries++
                if (busyRetries == 1 || busyRetries % 20 == 0) {
                    runCatching {
                        KiyoriLogger.i("SubagentRuntime", "Subagent submission busy (retry=$busyRetries), waiting for transient gate")
                    }
                }
                delay(250L)
            }
            is ChatTurnSubmissionResult.Rejected ->
                throw IllegalStateException(result.reason.ifBlank { "Subagent turn rejected" })
        }
    }
}

data class SubagentConcurrencySnapshot(
    val activeCount: Int = 0,
    val queuedChatIds: List<String> = emptyList(),
) {
    val queuedCount: Int get() = queuedChatIds.size

    /** 返回 1-based 排队位次；正在运行或未排队返回 0。 */
    fun queuePositionOf(chatId: String): Int {
        val index = queuedChatIds.indexOf(chatId)
        return if (index >= 0) index + 1 else 0
    }
}

/**
 * 动态可调整上限的协程并发闸门：
 * 当用户在设置中调高/调低 `maxActiveSubagents` 时立即对后续派发生效，不遗漏也不超额释放许可，
 * 并通过线程安全不可变快照实时暴露活跃并发数与 1-based 排队位次。
 */
internal class DynamicConcurrencyGate {
    private data class WaiterEntry(
        val chatId: String?,
        val limitProvider: () -> Int,
        val deferred: CompletableDeferred<Unit>,
    )

    private val mutex = Mutex()
    private var activeCount = 0
    private val waiters = ArrayDeque<WaiterEntry>()
    private val _snapshot = MutableStateFlow(SubagentConcurrencySnapshot())
    val snapshot: StateFlow<SubagentConcurrencySnapshot> = _snapshot.asStateFlow()

    private fun publishSnapshotLocked() {
        val queuedIds = waiters.mapNotNull { entry ->
            if (entry.deferred.isActive) entry.chatId else null
        }
        _snapshot.value = SubagentConcurrencySnapshot(
            activeCount = activeCount,
            queuedChatIds = queuedIds,
        )
    }

    suspend fun acquire(chatId: String? = null, limitProvider: () -> Int) {
        val waiter: CompletableDeferred<Unit>? = mutex.withLock {
            val limit = limitProvider().coerceAtLeast(1)
            if (activeCount < limit) {
                activeCount++
                publishSnapshotLocked()
                null
            } else {
                CompletableDeferred<Unit>().also {
                    waiters.addLast(WaiterEntry(chatId, limitProvider, it))
                    publishSnapshotLocked()
                }
            }
        }
        if (waiter != null) {
            try {
                waiter.await()
            } catch (cancelled: CancellationException) {
                // 等待者可能已被唤醒但尚未恢复执行。取消后仍须持锁退还已分配的许可。
                withContext(NonCancellable) {
                    mutex.withLock {
                        if (!waiters.removeAll { it.deferred === waiter } && waiter.isCompleted && !waiter.isCancelled) {
                            activeCount--
                            promoteWaitersLocked(null)
                        }
                        publishSnapshotLocked()
                    }
                }
                throw cancelled
            }
        }
    }

    suspend fun release() {
        mutex.withLock {
            activeCount = (activeCount - 1).coerceAtLeast(0)
            promoteWaitersLocked(null)
            publishSnapshotLocked()
        }
    }

    /** 设置上限调高后立即唤醒等待者，而不是等某个运行中的任务先释放许可。 */
    suspend fun drainWaiters(limitProvider: () -> Int) {
        mutex.withLock {
            promoteWaitersLocked(limitProvider)
            publishSnapshotLocked()
        }
    }

    private fun promoteWaitersLocked(limitProvider: (() -> Int)?) {
        while (waiters.isNotEmpty()) {
            val entry = waiters.first()
            if (!entry.deferred.isActive) {
                waiters.removeFirst()
                continue
            }
            val limit = (limitProvider ?: entry.limitProvider)().coerceAtLeast(1)
            if (activeCount < limit) {
                waiters.removeFirst()
                activeCount++
                if (!entry.deferred.complete(Unit)) {
                    activeCount = (activeCount - 1).coerceAtLeast(0)
                }
            } else {
                break
            }
        }
    }

    fun currentSnapshot(): SubagentConcurrencySnapshot = _snapshot.value

    suspend fun currentActiveCount(): Int = mutex.withLock { activeCount }
}

/**
 * 子智能体唯一运行时协调者：
 * - 复用 `ChatServiceCore.submitUserMessage()` 原子 `ChatTurnSubmissionReceipt`，不另起第二套 LLM 流管道；
 * - 统一管理并发限流、排队/执行阶段投影、同步/异步执行生命周期、父子取消联动、只读限制缓存与后台审批挂起队列。
 */
class SubagentRuntimeCoordinator internal constructor(
    context: Context,
    private val coordinatorScope: CoroutineScope,
    sessionRepository: Lazy<SubagentRepository>,
    private val mainCore: () -> ChatServiceCore,
    private val monotonicClock: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val appContext = context.applicationContext
    val repository by sessionRepository
    private val apiPreferences: ApiPreferences by lazy { ApiPreferences.getInstance(appContext) }
    private val modelConfigManager: ModelConfigManager by lazy { ModelConfigManager(appContext) }
    private val chatHistoryManager: ChatHistoryManager by lazy { ChatHistoryManager.getInstance(appContext) }

    private val concurrencyGate = DynamicConcurrencyGate()
    private val processStartedAtMs = System.currentTimeMillis()
    private val startupReconcileStarted = AtomicBoolean(false)
    private val startupReconcileDone = CompletableDeferred<Unit>()

    @Volatile
    private var cachedMaxConcurrent: Int = ApiPreferences.DEFAULT_SUBAGENT_MAX_CONCURRENT

    @Volatile
    private var cachedDefaultBudget: SubagentBudgetPolicy = SubagentBudgetPolicy()

    private data class ResolvedDispatchModel(
        val configId: String? = null,
        val modelIndex: Int? = null,
        val effectiveModelLabel: String? = null,
        val fallbackReason: String? = null,
    )

    private sealed class ArtifactPersistResult {
        data object NotNeeded : ArtifactPersistResult()
        data class Saved(val path: String, val chars: Int) : ArtifactPersistResult()
        data class Failed(val reason: String) : ArtifactPersistResult()
    }

    private sealed class MetaReadResult {
        data object Missing : MetaReadResult()
        data class Loaded(val meta: SubagentRuntimeMeta) : MetaReadResult()
        data class Corrupted(val reason: String) : MetaReadResult()
    }

    private enum class PermitState {
        NONE,
        HELD,
        YIELDED,
        REACQUIRING,
        RELEASED,
    }

    /**
     * 一次子智能体回合的唯一在途登记：在首次挂起（等待并发许可）之前建立，
     * 由取消、审批和终态写入共同引用。`permitState` 只在 slot.lock 内变更。
     */
    private class ExecutionSlot {
        val registered = CompletableDeferred<Unit>()
        val completion = CompletableDeferred<SubagentTurnOutcome>()
        val lock = Mutex()
        lateinit var job: Job
        var permitState: PermitState = PermitState.NONE
        var nestedWaitCount: Int = 0

        @Volatile
        var receipt: ChatTurnSubmissionReceipt? = null

        @Volatile
        var guardrail: SubagentTurnGuardrailState? = null

        @Volatile
        var baselineUsage: SubagentChatUsageSnapshot = SubagentChatUsageSnapshot()

        @Volatile
        var dispatchDecision: SubagentDispatchDecision? = null

        @Volatile
        var resolvedModel: ResolvedDispatchModel = ResolvedDispatchModel()

        val startedAt = System.currentTimeMillis()
    }

    data class SubagentTurnOutcome(
        val childChatId: String,
        val status: SubagentRunStatus,
        val summary: String,
        val output: String,
        val error: String? = null,
        val durationMs: Long = 0L,
        val inputTokens: Long = 0L,
        val outputTokens: Long = 0L,
        val cacheReadTokens: Long = 0L,
        val cacheWriteTokens: Long = 0L,
        val uncachedInputTokens: Long = 0L,
        val cacheHitRate: Double? = null,
        val turnInputTokens: Long = inputTokens,
        val turnOutputTokens: Long = outputTokens,
        val turnCacheReadTokens: Long = 0L,
        val turnCacheWriteTokens: Long = 0L,
        val turnUncachedInputTokens: Long = 0L,
        val turnCacheHitRate: Double? = null,
        val avgInputTokensPerStep: Long? = null,
        val costWarning: Boolean = false,
        val activeMs: Long = durationMs,
        val approvalWaitMs: Long = 0L,
        val turnId: Long = 0L,
        val stopReason: String? = null,
        val missingCapability: List<String> = emptyList(),
        val stepsExecuted: Int = 0,
        val toolCallsExecuted: Int = 0,
        val dispatchDecision: SubagentDispatchDecision? = null,
        val truncated: Boolean = false,
        val summaryTruncated: Boolean = false,
        val summaryTotalChars: Int = 0,
        val artifactPath: String? = null,
        val artifactChars: Int = 0,
        val artifactSaveFailed: Boolean = false,
        val artifactSaveError: String? = null,
        val lastSubstantiveSummary: String? = null,
        val lastSubstantiveArtifactPath: String? = null,
        val lastSubstantiveArtifactChars: Int = 0,
        val budgetFinalizedReason: String? = null,
        val effectiveModelLabel: String? = null,
        val modelFallbackReason: String? = null,
    )

    private data class SubagentRuntimeMeta(
        val maxSteps: Int? = null,
        val maxToolCalls: Int? = null,
        val maxTokens: Long? = null,
        val taskTruncated: Boolean = false,
        val persistedTurnSeq: Long = 0L,
        val lastSettledTurnId: Long? = null,
        val lastSettledMessageTimestamp: Long? = null,
        val lastEffectiveModelLabel: String? = null,
        val lastModelFallbackReason: String? = null,
        val lastSubstantiveSummary: String? = null,
        val latestArtifactPath: String? = null,
        val latestArtifactChars: Int = 0,
        val latestArtifactStatus: String? = null,
        val lastSubstantiveArtifactPath: String? = null,
        val lastSubstantiveArtifactChars: Int = 0,
    )

    private val runningSlots = ConcurrentHashMap<String, ExecutionSlot>()
    private val recentTurnHistory = ConcurrentHashMap<String, ArrayDeque<JSONObject>>()
    private val runtimeMetaCache = ConcurrentHashMap<String, SubagentRuntimeMeta>()
    private val runtimeMetaLocks = ConcurrentHashMap<String, Any>()
    val concurrencySnapshot: StateFlow<SubagentConcurrencySnapshot>
        get() = concurrencyGate.snapshot
    val currentMaxConcurrent: Int
        get() = cachedMaxConcurrent

    fun getQueuePosition(chatId: String): Int =
        concurrencyGate.currentSnapshot().queuePositionOf(chatId)

    private fun metaLockFor(childChatId: String): Any =
        runtimeMetaLocks.computeIfAbsent(childChatId) { Any() }

    private fun metaFileFor(childChatId: String): File {
        val safeName = childChatId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(File(appContext.filesDir, "subagent_meta"), "$safeName.json")
    }

    /** SUB-06：严格区分文件不存在、正常读取与磁盘损坏，绝不把损坏文件静默缓存成空白默认值。 */
    private fun loadRuntimeMetaResult(childChatId: String): MetaReadResult {
        runtimeMetaCache[childChatId]?.let { return MetaReadResult.Loaded(it) }
        return synchronized(metaLockFor(childChatId)) {
            runtimeMetaCache[childChatId]?.let { return@synchronized MetaReadResult.Loaded(it) }
            val file = metaFileFor(childChatId)
            if (!file.exists()) return@synchronized MetaReadResult.Missing
            try {
                val obj = JSONObject(file.readText(Charsets.UTF_8))
                val parsed = SubagentRuntimeMeta(
                    maxSteps = if (obj.has("max_steps") && !obj.isNull("max_steps")) obj.optInt("max_steps").takeIf { it > 0 } else null,
                    maxToolCalls = if (obj.has("max_tool_calls") && !obj.isNull("max_tool_calls")) obj.optInt("max_tool_calls").takeIf { it > 0 } else null,
                    maxTokens = if (obj.has("max_tokens") && !obj.isNull("max_tokens")) obj.optLong("max_tokens").takeIf { it > 0L } else null,
                    taskTruncated = obj.optBoolean("task_truncated", false),
                    persistedTurnSeq = obj.optLong("persisted_turn_seq", 0L).coerceAtLeast(0L),
                    lastSettledTurnId = if (obj.has("last_settled_turn_id") && !obj.isNull("last_settled_turn_id")) obj.optLong("last_settled_turn_id").takeIf { it > 0L } else null,
                    lastSettledMessageTimestamp = if (obj.has("last_settled_message_ts") && !obj.isNull("last_settled_message_ts")) obj.optLong("last_settled_message_ts").takeIf { it > 0L } else null,
                    lastEffectiveModelLabel = obj.optString("last_effective_model").takeIf { it.isNotBlank() },
                    lastModelFallbackReason = obj.optString("last_model_fallback_reason").takeIf { it.isNotBlank() },
                    lastSubstantiveSummary = obj.optString("last_substantive_summary").takeIf { it.isNotBlank() },
                    latestArtifactPath = obj.optString("latest_artifact_path").takeIf { it.isNotBlank() },
                    latestArtifactChars = obj.optInt("latest_artifact_chars", 0).coerceAtLeast(0),
                    latestArtifactStatus = obj.optString("latest_artifact_status").takeIf { it.isNotBlank() },
                    lastSubstantiveArtifactPath = obj.optString("last_substantive_artifact_path").takeIf { it.isNotBlank() },
                    lastSubstantiveArtifactChars = obj.optInt("last_substantive_artifact_chars", 0).coerceAtLeast(0),
                )
                runtimeMetaCache[childChatId] = parsed
                MetaReadResult.Loaded(parsed)
            } catch (error: Exception) {
                KiyoriLogger.w(TAG, "Subagent runtime metadata unreadable for $childChatId: ${error.javaClass.simpleName}")
                MetaReadResult.Corrupted(error.javaClass.simpleName)
            }
        }
    }

    private fun readRuntimeMeta(childChatId: String): SubagentRuntimeMeta =
        when (val result = loadRuntimeMetaResult(childChatId)) {
            is MetaReadResult.Loaded -> result.meta
            is MetaReadResult.Missing, is MetaReadResult.Corrupted -> SubagentRuntimeMeta()
        }

    /** SUB-06：先原子落盘，写盘成功后才提交内存缓存，避免磁盘与内存状态分叉。 */
    private fun updateRuntimeMeta(
        childChatId: String,
        transform: (SubagentRuntimeMeta) -> SubagentRuntimeMeta,
    ): SubagentRuntimeMeta = synchronized(metaLockFor(childChatId)) {
        val current = when (val loaded = loadRuntimeMetaResult(childChatId)) {
            is MetaReadResult.Loaded -> loaded.meta
            is MetaReadResult.Missing -> SubagentRuntimeMeta()
            is MetaReadResult.Corrupted -> SubagentRuntimeMeta()
        }
        val next = transform(current)
        val persisted = runCatching {
            val file = metaFileFor(childChatId)
            val parent = file.parentFile
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw java.io.IOException("Failed to create subagent_meta directory")
            }
            val json = JSONObject().apply {
                next.maxSteps?.let { put("max_steps", it) }
                next.maxToolCalls?.let { put("max_tool_calls", it) }
                next.maxTokens?.let { put("max_tokens", it) }
                if (next.taskTruncated) put("task_truncated", true)
                if (next.persistedTurnSeq > 0L) put("persisted_turn_seq", next.persistedTurnSeq)
                next.lastSettledTurnId?.let { put("last_settled_turn_id", it) }
                next.lastSettledMessageTimestamp?.let { put("last_settled_message_ts", it) }
                next.lastEffectiveModelLabel?.let { put("last_effective_model", it) }
                next.lastModelFallbackReason?.let { put("last_model_fallback_reason", it) }
                next.lastSubstantiveSummary?.let { put("last_substantive_summary", it) }
                next.latestArtifactPath?.let { put("latest_artifact_path", it) }
                if (next.latestArtifactChars > 0) put("latest_artifact_chars", next.latestArtifactChars)
                next.latestArtifactStatus?.let { put("latest_artifact_status", it) }
                next.lastSubstantiveArtifactPath?.let { put("last_substantive_artifact_path", it) }
                if (next.lastSubstantiveArtifactChars > 0) put("last_substantive_artifact_chars", next.lastSubstantiveArtifactChars)
            }
            val tmp = File(file.parentFile, "${file.name}.${UUID.randomUUID().toString().take(8)}.tmp")
            try {
                tmp.writeText(json.toString(), Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    file.writeText(json.toString(), Charsets.UTF_8)
                    tmp.delete()
                }
            } finally {
                if (tmp.exists()) tmp.delete()
            }
        }
        if (persisted.isSuccess) {
            runtimeMetaCache[childChatId] = next
            next
        } else {
            KiyoriLogger.w(
                TAG,
                "Failed to persist subagent runtime metadata for $childChatId: ${persisted.exceptionOrNull()?.javaClass?.simpleName}",
            )
            current
        }
    }

    private fun deleteRuntimeMeta(childChatId: String) {
        synchronized(metaLockFor(childChatId)) {
            runtimeMetaCache.remove(childChatId)
            runCatching { metaFileFor(childChatId).delete() }
        }
        runtimeMetaLocks.remove(childChatId)
    }

    /**
     * SUB-01 / SUB-02：使用跨重启单调序号 + 随机短标识 + 非覆写原子占位，杜绝重启后 `turnId` 复位覆盖历史产物，
     * 并显式区分 NotNeeded / Saved / Failed 以便向调用方诚实报告落盘失败。
     */
    private suspend fun persistLongSubagentArtifact(
        childChatId: String,
        parentChatId: String?,
        turnSeq: Long,
        turnId: Long,
        visibleOutput: String,
    ): ArtifactPersistResult {
        if (visibleOutput.length < ARTIFACT_SPILL_THRESHOLD_CHARS) return ArtifactPersistResult.NotNeeded
        return withContext(Dispatchers.IO) {
            var lastFailure: String? = null
            val safeId = childChatId.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val turnPart = if (turnId > 0L) "t$turnId" else "ts${System.currentTimeMillis()}"
            val parentChat = runCatching { parentChatId?.let { repository.getChat(it) } }.getOrNull()
            val candidateDirs = buildList {
                val parentWs = parentChat?.workspace?.takeIf {
                    it.isNotBlank() && WorkspaceEnvironment.isAndroidLocal(parentChat.workspaceEnv)
                }
                if (parentWs != null) add(File(parentWs, "subagent_outputs"))
                runCatching { KiyoriArtifactStoragePolicy.roots(appContext).android }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { add(File(it, "subagent_outputs")) }
                add(File(appContext.filesDir, "subagent_outputs"))
            }
            for (dir in candidateDirs) {
                val result = runCatching {
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw java.io.IOException("Unable to create directory")
                    }
                    var target: File? = null
                    repeat(6) {
                        val token = UUID.randomUUID().toString().replace("-", "").take(8)
                        val candidate = File(dir, "${safeId}_seq${turnSeq}_${turnPart}_${token}.md")
                        if (candidate.createNewFile()) {
                            target = candidate
                            return@repeat
                        }
                    }
                    val reserved = target ?: throw java.io.IOException("Unable to reserve unique artifact file")
                    try {
                        reserved.writeText(visibleOutput, Charsets.UTF_8)
                    } catch (writeErr: Exception) {
                        reserved.delete()
                        throw writeErr
                    }
                    ArtifactPersistResult.Saved(reserved.absolutePath, visibleOutput.length)
                }
                val saved = result.getOrNull()
                if (saved != null) return@withContext saved
                lastFailure = result.exceptionOrNull()?.javaClass?.simpleName ?: "IOException"
            }
            val reason = lastFailure ?: "IOException"
            KiyoriLogger.w(TAG, "Failed to persist long subagent artifact for $childChatId: $reason")
            ArtifactPersistResult.Failed(reason)
        }
    }
    private val localFiles by lazy {
        com.kiyori.runtime.tools.builtin.standard.StandardFileSystemTools(appContext)
    }
    private val externalMonitorStarted = AtomicBoolean(false)
    private class ExternalTurn(val receipt: ChatTurnSubmissionReceipt) {
        @Volatile var guardrail: SubagentTurnGuardrailState? = null
    }
    private val externalTurns = ConcurrentHashMap<String, ExternalTurn>()

    private fun guardFor(chatId: String) = runningSlots[chatId]?.guardrail ?: externalTurns[chatId]?.guardrail
    private val ownershipLock = Any()

    private val _livePhaseByChatId = MutableStateFlow<Map<String, SubagentLivePhase>>(emptyMap())
    val livePhaseByChatId: StateFlow<Map<String, SubagentLivePhase>> = _livePhaseByChatId.asStateFlow()

    private data class ApprovalEntry(
        val pending: PendingSubagentApproval,
        val decision: CompletableDeferred<SubagentApprovalDecision>,
    )

    private val approvalLock = Any()
    private val approvalEntries = LinkedHashMap<String, ApprovalEntry>()
    private val _pendingApprovals = MutableStateFlow<List<PendingSubagentApproval>>(emptyList())
    val pendingApprovals: StateFlow<List<PendingSubagentApproval>> = _pendingApprovals.asStateFlow()

    init {
        coordinatorScope.launch {
            runCatching {
                cachedMaxConcurrent = apiPreferences.getSubagentMaxConcurrent()
                cachedDefaultBudget = turnBudget()
            }
            apiPreferences.subagentMaxConcurrentFlow.collect { limit ->
                cachedMaxConcurrent = limit
                concurrencyGate.drainWaiters { cachedMaxConcurrent }
            }
        }
    }

    private fun updateLivePhase(chatId: String, phase: SubagentLivePhase) {
        if (phase == SubagentLivePhase.IDLE) {
            _livePhaseByChatId.update { it - chatId }
        } else {
            _livePhaseByChatId.update { it + (chatId to phase) }
        }
    }

    fun getLivePhase(chatId: String): SubagentLivePhase =
        _livePhaseByChatId.value[chatId] ?: SubagentLivePhase.IDLE

    private suspend fun refreshConcurrencyLimit() {
        try {
            cachedMaxConcurrent = apiPreferences.getSubagentMaxConcurrent()
            concurrencyGate.drainWaiters { cachedMaxConcurrent }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            KiyoriLogger.w(TAG, "Failed to refresh subagent concurrency limit", error)
        }
    }

    suspend fun getEffectivePolicy(chatId: String?): SubagentEffectivePolicy? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        val session = repository.getEffectiveSession(cid) ?: return null
        val chatEntity = checkNotNull(repository.getChat(cid))
        val allowDelegation = chatEntity.subagentModeEnabled && apiPreferences.isSubagentAllowNestedDelegation() &&
            session.depth < apiPreferences.getSubagentMaxDepth()
        return SubagentEffectivePolicy(
            profile = if (apiPreferences.enableToolsFlow.first()) session.effectivePermissionProfile
                else SubagentPermissionProfile.NO_TOOLS,
            approvalMode = session.effectiveApprovalMode,
            allowedTools = session.parsedAllowedTools,
            deniedTools = session.parsedDeniedTools,
            allowDelegation = allowDelegation,
            workspacePath = chatEntity.workspace,
            workspaceEnv = chatEntity.workspaceEnv,
            askWritesOnlyReadExempt = apiPreferences.isSubagentAskWritesOnlyReadExempt(),
        )
    }

    /**
     * 评估托管子智能体是否有权执行目标工具（含能力档位 + 工作区路径沙箱）；
     * 返回 null 表示放行，非空文本为结构化拒绝原因。
     */
    suspend fun evaluateToolAccess(chatId: String?, toolName: String): String? =
        evaluateToolAccess(chatId, AITool(toolName, emptyList()))

    suspend fun evaluateToolAccess(chatId: String?, tool: AITool): String? {
        // 取消回执由服务异步处理，预算已经触发时不能再受理工具调用。
        if (chatId != null) guardFor(chatId)?.trip?.let { return it.message }
        val policy = getEffectivePolicy(chatId) ?: return null
        return evaluateToolAccess(policy, tool)
    }

    private fun evaluateToolAccess(policy: SubagentEffectivePolicy, tool: AITool): String? {
        val name = tool.name.trim()
        if (name in policy.deniedTools) {
            return "Tool '$name' is explicitly denied for this subagent."
        }
        if (policy.allowedTools.isNotEmpty() && name !in policy.allowedTools) {
            return "Tool '$name' is not in this subagent's allowed_tools list."
        }
        val profileAllowed = SubagentToolCatalog.isAllowedByProfile(
            toolName = name,
            profile = policy.profile,
            allowDelegation = policy.allowDelegation,
        )
        if (!profileAllowed) {
            return when {
                name in SubagentToolCatalog.ORCHESTRATION_TOOLS && !policy.allowDelegation ->
                    "Subagent delegation is disabled for this worker (allow_delegation=false); complete the task directly without spawning children."
                policy.profile == SubagentPermissionProfile.NO_TOOLS ->
                    "This subagent is running in pure-reasoning (no_tools) mode; tool '$name' is not permitted."
                policy.profile == SubagentPermissionProfile.READ_ONLY ->
                    "This subagent is restricted to read-only tools; '$name' is not permitted."
                else ->
                    "This subagent is limited to workspace_write tools; '$name' requires full permissions."
            }
        }
        return WorkspacePathSandboxGuard.validateToolPaths(
            profile = policy.profile,
            workspacePath = policy.workspacePath,
            workspaceEnv = policy.workspaceEnv,
            resolveLinux = { localFiles.resolveManagedContentPath(it, "linux") },
            tool = tool,
        )
    }

    /**
     * 评估子智能体的审批免审覆盖策略（仅在 ToolPermissionSystem 命中 ASK 时查询）。
     * 严格遵守权限单调性：LLM 传入的 `auto_allow` 绝不可突破全局 `ASK` 或 `FORBID`。
     */
    suspend fun evaluateApprovalOverride(chatId: String?, tool: AITool): Boolean? {
        val policy = getEffectivePolicy(chatId) ?: return null
        if (evaluateToolAccess(policy, tool) != null) return false
        return when (policy.approvalMode) {
            SubagentApprovalMode.AUTO_ALLOW -> null
            SubagentApprovalMode.ASK_WRITES_ONLY ->
                if (policy.askWritesOnlyReadExempt &&
                    tool.name.trim() in SubagentToolCatalog.READ_ONLY_LOCAL_TOOLS
                ) {
                    true
                } else {
                    null
                }
            SubagentApprovalMode.INHERIT -> null
        }
    }

    /** 记录子智能体模型步骤消耗（含缓存读取/写入细分），触发步数/Token/超时上限时立即中止该子回合。 */
    fun recordSubagentModelStep(
        chatId: String?,
        stepInputTokens: Long,
        stepOutputTokens: Long,
        hasMoreToolSteps: Boolean = true,
        stepCacheReadTokens: Long = 0L,
        stepCacheWriteTokens: Long = 0L,
        stepUncachedInputTokens: Long = 0L,
    ): SubagentGuardrailTrip? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        val guardrail = guardFor(cid) ?: return null
        val trip = guardrail.recordModelStep(
            stepInputTokens = stepInputTokens,
            stepOutputTokens = stepOutputTokens,
            hasMoreToolSteps = hasMoreToolSteps,
            stepCacheReadTokens = stepCacheReadTokens,
            stepCacheWriteTokens = stepCacheWriteTokens,
            stepUncachedInputTokens = stepUncachedInputTokens,
        ) ?: return null
        tripSubagentGuardrail(cid, guardrail, trip)
        return trip
    }

    /** 返回活跃子智能体当前回合允许的最大模型响应轮次，供 EnhancedAIService 同步 ConversationTurnBudget。 */
    fun getSubagentMaxModelTurns(chatId: String?): Int? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        val limit = guardFor(cid)?.policy?.maxStepsPerTurn ?: return null
        return limit.takeIf { it > 0 }
    }

    /**
     * 在本批工具结果闭合后检查子智能体是否应进入无工具的优雅收尾阶段（Graceful Finalization），
     * 避免硬 Cancel 丢失本轮已获取的工具结果。
     */
    fun checkSubagentSoftFinalization(chatId: String?): String? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        return guardFor(cid)?.shouldForceFinalAnswer()
    }

    /** 在模型返回工具调用、即将进入下一步工具执行前检查步数预算，确保单步直答不被误杀。 */
    fun checkSubagentStepBudgetBeforeNextStep(chatId: String?): SubagentGuardrailTrip? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        val guardrail = guardFor(cid) ?: return null
        val trip = guardrail.checkStepBudgetBeforeNextStep() ?: return null
        tripSubagentGuardrail(cid, guardrail, trip)
        return trip
    }

    /** SUB-07：在工具执行前原子预占 `max_tool_calls` 配额，防止单轮并发多工具批次突破上限。 */
    fun tryReserveSubagentToolCallBudget(chatId: String?): String? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        return guardFor(cid)?.tryReserveToolCallSlot()
    }

    /** 记录子智能体工具执行结果，检测连续相同失败或权限对抗绕过。 */
    fun recordSubagentToolOutcome(chatId: String?, tool: AITool, success: Boolean, errorText: String?): SubagentGuardrailTrip? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        val guardrail = guardFor(cid) ?: return null
        val trip = guardrail.recordToolOutcome(tool, success, errorText) ?: return null
        tripSubagentGuardrail(cid, guardrail, trip)
        return trip
    }

    private fun tripSubagentGuardrail(chatId: String, guard: SubagentTurnGuardrailState, trip: SubagentGuardrailTrip) {
        // 只取消持有此预算的回合，迟到的监控回调不能影响新回执。
        val slot = runningSlots[chatId]
        if (slot != null && slot.guardrail === guard) {
            slot.job.cancel(CancellationException("Guardrail tripped: ${trip.stopReason}"))
        } else {
            val external = externalTurns[chatId] ?: return
            if (external.guardrail === guard) mainCore().cancelMessage(chatId, external.receipt.turnId)
        }
    }

    /** ACT-12：等待审批暂停期间挂起在 isPausedForApproval 信号上，彻底消除 1ms~1000ms 空转唤醒。 */
    private fun CoroutineScope.watchTurn(chatId: String, guard: SubagentTurnGuardrailState) = launch {
        val timeout = guard.policy.maxWallClockMsPerTurn
        if (timeout <= 0) return@launch
        while (isActive) {
            if (guard.isPausedForApproval.value) {
                guard.isPausedForApproval.first { !it }
                continue
            }
            val remaining = (timeout - guard.activeElapsedMs()).coerceIn(1L, 1000L)
            delay(remaining)
            if (guard.isPausedForApproval.value) continue
            val trip = guard.checkTimeout() ?: continue
            tripSubagentGuardrail(chatId, guard, trip)
            break
        }
    }

    suspend fun updateSubagentPermission(
        childChatId: String,
        permissionProfile: SubagentPermissionProfile,
        approvalMode: SubagentApprovalMode? = null,
    ): Boolean {
        val existing = repository.getSubagent(childChatId) ?: return false
        val updated = repository.updatePermissionPolicy(
            childChatId = childChatId,
            permissionProfile = permissionProfile,
            approvalMode = approvalMode,
        )
        if (updated) {
            val resolvedApproval = approvalMode ?: existing.effectiveApprovalMode
            appendOrchestrationAudit(
                chatId = existing.rootChatId,
                eventType = "SUBAGENT_PERMISSION_UPDATED",
                actor = "USER",
                summary = "已调整子智能体「${existing.taskLabel}」权限：${permissionProfile.wire} / ${resolvedApproval.wire}",
                sourceChatId = childChatId,
                payloadJson = JSONObject().apply {
                    put("subagent_id", childChatId)
                    put("task", existing.taskLabel)
                    put("permission_profile", permissionProfile.wire)
                    put("approval_mode", resolvedApproval.wire)
                },
            )
        }
        return updated
    }

    private suspend fun appendOrchestrationAudit(
        chatId: String,
        eventType: String,
        actor: String,
        summary: String,
        sourceChatId: String? = null,
        sourceEventId: String? = null,
        terminalState: String? = null,
        payloadJson: JSONObject? = null,
        reportMarkdown: String? = null,
    ): String? = runCatching {
        val payloads = buildList {
            if (payloadJson != null) {
                add(
                    ConversationAuditPayloadInput.text(
                        label = "subagent_event",
                        role = "metadata",
                        value = payloadJson.toString(),
                        mediaType = "application/json",
                    )
                )
            }
            if (!reportMarkdown.isNullOrBlank()) {
                add(
                    ConversationAuditPayloadInput.text(
                        label = "report",
                        role = "assistant",
                        value = reportMarkdown.take(MAX_RETURN_OUTPUT_CHARS),
                        mediaType = "text/markdown",
                    )
                )
            }
        }
        ConversationAuditRepository.from(appContext).appendEvent(
            ConversationAuditEventRequest(
                chatId = chatId,
                category = "SESSION",
                eventType = eventType,
                actor = actor,
                summary = com.kiyori.data.audit.ConversationAuditRedactor.redactText(summary).value,
                sourceChatId = sourceChatId,
                sourceEventId = sourceEventId,
                terminalState = terminalState,
                payloads = payloads,
            )
        ).eventId
    }.getOrNull()

    fun isManagedBackgroundSubagent(chatId: String?): Boolean {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return false
        val core = mainCore()
        val hasActiveTurn = runningSlots.containsKey(cid) || core.getActiveTurnId(cid) > 0L
        return hasActiveTurn && core.currentChatId.value != cid
    }

    private fun inspectBusyReason(
        subagentId: String,
        core: ChatServiceCore,
    ): SubagentBusyReason? {
        val phase = _livePhaseByChatId.value[subagentId]
        val hasPendingApproval = synchronized(approvalLock) {
            approvalEntries.values.any { it.pending.childChatId == subagentId }
        }
        if (hasPendingApproval || phase == SubagentLivePhase.AWAITING_APPROVAL) {
            return SubagentBusyReason.AWAITING_APPROVAL
        }
        if (phase == SubagentLivePhase.QUEUED) {
            return SubagentBusyReason.QUEUED
        }
        if (runningSlots.containsKey(subagentId)) return SubagentBusyReason.RUNNING
        if (externalTurns.containsKey(subagentId) || core.getActiveTurnId(subagentId) > 0L) {
            return SubagentBusyReason.USER_INTERACTING
        }
        return null
    }

    /**
     * ACT-09：在 `MessageProcessingDelegate.submitUserMessage` 原子准入回执建立后、发送协程启动前同步挂接外部回合。
     * 先基于缓存预算立即挂载护栏，杜绝“快速单步直接续聊先跑完首步后异步监听器才赶到”的竞态窗口；
     * 若异步核验发现并非子智能体对话，立即清除外部登记且不影响普通对话。
     */
    fun onExternalTurnAdmitted(chatId: String, receipt: ChatTurnSubmissionReceipt) {
        if (chatId.isBlank()) return
        val core = mainCore()
        val turn = synchronized(ownershipLock) {
            if (runningSlots.containsKey(chatId)) return
            val existing = externalTurns[chatId]
            if (existing != null && existing.receipt === receipt) return
            ExternalTurn(receipt).apply {
                guardrail = SubagentTurnGuardrailState(cachedDefaultBudget, clock = monotonicClock)
            }.also { externalTurns[chatId] = it }
        }
        launchExternalTurnLifecycle(core, chatId, turn)
    }

    /**
     * 监听用户直接在可续聊子对话中发起的普通回合（以及重新生成等核心入口），
     * 将状态、耗时与摘要投影回同一子智能体会话记录；Coordinator 自己派发的回合由
     * runningSlots 持有，不会被这里重复登记。
     */
    fun startExternalTurnMonitor() {
        if (!externalMonitorStarted.compareAndSet(false, true)) return
        val core = mainCore()
        coordinatorScope.launch {
            core.inputProcessingStateByChatId.collect { states ->
                for ((chatId, state) in states) {
                    if (state is InputProcessingState.Completed || state is InputProcessingState.Error ||
                        state is InputProcessingState.Idle
                    ) continue
                    monitorExternalTurn(core, chatId)
                }
            }
        }
    }

    // 状态流只提示有新回合。终态和正文必须来自同一份回执，避免快速续发时读到下一条消息。
    private fun monitorExternalTurn(core: ChatServiceCore, chatId: String) {
        // 先在 ownershipLock 之外读取活跃回执，严禁持 ownershipLock 跨模块调用 core/admissionCoordinator 造成锁序倒置。
        val active = core.getActiveTurnReceipt(chatId) ?: return
        val turn = synchronized(ownershipLock) {
            if (runningSlots.containsKey(chatId)) return
            val existing = externalTurns[chatId]
            if (existing != null && existing.receipt === active) return
            if (existing != null) return
            ExternalTurn(active).apply {
                guardrail = SubagentTurnGuardrailState(cachedDefaultBudget, clock = monotonicClock)
            }.also { externalTurns[chatId] = it }
        }
        launchExternalTurnLifecycle(core, chatId, turn)
    }

    private fun launchExternalTurnLifecycle(
        core: ChatServiceCore,
        chatId: String,
        turn: ExternalTurn,
    ) {
        val receipt = turn.receipt
        coordinatorScope.launch {
            val startedAt = System.currentTimeMillis()
            try {
                val previous = repository.claimTurn(chatId, startedAt)
                if (previous == null) {
                    // 非子智能体普通对话：立刻移除预挂载护栏，不阻塞也不干扰普通对话。
                    synchronized(ownershipLock) {
                        if (externalTurns[chatId] === turn) {
                            turn.guardrail = null
                        }
                    }
                    receipt.terminalStateDeferred.await()
                    return@launch
                }
                if (previous.runStatus.isTerminal && previous.subagentMode == SubagentMode.ONE_SHOT) {
                    appendOrchestrationAudit(
                        chatId = chatId, eventType = "SUBAGENT_PROMOTED_ON_USER_REPLY", actor = "USER",
                        summary = "用户直接续聊，子智能体自动转为可续聊模式",
                        sourceChatId = previous.parentChatId,
                    )
                }
                updateLivePhase(chatId, SubagentLivePhase.RUNNING)
                val baseUsage = repository.getDetailedUsageForChat(chatId)
                val freshBudget = runCatching { turnBudget() }.getOrDefault(cachedDefaultBudget)
                cachedDefaultBudget = freshBudget
                val guard = turn.guardrail ?: SubagentTurnGuardrailState(freshBudget, clock = monotonicClock).also {
                    turn.guardrail = it
                }
                val watchdog = watchTurn(chatId, guard)
                val terminal = try {
                    receipt.terminalStateDeferred.await()
                } finally {
                    watchdog.cancel()
                }
                cancelApprovalsForChat(chatId)
                settleTurnOutcome(
                    childChatId = chatId,
                    terminalState = terminal,
                    finalMessage = receipt.finalAssistantMessageDeferred.await(),
                    startedAt = startedAt,
                    trip = guard.trip,
                    stepsExecuted = guard.stepsExecuted.get(),
                    guardrail = guard,
                    baselineUsage = baseUsage,
                    turnId = receipt.turnId,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                KiyoriLogger.e(TAG, "Failed to track external subagent turn", error)
            } finally {
                synchronized(ownershipLock) {
                    if (externalTurns.remove(chatId, turn)) updateLivePhase(chatId, SubagentLivePhase.IDLE)
                }
                // 写入旧回合期间状态流可能已经通知了新回合。
                val nextActive = core.getActiveTurnReceipt(chatId)
                if (nextActive != null && nextActive !== receipt) {
                    onExternalTurnAdmitted(chatId, nextActive)
                }
            }
        }
    }

    /**
     * ACT-04 / ACT-05：先完成 DB 待审批状态落库校验，成功后再在单锁下登记并发布 UI 队列，
     * 避免出现“审批卡片已展示但 DB 状态未切换或旧快照覆盖新列表”的竞态。
     */
    suspend fun requestBackgroundApproval(
        childChatId: String,
        tool: AITool,
        operationDescription: String,
    ): SubagentApprovalDecision {
        val record = repository.getSubagent(childChatId)
            ?: return SubagentApprovalDecision.DENY
        val startedAt = record.activeTurnStartedAt ?: return SubagentApprovalDecision.DENY
        val requestId = UUID.randomUUID().toString()
        val pending = PendingSubagentApproval(
            requestId = requestId,
            childChatId = childChatId,
            rootChatId = record.rootChatId,
            taskLabel = record.taskLabel,
            tool = tool,
            operationDescription = operationDescription,
        )
        val deferred = CompletableDeferred<SubagentApprovalDecision>()
        val guardrail = guardFor(childChatId)
        guardrail?.onPauseForApproval()
        var registeredInQueue = false
        return try {
            if (repository.markAwaitingApproval(childChatId, startedAt, "${tool.name}: $operationDescription") != 1) {
                return SubagentApprovalDecision.DENY
            }
            synchronized(approvalLock) {
                approvalEntries[requestId] = ApprovalEntry(pending, deferred)
                publishApprovalsLocked()
                registeredInQueue = true
            }
            if (deferred.isActive) updateLivePhase(childChatId, SubagentLivePhase.AWAITING_APPROVAL)
            withTimeoutOrNull(BACKGROUND_APPROVAL_TIMEOUT_MS) {
                deferred.await()
            } ?: SubagentApprovalDecision.DENY
        } finally {
            withContext(NonCancellable) {
                guardrail?.onResumeFromApproval()
                val hasMoreForChat = synchronized(approvalLock) {
                    if (registeredInQueue) {
                        approvalEntries.remove(requestId)
                        publishApprovalsLocked()
                    }
                    deferred.complete(SubagentApprovalDecision.DENY)
                    approvalEntries.values.any { it.pending.childChatId == childChatId }
                }
                if (!hasMoreForChat &&
                    repository.clearAwaitingApproval(childChatId, startedAt) == 1
                ) {
                    _livePhaseByChatId.update { phases ->
                        if (phases[childChatId] == SubagentLivePhase.AWAITING_APPROVAL) {
                            phases + (childChatId to SubagentLivePhase.RUNNING)
                        } else phases
                    }
                }
            }
        }
    }

    /** ACT-05：仅当 `entry.decision.complete(result)` 实际胜出时才返回 true 并记录审计，杜绝过期点击重复落审计。 */
    fun resolveBackgroundApproval(requestId: String, result: SubagentApprovalDecision): Boolean {
        val entry = synchronized(approvalLock) {
            val removed = approvalEntries.remove(requestId) ?: return false
            val won = removed.decision.complete(result)
            publishApprovalsLocked()
            if (!won) return false
            removed
        }
        coordinatorScope.launch {
            appendOrchestrationAudit(
                chatId = entry.pending.rootChatId,
                eventType = "SUBAGENT_APPROVAL_RESOLVED",
                actor = "USER",
                summary = "子智能体「${entry.pending.taskLabel}」工具审批：${entry.pending.tool.name} → ${result.name}",
                sourceChatId = entry.pending.childChatId,
                terminalState = if (result == SubagentApprovalDecision.DENY) "REJECTED" else "COMPLETED",
                payloadJson = JSONObject().apply {
                    put("request_id", requestId)
                    put("subagent_id", entry.pending.childChatId)
                    put("task", entry.pending.taskLabel)
                    put("tool", entry.pending.tool.name)
                    put("operation", entry.pending.operationDescription)
                    put("decision", result.name.lowercase())
                },
            )
        }
        return true
    }

    fun cancelApprovalsForChat(childChatId: String) {
        synchronized(approvalLock) {
            val matched = approvalEntries.values.filter { it.pending.childChatId == childChatId }
            if (matched.isEmpty()) return
            matched.forEach { entry ->
                approvalEntries.remove(entry.pending.requestId)
                entry.decision.complete(SubagentApprovalDecision.DENY)
            }
            publishApprovalsLocked()
        }
    }

    private fun publishApprovalsLocked() {
        _pendingApprovals.value = approvalEntries.values
            .map { it.pending }
            .sortedBy { it.createdAt }
    }

    suspend fun listAllowedModelOptions(): List<ResolvedSubagentModelOption> = withContext(Dispatchers.IO) {
        val savedRoutes = SubagentModelRoute.parseList(apiPreferences.getSubagentAllowedModelsJson())
        if (savedRoutes.isEmpty()) return@withContext emptyList()
        val configIds = runCatching { modelConfigManager.configListFlow.first() }.getOrDefault(emptyList())
        val configsById = mutableMapOf<String, com.ai.assistance.operit.data.model.ModelConfigData>()
        for (id in configIds) {
            runCatching { modelConfigManager.getModelConfig(id) }.getOrNull()?.let { configsById[id] = it }
        }
        savedRoutes.map { route ->
            val config = configsById[route.configId]
            val models = config?.modelName?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            val resolvedName = models.getOrNull(route.modelIndex)
            if (config != null && !resolvedName.isNullOrBlank()) {
                ResolvedSubagentModelOption(
                    route = route,
                    configName = config.name,
                    modelName = resolvedName,
                    providerName = config.apiProviderType.name,
                    available = true,
                )
            } else {
                ResolvedSubagentModelOption(
                    route = route,
                    configName = config?.name ?: route.configId,
                    modelName = route.routeKey,
                    providerName = config?.apiProviderType?.name ?: "UNAVAILABLE",
                    available = false,
                )
            }
        }
    }

    private suspend fun resolveAssignedModel(
        requestedModelId: String?,
    ): Triple<String?, Int?, String?> {
        val trimmed = requestedModelId?.trim().orEmpty()
        if (trimmed.isEmpty()) return Triple(null, null, null)
        val selectionEnabled = apiPreferences.isSubagentModelSelectionEnabled()
        if (!selectionEnabled) {
            throw IllegalArgumentException(
                "Subagent model selection is disabled in settings; omit model_id to inherit parent model."
            )
        }
        val allowed = listAllowedModelOptions().filter { it.available }
        val matched = allowed.firstOrNull {
            it.route.routeKey.equals(trimmed, ignoreCase = true) ||
                it.modelName.equals(trimmed, ignoreCase = true)
        } ?: throw IllegalArgumentException(
            "Model '$trimmed' is not in the allowed subagent model list. Call list_subagent_models first."
        )
        return Triple(matched.route.configId, matched.route.modelIndex, matched.modelName)
    }

    /**
     * SUB-09：每次真正提交前重新核对持久化路由：关闭模型选择或从白名单移除后，
     * 历史 continuable 会话改为继承父对话模型，并诚实记录本次实际生效模型与回退原因。
     */
    private suspend fun resolveDispatchModelOverride(
        session: SubagentSessionEntity,
    ): ResolvedDispatchModel {
        val configId = session.assignedModelConfigId?.takeIf { it.isNotBlank() }
            ?: return ResolvedDispatchModel(effectiveModelLabel = null)
        if (!apiPreferences.isSubagentModelSelectionEnabled()) {
            return ResolvedDispatchModel(
                effectiveModelLabel = null,
                fallbackReason = "model_selection_disabled",
            )
        }
        val index = session.assignedModelIndex?.coerceAtLeast(0) ?: 0
        val matched = runCatching {
            listAllowedModelOptions().firstOrNull {
                it.available && it.route.configId == configId && it.route.modelIndex == index
            }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            null
        }
        return if (matched != null) {
            ResolvedDispatchModel(
                configId = configId,
                modelIndex = index,
                effectiveModelLabel = matched.modelName,
                fallbackReason = null,
            )
        } else {
            ResolvedDispatchModel(
                effectiveModelLabel = null,
                fallbackReason = "assigned_model_unavailable_or_removed",
            )
        }
    }

    private fun JSONObject.putDispatchDecision(decision: SubagentDispatchDecision) {
        put("requested_permission_profile", decision.requestedProfile.wire)
        put("requested_permission_source", decision.requestedProfileSource)
        put("permission_profile", decision.effectiveProfile.wire)
        put("effective_permission_profile", decision.effectiveProfile.wire)
        put("restriction_reasons", JSONArray(decision.restrictionReasons))
        put("workspace_check", decision.workspaceCheck)
        put("effective_tools", JSONArray(decision.effectiveTools))
    }

    suspend fun spawnOrFork(
        parentChatId: String,
        taskLabel: String,
        prompt: String,
        mode: SubagentMode,
        spawnType: SubagentSpawnType,
        wait: Boolean,
        agentName: String? = null,
        requestedModelId: String? = null,
        readOnlyTools: Boolean = false,
        requestedPermissionProfile: SubagentPermissionProfile? = null,
        requestedApprovalMode: SubagentApprovalMode? = null,
        allowedTools: List<String>? = null,
        deniedTools: List<String>? = null,
        allowDelegation: Boolean = false,
        requestedMaxSteps: Int? = null,
        requestedMaxToolCalls: Int? = null,
        requestedMaxTokens: Long? = null,
        requireRequestedProfile: Boolean = false,
        requiredTools: List<String> = emptyList(),
        contextBrief: String? = null,
        historyMode: String? = null,
    ): JSONObject {
        val cleanTaskRaw = taskLabel.trim()
        val taskTruncated = cleanTaskRaw.length > com.kiyori.data.agent.SUBAGENT_TASK_LABEL_LIMIT
        val cleanTask = if (taskTruncated) {
            cleanTaskRaw.take(com.kiyori.data.agent.SUBAGENT_TASK_LABEL_LIMIT - 1) + "…"
        } else {
            cleanTaskRaw
        }
        val cleanPrompt = prompt.trim()
        require(cleanTask.isNotEmpty()) { "task is required" }
        require(cleanPrompt.isNotEmpty()) { "prompt is required" }
        requireModeEnabled(parentChatId)

        val parentRecord = repository.getEffectiveSession(parentChatId)
        if (parentRecord != null) {
            val name = if (spawnType == SubagentSpawnType.FORK) SubagentToolNames.FORK else SubagentToolNames.SPAWN
            val denial = evaluateToolAccess(parentChatId, name)
            check(denial == null) { denial.orEmpty() }
        }
        val parentDepth = parentRecord?.depth ?: 0
        val nextDepth = parentDepth + 1
        val maxDepth = apiPreferences.getSubagentMaxDepth()
        if (nextDepth > maxDepth) {
            throw IllegalStateException(
                "Maximum subagent delegation depth ($maxDepth) reached; handle this task directly."
            )
        }
        val rootChatId = parentRecord?.rootChatId ?: parentChatId
        val parentChatEntity = checkNotNull(repository.getChat(parentChatId))
        val toolsEnabled = apiPreferences.enableToolsFlow.first()
        val defaultProfile = SubagentPermissionProfile.parse(apiPreferences.getSubagentDefaultPermissionProfile())
        val defaultApproval = SubagentApprovalMode.parse(apiPreferences.getSubagentDefaultApprovalMode())
        val allowNestedGlobal = apiPreferences.isSubagentAllowNestedDelegation()
        val effectiveAllowDelegation = allowDelegation && allowNestedGlobal && nextDepth < maxDepth
        // 权限目录只描述上限。目录读取失败应向调用方报告，不能假装没有工具。
        val availableTools = if (!toolsEnabled) emptySet() else {
            val visibility = apiPreferences.getToolPromptVisibilityMap()
            val publicTools = SystemToolPrompts.getManageableToolPrompts(useEnglish = true)
                .mapTo(mutableSetOf()) { it.name }
            val registered = AIToolHandler.getInstance(appContext).getAllToolNames()
            registered.filterTo(mutableSetOf()) { name ->
                (name in publicTools || ':' in name) && visibility[name] != false
            }.apply {
                if (effectiveAllowDelegation) {
                    addAll(SubagentToolNames.ALL)
                    if (!apiPreferences.isSubagentModelSelectionEnabled()) remove(SubagentToolNames.LIST_MODELS)
                }
            }
        }
        val decision = SubagentDispatchPolicyResolver.resolve(
            requestedPermissionProfile = requestedPermissionProfile,
            defaultPermissionProfile = defaultProfile,
            legacyReadOnly = readOnlyTools,
            parentPlanModeEnabled = parentChatEntity.planModeEnabled == true,
            parentSessionProfile = parentRecord?.effectivePermissionProfile,
            toolsGloballyEnabled = toolsEnabled,
            parentWorkspace = parentChatEntity.workspace,
            requestedAllowedTools = allowedTools,
            parentAllowedTools = parentRecord?.parsedAllowedTools.orEmpty(),
            requestedDeniedTools = deniedTools,
            parentDeniedTools = parentRecord?.parsedDeniedTools.orEmpty(),
            allowDelegation = effectiveAllowDelegation,
            requireRequestedProfile = requireRequestedProfile,
            requiredTools = requiredTools,
            availableTools = availableTools,
        )
        val effectiveProfile = decision.effectiveProfile
        decision.rejection?.let { rejection ->
            appendOrchestrationAudit(
                chatId = parentChatId,
                eventType = "SUBAGENT_DISPATCH_REJECTED",
                actor = "SYSTEM",
                summary = "拒绝派发子智能体「$cleanTask」(${rejection.stopReason})",
                terminalState = "FAILED",
                payloadJson = JSONObject().apply {
                    put("task", cleanTask)
                    putDispatchDecision(decision)
                    put("stop_reason", rejection.stopReason)
                    put("missing_capability", JSONArray(rejection.missingCapability))
                    put("error", rejection.message)
                },
            )
            return JSONObject().apply {
                put("status", SubagentRunStatus.FAILED.wire)
                put("task", cleanTask)
                if (taskTruncated) put("task_truncated", true)
                putDispatchDecision(decision)
                put("consumed_steps", 0)
                put("stop_reason", rejection.stopReason)
                put("missing_capability", JSONArray(rejection.missingCapability))
                put("error", rejection.message)
            }
        }
        var effectiveApproval = requestedApprovalMode ?: defaultApproval
        if (parentRecord != null) {
            effectiveApproval = effectiveApproval.restrictWith(parentRecord.effectiveApprovalMode)
        }
        val budgetPolicy = turnBudget(requestedMaxSteps, requestedMaxTokens, requestedMaxToolCalls)
        val allowedJson = serializeToolNameListJson(decision.mergedAllowedTools)
        val deniedJson = serializeToolNameListJson(decision.mergedDeniedTools)

        val (assignedConfigId, assignedModelIndex, assignedModelLabel) = resolveAssignedModel(requestedModelId)

        // SUB-05：fork 读取父历史时使用严格读取，数据库异常直接中止分叉，绝不静默降级为空历史。
        val forkSnapshot = if (spawnType == SubagentSpawnType.FORK && historyMode != "none") {
            SubagentForkProjector.projectSafeForkSnapshot(
                chatHistoryManager.loadChatMessagesStrict(parentChatId), historyMode ?: "full",
            )
        } else {
            ForkedHistorySnapshot(emptyList(), null)
        }

        val operationId = UUID.randomUUID().toString()
        val session = chatHistoryManager.createSubagentChat(
            parentChatId = parentChatId,
            rootChatId = rootChatId,
            depth = nextDepth,
            taskLabel = cleanTask,
            agentName = agentName,
            mode = mode,
            spawnType = spawnType,
            readOnlyTools = effectiveProfile.isReadOnlyOrLower,
            permissionProfile = effectiveProfile,
            approvalMode = effectiveApproval,
            allowedToolsJson = allowedJson,
            deniedToolsJson = deniedJson,
            assignedModelConfigId = assignedConfigId ?: parentRecord?.assignedModelConfigId,
            assignedModelIndex = assignedModelIndex ?: parentRecord?.assignedModelIndex,
            assignedModelLabel = assignedModelLabel ?: parentRecord?.assignedModelLabel,
            allowDelegation = effectiveAllowDelegation && effectiveProfile != SubagentPermissionProfile.NO_TOOLS,
            forkMessages = forkSnapshot.messages,
            forkFromMessageTimestamp = forkSnapshot.forkFromMessageTimestamp,
            sourceEventId = null,
        )
        // ACT-14：仅在子对话与谱系记录真实创建成功后再写入 SPAWNED/FORKED 审计事件并关联 operation_id 与 subagent_id。
        appendOrchestrationAudit(
            chatId = parentChatId,
            eventType = if (spawnType == SubagentSpawnType.FORK) "SUBAGENT_FORKED" else "SUBAGENT_SPAWNED",
            actor = "ASSISTANT",
            summary = "委派子智能体：$cleanTask (${effectiveProfile.wire})",
            sourceChatId = session.childChatId,
            payloadJson = JSONObject().apply {
                put("operation_id", operationId)
                put("subagent_id", session.childChatId)
                put("task", cleanTask)
                agentName?.let { put("name", it) }
                put("mode", mode.wire)
                put("spawn_type", spawnType.wire)
                putDispatchDecision(decision)
                put("approval_mode", effectiveApproval.wire)
                put("wait", wait)
                assignedModelLabel?.let { put("model", it) }
            },
            reportMarkdown = cleanPrompt,
        )
        if (requestedMaxSteps != null || requestedMaxToolCalls != null || requestedMaxTokens != null || taskTruncated) {
            updateRuntimeMeta(session.childChatId) { prev ->
                prev.copy(
                    maxSteps = requestedMaxSteps,
                    maxToolCalls = requestedMaxToolCalls,
                    maxTokens = requestedMaxTokens,
                    taskTruncated = taskTruncated,
                )
            }
        }
        KiyoriLogger.i(
            TAG,
            "[root=${rootChatId.take(8)} child=${session.childChatId.take(8)}] spawned task='$cleanTask' profile=${effectiveProfile.wire} approval=${effectiveApproval.wire} wait=$wait",
        )

        val contextHeader = NativeSubagentPlugin.buildSubagentContextHeader(
            subagentId = session.childChatId,
            parentChatId = parentChatId,
            depth = nextDepth,
            modeWire = mode.wire,
            profile = effectiveProfile,
            taskLabel = cleanTask,
            workspacePath = parentChatEntity.workspace,
            workspaceEnv = parentChatEntity.workspaceEnv,
        )
        val effectivePrompt = buildString {
            appendLine(contextHeader)
            appendLine()
            if (spawnType == SubagentSpawnType.FORK && !contextBrief.isNullOrBlank()) {
                appendLine("[Parent Context Brief — Authoritative Override]")
                appendLine(contextBrief.trim())
                appendLine()
            }
            appendLine("[Task Instruction]")
            append(cleanPrompt)
        }

        return try {
            if (wait) {
                withNestedWaitPermitYield(parentChatId) {
                    dispatchTurnForSubagent(
                        session = session,
                        prompt = effectivePrompt,
                        wait = true,
                        budgetPolicy = budgetPolicy,
                        dispatchDecision = decision,
                    )
                }
            } else {
                dispatchTurnForSubagent(
                    session = session,
                    prompt = effectivePrompt,
                    wait = false,
                    budgetPolicy = budgetPolicy,
                    dispatchDecision = decision,
                )
            }
        } catch (error: Exception) {
            if (error !is CancellationException) {
                appendOrchestrationAudit(
                    chatId = parentChatId,
                    eventType = "SUBAGENT_DISPATCH_FAILED",
                    actor = "SYSTEM",
                    summary = "子智能体「$cleanTask」派发失败",
                    sourceChatId = session.childChatId,
                    terminalState = "FAILED",
                    payloadJson = JSONObject().apply {
                        put("operation_id", operationId)
                        put("subagent_id", session.childChatId)
                        put("task", cleanTask)
                        put("error", error.message ?: error.javaClass.simpleName)
                    },
                )
            }
            throw error
        }
    }

    suspend fun messageSubagent(
        callerChatId: String,
        subagentId: String,
        prompt: String,
        wait: Boolean,
        onBusy: SubagentOnBusyPolicy = SubagentOnBusyPolicy.REJECT,
        requestedMaxSteps: Int? = null,
        requestedMaxToolCalls: Int? = null,
        requestedMaxTokens: Long? = null,
        inheritBudget: Boolean = false,
    ): JSONObject {
        val cleanPrompt = prompt.trim()
        require(cleanPrompt.isNotEmpty()) { "prompt is required" }
        suspend fun validatedSession(): SubagentSessionEntity {
            requireModeEnabled(callerChatId)
            val session = repository.getSubagent(subagentId)
                ?: throw IllegalArgumentException("Subagent not found: $subagentId")
            require(session.parentChatId == callerChatId) { "Subagent is not a direct child of this conversation." }
            // 只有成功取得回合时才由 markTurnStarted 原子升级，拒绝繁忙请求不能改变模式。
            return session
        }
        var session = validatedSession()
        val core = mainCore()
        // 非阻塞 check 可能刚读到 Room 终态，而上一轮仍在归还许可。只等已完成回执的
        // 原 Job 退出，不能把正在运行的新一轮误当作清理尾声。
        val previous = runningSlots[subagentId]
        if (session.runStatus.isTerminal && previous?.receipt?.terminalStateDeferred?.isCompleted == true) {
            previous.job.join()
            session = validatedSession()
        }
        val reason = inspectBusyReason(subagentId, core)
        if (reason != null) {
            when (onBusy) {
                SubagentOnBusyPolicy.REJECT -> throw busy(session, reason)
                SubagentOnBusyPolicy.WAIT ->
                    awaitSubagentsSettled(callerChatId, listOf(subagentId), BUSY_WAIT_TIMEOUT_MS)
                SubagentOnBusyPolicy.INTERRUPT_AND_SEND ->
                    interruptSubagent(callerChatId, subagentId)
            }
            // 等待期间用户可能关闭模式、删除会话或开始另一轮。仅在重新核验后受理。
            session = validatedSession()
            inspectBusyReason(subagentId, core)?.let { throw busy(session, it) }
        }
        // SUB-06：续聊显式要求 inherit_budget=true 时，若元数据文件损坏不得静默退回全局预算。
        val initial: SubagentRuntimeMeta? = if (inheritBudget) {
            when (val metaResult = loadRuntimeMetaResult(subagentId)) {
                is MetaReadResult.Loaded -> metaResult.meta
                is MetaReadResult.Missing -> null
                is MetaReadResult.Corrupted ->
                    throw IllegalStateException(
                        "Unable to inherit budget for subagent $subagentId: runtime metadata is corrupted (${metaResult.reason})."
                    )
            }
        } else {
            null
        }
        val budgetPolicy = turnBudget(
            steps = requestedMaxSteps ?: initial?.maxSteps,
            tokens = requestedMaxTokens ?: initial?.maxTokens,
            toolCalls = requestedMaxToolCalls ?: initial?.maxToolCalls,
        )
        val operationId = UUID.randomUUID().toString()
        // ACT-14：仅在 dispatchTurnForSubagent 确认准入注册后再写 SUBAGENT_MESSAGED，避免失败/冲突请求留下虚假发送记录。
        val onAdmitted: suspend () -> Unit = {
            appendOrchestrationAudit(
                chatId = callerChatId,
                eventType = "SUBAGENT_MESSAGED",
                actor = "ASSISTANT",
                summary = "向子智能体「${session.taskLabel}」发送续聊指令",
                sourceChatId = subagentId,
                payloadJson = JSONObject().apply {
                    put("operation_id", operationId)
                    put("subagent_id", subagentId)
                    put("task", session.taskLabel)
                    put("wait", wait)
                },
                reportMarkdown = cleanPrompt,
            )
        }
        return if (wait) {
            withNestedWaitPermitYield(callerChatId) {
                dispatchTurnForSubagent(
                    session = session,
                    prompt = cleanPrompt,
                    wait = true,
                    budgetPolicy = budgetPolicy,
                    onAdmitted = onAdmitted,
                )
            }
        } else {
            dispatchTurnForSubagent(
                session = session,
                prompt = cleanPrompt,
                wait = false,
                budgetPolicy = budgetPolicy,
                onAdmitted = onAdmitted,
            )
        }
    }

    internal suspend fun requireModeEnabled(chatId: String) {
        check(repository.isSubagentModeEnabled(chatId)) { "Subagent mode is disabled for this conversation." }
    }

    private fun busy(session: SubagentSessionEntity, reason: SubagentBusyReason) =
        SubagentBusyException(
            session.childChatId, session.status, reason,
            "Subagent ${session.childChatId} is busy (${reason.wire}). Wait for it to settle before sending.",
        )

    private suspend fun turnBudget(
        steps: Int? = null,
        tokens: Long? = null,
        toolCalls: Int? = null,
    ): SubagentBudgetPolicy {
        val maxSteps = apiPreferences.getSubagentMaxStepsPerTurn()
        val maxTokens = apiPreferences.getSubagentMaxTokensPerTurn().toLong()
        return SubagentBudgetPolicy(
            maxStepsPerTurn = steps?.coerceIn(1, maxSteps) ?: maxSteps,
            maxTotalTokensPerTurn = if (tokens != null && tokens > 0) {
                if (maxTokens > 0) minOf(tokens, maxTokens) else tokens
            } else maxTokens,
            maxWallClockMsPerTurn = apiPreferences.getSubagentTimeoutSecondsPerTurn() * 1000L,
            loopBreakerEnabled = apiPreferences.isSubagentLoopBreakerEnabled(),
            maxToolCallsPerTurn = toolCalls?.coerceAtLeast(1) ?: 0,
        )
    }

    internal fun pauseForForegroundApproval(chatId: String): (() -> Unit)? {
        val guardrail = guardFor(chatId) ?: return null
        guardrail.onPauseForApproval()
        return { guardrail.onResumeFromApproval() }
    }

    private suspend fun dispatchTurnForSubagent(
        session: SubagentSessionEntity,
        prompt: String,
        wait: Boolean,
        budgetPolicy: SubagentBudgetPolicy? = null,
        dispatchDecision: SubagentDispatchDecision? = null,
        onAdmitted: (suspend () -> Unit)? = null,
    ): JSONObject {
        // ACT-10：若启动恢复正在进行，短暂等待其完成，确保新派发与冷启动清理互斥。
        if (startupReconcileStarted.get() && !startupReconcileDone.isCompleted) {
            withTimeoutOrNull(3_000L) { startupReconcileDone.await() }
        }
        val childChatId = session.childChatId
        val core = mainCore()
        val slot = ExecutionSlot().also { it.dispatchDecision = dispatchDecision }
        val budget = budgetPolicy ?: turnBudget()
        // 进入 try 后才允许外部看见 Job。LAZY Job 在 start 之前被取消时不会进入 finally。
        val job = coordinatorScope.launch(start = CoroutineStart.UNDISPATCHED) {
            slot.job = coroutineContext.job
            val conflict = synchronized(ownershipLock) {
                val reason = inspectBusyReason(childChatId, core)
                if (reason == null) {
                    runningSlots[childChatId] = slot
                    updateLivePhase(childChatId, SubagentLivePhase.QUEUED)
                }
                reason
            }
            if (conflict != null) {
                slot.registered.completeExceptionally(busy(session, conflict))
                return@launch
            }

            var outcome: SubagentTurnOutcome? = null
            var failure: Throwable? = null
            try {
                withContext(NonCancellable) {
                    check(repository.markTurnStarted(childChatId, slot.startedAt) == 1) {
                        "Subagent session no longer exists or cannot start: $childChatId"
                    }
                    slot.registered.complete(Unit)
                }
                currentCoroutineContext().ensureActive()
                refreshConcurrencyLimit()
                concurrencyGate.acquire(chatId = childChatId) { cachedMaxConcurrent }
                withContext(NonCancellable) {
                    slot.lock.withLock { slot.permitState = PermitState.HELD }
                }
                currentCoroutineContext().ensureActive()
                updateLivePhase(childChatId, SubagentLivePhase.RUNNING)
                slot.baselineUsage = repository.getDetailedUsageForChat(childChatId)
                // 取得许可后才起算。监控随本次提交退出，不能在失败或取消后中断同一对话的新回合。
                val guardrail = SubagentTurnGuardrailState(budget, clock = monotonicClock)
                slot.guardrail = guardrail
                val watchdog = watchTurn(childChatId, guardrail)
                try {
                    val resolvedModel = resolveDispatchModelOverride(session)
                    slot.resolvedModel = resolvedModel
                    val receipt = awaitSubagentReceipt(
                        submit = {
                            requireModeEnabled(session.parentChatId)
                            core.submitUserMessage(
                                promptFunctionType = PromptFunctionType.CHAT,
                                chatIdOverride = childChatId,
                                messageTextOverride = prompt,
                                chatModelConfigIdOverride = resolvedModel.configId,
                                chatModelIndexOverride = resolvedModel.modelIndex,
                                allowBackgroundSummary = true,
                            )
                        },
                        onAccepted = { slot.receipt = it },
                    )
                    receipt.terminalStateDeferred.await()
                } finally {
                    watchdog.cancel()
                }
            } catch (error: Throwable) {
                failure = error
                if (error !is CancellationException) KiyoriLogger.e(TAG, "Subagent execution failed", error)
                if (error !is Exception) throw error
            } finally {
                withContext(NonCancellable) {
                    val activeGuardrail = slot.guardrail
                    try {
                        if (slot.registered.isCompleted) {
                            outcome = finishDispatch(core, childChatId, slot, failure, activeGuardrail)
                        }
                    } catch (error: Exception) {
                        failure = error
                        KiyoriLogger.e(TAG, "Failed to settle subagent turn", error)
                    } finally {
                        releaseSlot(childChatId, slot)
                        if (!slot.registered.isCompleted) {
                            slot.registered.completeExceptionally(checkNotNull(failure))
                        } else {
                            outcome?.let { slot.completion.complete(it) }
                                ?: slot.completion.completeExceptionally(checkNotNull(failure))
                        }
                        monitorExternalTurn(core, childChatId)
                    }
                }
            }
        }
        try {
            slot.registered.await()
            onAdmitted?.invoke()
            if (wait) {
                val settledOutcome = slot.completion.await()
                val latestSession = checkNotNull(repository.getSubagent(childChatId)) { "Subagent was deleted." }
                return buildOutcomeJson(latestSession, settledOutcome)
            }
        } catch (cancelled: CancellationException) {
            job.cancel(cancelled)
            throw cancelled
        }
        val latestSession = checkNotNull(repository.getSubagent(childChatId)) { "Subagent was deleted." }
        val phase = getLivePhase(childChatId)
        if (runningSlots[childChatId] !== slot || phase == SubagentLivePhase.IDLE) return buildOutcomeJson(latestSession, slot.completion.await())
        val concurrencySnap = concurrencyGate.currentSnapshot()
        return JSONObject().apply {
            put("subagent_id", childChatId)
            put("task", latestSession.taskLabel)
            if (readRuntimeMeta(latestSession.childChatId).taskTruncated) put("task_truncated", true)
            latestSession.agentName?.let { put("name", it) }
            put("mode", latestSession.mode)
            put("spawn_type", latestSession.spawnType)
            if (dispatchDecision != null) {
                putDispatchDecision(dispatchDecision)
            } else {
                put("permission_profile", latestSession.effectivePermissionProfile.wire)
                put("effective_permission_profile", latestSession.effectivePermissionProfile.wire)
            }
            put("approval_mode", latestSession.effectiveApprovalMode.wire)
            put("status", SubagentRunStatus.RUNNING.wire)
            put("live_phase", phase.wire)
            if (phase == SubagentLivePhase.QUEUED) {
                val pos = concurrencySnap.queuePositionOf(childChatId)
                if (pos > 0) {
                    put("queue_position", pos)
                } else {
                    put("queue_state", "entering_queue")
                }
            }
            put("active_concurrency", concurrencySnap.activeCount)
            put("max_concurrency", cachedMaxConcurrent)
            put("background", true)
            put("message", "Started subagent in background. Use check_subagent or interrupt_subagent with subagent_id.")
        }
    }

    private suspend fun finishDispatch(
        core: ChatServiceCore,
        childChatId: String,
        slot: ExecutionSlot,
        failure: Throwable?,
        guardrail: SubagentTurnGuardrailState? = null,
    ): SubagentTurnOutcome {
        cancelApprovalsForChat(childChatId)
        val trip = guardrail?.trip
        val stepsExecuted = guardrail?.stepsExecuted?.get() ?: 0
        val receipt = slot.receipt
        if (receipt != null) {
            if (!receipt.terminalStateDeferred.isCompleted) {
                core.cancelMessage(childChatId, receipt.turnId)
            }
            val terminalState = withTimeoutOrNull(FINISH_SETTLE_WARN_MS) {
                receipt.terminalStateDeferred.await()
            } ?: run {
                KiyoriLogger.w(
                    TAG,
                    "Subagent $childChatId turnId=${receipt.turnId} settlement exceeded ${FINISH_SETTLE_WARN_MS}ms; continuing wait for single-release invariant",
                )
                receipt.terminalStateDeferred.await()
            }
            return settleTurnOutcome(
                childChatId = childChatId,
                terminalState = terminalState,
                finalMessage = receipt.finalAssistantMessageDeferred.await(),
                startedAt = slot.startedAt,
                trip = trip,
                stepsExecuted = stepsExecuted,
                guardrail = guardrail,
                baselineUsage = slot.baselineUsage,
                turnId = receipt.turnId,
                dispatchDecision = slot.dispatchDecision,
                resolvedModel = slot.resolvedModel,
            )
        }
        // 未取得回执的排队取消或提交失败也必须结算，不能沿用上一轮的统计。
        return settleTurnOutcome(
            childChatId = childChatId,
            terminalState = if (failure is CancellationException) InputProcessingState.Idle
                else InputProcessingState.Error(failure?.message?.take(300) ?: "Subagent submission failed"),
            finalMessage = null,
            startedAt = slot.startedAt,
            trip = trip,
            stepsExecuted = stepsExecuted,
            guardrail = guardrail,
            baselineUsage = slot.baselineUsage,
            dispatchDecision = slot.dispatchDecision,
            resolvedModel = slot.resolvedModel,
        )
    }

    private suspend fun releaseSlot(chatId: String, slot: ExecutionSlot) {
        val held = slot.lock.withLock {
            val held = slot.permitState == PermitState.HELD
            slot.permitState = PermitState.RELEASED
            held
        }
        if (held) concurrencyGate.release()
        synchronized(ownershipLock) {
            if (runningSlots.remove(chatId, slot)) updateLivePhase(chatId, SubagentLivePhase.IDLE)
        }
    }

    /** 同一父回合的同步等待共享一次许可让渡，最后一个等待者离开时才重新获取。 */
    private suspend fun <T> withNestedWaitPermitYield(
        callerChatId: String?,
        block: suspend () -> T,
    ): T {
        val slot = callerChatId?.let { runningSlots[it] } ?: return block()
        var participated = false
        val shouldRelease = slot.lock.withLock {
            when (slot.permitState) {
                PermitState.HELD -> {
                    slot.nestedWaitCount++
                    slot.permitState = PermitState.YIELDED
                    participated = true
                    true
                }
                PermitState.YIELDED, PermitState.REACQUIRING -> {
                    slot.permitState = PermitState.YIELDED
                    slot.nestedWaitCount++
                    participated = true
                    false
                }
                else -> false
            }
        }
        if (!participated) return block()
        if (shouldRelease) withContext(NonCancellable) { concurrencyGate.release() }
        try {
            return block()
        } finally {
            finishNestedWait(slot)
        }
    }

    private suspend fun finishNestedWait(slot: ExecutionSlot) {
        val shouldReacquire = withContext(NonCancellable) {
            slot.lock.withLock {
                slot.nestedWaitCount--
                val last = slot.nestedWaitCount == 0 && slot.permitState == PermitState.YIELDED
                if (last) slot.permitState = PermitState.REACQUIRING
                last
            }
        }
        if (!shouldReacquire) return
        // 只保护计数和许可交接。取消父任务时不能在 NonCancellable 中等待另一个子任务释放名额。
        currentCoroutineContext().ensureActive()
        concurrencyGate.acquire { cachedMaxConcurrent }
        withContext(NonCancellable) {
            val releaseImmediately = slot.lock.withLock {
                if (slot.permitState == PermitState.REACQUIRING) {
                    slot.permitState = PermitState.HELD
                    false
                } else true
            }
            if (releaseImmediately) concurrencyGate.release()
        }
    }

    private suspend fun resolveDetailedChatTokenUsage(
        childChatId: String,
        fallbackMessage: ChatMessage?,
    ): SubagentChatUsageSnapshot {
        val db = repository.getDetailedUsageForChat(childChatId)
        val msgInput = fallbackMessage?.let {
            if (it.providerTotalInputTokens > 0L) it.providerTotalInputTokens else it.inputTokens.toLong().coerceAtLeast(0L)
        } ?: 0L
        val msgOutput = fallbackMessage?.let {
            if (it.providerOutputTokens > 0L) it.providerOutputTokens else it.outputTokens.toLong().coerceAtLeast(0L)
        } ?: 0L
        val msgCacheRead = fallbackMessage?.providerCacheReadTokens?.coerceAtLeast(0L) ?: 0L
        val msgCacheWrite = fallbackMessage?.providerCacheWriteTokens?.coerceAtLeast(0L) ?: 0L
        val msgUncached = fallbackMessage?.providerUncachedInputTokens?.coerceAtLeast(0L) ?: 0L
        val msgCacheDenom = fallbackMessage?.providerCacheMetricPromptTokens?.coerceAtLeast(0L) ?: 0L
        val msgCacheCount = fallbackMessage?.providerCacheMetricRequestCount?.coerceAtLeast(0) ?: 0
        return SubagentChatUsageSnapshot(
            inputTokens = maxOf(db.inputTokens, msgInput),
            outputTokens = maxOf(db.outputTokens, msgOutput),
            cacheReadTokens = maxOf(db.cacheReadTokens, msgCacheRead),
            cacheWriteTokens = maxOf(db.cacheWriteTokens, msgCacheWrite),
            uncachedInputTokens = maxOf(db.uncachedInputTokens, msgUncached),
            cacheMetricPromptTokens = maxOf(db.cacheMetricPromptTokens, msgCacheDenom),
            cacheMetricRequestCount = maxOf(db.cacheMetricRequestCount, msgCacheCount),
        )
    }

    private fun JSONObject.putUsageMetrics(
        inputTokens: Long,
        outputTokens: Long,
        cacheReadTokens: Long,
        cacheWriteTokens: Long,
        uncachedInputTokens: Long,
        cacheHitRate: Double?,
    ) {
        put("input_tokens", inputTokens)
        put("output_tokens", outputTokens)
        put("cache_read_tokens", cacheReadTokens)
        put("cache_write_tokens", cacheWriteTokens)
        put("uncached_input_tokens", uncachedInputTokens)
        if (cacheHitRate != null) {
            put("cache_hit_rate", kotlin.math.round(cacheHitRate * 10_000.0) / 10_000.0)
        }
    }

    private suspend fun settleTurnOutcome(
        childChatId: String,
        terminalState: InputProcessingState,
        finalMessage: ChatMessage?,
        startedAt: Long,
        trip: SubagentGuardrailTrip? = null,
        stepsExecuted: Int = 0,
        guardrail: SubagentTurnGuardrailState? = null,
        baselineUsage: SubagentChatUsageSnapshot = SubagentChatUsageSnapshot(),
        turnId: Long = 0L,
        dispatchDecision: SubagentDispatchDecision? = null,
        resolvedModel: ResolvedDispatchModel? = null,
    ): SubagentTurnOutcome {
        val now = System.currentTimeMillis()
        val elapsed = (now - startedAt).coerceAtLeast(0L)
        val activeMs = guardrail?.activeElapsedMs() ?: 0L
        val approvalWaitMs = guardrail?.approvalWaitMs() ?: 0L
        val toolCallsExecuted = guardrail?.toolCallsExecuted?.get() ?: 0
        val budgetFinalizedReason = if (trip == null) guardrail?.softFinalizationReason else null
        val rawOutput = finalMessage?.content.orEmpty()
        val visibleOutput = extractVisibleSubagentAnswer(rawOutput)
        val (status, errorText) = when {
            trip != null -> SubagentRunStatus.FAILED to trip.message
            terminalState is InputProcessingState.Completed -> SubagentRunStatus.COMPLETED to null
            terminalState is InputProcessingState.Error -> SubagentRunStatus.FAILED to terminalState.message
            terminalState is InputProcessingState.Idle -> SubagentRunStatus.CANCELLED to "Stopped before completion"
            else -> SubagentRunStatus.FAILED to "Unexpected non-terminal receipt state"
        }
        val normalized = normalizeSummary(visibleOutput)
        val summaryTotalChars = normalized.length
        val summaryTruncated = summaryTotalChars > SUMMARY_LIMIT
        val summary = truncateSummary(normalized)
        val isTruncated = status != SubagentRunStatus.COMPLETED && (trip != null || visibleOutput.isNotBlank())

        val settled = repository.markTurnFinished(
            childChatId = childChatId,
            status = status,
            startedAt = startedAt,
            summary = summary,
            error = errorText,
            finishedAt = now,
        )
        check(settled) { "Subagent turn no longer owns this session." }

        val record = repository.getSubagent(childChatId)
        val priorMeta = readRuntimeMeta(childChatId)
        val nextTurnSeq = priorMeta.persistedTurnSeq + 1L
        val artifactResult = persistLongSubagentArtifact(
            childChatId = childChatId,
            parentChatId = record?.parentChatId,
            turnSeq = nextTurnSeq,
            turnId = turnId,
            visibleOutput = visibleOutput,
        )
        val savedArtifact = artifactResult as? ArtifactPersistResult.Saved
        val failedArtifact = artifactResult as? ArtifactPersistResult.Failed
        val substantive = isSubstantiveSubagentOutput(visibleOutput, stepsExecuted, status)
        val settledMessageTs = finalMessage?.timestamp?.takeIf { it > 0L }
        val effectiveModelLabel = resolvedModel?.effectiveModelLabel
        val modelFallbackReason = resolvedModel?.fallbackReason

        val updatedMeta = updateRuntimeMeta(childChatId) { prev ->
            prev.copy(
                persistedTurnSeq = maxOf(prev.persistedTurnSeq + 1L, nextTurnSeq),
                lastSettledTurnId = turnId.takeIf { it > 0L } ?: prev.lastSettledTurnId,
                lastSettledMessageTimestamp = settledMessageTs,
                lastEffectiveModelLabel = effectiveModelLabel,
                lastModelFallbackReason = modelFallbackReason,
                lastSubstantiveSummary = when {
                    substantive && summary.isNotBlank() -> summary
                    prev.lastSubstantiveSummary.isNullOrBlank() && summary.isNotBlank() && status == SubagentRunStatus.COMPLETED -> summary
                    else -> prev.lastSubstantiveSummary
                },
                latestArtifactPath = savedArtifact?.path ?: prev.latestArtifactPath,
                latestArtifactChars = savedArtifact?.chars ?: prev.latestArtifactChars,
                latestArtifactStatus = if (savedArtifact != null) status.wire else prev.latestArtifactStatus,
                lastSubstantiveArtifactPath = if (substantive && savedArtifact != null) savedArtifact.path else prev.lastSubstantiveArtifactPath,
                lastSubstantiveArtifactChars = if (substantive && savedArtifact != null) savedArtifact.chars else prev.lastSubstantiveArtifactChars,
            )
        }

        val sessionUsage = resolveDetailedChatTokenUsage(childChatId, finalMessage)
        val deltaInput = if (guardrail == null) 0L else (sessionUsage.inputTokens - baselineUsage.inputTokens).coerceAtLeast(0L)
        val deltaOutput = if (guardrail == null) 0L else (sessionUsage.outputTokens - baselineUsage.outputTokens).coerceAtLeast(0L)
        val deltaCacheRead = if (guardrail == null) 0L else (sessionUsage.cacheReadTokens - baselineUsage.cacheReadTokens).coerceAtLeast(0L)
        val deltaCacheWrite = if (guardrail == null) 0L else (sessionUsage.cacheWriteTokens - baselineUsage.cacheWriteTokens).coerceAtLeast(0L)
        val deltaUncached = if (guardrail == null) 0L else (sessionUsage.uncachedInputTokens - baselineUsage.uncachedInputTokens).coerceAtLeast(0L)
        val deltaCacheDenom = if (guardrail == null) 0L else (sessionUsage.cacheMetricPromptTokens - baselineUsage.cacheMetricPromptTokens).coerceAtLeast(0L)

        val guardInput = guardrail?.inputTokens?.get() ?: 0L
        val guardOutput = guardrail?.outputTokens?.get() ?: 0L
        val guardCacheRead = guardrail?.cacheReadTokens?.get() ?: 0L
        val guardCacheWrite = guardrail?.cacheWriteTokens?.get() ?: 0L
        val guardUncached = guardrail?.uncachedInputTokens?.get() ?: 0L

        val turnInputTokens = if (deltaInput > 0L) deltaInput else guardInput
        val turnOutputTokens = if (deltaOutput > 0L) deltaOutput else guardOutput
        val turnCacheReadTokens = if (deltaCacheRead > 0L) deltaCacheRead else guardCacheRead
        val turnCacheWriteTokens = if (deltaCacheWrite > 0L) deltaCacheWrite else guardCacheWrite
        val turnUncachedInputTokens = when {
            deltaUncached > 0L -> deltaUncached
            guardUncached > 0L -> guardUncached
            else -> (turnInputTokens - turnCacheReadTokens - turnCacheWriteTokens).coerceAtLeast(0L)
        }
        val turnCacheDenom = if (deltaCacheDenom > 0L) deltaCacheDenom else if (turnCacheReadTokens > 0L) turnInputTokens else 0L
        val turnCacheHitRate = if (turnCacheDenom > 0L && turnCacheReadTokens in 0L..turnCacheDenom) {
            turnCacheReadTokens.toDouble() / turnCacheDenom.toDouble()
        } else {
            null
        }
        val avgInputTokensPerStep = if (stepsExecuted > 0 && turnInputTokens > 0L) {
            turnInputTokens / stepsExecuted.toLong()
        } else {
            null
        }
        val maxTokenBudget = guardrail?.policy?.maxTotalTokensPerTurn ?: 0L
        val costWarning = (maxTokenBudget > 0L && (turnInputTokens + turnOutputTokens) >= (maxTokenBudget * 8L / 10L)) ||
            (stepsExecuted >= 3 && (avgInputTokensPerStep ?: 0L) >= 20_000L && (turnCacheHitRate == null || turnCacheHitRate < 0.25))

        val turnRecord = JSONObject().apply {
            if (turnId > 0L) put("turn_id", turnId)
            put("status", status.wire)
            put("duration_ms", elapsed)
            put("turn_duration_ms", elapsed)
            put("active_ms", activeMs)
            put("approval_wait_ms", approvalWaitMs)
            put("consumed_steps", stepsExecuted)
            if (toolCallsExecuted > 0) put("tool_calls_executed", toolCallsExecuted)
            put("turn_usage", JSONObject().apply {
                putUsageMetrics(
                    inputTokens = turnInputTokens,
                    outputTokens = turnOutputTokens,
                    cacheReadTokens = turnCacheReadTokens,
                    cacheWriteTokens = turnCacheWriteTokens,
                    uncachedInputTokens = turnUncachedInputTokens,
                    cacheHitRate = turnCacheHitRate,
                )
            })
            put("session_usage", JSONObject().apply {
                putUsageMetrics(
                    inputTokens = sessionUsage.inputTokens,
                    outputTokens = sessionUsage.outputTokens,
                    cacheReadTokens = sessionUsage.cacheReadTokens,
                    cacheWriteTokens = sessionUsage.cacheWriteTokens,
                    uncachedInputTokens = sessionUsage.uncachedInputTokens,
                    cacheHitRate = sessionUsage.cacheHitRate,
                )
            })
            avgInputTokensPerStep?.let { put("avg_input_tokens_per_step", it) }
            if (costWarning) put("cost_warning", true)
            budgetFinalizedReason?.let {
                put("finalized_at_budget", true)
                put("budget_limit_reached", it)
            }
            trip?.let {
                put("stop_reason", it.stopReason)
                if (it.missingCapability.isNotEmpty()) {
                    put("missing_capability", JSONArray(it.missingCapability))
                }
            }
            if (summary.isNotBlank()) put("summary", summary)
            if (summaryTruncated) {
                put("summary_truncated", true)
                put("summary_total_chars", summaryTotalChars)
            }
            savedArtifact?.let { saved ->
                put("artifact_path", saved.path)
                put("artifact_chars", saved.chars)
            }
            failedArtifact?.let { failed ->
                put("artifact_save_failed", true)
                put("artifact_save_error", failed.reason)
            }
            effectiveModelLabel?.let { put("model", it) }
            modelFallbackReason?.let { put("model_fallback_reason", it) }
            if (isTruncated) put("truncated", true)
            if (isTruncated && visibleOutput.isNotBlank()) {
                val cappedPartial = safeTakeUtf16(visibleOutput, MAX_RETURN_OUTPUT_CHARS)
                put("partial_output", cappedPartial)
                if (cappedPartial.length < visibleOutput.length) {
                    put("output_truncated", true)
                    put("output_total_chars", visibleOutput.length)
                    put("output_returned_chars", cappedPartial.length)
                }
            }
            errorText?.let { put("error", it) }
            put("settled_at", now)
        }
        val history = recentTurnHistory.computeIfAbsent(childChatId) { ArrayDeque() }
        synchronized(history) {
            // 只为最近一次后台结算保留可领取的部分正文，旧回合只保留统计、摘要与落盘路径。
            history.lastOrNull()?.remove("partial_output")
            history.addLast(turnRecord)
            while (history.size > 8) history.removeFirst()
        }

        if (record != null) {
            appendOrchestrationAudit(
                chatId = record.parentChatId,
                eventType = "SUBAGENT_SETTLED",
                actor = "SUBAGENT",
                summary = "子智能体「${record.taskLabel}」${when (status) {
                    SubagentRunStatus.COMPLETED -> "已完成回报"
                    SubagentRunStatus.FAILED -> "执行失败"
                    else -> "已中止"
                }}",
                sourceChatId = childChatId,
                terminalState = status.wire.uppercase(),
                payloadJson = JSONObject().apply {
                    put("subagent_id", childChatId)
                    if (turnId > 0L) put("turn_id", turnId)
                    put("task", record.taskLabel)
                    put("status", status.wire)
                    put("duration_ms", elapsed)
                    put("active_ms", activeMs)
                    put("approval_wait_ms", approvalWaitMs)
                    put("consumed_steps", stepsExecuted)
                    if (toolCallsExecuted > 0) put("tool_calls_executed", toolCallsExecuted)
                    budgetFinalizedReason?.let {
                        put("finalized_at_budget", true)
                        put("budget_limit_reached", it)
                    }
                    trip?.let {
                        put("stop_reason", it.stopReason)
                        put("missing_capability", JSONArray(it.missingCapability))
                    }
                    put("input_tokens", sessionUsage.inputTokens)
                    put("output_tokens", sessionUsage.outputTokens)
                    put("cache_read_tokens", sessionUsage.cacheReadTokens)
                    put("cache_write_tokens", sessionUsage.cacheWriteTokens)
                    put("uncached_input_tokens", sessionUsage.uncachedInputTokens)
                    put("turn_input_tokens", turnInputTokens)
                    put("turn_output_tokens", turnOutputTokens)
                    put("turn_cache_read_tokens", turnCacheReadTokens)
                    put("turn_cache_write_tokens", turnCacheWriteTokens)
                    avgInputTokensPerStep?.let { put("avg_input_tokens_per_step", it) }
                    if (costWarning) put("cost_warning", true)
                    savedArtifact?.let { saved ->
                        put("artifact_path", saved.path)
                        put("artifact_chars", saved.chars)
                    }
                    failedArtifact?.let { failed ->
                        put("artifact_save_failed", true)
                        put("artifact_save_error", failed.reason)
                    }
                    effectiveModelLabel?.let { put("model", it) }
                    modelFallbackReason?.let { put("model_fallback_reason", it) }
                    if (summary.isNotBlank()) put("summary", summary)
                    errorText?.let { put("error", it) }
                },
                reportMarkdown = visibleOutput.ifBlank { errorText },
            )
            KiyoriLogger.i(
                TAG,
                "[root=${record.rootChatId.take(8)} child=${childChatId.take(8)}] settled status=${status.wire} durationMs=$elapsed activeMs=$activeMs turnTokens=${turnInputTokens + turnOutputTokens} cacheRead=$turnCacheReadTokens sessionTokens=${sessionUsage.totalTokens}",
            )
        }

        return SubagentTurnOutcome(
            childChatId = childChatId,
            status = status,
            summary = summary,
            output = visibleOutput,
            error = errorText,
            durationMs = elapsed,
            inputTokens = sessionUsage.inputTokens,
            outputTokens = sessionUsage.outputTokens,
            cacheReadTokens = sessionUsage.cacheReadTokens,
            cacheWriteTokens = sessionUsage.cacheWriteTokens,
            uncachedInputTokens = sessionUsage.uncachedInputTokens,
            cacheHitRate = sessionUsage.cacheHitRate,
            turnInputTokens = turnInputTokens,
            turnOutputTokens = turnOutputTokens,
            turnCacheReadTokens = turnCacheReadTokens,
            turnCacheWriteTokens = turnCacheWriteTokens,
            turnUncachedInputTokens = turnUncachedInputTokens,
            turnCacheHitRate = turnCacheHitRate,
            avgInputTokensPerStep = avgInputTokensPerStep,
            costWarning = costWarning,
            activeMs = activeMs,
            approvalWaitMs = approvalWaitMs,
            turnId = turnId,
            stopReason = trip?.stopReason,
            missingCapability = trip?.missingCapability.orEmpty(),
            stepsExecuted = stepsExecuted,
            toolCallsExecuted = toolCallsExecuted,
            dispatchDecision = dispatchDecision,
            truncated = isTruncated,
            summaryTruncated = summaryTruncated,
            summaryTotalChars = summaryTotalChars,
            artifactPath = savedArtifact?.path,
            artifactChars = savedArtifact?.chars ?: 0,
            artifactSaveFailed = failedArtifact != null,
            artifactSaveError = failedArtifact?.reason,
            lastSubstantiveSummary = updatedMeta.lastSubstantiveSummary,
            lastSubstantiveArtifactPath = updatedMeta.lastSubstantiveArtifactPath,
            lastSubstantiveArtifactChars = updatedMeta.lastSubstantiveArtifactChars,
            budgetFinalizedReason = budgetFinalizedReason,
            effectiveModelLabel = effectiveModelLabel,
            modelFallbackReason = modelFallbackReason,
        )
    }

    suspend fun checkSubagent(
        callerChatId: String,
        subagentId: String?,
        waitTimeoutSec: Int = 0,
        statusFilter: String? = null,
        verbose: Boolean? = null,
    ): JSONObject {
        requireModeEnabled(callerChatId)
        val clampedTimeoutMs = waitTimeoutSec.coerceIn(0, 120) * 1000L
        val callerRoot = repository.resolveRootChatId(callerChatId)

        if (!subagentId.isNullOrBlank()) {
            // ACT-11：禁止子智能体等待自己（防止自等待死锁）。
            require(subagentId != callerChatId) { "Subagent cannot wait on or inspect itself as a target." }
            val existing = repository.getSubagent(subagentId)
                ?: throw IllegalArgumentException("Subagent not found: $subagentId")
            if (existing.rootChatId != callerRoot) {
                throw IllegalArgumentException("Subagent $subagentId does not belong to this conversation.")
            }
            var waitStats: WaitSettleStats? = null
            if (clampedTimeoutMs > 0L) {
                waitStats = awaitSubagentsSettled(callerChatId, listOf(subagentId), clampedTimeoutMs)
            }
            // SUB-03：等待期间若目标已被删除，明确报错而非返回过期缓存快照。
            val latest = repository.getSubagent(subagentId)
                ?: throw IllegalArgumentException("Subagent was deleted: $subagentId")
            return fitInlineJsonBudget(
                buildStatusSnapshotJson(
                    entity = latest,
                    includeLatestOutput = true,
                    verbose = verbose ?: true,
                ).apply {
                    waitStats?.let { stats ->
                        put("waited_ms", stats.waitMs)
                        if (stats.permitReacquireMs > 0L) put("permit_reacquire_ms", stats.permitReacquireMs)
                        if (stats.timedOut) put("wait_timed_out", true)
                    }
                }
            )
        }

        val children = repository.getDirectChildren(callerChatId)
        var waitStats: WaitSettleStats? = null
        if (clampedTimeoutMs > 0L) {
            waitStats = awaitSubagentsSettled(
                callerChatId,
                children.map { it.childChatId }.filterNot { it == callerChatId },
                clampedTimeoutMs,
            )
        }
        val refreshed = repository.getDirectChildren(callerChatId)
        val normalizedFilter = statusFilter?.trim()?.lowercase()
        val filtered = when (normalizedFilter) {
            null, "", "all" -> refreshed
            "active" -> refreshed.filter { it.runStatus.isActive }
            "running" -> refreshed.filter {
                it.runStatus == SubagentRunStatus.RUNNING && getLivePhase(it.childChatId) == SubagentLivePhase.RUNNING
            }
            "completed" -> refreshed.filter { it.runStatus == SubagentRunStatus.COMPLETED }
            "failed" -> refreshed.filter { it.runStatus == SubagentRunStatus.FAILED }
            "cancelled" -> refreshed.filter { it.runStatus == SubagentRunStatus.CANCELLED }
            else -> throw IllegalArgumentException("Invalid status filter: $normalizedFilter")
        }
        val isVerbose = verbose ?: false
        // SUB-12：批量查询全部已过滤子智能体的用量快照，消除列表快照 N+1 SQL。
        val usageByChatId = repository.getDetailedUsageForChats(filtered.map { it.childChatId })
        val array = JSONArray()
        for (item in filtered) {
            array.put(
                buildStatusSnapshotJson(
                    entity = item,
                    includeLatestOutput = false,
                    verbose = isVerbose,
                    preloadedUsage = usageByChatId[item.childChatId] ?: SubagentChatUsageSnapshot(),
                )
            )
        }
        val concurrencySnap = concurrencyGate.currentSnapshot()
        val activeCount = refreshed.count { it.runStatus.isActive }
        val executingCount = refreshed.count {
            it.runStatus == SubagentRunStatus.RUNNING && getLivePhase(it.childChatId) == SubagentLivePhase.RUNNING
        }
        val awaitingApprovalCount = refreshed.count {
            it.runStatus == SubagentRunStatus.AWAITING_APPROVAL ||
                getLivePhase(it.childChatId) == SubagentLivePhase.AWAITING_APPROVAL
        }
        val cancellingCount = refreshed.count { getLivePhase(it.childChatId) == SubagentLivePhase.CANCELLING }
        return fitInlineJsonBudget(
            JSONObject().apply {
                put("parent_chat_id", callerChatId)
                put("count", filtered.size)
                put("total_count", refreshed.size)
                if (!normalizedFilter.isNullOrBlank() && normalizedFilter != "all") {
                    put("status_filter", normalizedFilter)
                }
                // SUB-10：保留 running_count 向后兼容，同时提供细粒度 active/executing/awaiting_approval/cancelling 计数。
                put("running_count", activeCount)
                put("active_count", activeCount)
                put("executing_count", executingCount)
                put("awaiting_approval_count", awaitingApprovalCount)
                if (cancellingCount > 0) put("cancelling_count", cancellingCount)
                put("queued_count", refreshed.count { getLivePhase(it.childChatId) == SubagentLivePhase.QUEUED })
                put("active_concurrency", concurrencySnap.activeCount)
                put("max_concurrency", cachedMaxConcurrent)
                waitStats?.let { stats ->
                    put("waited_ms", stats.waitMs)
                    if (stats.permitReacquireMs > 0L) put("permit_reacquire_ms", stats.permitReacquireMs)
                    if (stats.timedOut) put("wait_timed_out", true)
                }
                put("subagents", array)
            }
        )
    }

    private data class WaitSettleStats(
        val waitMs: Long = 0L,
        val permitReacquireMs: Long = 0L,
        val timedOut: Boolean = false,
    )

    private suspend fun awaitSubagentsSettled(
        callerChatId: String,
        childIds: List<String>,
        timeoutMs: Long,
    ): WaitSettleStats {
        val safeIds = childIds.filter { it.isNotBlank() && it != callerChatId }.distinct()
        if (safeIds.isEmpty() || timeoutMs <= 0L) return WaitSettleStats()
        val core = mainCore()
        val waitStart = monotonicClock()
        var waitEnd = waitStart
        var timedOut = false
        withNestedWaitPermitYield(callerChatId) {
            val completed = withTimeoutOrNull(timeoutMs) {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    // 注册事务失败也会结束 Job，此时没有可消费的回合结果。
                    safeIds.mapNotNull { runningSlots[it]?.job }.joinAll()
                    val stillActive = safeIds.any { id ->
                        inspectBusyReason(id, core) != null ||
                            repository.getSubagent(id)?.runStatus?.isActive == true
                    }
                    if (!stillActive) break
                    delay(100L)
                }
                true
            }
            timedOut = completed == null
            waitEnd = monotonicClock()
        }
        val afterReacquire = monotonicClock()
        return WaitSettleStats(
            waitMs = (waitEnd - waitStart).coerceAtLeast(0L),
            permitReacquireMs = (afterReacquire - waitEnd).coerceAtLeast(0L),
            timedOut = timedOut,
        )
    }

    suspend fun interruptSubagent(
        callerChatId: String?,
        subagentId: String,
    ): JSONObject {
        val core = mainCore()
        // 查询权限和谱系可能挂起。开始查询前冻结目标，绝不取消查询期间新受理的回合。
        val slot = runningSlots[subagentId]
        val external = if (slot == null) core.getActiveTurnReceipt(subagentId) else null
        val targetTurnId = slot?.receipt?.turnId ?: external?.turnId ?: 0L
        val record = repository.getSubagent(subagentId)
            ?: throw IllegalArgumentException("Subagent not found: $subagentId")
        if (callerChatId != null) {
            requireModeEnabled(callerChatId)
            require(record.rootChatId == repository.resolveRootChatId(callerChatId)) {
                "Subagent $subagentId does not belong to this conversation."
            }
        }
        val interrupted = synchronized(ownershipLock) {
            when {
                slot != null && runningSlots[subagentId] === slot &&
                    slot.job.isActive && slot.receipt?.terminalStateDeferred?.isCompleted != true -> {
                    updateLivePhase(subagentId, SubagentLivePhase.CANCELLING)
                    slot.job.cancel(CancellationException("Interrupted by user or parent agent"))
                    true
                }
                external != null && core.getActiveTurnReceipt(subagentId) === external -> {
                    updateLivePhase(subagentId, SubagentLivePhase.CANCELLING)
                    core.cancelMessage(subagentId, external.turnId)
                    true
                }
                else -> false
            }
        }
        var settledWithinTimeout = !interrupted
        if (interrupted) {
            val settled = withTimeoutOrNull(INTERRUPT_SETTLE_TIMEOUT_MS) {
                if (slot != null) slot.job.join()
                if (external != null) {
                    external.terminalStateDeferred.await()
                    while (externalTurns[subagentId]?.receipt === external) delay(25L)
                }
                true
            }
            settledWithinTimeout = settled == true
        }
        val latest = repository.getSubagent(subagentId) ?: record
        val actuallySettled = interrupted && settledWithinTimeout && latest.runStatus.isTerminal
        if (interrupted) {
            // ACT-01：仅当确实在超时内完成结算并落入终态时才记录 SUBAGENT_INTERRUPTED + 终态；
            // 若仍在排空取消，诚实记录 SUBAGENT_INTERRUPT_REQUESTED 而不伪造 CANCELLED 终态。
            appendOrchestrationAudit(
                chatId = latest.parentChatId,
                eventType = if (actuallySettled) "SUBAGENT_INTERRUPTED" else "SUBAGENT_INTERRUPT_REQUESTED",
                actor = if (callerChatId == null) "USER" else "ASSISTANT",
                summary = if (actuallySettled) {
                    "已中止子智能体「${latest.taskLabel}」"
                } else {
                    "已请求中止子智能体「${latest.taskLabel}」（仍在停止中）"
                },
                sourceChatId = subagentId,
                terminalState = if (actuallySettled) latest.status.uppercase() else null,
                payloadJson = JSONObject().apply {
                    put("subagent_id", subagentId)
                    if (targetTurnId > 0L) put("turn_id", targetTurnId)
                    put("task", latest.taskLabel)
                    put("status", latest.status)
                    put("settled", actuallySettled)
                },
            )
        }
        return JSONObject().apply {
            put("subagent_id", subagentId)
            if (targetTurnId > 0L) put("turn_id", targetTurnId)
            put("interrupted", interrupted)
            put("settled", actuallySettled)
            put("status", latest.status)
            val phase = getLivePhase(subagentId)
            if (phase.isBusy) put("live_phase", phase.wire)
        }
    }

    /**
     * ACT-02 / ACT-03：级联删除前仅负责按调用方冻结的 `descendantIds` 快照停止在途执行，
     * 绝不提前抹除运行元数据或历史记录，以免后续 Room 事务因锁定/失败回滚导致元数据永久丢失。
     */
    suspend fun stopSubtreeBeforeDeletion(
        targetChatId: String,
        descendantIds: List<String>,
    ) {
        val orderedIds = (descendantIds + targetChatId).distinct()
        val jobs = orderedIds.mapNotNull { runningSlots[it]?.job }
        orderedIds.asReversed().forEach { id ->
            runCatching { interruptSubagent(callerChatId = null, subagentId = id) }
        }
        withTimeoutOrNull(3_000L) { jobs.joinAll() }
        val deadline = System.currentTimeMillis() + 3_000L
        val core = mainCore()
        while (System.currentTimeMillis() < deadline && orderedIds.any { core.getActiveTurnId(it) > 0L }) {
            delay(50L)
        }
    }

    /** ACT-02 / ACT-03：仅在 Room 删除事务真实提交后调用，彻底清理所有已删除会话（含叶子子智能体）的运行态残留。 */
    fun purgeRuntimeStateForDeletedChats(deletedChatIds: Collection<String>) {
        deletedChatIds.forEach { id ->
            if (id.isBlank()) return@forEach
            cancelApprovalsForChat(id)
            deleteRuntimeMeta(id)
            recentTurnHistory.remove(id)
            updateLivePhase(id, SubagentLivePhase.IDLE)
        }
    }

    suspend fun cancelSubtree(ancestorChatId: String) {
        val descendants = runCatching { repository.getDescendantChatIds(ancestorChatId) }
            .getOrDefault(emptyList())
        stopSubtreeBeforeDeletion(ancestorChatId, descendants)
    }

    suspend fun cancelAllForRoot(rootChatId: String) {
        val all = runCatching { repository.getByRootChatId(rootChatId) }.getOrDefault(emptyList())
        all.filter { it.runStatus.isActive || runningSlots.containsKey(it.childChatId) }
            .forEach { rec ->
                runCatching { interruptSubagent(callerChatId = null, subagentId = rec.childChatId) }
            }
    }

    /** ACT-10：仅清理本进程启动前遗留的僵尸运行态，不叠加离线关机时长，并与启动期新派发协同互斥。 */
    suspend fun reconcileStaleOnStartup() {
        startupReconcileStarted.set(true)
        try {
            val cleaned = repository.reconcileStaleRunningStates(
                now = System.currentTimeMillis(),
                cutoffTimestamp = processStartedAtMs,
            )
            if (cleaned > 0) {
                KiyoriLogger.i(TAG, "Reconciled $cleaned stale running subagent session(s) on startup")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            KiyoriLogger.w(TAG, "Failed to reconcile stale subagent sessions", error)
        } finally {
            startupReconcileDone.complete(Unit)
        }
    }

    /**
     * SUB-11：仅在当前对话存在直属子智能体时构建极简动态花名册，附着于当前用户轮尾部，绝不写入首条系统提示词。
     * 按紧急优先级排序（待审批 → 运行/取消中 → 排队中 → 最近更新的终态），避免超过 12 个时把活跃成员截断。
     */
    suspend fun buildDynamicRosterPrompt(chatId: String, useEnglish: Boolean): String {
        val modeEnabled = try {
            repository.isSubagentModeEnabled(chatId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        if (!modeEnabled) return ""
        if (getEffectivePolicy(chatId)?.allowDelegation == false) return ""
        val self = try {
            repository.getSubagent(chatId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        val maxDepth = try {
            apiPreferences.getSubagentMaxDepth()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ApiPreferences.DEFAULT_SUBAGENT_MAX_DEPTH
        }
        if (self != null && self.depth >= maxDepth) return ""
        val children = try {
            repository.getDirectChildren(chatId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        if (children.isEmpty()) return ""
        val prioritized = children.sortedWith(
            compareBy<SubagentSessionEntity> { child ->
                val phase = getLivePhase(child.childChatId)
                when {
                    child.runStatus == SubagentRunStatus.AWAITING_APPROVAL || phase == SubagentLivePhase.AWAITING_APPROVAL -> 0
                    phase == SubagentLivePhase.CANCELLING -> 1
                    child.runStatus == SubagentRunStatus.RUNNING && phase != SubagentLivePhase.QUEUED -> 2
                    phase == SubagentLivePhase.QUEUED -> 3
                    else -> 4
                }
            }.thenByDescending { it.updatedAt }
        )
        val shown = prioritized.take(ROSTER_PROMPT_MAX_ITEMS)
        val omitted = prioritized.drop(ROSTER_PROMPT_MAX_ITEMS)
        val sb = StringBuilder()
        if (useEnglish) {
            sb.appendLine("Active or existing direct subagents for this conversation:")
        } else {
            sb.appendLine("当前对话已派发的直属子智能体状态：")
        }
        shown.forEach { child ->
            val alias = child.agentName?.let { " ($it)" }.orEmpty()
            val livePhase = getLivePhase(child.childChatId)
            val displayStatus = when {
                livePhase == SubagentLivePhase.CANCELLING -> "cancelling"
                child.runStatus == SubagentRunStatus.RUNNING && livePhase == SubagentLivePhase.QUEUED -> "queued"
                else -> child.status
            }
            val pending = child.pendingApprovalTool?.let { " [awaiting_approval: $it]" }.orEmpty()
            sb.appendLine(
                "- id=${child.childChatId}$alias | task=${child.taskLabel} | mode=${child.mode} | status=$displayStatus$pending"
            )
        }
        if (omitted.isNotEmpty()) {
            val omittedActive = omitted.count { it.runStatus.isActive }
            if (useEnglish) {
                val activePart = if (omittedActive > 0) " including $omittedActive active" else ""
                sb.appendLine("(+${omitted.size} more subagent(s)$activePart omitted; call check_subagent to inspect all.)")
            } else {
                val activePart = if (omittedActive > 0) "（含 $omittedActive 个活跃）" else ""
                sb.appendLine("（另有 ${omitted.size} 个子智能体${activePart}未展开，可调用 check_subagent 查看全部）")
            }
        }
        return sb.toString().trimEnd()
    }

    private suspend fun buildStatusSnapshotJson(
        entity: SubagentSessionEntity,
        includeLatestOutput: Boolean,
        verbose: Boolean = true,
        preloadedUsage: SubagentChatUsageSnapshot? = null,
    ): JSONObject {
        val now = System.currentTimeMillis()
        val liveDelta = if (entity.runStatus.isActive && entity.activeTurnStartedAt != null) {
            (now - entity.activeTurnStartedAt).coerceAtLeast(0L)
        } else 0L
        val usageSnap = preloadedUsage ?: resolveDetailedChatTokenUsage(entity.childChatId, null)
        val livePhase = getLivePhase(entity.childChatId)
        val activeGuard = if (entity.runStatus.isActive) guardFor(entity.childChatId) else null
        val meta = readRuntimeMeta(entity.childChatId)
        val concurrencySnap = concurrencyGate.currentSnapshot()

        return JSONObject().apply {
            put("subagent_id", entity.childChatId)
            entity.agentName?.let { put("name", it) }
            put("task", entity.taskLabel)
            if (meta.taskTruncated) put("task_truncated", true)
            put("mode", entity.mode)
            put("spawn_type", entity.spawnType)
            put("permission_profile", entity.effectivePermissionProfile.wire)
            put("approval_mode", entity.effectiveApprovalMode.wire)
            put("status", entity.status)
            if (livePhase != SubagentLivePhase.IDLE) {
                put("live_phase", livePhase.wire)
                if (livePhase == SubagentLivePhase.QUEUED) {
                    val pos = concurrencySnap.queuePositionOf(entity.childChatId)
                    if (pos > 0) {
                        put("queue_position", pos)
                    } else {
                        put("queue_state", "entering_queue")
                    }
                    put("active_concurrency", concurrencySnap.activeCount)
                    put("max_concurrency", cachedMaxConcurrent)
                }
            }
            if (entity.runStatus.isActive) {
                put("live_steps", activeGuard?.stepsExecuted?.get() ?: 0)
                put("live_active_ms", activeGuard?.activeElapsedMs() ?: 0L)
            }
            put("duration_ms", entity.settledDurationMs + liveDelta)
            // SUB-09：回退父模型时不误报静态 assignedModelLabel，显式区分实际模型与回退原因。
            val effectiveModel = when {
                meta.lastModelFallbackReason != null -> null
                !meta.lastEffectiveModelLabel.isNullOrBlank() -> meta.lastEffectiveModelLabel
                else -> entity.assignedModelLabel
            }
            effectiveModel?.let { put("model", it) }
            if (meta.lastModelFallbackReason != null) {
                entity.assignedModelLabel?.let { put("assigned_model", it) }
                put("model_fallback_reason", meta.lastModelFallbackReason)
            }
            entity.pendingApprovalTool?.let { put("pending_approval", it) }
            if (verbose && !entity.runStatus.isActive) {
                entity.lastTurnSummary?.let { put("summary", it) }
                if (!meta.lastSubstantiveSummary.isNullOrBlank() && meta.lastSubstantiveSummary != entity.lastTurnSummary) {
                    put("last_substantive_summary", meta.lastSubstantiveSummary)
                }
                if (!meta.latestArtifactPath.isNullOrBlank()) {
                    put("latest_artifact_path", meta.latestArtifactPath)
                    if (meta.latestArtifactChars > 0) put("latest_artifact_chars", meta.latestArtifactChars)
                    meta.latestArtifactStatus?.let { put("latest_artifact_status", it) }
                }
                if (!meta.lastSubstantiveArtifactPath.isNullOrBlank() &&
                    meta.lastSubstantiveArtifactPath != meta.latestArtifactPath
                ) {
                    put("last_substantive_artifact_path", meta.lastSubstantiveArtifactPath)
                    if (meta.lastSubstantiveArtifactChars > 0) {
                        put("last_substantive_artifact_chars", meta.lastSubstantiveArtifactChars)
                    }
                }
            }
            entity.lastError?.let { put("error", it) }
            if (entity.runStatus.isTerminal && entity.runStatus != SubagentRunStatus.COMPLETED) {
                put("resumable", true)
            }
            if (entity.runStatus.isActive && usageSnap.inputTokens == 0L && usageSnap.outputTokens == 0L) {
                put("usage", JSONObject.NULL)
            } else {
                put(
                    "usage",
                    JSONObject().apply {
                        putUsageMetrics(
                            inputTokens = usageSnap.inputTokens,
                            outputTokens = usageSnap.outputTokens,
                            cacheReadTokens = usageSnap.cacheReadTokens,
                            cacheWriteTokens = usageSnap.cacheWriteTokens,
                            uncachedInputTokens = usageSnap.uncachedInputTokens,
                            cacheHitRate = usageSnap.cacheHitRate,
                        )
                    },
                )
            }
            if (verbose) {
                put(
                    "session_usage",
                    JSONObject().apply {
                        putUsageMetrics(
                            inputTokens = usageSnap.inputTokens,
                            outputTokens = usageSnap.outputTokens,
                            cacheReadTokens = usageSnap.cacheReadTokens,
                            cacheWriteTokens = usageSnap.cacheWriteTokens,
                            uncachedInputTokens = usageSnap.uncachedInputTokens,
                            cacheHitRate = usageSnap.cacheHitRate,
                        )
                    },
                )
            }
            // SUB-12：非 verbose 列表模式直接从锁内提取标量字段，避免冗余整对象 JSON 序列化拷贝。
            if (!verbose) {
                val deque = recentTurnHistory[entity.childChatId]
                if (deque != null && !entity.runStatus.isActive) {
                    synchronized(deque) {
                        deque.lastOrNull()?.let { lastTurn ->
                            if (lastTurn.has("turn_id")) put("turn_id", lastTurn.getLong("turn_id"))
                            if (lastTurn.optBoolean("truncated")) put("truncated", true)
                            if (lastTurn.has("consumed_steps")) put("consumed_steps", lastTurn.optInt("consumed_steps"))
                            lastTurn.optString("stop_reason").takeIf { it.isNotBlank() }?.let { put("stop_reason", it) }
                        }
                    }
                }
            } else {
                val turnsSnapshot = recentTurnHistory[entity.childChatId]?.let { deque ->
                    synchronized(deque) {
                        if (includeLatestOutput) deque.map { JSONObject(it.toString()) }
                        else listOfNotNull(deque.lastOrNull()?.let { JSONObject(it.toString()) })
                    }
                }.orEmpty()
                // 续聊期间仅在历史数组中展示已结束的回合，避免把旧失败原因标在新回合上。
                turnsSnapshot.lastOrNull()?.takeUnless { entity.runStatus.isActive }?.let { lastTurn ->
                    if (lastTurn.has("turn_id")) put("turn_id", lastTurn.getLong("turn_id"))
                    if (lastTurn.optBoolean("truncated")) put("truncated", true)
                    if (lastTurn.optBoolean("summary_truncated")) {
                        put("summary_truncated", true)
                        put("summary_total_chars", lastTurn.getInt("summary_total_chars"))
                    }
                    if (includeLatestOutput && lastTurn.has("partial_output")) {
                        put("partial_output", lastTurn.getString("partial_output"))
                        if (lastTurn.optBoolean("output_truncated")) {
                            put("output_truncated", true)
                            put("output_total_chars", lastTurn.optInt("output_total_chars"))
                            put("output_returned_chars", lastTurn.optInt("output_returned_chars"))
                        }
                    }
                    if (lastTurn.optBoolean("artifact_save_failed")) {
                        put("artifact_save_failed", true)
                        lastTurn.optString("artifact_save_error").takeIf { it.isNotBlank() }?.let {
                            put("artifact_save_error", it)
                        }
                    }
                    put("turn_duration_ms", lastTurn.getLong("duration_ms"))
                    lastTurn.optJSONArray("missing_capability")?.let { put("missing_capability", JSONArray(it.toString())) }
                    lastTurn.optJSONObject("turn_usage")?.let { put("turn_usage", JSONObject(it.toString())) }
                    if (lastTurn.has("active_ms")) put("active_ms", lastTurn.optLong("active_ms"))
                    if (lastTurn.has("approval_wait_ms")) put("approval_wait_ms", lastTurn.optLong("approval_wait_ms"))
                    if (lastTurn.has("consumed_steps")) put("consumed_steps", lastTurn.optInt("consumed_steps"))
                    lastTurn.optString("stop_reason").takeIf { it.isNotBlank() }?.let { put("stop_reason", it) }
                }
                if (includeLatestOutput && turnsSnapshot.isNotEmpty()) {
                    val turnsArr = JSONArray()
                    turnsSnapshot.forEach {
                        it.remove("partial_output")
                        turnsArr.put(it)
                    }
                    put("recent_turns", turnsArr)
                }
                // SUB-03：优先按已结算消息时间戳精确加载，避免扫描全历史错读其他消息；读库失败或已删除时显式标注。
                if (includeLatestOutput && entity.runStatus == SubagentRunStatus.COMPLETED && !entity.lastTurnSummary.isNullOrBlank()) {
                    val settledTs = meta.lastSettledMessageTimestamp
                    val loadedResult = runCatching {
                        if (settledTs != null) {
                            chatHistoryManager.loadMessageByTimestampStrict(entity.childChatId, settledTs)
                        } else {
                            chatHistoryManager.loadLatestAiMessageStrict(entity.childChatId)
                        }
                    }
                    if (loadedResult.isFailure) {
                        put("output_unavailable", true)
                        put("output_unavailable_reason", "history_read_failed")
                    } else {
                        val rawContent = loadedResult.getOrNull()?.content
                        if (!rawContent.isNullOrBlank()) {
                            val visible = extractVisibleSubagentAnswer(rawContent)
                            val capped = safeTakeUtf16(visible, MAX_RETURN_OUTPUT_CHARS)
                            put("output", capped)
                            if (capped.length < visible.length) {
                                put("output_truncated", true)
                                put("output_total_chars", visible.length)
                                put("output_returned_chars", capped.length)
                            }
                        } else if (settledTs != null) {
                            put("output_unavailable", true)
                            put("output_unavailable_reason", "settled_message_missing")
                        }
                    }
                }
            }
        }
    }

    private fun buildOutcomeJson(
        session: SubagentSessionEntity,
        outcome: SubagentTurnOutcome,
    ): JSONObject = fitInlineJsonBudget(
        JSONObject().apply {
            put("subagent_id", session.childChatId)
            if (outcome.turnId > 0L) put("turn_id", outcome.turnId)
            session.agentName?.let { put("name", it) }
            put("task", session.taskLabel)
            if (readRuntimeMeta(session.childChatId).taskTruncated) put("task_truncated", true)
            put("mode", session.mode)
            put("spawn_type", session.spawnType)
            if (outcome.dispatchDecision != null) {
                putDispatchDecision(outcome.dispatchDecision)
            } else {
                put("permission_profile", session.effectivePermissionProfile.wire)
                put("effective_permission_profile", session.effectivePermissionProfile.wire)
            }
            put("approval_mode", session.effectiveApprovalMode.wire)
            put("status", outcome.status.wire)
            put("duration_ms", outcome.durationMs)
            put("turn_duration_ms", outcome.durationMs)
            put("active_ms", outcome.activeMs)
            put("approval_wait_ms", outcome.approvalWaitMs)
            // SUB-09：诚实输出本次实际使用的模型，发生回退时明确上报 assigned_model 与 model_fallback_reason。
            val reportedModel = when {
                outcome.modelFallbackReason != null -> null
                !outcome.effectiveModelLabel.isNullOrBlank() -> outcome.effectiveModelLabel
                else -> session.assignedModelLabel
            }
            reportedModel?.let { put("model", it) }
            if (outcome.modelFallbackReason != null) {
                session.assignedModelLabel?.let { put("assigned_model", it) }
                put("model_fallback_reason", outcome.modelFallbackReason)
            }
            put(
                "usage",
                JSONObject().apply {
                    putUsageMetrics(
                        inputTokens = outcome.inputTokens,
                        outputTokens = outcome.outputTokens,
                        cacheReadTokens = outcome.cacheReadTokens,
                        cacheWriteTokens = outcome.cacheWriteTokens,
                        uncachedInputTokens = outcome.uncachedInputTokens,
                        cacheHitRate = outcome.cacheHitRate,
                    )
                },
            )
            put(
                "turn_usage",
                JSONObject().apply {
                    putUsageMetrics(
                        inputTokens = outcome.turnInputTokens,
                        outputTokens = outcome.turnOutputTokens,
                        cacheReadTokens = outcome.turnCacheReadTokens,
                        cacheWriteTokens = outcome.turnCacheWriteTokens,
                        uncachedInputTokens = outcome.turnUncachedInputTokens,
                        cacheHitRate = outcome.turnCacheHitRate,
                    )
                },
            )
            put(
                "session_usage",
                JSONObject().apply {
                    putUsageMetrics(
                        inputTokens = outcome.inputTokens,
                        outputTokens = outcome.outputTokens,
                        cacheReadTokens = outcome.cacheReadTokens,
                        cacheWriteTokens = outcome.cacheWriteTokens,
                        uncachedInputTokens = outcome.uncachedInputTokens,
                        cacheHitRate = outcome.cacheHitRate,
                    )
                },
            )
            outcome.avgInputTokensPerStep?.let { put("avg_input_tokens_per_step", it) }
            if (outcome.costWarning) put("cost_warning", true)
            outcome.budgetFinalizedReason?.let {
                put("finalized_at_budget", true)
                put("budget_limit_reached", it)
            }
            if (outcome.summary.isNotBlank()) put("summary", outcome.summary)
            if (!outcome.lastSubstantiveSummary.isNullOrBlank() && outcome.lastSubstantiveSummary != outcome.summary) {
                put("last_substantive_summary", outcome.lastSubstantiveSummary)
            }
            if (outcome.summaryTruncated) {
                put("summary_truncated", true)
                put("summary_total_chars", outcome.summaryTotalChars)
            }
            if (!outcome.artifactPath.isNullOrBlank()) {
                put("artifact_path", outcome.artifactPath)
                if (outcome.artifactChars > 0) put("artifact_chars", outcome.artifactChars)
            }
            if (outcome.artifactSaveFailed) {
                put("artifact_save_failed", true)
                outcome.artifactSaveError?.let { put("artifact_save_error", it) }
            }
            if (!outcome.lastSubstantiveArtifactPath.isNullOrBlank() &&
                outcome.lastSubstantiveArtifactPath != outcome.artifactPath
            ) {
                put("last_substantive_artifact_path", outcome.lastSubstantiveArtifactPath)
                if (outcome.lastSubstantiveArtifactChars > 0) {
                    put("last_substantive_artifact_chars", outcome.lastSubstantiveArtifactChars)
                }
            }
            // SUB-02 / SUB-08：截断回合仅输出 partial_output，绝不与 output 双倍复制击穿 24K 工具响应预算；
            // 同时对超长正文做代理对安全截断并显式标注 output_truncated/output_total_chars/output_returned_chars。
            if (outcome.output.isNotBlank()) {
                val cappedOutput = safeTakeUtf16(outcome.output, MAX_RETURN_OUTPUT_CHARS)
                val wasCapped = cappedOutput.length < outcome.output.length
                if (outcome.truncated) {
                    put("truncated", true)
                    put("partial_output", cappedOutput)
                } else {
                    put("output", cappedOutput)
                }
                if (wasCapped) {
                    put("output_truncated", true)
                    put("output_total_chars", outcome.output.length)
                    put("output_returned_chars", cappedOutput.length)
                }
            } else if (outcome.truncated) {
                put("truncated", true)
            }
            if (outcome.status != SubagentRunStatus.COMPLETED &&
                outcome.stopReason !in setOf(
                    SubagentDispatchPolicyResolver.STOP_MISSING_WORKSPACE,
                    SubagentDispatchPolicyResolver.STOP_REQUIRED_CAPABILITY_UNAVAILABLE,
                )
            ) {
                put("resumable", true)
            }
            outcome.error?.let { put("error", it) }
            outcome.stopReason?.let { put("stop_reason", it) }
            if (outcome.missingCapability.isNotEmpty()) {
                put("missing_capability", JSONArray(outcome.missingCapability))
            }
            put("consumed_steps", outcome.stepsExecuted)
            if (outcome.toolCallsExecuted > 0) put("tool_calls_executed", outcome.toolCallsExecuted)
            put("total_tokens", outcome.inputTokens + outcome.outputTokens)
        }
    )

    companion object {
        private const val TAG = "SubagentRuntime"
        private const val BACKGROUND_APPROVAL_TIMEOUT_MS = 300_000L // 5 分钟，给用户充足时间点开胶囊审批
        private const val BUSY_WAIT_TIMEOUT_MS = 120_000L
        private const val INTERRUPT_SETTLE_TIMEOUT_MS = 1_500L
        private const val FINISH_SETTLE_WARN_MS = 5_000L
        private const val ROSTER_PROMPT_MAX_ITEMS = 12
        internal const val MAX_RETURN_OUTPUT_CHARS = 16_000
        internal const val ARTIFACT_SPILL_THRESHOLD_CHARS = 4_000
        private const val INLINE_JSON_SAFETY_MARGIN_CHARS = 1_024

        /** SUB-02：UTF-16 代理对安全截断，避免将 emoji/罕见汉字从高低代理对中间劈开。 */
        internal fun safeTakeUtf16(text: String, maxChars: Int): String {
            if (maxChars <= 0 || text.isEmpty()) return ""
            if (text.length <= maxChars) return text
            var end = maxChars
            if (end > 0 && Character.isHighSurrogate(text[end - 1])) {
                end--
            }
            return text.substring(0, end)
        }

        /**
         * SUB-08：确保返回给工具总线的结构化 JSON 始终严格落在 `ToolExecutionLimits.MAX_INLINE_TOOL_RESPONSE_CHARS`
         * （24,000）以内，避免被 `ToolResponseBudget` 整体降级成不可解析的纯文本预览。
         */
        internal fun fitInlineJsonBudget(
            json: JSONObject,
            maxBudgetChars: Int = ToolExecutionLimits.MAX_INLINE_TOOL_RESPONSE_CHARS - INLINE_JSON_SAFETY_MARGIN_CHARS,
        ): JSONObject {
            val serialized = json.toString()
            if (serialized.length <= maxBudgetChars) return json

            // 1. 若存在大体积 recent_turns，优先收缩历史数组只保留最近 2 轮。
            val recent = json.optJSONArray("recent_turns")
            if (recent != null && recent.length() > 2) {
                val trimmed = JSONArray()
                for (i in (recent.length() - 2) until recent.length()) {
                    trimmed.put(recent.get(i))
                }
                json.put("recent_turns", trimmed)
                json.put("recent_turns_truncated", true)
                if (json.toString().length <= maxBudgetChars) return json
            }

            // 2. 按实际超额字节精准裁剪 output 或 partial_output，保持 JSON 完整可解析。
            for (field in listOf("output", "partial_output")) {
                if (!json.has(field)) continue
                val current = json.optString(field)
                if (current.isEmpty()) continue
                val totalChars = json.optInt("output_total_chars", current.length).coerceAtLeast(current.length)
                var excess = json.toString().length - maxBudgetChars
                var nextLen = (current.length - excess - 128).coerceAtLeast(0)
                repeat(4) {
                    if (excess <= 0) return@repeat
                    val clipped = safeTakeUtf16(current, nextLen)
                    json.put(field, clipped)
                    json.put("output_truncated", true)
                    json.put("output_total_chars", totalChars)
                    json.put("output_returned_chars", clipped.length)
                    excess = json.toString().length - maxBudgetChars
                    if (excess > 0) {
                        nextLen = (clipped.length - excess - 128).coerceAtLeast(0)
                    }
                }
                if (json.toString().length <= maxBudgetChars) return json
            }
            return json
        }

        /** 判断某轮子智能体输出是否属于实质性任务产出（防止短确认句覆盖主报告摘要）。 */
        internal fun isSubstantiveSubagentOutput(
            visibleOutput: String,
            stepsExecuted: Int,
            status: SubagentRunStatus,
        ): Boolean {
            if (status != SubagentRunStatus.COMPLETED) return false
            val trimmed = visibleOutput.trim()
            if (trimmed.isEmpty()) return false
            return trimmed.length >= 240 ||
                stepsExecuted >= 2 ||
                trimmed.contains("\n- ") ||
                trimmed.contains("\n## ") ||
                trimmed.contains("```")
        }

        @Volatile
        private var INSTANCE: SubagentRuntimeCoordinator? = null

        fun getInstance(context: Context): SubagentRuntimeCoordinator {
            return INSTANCE ?: synchronized(this) {
                val app = context.applicationContext
                INSTANCE ?: SubagentRuntimeCoordinator(
                    app,
                    CoroutineScope(SupervisorJob() + Dispatchers.IO),
                    lazy { SubagentRepository(AppDatabase.getDatabase(app)) },
                    { ChatRuntimeHolder.getInstance(app).getCore(ChatRuntimeSlot.MAIN) },
                ).also { INSTANCE = it }
            }
        }

        internal fun extractVisibleSubagentAnswer(raw: String): String {
            if (raw.isBlank()) return ""
            val noThink = ChatUtils.removeThinkingContent(raw)
            val stripped = noThink
                .replace(Regex("<meta\\b[^>]*>[\\s\\S]*?</meta>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("<status\\b[^>]*>[\\s\\S]*?</status>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("<tool_[a-zA-Z0-9]+\\b[^>]*>[\\s\\S]*?</tool_[a-zA-Z0-9]+>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("<tool_result_[a-zA-Z0-9]+\\b[^>]*>[\\s\\S]*?</tool_result_[a-zA-Z0-9]+>", RegexOption.IGNORE_CASE), "")
                .trim()
            return stripped
        }

        private const val SUMMARY_LIMIT = 280
        private fun normalizeSummary(text: String) = text.replace(Regex("\\s+"), " ").trim()
        private fun truncateSummary(clean: String) =
            if (clean.length <= SUMMARY_LIMIT) clean else clean.take(SUMMARY_LIMIT - 3) + "..."

        internal fun buildConciseSummary(visibleOutput: String) = truncateSummary(normalizeSummary(visibleOutput))
    }
}
