package com.kiyori.runtime.tools

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

data class ToolProgressEvent(
    val toolName: String,
    val progress: Float,
    val message: String = "",
    val priority: Int = 0,
    val level: Int = 0,
    val chatId: String? = null,
    val ownerId: String? = null,
)

/**
 * GROUP-10：按 chatId 隔离的工具进度总线，所有更新走原子 CAS（`MutableStateFlow.update`），
 * 防止并发会话之间互相覆盖或被另一会话的状态重置误清。
 */
object ToolProgressBus {
    const val SUMMARY_PROGRESS_TOOL_NAME: String = "__SUMMARY__"
    private const val GLOBAL_BUCKET_KEY: String = "__GLOBAL__"

    private val _progressByChatId = MutableStateFlow<Map<String, ToolProgressEvent>>(emptyMap())
    val progressByChatId: StateFlow<Map<String, ToolProgressEvent>> = _progressByChatId.asStateFlow()

    // 兼容旧全局订阅方：投影最新一次写入的全局或当前活跃事件。
    private val _progress = MutableStateFlow<ToolProgressEvent?>(null)
    val progress: StateFlow<ToolProgressEvent?> = _progress.asStateFlow()

    private fun bucketKey(chatId: String?): String =
        chatId?.takeIf { it.isNotBlank() } ?: GLOBAL_BUCKET_KEY

    private fun resolveChatId(explicitChatId: String?): String? =
        explicitChatId?.takeIf { it.isNotBlank() } ?: ArtifactStorageAccess.currentChatId()?.takeIf { it.isNotBlank() }

    private fun priorityForTool(toolName: String): Int {
        return when (toolName) {
            SUMMARY_PROGRESS_TOOL_NAME -> 1000
            "grep_context" -> 100
            "grep_code" -> 10
            "find_files" -> 5
            else -> 0
        }
    }

    fun progressForChat(chatId: String?): Flow<ToolProgressEvent?> {
        val normalized = chatId?.takeIf { it.isNotBlank() }
        return _progressByChatId
            .map { map ->
                if (normalized != null) {
                    map[normalized] ?: map[GLOBAL_BUCKET_KEY]
                } else {
                    map[GLOBAL_BUCKET_KEY]
                }
            }
            .distinctUntilChanged()
    }

    fun getProgressForChat(chatId: String?): ToolProgressEvent? {
        val map = _progressByChatId.value
        val normalized = chatId?.takeIf { it.isNotBlank() }
        return if (normalized != null) map[normalized] ?: map[GLOBAL_BUCKET_KEY] else map[GLOBAL_BUCKET_KEY]
    }

    fun update(
        toolName: String,
        progress: Float,
        message: String = "",
        chatId: String? = null,
        ownerId: String? = null,
    ) {
        update(
            toolName = toolName,
            progress = progress,
            message = message,
            priority = priorityForTool(toolName),
            level = 0,
            chatId = chatId,
            ownerId = ownerId,
        )
    }

    fun update(
        toolName: String,
        progress: Float,
        message: String = "",
        priority: Int,
        level: Int = 0,
        chatId: String? = null,
        ownerId: String? = null,
    ) {
        val resolvedChatId = resolveChatId(chatId)
        val key = bucketKey(resolvedChatId)
        val next = ToolProgressEvent(
            toolName = toolName,
            progress = progress,
            message = message,
            priority = priority,
            level = level,
            chatId = resolvedChatId,
            ownerId = ownerId,
        )

        var applied = false
        _progressByChatId.update { currentMap ->
            val current = currentMap[key]
            val shouldReplace =
                current == null ||
                    (current.toolName == next.toolName && (current.ownerId == null || next.ownerId == null || current.ownerId == next.ownerId)) ||
                    current.progress >= 1f ||
                    next.priority > current.priority ||
                    (next.priority == current.priority && next.level >= current.level)
            if (shouldReplace) {
                applied = true
                currentMap + (key to next)
            } else {
                currentMap
            }
        }
        if (applied) {
            _progress.value = next
        }
    }

    fun clearForChat(chatId: String?, ownerToolName: String? = null, ownerId: String? = null) {
        val key = bucketKey(chatId)
        _progressByChatId.update { currentMap ->
            val existing = currentMap[key] ?: return@update currentMap
            if (ownerToolName != null && existing.toolName != ownerToolName) return@update currentMap
            if (ownerId != null && existing.ownerId != null && existing.ownerId != ownerId) return@update currentMap
            currentMap - key
        }
        val latest = _progressByChatId.value[GLOBAL_BUCKET_KEY] ?: _progressByChatId.value.values.lastOrNull()
        _progress.value = latest
    }

    fun clear() {
        val currentChatId = ArtifactStorageAccess.currentChatId()?.takeIf { it.isNotBlank() }
        if (currentChatId != null) {
            clearForChat(currentChatId)
        } else {
            clearForChat(null)
        }
    }

    fun clearAll() {
        _progressByChatId.value = emptyMap()
        _progress.value = null
    }
}
