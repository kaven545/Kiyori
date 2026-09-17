package com.ai.assistance.operit.ui.features.documents

import org.json.JSONObject

/** UNO 的 long 是 sal_Int32；不把 Kotlin Long 或所有值强制转换为字符串。 */
internal sealed interface DocumentOfficeArgument {
    data class Text(val value: String) : DocumentOfficeArgument
    data class Flag(val value: Boolean) : DocumentOfficeArgument
    data class ShortNumber(val value: Short) : DocumentOfficeArgument
    data class IntegerNumber(val value: Int) : DocumentOfficeArgument
    data class FloatNumber(val value: Float) : DocumentOfficeArgument {
        init { require(value.isFinite()) { "UNO 浮点参数必须有限" } }
    }
    data class DoubleNumber(val value: Double) : DocumentOfficeArgument {
        init { require(value.isFinite()) { "UNO 浮点参数必须有限" } }
    }
}

internal data class DocumentOfficeCommand(
    val generation: Long,
    val name: String,
    val arguments: Map<String, DocumentOfficeArgument> = emptyMap(),
) {
    fun toUnoArgumentsJson(): String {
        require(generation >= 0)
        require(name.length <= 128 && name.matches(Regex("\\.uno:[A-Za-z][A-Za-z0-9_.]*"))) { "无效的 UNO 命令名" }
        require(arguments.size <= 64) { "UNO 参数数量超限" }
        require(arguments.keys.all { it.isNotBlank() && it.length <= 128 && '\u0000' !in it }) { "无效的 UNO 参数名" }
        require(arguments.values.filterIsInstance<DocumentOfficeArgument.Text>().sumOf { it.value.length.toLong() } <= 16384) {
            "UNO 文本参数超限"
        }
        val json = JSONObject()
        arguments.forEach { (key, argument) ->
            val (type, value) = when (argument) {
                is DocumentOfficeArgument.Text -> "string" to argument.value
                is DocumentOfficeArgument.Flag -> "boolean" to argument.value
                is DocumentOfficeArgument.ShortNumber -> "short" to argument.value
                is DocumentOfficeArgument.IntegerNumber -> "long" to argument.value
                is DocumentOfficeArgument.FloatNumber -> "float" to argument.value
                // 固定版本 JsonToPropertyValues 没有顶层 double 分支；必须走 jsonToUnoAny 的反射映射。
                is DocumentOfficeArgument.DoubleNumber -> "any" to JSONObject().put("type", "double").put("value", argument.value)
            }
            json.put(key, JSONObject().put("type", type).put("value", value))
        }
        return json.toString().also {
            require(it.toByteArray(Charsets.UTF_8).size <= 65536) { "UNO 编码参数超限" }
        }
    }
}
