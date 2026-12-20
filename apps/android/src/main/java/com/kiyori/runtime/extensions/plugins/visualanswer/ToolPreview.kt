package com.kiyori.runtime.extensions.plugins.visualanswer

/** Presentation only. Keep the original result and explicit detail/copy payloads untouched. */
internal object ToolPreview {
    private const val MASK = "[REDACTED]"
    private const val KEYS =
        "api[_-]?key|access[_-]?token|refresh[_-]?token|secret|password|passwd(?:_hash)?|" +
            "authorization|cookie|set-cookie|private[_-]?key|client[_-]?secret|token"
    private val sensitive = Regex(KEYS, RegexOption.IGNORE_CASE)
    private val xmlParam = Regex("""(?i)(<param\s+name\s*=\s*["'](?:$KEYS)["']\s*>)""")
    private val assignment = Regex("""(?i)(?<![\w-])(["']?)(?:$KEYS)\1[ \t]*[:=][ \t]*""")
    private val header = Regex("""(?im)(^|[\r\n])[ \t]*(?:authorization|cookie|set-cookie)[ \t]*:[ \t]*""")
    private val bearer = Regex("""(?i)\b(Bearer|Basic|Token)[ \t]+[A-Za-z0-9._~+/=-]{8,}""")
    private val query = Regex("""(?i)([?&](?:api[_-]?key|key|token|access_token|secret|password|sig|signature|auth)=)([^&#\s"']+)""")
    private val key = Regex("""\b(sk-[A-Za-z0-9_-]{12,}|ghp_[A-Za-z0-9]{16,}|gho_[A-Za-z0-9]{16,}|AIza[0-9A-Za-z_-]{20,})\b""")
    private val whitespace = Regex("""\s+""")

    fun parameter(name: String, value: String): String =
        if (sensitive.matches(name.trim())) MASK else redact(value)

    fun compact(input: String, limit: Int): String {
        // The lookahead keeps a token that crosses the visible limit recognizable.
        require(limit in 1..4096)
        val value = redact(input.take(maxOf(1024, limit + 128))).replace(whitespace, " ").trim()
        return if (value.length <= limit) value else value.take(if (value[limit - 1].isHighSurrogate()) limit - 1 else limit)
    }

    fun redact(input: String): String {
        if (input.isBlank()) return input
        val xml = maskAfter(input, xmlParam) { value, start ->
            value.indexOf("</param>", start, ignoreCase = true).takeIf { it >= 0 } ?: value.length
        }
        val headers = maskAfter(xml, header) { value, start ->
            value.indexOfAny(charArrayOf('\r', '\n'), start).takeIf { it >= 0 } ?: value.length
        }
        val credentials = headers.replace(bearer) { "${it.groupValues[1]} $MASK" }
        val pairs = maskAfter(credentials, assignment) { value, start ->
            val quote = value.getOrNull(start)
            var end = start
            if (quote == '"' || quote == '\'') {
                end++
                while (end < value.length) {
                    val c = value[end++]
                    if (c == quote) break
                    if (c == '\\' && end < value.length) end++
                }
            } else if (value.startsWith(MASK, start)) {
                end += MASK.length
            } else if (quote == '{' || quote == '[') {
                // A credential may be a JSON object or array. A comma does not terminate
                // that field. Keep masking to the end of a truncated preview.
                var depth = 0
                var inString = false
                while (end < value.length) {
                    val ch = value[end++]
                    when {
                        inString && ch == '\\' && end < value.length -> end++
                        ch == '"' -> inString = !inString
                        inString -> Unit
                        ch == '{' || ch == '[' -> depth++
                        (ch == '}' || ch == ']') && --depth == 0 -> break
                    }
                }
            } else {
                while (end < value.length && !value[end].isWhitespace() && value[end] !in ",;&}])\"'<") end++
            }
            end
        }
        return pairs
            .replace(query) { it.groupValues[1] + MASK }
            .replace(key, MASK)
    }

    private inline fun maskAfter(text: String, pattern: Regex, endOfValue: (String, Int) -> Int): String {
        var cursor = 0
        var match = pattern.find(text) ?: return text
        val out = StringBuilder(text.length)
        while (true) {
            val start = match.range.last + 1
            out.append(text, cursor, start).append(MASK)
            cursor = endOfValue(text, start)
            match = pattern.find(text, cursor) ?: break
        }
        return out.append(text, cursor, text.length).toString()
    }
}
