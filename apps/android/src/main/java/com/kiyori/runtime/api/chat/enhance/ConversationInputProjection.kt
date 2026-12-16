package com.kiyori.runtime.api.chat.enhance

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser
import com.kiyori.runtime.api.chat.llmprovider.ModelMediaInputCapabilities

/** 只投影本次请求；原始消息、工具身份与审计不随模型配置改变。 */
internal object ConversationInputProjection {
    private const val PLAN_STATE_OPEN = "<conversation_plan_state>"
    private const val PLAN_STATE_CLOSE = "</conversation_plan_state>"
    private const val SUBAGENT_ROSTER_OPEN = "<subagent_roster_state>"
    private const val SUBAGENT_ROSTER_CLOSE = "</subagent_roster_state>"

    fun withPlan(history: List<PromptTurn>, plan: String): List<PromptTurn> {
        val current = history.lastOrNull() ?: return history
        if (current.kind != PromptTurnKind.USER || plan.isBlank()) return history
        // 单次追加：估算/发送或调用方重试都不能重复堆叠同一计划块。
        if (current.content.contains(PLAN_STATE_OPEN)) return history
        // 仅在当前轮去重与插件改写结束后追加，历史和持久化消息保持原样。
        return history.dropLast(1) + current.copy(
            content = current.content + "\n\n$PLAN_STATE_OPEN\n$plan\n$PLAN_STATE_CLOSE"
        )
    }

    fun withSubagentRoster(history: List<PromptTurn>, roster: String): List<PromptTurn> {
        val current = history.lastOrNull() ?: return history
        if (current.kind != PromptTurnKind.USER || roster.isBlank()) return history
        if (current.content.contains(SUBAGENT_ROSTER_OPEN)) return history
        return history.dropLast(1) + current.copy(
            content = current.content + "\n\n$SUBAGENT_ROSTER_OPEN\n$roster\n$SUBAGENT_ROSTER_CLOSE"
        )
    }

    fun toolMode(history: List<PromptTurn>, nativeTools: Boolean): List<PromptTurn> {
        if (nativeTools) return history
        // XML 是用户显式选择的工具协议，不把 typed 原生节点直接交给禁用原生协议的 Provider。
        return history.map { turn ->
            val textTurn = turn.copy(
                content = com.kiyori.platform.util.ChatUtils.stripProviderReplayMetadata(turn.content, emptySet()),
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
        // 当前输入可能已被 hook/finalize 改写，必须保护本轮的最后一个 USER 轮；
        // 但只有当前输入确实位于历史尾部时才保护，避免群组编排/工具尾轮误保护旧 USER。
        val currentIndex = history.lastIndex.takeIf {
            currentInput.isNotBlank() && history.lastOrNull()?.kind == PromptTurnKind.USER
        } ?: -1
        return history.mapIndexed { index, turn ->
            // 新附件必须由 Provider 严格验证；只恢复旧历史，不能吞掉本次输入错误。
            if (index == currentIndex || turn.kind == PromptTurnKind.SYSTEM) turn
            else {
                val projected =
                    MediaLinkParser.describeUnavailableAttachments(turn.content, capabilities)
                // 没有失效媒体时保留原 PromptTurn 身份，避免热路径复制整段历史。
                if (projected == turn.content) turn else turn.copy(content = projected)
            }
        }
    }
}
