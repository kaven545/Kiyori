package com.kiyori.runtime.extensions.plugins.subagent

import android.content.Context
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.PromptFunctionType
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentModelRoute
import com.kiyori.data.agent.SubagentRepository
import com.kiyori.data.agent.SubagentRunStatus
import com.kiyori.data.agent.SubagentSessionEntity
import com.kiyori.data.agent.SubagentSpawnType
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.data.repository.ChatHistoryManager
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.services.core.ChatTurnSubmissionReceipt
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import com.kiyori.platform.util.ChatUtils
import com.kiyori.runtime.api.chat.ChatRuntimeHolder
import com.kiyori.runtime.api.chat.ChatRuntimeSlot
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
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
                var acquiredBeforeCancel = false
                mutex.withLock {
                    val removed = waiters.removeAll { it.second === waiter }
                    if (!removed && waiter.isCompleted && !waiter.isCancelled) {
                        acquiredBeforeCancel = true
                    }
                }
                if (acquiredBeforeCancel) {
                    release()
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
 * - 统一管理并发限流、同步/异步执行生命周期、父子取消联动、只读限制缓存与后台审批挂起队列。
 */
class SubagentRuntimeCoordinator private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val database: AppDatabase get() = AppDatabase.getDatabase(appContext)
    val repository: SubagentRepository by lazy { SubagentRepository(database) }
    private val apiPreferences: ApiPreferences by lazy { ApiPreferences.getInstance(appContext) }
    private val modelConfigManager: ModelConfigManager by lazy { ModelConfigManager(appContext) }
    private val chatHistoryManager: ChatHistoryManager by lazy { ChatHistoryManager.getInstance(appContext) }

    private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
    private class ExecutionSlot(
        val childChatId: String,
        val parentChatId: String,
        val rootChatId: String,
        val completion: CompletableDeferred<SubagentTurnOutcome> = CompletableDeferred(),
    ) {
        val lock = Mutex()
        var job: Job? = null
        var permitState: PermitState = PermitState.NONE
        var nestedWaitCount: Int = 0

        @Volatile
        var receipt: ChatTurnSubmissionReceipt? = null

        @Volatile
        var startedAt: Long = 0L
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
    private val externalTurnStarts = ConcurrentHashMap<String, Long>()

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
        val mainCore = ChatRuntimeHolder.getInstance(appContext).getCore(ChatRuntimeSlot.MAIN)
        val hasActiveTurn = runningSlots.containsKey(cid) ||
            mainCore.getActiveTurnId(cid) > 0L ||
            mainCore.activeStreamingChatIds.value.contains(cid)
        return hasActiveTurn && mainCore.currentChatId.value != cid
    }

    /**
     * 监听用户直接在可续聊子对话中发起的普通回合（以及重新生成等核心入口），
     * 将状态、耗时与摘要投影回同一子智能体会话记录；Coordinator 自己派发的回合由
     * runningSlots 持有，不会被这里重复登记。
     */
    fun startExternalTurnMonitor() {
        if (!externalMonitorStarted.compareAndSet(false, true)) return
        val core = ChatRuntimeHolder.getInstance(appContext).getCore(ChatRuntimeSlot.MAIN)
        coordinatorScope.launch {
            core.inputProcessingStateByChatId.collect { states ->
                for ((chatId, state) in states) {
                    val terminal = state is InputProcessingState.Completed ||
                        state is InputProcessingState.Error ||
                        state is InputProcessingState.Idle
                    if (!terminal) {
                        if (runningSlots.containsKey(chatId) || externalTurnStarts.containsKey(chatId)) continue
                        val record = runCatching { repository.getSubagent(chatId) }.getOrNull() ?: continue
                        if (record.runStatus == SubagentRunStatus.AWAITING_APPROVAL) continue
                        val startedAt = System.currentTimeMillis()
                        val updated = runCatching { repository.markTurnStarted(chatId, startedAt) }.getOrDefault(0)
                        if (updated == 1) {
                            externalTurnStarts[chatId] = startedAt
                        }
                        continue
                    }
                    externalTurnStarts.remove(chatId) ?: continue
                    val status = when (state) {
                        is InputProcessingState.Completed -> SubagentRunStatus.COMPLETED
                        is InputProcessingState.Error -> SubagentRunStatus.FAILED
                        else -> SubagentRunStatus.CANCELLED
                    }
                    val errorText = (state as? InputProcessingState.Error)?.message
                    withContext(NonCancellable) {
                        cancelApprovalsForChat(chatId)
                        val latestAi = runCatching {
                            chatHistoryManager.loadChatMessages(chatId).lastOrNull { it.sender == "ai" }?.content
                        }.getOrNull().orEmpty()
                        val visible = extractVisibleSubagentAnswer(latestAi)
                        val record = runCatching { repository.getSubagent(chatId) }.getOrNull()
                        if (record != null && runningSlots[chatId] == null) {
                            runCatching {
                                repository.markTurnFinished(
                                    childChatId = chatId,
                                    status = status,
                                    summary = buildConciseSummary(visible),
                                    error = errorText ?: if (status == SubagentRunStatus.CANCELLED) "已中止" else null,
                                    finishedAt = System.currentTimeMillis(),
                                )
                            }
                        }
                    }
                }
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
        val marked = runCatching {
            repository.markAwaitingApproval(childChatId, "${tool.name}: $operationDescription")
        }.getOrDefault(0)
        if (marked == 0) {
            approvalEntries.remove(requestId)
            publishApprovals()
            return SubagentApprovalDecision.DENY
        }
        return try {
            withTimeoutOrNull(BACKGROUND_APPROVAL_TIMEOUT_MS) {
                deferred.await()
            } ?: SubagentApprovalDecision.DENY
        } catch (cancelled: CancellationException) {
            deferred.complete(SubagentApprovalDecision.DENY)
            throw cancelled
        } finally {
            withContext(NonCancellable) {
                approvalEntries.remove(requestId)
                publishApprovals()
                val hasRemainingApproval = approvalEntries.values.any { it.pending.childChatId == childChatId }
                if (!hasRemainingApproval) {
                    // 条件清理：只恢复仍处于 AWAITING_APPROVAL 的记录，不覆盖终态或新一轮。
                    runCatching { repository.clearAwaitingApproval(childChatId, resumeRunning = true) }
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
    ): JSONObject {
        val cleanTask = taskLabel.trim()
        val cleanPrompt = prompt.trim()
        require(cleanTask.isNotEmpty()) { "task is required" }
        require(cleanPrompt.isNotEmpty()) { "prompt is required" }
        if (!repository.isSubagentModeEnabled(parentChatId)) {
            throw IllegalStateException("Subagent mode is disabled for this conversation.")
        }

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

        return if (wait) {
            withNestedWaitPermitYield(parentChatId) {
                dispatchTurnForSubagent(session = session, prompt = cleanPrompt, wait = true)
            }
        } else {
            dispatchTurnForSubagent(session = session, prompt = cleanPrompt, wait = false)
        }
    }

    suspend fun messageSubagent(
        callerChatId: String,
        subagentId: String,
        prompt: String,
        wait: Boolean,
    ): JSONObject {
        val cleanPrompt = prompt.trim()
        require(cleanPrompt.isNotEmpty()) { "prompt is required" }
        if (!repository.isSubagentModeEnabled(callerChatId)) {
            throw IllegalStateException("Subagent mode is disabled for this conversation.")
        }
        val session = repository.getSubagent(subagentId)
            ?: throw IllegalArgumentException("Subagent not found: $subagentId")
        if (session.parentChatId != callerChatId) {
            throw IllegalArgumentException("Subagent $subagentId is not a direct child of this conversation.")
        }
        if (session.subagentMode != SubagentMode.CONTINUABLE) {
            throw IllegalStateException(
                "Subagent $subagentId is one_shot and cannot receive follow-up messages."
            )
        }
        val core = ChatRuntimeHolder.getInstance(appContext).getCore(ChatRuntimeSlot.MAIN)
        if (runningSlots.containsKey(subagentId) || core.getActiveTurnId(subagentId) > 0L) {
            throw IllegalStateException(
                "Subagent $subagentId is currently running; wait or interrupt it before sending another message."
            )
        }
        return if (wait) {
            withNestedWaitPermitYield(callerChatId) {
                dispatchTurnForSubagent(session = session, prompt = cleanPrompt, wait = true)
            }
        } else {
            dispatchTurnForSubagent(session = session, prompt = cleanPrompt, wait = false)
        }
    }

    private suspend fun dispatchTurnForSubagent(
        session: SubagentSessionEntity,
        prompt: String,
        wait: Boolean,
    ): JSONObject {
        val childChatId = session.childChatId
        refreshConcurrencyLimit()
        val core = ChatRuntimeHolder.getInstance(appContext).getCore(ChatRuntimeSlot.MAIN)
        if (runningSlots.containsKey(childChatId) || core.getActiveTurnId(childChatId) > 0L) {
            throw IllegalStateException("Subagent $childChatId is already running.")
        }

        val startedAt = System.currentTimeMillis()
        val slot = ExecutionSlot(
            childChatId = childChatId,
            parentChatId = session.parentChatId,
            rootChatId = session.rootChatId,
        )
        slot.startedAt = startedAt
        val launchJob = coordinatorScope.launch(start = CoroutineStart.LAZY) {
            var failureMessage: String? = null
            try {
                concurrencyGate.acquire { cachedMaxConcurrent }
                withContext(NonCancellable) {
                    slot.lock.withLock { slot.permitState = PermitState.HELD }
                }

                val (dispatchConfigId, dispatchModelIndex) = resolveDispatchModelOverride(session)
                var receipt: ChatTurnSubmissionReceipt? = null
                while (receipt == null) {
                    currentCoroutineContext().ensureActive()
                    val submitResult = core.submitUserMessage(
                        promptFunctionType = PromptFunctionType.CHAT,
                        chatIdOverride = childChatId,
                        messageTextOverride = prompt,
                        chatModelConfigIdOverride = dispatchConfigId,
                        chatModelIndexOverride = dispatchModelIndex,
                        allowBackgroundSummary = true,
                    ).await()
                    when (submitResult) {
                        is ChatTurnSubmissionResult.Accepted -> {
                            receipt = submitResult.receipt
                            slot.receipt = receipt
                        }
                        is ChatTurnSubmissionResult.Busy -> {
                            if (submitResult.activeTurnId > 0L) {
                                throw IllegalStateException(
                                    "Subagent chat is busy (activeTurnId=${submitResult.activeTurnId})"
                                )
                            }
                            // 总结压缩等全局短暂占用不是该会话的失败：可取消地等待并重试受理。
                            delay(BUSY_RETRY_DELAY_MS)
                        }
                        is ChatTurnSubmissionResult.Rejected -> {
                            throw IllegalStateException(
                                submitResult.reason.ifBlank { "Subagent turn rejected" }
                            )
                        }
                    }
                }

                val terminalState = receipt.terminalStateDeferred.await()
                val finalMessage = withTimeoutOrNull(2000L) {
                    receipt.finalAssistantMessageDeferred.await()
                }
                val outcome = settleTurnOutcome(
                    childChatId = childChatId,
                    terminalState = terminalState,
                    finalMessage = finalMessage,
                    startedAt = startedAt,
                )
                slot.completion.complete(outcome)
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    cancelApprovalsForChat(childChatId)
                    val activeTurnId = slot.receipt?.turnId
                        ?: core.getActiveTurnId(childChatId).takeIf { it > 0L }
                    runCatching {
                        if (activeTurnId != null) core.cancelMessage(childChatId, activeTurnId)
                        else if (core.getActiveTurnId(childChatId) > 0L) core.cancelMessage(childChatId)
                    }
                    runCatching {
                        repository.markTurnFinished(
                            childChatId = childChatId,
                            status = SubagentRunStatus.CANCELLED,
                            error = "已中断",
                            finishedAt = System.currentTimeMillis(),
                        )
                    }
                    slot.completion.complete(
                        SubagentTurnOutcome(
                            childChatId = childChatId,
                            status = SubagentRunStatus.CANCELLED,
                            summary = "Subagent interrupted.",
                            output = "",
                            error = "Interrupted",
                            durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
                        )
                    )
                }
                throw cancelled
            } catch (error: Exception) {
                KiyoriLogger.e(TAG, "Subagent execution failed: childChatId=$childChatId", error)
                failureMessage = error.message?.take(300) ?: error.javaClass.simpleName
                withContext(NonCancellable) {
                    runCatching {
                        repository.markTurnFinished(
                            childChatId = childChatId,
                            status = SubagentRunStatus.FAILED,
                            error = failureMessage,
                            finishedAt = System.currentTimeMillis(),
                        )
                    }
                    slot.completion.complete(
                        SubagentTurnOutcome(
                            childChatId = childChatId,
                            status = SubagentRunStatus.FAILED,
                            summary = failureMessage.orEmpty(),
                            output = "",
                            error = failureMessage,
                            durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
                        )
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    cancelApprovalsForChat(childChatId)
                    var releasePermit = false
                    slot.lock.withLock {
                        if (slot.permitState == PermitState.HELD) {
                            releasePermit = true
                        }
                        if (slot.permitState != PermitState.NONE) {
                            slot.permitState = PermitState.RELEASED
                        }
                    }
                    if (releasePermit) {
                        concurrencyGate.release()
                    }
                }
            }
        }
        slot.job = launchJob
        if (runningSlots.putIfAbsent(childChatId, slot) != null) {
            launchJob.cancel()
            throw IllegalStateException("Subagent $childChatId is already running.")
        }
        try {
            val updated = repository.markTurnStarted(childChatId, startedAt)
            if (updated != 1) {
                throw IllegalStateException("Subagent session no longer exists: $childChatId")
            }
        } catch (failure: Throwable) {
            runningSlots.remove(childChatId, slot)
            launchJob.cancel()
            throw failure
        }
        launchJob.invokeOnCompletion { runningSlots.remove(childChatId, slot) }
        launchJob.start()

        if (!wait) {
            return JSONObject().apply {
                put("subagent_id", childChatId)
                put("task", session.taskLabel)
                session.agentName?.let { put("name", it) }
                put("mode", session.mode)
                put("spawn_type", session.spawnType)
                put("status", SubagentRunStatus.RUNNING.wire)
                put("background", true)
                put("message", "Started subagent in background. Use check_subagent or interrupt_subagent with subagent_id.")
            }
        }

        // wait=true：若父回合被用户停止，必须级联取消正在同步等待的子智能体。
        val outcome = try {
            slot.completion.await()
        } catch (cancelled: CancellationException) {
            launchJob.cancel(cancelled)
            throw cancelled
        }

        return buildOutcomeJson(session, outcome)
    }

    /**
     * 同步等待后代时临时归还父回合的并发许可：等待中的父任务不执行模型/工具，
     * 不应占用并发槽位把嵌套派发锁死。同一父回合的并发子调用只占用一次“等待计数”，
     * 全部结束才重新取得父许可，避免兄弟子任务互相饿死。
     */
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
                PermitState.YIELDED -> {
                    slot.nestedWaitCount++
                    participated = true
                    false
                }
                else -> false
            }
        }
        if (!participated) return block()
        if (shouldRelease) concurrencyGate.release()
        try {
            return block()
        } finally {
            finishNestedWait(slot)
        }
    }

    private suspend fun finishNestedWait(slot: ExecutionSlot) {
        var shouldReacquire = false
        slot.lock.withLock {
            if (slot.nestedWaitCount > 0) slot.nestedWaitCount--
            if (slot.nestedWaitCount == 0 && slot.permitState == PermitState.YIELDED) {
                slot.permitState = PermitState.REACQUIRING
                shouldReacquire = true
            }
        }
        if (!shouldReacquire) return
        var acquired = false
        try {
            concurrencyGate.acquire { cachedMaxConcurrent }
            acquired = true
        } finally {
            var releaseImmediately = false
            slot.lock.withLock {
                if (acquired && slot.permitState == PermitState.REACQUIRING) {
                    slot.permitState = PermitState.HELD
                } else if (acquired) {
                    releaseImmediately = true
                }
            }
            if (releaseImmediately) concurrencyGate.release()
        }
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
        val chatEntity = runCatching { database.chatDao().getChatById(childChatId) }.getOrNull()
        val inputTokens = chatEntity?.let {
            if (it.providerTotalInputTokens > 0L) it.providerTotalInputTokens else it.inputTokens.toLong()
        } ?: 0L
        val outputTokens = chatEntity?.let {
            if (it.providerOutputTokens > 0L) it.providerOutputTokens else it.outputTokens.toLong()
        } ?: 0L

        val (status, errorText) = when (terminalState) {
            is InputProcessingState.Completed -> SubagentRunStatus.COMPLETED to null
            is InputProcessingState.Error -> SubagentRunStatus.FAILED to terminalState.message
            is InputProcessingState.Idle -> {
                if (visibleOutput.isNotBlank()) SubagentRunStatus.COMPLETED to null
                else SubagentRunStatus.CANCELLED to "Stopped before completion"
            }
            else -> SubagentRunStatus.COMPLETED to null
        }

        repository.markTurnFinished(
            childChatId = childChatId,
            status = status,
            summary = summary,
            error = errorText,
            finishedAt = now,
        )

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
            put("subagents", array)
        }
    }

    private suspend fun awaitSubagentsSettled(
        callerChatId: String,
        childIds: List<String>,
        timeoutMs: Long,
    ) {
        if (childIds.isEmpty() || timeoutMs <= 0L) return
        withNestedWaitPermitYield(callerChatId) {
            withTimeoutOrNull(timeoutMs) {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val activeSlots = childIds.mapNotNull { runningSlots[it]?.completion }
                    if (activeSlots.isNotEmpty()) {
                        activeSlots.forEach { it.await() }
                    }
                    val stillActive = childIds.any {
                        repository.getSubagent(it)?.runStatus?.isActive == true
                    }
                    if (!stillActive) break
                    delay(150L)
                }
            }
        }
    }

    suspend fun interruptSubagent(
        callerChatId: String?,
        subagentId: String,
    ): JSONObject {
        val record = repository.getSubagent(subagentId)
            ?: throw IllegalArgumentException("Subagent not found: $subagentId")
        if (!callerChatId.isNullOrBlank()) {
            val callerRoot = repository.resolveRootChatId(callerChatId)
            if (record.rootChatId != callerRoot) {
                throw IllegalArgumentException("Subagent $subagentId does not belong to this conversation.")
            }
        }
        cancelApprovalsForChat(subagentId)
        val core = ChatRuntimeHolder.getInstance(appContext).getCore(ChatRuntimeSlot.MAIN)
        val slot = runningSlots[subagentId]
        val activeCoreTurnId = core.getActiveTurnId(subagentId).takeIf { it > 0L }
        val wasRunning = slot?.job?.isActive == true || activeCoreTurnId != null || record.runStatus.isActive
        if (slot != null) {
            val turnId = slot.receipt?.turnId ?: activeCoreTurnId
            runCatching {
                if (turnId != null) core.cancelMessage(subagentId, turnId) else core.cancelMessage(subagentId)
            }
            slot.job?.cancel(CancellationException("Interrupted by user or parent agent"))
        } else if (activeCoreTurnId != null) {
            // 用户直接在子对话中续聊产生的回合由外部监控器结算为 CANCELLED。
            runCatching { core.cancelMessage(subagentId, activeCoreTurnId) }
        } else if (record.runStatus.isActive) {
            runCatching { core.cancelMessage(subagentId) }
            repository.markTurnFinished(subagentId, SubagentRunStatus.CANCELLED, error = "已中断")
        }
        return JSONObject().apply {
            put("subagent_id", subagentId)
            put("interrupted", wasRunning)
            put("status", SubagentRunStatus.CANCELLED.wire)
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
        val core = ChatRuntimeHolder.getInstance(appContext).getCore(ChatRuntimeSlot.MAIN)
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
            child.runStatus.isActive ||
                (child.subagentMode == SubagentMode.CONTINUABLE && child.runStatus != SubagentRunStatus.CANCELLED)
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
            val pending = child.pendingApprovalTool?.let { " [awaiting_approval: $it]" }.orEmpty()
            sb.appendLine(
                "- id=${child.childChatId}$alias | task=${child.taskLabel} | mode=${child.mode} | status=${child.status}$pending"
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
        val chat = runCatching { database.chatDao().getChatById(entity.childChatId) }.getOrNull()
        val inputTokens = chat?.let {
            if (it.providerTotalInputTokens > 0L) it.providerTotalInputTokens else it.inputTokens.toLong()
        } ?: 0L
        val outputTokens = chat?.let {
            if (it.providerOutputTokens > 0L) it.providerOutputTokens else it.outputTokens.toLong()
        } ?: 0L

        return JSONObject().apply {
            put("subagent_id", entity.childChatId)
            entity.agentName?.let { put("name", it) }
            put("task", entity.taskLabel)
            put("mode", entity.mode)
            put("spawn_type", entity.spawnType)
            put("status", entity.status)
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
        private const val BUSY_RETRY_DELAY_MS = 250L
        private const val MAX_RETURN_OUTPUT_CHARS = 18_000

        @Volatile
        private var INSTANCE: SubagentRuntimeCoordinator? = null

        fun getInstance(context: Context): SubagentRuntimeCoordinator {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SubagentRuntimeCoordinator(context.applicationContext).also { INSTANCE = it }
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
