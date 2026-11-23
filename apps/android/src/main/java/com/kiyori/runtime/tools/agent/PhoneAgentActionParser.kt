package com.kiyori.runtime.tools.agent

/** 解析单个动作表达式。引号内的逗号、括号及动作名都是输入数据，不能改变执行目标。 */
internal object PhoneAgentActionParser {
    fun parse(raw: String): ParsedAgentAction {
        val source = raw.trim()
        var offset = 0
        fun space() { while (offset < source.length && source[offset].isWhitespace()) offset++ }
        fun expect(char: Char) { space(); require(source.getOrNull(offset++) == char) }
        fun word(): String {
            space()
            val start = offset
            require(source.getOrNull(offset)?.let { it.isLetter() || it == '_' } == true)
            while (offset < source.length && (source[offset].isLetterOrDigit() || source[offset] == '_')) offset++
            return source.substring(start, offset)
        }
        fun value(): String {
            space()
            val first = source.getOrNull(offset) ?: error("Missing value")
            if (first == '"' || first == '\'') {
                offset++
                return buildString {
                    while (offset < source.length) {
                        val char = source[offset++]
                        if (char == first) return@buildString
                        if (char == '\\') {
                            val escaped = source.getOrNull(offset++) ?: error("Unclosed escape")
                            append(when (escaped) {
                                'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'
                                '\\', '"', '\'' -> escaped
                                else -> error("Unsupported escape")
                            })
                        } else append(char)
                    }
                    error("Unclosed string")
                }
            }
            if (first == '[') {
                val start = ++offset
                while (offset < source.length && source[offset] != ']') {
                    require(source[offset].isDigit() || source[offset].isWhitespace() || source[offset] in ",+-")
                    offset++
                }
                require(source.getOrNull(offset) == ']')
                return source.substring(start, offset++).trim()
            }
            val start = offset
            while (offset < source.length && source[offset] != ',' && source[offset] != ')') offset++
            return source.substring(start, offset).trim().also {
                require(it.isNotEmpty() && it.none { char -> char in "(=\"'[]" })
            }
        }
        return try {
            val kind = word()
            require(kind == "do" || kind == "finish")
            expect('(')
            val fields = linkedMapOf<String, String>()
            while (true) {
                val key = word()
                expect('=')
                require(key !in fields)
                fields[key] = value()
                space()
                if (source.getOrNull(offset) == ')') { offset++; break }
                expect(',')
            }
            space()
            require(offset == source.length)
            if (kind == "finish") require(fields.keys == setOf("message"))
            else require(!fields["action"].isNullOrBlank())
            ParsedAgentAction(kind, if (kind == "do") fields["action"] else null, fields)
        } catch (_: IllegalArgumentException) {
            ParsedAgentAction("unknown", null, emptyMap())
        } catch (_: IllegalStateException) {
            ParsedAgentAction("unknown", null, emptyMap())
        }
    }
}
