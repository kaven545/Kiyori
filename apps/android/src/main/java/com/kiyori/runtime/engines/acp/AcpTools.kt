package com.kiyori.runtime.engines.acp

import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.RunId
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import org.json.JSONObject

/** A tool_call_update is a patch. Preserve input, kind and name when the final patch only has status. */
internal class AcpTools {
    private val items = mutableMapOf<String, EngineEvent.ItemUpsert>()

    fun observe(run: RunId, update: JSONObject): EngineEvent.ItemUpsert? {
        val id = update.optString("toolCallId").trim().takeIf { it.length in 1..256 } ?: return null
        val previous = items[id]
        if (previous?.state in setOf("COMPLETED", "FAILED")) return null
        val args = update.optJSONObject("rawInput") ?: update.optJSONObject("args")
        val rawName = update.optString("name").ifBlank { previous?.toolName ?: update.optString("kind") }
            .takeIf { it.matches(Regex("[a-zA-Z0-9_.:-]{1,96}")) } ?: "acp_tool"
        // agy names every MCP operation call_mcp_tool. Keep the actual declared
        // Kiyori name in the timeline, never the unfiltered Arguments object.
        val mcp = rawName == "call_mcp_tool" || previous?.kind == EngineItemKind.MCP_TOOL
        val name = if (mcp) {
            args?.takeIf { it.optString("ServerName") == "kiyori" }?.optString("ToolName")
                ?.takeIf { CodexDynamicTools.groupOf(it) != null } ?: previous?.toolName ?: rawName
        } else rawName
        val kind = when {
            mcp -> EngineItemKind.MCP_TOOL
            name == "search_web" || update.optString("kind") == "search" -> EngineItemKind.WEB_SEARCH
            name == "generate_image" -> EngineItemKind.IMAGE_GENERATION
            name == "invoke_subagent" -> EngineItemKind.COLLAB_AGENT
            update.optString("kind") == "execute" -> EngineItemKind.COMMAND_EXECUTION
            update.optString("kind") == "edit" -> EngineItemKind.FILE_CHANGE
            else -> previous?.kind ?: EngineItemKind.DYNAMIC_TOOL
        }
        val state = when (update.optString("status").lowercase()) {
            "completed", "done", "ok" -> "COMPLETED"
            "failed", "error", "cancelled", "canceled" -> "FAILED"
            else -> "IN_PROGRESS"
        }
        val title = update.optString("title").ifBlank { previous?.safeSummary ?: name }
        val input = if (mcp && args?.optJSONObject("Arguments") != null && CodexDynamicTools.groupOf(name) != null) {
            CodexDynamicTools.sanitizeInputPreview(name, args.optJSONObject("Arguments"))
        } else listOf("query", "command", "command_line", "CommandLine", "path", "file_path", "TargetFile", "prompt")
            .firstNotNullOfOrNull { args?.opt(it) as? String } ?: previous?.detailInput ?: title
        val content = update.optJSONArray("content")
        val blocks = (0 until (content?.length() ?: 0)).mapNotNull {
            content?.optJSONObject(it)?.optJSONObject("content")
        }
        val text = blocks.mapNotNull { it.opt("text") as? String }.joinToString("\n")
            .ifBlank { update.opt("rawOutput") as? String ?: "" }
        val image = if (kind == EngineItemKind.IMAGE_GENERATION) {
            blocks.firstOrNull { it.optString("type") == "image" }?.opt("data") as? String ?: previous?.imageBase64
        } else null
        val item = EngineEvent.ItemUpsert(
            runId = run, itemId = id, kind = kind, state = state, toolName = name,
            safeSummary = preview(title).take(256), detailInput = preview(input),
            detailOutput = text.takeIf { it.isNotBlank() }?.let(::preview) ?: previous?.detailOutput,
            imageBase64 = image,
        )
        if (previous == item) return null
        items[id] = if (state == "IN_PROGRESS") item else item.copy(imageBase64 = null)
        return item
    }

    fun preview(raw: String) = CodexDynamicTools.sanitizeOutputPreview(raw.take(8192))
        .replace(Regex("""(?i)https?://[^/\s@]+@"""), "https://…@")
        .replace(Regex("""(?:\.\./)*/?data/user/\d+/com\.kiyori\.antigravityruntime(?:\.clone)?/no_backup/sessions/[^/]+/empty-workspace/"""), "")
}

/** Hold only an unfinished Markdown link. The companion's private file URI cannot render in the host. */
internal class AcpImageLinks {
    private var tail = ""
    private val seen = mutableSetOf<String>()
    private val link = Regex("""!?\[([^\]\n]*)\]\((file:///[^)\n]+\.(?:png|jpe?g|webp))\)""", RegexOption.IGNORE_CASE)

    suspend fun append(delta: String, end: Boolean, emit: suspend (String) -> Unit, image: suspend (String) -> Unit) {
        val text = tail + delta
        var cursor = 0
        for (match in link.findAll(text)) {
            if (match.range.first > cursor) emit(text.substring(cursor, match.range.first))
            val path = runCatching { java.net.URI(match.groupValues[2]).path }.getOrNull()
            if (path != null && seen.add(path)) image(path) else emit(match.groupValues[1])
            cursor = match.range.last + 1
        }
        val rest = text.substring(cursor)
        val bracket = rest.lastIndexOf('[')
        val suffix = rest.substringAfterLast(']', "")
        val possibleLink = rest.lastIndexOf(']') < bracket || "(file:///".startsWith(suffix, true) ||
            suffix.startsWith("(file:///", true)
        val split = when {
            end || rest.length > 4096 -> rest.length
            possibleLink && bracket > rest.lastIndexOfAny(charArrayOf(')', '\n')) ->
                if (bracket > 0 && rest[bracket - 1] == '!') bracket - 1 else bracket
            rest.endsWith('!') -> rest.lastIndex
            else -> rest.length
        }
        if (split > 0) emit(rest.take(split))
        tail = rest.drop(split)
    }
}
