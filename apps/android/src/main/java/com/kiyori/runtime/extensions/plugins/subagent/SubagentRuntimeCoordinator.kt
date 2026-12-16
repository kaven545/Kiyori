package com.kiyori.runtime.extensions.plugins.subagent

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.PromptFunctionType
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentApprovalMode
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
import com.kiyori.platform.util.ChatUtils
import com.kiyori.runtime.api.chat.ChatRuntimeHolder
import com.kiyori.runtime.api.chat.ChatRuntimeSlot
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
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
    while (true) {
        currentCoroutineContext().ensureActive()
        val pending = submit()
        when (val result = withContext(NonCancellable) { pending.await() }) {
            is ChatTurnSubmissionResult.Accepted -> {
                onAccepted(result.receipt)
                currentCoroutineContext().ensureActive()
                return result.receipt
            }
            is ChatTurnSubmissionResult.Busy -> {
                // 仅全局摘要压缩等未受理的短暂占用允许重试，不能中断另一个真实回合。
                check(result.activeTurnId == 0L) { "Subagent chat already has an active turn." }
                delay(250L)
            }
            is ChatTurnSubmissionResult.Rejected ->
                throw IllegalStateException(result.reason.ifBlank { "Subagent turn rejected" })
        }
    }
}

/**
 * 动态可调整上限的协程并发闸门：
 * 当用户在设置中调高/调低 `maxActiveSubagents` 时立即对后续派发生效，不遗漏也不超额释放许可。
 */
internal class DynamicConcurrencyGate {
    private val mutex = Mutex()
    private var activeCount = 0
    private val waiters = ArrayDeque<Pair<() -> Int, CompletableDeferred<Unit>>>()

    suspend fun acquire(limitProvider: () -> Int) {
        val waiter: CompletableDeferred<Unit>? = mutex.withLock {
            val limit = limitProvider().coerceAtLeast(1)
            if (activeCount < limit) {
                activeCount++
                null
            } else {
                CompletableDeferred<Unit>().also { waiters.addLast(limitProvider to it) }
            }
        }
        if (waiter != null) {
            try {
                waiter.await()
            } catch (cancelled: CancellationException) {
                // 等待者可能已被唤醒但尚未恢复执行。取消后仍须持锁退还已分配的许可。
                withContext(NonCancellable) {
                    mutex.withLock {
                        if (!waiters.removeAll { it.second === waiter } && waiter.isCompleted && !waiter.isCancelled) {
                            activeCount--
                            promoteWaitersLocked(null)
                        }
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
        }
    }

    /** 设置上限调高后立即唤醒等待者，而不是等某个运行中的任务先释放许可。 */
    suspend fun drainWaiters(limitProvider: () -> Int) {
        mutex.withLock {
            promoteWaitersLocked(limitProvider)
        }
    }

    private fun promoteWaitersLocked(limitProvider: (() -> Int)?) {
        while (waiters.isNotEmpty()) {
            val (storedLimitProvider, next) = waiters.first()
            if (!next.isActive) {
                waiters.removeFirst()
                continue
            }
            val limit = (limitProvider ?: storedLimitProvider)().coerceAtLeast(1)
            if (activeCount < limit) {
                waiters.removeFirst()
                activeCount++
                if (!next.complete(Unit)) {
                    activeCount = (activeCount - 1).coerceAtLeast(0)
                }
            } else {
                break
            }
        }
    }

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

    @Volatile
    private var cachedMaxConcurrent: Int = ApiPreferences.DEFAULT_SUBAGENT_MAX_CONCURRENT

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
        var baselineInputTokens: Long = 0L

        @Volatile
        var baselineOutputTokens: Long = 0L

        @Volatile
        var dispatchDecision: SubagentDispatchDecision? = null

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
        val turnInputTokens: Long = inputTokens,
        val turnOutputTokens: Long = outputTokens,
        val activeMs: Long = durationMs,
        val approvalWaitMs: Long = 0L,
        val turnId: Long = 0L,
        val stopReason: String? = null,
        val missingCapability: List<String> = emptyList(),
        val stepsExecuted: Int = 0,
        val dispatchDecision: SubagentDispatchDecision? = null,
        val truncated: Boolean = false,
        val summaryTruncated: Boolean = false,
        val summaryTotalChars: Int = 0,
    )

    private val runningSlots = ConcurrentHashMap<String, ExecutionSlot>()
    private val recentTurnHistory = ConcurrentHashMap<String, ArrayDeque<JSONObject>>()
    private data class SpawnOptions(val maxSteps: Int?, val maxTokens: Long?, val taskTruncated: Boolean)
    private val spawnOptions = ConcurrentHashMap<String, SpawnOptions>()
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

    private val approvalEntries = ConcurrentHashMap<String, ApprovalEntry>()
    private val _pendingApprovals = MutableStateFlow<List<PendingSubagentApproval>>(emptyList())
    val pendingApprovals: StateFlow<List<PendingSubagentApproval>> = _pendingApprovals.asStateFlow()

    init {
        coordinatorScope.launch {
            runCatching {
                cachedMaxConcurrent = apiPreferences.getSubagentMaxConcurrent()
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

    /** 记录子智能体模型步骤消耗，触发步数/Token/超时上限时立即中止该子回合。 */
    fun recordSubagentModelStep(
        chatId: String?,
        stepInputTokens: Long,
        stepOutputTokens: Long,
        hasMoreToolSteps: Boolean = true,
    ): SubagentGuardrailTrip? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        val guardrail = guardFor(cid) ?: return null
        val trip = guardrail.recordModelStep(stepInputTokens, stepOutputTokens, hasMoreToolSteps) ?: return null
        tripSubagentGuardrail(cid, guardrail, trip)
        return trip
    }

    /** 在模型返回工具调用、即将进入下一步工具执行前检查步数预算，确保单步直答不被误杀。 */
    fun checkSubagentStepBudgetBeforeNextStep(chatId: String?): SubagentGuardrailTrip? {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return null
        val guardrail = guardFor(cid) ?: return null
        val trip = guardrail.checkStepBudgetBeforeNextStep() ?: return null
        tripSubagentGuardrail(cid, guardrail, trip)
        return trip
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

    private fun CoroutineScope.watchTurn(chatId: String, guard: SubagentTurnGuardrailState) = launch {
        val timeout = guard.policy.maxWallClockMsPerTurn
        if (timeout <= 0) return@launch
        while (isActive) {
            delay((timeout - guard.activeElapsedMs()).coerceIn(1L, 1000L))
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
        if (approvalEntries.values.any { it.pending.childChatId == subagentId } ||
            phase == SubagentLivePhase.AWAITING_APPROVAL
        ) {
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
        val turn = synchronized(ownershipLock) {
            if (runningSlots.containsKey(chatId) || externalTurns.containsKey(chatId)) return
            val active = core.getActiveTurnReceipt(chatId) ?: return
            ExternalTurn(active).also { externalTurns[chatId] = it }
        }
        val receipt = turn.receipt
        coordinatorScope.launch {
            val startedAt = System.currentTimeMillis()
            try {
                val previous = repository.claimTurn(chatId, startedAt)
                if (previous == null) {
                    // 普通对话也会发状态通知，同一回合只查一次谱系。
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
                val (baseIn, baseOut) = repository.getTotalUsageForChat(chatId)
                val initial = spawnOptions[chatId]
                val guard = SubagentTurnGuardrailState(turnBudget(initial?.maxSteps, initial?.maxTokens), clock = monotonicClock)
                turn.guardrail = guard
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
                    baselineInputTokens = baseIn,
                    baselineOutputTokens = baseOut,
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
                if (core.getActiveTurnReceipt(chatId) !== receipt) monitorExternalTurn(core, chatId)
            }
        }
    }

    /**
     * 后台子智能体触发需要用户审批的工具时，挂起在协调器队列中，由顶栏胶囊与谱系抽屉引导用户审批，
     * 避免在主对话界面强行弹出全屏遮挡弹窗或导致多子智能体互斥锁死锁。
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
        approvalEntries[requestId] = ApprovalEntry(pending, deferred)
        publishApprovals()
        val guardrail = guardFor(childChatId)
        guardrail?.onPauseForApproval()
        return try {
            if (repository.markAwaitingApproval(childChatId, startedAt, "${tool.name}: $operationDescription") != 1) {
                return SubagentApprovalDecision.DENY
            }
            if (deferred.isActive) updateLivePhase(childChatId, SubagentLivePhase.AWAITING_APPROVAL)
            withTimeoutOrNull(BACKGROUND_APPROVAL_TIMEOUT_MS) {
                deferred.await()
            } ?: SubagentApprovalDecision.DENY
        } finally {
            withContext(NonCancellable) {
                guardrail?.onResumeFromApproval()
                approvalEntries.remove(requestId)
                deferred.complete(SubagentApprovalDecision.DENY)
                publishApprovals()
                if (approvalEntries.values.none { it.pending.childChatId == childChatId } &&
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

    fun resolveBackgroundApproval(requestId: String, result: SubagentApprovalDecision): Boolean {
        val entry = approvalEntries.remove(requestId) ?: return false
        publishApprovals()
        entry.decision.complete(result)
        coordinatorScope.launch {
            appendOrchestrationAudit(
                chatId = entry.pending.rootChatId,
                eventType = "SUBAGENT_APPROVAL_RESOLVED",
                actor = "USER",
                summary = "子智能体「${entry.pending.taskLabel}」工具审批：${entry.pending.tool.name} → ${result.name}",
                sourceChatId = entry.pending.childChatId,
                terminalState = if (result == SubagentApprovalDecision.DENY) "REJECTED" else "COMPLETED",
                payloadJson = JSONObject().apply {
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
        val matched = approvalEntries.values.filter { it.pending.childChatId == childChatId }
        if (matched.isEmpty()) return
        matched.forEach { entry ->
            approvalEntries.remove(entry.pending.requestId)
            entry.decision.complete(SubagentApprovalDecision.DENY)
        }
        publishApprovals()
    }

    private fun publishApprovals() {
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
     * 每次真正提交前重新核对持久化路由：关闭模型选择或从白名单移除后，
     * 历史 continuable 会话不能再沿用旧路由，改为继承当前父对话模型。
     */
    private suspend fun resolveDispatchModelOverride(
        session: SubagentSessionEntity,
    ): Pair<String?, Int?> {
        val configId = session.assignedModelConfigId?.takeIf { it.isNotBlank() } ?: return null to null
        if (!apiPreferences.isSubagentModelSelectionEnabled()) return null to null
        val index = session.assignedModelIndex?.coerceAtLeast(0) ?: 0
        val stillAllowed = runCatching {
            listAllowedModelOptions().any {
                it.available && it.route.configId == configId && it.route.modelIndex == index
            }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            false
        }
        return if (stillAllowed) configId to index else null to null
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
        val budgetPolicy = turnBudget(requestedMaxSteps, requestedMaxTokens)
        val allowedJson = serializeToolNameListJson(decision.mergedAllowedTools)
        val deniedJson = serializeToolNameListJson(decision.mergedDeniedTools)

        val (assignedConfigId, assignedModelIndex, assignedModelLabel) = resolveAssignedModel(requestedModelId)

        val forkSnapshot = if (spawnType == SubagentSpawnType.FORK && historyMode != "none") {
            SubagentForkProjector.projectSafeForkSnapshot(
                chatHistoryManager.loadChatMessages(parentChatId), historyMode ?: "full",
            )
        } else {
            ForkedHistorySnapshot(emptyList(), null)
        }

        val spawnEventId = appendOrchestrationAudit(
            chatId = parentChatId,
            eventType = if (spawnType == SubagentSpawnType.FORK) "SUBAGENT_FORKED" else "SUBAGENT_SPAWNED",
            actor = "ASSISTANT",
            summary = "委派子智能体：$cleanTask (${effectiveProfile.wire})",
            payloadJson = JSONObject().apply {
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
            sourceEventId = spawnEventId,
        )
        if (requestedMaxSteps != null || requestedMaxTokens != null || taskTruncated) {
            spawnOptions[session.childChatId] = SpawnOptions(requestedMaxSteps, requestedMaxTokens, taskTruncated)
        }
        KiyoriLogger.i(
            TAG,
            "[root=${rootChatId.take(8)} child=${session.childChatId.take(8)}] spawned task='$cleanTask' profile=${effectiveProfile.wire} approval=${effectiveApproval.wire} wait=$wait",
        )

        val effectivePrompt = if (spawnType == SubagentSpawnType.FORK && !contextBrief.isNullOrBlank()) {
            "[Parent Context Brief — Authoritative Override]\n${contextBrief.trim()}\n\n[Task Instruction]\n$cleanPrompt"
        } else {
            cleanPrompt
        }

        return if (wait) {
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
    }

    suspend fun messageSubagent(
        callerChatId: String,
        subagentId: String,
        prompt: String,
        wait: Boolean,
        onBusy: SubagentOnBusyPolicy = SubagentOnBusyPolicy.REJECT,
        requestedMaxSteps: Int? = null,
        requestedMaxTokens: Long? = null,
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
        // 续聊覆盖仅对本轮生效，尤其不能让并发争抢失败的请求改写后续预算。
        val initial = spawnOptions[subagentId]
        val budgetPolicy = turnBudget(requestedMaxSteps ?: initial?.maxSteps, requestedMaxTokens ?: initial?.maxTokens)
        appendOrchestrationAudit(
            chatId = callerChatId,
            eventType = "SUBAGENT_MESSAGED",
            actor = "ASSISTANT",
            summary = "向子智能体「${session.taskLabel}」发送续聊指令",
            sourceChatId = subagentId,
            payloadJson = JSONObject().apply {
                put("subagent_id", subagentId)
                put("task", session.taskLabel)
                put("wait", wait)
            },
            reportMarkdown = cleanPrompt,
        )
        return if (wait) {
            withNestedWaitPermitYield(callerChatId) {
                dispatchTurnForSubagent(session, cleanPrompt, wait = true, budgetPolicy = budgetPolicy)
            }
        } else {
            dispatchTurnForSubagent(session, cleanPrompt, wait = false, budgetPolicy = budgetPolicy)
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

    private suspend fun turnBudget(steps: Int? = null, tokens: Long? = null): SubagentBudgetPolicy {
        val maxSteps = apiPreferences.getSubagentMaxStepsPerTurn()
        val maxTokens = apiPreferences.getSubagentMaxTokensPerTurn().toLong()
        return SubagentBudgetPolicy(
            maxStepsPerTurn = steps?.coerceIn(1, maxSteps) ?: maxSteps,
            maxTotalTokensPerTurn = if (tokens != null && tokens > 0) {
                if (maxTokens > 0) minOf(tokens, maxTokens) else tokens
            } else maxTokens,
            maxWallClockMsPerTurn = apiPreferences.getSubagentTimeoutSecondsPerTurn() * 1000L,
            loopBreakerEnabled = apiPreferences.isSubagentLoopBreakerEnabled(),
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
    ): JSONObject {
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
                concurrencyGate.acquire { cachedMaxConcurrent }
                withContext(NonCancellable) {
                    slot.lock.withLock { slot.permitState = PermitState.HELD }
                }
                currentCoroutineContext().ensureActive()
                updateLivePhase(childChatId, SubagentLivePhase.RUNNING)
                val (baseIn, baseOut) = repository.getTotalUsageForChat(childChatId)
                slot.baselineInputTokens = baseIn
                slot.baselineOutputTokens = baseOut
                // 取得许可后才起算。监控随本次提交退出，不能在失败或取消后中断同一对话的新回合。
                val guardrail = SubagentTurnGuardrailState(budget, clock = monotonicClock)
                slot.guardrail = guardrail
                val watchdog = watchTurn(childChatId, guardrail)
                try {
                    val (configId, modelIndex) = resolveDispatchModelOverride(session)
                    val receipt = awaitSubagentReceipt(
                        submit = {
                            requireModeEnabled(session.parentChatId)
                            core.submitUserMessage(
                                promptFunctionType = PromptFunctionType.CHAT,
                                chatIdOverride = childChatId,
                                messageTextOverride = prompt,
                                chatModelConfigIdOverride = configId,
                                chatModelIndexOverride = modelIndex,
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
        return JSONObject().apply {
            put("subagent_id", childChatId)
            put("task", latestSession.taskLabel)
            if (spawnOptions[latestSession.childChatId]?.taskTruncated == true) put("task_truncated", true)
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
            return settleTurnOutcome(
                childChatId = childChatId,
                terminalState = receipt.terminalStateDeferred.await(),
                finalMessage = receipt.finalAssistantMessageDeferred.await(),
                startedAt = slot.startedAt,
                trip = trip,
                stepsExecuted = stepsExecuted,
                guardrail = guardrail,
                baselineInputTokens = slot.baselineInputTokens,
                baselineOutputTokens = slot.baselineOutputTokens,
                turnId = receipt.turnId,
                dispatchDecision = slot.dispatchDecision,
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
            baselineInputTokens = slot.baselineInputTokens,
            baselineOutputTokens = slot.baselineOutputTokens,
            dispatchDecision = slot.dispatchDecision,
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

    private suspend fun resolveChatTokenUsage(
        childChatId: String,
        fallbackMessage: ChatMessage?,
    ): Pair<Long, Long> {
        val (dbInput, dbOutput) = repository.getTotalUsageForChat(childChatId)
        val msgInput = fallbackMessage?.let {
            if (it.providerTotalInputTokens > 0L) it.providerTotalInputTokens else it.inputTokens.toLong().coerceAtLeast(0L)
        } ?: 0L
        val msgOutput = fallbackMessage?.let {
            if (it.providerOutputTokens > 0L) it.providerOutputTokens else it.outputTokens.toLong().coerceAtLeast(0L)
        } ?: 0L
        return maxOf(dbInput, msgInput) to maxOf(dbOutput, msgOutput)
    }

    private suspend fun settleTurnOutcome(
        childChatId: String,
        terminalState: InputProcessingState,
        finalMessage: ChatMessage?,
        startedAt: Long,
        trip: SubagentGuardrailTrip? = null,
        stepsExecuted: Int = 0,
        guardrail: SubagentTurnGuardrailState? = null,
        baselineInputTokens: Long = 0L,
        baselineOutputTokens: Long = 0L,
        turnId: Long = 0L,
        dispatchDecision: SubagentDispatchDecision? = null,
    ): SubagentTurnOutcome {
        val now = System.currentTimeMillis()
        val elapsed = (now - startedAt).coerceAtLeast(0L)
        val activeMs = guardrail?.activeElapsedMs() ?: 0L
        val approvalWaitMs = guardrail?.approvalWaitMs() ?: 0L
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
        val (sessionInputTokens, sessionOutputTokens) = resolveChatTokenUsage(childChatId, finalMessage)
        val deltaInput = if (guardrail == null) 0L else sessionInputTokens - baselineInputTokens
        val deltaOutput = if (guardrail == null) 0L else sessionOutputTokens - baselineOutputTokens
        val guardInput = guardrail?.inputTokens?.get() ?: 0L
        val guardOutput = guardrail?.outputTokens?.get() ?: 0L
        val turnInputTokens = if (deltaInput > 0L) deltaInput else guardInput
        val turnOutputTokens = if (deltaOutput > 0L) deltaOutput else guardOutput

        val turnRecord = JSONObject().apply {
            if (turnId > 0L) put("turn_id", turnId)
            put("status", status.wire)
            put("duration_ms", elapsed)
            put("turn_duration_ms", elapsed)
            put("active_ms", activeMs)
            put("approval_wait_ms", approvalWaitMs)
            put("consumed_steps", stepsExecuted)
            put("turn_usage", JSONObject().apply {
                put("input_tokens", turnInputTokens)
                put("output_tokens", turnOutputTokens)
            })
            put("session_usage", JSONObject().apply {
                put("input_tokens", sessionInputTokens)
                put("output_tokens", sessionOutputTokens)
            })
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
            if (isTruncated) put("truncated", true)
            if (isTruncated && visibleOutput.isNotBlank()) put("partial_output", visibleOutput.take(MAX_RETURN_OUTPUT_CHARS))
            errorText?.let { put("error", it) }
            put("settled_at", now)
        }
        val history = recentTurnHistory.computeIfAbsent(childChatId) { ArrayDeque() }
        synchronized(history) {
            // 只为最近一次后台结算保留可领取的部分正文，旧回合只保留统计与摘要。
            history.lastOrNull()?.remove("partial_output")
            history.addLast(turnRecord)
            while (history.size > 8) history.removeFirst()
        }

        val record = repository.getSubagent(childChatId)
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
                    trip?.let {
                        put("stop_reason", it.stopReason)
                        put("missing_capability", JSONArray(it.missingCapability))
                    }
                    put("input_tokens", sessionInputTokens)
                    put("output_tokens", sessionOutputTokens)
                    put("turn_input_tokens", turnInputTokens)
                    put("turn_output_tokens", turnOutputTokens)
                    if (summary.isNotBlank()) put("summary", summary)
                    errorText?.let { put("error", it) }
                },
                reportMarkdown = visibleOutput.ifBlank { errorText },
            )
            KiyoriLogger.i(
                TAG,
                "[root=${record.rootChatId.take(8)} child=${childChatId.take(8)}] settled status=${status.wire} durationMs=$elapsed activeMs=$activeMs turnTokens=${turnInputTokens + turnOutputTokens} sessionTokens=${sessionInputTokens + sessionOutputTokens}",
            )
        }

        return SubagentTurnOutcome(
            childChatId = childChatId,
            status = status,
            summary = summary,
            output = visibleOutput,
            error = errorText,
            durationMs = elapsed,
            inputTokens = sessionInputTokens,
            outputTokens = sessionOutputTokens,
            turnInputTokens = turnInputTokens,
            turnOutputTokens = turnOutputTokens,
            activeMs = activeMs,
            approvalWaitMs = approvalWaitMs,
            turnId = turnId,
            stopReason = trip?.stopReason,
            missingCapability = trip?.missingCapability.orEmpty(),
            stepsExecuted = stepsExecuted,
            dispatchDecision = dispatchDecision,
            truncated = isTruncated,
            summaryTruncated = summaryTruncated,
            summaryTotalChars = summaryTotalChars,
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
            val existing = repository.getSubagent(subagentId)
                ?: throw IllegalArgumentException("Subagent not found: $subagentId")
            if (existing.rootChatId != callerRoot) {
                throw IllegalArgumentException("Subagent $subagentId does not belong to this conversation.")
            }
            if (clampedTimeoutMs > 0L) {
                awaitSubagentsSettled(callerChatId, listOf(subagentId), clampedTimeoutMs)
            }
            val latest = repository.getSubagent(subagentId) ?: existing
            return buildStatusSnapshotJson(latest, includeLatestOutput = true, verbose = verbose ?: true)
        }

        val children = repository.getDirectChildren(callerChatId)
        if (clampedTimeoutMs > 0L) {
            awaitSubagentsSettled(callerChatId, children.map { it.childChatId }, clampedTimeoutMs)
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
        val array = JSONArray()
        for (item in filtered) {
            array.put(buildStatusSnapshotJson(item, includeLatestOutput = false, verbose = isVerbose))
        }
        return JSONObject().apply {
            put("parent_chat_id", callerChatId)
            put("count", filtered.size)
            put("total_count", refreshed.size)
            if (!normalizedFilter.isNullOrBlank() && normalizedFilter != "all") {
                put("status_filter", normalizedFilter)
            }
            put("running_count", refreshed.count { it.runStatus.isActive })
            put("queued_count", refreshed.count { getLivePhase(it.childChatId) == SubagentLivePhase.QUEUED })
            put("subagents", array)
        }
    }

    private suspend fun awaitSubagentsSettled(
        callerChatId: String,
        childIds: List<String>,
        timeoutMs: Long,
    ) {
        if (childIds.isEmpty() || timeoutMs <= 0L) return
        val core = mainCore()
        withNestedWaitPermitYield(callerChatId) {
            withTimeoutOrNull(timeoutMs) {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    // 注册事务失败也会结束 Job，此时没有可消费的回合结果。
                    childIds.mapNotNull { runningSlots[it]?.job }.joinAll()
                    val stillActive = childIds.any { id ->
                        inspectBusyReason(id, core) != null ||
                            repository.getSubagent(id)?.runStatus?.isActive == true
                    }
                    if (!stillActive) break
                    delay(100L)
                }
            }
        }
    }

    suspend fun interruptSubagent(
        callerChatId: String?,
        subagentId: String,
    ): JSONObject {
        val core = mainCore()
        // 查询权限和谱系可能挂起。开始查询前冻结目标，绝不取消查询期间新受理的回合。
        val slot = runningSlots[subagentId]
        val external = if (slot == null) core.getActiveTurnReceipt(subagentId) else null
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
                    core.cancelMessage(subagentId, external.turnId)
                    true
                }
                else -> false
            }
        }
        if (interrupted) {
            withTimeoutOrNull(INTERRUPT_SETTLE_TIMEOUT_MS) {
                if (slot != null) slot.job.join()
                if (external != null) {
                    external.terminalStateDeferred.await()
                    while (externalTurns[subagentId]?.receipt === external) delay(25L)
                }
            }
        }
        val latest = repository.getSubagent(subagentId) ?: record
        if (interrupted) {
            appendOrchestrationAudit(
                chatId = latest.parentChatId,
                eventType = "SUBAGENT_INTERRUPTED",
                actor = if (callerChatId == null) "USER" else "ASSISTANT",
                summary = "已中止子智能体「${latest.taskLabel}」",
                sourceChatId = subagentId,
                terminalState = "CANCELLED",
                payloadJson = JSONObject().apply {
                    put("subagent_id", subagentId)
                    put("task", latest.taskLabel)
                    put("status", latest.status)
                },
            )
        }
        return JSONObject().apply {
            put("subagent_id", subagentId)
            put("interrupted", interrupted)
            put("status", latest.status)
            val phase = getLivePhase(subagentId)
            if (phase.isBusy) put("live_phase", phase.wire)
        }
    }

    suspend fun cancelSubtree(ancestorChatId: String) {
        val descendants = runCatching { repository.getDescendantChatIds(ancestorChatId) }
            .getOrDefault(emptyList())
        val jobs = descendants.mapNotNull { runningSlots[it]?.job }
        descendants.asReversed().forEach { childId ->
            runCatching { interruptSubagent(callerChatId = null, subagentId = childId) }
        }
        withTimeoutOrNull(3_000L) { jobs.joinAll() }
        val deadline = System.currentTimeMillis() + 3_000L
        val core = mainCore()
        while (System.currentTimeMillis() < deadline && descendants.any { core.getActiveTurnId(it) > 0L }) {
            delay(50L)
        }
        for (id in descendants + ancestorChatId) {
            spawnOptions.remove(id)
            recentTurnHistory.remove(id)
        }
    }

    suspend fun cancelAllForRoot(rootChatId: String) {
        val all = runCatching { repository.getByRootChatId(rootChatId) }.getOrDefault(emptyList())
        all.filter { it.runStatus.isActive || runningSlots.containsKey(it.childChatId) }
            .forEach { rec ->
                runCatching { interruptSubagent(callerChatId = null, subagentId = rec.childChatId) }
            }
    }

    suspend fun reconcileStaleOnStartup() {
        runCatching {
            val cleaned = repository.reconcileStaleRunningStates()
            if (cleaned > 0) {
                KiyoriLogger.i(TAG, "Reconciled $cleaned stale running subagent session(s) on startup")
            }
        }.onFailure { error ->
            KiyoriLogger.w(TAG, "Failed to reconcile stale subagent sessions", error)
        }
    }

    /**
     * 仅在当前对话存在直属子智能体时构建极简动态花名册，附着于当前用户轮尾部，绝不写入首条系统提示词。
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
        val sb = StringBuilder()
        if (useEnglish) {
            sb.appendLine("Active or existing direct subagents for this conversation:")
        } else {
            sb.appendLine("当前对话已派发的直属子智能体状态：")
        }
        children.takeLast(12).forEach { child ->
            val alias = child.agentName?.let { " ($it)" }.orEmpty()
            val livePhase = getLivePhase(child.childChatId)
            val displayStatus = if (child.runStatus == SubagentRunStatus.RUNNING && livePhase == SubagentLivePhase.QUEUED) {
                "queued"
            } else {
                child.status
            }
            val pending = child.pendingApprovalTool?.let { " [awaiting_approval: $it]" }.orEmpty()
            sb.appendLine(
                "- id=${child.childChatId}$alias | task=${child.taskLabel} | mode=${child.mode} | status=$displayStatus$pending"
            )
        }
        return sb.toString().trimEnd()
    }

    private suspend fun buildStatusSnapshotJson(
        entity: SubagentSessionEntity,
        includeLatestOutput: Boolean,
        verbose: Boolean = true,
    ): JSONObject {
        val now = System.currentTimeMillis()
        val liveDelta = if (entity.runStatus.isActive && entity.activeTurnStartedAt != null) {
            (now - entity.activeTurnStartedAt).coerceAtLeast(0L)
        } else 0L
        val (inputTokens, outputTokens) = resolveChatTokenUsage(entity.childChatId, null)
        val livePhase = getLivePhase(entity.childChatId)
        val activeGuard = if (entity.runStatus.isActive) guardFor(entity.childChatId) else null

        return JSONObject().apply {
            put("subagent_id", entity.childChatId)
            entity.agentName?.let { put("name", it) }
            put("task", entity.taskLabel)
            if (spawnOptions[entity.childChatId]?.taskTruncated == true) put("task_truncated", true)
            put("mode", entity.mode)
            put("spawn_type", entity.spawnType)
            put("permission_profile", entity.effectivePermissionProfile.wire)
            put("approval_mode", entity.effectiveApprovalMode.wire)
            put("status", entity.status)
            if (livePhase != SubagentLivePhase.IDLE) {
                put("live_phase", livePhase.wire)
            }
            if (entity.runStatus.isActive) {
                put("live_steps", activeGuard?.stepsExecuted?.get() ?: 0)
                put("live_active_ms", activeGuard?.activeElapsedMs() ?: 0L)
            }
            put("duration_ms", entity.settledDurationMs + liveDelta)
            entity.assignedModelLabel?.let { put("model", it) }
            entity.pendingApprovalTool?.let { put("pending_approval", it) }
            if (verbose && !entity.runStatus.isActive) {
                entity.lastTurnSummary?.let { put("summary", it) }
            }
            entity.lastError?.let { put("error", it) }
            if (entity.runStatus.isTerminal && entity.runStatus != SubagentRunStatus.COMPLETED) {
                put("resumable", true)
            }
            if (entity.runStatus.isActive && inputTokens == 0L && outputTokens == 0L) {
                put("usage", JSONObject.NULL)
            } else {
                put(
                    "usage",
                    JSONObject().apply {
                        put("input_tokens", inputTokens)
                        put("output_tokens", outputTokens)
                    },
                )
            }
            if (verbose) {
                put(
                    "session_usage",
                    JSONObject().apply {
                        put("input_tokens", inputTokens)
                        put("output_tokens", outputTokens)
                    },
                )
            }
            val turnsSnapshot = recentTurnHistory[entity.childChatId]?.let { deque ->
                synchronized(deque) {
                    if (verbose && includeLatestOutput) deque.map { JSONObject(it.toString()) }
                    else listOfNotNull(deque.lastOrNull()?.let { JSONObject(it.toString()) })
                }
            }.orEmpty()
            // 续聊期间仅在历史数组中展示已结束的回合，避免把旧失败原因标在新回合上。
            turnsSnapshot.lastOrNull()?.takeUnless { entity.runStatus.isActive }?.let { lastTurn ->
                if (lastTurn.has("turn_id")) put("turn_id", lastTurn.getLong("turn_id"))
                if (lastTurn.optBoolean("truncated")) put("truncated", true)
                if (verbose) {
                    if (lastTurn.optBoolean("summary_truncated")) {
                        put("summary_truncated", true)
                        put("summary_total_chars", lastTurn.getInt("summary_total_chars"))
                    }
                    if (includeLatestOutput && lastTurn.has("partial_output")) {
                        put("partial_output", lastTurn.getString("partial_output"))
                    }
                    put("turn_duration_ms", lastTurn.getLong("duration_ms"))
                    lastTurn.optJSONArray("missing_capability")?.let { put("missing_capability", JSONArray(it.toString())) }
                    lastTurn.optJSONObject("turn_usage")?.let { put("turn_usage", JSONObject(it.toString())) }
                    if (lastTurn.has("active_ms")) put("active_ms", lastTurn.optLong("active_ms"))
                    if (lastTurn.has("approval_wait_ms")) put("approval_wait_ms", lastTurn.optLong("approval_wait_ms"))
                }
                if (lastTurn.has("consumed_steps")) put("consumed_steps", lastTurn.optInt("consumed_steps"))
                lastTurn.optString("stop_reason").takeIf { it.isNotBlank() }?.let { put("stop_reason", it) }
            }
            if (verbose && includeLatestOutput && turnsSnapshot.isNotEmpty()) {
                val turnsArr = JSONArray()
                turnsSnapshot.forEach {
                    it.remove("partial_output")
                    turnsArr.put(it)
                }
                put("recent_turns", turnsArr)
            }
            if (verbose && includeLatestOutput && entity.runStatus == SubagentRunStatus.COMPLETED && !entity.lastTurnSummary.isNullOrBlank()) {
                val latestAi = runCatching {
                    chatHistoryManager.loadChatMessages(entity.childChatId)
                        .lastOrNull { it.sender == "ai" }
                        ?.content
                }.getOrNull()
                if (!latestAi.isNullOrBlank()) {
                    put("output", extractVisibleSubagentAnswer(latestAi).take(MAX_RETURN_OUTPUT_CHARS))
                }
            }
        }
    }

    private fun buildOutcomeJson(
        session: SubagentSessionEntity,
        outcome: SubagentTurnOutcome,
    ): JSONObject = JSONObject().apply {
        put("subagent_id", session.childChatId)
        if (outcome.turnId > 0L) put("turn_id", outcome.turnId)
        session.agentName?.let { put("name", it) }
        put("task", session.taskLabel)
        if (spawnOptions[session.childChatId]?.taskTruncated == true) put("task_truncated", true)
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
        session.assignedModelLabel?.let { put("model", it) }
        put(
            "usage",
            JSONObject().apply {
                put("input_tokens", outcome.inputTokens)
                put("output_tokens", outcome.outputTokens)
            },
        )
        put(
            "turn_usage",
            JSONObject().apply {
                put("input_tokens", outcome.turnInputTokens)
                put("output_tokens", outcome.turnOutputTokens)
            },
        )
        put(
            "session_usage",
            JSONObject().apply {
                put("input_tokens", outcome.inputTokens)
                put("output_tokens", outcome.outputTokens)
            },
        )
        if (outcome.summary.isNotBlank()) put("summary", outcome.summary)
        if (outcome.summaryTruncated) {
            put("summary_truncated", true)
            put("summary_total_chars", outcome.summaryTotalChars)
        }
        if (outcome.output.isNotBlank()) {
            val cappedOutput = outcome.output.take(MAX_RETURN_OUTPUT_CHARS)
            put("output", cappedOutput)
            if (outcome.truncated) {
                put("truncated", true)
                put("partial_output", cappedOutput)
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
        put("total_tokens", outcome.inputTokens + outcome.outputTokens)
    }

    companion object {
        private const val TAG = "SubagentRuntime"
        private const val BACKGROUND_APPROVAL_TIMEOUT_MS = 300_000L // 5 分钟，给用户充足时间点开胶囊审批
        private const val BUSY_WAIT_TIMEOUT_MS = 120_000L
        private const val INTERRUPT_SETTLE_TIMEOUT_MS = 1_500L
        private const val MAX_RETURN_OUTPUT_CHARS = 18_000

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
