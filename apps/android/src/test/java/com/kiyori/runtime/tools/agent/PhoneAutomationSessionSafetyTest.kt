package com.kiyori.runtime.tools.agent

import android.content.Context
import com.kiyori.runtime.tools.agent.session.PhoneActionPolicy
import com.kiyori.runtime.tools.agent.session.SafeAutomationEvent
import com.kiyori.runtime.tools.agent.session.TypedUiAction
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions

class PhoneAutomationSessionSafetyTest {

    @Test
    fun `resolveTargetSpec rejects B01 conflicting agent_id and virtual_screen combinations`() {
        val c1 = PhoneActionPolicy.resolveTargetSpec("default", "true")
        assertTrue(c1 is PhoneActionPolicy.TargetResolution.Conflict)
        assertEquals("TARGET_CONFLICT", (c1 as PhoneActionPolicy.TargetResolution.Conflict).reasonCode)

        val c2 = PhoneActionPolicy.resolveTargetSpec("task_bili", "false")
        assertTrue(c2 is PhoneActionPolicy.TargetResolution.Conflict)

        val c3 = PhoneActionPolicy.resolveTargetSpec("   ", null)
        assertTrue(c3 is PhoneActionPolicy.TargetResolution.Conflict)

        val c4 = PhoneActionPolicy.resolveTargetSpec(null, "invalid_bool")
        assertTrue(c4 is PhoneActionPolicy.TargetResolution.Conflict)

        val vMain = PhoneActionPolicy.resolveTargetSpec(null, "false")
        assertTrue(vMain is PhoneActionPolicy.TargetResolution.Valid)
        assertEquals("default", (vMain as PhoneActionPolicy.TargetResolution.Valid).spec.agentId)
        assertFalse(vMain.spec.isHostedVirtual)

        val vHosted = PhoneActionPolicy.resolveTargetSpec(null, "true")
        assertTrue(vHosted is PhoneActionPolicy.TargetResolution.Valid)
        assertEquals("virtual_default", (vHosted as PhoneActionPolicy.TargetResolution.Valid).spec.agentId)
        assertTrue(vHosted.spec.isHostedVirtual)
    }

    @Test
    fun `read-only policy blocks mutating actions and sensitive password or payment nodes`() {
        assertTrue(PhoneActionPolicy.isReadOnlyIntent("帮我只查看一下通知开关状态，不要修改任何设置"))
        assertFalse(PhoneActionPolicy.isReadOnlyIntent("帮我打开深色模式并保存"))

        val blockedType = PhoneActionPolicy.evaluateActionRisk(
            action = TypedUiAction.Type("secret"),
            isReadOnlyTask = true,
        )
        assertNotNull(blockedType)
        assertEquals("READ_ONLY_BLOCKED", blockedType!!.first)

        val blockedSwitch = PhoneActionPolicy.evaluateActionRisk(
            action = TypedUiAction.ClickNode("s1/12"),
            isReadOnlyTask = true,
            targetNodeDescription = "Switch checkable=true 允许通知",
        )
        assertNotNull(blockedSwitch)
        assertEquals("READ_ONLY_SWITCH_BLOCKED", blockedSwitch!!.first)

        val blockedPassword = PhoneActionPolicy.evaluateActionRisk(
            action = TypedUiAction.SetNodeText("s1/5", "123456"),
            isReadOnlyTask = false,
            targetNodeDescription = "EditText [password] 输入登录密码",
        )
        assertNotNull(blockedPassword)
        assertEquals("SENSITIVE_PASSWORD_NODE", blockedPassword!!.first)

        val blockedPay = PhoneActionPolicy.evaluateActionRisk(
            action = TypedUiAction.ClickNode("s1/9"),
            isReadOnlyTask = false,
            targetNodeDescription = "Button 立即支付 ¥99",
        )
        assertNotNull(blockedPay)
        assertEquals("SENSITIVE_CONFIRMATION_REQUIRED", blockedPay!!.first)

        val allowedScroll = PhoneActionPolicy.evaluateActionRisk(
            action = TypedUiAction.ScrollNode("s1/2", forward = true),
            isReadOnlyTask = true,
            targetNodeDescription = "RecyclerView 列表",
        )
        assertNull(allowedScroll)
    }

    @Test
    fun `safe automation event redacts tokens, phone numbers, and verification codes`() {
        val raw = "用户 Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig 手机 13812345678 验证码 849201 密码: mySecret123"
        val redacted = SafeAutomationEvent.redactSensitiveText(raw)
        assertFalse(redacted.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(redacted.contains("13812345678"))
        assertFalse(redacted.contains("849201"))
        assertFalse(redacted.contains("mySecret123"))
        assertTrue(redacted.contains("[REDACTED]"))
    }

    @Test
    fun `loop guard catches Wait loops and static Swipe or ScrollNode boundary loops`() {
        val guard = PhoneAgentLoopGuard()
        val waitAction = ParsedAgentAction("do", "Wait", mapOf("duration" to "2"))
        assertTrue(guard.recordAndEvaluate("pkg.a", waitAction) is PhoneAgentLoopGuard.Verdict.Allow)
        assertTrue(guard.recordAndEvaluate("pkg.a", waitAction) is PhoneAgentLoopGuard.Verdict.Allow)
        assertTrue(guard.recordAndEvaluate("pkg.a", waitAction) is PhoneAgentLoopGuard.Verdict.Warn)
        assertTrue(guard.recordAndEvaluate("pkg.a", waitAction) is PhoneAgentLoopGuard.Verdict.Stop)

        guard.reset()
        val scroll = ParsedAgentAction("do", "ScrollNode", mapOf("node" to "s1/3", "direction" to "forward"))
        assertTrue(guard.recordAndEvaluate("pkg.a", scroll, pageSignature = "sig_bottom") is PhoneAgentLoopGuard.Verdict.Allow)
        assertTrue(guard.recordAndEvaluate("pkg.a", scroll, pageSignature = "sig_bottom") is PhoneAgentLoopGuard.Verdict.Allow)
        assertTrue(guard.recordAndEvaluate("pkg.a", scroll, pageSignature = "sig_bottom") is PhoneAgentLoopGuard.Verdict.Warn)
        assertTrue(guard.recordAndEvaluate("pkg.a", scroll, pageSignature = "sig_bottom") is PhoneAgentLoopGuard.Verdict.Stop)

        // 页面签名变化时重置触底计数
        guard.reset()
        assertTrue(guard.recordAndEvaluate("pkg.a", scroll, pageSignature = "sig_1") is PhoneAgentLoopGuard.Verdict.Allow)
        assertTrue(guard.recordAndEvaluate("pkg.a", scroll, pageSignature = "sig_2") is PhoneAgentLoopGuard.Verdict.Allow)
        assertTrue(guard.recordAndEvaluate("pkg.a", scroll, pageSignature = "sig_3") is PhoneAgentLoopGuard.Verdict.Allow)
    }

    @Test
    fun `B03 unattached virtual agent refuses main-screen fallback input`() = runTest {
        val tools = mock<ToolImplementations>()
        val context = mock<Context> { on { packageName } doReturn "com.kiyori" }
        val handler = ActionHandler(context, 720, 1600, tools)
        handler.setAgentId("virtual_default")
        ActionHandler::class.java.getDeclaredField("visualObservationAvailable")
            .apply { isAccessible = true }
            .setBoolean(handler, true)

        val result = handler.executeAgentAction(ParsedAgentAction("do", "Tap", mapOf("element" to "500,500")))
        assertFalse(result.success)
        assertTrue(result.shouldFinish)
        assertTrue(result.message.orEmpty().contains("SESSION_LOST"))
        verifyNoInteractions(tools)
    }
}
