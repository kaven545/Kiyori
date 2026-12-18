package com.kiyori.runtime.extensions.plugins.visualanswer

import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser
import org.json.JSONArray
import org.json.JSONObject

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
        if (!content.contains(VISUAL_FENCE_LANGUAGE)) return content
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
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return ""
        val root = try {
            JSONObject(trimmed)
        } catch (_: Throwable) {
            return ""
        }
        val title = root.optString("title", "").trim()
        val summary = root.optString("summary", "").trim()
        val basis = root.optString("basis", "").trim()
        val kind = root.optString("kind", "").trim().lowercase()
        val data = root.optJSONObject("data")

        val basisLabel = when (basis.lowercase()) {
            "simulated" -> "模拟数据"
            "illustrative" -> "示意数据"
            "derived" -> "推导计算"
            "evidence" -> "依据来源"
            "user" -> "用户数据"
            else -> ""
        }

        val sb = StringBuilder()
        if (title.isNotEmpty()) {
            if (markdownTables) {
                sb.append("### ").append(title)
                if (basisLabel.isNotEmpty()) sb.append("（").append(basisLabel).append("）")
                sb.append('\n')
            } else {
                sb.append(title)
                if (basisLabel.isNotEmpty()) sb.append("（").append(basisLabel).append("）")
                sb.append("。")
            }
        }
        if (summary.isNotEmpty()) {
            sb.append(summary)
            if (markdownTables) sb.append('\n') else sb.append(' ')
        }

        if (markdownTables && data != null) {
            when (kind) {
                "metrics" -> appendMetricsMarkdown(sb, data)
                "comparison" -> appendComparisonMarkdown(sb, data)
                "bar", "line" -> appendSeriesTableMarkdown(sb, kind, data)
                "tradeoff" -> appendTradeoffMarkdown(sb, data)
                "checklist" -> appendChecklistMarkdown(sb, data)
                "review", "prototype" -> appendReviewMarkdown(sb, data)
                "callout" -> {
                    val body = data.optString("body", "").trim()
                    if (body.isNotEmpty() && body != summary) sb.append(body).append('\n')
                }
            }
        }

        return sb.toString().trim()
    }

    private fun appendMetricsMarkdown(sb: StringBuilder, data: JSONObject) {
        val items = data.optJSONArray("items") ?: return
        for (i in 0 until items.length().coerceAtMost(12)) {
            val item = items.optJSONObject(i) ?: continue
            val label = item.optString("label", "").trim()
            val value = item.optString("value", "").trim()
            val delta = item.optString("delta", "").trim()
            if (label.isNotEmpty() && value.isNotEmpty()) {
                sb.append("- **").append(label).append("**：").append(value)
                if (delta.isNotEmpty()) sb.append(" (").append(delta).append(")")
                sb.append('\n')
            }
        }
    }

    private fun appendComparisonMarkdown(sb: StringBuilder, data: JSONObject) {
        val cols = data.optJSONArray("columns") ?: return
        val rows = data.optJSONArray("rows") ?: return
        if (cols.length() == 0 || rows.length() == 0) return
        val headers = buildList {
            add("维度")
            for (i in 0 until cols.length().coerceAtMost(8)) {
                add(cols.optString(i, "").replace("|", "\\|"))
            }
        }
        sb.append("| ").append(headers.joinToString(" | ")).append(" |\n")
        sb.append("| ").append(headers.joinToString(" | ") { "---" }).append(" |\n")
        for (r in 0 until rows.length().coerceAtMost(16)) {
            val row = rows.optJSONObject(r) ?: continue
            val metric = row.optString("metric", "").replace("|", "\\|")
            val values = row.optJSONArray("values")
            val cells = buildList {
                add(metric)
                for (c in 0 until cols.length().coerceAtMost(8)) {
                    add(values?.optString(c, "")?.replace("|", "\\|").orEmpty())
                }
            }
            sb.append("| ").append(cells.joinToString(" | ")).append(" |\n")
        }
        val verdict = data.optString("verdict", "").trim()
        if (verdict.isNotEmpty()) {
            sb.append("\n> ").append(verdict).append('\n')
        }
    }

    private fun appendSeriesTableMarkdown(sb: StringBuilder, kind: String, data: JSONObject) {
        val labels: JSONArray = if (kind == "line") {
            data.optJSONArray("x") ?: return
        } else {
            data.optJSONArray("labels") ?: return
        }
        val series = data.optJSONArray("series") ?: return
        if (labels.length() == 0 || series.length() == 0) return
        val unit = data.optString("unit", "").trim()
        val unitSuffix = if (unit.isNotEmpty()) " ($unit)" else ""
        val maxRows = labels.length().coerceAtMost(16)
        val maxSeries = series.length().coerceAtMost(6)
        val headers = buildList {
            add(if (kind == "line") data.optString("xUnit", "X").ifBlank { "X" } else "类别")
            for (s in 0 until maxSeries) {
                val name = series.optJSONObject(s)?.optString("name", "系列${s + 1}").orEmpty()
                add("${name.replace("|", "\\|")}$unitSuffix")
            }
        }
        sb.append("| ").append(headers.joinToString(" | ")).append(" |\n")
        sb.append("| ").append(headers.joinToString(" | ") { "---" }).append(" |\n")
        for (i in 0 until maxRows) {
            val cells = buildList {
                add(labels.opt(i)?.toString()?.replace("|", "\\|").orEmpty())
                for (s in 0 until maxSeries) {
                    val vals = series.optJSONObject(s)?.optJSONArray("values")
                    val v = if (vals == null || vals.isNull(i)) "—" else vals.opt(i)?.toString().orEmpty()
                    add(v)
                }
            }
            sb.append("| ").append(cells.joinToString(" | ")).append(" |\n")
        }
    }

    private fun appendTradeoffMarkdown(sb: StringBuilder, data: JSONObject) {
        val pros = data.optJSONArray("pros")
        val cons = data.optJSONArray("cons")
        if (pros != null && pros.length() > 0) {
            sb.append("**优势**\n")
            for (i in 0 until pros.length().coerceAtMost(10)) {
                val p = pros.optString(i, "").trim()
                if (p.isNotEmpty()) sb.append("- ").append(p).append('\n')
            }
        }
        if (cons != null && cons.length() > 0) {
            sb.append("**局限**\n")
            for (i in 0 until cons.length().coerceAtMost(10)) {
                val c = cons.optString(i, "").trim()
                if (c.isNotEmpty()) sb.append("- ").append(c).append('\n')
            }
        }
        val verdict = data.optString("verdict", "").trim()
        if (verdict.isNotEmpty()) {
            sb.append("> ").append(verdict).append('\n')
        }
    }

    private fun appendReviewMarkdown(sb: StringBuilder, data: JSONObject) {
        val tabs = data.optJSONArray("tabs") ?: return
        for (t in 0 until tabs.length().coerceAtMost(6)) {
            val tab = tabs.optJSONObject(t) ?: continue
            val tabLabel = tab.optString("label", "").trim()
            val items = tab.optJSONArray("items") ?: continue
            if (tabLabel.isNotEmpty()) sb.append("**").append(tabLabel).append("**\n")
            for (i in 0 until items.length().coerceAtMost(12)) {
                val item = items.optJSONObject(i) ?: continue
                val itemTitle = item.optString("title", "").trim()
                if (itemTitle.isNotEmpty()) {
                    val mark = if (item.optBoolean("verified", false)) "[x]" else "[ ]"
                    sb.append("- ").append(mark).append(' ').append(itemTitle).append('\n')
                }
            }
        }
    }

    private fun appendChecklistMarkdown(sb: StringBuilder, data: JSONObject) {
        val items = data.optJSONArray("items") ?: return
        for (i in 0 until items.length().coerceAtMost(20)) {
            val item = items.optJSONObject(i)
            if (item != null) {
                val text = item.optString("label", item.optString("text", "")).trim()
                val checked = item.optBoolean("checked", false)
                if (text.isNotEmpty()) {
                    sb.append(if (checked) "- [x] " else "- [ ] ").append(text).append('\n')
                }
            } else {
                val text = items.optString(i, "").trim()
                if (text.isNotEmpty()) sb.append("- [ ] ").append(text).append('\n')
            }
        }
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
