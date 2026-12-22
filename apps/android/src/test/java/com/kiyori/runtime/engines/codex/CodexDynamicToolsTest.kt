package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.RunId
import com.kiyori.platform.engines.CodexImageGeneration
import com.kiyori.platform.engines.HostCodexProxyRelay
import com.kiyori.platform.services.core.CodexMessageProjector
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CodexDynamicToolsTest {
    @Test fun toolArgumentsCannotChoosePathsProfilesOrBilling() {
        val catalog = CodexDynamicTools.declarations()
        assertTrue(catalog.length() >= 19)
        for (i in 0 until catalog.length()) {
            val tool = catalog.getJSONObject(i)
            assertEquals("kiyori", tool.getString("namespace"))
            assertFalse(tool.getJSONObject("inputSchema").getBoolean("additionalProperties"))
        }
        val query = JSONObject().put("query", "local")
        assertTrue(CodexDynamicTools.allowed("kiyori_memory", query, setOf("memory")))
        assertFalse(CodexDynamicTools.allowed("kiyori_memory", query, emptySet()))
        assertFalse(CodexDynamicTools.allowed("kiyori_memory", query.put("profile", "other"), setOf("memory")))
        assertFalse(CodexDynamicTools.allowed("kiyori_list_selection", JSONObject().put("path", "/"), setOf("files")))
        assertFalse(CodexDynamicTools.allowed("kiyori_image", JSONObject().put("prompt", "sample")
            .put("config", "other"), setOf("image")))
        assertFalse(CodexDynamicTools.allowed("shell", JSONObject(), setOf("shell")))

        assertTrue(
            CodexDynamicTools.allowed(
                "kiyori_terminal_exec",
                JSONObject().put("command", "python3 --version").put("sessionName", "codex"),
                setOf("terminal"),
            ),
        )
        assertFalse(
            CodexDynamicTools.allowed(
                "kiyori_terminal_exec",
                JSONObject().put("command", "python3 --version").put("sessionName", "codex"),
                setOf("files"),
            ),
        )

        // Optional fields on kiyori_image and kiyori_list_extensions must validate without requiring all optional keys.
        assertTrue(CodexDynamicTools.allowed("kiyori_image", JSONObject().put("prompt", "wallpaper"), setOf("image")))
        assertTrue(
            CodexDynamicTools.allowed(
                "kiyori_image",
                JSONObject().put("prompt", "wallpaper").put("aspect_ratio", "16:9").put("size", "1536x1024"),
                setOf("image"),
            ),
        )
        assertFalse(
            CodexDynamicTools.allowed(
                "kiyori_image",
                JSONObject().put("prompt", "wallpaper").put("aspect_ratio", "4K_FAKE"),
                setOf("image"),
            ),
        )
        assertTrue(
            CodexDynamicTools.allowed(
                "kiyori_list_extensions",
                JSONObject().put("filter", "").put("cursor", 0).put("limit", 25),
                setOf("extensions"),
            ),
        )
    }

    @Test fun projectorNeverMarksUnfinishedToolAsSuccessOnFinalize() {
        val projector = CodexMessageProjector()
        projector.upsertTool("call_unfinished", "kiyori_web_search", "query", "test", null, "IN_PROGRESS")
        val interrupted = projector.render(finalize = true, terminalStatus = com.kiyori.capability.engines.EngineTerminalStatus.INTERRUPTED)
        assertTrue("""status="cancelled"""" in interrupted)
        assertFalse("""status="success"""" in interrupted)

        val uncertain = projector.render(finalize = true, terminalStatus = com.kiyori.capability.engines.EngineTerminalStatus.UNCERTAIN)
        assertTrue("""status="unknown"""" in uncertain)
        assertFalse("""status="success"""" in uncertain)
    }

    @Test fun imageApiRequiresExactOfficialRoute() {
        assertTrue(CodexImageGeneration.official("OPENAI", "https://api.openai.com/v1/chat/completions"))
        assertFalse(CodexImageGeneration.official("OPENAI_GENERIC", "https://api.openai.com/v1"))
        assertFalse(CodexImageGeneration.official("OPENAI", "https://api.openai.com.example.org/v1"))
        assertFalse(CodexImageGeneration.official("OPENAI", "http://api.openai.com/v1"))
    }

    @Test fun hostProxyRelayStrictlyValidatesConnectAuthAndAllowlist() {
        val auth = "Basic a2l5b3JpOnNlY3JldA=="
        val valid = "CONNECT api.openai.com:443 HTTP/1.1\r\nHost: api.openai.com:443\r\nProxy-Authorization: $auth\r\n\r\n"
        assertEquals("api.openai.com" to 443, HostCodexProxyRelay.parseAndValidateConnectTarget(valid, auth))
        assertNull(HostCodexProxyRelay.parseAndValidateConnectTarget(valid, "Basic wrong"))
        assertNull(
            HostCodexProxyRelay.parseAndValidateConnectTarget(
                valid.replace("api.openai.com:443", "evil.example.com:443"),
                auth,
            ),
        )
    }

    @Test fun reducerAndProjectorCaptureReasoningSearchAutoReviewAndOfficialImage() {
        val reducer = CodexEventReducer(RunId("run_1"), 7L, "thr_1", 1L)
        val thinkEvents = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "item/reasoning/summaryTextDelta",
                JSONObject().put("threadId", "thr_1").put("itemId", "rs_1").put("delta", "分析需求"),
            ),
        )
        assertEquals(1, thinkEvents.size)
        assertTrue(thinkEvents.single() is EngineEvent.ReasoningDelta)

        val reviewEvents = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "item/autoApprovalReview/completed",
                JSONObject().put("threadId", "thr_1").put("itemId", "rv_1").put("decision", "approved").put("rationale", "safe read"),
            ),
        )
        val reviewUpsert = reviewEvents.single() as EngineEvent.ItemUpsert
        assertEquals(EngineItemKind.AUTO_APPROVAL_REVIEW, reviewUpsert.kind)

        val fakeB64 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGNgYGAAAAAEAAH2FzhVAAAAAElFTkSuQmCC"
        val imgEvents = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "item/completed",
                JSONObject().put("threadId", "thr_1").put(
                    "item",
                    JSONObject()
                        .put("id", "img_1")
                        .put("type", "imageGeneration")
                        .put("status", "completed")
                        .put("revisedPrompt", "a blue cat")
                        .put("result", fakeB64),
                ),
            ),
        )
        val imgUpsert = imgEvents.single() as EngineEvent.ItemUpsert
        assertEquals(EngineItemKind.IMAGE_GENERATION, imgUpsert.kind)
        assertEquals(fakeB64, imgUpsert.imageBase64)

        val projector = CodexMessageProjector()
        projector.appendReasoning("rs_1", "分析需求")
        projector.finishReasoning("rs_1", null)
        projector.upsertTool("ws_1", "openai_web_search", "query", "Kiyori Android", "Query: Kiyori Android", "COMPLETED")
        projector.upsertTool("img_1", "codex_image_gen", "input", "a blue cat", "Done", "COMPLETED", imagePath = "/tmp/cat.png")
        projector.appendText("msg_1", "已完成绘制。")
        val rendered = projector.render(finalize = true)
        assertTrue("<think>" in rendered && "分析需求" in rendered)
        assertTrue("""<tool name="openai_web_search"""" in rendered)
        assertTrue("![Generated Image](file:///tmp/cat.png)" in rendered)
        assertTrue(rendered.endsWith("已完成绘制。"))
    }

    @Test fun declarationsFilterDisabledGroupsAndReducerMarksFailuresWithoutDuplication() {
        // Default Codex groups exclude "image" and "web", so kiyori_image and kiyori_web_search must NOT be declared.
        val defaultDecls = CodexDynamicTools.declarations(setOf("files", "terminal", "memory", "plan", "extensions"))
        val declaredNames = (0 until defaultDecls.length()).map { defaultDecls.getJSONObject(it).getString("name") }.toSet()
        assertFalse("kiyori_image" in declaredNames)
        assertFalse("kiyori_web_search" in declaredNames)
        assertFalse("kiyori_visit_web" in declaredNames)
        assertTrue("kiyori_fs_write" in declaredNames)
        assertTrue("kiyori_terminal_exec" in declaredNames)

        // Enabling "web" or "image" explicitly exposes them.
        val webDecls = CodexDynamicTools.declarations(setOf("web"))
        val webNames = (0 until webDecls.length()).map { webDecls.getJSONObject(it).getString("name") }.toSet()
        assertEquals(setOf("kiyori_web_search", "kiyori_visit_web"), webNames)

        // Failed dynamicToolCall must reduce to FAILED (status="error"), never COMPLETED (status="success").
        val reducer = CodexEventReducer(RunId("run_fail"), 9L, "thr_fail", 1L)
        val failEvents = reducer.reduceNotification(
            CodexInboundMessage.Notification(
                "item/completed",
                JSONObject().put("threadId", "thr_fail").put(
                    "item",
                    JSONObject()
                        .put("id", "exec-abc123")
                        .put("type", "dynamicToolCall")
                        .put("tool", "kiyori_terminal_exec")
                        .put("status", "failed")
                        .put("success", false)
                        .put("arguments", JSONObject().put("command", "false").put("sessionName", "codex"))
                        .put(
                            "contentItems",
                            org.json.JSONArray().put(JSONObject().put("type", "inputText").put("text", "Command exited with code 1")),
                        ),
                ),
            ),
        )
        val failUpsert = failEvents.single() as EngineEvent.ItemUpsert
        assertEquals("FAILED", failUpsert.state)

        // Merging host upsert + Codex item/completed with identical callId must produce exactly ONE tool block.
        val projector = CodexMessageProjector()
        projector.upsertTool("exec-abc123", "kiyori_terminal_exec", "input", """{"command":"false"}""", "Command exited with code 1", "FAILED")
        projector.upsertTool(failUpsert.itemId, failUpsert.toolName ?: "kiyori_terminal_exec", "input", failUpsert.detailInput, failUpsert.detailOutput, failUpsert.state)
        val rendered = projector.render(finalize = true)
        assertEquals(1, Regex("""<tool name="kiyori_terminal_exec"""").findAll(rendered).count())
        assertTrue("""status="error"""" in rendered)
        assertFalse("""status="success"""" in rendered)
    }

    @Test fun messageProjectorIsThreadSafeUnderConcurrentWritesAndRenders() {
        val projector = CodexMessageProjector()
        val errors = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
        val threads = (0 until 6).map { worker ->
            Thread {
                try {
                    for (i in 0 until 200) {
                        projector.appendReasoning("r_${worker}_$i", "step $i ")
                        projector.upsertTool("t_${worker}_${i % 15}", "kiyori_fs_read", "input", "p=$i", "out=$i", "IN_PROGRESS")
                        projector.appendToolOutput("t_${worker}_${i % 15}", "+delta")
                        projector.appendText("m_$worker", "x")
                        projector.render(finalize = false)
                        projector.upsertTool("t_${worker}_${i % 15}", "kiyori_fs_read", "input", "p=$i", "done=$i", "COMPLETED")
                    }
                } catch (t: Throwable) {
                    errors.add(t)
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertTrue("Unexpected concurrency errors: $errors", errors.isEmpty())
        val finalRender = projector.render(finalize = true)
        assertTrue(finalRender.contains("<think>"))
        assertTrue(finalRender.contains("""<tool name="kiyori_fs_read""""))
    }

    @Test fun validateReturnsStructuredInvalidArgumentForAuthorizedCallerAndSanitizesPreviews() {
        // Optional filter omitted on kiyori_list_extensions must still validate cleanly.
        val noFilterOk = CodexDynamicTools.validate(
            name = "kiyori_list_extensions",
            args = JSONObject().put("category", "scripts").put("limit", 25),
            groups = setOf("extensions"),
        )
        assertTrue(noFilterOk is CodexDynamicTools.ValidationResult.Valid)

        val schemaLookupOk = CodexDynamicTools.validate(
            name = "kiyori_list_extensions",
            args = JSONObject().put("toolId", "agent_status").put("detail", "schema"),
            groups = setOf("extensions"),
        )
        assertTrue(schemaLookupOk is CodexDynamicTools.ValidationResult.Valid)

        // Authorized caller with limit=100 receives retryable INVALID_ARGUMENT with exact min/max.
        val res = CodexDynamicTools.validate(
            name = "kiyori_list_extensions",
            args = JSONObject().put("filter", "").put("limit", 100),
            groups = setOf("extensions"),
        )
        assertTrue(res is CodexDynamicTools.ValidationResult.InvalidArgument)
        val json = JSONObject((res as CodexDynamicTools.ValidationResult.InvalidArgument).toJsonString())
        assertEquals("INVALID_ARGUMENT", json.getString("code"))
        assertEquals("limit", json.getString("field"))
        assertEquals(1, json.getInt("min"))
        assertEquals(50, json.getInt("max"))
        assertTrue(json.getBoolean("retryable"))

        // Unauthorized caller receives ToolNotAllowed without leaking field bounds.
        val denied = CodexDynamicTools.validate(
            name = "kiyori_list_extensions",
            args = JSONObject().put("filter", "").put("limit", 100),
            groups = emptySet(),
        )
        assertTrue(denied is CodexDynamicTools.ValidationResult.ToolNotAllowed)

        // Declarations expose minimum/maximum/maxLength directly in JSON Schema.
        val decls = CodexDynamicTools.declarations(setOf("extensions"))
        val listExt = (0 until decls.length()).map { decls.getJSONObject(it) }.first { it.getString("name") == "kiyori_list_extensions" }
        val limitProp = listExt.getJSONObject("inputSchema").getJSONObject("properties").getJSONObject("limit")
        assertEquals(1, limitProp.getInt("minimum"))
        assertEquals(50, limitProp.getInt("maximum"))

        // Trace sanitizer omits raw file bodies, redacts tokens, and strips base64 data URLs.
        val writePreview = CodexDynamicTools.sanitizeInputPreview(
            "kiyori_fs_write",
            JSONObject().put("path", "evidence.json").put("content", "SECRET_BODY_SHOULD_NOT_APPEAR").put("explanation", "save"),
        )
        assertTrue("evidence.json" in writePreview)
        assertFalse("SECRET_BODY_SHOULD_NOT_APPEAR" in writePreview)

        val outPreview = CodexDynamicTools.sanitizeOutputPreview(
            "Authorization: Bearer abc123456789 and data:image/png;base64,${"A".repeat(80)}",
        )
        assertFalse("abc123456789" in outPreview)
        assertFalse("data:image/png;base64," in outPreview)
        assertTrue("[REDACTED]" in outPreview)
        assertTrue("[DATA_URL_OMITTED]" in outPreview)
    }
}
