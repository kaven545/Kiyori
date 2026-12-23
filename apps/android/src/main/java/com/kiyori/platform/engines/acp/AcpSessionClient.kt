package com.kiyori.platform.engines.acp

import org.json.JSONArray
import org.json.JSONObject

data class AcpClientCapabilities(
    val readTextFile: Boolean = false,
    val writeTextFile: Boolean = false,
    val terminal: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put(
            "fs",
            JSONObject()
                .put("readTextFile", readTextFile)
                .put("writeTextFile", writeTextFile),
        )
        .put("terminal", terminal)
}

data class AcpAgentCapabilities(
    val protocolVersion: Int,
    val loadSession: Boolean,
    val resumeSession: Boolean = false,
    val promptImage: Boolean,
    val promptAudio: Boolean,
    val promptEmbeddedContext: Boolean,
    val agentName: String?,
    val agentVersion: String?,
    val httpMcp: Boolean = false,
)

data class AcpConfigOptionValue(
    val value: String,
    val name: String,
    val description: String? = null,
    val groupName: String? = null,
)

data class AcpConfigOption(
    val id: String,
    val name: String,
    val category: String?,
    val currentValue: String?,
    val options: List<AcpConfigOptionValue>,
)

data class AcpSessionInfo(
    val sessionId: String,
    val configOptions: List<AcpConfigOption> = emptyList(),
)

data class AcpPermissionOption(
    val optionId: String,
    val name: String,
    val kind: String,
)

data class AcpPermissionRequest(
    val rpcId: AcpRpcId,
    val sessionId: String,
    val toolCallId: String?,
    val title: String,
    val options: List<AcpPermissionOption>,
)

data class AcpPromptResult(
    val stopReason: String,
    val usage: JSONObject? = null,
)

/**
 * High-level ACP v1 session protocol client.
 *
 * Enforces:
 * - Strict `protocolVersion = 1` handshake and capability intersection (default: NO phone fs/terminal).
 * - `session/load` is only invoked when the agent explicitly advertised `loadSession = true`.
 * - Single in-flight `session/prompt` settled by explicit `stopReason`.
 * - Dynamic config options (`model`, `thought_level`, `mode`) via `session/set_config_option`.
 * - Strict `session/request_permission` reply validation (`selected` with advertised `optionId`, or `cancelled`).
 */
class AcpSessionClient(
    private val connection: AcpConnection,
    private val clientVersion: String = "0.1.0",
    private val clientCapabilities: AcpClientCapabilities = AcpClientCapabilities(),
) {
    @Volatile
    var negotiatedCapabilities: AcpAgentCapabilities? = null
        private set

    suspend fun initialize(timeoutMs: Long = 15_000L): AcpAgentCapabilities {
        val params = JSONObject()
            .put("protocolVersion", PROTOCOL_VERSION_V1)
            .put("clientCapabilities", clientCapabilities.toJson())
            .put(
                "clientInfo",
                JSONObject()
                    .put("name", "kiyori")
                    .put("title", "Kiyori")
                    .put("version", clientVersion),
            )
        val result = connection.request("initialize", params, timeoutMs)
        val serverVersion = result.optInt("protocolVersion", -1)
        if (serverVersion != PROTOCOL_VERSION_V1) {
            throw AcpRpcErrorException(-32002, "Unsupported ACP protocolVersion: $serverVersion")
        }
        val agentCaps = result.optJSONObject("agentCapabilities") ?: JSONObject()
        val promptCaps = agentCaps.optJSONObject("promptCapabilities") ?: JSONObject()
        val sessionCaps = agentCaps.optJSONObject("sessionCapabilities") ?: JSONObject()
        val agentInfo = result.optJSONObject("agentInfo")
        val supportsResume = agentCaps.optBoolean("resumeSession", false) ||
            sessionCaps.opt("resume") != null && sessionCaps.optBoolean("resume", true)
        return AcpAgentCapabilities(
            protocolVersion = serverVersion,
            httpMcp = agentCaps.optJSONObject("mcpCapabilities")?.optBoolean("http") == true,
            loadSession = agentCaps.optBoolean("loadSession", false),
            resumeSession = supportsResume,
            promptImage = promptCaps.optBoolean("image", false),
            promptAudio = promptCaps.optBoolean("audio", false),
            promptEmbeddedContext = promptCaps.optBoolean("embeddedContext", false),
            agentName = agentInfo?.optString("name")?.takeIf { it.isNotBlank() },
            agentVersion = agentInfo?.optString("version")?.takeIf { it.isNotBlank() },
        ).also { negotiatedCapabilities = it }
    }

    suspend fun createSession(
        cwd: String,
        mcpServers: JSONArray = JSONArray(),
        timeoutMs: Long = 15_000L,
    ): AcpSessionInfo {
        val params = JSONObject()
            .put("cwd", cwd)
            .put("mcpServers", mcpServers)
        val result = connection.request("session/new", params, timeoutMs)
        val sessionId = result.optString("sessionId").trim()
        require(sessionId.isNotEmpty()) { "ACP_MISSING_SESSION_ID" }
        return AcpSessionInfo(
            sessionId = sessionId,
            configOptions = parseConfigOptions(result.optJSONArray("configOptions")),
        )
    }

    suspend fun loadSession(
        sessionId: String,
        cwd: String,
        mcpServers: JSONArray = JSONArray(),
        timeoutMs: Long = 15_000L,
    ): AcpSessionInfo {
        val caps = negotiatedCapabilities
        check(caps?.loadSession == true) { "ACP_LOAD_SESSION_UNSUPPORTED" }
        val params = JSONObject()
            .put("sessionId", sessionId)
            .put("cwd", cwd)
            .put("mcpServers", mcpServers)
        val result = connection.request("session/load", params, timeoutMs)
        val returnedId = result.optString("sessionId").trim().ifEmpty { sessionId }
        check(returnedId == sessionId) { "ACP_SESSION_ID_MISMATCH" }
        return AcpSessionInfo(
            sessionId = returnedId,
            configOptions = parseConfigOptions(result.optJSONArray("configOptions")),
        )
    }

    suspend fun resumeSession(
        sessionId: String,
        cwd: String,
        mcpServers: JSONArray = JSONArray(),
        timeoutMs: Long = 15_000L,
    ): AcpSessionInfo {
        val caps = negotiatedCapabilities
        check(caps?.resumeSession == true) { "ACP_RESUME_SESSION_UNSUPPORTED" }
        val params = JSONObject()
            .put("sessionId", sessionId)
            .put("cwd", cwd)
            .put("mcpServers", mcpServers)
        val result = connection.request("session/resume", params, timeoutMs)
        val returnedId = result.optString("sessionId").trim().ifEmpty { sessionId }
        check(returnedId == sessionId) { "ACP_SESSION_ID_MISMATCH" }
        return AcpSessionInfo(
            sessionId = returnedId,
            configOptions = parseConfigOptions(result.optJSONArray("configOptions")),
        )
    }

    suspend fun setConfigOption(
        sessionId: String,
        configId: String,
        value: String,
        timeoutMs: Long = 15_000L,
    ): List<AcpConfigOption> {
        val params = JSONObject()
            .put("sessionId", sessionId)
            .put("configId", configId)
            .put("value", value)
        val result = connection.request("session/set_config_option", params, timeoutMs)
        return parseConfigOptions(result.optJSONArray("configOptions"))
    }

    suspend fun prompt(
        sessionId: String,
        promptText: String,
        timeoutMs: Long = 600_000L,
    ): AcpPromptResult {
        val promptBlocks = JSONArray().put(
            JSONObject()
                .put("type", "text")
                .put("text", promptText),
        )
        val params = JSONObject()
            .put("sessionId", sessionId)
            .put("prompt", promptBlocks)
        val result = connection.request("session/prompt", params, timeoutMs)
        val stopReason = result.optString("stopReason").trim()
        require(stopReason.isNotEmpty()) { "ACP_MISSING_STOP_REASON" }
        return AcpPromptResult(stopReason, result.optJSONObject("usage"))
    }

    fun cancel(sessionId: String) {
        connection.notify("session/cancel", JSONObject().put("sessionId", sessionId))
    }

    companion object {
        const val PROTOCOL_VERSION_V1: Int = 1

        fun parsePermissionRequest(req: AcpIncomingRequest): AcpPermissionRequest {
            val p = req.params
            val sessionId = (p.opt("sessionId") as? String).orEmpty()
            val toolCall = p.optJSONObject("toolCall")
            val toolCallId = (toolCall?.opt("toolCallId") as? String)?.takeIf { it.isNotBlank() }
            val title = toolCall?.optString("title")?.takeIf { it.isNotBlank() }
                ?: p.optString("title").ifBlank { "ACP 权限确认" }
            val optionsArr = p.optJSONArray("options") ?: JSONArray()
            // Fail-closed: NEVER default missing `kind` to `allow_once`, and drop duplicate optionIds
            // so malformed or adversarial permission payloads cannot smuggle an approval.
            val rawOptions = mutableListOf<AcpPermissionOption>()
            val seenCounts = LinkedHashMap<String, Int>()
            for (i in 0 until optionsArr.length()) {
                val opt = optionsArr.optJSONObject(i) ?: continue
                val optionId = (opt.opt("optionId") as? String)?.takeIf { it == it.trim() } ?: continue
                if (optionId.isEmpty()) continue
                seenCounts[optionId] = (seenCounts[optionId] ?: 0) + 1
                rawOptions += AcpPermissionOption(
                    optionId = optionId,
                    name = opt.optString("name").ifBlank { optionId },
                    kind = (opt.opt("kind") as? String).orEmpty(),
                )
            }
            val options = rawOptions.filter { (seenCounts[it.optionId] ?: 0) == 1 && it.kind.isNotEmpty() }
            return AcpPermissionRequest(
                rpcId = req.id,
                sessionId = sessionId,
                toolCallId = toolCallId,
                title = title,
                options = options,
            )
        }

        fun buildPermissionSelectedOutcome(optionId: String): JSONObject =
            JSONObject().put(
                "outcome",
                JSONObject()
                    .put("outcome", "selected")
                    .put("optionId", optionId),
            )

        fun buildPermissionCancelledOutcome(): JSONObject =
            JSONObject().put(
                "outcome",
                JSONObject().put("outcome", "cancelled"),
            )

        fun parseConfigOptions(arr: JSONArray?): List<AcpConfigOption> {
            if (arr == null) return emptyList()
            return buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    if (id.isEmpty()) continue
                    val valuesArr = obj.optJSONArray("options") ?: JSONArray()
                    val values = mutableListOf<AcpConfigOptionValue>()
                    val seenValues = LinkedHashSet<String>()
                    fun appendValue(v: JSONObject, groupName: String?) {
                        val valStr = v.optString("value").trim()
                        if (valStr.isNotEmpty() && seenValues.add(valStr)) {
                            values += AcpConfigOptionValue(
                                value = valStr,
                                name = v.optString("name").ifBlank { valStr },
                                description = v.optString("description").takeIf { it.isNotBlank() },
                                groupName = groupName,
                            )
                        }
                    }
                    for (j in 0 until valuesArr.length()) {
                        val entry = valuesArr.optJSONObject(j) ?: continue
                        val nestedOptions = entry.optJSONArray("options")
                        if (nestedOptions != null) {
                            // ACP v1 SessionConfigSelectGroup: { "group": "...", "name": "...", "options": [...] }
                            val groupLabel = entry.optString("name").takeIf { it.isNotBlank() }
                                ?: entry.optString("group").takeIf { it.isNotBlank() }
                            for (k in 0 until nestedOptions.length()) {
                                val nested = nestedOptions.optJSONObject(k) ?: continue
                                appendValue(nested, groupLabel)
                            }
                        } else {
                            appendValue(entry, null)
                        }
                    }
                    add(
                        AcpConfigOption(
                            id = id,
                            name = obj.optString("name").ifBlank { id },
                            category = obj.optString("category").takeIf { it.isNotBlank() },
                            currentValue = obj.optString("currentValue").takeIf { it.isNotBlank() },
                            options = values,
                        ),
                    )
                }
            }
        }
    }
}
