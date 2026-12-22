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
}
