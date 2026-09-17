package com.ai.assistance.operit.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject

/** Chat delta 与完整 message 是不同语义；终态前不发布可执行的 XML。 */
internal class ChatToolCallAccumulator {
    private data class Call(var id: String = "", var name: String = "", var arguments: String = "")
    private val calls = sortedMapOf<Int, Call>()
    private var delivered = false

    fun delta(items: JSONArray) {
        require(!delivered || items.length() == 0) { "Tool delta arrived after completion" }
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val indexValue = item.opt("index")
            require(indexValue is Number && indexValue.toDouble() == indexValue.toInt().toDouble() && indexValue.toInt() >= 0) {
                "Chat tool delta requires a nonnegative integer index"
            }
            val call = calls.getOrPut(indexValue.toInt()) { Call() }
            identity(call, item)
            val function = item.optJSONObject("function") ?: continue
            // 相同片段可合法连续出现（例如字符串中的重复字符），不能按前缀猜测快照。
            call.name += string(function, "name")
            call.arguments += string(function, "arguments")
        }
    }

    fun snapshot(items: JSONArray) {
        val seen = mutableSetOf<Int>()
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val id = string(item, "id")
            val index = calls.entries.firstOrNull { it.value.id == id && id.isNotEmpty() }?.key ?: i
            require(seen.add(index)) { "Duplicate tool identity in Chat snapshot" }
            val call = calls.getOrPut(index) {
                require(!delivered) { "New tool arrived after completion" }
                Call()
            }
            identity(call, item)
            val function = item.getJSONObject("function")
            val name = string(function, "name")
            val args = string(function, "arguments")
            require(name.startsWith(call.name) && (!delivered || name == call.name)) { "Conflicting Chat tool name" }
            val sameArgs = args == call.arguments || runCatching {
                ProviderToolCallIdentityContract.canonicalJsonText(args) ==
                    ProviderToolCallIdentityContract.canonicalJsonText(call.arguments)
            }.getOrDefault(false)
            require(sameArgs || (!delivered && args.startsWith(call.arguments))) { "Conflicting Chat tool arguments" }
            call.name = name
            call.arguments = args
        }
        require(seen.size == calls.size) { "Chat snapshot omitted an observed tool call" }
    }

    fun complete(): List<JSONObject> {
        if (delivered) return emptyList()
        val ids = mutableSetOf<String>()
        // 先验证整个组，避免后续坏调用导致前面的调用已经发布。
        val result = calls.map { (index, call) ->
            require(call.id.isNotBlank() && ids.add(call.id)) { "Missing or duplicate Chat tool call ID" }
            require(call.name.isNotBlank()) { "Missing Chat tool name" }
            val parser = org.json.JSONTokener(call.arguments)
            require(parser.nextValue() is JSONObject && parser.nextClean() == '\u0000') {
                "Chat tool arguments must be one complete JSON object"
            }
            JSONObject().put("index", index).put("id", call.id).put("type", "function")
                .put("function", JSONObject().put("name", call.name).put("arguments", call.arguments))
        }
        delivered = true
        return result
    }

    private fun identity(call: Call, item: JSONObject) {
        val type = string(item, "type")
        require(type.isEmpty() || type == "function") { "Unsupported Chat tool type" }
        val id = string(item, "id")
        if (id.isNotEmpty()) {
            require(call.id.isEmpty() || call.id == id) { "Conflicting Chat tool call ID" }
            call.id = id
        }
    }

    private fun string(obj: JSONObject, key: String): String {
        val value = obj.opt(key)
        if (value == null || value === JSONObject.NULL) return ""
        require(value is String) { "Chat tool $key must be a string" }
        return value
    }
}
