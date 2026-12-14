package com.kiyori.feature.settings.screens

import com.ai.assistance.operit.data.dao.AiMessageUsageRecord
import com.ai.assistance.operit.data.model.TagType
import com.kiyori.feature.permissions.PermissionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsScreenLogicTest {
    @Test
    fun `price input accepts explicit zero and rejects negative non finite text`() {
        assertEquals(0.0, parseUsagePriceInput("0")!!, 0.0)
        assertEquals(1.25, parseUsagePriceInput(" 1.25 ")!!, 0.0)
        assertNull(parseUsagePriceInput("-0.01"))
        assertNull(parseUsagePriceInput("NaN"))
        assertNull(parseUsagePriceInput("Infinity"))
        assertNull(parseUsagePriceInput("-Infinity"))
        assertNull(parseUsagePriceInput(""))
        assertNull(parseUsagePriceInput("abc"))
    }

    @Test
    fun `window top chats aggregate only supplied records and use fallback titles`() {
        val records = listOf(
            AiMessageUsageRecord(
                timestamp = 1L,
                chatId = "a",
                provider = "P",
                modelName = "m",
                inputTokens = 100L,
                outputTokens = 20L,
                cachedInputTokens = 10L,
                requestCount = 1,
            ),
            AiMessageUsageRecord(
                timestamp = 2L,
                chatId = "a",
                provider = "P",
                modelName = "m",
                inputTokens = 50L,
                outputTokens = 10L,
                cachedInputTokens = 0L,
                requestCount = 2,
            ),
            AiMessageUsageRecord(
                timestamp = 3L,
                chatId = "b",
                provider = "P",
                modelName = "m",
                inputTokens = 200L,
                outputTokens = 100L,
                cachedInputTokens = 50L,
                requestCount = 1,
            ),
            AiMessageUsageRecord(
                timestamp = 4L,
                chatId = "empty",
                provider = "P",
                modelName = "m",
                inputTokens = 0L,
                outputTokens = 0L,
                cachedInputTokens = 0L,
                requestCount = 3,
            ),
        )
        val limited = aggregateWindowTopChats(
            records = records,
            chatTitles = mapOf("a" to "Chat A"),
            fallbackTitles = mapOf("b" to "Fallback B"),
            limit = 1,
        )
        assertEquals(1, limited.size)
        assertEquals("b", limited.single().chatId)
        assertEquals("Fallback B", limited.single().title)
        assertEquals(300L, limited.single().inputTokens + limited.single().outputTokens)
        assertEquals(1, limited.single().requestCount)

        val all = aggregateWindowTopChats(records, emptyMap(), mapOf("a" to "Chat A", "b" to "Fallback B"))
        assertEquals(listOf("b", "a"), all.map { it.chatId })
        val chatA = all.single { it.chatId == "a" }
        assertEquals("Chat A", chatA.title)
        assertEquals(150L, chatA.inputTokens)
        assertEquals(30L, chatA.outputTokens)
        assertEquals(10L, chatA.cachedReadTokens)
        assertEquals(3, chatA.requestCount)
    }

    @Test
    fun `tag type badge renders localized labels instead of enum names`() {
        assertEquals("语气风格", localizedTagTypeLabel(TagType.TONE, "zh"))
        assertEquals("Tone Style", localizedTagTypeLabel(TagType.TONE, "en"))
        assertEquals("角色设定", localizedTagTypeLabel(TagType.CHARACTER, "zh-CN"))
        assertEquals("Special Function", localizedTagTypeLabel(TagType.FUNCTION, "ko"))
        assertEquals("自定义", localizedTagTypeLabel(TagType.CUSTOM, "zho"))
        assertEquals("Custom", localizedTagTypeLabel(TagType.CUSTOM, "pt"))
    }

    @Test
    fun `external http examples hide bearer token unless explicitly revealed`() {
        val token = "secret-token-123"
        val hidden = buildExternalHttpExampleScripts("http://127.0.0.1:8090", token, revealToken = false)
        listOf(hidden.syncCurl, hidden.asyncCurl, hidden.healthCurl, hidden.intentAdbExample).forEach { script ->
            assertFalse(script.contains(token))
            assertTrue(script.contains("<bearer-token>"))
        }
        val visible = buildExternalHttpExampleScripts("http://127.0.0.1:8090", token, revealToken = true)
        listOf(visible.syncCurl, visible.asyncCurl, visible.healthCurl, visible.intentAdbExample).forEach { script ->
            assertTrue(script.contains(token))
            assertFalse(script.contains("<bearer-token>"))
        }
        assertEquals("<bearer-token>", maskExternalHttpToken("", revealToken = true))
        assertTrue(visible.healthCurl.contains("http://127.0.0.1:8090/api/health"))
        assertTrue(visible.intentAdbExample.contains("com.kiyori.EXTERNAL_CHAT"))
    }

    @Test
    fun `tool permission overrides group every explicit level including ask`() {
        val grouped = groupToolPermissionsByLevel(
            mapOf(
                "allow_tool" to PermissionLevel.ALLOW,
                "ask_tool" to PermissionLevel.ASK,
                "forbid_tool" to PermissionLevel.FORBID,
            ),
        )
        assertEquals(setOf("allow_tool"), grouped[PermissionLevel.ALLOW])
        assertEquals(setOf("ask_tool"), grouped[PermissionLevel.ASK])
        assertEquals(setOf("forbid_tool"), grouped[PermissionLevel.FORBID])
        assertTrue(groupToolPermissionsByLevel(emptyMap()).values.all { it.isEmpty() })
    }
}
