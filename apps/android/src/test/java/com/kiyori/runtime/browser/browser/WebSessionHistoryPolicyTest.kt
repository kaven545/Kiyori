package com.kiyori.runtime.browser.browser

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryActionKind
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryCategory
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryDeleteRange
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryFilter
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryMediaOrigin
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.actionKind
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.entryKey
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.filterWebSessionHistoryEntries
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.removeWebSessionHistoryEntries
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.resolveWebSessionHistoryMediaOrigin
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.shouldDeleteWebSessionHistoryEntry
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.validSourcePageUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSessionHistoryPolicyTest {
    @Test
    fun `history filter keeps category order and searches source page`() {
        val entries =
            listOf(
                entry(
                    url = "https://cdn.example.com/video.mp4",
                    title = "Episode 1",
                    visitedAt = 300L,
                    category = WebSessionHistoryCategory.VIDEO,
                    sourcePageUrl = "https://example.com/watch/1",
                ),
                entry(
                    url = "https://example.com/",
                    title = "Example",
                    visitedAt = 200L,
                    category = WebSessionHistoryCategory.WEB,
                ),
                entry(
                    url = "content://media/video/2",
                    title = "Local episode",
                    visitedAt = 100L,
                    category = WebSessionHistoryCategory.VIDEO,
                    mediaOrigin = WebSessionHistoryMediaOrigin.LOCAL,
                ),
            )

        assertEquals(
            listOf("https://cdn.example.com/video.mp4", "content://media/video/2"),
            filterWebSessionHistoryEntries(
                entries = entries,
                filter = WebSessionHistoryFilter.VIDEO,
                query = "",
            ).map(WebSessionHistoryEntry::url),
        )
        assertEquals(
            listOf("https://cdn.example.com/video.mp4"),
            filterWebSessionHistoryEntries(
                entries = entries,
                filter = WebSessionHistoryFilter.ALL,
                query = "watch/1",
            ).map(WebSessionHistoryEntry::url),
        )
    }

    @Test
    fun `delete predicate scopes category and cutoff independently`() {
        val web = entry("https://example.com", "Web", 900L, WebSessionHistoryCategory.WEB)
        val video =
            entry(
                "https://cdn.example.com/video.mp4",
                "Video",
                1_100L,
                WebSessionHistoryCategory.VIDEO,
            )

        assertFalse(
            shouldDeleteWebSessionHistoryEntry(
                entry = web,
                category = WebSessionHistoryCategory.VIDEO,
                cutoffTimeMillis = 1_000L,
            )
        )
        assertTrue(
            shouldDeleteWebSessionHistoryEntry(
                entry = video,
                category = WebSessionHistoryCategory.VIDEO,
                cutoffTimeMillis = 1_000L,
            )
        )
        assertTrue(
            shouldDeleteWebSessionHistoryEntry(
                entry = web,
                category = null,
                cutoffTimeMillis = null,
            )
        )
    }

    @Test
    fun `delete ranges and media origins preserve requested semantics`() {
        val now = 10L * 24L * 60L * 60L * 1_000L

        assertEquals(
            now - 60L * 60L * 1_000L,
            WebSessionHistoryDeleteRange.PAST_HOUR.cutoffTimeMillis(now),
        )
        assertEquals(
            now - 7L * 24L * 60L * 60L * 1_000L,
            WebSessionHistoryDeleteRange.PAST_WEEK.cutoffTimeMillis(now),
        )
        assertEquals(null, WebSessionHistoryDeleteRange.ALL_TIME.cutoffTimeMillis(now))
        assertEquals(
            WebSessionHistoryMediaOrigin.LOCAL,
            resolveWebSessionHistoryMediaOrigin("content://media/external/video/1"),
        )
        assertEquals(
            WebSessionHistoryMediaOrigin.LOCAL,
            resolveWebSessionHistoryMediaOrigin("file:///storage/emulated/0/movie.mp4"),
        )
        assertEquals(
            WebSessionHistoryMediaOrigin.ONLINE,
            resolveWebSessionHistoryMediaOrigin("https://cdn.example.com/movie.mp4"),
        )
    }

    @Test
    fun `history actions distinguish only current web and video owners`() {
        val web = entry("https://example.com", "Web", 100L, WebSessionHistoryCategory.WEB)
        val video =
            entry(
                url = "https://cdn.example.com/video.mp4",
                title = "Video",
                visitedAt = 200L,
                category = WebSessionHistoryCategory.VIDEO,
                sourcePageUrl = "https://example.com/watch/1#player",
            )
        val localVideo =
            entry(
                url = "content://media/video/1",
                title = "Local",
                visitedAt = 300L,
                category = WebSessionHistoryCategory.VIDEO,
            )
        val music =
            entry(
                "https://cdn.example.com/audio.mp3",
                "Music",
                400L,
                WebSessionHistoryCategory.MUSIC,
            )

        assertEquals(WebSessionHistoryActionKind.WEB_PAGE, web.actionKind())
        assertEquals(WebSessionHistoryActionKind.VIDEO, video.actionKind())
        assertEquals("https://example.com/watch/1", video.validSourcePageUrl())
        assertEquals(null, localVideo.validSourcePageUrl())
        assertEquals(null, music.actionKind())
    }

    @Test
    fun `exact history deletion keeps newer visit and other category`() {
        val target = entry("https://example.com", "Old", 100L, WebSessionHistoryCategory.WEB)
        val newer = entry("https://example.com", "New", 200L, WebSessionHistoryCategory.WEB)
        val video =
            entry(
                "https://example.com",
                "Video",
                100L,
                WebSessionHistoryCategory.VIDEO,
            )

        assertEquals(
            listOf(newer, video),
            removeWebSessionHistoryEntries(
                entries = listOf(target, newer, video),
                entryKeys = setOf(target.entryKey()),
            ),
        )
        assertEquals(
            listOf(target, newer, video),
            removeWebSessionHistoryEntries(
                entries = listOf(target, newer, video),
                entryKeys = emptySet(),
            ),
        )
    }

    @Test fun `large history search preserves ordering and cooperatively cancels`() {
        val entries = (1..20_000).map { entry("https://example.com/$it", "Page $it", it.toLong(), WebSessionHistoryCategory.WEB) }
        val result = filterWebSessionHistoryEntries(entries, WebSessionHistoryFilter.ALL, "Page 19")
        assertEquals(19999L, result.first().visitedAt)
        assertEquals(19L, result.last().visitedAt)
        var checks = 0
        org.junit.Assert.assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            filterWebSessionHistoryEntries(entries, WebSessionHistoryFilter.ALL, "") {
                if (++checks == 2) throw kotlinx.coroutines.CancellationException("query changed")
            }
        }
        assertEquals(2, checks)
    }

    private fun entry(
        url: String,
        title: String,
        visitedAt: Long,
        category: WebSessionHistoryCategory,
        mediaOrigin: WebSessionHistoryMediaOrigin? = null,
        sourcePageUrl: String = "",
    ): WebSessionHistoryEntry =
        WebSessionHistoryEntry(
            url = url,
            title = title,
            visitedAt = visitedAt,
            category = category,
            mediaOrigin = mediaOrigin,
            sourcePageUrl = sourcePageUrl,
        )
}
