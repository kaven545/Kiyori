package com.kiyori.platform.services.core

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatTurnOptions
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.agent.TaskPhase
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

/** 归属 MAIN ChatServiceCore。离开详情页只停止订阅，不取得取消权。 */
class AgentTaskController internal constructor(
    internal val repository: AgentTaskRepository,
    private val scope: CoroutineScope,
    private val submit: suspend (AgentTask, AgentTaskRun, String) -> ChatTurnSubmissionResult,
    private val cancel: (String, Long) -> Unit,
) {
    private class Active(val run: AgentTaskRun) {
        @Volatile var receipt: ChatTurnSubmissionReceipt? = null
    }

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

    fun observe(chatId: String) = flow {
        startup.await().getOrThrow()
        emitAll(repository.observe(chatId))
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

    suspend fun start(task: AgentTask, note: String = ""): Unit = inOwner {
        startup.await().getOrThrow()
        require(note.length <= 500 && (!task.needsReconciliation || note.isNotBlank()))
        require(com.kiyori.data.audit.ConversationAuditRedactor.redactText(note).replacementCount == 0)
        val id = UUID.randomUUID().toString()
        val section = repository.projectSection(task)
        val active = Active(AgentTaskRun(id, task.plan.toolLimit, section) { receipt, timestamp ->
            check(receipt.chatId == task.chatId)
            repository.bind(task.id, id, receipt.submissionId, timestamp, receipt.turnId)
        })
        live.update { it + (id to active) }
        try {
            val claimed = repository.claim(task, id)
            scope.launch { execute(claimed, active, note) }
        } catch (error: Exception) {
            live.update { it - id }
            throw error
        }
    }

    private suspend fun execute(task: AgentTask, active: Active, note: String) {
        val run = active.run
        var outcome = "INTERRUPTED"
        var finalMessage: com.ai.assistance.operit.data.model.ChatMessage? = null
        try {
            when (val admission = submit(task, run, note)) {
                is ChatTurnSubmissionResult.Busy -> outcome = "BUSY"
                is ChatTurnSubmissionResult.Rejected -> outcome = "REJECTED"
                is ChatTurnSubmissionResult.Accepted -> {
                    val receipt = admission.receipt
                    check(receipt.chatId == task.chatId)
                    run.attach(receipt)
                    active.receipt = receipt
                    if (run.progress.value.stop == AgentTaskRun.Stop.USER) cancel(task.chatId, receipt.turnId)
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
                    repository.finish(task.id, run.id, run.progress.value, finalMessage, outcome, run.ledgerReferences())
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
    }

    suspend fun stop(task: AgentTask, cancelTask: Boolean): Unit = inOwner {
        val active = task.plan.attempts.lastOrNull()?.let { live.value[it.id] }
        if (task.running) {
            if (active == null) throw TaskConflict()
            active.run.stop(AgentTaskRun.Stop.USER)
        }
        try {
            repository.stop(task, cancelTask)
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
                        messageTextOverride = task.prompt(context, note),
                        attachmentsOverride = emptyList(),
                        turnOptions = ChatTurnOptions(taskRun = run),
                    ).await()
                }
            },
            cancel = { chatId, turnId -> core.getMessageProcessingDelegate().cancelMessage(chatId, turnId) },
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
                plan.artifact.orEmpty(), plan.toolLimit,
                note.trim(), plan.attempts.dropLast(1).lastOrNull()?.timestamp?.toString().orEmpty(),
            ) + if (plan.steps.last() == next) "" else {
                "\n" + context.getString(R.string.agent_task_propose)
            }
        }
    }
}
