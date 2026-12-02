package com.kiyori.data.model

import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryCognitivePolicyTest {

    @Test
    fun snapshotPropertyMapRoundTripPreservesAllFields() {
        val original = MemoryCognitivePolicy.Snapshot(
            pinned = true,
            validFromMs = 1_700_000_000_000L,
            validUntilMs = 1_800_000_000_000L,
            recallCount = 12,
            supersedesUuid = "old-uuid",
            supersededByUuid = "new-uuid",
            conflictNote = "resolved",
        )
        val decoded = MemoryCognitivePolicy.fromPropertyMap(original.toPropertyMap())
        assertEquals(original, decoded)
    }

    @Test
    fun temporalStatusReflectsBiTemporalBoundsAndSupersession() {
        val now = 1_750_000_000_000L
        val active = MemoryCognitivePolicy.Snapshot(validFromMs = now - 10_000L, validUntilMs = now + 10_000L)
        assertEquals(MemoryCognitivePolicy.TEMPORAL_ACTIVE, active.temporalStatus(now))
        assertTrue(active.isValidAt(now))

        val expired = MemoryCognitivePolicy.Snapshot(validUntilMs = now - 1_000L)
        assertEquals(MemoryCognitivePolicy.TEMPORAL_EXPIRED, expired.temporalStatus(now))
        assertFalse(expired.isValidAt(now))

        val upcoming = MemoryCognitivePolicy.Snapshot(validFromMs = now + 1_000L)
        assertEquals(MemoryCognitivePolicy.TEMPORAL_UPCOMING, upcoming.temporalStatus(now))
        assertFalse(upcoming.isValidAt(now))

        val superseded = MemoryCognitivePolicy.Snapshot(supersededByUuid = "replacement-uuid")
        assertEquals(MemoryCognitivePolicy.TEMPORAL_SUPERSEDED, superseded.temporalStatus(now))
        assertFalse(superseded.isValidAt(now))
    }

    @Test
    fun activationDecaysWithAgeReinforcesWithRecallsAndProtectsPinnedAnchors() {
        val now = 1_750_000_000_000L
        val dayMs = 86_400_000L

        val freshMemory = Memory(
            title = "Fresh",
            content = "Recent decision",
            importance = 0.6f,
            credibility = 0.8f,
            createdAt = Date(now),
            updatedAt = Date(now),
            lastAccessedAt = Date(now),
        )
        val oldMemory = freshMemory.copy(
            createdAt = Date(now - 90 * dayMs),
            updatedAt = Date(now - 90 * dayMs),
            lastAccessedAt = Date(now - 90 * dayMs),
        )

        val freshAct = MemoryCognitivePolicy.computeActivation(freshMemory, nowMs = now, snapshot = MemoryCognitivePolicy.Snapshot())
        val oldAct = MemoryCognitivePolicy.computeActivation(oldMemory, nowMs = now, snapshot = MemoryCognitivePolicy.Snapshot())
        assertTrue("Fresh memory ($freshAct) should have higher activation than 90d old memory ($oldAct)", freshAct > oldAct)

        val recalledOldAct = MemoryCognitivePolicy.computeActivation(
            oldMemory,
            nowMs = now,
            snapshot = MemoryCognitivePolicy.Snapshot(recallCount = 15),
        )
        assertTrue("Frequently recalled memory ($recalledOldAct) should outrank unrecalled ($oldAct)", recalledOldAct > oldAct)

        val pinnedOldAct = MemoryCognitivePolicy.computeActivation(
            oldMemory,
            nowMs = now,
            snapshot = MemoryCognitivePolicy.Snapshot(pinned = true),
        )
        assertTrue("Pinned anchor should keep activation floor >= 0.85, was $pinnedOldAct", pinnedOldAct >= 0.85)

        val expiredAct = MemoryCognitivePolicy.computeActivation(
            freshMemory,
            nowMs = now,
            snapshot = MemoryCognitivePolicy.Snapshot(validUntilMs = now - 1000L),
        )
        assertTrue("Expired fact ($expiredAct) should be strongly penalized below active ($freshAct)", expiredAct < freshAct * 0.5)
    }

    @Test
    fun parseTemporalBoundHandlesDateDateTimeAndInvalidStrings() {
        val startDay = MemoryCognitivePolicy.parseTemporalBound("2026-12-01", isEnd = false)
        val endDay = MemoryCognitivePolicy.parseTemporalBound("2026-12-01", isEnd = true)
        assertNotNull(startDay)
        assertNotNull(endDay)
        assertTrue(endDay!! > startDay!!)

        val exactMinute = MemoryCognitivePolicy.parseTemporalBound("2026-12-01 14:30", isEnd = false)
        assertNotNull(exactMinute)
        assertNull(MemoryCognitivePolicy.parseTemporalBound("not-a-date", isEnd = false))
        assertNull(MemoryCognitivePolicy.parseTemporalBound("", isEnd = false))
    }
}
