package com.kiyori.runtime.player

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicEnhancementsTest {
    @Test fun `netease eapi encrypt produces uppercase hex block output`() {
        val encrypted = MusicNeteaseCrypto.eapiEncrypt("/api/cloudsearch/pc", """{"s":"test","type":1}""")
        assertTrue(encrypted.isNotEmpty() && encrypted.length % 32 == 0)
        assertTrue(encrypted.all { it in '0'..'9' || it in 'A'..'F' })
    }

    @Test fun `parseMusicPlaylistInput supports netease qq kugou kuwo links and pure ids`() {
        assertEquals("wy" to "3778678", parseMusicPlaylistInput("https://music.163.com/#/playlist?id=3778678"))
        assertEquals("tx" to "8642019372", parseMusicPlaylistInput("https://y.qq.com/n/ryqq/playlist/8642019372"))
        assertEquals("kw" to "3124567890", parseMusicPlaylistInput("https://www.kuwo.cn/playlist_detail/3124567890"))
        assertEquals("kg" to "543210", parseMusicPlaylistInput("https://www.kugou.com/yy/special/single/543210.html"))
        assertEquals("tx" to "123456", parseMusicPlaylistInput("123456", preferredSource = "tx"))
        assertNull(parseMusicPlaylistInput("https://evil.example/playlist?id=123456"))
        assertNull(parseMusicPlaylistInput("   "))
    }

    @Test fun `formatMusicPlayCount formats wan and yi cleanly`() {
        assertEquals("999", formatMusicPlayCount(999))
        assertEquals("1.5万", formatMusicPlayCount(15_000))
        assertEquals("2.3亿", formatMusicPlayCount(230_000_000))
    }

    @Test fun `catalog references deduplicate expire and evict deterministically`() {
        var clock = 0L
        val refs = MusicToolCatalogReferences(capacity = 2, lifetimeNanos = 10, now = { clock })
        val a = MusicCatalogEntry("1", "wy", MusicSearchType.PLAYLIST, "歌单A")
        val b = MusicCatalogEntry("2", "tx", MusicSearchType.PLAYLIST, "歌单B")
        val c = MusicCatalogEntry("3", "wy", MusicSearchType.ALBUM, "专辑C")
        val refA = refs.put(a)
        assertEquals(refA, refs.put(a))
        val refB = refs.put(b)
        refs.put(c)
        assertEquals("STALE_CATALOG_REF", assertThrows(MusicToolException::class.java) { refs.get(refA) }.code)
        assertEquals(b, refs.get(refB))
        clock = 10
        assertEquals("STALE_CATALOG_REF", assertThrows(MusicToolException::class.java) { refs.get(refB) }.code)
    }

    @Test fun `lyrics cache retains romanized track alongside original and translation`() {
        val cache = MusicToolLyrics(budget = 1024)
        val track = MusicTrack("1", "wy", "歌名")
        val ref = cache.put(track, MusicLyrics("[00:01.00]原词", "[00:01.00]译文", "[00:01.00]roma"))
        val snap = cache.get(ref)
        assertEquals("[00:01.00]原词", snap.original)
        assertEquals("[00:01.00]译文", snap.translation)
        assertEquals("[00:01.00]roma", snap.romanized)
    }

    @Test fun `warm session driveMusicSource skips re-invoke when alreadyInvoked is true`() = runTest {
        var invokes = 0
        val initial = JSONObject()
            .put("initialized", JSONObject().put("status", true))
            .put("result", JSONObject().put("value", "https://example.org/warm.mp3"))
        val result = driveMusicSource(
            initial = initial,
            action = JSONObject().put("action", "musicUrl"),
            invoke = { invokes++; error("should not re-invoke") },
            poll = { error("unexpected poll") },
            network = { error("unexpected network") },
            reply = { _, _ -> error("unexpected reply") },
            alreadyInvoked = true,
        )
        assertEquals(0, invokes)
        assertEquals("https://example.org/warm.mp3", result.getString("value"))
    }
}
