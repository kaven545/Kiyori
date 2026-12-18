package com.kiyori.integration.externalchat

import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.platform.util.stream.Stream
import com.kiyori.platform.util.stream.StreamGroup
import com.kiyori.platform.util.stream.plugins.StreamPlugin
import com.kiyori.platform.util.stream.plugins.StreamXmlPlugin
import com.kiyori.platform.util.stream.splitBy
import com.kiyori.platform.util.stream.stream
import com.kiyori.platform.util.stream.stream as charStream

object ExternalChatResponseSanitizer {

    private const val TEXT_BATCH_FLUSH_SIZE = 32

    /**
     * EXT-09：剥离 `<status>` / `<tool>` / `<tool_result>` 时严格保真普通正文的代码缩进、
     * YAML/列表缩进及 Markdown 行尾双空格；无任何被剥离标签的输入逐字符原样返回。
     */
    suspend fun sanitize(content: String?, returnToolStatus: Boolean): String? {
        val raw = content?.takeIf { it.isNotBlank() } ?: return null
        if (returnToolStatus) {
            return raw
        }

        val sanitized = StringBuilder()
        var strippedAnyTag = false
        collectSanitizedGroups(
            groups = raw.charStream().splitBy(listOf(StreamXmlPlugin())),
            onStrippedTag = { strippedAnyTag = true },
        ) { chunk ->
            sanitized.append(chunk)
        }
        val result = sanitized.toString()
        if (!strippedAnyTag) {
            return result.takeIf { it.isNotBlank() }
        }
        return collapseStrippedTagBoundaries(result)
    }

    fun sanitizeStream(rawStream: Stream<String>, returnToolStatus: Boolean): Stream<String> {
        if (returnToolStatus) {
            return rawStream
        }

        return stream {
            collectSanitizedGroups(rawStream.splitBy(listOf(StreamXmlPlugin()))) { chunk ->
                emit(chunk)
            }
        }
    }

    private suspend fun collectSanitizedGroups(
        groups: Stream<StreamGroup<StreamPlugin?>>,
        onStrippedTag: () -> Unit = {},
        emitChunk: suspend (String) -> Unit
    ) {
        groups.collect { group ->
            when (val tag = group.tag) {
                is StreamXmlPlugin -> {
                    val xmlContent = StringBuilder()
                    group.stream.collect { piece -> xmlContent.append(piece) }
                    val xml = xmlContent.toString()
                    if (!shouldStripXmlGroup(xml)) {
                        emitChunk(xml)
                    } else {
                        onStrippedTag()
                    }
                }

                null -> {
                    val textBuffer = StringBuilder()

                    suspend fun flushTextBuffer() {
                        if (textBuffer.isNotEmpty()) {
                            emitChunk(textBuffer.toString())
                            textBuffer.clear()
                        }
                    }

                    group.stream.collect { piece ->
                        textBuffer.append(piece)
                        val lastChar = piece.lastOrNull()
                        if (
                            textBuffer.length >= TEXT_BATCH_FLUSH_SIZE ||
                                lastChar == '\n' ||
                                lastChar == '\r' ||
                                isNaturalFlushBoundary(lastChar)
                        ) {
                            flushTextBuffer()
                        }
                    }
                    flushTextBuffer()
                }

                else -> {
                    group.stream.collect { piece -> emitChunk(piece) }
                }
            }
        }
    }

    private fun shouldStripXmlGroup(xml: String): Boolean {
        val normalizedTagName =
            ChatMarkupRegex.normalizeToolLikeTagName(ChatMarkupRegex.extractOpeningTagName(xml))
        return normalizedTagName == "status" ||
            normalizedTagName == "tool" ||
            normalizedTagName == "tool_result"
    }

    /**
     * 仅在确实剥离了工具/状态 XML 节点时，清理被删除节点留下的首尾孤立换行与 3 个以上连续空行；
     * 绝不删除普通正文中的行首缩进（空格/制表符）或行尾双空格换行。
     */
    private fun collapseStrippedTagBoundaries(content: String): String? {
        val normalized = content
            .replace(Regex("(\r?\n){3,}"), "\n\n")
            .trim('\r', '\n')
        return normalized.takeIf { it.isNotBlank() }
    }

    private fun isNaturalFlushBoundary(lastChar: Char?): Boolean {
        return lastChar in
            setOf('。', '，', '！', '？', '；', '：', '.', ',', '!', '?', ';', ':')
    }
}
