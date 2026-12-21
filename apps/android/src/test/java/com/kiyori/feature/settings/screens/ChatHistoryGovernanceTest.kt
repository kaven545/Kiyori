package com.kiyori.feature.settings.screens

import com.ai.assistance.operit.data.model.ChatHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class ChatHistoryGovernanceTest {
    private fun chat(
        id: String,
        title: String,
        characterCardName: String? = null,
        characterGroupId: String? = null,
        workspace: String? = null,
        isSubagent: Boolean = false,
        updatedHour: Int = 10,
    ) = ChatHistory(
        id = id,
        title = title,
        messages = emptyList(),
        updatedAt = LocalDateTime.of(2026, 12, 21, updatedHour, 0),
        workspace = workspace,
        characterCardName = characterCardName,
        characterGroupId = characterGroupId,
        isSubagent = isSubagent,
    )

    @Test
    fun `partition isolates subagent chats while protecting their bound workspaces`() {
        val histories = listOf(
            chat("p1", "Primary 1", workspace = "/ws/primary"),
            chat("p2", "Primary 2"),
            chat("s1", "Subagent child", workspace = "/ws/subagent", isSubagent = true),
        )
        val partition = partitionPrimaryAndSubagentChats(histories) { it }
        assertEquals(listOf("p1", "p2"), partition.primaryChats.map { it.id })
        assertEquals(1, partition.subagentCount)
        assertEquals(setOf("/ws/primary", "/ws/subagent"), partition.allBoundWorkspaceCanonicalPaths)
    }

    @Test
    fun `filter modes distinguish unbound, missing character or group, and workspace chats`() {
        val chats = listOf(
            chat("ok", "Normal Chat", characterCardName = "Kiyori", workspace = "/ws/a"),
            chat("unbound", "Unbound Chat"),
            chat("missing_card", "Deleted Persona Chat", characterCardName = "DeletedCard"),
            chat("missing_group", "Deleted Group Chat", characterGroupId = "grp_gone"),
            chat("ok_group", "Valid Group Chat", characterGroupId = "grp_live", workspace = "/ws/b"),
        )
        val knownNames = setOf("Kiyori")
        val groupMap = mapOf("grp_live" to "Dev Team")

        assertEquals(
            5,
            filterAndSortPrimaryChats(chats, ChatHistoryFilterMode.ALL, "", knownNames, groupMap).size,
        )
        assertEquals(
            listOf("unbound"),
            filterAndSortPrimaryChats(chats, ChatHistoryFilterMode.UNBOUND_CHARACTER, "", knownNames, groupMap).map { it.id },
        )
        assertEquals(
            setOf("missing_card", "missing_group"),
            filterAndSortPrimaryChats(chats, ChatHistoryFilterMode.MISSING_CHARACTER, "", knownNames, groupMap).map { it.id }.toSet(),
        )
        assertEquals(
            setOf("ok", "ok_group"),
            filterAndSortPrimaryChats(chats, ChatHistoryFilterMode.HAS_WORKSPACE, "", knownNames, groupMap).map { it.id }.toSet(),
        )
        assertEquals(
            listOf("ok_group"),
            filterAndSortPrimaryChats(chats, ChatHistoryFilterMode.ALL, "Dev Team", knownNames, groupMap).map { it.id },
        )
    }

    @Test
    fun `reconcileChatSelection prunes deleted ids and isolates hidden selections`() {
        val summary = reconcileChatSelection(
            selectedIds = setOf("p1", "p2", "deleted", "subagent_1"),
            validPrimaryIds = setOf("p1", "p2", "p3"),
            visibleFilteredIds = setOf("p1", "p3"),
        )
        assertEquals(setOf("p1", "p2"), summary.validSelectedIds)
        assertEquals(setOf("p1"), summary.visibleSelectedIds)
        assertEquals(1, summary.hiddenSelectedCount)

        val empty = reconcileChatSelection(emptySet(), setOf("p1"), setOf("p1"))
        assertTrue(empty.validSelectedIds.isEmpty())
        assertTrue(empty.visibleSelectedIds.isEmpty())
        assertEquals(0, empty.hiddenSelectedCount)
    }
}
