package com.kiyori.runtime.chat

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerTextExtractor
import com.kiyori.runtime.extensions.plugins.visualanswer.ToolPreview

/**
 * Deterministic, protocol-free transcript projector for conversation summarization.
 *
 * Summary generation asks an LLM to condense historical context without tool definitions. Passing
 * raw `<tool_*>` / `<tool_result_*>` XML inside an `ASSISTANT` turn violates provider tool-history
 * state machines (e.g. `MISSING_TOOL_RESULT at user_boundary` when `enableToolCall=true`, or
 * `TOOL_PROTOCOL_DISABLED` on Gemini when `enableToolCall=false`).
 *
 * This formatter converts all tool calls, tool results, and private protocol tags into structured
 * plain text and escapes any residual tool-like opening tags so the output is guaranteed to satisfy
 * `!ChatMarkupRegex.containsAnyToolLikeTag(output)`.
 */
object ConversationSummaryTranscriptFormatter {
    private const val MAX_PARAM_VALUE_CHARS = 512
    private const val PARAM_HEAD_CHARS = 320
    private const val PARAM_TAIL_CHARS = 128
    private const val MAX_PARAMS_PER_CALL = 12

    private val residualProtocolTag =
        Regex(
            """</?(?:${ChatMarkupRegex.TOOL_RESULT_TAG_NAME_REGEX_SOURCE}|${ChatMarkupRegex.TOOL_TAG_NAME_REGEX_SOURCE}|think(?:ing)?|search|meta|status)\b""",
            RegexOption.IGNORE_CASE,
        )
    private val whitespace = Regex("""\s+""")

    private val hiddenTags = Regex(
        """<(meta|status)\b[^<>]*?(?:/>|>[\s\S]*?</\1>)""",
        RegexOption.IGNORE_CASE,
    )

    internal fun stripHiddenContent(text: String): String {
        if ('<' !in text) return text
        // 复用工具协议的分段规则，避免思考片段中的示例被当作真实调用。
        return ChatMarkupRegex.splitToolReasoning(text).first.replace(hiddenTags, " ")
    }

    fun formatMessageForSummary(text: String): String {
        val visualNormalized = VisualAnswerTextExtractor.replaceVisualFencesForSpeechOrSummary(text)
        val visible = stripHiddenContent(visualNormalized)
        if ('<' !in visible) return visible.trim()
        val out = StringBuilder(visible.length)
        fun appendBlock(value: String) {
            if (value.isBlank()) return
            if (out.isNotEmpty()) out.append("\n\n")
            out.append(value.trim())
        }

        var cursor = 0
        for (match in ChatMarkupRegex.toolOrToolResultBlock.findAll(visible)) {
            appendBlock(visible.substring(cursor, match.range.first))
            val block = match.value
            appendBlock(
                if (ChatMarkupRegex.isToolResultTagName(match.groupValues[1])) {
                    renderToolResultBlock(block)
                } else {
                    renderToolCallBlock(block)
                }
            )
            cursor = match.range.last + 1
        }
        appendBlock(visible.substring(cursor))
        // 信封移除后，结果里的 <think> 等示例会变成顶层标签，下一次清洗可能吞掉后续回答。
        return escapeResidualProtocolTags(out.toString())
    }

    /** Hook 可改写历史和角色，发送前仍须按摘要请求的纯文本契约处理。 */
    fun sanitizeSummaryPromptTurns(turns: List<PromptTurn>): List<PromptTurn> =
        turns.mapNotNull { turn ->
            // A hook can inject Markdown without a single XML delimiter.
            val content = when {
                turn.kind == PromptTurnKind.SYSTEM -> {
                    val plain = VisualAnswerTextExtractor.replaceVisualFencesForSpeechOrSummary(turn.content)
                    escapeResidualProtocolTags(plain.replace(hiddenTags, " "))
                }
                '<' !in turn.content -> escapeResidualProtocolTags(
                    VisualAnswerTextExtractor.replaceVisualFencesForSpeechOrSummary(turn.content)
                )
                else -> formatMessageForSummary(turn.content)
            }
            when (turn.kind) {
                PromptTurnKind.TOOL_CALL, PromptTurnKind.TOOL_RESULT ->
                    content.takeIf { it.isNotBlank() }?.let { PromptTurn(PromptTurnKind.USER, it) }
                else -> {
                    if (content == turn.content && turn.toolName == null) turn
                    else turn.copy(content = content, toolName = null)
                }
            }
        }

    internal fun escapeResidualProtocolTags(text: String): String {
        if ('<' !in text) return text
        return residualProtocolTag.replace(text) { "&lt;" + it.value.substring(1) }
    }

    private fun renderToolCallBlock(block: String): String {
        val openingTag = block.substringBefore('>')
        val rawToolName =
            ChatMarkupRegex.nameAttr
                .find(openingTag)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.ifBlank { null }
                ?: "tool"

        val parsedParams =
            ChatMarkupRegex.toolParamPattern
                .findAll(block)
                .mapNotNull { match ->
                    val name = match.groupValues.getOrNull(1)?.trim().orEmpty()
                    if (name.isBlank()) {
                        null
                    } else {
                        val value = decodeBasicXmlEntities(match.groupValues.getOrNull(2).orEmpty()).trim()
                        name to value
                    }
                }
                .toList()

        val displayToolName: String
        val displayParams: List<Pair<String, String>>
        if (rawToolName.equals("package_proxy", ignoreCase = true)) {
            val targetName =
                parsedParams
                    .firstOrNull { it.first.equals("tool_name", ignoreCase = true) }
                    ?.second
                    ?.takeIf { it.isNotBlank() }
            displayToolName = targetName ?: rawToolName
            displayParams =
                parsedParams.filterNot { it.first.equals("tool_name", ignoreCase = true) }
        } else {
            displayToolName = rawToolName
            displayParams = parsedParams
        }

        val renderedParams =
            if (parsedParams.isEmpty()) {
                val body = extractInnerXmlBody(block)
                val condensedBody = condenseParamValue(ToolPreview.redact(decodeBasicXmlEntities(body)))
                if (condensedBody.isBlank()) "" else " $condensedBody"
            } else if (displayParams.isEmpty()) {
                ""
            } else {
                val visible = displayParams.take(MAX_PARAMS_PER_CALL)
                val omitted = (displayParams.size - visible.size).coerceAtLeast(0)
                val joined =
                    visible.joinToString("; ") { (key, value) ->
                        val safe = ToolPreview.parameter(key, value)
                        "$key=${condenseParamValue(safe)}"
                    }
                if (omitted > 0) " $joined; ...+$omitted" else " $joined"
            }

        return "[Tool Call: ${condenseParamValue(displayToolName)}]$renderedParams"
    }

    private fun renderToolResultBlock(block: String): String {
        val openingTag = block.substringBefore('>')
        val toolName =
            ChatMarkupRegex.nameAttr
                .find(openingTag)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.ifBlank { null }
                ?: ChatMarkupRegex.extractToolResultProtocolName(block)
                ?: "tool"
        val status =
            ChatMarkupRegex.statusAttr
                .find(openingTag)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.ifBlank { null }
        val cleanedPayload = ToolPreview.redact(ConversationToolResultPruner.payloadIn(extractInnerXmlBody(block)).trim())

        val header =
            if (status != null) {
                "[Tool Result: $toolName | status=$status]"
            } else {
                "[Tool Result: $toolName]"
            }
        return if (cleanedPayload.isBlank()) {
            header
        } else {
            "$header\n$cleanedPayload"
        }
    }

    private fun extractInnerXmlBody(block: String): String {
        val openingEnd = block.indexOf('>')
        val closingStart = block.lastIndexOf("</")
        if (openingEnd < 0 || closingStart <= openingEnd) {
            return ""
        }
        return block.substring(openingEnd + 1, closingStart).trim()
    }

    private fun condenseParamValue(value: String): String {
        val normalized = value.replace(whitespace, " ").trim()
        if (normalized.length <= MAX_PARAM_VALUE_CHARS) {
            return normalized
        }
        val head = if (normalized[PARAM_HEAD_CHARS - 1].isHighSurrogate()) PARAM_HEAD_CHARS - 1 else PARAM_HEAD_CHARS
        val tail = if (normalized[normalized.length - PARAM_TAIL_CHARS].isLowSurrogate()) PARAM_TAIL_CHARS - 1 else PARAM_TAIL_CHARS
        return normalized.take(head) +
            "...[truncated ${normalized.length - head - tail} chars]..." +
            normalized.takeLast(tail)
    }

    private fun decodeBasicXmlEntities(text: String): String {
        if ('&' !in text) {
            return text
        }
        return text
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }
}
