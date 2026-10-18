package com.kiyori.runtime.player

import org.junit.Assert.*
import org.junit.Test

class PlayerSeekPreviewPolicyTest {
    @Test fun previewBucketsStayWithinFiftyMilliseconds() {
        for (i in 0..10_000) {
            val target = i * .013
            assertTrue(kotlin.math.abs(playerSeekPreviewPosition(target) - target) <= .050001)
        }
    }
    @Test fun partialAndDisjointCachesUseOnlyTheContainingRange() {
        val ranges = listOf(0.0 to 10.0, 40.0 to 60.0, null to 70.0, Double.NaN to 80.0)
        assertEquals(40.0 to 60.0, playerSeekPreviewRange(50.0, ranges))
        assertNull(playerSeekPreviewRange(30.0, ranges))
        assertNull(playerSeekPreviewRange(60.0, ranges))
        assertEquals(0.0 to 10.0, playerSeekPreviewRange(0.0, ranges))
    }
}
