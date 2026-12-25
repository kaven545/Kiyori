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
    fun `explicit prefixEpoch enables strict O(1) prefix verification on streaming tail updates`() {
        val cache = ChatRowsCache()
        val activeStream = stream<String> {}
        val prefix = List(200) { idx ->
            ChatMessage(
                sender = if (idx % 2 == 0) "user" else "ai",
                content = "history-$idx",
                timestamp = 1_000L + idx,
            )
        }
        val initialTail = ChatMessage(
            sender = "ai",
            content = "chunk-0",
            timestamp = 9_999L,
            contentStream = activeStream,
        )
        val initial = cache.resolve(
            chatHistory = prefix + initialTail,
            shouldHideLastAiMessage = false,
            prefixEpoch = 42L,
        )
        assertFalse(initial.isTailPatch)
        assertFalse(initial.usedConstantTimePrefixCheck)
        assertEquals(201, initial.rows.size)

        // Streaming tail update with same prefixEpoch performs at most 3 boundary checks (O(1)).
        val updated = cache.resolve(
            chatHistory = prefix + initialTail.copy(content = "chunk-1", contentStream = activeStream),
            shouldHideLastAiMessage = false,
            prefixEpoch = 42L,
        )
        assertTrue(updated.isTailPatch)
        assertTrue(updated.usedConstantTimePrefixCheck)
        assertEquals(3, updated.prefixChecksPerformed)
        assertEquals(200, updated.unchangedPrefixCount)
        assertSame(initial.rows[0], updated.rows[0])
        assertSame(initial.rows[100], updated.rows[100])
        assertSame(initial.rows[199], updated.rows[199])
        assertEquals("chunk-1", updated.rows[200].message.content)

        // Identical follow-up with same prefixEpoch reuses exact rows list in O(1).
        val unchanged = cache.resolve(
            chatHistory = prefix + initialTail.copy(content = "chunk-1", contentStream = activeStream),
            shouldHideLastAiMessage = false,
            prefixEpoch = 42L,
        )
        assertFalse(unchanged.isTailPatch)
        assertTrue(unchanged.usedConstantTimePrefixCheck)
        assertEquals(3, unchanged.prefixChecksPerformed)
        assertSame(updated.rows, unchanged.rows)
        assertEquals(201, unchanged.unchangedPrefixCount)
    }

    @Test
    fun `tracker handles tail streaming, mid-history edit, favorite toggle, variant switch, duplicate timestamps, append, and delete`() {
        val cache = ChatRowsCache()
        val tracker = ChatHistoryPrefixTracker()
        val activeStream = stream<String> {}
        val dupTs = 5_000L

        val base = tracker.replaceAll(
            listOf(
                ChatMessage(sender = "user", content = "u0", timestamp = dupTs),
                ChatMessage(sender = "ai", content = "a1", timestamp = dupTs, variantCount = 2, selectedVariantIndex = 0),
                ChatMessage(sender = "user", content = "u2", timestamp = 6_000L),
                ChatMessage(sender = "ai", content = "stream-0", timestamp = dupTs, contentStream = activeStream),
            ),
        )
        val initial = cache.resolve(base, shouldHideLastAiMessage = false)
        assertEquals(MessageRenderKey(dupTs, 2), initial.rows[3].stableKey)

        // 1. Tail streaming update via tracker -> O(1) prefix check, keeps prefixEpoch, keeps duplicate occurrence key.
        val epochBeforeStream = tracker.prefixEpoch
        val stream1 = tracker.updateTail(
            base.last().copy(content = "stream-1", contentStream = activeStream),
        )
        assertEquals(epochBeforeStream, tracker.prefixEpoch)
        val afterStream1 = cache.resolve(stream1, shouldHideLastAiMessage = false)
        assertTrue(afterStream1.isTailPatch)
        assertTrue(afterStream1.usedConstantTimePrefixCheck)
        assertTrue(afterStream1.prefixChecksPerformed <= 3)
        assertEquals(MessageRenderKey(dupTs, 2), afterStream1.rows[3].stableKey)
        assertSame(initial.rows[0], afterStream1.rows[0])
        assertSame(initial.rows[1], afterStream1.rows[1])
        assertSame(initial.rows[2], afterStream1.rows[2])
        // Earlier snapshot remains completely immutable.
        assertEquals("stream-0", base[3].content)
        assertEquals("stream-1", stream1[3].content)

        // 2. Favorite toggle on the tail message -> O(1) tail patch, detects immutable field change.
        val favTail = tracker.updateAt(3, stream1[3].copy(isFavorite = true, contentStream = null))
        assertEquals(epochBeforeStream, tracker.prefixEpoch)
        val afterFavTail = cache.resolve(favTail, shouldHideLastAiMessage = false)
        assertTrue(afterFavTail.isTailPatch)
        assertTrue(afterFavTail.usedConstantTimePrefixCheck)
        assertTrue(afterFavTail.rows[3].message.isFavorite)
        assertFalse(afterFavTail.rows[3].isStreamingTail)

        // 3. Favorite toggle on a historical message (index 1) -> bumps prefixEpoch, rebuilds suffix safely.
        val favHistory = tracker.updateAt(1, favTail[1].copy(isFavorite = true))
        assertTrue(tracker.prefixEpoch > epochBeforeStream)
        val afterFavHistory = cache.resolve(favHistory, shouldHideLastAiMessage = false)
        assertFalse(afterFavHistory.isTailPatch)
        assertFalse(afterFavHistory.usedConstantTimePrefixCheck)
        assertEquals(1, afterFavHistory.unchangedPrefixCount)
        assertSame(afterFavTail.rows[0], afterFavHistory.rows[0])
        assertTrue(afterFavHistory.rows[1].message.isFavorite)

        // 4. Variant switch on historical message (index 1) -> bumps prefixEpoch and updates row 1.
        val variantSwitched = tracker.updateAt(1, favHistory[1].copy(selectedVariantIndex = 1, content = "a1-v2"))
        val afterVariant = cache.resolve(variantSwitched, shouldHideLastAiMessage = false)
        assertFalse(afterVariant.isTailPatch)
        assertEquals(1, afterVariant.unchangedPrefixCount)
        assertEquals(1, afterVariant.rows[1].message.selectedVariantIndex)
        assertEquals("a1-v2", afterVariant.rows[1].message.content)

        // 5. Token stat metadata update on tail message (cachedInputTokens / providerOutputTokens) is detected.
        val statsUpdated = tracker.updateTail(
            variantSwitched.last().copy(cachedInputTokens = 128, providerOutputTokens = 512L),
        )
        val afterStats = cache.resolve(statsUpdated, shouldHideLastAiMessage = false)
        assertTrue(afterStats.isTailPatch)
        assertTrue(afterStats.usedConstantTimePrefixCheck)
        assertEquals(128, afterStats.rows[3].message.cachedInputTokens)
        assertEquals(512L, afterStats.rows[3].message.providerOutputTokens)

        // 6. Append new message -> bumps prefixEpoch, updates previous tail flags.
        val appended = tracker.append(ChatMessage(sender = "user", content = "u4", timestamp = 7_000L))
        val afterAppend = cache.resolve(appended, shouldHideLastAiMessage = false)
        assertFalse(afterAppend.isTailPatch)
        assertEquals(5, afterAppend.rows.size)
        assertFalse(afterAppend.rows[3].isLastAiMessage)
        assertEquals("u4", afterAppend.rows[4].message.content)

        // 7. Delete historical message (index 0) -> bumps prefixEpoch, shifts duplicate timestamp occurrences.
        val deleted = tracker.removeAt(0)
        val afterDelete = cache.resolve(deleted, shouldHideLastAiMessage = false)
        assertFalse(afterDelete.isTailPatch)
        assertEquals(4, afterDelete.rows.size)
        assertEquals(MessageRenderKey(dupTs, 0), afterDelete.rows[0].stableKey)
        assertEquals(MessageRenderKey(dupTs, 1), afterDelete.rows[2].stableKey)
    }

    @Test
    fun `defensive boundary check catches buggy caller reusing stale prefixEpoch after prefix mutation`() {
        val cache = ChatRowsCache()
        val m0 = ChatMessage(sender = "user", content = "first", timestamp = 1L)
        val m1 = ChatMessage(sender = "ai", content = "middle", timestamp = 2L)
        val m2 = ChatMessage(sender = "user", content = "pre-tail", timestamp = 3L)
        val m3 = ChatMessage(sender = "ai", content = "tail", timestamp = 4L)

        cache.resolve(listOf(m0, m1, m2, m3), shouldHideLastAiMessage = false, prefixEpoch = 7L)

        // Buggy caller edits middle prefix row without bumping prefixEpoch = 7L.
        val corrupted = cache.resolve(
            chatHistory = listOf(m0, m1.copy(content = "middle-edited"), m2, m3.copy(content = "tail-2")),
            shouldHideLastAiMessage = false,
            prefixEpoch = 7L,
        )
        assertFalse(corrupted.isTailPatch)
        assertFalse(corrupted.usedConstantTimePrefixCheck)
        assertEquals("middle-edited", corrupted.rows[1].message.content)
        assertEquals("tail-2", corrupted.rows[3].message.content)

        // Subsequent call with the same violated epoch 7L must NOT trust it (must run full scan).
        val next = cache.resolve(
            chatHistory = listOf(m0, m1.copy(content = "middle-edited"), m2, m3.copy(content = "tail-3")),
            shouldHideLastAiMessage = false,
            prefixEpoch = 7L,
        )
        assertTrue(next.isTailPatch)
        assertFalse(next.usedConstantTimePrefixCheck)
        assertEquals(3, next.prefixChecksPerformed)
        assertEquals("tail-3", next.rows[3].message.content)
    }

    @Test
    fun `omitting prefixEpoch after tracked call safely invalidates cached epoch`() {
        val cache = ChatRowsCache()
        val base = List(10) { idx ->
            ChatMessage(sender = if (idx % 2 == 0) "user" else "ai", content = "m$idx", timestamp = idx.toLong())
        }
        cache.resolve(base, shouldHideLastAiMessage = false, prefixEpoch = 1L)

        // Untracked call modifies index 3 (non-boundary) with prefixEpoch = null.
        val edited = base.toMutableList().apply {
            this[3] = this[3].copy(content = "m3-edited")
        }
        val afterUntracked = cache.resolve(edited, shouldHideLastAiMessage = false, prefixEpoch = null)
        assertFalse(afterUntracked.isTailPatch)
        assertEquals("m3-edited", afterUntracked.rows[3].message.content)

        // Re-passing old prefixEpoch = 1L must NOT trust stale epoch 1L; must verify full prefix.
        val editedAgain = edited.toMutableList().apply {
            this[4] = this[4].copy(content = "m4-edited")
        }
        val afterReusedOldEpoch = cache.resolve(editedAgain, shouldHideLastAiMessage = false, prefixEpoch = 1L)
        assertFalse(afterReusedOldEpoch.isTailPatch)
        assertFalse(afterReusedOldEpoch.usedConstantTimePrefixCheck)
        assertEquals("m4-edited", afterReusedOldEpoch.rows[4].message.content)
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
