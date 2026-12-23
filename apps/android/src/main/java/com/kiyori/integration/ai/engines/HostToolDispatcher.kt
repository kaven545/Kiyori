package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.capability.engines.ToolFailure
import com.kiyori.capability.engines.ToolFailureAttempt
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Explicit immutable security & ownership scope required for every host tool invocation
 * (Chapter 06.4 / F13 / B08-05..B08-06).
 *
 * Never falls back to a global foreground chat singleton when [ownerChatId] or [subjectRef]
 * is missing across coroutine hops.
 */
data class ToolExecutionScope(
    val ownerChatId: String,
    val subjectRef: String,
    val runId: String,
    val targetMessageId: Long? = null,
    val permissionPreset: CodexPermissionPreset = CodexPermissionPreset.ASK,
    /** null = inherit parent/global; emptySet() = explicit deny-all! */
    val allowedToolIds: Set<String>? = null,
    val forbiddenToolIds: Set<String> = emptySet(),
    val characterAllowedTools: Set<String>? = null,
    val characterForbiddenTools: Set<String> = emptySet(),
    val callDepth: Int = 0,
    val maxCallDepth: Int = 3,
    val maxSubCallsPerBatch: Int = 16,
) {
    /**
     * Derives a child scope for a nested extension call:
     * - Allow sets intersect (emptySet stays emptySet; null inherits)
     * - Deny sets union (any deny always wins!)
     */
    fun narrowForNestedCall(
        nestedAllowed: Set<String>? = null,
        nestedForbidden: Set<String> = emptySet(),
    ): ToolExecutionScope {
        val mergedAllowed = intersectOptionalSets(allowedToolIds, nestedAllowed)
        return copy(
            allowedToolIds = mergedAllowed,
            forbiddenToolIds = forbiddenToolIds + nestedForbidden,
            callDepth = callDepth + 1,
        )
    }

    companion object {
        fun intersectOptionalSets(a: Set<String>?, b: Set<String>?): Set<String>? = when {
            a == null -> b
            b == null -> a
            else -> a.intersect(b)
        }
    }
}

sealed interface ToolDispatchDecision {
    data class Permitted(val canonicalToolName: String) : ToolDispatchDecision
    data class Denied(val failure: ToolFailure) : ToolDispatchDecision
}

/**
 * Single authoritative admission, scope verification, nested-call narrowing, structured error
 * preservation, and byte-bounded JSON catalog pagination utility (Chapter 06.4–06.5 / F12 / F13).
 */
object HostToolDispatcher {

    private val SENSITIVE_TOOL_PREFIXES = setOf(
        "kiyori_fs_",
        "kiyori_terminal_",
        "kiyori_memory_",
        "kiyori_plan_",
        "kiyori_artifact_",
        "kiyori_web_",
        "kiyori_visit_",
        "kiyori_image",
        "kiyori_call_extension",
        "read_file",
        "write_file",
        "delete_file",
        "shell",
        "terminal",
        "memory",
        "chat",
    )

    private val RECURSIVE_BLOCKED_NAMES = setOf(
        "search",
        "proxy",
        "tool_search",
        "use_package",
        "package_proxy",
        "kiyori_call_extension",
        "kiyori_list_extensions",
    )

    /**
     * Evaluates whether [rawToolName] (resolved via optional [aliasMap]) may execute under [scope].
     * Strictly refuses sensitive tools when [scope] is null or missing identity (B08-06),
     * enforces depth limits, blocks recursive/forbidden aliases, and intersects allow/deny sets (B08-05).
     */
    fun authorize(
        scope: ToolExecutionScope?,
        rawToolName: String,
        isMutating: Boolean,
        aliasMap: Map<String, String> = emptyMap(),
        isNestedExtensionCall: Boolean = false,
    ): ToolDispatchDecision {
        val traceRef = "tr_${UUID.randomUUID().toString().take(8)}"
        val trimmed = rawToolName.trim()
        if (trimmed.isEmpty()) {
            return ToolDispatchDecision.Denied(
                ToolFailure(
                    code = "INVALID_TOOL_NAME",
                    stage = "validation",
                    safeMessage = "工具名称不能为空。",
                    traceRef = traceRef,
                ),
            )
        }

        // Resolve alias once (rejects multi-hop alias chains / recursion)
        val canonical = aliasMap[trimmed] ?: aliasMap[trimmed.lowercase()] ?: trimmed
        val lower = canonical.lowercase()
        val pkgPrefix = lower.substringBefore(':', missingDelimiterValue = "")

        val isSensitive = isMutating || SENSITIVE_TOOL_PREFIXES.any { lower.startsWith(it) || pkgPrefix.startsWith(it) }
        if (scope == null || scope.ownerChatId.isBlank() || scope.subjectRef.isBlank()) {
            if (isSensitive) {
                return ToolDispatchDecision.Denied(
                    ToolFailure(
                        code = "MISSING_TOOL_CONTEXT",
                        stage = "authorization",
                        safeMessage = "缺少有效的对话授权上下文，已拒绝执行敏感操作。",
                        traceRef = traceRef,
                    ),
                )
            }
        }

        val activeScope = scope ?: return ToolDispatchDecision.Permitted(canonical)

        if (activeScope.callDepth > activeScope.maxCallDepth) {
            return ToolDispatchDecision.Denied(
                ToolFailure(
                    code = "NESTED_CALL_DEPTH_EXCEEDED",
                    stage = "authorization",
                    safeMessage = "嵌套工具调用超过安全深度上限。",
                    traceRef = traceRef,
                ),
            )
        }

        if (isNestedExtensionCall && lower in RECURSIVE_BLOCKED_NAMES) {
            return ToolDispatchDecision.Denied(
                ToolFailure(
                    code = "RECURSIVE_EXTENSION_FORBIDDEN",
                    stage = "authorization",
                    safeMessage = "禁止通过通用扩展递归调用受限元工具。",
                    traceRef = traceRef,
                ),
            )
        }

        // Deny union always wins!
        val allForbidden = (activeScope.forbiddenToolIds + activeScope.characterForbiddenTools)
            .map { it.lowercase() }
            .toSet()
        if (lower in allForbidden || (pkgPrefix.isNotEmpty() && pkgPrefix in allForbidden)) {
            return ToolDispatchDecision.Denied(
                ToolFailure(
                    code = "TOOL_FORBIDDEN_BY_POLICY",
                    stage = "authorization",
                    safeMessage = "该工具已被权限策略或角色规则禁用。",
                    traceRef = traceRef,
                ),
            )
        }

        // Allow intersection: null = inherit, emptySet() = explicit deny-all!
        val effectiveAllowed = ToolExecutionScope.intersectOptionalSets(
            activeScope.allowedToolIds?.map { it.lowercase() }?.toSet(),
            activeScope.characterAllowedTools?.map { it.lowercase() }?.toSet(),
        )
        if (effectiveAllowed != null && lower !in effectiveAllowed &&
            (pkgPrefix.isEmpty() || pkgPrefix !in effectiveAllowed)
        ) {
            return ToolDispatchDecision.Denied(
                ToolFailure(
                    code = "TOOL_NOT_IN_ALLOWED_SET",
                    stage = "authorization",
                    safeMessage = "该工具不在当前对话或角色的允许清单内。",
                    traceRef = traceRef,
                ),
            )
        }

        if (activeScope.permissionPreset == CodexPermissionPreset.READ_ONLY &&
            (isMutating || EngineToolCatalog.isLikelyMutatingExtension(lower))
        ) {
            return ToolDispatchDecision.Denied(
                ToolFailure(
                    code = "READ_ONLY_MUTATION_FORBIDDEN",
                    stage = "authorization",
                    safeMessage = "当前对话处于只读模式，禁止执行写入、执行或状态修改工具。",
                    traceRef = traceRef,
                ),
            )
        }

        return ToolDispatchDecision.Permitted(canonical)
    }

    /**
     * Preserves structured error details (`code`, `statusCode`/`httpStatus`, `attempts`, `field`,
     * `range`, `retryAfterSeconds`) when bridging extension results where BOTH `errorText` and
     * a structured `resultText` JSON may exist (F12 / B08-08).
     */
    fun projectExtensionFailure(
        errorText: String?,
        resultText: String?,
        traceRef: String = "tr_${UUID.randomUUID().toString().take(8)}",
    ): String {
        val parsed = resultText?.trim()?.takeIf { it.startsWith("{") }?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }
        if (parsed != null) {
            val code = parsed.optString("code").ifBlank {
                if (parsed.has("statusCode")) "UPSTREAM_HTTP_ERROR" else "EXTENSION_FAILED"
            }
            val stage = parsed.optString("stage").ifBlank {
                if (parsed.has("statusCode") && !parsed.isNull("statusCode")) "upstream_http" else "extension"
            }
            val httpStatus = when {
                parsed.has("httpStatus") && !parsed.isNull("httpStatus") -> parsed.optInt("httpStatus").takeIf { it > 0 }
                parsed.has("statusCode") && !parsed.isNull("statusCode") -> parsed.optInt("statusCode").takeIf { it > 0 }
                else -> null
            }
            val retryAfter = if (parsed.has("retryAfterSeconds") && !parsed.isNull("retryAfterSeconds")) {
                parsed.optLong("retryAfterSeconds").takeIf { it >= 0L }
            } else null
            val field = parsed.optString("field").takeIf { it.isNotBlank() }
            val rangeArr = parsed.optJSONArray("range")
            val rangeMin = if (rangeArr != null && rangeArr.length() == 2) rangeArr.optLong(0) else null
            val rangeMax = if (rangeArr != null && rangeArr.length() == 2) rangeArr.optLong(1) else null
            val attemptsArr = parsed.optJSONArray("attempts")
            val attempts = buildList {
                if (attemptsArr != null) {
                    for (i in 0 until attemptsArr.length()) {
                        val a = attemptsArr.optJSONObject(i) ?: continue
                        add(
                            ToolFailureAttempt(
                                attemptIndex = a.optInt("keyIndex", i + 1),
                                statusCode = if (a.has("statusCode") && !a.isNull("statusCode")) a.optInt("statusCode") else null,
                                safeMessage = a.optString("message", a.optString("safeMessage", "")).take(240),
                                maskedKey = a.optString("maskedKey").takeIf { it.isNotBlank() },
                            ),
                        )
                    }
                }
            }
            val safeMessage = parsed.optString("safeMessage")
                .ifBlank { parsed.optString("message") }
                .ifBlank { errorText.orEmpty() }
                .ifBlank { "扩展调用失败" }
                .take(400)
            val failure = ToolFailure(
                code = code,
                stage = stage,
                safeMessage = safeMessage,
                field = field,
                rangeMin = rangeMin,
                rangeMax = rangeMax,
                httpStatus = httpStatus,
                retryAfterSeconds = retryAfter,
                attempts = attempts,
                retryPolicy = parsed.optString("retryPolicy").ifBlank {
                    when (httpStatus) {
                        429 -> "retry_after"
                        400, 422 -> "change_input"
                        else -> "do_not_retry"
                    }
                },
                traceRef = parsed.optString("traceRef").ifBlank { traceRef },
            )
            return failure.toSafeJson().toString()
        }
        return ToolFailure(
            code = "EXTENSION_FAILED",
            stage = "extension",
            safeMessage = (errorText?.takeIf { it.isNotBlank() } ?: resultText ?: "扩展调用失败").take(400),
            traceRef = traceRef,
        ).toSafeJson().toString()
    }

    /**
     * Paginates an extension catalog strictly by UTF-8 serialized byte budget BEFORE emitting JSON,
     * guaranteeing valid, complete JSON on every page (never slices mid-JSON, B08-09).
     */
    fun paginateCatalogByUtf8Budget(
        items: List<JSONObject>,
        cursor: Int,
        maxItemsPerPage: Int = 50,
        maxUtf8Bytes: Int = 24 * 1024,
        snapshotFingerprint: String,
    ): JSONObject {
        val safeCursor = cursor.coerceAtLeast(0)
        val safeLimit = maxItemsPerPage.coerceIn(1, 50)
        val pageArray = JSONArray()
        var usedBytes = 256 // reserve envelope overhead
        var index = safeCursor
        var truncatedSingleItem = false

        while (index < items.size && pageArray.length() < safeLimit) {
            val item = items[index]
            val serialized = item.toString()
            val itemBytes = serialized.toByteArray(Charsets.UTF_8).size + 2
            if (usedBytes + itemBytes > maxUtf8Bytes) {
                if (pageArray.length() == 0) {
                    // Single item exceeds page budget: emit compact summary with `detailAvailable=true` so JSON stays valid!
                    val compact = JSONObject()
                        .put("id", item.optString("id"))
                        .put("name", item.optString("name"))
                        .put("category", item.optString("category"))
                        .put("summaryTruncated", true)
                        .put("detailAvailable", true)
                    pageArray.put(compact)
                    index++
                    truncatedSingleItem = true
                }
                break
            }
            pageArray.put(item)
            usedBytes += itemBytes
            index++
        }

        val hasMore = index < items.size
        return JSONObject()
            .put("snapshotFingerprint", snapshotFingerprint)
            .put("totalCount", items.size)
            .put("returnedCount", pageArray.length())
            .put("cursor", safeCursor)
            .put("nextCursor", if (hasMore) index else JSONObject.NULL)
            .put("hasMore", hasMore)
            .put("truncatedSingleItem", truncatedSingleItem)
            .put("items", pageArray)
    }
}
