package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONObject

/** HTTP 200 不是生成成功；非流式和 SSE 都必须保留服务端终态含义。 */
internal object OpenAIResponseTerminalPolicy {
    fun chatReasoning(payload: JSONObject): String {
        // 空白 delta 是正文的一部分。ifBlank 会丢掉 DeepSeek 的空格/换行，随后完整
        // message 快照与累计思考不再一致，长思考在结束时被误报为协议冲突。
        return payload.optString("reasoning_content", "").ifEmpty {
            payload.optString("reasoning", "")
        }
    }

    fun missingChatSnapshotSuffix(streamed: String, snapshot: String): String {
        if (snapshot.isEmpty() || streamed.startsWith(snapshot)) return ""
        require(snapshot.startsWith(streamed)) { "AI_CHAT_SNAPSHOT_CONFLICT: snapshot differs from confirmed content" }
        return snapshot.substring(streamed.length)
    }

    fun requireComplete(response: JSONObject, responses: Boolean) {
        val terminal = if (responses) response.optString("status") else
            response.optJSONArray("choices")?.optJSONObject(0)?.optString("finish_reason").orEmpty()
        val complete = if (responses) terminal == "completed" else
            terminal in setOf("stop", "tool_calls", "function_call")
        if ((!responses && terminal == "length") || (responses && terminal == "incomplete" &&
                response.optJSONObject("incomplete_details")?.optString("reason") == "max_output_tokens")) {
            throw ModelOutputLimitException("AI_RESPONSE_INCOMPLETE: output token limit reached")
        }
        require(complete) { "AI_RESPONSE_INCOMPLETE: ${if (responses) "status" else "finish_reason"}=${terminal.ifBlank { "missing" }}" }
    }
}
