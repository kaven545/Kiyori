package com.kiyori.runtime.extensions.plugins.subagent

import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.runtime.chat.AssistantReplayHistoryProjector

internal data class ForkedHistorySnapshot(
    val messages: List<ChatMessage>,
    val forkFromMessageTimestamp: Long?,
)

/**
 * 为 `fork_subagent` 构造严格闭合、可安全重放的父对话历史快照：
 * 1. 若父对话尾部是正在执行当前工具调用轮次的活跃 AI 消息（未闭合工具调用或当前回合刚生成的消息），
 *    截取到该活跃回合之前最后一个安全边界，避免子智能体一启动就遇到未闭合 tool_call 协议错误。
 * 2. 若存在 `summary` 摘要消息，仅从最新摘要起截取，避免携带已被压缩的超长旧历史。
 * 3. 对每条 AI 消息经 `AssistantReplayHistoryProjector.project` 规范化，丢弃不可重放的残缺条目。
 */
internal object SubagentForkProjector {
    fun projectSafeForkSnapshot(
        parentMessages: List<ChatMessage>,
        historyMode: String = "full",
    ): ForkedHistorySnapshot {
        // 摘要模式只继承已有摘要。不存在摘要时绝不能改传最近的原始消息。
        when (historyMode) {
            "none" -> return ForkedHistorySnapshot(emptyList(), null)
            "summary" -> {
                val summary = parentMessages.lastOrNull { it.sender == "summary" }
                return projectSafeForkSnapshot(listOfNotNull(summary))
            }
            "full" -> Unit
            else -> throw IllegalArgumentException("Unknown history_mode: $historyMode")
        }
        if (parentMessages.isEmpty()) {
            return ForkedHistorySnapshot(emptyList(), null)
        }
        val lastSummaryIdx = parentMessages.indexOfLast { it.sender == "summary" }
        val windowed = if (lastSummaryIdx >= 0) {
            parentMessages.subList(lastSummaryIdx, parentMessages.size)
        } else {
            parentMessages
        }

        // 剥离尾部正在执行当前工具回合的未闭合 AI 消息（父 AI 正在调用 fork_subagent 时，该 AI 消息尚未闭合）。
        var endExclusive = windowed.size
        while (endExclusive > 0) {
            val tail = windowed[endExclusive - 1]
            if (tail.sender == "ai") {
                val projected = AssistantReplayHistoryProjector.project(tail.content)
                // 若尾部 AI 消息被截断/不闭合，或正好是正在运行当前工具的尾消息，跳过它及紧随其后的尾部空消息
                if (projected.changed || !AssistantReplayHistoryProjector.isDurable(projected.content)) {
                    endExclusive--
                    continue
                }
            }
            break
        }

        val safeList = mutableListOf<ChatMessage>()
        for (i in 0 until endExclusive) {
            val msg = windowed[i]
            when (msg.sender) {
                "summary", "user" -> {
                    if (msg.content.isNotBlank()) {
                        safeList += msg.copy(
                            contentStream = null,
                            selectedVariantIndex = 0,
                            variantCount = 1,
                            isVariantPreview = false,
                        )
                    }
                }
                "ai" -> {
                    val projected = AssistantReplayHistoryProjector.project(msg.content)
                    if (AssistantReplayHistoryProjector.isDurable(projected.content)) {
                        // 只复制当前选中变体的安全正文；子会话不携带父消息的变体行，必须归一化索引。
                        safeList += msg.copy(
                            content = projected.content,
                            contentStream = null,
                            selectedVariantIndex = 0,
                            variantCount = 1,
                            isVariantPreview = false,
                        )
                    }
                }
            }
        }
        val forkTs = safeList.lastOrNull()?.timestamp
        return ForkedHistorySnapshot(
            messages = safeList,
            forkFromMessageTimestamp = forkTs,
        )
    }
}
