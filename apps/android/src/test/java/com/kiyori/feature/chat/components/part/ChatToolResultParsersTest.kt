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

        val unknownTorch =
            DeviceActionResultParser.parse(
                "daily_life:get_flashlight_state",
                """{"success":true,"card_type":"flashlight","state":"unknown","enabled":null,"confirmed":false,"message":"手电筒当前状态：未知"}""",
            ) as? DeviceActionCardData.Flashlight
        assertNotNull(unknownTorch)
        assertNull(unknownTorch!!.enabled)
        assertEquals("unknown", unknownTorch.stateLabel)

        val unconfirmedTorch =
            DeviceActionResultParser.parse(
                "daily_life:toggle_flashlight",
                """{"success":true,"card_type":"flashlight","outcome":"unknown","confirmed":false,"requested_state":"on","state":"unknown","enabled":null,"message":"已请求开启手电筒，硬件状态待核实"}""",
            ) as? DeviceActionCardData.Flashlight
        assertNotNull(unconfirmedTorch)
        assertNull(unconfirmedTorch!!.enabled)
        assertEquals("on", unconfirmedTorch.requestedState)
        assertEquals(false, unconfirmedTorch.confirmed)

        val partialBrightness =
            DeviceActionResultParser.parse(
                "daily_life:set_brightness",
                """{"success":false,"outcome":"partial","partial":true,"card_type":"brightness","mode":"manual","percent":null,"message":"模式已切手动，亮度写入失败"}""",
            ) as? DeviceActionCardData.Brightness
        assertNotNull(partialBrightness)
        assertNull(partialBrightness!!.percent)
        assertTrue(partialBrightness.partial)

        val alarmConfirm =
            DeviceActionResultParser.parse(
                "daily_life:set_alarm",
                """{"success":true,"outcome":"needs_confirmation","card_type":"reminder_confirm","confirm_kind":"alarm","alarm_time":"07:30","label":"早起","repeat_days":[2,4,6],"message":"已打开系统闹钟设置页，请核对并确认保存"}""",
            ) as? DeviceActionCardData.Confirmation
        assertNotNull(alarmConfirm)
        assertEquals("alarm", alarmConfirm!!.confirmKind)
        assertEquals("07:30 · 早起", alarmConfirm.primaryLabel)
        assertEquals("Mon, Wed, Fri", alarmConfirm.detailLine)
    }

    @Test
    fun `weather parser parses daily_life and qweather full reports including partial and alerts`() {
        val weather =
            WeatherToolResultParser.parse(
                "daily_life:search_weather",
                """{"success":true,"card_type":"weather","partial":true,"fetchedAtEpochMillis":1797600000000,"location":"上海","weather_info":"上海 18°C 多云","provider":{"name":"和风天气"},"failures":{"alerts":"HTTP 403"},"data":{"location":{"name":"上海"},"current":{"condition":"多云","tempC":18,"humidityPercent":62,"windDirection":"东北风","windScale":"3级"},"todayHighC":22,"todayLowC":14,"airQuality":{"aqi":"42","category":"优"},"alerts":[]}}""",
            )
        assertNotNull(weather)
        assertEquals("上海", weather!!.city)
        assertEquals(18.0, weather.temperatureC!!, 0.01)
        assertEquals("多云", weather.condition)
        assertEquals("AQI 42 · 优", weather.aqiLabel)
        assertEquals("和风天气", weather.providerName)
        assertTrue(weather.partial)
        assertEquals(listOf("alerts"), weather.failedSections)

        val failedWeather =
            WeatherToolResultParser.parse(
                "qweather:get_current",
                """{"success":false,"message":"网络超时"}""",
            )
        assertNull(failedWeather)
    }

    @Test
    fun `operit2 manifest parses installation_scope and suspends fields cleanly`() {
        val json = Json { ignoreUnknownKeys = true }
        val manifest =
            json.decodeFromString<com.ai.assistance.operit.core.tools.packTool.ToolPkgManifest>(
                """{"toolpkg_id":"com.operit.coding_suite","api_version":"2.0.0","installation_scope":"space","suspends":["com.operit.character_cards"]}""",
            )
        assertEquals("space", manifest.installationScope)
        assertEquals(listOf("com.operit.character_cards"), manifest.suspends)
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
