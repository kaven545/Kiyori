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
    private class FieldSpec(val name: String, val type: String = "string", val required: Boolean = true, val maxLen: Int = 512)
    private class Spec(val group: String, val help: String, vararg val fields: FieldSpec)

    private val specs: Map<String, Spec> = linkedMapOf(
        // --- Legacy selection-scoped tools (kept for backward compatibility with existing threads) ---
        "kiyori_memory" to Spec(
            "memory",
            "Search AI-visible notes in the active Kiyori memory space (semantic + title match).",
            FieldSpec("query", maxLen = 512),
        ),
        "kiyori_memory_save" to Spec(
            "memory",
            "Save a concise structured note into the active Kiyori memory space.",
            FieldSpec("title", maxLen = 200),
            FieldSpec("content", maxLen = 8000),
        ),
        "kiyori_image" to Spec(
            "image",
            "Generate one image using the configured Kiyori image backend and display it inline in the chat.",
            FieldSpec("prompt", maxLen = 4000),
        ),
        "kiyori_list_selection" to Spec(
            "files",
            "List file references explicitly selected for this conversation.",
        ),
        "kiyori_read_selection" to Spec(
            "files",
            "Read a slice of an approved file using its current sha256.",
            FieldSpec("fileRef", maxLen = 256),
            FieldSpec("expectedDigest", maxLen = 256),
            FieldSpec("startLine", type = "integer"),
            FieldSpec("lineCount", type = "integer"),
        ),
        "kiyori_propose_patch" to Spec(
            "files",
            "Propose complete replacement text in patch for explicit review. Does not write.",
            FieldSpec("fileRef", maxLen = 256),
            FieldSpec("baseDigest", maxLen = 256),
            FieldSpec("patch", maxLen = 96_000),
            FieldSpec("explanation", maxLen = 1000),
        ),
        "kiyori_get_patch_status" to Spec(
            "files",
            "Read the review state of a proposal for this selection.",
            FieldSpec("proposalRef", maxLen = 256),
        ),
        // --- L0 Workspace & Project File Tools (bound automatically to conversation/project folders) ---
        "kiyori_fs_list" to Spec(
            "files",
            "List files and directories inside the conversation's bound project/workspace folders.",
            FieldSpec("path", maxLen = 1024),
            FieldSpec("maxDepth", type = "integer"),
        ),
        "kiyori_fs_read" to Spec(
            "files",
            "Read a bounded line slice of a text file inside the bound project/workspace.",
            FieldSpec("path", maxLen = 1024),
            FieldSpec("startLine", type = "integer"),
            FieldSpec("lineCount", type = "integer"),
        ),
        "kiyori_fs_search" to Spec(
            "files",
            "Search text across files inside the bound project/workspace.",
            FieldSpec("query", maxLen = 512),
            FieldSpec("path", maxLen = 1024),
        ),
        "kiyori_fs_edit" to Spec(
            "files",
            "Replace an exact target snippet in a bound workspace file (records undoable diff in Kiyori Changes tab).",
            FieldSpec("path", maxLen = 1024),
            FieldSpec("oldText", maxLen = 64_000),
            FieldSpec("newText", maxLen = 96_000),
            FieldSpec("explanation", maxLen = 1000),
        ),
        "kiyori_fs_write" to Spec(
            "files",
            "Create or overwrite a text file inside the bound workspace (records undoable diff in Kiyori Changes tab).",
            FieldSpec("path", maxLen = 1024),
            FieldSpec("content", maxLen = 96_000),
            FieldSpec("explanation", maxLen = 1000),
        ),
        "kiyori_fs_delete" to Spec(
            "files",
            "Delete a file inside the bound workspace (subject to permission policy).",
            FieldSpec("path", maxLen = 1024),
            FieldSpec("explanation", maxLen = 500),
        ),
        // --- L0 Terminal / Linux Execution ---
        "kiyori_terminal_exec" to Spec(
            "terminal",
            "Execute a shell/Python/Node/git command inside Kiyori's built-in Linux/Android terminal session.",
            FieldSpec("command", maxLen = 8000),
            FieldSpec("sessionName", maxLen = 128),
        ),
        // --- L0 Web Search & Shared Browser (routed through Kiyori built-in proxy) ---
        "kiyori_web_search" to Spec(
            "web",
            "Search the web using Kiyori's configured search backend and built-in network proxy.",
            FieldSpec("query", maxLen = 512),
        ),
        "kiyori_visit_web" to Spec(
            "web",
            "Fetch and read a web page using Kiyori's shared browser runtime and built-in proxy.",
            FieldSpec("url", maxLen = 2048),
        ),
        // --- L0 Conversation Goal & Task Plan Sync ---
        "kiyori_plan_update" to Spec(
            "plan",
            "Update the current conversation's Goal and checklist Tasks in Kiyori Workbench.",
            FieldSpec("goal", maxLen = 500),
            FieldSpec("tasksJson", maxLen = 16_000),
        ),
        // --- L1 Progressive Extension Discovery (MCP, Skills, ToolPkg, Subagents, Toolbox) ---
        "kiyori_list_extensions" to Spec(
            "extensions",
            "List enabled Kiyori tools, MCP servers, Skills, and ToolPkg plugins available to invoke.",
            FieldSpec("filter", maxLen = 128),
        ),
        "kiyori_call_extension" to Spec(
            "extensions",
            "Invoke an allowed Kiyori native tool, MCP tool, Skill, ToolPkg package, or subagent tool.",
            FieldSpec("toolName", maxLen = 256),
            FieldSpec("paramsJson", maxLen = 32_000),
        ),
    )

    fun declarations(enabledGroups: Set<String>? = null): JSONArray = JSONArray().apply {
        specs.forEach { (name, spec) ->
            if (enabledGroups != null && spec.group !in enabledGroups) return@forEach
            val props = JSONObject()
            val required = JSONArray()
            spec.fields.forEach { field ->
                props.put(field.name, JSONObject().put("type", field.type))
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

    fun groupOf(name: String): String? = specs[name]?.group

    fun allowed(name: String, args: JSONObject, groups: Set<String>): Boolean {
        val spec = specs[name] ?: return false
        if (spec.group !in groups || args.length() != spec.fields.size) return false
        return spec.fields.all { field ->
            val value = args.opt(field.name)
            if (field.type == "integer") {
                value is Int && when (field.name) {
                    "lineCount" -> value in 1..500
                    "maxDepth" -> value in 1..6
                    else -> value in 1..1_000_000
                }
            } else {
                val allowEmpty = field.name in setOf("patch", "oldText", "newText", "content", "path", "filter", "sessionName", "goal", "tasksJson", "paramsJson")
                value is String && (allowEmpty || value.isNotBlank()) && value.length <= field.maxLen
            }
        }
    }

    fun result(success: Boolean, text: String, imagePath: String? = null): JSONObject =
        JSONObject()
            .put("success", success)
            .put("contentItems", JSONArray().put(JSONObject().put("type", "inputText").put("text", text.take(64_000))))
            .apply {
                if (!imagePath.isNullOrBlank()) put("kiyoriImagePath", imagePath)
            }
}

fun interface CodexToolHandler {
    suspend fun invoke(run: AdmittedRun, callId: String, name: String, args: JSONObject): JSONObject
}
