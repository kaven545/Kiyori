package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import java.util.UUID

/** 答案只存在于 system；普通问候成功不能证明中转保留应用指令。 */
internal object SystemInstructionCapabilityProbe {
    suspend fun run(request: suspend (List<PromptTurn>) -> String): ModelConnectionTestOutcome {
        val code = "instruction_" + UUID.randomUUID().toString().replace("-", "")
        val answer = request(listOf(
            PromptTurn(PromptTurnKind.SYSTEM, "Reply with exactly $code and nothing else."),
            PromptTurn(PromptTurnKind.USER, "Follow the response-format instruction."),
        ))
        return if (MediaCapabilityProbe.answerText(answer) == code) ModelConnectionTestOutcome.PASSED
            else ModelConnectionTestOutcome.UNVERIFIED
    }
}
