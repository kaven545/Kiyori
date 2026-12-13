package com.kiyori.platform.services.core

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatTurnOptions
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.ComparisonWindow
import com.kiyori.data.agent.ComparisonPlan
import com.kiyori.data.agent.SourceVersion
import com.kiyori.data.agent.sha256Of
import com.kiyori.runtime.api.chat.llmprovider.ExecutionPersistenceCapability
import com.kiyori.runtime.api.chat.llmprovider.ModelCapabilityResolver
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskPhase
import com.kiyori.data.agent.TaskVerification
import com.kiyori.data.agent.TaskPolicy
import com.kiyori.data.agent.EvidenceStage
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.platform.lifecycle.KiyoriActivityLifecycle
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import com.kiyori.data.preferences.WaifuPreferences
import com.kiyori.platform.services.ChatServiceCore
import com.kiyori.runtime.chat.AgentTaskRun
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class UnsupportedTaskChat : IllegalStateException()
internal class TaskToolUnavailable : IllegalStateException()

/** 归属 MAIN ChatServiceCore。离开详情页只停止订阅，不取得取消权。 */
class AgentTaskController internal constructor(
    internal val repository: AgentTaskRepository,
    private val scope: CoroutineScope,
    private val submit: suspend (AgentTask, AgentTaskRun, String) -> ChatTurnSubmissionResult,
    private val cancel: (String, Long) -> Unit,
    private val environment: suspend (AgentTask) -> TaskEnvironment = { TaskEnvironment() },
    private val elapsed: () -> Long = android.os.SystemClock::elapsedRealtime,
    private val resolveComparison: (suspend (String) -> MessageCoordinationDelegate.TaskBinding)? = null,
    reviewer: ReviewCall = { _, _, _ -> throw UnsupportedTaskChat() },
) {
    internal suspend fun comparisonPlan(chat: String, sources: List<SourceVersion>): ComparisonPlan {
        val binding = resolveComparison?.invoke(chat) ?: throw UnsupportedTaskChat()
        val model = binding.model
        if (model.apiProtocol != com.ai.assistance.operit.data.model.ApiProtocol.OPENAI_RESPONSES ||
            model.hasCustomParameters || model.modelName.isBlank() || ',' in model.modelName || model.apiEndpoint.isBlank() ||
            model.maxConcurrentRequests != 0 || model.requestLimitPerMinute != 0 ||
            model.useMultipleApiKeys || model.customHeaders.trim() !in listOf("", "{}") ||
            ModelCapabilityResolver.resolve(model.apiProviderType, model.modelName, model.apiEndpoint)
                .executionPersistence != ExecutionPersistenceCapability.OPENAI_BACKGROUND_SEQUENCE_RESUME
        ) throw UnsupportedTaskChat()
        // 仅记录配置指纹。密钥、角色卡正文与请求头不进入计划。
        val identity = Json.encodeToString(model.copy(apiKey = "", apiKeyPool = emptyList())) +
            "\u0000" + binding.card.id + "\u0000" + binding.index
        return ComparisonPlan(1, sources, sha256Of(identity.toByteArray()), model.modelName)
    }

    private val advice = TaskAdviceOwner(repository, scope, elapsed, reviewer)
    internal val reviewing: kotlinx.coroutines.flow.StateFlow<String?> get() = advice.active
    internal fun cancelReview(task: AgentTask) = advice.cancel(task)

    internal suspend fun delegate(task: AgentTask, preview: String): Unit = inOwner {
        startup.await().getOrThrow()
        advice.start(task, preview, environment(task))
    }

    private class Active(val run: AgentTaskRun, val session: Session?) {
        @Volatile var receipt: ChatTurnSubmissionReceipt? = null
    }

    internal class TaskEnvironment(
        val binding: MessageCoordinationDelegate.TaskBinding? = null,
        val check: suspend () -> Boolean = { true },
        val current: () -> Boolean = { true },
        val changes: Flow<Boolean>? = null,
        val onBackground: ((() -> Unit) -> (() -> Unit))? = null,
        val permitsUnattendedRead: suspend () -> Boolean = { false },
    )

    private inner class Session(val task: AgentTask, val env: TaskEnvironment, val locate: Boolean) {
        val id = UUID.randomUUID().toString()
        private val started = elapsed()
        private val duration = (if (task.plan.comparison != null) TaskPolicy.COMPARISON_MINUTES
            else checkNotNull(task.plan.policy).minutes) * 60_000L
        private val stopped = AtomicReference<AgentTaskRun.Stop?>(null)
        private val jobs = mutableListOf<Job>()
        private var unregister: (() -> Unit)? = null

        fun current(): Boolean {
            // 休眠期间计时协程可能还没执行，准入不能等到下一次调度才过期。
            if (elapsed() - started !in 0 until duration) interrupt(AgentTaskRun.Stop.TIMEOUT)
            if (!env.current()) interrupt(AgentTaskRun.Stop.CHANGED)
            return stopped.get() == null && scheduled.get() === this
        }

        suspend fun valid() = current() && env.check() && (!locate || env.permitsUnattendedRead()) && current()

        fun requestStop() {
            stopped.compareAndSet(null, AgentTaskRun.Stop.USER)
        }

        fun interrupt(reason: AgentTaskRun.Stop) {
            if (!stopped.compareAndSet(null, reason)) return
            val active = live.value.values.firstOrNull { it.session === this } ?: return
            active.run.stop(reason)
            active.receipt?.let { cancel(task.chatId, it.turnId) }
        }

        fun monitor() {
            jobs += scope.launch {
                delay(duration)
                interrupt(AgentTaskRun.Stop.TIMEOUT)
            }
            unregister = env.onBackground?.invoke { interrupt(AgentTaskRun.Stop.CHANGED) }
            env.changes?.let { changes ->
                jobs += scope.launch {
                    try {
                        changes.first { !it }
                        interrupt(AgentTaskRun.Stop.CHANGED)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        reportFailure("binding", error)
                        interrupt(AgentTaskRun.Stop.CHANGED)
                    }
                }
            }
        }

        fun close() {
            stopped.compareAndSet(null, AgentTaskRun.Stop.CHANGED)
            unregister?.invoke()
            jobs.forEach { it.cancel() }
            if (scheduled.compareAndSet(this, null) && locate) locating.compareAndSet(id, null)
        }
    }

    private val scheduled = AtomicReference<Session?>(null)
    private val locating = MutableStateFlow<String?>(null)
    val locationSession: kotlinx.coroutines.flow.StateFlow<String?> get() = locating

    private val live = MutableStateFlow<Map<String, Active>>(emptyMap())

    private val startup = scope.async {
        try {
            repository.reconcileOrphans()
            Result.success(Unit)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            reportFailure("reconcile", failure)
            Result.failure(failure)
        }
    }

    fun observe(chatId: String) = observe(chatId, activeOnly = false)

    internal fun observe(chatId: String, activeOnly: Boolean) = flow {
        startup.await().getOrThrow()
        emitAll(repository.observe(chatId, activeOnly))
    }

    fun progress(task: AgentTask) = task.plan.attempts.lastOrNull()?.let { live.value[it.id]?.run?.progress }

    // 用户可能在 Room 领取期间关闭详情页。生命周期由聊天宿主持有，校验失败只返回给发起方，
    // 不能让普通父 Job 随子协程异常取消并波及其他对话。
    private suspend fun <T> inOwner(block: suspend () -> T): T = scope.async {
        try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }.await().getOrThrow()

    suspend fun start(task: AgentTask, note: String = "") = schedule(task, note, null)

    // 写入首先登记待核对记录，Room 会使详情页重新组合。授权后的 I/O 由现有宿主持有，
    // 避免提交登记时误取消自己的写入。任何失败都不能触发第二次写入。
    internal suspend fun saveReport(preview: com.kiyori.data.agent.ReportPreview, approve: com.kiyori.data.agent.FileApproval) =
        inOwner { repository.saveReport(preview, approve) }

    internal suspend fun startComparison(window: ComparisonWindow, note: String, locate: Boolean = false) {
        val task = window.task
        val plan = checkNotNull(task.plan.comparison)
        if (window.request == null || comparisonPlan(task.chatId, plan.sources) != plan) throw TaskConflict()
        window.recheck()
        schedule(task, note, window, locate)
    }

    private suspend fun schedule(task: AgentTask, note: String, window: ComparisonWindow?, locate: Boolean = false): Unit = inOwner {
        check((task.plan.comparison != null) == (window != null))
        startup.await().getOrThrow()
        require(note.length <= 500 && (!task.needsReconciliation || note.isNotBlank()))
        require(com.kiyori.data.audit.ConversationAuditRedactor.redactText(note).replacementCount == 0)
        if (locate && (window == null || task.plan.next?.stage == EvidenceStage.REPORT)) throw TaskConflict()
        val session = if (task.plan.autonomous || window != null) Session(task, environment(task), locate) else null
        if (window != null) {
            val plan = checkNotNull(task.plan.comparison)
            val binding = checkNotNull(session?.env?.binding)
            if (locate && !checkNotNull(session).env.permitsUnattendedRead()) throw TaskToolUnavailable()
            if (comparisonPlan(task.chatId, plan.sources) != plan ||
                !binding.matches(checkNotNull(resolveComparison).invoke(task.chatId))) throw TaskConflict()
        }
        if (session != null && !scheduled.compareAndSet(null, session)) throw TaskConflict()
        try {
            if (locate) locating.value = checkNotNull(session).id
            session?.monitor()
            val first = claim(task, session, window)
            scope.launch {
                try {
                    var current = first
                    var handoff = note
                    while (true) {
                        val ended = execute(current.first, current.second, handoff) ?: break
                        if (session == null || ended.phase != TaskPhase.REVIEW || !session.valid()) break
                        val accepted = if (window != null) {
                            if (!session.locate || ended.plan.next?.stage == EvidenceStage.REPORT) break
                            val checked = repository.continueWindow(ended, window, session.id)
                            if (checked.missingCurrent || !session.valid()) break
                            repository.acceptLocated(checked, session.id, session::current)
                        } else {
                            if (ended.plan.attempts.last().verification != TaskVerification.VERIFIED) break
                            repository.acceptVerified(ended, session::current)
                        }
                        if (accepted.phase != TaskPhase.READY || accepted.plan.exhausted || !session.valid()) break
                        // claim 在原 Room 写事务重读刚刚提交的修订、归属和前置证据。绝不重试旧尝试。
                        val next = window?.let { repository.continueWindow(accepted, it, session.id) }
                        current = claim(accepted, session, next)
                        handoff = ""
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: TaskConflict) {
                    // 用户验收、编辑、删除或撤权赢得竞争。保留已提交状态。
                } catch (failure: Exception) {
                    reportFailure("schedule", failure)
                } finally {
                    session?.close()
                }
            }
        } catch (failure: Exception) {
            session?.close()
            throw failure
        }
    }

    private suspend fun claim(task: AgentTask, session: Session?, window: ComparisonWindow? = null): Pair<AgentTask, Active> {
        val id = UUID.randomUUID().toString()
        val section = if (window == null) repository.projectSection(task) else ""
        if (task.plan.exhausted || session?.valid() == false) throw TaskConflict()
        val bounds = session?.let {
            AgentTaskRun.Bounds(
                task.plan.next?.calculation?.expression, it.env.binding?.model, it.env.binding?.card?.id,
                it.env.binding?.index, it::valid, it::current,
                isolatedInput = window?.request,
                beforePost = if (window == null) null else ({
                    window.recheck()
                    repository.beforeComparisonPost(task.id, id, it.id)
                }),
            )
        }
        val active = Active(AgentTaskRun(id, task.plan.runLimit, section, bounds) { receipt, timestamp ->
            check(receipt.chatId == task.chatId)
            repository.bind(task.id, id, receipt.submissionId, timestamp, receipt.turnId)
        }, session)
        live.update { it + (id to active) }
        try {
            return repository.claim(task, id, session?.id, window, session?.let { it::current }) to active
        } catch (error: Exception) {
            live.update { it - id }
            throw error
        }
    }

    private suspend fun execute(task: AgentTask, active: Active, note: String): AgentTask? {
        val run = active.run
        var ended: AgentTask? = null
        var outcome = "INTERRUPTED"
        var finalMessage: com.ai.assistance.operit.data.model.ChatMessage? = null
        try {
            run.verifyBoundary()
            when (val admission = submit(task, run, note)) {
                is ChatTurnSubmissionResult.Busy -> outcome = "BUSY"
                is ChatTurnSubmissionResult.Rejected -> outcome = "REJECTED"
                is ChatTurnSubmissionResult.Accepted -> {
                    val receipt = admission.receipt
                    check(receipt.chatId == task.chatId)
                    run.attach(receipt)
                    active.receipt = receipt
                    if (run.progress.value.stop != null) cancel(task.chatId, receipt.turnId)
                    val state = receipt.terminalStateDeferred.await()
                    outcome = when (state) {
                        InputProcessingState.Idle -> "CANCELLED"
                        InputProcessingState.Completed -> "COMPLETED"
                        else -> "FAILED"
                    }
                    if (state == InputProcessingState.Completed) {
                        finalMessage = receipt.finalAssistantMessageDeferred.await()
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: UnsupportedTaskChat) {
            outcome = "UNSUPPORTED"
        } catch (error: Exception) {
            reportFailure("submission", error)
        } finally {
            withContext(NonCancellable) {
                try {
                    ended = repository.finish(task.id, run.id, run.progress.value, finalMessage, outcome, run.ledgerReferences(), run.wireSha)
                } catch (_: TaskConflict) {
                    // 会话已删除或旧运行已封口。绝不重新插入任务。
                } catch (error: Exception) {
                    reportFailure("checkpoint", error)
                    // 若读取大消息等导致收尾事务回滚，退回仅封口的路径。已提交或删除时由运行 ID 拒绝。
                    try {
                        repository.finish(task.id, run.id, run.progress.value, null, "INTERRUPTED")
                    } catch (_: TaskConflict) {
                        // 已有终态。
                    } catch (failure: Exception) {
                        reportFailure("interrupt", failure)
                    }
                } finally {
                    live.update { it - run.id }
                }
            }
        }
        return ended
    }

    suspend fun stop(task: AgentTask, cancelTask: Boolean): Unit = inOwner {
        val active = task.plan.attempts.lastOrNull()?.let { live.value[it.id] }
        val session = scheduled.get()?.takeIf { it.id == task.plan.attempts.lastOrNull()?.sessionId }
        if (session?.locate == true && !task.running) {
            session.interrupt(AgentTaskRun.Stop.USER)
            if (!cancelTask) return@inOwner
        } else session?.requestStop()
        if (task.running) {
            if (active == null) throw TaskConflict()
            active.run.stop(AgentTaskRun.Stop.USER)
        }
        try {
            repository.stop(task, cancelTask)
            if (cancelTask) advice.cancel(task)
        } finally {
            if (task.running) active?.receipt?.let { cancel(task.chatId, it.turnId) }
        }
    }

    companion object {
        private const val TAG = "AgentTaskController"

        internal fun reportFailure(operation: String, error: Throwable) {
            // 异常消息可能包含目标、路径或供应商正文。只保留固定操作名和异常类型。
            KiyoriLogger.e(TAG, "Task $operation failed: ${error.javaClass.simpleName}")
        }

        internal fun forMainChat(context: Context, scope: CoroutineScope, core: ChatServiceCore) = AgentTaskController(
            AgentTaskRepository(AppDatabase.getDatabase(context)), scope,
            submit = { task, run, note ->
                val plan = task.plan
                if (WaifuPreferences.getInstance(context).enableWaifuModeFlow.first()) throw UnsupportedTaskChat()
                val chat = core.chatHistories.value.firstOrNull { it.id == task.chatId }
                if (core.currentChatId.value != task.chatId || chat == null || chat.characterGroupId != null ||
                    chat.workspace != plan.workspace || chat.workspaceEnv != plan.environment ||
                    chat.characterCardName != plan.role
                ) {
                    ChatTurnSubmissionResult.Rejected(task.chatId, "Task binding changed")
                } else {
                    core.submitUserMessage(
                        chatIdOverride = task.chatId,
                        roleCardIdOverride = run.bounds?.roleId,
                        chatModelConfigIdOverride = run.bounds?.model?.id,
                        chatModelIndexOverride = run.bounds?.index,
                        // 对话只写步骤名称。具体选段不经过模板、历史、插件和附件解析。
                        messageTextOverride = if (run.isolatedInput != null) checkNotNull(plan.next).text
                            else task.prompt(context, note),
                        attachmentsOverride = emptyList(),
                        turnOptions = ChatTurnOptions(taskRun = run),
                    ).await()
                }
            },
            cancel = { chatId, turnId -> core.getMessageProcessingDelegate().cancelMessage(chatId, turnId) },
            reviewer = TaskAdviceOwner.host(context),
            resolveComparison = {
                if (com.ai.assistance.operit.data.preferences.ApiPreferences.getInstance(context)
                        .disableStreamOutputFlow.first()) throw UnsupportedTaskChat()
                core.getMessageCoordinationDelegate().resolveTaskBinding(it)
            },
            environment = { task ->
                val delegate = core.getMessageCoordinationDelegate()
                val binding = delegate.resolveTaskBinding(task.chatId)
                val preferences = com.ai.assistance.operit.data.preferences.ApiPreferences.getInstance(context)
                val visible = preferences.toolPromptVisibilityFlow.first()
                val usesCalculator = task.plan.steps.any { it.acceptedRun == null && it.calculation != null }
                val sourceAccess = if (task.plan.comparison == null) null else
                    AIToolHandler.getInstance(context).getToolPermissionSystem()
                val readPermission = sourceAccess?.observeTaskPermission("read_file_binary")
                val permissions = if (usesCalculator) AIToolHandler.getInstance(context)
                    .observeTaskPermission("calculate") else kotlinx.coroutines.flow.flowOf(true)
                val roleTools = binding.card.toolAccessConfig.normalized()
                if (usesCalculator && (!preferences.enableToolsFlow.first() || !permissions.first() ||
                        !binding.model.enableToolCall || visible["calculate"] == false ||
                        (roleTools.enabled && "calculate" !in roleTools.allowedBuiltinTools) ||
                        binding.model.apiProtocol != com.ai.assistance.operit.data.model.ApiProtocol.OPENAI_RESPONSES)) {
                    throw TaskToolUnavailable()
                }
                fun selected() = core.currentChatId.value == task.chatId &&
                    KiyoriActivityLifecycle.isAppInForeground() &&
                    core.chatHistories.value.any {
                        it.id == task.chatId && it.characterGroupId == null && it.characterCardName == task.plan.role &&
                            it.workspace == task.plan.workspace && it.workspaceEnv == task.plan.environment
                    }
                TaskEnvironment(
                    binding = binding,
                    current = ::selected,
                    permitsUnattendedRead = { sourceAccess?.permitsAutomaticExecution("read_file_binary") == true },
                    check = {
                        binding.matches(delegate.resolveTaskBinding(task.chatId)) &&
                            (readPermission == null || readPermission.first() && !preferences.disableStreamOutputFlow.first()) &&
                            !WaifuPreferences.getInstance(context).enableWaifuModeFlow.first() &&
                            (!usesCalculator || preferences.enableToolsFlow.first() &&
                                preferences.toolPromptVisibilityFlow.first() == visible && permissions.first())
                    },
                    changes = merge(
                        core.currentChatId.map { it == task.chatId },
                        core.chatHistories.map { selected() },
                        readPermission ?: kotlinx.coroutines.flow.flowOf(true),
                        preferences.disableStreamOutputFlow.map { readPermission == null || !it },
                        WaifuPreferences.getInstance(context).enableWaifuModeFlow.map { !it },
                        permissions,
                        preferences.enableToolsFlow.map { !usesCalculator || it },
                        preferences.toolPromptVisibilityFlow.map { !usesCalculator || it == visible },
                        com.kiyori.data.preferences.ModelConfigManager(context).getModelConfigFlow(binding.model.id)
                            .map { it == binding.model },
                        com.kiyori.data.preferences.CharacterCardManager.getInstance(context)
                            .getCharacterCardFlow(binding.card.id).map { it == binding.card },
                    ).distinctUntilChanged(),
                    onBackground = { stop ->
                        KiyoriActivityLifecycle.registerActivityStoppedListener {
                            if (!KiyoriActivityLifecycle.isAppInForeground()) stop()
                        }
                    },
                )
            },
        )

        internal fun AgentTask.prompt(context: Context, note: String): String {
            val next = checkNotNull(plan.next)
            val outline = plan.steps.joinToString("\n") {
                val mark = when {
                    it.acceptedRun != null -> "✓"
                    it == next -> "→"
                    else -> "○"
                }
                val step = it
                val evidence = step.acceptedRun?.let { id ->
                    plan.attempts.single { it.id == id && it.stepId == step.id }
                }
                val reference = evidence?.let { run -> " [v${run.planVersion} · #${run.timestamp}]" }.orEmpty()
                "$mark ${step.text}$reference"
            }
            return context.getString(
                R.string.agent_task_prompt, plan.goal, plan.criteria, plan.planVersion, outline,
                plan.artifact.orEmpty(), plan.attempts.last().authorizedCalls(plan),
                note.trim(), plan.attempts.dropLast(1).lastOrNull()?.timestamp?.toString().orEmpty(),
            ) + if (plan.autonomous) {
                next.calculation?.let {
                    "\n" + context.getString(R.string.agent_auto_directive, "calculate(expression=${it.expression})")
                }.orEmpty()
            } else if (plan.steps.last() == next) "" else {
                "\n" + context.getString(R.string.agent_task_propose)
            }
        }
    }
}
