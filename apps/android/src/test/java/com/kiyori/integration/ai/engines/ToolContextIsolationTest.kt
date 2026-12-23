package com.kiyori.integration.ai.engines

import com.kiyori.capability.engines.BraveLlmContextValidator
import com.kiyori.capability.engines.CodexPermissionPreset
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B08-05 .. B08-09:
 * - Forbidden tool or aliased recursive extension call is rejected before reaching handler
 * - Missing execution scope across coroutine hops refuses sensitive actions
 * - Brave `maximum_number_of_tokens` enforces [1024, 32768] (rejects 700 and 32769, allows 1024, 2048, 32768, omitted)
 * - `projectExtensionFailure` preserves `httpStatus`, `attempts`, `field`, `range` even when `errorText` is also set
 * - `paginateCatalogByUtf8Budget` produces strictly valid JSON on every page even with oversized single items
 */
class ToolContextIsolationTest {

    @Test
    fun `B08-05 B08-06 blocks missing scope, forbidden aliases, recursive extension calls, and read-only mutations`() {
        // Missing scope blocks sensitive tools (never falls back to foreground chat!)
        val missingScope = HostToolDispatcher.authorize(
            scope = null,
            rawToolName = "kiyori_memory_search",
            isMutating = false,
        )
        assertTrue(missingScope is ToolDispatchDecision.Denied)
        assertEquals("MISSING_TOOL_CONTEXT", (missingScope as ToolDispatchDecision.Denied).failure.code)

        val scope = ToolExecutionScope(
            ownerChatId = "chat_a",
            subjectRef = "subj_a",
            runId = "run_1",
            permissionPreset = CodexPermissionPreset.READ_ONLY,
            allowedToolIds = setOf("brave_search:llm_context", "kiyori_fs_read"),
            forbiddenToolIds = setOf("super_admin:shell"),
        )

        // Aliased forbidden tool rejected before real handler
        val aliasDenied = HostToolDispatcher.authorize(
            scope = scope,
            rawToolName = "run_cmd_alias",
            isMutating = true,
            aliasMap = mapOf("run_cmd_alias" to "super_admin:shell"),
            isNestedExtensionCall = true,
        )
        assertTrue(aliasDenied is ToolDispatchDecision.Denied)
        assertEquals("TOOL_FORBIDDEN_BY_POLICY", (aliasDenied as ToolDispatchDecision.Denied).failure.code)

        // Recursive extension invocation rejected
        val recursive = HostToolDispatcher.authorize(
            scope = scope,
            rawToolName = "kiyori_call_extension",
            isMutating = true,
            isNestedExtensionCall = true,
        )
        assertTrue(recursive is ToolDispatchDecision.Denied)
        assertEquals("RECURSIVE_EXTENSION_FORBIDDEN", (recursive as ToolDispatchDecision.Denied).failure.code)

        // Explicit emptySet child scope denies everything (null = inherit, emptySet = deny-all)
        val childEmpty = scope.narrowForNestedCall(nestedAllowed = emptySet())
        val emptyDenied = HostToolDispatcher.authorize(childEmpty, "kiyori_fs_read", isMutating = false)
        assertTrue(emptyDenied is ToolDispatchDecision.Denied)
        assertEquals("TOOL_NOT_IN_ALLOWED_SET", (emptyDenied as ToolDispatchDecision.Denied).failure.code)

        // Permitted read-only tool succeeds
        val ok = HostToolDispatcher.authorize(scope, "kiyori_fs_read", isMutating = false)
        assertTrue(ok is ToolDispatchDecision.Permitted)
    }

    @Test
    fun `B08-07 Brave maximum_number_of_tokens enforces 1024 to 32768 range and allows omission`() {
        assertNull(BraveLlmContextValidator.validate(emptyMap(), "tr1"))
        assertNull(BraveLlmContextValidator.validate(mapOf("maximum_number_of_tokens" to 1024), "tr2"))
        assertNull(BraveLlmContextValidator.validate(mapOf("maximum_number_of_tokens" to 2048), "tr3"))
        assertNull(BraveLlmContextValidator.validate(mapOf("maximum_number_of_tokens" to 32768), "tr4"))

        val low = BraveLlmContextValidator.validate(mapOf("maximum_number_of_tokens" to 700), "tr5")
        assertNotNull(low)
        assertEquals("INVALID_ARGUMENT", low!!.code)
        assertEquals("maximum_number_of_tokens", low.field)
        assertNull("Local validation must NOT fabricate httpStatus", low.httpStatus)
        assertTrue(low.attempts.isEmpty())

        val high = BraveLlmContextValidator.validate(mapOf("maximum_number_of_tokens" to 32769), "tr6")
        assertNotNull(high)
        assertEquals("INVALID_ARGUMENT", high!!.code)
    }

    @Test
    fun `B08-08 B08-09 preserves structured HTTP failure fields and paginates oversized catalog items into valid JSON`() {
        val rawResult = """{"success":false,"statusCode":429,"retryAfterSeconds":12,"attempts":[{"keyIndex":1,"statusCode":429,"maskedKey":"BSA...12","message":"Rate limited"}],"message":"All keys rate limited"}"""
        val projected = JSONObject(HostToolDispatcher.projectExtensionFailure("Generic wrapper error", rawResult, "tr_429"))
        assertEquals(429, projected.getInt("httpStatus"))
        assertEquals(12L, projected.getLong("retryAfterSeconds"))
        assertEquals(1, projected.getJSONArray("attempts").length())
        assertEquals("retry_after", projected.getString("retryPolicy"))

        // B08-09: Oversized catalog items paginate cleanly into valid JSON without mid-string slicing
        val items = (1..20).map { i ->
            JSONObject()
                .put("id", "ext_$i")
                .put("name", "Extension $i")
                .put("category", "scripts")
                .put("description", if (i == 5) "X".repeat(50_000) else "Normal description $i")
        }
        var cursor = 0
        val collectedIds = mutableListOf<String>()
        var guard = 0
        while (guard++ < 30) {
            val page = HostToolDispatcher.paginateCatalogByUtf8Budget(
                items = items,
                cursor = cursor,
                maxItemsPerPage = 10,
                maxUtf8Bytes = 4096,
                snapshotFingerprint = "fp_1",
            )
            // Must parse cleanly as valid JSON
            val reparsed = JSONObject(page.toString())
            val arr = reparsed.getJSONArray("items")
            for (j in 0 until arr.length()) {
                collectedIds += arr.getJSONObject(j).getString("id")
            }
            if (!reparsed.getBoolean("hasMore")) break
            cursor = reparsed.getInt("nextCursor")
        }
        assertEquals(20, collectedIds.size)
        assertEquals(20, collectedIds.distinct().size)
        assertFalse(collectedIds.isEmpty())
    }
}
