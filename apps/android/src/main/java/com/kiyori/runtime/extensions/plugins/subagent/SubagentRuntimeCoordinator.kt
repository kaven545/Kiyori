package com.kiyori.runtime.extensions.plugins.subagent

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.PromptFunctionType
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentBusyReason
import com.kiyori.data.agent.SubagentLivePhase
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentModelRoute
import com.kiyori.data.agent.SubagentOnBusyPolicy
import com.kiyori.data.agent.SubagentRepository
import com.kiyori.data.agent.SubagentRunStatus
import com.kiyori.data.agent.SubagentSessionEntity
import com.kiyori.data.agent.SubagentSpawnType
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
    )

    private val runningSlots = ConcurrentHashMap<String, ExecutionSlot>()
    private val readOnlyFlagCache = ConcurrentHashMap<String, Boolean>()
    private val externalMonitorStarted = AtomicBoolean(false)
    private val externalTurns = ConcurrentHashMap<String, ChatTurnSubmissionReceipt>()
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

    suspend fun isReadOnlyRestricted(chatId: String?): Boolean {
        val cid = chatId?.takeIf { it.isNotBlank() } ?: return false
        readOnlyFlagCache[cid]?.let { return it }
        return refreshReadOnlyFlag(cid)
    }

    suspend fun refreshReadOnlyFlag(chatId: String): Boolean {
        val flag = repository.getSubagent(chatId)?.readOnlyTools == true
        readOnlyFlagCache[chatId] = flag
        return flag
    }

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
        val receipt = synchronized(ownershipLock) {
            if (runningSlots.containsKey(chatId) || externalTurns.containsKey(chatId)) return
            val active = core.getActiveTurnReceipt(chatId) ?: return
            externalTurns[chatId] = active
            active
        }
        coordinatorScope.launch {
            val startedAt = System.currentTimeMillis()
            try {
                if (repository.markTurnStarted(chatId, startedAt) != 1) {
                    // 普通对话也会发状态通知，同一回合只查一次谱系。
                    receipt.terminalStateDeferred.await()
                    return@launch
                }
                updateLivePhase(chatId, SubagentLivePhase.RUNNING)
                val terminal = receipt.terminalStateDeferred.await()
                val message = receipt.finalAssistantMessageDeferred.await()
                val status = when (terminal) {
                    is InputProcessingState.Completed -> SubagentRunStatus.COMPLETED
                    is InputProcessingState.Error -> SubagentRunStatus.FAILED
                    else -> SubagentRunStatus.CANCELLED
                }
                cancelApprovalsForChat(chatId)
                repository.markTurnFinished(
                    childChatId = chatId,
                    status = status,
                    startedAt = startedAt,
                    summary = buildConciseSummary(extractVisibleSubagentAnswer(message?.content.orEmpty())),
                    error = (terminal as? InputProcessingState.Error)?.message,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                KiyoriLogger.e(TAG, "Failed to track external subagent turn", error)
            } finally {
                synchronized(ownershipLock) {
                    if (externalTurns.remove(chatId, receipt)) updateLivePhase(chatId, SubagentLivePhase.IDLE)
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
        contextBrief: String? = null,
    ): JSONObject {
        val cleanTask = taskLabel.trim()
        val cleanPrompt = prompt.trim()
        require(cleanTask.isNotEmpty()) { "task is required" }
        require(cleanPrompt.isNotEmpty()) { "prompt is required" }
        requireModeEnabled(parentChatId)

        val parentRecord = repository.getSubagent(parentChatId)
        val parentDepth = parentRecord?.depth ?: 0
        val nextDepth = parentDepth + 1
        val maxDepth = apiPreferences.getSubagentMaxDepth()
        if (nextDepth > maxDepth) {
            throw IllegalStateException(
                "Maximum subagent delegation depth ($maxDepth) reached; handle this task directly."
            )
        }
        val rootChatId = parentRecord?.rootChatId ?: parentChatId
        val effectiveReadOnly = readOnlyTools || (parentRecord?.readOnlyTools == true)

        val (assignedConfigId, assignedModelIndex, assignedModelLabel) = resolveAssignedModel(requestedModelId)

        val forkSnapshot = if (spawnType == SubagentSpawnType.FORK) {
            val parentMessages = chatHistoryManager.loadChatMessages(parentChatId)
            SubagentForkProjector.projectSafeForkSnapshot(parentMessages)
        } else {
            ForkedHistorySnapshot(emptyList(), null)
        }

        val session = chatHistoryManager.createSubagentChat(
            parentChatId = parentChatId,
            rootChatId = rootChatId,
            depth = nextDepth,
            taskLabel = cleanTask,
            agentName = agentName,
            mode = mode,
            spawnType = spawnType,
            readOnlyTools = effectiveReadOnly,
            assignedModelConfigId = assignedConfigId ?: parentRecord?.assignedModelConfigId,
            assignedModelIndex = assignedModelIndex ?: parentRecord?.assignedModelIndex,
            assignedModelLabel = assignedModelLabel ?: parentRecord?.assignedModelLabel,
            forkMessages = forkSnapshot.messages,
            forkFromMessageTimestamp = forkSnapshot.forkFromMessageTimestamp,
        )
        readOnlyFlagCache[session.childChatId] = effectiveReadOnly

        val effectivePrompt = if (spawnType == SubagentSpawnType.FORK && !contextBrief.isNullOrBlank()) {
            "[Parent Context Brief]\n${contextBrief.trim()}\n\n[Task Instruction]\n$cleanPrompt"
        } else {
            cleanPrompt
        }

        return if (wait) {
            withNestedWaitPermitYield(parentChatId) {
                dispatchTurnForSubagent(session = session, prompt = effectivePrompt, wait = true)
            }
        } else {
            dispatchTurnForSubagent(session = session, prompt = effectivePrompt, wait = false)
        }
    }

    suspend fun messageSubagent(
        callerChatId: String,
        subagentId: String,
        prompt: String,
        wait: Boolean,
        onBusy: SubagentOnBusyPolicy = SubagentOnBusyPolicy.REJECT,
    ): JSONObject {
        val cleanPrompt = prompt.trim()
        require(cleanPrompt.isNotEmpty()) { "prompt is required" }
        suspend fun validatedSession(): SubagentSessionEntity {
            requireModeEnabled(callerChatId)
            val session = repository.getSubagent(subagentId)
                ?: throw IllegalArgumentException("Subagent not found: $subagentId")
            require(session.parentChatId == callerChatId) { "Subagent is not a direct child of this conversation." }
            check(session.subagentMode == SubagentMode.CONTINUABLE) {
                "Subagent $subagentId is one_shot and cannot receive follow-up messages."
            }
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
        return if (wait) {
            withNestedWaitPermitYield(callerChatId) {
                dispatchTurnForSubagent(session, cleanPrompt, wait = true)
            }
        } else {
            dispatchTurnForSubagent(session, cleanPrompt, wait = false)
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

    private suspend fun dispatchTurnForSubagent(
        session: SubagentSessionEntity,
        prompt: String,
        wait: Boolean,
    ): JSONObject {
        val childChatId = session.childChatId
        val core = mainCore()
        val slot = ExecutionSlot()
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
            } catch (error: Throwable) {
                failure = error
                if (error !is CancellationException) KiyoriLogger.e(TAG, "Subagent execution failed", error)
                if (error !is Exception) throw error
            } finally {
                withContext(NonCancellable) {
                    try {
                        if (slot.registered.isCompleted) {
                            outcome = finishDispatch(core, childChatId, slot, failure)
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
            if (wait) return buildOutcomeJson(session, slot.completion.await())
        } catch (cancelled: CancellationException) {
            job.cancel(cancelled)
            throw cancelled
        }
        val phase = getLivePhase(childChatId)
        if (phase == SubagentLivePhase.IDLE) return buildOutcomeJson(session, slot.completion.await())
        return JSONObject().apply {
            put("subagent_id", childChatId)
            put("task", session.taskLabel)
            session.agentName?.let { put("name", it) }
            put("mode", session.mode)
            put("spawn_type", session.spawnType)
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
    ): SubagentTurnOutcome {
        cancelApprovalsForChat(childChatId)
        val receipt = slot.receipt
        if (receipt != null) {
            if (!receipt.terminalStateDeferred.isCompleted) {
                core.cancelMessage(childChatId, receipt.turnId)
            }
            return settleTurnOutcome(
                childChatId, receipt.terminalStateDeferred.await(),
                receipt.finalAssistantMessageDeferred.await(), slot.startedAt,
            )
        }
        val cancelled = failure is CancellationException
        val status = if (cancelled) SubagentRunStatus.CANCELLED else SubagentRunStatus.FAILED
        val error = if (cancelled) "Interrupted" else failure?.message?.take(300) ?: "Subagent submission failed"
        repository.markTurnFinished(childChatId, status, slot.startedAt, error = error)
        val (input, output) = repository.getTotalUsageForChat(childChatId)
        return SubagentTurnOutcome(
            childChatId, status, summary = error, output = "", error = error,
            durationMs = (System.currentTimeMillis() - slot.startedAt).coerceAtLeast(0L),
            inputTokens = input, outputTokens = output,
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
    ): SubagentTurnOutcome {
        val now = System.currentTimeMillis()
        val elapsed = (now - startedAt).coerceAtLeast(0L)
        val rawOutput = finalMessage?.content.orEmpty()
        val visibleOutput = extractVisibleSubagentAnswer(rawOutput)
        val summary = buildConciseSummary(visibleOutput)
        val (status, errorText) = when (terminalState) {
            is InputProcessingState.Completed -> SubagentRunStatus.COMPLETED to null
            is InputProcessingState.Error -> SubagentRunStatus.FAILED to terminalState.message
            is InputProcessingState.Idle -> SubagentRunStatus.CANCELLED to "Stopped before completion"
            else -> SubagentRunStatus.FAILED to "Unexpected non-terminal receipt state"
        }

        val settled = repository.markTurnFinished(
            childChatId = childChatId,
            status = status,
            startedAt = startedAt,
            summary = summary,
            error = errorText,
            finishedAt = now,
        )
        check(settled) { "Subagent turn no longer owns this session." }
        val (inputTokens, outputTokens) = resolveChatTokenUsage(childChatId, finalMessage)

        return SubagentTurnOutcome(
            childChatId = childChatId,
            status = status,
            summary = summary,
            output = visibleOutput,
            error = errorText,
            durationMs = elapsed,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
        )
    }

    suspend fun checkSubagent(
        callerChatId: String,
        subagentId: String?,
        waitTimeoutSec: Int = 0,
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
            return buildStatusSnapshotJson(latest, includeLatestOutput = true)
        }

        val children = repository.getDirectChildren(callerChatId)
        if (clampedTimeoutMs > 0L) {
            awaitSubagentsSettled(callerChatId, children.map { it.childChatId }, clampedTimeoutMs)
        }
        val refreshed = repository.getDirectChildren(callerChatId)
        val array = JSONArray()
        for (item in refreshed) {
            array.put(buildStatusSnapshotJson(item, includeLatestOutput = false))
        }
        return JSONObject().apply {
            put("parent_chat_id", callerChatId)
            put("count", refreshed.size)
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
                    while (externalTurns[subagentId] === external) delay(25L)
                }
            }
        }
        val latest = repository.getSubagent(subagentId) ?: record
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
        }.filter { child ->
            child.runStatus.isActive || child.subagentMode == SubagentMode.CONTINUABLE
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
    ): JSONObject {
        val now = System.currentTimeMillis()
        val liveDelta = if (entity.runStatus.isActive && entity.activeTurnStartedAt != null) {
            (now - entity.activeTurnStartedAt).coerceAtLeast(0L)
        } else 0L
        val (inputTokens, outputTokens) = resolveChatTokenUsage(entity.childChatId, null)
        val livePhase = getLivePhase(entity.childChatId)

        return JSONObject().apply {
            put("subagent_id", entity.childChatId)
            entity.agentName?.let { put("name", it) }
            put("task", entity.taskLabel)
            put("mode", entity.mode)
            put("spawn_type", entity.spawnType)
            put("status", entity.status)
            if (livePhase != SubagentLivePhase.IDLE) {
                put("live_phase", livePhase.wire)
            }
            put("duration_ms", entity.settledDurationMs + liveDelta)
            entity.assignedModelLabel?.let { put("model", it) }
            entity.pendingApprovalTool?.let { put("pending_approval", it) }
            entity.lastTurnSummary?.let { put("summary", it) }
            entity.lastError?.let { put("error", it) }
            put(
                "usage",
                JSONObject().apply {
                    put("input_tokens", inputTokens)
                    put("output_tokens", outputTokens)
                },
            )
            if (includeLatestOutput && entity.runStatus == SubagentRunStatus.COMPLETED) {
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
        session.agentName?.let { put("name", it) }
        put("task", session.taskLabel)
        put("mode", session.mode)
        put("spawn_type", session.spawnType)
        put("status", outcome.status.wire)
        put("duration_ms", outcome.durationMs)
        session.assignedModelLabel?.let { put("model", it) }
        put(
            "usage",
            JSONObject().apply {
                put("input_tokens", outcome.inputTokens)
                put("output_tokens", outcome.outputTokens)
            },
        )
        if (outcome.summary.isNotBlank()) put("summary", outcome.summary)
        if (outcome.output.isNotBlank()) put("output", outcome.output.take(MAX_RETURN_OUTPUT_CHARS))
        outcome.error?.let { put("error", it) }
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
            return stripped.ifBlank { noThink.trim() }
        }

        internal fun buildConciseSummary(visibleOutput: String): String {
            val clean = visibleOutput.replace(Regex("\\s+"), " ").trim()
            return if (clean.length <= 280) clean else clean.take(277) + "..."
        }
    }
}
