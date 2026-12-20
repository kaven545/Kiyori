package com.kiyori.runtime.extensions.plugins.memory

import android.content.Context
import androidx.annotation.StringRes
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AITool

/** The permission prompt and chat trace must distinguish inspection from a destructive action. */
internal object MemoryToolPresentation {
    @StringRes
    fun title(rawName: String, field: (String) -> String? = { null }): Int? {
        fun value(name: String) = field(name)?.trim()?.lowercase()
        return when (rawName.trim().removePrefix("extended_memory_tools:")) {
            "query_memory" -> R.string.memory_tool_query
            "get_memory_by_title" -> R.string.memory_tool_read
            "create_memory" -> when (value("library_kind")) {
                "diary" -> R.string.library_new_diary
                "knowledge" -> R.string.memory_tool_add_knowledge
                else -> R.string.library_new_memory
            }
            "update_memory" -> when {
                value("ai_enabled") == "false" -> R.string.memory_tool_disable
                value("archived") == "true" -> R.string.memory_tool_archive
                value("archived") == "false" -> R.string.memory_tool_restore
                else -> R.string.memory_tool_update
            }
            "delete_memory" -> if (value("preview") == "true") R.string.memory_tool_preview else R.string.memory_tool_delete
            "append_diary" -> when {
                value("phase") == "closed" -> R.string.library_diary_close
                value("reopen") == "true" -> R.string.memory_tool_reopen
                else -> R.string.memory_tool_append
            }
            "move_memory" -> R.string.memory_tool_move
            "memory_folders" -> when (value("action")) {
                "stats" -> R.string.memory_tool_stats
                "create" -> R.string.memory_tool_folder_create
                "rename" -> R.string.memory_tool_folder_rename
                "delete" -> R.string.memory_tool_folder_delete
                else -> R.string.memory_tool_folders
            }
            "link_memories" -> R.string.memory_tool_link
            "query_memory_links" -> R.string.memory_tool_links
            "update_memory_link" -> R.string.memory_tool_update_link
            "delete_memory_link" -> R.string.memory_tool_unlink
            else -> null
        }
    }

    fun describe(context: Context, tool: AITool): String {
        fun value(key: String) = tool.parameters.firstOrNull { it.name == key }?.value?.trim()
        fun location(key: String) = value(key)?.ifEmpty { context.getString(R.string.library_folder_root) }
        val label = context.getString(requireNotNull(title(tool.name, ::value)))
        val target = when (tool.name) {
            "query_memory" -> value("query")?.take(120)
            "memory_folders" -> listOfNotNull(location("path"), location("target_path")).joinToString(" → ")
            "move_memory" -> listOfNotNull(
                value("uuids") ?: value("titles") ?: location("source_folder_path"), location("target_folder_path"),
            ).joinToString(" → ")
            "link_memories", "query_memory_links", "update_memory_link", "delete_memory_link" ->
                value("link_id")?.let { "#$it" } ?: listOfNotNull(
                    value("source_uuid") ?: value("source_title"), value("target_uuid") ?: value("target_title"),
                ).joinToString(" → ")
            "update_memory" -> listOfNotNull(value("uuid") ?: value("old_title"), value("new_title")).joinToString(" → ")
            else -> value("uuids") ?: value("uuid") ?: value("title")
        }
        return if (target.isNullOrBlank()) label else "$label · $target"
    }
}
