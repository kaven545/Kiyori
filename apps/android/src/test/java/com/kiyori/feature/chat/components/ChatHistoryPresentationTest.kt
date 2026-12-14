package com.kiyori.feature.chat.components

import com.ai.assistance.operit.data.model.ChatHistory
import com.kiyori.data.agent.ProjectCardSummary
import com.kiyori.data.model.DEFAULT_AI_HISTORY_GROUP
import com.kiyori.data.model.FLOATING_QUESTION_HISTORY_GROUP
import com.kiyori.data.model.PHOTO_AI_HISTORY_GROUP
import com.kiyori.data.model.PHOTO_QUESTION_HISTORY_GROUP
import com.kiyori.data.repository.ChatGroupScope
import com.kiyori.data.repository.ChatOrderChangedException
import com.kiyori.data.repository.applyChatOrderMove
import com.kiyori.feature.chat.viewmodel.ChatHistoryDisplayMode
import org.junit.Assert.*
import org.junit.Test

class ChatHistoryPresentationTest {
    private fun chat(id: String, group: String? = "work", card: String? = null, pinned: Boolean = false) =
        ChatHistory(id = id, title = id, messages = emptyList(), group = group,
            characterCardName = card, pinned = pinned)

    private val a = chat("a")
    private val other = chat("other", "other")
    private val hidden = chat("hidden")
    private val b = chat("b")
    private val all = listOf(a, other, hidden, b)

    @Test fun defaultFolderLeadsAndMergesLegacyUngroupedWithoutMutatingRecords() {
        val legacy = chat("legacy", null)
        val current = chat("current", DEFAULT_AI_HISTORY_GROUP)
        val floating = chat("question", FLOATING_QUESTION_HISTORY_GROUP)
        val items = historyFolderItems(listOf(other, floating, legacy, current), null, ChatGroupScope.All, emptySet(), "")
        val headers = items.filterIsInstance<HistoryListItem.Header>()
        assertEquals(listOf(DEFAULT_AI_HISTORY_GROUP, FLOATING_QUESTION_HISTORY_GROUP, "other"), headers.map { it.name })
        assertEquals(listOf("legacy", "current", "question", "other"), items.filterIsInstance<HistoryListItem.Item>().map { it.history.id })
        assertNull(legacy.group)
        assertTrue(sameHistorySortSection(legacy, current, ChatHistoryDisplayMode.BY_FOLDER))
        assertNull(historyGroupAfterMove(null, DEFAULT_AI_HISTORY_GROUP))
        assertEquals(FLOATING_QUESTION_HISTORY_GROUP, historyGroupAfterMove(null, FLOATING_QUESTION_HISTORY_GROUP))
    }

    @Test fun onlyDefaultFolderRemainsEmptyAndSearchOmitsUnmatchedFolders() {
        val items = historyFolderItems(listOf(other), null, ChatGroupScope.All, emptySet(), "")
        assertEquals(3, items.size)
        assertTrue((items[0] as HistoryListItem.Header).empty)
        assertEquals("other", (items[1] as HistoryListItem.Header).name)
        assertEquals("other", (items[2] as HistoryListItem.Item).history.id)
        val searched = historyFolderItems(listOf(other), null, ChatGroupScope.All, emptySet(), "needle")
        assertEquals(listOf("other"), searched.filterIsInstance<HistoryListItem.Header>().map { it.name })
        assertTrue(historyFolderItems(emptyList(), null, ChatGroupScope.All, emptySet(), "needle").isEmpty())
    }

    @Test fun sourceFoldersDisappearAfterLastRecordAndReturnWithTheirCollapsePreference() {
        listOf(FLOATING_QUESTION_HISTORY_GROUP, PHOTO_QUESTION_HISTORY_GROUP, PHOTO_AI_HISTORY_GROUP).forEach { group ->
            val record = chat("source", group)
            val key = historyGroupKey(null, group)
            val collapsed = setOf(key)
            fun folders(records: List<ChatHistory>, query: String = "") =
                historyFolderItems(records, null, ChatGroupScope.All, collapsed, query)

            val populated = folders(listOf(record, other))
            assertFalse(populated.filterIsInstance<HistoryListItem.Header>().single { it.name == group }.empty)
            assertFalse(populated.filterIsInstance<HistoryListItem.Item>().any { it.history.id == record.id })
            assertEquals(listOf(DEFAULT_AI_HISTORY_GROUP, "other"),
                folders(listOf(other)).filterIsInstance<HistoryListItem.Header>().map { it.name })
            assertEquals(listOf(DEFAULT_AI_HISTORY_GROUP),
                folders(emptyList()).filterIsInstance<HistoryListItem.Header>().map { it.name })
            assertEquals(listOf("other"),
                folders(listOf(other), "other").filterIsInstance<HistoryListItem.Header>().map { it.name })
            assertEquals(populated, folders(listOf(record, other)))
            assertEquals(listOf(record), folders(listOf(record), "source")
                .filterIsInstance<HistoryListItem.Item>().map { it.history })
        }
    }

    @Test fun sourceFoldersOnlyAppearInTheCharacterScopeThatContainsRecords() {
        val scope = ChatGroupScope.Card("writer")
        val items = historyFolderItems(listOf(chat("normal", null, "writer")), "writer", scope, emptySet(), "")
        assertEquals(listOf(DEFAULT_AI_HISTORY_GROUP), items.filterIsInstance<HistoryListItem.Header>().map { it.name })
        assertTrue(historyFolderItems(emptyList(), "writer", scope, emptySet(), "").isEmpty())
        val floating = chat("question", FLOATING_QUESTION_HISTORY_GROUP, "writer")
        val header = historyFolderItems(listOf(floating), "writer", scope, emptySet(), "")
            .filterIsInstance<HistoryListItem.Header>().single()
        assertEquals(FLOATING_QUESTION_HISTORY_GROUP, header.name)
        assertEquals(scope, header.scope)
        assertFalse(header.empty)
    }

    @Test fun defaultFolderCollapseKeepsRecordsAndCharacterScope() {
        val scope = ChatGroupScope.Card("writer")
        val key = historyGroupKey("writer", DEFAULT_AI_HISTORY_GROUP)
        val items = historyFolderItems(listOf(chat("legacy", null, "writer")), "writer", scope, setOf(key), "")
        val collapsedHeader = items.single() as HistoryListItem.Header
        assertEquals(scope, collapsedHeader.scope)
        assertEquals(DEFAULT_AI_HISTORY_GROUP, collapsedHeader.name)
        assertFalse(collapsedHeader.empty)
        assertEquals(1, historyFolderItems(listOf(chat("legacy", null)), "writer", scope, setOf(key), "AI")
            .filterIsInstance<HistoryListItem.Item>().size)
    }

    @Test fun defaultFolderReorderKeepsPersistedNullAndExplicitGroup() {
        val legacy = chat("legacy", null)
        val current = chat("current", DEFAULT_AI_HISTORY_GROUP)
        val values = listOf(current, legacy)
        val move = historyMenuMove(legacy, values, values, ChatHistoryDisplayMode.BY_FOLDER, HistoryMenuMove.UP)!!
        val result = applyChatOrderMove(values, move)
        assertEquals(listOf("legacy", "current"), result.map { it.id })
        assertEquals(listOf(null, DEFAULT_AI_HISTORY_GROUP), result.map { it.group })
    }

    @Test fun movingUpUsesSameFolderAndPreservesOtherRows() {
        val move = historyMenuMove(b, listOf(a, other, b), all,
            ChatHistoryDisplayMode.BY_FOLDER, HistoryMenuMove.UP)!!
        assertEquals("a", move.anchor!!.id)
        val result = applyChatOrderMove(all, move)
        assertEquals(listOf("b", "a", "other", "hidden"), result.map { it.id })
        assertEquals("work", result.first().group)
    }

    @Test fun bottomUsesFullBucketIncludingSearchHiddenTail() {
        val move = historyMenuMove(a, listOf(a, hidden), all,
            ChatHistoryDisplayMode.BY_FOLDER, HistoryMenuMove.BOTTOM)!!
        assertEquals("b", move.anchor!!.id)
        assertEquals(listOf("other", "hidden", "b", "a"), applyChatOrderMove(all, move).map { it.id })
    }

    @Test fun firstAndLastRowsDisableOnlyRelevantDirections() {
        assertNull(historyMenuMove(a, all, all, ChatHistoryDisplayMode.BY_FOLDER, HistoryMenuMove.UP))
        assertNull(historyMenuMove(b, all, all, ChatHistoryDisplayMode.BY_FOLDER, HistoryMenuMove.DOWN))
        assertNull(historyMenuMove(b, all, all, ChatHistoryDisplayMode.BY_FOLDER, HistoryMenuMove.BOTTOM))
        assertNotNull(historyMenuMove(a, all, all, ChatHistoryDisplayMode.BY_FOLDER, HistoryMenuMove.DOWN))
    }

    @Test fun pinBucketsNeverCrossOrImplicitlyUnpin() {
        val pinned = a.copy(pinned = true)
        val values = listOf(pinned, hidden, b)
        HistoryMenuMove.entries.forEach {
            assertNull(historyMenuMove(pinned, values, values, ChatHistoryDisplayMode.BY_FOLDER, it))
        }
        val anotherPin = b.copy(pinned = true)
        val move = historyMenuMove(pinned, listOf(pinned, anotherPin), listOf(pinned, anotherPin, hidden),
            ChatHistoryDisplayMode.BY_FOLDER, HistoryMenuMove.BOTTOM)!!
        assertTrue(applyChatOrderMove(listOf(pinned, anotherPin, hidden), move).first { it.id == a.id }.pinned)
    }

    @Test fun characterBucketsRespectGroupIdOverLegacyCardName() {
        val target = a.copy(characterGroupId = "team", characterCardName = "legacy")
        val same = b.copy(characterGroupId = "team")
        val different = hidden.copy(characterCardName = "legacy")
        val values = listOf(target, same, different)
        val move = historyMenuMove(target, values, values,
            ChatHistoryDisplayMode.BY_CHARACTER_CARD, HistoryMenuMove.BOTTOM)!!
        assertEquals(same.id, move.anchor!!.id)
        assertEquals("team", move.targetCharacterGroupId)
        assertEquals("legacy", move.targetCardName)
    }

    @Test fun folderModeDoesNotChangeCharacterBinding() {
        val target = a.copy(characterCardName = "one")
        val anchor = b.copy(characterCardName = "two")
        val values = listOf(target, anchor)
        val move = historyMenuMove(target, values, values,
            ChatHistoryDisplayMode.BY_FOLDER, HistoryMenuMove.DOWN)!!
        assertEquals("one", applyChatOrderMove(values, move).last().characterCardName)
        assertNull(historyMenuMove(target, values, values,
            ChatHistoryDisplayMode.BY_CHARACTER_CARD, HistoryMenuMove.DOWN))
    }

    @Test fun stalePinSnapshotCannotOverwriteConcurrentMutation() {
        val move = historyMenuMove(a, all, all, ChatHistoryDisplayMode.BY_FOLDER, HistoryMenuMove.BOTTOM)!!
        assertThrows(ChatOrderChangedException::class.java) {
            applyChatOrderMove(listOf(a.copy(pinned = true)) + all.drop(1), move)
        }
    }

    @Test fun deletedTargetHasNoMove() {
        HistoryMenuMove.entries.forEach {
            assertNull(historyMenuMove(a, all.drop(1), all.drop(1), ChatHistoryDisplayMode.BY_FOLDER, it))
        }
    }

    @Test fun dragRejectsCrossingPinnedBoundaryButAllowsOtherFolder() {
        val pinned = a.copy(pinned = true)
        assertFalse(isHistoryDragPositionValid(listOf(b, pinned), a.id, ChatHistoryDisplayMode.BY_FOLDER))
        assertFalse(isHistoryDragPositionValid(listOf(b, pinned), b.id, ChatHistoryDisplayMode.BY_FOLDER))
        assertTrue(isHistoryDragPositionValid(listOf(pinned, b), a.id, ChatHistoryDisplayMode.BY_FOLDER))
        assertTrue(isHistoryDragPositionValid(listOf(other, pinned, b), a.id, ChatHistoryDisplayMode.BY_FOLDER))
    }

    @Test fun dragBoundaryRespectsCharacterDisplayMode() {
        val values = listOf(a.copy(characterCardName = "one"), b.copy(characterCardName = "two", pinned = true))
        assertTrue(isHistoryDragPositionValid(values, b.id, ChatHistoryDisplayMode.BY_CHARACTER_CARD))
        assertFalse(isHistoryDragPositionValid(values, b.id, ChatHistoryDisplayMode.BY_FOLDER))
        assertFalse(isHistoryDragPositionValid(values, "missing", ChatHistoryDisplayMode.BY_FOLDER))
    }

    @Test fun userGroupNamesCannotCollideWithSentinelsOrSeparators() {
        val keys = listOf(
            historyGroupKey(null, null), historyGroupKey(null, "ungrouped"),
            historyGroupKey("all", null), historyGroupKey("a::b", "c"),
            historyGroupKey("a", "b::c"), historyGroupKey(null, ""),
            historyGroupKey("", null),
        )
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun searchExpandsWithoutChangingSavedCollapsePreference() {
        val collapsed = setOf("folder")
        assertFalse(isHistorySectionExpanded("folder", collapsed, ""))
        assertTrue(isHistorySectionExpanded("folder", collapsed, "needle"))
        assertFalse(isHistorySectionExpanded("folder", collapsed, "  "))
        assertTrue(isHistorySectionExpanded("other", collapsed, ""))
        assertEquals(setOf("folder"), collapsed)
    }

    @Test fun groupOrderPersistsCustomFolderOrderingAndAppendsNewFolders() {
        val items = historyFolderItems(
            histories = listOf(chat("c1", "alpha"), chat("c2", "beta"), chat("c3", null)),
            binding = null,
            scope = ChatGroupScope.All,
            collapsed = emptySet(),
            query = "",
            groupOrder = listOf("beta", DEFAULT_AI_HISTORY_GROUP),
        )
        val headers = items.filterIsInstance<HistoryListItem.Header>().map { it.name }
        assertEquals(listOf("beta", DEFAULT_AI_HISTORY_GROUP, "alpha"), headers)

        val movedUp = reorderNamesByMove(headers, listOf("beta", DEFAULT_AI_HISTORY_GROUP, "hiddenGroup"), "alpha", HistoryMenuMove.UP)
        assertEquals(listOf("beta", "alpha", DEFAULT_AI_HISTORY_GROUP, "hiddenGroup"), movedUp)

        val movedBottom = reorderNamesByMove(headers, emptyList(), "beta", HistoryMenuMove.BOTTOM)
        assertEquals(listOf(DEFAULT_AI_HISTORY_GROUP, "alpha", "beta"), movedBottom)
        assertNull(reorderNamesByMove(headers, emptyList(), "beta", HistoryMenuMove.UP))
    }

    @Test fun projectOrderRespectsPinnedBucketAndSavedOrder() {
        fun project(id: String) = ProjectCardSummary(
            projectId = id,
            title = id,
            description = "",
            createdAt = 1L,
            updatedAt = 1L,
            chatCount = 0,
            folderCount = 1,
        )
        val cards = listOf(project("p1"), project("p2"), project("p3"), project("p4"))
        val ordered = sortProjectsByPinAndOrder(
            cards = cards,
            savedOrder = listOf("p3", "p1", "p4", "p2"),
            pinnedIds = setOf("p2", "p4"),
        )
        assertEquals(listOf("p4", "p2", "p3", "p1"), ordered.map { it.projectId })

        val movedPinned = computeProjectMenuOrder(
            orderedCards = ordered,
            savedOrder = listOf("p3", "p1", "p4", "p2"),
            pinnedIds = setOf("p2", "p4"),
            targetProjectId = "p2",
            direction = HistoryMenuMove.UP,
        )
        assertEquals(listOf("p2", "p4", "p3", "p1"), movedPinned)

        // 置顶桶首项不可继续上移，普通桶末项不可继续下移或置底
        assertNull(computeProjectMenuOrder(ordered, emptyList(), setOf("p2", "p4"), "p4", HistoryMenuMove.UP))
        assertNull(computeProjectMenuOrder(ordered, emptyList(), setOf("p2", "p4"), "p1", HistoryMenuMove.DOWN))
        assertNull(computeProjectMenuOrder(ordered, emptyList(), setOf("p2", "p4"), "p1", HistoryMenuMove.BOTTOM))
    }
}
