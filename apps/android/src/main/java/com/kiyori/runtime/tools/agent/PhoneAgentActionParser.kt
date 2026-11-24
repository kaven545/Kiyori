package com.kiyori.runtime.tools.agent

/** 解析单个动作表达式与模型输出信封。引号内的逗号、括号及动作名都是输入数据，不能改变执行目标。 */
internal object PhoneAgentActionParser {
    private val fencedBlockRegex = Regex("""^```(?:[a-zA-Z0-9_+-]+)?\s*\r?\n([\s\S]*?)\r?\n```$""")
    private val thinkBlockRegex = Regex("""<think>([\s\S]*?)</think>""", RegexOption.IGNORE_CASE)
    private val answerBlockRegex = Regex("""<answer>([\s\S]*?)</answer>""", RegexOption.IGNORE_CASE)
    private val titleBlockRegex = Regex("""<title>[\s\S]*?</title>""", RegexOption.IGNORE_CASE)
    private val bareActionLineRegex = Regex("""(?m)^\s*(?:do|finish)\s*\(""")

    /**
     * 规范化历史中的 assistant 记录，避免 thinking 为空时写入字面量 `<think>null</think>` 污染后续规划上下文。
     */
    fun formatAssistantHistoryEntry(thinking: String?, answer: String): String {
        val cleanThink = thinking?.trim().orEmpty()
        val cleanAnswer = answer.trim()
        return if (cleanThink.isNotEmpty()) {
            "<think>$cleanThink</think><answer>$cleanAnswer</answer>"
        } else {
            "<answer>$cleanAnswer</answer>"
        }
    }

    /**
     * 从模型原始回复中分离 `<think>` 与 `<answer>`；支持剥离单层 Markdown 代码围栏与
     * `</think>` 同行紧接的 `do(...)`/`finish(...)`，但仍保持单动作语法严格校验，绝不从任意文本猜测动作。
     */
    fun parseThinkingAndAction(content: String): Pair<String?, String> {
        val full = content.trim()
        if (full.isEmpty()) return null to ""

        val outerThink = thinkBlockRegex.find(full)?.groupValues?.getOrNull(1)?.trim()?.ifEmpty { null }
        val rawAnswer = answerBlockRegex.find(full)?.groupValues?.getOrNull(1)?.trim()

        if (rawAnswer != null) {
            val nestedThink = thinkBlockRegex.find(rawAnswer)?.groupValues?.getOrNull(1)?.trim()?.ifEmpty { null }
            val withoutNestedTags = rawAnswer
                .replace(thinkBlockRegex, "")
                .replace(titleBlockRegex, "")
                .trim()
            val cleanedAnswer = unwrapSingleFence(withoutNestedTags)
            return (outerThink ?: nestedThink) to cleanedAnswer
        }

        // 未提供 <answer> 标签时，先剥离完整的 <think> 与 <title> 块，允许 `</think>do(...)` 同行紧接。
        val remainder = unwrapSingleFence(
            full.replace(thinkBlockRegex, "")
                .replace(titleBlockRegex, "")
                .trim(),
        )
        if (remainder.startsWith("do(") || remainder.startsWith("finish(") ||
            Regex("""^(?:do|finish)\s*\(""").containsMatchIn(remainder)
        ) {
            return outerThink to remainder
        }

        val actionStart = bareActionLineRegex.find(remainder)?.range?.first
        if (actionStart != null) {
            val inferredThink = outerThink ?: remainder.substring(0, actionStart).trim().ifEmpty { null }
            val actionPart = unwrapSingleFence(remainder.substring(actionStart).trim())
            return inferredThink to actionPart
        }

        // 保留未闭合 <think> 的原始正文供诊断，但返回给严格解析器以触发格式纠偏（不执行任何副作用）。
        return outerThink to remainder
    }

    private fun unwrapSingleFence(raw: String): String {
        val trimmed = raw.trim()
        return fencedBlockRegex.matchEntire(trimmed)?.groupValues?.getOrNull(1)?.trim() ?: trimmed
    }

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
