package com.kiyori.runtime.api.chat.llmprovider

import com.ai.assistance.operit.data.model.ApiProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatGptPlanContractTest {
    @Test
    fun `strictly blocks non-official endpoints and non-POST methods for ChatGPT Plan`() {
        ChatGptPlanTransport.validateOfficialResponsesDestination("https://api.openai.com/v1/responses", "POST")
        assertThrows(IllegalArgumentException::class.java) {
            ChatGptPlanTransport.validateOfficialResponsesDestination("https://relay.example.com/v1/responses", "POST")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ChatGptPlanTransport.validateOfficialResponsesDestination("https://api.openai.com/v1/responses", "GET")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ChatGptPlanTransport.validateOfficialResponsesDestination("http://api.openai.com/v1/responses", "POST")
        }
    }

    @Test
    fun `classifies upstream subscription errors and requires semantic response_completed for SSE`() {
        val limit = ChatGptPlanTransport.classifyHttpError(
            429,
            """{"error":{"code":"subscription_sharing_usage_limit_exceeded","message":"Usage limit reached"}}""",
        )
        assertEquals(ChatGptPlanErrorCategory.USAGE_LIMIT_EXCEEDED, limit.category)
        assertFalse(limit.category.retryable)

        val notEligible = ChatGptPlanTransport.classifyHttpError(
            403,
            """{"error":{"code":"subscription_sharing_user_not_eligible","message":"Not eligible"}}""",
        )
        assertEquals(ChatGptPlanErrorCategory.USER_NOT_ELIGIBLE, notEligible.category)

        // [DONE] without response.completed must NEVER count as COMPLETED.
        val doneOnly = ChatGptPlanTransport.evaluateSseTerminal(
            lastEventType = "response.output_text.delta",
            responseStatus = null,
            responseId = "resp_1",
            errorCode = null,
        )
        assertEquals(PlanStreamTerminalKind.PREMATURE_EOF, doneOnly.terminalKind)

        val completed = ChatGptPlanTransport.evaluateSseTerminal(
            lastEventType = "response.completed",
            responseStatus = "completed",
            responseId = "resp_1",
            errorCode = null,
        )
        assertEquals(PlanStreamTerminalKind.COMPLETED, completed.terminalKind)
    }

    @Test
    fun `account plan readiness enforces verified grant and live catalog membership`() {
        val missingGrant = ChatConfigReadiness.evaluateAccountPlan(false, "gpt-5.6", setOf("gpt-5.6"))
        assertEquals(ChatConfigReadinessIssue.ACCOUNT_GRANT_REQUIRED, missingGrant.issue)

        val missingModel = ChatConfigReadiness.evaluateAccountPlan(true, "gpt-4o", setOf("gpt-5.6"))
        assertEquals(ChatConfigReadinessIssue.ACCOUNT_MODEL_UNAVAILABLE, missingModel.issue)

        val ready = ChatConfigReadiness.evaluateAccountPlan(true, "gpt-5.6", setOf("gpt-5.6"))
        assertTrue(ready.isReady)
    }

    @Test
    fun `isolates capability profile between API mode and ChatGPT Plan mode for the same model`() {
        val apiProfile = ModelCapabilityResolver.resolve(
            providerType = ApiProviderType.OPENAI_RESPONSES,
            modelName = "gpt-5.6",
            apiEndpoint = "https://api.openai.com/v1/responses",
            accessProfile = AccessProfile.STANDARD,
        )
        val planProfile = ModelCapabilityResolver.resolve(
            providerType = ApiProviderType.OPENAI_RESPONSES,
            modelName = "gpt-5.6",
            apiEndpoint = "https://api.openai.com/v1/responses",
            accessProfile = AccessProfile.CHATGPT_PLAN,
        )
        assertEquals(ExecutionPersistenceCapability.OPENAI_BACKGROUND_SEQUENCE_RESUME, apiProfile.executionPersistence)
        assertEquals(ExecutionPersistenceCapability.RESPONSES_AT_MOST_ONCE, planProfile.executionPersistence)
        assertEquals(ToolDiscoveryCapability.EAGER_ONLY, planProfile.toolDiscovery)
        val compiledPlan = ModelRequestCompiler.compile(planProfile, UserExecutionIntent(true, 3))
        assertFalse(compiledPlan.background)
        assertEquals(false, compiledPlan.store)
        assertFalse(compiledPlan.toolSearchEnabled)
    }
}
