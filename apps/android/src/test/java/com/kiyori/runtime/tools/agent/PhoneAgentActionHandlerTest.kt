package com.kiyori.runtime.tools.agent

import android.content.Context
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verifyNoInteractions

class PhoneAgentActionHandlerTest {
    @Test fun `coordinate actions without a real visual frame stop before resolving any device executor`() = runTest {
        val tools = mock<ToolImplementations>()
        val handler = ActionHandler(mock<Context>(), 100, 100, tools)
        for (name in listOf("Tap", "Swipe")) {
            val result = handler.executeAgentAction(ParsedAgentAction("do", name, mapOf("element" to "10,10")))
            assertFalse(result.success)
            assertTrue(result.message.orEmpty().contains("coordinate input was not executed"))
        }
        verifyNoInteractions(tools)
    }

    @Test fun `an explicit confirmation flag stops coordinate and node input before any tool runs`() = runTest {
        val tools = mock<ToolImplementations>()
        val handler = ActionHandler(mock<Context>(), 100, 100, tools)
        for (name in listOf("Tap", "ClickNode", "SetNodeText")) {
            val result = handler.executeAgentAction(ParsedAgentAction("do", name,
                mapOf("message" to "Confirm this operation", "element" to "10,10", "node" to "snapshot/0")))
            assertFalse(result.success)
            assertTrue(result.shouldFinish)
            assertTrue(result.message.orEmpty().contains("no action executed"))
        }
        verifyNoInteractions(tools)
    }
}
