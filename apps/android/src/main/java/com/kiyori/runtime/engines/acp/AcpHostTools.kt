package com.kiyori.runtime.engines.acp

import com.kiyori.capability.engines.AdmittedRun
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.integration.http.ExternalChatRequestBodyReader
import com.kiyori.runtime.engines.codex.CodexDynamicTools
import com.kiyori.runtime.engines.codex.CodexToolHandler
import fi.iki.elonen.NanoHTTPD
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/** ACP editor-provided HTTP MCP. Never write the capability token to CLI config or the journal. */
internal class AcpHostTools(plan: TurnPlan, private val handler: CodexToolHandler) : NanoHTTPD("127.0.0.1", 0) {
    private val authorization = "Bearer " + UUID.randomUUID()
    private val workspaceBindings = plan.workspaceBindings
    private val workspaceRoots = plan.workspaceRoots
    private val declared = requireNotNull(plan.allowedToolIds)
    private val tools = CodexDynamicTools.declarations(plan.enabledTools, declared).apply {
        for (i in 0 until length()) {
            getJSONObject(i).remove("namespace")
            getJSONObject(i).remove("deferLoading")
        }
    }
    // Bounded daemon executor prevents unbounded thread spikes while allowing true parallel
    // MCP tool calls without head-of-line blocking on keep-alive connections.
    private val workerSeq = AtomicInteger(1)
    private val httpExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "kiyori-acp-mcp-${workerSeq.getAndIncrement()}").apply { isDaemon = true }
    }
    // Revoke cancels all outstanding work. A single broken tool must not cancel
    // its siblings or poison every subsequent call in the same prompt.
    private class Lease(val run: AdmittedRun, val job: Job = SupervisorJob())
    @Volatile private var lease: Lease? = null

    init {
        setAsyncRunner(object : AsyncRunner {
            private val running = java.util.Collections.synchronizedList(mutableListOf<ClientHandler>())
            override fun closeAll() {
                synchronized(running) { running.toList() }.forEach { runCatching { it.close() } }
            }
            override fun closed(clientHandler: ClientHandler) {
                running.remove(clientHandler)
            }
            override fun exec(code: ClientHandler) {
                running.add(code)
                try {
                    httpExecutor.execute(code)
                } catch (_: Exception) {
                    running.remove(code)
                    runCatching { code.close() }
                }
            }
        })
    }

    fun configuration(): JSONArray {
        start(SOCKET_TIMEOUT_MS, true)
        return JSONArray().put(JSONObject().put("type", "http").put("name", "kiyori")
            .put("url", "http://127.0.0.1:$listeningPort/mcp")
            .put("headers", JSONArray().put(JSONObject().put("name", "Authorization").put("value", authorization))))
    }

    override fun stop() {
        try {
            super.stop()
        } finally {
            runCatching { httpExecutor.shutdownNow() }
        }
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
        val transferEncoding = headers["transfer-encoding"]?.trim()?.lowercase()
        val isChunked = transferEncoding == "chunked"
        if (transferEncoding != null && !isChunked) return badRequest()
        val active = lease
        return try {
            val bytes = if (isChunked) {
                readChunkedBounded(session.inputStream, MAX_REQUEST_BODY_BYTES)
            } else {
                val length = ExternalChatRequestBodyReader.parseContentLengthHeader(headers["content-length"])
                    ?: return badRequest()
                if (length !in 1L..MAX_REQUEST_BODY_BYTES.toLong()) return badRequest()
                ExternalChatRequestBodyReader.readBytes(session.inputStream, length, MAX_REQUEST_BODY_BYTES)
            }
            if (bytes.isEmpty()) return badRequest()
            val rpc = JSONObject(String(bytes, Charsets.UTF_8))
            if (rpc.optString("jsonrpc") != "2.0") return badRequest()
            val method = rpc.getString("method")
            val id = rpc.opt("id")
            if (id == null && method.startsWith("notifications/")) {
                return newFixedLengthResponse(Response.Status.ACCEPTED, "text/plain", "")
                    .also { it.closeConnection(true) }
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
            // Always close loopback HTTP connections after each JSON-RPC response so HTTP/1.1
            // keep-alive pools (e.g., Go net/http) never serialize or stall concurrent tool calls
            // across half-closed sockets.
            newFixedLengthResponse(Response.Status.OK, "application/json", reply.toString())
                .also { it.closeConnection(true) }
        } catch (_: Exception) {
            badRequest()
        }
    }

    private fun readChunkedBounded(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val line = readAsciiLine(input, 128) ?: throw EOFException("Unexpected EOF in chunk size")
            val sizeHex = line.substringBefore(';').trim()
            val chunkSize = sizeHex.toIntOrNull(16) ?: throw IllegalArgumentException("Invalid chunk size")
            if (chunkSize < 0) throw IllegalArgumentException("Negative chunk size")
            if (chunkSize == 0) {
                // Consume optional trailer lines up to terminating empty line.
                var trailers = 0
                while (trailers < 32) {
                    val trailer = readAsciiLine(input, 512) ?: break
                    if (trailer.isEmpty()) break
                    trailers++
                }
                break
            }
            if (out.size() + chunkSize > maxBytes) throw IllegalArgumentException("Chunked payload too large")
            var remaining = chunkSize
            while (remaining > 0) {
                val n = input.read(buf, 0, minOf(remaining, buf.size))
                if (n < 0) throw EOFException("Unexpected EOF in chunk body")
                if (n > 0) {
                    out.write(buf, 0, n)
                    remaining -= n
                }
            }
            val cr = input.read()
            val lf = if (cr == '\r'.code) input.read() else cr
            if (lf != '\n'.code) throw IllegalArgumentException("Missing chunk terminator")
        }
        return out.toByteArray()
    }

    private fun readAsciiLine(input: InputStream, maxLen: Int): String? {
        val sb = StringBuilder()
        while (sb.length <= maxLen) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) {
                if (sb.isNotEmpty() && sb[sb.length - 1] == '\r') sb.setLength(sb.length - 1)
                return sb.toString()
            }
            sb.append(b.toChar())
        }
        throw IllegalArgumentException("Chunk header line too long")
    }

    companion object {
        private const val SOCKET_TIMEOUT_MS = 60_000
        private const val MAX_REQUEST_BODY_BYTES = 524_288
    }

    internal fun instructions() = buildString {
        append("Native tools use a separate private Android directory and restricted network. ")
        append("Never pass private runtime paths or binary data to Kiyori tools. ")
        val workspaceGuidance = com.kiyori.capability.engines.RuntimeWorkspacePromptContract.buildAcpWorkspaceGuidance(
            bindings = workspaceBindings,
            fallbackRoots = workspaceRoots,
            hasFsWrite = "kiyori_fs_write" in declared,
            hasTerminal = "kiyori_terminal_exec" in declared,
        )
        if (workspaceGuidance.isNotBlank()) append(workspaceGuidance)
        if ("kiyori_fs_list" in declared) append("Use kiyori_fs_list to inspect Kiyori workspace roots. ")
        if ("kiyori_fs_write" in declared) {
            append("For requested reports and text files use kiyori_fs_write in the authorized workspace. ")
            append("Private report links cannot be opened by the user. ")
        }
        if ("kiyori_terminal_exec" in declared) {
            append("Use kiyori_terminal_exec for authorized Linux development commands in the primary Kiyori workspace. ")
        }
        if ("kiyori_plan_update" in declared) {
            append("Use kiyori_plan_update to sync the conversation goal and task checklist to Kiyori's workspace progress bar. ")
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
