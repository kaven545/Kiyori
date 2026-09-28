package com.ai.assistance.operit.core.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicSearchPolicyTest {
    private fun song(source: String, id: String) = MusicTrack(id, source, "同名歌曲")

    @Test fun `aggregate interleaves sources and preserves distinct platform identities`() = runTest {
        val batch = searchMusicBatch("all", MusicSearchType.SONG, emptyMap(), emptySet()) { source, _ ->
            delay(if (source == "kw") 50 else 1)
            MusicCatalogPage(tracks = listOf(song(source, "1"), song(source, "2")), hasMore = true)
        }
        assertEquals(listOf("kw", "kg", "tx", "wy", "mg"), batch.tracks.take(5).map { it.source })
        assertEquals(10, batch.tracks.size)
        assertEquals(setOf(2), batch.nextPages.values.toSet())
    }

    @Test fun `partial failure retries original page and excludes completed sources`() = runTest {
        val batch = searchMusicBatch("all", MusicSearchType.SONG, mapOf("kw" to 3, "kg" to 2), setOf("tx", "wy", "mg")) { source, page ->
            if (source == "kw") throw IllegalStateException("private failure")
            assertEquals(2, page)
            MusicCatalogPage(tracks = listOf(song(source, "2")), hasMore = false)
        }
        assertEquals(3, batch.nextPages["kw"])
        assertEquals(listOf("kw"), batch.failed)
        assertTrue("kg" in batch.exhausted)
        assertEquals(setOf("tx", "wy", "mg", "kg"), batch.exhausted)
    }

    @Test fun `all sources failing is visible and does not expose provider errors`() = runTest {
        try {
            searchMusicBatch("all", MusicSearchType.SONG, emptyMap(), emptySet()) { _, _ -> error("private token") }
            fail("Expected failure")
        } catch (failure: IllegalStateException) { assertFalse(failure.message.orEmpty().contains("private")) }
    }

    @Test fun `cancellation must propagate instead of becoming partial success`() = runTest {
        try {
            searchMusicBatch("wy", MusicSearchType.SONG, emptyMap(), emptySet()) { _, _ -> throw CancellationException("cancel") }
            fail("Expected cancellation")
        } catch (_: CancellationException) { }
    }

    @Test fun `album aggregate uses only actual source capability`() = runTest {
        val called = mutableListOf<String>()
        searchMusicBatch("all", MusicSearchType.ALBUM, emptyMap(), emptySet()) { source, _ -> called += source; MusicCatalogPage() }
        assertEquals(listOf("wy"), called)
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { searchMusicBatch("kg", MusicSearchType.ARTIST, emptyMap(), emptySet()) { _, _ -> MusicCatalogPage() } }
        }
    }

    @Test fun `page cap terminates providers claiming infinite results`() = runTest {
        val batch = searchMusicBatch("wy", MusicSearchType.SONG, mapOf("wy" to 1000), emptySet()) { _, _ ->
            MusicCatalogPage(tracks = listOf(song("wy", "1")), hasMore = true)
        }
        assertEquals(setOf("wy"), batch.exhausted)
    }

    @Test fun `catalog decodes all playlist sources with source identity`() {
        val fixtures = mapOf(
            "wy" to """{"code":200,"result":{"playlists":[{"id":1,"name":"列表","creator":{"nickname":"作者"}}],"playlistCount":25}}""",
            "kw" to """{"TOTAL":"25","abslist":[{"playlistid":1,"name":"列表","nickname":"作者"}]}""",
            "kg" to """{"errcode":0,"data":{"total":25,"info":[{"specialid":1,"specialname":"列表","nickname":"作者"}]}}""",
            "tx" to """{"code":0,"data":{"sum":25,"list":[{"dissid":1,"dissname":"列表","creator":{"name":"作者"}}]}}""",
            "mg" to """{"code":"000000","songListResultData":{"totalCount":"25","result":[{"id":1,"name":"列表","userName":"作者"}]}}""",
        )
        fixtures.forEach { (source, json) ->
            val page = MusicCatalogSearch.decodeSearch(source, MusicSearchType.PLAYLIST, JSONObject(json), 1)
            assertEquals("$source:PLAYLIST:1", page.entries.single().key)
            assertEquals("作者", page.entries.single().subtitle)
            assertTrue(page.hasMore)
            assertFalse(MusicCatalogSearch.decodeSearch(source, MusicSearchType.PLAYLIST, JSONObject(json), 2).hasMore)
        }
    }

    @Test fun `empty catalog is not a network failure but service error is`() {
        assertTrue(MusicCatalogSearch.decodeSearch("wy", MusicSearchType.ALBUM, JSONObject("""{"code":200}"""), 1).entries.isEmpty())
        assertThrows(IllegalStateException::class.java) { MusicCatalogSearch.decodeSearch("wy", MusicSearchType.ARTIST, JSONObject("""{"code":403}"""), 1) }
        assertThrows(IllegalStateException::class.java) { MusicCatalogSearch.decodeSearch("kg", MusicSearchType.PLAYLIST, JSONObject("{}"), 1) }
    }

    @Test fun `kuwo single quoted object is parsed as data without executing it`() {
        val raw = "{'TOTAL':'1','abslist':[{'playlistid':'123','name':'晴天','nickname':'作者'}]}"
        val page = MusicCatalogSearch.decodeSearch("kw", MusicSearchType.PLAYLIST, JSONObject(raw), 1)
        assertEquals("123", page.entries.single().id)
        assertFalse(page.hasMore)
    }

    @Test fun `kugou data extraction preserves delimiter text without evaluating scripts`() {
        val html = """<script>global.data = [{"hash":"abc","songname":"歌 ]; 名","duration":123000}]; unrelated();</script>"""
        val songs = MusicCatalogSearch.decodeKugouPlaylist(html)
        assertEquals("歌 ]; 名", songs.single().getString("songname"))
        assertThrows(IllegalStateException::class.java) { MusicCatalogSearch.decodeKugouPlaylist("global.data = {}; execute();") }
    }

    @Test fun `album and artist preserve type and metadata`() {
        val album = MusicCatalogSearch.decodeSearch("wy", MusicSearchType.ALBUM,
            JSONObject("""{"code":200,"result":{"albums":[{"id":2,"name":"专辑","artist":{"name":"歌手"}}],"albumCount":1}}"""), 1)
        val artist = MusicCatalogSearch.decodeSearch("wy", MusicSearchType.ARTIST,
            JSONObject("""{"code":200,"result":{"artists":[{"id":2,"name":"歌手","alias":["别名"]}],"artistCount":1}}"""), 1)
        assertEquals("歌手", album.entries.single().subtitle)
        assertEquals("别名", artist.entries.single().subtitle)
        assertNotEquals(album.entries.single().key, artist.entries.single().key)
    }
}
