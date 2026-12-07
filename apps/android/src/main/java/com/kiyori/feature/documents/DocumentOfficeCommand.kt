package com.kiyori.feature.documents

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID
import org.json.JSONObject

internal val DocumentOfficeFontFamilies = listOf("Liberation Sans", "Liberation Serif", "Liberation Mono", "Carlito", "Caladea")
internal val DocumentOfficeParagraphStyles = setOf(
    "Title", "Subtitle", "Heading 1", "Heading 2", "Heading 3", "Heading 4", "Quotations", "Text body", "Standard",
)
internal val DocumentOfficeLayoutCommands = setOf(".uno:BrowseView", ".uno:PrintLayout")
internal val DocumentOfficePaginationFields = setOf(".uno:InsertPageNumberField", ".uno:InsertPageCountField")
internal val DocumentOfficeInsertFields = setOf(".uno:InsertFootnote", ".uno:InsertEndnote",
    ".uno:InsertDateField", ".uno:InsertTimeField") + DocumentOfficePaginationFields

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
            ".uno:Undo", ".uno:Redo", ".uno:SelectAll", ".uno:Strikeout", ".uno:SuperScript", ".uno:SubScript",
            ".uno:LeftPara", ".uno:CenterPara", ".uno:RightPara", ".uno:JustifyPara",
            ".uno:DefaultBullet", ".uno:DefaultNumbering", ".uno:IncrementIndent", ".uno:DecrementIndent",
            ".uno:SpacePara1", ".uno:SpacePara15", ".uno:SpacePara2", ".uno:Grow", ".uno:Shrink",
            ".uno:SwBackspace", ".uno:Delete", ".uno:InsertPagebreak", ".uno:InsertLinebreak", ".uno:InsertColumnBreak",
            ".uno:ResetAttributes", ".uno:InsertGraphic", ".uno:SetHyperlink",
            ".uno:Color", ".uno:CharBackColor", ".uno:FontHeight", ".uno:StyleApply", ".uno:InsertAnnotation",
            ".uno:CharFontName", ".uno:InsertTable", ".uno:BrowseView", ".uno:PrintLayout",
            ".uno:InsertFootnote", ".uno:InsertEndnote", ".uno:InsertDateField", ".uno:InsertTimeField",
            ".uno:InsertPageNumberField", ".uno:InsertPageCountField")
        val argumentCommands = setOf(".uno:InsertGraphic", ".uno:SetHyperlink", ".uno:Color", ".uno:CharBackColor",
            ".uno:FontHeight", ".uno:StyleApply", ".uno:InsertAnnotation", ".uno:CharFontName", ".uno:InsertTable", ".uno:BrowseView")
        fun textCommit() = DocumentOfficeInvocation(".uno:Paste")
    }
    val uri = "$name?KiyoriInvocation:string=${UUID.randomUUID()}"
    constructor(command: DocumentOfficeCommand) : this(command.name) {
        require(command.name in writerCommands) { "办公命令不在已审阅清单中" }
        require(command.name in argumentCommands || command.arguments.isEmpty()) { "该命令不接受额外参数" }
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
        return DocumentOfficeCommandResult(changed = name != ".uno:SelectAll" && name !in DocumentOfficeLayoutCommands,
            viewChanged = name != ".uno:SelectAll")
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
        when (name) {
            ".uno:BrowseView" -> {
                require(arguments.keys == setOf("WidthTwips", "HeightTwips"))
                val width = requireNotNull((arguments["WidthTwips"] as? DocumentOfficeArgument.IntegerNumber)?.value)
                val height = requireNotNull((arguments["HeightTwips"] as? DocumentOfficeArgument.IntegerNumber)?.value)
                require(width in 1920..86400 && height in 960..86400) { "手机流式视口超出支持范围" }
                return "{\"WidthTwips\":{\"type\":\"long\",\"value\":$width},\"HeightTwips\":{\"type\":\"long\",\"value\":$height}}"
            }
            ".uno:CharFontName" -> {
                require(arguments.keys == setOf("CharFontName.FamilyName"))
                val family = (arguments["CharFontName.FamilyName"] as? DocumentOfficeArgument.Text)?.value
                require(family in DocumentOfficeFontFamilies) { "请选择已捆绑字体" }
                return "{\"CharFontName.FamilyName\":{\"type\":\"string\",\"value\":\"$family\"}}"
            }
            ".uno:InsertTable" -> {
                require(arguments.keys == setOf("Columns", "Rows", "Flags"))
                val columns = requireNotNull((arguments["Columns"] as? DocumentOfficeArgument.ShortNumber)?.value).toInt()
                val rows = requireNotNull((arguments["Rows"] as? DocumentOfficeArgument.ShortNumber)?.value).toInt()
                val flags = requireNotNull((arguments["Flags"] as? DocumentOfficeArgument.IntegerNumber)?.value)
                require(columns in 1..20 && rows in 1..50 && flags in setOf(9, 11)) { "表格最多 50 行、20 列，选项无效" }
                return "{\"Columns\":{\"type\":\"short\",\"value\":$columns},\"Rows\":{\"type\":\"short\",\"value\":$rows},\"Flags\":{\"type\":\"long\",\"value\":$flags}}"
            }
            ".uno:Color", ".uno:CharBackColor" -> {
                val key = name.removePrefix(".uno:")
                require(arguments.keys == setOf(key))
                val color = requireNotNull((arguments[key] as? DocumentOfficeArgument.IntegerNumber)?.value)
                require(color in (if (name == ".uno:CharBackColor") -1 else 0)..0xFFFFFF)
                return "{\"$key\":{\"type\":\"long\",\"value\":$color}}"
            }
            ".uno:FontHeight" -> {
                require(arguments.keys == setOf("FontHeight.Height"))
                val height = requireNotNull((arguments["FontHeight.Height"] as? DocumentOfficeArgument.DoubleNumber)?.value)
                require(height in 1.0..200.0 && height * 2 == kotlin.math.floor(height * 2))
                return "{\"FontHeight.Height\":{\"type\":\"any\",\"value\":{\"type\":\"double\",\"value\":$height}}}"
            }
            ".uno:StyleApply" -> {
                require(arguments.keys == setOf("Style", "FamilyName"))
                val style = (arguments["Style"] as? DocumentOfficeArgument.Text)?.value
                require(style in DocumentOfficeParagraphStyles &&
                    arguments["FamilyName"] == DocumentOfficeArgument.Text("ParagraphStyles"))
                return "{\"Style\":{\"type\":\"string\",\"value\":\"$style\"},\"FamilyName\":{\"type\":\"string\",\"value\":\"ParagraphStyles\"}}"
            }
            ".uno:SetHyperlink" -> {
                require(arguments.keys == setOf("Hyperlink.Text", "Hyperlink.URL"))
                val text = requireNotNull((arguments["Hyperlink.Text"] as? DocumentOfficeArgument.Text)?.value)
                require(text.isNotBlank() && text.length <= 1024 && text.none { it == '\n' || it == '\r' }) { "超链接显示文字无效" }
                documentOfficeCommitBytes(text)
                val rawUrl = requireNotNull((arguments["Hyperlink.URL"] as? DocumentOfficeArgument.Text)?.value)
                val safeUrl = documentWebLink(rawUrl)
                require(safeUrl.length <= 4096 && '"' !in safeUrl && '\\' !in safeUrl && safeUrl.none(Char::isWhitespace)) {
                    "超链接地址包含不支持的字符或超过 4096 字符"
                }
                return "{\"Hyperlink.Text\":{\"type\":\"string\",\"value\":${JSONObject.quote(text)}}," +
                    "\"Hyperlink.URL\":{\"type\":\"string\",\"value\":\"$safeUrl\"}}"
            }
            ".uno:InsertAnnotation" -> {
                require(arguments.keys == setOf("Text"))
                val text = requireNotNull((arguments["Text"] as? DocumentOfficeArgument.Text)?.value)
                documentOfficeCommitBytes(text)
                return "{\"Text\":{\"type\":\"string\",\"value\":${JSONObject.quote(text)}}}"
            }
        }
        if (name == ".uno:InsertGraphic") {
            require(arguments.keys == setOf("FileName")) { "图片命令只接受私有文件地址" }
            val url = (arguments["FileName"] as? DocumentOfficeArgument.Text)?.value.orEmpty()
            require(url.length < 4096 && url.matches(Regex("file:///[-A-Za-z0-9_./]+/document_workbench/office-inputs/[a-f0-9-]{36}\\.(png|jpg|webp)")) &&
                url.removePrefix("file://").split('/').none { it == "." || it == ".." } && "//" !in url.removePrefix("file://")) {
                "图片必须来自当前工作台的私有输入目录"
            }
            // 两端约定唯一编码，不把任意 JSON 或外部 URL 放入原生文件读取命令。
            return "{\"FileName\":{\"type\":\"string\",\"value\":\"$url\"}}"
        }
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
