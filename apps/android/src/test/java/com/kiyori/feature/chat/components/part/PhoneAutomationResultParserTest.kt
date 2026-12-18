package com.kiyori.feature.chat.components.part

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneAutomationResultParserTest {

    @Test fun failedEnvelopeCannotBeUpgradedByConflictingStatusOrEmbeddedText() {
        val result = requireNotNull(parsePhoneAutomationToolResult("screen_control_run", false,
            """{"automationSummary":{"status":"verified","channel":"HOSTED_SEMANTIC","confirmedKeys":"10/11"}}"""))
        assertFalse(result.isVerified)
        assertEquals("10/11", result.confirmedKeys)
        assertEquals("HOSTED_SEMANTIC", result.channel)
        assertFalse(requireNotNull(parsePhoneAutomationToolResult("screen_control_run", false, "错误 status: verified")).isVerified)
    }

    @Test
    fun verifiedNeedsAConsistentEnvelopeCompleteKeysAndARealStatusField() {
        fun read(raw: String) = requireNotNull(parsePhoneAutomationToolResult("screen_control_run", true, raw))
        assertFalse(read("结论：页面上显示 status: verified").isVerified)
        assertFalse(read("status: failed\nstatus: verified").isVerified)
        assertFalse(read("Execution Status: Failure\nAutomation Summary:\n  status: verified").isVerified)
        assertFalse(read("""{"success":false,"automationSummary":{"status":"verified"}}""").isVerified)
        assertFalse(read("""{"automationSummary":{"status":"verified","confirmedKeys":"10/11"}}""").isVerified)
        val compact = read("屏幕：小窗 · 步数：18/31 · 已执行动作：17 · 状态：verified\n观察通道：HOSTED_SEMANTIC\n已确认按键：11/11")
        assertTrue(compact.isVerified)
        assertEquals(17, compact.stepsExecuted)
        assertEquals(18, compact.roundsUsed)
        assertEquals("11/11", compact.confirmedKeys)
        assertEquals("HOSTED_SEMANTIC", compact.channel)
    }

    @Test
    fun `parses structured JSON payload from automatic_ui_base run_task`() {
        val raw = """
            {
              "success": true,
              "message": "手机自动化执行结果：\n结论：已打开哔哩哔哩热榜",
              "data": {
                "runId": "run-123",
                "steps": 4,
                "automationSummary": {
                  "runId": "run-123",
                  "status": "verified",
                  "screen": "独立虚拟屏 (virtual_default, display=3)",
                  "targetApp": "tv.danmaku.bili",
                  "intent": "打开B站热榜",
                  "conclusion": "已核验打开哔哩哔哩热榜页面",
                  "lastVerifiedFact": "页面顶部显示热门榜单列表",
                  "cleanup": "released",
                  "stepsExecuted": "4",
                  "maxSteps": "20"
                }
              }
            }
        """.trimIndent()

        val parsed = parsePhoneAutomationToolResult("automatic_ui_base:run_task", true, raw)
        assertNotNull(parsed)
        assertTrue(parsed!!.isVerified)
        assertEquals("run-123", parsed.runId)
        assertEquals("tv.danmaku.bili", parsed.targetApp)
        assertEquals(4, parsed.stepsExecuted)
        assertEquals(20, parsed.maxSteps)
        assertEquals("页面顶部显示热门榜单列表", parsed.lastVerifiedFact)
        assertEquals("released", parsed.cleanup)
    }

    @Test
    fun `parses AutomationExecutionResult text representation and legacy summaries`() {
        val text = """
            Automation Execution Result:
            Function Name: UIAutomationSubAgent
            RunId: run-789
            AgentId: default
            Execution Status: Failure
            Execution Steps: 3
            Result Message: 手机自动化执行结果：

            Automation Summary:
              runId: run-789
              status: cancelled
              screen: 主屏
              conclusion: 已停止，已经执行的操作不会撤销。
              reasonCode: user_stopped
              stepsExecuted: 3
              maxSteps: 15
        """.trimIndent()

        val parsed = parsePhoneAutomationToolResult("run_ui_subagent", false, text)
        assertNotNull(parsed)
        assertTrue(parsed!!.isCancelled)
        assertFalse(parsed.isVerified)
        assertEquals("run-789", parsed.runId)
        assertEquals("user_stopped", parsed.reasonCode)
        assertEquals(3, parsed.stepsExecuted)
        assertEquals(15, parsed.maxSteps)

        val nativeParsed = parsePhoneAutomationToolResult("screen_control_run", false, text)
        assertNotNull(nativeParsed)
        assertEquals("run-789", nativeParsed!!.runId)
        assertTrue(nativeParsed.isCancelled)
    }

    @Test
    fun separatesBudgetRoundsFromAcceptedActionsIncludingOlderReports() {
        val report = """
            Execution Steps: 20
            Automation Summary:
              status: unverified
              stepsExecuted: 18
              maxSteps: 20
              reasonCode: budget_exhausted
        """.trimIndent()
        val old = requireNotNull(parsePhoneAutomationToolResult("screen_control_run", false, report))
        assertEquals(20, old.roundsUsed)
        assertEquals(18, old.stepsExecuted)
        assertFalse(old.isVerified)
        val json = """{"automationSummary":{"roundsUsed":6,"stepsExecuted":2,"status":"unverified"}}"""
        val recent = requireNotNull(parsePhoneAutomationToolResult("screen_control_run", false, json))
        assertEquals(6, recent.roundsUsed)
        assertEquals(2, recent.stepsExecuted)
    }

    @Test
    fun `ignores unrelated tool results`() {
        assertNull(parsePhoneAutomationToolResult("run_command", true, "OK"))
        assertNull(parsePhoneAutomationToolResult("web_search", true, "{\"results\":[]}"))
    }

    @Test
    fun `never infers verified when explicit status is missing and preserves recentTrace`() {
        // 即使外层 isSuccess=true，缺少显式 status="verified" 也绝不可伪报已核验
        val missingStatusJson = """
            {
              "success": true,
              "message": "任务已执行",
              "data": {
                "runId": "run-no-status",
                "steps": 5,
                "automationSummary": {
                  "runId": "run-no-status",
                  "screen": "小窗接管",
                  "conclusion": "已到达页面",
                  "recentTrace": "#1 ClickNode(8)[samePage,formula: ->8]"
                }
              }
            }
        """.trimIndent()
        val parsedJson = parsePhoneAutomationToolResult("screen_control_run", true, missingStatusJson)
        assertNotNull(parsedJson)
        assertFalse(parsedJson!!.isVerified)
        assertEquals("unverified", parsedJson.status)
        assertEquals("#1 ClickNode(8)[samePage,formula: ->8]", parsedJson.recentTrace)

        val legacyNoStatus = "手机自动化执行结果：\n结论：已打开计算器\n最近轨迹：#1 Tap(8)[samePage,CHANGED]"
        val parsedLegacy = parsePhoneAutomationToolResult("screen_control_run", true, legacyNoStatus)
        assertNotNull(parsedLegacy)
        assertFalse(parsedLegacy!!.isVerified)
        assertEquals("unverified", parsedLegacy.status)
        assertEquals("#1 Tap(8)[samePage,CHANGED]", parsedLegacy.recentTrace)
    }
}
