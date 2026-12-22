package com.kiyori.runtime.engines.codex

import com.kiyori.platform.engines.CodexImageGeneration
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CodexDynamicToolsTest {
    @Test fun toolArgumentsCannotChoosePathsProfilesOrBilling() {
        val catalog = CodexDynamicTools.declarations()
        assertEquals(6, catalog.length())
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
    }

    @Test fun imageApiRequiresExactOfficialRoute() {
        assertTrue(CodexImageGeneration.official("OPENAI", "https://api.openai.com/v1/chat/completions"))
        assertFalse(CodexImageGeneration.official("OPENAI_GENERIC", "https://api.openai.com/v1"))
        assertFalse(CodexImageGeneration.official("OPENAI", "https://api.openai.com.example.org/v1"))
        assertFalse(CodexImageGeneration.official("OPENAI", "http://api.openai.com/v1"))
    }
}
