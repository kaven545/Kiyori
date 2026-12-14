package com.ai.assistance.operit.api.chat

import com.ai.assistance.operit.data.model.ToolParameterSchema
import com.ai.assistance.operit.data.model.ToolPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancedAIServicePureLogicTest {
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
