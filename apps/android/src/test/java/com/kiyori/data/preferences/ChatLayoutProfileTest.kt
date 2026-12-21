package com.kiyori.data.preferences

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatLayoutProfileTest {
    @Test fun legacyDefaultsAndNonFiniteFieldsAreSafe() {
        val invalid = ChatLayoutProfile(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NaN, Float.NaN)
        assertEquals(ChatLayoutProfile(), invalid.normalized())
        assertEquals(listOf(2f, 16f, 1f, 0f, 12f), ChatLayoutProfile().values())
    }

    @Test fun clampBothExtremesWithoutRoundingExistingValues() {
        assertEquals(
            listOf(0f, 48f, .8f, 8f, 0f),
            ChatLayoutProfile(-1f, 49f, 0f, 12f, -1f).normalized().values(),
        )
        assertEquals(
            listOf(48f, 0f, 2f, -1f, 48f),
            ChatLayoutProfile(56f, -2f, 4f, -5f, 64f).normalized().values(),
        )
        assertEquals(.315f, ChatLayoutProfile(letterSpacing = .315f).normalized().letterSpacing, 0f)
    }

    @Test fun draftRoundTripsAndRejectsPartialState() {
        listOf(ChatLayoutProfile(), ChatLayoutProfile.Compact, ChatLayoutProfile.Reading).forEach {
            assertEquals(it, ChatLayoutProfile.restore(it.values()))
        }
        assertNull(ChatLayoutProfile.restore(listOf(2f, 16f)))
        assertNull(ChatLayoutProfile.restore(List(6) { 1f }))
    }
}
