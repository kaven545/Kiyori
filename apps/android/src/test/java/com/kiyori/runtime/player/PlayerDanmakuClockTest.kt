package com.kiyori.runtime.player

import org.junit.Assert.*
import org.junit.Test

class PlayerDanmakuClockTest {
    @Test fun delayedSamplesAndBufferTransitionsNeverRewindNormalAnimation() {
        val clock = PlayerDanmakuClock()
        var previous = clock.frame(10.0, 0, true, 1.0)
        for (i in 1..240) {
            val time = i / 60.0
            val sample = 10.0 + ((i / 15) * .25 - if (i > 100) .4 else 0.0).coerceAtLeast(0.0)
            val current = clock.frame(sample, (time * 1e9).toLong(), i !in 100..110, 1.0)
            assertTrue("frame=$i previous=$previous current=$current", current >= previous)
            previous = current
        }
        assertEquals(5.0, clock.frame(5.0, 5_000_000_000, false, 1.0, seeking = true), 0.0)
    }

    @Test fun snapshotsDoNotStepBackwardAndFramesKeepMovingBetweenSlowSamples() {
        val clock = PlayerDanmakuClock()
        var previous = clock.frame(10.0, 0, true, 1.0)
        for (frame in 1..180) {
            val sample = 10.0 + (frame / 30) * 0.5 // 500ms 快照
            val current = clock.frame(sample, frame * 1_000_000_000L / 60, true, 1.0)
            assertTrue("frame=$frame delta=${current - previous}", current > previous)
            assertTrue(current - previous < 0.03)
            previous = current
        }
    }

    @Test fun pauseSeekAndLoadImmediatelyResynchronize() {
        val clock = PlayerDanmakuClock()
        clock.frame(10.0, 0, true, 1.0)
        assertEquals(10.5, clock.frame(10.5, 500_000_000, false, 1.0), 0.0)
        assertEquals(60.0, clock.frame(60.0, 600_000_000, false, 1.0), 0.0)
        assertEquals(60.0, clock.frame(60.0, 700_000_000, true, 2.0), 0.0)
    }

    @Test fun staleSnapshotsFreezeUntilPlaybackUpdates() {
        val clock = PlayerDanmakuClock()
        clock.frame(10.0, 0, true, 1.0)
        for (frame in 1..90) clock.frame(10.0, frame * 1_000_000_000L / 60, true, 1.0)
        val frozen = clock.frame(10.0, 1_600_000_000, true, 1.0)
        assertEquals(frozen, clock.frame(10.0, 2_000_000_000, true, 1.0), 0.0)
    }
}
