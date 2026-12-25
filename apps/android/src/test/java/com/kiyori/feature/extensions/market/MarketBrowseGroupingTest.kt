package com.kiyori.feature.extensions.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketBrowseGroupingTest {

    @Test
    fun `groupMarketItemsByUpdatedDate preserves order and groups matching dates deterministically`() {
        val items = listOf(
            "a" to "2026-12-20T08:00:00Z",
            "b" to "2026-12-20T14:30:00Z",
            "c" to "2026-12-19T10:00:00Z",
            "d" to "",
        )
        val grouped = groupMarketItemsByUpdatedDate(items) { it.second }
        assertTrue(grouped.isNotEmpty())
        assertEquals(4, grouped.sumOf { it.second.size })
        assertEquals("更早", grouped.last().first)
        assertEquals(listOf("d" to ""), grouped.last().second)

        assertTrue(groupMarketItemsByUpdatedDate(emptyList<Pair<String, String>>()) { it.second }.isEmpty())
    }
}
