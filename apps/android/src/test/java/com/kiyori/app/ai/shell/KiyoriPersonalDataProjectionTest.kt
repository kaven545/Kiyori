package com.kiyori.app.ai.shell

import com.kiyori.app.shell.shouldComposeKiyoriHistoryDrawer
import com.kiyori.app.shell.shouldDismissKiyoriHistoryDrawerAfterEntryOpen
import com.kiyori.app.shell.projectKiyoriPersonalData

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*
import com.kiyori.feature.documents.RecentDocument
import com.kiyori.runtime.player.MusicTrack
import com.kiyori.app.shell.*
import org.junit.Assert.*
import org.junit.Test

class KiyoriPersonalDataProjectionTest {
    private val local = RecentDocument("本地.txt", "/same/file", null, 2, favorite = true)
    private val linux = local.copy(name = "Linux.txt", environment = "linux", favorite = false)
    private val track = MusicTrack("song", "wy", "歌曲", "歌手")

    @Test fun `history consumes real owners and excludes obsolete browser categories`() {
        val web = WebSessionHistoryCategory.entries.map { WebSessionHistoryEntry("https://example.com/$it", it.name, 42, it) }
        val result = projectKiyoriPersonalData(web, listOf(local, linux), listOf(track), false)
        assertEquals(5, result.entries.size)
        assertEquals(2, result.documents.size)
        assertEquals(1, result.music.size)
        assertFalse(result.entries.any { it.category == WebSessionHistoryCategory.OTHER })
        assertEquals(listOf("本地.txt", "Linux.txt"), result.documents.values.map { it.name })
        assertTrue(result.entries.filter { it.url in result.descriptions }.all { it.visitedAt == 0L })
        assertTrue(result.descriptions.values.any { it.contains("歌手") })
    }
    @Test fun `removed history remains favorited and environments have separate identities`() {
        val hidden = local.copy(historyRemoved = true)
        assertTrue(projectKiyoriPersonalData(emptyList(), listOf(hidden), emptyList(), false).entries.isEmpty())
        assertEquals(1, projectKiyoriPersonalData(emptyList(), listOf(hidden, linux), emptyList(), true).entries.size)
        val keys = projectKiyoriPersonalData(emptyList(), listOf(local, linux), emptyList(), false).documents.keys
        assertEquals(2, keys.size)
    }
    @Test fun `confirmed removal checks progress and track metadata but ignores unrelated rows`() {
        val result = projectKiyoriPersonalData(emptyList(), listOf(local, linux), listOf(track), false)
        val selected = result.entries.filter { it.title != linux.name }.map { it.entryKey() }.toSet()
        val request = result.removal(selected)
        assertEquals(listOf(local), request.documents)
        assertEquals(listOf(track), request.tracks)
        assertTrue(request.matches(listOf(local), listOf(track)))
        assertFalse(request.matches(listOf(local.copy(section = 7)), listOf(track)))
        assertFalse(request.matches(listOf(local), listOf(track.copy(title = "已更新"))))
        assertFalse(request.matches(listOf(linux), listOf(track)))
    }

    @Test fun `same address in different owners never broadens selection`() {
        val doc = projectKiyoriPersonalData(emptyList(), listOf(local), emptyList(), false).entries.single()
        val web = WebSessionHistoryEntry(doc.url, "网页", 42L, WebSessionHistoryCategory.WEB)
        val result = projectKiyoriPersonalData(listOf(web), listOf(local), emptyList(), false)
        val request = result.removal(setOf(web.entryKey()))
        assertEquals(setOf(web.entryKey()), request.browser)
        assertTrue(request.documents.isEmpty())
        assertTrue(result.removal(setOf(doc.entryKey())).browser.isEmpty())
        assertThrows(IllegalStateException::class.java) {
            result.removal(setOf(web.copy(visitedAt = 43L).entryKey()))
        }
    }

    @Test fun `favorites mode is saved by shell and history entry resets the mode`() {
        val favorites = KiyoriShellState().openHistoryDrawer(favorites = true)
        assertTrue(restoreKiyoriShellState(favorites.toKiyoriShellSaveableValues()).historyDrawerFavorites)
        assertFalse(favorites.closeHistoryDrawer().openHistoryDrawer().historyDrawerFavorites)
        assertFalse(favorites.handleBack().state.isHistoryDrawerOpen)
    }
}
