package com.kiyori.runtime.tools

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.platform.storage.ArtifactPathRules
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser
import com.kiyori.platform.util.prefixWithin
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 完整审计保留原始结果；对话交付只保存一次有界投影，不重新执行工具。 */
internal object ToolResponseBudget {
    suspend fun project(context: Context, result: ToolResult, chatId: String?): ToolResult = withContext(Dispatchers.IO) {
        bound(result) { text ->
            val root = File(ArtifactStorageAccess.root(context, "android", chatId))
            val file = ArtifactPathRules.reserveCategorizedFile(root, "tool-results", "result-${java.util.UUID.randomUUID()}.txt")
            try {
                file.writeText(text, Charsets.UTF_8)
                file.absolutePath
            } catch (error: Exception) {
                if (!file.delete()) error.addSuppressed(java.io.IOException("Cannot remove incomplete tool output"))
                throw error
            }
        }
    }

    internal fun bound(result: ToolResult, save: (String) -> String): ToolResult {
        val text = result.result.toString()
        val error = result.error.orEmpty()
        val budget = ToolExecutionLimits.MAX_INLINE_TOOL_RESPONSE_CHARS
        if (text.length <= budget - error.length) return result
        val full = if (error.isBlank()) text else "Error: $error\n\n$text"
        val media = MediaLinkParser.extractAttachmentTags(text)
        val location = try {
            val path = save(full)
            if (path.length <= budget / 2) "[Full tool output]($path)"
            else "Full tool output saved. Path too long for inline display."
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // 原操作可能已写入；保存诊断失败不能谎报原操作未执行，也不能静默丢弃正文。
            "Full tool output could not be saved (${failure.javaClass.simpleName}); original retained in conversation audit."
        }
        // 预览不能截断标签后再追加第二份。正文、错误和附件共用同一总预算。
        // 只保留能完整交付的有序前缀，超出时明确报告数量，原始结果仍由审计持有。
        val boundedError = result.error?.prefixWithin(1000)
        val preview = MediaLinkParser.removeAttachmentLinks(full).prefixWithin(ToolExecutionLimits.TOOL_RESPONSE_PREVIEW_CHARS)
        val inline = buildString {
            append(location).append('\n')
            append("characters=${full.length}; inline_budget=$budget UTF-16 characters; raw_saved=true (parse saved file directly via python/grep; read_file truncates >32KB)\n---\n")
            append(preview).append('…')
            val remaining = budget - boundedError.orEmpty().length
            for ((index, tag) in media.withIndex()) {
                val link = MediaLinkParser.attachmentMarkup(tag)
                val count = media.size - index
                val notice = "\n[attachments omitted: $count]"
                val reserve = if (count > 1) notice.length else 0
                if (link.length > remaining - length - 1 - reserve) {
                    append(notice)
                    break
                }
                append('\n').append(link)
            }
        }
        return result.copy(result = StringResultData(inline), error = boundedError)
    }
}
