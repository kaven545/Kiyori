package com.kiyori.runtime.engines.acp

import com.kiyori.capability.engines.AdmittedRun
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import com.kiyori.runtime.engines.codex.CodexToolHandler
import fi.iki.elonen.NanoHTTPD
import java.io.DataInputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/** ACP editor-provided HTTP MCP. Never write the capability token to CLI config or the journal. */
internal class AcpHostTools(plan: TurnPlan, private val handler: CodexToolHandler) : NanoHTTPD("127.0.0.1", 0) {
    private val authorization = "Bearer " + UUID.randomUUID()
    private val declared = requireNotNull(plan.allowedToolIds)
    private val tools = CodexDynamicTools.declarations(plan.enabledTools, declared).apply {
        for (i in 0 until length()) {
            getJSONObject(i).remove("namespace")
            getJSONObject(i).remove("deferLoading")
        }
    }
    // Revoke cancels all outstanding work. A single broken tool must not cancel
    // its siblings or poison every subsequent call in the same prompt.
    private class Lease(val run: AdmittedRun, val job: Job = SupervisorJob())
    @Volatile private var lease: Lease? = null

    fun configuration(): JSONArray {
        start(10_000, true)
        return JSONArray().put(JSONObject().put("type", "http").put("name", "kiyori")
            .put("url", "http://127.0.0.1:$listeningPort/mcp")
            .put("headers", JSONArray().put(JSONObject().put("name", "Authorization").put("value", authorization))))
    }

    fun admit(run: AdmittedRun) {
        check(lease == null && run.plan.allowedToolIds == declared)
        lease = Lease(run)
    }

    fun revoke() {
        val previous = lease
        lease = null
        previous?.job?.cancel()
    }

    override fun serve(session: IHTTPSession): Response {
        val headers = session.headers
        if (session.uri != "/mcp" || headers["host"] != "127.0.0.1:$listeningPort" ||
            headers["origin"] != null || headers["authorization"] != authorization
        ) return reject(Response.Status.FORBIDDEN)
        if (session.method != Method.POST) return reject(Response.Status.METHOD_NOT_ALLOWED)
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length !in 1..524288 || "transfer-encoding" in headers) return badRequest()
        val active = lease
        return try {
            val bytes = ByteArray(length)
            DataInputStream(session.inputStream).readFully(bytes)
            val rpc = JSONObject(String(bytes, Charsets.UTF_8))
            if (rpc.optString("jsonrpc") != "2.0") return badRequest()
            val method = rpc.getString("method")
            val id = rpc.opt("id")
            if (id == null && method.startsWith("notifications/")) {
                return newFixedLengthResponse(Response.Status.ACCEPTED, "text/plain", "")
            }
            if (id !is String && id !is Number) return badRequest()
            val reply = JSONObject().put("jsonrpc", "2.0").put("id", id)
            val result = when (method) {
                "initialize" -> JSONObject().put("protocolVersion", "2025-06-18")
                    .put("serverInfo", JSONObject().put("name", "kiyori").put("version", "0.1.0"))
                    .put("capabilities", JSONObject().put("tools", JSONObject()))
                    .put("instructions", instructions())
                "ping", "server/discover" -> JSONObject()
                "tools/list" -> JSONObject().put("tools", tools)
                "tools/call" -> {
                    val params = rpc.getJSONObject("params")
                    val name = params.getString("name")
                    if (active == null || active !== lease || name !in declared) {
                        toolResult(CodexDynamicTools.result(false, "KIYORI_TOOL_DENIED"))
                    } else {
                        val args = if (params.has("arguments")) params.getJSONObject("arguments") else JSONObject()
                        val key = if (id is String) "s:$id" else "n:$id"
                        if (key.length > 160) return badRequest()
                        try {
                            val answer = runBlocking(Dispatchers.IO + active.job) {
                                handler.invoke(active.run, "mcp:$key", name, args)
                            }
                            toolResult(answer)
                        } catch (_: Exception) {
                            // The request was valid and may have side effects. A 400 invites a retry.
                            toolResult(CodexDynamicTools.result(false, "KIYORI_TOOL_RESULT_UNCERTAIN: verify effects before retrying"))
                        }
                    }
                }
                else -> null
            }
            if (result == null) reply.put("error", JSONObject().put("code", -32601).put("message", "Method not found"))
            else reply.put("result", result)
            newFixedLengthResponse(Response.Status.OK, "application/json", reply.toString())
        } catch (_: Exception) {
            badRequest()
        }
    }

    internal fun instructions() = buildString {
        append("Native tools use a separate private Android directory and restricted network. ")
        append("Never pass private runtime paths or binary data to Kiyori tools. ")
        if ("kiyori_fs_list" in declared) append("Use kiyori_fs_list to inspect Kiyori workspace roots. ")
        if ("kiyori_fs_write" in declared) {
            append("For requested reports and text files use kiyori_fs_write in the authorized workspace. ")
            append("Private report links cannot be opened by the user. ")
        }
        if ("kiyori_terminal_exec" in declared) {
            append("Use kiyori_terminal_exec for authorized Linux development commands in the primary Kiyori workspace. ")
        }
        if ("kiyori_artifact_list" in declared) {
            append("For generated images, read_file the original in the current session's brain folder before listing, ")
            append("or present it as a Markdown file:/// image link. Use kiyori_artifact_list with scope current_turn ")
            append("for this turn or shared_with_turn for earlier images in this chat. ")
            if ("kiyori_artifact_export" in declared) {
                append("When asked to copy, use kiyori_artifact_export with the matching artifactId, rootId and relative path. ")
                append("Only report delivery after a successful export receipt.")
            }
        }
    }

    // An early rejection may leave an unread POST body. Do not parse it as the next request.
    private fun reject(status: Response.Status) =
        newFixedLengthResponse(status, "text/plain", "").also { it.closeConnection(true) }

    private fun badRequest() = reject(Response.Status.BAD_REQUEST)

    private fun toolResult(answer: JSONObject): JSONObject {
        val blocks = JSONArray()
        val items = answer.getJSONArray("contentItems")
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            when (item.optString("type")) {
                "inputText" -> blocks.put(JSONObject().put("type", "text").put("text", item.getString("text")))
                "inputImage" -> {
                    val url = item.getString("imageUrl")
                    blocks.put(JSONObject().put("type", "image")
                        .put("mimeType", url.substringAfter("data:").substringBefore(";"))
                        .put("data", url.substringAfter("base64,")))
                }
            }
        }
        return JSONObject().put("content", blocks).put("isError", !answer.getBoolean("success"))
    }
}
