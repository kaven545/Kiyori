package com.ai.assistance.operit.services.core

import com.ai.assistance.operit.data.model.ChatMessage

/** 首位实际发言者复用已落库的输入；不能按“删除最后一条”误删异步插入的其他消息。 */
internal fun historyWithoutCurrentGroupInput(
    history: List<ChatMessage>,
    input: ChatMessage?,
): List<ChatMessage> {
    if (input == null) return history
    require(input.sender == "user") { "Group input must be a user message" }
    return history.filterNot {
        it.sender == input.sender && it.timestamp == input.timestamp && it.content == input.content
    }
}
