package com.kiyori.feature.chat.components

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ChatMessageDisplayMode
import com.kiyori.platform.util.stream.stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRowsCacheTest {

    @Test
    fun `empty history resolves to empty non-tail-patch projection`() {
        val cache = ChatRowsCache()
        val projection = cache.resolve(emptyList(), shouldHideLastAiMessage = false)

        assertTrue(projection.rows.isEmpty())
        assertEquals(0, projection.unchangedPrefixCount)
        assertFalse(projection.isTailPatch)
    }

    @Test
    fun `streaming tail updates perform O(1) tail patch reusing all historical row instances`() {
        val cache = ChatRowsCache()
        val activeStream = stream<String> {}
        val history0 = listOf(
            ChatMessage(sender = "user", content = "Hello", timestamp = 1000L),
            ChatMessage(sender = "ai", content = "Hi there", timestamp = 2000L),
            ChatMessage(sender = "user", content = "Explain Compose", timestamp = 3000L),
            ChatMessage(sender = "ai", content = "Compose", timestamp = 4000L, contentStream = activeStream),
        )

        val initial = cache.resolve(history0, shouldHideLastAiMessage = false)
        assertEquals(4, initial.rows.size)
        assertEquals(0, initial.unchangedPrefixCount)
        assertFalse(initial.isTailPatch)
        assertTrue(initial.rows[3].isStreamingTail)
        assertTrue(initial.rows[3].isLastAiMessage)
        assertFalse(initial.rows[1].isStreamingTail)
        assertFalse(initial.rows[1].isLastAiMessage)

        // Simulate 20 streaming chunks replacing only the trailing message.
        var previous = initial
        for (chunk in 1..20) {
            val nextHistory = history0.dropLast(1) + history0.last().copy(
                content = "Compose chunk $chunk",
                contentStream = activeStream,
            )
            val patched = cache.resolve(nextHistory, shouldHideLastAiMessage = false)

            assertTrue("Expected tail patch on chunk $chunk", patched.isTailPatch)
            assertEquals(3, patched.unchangedPrefixCount)
            assertEquals(4, patched.rows.size)
            for (i in 0 until 3) {
                assertSame("Historical row $i must be reused verbatim", initial.rows[i], patched.rows[i])
            }
            assertNotSame(previous.rows[3], patched.rows[3])
            assertEquals("Compose chunk $chunk", patched.rows[3].message.content)
            assertEquals(initial.rows[3].stableKey, patched.rows[3].stableKey)
            assertTrue(patched.rows[3].isStreamingTail)
            previous = patched
        }

        // Identical follow-up resolve returns the exact cached list instance.
        val unchanged = cache.resolve(
            history0.dropLast(1) + history0.last().copy(content = "Compose chunk 20", contentStream = activeStream),
            shouldHideLastAiMessage = false,
        )
        assertSame(previous.rows, unchanged.rows)
        assertEquals(4, unchanged.unchangedPrefixCount)
        assertFalse(unchanged.isTailPatch)
    }

    @Test
    fun `duplicate timestamps retain stable per-occurrence keys across tail patches`() {
        val cache = ChatRowsCache()
        val activeStream = stream<String> {}
        val ts = 5000L
        val first = ChatMessage(sender = "user", content = "one", timestamp = ts)
        val second = ChatMessage(sender = "ai", content = "two", timestamp = ts)
        val third = ChatMessage(sender = "ai", content = "three", timestamp = ts, contentStream = activeStream)

        val initial = cache.resolve(listOf(first, second, third), shouldHideLastAiMessage = false)
        assertEquals(MessageRenderKey(ts, 0), initial.rows[0].stableKey)
        assertEquals(MessageRenderKey(ts, 1), initial.rows[1].stableKey)
        assertEquals(MessageRenderKey(ts, 2), initial.rows[2].stableKey)

        val updated = cache.resolve(
            listOf(first, second, third.copy(content = "three+", contentStream = activeStream)),
            shouldHideLastAiMessage = false,
        )
        assertTrue(updated.isTailPatch)
        assertEquals(2, updated.unchangedPrefixCount)
        assertSame(initial.rows[0], updated.rows[0])
        assertSame(initial.rows[1], updated.rows[1])
        assertEquals(MessageRenderKey(ts, 2), updated.rows[2].stableKey)
        assertEquals(2, updated.rows[2].timestampOccurrence)
    }

    @Test
    fun `toggling shouldHideLastAiMessage patches only the tail row`() {
        val cache = ChatRowsCache()
        val u1 = ChatMessage(sender = "user", content = "q", timestamp = 10L)
        val a1 = ChatMessage(sender = "ai", content = "", timestamp = 20L)

        val hidden = cache.resolve(listOf(u1, a1), shouldHideLastAiMessage = true)
        assertTrue(hidden.rows[1].isHidden)
        assertFalse(hidden.rows[0].isHidden)

        val visible = cache.resolve(listOf(u1, a1), shouldHideLastAiMessage = false)
        assertTrue(visible.isTailPatch)
        assertEquals(1, visible.unchangedPrefixCount)
        assertSame(hidden.rows[0], visible.rows[0])
        assertFalse(visible.rows[1].isHidden)
    }

    @Test
    fun `appending a new message updates previous tail flags while reusing earlier prefix`() {
        val cache = ChatRowsCache()
        val activeStream = stream<String> {}
        val m0 = ChatMessage(sender = "user", content = "u0", timestamp = 1L)
        val m1 = ChatMessage(sender = "ai", content = "a1", timestamp = 2L, contentStream = activeStream)
        val m2 = ChatMessage(sender = "user", content = "u2", timestamp = 3L)

        val before = cache.resolve(listOf(m0, m1), shouldHideLastAiMessage = false)
        assertTrue(before.rows[1].isLastAiMessage)
        assertTrue(before.rows[1].isStreamingTail)

        val after = cache.resolve(listOf(m0, m1, m2), shouldHideLastAiMessage = false)
        assertFalse(after.isTailPatch)
        assertEquals(1, after.unchangedPrefixCount)
        assertSame(before.rows[0], after.rows[0])
        assertFalse(after.rows[1].isLastAiMessage)
        assertFalse(after.rows[1].isStreamingTail)
        assertEquals(2, after.rows[2].index)
        assertEquals("u2", after.rows[2].message.content)
    }

    @Test
    fun `editing inserting or deleting historical messages rebuilds affected suffix accurately`() {
        val cache = ChatRowsCache()
        val m0 = ChatMessage(sender = "user", content = "0", timestamp = 100L)
        val m1 = ChatMessage(sender = "ai", content = "1", timestamp = 200L)
        val m2 = ChatMessage(sender = "user", content = "2", timestamp = 300L, displayMode = ChatMessageDisplayMode.HIDDEN_PLACEHOLDER)
        val m3 = ChatMessage(sender = "ai", content = "3", timestamp = 400L)

        val base = cache.resolve(listOf(m0, m1, m2, m3), shouldHideLastAiMessage = false)
        assertTrue(base.rows[2].isHiddenUserPlaceholder)

        // Edit index 1 -> index 0 reused, indices 1..3 rebuilt.
        val edited = cache.resolve(
            listOf(m0, m1.copy(content = "1-edited"), m2, m3),
            shouldHideLastAiMessage = false,
        )
        assertFalse(edited.isTailPatch)
        assertEquals(1, edited.unchangedPrefixCount)
        assertSame(base.rows[0], edited.rows[0])
        assertEquals("1-edited", edited.rows[1].message.content)

        // Insert at index 0 -> full rebuild.
        val inserted = cache.resolve(
            listOf(ChatMessage(sender = "user", content = "prepended", timestamp = 50L), m0, m1, m2, m3),
            shouldHideLastAiMessage = false,
        )
        assertFalse(inserted.isTailPatch)
        assertEquals(0, inserted.unchangedPrefixCount)
        assertEquals(5, inserted.rows.size)
        assertEquals(0, inserted.rows[0].index)
        assertEquals(4, inserted.rows[4].index)

        // Delete tail rows -> new last AI row must become isLastAiMessage = true.
        val shrunk = cache.resolve(listOf(m0, m1), shouldHideLastAiMessage = false)
        assertFalse(shrunk.isTailPatch)
        assertEquals(2, shrunk.rows.size)
        assertTrue(shrunk.rows[1].isLastAiMessage)
    }

    @Test
    fun `in-place mutation of mutable ChatMessage content is detected cleanly`() {
        val cache = ChatRowsCache()
        val m0 = ChatMessage(sender = "user", content = "hello", timestamp = 1L)
        val m1 = ChatMessage(sender = "ai", content = "draft", timestamp = 2L)
        val list = listOf(m0, m1)

        val first = cache.resolve(list, shouldHideLastAiMessage = false)
        m1.content = "draft updated"
        val second = cache.resolve(list, shouldHideLastAiMessage = false)

        assertTrue(second.isTailPatch)
        assertEquals(1, second.unchangedPrefixCount)
        assertSame(first.rows[0], second.rows[0])
        assertEquals("draft updated", second.rows[1].message.content)
    }

    @Test
    fun `bottom tolerance check matches 24dp sticky bottom boundary`() {
        val tolerancePx = 72 // 24dp at 3x density
        assertTrue(ChatAutoFollowPolicy.isWithinBottomTolerance(scrollValue = 1000, maxValue = 1000, tolerancePx = tolerancePx))
        assertTrue(ChatAutoFollowPolicy.isWithinBottomTolerance(scrollValue = 928, maxValue = 1000, tolerancePx = tolerancePx))
        assertFalse(ChatAutoFollowPolicy.isWithinBottomTolerance(scrollValue = 927, maxValue = 1000, tolerancePx = tolerancePx))
        // Negative tolerance clamps to 0.
        assertTrue(ChatAutoFollowPolicy.isWithinBottomTolerance(scrollValue = 500, maxValue = 500, tolerancePx = -10))
        assertFalse(ChatAutoFollowPolicy.isWithinBottomTolerance(scrollValue = 499, maxValue = 500, tolerancePx = -10))
    }

    @Test
    fun `user scroll up pauses follow and scroll down within tolerance resumes follow`() {
        // User scrolls upward -> immediately pauses auto-follow.
        assertEquals(
            UserScrollFollowDecision.PAUSE_AUTO_FOLLOW,
            ChatAutoFollowPolicy.resolveUserScrollFollowDecision(
                previousScrollValue = 1000,
                currentScrollValue = 980,
                isAtBottom = true,
                hasNewerDisplayHistory = false,
                isAutoFollowEnabled = true,
                isUserScrollInProgress = true,
            ),
        )

        // User scrolls downward into bottom tolerance -> resumes auto-follow.
        assertEquals(
            UserScrollFollowDecision.RESUME_AUTO_FOLLOW,
            ChatAutoFollowPolicy.resolveUserScrollFollowDecision(
                previousScrollValue = 800,
                currentScrollValue = 950,
                isAtBottom = true,
                hasNewerDisplayHistory = false,
                isAutoFollowEnabled = false,
                isUserScrollInProgress = true,
            ),
        )

        // User scrolls downward into bottom tolerance while viewing older window -> must NOT resume.
        assertEquals(
            UserScrollFollowDecision.NO_CHANGE,
            ChatAutoFollowPolicy.resolveUserScrollFollowDecision(
                previousScrollValue = 800,
                currentScrollValue = 950,
                isAtBottom = true,
                hasNewerDisplayHistory = true,
                isAutoFollowEnabled = false,
                isUserScrollInProgress = true,
            ),
        )

        // Non-user (programmatic) scroll movement -> must NEVER alter follow state.
        assertEquals(
            UserScrollFollowDecision.NO_CHANGE,
            ChatAutoFollowPolicy.resolveUserScrollFollowDecision(
                previousScrollValue = 1000,
                currentScrollValue = 900,
                isAtBottom = false,
                hasNewerDisplayHistory = false,
                isAutoFollowEnabled = true,
                isUserScrollInProgress = false,
            ),
        )
    }

    @Test
    fun `auto follow never hijacks user drag fling or history browsing`() {
        assertTrue(
            ChatAutoFollowPolicy.shouldExecuteAutoFollow(
                isAutoFollowEnabled = true,
                hasNewerDisplayHistory = false,
                isLoadingDisplayWindow = false,
                isUserDragging = false,
                isUserFlingActive = false,
                scrollValue = 500,
                maxValue = 600,
            ),
        )
        assertFalse(
            ChatAutoFollowPolicy.shouldExecuteAutoFollow(
                isAutoFollowEnabled = true,
                hasNewerDisplayHistory = false,
                isLoadingDisplayWindow = false,
                isUserDragging = true,
                isUserFlingActive = false,
                scrollValue = 500,
                maxValue = 600,
            ),
        )
        assertFalse(
            ChatAutoFollowPolicy.shouldExecuteAutoFollow(
                isAutoFollowEnabled = true,
                hasNewerDisplayHistory = false,
                isLoadingDisplayWindow = false,
                isUserDragging = false,
                isUserFlingActive = true,
                scrollValue = 500,
                maxValue = 600,
            ),
        )
        assertFalse(
            ChatAutoFollowPolicy.shouldExecuteAutoFollow(
                isAutoFollowEnabled = false,
                hasNewerDisplayHistory = false,
                isLoadingDisplayWindow = false,
                isUserDragging = false,
                isUserFlingActive = false,
                scrollValue = 500,
                maxValue = 600,
            ),
        )
        assertFalse(
            ChatAutoFollowPolicy.shouldExecuteAutoFollow(
                isAutoFollowEnabled = true,
                hasNewerDisplayHistory = false,
                isLoadingDisplayWindow = false,
                isUserDragging = false,
                isUserFlingActive = false,
                scrollValue = 600,
                maxValue = 600,
            ),
        )
    }

    @Test
    fun `follow scroll mode snaps small streaming deltas and smooths larger jumps`() {
        assertEquals(
            ChatFollowScrollMode.NONE,
            ChatAutoFollowPolicy.resolveFollowScrollMode(distancePx = 0, isStreamingActive = true),
        )
        assertEquals(
            ChatFollowScrollMode.SNAP,
            ChatAutoFollowPolicy.resolveFollowScrollMode(
                distancePx = 48,
                isStreamingActive = true,
                snapThresholdPx = 180,
            ),
        )
        assertEquals(
            ChatFollowScrollMode.SMOOTH,
            ChatAutoFollowPolicy.resolveFollowScrollMode(
                distancePx = 320,
                isStreamingActive = true,
                snapThresholdPx = 180,
            ),
        )
        assertEquals(
            ChatFollowScrollMode.SMOOTH,
            ChatAutoFollowPolicy.resolveFollowScrollMode(
                distancePx = 48,
                isStreamingActive = false,
                snapThresholdPx = 180,
            ),
        )
    }
}
