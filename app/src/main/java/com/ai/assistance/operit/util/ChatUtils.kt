package com.ai.assistance.operit.util

import com.ai.assistance.operit.api.chat.llmprovider.ProviderReplayMetadataKind
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.withContent

/** Utility functions for chat message handling */
object ChatUtils {
    // 历史预览和记忆处理会逐条调用；共享编译结果，避免长会话重复进入 ICU 编译路径。
    private val markupOptions = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val thinkingBlock = Regex("<think(?:ing)?>.*?(?:</think(?:ing)?>|\\z)", markupOptions)
    private val closedThinkingBlock = Regex("<think(?:ing)?>(.*?)</think(?:ing)?>", markupOptions)
    private val searchBlock = Regex("<search(?:\\s[^>]*|)>.*?(?:</search>|\\z)", markupOptions)

    fun stripGeminiThoughtSignatureMeta(content: String): String {
        return ChatMarkupRegex.removeGeminiThoughtSignatureMeta(content)
    }

    fun stripGeminiThoughtSignatureMeta(messages: List<Pair<String, String>>): List<Pair<String, String>> {
        return messages.map { (role, content) ->
            role to stripGeminiThoughtSignatureMeta(content)
        }
    }

    fun stripGeminiThoughtSignatureMetaTurns(messages: List<PromptTurn>): List<PromptTurn> {
        return messages.map { turn ->
            turn.withContent(stripGeminiThoughtSignatureMeta(turn.content))
        }
    }

    fun stripOpenAiResponsesReasoningMeta(content: String): String {
        return ChatMarkupRegex.removeOpenAiResponsesReasoningMeta(content)
    }

    fun stripOpenAiResponsesReasoningMetaTurns(messages: List<PromptTurn>): List<PromptTurn> {
        return messages.map { turn ->
            turn.withContent(stripOpenAiResponsesReasoningMeta(turn.content))
        }
    }

    fun stripAnthropicContentBlocksMeta(content: String): String {
        return ChatMarkupRegex.removeAnthropicContentBlocksMeta(content)
    }

    fun stripProviderReplayMetadata(
        content: String,
        retainedKinds: Set<ProviderReplayMetadataKind>,
    ): String {
        return ProviderReplayMetadataKind.entries.fold(content) { current, kind ->
            if (kind in retainedKinds) {
                current
            } else {
                ChatMarkupRegex.removeProviderReplayMetadata(current, kind)
            }
        }
    }

    fun stripProviderReplayMetadataTurns(
        messages: List<PromptTurn>,
        retainedKinds: Set<ProviderReplayMetadataKind>,
    ): List<PromptTurn> {
        return messages.map { turn ->
            turn.withContent(
                stripProviderReplayMetadata(
                    content = turn.content,
                    retainedKinds = retainedKinds,
                )
            )
        }
    }

    fun isGeminiProviderModel(providerModel: String): Boolean {
        return when (providerModel.substringBefore(":").uppercase()) {
            "GOOGLE", "GEMINI_GENERIC" -> true
            else -> false
        }
    }

    fun isOpenAIResponsesProviderModel(providerModel: String): Boolean {
        return providerModel.substringBefore(":").uppercase() == "OPENAI_RESPONSES"
    }

    /** 过滤掉内容中的思考部分和搜索来源 移除<think></think>、<thinking></thinking>和<search></search>标签及其中的内容，并处理未闭合的情况 */
    fun removeThinkingContent(content: String): String {
        if ('<' !in content) return content.trim()
        return content.replace(thinkingBlock, "").replace(searchBlock, "").trim()
    }

    /**
     * 提取think标签内的内容（用于DeepSeek的reasoning_content）
     * @param content 包含think标签的内容
     * @return Pair(移除think标签后的内容, think标签内的内容)
     */
    fun extractThinkingContent(content: String): Pair<String, String> {
        if ('<' !in content) return content.trim() to ""
        val thinkMatches = closedThinkingBlock.findAll(content)
        
        // 收集所有think标签内的内容
        val thinkingContent = thinkMatches.joinToString("\n") { it.groupValues[1].trim() }
        
        // 移除think标签和search标签
        val contentWithoutThink = content
            .replace(closedThinkingBlock, "")
            .replace(searchBlock, "")
            .trim()
        
        return Pair(contentWithoutThink, thinkingContent)
    }

    /**
     * 估算给定文本的token数量
     * @param text 要估算token的文本
     * @return 估算的token数量
     */
    fun estimateTokenCount(text: String): Int {
        // 简单估算：中文每个字约1.5个token，英文每4个字符约1个token
        val chineseCharCount = text.count { it.code in 0x4E00..0x9FFF }
        val otherCharCount = text.length - chineseCharCount
        return (chineseCharCount * 1.5 + otherCharCount * 0.25).toInt()
    }

    /**
     * 从 AI 响应中提取 JSON 对象部分
     * AI 可能会在 JSON 前后添加说明文字或使用 ```json 代码块，需要提取出纯净的 JSON
     */
    fun extractJson(response: String): String {
        var text = response.trim()
        
        // 处理 markdown 代码块格式 ```json ... ```
        if (text.startsWith("```")) {
            val lines = text.lines()
            text = lines.drop(1).dropLast(1).joinToString("\n").trim()
        }
        
        // 寻找第一个 { 和最后一个 }
        val firstBrace = text.indexOf('{')
        val lastBrace = text.lastIndexOf('}')
        
        return if (firstBrace != -1 && lastBrace != -1 && firstBrace < lastBrace) {
            text.substring(firstBrace, lastBrace + 1)
        } else {
            // 如果没找到完整的 JSON 结构，返回原始字符串
            text
        }
    }

    /**
     * 从 AI 响应中提取 JSON 数组部分
     * AI 可能会在 JSON 前后添加说明文字或使用 ```json 代码块，需要提取出纯净的 JSON
     */
    fun extractJsonArray(response: String): String {
        var text = response.trim()
        
        // 处理 markdown 代码块格式 ```json ... ```
        if (text.startsWith("```")) {
            val lines = text.lines()
            text = lines.drop(1).dropLast(1).joinToString("\n").trim()
        }
        
        // 寻找第一个 [ 和最后一个 ]
        val firstBracket = text.indexOf('[')
        val lastBracket = text.lastIndexOf(']')
        
        return if (firstBracket != -1 && lastBracket != -1 && firstBracket < lastBracket) {
            text.substring(firstBracket, lastBracket + 1)
        } else {
            // 如果没找到完整的 JSON 结构，返回原始字符串
            text
        }
    }
}
