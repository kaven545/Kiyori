package com.kiyori.platform.util

import com.kiyori.runtime.api.chat.llmprovider.ProviderReplayMetadataKind
import java.security.MessageDigest
import java.security.SecureRandom

object ChatMarkupRegex {
    private const val TOOL_TAG_SUFFIX_REGEX_SOURCE = "[A-Za-z0-9_]+"
    const val TOOL_TAG_NAME_REGEX_SOURCE =
        "tool(?:_(?!result(?:_|\\b))$TOOL_TAG_SUFFIX_REGEX_SOURCE)?"
    const val TOOL_RESULT_TAG_NAME_REGEX_SOURCE = "tool_result(?:_${TOOL_TAG_SUFFIX_REGEX_SOURCE})?"
    private const val EXACT_NAME_ATTRIBUTE_REGEX_SOURCE = "\\sname\\s*=\\s*\"([^\"]+)\""

    private val toolTagNameRegex = Regex("^$TOOL_TAG_NAME_REGEX_SOURCE$", RegexOption.IGNORE_CASE)
    private val toolResultTagNameRegex = Regex("^$TOOL_RESULT_TAG_NAME_REGEX_SOURCE$", RegexOption.IGNORE_CASE)
    private val openingTagNameRegex = Regex("<([A-Za-z][A-Za-z0-9_]*)")
    private val toolStartTagRegex = Regex("<(?:$TOOL_TAG_NAME_REGEX_SOURCE)\\b", RegexOption.IGNORE_CASE)
    private val toolResultStartTagRegex = Regex("<(?:$TOOL_RESULT_TAG_NAME_REGEX_SOURCE)\\b", RegexOption.IGNORE_CASE)
    private val metaProviderAttrRegex = Regex("""\bprovider\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val metaBodyRegex = Regex(
        """<meta\b[^>]*>([\s\S]*?)</meta>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val randomTagCodeChars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val randomTagCodeSource = SecureRandom()

    val toolCallPattern = Regex(
        """<($TOOL_TAG_NAME_REGEX_SOURCE)\b[^>]*?$EXACT_NAME_ATTRIBUTE_REGEX_SOURCE[^>]*>([\s\S]*?)</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val toolTag = Regex(
        """<($TOOL_TAG_NAME_REGEX_SOURCE)\b[\s\S]*?</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val toolSelfClosingTag = Regex(
        """<${TOOL_TAG_NAME_REGEX_SOURCE}\b[^>]*/>""",
        RegexOption.IGNORE_CASE
    )

    val toolResultTag = Regex(
        """<($TOOL_RESULT_TAG_NAME_REGEX_SOURCE)\b[\s\S]*?</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val toolResultSelfClosingTag = Regex(
        """<${TOOL_RESULT_TAG_NAME_REGEX_SOURCE}\b[^>]*/>""",
        RegexOption.IGNORE_CASE
    )

    val toolResultTagWithAttrs = Regex(
        """<($TOOL_RESULT_TAG_NAME_REGEX_SOURCE)\b([^>]*)>([\s\S]*?)</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val toolResultAnyPattern = Regex(
        """<($TOOL_RESULT_TAG_NAME_REGEX_SOURCE)\b[^>]*>([\s\S]*?)</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val toolResultWithNameAnyPattern = Regex(
        """<($TOOL_RESULT_TAG_NAME_REGEX_SOURCE)\b[^>]*?$EXACT_NAME_ATTRIBUTE_REGEX_SOURCE[^>]*>([\s\S]*?)</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val toolOrToolResultBlock = Regex(
        """<($TOOL_RESULT_TAG_NAME_REGEX_SOURCE|$TOOL_TAG_NAME_REGEX_SOURCE)\b[\s\S]*?</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    // 第 1 组保留工具信封的反向引用。先消费完整信封，参数与结果中的同名标签只是数据。
    // 第 2、3 组分别保存思考正文和闭合标签，未闭合的思考只隔离，不回放为完整推理。
    private val protocolSpan = Regex(
        toolOrToolResultBlock.pattern +
            """|<think(?:ing)?(?:\s[^<>]*?)?(?:/>|>([\s\S]*?)(</think(?:ing)?>|\z))""" +
            """|<search(?:\s[^<>]*?)?(?:/>|>[\s\S]*?(?:</search>|\z))""",
        RegexOption.IGNORE_CASE,
    )

    private fun hiddenProtocolSpans(content: String): Sequence<MatchResult> {
        if (!content.contains("<think", ignoreCase = true) &&
            !content.contains("<search", ignoreCase = true)
        ) return emptySequence()
        return protocolSpan.findAll(content).filter { it.groups[1] == null }
    }

    /** 仅用于定位。保留原文 UTF-16 下标，不能把扫描副本写入历史、哈希或模型正文。 */
    internal fun toolProtocolView(content: String): String {
        var masked: CharArray? = null
        for (span in hiddenProtocolSpans(content)) {
            val buffer = masked ?: content.toCharArray().also { masked = it }
            buffer.fill(' ', span.range.first, span.range.last + 1)
        }
        return masked?.concatToString() ?: content
    }

    /** 请求只保留顶层推理。分隔符防止移除隐藏片段时把两段普通文本拼成一个调用。 */
    internal fun splitToolReasoning(content: String): Pair<String, String> {
        var cursor = 0
        val body = StringBuilder()
        val reasoning = mutableListOf<String>()
        for (span in hiddenProtocolSpans(content)) {
            body.append(content, cursor, span.range.first).append(' ')
            cursor = span.range.last + 1
            if (span.groupValues[3].isNotEmpty()) reasoning.add(span.groupValues[2].trim())
        }
        if (cursor == 0) return content.trim() to ""
        return body.append(content, cursor, content.length).toString().trim() to reasoning.joinToString("\n")
    }

    private val openToolPattern =
        Regex("""<($TOOL_TAG_NAME_REGEX_SOURCE)\b[^<>]*""", RegexOption.IGNORE_CASE)
    private val startedNameAttribute = Regex("""\sname\s*=\s*["]""", RegexOption.IGNORE_CASE)

    /** 只认起始标签自己的 name，避免借用后续参数或另一个调用的属性。 */
    internal fun truncatedToolOpening(visible: String): MatchResult? {
        val blocks = toolOrToolResultBlock.findAll(visible).iterator()
        var block = if (blocks.hasNext()) blocks.next() else null
        var candidate: MatchResult? = null
        for (opening in openToolPattern.findAll(visible)) {
            val start = opening.range.first
            while (block != null && block.range.last < start) {
                block = if (blocks.hasNext()) blocks.next() else null
            }
            if (block != null && start in block.range) continue
            if (startedNameAttribute.containsMatchIn(opening.value)) candidate = opening
        }
        return candidate
    }

    private val providerNameAttribute =
        Regex("""(?:^|\s)provider_name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    // DeepseekProvider 入队前会代理直接包调用。协议身份只从调用确定，不从结果展示名推断。
    internal fun protocolToolName(name: String, provider: String?): String =
        if (provider.equals("DEEPSEEK", ignoreCase = true) && ':' in name) "package_proxy" else name

    internal fun callProvider(block: String): String? =
        providerNameAttribute.find(block.substringBefore('>'))?.groupValues?.get(1)

    val xmlStatusPattern = Regex(
        "<status\\s+type=\"([^\"]+)\"(?:\\s+uuid=\"([^\"]+)\")?(?:\\s+title=\"([^\"]+)\")?(?:\\s+subtitle=\"([^\"]+)\")?>([\\s\\S]*?)</status>"
    )

    val xmlToolResultPattern = Regex(
        """<($TOOL_RESULT_TAG_NAME_REGEX_SOURCE)\b[^>]*?$EXACT_NAME_ATTRIBUTE_REGEX_SOURCE[^>]*?\sstatus\s*=\s*"([^"]+)"[^>]*>\s*<content>([\s\S]*?)</content>\s*</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val xmlToolRequestPattern = Regex(
        """<($TOOL_TAG_NAME_REGEX_SOURCE)\b[^>]*?$EXACT_NAME_ATTRIBUTE_REGEX_SOURCE(?:\s+description="([^"]+)")?[^>]*>([\s\S]*?)</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val namePattern = Regex(
        "<(?:$TOOL_TAG_NAME_REGEX_SOURCE)\\b[^>]*?$EXACT_NAME_ATTRIBUTE_REGEX_SOURCE",
        RegexOption.IGNORE_CASE
    )

    val toolParamPattern = Regex("<param\\s+name=\"([^\"]+)\">([\\s\\S]*?)</param>")

    val nameAttr =
        Regex("(?:^|\\s)name\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)

    val providerToolNameAttr =
        Regex(
            "(?:^|\\s)provider_tool_name\\s*=\\s*[\"']([^\"']+)[\"']",
            RegexOption.IGNORE_CASE,
        )

    val providerResultTerminalAttr =
        Regex(
            "(?:^|\\s)provider_result_terminal\\s*=\\s*[\"'](true|false)[\"']",
            RegexOption.IGNORE_CASE,
        )

    val statusAttr = Regex("status\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)

    val typeAttr = Regex("type\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)

    val titleAttr = Regex("title\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)

    val subtitleAttr = Regex("subtitle\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)

    val toolAttr = Regex("tool\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)

    val uuidAttr = Regex("uuid\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)

    val contentTag = Regex(
        "<content>([\\s\\S]*?)</content>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val errorTag = Regex(
        "<error>([\\s\\S]*?)</error>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val statusTag = Regex(
        "<status\\b[\\s\\S]*?</status>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val statusSelfClosingTag = Regex(
        "<status\\b[^>]*/>",
        RegexOption.IGNORE_CASE
    )

    val thinkTag = Regex(
        "<think(?:ing)?\\b[\\s\\S]*?</think(?:ing)?>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val thinkSelfClosingTag = Regex(
        "<think(?:ing)?\\b[^>]*/>",
        RegexOption.IGNORE_CASE
    )

    val searchTag = Regex(
        "<search\\b[\\s\\S]*?</search>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val searchSelfClosingTag = Regex(
        "<search\\b[^>]*/>",
        RegexOption.IGNORE_CASE
    )

    val metaTag = Regex(
        """<meta\b[^>]*>(?:(?!<meta\b)[\s\S])*?</meta>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val emotionTag = Regex(
        "<emotion\\b[\\s\\S]*?</emotion>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val memoryTag = Regex(
        "<memory>.*?</memory>",
        RegexOption.DOT_MATCHES_ALL
    )

    val replyToTag = Regex(
        "<reply_to\\s+sender=\"([^\"]+)\"\\s+timestamp=\"([^\"]+)\">([^<]*)</reply_to>"
    )

    val attachmentDataTag = Regex(
        "<attachment\\s+id=\"([^\"]+)\"\\s+filename=\"([^\"]+)\"\\s+type=\"([^\"]+)\"(?:\\s+size=\"([^\"]+)\")?\\s*>([\\s\\S]*?)</attachment>"
    )

    val attachmentDataSelfClosingTag = Regex(
        "<attachment\\s+id=\"([^\"]+)\"\\s+filename=\"([^\"]+)\"\\s+type=\"([^\"]+)\"(?:\\s+size=\"([^\"]+)\")?(?:\\s+content=\"(.*?)\")?\\s*/>",
        RegexOption.DOT_MATCHES_ALL
    )

    val attachmentTag = Regex(
        "<attachment\\b[\\s\\S]*?</attachment>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val attachmentSelfClosingTag = Regex(
        "<attachment\\b[\\s\\S]*?/>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val workspaceAttachmentTag = Regex(
        "<workspace_attachment\\b[\\s\\S]*?</workspace_attachment>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    val proxySenderTag = Regex(
        "<proxy_sender\\s+name=\"([^\"]+)\"\\s*/>",
        RegexOption.IGNORE_CASE
    )

    val anyXmlTag = Regex("<[^>]*>")

    val pruneToolResultContentPattern = Regex(
        """<($TOOL_RESULT_TAG_NAME_REGEX_SOURCE)\b(.*? status=["'](.*?)["'].*?)>(.*?)</\1>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    fun isToolTagName(tagName: String?): Boolean {
        return tagName?.let { toolTagNameRegex.matches(it) } == true
    }

    fun isToolResultTagName(tagName: String?): Boolean {
        return tagName?.let { toolResultTagNameRegex.matches(it) } == true
    }

    fun normalizeToolLikeTagName(tagName: String?): String? {
        return when {
            isToolTagName(tagName) -> "tool"
            isToolResultTagName(tagName) -> "tool_result"
            else -> tagName
        }
    }

    fun containsToolTag(content: String): Boolean {
        return toolStartTagRegex.containsMatchIn(content)
    }

    fun containsToolResultTag(content: String): Boolean {
        return toolResultStartTagRegex.containsMatchIn(content)
    }

    fun containsAnyToolLikeTag(content: String): Boolean {
        return containsToolTag(content) || containsToolResultTag(content)
    }

    fun extractOpeningTagName(xml: String): String? {
        return openingTagNameRegex.find(xml.trim())?.groupValues?.getOrNull(1)
    }

    fun extractToolResultProtocolName(xml: String): String? {
        val openingTag = xml.substringBefore('>')
        return providerToolNameAttr
            .find(openingTag)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: nameAttr
                .find(openingTag)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
    }

    fun isProviderTerminalToolResult(xml: String): Boolean =
        providerResultTerminalAttr
            .find(xml.substringBefore('>'))
            ?.groupValues
            ?.getOrNull(1)
            ?.equals("false", ignoreCase = true) != true

    fun generateRandomToolTagName(): String = "tool_${generateRandomTagCode()}"

    fun generateRandomToolResultTagName(): String = "tool_result_${generateRandomTagCode()}"

    /**
     * 有 provider_call_id 时用其哈希生成稳定标签，使同一调用跨轮/重载重放时标签不变，
     * 避免随机后缀击穿前缀缓存；无身份时退回对结果内容的确定性摘要。
     * 解析端只要求 `tool_result_[A-Za-z0-9_]+`，旧随机标签继续兼容。
     */
    fun stableToolResultTagName(providerCallId: String?, fallbackSeed: String): String {
        val seed =
            providerCallId?.takeIf { it.isNotBlank() }?.let { "call\u0000$it" }
                ?: "fallback\u0000$fallbackSeed"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        val hex = buildString(16) {
            for (index in 0 until 8) {
                val value = digest[index].toInt() and 0xff
                append("0123456789abcdef"[value ushr 4])
                append("0123456789abcdef"[value and 0x0f])
            }
        }
        return "tool_result_$hex"
    }

    fun geminiThoughtSignatureMetaTag(signatureBase64: String): String {
        return providerReplayMetadataTag(
            ProviderReplayMetadataKind.GEMINI_THOUGHT_SIGNATURE,
            signatureBase64,
        )
    }

    fun openAiResponsesReasoningMetaTag(payloadBase64: String): String {
        return providerReplayMetadataTag(
            ProviderReplayMetadataKind.OPENAI_RESPONSES_REASONING,
            payloadBase64,
        )
    }

    fun geminiContentPartsMetaTag(payloadBase64: String): String {
        return providerReplayMetadataTag(
            ProviderReplayMetadataKind.GEMINI_CONTENT_PARTS,
            payloadBase64,
        )
    }

    fun anthropicContentBlocksMetaTag(payloadBase64: String): String {
        return providerReplayMetadataTag(
            ProviderReplayMetadataKind.ANTHROPIC_CONTENT_BLOCKS,
            payloadBase64,
        )
    }

    private fun providerReplayMetadataTag(
        kind: ProviderReplayMetadataKind,
        payloadBase64: String,
    ): String {
        return """<meta provider="${kind.providerTag}">$payloadBase64</meta>"""
    }

    fun extractGeminiThoughtSignature(content: String): String? {
        return extractGeminiThoughtSignatures(content).lastOrNull()
    }

    fun extractGeminiThoughtSignatures(content: String): List<String> {
        return extractProviderReplayMetadataPayloads(
            content,
            ProviderReplayMetadataKind.GEMINI_THOUGHT_SIGNATURE,
        )
    }

    fun extractOpenAiResponsesReasoningPayloads(content: String): List<String> {
        return extractProviderReplayMetadataPayloads(
            content,
            ProviderReplayMetadataKind.OPENAI_RESPONSES_REASONING,
        )
    }

    fun extractGeminiContentPartsPayloads(content: String): List<String> {
        return extractProviderReplayMetadataPayloads(
            content,
            ProviderReplayMetadataKind.GEMINI_CONTENT_PARTS,
        )
    }

    fun extractAnthropicContentBlocksPayloads(content: String): List<String> {
        return extractProviderReplayMetadataPayloads(
            content,
            ProviderReplayMetadataKind.ANTHROPIC_CONTENT_BLOCKS,
        )
    }

    private fun extractProviderReplayMetadataPayloads(
        content: String,
        kind: ProviderReplayMetadataKind,
    ): List<String> {
        return metaTag.findAll(content)
            .mapNotNull { match ->
                val tagContent = match.value
                val provider = extractMetaProvider(tagContent)
                if (!provider.equals(kind.providerTag, ignoreCase = true)) {
                    return@mapNotNull null
                }
                metaBodyRegex.find(tagContent)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            }
            .toList()
    }

    fun removeGeminiThoughtSignatureMeta(content: String): String {
        return removeProviderReplayMetadata(
            content,
            ProviderReplayMetadataKind.GEMINI_THOUGHT_SIGNATURE,
        )
    }

    fun removeOpenAiResponsesReasoningMeta(content: String): String {
        return removeProviderReplayMetadata(
            content,
            ProviderReplayMetadataKind.OPENAI_RESPONSES_REASONING,
        )
    }

    fun removeGeminiContentPartsMeta(content: String): String {
        return removeProviderReplayMetadata(
            content,
            ProviderReplayMetadataKind.GEMINI_CONTENT_PARTS,
        )
    }

    fun removeAnthropicContentBlocksMeta(content: String): String {
        return removeProviderReplayMetadata(
            content,
            ProviderReplayMetadataKind.ANTHROPIC_CONTENT_BLOCKS,
        )
    }

    fun removeProviderReplayMetadata(
        content: String,
        kind: ProviderReplayMetadataKind,
    ): String {
        var removed = false
        val result = metaTag.replace(content) { match ->
            val provider = extractMetaProvider(match.value)
            if (provider.equals(kind.providerTag, ignoreCase = true)) {
                removed = true
                ""
            } else {
                match.value
            }
        }
        return if (removed) result.trimEnd() else result
    }

    private fun extractMetaProvider(metaTagContent: String): String? {
        return metaProviderAttrRegex
            .find(metaTagContent.substringBefore('>'))
            ?.groupValues
            ?.getOrNull(1)
    }

    private fun generateRandomTagCode(length: Int = 4): String {
        return buildString(length) {
            repeat(length) {
                append(randomTagCodeChars[randomTagCodeSource.nextInt(randomTagCodeChars.length)])
            }
        }
    }
}
