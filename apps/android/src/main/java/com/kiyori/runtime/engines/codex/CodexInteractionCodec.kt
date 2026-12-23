package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.InteractionAnswer
import com.kiyori.capability.engines.InteractionPayload
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.UserDecision
import java.net.URI
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

sealed interface InteractionDecodeResult {
    data class Accepted(val request: PendingRequestRef) : InteractionDecodeResult
    data class RejectedScope(val reason: String) : InteractionDecodeResult
    data class UnsupportedMethod(val method: String) : InteractionDecodeResult
}

/**
 * Strict method-specific codec for locked Codex `rust-v0.178.0` server requests & responses
 * (S05 / §5 / P01–P06).
 *
 * Enforces:
 * - Turn-scoped methods (`item/...`) REQUIRE a non-blank `turnId` matching `activeTurnId`; stale or
 *   missing `turnId` is NEVER filled in with the current turn!
 * - `mcpServer/elicitation/request` explicitly allows `turnId == null` while still validating
 *   `threadId` when present and blocking unknown JSON schema types from submitting fields.
 * - Unknown methods return [InteractionDecodeResult.UnsupportedMethod] so the session responds
 *   with JSON-RPC `-32601` and NEVER shows an "Allow" button.
 */
object CodexInteractionCodec {
    const val METHOD_COMMAND_APPROVAL = "item/commandExecution/requestApproval"
    const val METHOD_FILE_CHANGE_APPROVAL = "item/fileChange/requestApproval"
    const val METHOD_PERMISSIONS_APPROVAL = "item/permissions/requestApproval"
    const val METHOD_REQUEST_USER_INPUT = "item/tool/requestUserInput"
    const val METHOD_MCP_ELICITATION = "mcpServer/elicitation/request"

    fun decode(
        request: CodexInboundMessage.ServerRequest,
        hostEpoch: Long,
        expectedThreadId: String,
        activeTurnId: String?,
        policyRevision: Long,
        sessionInstanceId: String = "",
    ): InteractionDecodeResult {
        val params = request.params
        val reqThreadId = params.optString("threadId").trim()
        if (expectedThreadId.isNotBlank() && reqThreadId.isNotBlank() && reqThreadId != expectedThreadId) {
            return InteractionDecodeResult.RejectedScope("THREAD_ID_MISMATCH")
        }
        val effectiveThreadId = reqThreadId.ifBlank { expectedThreadId }
        val reqTurnId = params.optString("turnId").trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

        val method = request.method
        val isMcpElicitation = method == METHOD_MCP_ELICITATION
        if (!isMcpElicitation && method in TURN_SCOPED_METHODS) {
            // S05 / P02: Strictly require valid matching turnId — NEVER fabricate from activeTurnId!
            if (reqTurnId == null || activeTurnId.isNullOrBlank() || reqTurnId != activeTurnId) {
                return InteractionDecodeResult.RejectedScope("STALE_OR_MISSING_TURN_ID")
            }
        } else if (isMcpElicitation && reqTurnId != null && !activeTurnId.isNullOrBlank() && reqTurnId != activeTurnId) {
            return InteractionDecodeResult.RejectedScope("STALE_MCP_TURN_ID")
        }

        val itemId = params.optString("itemId").trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        val digest = sha256Hex("$sessionInstanceId|$hostEpoch|$method|$effectiveThreadId|${reqTurnId.orEmpty()}|${itemId.orEmpty()}|$params")

        return when (method) {
            METHOD_COMMAND_APPROVAL -> {
                val command = params.optString("command").trim()
                    .ifBlank { params.optString("parsedCmd").trim() }
                    .ifBlank { "执行命令" }
                val cwd = params.optString("cwd").trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                val reason = params.optString("reason").trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                // First-release policy: only intersect one-time accept & decline; never silently downgrade
                // structured policy amendments into plain accept.
                val rawDecisions = parseStringList(params.optJSONArray("availableDecisions"))
                val allowOnce = rawDecisions.isEmpty() || "accept" in rawDecisions
                val safeDecisions = buildList {
                    if (allowOnce) add("accept")
                    add("decline")
                }
                val payload = InteractionPayload.CommandApproval(
                    command = command.take(512),
                    cwd = cwd?.take(256),
                    reason = reason?.take(256),
                    allowOnceAvailable = allowOnce,
                )
                InteractionDecodeResult.Accepted(
                    PendingRequestRef(
                        hostEpoch = hostEpoch,
                        threadId = effectiveThreadId,
                        turnId = reqTurnId.orEmpty(),
                        rpcId = request.idKey,
                        itemId = itemId,
                        requestDigest = digest,
                        policyRevision = policyRevision,
                        requestKind = method,
                        summary = (reason ?: command).take(256),
                        affectedPaths = listOfNotNull(cwd),
                        availableDecisions = safeDecisions,
                        sessionInstanceId = sessionInstanceId,
                        payload = payload,
                    ),
                )
            }

            METHOD_FILE_CHANGE_APPROVAL -> {
                val paths = extractFilePaths(params)
                val reason = params.optString("reason").trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                val summary = reason ?: if (paths.isNotEmpty()) {
                    "修改 ${paths.size} 个文件"
                } else {
                    "未提供文件清单"
                }
                val rawDecisions = parseStringList(params.optJSONArray("availableDecisions"))
                val allowOnce = rawDecisions.isEmpty() || "accept" in rawDecisions
                val safeDecisions = buildList {
                    if (allowOnce) add("accept")
                    add("decline")
                }
                val payload = InteractionPayload.FileChangeApproval(
                    paths = paths,
                    summary = summary.take(256),
                    scopeLabel = params.optString("grantRoot").trim().takeIf { it.isNotEmpty() } ?: "配套组件工作区",
                    allowOnceAvailable = allowOnce,
                )
                InteractionDecodeResult.Accepted(
                    PendingRequestRef(
                        hostEpoch = hostEpoch,
                        threadId = effectiveThreadId,
                        turnId = reqTurnId.orEmpty(),
                        rpcId = request.idKey,
                        itemId = itemId,
                        requestDigest = digest,
                        policyRevision = policyRevision,
                        requestKind = method,
                        summary = summary.take(256),
                        affectedPaths = paths,
                        availableDecisions = safeDecisions,
                        sessionInstanceId = sessionInstanceId,
                        payload = payload,
                    ),
                )
            }

            METHOD_PERMISSIONS_APPROVAL -> {
                val permObj = params.optJSONObject("permissions") ?: JSONObject()
                val options = mutableListOf<InteractionPayload.PermissionGrantOption>()
                val directories = mutableListOf<String>()
                val keys = permObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = permObj.opt(k)
                    if (v == null || v == JSONObject.NULL) continue
                    val label = when (k) {
                        "fileSystem" -> "工作区文件访问"
                        "network" -> "网络访问"
                        else -> k
                    }
                    if (k == "fileSystem" && v is JSONObject) {
                        listOf("read", "write").forEach { mode ->
                            val arr = v.optJSONArray(mode)
                            if (arr != null) {
                                for (i in 0 until arr.length()) {
                                    val dir = arr.optString(i).trim()
                                    if (dir.isNotEmpty()) directories += "$mode: $dir"
                                }
                            }
                        }
                    }
                    options += InteractionPayload.PermissionGrantOption(
                        key = k,
                        label = label,
                        description = if (k == "fileSystem" && directories.isNotEmpty()) {
                            directories.joinToString(" · ").take(200)
                        } else null,
                    )
                }
                val reason = params.optString("reason").trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                // Always clamp requested scope to "turn" (never silently widen to "session").
                val payload = InteractionPayload.PermissionsApproval(
                    requestedPermissions = options,
                    requestedScope = "turn",
                    directories = directories,
                    reason = reason?.take(256),
                )
                InteractionDecodeResult.Accepted(
                    PendingRequestRef(
                        hostEpoch = hostEpoch,
                        threadId = effectiveThreadId,
                        turnId = reqTurnId.orEmpty(),
                        rpcId = request.idKey,
                        itemId = itemId,
                        requestDigest = digest,
                        policyRevision = policyRevision,
                        requestKind = method,
                        summary = (reason ?: "Codex 请求额外运行权限（仅本轮有效）").take(256),
                        affectedPaths = directories,
                        availableDecisions = listOf("accept", "decline"),
                        sessionInstanceId = sessionInstanceId,
                        payload = payload,
                    ),
                )
            }

            METHOD_REQUEST_USER_INPUT -> {
                val qArr = params.optJSONArray("questions")
                val questions = buildList {
                    if (qArr != null) {
                        for (i in 0 until qArr.length()) {
                            val qObj = qArr.optJSONObject(i) ?: continue
                            val qId = qObj.optString("id").trim().ifBlank { "q_$i" }
                            val prompt = qObj.optString("question").trim()
                                .ifBlank { qObj.optString("prompt").trim() }
                                .ifBlank { qObj.optString("header").trim() }
                                .ifBlank { "请提供补充信息" }
                            val header = qObj.optString("header").trim().takeIf { it.isNotEmpty() }
                            val optsArr = qObj.optJSONArray("options")
                            val opts = buildList {
                                if (optsArr != null) {
                                    for (j in 0 until optsArr.length()) {
                                        val oObj = optsArr.optJSONObject(j)
                                        if (oObj != null) {
                                            val lbl = oObj.optString("label").trim()
                                            if (lbl.isNotEmpty()) {
                                                add(
                                                    InteractionPayload.UserInputOption(
                                                        label = lbl,
                                                        description = oObj.optString("description").trim().takeIf { it.isNotEmpty() },
                                                    ),
                                                )
                                            }
                                        } else {
                                            val rawStr = optsArr.optString(j).trim()
                                            if (rawStr.isNotEmpty()) add(InteractionPayload.UserInputOption(rawStr))
                                        }
                                    }
                                }
                            }
                            val allowOther = qObj.optBoolean("isOther", opts.isEmpty())
                            val isSecret = qObj.optBoolean("isSecret", false)
                            add(
                                InteractionPayload.UserInputQuestion(
                                    id = qId,
                                    header = header,
                                    prompt = prompt.take(400),
                                    options = opts,
                                    allowFreeText = allowOther || opts.isEmpty(),
                                    isSecret = isSecret,
                                ),
                            )
                        }
                    }
                }
                if (questions.isEmpty()) {
                    return InteractionDecodeResult.RejectedScope("EMPTY_USER_INPUT_QUESTIONS")
                }
                val isBlocking = params.optBoolean("isBlocking", true)
                val payload = InteractionPayload.UserInputRequest(
                    questions = questions,
                    isBlocking = isBlocking,
                )
                InteractionDecodeResult.Accepted(
                    PendingRequestRef(
                        hostEpoch = hostEpoch,
                        threadId = effectiveThreadId,
                        turnId = reqTurnId.orEmpty(),
                        rpcId = request.idKey,
                        itemId = itemId,
                        requestDigest = digest,
                        policyRevision = policyRevision,
                        requestKind = method,
                        summary = questions.first().prompt.take(256),
                        availableDecisions = listOf("accept", "decline"),
                        sessionInstanceId = sessionInstanceId,
                        payload = payload,
                    ),
                )
            }

            METHOD_MCP_ELICITATION -> {
                val serverName = params.optString("serverName").trim().ifBlank { "MCP 服务" }
                val mode = params.optString("mode").trim().lowercase().ifBlank { "form" }
                val message = params.optString("message").trim().ifBlank { "$serverName 请求补充信息" }
                val rawUrl = params.optString("url").trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
                val targetHost = rawUrl?.let { u ->
                    runCatching { URI(u) }.getOrNull()?.takeIf { it.scheme == "https" }?.host
                }
                val (fields, unsupportedSchema) = if (mode == "form") {
                    parseMcpFormSchema(params.optJSONObject("requestedSchema"))
                } else {
                    emptyList<InteractionPayload.McpFormField>() to (mode != "url")
                }
                val payload = InteractionPayload.McpElicitationRequest(
                    serverName = serverName.take(80),
                    mode = if (mode in setOf("form", "url")) mode else "unknown",
                    message = message.take(400),
                    fields = fields,
                    url = rawUrl?.takeIf { targetHost != null },
                    targetHost = targetHost,
                    hasUnsupportedSchema = unsupportedSchema,
                )
                InteractionDecodeResult.Accepted(
                    PendingRequestRef(
                        hostEpoch = hostEpoch,
                        threadId = effectiveThreadId,
                        turnId = reqTurnId.orEmpty(),
                        rpcId = request.idKey,
                        itemId = itemId,
                        requestDigest = digest,
                        policyRevision = policyRevision,
                        requestKind = method,
                        summary = "$serverName · ${message.take(200)}",
                        availableDecisions = if (unsupportedSchema) listOf("decline", "cancel") else listOf("accept", "decline", "cancel"),
                        sessionInstanceId = sessionInstanceId,
                        payload = payload,
                    ),
                )
            }

            else -> InteractionDecodeResult.UnsupportedMethod(method)
        }
    }

    /**
     * Encodes the exact locked `rust-v0.178.0` JSON-RPC result payload for [request] and [answer] (S05 / P01).
     */
    fun encodeResponse(
        request: PendingRequestRef,
        originalParams: JSONObject,
        answer: InteractionAnswer,
    ): JSONObject = when (request.requestKind) {
        METHOD_COMMAND_APPROVAL,
        METHOD_FILE_CHANGE_APPROVAL -> {
            val dec = when (answer) {
                is InteractionAnswer.Decision -> {
                    val wire = answer.decision.wireValue
                    if (wire == "accept" && "accept" in request.availableDecisions) "accept" else "decline"
                }
                else -> "decline"
            }
            JSONObject().put("decision", dec)
        }

        METHOD_PERMISSIONS_APPROVAL -> {
            val origPerms = originalParams.optJSONObject("permissions") ?: JSONObject()
            val grantedObj = JSONObject()
            when (answer) {
                is InteractionAnswer.PermissionsGrant -> {
                    // Only grant exact intersection with originally requested permissions; ALWAYS scope="turn".
                    for (key in answer.grantedPermissionKeys) {
                        if (origPerms.has(key) && !origPerms.isNull(key)) {
                            grantedObj.put(key, origPerms.get(key))
                        }
                    }
                }
                is InteractionAnswer.Decision -> {
                    // Decline -> empty permissions object with turn scope.
                }
                else -> Unit
            }
            JSONObject()
                .put("permissions", grantedObj)
                .put("scope", "turn")
        }

        METHOD_REQUEST_USER_INPUT -> {
            val answersObj = JSONObject()
            val payload = request.payload as? InteractionPayload.UserInputRequest
            when (answer) {
                is InteractionAnswer.UserInputAnswers -> {
                    if (!answer.cancelled) {
                        val validIds = payload?.questions?.map { it.id }?.toSet()
                        answer.answersByQuestionId.forEach { (qId, values) ->
                            if (validIds == null || qId in validIds) {
                                val cleaned = values.map { it.trim() }.filter { it.isNotEmpty() }
                                if (cleaned.isNotEmpty()) {
                                    answersObj.put(qId, JSONObject().put("answers", JSONArray(cleaned)))
                                }
                            }
                        }
                    }
                }
                else -> {
                    // Explicit cancel/decline sends empty answers object rather than fabricating answers.
                }
            }
            JSONObject().put("answers", answersObj)
        }

        METHOD_MCP_ELICITATION -> {
            val payload = request.payload as? InteractionPayload.McpElicitationRequest
            when {
                payload?.hasUnsupportedSchema == true -> JSONObject()
                    .put("action", "decline")
                    .put("content", JSONObject.NULL)
                    .put("_meta", JSONObject.NULL)

                answer is InteractionAnswer.McpElicitationDecision && answer.action == "accept" -> {
                    val contentObj = JSONObject()
                    val fieldMap = payload?.fields?.associateBy { it.name }.orEmpty()
                    answer.formValues.forEach { (name, rawVal) ->
                        val spec = fieldMap[name] ?: return@forEach
                        when (spec.fieldType) {
                            "boolean" -> contentObj.put(name, rawVal.equals("true", ignoreCase = true))
                            "integer" -> rawVal.trim().toLongOrNull()?.let { contentObj.put(name, it) }
                            "number" -> rawVal.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.let { contentObj.put(name, it) }
                            "enum" -> if (rawVal in spec.enumValues) contentObj.put(name, rawVal)
                            else -> contentObj.put(name, rawVal)
                        }
                    }
                    JSONObject()
                        .put("action", "accept")
                        .put("content", if (payload?.mode == "form") contentObj else JSONObject.NULL)
                        .put("_meta", JSONObject.NULL)
                }

                answer is InteractionAnswer.McpElicitationDecision && answer.action == "cancel" ->
                    JSONObject()
                        .put("action", "cancel")
                        .put("content", JSONObject.NULL)
                        .put("_meta", JSONObject.NULL)

                else -> JSONObject()
                    .put("action", "decline")
                    .put("content", JSONObject.NULL)
                    .put("_meta", JSONObject.NULL)
            }
        }

        else -> JSONObject().put("decision", UserDecision.DECLINE.wireValue)
    }

    private fun parseMcpFormSchema(schema: JSONObject?): Pair<List<InteractionPayload.McpFormField>, Boolean> {
        if (schema == null) return emptyList<InteractionPayload.McpFormField>() to true
        val type = schema.optString("type").trim().lowercase()
        if (type != "object") return emptyList<InteractionPayload.McpFormField>() to true
        val props = schema.optJSONObject("properties") ?: return emptyList<InteractionPayload.McpFormField>() to false
        val requiredSet = parseStringList(schema.optJSONArray("required")).toSet()
        val fields = mutableListOf<InteractionPayload.McpFormField>()
        val keys = props.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            val fObj = props.optJSONObject(name) ?: return emptyList<InteractionPayload.McpFormField>() to true
            val fType = fObj.optString("type").trim().lowercase()
            val enumArr = parseStringList(fObj.optJSONArray("enum"))
            val normalizedType = when {
                enumArr.isNotEmpty() -> "enum"
                fType in SUPPORTED_MCP_FIELD_TYPES -> fType
                else -> return emptyList<InteractionPayload.McpFormField>() to true
            }
            val title = fObj.optString("title").trim().ifBlank { name }
            val desc = fObj.optString("description").trim().takeIf { it.isNotEmpty() }
            val isSecret = fObj.optString("format").equals("password", ignoreCase = true) ||
                name.contains("secret", ignoreCase = true) ||
                name.contains("token", ignoreCase = true) ||
                name.contains("password", ignoreCase = true)
            fields += InteractionPayload.McpFormField(
                name = name,
                label = title.take(80),
                fieldType = normalizedType,
                required = name in requiredSet,
                enumValues = enumArr,
                description = desc?.take(200),
                isSecret = isSecret,
            )
        }
        return fields to false
    }

    private fun extractFilePaths(params: JSONObject): List<String> {
        val out = LinkedHashSet<String>()
        parseStringList(params.optJSONArray("paths")).forEach { out += it }
        val changes = params.optJSONArray("changes")
        if (changes != null) {
            for (i in 0 until changes.length()) {
                val p = changes.optJSONObject(i)?.optString("path")?.trim().orEmpty()
                if (p.isNotEmpty()) out += p
            }
        }
        val grantRoot = params.optString("grantRoot").trim()
        if (out.isEmpty() && grantRoot.isNotEmpty() && !grantRoot.equals("null", ignoreCase = true)) {
            out += grantRoot
        }
        return out.toList()
    }

    private fun parseStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val value = array.optString(i).trim()
                if (value.isNotEmpty()) add(value)
            }
        }
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private val TURN_SCOPED_METHODS = setOf(
        METHOD_COMMAND_APPROVAL,
        METHOD_FILE_CHANGE_APPROVAL,
        METHOD_PERMISSIONS_APPROVAL,
        METHOD_REQUEST_USER_INPUT,
    )

    private val SUPPORTED_MCP_FIELD_TYPES = setOf("string", "boolean", "number", "integer")
}
