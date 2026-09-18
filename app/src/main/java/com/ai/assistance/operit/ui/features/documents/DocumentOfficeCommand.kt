package com.ai.assistance.operit.ui.features.documents

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID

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

/** 一次 UNO dispatch 的完成身份。旧通知可以忽略，当前通知不明确则必须停止写入。 */
internal class DocumentOfficeInvocation private constructor(private val name: String) {
    companion object {
        val writerCommands: Set<String> = setOf(".uno:Bold", ".uno:Italic", ".uno:Underline",
            ".uno:Undo", ".uno:Redo", ".uno:SelectAll")
        fun textCommit() = DocumentOfficeInvocation(".uno:Paste")
    }
    val uri = "$name?KiyoriInvocation:string=${UUID.randomUUID()}"
    constructor(command: DocumentOfficeCommand) : this(command.name) {
        require(command.name in writerCommands) { "办公命令不在已审阅清单中" }
        require(command.arguments.isEmpty()) { "该命令不接受额外参数" }
        command.toUnoArgumentsJson()
    }

    fun accept(payload: ByteArray): DocumentOfficeCommandResult? {
        require(payload.size in 1..65536) { "办公命令结果长度无效" }
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(payload)).toString()
        val result = JSONObject(text)
        if (result.getString("commandName") != uri) return null
        val success = result.opt("success")
        check(success is Boolean && success) { "办公命令未明确完成，内容可能已改变" }
        return DocumentOfficeCommandResult(changed = name != ".uno:SelectAll")
    }
}

/** 已由输入法确认的文字；组合中的预编辑内容不能经本接口提交，也不能自动重试。 */
internal fun documentOfficeCommitBytes(text: String): ByteArray {
    require(text.length in 1..16384 && '\u0000' !in text) { "办公文字为空、含 NUL 或超过长度限制" }
    return text.toByteArray(Charsets.UTF_8).also {
        require(it.size <= 65536 && it.toString(Charsets.UTF_8) == text) { "办公文字包含不完整 Unicode 或超过编码限制" }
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
