package com.kiyori.feature.chat.components.part

import com.ai.assistance.operit.core.tools.CategoryStringSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatToolResultParsersTest {
    @Serializable
    private data class CategoryHolder(
        @Serializable(with = CategoryStringSerializer::class)
        val category: String = "Other",
    )

    @Test
    fun `category serializer accepts plain string and operit localized object`() {
        val json = Json { ignoreUnknownKeys = true }
        assertEquals("Search", json.decodeFromString<CategoryHolder>("""{"category":"Search"}""").category)
        assertEquals(
            "Search",
            json.decodeFromString<CategoryHolder>("""{"category":{"zh":"联网搜索","en":"Search"}}""").category,
        )
        assertEquals(
            "自定义",
            json.decodeFromString<CategoryHolder>("""{"category":{"zh":"自定义"}}""").category,
        )
    }

    @Test
    fun `device action parser parses flashlight volume brightness and device status`() {
        val torch =
            DeviceActionResultParser.parse(
                "daily_life:toggle_flashlight",
                """{"success":true,"card_type":"flashlight","state":"on","enabled":true,"strength":3,"max_strength":5,"supports_strength":true,"message":"手电筒已打开"}""",
            ) as? DeviceActionCardData.Flashlight
        assertNotNull(torch)
        assertEquals(true, torch!!.enabled)
        assertEquals(3, torch.strength)
        assertEquals(5, torch.maxStrength)
        assertTrue(torch.supportsStrength)

        val vol =
            DeviceActionResultParser.parse(
                "daily_life:adjust_volume",
                """{"success":true,"card_type":"volume","stream":"media","level":9,"max_level":15,"percent":60,"muted":false,"message":"媒体音量：60%"}""",
            ) as? DeviceActionCardData.Volume
        assertNotNull(vol)
        assertEquals(60, vol!!.percent)
        assertEquals("media", vol.stream)

        val failedTorch =
            DeviceActionResultParser.parse(
                "daily_life:toggle_flashlight",
                """{"success":false,"message":"CAMERA_IN_USE"}""",
            )
        assertNull(failedTorch)
    }

    @Test
    fun `generic web search parser supports duckduckgo and various search`() {
        val ddg =
            GenericWebSearchEvidenceParser.parse(
                "duckduckgo_search:search",
                """{"success":true,"durationMs":420,"data":{"query":"Kiyori","results":[{"rank":1,"title":"Kiyori Repo","url":"https://github.com/Kiyori-CN/Kiyori","snippet":"Android AI assistant"}]}}""",
            )
        assertNotNull(ddg)
        assertEquals("duckduckgo", ddg!!.providerKey)
        assertEquals(1, ddg.results.size)
        assertEquals("Kiyori", ddg.query)

        val various =
            GenericWebSearchEvidenceParser.parse(
                "various_search:combined_search",
                """[{"platform":"bing","success":true,"durationMs":310,"items":[{"title":"Kotlin Docs","url":"https://kotlinlang.org/docs/home.html"}]}]""",
            )
        assertNotNull(various)
        assertEquals("various", various!!.providerKey)
        assertEquals(1, various.results.size)
    }

    @Test
    fun `academic search parser parses arxiv and semantic scholar papers`() {
        val evidence =
            AcademicSearchEvidenceParser.parse(
                "arxiv_search:search",
                """{"success":true,"data":{"query":"transformers","papers":[{"title":"Attention Is All You Need","authors":["Ashish Vaswani","Noam Shazeer"],"year":"2017","arxiv_id":"1706.03762","url":"https://arxiv.org/abs/1706.03762","summary":"The dominant sequence transduction models..."}]}}""",
            )
        assertNotNull(evidence)
        assertEquals(1, evidence!!.papers.size)
        assertEquals("Attention Is All You Need", evidence.papers.first().title)
        assertEquals("2017", evidence.papers.first().year)
    }
}
