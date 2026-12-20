package com.kiyori.runtime.api.chat.llmprovider

/** 只识别消息中的完整附件协议。保留源位置，替换时不重排、不重新序列化其他内容。 */
internal object MediaLinkScanner {
    data class Span(val start: Int, val end: Int, val tag: MediaLinkTag)
    private val marker = Regex("""<link(?=\s)|</link\s*>""", RegexOption.IGNORE_CASE)
    private val types = setOf("image", "audio", "video", "file")

    fun spans(source: String): Sequence<Span> = sequence {
        var pending: Span? = null
        var offset = 0
        while (true) {
            val match = marker.find(source, offset) ?: break
            val start = match.range.first
            offset = match.range.last + 1
            if (source[start + 1] == '/') {
                pending?.let { yield(it.copy(end = offset)) }
                pending = null
                continue
            }
            // 附件不允许嵌套。流式残片遇到下一起始标签即失效，不能借用下一条的闭合标签。
            pending = null
            val span = opening(source, start, offset) ?: continue
            offset = span.end
            if (source[offset - 2] == '/') yield(span) else pending = span
        }
    }

    private fun opening(source: String, start: Int, from: Int): Span? {
        var type: String? = null
        var id: String? = null
        var filename: String? = null
        var i = from
        val n = source.length
        fun skipSpaces() {
            while (i < n && source[i].isWhitespace()) i++
        }
        while (i < n) {
            val separator = i
            skipSpaces()
            if (source.startsWith("/>", i) || source.getOrNull(i) == '>') {
                val kind = type?.takeIf { it in types } ?: return null
                val key = id?.takeIf { it.isNotBlank() && it.none(Char::isWhitespace) } ?: return null
                val file = if (kind == "file") filename?.takeIf(String::isNotBlank) else null
                return Span(start, i + if (source[i] == '/') 2 else 1, MediaLinkTag(kind, key, file))
            }
            if (separator == i) return null
            val keyStart = i
            while (i < n && (source[i].isLetterOrDigit() || source[i] in "_:.-")) i++
            if (keyStart == i) return null
            val key = source.substring(keyStart, i).lowercase()
            skipSpaces()
            if (source.getOrNull(i) != '=') return null
            i++
            skipSpaces()
            // 兼容历史消息中 JSON 转义过的引号，普通引号内的异种引号是文件名的一部分。
            val quoteStart = i
            while (i < n && source[i] == '\\') i++
            val quote = source.getOrNull(i) ?: return null
            val value: String
            if (quote == '"' || quote == '\'') {
                val slashCount = i - quoteStart
                val valueStart = ++i
                while (i < n && source[i] != quote && source[i] != '<') i++
                if (i == n || source[i] != quote || i - valueStart < slashCount) return null
                val end = i - slashCount
                if (!source.regionMatches(end, source, quoteStart, slashCount)) return null
                value = source.substring(valueStart, end)
                i++
            } else {
                if (i != quoteStart) return null
                while (i < n && !source[i].isWhitespace() && source[i] !in "<>\"'/") i++
                if (quoteStart == i) return null
                value = source.substring(quoteStart, i)
            }
            when (key) {
                "type" -> if (type == null) type = value.lowercase() else return null
                "id" -> if (id == null) id = decode(value) else return null
                "filename" -> if (filename == null) filename = decode(value) else return null
            }
        }
        return null
    }

    private fun decode(value: String): String = value
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
}
