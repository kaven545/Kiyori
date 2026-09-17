package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject

/**
 * Responses 的工具项是结构化数据，不是可直接插入思考/正文流的 XML 片段。
 * 按 output_index 收集，到 response.completed 才校验并发布整组；这样并行参数、迟到思考
 * 和失败终态都不会生成嵌套标签或没有真实结果的可执行调用。它只持有当前响应的解析状态。
 */
internal class ResponsesToolCallAccumulator {
    private data class Call(
        var itemId: String = "",
        var callId: String = "",
        var name: String = "",
        val deltas: StringBuilder = StringBuilder(),
        var snapshot: String = "",
    )

    private val calls = sortedMapOf<Int, Call>()
    private val indexByCallId = mutableMapOf<String, Int>()
    private val indexByItemId = mutableMapOf<String, Int>()
    private var delivered = false

    fun item(index: Int, item: JSONObject) {
        val call = bind(index, item, itemEvent = true)
        mergeSnapshot(call, string(item, "arguments"))
    }

    fun arguments(index: Int, event: JSONObject, snapshot: Boolean) {
        val call = bind(index, event, itemEvent = false)
        if (snapshot) {
            mergeSnapshot(call, string(event, "arguments"))
        } else {
            // delta 始终追加，重复字符合法；不能用 startsWith 猜测完整快照。
            call.deltas.append(string(event, "delta"))
        }
    }

    fun complete(output: JSONArray?): List<JSONObject> {
        check(!delivered) { "Responses tool group already delivered" }
        if (output != null) {
            val seen = mutableSetOf<Int>()
            for (ordinal in 0 until output.length()) {
                val item = output.getJSONObject(ordinal)
                if (string(item, "type") != "function_call") continue
                val callId = string(item, "call_id")
                val itemId = string(item, "id")
                // 兼容端点可能省略终态中的非工具项；稳定身份优先于过滤后的数组位置。
                val index = indexByCallId[callId] ?: indexByItemId[itemId] ?: ordinal
                protocol(seen.add(index), "Duplicate Responses terminal tool identity")
                this.item(index, item)
            }
            protocol(seen.size == calls.size, "Responses terminal snapshot omitted an observed tool")
        }
        val result = calls.map { (index, call) ->
            protocol(call.callId.isNotBlank(), "Responses tool is missing call_id")
            protocol(call.name.isNotBlank(), "Responses tool is missing name")
            val deltaText = call.deltas.toString()
            val update = OpenAIResponsesTerminalSnapshot.toolArgumentsUpdate(
                callId = call.callId, streamedArguments = deltaText, terminalArguments = call.snapshot,
            )
            val arguments = update.ifEmpty { deltaText.ifEmpty { call.snapshot } }
            // 完整对象是执行的前提；不把坏参数或空参数默认为 {}。
            try {
                val parsed = org.json.JSONTokener(arguments)
                protocol(parsed.nextValue() is JSONObject && parsed.nextClean() == '\u0000',
                    "Responses tool arguments must be one complete JSON object")
            } catch (error: org.json.JSONException) {
                throw OpenAIResponsesProtocolException("Responses tool arguments are invalid JSON")
            }
            JSONObject().put("index", index).put("id", call.callId).put("type", "function")
                .put("function", JSONObject().put("name", call.name).put("arguments", arguments))
        }
        delivered = true
        return result
    }

    private fun bind(index: Int, value: JSONObject, itemEvent: Boolean): Call {
        protocol(!delivered && index >= 0, "Invalid Responses tool output_index or late event")
        val call = calls.getOrPut(index) { Call() }
        val itemId = string(value, if (itemEvent) "id" else "item_id")
        val callId = string(value, "call_id")
        val name = string(value, "name")
        if (itemId.isNotEmpty()) {
            protocol(call.itemId.isEmpty() || call.itemId == itemId, "Responses tool item identity changed")
            protocol(indexByItemId[itemId].let { it == null || it == index }, "Responses tool item reused across indices")
            call.itemId = itemId
            indexByItemId[itemId] = index
        }
        if (callId.isNotEmpty()) {
            protocol(call.callId.isEmpty() || call.callId == callId, "Responses tool call identity changed")
            protocol(indexByCallId[callId].let { it == null || it == index }, "Responses tool call reused across indices")
            call.callId = callId
            indexByCallId[callId] = index
        }
        if (name.isNotEmpty()) {
            protocol(call.name.isEmpty() || call.name == name, "Responses tool name changed")
            call.name = name
        }
        return call
    }

    private fun mergeSnapshot(call: Call, snapshot: String) {
        val update = OpenAIResponsesTerminalSnapshot.toolArgumentsUpdate(
            callId = call.callId, streamedArguments = call.snapshot, terminalArguments = snapshot,
        )
        if (update.isNotEmpty()) call.snapshot = update
    }

    private fun string(value: JSONObject, key: String): String {
        val field = value.opt(key)
        if (field == null || field === JSONObject.NULL) return ""
        protocol(field is String, "Responses tool $key must be a string")
        return field as String
    }

    private fun protocol(condition: Boolean, message: String) {
        if (!condition) throw OpenAIResponsesProtocolException(message)
    }
}
