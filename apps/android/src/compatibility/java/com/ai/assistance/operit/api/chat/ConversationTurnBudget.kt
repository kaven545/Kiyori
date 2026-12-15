package com.ai.assistance.operit.api.chat

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.runtime.api.chat.ToolSubtreeTrace
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** null 表示结束。下一步只接收关联信息，不持有已完成的协程、工具输出或请求历史。 */
internal suspend fun runConversationSteps(
    active: () -> Boolean,
    complete: suspend (ToolSubtreeTrace?) -> ToolSubtreeTrace?,
) {
    var previous: ToolSubtreeTrace? = null
    while (active()) {
        currentCoroutineContext().ensureActive()
        previous = complete(previous) ?: return
    }
}

internal data class ConversationStep(val answerOnly: Boolean = false, val guidance: String = "") {
    // 只修改本次请求的系统前缀，避免冒充用户或工具结果、分割调用与响应、污染后续历史。
    fun project(history: List<PromptTurn>): List<PromptTurn> {
        if (guidance.isEmpty()) return history
        val first = history.firstOrNull()
        if (first?.kind != PromptTurnKind.SYSTEM) return listOf(PromptTurn(PromptTurnKind.SYSTEM, guidance)) + history
        return history.toMutableList().apply { this[0] = first.copy(content = first.content + "\n\n" + guidance) }
    }
}

/** 单轮对话内最多允许的连续自动恢复次数（纯思考告警、截断工具修复等）。 */
internal const val MAX_CONSECUTIVE_RECOVERIES_PER_TURN = 3

/** 单轮对话内 Provider 请求总次数上限；覆盖首轮、工具后续轮次与自动恢复轮次，防止无限计费。 */
internal const val MAX_PROVIDER_HOPS_PER_TURN = ApiPreferences.DEFAULT_CHAT_REQUEST_LIMIT

internal class ConversationTurnBudget(
    val maxConsecutiveRecoveries: Int = MAX_CONSECUTIVE_RECOVERIES_PER_TURN,
    val maxProviderHops: Int = MAX_PROVIDER_HOPS_PER_TURN,
) {
    init {
        require(maxConsecutiveRecoveries >= 0) { "maxConsecutiveRecoveries must be >= 0" }
        require(maxProviderHops >= 1) { "maxProviderHops must be >= 1" }
    }

    var consecutiveRecoveries: Int = 0
        private set
    var providerHops: Int = 0
        private set

    /** 只有在预算内才计入一次连续恢复；返回 false 表示本轮必须终止。 */
    fun tryBeginRecovery(): Boolean {
        if (consecutiveRecoveries >= maxConsecutiveRecoveries) return false
        consecutiveRecoveries += 1
        return true
    }

    /** 只有在预算内才计入一次 Provider 请求；返回 false 表示本轮必须终止。 */
    fun tryBeginProviderHop(finalAnswer: Boolean = false): Boolean {
        if (answerOnly || providerHops >= maxProviderHops) return false
        answerOnly = finalAnswer
        providerHops += 1
        return true
    }

    /** 真实工具结果被模型消费说明任务在推进，连续恢复计数重新开始；总 hop 预算不重置。 */
    fun onToolProgress() {
        consecutiveRecoveries = 0
    }

    var answerOnly = false
        private set
    private var lastFailure: ByteArray? = null
    private var repetitions = 0

    fun nextStep(interactive: Boolean, tools: List<AITool>, results: List<ToolResult>): ConversationStep {
        if (!interactive) return ConversationStep()
        val left = maxProviderHops - providerHops
        check(left > 0 && !answerOnly)
        // 成功、参数变化、错误变化和宿主恢复都打断连续失败。调用 ID 每轮变化，不参与比较。
        val failure = if (tools.isNotEmpty() && tools.size == results.size && results.none { it.success }) {
            failureDigest(tools, results)
        } else null
        repetitions = when {
            failure == null -> 0
            failure.contentEquals(lastFailure) -> repetitions + 1
            else -> 1
        }
        lastFailure = failure
        return when {
            left == 1 || repetitions >= 4 -> {
                val reason = if (left == 1) "Last request in this turn." else "The same tool batch failed four times."
                ConversationStep(true, "$reason Tools are closed. Answer now in the user's language without tool calls or XML. " +
                    "Report verified results and artifact paths, identify any unfinished work and give the next safe step. Never claim unverified completion.")
            }
            left <= 8 || repetitions >= 2 -> ConversationStep(guidance = buildString {
                // 同一阶段的前缀保持逐字稳定，长历史不为逐步倒计时反复失去缓存。
                if (left == 2) append("This is the last tool step. Finish essential work now. The next request is answer only. ")
                else if (left <= 8) append("At most eight requests remain including the final answer. Deliver requested artifacts now, batch independent reads and prioritize essential verification. ")
                if (repetitions >= 2) append("Identical tool failures repeated. Check the schema and prerequisites, change the failing inputs or report the blocker. Do not repeat unchanged calls.")
            })
            else -> ConversationStep()
        }
    }

    private fun failureDigest(tools: List<AITool>, results: List<ToolResult>): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        fun field(text: String) {
            digest.update(text.length.toString().toByteArray())
            digest.update(':'.code.toByte())
            digest.update(text.toByteArray())
        }
        tools.forEachIndexed { index, tool ->
            field(tool.name)
            field(tool.parameters.size.toString())
            tool.parameters.sortedBy { it.name }.forEach { field(it.name); field(it.value) }
            field(results[index].error ?: results[index].result.toString())
        }
        return digest.digest()
    }
}
