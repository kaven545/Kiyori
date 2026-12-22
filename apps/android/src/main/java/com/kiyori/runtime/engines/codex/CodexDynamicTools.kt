package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.AdmittedRun
import org.json.JSONArray
import org.json.JSONObject

/**
 * Dynamic tool catalog exposed to Codex under the `kiyori` namespace.
 * Declarations never grant access on their own: every invocation is gated by
 * the session's enabled capability groups, permission preset, and Kiyori's ToolPermissionSystem.
 */
object CodexDynamicTools {
    const val SCHEMA_VERSION = 2

    data class FieldSpec(
        val name: String,
        val type: String = "string",
        val required: Boolean = true,
        val maxLen: Int = 512,
        val enumValues: Set<String>? = null,
    )

    data class Spec(
        val name: String,
        val group: String,
        val displayTitle: String,
        val help: String,
        val isMutating: Boolean,
        val fields: List<FieldSpec>,
    )

    private val specs: Map<String, Spec> = linkedMapOf(
        // --- Legacy selection-scoped tools (kept for backward compatibility with existing threads) ---
        "kiyori_memory" to Spec(
            name = "kiyori_memory",
            group = "memory",
            displayTitle = "检索记忆库",
            help = "Search AI-visible notes in the active Kiyori memory space (semantic + title match).",
            isMutating = false,
            fields = listOf(FieldSpec("query", maxLen = 512)),
        ),
        "kiyori_memory_save" to Spec(
            name = "kiyori_memory_save",
            group = "memory",
            displayTitle = "写入记忆库",
            help = "Save a concise structured note into the active Kiyori memory space.",
            isMutating = true,
            fields = listOf(
                FieldSpec("title", maxLen = 200),
                FieldSpec("content", maxLen = 8000),
            ),
        ),
        "kiyori_image" to Spec(
            name = "kiyori_image",
            group = "image",
            displayTitle = "生成图片",
            help = "Generate one image using the explicitly configured Kiyori image provider and display it inline.",
            isMutating = true,
            fields = listOf(
                FieldSpec("prompt", maxLen = 4000, required = true),
                FieldSpec(
                    name = "size",
                    required = false,
                    maxLen = 32,
                    enumValues = setOf("auto", "1024x1024", "1536x1024", "1024x1536"),
                ),
                FieldSpec(
                    name = "aspect_ratio",
                    required = false,
                    maxLen = 16,
                    enumValues = setOf("1:1", "16:9", "9:16", "4:3", "3:4", "3:2", "2:3"),
                ),
                FieldSpec(
                    name = "quality",
                    required = false,
                    maxLen = 16,
                    enumValues = setOf("auto", "low", "medium", "high"),
                ),
            ),
        ),
        "kiyori_list_selection" to Spec(
            name = "kiyori_list_selection",
            group = "files",
            displayTitle = "列出已选文件",
            help = "List file references explicitly selected for this conversation.",
            isMutating = false,
            fields = emptyList(),
        ),
        "kiyori_read_selection" to Spec(
            name = "kiyori_read_selection",
            group = "files",
            displayTitle = "读取已选文件",
            help = "Read a slice of an approved file using its current sha256.",
            isMutating = false,
            fields = listOf(
                FieldSpec("fileRef", maxLen = 256),
                FieldSpec("expectedDigest", maxLen = 256),
                FieldSpec("startLine", type = "integer"),
                FieldSpec("lineCount", type = "integer"),
            ),
        ),
        "kiyori_propose_patch" to Spec(
            name = "kiyori_propose_patch",
            group = "files",
            displayTitle = "提议文件补丁",
            help = "Propose complete replacement text in patch for explicit review. Does not write.",
            isMutating = true,
            fields = listOf(
                FieldSpec("fileRef", maxLen = 256),
                FieldSpec("baseDigest", maxLen = 256),
                FieldSpec("patch", maxLen = 96_000),
                FieldSpec("explanation", maxLen = 1000),
            ),
        ),
        "kiyori_get_patch_status" to Spec(
            name = "kiyori_get_patch_status",
            group = "files",
            displayTitle = "查询补丁状态",
            help = "Read the review state of a proposal for this selection.",
            isMutating = false,
            fields = listOf(FieldSpec("proposalRef", maxLen = 256)),
        ),
        // --- L0 Workspace & Project File Tools ---
        "kiyori_fs_list" to Spec(
            name = "kiyori_fs_list",
            group = "files",
            displayTitle = "列出工作区文件",
            help = "List files and directories inside the conversation's bound project/workspace folders.",
            isMutating = false,
            fields = listOf(
                FieldSpec("path", maxLen = 1024),
                FieldSpec("maxDepth", type = "integer"),
            ),
        ),
        "kiyori_fs_read" to Spec(
            name = "kiyori_fs_read",
            group = "files",
            displayTitle = "读取工作区文件",
            help = "Read a bounded line slice of a text file inside the bound project/workspace.",
            isMutating = false,
            fields = listOf(
                FieldSpec("path", maxLen = 1024),
                FieldSpec("startLine", type = "integer"),
                FieldSpec("lineCount", type = "integer"),
            ),
        ),
        "kiyori_fs_search" to Spec(
            name = "kiyori_fs_search",
            group = "files",
            displayTitle = "搜索工作区文本",
            help = "Search text across files inside the bound project/workspace.",
            isMutating = false,
            fields = listOf(
                FieldSpec("query", maxLen = 512),
                FieldSpec("path", maxLen = 1024),
            ),
        ),
        "kiyori_fs_edit" to Spec(
            name = "kiyori_fs_edit",
            group = "files",
            displayTitle = "编辑工作区文件",
            help = "Replace an exact target snippet in a bound workspace file (records undoable diff in Kiyori Changes tab).",
            isMutating = true,
            fields = listOf(
                FieldSpec("path", maxLen = 1024),
                FieldSpec("oldText", maxLen = 64_000),
                FieldSpec("newText", maxLen = 96_000),
                FieldSpec("explanation", maxLen = 1000),
            ),
        ),
        "kiyori_fs_write" to Spec(
            name = "kiyori_fs_write",
            group = "files",
            displayTitle = "写入工作区文件",
            help = "Create or overwrite a text file inside the bound workspace (records undoable diff in Kiyori Changes tab).",
            isMutating = true,
            fields = listOf(
                FieldSpec("path", maxLen = 1024),
                FieldSpec("content", maxLen = 96_000),
                FieldSpec("explanation", maxLen = 1000),
            ),
        ),
        "kiyori_fs_delete" to Spec(
            name = "kiyori_fs_delete",
            group = "files",
            displayTitle = "删除工作区文件",
            help = "Delete a file inside the bound workspace (subject to permission policy).",
            isMutating = true,
            fields = listOf(
                FieldSpec("path", maxLen = 1024),
                FieldSpec("explanation", maxLen = 500),
            ),
        ),
        // --- L0 Terminal / Linux Execution ---
        "kiyori_terminal_exec" to Spec(
            name = "kiyori_terminal_exec",
            group = "terminal",
            displayTitle = "终端命令执行",
            help = "Execute a shell/Python/Node/git command inside Kiyori's built-in Linux/Android terminal session.",
            isMutating = true,
            fields = listOf(
                FieldSpec("command", maxLen = 8000),
                FieldSpec("sessionName", maxLen = 128),
            ),
        ),
        // --- L0 Web Search & Shared Browser (separated permissions: web_search vs web_open) ---
        "kiyori_web_search" to Spec(
            name = "kiyori_web_search",
            group = "web_search",
            displayTitle = "Kiyori 联网搜索",
            help = "Search the web using the explicitly configured Kiyori search extension.",
            isMutating = false,
            fields = listOf(FieldSpec("query", maxLen = 512)),
        ),
        "kiyori_visit_web" to Spec(
            name = "kiyori_visit_web",
            group = "web_open",
            displayTitle = "读取指定网页",
            help = "Fetch and read a specific web page URL using Kiyori's shared browser runtime.",
            isMutating = false,
            fields = listOf(FieldSpec("url", maxLen = 2048)),
        ),
        // --- L0 Conversation Goal & Task Plan Sync ---
        "kiyori_plan_update" to Spec(
            name = "kiyori_plan_update",
            group = "plan",
            displayTitle = "同步任务计划",
            help = "Update the current conversation's Goal and checklist Tasks in Kiyori Workbench.",
            isMutating = true,
            fields = listOf(
                FieldSpec("goal", maxLen = 500),
                FieldSpec("tasksJson", maxLen = 16_000),
            ),
        ),
        // --- L1 Progressive Extension Discovery (scoped & paginated) ---
        "kiyori_list_extensions" to Spec(
            name = "kiyori_list_extensions",
            group = "extensions",
            displayTitle = "查询可用扩展",
            help = "List enabled and permitted Kiyori tools, MCP servers, Skills, and ToolPkg plugins with pagination.",
            isMutating = false,
            fields = listOf(
                FieldSpec("filter", maxLen = 128, required = true),
                FieldSpec("cursor", type = "integer", required = false),
                FieldSpec("limit", type = "integer", required = false),
            ),
        ),
        "kiyori_call_extension" to Spec(
            name = "kiyori_call_extension",
            group = "extensions",
            displayTitle = "调用已授权扩展",
            help = "Invoke an explicitly visible and allowed Kiyori tool, MCP tool, Skill, or ToolPkg package.",
            isMutating = true,
            fields = listOf(
                FieldSpec("toolName", maxLen = 256),
                FieldSpec("paramsJson", maxLen = 32_000),
            ),
        ),
    )

    fun allSpecs(): List<Spec> = specs.values.toList()

    fun specOf(name: String): Spec? = specs[name]

    fun groupOf(name: String): String? = specs[name]?.group

    private fun groupMatches(specGroup: String, enabledGroups: Set<String>): Boolean {
        if (specGroup in enabledGroups) return true
        // Legacy "web" group compatibility when callers pass "web" directly.
        if ((specGroup == "web_search" || specGroup == "web_open") && "web" in enabledGroups) return true
        return false
    }

    fun declarations(enabledGroups: Set<String>? = null, allowedIds: Set<String>? = null): JSONArray = JSONArray().apply {
        specs.forEach { (name, spec) ->
            if (allowedIds != null && name !in allowedIds) return@forEach
            if (enabledGroups != null && !groupMatches(spec.group, enabledGroups)) return@forEach
            val props = JSONObject()
            val required = JSONArray()
            spec.fields.forEach { field ->
                val propObj = JSONObject().put("type", field.type)
                field.enumValues?.let { enums ->
                    propObj.put("enum", JSONArray(enums.sorted()))
                }
                props.put(field.name, propObj)
                if (field.required) required.put(field.name)
            }
            put(
                JSONObject()
                    .put("namespace", "kiyori")
                    .put("name", name)
                    .put("description", spec.help)
                    .put("deferLoading", false)
                    .put(
                        "inputSchema",
                        JSONObject()
                            .put("type", "object")
                            .put("additionalProperties", false)
                            .put("properties", props)
                            .put("required", required),
                    ),
            )
        }
    }

    /**
     * Strictly validates required fields, optional fields, unknown extra keys, types, ranges,
     * and enum constraints without forcing optional fields to be present.
     */
    fun allowed(name: String, args: JSONObject, groups: Set<String>): Boolean {
        val spec = specs[name] ?: return false
        if (!groupMatches(spec.group, groups)) return false

        val fieldsByName = spec.fields.associateBy { it.name }
        val keys = args.keys()
        while (keys.hasNext()) {
            if (keys.next() !in fieldsByName) return false
        }

        val allowEmptyFields = setOf(
            "patch", "oldText", "newText", "content", "path", "filter",
            "sessionName", "goal", "tasksJson", "paramsJson",
        )

        return spec.fields.all { field ->
            val present = args.has(field.name) && !args.isNull(field.name)
            if (!present) {
                return@all !field.required
            }
            val value = args.opt(field.name)
            if (field.type == "integer") {
                val intVal = when (value) {
                    is Int -> value
                    is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else null
                    else -> null
                } ?: return@all false
                when (field.name) {
                    "lineCount" -> intVal in 1..500
                    "maxDepth" -> intVal in 1..6
                    "cursor" -> intVal in 0..10_000
                    "limit" -> intVal in 1..50
                    else -> intVal in 1..1_000_000
                }
            } else {
                if (value !is String) return@all false
                if (value.length > field.maxLen) return@all false
                if (field.name !in allowEmptyFields && value.isBlank()) return@all false
                val allowedEnums = field.enumValues
                if (allowedEnums != null && value.trim() !in allowedEnums) return@all false
                true
            }
        }
    }

    fun result(
        success: Boolean,
        text: String,
        imagePath: String? = null,
        imageWidth: Int? = null,
        imageHeight: Int? = null,
        imageMimeType: String? = null,
    ): JSONObject =
        JSONObject()
            .put("success", success)
            .put("contentItems", JSONArray().put(JSONObject().put("type", "inputText").put("text", text.take(64_000))))
            .apply {
                if (!imagePath.isNullOrBlank()) {
                    put("kiyoriImagePath", imagePath)
                    if (imageWidth != null && imageHeight != null) {
                        put("kiyoriImageWidth", imageWidth)
                        put("kiyoriImageHeight", imageHeight)
                    }
                    if (!imageMimeType.isNullOrBlank()) {
                        put("kiyoriImageMimeType", imageMimeType)
                    }
                }
            }
}

fun interface CodexToolHandler {
    suspend fun invoke(run: AdmittedRun, callId: String, name: String, args: JSONObject): JSONObject
}
