package com.kiyori.data.agent

import com.ai.assistance.operit.data.model.ToolInvocationLedgerEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.Required
import org.json.JSONObject

/** 用户授权的是有界的前台会话。计划版本变化不能为同一任务补足已消耗的预算。 */
@Serializable
data class TaskPolicy(
    @Required val attemptLimit: Int = 12,
    @Required val callLimit: Int = 12,
    @Required val minutes: Int = 20,
    @Required val autonomous: Boolean = true,
    @Required val version: Int = 1,
) {
    val valid get() = version == 1 && attemptLimit in 1..64 && callLimit in 1..64 && minutes in 1..20

    companion object {
        // 资料授权只在本次前台会话生效，永不编码为普通计划的 policy。
        const val COMPARISON_ATTEMPTS = 9
        const val COMPARISON_MINUTES = 5
    }
}

enum class TaskAcceptance { USER, HOST_V1, LOCATION_V1 }
enum class TaskVerification { VERIFIED, MANUAL, FAILED, INSUFFICIENT }

/**
 * 只识别用户在自主计划中写下的算术等式。严格限制数值、运算符和参数个数，
 * 禁止变量、脚本、赋值及模型自选表达式。只证明本次计算，不能为自然语言目标背书。
 */
@Serializable
data class CalculationCheck(val expression: String, val expected: String) {
    companion object {
        private const val NUMBER = "-?[0-9]{1,9}(?:[.][0-9]{1,6})?"
        private val equation = Regex("($NUMBER[+*/-]$NUMBER)=($NUMBER)")

        fun parse(line: String): CalculationCheck? =
            equation.matchEntire(line)?.let { CalculationCheck(it.groupValues[1], it.groupValues[2]) }
    }

    internal fun verify(row: ToolInvocationLedgerEntity): TaskVerification {
        if (row.toolName != "calculate" || row.status != "COMPLETED" || row.completedAt == null ||
            row.executionAttempt != 1L || row.authorizationGeneration.isBlank() || row.startedAt == null ||
            row.resultJson == null || row.errorMessage != null
        ) return TaskVerification.INSUFFICIENT
        val args = JSONObject().put("expression", expression).toString()
        if (row.argumentsJson != args ||
            row.argumentsSha256 != com.kiyori.data.audit.ConversationAuditHasher.sha256(args)
        ) return TaskVerification.INSUFFICIENT
        val value = try {
            JSONObject(row.resultJson)
        } catch (_: org.json.JSONException) {
            return TaskVerification.INSUFFICIENT
        }
        if (value.opt("success") != true || value.opt("toolName") != "calculate" || !value.isNull("error")) {
            return TaskVerification.INSUFFICIENT
        }
        val result = com.kiyori.runtime.tools.calculationValue(value.opt("result") as? String)
            ?: return TaskVerification.INSUFFICIENT
        return if (result == expected.toDouble()) TaskVerification.VERIFIED else TaskVerification.FAILED
    }
}
