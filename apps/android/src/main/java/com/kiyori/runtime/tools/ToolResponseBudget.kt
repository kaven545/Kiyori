package com.kiyori.runtime.tools

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.platform.storage.ArtifactPathRules
import com.kiyori.runtime.api.chat.llmprovider.MediaLinkParser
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
        if (text.length + error.length <= ToolExecutionLimits.MAX_INLINE_TOOL_RESPONSE_CHARS) return result
        val full = if (error.isBlank()) text else "Error: $error\n\n$text"
        val media = MediaLinkParser.extractAttachmentTags(text).joinToString("\n", transform = MediaLinkParser::attachmentMarkup)
        val location = try {
            "[Full tool output](${save(full)})"
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // 原操作可能已写入；保存诊断失败不能谎报原操作未执行，也不能静默丢弃正文。
            "Full tool output could not be saved (${failure.javaClass.simpleName}); original retained in conversation audit."
        }
        return result.copy(
            result = StringResultData("$location\ncharacters=${full.length}; inline_budget=${ToolExecutionLimits.MAX_INLINE_TOOL_RESPONSE_CHARS} UTF-16 characters\n---\n${full.take(ToolExecutionLimits.TOOL_RESPONSE_PREVIEW_CHARS)}…\n$media"),
            error = result.error?.take(1000),
        )
    }
}
