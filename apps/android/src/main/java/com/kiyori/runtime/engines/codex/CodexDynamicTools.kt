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
        val minInt: Int? = null,
        val maxInt: Int? = null,
        val allowEmpty: Boolean = false,
        val description: String? = null,
    )

    sealed interface ValidationResult {
        data object Valid : ValidationResult
        data class ToolNotAllowed(val code: String = "KIYORI_TOOL_DENIED") : ValidationResult
        data class InvalidArgument(
            val field: String,
            val reason: String,
            val min: Int? = null,
            val max: Int? = null,
            val maxLength: Int? = null,
            val allowedValues: List<String>? = null,
            val retryable: Boolean = true,
        ) : ValidationResult {
            fun toJsonString(): String = JSONObject()
                .put("code", "INVALID_ARGUMENT")
                .put("field", field)
                .put("reason", reason)
                .apply {
                    if (min != null) put("min", min)
                    if (max != null) put("max", max)
                    if (maxLength != null) put("maxLength", maxLength)
                    if (!allowedValues.isNullOrEmpty()) put("allowedValues", JSONArray(allowedValues))
                }
                .put("retryable", retryable)
                .toString()
        }
    }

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
                FieldSpec("startLine", type = "integer", minInt = 1, maxInt = 1_000_000),
                FieldSpec("lineCount", type = "integer", minInt = 1, maxInt = 500),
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
                FieldSpec("patch", maxLen = 96_000, allowEmpty = true),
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
            help = "List files and directories inside bound workspace folders (returns stable rootId + relativePath; maxDepth 1..6).",
            isMutating = false,
            fields = listOf(
                FieldSpec("path", maxLen = 1024, allowEmpty = true),
                FieldSpec("maxDepth", type = "integer", minInt = 1, maxInt = 6, description = "Recursion depth between 1 and 6."),
                FieldSpec("rootId", maxLen = 64, required = false, allowEmpty = true, description = "Optional workspace rootId from previous listing."),
                FieldSpec("cursor", type = "integer", required = false, minInt = 0, maxInt = 10_000, description = "Pagination offset."),
                FieldSpec("limit", type = "integer", required = false, minInt = 1, maxInt = 200, description = "Page size (1..200)."),
            ),
        ),
        "kiyori_fs_read" to Spec(
            name = "kiyori_fs_read",
            group = "files",
            displayTitle = "读取工作区文件",
            help = "Read a bounded line slice (lineCount 1..500) of a UTF-8 text file (<= 1 MiB) inside the bound project/workspace. Returns lineEnding ('lf'|'crlf'|'cr'|'mixed'|'none'); set lineEndings='raw' to keep original CRLF/CR characters verbatim. For edits, pass the returned startLine, endLine and digest (as expectedDigest) with the snippet.",
            isMutating = false,
            fields = listOf(
                FieldSpec("path", maxLen = 1024, allowEmpty = true),
                FieldSpec("startLine", type = "integer", minInt = 1, maxInt = 1_000_000),
                FieldSpec("lineCount", type = "integer", minInt = 1, maxInt = 500, description = "Number of lines to read (1..500)."),
                FieldSpec("rootId", maxLen = 64, required = false, allowEmpty = true),
                FieldSpec(
                    name = "lineEndings",
                    maxLen = 16,
                    required = false,
                    enumValues = setOf("normalized", "raw"),
                    description = "Use 'raw' to preserve original CRLF/CR line terminators in content; default 'normalized' joins lines with LF.",
                ),
            ),
        ),
        "kiyori_fs_search" to Spec(
            name = "kiyori_fs_search",
            group = "files",
            displayTitle = "搜索工作区文本",
            help = "Search text across files inside the bound project/workspace (bounded scan, skips files > 512 KiB and reports skippedLargeFiles).",
            isMutating = false,
            fields = listOf(
                FieldSpec("query", maxLen = 512),
                FieldSpec("path", maxLen = 1024, allowEmpty = true),
                FieldSpec("rootId", maxLen = 64, required = false, allowEmpty = true),
            ),
        ),
        "kiyori_fs_view_image" to Spec(
            name = "kiyori_fs_view_image",
            group = "files",
            displayTitle = "查看工作区图片",
            help = "Read a local image file inside the bound workspace through Kiyori host and return it as a vision image input.",
            isMutating = false,
            fields = listOf(
                FieldSpec("path", maxLen = 1024),
                FieldSpec("rootId", maxLen = 64, required = false, allowEmpty = true),
                FieldSpec("detail", maxLen = 16, required = false, enumValues = setOf("low", "high", "auto")),
            ),
        ),
        // --- Chapter 06.2 Controlled Managed Artifact Tools (no binary Data URL transfer through paramsJson) ---
        "kiyori_artifact_list" to Spec(
            name = "kiyori_artifact_list",
            group = "files",
            displayTitle = "列出本轮产物",
            help = "List managed artifacts such as generated images. Use current_turn for this turn or shared_with_turn to include earlier turns of this chat. Follow nextCursor to see more (limit 1..50).",
            isMutating = false,
            fields = listOf(
                FieldSpec("scope", maxLen = 32, required = false, enumValues = setOf("current_turn", "shared_with_turn")),
                FieldSpec("cursor", maxLen = 64, required = false, allowEmpty = true),
                FieldSpec("limit", type = "integer", required = false, minInt = 1, maxInt = 50),
            ),
        ),
        "kiyori_artifact_stat" to Spec(
            name = "kiyori_artifact_stat",
            group = "files",
            displayTitle = "查看产物元信息",
            help = "Inspect MIME type, byte length, dimensions, SHA-256 digest, and allowed actions of an authorized artifactId.",
            isMutating = false,
            fields = listOf(
                FieldSpec("artifactId", maxLen = 64),
            ),
        ),
        "kiyori_artifact_view" to Spec(
            name = "kiyori_artifact_view",
            group = "files",
            displayTitle = "查看产物图像",
            help = "Inspect an authorized image artifact via controlled multimodal vision output.",
            isMutating = false,
            fields = listOf(
                FieldSpec("artifactId", maxLen = 64),
                FieldSpec("detail", maxLen = 16, required = false, enumValues = setOf("low", "high", "auto")),
            ),
        ),
        "kiyori_artifact_export" to Spec(
            name = "kiyori_artifact_export",
            group = "files",
            displayTitle = "导出产物到工作区",
            help = "Stream an authorized original artifact bit-for-bit into a bound workspace root without encoding binary Data URLs.",
            isMutating = true,
            fields = listOf(
                FieldSpec("artifactId", maxLen = 64),
                FieldSpec("rootId", maxLen = 64),
                FieldSpec("path", maxLen = 1024),
                FieldSpec("mode", maxLen = 32, required = false, enumValues = setOf("create_only", "replace_if_match", "auto_rename")),
                FieldSpec("operationId", maxLen = 128),
                FieldSpec("expectedDigest", maxLen = 128, required = false, allowEmpty = true),
            ),
        ),
        "kiyori_fs_edit" to Spec(
            name = "kiyori_fs_edit",
            group = "files",
            displayTitle = "编辑工作区文件",
            help = "Replace one unique snippet in a bound workspace file. Pass startLine, endLine and expectedDigest from kiyori_fs_read. On AMBIGUOUS_MATCH narrow the line range or include unique surrounding text. Matching accepts LF/CRLF. Empty oldText replaces the selected lines or the whole file without a range. Records an undoable diff.",
            isMutating = true,
            fields = listOf(
                FieldSpec("path", maxLen = 1024, allowEmpty = true),
                FieldSpec("oldText", maxLen = 64_000, allowEmpty = true),
                FieldSpec("newText", maxLen = 96_000, allowEmpty = true),
                FieldSpec("explanation", maxLen = 1000),
                FieldSpec("rootId", maxLen = 64, required = false, allowEmpty = true),
                FieldSpec("expectedDigest", maxLen = 128, required = false, allowEmpty = true, description = "Optional SHA-256 digest from kiyori_fs_read to guard against concurrent edits."),
                FieldSpec("startLine", type = "integer", required = false, minInt = 1, maxInt = 1_000_000, description = "Optional 1-based start line limiting the edit search range (or direct range replacement when oldText is empty)."),
                FieldSpec("endLine", type = "integer", required = false, minInt = 1, maxInt = 1_000_000, description = "Optional 1-based inclusive end line limiting the edit search range."),
                FieldSpec("expectedStartLine", type = "integer", required = false, minInt = 1, maxInt = 1_000_000, description = "Optional alias for startLine (1-based inclusive start line)."),
                FieldSpec("expectedEndLine", type = "integer", required = false, minInt = 1, maxInt = 1_000_000, description = "Optional alias for endLine (1-based inclusive end line)."),
                FieldSpec("requireUniqueMatch", type = "boolean", required = false, description = "Defaults to true. Reject multiple matches before writing. Set false only when the first match is explicitly intended."),
                FieldSpec(
                    name = "lineEnding",
                    maxLen = 16,
                    required = false,
                    enumValues = setOf("preserve", "as_input", "lf", "crlf"),
                    description = "Line ending policy for the edited file: 'preserve' (default, keeps file/mixed EOL), 'as_input', 'lf', or 'crlf'.",
                ),
                FieldSpec(
                    name = "utf8Bom",
                    maxLen = 16,
                    required = false,
                    enumValues = setOf("preserve", "as_input", "include", "omit"),
                    description = "UTF-8 BOM policy: 'preserve' (default, keeps existing BOM), 'as_input', 'include', or 'omit'.",
                ),
            ),
        ),
        "kiyori_fs_write" to Spec(
            name = "kiyori_fs_write",
            group = "files",
            displayTitle = "写入工作区文件",
            help = "Create or overwrite a short text file inside the bound workspace preserving exact input line endings and optional UTF-8 BOM by default (lineEnding='as_input'|'preserve'|'lf'|'crlf', utf8Bom='as_input'|'preserve'|'include'|'omit'; records undoable diff; for large files use kiyori_fs_write_begin/_chunk/_commit).",
            isMutating = true,
            fields = listOf(
                FieldSpec("path", maxLen = 1024, allowEmpty = true),
                FieldSpec("content", maxLen = 96_000, allowEmpty = true),
                FieldSpec("explanation", maxLen = 1000),
                FieldSpec("rootId", maxLen = 64, required = false, allowEmpty = true),
                FieldSpec(
                    name = "lineEnding",
                    maxLen = 16,
                    required = false,
                    enumValues = setOf("as_input", "preserve", "lf", "crlf"),
                    description = "Line ending policy: 'as_input' (default, writes exact input EOL), 'preserve', 'lf', or 'crlf'.",
                ),
                FieldSpec(
                    name = "utf8Bom",
                    maxLen = 16,
                    required = false,
                    enumValues = setOf("as_input", "preserve", "include", "omit"),
                    description = "UTF-8 BOM policy: 'as_input' (default, honors leading \\uFEFF in content), 'preserve', 'include', or 'omit'.",
                ),
            ),
        ),
        "kiyori_fs_write_begin" to Spec(
            name = "kiyori_fs_write_begin",
            group = "files",
            displayTitle = "开始分段写入文件",
            help = "Start a staged multi-chunk write transaction for a long text file (<= 1 MiB total; <= 32,768 UTF-16 units & 64 KiB UTF-8 per chunk).",
            isMutating = true,
            fields = listOf(
                FieldSpec("path", maxLen = 1024),
                FieldSpec("mode", maxLen = 32, required = false, enumValues = setOf("create", "overwrite", "create_or_overwrite")),
                FieldSpec("explanation", maxLen = 1000),
                FieldSpec("expectedBaseDigest", maxLen = 128, required = false, allowEmpty = true),
                FieldSpec("rootId", maxLen = 64, required = false, allowEmpty = true),
                FieldSpec(
                    name = "lineEnding",
                    maxLen = 16,
                    required = false,
                    enumValues = setOf("as_input", "preserve", "lf", "crlf"),
                    description = "Line ending policy on commit: 'as_input' (default), 'preserve', 'lf', or 'crlf'.",
                ),
                FieldSpec(
                    name = "utf8Bom",
                    maxLen = 16,
                    required = false,
                    enumValues = setOf("as_input", "preserve", "include", "omit"),
                    description = "UTF-8 BOM policy on commit: 'as_input' (default), 'preserve', 'include', or 'omit'.",
                ),
            ),
        ),
        "kiyori_fs_write_chunk" to Spec(
            name = "kiyori_fs_write_chunk",
            group = "files",
            displayTitle = "写入文件分段",
            help = "Append one sequential text chunk (seq = 0, 1, ...) to an active staged file write transaction without touching the target path yet.",
            isMutating = true,
            fields = listOf(
                FieldSpec("writeId", maxLen = 64),
                FieldSpec("seq", type = "integer", minInt = 0, maxInt = 1000),
                FieldSpec("content", maxLen = 32_768, allowEmpty = true),
            ),
        ),
        "kiyori_fs_write_status" to Spec(
            name = "kiyori_fs_write_status",
            group = "files",
            displayTitle = "查询分段写入进度",
            help = "Inspect received chunk count, staged bytes, next expected seq, and expiry or commit receipt of a staged file write.",
            isMutating = false,
            fields = listOf(
                FieldSpec("writeId", maxLen = 64),
            ),
        ),
        "kiyori_fs_write_commit" to Spec(
            name = "kiyori_fs_write_commit",
            group = "files",
            displayTitle = "提交分段写入文件",
            help = "Freeze staged chunks, verify count/bytes and baseline digest, request approval, and atomically commit the file to the workspace.",
            isMutating = true,
            fields = listOf(
                FieldSpec("writeId", maxLen = 64),
                FieldSpec("expectedChunks", type = "integer", minInt = 0, maxInt = 1000),
                FieldSpec("expectedTotalBytes", type = "integer", minInt = 0, maxInt = 1_048_576),
            ),
        ),
        "kiyori_fs_write_abort" to Spec(
            name = "kiyori_fs_write_abort",
            group = "files",
            displayTitle = "取消分段写入",
            help = "Safely discard an uncommitted staged file write draft (never deletes an already-committed file).",
            isMutating = true,
            fields = listOf(
                FieldSpec("writeId", maxLen = 64),
            ),
        ),
        "kiyori_fs_delete" to Spec(
            name = "kiyori_fs_delete",
            group = "files",
            displayTitle = "删除工作区文件",
            help = "Delete a file inside the bound workspace (subject to permission policy).",
            isMutating = true,
            fields = listOf(
                FieldSpec("path", maxLen = 1024, allowEmpty = true),
                FieldSpec("explanation", maxLen = 500),
                FieldSpec("rootId", maxLen = 64, required = false, allowEmpty = true),
            ),
        ),
        // --- L0 Terminal / Linux Execution ---
        "kiyori_terminal_exec" to Spec(
            name = "kiyori_terminal_exec",
            group = "terminal",
            displayTitle = "终端命令执行",
            help = "Execute a shell/Python/Node/git command inside Kiyori's built-in Linux/Android terminal session with bounded timeout (default 120000 ms, range 1000..600000 ms).",
            isMutating = true,
            fields = listOf(
                FieldSpec("command", maxLen = 8000),
                FieldSpec("sessionName", maxLen = 128, allowEmpty = true, required = false, description = "Same name serializes commands in one session. Use distinct names for independent parallel shells."),
                FieldSpec("timeoutMs", type = "integer", required = false, minInt = 1_000, maxInt = 600_000, description = "Optional command timeout in milliseconds (1000..600000, default 120000)."),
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
            help = "Atomically update the current conversation's Goal and checklist Tasks in Kiyori Workbench.",
            isMutating = true,
            fields = listOf(
                FieldSpec("goal", maxLen = 500, required = false, allowEmpty = true),
                FieldSpec("tasksJson", maxLen = 16_000, required = false, allowEmpty = true),
            ),
        ),
        // --- L1 Progressive Extension Discovery (scoped & paginated across Scripts, ToolPkg, Skills, MCP) ---
        "kiyori_list_extensions" to Spec(
            name = "kiyori_list_extensions",
            group = "extensions",
            displayTitle = "查询可用扩展",
            help = "List enabled and permitted Kiyori builtin tools, Scripts (e.g. tavily_search, zhipu_search, serpapi_search, brave_search), ToolPkg plugins, AI-visible Skills, and MCP tools with pagination (limit 1..50, cursor 0..10000), or inspect one tool's full parameter schema via toolId + detail='schema'.",
            isMutating = false,
            fields = listOf(
                FieldSpec("filter", maxLen = 128, required = false, allowEmpty = true, description = "Optional keyword matching tool ID, package name, display name, category, or description."),
                FieldSpec(
                    name = "category",
                    maxLen = 32,
                    required = false,
                    enumValues = setOf("all", "builtin", "scripts", "toolpkg", "skills", "mcp"),
                    description = "Optional extension category filter.",
                ),
                FieldSpec("toolId", maxLen = 256, required = false, description = "Exact tool ID for schema lookup."),
                FieldSpec(
                    name = "detail",
                    maxLen = 16,
                    required = false,
                    enumValues = setOf("summary", "schema"),
                    description = "Use 'schema' with toolId to retrieve parameter schema and constraints.",
                ),
                FieldSpec("cursor", type = "integer", required = false, minInt = 0, maxInt = 10_000, description = "Pagination offset (0..10000)."),
                FieldSpec("limit", type = "integer", required = false, minInt = 1, maxInt = 50, description = "Page size (1..50)."),
            ),
        ),
        "kiyori_read_skill" to Spec(
            name = "kiyori_read_skill",
            group = "extensions",
            displayTitle = "读取 Kiyori 技能文档",
            help = "Read bounded text of an AI-visible Kiyori host Skill listed by kiyori_list_extensions(category='skills') (separate from Codex built-in/session skills). Reading a skill never grants tool permissions.",
            isMutating = false,
            fields = listOf(
                FieldSpec("skillId", maxLen = 256),
                FieldSpec("cursor", type = "integer", required = false, minInt = 0, maxInt = 200_000, description = "Character offset."),
            ),
        ),
        "kiyori_call_extension" to Spec(
            name = "kiyori_call_extension",
            group = "extensions",
            displayTitle = "调用已授权扩展",
            help = "Invoke an explicitly visible and allowed Kiyori tool, MCP tool, or ToolPkg package.",
            isMutating = true,
            fields = listOf(
                FieldSpec("toolName", maxLen = 256),
                FieldSpec("paramsJson", maxLen = 32_000, allowEmpty = true),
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
                if (field.type == "string") {
                    propObj.put("maxLength", field.maxLen)
                } else if (field.type == "integer") {
                    field.minInt?.let { propObj.put("minimum", it) }
                    field.maxInt?.let { propObj.put("maximum", it) }
                }
                field.description?.let { propObj.put("description", it) }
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
     * Checks session/group visibility first, then validates argument schema with structured,
     * model-correctable error details for authorized callers (never leaking info to unauthorized callers).
     */
    fun validate(name: String, args: JSONObject, groups: Set<String>): ValidationResult {
        val spec = specs[name] ?: return ValidationResult.ToolNotAllowed()
        if (!groupMatches(spec.group, groups)) return ValidationResult.ToolNotAllowed()

        val fieldsByName = spec.fields.associateBy { it.name }
        val keys = args.keys()
        while (keys.hasNext()) {
            val extra = keys.next()
            if (extra !in fieldsByName) {
                return ValidationResult.InvalidArgument(
                    field = extra,
                    reason = "UNKNOWN_ARGUMENT",
                )
            }
        }

        for (field in spec.fields) {
            val present = args.has(field.name) && !args.isNull(field.name)
            if (!present) {
                if (field.required) {
                    return ValidationResult.InvalidArgument(
                        field = field.name,
                        reason = "MISSING_REQUIRED_ARGUMENT",
                    )
                }
                continue
            }
            val value = args.opt(field.name)
            if (field.type == "integer") {
                val intVal = when (value) {
                    is Int -> value
                    is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else null
                    else -> null
                } ?: return ValidationResult.InvalidArgument(
                    field = field.name,
                    reason = "EXPECTED_INTEGER",
                    min = field.minInt,
                    max = field.maxInt,
                )
                val min = field.minInt ?: 1
                val max = field.maxInt ?: 1_000_000
                if (intVal !in min..max) {
                    return ValidationResult.InvalidArgument(
                        field = field.name,
                        reason = "OUT_OF_RANGE",
                        min = min,
                        max = max,
                    )
                }
            } else if (field.type == "boolean") {
                if (value !is Boolean) {
                    return ValidationResult.InvalidArgument(
                        field = field.name,
                        reason = "EXPECTED_BOOLEAN",
                    )
                }
            } else {
                if (value !is String) {
                    return ValidationResult.InvalidArgument(
                        field = field.name,
                        reason = "EXPECTED_STRING",
                        maxLength = field.maxLen,
                    )
                }
                if (value.length > field.maxLen) {
                    return ValidationResult.InvalidArgument(
                        field = field.name,
                        reason = "MAX_LENGTH_EXCEEDED",
                        maxLength = field.maxLen,
                    )
                }
                if (!field.allowEmpty && value.isBlank()) {
                    return ValidationResult.InvalidArgument(
                        field = field.name,
                        reason = "BLANK_STRING_NOT_ALLOWED",
                    )
                }
                val allowedEnums = field.enumValues
                if (allowedEnums != null && value.trim() !in allowedEnums) {
                    return ValidationResult.InvalidArgument(
                        field = field.name,
                        reason = "INVALID_ENUM_VALUE",
                        allowedValues = allowedEnums.sorted(),
                    )
                }
            }
        }
        if (name == "kiyori_fs_edit") {
            for ((key, alias) in listOf("startLine" to "expectedStartLine", "endLine" to "expectedEndLine")) {
                if (!args.isNull(key) && !args.isNull(alias) && args.optInt(key) != args.optInt(alias)) {
                    return ValidationResult.InvalidArgument(field = alias, reason = "CONFLICTING_LINE_ANCHORS")
                }
            }
        }
        return ValidationResult.Valid
    }

    /**
     * Strictly validates required fields, optional fields, unknown extra keys, types, ranges,
     * and enum constraints without forcing optional fields to be present.
     */
    fun allowed(name: String, args: JSONObject, groups: Set<String>): Boolean =
        validate(name, args, groups) is ValidationResult.Valid

    /**
     * Builds whitelisted, redacted trace previews so raw file bodies, memory text, secrets,
     * or base64 data URLs never leak into chat timelines, diagnostics, or audit records.
     */
    fun sanitizeInputPreview(toolName: String, args: JSONObject?): String {
        if (args == null) return ""
        val summary = when (toolName) {
            "kiyori_fs_write" -> {
                val path = args.optString("path").ifBlank { "(未指定路径)" }
                val bytes = args.optString("content").toByteArray(Charsets.UTF_8).size
                val exp = args.optString("explanation").trim().take(120)
                buildString {
                    append("path=").append(path).append(" · ").append(bytes).append(" B (正文预览已省略)")
                    if (exp.isNotEmpty()) append(" · ").append(exp)
                }
            }
            "kiyori_fs_write_chunk" -> {
                val writeId = args.optString("writeId").take(32)
                val seq = args.optInt("seq", -1)
                val bytes = args.optString("content").toByteArray(Charsets.UTF_8).size
                "writeId=$writeId · seq=$seq · $bytes B (分段正文已省略)"
            }
            "kiyori_fs_edit" -> {
                val path = args.optString("path").ifBlank { "(未指定路径)" }
                val oldBytes = args.optString("oldText").toByteArray(Charsets.UTF_8).size
                val newBytes = args.optString("newText").toByteArray(Charsets.UTF_8).size
                val exp = args.optString("explanation").trim().take(120)
                buildString {
                    append("path=").append(path).append(" · old=").append(oldBytes).append(" B → new=").append(newBytes).append(" B")
                    if (exp.isNotEmpty()) append(" · ").append(exp)
                }
            }
            "kiyori_propose_patch" -> {
                val ref = args.optString("fileRef").ifBlank { "(unknown)" }
                val bytes = args.optString("patch").toByteArray(Charsets.UTF_8).size
                "fileRef=$ref · patch=$bytes B (正文预览已省略)"
            }
            "kiyori_memory_save" -> {
                val title = args.optString("title").take(80)
                val bytes = args.optString("content").toByteArray(Charsets.UTF_8).size
                "title=$title · content=$bytes B (正文预览已省略)"
            }
            "kiyori_terminal_exec" -> {
                val cmd = redactSecrets(args.optString("command")).take(360)
                "command=$cmd"
            }
            else -> redactSecrets(args.toString()).take(600)
        }
        return redactSecrets(summary).take(600)
    }

    fun sanitizeOutputPreview(rawOutput: String): String =
        redactSecrets(rawOutput)
            .replace(DATA_URL_PATTERN, "[DATA_URL_OMITTED]")
            .take(2000)

    fun redactSecrets(raw: String): String =
        SECRET_PATTERN.replace(raw, "[REDACTED]")

    private val SECRET_PATTERN = Regex(
        """(Bearer\s+[A-Za-z0-9._\-]+|sk-[A-Za-z0-9_\-]{8,}|eyJ[A-Za-z0-9_\-]+\.[A-Za-z0-9_\-]+\.[A-Za-z0-9_\-]+|(?i)(?:api[_-]?key|token|password|secret)\s*[=:]\s*["']?[^\s"',}]{6,})""",
    )
    private val DATA_URL_PATTERN = Regex("""data:image/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=]{32,}""")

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

    /**
     * Builds a locked `rust-v0.178.0` dynamic tool response carrying both safe metadata text
     * and an `inputImage` data URL. Never store `imageDataUrl` in trace previews or audit logs.
     */
    fun resultWithInputImage(metadataJson: String, imageDataUrl: String): JSONObject =
        JSONObject()
            .put("success", true)
            .put(
                "contentItems",
                JSONArray()
                    .put(JSONObject().put("type", "inputText").put("text", metadataJson.take(16_000)))
                    .put(JSONObject().put("type", "inputImage").put("imageUrl", imageDataUrl)),
            )
}

fun interface CodexToolHandler {
    suspend fun invoke(run: AdmittedRun, callId: String, name: String, args: JSONObject): JSONObject
}
