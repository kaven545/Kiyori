package com.kiyori.platform.bilibili

import org.junit.Assert.*
import org.junit.Test

class BiliEpisodeRangeTest {
    @Test fun groupsCoverEveryEpisodeExactlyOnceAtBoundaries() {
        for (count in listOf(0, 1, 49, 50, 51, 100, 101, 200, 1234)) {
            val ranges = biliEpisodeRanges(count)
            assertEquals((0 until count).toList(), ranges.flatMap { (it.start until it.endExclusive).toList() })
            assertTrue(ranges.all { it.endExclusive - it.start in 1..50 })
        }
    }

    @Test fun finalGroupLabelsUseActualEpisodeCount() {
        assertEquals(listOf("1–50", "51–100", "101–123"), biliEpisodeRanges(123).map { it.label })
        assertEquals(listOf("1–50", "51–51"), biliEpisodeRanges(51).map { it.label })
        assertTrue(biliEpisodeRanges(0).isEmpty())
    }

    @Test fun reverseOrderPreservesGroupMembershipAndEpisodeIdentity() {
        val episodes = (1..123).map { BangumiEpisode(it.toLong(), it.toLong(), "$it", "", "") }
        val range = biliEpisodeRanges(episodes.size)[1]
        val reversed = episodes.subList(range.start, range.endExclusive).reversed()
        assertEquals(100L, reversed.first().id)
        assertEquals(51L, reversed.last().id)
        assertEquals((51L..100L).toSet(), reversed.map { it.id }.toSet())
        assertEquals(123, episodes.size)
    }
}
