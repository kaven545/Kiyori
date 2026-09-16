package com.ai.assistance.operit.api.chat.llmprovider

import com.ai.assistance.operit.api.chat.enhance.ConversationInputProjection
import com.ai.assistance.operit.api.chat.enhance.ConversationMarkupManager
import com.ai.assistance.operit.api.chat.enhance.ToolExecutionManager
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolParameterSchema
import com.ai.assistance.operit.data.model.ToolPrompt
import com.ai.assistance.operit.data.model.ToolResult
import java.util.UUID

/** 无外部副作用的两步探测；最终答案只存在于本地工具结果，不能靠提示词猜中。 */
internal object ToolCallCapabilityProbe {
    val tools = listOf(ToolPrompt(
        name = "echo",
        description = "Returns a verification code for the supplied text.",
        parametersStructured = listOf(ToolParameterSchema(
            name = "text", type = "string", description = "Text to verify.", required = true,
        )),
    ))

    suspend fun run(
        nativeTools: Boolean,
        requireNativeCallIdentity: Boolean = false,
        request: suspend (List<PromptTurn>, List<ToolPrompt>?) -> String,
    ): ModelConnectionTestOutcome {
        val xmlInstructions = if (nativeTools) "" else
            " Use this XML tool syntax: <tool name=\"echo\"><param name=\"text\">ping</param></tool>."
        val history = listOf(
            PromptTurn(PromptTurnKind.SYSTEM, "Call echo exactly once with text ping. " +
                "After receiving the tool result, reply only with its verification code. Do not call any other tool." + xmlInstructions),
            PromptTurn(PromptTurnKind.USER, "Please run the verification now."),
        )
        val definitions = if (nativeTools) tools else null
        val first = request(history, definitions)
        val calls = ToolExecutionManager.extractToolInvocations(first)
        val call = calls.singleOrNull() ?: return ModelConnectionTestOutcome.UNVERIFIED
        if (nativeTools && requireNativeCallIdentity && call.providerCallId.isNullOrBlank()) {
            return ModelConnectionTestOutcome.UNVERIFIED
        }
        if (call.tool.name != "echo" || call.tool.parameters.size != 1 ||
            call.tool.parameters.single().name != "text" || call.tool.parameters.single().value != "ping") {
            return ModelConnectionTestOutcome.UNVERIFIED
        }
        val code = "probe_" + UUID.randomUUID().toString().replace("-", "")
        val result = ConversationMarkupManager.formatToolResultForMessage(
            result = ToolResult("echo", true, StringResultData(code)),
            providerToolName = call.tool.name,
            providerCallId = call.providerCallId,
        )
        val followUp = history + listOf(
            PromptTurn(PromptTurnKind.ASSISTANT, first),
            PromptTurn(PromptTurnKind.TOOL_RESULT, result, toolName = "echo"),
        )
        val answer = request(ConversationInputProjection.toolMode(followUp, nativeTools), definitions)
        return if (MediaCapabilityProbe.answerText(answer) == code) ModelConnectionTestOutcome.PASSED else ModelConnectionTestOutcome.UNVERIFIED
    }
}
