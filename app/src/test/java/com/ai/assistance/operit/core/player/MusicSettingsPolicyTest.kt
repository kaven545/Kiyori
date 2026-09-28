package com.ai.assistance.operit.core.player

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

class MusicSettingsPolicyTest {
    private val capabilities = JSONObject("""{"wy":{"actions":["musicUrl"],"qualitys":["320k"]}}""")
    private val script = "/**\n * @name 测试音源\n * @version 2.1\n * @author 作者\n * @description 说明\n */\nvoid 0"
    private val track = MusicTrack("1", "wy", "歌曲", "歌手", "专辑", info = """{"alias":"别名"}""")

    @Test fun `legacy enabled source migrates without losing script capabilities or active state`() {
        val old = JSONObject().put("script", script).put("sourceName", "旧名称").put("sourceEnabled", true).put("capabilities", capabilities)
        val migrated = MusicSourceLibrary.read(old)
        assertEquals("legacy", migrated.activeId)
        assertEquals(script, migrated.items.single().script)
        assertEquals("旧名称", migrated.items.single().name)
        assertEquals("2.1", migrated.items.single().version)
        assertEquals("320k", JSONObject(migrated.items.single().capabilities).getJSONObject("wy").getJSONArray("qualitys").getString(0))
        val saved = migrated.writeTo(old)
        assertFalse(saved.has("script"))
        assertFalse(saved.has("sourceEnabled"))
        assertEquals(migrated, MusicSourceLibrary.read(saved))
    }

    @Test fun `disabled legacy source stays disabled and missing source starts empty`() {
        assertEquals("", MusicSourceLibrary.read(JSONObject().put("script", script)).activeId)
        assertEquals(MusicSourceLibrary(emptyList(), ""), MusicSourceLibrary.read(JSONObject()))
    }

    @Test fun `multiple sources retain independent links metadata and active selection`() {
        val first = MusicSource.create(script, capabilities, "https://example.test/first")
        val second = MusicSource.create(script + "\nvoid 1", capabilities, "https://example.test/second")
        val library = MusicSourceLibrary(listOf(first, second), second.id)
        assertEquals(library, MusicSourceLibrary.read(library.writeTo(JSONObject())))
        assertNotEquals(first.fingerprint, second.fingerprint)
        assertEquals("作者", first.author)
        assertEquals("说明", first.description)
    }

    @Test fun `update retains source identity import date and preserves old immutable value`() {
        val first = MusicSource.create(script, capabilities).copy(importedAt = 123)
        val updated = MusicSource.create(script.replace("2.1", "2.2"), capabilities, "https://example.test/update", first)
        assertEquals(first.id, updated.id)
        assertEquals(123L, updated.importedAt)
        assertEquals("2.2", updated.version)
        assertEquals("2.1", first.version)
    }

    @Test fun `corrupt selection and duplicate ids reject rather than silently selecting a different source`() {
        val first = MusicSource.create(script, capabilities)
        listOf(
            JSONObject().put("sources", JSONArray().put(first.json())).put("activeSourceId", "missing"),
            JSONObject().put("sources", JSONArray().put(first.json()).put(first.json())),
        ).forEach { j -> assertThrows(IllegalArgumentException::class.java) { MusicSourceLibrary.read(j) } }
    }

    @Test fun `download defaults match LX and old lyric preference survives`() {
        val options = MusicDownloadOptions.capture(track, JSONObject().put("download.lyric", true))
        assertTrue(options.tags && options.cover && options.embeddedLyrics && options.lyricFile)
        assertFalse(options.alias || options.romanized)
        assertEquals(options, MusicDownloadOptions.fromJson(options.json()))
    }

    @Test fun `download snapshot does not follow later setting edits and alias depends on tags`() {
        val settings = JSONObject().put("download.alias", true)
        val options = MusicDownloadOptions.capture(track, settings)
        settings.put("download.tags", false)
        assertEquals("歌曲 (别名)", musicDownloadTitle(options))
        assertEquals("歌曲", musicDownloadTitle(MusicDownloadOptions.capture(track, settings)))
        assertTrue(options.tags)
    }

    @Test fun `lyric merging aligns timestamps and retains multiple stamps and offset`() {
        val merged = mergeMusicLyrics(MusicLyrics("[offset:1000]\n[00:01.00][00:03.00]原文", "[00:04.00]译文", "[00:02.00]roma"), true, true)
        assertEquals("[00:02.00]原文\n[00:02.00]roma\n[00:04.00]原文\n[00:04.00]译文", merged)
        assertEquals("无时间歌词", mergeMusicLyrics(MusicLyrics("无时间歌词"), true, true))
        assertEquals("[00:01.00]原文", mergeMusicLyrics(MusicLyrics("[00:01.00]原文", "[00:01.00]译文", "[00:01.00]roma"), false, false))
    }

    @Test fun `metadata escaping prevents values becoming extra ffmetadata fields`() {
        assertEquals(";FFMETADATA1\ntitle=a\\=b\\;c\\#d\\\\e\\\nartist\\=unexpected\n",
            musicFfmetadata(mapOf("title" to "a=b;c#d\\e\nartist=unexpected")))
    }

    @Test fun `filename supports all three LX formats and rejects path characters`() {
        assertEquals("歌曲 - 歌手", musicDownloadBaseName(track, "title-artist"))
        assertEquals("歌手 - 歌曲", musicDownloadBaseName(track, "artist-title"))
        assertEquals("歌曲", musicDownloadBaseName(track, "title"))
        assertEquals("a_b", musicDownloadBaseName(track.copy(title = "a/b"), "title"))
    }

    @Test fun `audio and lyric name are reserved as a pair without overwriting orphan lyrics`() {
        val existing = setOf("歌曲.lrc", "歌曲 (1).flac", "歌曲 (2).lrc")
        assertEquals("歌曲 (3).flac", musicPairedFileName("歌曲.flac", existing::contains))
        assertEquals("歌曲.flac", musicPairedFileName("歌曲.flac") { false })
    }

    @Test fun `LX list backup retains public song alias for download title tags`() {
        val encoded = MusicListBackups.encode(listOf(track), emptyList())
        val restored = MusicListBackups.decode(encoded).lists.single().tracks.single()
        assertEquals("别名", JSONObject(restored.info).getString("alias"))
    }

    @Test fun `failed storage cannot publish a replacement source`() = runTest {
        var current = "original"
        try {
            commitMusicSourceChange(persist = { throw java.io.IOException("storage unavailable") }) { current = "replacement" }
            fail("storage failure must be reported")
        } catch (failure: MusicSourceException) { assertEquals(MusicSourceFailure.STORAGE, failure.reason) }
        assertEquals("original", current)
    }

    @Test fun `cancelled settings page cannot interrupt disk and state commit midway`() = runTest {
        val started = CompletableDeferred<Unit>()
        val saved = CompletableDeferred<Unit>()
        var published = false
        val job = launch {
            commitMusicSourceChange(persist = { started.complete(Unit); saved.await() }) { published = true }
        }
        started.await(); job.cancel(); saved.complete(Unit); job.join()
        assertTrue(published)
    }
}
