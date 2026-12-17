package com.kiyori.feature.chat.components

import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.agent.SubagentBusyReason
import com.kiyori.data.agent.SubagentLineageNode
import com.kiyori.data.agent.SubagentLivePhase
import com.kiyori.data.agent.SubagentMode
import com.kiyori.data.agent.SubagentPermissionProfile
import com.kiyori.data.agent.SubagentRunStatus
import com.kiyori.data.agent.SubagentSessionEntity
import com.kiyori.data.agent.SubagentSpawnType
import com.kiyori.platform.util.ChatMarkupRegex
import com.kiyori.runtime.api.chat.enhance.ConversationMarkupManager
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames
import com.kiyori.ui.chat.SubagentUiStatus
import com.kiyori.ui.chat.formatCompactTokens
import com.kiyori.ui.chat.formatDurationCompact
import com.kiyori.ui.chat.parseSubagentToolCard
import com.kiyori.ui.chat.subagentStatusCounts
import com.kiyori.ui.chat.subagentUiStatus
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubagentUiTest {
    @Test
    fun sharedMetricsKeepDurationAndTokenUnitBoundaries() {
        assertEquals("0s", formatDurationCompact(-1L))
        assertEquals("59s", formatDurationCompact(59_999L))
        assertEquals("1m00s", formatDurationCompact(60_000L))
        assertEquals("1h01m", formatDurationCompact(3_660_000L))
        assertEquals("999 tok", formatCompactTokens(999L))
        assertEquals("1.0K tok", formatCompactTokens(1_000L))
        assertEquals("1.0M tok", formatCompactTokens(1_000_000L))
    }

    @Test
    fun busyMessageSurvivesAggregationAndErrorMarkup() {
        for (reason in SubagentBusyReason.entries) {
            val message = "Subagent child is currently running."
            val detail = JSONObject()
                .put("subagent_id", "child")
                .put("status", "running")
                .put("busy_reason", reason.wire)
                .put("error", message)
                .toString()
            val tool = SubagentToolNames.MESSAGE
            val result = ToolExecutionManager.aggregateTerminalToolResult(
                tool,
                listOf(ToolResult(tool, false, StringResultData(detail), message)),
            )
            val xml = ConversationMarkupManager.formatToolResultForMessage(result, tool, "call-1")
            val name = requireNotNull(ChatMarkupRegex.nameAttr.find(xml)).groupValues[1]
            val content = requireNotNull(ChatMarkupRegex.contentTag.find(xml)).groupValues[1]
            val status = requireNotNull(ChatMarkupRegex.statusAttr.find(xml)).groupValues[1]
            assertEquals("error", status)
            val card = requireNotNull(parseSubagentToolCard(name, content, status == "success"))
            assertEquals("child", card.subagentId)
            assertEquals(reason, card.busyReason)
            assertNull(card.mode)
        }
    }

    @Test
    fun structuredStopsSurviveToolAggregationAndMarkup() {
        for (stop in listOf("missing_workspace", "sandbox_violation", "max_steps", "max_tokens", "timeout")) {
            val tool = SubagentToolNames.SPAWN
            val json = JSONObject().put("status", "failed").put("error", "stopped")
                .put("stop_reason", stop).put("consumed_steps", 3)
                .put("permission_profile", "workspace_write")
                .put("missing_capability", org.json.JSONArray().put("create_file"))
                .put("usage", JSONObject().put("input_tokens", 17).put("output_tokens", 3))
            if (stop != "missing_workspace") json.put("subagent_id", "child")
            val result = ToolExecutionManager.aggregateTerminalToolResult(tool,
                listOf(ToolResult(tool, false, StringResultData(json.toString()), "stopped")))
            val xml = ConversationMarkupManager.formatToolResultForMessage(result, tool, "call-1")
            val content = requireNotNull(ChatMarkupRegex.contentTag.find(xml)).groupValues[1]
            val card = requireNotNull(parseSubagentToolCard(tool, content, false))
            assertEquals(stop, card.stopReason)
            assertEquals(20L, card.totalTokens)
            assertEquals(3, card.consumedSteps)
            assertEquals("create_file", card.missingCapability)
        }
    }

    @Test
    fun normalResultsRemainLimitedToSpawnForkAndMessage() {
        val json = """{"subagent_id":"child","mode":"continuable","status":"completed","summary":"ok"}"""
        for (tool in listOf(SubagentToolNames.SPAWN, SubagentToolNames.FORK, SubagentToolNames.MESSAGE)) {
            val card = requireNotNull(parseSubagentToolCard(tool, json, true))
            assertEquals(SubagentMode.CONTINUABLE, card.mode)
            assertEquals(SubagentRunStatus.COMPLETED, card.status)
            assertEquals("ok", card.summary)
            assertNull(card.busyReason)
        }
        assertNull(parseSubagentToolCard(SubagentToolNames.CHECK, json, true))
        assertNull(parseSubagentToolCard("other_tool", json, true))
        assertNull(parseSubagentToolCard(SubagentToolNames.MESSAGE, "$json$json", true))
        assertNull(parseSubagentToolCard(SubagentToolNames.MESSAGE, """{"subagent_id":null}""", true))
    }

    @Test
    fun unrelatedAndMalformedErrorsKeepTheirFullGenericMessage() {
        val json = """{"subagent_id":"child","busy_reason":"running","error":"busy"}"""
        val tool = SubagentToolNames.MESSAGE
        assertNull(parseSubagentToolCard(SubagentToolNames.SPAWN, "<error>$json</error>", false))
        assertNull(parseSubagentToolCard(tool, "<error>Other error\n$json</error>", false))
        assertNull(parseSubagentToolCard(tool, "<error>denied</error>", false))
        assertNull(parseSubagentToolCard(tool, "<error>${json.replace("running", "unknown")}</error>", false))
        assertNull(parseSubagentToolCard(tool, "<error>{invalid}</error>", false))
        assertNull(parseSubagentToolCard(tool, "<error>$json</error>trailing", false))
    }

    @Test
    fun livePhasesRefineActiveRowsWithoutOverwritingTerminalRows() {
        val phases = mapOf(
            "waiting" to SubagentLivePhase.QUEUED,
            "permission" to SubagentLivePhase.AWAITING_APPROVAL,
            "stopping" to SubagentLivePhase.CANCELLING,
            "done" to SubagentLivePhase.RUNNING,
            "elsewhere" to SubagentLivePhase.QUEUED,
        )
        val nodes = listOf(
            node("running"),
            node("waiting"),
            node("permission"),
            node("stopping", SubagentRunStatus.AWAITING_APPROVAL),
            node("done", SubagentRunStatus.COMPLETED),
        )
        assertEquals(
            mapOf(
                SubagentUiStatus.RUNNING to 1,
                SubagentUiStatus.QUEUED to 1,
                SubagentUiStatus.AWAITING_APPROVAL to 1,
                SubagentUiStatus.CANCELLING to 1,
                SubagentUiStatus.COMPLETED to 1,
            ),
            subagentStatusCounts(nodes, phases),
        )
        assertEquals(
            SubagentUiStatus.CANCELLED,
            subagentUiStatus(SubagentRunStatus.CANCELLED, SubagentLivePhase.CANCELLING),
        )
        assertEquals(
            SubagentUiStatus.AWAITING_APPROVAL,
            subagentUiStatus(SubagentRunStatus.AWAITING_APPROVAL, null),
        )
    }

    @Test
    fun requiredCapabilityUnavailableAndRestrictionReasonsParseIntoCardData() {
        val tool = SubagentToolNames.SPAWN
        val json = JSONObject()
            .put("status", "failed")
            .put("error", "Requested permission profile workspace_write was restricted to read_only.")
            .put("stop_reason", "required_capability_unavailable")
            .put("requested_permission_profile", "workspace_write")
            .put("effective_permission_profile", "read_only")
            .put("permission_profile", "read_only")
            .put("workspace_check", "not_required")
            .put("restriction_reasons", org.json.JSONArray().put("parent_plan_mode"))
            .put("missing_capability", org.json.JSONArray().put("create_file"))
            .put("turn_usage", JSONObject().put("input_tokens", 120).put("output_tokens", 30).put("total_tokens", 150))
            .put("active_ms", 4200L)
            .put("approval_wait_ms", 1800L)
        val result = ToolExecutionManager.aggregateTerminalToolResult(
            tool,
            listOf(ToolResult(tool, false, StringResultData(json.toString()), "Requested permission profile workspace_write was restricted to read_only.")),
        )
        val xml = ConversationMarkupManager.formatToolResultForMessage(result, tool, "call-2")
        val content = requireNotNull(ChatMarkupRegex.contentTag.find(xml)).groupValues[1]
        val card = requireNotNull(parseSubagentToolCard(tool, content, false))
        assertEquals("", card.subagentId)
        assertEquals("required_capability_unavailable", card.stopReason)
        assertEquals(SubagentPermissionProfile.WORKSPACE_WRITE, card.requestedPermissionProfile)
        assertEquals(SubagentPermissionProfile.READ_ONLY, card.permissionProfile)
        assertEquals(listOf("parent_plan_mode"), card.restrictionReasons)
        assertEquals("not_required", card.workspaceCheck)
        assertEquals("create_file", card.missingCapability)
        assertEquals(150L, card.totalTokens)
        assertEquals(4200L, card.activeMs)
        assertEquals(1800L, card.approvalWaitMs)
    }

    private fun node(id: String, status: SubagentRunStatus = SubagentRunStatus.RUNNING) =
        SubagentLineageNode(
            entity = SubagentSessionEntity(
                childChatId = id,
                parentChatId = "root",
                rootChatId = "root",
                depth = 1,
                mode = SubagentMode.CONTINUABLE.wire,
                spawnType = SubagentSpawnType.FRESH.wire,
                taskLabel = id,
                status = status.wire,
                createdAt = 1L,
                updatedAt = 1L,
            ),
            chatTitle = id,
        )
}
