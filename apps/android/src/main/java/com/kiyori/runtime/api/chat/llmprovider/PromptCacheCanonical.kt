package com.kiyori.runtime.api.chat.llmprovider

import org.json.JSONArray
import org.json.JSONObject

/**
 * Kiyori v2 路由摘要格式。Android Number/JSONObject 与 Rust JSON 的数值和转义表示不同，
 * 不能把各自 toString 当跨语言合同。数值统一为有限 binary64 的位模式，零统一正零；
 * 这仅决定远端缓存分组，供应商仍按实际完整前缀判断命中，绝不用于请求/工具身份。
 */
internal object PromptCacheCanonical {
    const val VERSION = "kiyori:prompt-cache:v2|"

    fun value(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().toList().sorted()
            .joinToString(separator = ", ", prefix = "{", postfix = "}") { key ->
                "${quote(key)}:${value(value.opt(key))}"
            }
        is JSONArray -> (0 until value.length())
            .joinToString(separator = ", ", prefix = "[", postfix = "]") { index -> value(value.opt(index)) }
        is String -> quote(value)
        is Number -> {
            val number = value.toDouble()
            require(number.isFinite()) { "Prompt cache numbers must be finite" }
            val bits = java.lang.Double.doubleToRawLongBits(if (number == 0.0) 0.0 else number)
            "n:${java.lang.Long.toUnsignedString(bits, 16).padStart(16, '0')}"
        }
        is Boolean -> value.toString()
        else -> throw IllegalArgumentException("Unsupported prompt cache JSON value")
    }

    fun text(json: String): String {
        val trimmed = json.trim()
        return when {
            trimmed.startsWith("[") -> value(JSONArray(trimmed))
            trimmed.startsWith("{") -> value(JSONObject(trimmed))
            else -> quote(trimmed)
        }
    }

    private fun quote(text: String): String = buildString {
        append('"')
        for (character in text) {
            when (character) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000c' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (character.code < 0x20) {
                    append("\\u").append(character.code.toString(16).padStart(4, '0'))
                } else append(character)
            }
        }
        append('"')
    }
}
