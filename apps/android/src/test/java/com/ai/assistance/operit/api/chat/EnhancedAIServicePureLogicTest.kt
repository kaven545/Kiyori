package com.ai.assistance.operit.api.chat

import com.ai.assistance.operit.data.model.ToolParameterSchema
import com.ai.assistance.operit.data.model.ToolPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.runtime.api.chat.ToolSubtreeTrace
import kotlinx.coroutines.runBlocking

class EnhancedAIServicePureLogicTest {
    @Test fun finalRequestIsAnswerOnlyAndDoesNotRewriteHistory() {
        val history = listOf(PromptTurn(PromptTurnKind.SYSTEM, "system"),
            PromptTurn(PromptTurnKind.USER, "task"), PromptTurn(PromptTurnKind.ASSISTANT, "call"),
            PromptTurn(PromptTurnKind.TOOL_RESULT, "result"))
        for (limit in ApiPreferences.CHAT_REQUEST_LIMITS) {
            val budget = ConversationTurnBudget(maxProviderHops = limit)
            repeat(limit - 1) { index ->
                assertTrue(budget.tryBeginProviderHop())
                val step = budget.nextStep(true, emptyList(), emptyList())
                assertEquals(index == limit - 2, step.answerOnly)
                assertEquals(index >= limit - 9, step.guidance.isNotEmpty())
                val wire = step.project(history)
                assertEquals(history.drop(1), wire.drop(1))
                assertEquals("system", history.first().content)
                if (step.answerOnly) assertTrue(budget.tryBeginProviderHop(step.answerOnly))
            }
            assertTrue(budget.answerOnly)
            assertFalse(budget.tryBeginProviderHop())
            assertEquals(limit, budget.providerHops)
        }
    }

    @Test fun repeatedFailedBatchesWarnThenCloseButChangedInputsAndSuccessBreakStreak() {
        val budget = ConversationTurnBudget()
        fun step(path: String = "a", success: Boolean = false, interactive: Boolean = true): ConversationStep {
            assertTrue(budget.tryBeginProviderHop())
            val tool = AITool("read_file", listOf(ToolParameter("path", path)))
            return budget.nextStep(interactive, listOf(tool),
                listOf(ToolResult(tool.name, success, StringResultData(""), if (success) null else "missing")))
        }
        repeat(6) { assertEquals(ConversationStep(), step(interactive = false)) }
        assertEquals(ConversationStep(), step())
        assertTrue(step().guidance.isNotEmpty())
        assertEquals(ConversationStep(), step("b"))
        assertEquals(ConversationStep(), step(success = true))
        repeat(3) { assertFalse(step().answerOnly) }
        assertTrue(step().answerOnly)
        assertTrue(budget.tryBeginProviderHop(finalAnswer = true))
        assertFalse(budget.tryBeginProviderHop())
    }

    @Test fun longToolChainIsIterativeAndStopsWhenExecutionIsInvalidated() = runBlocking {
        var count = 0
        runConversationSteps({ count < 10000 }) { previous ->
            assertEquals(count, previous?.depth ?: 0)
            ToolSubtreeTrace.create(++count, previous, "batch-$count")
        }
        assertEquals(10000, count)
        runConversationSteps({ true }) { count++; null }
        assertEquals(10001, count)
    }

    @Test
    fun consecutiveRecoveryBudgetStopsInfinitePureThinkingOrTruncatedToolLoops() {
        val budget = ConversationTurnBudget(maxConsecutiveRecoveries = 2, maxProviderHops = 10)
        assertTrue(budget.tryBeginRecovery())
        assertTrue(budget.tryBeginRecovery())
        assertFalse(budget.tryBeginRecovery())
        assertEquals(2, budget.consecutiveRecoveries)

        budget.onToolProgress()
        assertEquals(0, budget.consecutiveRecoveries)
        assertTrue(budget.tryBeginRecovery())
    }

    @Test
    fun providerHopBudgetNeverResetsAndBoundsTotalBilling() {
        val budget = ConversationTurnBudget(maxConsecutiveRecoveries = 5, maxProviderHops = 3)
        assertTrue(budget.tryBeginProviderHop())
        budget.onToolProgress()
        assertTrue(budget.tryBeginProviderHop())
        assertTrue(budget.tryBeginProviderHop())
        assertFalse(budget.tryBeginProviderHop())
        assertEquals(3, budget.providerHops)
    }

    @Test
    fun defaultBudgetCapsRecoveriesAndTotalHops() {
        val budget = ConversationTurnBudget()
        var recoveries = 0
        while (budget.tryBeginRecovery()) {
            recoveries += 1
        }
        assertEquals(MAX_CONSECUTIVE_RECOVERIES_PER_TURN, recoveries)
        var hops = 0
        while (budget.tryBeginProviderHop()) {
            hops += 1
        }
        assertEquals(MAX_PROVIDER_HOPS_PER_TURN, hops)
    }

    @Test
    fun promptHookToolSchemaRoundTripKeepsEnumItemTypeDefaultAndOrder() {
        val tools = listOf(
            ToolPrompt(
                name = "write_file",
                description = "write content",
                parametersStructured = listOf(
                    ToolParameterSchema(
                        name = "mode",
                        type = "string",
                        description = "write mode",
                        required = false,
                        default = "replace",
                        enumValues = listOf("replace", "delete", "create"),
                    ),
                    ToolParameterSchema(
                        name = "paths",
                        type = "array",
                        description = "target paths",
                        required = true,
                        itemType = "string",
                    ),
                ),
            ),
            ToolPrompt(
                name = "read_file",
                description = "read content",
                parametersStructured = listOf(
                    ToolParameterSchema(
                        name = "path",
                        type = "string",
                        description = "file path",
                    ),
                ),
            ),
        )

        val serialized = PromptHookToolSchemaCodec.serialize(tools)
        val modeSchema = serialized.first()["parametersStructured"] as List<*>
        val mode = modeSchema.first() as Map<*, *>
        assertEquals(listOf("replace", "delete", "create"), mode["enumValues"])
        val paths = modeSchema[1] as Map<*, *>
        assertEquals("string", paths["itemType"])
        assertNull((modeSchema[1] as Map<*, *>)["enumValues"])

        val restored = PromptHookToolSchemaCodec.deserialize(serialized)
        assertEquals(listOf("write_file", "read_file"), restored.map { it.name })
        val restoredMode = restored.first().parametersStructured!!.first()
        assertEquals(listOf("replace", "delete", "create"), restoredMode.enumValues)
        assertEquals("replace", restoredMode.default)
        assertFalse(restoredMode.required)
        val restoredPaths = restored.first().parametersStructured!![1]
        assertEquals("string", restoredPaths.itemType)
        assertNull(restoredPaths.enumValues)
        assertEquals("write_file", restored.first().name)
        assertEquals("write content", restored.first().description)
    }
}
