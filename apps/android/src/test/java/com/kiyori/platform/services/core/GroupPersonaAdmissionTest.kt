package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.CharacterGroupCard
import com.ai.assistance.operit.data.model.GroupMemberConfig
import com.ai.assistance.operit.data.model.PromptFunctionType
import com.kiyori.data.preferences.CharacterCardManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.IOException

class GroupPersonaAdmissionTest {
    private suspend fun selectedGroup(
        read: suspend (String) -> CharacterGroupCard?,
    ) = resolveGroupPersonaAdmission(
        eligible = true,
        promptFunctionType = PromptFunctionType.CHAT,
        roleCardIdOverride = null,
        activePrompt = { ActivePrompt.CharacterGroup("g") },
        groupById = read,
    )

    @Test
    fun missingEmptyOrMismatchedGroupCannotBecomeASingleCard() = runBlocking {
        val empty = CharacterGroupCard("g", "group")
        val member = GroupMemberConfig("member")
        assertSame(GroupPersonaAdmission.Rejected.Empty, selectedGroup { empty })
        assertSame(GroupPersonaAdmission.Rejected.Unavailable, selectedGroup { null })
        assertSame(GroupPersonaAdmission.Rejected.Unavailable, selectedGroup {
            empty.copy(id = "other", members = listOf(member))
        })
        assertSame(GroupPersonaAdmission.Rejected.Unavailable, selectedGroup {
            empty.copy(members = listOf(GroupMemberConfig(" ")))
        })
    }

    @Test
    fun selectionAndOrderedMembersAreFrozenOnceForTheAcceptedGroup() = runBlocking {
        val members = mutableListOf(GroupMemberConfig("b", 2), GroupMemberConfig("a", 1))
        var reads = 0
        val lookups = mutableListOf<String>()
        val result = resolveGroupPersonaAdmission(
            eligible = true,
            promptFunctionType = PromptFunctionType.CHAT,
            roleCardIdOverride = null,
            activePrompt = { ActivePrompt.CharacterGroup("g${++reads}") },
            groupById = { id ->
                lookups += id
                CharacterGroupCard(id, "group", members = members)
            },
        ) as GroupPersonaAdmission.ReadyGroup
        members.clear()
        assertEquals(1, reads)
        assertEquals(listOf("g1"), lookups)
        assertEquals("g1", result.group.id)
        assertEquals(listOf("a", "b"), result.group.members.map { it.characterCardId })
    }

    @Test
    fun singleSelectionKeepsItsOwnIdIncludingTheRealDefault() = runBlocking {
        for (id in listOf("selected", CharacterCardManager.DEFAULT_CHARACTER_CARD_ID)) {
            val result = resolveGroupPersonaAdmission(
                true, PromptFunctionType.CHAT, null,
                activePrompt = { ActivePrompt.CharacterCard(id) },
                groupById = { throw AssertionError("single card opened a group") },
            )
            assertEquals(GroupPersonaAdmission.Single(id), result)
        }
    }

    @Test
    fun voiceExplicitRoleAndDirectedSendsDoNotReadTheSelector() = runBlocking {
        for ((eligible, type, overrideId) in listOf(
            Triple(true, PromptFunctionType.VOICE, null),
            Triple(true, PromptFunctionType.CHAT, "explicit"),
            Triple(false, PromptFunctionType.CHAT, null),
        )) {
            val result = resolveGroupPersonaAdmission(
                eligible, type, overrideId,
                activePrompt = { throw AssertionError("unexpected selection read") },
                groupById = { throw AssertionError("unexpected group read") },
            )
            assertEquals(GroupPersonaAdmission.Single(), result)
        }
    }

    @Test
    fun unavailableStorageRejectsAndCancellationPropagates() = runBlocking {
        assertSame(GroupPersonaAdmission.Rejected.Unavailable, selectedGroup { throw IOException() })
        val cancellation = CancellationException("cancelled")
        val failure = runCatching { selectedGroup { throw cancellation } }.exceptionOrNull()
        assertSame(cancellation, failure)
    }
}
