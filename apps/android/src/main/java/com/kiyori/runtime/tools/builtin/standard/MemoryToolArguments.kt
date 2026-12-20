package com.kiyori.runtime.tools.builtin.standard

import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.kiyori.runtime.config.MemoryToolPrompts

/** Validate package and direct calls alike, before touching storage or reserving a snapshot. */
internal object MemoryToolArguments {
    private val flags = setOf(
        "pinned", "pinned_only", "archived", "valid_only", "include_archived", "include_links",
        "archive_superseded", "ai_enabled", "reinforce", "preview", "reopen",
    )
    private val unitValues = setOf("weight", "importance", "credibility", "min_importance", "min_credibility")
    private val locations = setOf(
        "uuid", "title", "old_title", "new_title", "source_title", "target_title", "source_uuid",
        "target_uuid", "supersedes_uuid", "link_type", "new_link_type", "chunk_range", "query",
    )
    private val updates = setOf(
        "new_title", "content", "content_type", "source", "credibility", "importance", "folder_path",
        "tags", "category", "pinned", "archived", "ai_enabled", "valid_from", "valid_until",
    )

    fun validate(input: AITool): AITool {
        if (input.name == "update_user_preferences" || input.name == "update_user_profile") return input
        val fields = MemoryToolPrompts.english.byName[input.name]?.parametersStructured ?: return input
        val accepted = fields.associateBy { it.name }
        if (input.name == "get_memory_by_title") {
            val selectors = input.parameters.count { it.name == "chunk_index" || it.name == "chunk_range" || it.name == "query" }
            require(selectors <= 1) { "Specify only one of chunk_index, chunk_range, or query." }
        }
        val seen = mutableSetOf<String>()
        val params = input.parameters.map { field ->
            // Normalize historical spellings before checking duplicates or required fields.
            val name = when {
                input.name == "update_memory" && field.name == "new_content" -> "content"
                input.name == "memory_folders" && field.name == "folder_path" -> "path"
                else -> field.name
            }
            require(seen.add(name)) { "Duplicate parameter: $name" }
            require(name in accepted || name == "caller_card_id" ||
                (input.name == "query_memory" && name == "include_archived")) {
                "Unsupported parameter for ${input.name}: $name"
            }
            val raw = field.value.trim()
            val value = when (name) {
                "library_kind", "action", "sort_by", "visibility" -> raw.lowercase().also {
                    require(it in accepted.getValue(name).enumValues.orEmpty()) { "Invalid $name. Use ${accepted.getValue(name).enumValues}" }
                }
                "start_time", "end_time", "as_of" -> {
                    // Resolve local boundaries once. Only as_of also accepts a positive epoch value.
                    require(name == "as_of" || raw.toLongOrNull() == null) { "$name requires a local date or minute" }
                    requireNotNull(MemoryCognitivePolicy.parseTemporalBound(raw, isEnd = name != "start_time")) {
                        "$name requires YYYY-MM-DD or YYYY-MM-DD HH:mm"
                    }.toString()
                }
                "threshold" -> raw.also {
                    require(it.toDoubleOrNull()?.let { number -> number.isFinite() && number >= 0.0 } == true) {
                        "threshold must be a finite non-negative number"
                    }
                }
                "source", "content_type" -> raw.also { require(it.isNotEmpty()) { "$name cannot be blank" } }
                in flags -> raw.lowercase().also { require(it == "true" || it == "false") { "$name must be true or false" } }
                in unitValues -> raw.also {
                    val number = it.toDoubleOrNull()
                    require(number != null && number.isFinite() && number in 0.0..1.0) { "$name must be a finite number in [0, 1]" }
                }
                in locations -> raw.also { require(it.isNotEmpty()) { "$name cannot be empty" } }
                "limit" -> raw.also {
                    val max = if (input.name == "query_memory_links") 200 else 100
                    require(it.toIntOrNull()?.let { n -> n in 1..max } == true) { "limit must be an integer in 1..$max" }
                }
                "link_id" -> raw.also { require((it.toLongOrNull() ?: 0) > 0) { "link_id must be a positive integer" } }
                "chunk_index", "char_budget" -> raw.also { require((it.toIntOrNull() ?: 0) > 0) { "$name must be a positive integer" } }
                "expected_revision", "offset" -> raw.also { require((it.toIntOrNull() ?: -1) >= 0) { "$name must be a non-negative integer" } }
                "phase" -> raw.lowercase().also { require(it in MemoryDiaryPolicy.phases) { "Invalid phase. Use ${MemoryDiaryPolicy.phases}" } }
                "category" -> raw.lowercase().also { require(it in MemoryLibraryPolicy.categories) { "Invalid category. Use ${MemoryLibraryPolicy.categories}" } }
                "snapshot_id" -> raw.also { require(it.length <= 128 && it.none(Char::isISOControl)) { "snapshot_id must be at most 128 printable characters" } }
                else -> field.value
            }
            field.copy(name = name, value = value)
        }
        fun value(key: String) = params.find { it.name == key }?.value
        fields.filter { it.required }.forEach { parameter ->
            require(parameter.name in seen) { "Missing required parameter: ${parameter.name}" }
        }
        when (input.name) {
            "query_memory" -> {
                require("visibility" !in seen || "include_archived" !in seen) {
                    "Do not combine visibility with include_archived"
                }
                val start = value("start_time")?.toLong()
                val end = value("end_time")?.toLong()
                require(start == null || end == null || start <= end) { "start_time must be <= end_time" }
                val query = value("query")
                val isIssuedSnapshotResume = MemoryQueryCursors.isIssuedCursor(value("snapshot_id"))
                if (query == null && !isIssuedSnapshotResume) {
                    val hasFilter = value("folder_path")?.any { !it.isWhitespace() && it != '/' && it != '\\' } == true || value("category") != null ||
                        value("library_kind")?.let { it != "all" } == true ||
                        value("tags")?.split(',')?.any { it.isNotBlank() } == true ||
                        value("pinned_only") == "true" || value("valid_only") == "true" ||
                        start != null || end != null || value("as_of") != null ||
                        (value("min_importance")?.toFloat() ?: 0f) > 0f ||
                        (value("min_credibility")?.toFloat() ?: 0f) > 0f || value("visibility") == "archived"
                    require(hasFilter) { "Supply a query, a filter, or * to browse." }
                }
                require((query != null && query != "*") || (value("threshold")?.toDouble() ?: 0.0) == 0.0) {
                    "threshold requires a scored text query."
                }
            }
            "create_memory" -> {
                require(value("title")?.isNotBlank() == true) { "title cannot be blank" }
                require(value("content")?.isNotBlank() == true) { "content cannot be blank" }
                if ("phase" in seen) {
                    require(value("library_kind") == MemoryLibraryPolicy.DIARY) {
                        "Opening phase is for diary only. Use ${MemoryDiaryPolicy.appendablePhases}"
                    }
                    require(value("phase") in MemoryDiaryPolicy.appendablePhases) {
                        "Opening phase for a new diary cannot be '${value("phase")}'. Use ${MemoryDiaryPolicy.appendablePhases}"
                    }
                }
                require("archive_superseded" !in seen || "supersedes_uuid" in seen) { "archive_superseded requires supersedes_uuid" }
            }
            "append_diary" -> {
                require(value("phase") != MemoryDiaryPolicy.CLOSED || value("reopen") != "true") {
                    "reopen=true requires a new non-closed phase"
                }
            }
            "memory_folders" -> {
                val action = value("action") ?: "list"
                require("target_path" !in seen || action == "rename") { "target_path requires rename" }
                require("path" !in seen || action != "list") { "Use action=stats with path or list all folders" }
            }
            "update_memory" -> require(seen.any { it in updates } || value("reinforce") == "true") {
                "Supply a changed field or reinforce=true. Use content for the new body."
            }
            "get_memory_by_title" -> require("limit" !in seen || "query" in seen) { "limit is only used with query" }
            "update_memory_link" -> require("weight" in seen || "new_link_type" in seen || "description" in seen) {
                "Supply new_link_type, weight or description"
            }
        }
        return input.copy(parameters = params)
    }
}
