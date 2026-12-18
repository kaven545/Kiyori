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
 * 2. `kiyori-viz` fenced blocks are projected into clean, readable prose/Markdown summaries
 *    so raw JSON never leaks into clipboard, TTS speech, reply previews, or conversation summaries.
 * 3. Sensitive secrets (Bearer tokens, API keys, passwords, cookies, query tokens) are redacted
 *    from tool previews and accessibility summaries (fixes B02 / §12.2).
 */
object VisualAnswerTextExtractor {

    const val WIDGET_FENCE_LANGUAGE = "kiyori-widget"
    const val VISUAL_FENCE_LANGUAGE = "kiyori-viz"

    private val bearerRegex = Regex("""(?i)\b(Bearer|Basic|Token)\s+[A-Za-z0-9._~+/=-]{8,}""")
    private val keyValueSecretRegex =
        Regex(
            """(?i)\b(api[_-]?key|access[_-]?token|refresh[_-]?token|secret|password|passwd|passwd_hash|authorization|cookie|set-cookie|private[_-]?key|client[_-]?secret)\b(\s*[:=]\s*["']?)([^"'\s,;}\]]{4,})(["']?)"""
        )
    private val sensitiveQueryParamRegex =
        Regex("""(?i)([?&](?:api[_-]?key|key|token|access_token|secret|password|sig|signature|auth)=)([^&#\s]+)""")
    private val openAiLikeKeyRegex = Regex("""\b(sk-[A-Za-z0-9_-]{12,}|ghp_[A-Za-z0-9]{16,}|gho_[A-Za-z0-9]{16,}|AIza[0-9A-Za-z_-]{20,})\b""")

    /**
     * Redacts common credentials, tokens, passwords, and sensitive query parameters from
     * short tool parameter/result previews and accessibility descriptions.
     */
    fun redactSensitiveText(input: String): String {
        if (input.isBlank()) return input
        return input
            .replace(bearerRegex) { match -> "${match.groupValues[1]} [REDACTED]" }
            .replace(keyValueSecretRegex) { match ->
                "${match.groupValues[1]}${match.groupValues[2]}[REDACTED]${match.groupValues[4]}"
            }
            .replace(sensitiveQueryParamRegex) { match -> "${match.groupValues[1]}[REDACTED]" }
            .replace(openAiLikeKeyRegex, "[REDACTED]")
    }

    /**
     * Cleans a chat message for user copy / selection while preserving fenced & inline code
     * examples intact and converting `kiyori-viz` blocks into clean readable Markdown/text.
     */
    fun cleanMessageForCopy(content: String, includeVisualMarkdownTables: Boolean = true): String {
        if (content.isEmpty()) return ""
        val segments = splitByCodeFences(content)
        val out = StringBuilder(content.length)
        for (segment in segments) {
            when (segment) {
                is MarkdownSegment.Text -> {
                    out.append(stripProtocolMarkupOutsideInlineCode(segment.text))
                }
                is MarkdownSegment.CodeFence -> {
                    if (segment.language.equals(VISUAL_FENCE_LANGUAGE, ignoreCase = false)) {
                        val rendered = formatVisualFenceAsReadableText(
                            rawJson = segment.body,
                            markdownTables = includeVisualMarkdownTables,
                        )
                        if (rendered.isNotBlank()) {
                            if (out.isNotEmpty() && !out.endsWith("\n")) out.append('\n')
                            out.append(rendered)
                            if (!rendered.endsWith("\n")) out.append('\n')
                        }
                    } else if (segment.language == WIDGET_FENCE_LANGUAGE) {
                        out.appendLine("交互演示")
                    } else {
                        out.append(segment.rawBlock)
                    }
                }
            }
        }
        return out.toString()
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()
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
                    if (segment.language == VISUAL_FENCE_LANGUAGE) {
                        val spoken = formatVisualFenceAsReadableText(
                            rawJson = segment.body,
                            markdownTables = false,
                        )
                        if (spoken.isNotBlank()) {
                            if (out.isNotEmpty() && !out.endsWith("\n")) out.append('\n')
                            out.append(spoken)
                            if (!spoken.endsWith("\n")) out.append('\n')
                        }
                    } else if (segment.language == WIDGET_FENCE_LANGUAGE) {
                        out.appendLine("交互演示")
                    } else {
                        out.append(segment.rawBlock)
                    }
                }
            }
        }
        return out.toString()
    }

    /**
     * Converts a `kiyori-viz` JSON payload into clean, human-readable Markdown or plain text.
     * Falls back gracefully if JSON is incomplete or malformed (never emits raw JSON dumps).
     */
    fun formatVisualFenceAsReadableText(
        rawJson: String,
        markdownTables: Boolean = true,
    ): String {
        val spec = (VisualAnswerParser.parse(rawJson) as? VisualAnswerParseOutcome.Ready)?.spec ?: return ""
        if (!markdownTables) return listOf(spec.title, spec.summary).filter(String::isNotBlank).joinToString("。")
        return buildString {
            appendLine("### ${spec.title}（${spec.basis.zhLabel}）")
            if (spec.summary.isNotBlank()) appendLine(spec.summary)
            when (val body = spec.body) {
                is VisualBody.ReviewPrototype -> body.tabs.forEach { tab ->
                    appendLine("**${tab.label}**")
                    tab.items.forEach { appendLine("- [${if (it.initialVerified) "x" else " "}] ${it.title}") }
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
                    val scanLine = input.substring(scanPos, scanLineEnd).removeSuffix("\r")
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
        val language = info.trim().takeWhile { !it.isWhitespace() }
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

    /**
     * Strips protocol tags outside inline backtick spans (`...`) so inline examples like
     * `` `<tool name="read_file"/>` `` stay intact.
     */
    private fun stripProtocolMarkupOutsideInlineCode(text: String): String {
        if (!text.contains('`')) {
            return stripProtocolMarkupRaw(text)
        }
        // Protect inline code spans with unique placeholders while stripping multi-line protocol tags.
        val placeholders = mutableListOf<String>()
        val protectedText = StringBuilder(text.length)
        var i = 0
        val n = text.length
        while (i < n) {
            if (text[i] == '`') {
                var ticks = 0
                while (i + ticks < n && text[i + ticks] == '`') ticks++
                val delimiter = "`".repeat(ticks)
                val closeIdx = text.indexOf(delimiter, i + ticks)
                if (closeIdx >= 0) {
                    val spanEnd = closeIdx + ticks
                    val token = "\uE000KIYORI_INLINE_CODE_${placeholders.size}\uE001"
                    placeholders += text.substring(i, spanEnd)
                    protectedText.append(token)
                    i = spanEnd
                    continue
                }
            }
            protectedText.append(text[i])
            i++
        }
        var cleaned = stripProtocolMarkupRaw(protectedText.toString())
        for (idx in placeholders.indices) {
            cleaned = cleaned.replace("\uE000KIYORI_INLINE_CODE_${idx}\uE001", placeholders[idx])
        }
        return cleaned
    }

    private fun stripProtocolMarkupRaw(text: String): String {
        return text
            .let(ChatMarkupRegex::removeGeminiThoughtSignatureMeta)
            .let(ChatMarkupRegex::removeGeminiContentPartsMeta)
            .let(ChatMarkupRegex::removeOpenAiResponsesReasoningMeta)
            .let(ChatMarkupRegex::removeAnthropicContentBlocksMeta)
            .replace(ChatMarkupRegex.memoryTag, "")
            .replace(ChatMarkupRegex.replyToTag, "")
            .replace(ChatMarkupRegex.proxySenderTag, "")
            .replace(ChatMarkupRegex.statusTag, "")
            .replace(ChatMarkupRegex.statusSelfClosingTag, "")
            .replace(ChatMarkupRegex.thinkTag, "")
            .replace(ChatMarkupRegex.thinkSelfClosingTag, "")
            .replace(ChatMarkupRegex.searchTag, "")
            .replace(ChatMarkupRegex.searchSelfClosingTag, "")
            .replace(ChatMarkupRegex.toolTag, "")
            .replace(ChatMarkupRegex.toolSelfClosingTag, "")
            .replace(ChatMarkupRegex.toolResultTag, "")
            .replace(ChatMarkupRegex.toolResultSelfClosingTag, "")
            .replace(ChatMarkupRegex.emotionTag, "")
            .replace(ChatMarkupRegex.workspaceAttachmentTag, "")
            .replace(ChatMarkupRegex.attachmentTag, "")
            .replace(ChatMarkupRegex.attachmentSelfClosingTag, "")
            .let(MediaLinkParser::removeImageLinks)
            .let(MediaLinkParser::removeMediaLinks)
    }
}
