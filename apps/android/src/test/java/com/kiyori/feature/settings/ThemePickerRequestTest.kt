package com.kiyori.feature.settings

import com.ai.assistance.operit.data.model.ActivePrompt
import com.kiyori.feature.settings.screens.theme.ThemePickPhase
import com.kiyori.feature.settings.screens.theme.ThemePickSource
import com.kiyori.feature.settings.screens.theme.ThemePickTarget
import com.kiyori.feature.settings.screens.theme.ThemePickerRequests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePickerRequestTest {
    private val card = ActivePrompt.CharacterCard("same-id")
    private val group = ActivePrompt.CharacterGroup("same-id")

    @Test
    fun restoreSelectionAndCropDeliverOnlyToTheOriginalTargetOnce() {
        val cases = listOf(
            Triple(ThemePickTarget.AI_BUBBLE, true, "bubble_ai"),
            Triple(ThemePickTarget.AI_BUBBLE, false, "bubble_ai"), // .9.png skips crop
            Triple(ThemePickTarget.GLOBAL_AVATAR, true, "global_user_avatar"),
            Triple(ThemePickTarget.AI_FONT, false, "bubble_ai_font"),
            Triple(ThemePickTarget.USER_BUBBLE, true, "bubble_user"),
            Triple(ThemePickTarget.AI_AVATAR, true, "ai_avatar"),
            Triple(ThemePickTarget.USER_AVATAR, true, "user_avatar"),
            Triple(ThemePickTarget.USER_FONT, false, "bubble_user_font"),
        )
        for ((target, crop, prefix) in cases) {
            var requests = ThemePickerRequests()
            val id = requests.registrationId
            assertTrue(requests.begin(id, group, target))
            requests = ThemePickerRequests.restore(requests.save())
            assertEquals(id, requests.registrationId)
            var pick = checkNotNull(requests.claim(id, group, target.source, ThemePickPhase.PICK))
            assertNull(requests.claim(id, group, target.source, ThemePickPhase.PICK))
            if (crop) {
                assertTrue(requests.crop(pick))
                assertFalse(requests.crop(pick))
                assertFalse(requests.finish(pick, group))
                requests = ThemePickerRequests.restore(requests.save())
                assertNull(requests.claim(id, group, target.source, ThemePickPhase.PICK))
                pick = checkNotNull(requests.claim(id, group, target.source, ThemePickPhase.CROP))
                assertFalse(requests.crop(pick))
            }
            assertEquals(target, pick.target)
            assertEquals(prefix, pick.target.filePrefix)
            assertEquals(group, pick.owner)
            assertTrue(requests.finish(pick, group))
            assertFalse(requests.finish(pick, group))
            assertNull(requests.claim(id, group, target.source, pick.phase))
            assertTrue(requests.save().isEmpty())
        }
    }

    @Test
    fun cancellationAndLateResultsCannotClaimTheNextSelection() {
        val requests = ThemePickerRequests()
        val old = requests.registrationId
        assertTrue(requests.begin(old, card, ThemePickTarget.AI_BUBBLE))
        assertFalse(requests.begin(old, card, ThemePickTarget.USER_BUBBLE))
        val selected = checkNotNull(requests.claim(old, card, ThemePickSource.BUBBLE, ThemePickPhase.PICK))
        assertTrue(requests.crop(selected))
        val cancelled = checkNotNull(requests.claim(old, card, ThemePickSource.BUBBLE, ThemePickPhase.CROP))
        requests.cancel(old)
        val new = requests.registrationId
        assertNotEquals(old, new)
        assertTrue(requests.begin(new, card, ThemePickTarget.USER_BUBBLE))
        requests.cancel(old)
        assertNull(requests.claim(old, card, ThemePickSource.BUBBLE, ThemePickPhase.PICK))
        assertNull(requests.claim(new, card, ThemePickSource.AVATAR, ThemePickPhase.PICK))
        assertNull(requests.claim(new, card, ThemePickSource.BUBBLE, ThemePickPhase.CROP))
        val current = checkNotNull(requests.claim(new, card, ThemePickSource.BUBBLE, ThemePickPhase.PICK))
        assertFalse(requests.finish(cancelled, card))
        assertEquals(ThemePickTarget.USER_BUBBLE, current.target)
        requests.cancel(new)
        assertFalse(requests.finish(current, card))
    }

    @Test
    fun ownerChangeOnReturnOrDuringCopyInvalidatesEvenGlobalAvatar() {
        val requests = ThemePickerRequests()
        val old = requests.registrationId
        assertTrue(requests.begin(old, card, ThemePickTarget.AI_FONT))
        assertNull(requests.claim(old, group, ThemePickSource.FONT, ThemePickPhase.PICK))
        assertNull(requests.claim(old, card, ThemePickSource.FONT, ThemePickPhase.PICK))
        val id = requests.registrationId
        assertTrue(requests.begin(id, card, ThemePickTarget.GLOBAL_AVATAR))
        val selected = checkNotNull(requests.claim(id, card, ThemePickSource.AVATAR, ThemePickPhase.PICK))
        assertTrue(requests.crop(selected))
        val copying = checkNotNull(requests.claim(id, card, ThemePickSource.AVATAR, ThemePickPhase.CROP))
        assertFalse(requests.begin(id, card, ThemePickTarget.USER_AVATAR))
        val restored = ThemePickerRequests.restore(requests.save())
        assertTrue(restored.interrupted)
        assertNull(restored.claim(id, card, ThemePickSource.AVATAR, ThemePickPhase.CROP))
        assertFalse(requests.finish(copying, group))
        assertFalse(requests.finish(copying, card))
    }

    @Test
    fun missingOrInvalidIdentityCannotFallBackToUser() {
        val requests = ThemePickerRequests()
        val id = requests.registrationId
        assertNull(requests.claim(id, card, ThemePickSource.FONT, ThemePickPhase.PICK))
        assertFalse(requests.begin(id, ActivePrompt.CharacterCard(""), ThemePickTarget.USER_FONT))
        assertTrue(requests.begin(id, card, ThemePickTarget.AI_FONT))
        val saved = requests.save()
        assertEquals(listOf("1", id, "card", "same-id", "AI_FONT", "PICK"), saved)
        assertTrue(ThemePickerRequests.restore(saved.dropLast(1)).interrupted)
        assertTrue(ThemePickerRequests.restore(listOf("1", id, "card", null, "AI_FONT", "PICK")).interrupted)
        val invalidFields = listOf(
            0 to "2", 1 to "bad", 2 to "unknown", 3 to "", 3 to "x".repeat(257),
            4 to "missing", 5 to "CROP", 5 to "unknown",
        )
        for ((index, value) in invalidFields) {
            val restored = ThemePickerRequests.restore(saved.toMutableList().apply { set(index, value) })
            assertTrue(restored.interrupted)
            assertNull(restored.claim(id, card, ThemePickSource.FONT, ThemePickPhase.PICK))
        }
        val picked = checkNotNull(requests.claim(id, card, ThemePickSource.FONT, ThemePickPhase.PICK))
        assertFalse(requests.crop(picked))
    }
}
