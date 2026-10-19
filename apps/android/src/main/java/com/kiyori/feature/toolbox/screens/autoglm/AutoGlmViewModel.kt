package com.kiyori.feature.toolbox.screens.autoglm

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.runtime.config.FunctionalPrompts
import com.kiyori.runtime.tools.agent.ActionHandler
import com.kiyori.runtime.tools.agent.AgentConfig
import com.kiyori.runtime.tools.agent.PhoneAgent
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.agent.ShowerServerManager
import com.kiyori.runtime.tools.agent.StepResult
import com.kiyori.runtime.tools.agent.ToolImplementations
import com.kiyori.runtime.tools.builtin.ToolGetter
import com.kiyori.runtime.tools.builtin.standard.StandardUITools
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AutoGlmViewModel(
    private val context: Context,
    private val taskRunner: (suspend (String, Boolean, (AutoGlmUiState) -> Unit) -> Unit)? = null,
) : ViewModel() {

    private var executionJob: Job? = null
    private val executionGeneration = java.util.concurrent.atomic.AtomicLong()

    private val sessionAgentId: String = java.util.UUID.randomUUID().toString().take(8)

    private val _uiState = MutableStateFlow(AutoGlmUiState())
    val uiState: StateFlow<AutoGlmUiState> = _uiState.asStateFlow()

    fun executeTask(task: String, useVirtualScreen: Boolean = false) {
        if (task.isBlank() || _uiState.value.isLoading || executionJob?.isCompleted == false) return
        val generation = executionGeneration.incrementAndGet()
        _uiState.value = AutoGlmUiState(isLoading = true, log = "正在初始化自动化任务…")

        executionJob = viewModelScope.launch {
            fun publish(next: AutoGlmUiState) {
                _uiState.update { current -> if (generation != executionGeneration.get() || current.isCancelling) current else next }
            }
            val logBuilder = StringBuilder()
            appendWithTimestamp(logBuilder, "Initializing agent...")
            publish(AutoGlmUiState(isLoading = true, log = logBuilder.toString().trimEnd()))

            try {
                taskRunner?.let { runner -> runner(task, useVirtualScreen, ::publish); return@launch }
                val agentIdForRun = if (useVirtualScreen) sessionAgentId else "default"
                if (useVirtualScreen) {
                    appendWithTimestamp(logBuilder, "[VirtualScreen] Ensuring Shower virtual display...")
                    publish(AutoGlmUiState(isLoading = true, log = logBuilder.toString().trimEnd()))

                    val okServer = try {
                        ShowerServerManager.ensureServerStarted(context)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        AppLogger.e("AutoGlmViewModel", "Unable to start virtual display server", e)
                        false
                    }

                    if (!okServer) {
                        appendWithTimestamp(logBuilder, "[VirtualScreen] Failed to start Shower server.")
                        publish(AutoGlmUiState(
                            isLoading = false,
                            log = logBuilder.toString().trimEnd()
                        ))
                        return@launch
                    }

                    val metrics = context.resources.displayMetrics
                    val width = metrics.widthPixels
                    val height = metrics.heightPixels
                    val dpi = metrics.densityDpi

                    val okDisplay = try {
                        ShowerController.ensureDisplay(agentIdForRun, context, width, height, dpi)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        AppLogger.e("AutoGlmViewModel", "Unable to create virtual display", e)
                        false
                    }

                    val displayId = try {
                        ShowerController.getDisplayId(agentIdForRun)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        AppLogger.e("AutoGlmViewModel", "Unable to read virtual display identity", failure)
                        null
                    }

                    if (!okDisplay || displayId == null) {
                        appendWithTimestamp(logBuilder, "[VirtualScreen] Failed to create virtual display for agentId=$agentIdForRun.")
                        publish(AutoGlmUiState(
                            isLoading = false,
                            log = logBuilder.toString().trimEnd()
                        ))
                        return@launch
                    }

                    appendWithTimestamp(logBuilder, "[VirtualScreen] Virtual display ready. displayId=$displayId")
                    publish(AutoGlmUiState(isLoading = true, log = logBuilder.toString().trimEnd()))
                }

                val uiService = EnhancedAIService.getAIServiceForFunction(context, com.ai.assistance.operit.data.model.FunctionType.UI_CONTROLLER)
                val systemPrompt = buildUiAutomationSystemPrompt()

                val agentConfig = AgentConfig(maxSteps = 25)
                // Get the real UI tools implementation based on the user's preferred permission level.
                val uiTools = ToolGetter.getUITools(context)
                val actionHandler = ActionHandler(
                    context = context,
                    screenWidth = context.resources.displayMetrics.widthPixels,
                    screenHeight = context.resources.displayMetrics.heightPixels,
                    // Use the real UI tools implementation to ensure Tap/Swipe/PressKey/Screenshot actions are executed.
                    toolImplementations = uiTools
                )

                val agent = PhoneAgent(
                    context = context,
                    config = agentConfig,
                    uiService = uiService, // Directly pass the specialized AIService
                    actionHandler = actionHandler,
                    agentId = agentIdForRun,
                    cleanupOnFinish = false
                )

                // Header section，尽量贴近官方 CLI
                appendWithTimestamp(logBuilder, "==================================================")
                appendWithTimestamp(logBuilder, "Task: $task")
                appendWithTimestamp(logBuilder, "Max Steps: ${agentConfig.maxSteps}")
                appendWithTimestamp(logBuilder, "Use Virtual Screen: $useVirtualScreen")
                appendWithTimestamp(logBuilder, "==================================================")
                appendWithTimestamp(logBuilder, "")

                // 先把头部显示出来
                publish(AutoGlmUiState(isLoading = true, log = logBuilder.toString()))

                var stepIndex = 1
                val pausedState = kotlinx.coroutines.flow.MutableStateFlow(false)

                withContext(Dispatchers.IO) {
                    val finalMessage = agent.run(
                        task = task,
                        systemPrompt = systemPrompt,
                        onStep = { stepResult: StepResult ->
                            appendStepLog(logBuilder, stepIndex, stepResult)
                            stepIndex++

                            publish(AutoGlmUiState(
                                isLoading = true,
                                log = logBuilder.toString().trimEnd()
                            ))
                        },
                        isPausedFlow = pausedState
                    )

                    ensureActive()
                    // 追加最终结果，使用 🎉 / ✅ 样式
                    val finalTime = currentTimeString()
                    fun appendFinal(line: String) {
                        logBuilder.append("[")
                        logBuilder.append(finalTime)
                        logBuilder.append("] ")
                        logBuilder.appendLine(line)
                    }

                    appendFinal("🎉 ==================================================")

                    val finalLines = finalMessage.lines()
                    if (finalLines.isNotEmpty()) {
                        appendFinal("✅ 任务完成: ${finalLines.first().trim()}")
                        finalLines.drop(1).forEach { line ->
                            if (line.isNotBlank()) {
                                appendFinal(line.trim())
                            }
                        }
                    }

                    publish(AutoGlmUiState(
                        isLoading = false,
                        log = logBuilder.toString().trimEnd()
                    ))
                }

            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppLogger.e("AutoGlmViewModel", "Error executing task", e)
                publish(AutoGlmUiState(isLoading = false, log = logBuilder.toString().trimEnd() + "\n执行失败：${e.message}"))
            }
        }.also { job ->
            job.invokeOnCompletion { cause ->
                // 任务结束后仍可能收到外部回调，失效本次发布代际以保护后续任务。
                if (executionGeneration.compareAndSet(generation, generation + 1)) {
                    _uiState.update { current -> current.copy(isLoading = false, isCancelling = false,
                        log = if (cause is CancellationException) current.log + "\n任务已取消。" else current.log) }
                }
            }
        }
    }

    fun cancelTask() {
        if (!_uiState.value.isLoading || _uiState.value.isCancelling) return
        // 先封住迟到日志，再请求取消；旧任务真正退出前不能再次控制设备。
        _uiState.update { it.copy(isCancelling = true, log = it.log + "\n正在取消任务…") }
        executionJob?.cancel()
    }

    private fun buildUiAutomationSystemPrompt(): String {
        val useEnglish = LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
        val formattedDate =
            if (useEnglish) {
                SimpleDateFormat("yyyy-MM-dd EEEE", Locale.ENGLISH).format(Date())
            } else {
                val calendar = Calendar.getInstance()
                val sdf = SimpleDateFormat("yyyy年MM月dd日", Locale.getDefault())
                val datePart = sdf.format(Date())
                val weekdayNames = arrayOf("星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六")
                val weekday = weekdayNames[calendar.get(Calendar.DAY_OF_WEEK) - 1]
                "$datePart $weekday"
            }
        return FunctionalPrompts.buildUiAutomationAgentPrompt(formattedDate, useEnglish)
    }
    
    private fun extractTagContent(text: String, tag: String): String? {
        val pattern = Regex("""<$tag>(.*?)</$tag>""", RegexOption.DOT_MATCHES_ALL)
        return pattern.find(text)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun appendStepLog(builder: StringBuilder, stepIndex: Int, stepResult: StepResult) {
        val time = currentTimeString()

        fun append(line: String) {
            builder.append("[")
            builder.append(time)
            builder.append("] ")
            builder.appendLine(line)
        }

        // 步骤分隔线
        append("==================================================")

        // 💭 思考过程
        stepResult.thinking?.takeIf { it.isNotBlank() }?.let { thinking ->
            append("💭 思考过程:")
            append("--------------------------------------------------")
            thinking.trim().lines().forEach { line ->
                if (line.isNotBlank()) {
                    append(line.trim())
                }
            }
        }

        // 🎯 执行动作
        stepResult.action?.let { action ->
            append("--------------------------------------------------")
            append("🎯 执行动作:")

            val jsonLines = mutableListOf<String>()
            action.actionName?.let { name ->
                jsonLines += "\"action\": \"$name\""
            }
            jsonLines += "\"_metadata\": \"${action.metadata}\""
            action.fields.forEach { (key, value) ->
                if (key != "action") {
                    jsonLines += "\"$key\": \"$value\""
                }
            }

            append("{")
            jsonLines.forEachIndexed { index, line ->
                val suffix = if (index == jsonLines.lastIndex) "" else ","
                append("  $line$suffix")
            }
            append("}")
        }

        // 对于非 finish 步骤，如果有额外消息则补充一段说明
        stepResult.message
            ?.takeIf { it.isNotBlank() && stepResult.action?.metadata != "finish" }
            ?.let { msg ->
                append("--------------------------------------------------")
                msg.trim().lines().forEach { line ->
                    if (line.isNotBlank()) {
                        append(line.trim())
                    }
                }
            }

        append("==================================================")
    }

    private fun currentTimeString(): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
        return sdf.format(Date())
    }

    private fun appendWithTimestamp(builder: StringBuilder, line: String) {
        val time = currentTimeString()
        builder.append("[")
        builder.append(time)
        builder.append("] ")
        builder.appendLine(line)
    }
}

data class AutoGlmUiState(
    val isLoading: Boolean = false,
    val isCancelling: Boolean = false,
    val log: String = "输入任务后开始执行。"
)
