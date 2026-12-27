package com.kiyori.feature.toolbox.music

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicBackNavigationTest {
    @Test fun rootAndLibraryRoutesDoNotOverlap() {
        assertEquals(listOf("搜索", "发现", "排行榜", "我的列表"), musicRootTabs.map { it.id })
        assertEquals(false, musicRootTabs.any { musicLibraryChild(it.id) })
        assertEquals(true, listOf("播放历史", "本地音乐", "歌单", "下载管理").all(::musicLibraryChild))
    }

    @Test fun hotSearchKeepsOriginalRankAndSearchTerm() {
        val ranked = rankedMusicTerms(listOf("A B", "AB", "   ", "C"))
        assertEquals(listOf(0, 3), ranked.map { it.index })
        assertEquals(listOf("A B", "C"), ranked.map { it.value })
    }

    @Test fun `listening skips music list and stale catalog`() {
        for (detail in listOf(false, true)) for (catalog in listOf(false, true)) {
            assertEquals(MusicBackTarget.SOURCE, musicBackTarget(false, false, false, false, detail, true, catalog))
        }
    }

    @Test fun `listening closes overlays before leaving source`() {
        assertEquals(MusicBackTarget.QUEUE, musicBackTarget(true, true, true, false, true, true, true))
        assertEquals(MusicBackTarget.SETTINGS, musicBackTarget(false, true, true, false, true, true, true))
        assertEquals(MusicBackTarget.SOURCE, musicBackTarget(false, false, true, false, true, true, true))
        assertEquals(MusicBackTarget.LIBRARY, musicBackTarget(false, false, true, false, false, false, false))
        assertEquals(MusicBackTarget.CATALOG, musicBackTarget(false, false, true, false, false, false, true))
    }

    @Test fun `ordinary music retains detail selection and catalog back hierarchy`() {
        assertEquals(MusicBackTarget.LIST, musicBackTarget(false, false, false, true, true, false, true))
        assertEquals(MusicBackTarget.SELECTION, musicBackTarget(false, false, false, true, false, false, true))
        assertEquals(MusicBackTarget.CATALOG, musicBackTarget(false, false, false, false, false, false, true))
        assertEquals(MusicBackTarget.SOURCE, musicBackTarget(false, false, false, false, false, false, false))
    }
}
