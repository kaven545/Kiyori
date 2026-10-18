package com.kiyori.data.model

import com.ai.assistance.operit.data.model.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ModelContextSettingsTest {
    @Test fun newDefaultsAndAbsoluteThresholdShareTheContextBudget() {
        val config = ModelConfigData(id = "new", name = "new")
        assertEquals(272f, config.contextLength)
        assertEquals(1050f, config.maxContextLength)
        assertFalse(config.enableSummaryByMessageCount)
        assertEquals(0.70, config.effectiveSummaryTokenThreshold, 0.000001)
        val absolute = config.copy(summaryTriggerMode = SummaryTriggerMode.TOKENS, summaryTokenLimit = 240f)
        assertEquals(240.0 / 272.0, absolute.effectiveSummaryTokenThreshold.toDouble(), 0.000001)
        assertEquals(240.0 / 500.0, absolute.copy(contextLength = 500f).effectiveSummaryTokenThreshold.toDouble(), 0.000001)
    }

    @Test fun legacyMaxBecomesExplicitBudgetAndCustomSettingsSurvive() {
        val config = Json.decodeModelConfigDataWithLegacyProtocol("""
            {"id":"old","name":"old","contextLength":64,"maxContextLength":200,
             "enableMaxContextMode":true,"enableSummaryByMessageCount":true,"summaryTokenThreshold":0.8,
             "summaryCustomRules":"keep decisions","apiProtocol":"OPENAI_RESPONSES"}
        """.trimIndent())
        assertFalse(config.enableMaxContextMode)
        assertEquals(200f, config.contextLength)
        assertEquals(0.8f, config.summaryTokenThreshold)
        assertTrue(config.enableSummaryByMessageCount)
        assertEquals("keep decisions", config.summaryCustomRules)
        assertEquals(ApiProtocol.OPENAI_RESPONSES, config.apiProtocol)
    }
}
