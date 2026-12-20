package com.kiyori.platform.util

import com.kiyori.platform.util.SmokeAssessment.Outcome
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmokeAssessmentTest {
    private val checked = """{"success":true,"data":{"mode":"canvas-simulation","ok":true,"framesRun":2,"missing":[],"crashes":[],"assessment":{"version":1,"outcome":"checked","framesRequested":2,"requiredCount":1,"missingCount":0,"unsupportedCount":0}}}"""
    private fun outcome(s: String) = SmokeAssessment.parse(SmokeAssessment.TOOL, s)?.outcome

    @Test
    fun verifiesCountsAndVersionBeforeClaimingPass() {
        assertEquals(Outcome.CHECKED, outcome(checked))
        assertEquals(Outcome.RAN_ONLY, outcome(checked.replace("checked", "ran_only").replace("""requiredCount":1""", """requiredCount":0""")))
        for (invalid in listOf(
            checked.replace("true", "\"true\""), checked.replace(":1", ":0"), checked.replaceFirst(":2,", ":1,"),
            checked.dropLast(1), checked + "{}", " ".repeat(65537), "[".repeat(20000), checked.replace("checked", "unknown"),
        )) assertEquals(Outcome.UNAVAILABLE, outcome(invalid))
        assertNull(SmokeAssessment.parse("other", checked))
    }

    @Test
    fun readsHistoricalAndAuditEnvelopesWithoutGuessingCoverage() {
        val old = checked.substringBefore(""","assessment""") + "}}"
        assertEquals(Outcome.LEGACY, outcome(old))
        assertEquals(Outcome.INCOMPLETE, outcome(old.replace("""ok":true""", """ok":false""").replace("""crashes":[]""", """crashes":["Unsupported Canvas API"]""")))
        val audit = JSONObject().put("success", true).put("toolName", SmokeAssessment.TOOL).put("result", checked)
        assertEquals(Outcome.CHECKED, SmokeAssessment.fromAudit(audit.toString())?.outcome)
        assertNull(SmokeAssessment.fromAudit(audit.put("success", false).toString()))
    }

    @Test
    fun matchesAuditSummaryWithOrWithoutTruncatedOutputSuffix() {
        org.junit.Assert.assertTrue(SmokeAssessment.matchesAuditSummary("工具调用完成：${SmokeAssessment.TOOL}"))
        org.junit.Assert.assertTrue(SmokeAssessment.matchesAuditSummary("工具调用完成：${SmokeAssessment.TOOL}（输出附件未完整保留）"))
        org.junit.Assert.assertFalse(SmokeAssessment.matchesAuditSummary("工具调用完成：other_tool"))
        org.junit.Assert.assertFalse(SmokeAssessment.matchesAuditSummary(null))
    }
}
