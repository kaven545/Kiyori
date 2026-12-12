package com.kiyori.platform.services.core

import android.content.Context
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.effectiveContextLength
import com.ai.assistance.operit.data.model.effectiveSummaryTokenThreshold
import com.kiyori.data.agent.AgentTask
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.TaskConflict
import com.kiyori.data.audit.ConversationAuditRedactor
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

internal typealias ReviewCall = suspend (String, AgentTaskController.TaskEnvironment, suspend () -> Unit) -> String

/** MAIN 控制器的单个审查槽。唯一持久状态在父尝试上，进程重建不会接管或重送子请求。 */
internal class TaskAdviceOwner(
    private val repository: AgentTaskRepository,
    private val scope: CoroutineScope,
    private val elapsed: () -> Long,
    private val reviewer: ReviewCall,
) {
    val active = MutableStateFlow<String?>(null)
    private val child = AtomicReference<Pair<AgentTask, Job>?>(null)

    fun cancel(task: AgentTask) {
        child.get()?.takeIf { it.first == task }?.second?.cancel()
    }

    suspend fun start(task: AgentTask, input: String, env: AgentTaskController.TaskEnvironment) {
        if (!env.current() || !env.check() || !active.compareAndSet(null, task.id)) throw TaskConflict()
        try {
            val claimed = repository.beginAdvice(task, input)
            val job = scope.launch(start = CoroutineStart.LAZY) { collect(claimed, input, env) }
            val slot = claimed to job
            child.set(slot)
            job.invokeOnCompletion {
                child.compareAndSet(slot, null)
                active.compareAndSet(task.id, null)
            }
            job.start()
        } catch (error: Exception) {
            active.compareAndSet(task.id, null)
            throw error
        }
    }

    private suspend fun collect(task: AgentTask, input: String, env: AgentTaskController.TaskEnvironment) {
        val start = elapsed()
        val owner = currentCoroutineContext()[Job]!!
        val changed = { owner.cancel(CancellationException("Task binding changed")) }
        var unregister: (() -> Unit)? = null
        var text: String? = null
        var scopeId: String? = null
        var reason = "FAILED"
        suspend fun checkBeforeSend() {
            currentCoroutineContext().ensureActive()
            if (!env.current() || !env.check()) throw TaskConflict()
            repository.checkAdvice(task)
            if (elapsed() - start !in 0 until TIMEOUT || !env.current()) throw TaskConflict()
            currentCoroutineContext().ensureActive()
        }
        try {
            unregister = env.onBackground?.invoke(changed)
            withTimeout(TIMEOUT) {
                coroutineScope {
                    val monitor = env.changes?.let { changes -> launch { changes.first { !it }; changed() } }
                    val parent = launch {
                        repository.detail(task.id, task.chatId, task.projectId).first { it != task }
                        changed()
                    }
                    try {
                        checkBeforeSend()
                        // 只信宿主回调。流中的 XML、计划或模型宣称的工具结果从不进入父任务。
                        val outcome = JSONObject(reviewer(input, env, ::checkBeforeSend))
                        checkBeforeSend()
                        check(outcome.getInt("executedToolCount") == 0 && outcome.getJSONArray("tools").length() == 0)
                        val id = outcome.getString("toolSessionScopeId")
                        check(id == "subtask_" + UUID.fromString(id.removePrefix("subtask_")))
                        scopeId = id
                        val result = outcome.getString("finalText").trim()
                        if (outcome.getString("reason") == "model_finished" && outcome.isNull("error") &&
                            result.isNotBlank() && result.length <= 1000 &&
                            ConversationAuditRedactor.redactText(result).replacementCount == 0
                        ) {
                            text = result
                            reason = "MODEL_FINISHED"
                        }
                    } finally {
                        monitor?.cancel()
                        parent.cancel()
                    }
                }
            }
            checkBeforeSend()
        } catch (_: TimeoutCancellationException) {
            reason = "TIMEOUT"
        } catch (_: CancellationException) {
            reason = "CANCELLED"
        } catch (_: TaskConflict) {
            reason = "CANCELLED"
        } catch (error: Exception) {
            reason = "FAILED"
            AgentTaskController.reportFailure("advice", error)
        } finally {
            unregister?.invoke()
            if (elapsed() - start !in 0 until TIMEOUT) reason = "TIMEOUT"
            if (reason == "MODEL_FINISHED" && (!owner.isActive || !env.current())) reason = "CANCELLED"
            withContext(NonCancellable) {
                try {
                    repository.endAdvice(task, reason, text.takeIf { reason == "MODEL_FINISHED" }, scopeId)
                } catch (_: TaskConflict) {
                    // 取消、原消息失效或人工操作先提交，旧结果无权写回。
                } catch (error: Exception) {
                    AgentTaskController.reportFailure("advice checkpoint", error)
                }
            }
        }
    }

    companion object {
        private const val TIMEOUT = 90_000L

        fun host(context: Context): ReviewCall = { input, env, gate ->
            val binding = checkNotNull(env.binding)
            val receipt = AtomicReference<String?>(null)
            val options = EnhancedAIService.SendMessageOptions(
                message = input, isSubTask = true, enableMemoryAutoUpdate = false,
                chatModelConfigIdOverride = binding.model.id, chatModelIndexOverride = binding.index,
                // 既有脚本协议只允许 1..64。宿主只读角色在工具准入之前拒绝所有调用。
                subtaskMaxToolCalls = 1,
                callbacks = object : EnhancedAIService.SendMessageCallbacks {
                    override fun onSubtaskCompleted(outcomeJson: String) {
                        check(receipt.compareAndSet(null, outcomeJson))
                    }
                },
            )
            options.reviewGate = { model, tokens ->
                check(model == binding.model && tokens > 0 &&
                    tokens < model.effectiveContextLength * 1024 * model.effectiveSummaryTokenThreshold)
                gate()
            }
            var length = 0L
            EnhancedAIService.getInstance(context).sendMessage(options).collect {
                length += it.length
                check(length <= 8192)
            }
            checkNotNull(receipt.get())
        }
    }
}
