package com.kiyori.feature.browser

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionBrowserNetworkEntry
import com.kiyori.runtime.browser.browser.BrowserNetworkRequestCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSessionNetworkLogSnapshotTest {

    private fun entry(
        url: String,
        category: BrowserNetworkRequestCategory,
        blocked: Boolean = false,
    ) = WebSessionBrowserNetworkEntry(
        method = "GET",
        url = url,
        isMainFrame = false,
        isStatic = false,
        category = category,
        timestamp = 1_700_000_000_000L,
        blocked = blocked,
    )

    @Test
    fun `computeBrowserNetworkLogSnapshot counts all 11 filters in single pass and filters accurately`() {
        val entries = listOf(
            entry("https://cdn.example.com/app.js", BrowserNetworkRequestCategory.SCRIPT),
            entry("https://ads.example.com/track.js", BrowserNetworkRequestCategory.SCRIPT, blocked = true),
            entry("https://cdn.example.com/hero.png", BrowserNetworkRequestCategory.IMAGE),
            entry("https://media.example.com/video.m3u8", BrowserNetworkRequestCategory.VIDEO),
            entry("https://api.example.com/v1/feed", BrowserNetworkRequestCategory.DATA),
            entry("https://ads.example.com/banner.webp", BrowserNetworkRequestCategory.IMAGE, blocked = true),
        )

        val allSnap = computeBrowserNetworkLogSnapshot(entries, BrowserNetworkLogFilter.ALL, "")
        assertEquals(6, allSnap.filterCounts[BrowserNetworkLogFilter.ALL])
        assertEquals(2, allSnap.filterCounts[BrowserNetworkLogFilter.SCRIPT])
        assertEquals(2, allSnap.filterCounts[BrowserNetworkLogFilter.IMAGE])
        assertEquals(1, allSnap.filterCounts[BrowserNetworkLogFilter.VIDEO])
        assertEquals(1, allSnap.filterCounts[BrowserNetworkLogFilter.DATA])
        assertEquals(0, allSnap.filterCounts[BrowserNetworkLogFilter.AUDIO])
        assertEquals(2, allSnap.filterCounts[BrowserNetworkLogFilter.BLOCKED])
        assertEquals(6, allSnap.filteredEntries.size)

        val blockedSnap = computeBrowserNetworkLogSnapshot(entries, BrowserNetworkLogFilter.BLOCKED, "track")
        assertEquals(1, blockedSnap.filteredEntries.size)
        assertEquals("https://ads.example.com/track.js", blockedSnap.filteredEntries.single().url)
        // 筛选桶计数反映全集条目分布，不受当前选中桶影响
        assertEquals(2, blockedSnap.filterCounts[BrowserNetworkLogFilter.BLOCKED])
        assertEquals(6, blockedSnap.filterCounts[BrowserNetworkLogFilter.ALL])
    }

    @Test
    fun `formatBrowserNetworkLogDateTime handles non-positive and valid timestamps`() {
        assertEquals("", formatBrowserNetworkLogDateTime(0L))
        assertEquals("", formatBrowserNetworkLogDateTime(-1L))
        val formatted = formatBrowserNetworkLogDateTime(1_700_000_000_000L)
        assertTrue("Unexpected format: $formatted", Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""").matches(formatted))
    }
}
