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
        } else listOf("query", "command", "command_line", "CommandLine", "Path", "path", "file_path", "TargetFile", "prompt")
            .firstNotNullOfOrNull { args?.opt(it) as? String } ?: previous?.detailInput ?: title
        val content = update.optJSONArray("content")
        val blocks = (0 until (content?.length() ?: 0)).mapNotNull {
            content?.optJSONObject(it)?.optJSONObject("content")
        }
        val text = blocks.mapNotNull { it.opt("text") as? String }.joinToString("\n")
            .ifBlank { update.opt("rawOutput") as? String ?: "" }
            .ifBlank {
                if (state == "FAILED") {
                    val error = update.optJSONObject("error") ?: update.optJSONObject("rawOutput")?.optJSONObject("error")
                    // Structured failures can include a whole private request. Only surface a bounded code.
                    val code = error?.optString("code") ?: (update.opt("error") as? String)
                    code?.takeIf { it.matches(Regex("-?[0-9]{1,10}|[A-Z][A-Z0-9_]{1,63}")) }.orEmpty()
                } else ""
            }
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
        .replace(privateWorkspace, "")
        .replace(privateBrain, "brain/")
        .replace(privateCliRoot, "antigravity-cli/")
        .replace(privateFallbackRoot, "runtime-private/")

    private val privateRoot = """(?:/data/|(?:\.\./)+)(?:user/\d+|data)/com\.kiyori\.antigravityruntime(?:\.clone)?/no_backup/"""
    private val privateWorkspace = Regex(privateRoot + """sessions/[^/]+/empty-workspace/""")
    private val privateBrain = Regex(privateRoot + """official/\.gemini/antigravity-cli/brain/[^/]+/""")
    private val privateCliRoot = Regex(privateRoot + """official/\.gemini/antigravity-cli/""")
    private val privateFallbackRoot = Regex(privateRoot)
}

/** Hold only an unfinished Markdown link. The companion's private file URI cannot render in the host. */
internal class AcpImageLinks {
    private var tail = ""
    private val seen = mutableSetOf<String>()
    private val importedLocalPaths = mutableMapOf<String, String>()
    private val reading = mutableMapOf<String, String>()
    private val link = Regex("""(!?)\[([^\]\n]*)\]\((file:///[^)\n]+\.(?:png|jpe?g|webp))\)""", RegexOption.IGNORE_CASE)

    private fun key(path: String) = if (path.startsWith("/data/data/")) {
        "/data/user/0/" + path.removePrefix("/data/data/")
    } else path

    fun imported(path: String, localPath: String? = null) {
        val canonical = key(path)
        seen.add(canonical)
        if (!localPath.isNullOrBlank()) {
            importedLocalPaths[canonical] = localPath
        }
    }

    // agy often reports only a relative title on tool_call and a status on
    // tool_call_update. Pair by ID, never mine paths from untrusted tool output.
    fun completedRead(item: EngineEvent.ItemUpsert, update: JSONObject, session: String, cwd: String): String? {
        if (item.toolName != "read_file") return null
        val args = update.optJSONObject("rawInput") ?: update.optJSONObject("args")
        val raw = listOf("Path", "AbsolutePath", "FilePath", "TargetFile", "path", "file_path")
            .firstNotNullOfOrNull { args?.opt(it) as? String }
            ?: update.optString("title").takeIf { it.startsWith("File ") }?.removePrefix("File ")
        if (raw != null) reading.remove(item.itemId)
        if (raw != null && raw.length in 1..2048) {
            val path = when {
                raw.startsWith("/") -> raw
                raw.startsWith("../") && cwd.startsWith("/") -> runCatching {
                    java.net.URI(null, null, "$cwd/", null).resolve(java.net.URI(null, null, raw, null)).path
                }.getOrNull()
                raw.startsWith("brain/") && cwd.contains("/no_backup/") -> {
                    val rel = raw.removePrefix("brain/")
                    if (rel.isNotEmpty() && !rel.startsWith("/") && rel.split('/').none { it == "." || it == ".." }) {
                        val noBackupPrefix = cwd.substringBefore("/no_backup/")
                        "$noBackupPrefix/no_backup/official/.gemini/antigravity-cli/brain/$session/$rel"
                    } else null
                }
                else -> null
            }
            if (path != null && path.contains("/no_backup/official/.gemini/antigravity-cli/brain/$session/") &&
                path.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "webp")
            ) reading[item.itemId] = path
        }
        if (item.state == "IN_PROGRESS") return null
        val path = reading.remove(item.itemId) ?: return null
        return path.takeIf { item.state == "COMPLETED" && key(it) !in seen }
    }

    suspend fun append(
        delta: String,
        end: Boolean,
        emit: suspend (String) -> Unit,
        image: suspend (String) -> Unit,
    ) = append(delta, end, emit, preserveLink = { false }, image = image)

    suspend fun append(
        delta: String,
        end: Boolean,
        emit: suspend (String) -> Unit,
        preserveLink: (String) -> Boolean,
        image: suspend (String) -> Unit,
    ) {
        val text = tail + delta
        var cursor = 0
        for (match in link.findAll(text)) {
            if (match.range.first > cursor) emit(text.substring(cursor, match.range.first))
            val isImageSyntax = match.groupValues[1] == "!"
            val altText = match.groupValues[2]
            val path = runCatching { java.net.URI(match.groupValues[3].replace(" ", "%20")).path }.getOrNull()
            val canonical = path?.let(::key)
            val localGalleryPath = canonical?.let { importedLocalPaths[it] }
            when {
                path != null && preserveLink(path) -> emit(match.value)
                path != null && canonical !in seen -> image(path)
                isImageSyntax && localGalleryPath != null -> {
                    val uri = if (localGalleryPath.startsWith("file://") || localGalleryPath.startsWith("content://")) {
                        localGalleryPath
                    } else {
                        "file://$localGalleryPath"
                    }
                    emit("![$altText]($uri)")
                }
                else -> emit(altText)
            }
            cursor = match.range.last + 1
        }
        val rest = text.substring(cursor)
        val bracket = rest.lastIndexOf('[')
        val suffix = rest.substringAfterLast(']', "")
        val possibleLink = rest.lastIndexOf(']') < bracket || "(file:///".startsWith(suffix, true) ||
            suffix.startsWith("(file:///", true)
        val split = when {
            end || (bracket >= 0 && rest.length - bracket > 4096) -> rest.length
            possibleLink && bracket > rest.lastIndexOfAny(charArrayOf(')', '\n')) ->
                if (bracket > 0 && rest[bracket - 1] == '!') bracket - 1 else bracket
            rest.endsWith('!') -> rest.lastIndex
            else -> rest.length
        }
        if (split > 0) emit(rest.take(split))
        tail = rest.drop(split)
    }
}
