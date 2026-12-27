package com.kiyori.runtime.extensions.plugins.visualanswer

import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser

/**
 * Fence-aware message projection & sanitization helper shared by Copy, Reply Preview,
 * TTS Speech, Conversation Summary, and Tool Summary redaction.
 *
 * Key guarantees:
 * 1. Teaching examples inside fenced code blocks (```xml <tool .../> ```) and inline code
 *    (`...`) are NEVER stripped by protocol tag cleanup (fixes B05).
 * 2. Only closed, valid backtick `kiyori-viz` blocks produce chart data. Incomplete or
 *    rejected declarations produce a short status without their payload or parser details.
 * 3. Sensitive secrets (Bearer tokens, API keys, passwords, cookies, query tokens) are redacted
 *    from tool previews and accessibility summaries (fixes B02 / §12.2).
 */
object VisualAnswerTextExtractor {

    const val WIDGET_FENCE_LANGUAGE = "kiyori-widget"
    const val VISUAL_FENCE_LANGUAGE = "kiyori-viz"

    fun redactSensitiveText(input: String): String = ToolPreview.redact(input)

    fun cleanMessageForCopy(content: String, includeVisualMarkdownTables: Boolean = true): String =
        visibleReply(content, includeVisualMarkdownTables, forSpeech = false)

    internal fun cleanMessageForSpeech(content: String): String =
        visibleReply(content, markdownTables = false, forSpeech = true)

    /**
     * First protect literal Markdown, then remove complete outer envelopes, then restore
     * surviving code in one pass. A fenced block may itself be inside a hidden tool result.
     * Whitespace normalization must never run on source code.
     */
    private fun visibleReply(content: String, markdownTables: Boolean, forSpeech: Boolean): String {
        if (content.isBlank()) return ""
        val prefix = if ('\uE000' in content) "\uE000${java.util.UUID.randomUUID()}:" else "\uE000K"
        val literals = arrayListOf<String>()
        val masked = StringBuilder(content.length)
        fun protect(value: String) {
            masked.append(prefix).append(literals.size).append('\uE001')
            literals.add(value)
        }
        for (part in splitByCodeFences(content)) {
            when (part) {
                is MarkdownSegment.Text -> maskInlineCode(part.text, masked, ::protect)
                is MarkdownSegment.CodeFence -> {
                    val lineBreak = when {
                        part.rawBlock.endsWith("\r\n") -> "\r\n"
                        part.rawBlock.endsWith('\n') -> "\n"
                        else -> ""
                    }
                    protect(part.project(markdownTables) ?: part.rawBlock.removeSuffix(lineBreak))
                    masked.append(lineBreak)
                }
            }
        }
        val visible = stripProtocolMarkupRaw(masked.toString(), forSpeech)
        val normalized = if (forSpeech) visible.trim() else visible.replace(excessNewlines, "\n\n").trim()
        if (literals.isEmpty()) return normalized
        return Regex(Regex.escape(prefix) + """([0-9]+)""" + "\uE001").replace(normalized) {
            it.groupValues[1].toIntOrNull()?.let(literals::getOrNull) ?: it.value
        }
    }

    private val excessNewlines = Regex("""\n{3,}""")
    private val backticks = Regex("`+")

    private fun maskInlineCode(text: String, out: StringBuilder, protect: (String) -> Unit) {
        if ('`' !in text) {
            out.append(text)
            return
        }
        // Only a run of exactly the opening width can close a span. Index each run once.
        val runs = backticks.findAll(text).map { it.range }.toList()
        val next = IntArray(runs.size) { -1 }
        val nearest = HashMap<Int, Int>()
        for (i in runs.indices.reversed()) {
            val width = runs[i].last - runs[i].first + 1
            next[i] = nearest.put(width, i) ?: -1
        }
        var start = 0
        var i = 0
        while (i < runs.size) {
            val close = next[i]
            if (close < 0) {
                i++
                continue
            }
            out.append(text, start, runs[i].first)
            start = runs[close].last + 1
            protect(text.substring(runs[i].first, start))
            i = close + 1
        }
        out.append(text, start, text.length)
    }

    /**
     * Replaces `kiyori-viz` fences with compact spoken/summary text (without large raw JSON or
     * heavy Markdown table syntax). Safe for TTS speech and conversation summaries.
     */
    fun replaceVisualFencesForSpeechOrSummary(content: String): String {
        if (!content.contains(VISUAL_FENCE_LANGUAGE) && !content.contains(WIDGET_FENCE_LANGUAGE)) return content
        val segments = splitByCodeFences(content)
        val out = StringBuilder(content.length)
        for (segment in segments) {
            when (segment) {
                is MarkdownSegment.Text -> out.append(segment.text)
                is MarkdownSegment.CodeFence -> {
                    val spoken = segment.project(markdownTables = false)
                    if (spoken == null) {
                        out.append(segment.rawBlock)
                    } else {
                        out.appendLine(spoken)
                    }
                }
            }
        }
        return out.toString()
    }

    // null preserves a literal example. Widget payloads stay private even in tilde fences.
    // These consumers have no stream state, so a missing closer says nothing about completion.
    private fun MarkdownSegment.CodeFence.project(markdownTables: Boolean): String? = when {
        language == WIDGET_FENCE_LANGUAGE -> if (isClosed) "交互演示" else "交互内容不完整"
        fenceChar != '`' || language != VISUAL_FENCE_LANGUAGE -> null
        !isClosed -> "图示内容不完整"
        else -> formatVisualFenceAsReadableText(body, markdownTables)
    }

    /**
     * Converts a `kiyori-viz` JSON payload into clean, human-readable Markdown or plain text.
     * Falls back gracefully if JSON is incomplete or malformed (never emits raw JSON dumps).
     */
    fun formatVisualFenceAsReadableText(
        rawJson: String,
        markdownTables: Boolean = true,
    ): String {
        val spec = when (val outcome = VisualAnswerParser.parse(rawJson)) {
            is VisualAnswerParseOutcome.Ready -> outcome.spec
            is VisualAnswerParseOutcome.Invalid -> return "图表数据不完整"
            is VisualAnswerParseOutcome.UnsupportedVersion -> return "不支持的可视化协议版本"
        }
        if (!markdownTables) return listOf(spec.title, spec.summary).filter(String::isNotBlank).joinToString("。")
        return buildString {
            appendLine("### ${spec.title}（${spec.basis.zhLabel}）")
            if (spec.summary.isNotBlank()) appendLine(spec.summary)
            when (val body = spec.body) {
                is VisualBody.ReviewPrototype -> body.tabs.forEach { tab ->
                    appendLine("**${tab.label}**")
                    tab.items.forEach { item ->
                        appendLine("- [${if (item.initialVerified) "x" else " "}] ${item.title}")
                        item.entries.forEach { entry ->
                            val label = listOfNotNull(
                                entry.badge.takeIf { it.isNotBlank() }?.let { "[$it]" },
                                entry.source.takeIf { it.isNotBlank() },
                            ).joinToString(" ")
                            val line = if (label.isNotEmpty()) "$label: ${entry.content}" else entry.content
                            appendLine("  - $line")
                        }
                    }
                }
                is VisualBody.ChecklistCard -> body.items.forEach {
                    appendLine("- [${if (it.initialChecked) "x" else " "}] ${it.label}")
                }
                else -> {
                    appendLine(body.dataTable().markdown())
                    if (body is VisualBody.ComparisonMatrix) body.verdict?.let { appendLine("> $it") }
                }
            }
        }.trimEnd()
    }

    internal sealed interface MarkdownSegment {
        data class Text(val text: String) : MarkdownSegment
        data class CodeFence(
            val rawBlock: String,
            val fenceChar: Char,
            val language: String,
            val body: String,
            val isClosed: Boolean,
        ) : MarkdownSegment
    }

    /**
     * Splits Markdown text into alternating plain segments and fenced code blocks (backtick or tilde).
     * Respects opening fence length and optional <= 3 leading spaces per CommonMark.
     */
    internal fun splitByCodeFences(input: String): List<MarkdownSegment> {
        val result = mutableListOf<MarkdownSegment>()
        val textBuffer = StringBuilder()
        var pos = 0
        val n = input.length

        while (pos < n) {
            val lineEnd = input.indexOf('\n', pos).let { if (it >= 0) it else n }
            val hasNewline = lineEnd < n
            val lineRaw = input.substring(pos, lineEnd)
            val line = lineRaw.removeSuffix("\r")

            val fenceMatch = parseOpeningFence(line)
            if (fenceMatch != null) {
                if (textBuffer.isNotEmpty()) {
                    result += MarkdownSegment.Text(textBuffer.toString())
                    textBuffer.clear()
                }
                val fenceStart = pos
                val bodyStart = if (hasNewline) lineEnd + 1 else n
                var scanPos = bodyStart
                var closed = false
                var bodyEnd = n
                var blockEnd = n

                while (scanPos <= n) {
                    val scanLineEnd = input.indexOf('\n', scanPos).let { if (it >= 0) it else n }
                    val scanLine = input.substring(scanPos, scanLineEnd).let {
                        if (scanLineEnd < n) it.removeSuffix("\r") else it
                    }
                    if (isClosingFence(scanLine, fenceMatch.fenceChar, fenceMatch.fenceLength)) {
                        closed = true
                        bodyEnd = scanPos
                        if (bodyEnd > bodyStart && input[bodyEnd - 1] == '\n') {
                            bodyEnd--
                            if (bodyEnd > bodyStart && input[bodyEnd - 1] == '\r') bodyEnd--
                        }
                        blockEnd = if (scanLineEnd < n) scanLineEnd + 1 else n
                        break
                    }
                    if (scanLineEnd == n) {
                        bodyEnd = n
                        blockEnd = n
                        break
                    }
                    scanPos = scanLineEnd + 1
                }

                result += MarkdownSegment.CodeFence(
                    rawBlock = input.substring(fenceStart, blockEnd),
                    fenceChar = fenceMatch.fenceChar,
                    language = fenceMatch.language,
                    body = if (bodyStart <= bodyEnd) input.substring(bodyStart, bodyEnd) else "",
                    isClosed = closed,
                )
                pos = blockEnd
            } else {
                textBuffer.append(lineRaw)
                if (hasNewline) textBuffer.append('\n')
                pos = if (hasNewline) lineEnd + 1 else n
            }
        }

        if (textBuffer.isNotEmpty()) {
            result += MarkdownSegment.Text(textBuffer.toString())
        }
        return result
    }

    private data class OpeningFence(
        val fenceChar: Char,
        val fenceLength: Int,
        val language: String,
    )

    private fun parseOpeningFence(line: String): OpeningFence? {
        var indent = 0
        while (indent < line.length && indent < 3 && line[indent] == ' ') indent++
        if (indent >= line.length) return null
        val ch = line[indent]
        if (ch != '`' && ch != '~') return null
        var run = 0
        while (indent + run < line.length && line[indent + run] == ch) run++
        if (run < 3) return null
        val info = line.substring(indent + run)
        // Backtick info strings cannot contain backticks per CommonMark.
        if (ch == '`' && info.contains('`')) return null
        // Additional info (for example a teaching block with a filename) is not a
        // native card. Preserve the whole example when copying a message.
        val language = info.trim()
        return OpeningFence(ch, run, language)
    }

    private fun isClosingFence(line: String, fenceChar: Char, minLength: Int): Boolean {
        var indent = 0
        while (indent < line.length && indent < 3 && line[indent] == ' ') indent++
        var run = 0
        while (indent + run < line.length && line[indent + run] == fenceChar) run++
        if (run < minLength) return false
        for (i in (indent + run) until line.length) {
            if (line[i] != ' ' && line[i] != '\t') return false
        }
        return true
    }

    // Consume self-closing tags before looking for a paired close. Matching <tool/>
    // against a later </tool> would otherwise erase the reply between two unrelated calls.
    private val envelope = Regex(
        """<(${ChatMarkupRegex.TOOL_RESULT_TAG_NAME_REGEX_SOURCE}|${ChatMarkupRegex.TOOL_TAG_NAME_REGEX_SOURCE}|think(?:ing)?|search|status|emotion|attachment|workspace_attachment)(?=[\s/>])""",
        RegexOption.IGNORE_CASE,
    )
    private val reasoningClose = Regex("""</think(?:ing)?\s*>""", RegexOption.IGNORE_CASE)
    private val toolNameAttribute = Regex("""\bname\s*=""", RegexOption.IGNORE_CASE)

    private fun removeEnvelopes(text: String): String {
        if ('<' !in text) return text
        val visible = StringBuilder(text.length)
        var cursor = 0
        while (cursor < text.length) {
            val opening = envelope.find(text, cursor) ?: break
            val name = opening.groupValues[1]
            val reasoning = name.equals("think", true) || name.equals("thinking", true)
            val hiddenTail = reasoning || name.equals("search", true)
            val end = headerEnd(text, opening.range.last + 1)
            visible.append(text, cursor, opening.range.first)
            if (end < 0) {
                if (hiddenTail) return visible.toString()
                visible.append(opening.value)
                cursor = opening.range.last + 1
                continue
            }
            if (text[end - 1] == '/') {
                cursor = end + 1
                continue
            }
            val close = if (reasoning) {
                reasoningClose.find(text, end + 1)?.range?.last?.plus(1)
            } else {
                Regex("</${Regex.escape(name)}\\s*>", RegexOption.IGNORE_CASE)
                    .find(text, end + 1)?.range?.last?.plus(1)
            }
            if (close != null) {
                cursor = close
            } else {
                if (hiddenTail || ChatMarkupRegex.isToolResultTagName(name) ||
                    (ChatMarkupRegex.isToolTagName(name) && toolNameAttribute.containsMatchIn(text.substring(opening.range.first, end)))) {
                    return visible.toString()
                }
                visible.append(text, opening.range.first, end + 1)
                cursor = end + 1
            }
        }
        return visible.append(text, cursor, text.length).toString()
    }

    private fun headerEnd(text: String, start: Int): Int {
        var quote: Char? = null
        for (i in start until text.length) {
            val c = text[i]
            if (quote != null) {
                if (quote == c) quote = null
            } else when (c) {
                '"', '\'' -> quote = c
                '<' -> return -1
                '>' -> return i
            }
        }
        return -1
    }

    private fun stripProtocolMarkupRaw(text: String, forSpeech: Boolean): String {
        val reply = removeEnvelopes(text)
            .let(ChatMarkupRegex::removeGeminiThoughtSignatureMeta)
            .let(ChatMarkupRegex::removeGeminiContentPartsMeta)
            .let(ChatMarkupRegex::removeOpenAiResponsesReasoningMeta)
            .let(ChatMarkupRegex::removeAnthropicContentBlocksMeta)
            .replace(ChatMarkupRegex.memoryTag, "")
            .replace(ChatMarkupRegex.replyToTag, "")
            .replace(ChatMarkupRegex.proxySenderTag, "")
        return if (forSpeech) reply else MediaLinkParser.removeAttachmentLinks(reply)
    }
}
