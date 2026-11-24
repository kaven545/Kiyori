package com.kiyori.feature.toolbox.screens.autoglm

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.core.tools.AutomationExecutionResult
import com.kiyori.runtime.tools.agent.BackgroundAppTask
import com.kiyori.runtime.tools.agent.BackgroundAppTaskManager
import com.kiyori.runtime.tools.agent.PhoneAgentLaunchMode
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.parsePhoneAgentMaxSteps
import com.kiyori.runtime.tools.builtin.ToolGetter
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.common.displays.VirtualDisplayOverlay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 工具箱只呈现任务状态；脚本与工具箱共用宿主的模型校验、租约和执行循环。 */
class AutoGlmViewModel(
    private val context: Context,
    private val hostRunner: (suspend (AITool, (com.kiyori.runtime.tools.agent.StepResult) -> Unit) -> com.ai.assistance.operit.data.model.ToolResult)? = null,
    private val taskRunner: (suspend (String, Boolean, (AutoGlmUiState) -> Unit) -> Unit)? = null,
) : ViewModel() {
    private var executionJob: Job? = null
    private val executionGeneration = java.util.concurrent.atomic.AtomicLong()
    private val sessionAgentId = java.util.UUID.randomUUID().toString().take(8)
    private val _uiState = MutableStateFlow(AutoGlmUiState())
    val uiState = _uiState.asStateFlow()
    private val _recentApps = MutableStateFlow<List<BackgroundAppTask>>(emptyList())
    val recentApps = _recentApps.asStateFlow()
    private val _virtualWindowOpen = MutableStateFlow(false)
    val virtualWindowOpen = _virtualWindowOpen.asStateFlow()

    fun refreshRecentApps() {
        viewModelScope.launch {
            val apps = try {
                withContext(Dispatchers.IO) {
                    BackgroundAppTaskManager.listRecentBackgroundApps(context, limit = 6)
                }
            } catch (e: Exception) {
                AppLogger.w("PhoneAutomation", "Failed to load recent background apps: ${e.message}")
                emptyList()
            }
            _recentApps.value = apps
            _virtualWindowOpen.value = runCatching {
                VirtualDisplayOverlay.hasActiveInstance(sessionAgentId) || ShowerController.getDisplayId(sessionAgentId) != null
            }.getOrDefault(false)
        }
    }

    fun closeVirtualScreen() {
        viewModelScope.launch {
            runCatching { VirtualDisplayOverlay.hide(sessionAgentId, cancelAutomation = true) }
            runCatching { ShowerController.shutdown(sessionAgentId) }
            _virtualWindowOpen.value = false
        }
    }

    fun executeTask(
        task: String,
        useVirtualScreen: Boolean = false,
        targetApp: String = "",
        maxSteps: String = "20",
        launchMode: PhoneAgentLaunchMode = PhoneAgentLaunchMode.RESUME,
    ) {
        if (task.isBlank() || _uiState.value.isLoading || executionJob?.isCompleted == false) return
        val limit = try { parsePhoneAgentMaxSteps(maxSteps) } catch (invalid: IllegalArgumentException) {
            _uiState.value = AutoGlmUiState(log = "最大步数必须是有效正整数。", status = "参数无效", success = false)
            return
        }
        val generation = executionGeneration.incrementAndGet()
        val started = (System.nanoTime() / 1_000_000)
        _uiState.value = AutoGlmUiState(isLoading = true, log = "正在检查模型与执行器…", status = "准备中", startedAt = started, maxSteps = limit)
        executionJob = viewModelScope.launch {
            fun publish(next: AutoGlmUiState) {
                _uiState.update { current -> if (generation != executionGeneration.get() || current.isCancelling) current else next }
            }
            val lines = ArrayDeque<String>()
            fun log(line: String): String {
                lines.addLast(line.take(1_000))
                while (lines.size > 100) lines.removeFirst()
                return lines.joinToString("\n")
            }
            try {
                taskRunner?.let { it(task, useVirtualScreen, ::publish); return@launch }
                val effectiveLaunchMode = if (targetApp.isBlank() && launchMode == PhoneAgentLaunchMode.RESUME) {
                    PhoneAgentLaunchMode.CURRENT
                } else {
                    launchMode
                }
                val params = listOf(
                    ToolParameter("intent", task.trim()),
                    ToolParameter("max_steps", limit.toString()),
                    ToolParameter("agent_id", if (useVirtualScreen) sessionAgentId else "default"),
                    ToolParameter("launch_mode", effectiveLaunchMode.wireValue),
                ) + if (targetApp.isBlank()) emptyList() else listOf(ToolParameter("target_app", targetApp.trim()))
                val onStep: (com.kiyori.runtime.tools.agent.StepResult) -> Unit = { step ->
                    val next = _uiState.value.step + 1
                    val action = step.action?.actionName ?: if (step.finished) "核验" else "观察"
                    val title = step.title?.takeIf { it.isNotBlank() } ?: action
                    val status = when { step.refreshRequired -> "画面更新，重新观察"; step.success -> "$action：已返回结果"; else -> "$action：未成功" }
                    val elapsed = (System.nanoTime() / 1_000_000) - started
                    val history = (_uiState.value.steps + PhoneAutomationStep(next, action, status, step.message.orEmpty(), elapsed, step.refreshRequired, title)).takeLast(50)
                    publish(_uiState.value.copy(isLoading = true, step = next, status = title, steps = history, elapsedMs = elapsed,
                        log = log("第${next}步 $title（$status）\n${step.message.orEmpty()}")))
                }
                val tool = AITool("run_ui_subagent", params)
                val result = hostRunner?.invoke(tool, onStep) ?: ToolGetter.getUITools(context).runUiSubAgent(tool, onStep)
                ensureActive()
                val details = result.result as? AutomationExecutionResult
                val verified = result.success && details?.executionSuccess == true
                if (useVirtualScreen) {
                    _virtualWindowOpen.value = runCatching {
                        VirtualDisplayOverlay.hasActiveInstance(sessionAgentId) || ShowerController.getDisplayId(sessionAgentId) != null
                    }.getOrDefault(false)
                }
                publish(_uiState.value.copy(isLoading = false, elapsedMs = (System.nanoTime() / 1_000_000) - started, step = details?.executionSteps ?: _uiState.value.step,
                    status = if (verified) "已核验完成" else "未确认完成", success = verified,
                    log = log((if (verified) "已核验完成：" else "未确认完成：") +
                        (result.error?.takeIf { it.isNotBlank() } ?: details?.executionMessage ?: result.result.toString()))))
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                AppLogger.e("PhoneAutomation", "Task execution failed", failure)
                publish(_uiState.value.copy(isLoading = false, elapsedMs = (System.nanoTime() / 1_000_000) - started, status = "执行失败", success = false, log = log("执行失败：${failure.message}")))
            }
        }.also { job ->
            job.invokeOnCompletion { cause ->
                if (executionGeneration.compareAndSet(generation, generation + 1)) {
                    _uiState.update { current -> current.copy(isLoading = false, isCancelling = false,
                        elapsedMs = (System.nanoTime() / 1_000_000) - started,
                        status = if (cause is CancellationException) "已取消" else current.status,
                        success = if (cause is CancellationException) false else current.success,
                        log = if (cause is CancellationException) current.log + "\n任务已取消，已执行的操作不会撤销。" else current.log) }
                }
            }
        }
    }

    fun clearResult() { if (!_uiState.value.isLoading) _uiState.value = AutoGlmUiState() }

    fun cancelTask() {
        if (!_uiState.value.isLoading || _uiState.value.isCancelling) return
        _uiState.update { it.copy(isCancelling = true, status = "正在取消", log = it.log + "\n正在取消任务…") }
        executionJob?.cancel()
    }
}

data class AutoGlmUiState(
    val isLoading: Boolean = false,
    val isCancelling: Boolean = false,
    val log: String = "输入完整任务与完成条件后开始执行。",
    val status: String = "待执行",
    val step: Int = 0,
    val success: Boolean? = null,
    val startedAt: Long = 0,
    val elapsedMs: Long = 0,
    val maxSteps: Int = 20,
    val steps: List<PhoneAutomationStep> = emptyList(),
)

data class PhoneAutomationStep(
    val number: Int,
    val action: String,
    val status: String,
    val message: String,
    val elapsedMs: Long,
    val refreshRequired: Boolean,
    val title: String = "",
)
