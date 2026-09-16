package com.ai.assistance.operit.api.chat.enhance

import com.ai.assistance.operit.api.chat.llmprovider.MediaLinkParser
import com.ai.assistance.operit.api.chat.llmprovider.ModelMediaInputCapabilities
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind

/** 只投影本次请求；原始消息、工具身份与审计不随模型配置改变。 */
internal object ConversationInputProjection {
    fun toolMode(history: List<PromptTurn>, nativeTools: Boolean): List<PromptTurn> {
        if (nativeTools) return history
        // XML 是用户显式选择的工具协议，不把 typed 原生节点直接交给禁用原生协议的 Provider。
        return history.map { turn ->
            val textTurn = turn.copy(
                content = com.ai.assistance.operit.util.ChatUtils.stripProviderReplayMetadata(turn.content, emptySet()),
                metadata = turn.metadata + (com.ai.assistance.operit.core.chat.hooks.XML_TOOL_HISTORY_METADATA to true),
            )
            when (turn.kind) {
                PromptTurnKind.TOOL_CALL -> textTurn.copy(kind = PromptTurnKind.ASSISTANT)
                PromptTurnKind.TOOL_RESULT -> textTurn.copy(kind = PromptTurnKind.USER)
                else -> textTurn
            }
        }
    }

    fun historicalMedia(
        history: List<PromptTurn>,
        currentInput: String,
        capabilities: ModelMediaInputCapabilities,
    ): List<PromptTurn> {
        val currentIndex = if (currentInput.isNotBlank()) history.indexOfLast { it.kind == PromptTurnKind.USER } else -1
        return history.mapIndexed { index, turn ->
            // 新附件必须由 Provider 严格验证；只恢复旧历史，不能吞掉本次输入错误。
            if (index == currentIndex || turn.kind == PromptTurnKind.SYSTEM) turn
            else turn.copy(content = MediaLinkParser.describeUnavailableAttachments(turn.content, capabilities))
        }
    }
}
