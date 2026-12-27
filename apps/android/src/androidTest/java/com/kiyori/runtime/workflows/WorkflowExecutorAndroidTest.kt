package com.kiyori.runtime.workflows

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.data.model.ConditionNode
import com.ai.assistance.operit.data.model.ConditionOperator
import com.ai.assistance.operit.data.model.ExecuteNode
import com.ai.assistance.operit.data.model.NodePosition
import com.ai.assistance.operit.data.model.ParameterValue
import com.ai.assistance.operit.data.model.TriggerNode
import com.ai.assistance.operit.data.model.Workflow
import com.ai.assistance.operit.data.model.WorkflowNodeConnection
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkflowExecutorAndroidTest {

    @Test
    fun diagnosticsExcludeTitlesPayloadsAndCallbackErrors() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val trigger = TriggerNode(
            id = "start",
            name = "fixture-node-title",
            triggerType = "manual",
            position = NodePosition(0f, 0f)
        )
        val workflow = Workflow(
            id = "flow",
            name = "fixture-workflow-title",
            enabled = true,
            nodes = listOf(trigger),
            connections = emptyList()
        )
        val executor = WorkflowExecutor(context)
        val extras = mapOf("sample" to "fixture-trigger-value")
        for (fail in listOf(false, true)) {
            val result = executor.executeWorkflow(workflow, triggerExtras = extras) { _, state ->
                if (fail && state is NodeExecutionState.Success) error("fixture-callback-error")
            }
            val business = result.nodeResults.getValue(trigger.id) as NodeExecutionState.Success
            assertTrue(business.result.contains("fixture-trigger-value"))
            assertEquals(!fail, result.success)
            if (fail) assertTrue(result.message.contains("fixture-callback-error"))
            val record = checkNotNull(result.executionRecord)
            assertEquals(workflow.id, record.workflowId)
            assertTrue(record.logs.any { it.nodeId == trigger.id })
            assertFalse(Json.encodeToString(record).contains("fixture-"))
        }
    }

    @Test
    fun nodeFailureShouldNotStopWorkflowExecution() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        val trigger = TriggerNode(
            id = "trigger",
            name = "Trigger",
            triggerType = "manual",
            position = NodePosition(0f, 0f)
        )

        val failingNode = ExecuteNode(
            id = "fail",
            name = "Failing Node",
            actionType = "",
            position = NodePosition(1f, 0f)
        )

        val succeedingNode = ConditionNode(
            id = "ok",
            name = "Succeeding Node",
            left = ParameterValue.StaticValue("1"),
            operator = ConditionOperator.EQ,
            right = ParameterValue.StaticValue("1"),
            position = NodePosition(1f, 1f)
        )

        val workflow = Workflow(
            id = "workflow",
            name = "Test Workflow",
            enabled = true,
            nodes = listOf(trigger, failingNode, succeedingNode),
            connections = listOf(
                WorkflowNodeConnection(sourceNodeId = trigger.id, targetNodeId = failingNode.id),
                WorkflowNodeConnection(sourceNodeId = trigger.id, targetNodeId = succeedingNode.id)
            )
        )

        val executor = WorkflowExecutor(context)

        val result = runBlocking {
            executor.executeWorkflow(workflow) { _, _ -> }
        }

        assertFalse(result.success)
        assertTrue(result.nodeResults[failingNode.id] is NodeExecutionState.Failed)
        assertTrue(result.nodeResults[succeedingNode.id] is NodeExecutionState.Success)
    }

    @Test
    fun onErrorBranchShouldExecuteWhenNodeFails() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        val trigger = TriggerNode(
            id = "trigger",
            name = "Trigger",
            triggerType = "manual",
            position = NodePosition(0f, 0f)
        )

        val mainNode = ExecuteNode(
            id = "main",
            name = "Main (Fail)",
            actionType = "",
            position = NodePosition(1f, 0f)
        )

        val successBranch = ConditionNode(
            id = "success",
            name = "Success Branch",
            left = ParameterValue.StaticValue("1"),
            operator = ConditionOperator.EQ,
            right = ParameterValue.StaticValue("1"),
            position = NodePosition(2f, 0f)
        )

        val errorBranch = ConditionNode(
            id = "error",
            name = "Error Branch",
            left = ParameterValue.StaticValue("1"),
            operator = ConditionOperator.EQ,
            right = ParameterValue.StaticValue("1"),
            position = NodePosition(2f, 1f)
        )

        val workflow = Workflow(
            id = "workflow",
            name = "Error Branch Test Workflow",
            enabled = true,
            nodes = listOf(trigger, mainNode, successBranch, errorBranch),
            connections = listOf(
                WorkflowNodeConnection(sourceNodeId = trigger.id, targetNodeId = mainNode.id),
                WorkflowNodeConnection(sourceNodeId = mainNode.id, targetNodeId = successBranch.id, condition = "on_success"),
                WorkflowNodeConnection(sourceNodeId = mainNode.id, targetNodeId = errorBranch.id, condition = "on_error")
            )
        )

        val executor = WorkflowExecutor(context)

        val result = runBlocking {
            executor.executeWorkflow(workflow) { _, _ -> }
        }

        assertTrue(result.nodeResults[mainNode.id] is NodeExecutionState.Failed)
        assertTrue(result.nodeResults[successBranch.id] is NodeExecutionState.Skipped)
        assertTrue(result.nodeResults[errorBranch.id] is NodeExecutionState.Success)
    }
}
