package com.kiyori.runtime.player

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicListBackupTest {
    private fun track(source: String, id: String) = MusicTrack(id, source, "歌-$id", "歌手", "专辑", "https://example.test/cover.jpg", 125.0,
        info = JSONObject().put("songmid", id).put("hash", id).put("strMediaMid", "media-$id").put("copyrightId", id).toString())
    private val one = track("wy", "123")
    private val two = track("tx", "456")
    private fun list(id: String = "user") = MusicUserList(id, "列表", listOf(one, two))
    private fun bytes(json: JSONObject) = json.toString().toByteArray()
    private fun reject(action: () -> Unit) {
        try { action(); fail("Malformed or lossy import must fail") } catch (_: IllegalArgumentException) { }
        catch (_: IllegalStateException) { }
    }

    private fun gzip(data: ByteArray) = ByteArrayOutputStream().also { output ->
        GZIPOutputStream(output).use { it.write(data) }
    }.toByteArray()

    private fun v3(lists: JSONObject) =
        JSONObject().put("type", "allData_v3").put("data", JSONObject().put("lists", lists))

    @Test fun `all eight envelopes preserve ordered keys and reject malformed or duplicate entries`() {
        for (format in listOf("playList", "playListPart", "defautlList", "allData",
            "playList_v2", "playListPart_v2", "allData_v2", "allData_v3")) {
            val legacy = format in setOf("playList", "playListPart", "defautlList", "allData")
            val songs = JSONArray()
            val item = JSONObject().put("name", "L01").put("list", songs)
            if (format != "defautlList") item.put("id", "L01")
            val users = JSONArray().put(item)
            val root = JSONObject().put("type", format)
            when (format) {
                "playList", "playList_v2" -> root.put("data", users)
                "playListPart", "defautlList", "playListPart_v2" -> root.put("data", item)
                "allData", "allData_v2" -> root.put("playList", users)
                "allData_v3" -> root.put("data", JSONObject().put("lists", JSONObject().put("userList", users)))
            }
            val expectedId = if (format == "defautlList") "lx:default" else "L01"
            assertEquals(expectedId, MusicListBackups.decode(bytes(root)).lists.single().id)
            val keys = MUSIC_PLATFORMS.keys.mapIndexed { index, platform ->
                val id = "T0$index"
                val song = JSONObject().put("source", platform).put("name", id)
                val meta = if (legacy) song else JSONObject().also { song.put("meta", it) }
                meta.put(if (legacy) "songmid" else "songId", id).put("hash", "H$index")
                songs.put(song)
                if (platform == "kg") "kg:H$index" else "$platform:$id"
            }
            val plain = bytes(root)
            for (data in listOf(plain, gzip(plain), JSONObject.quote(root.toString()).toByteArray())) {
                val decoded = MusicListBackups.decode(data)
                assertEquals(format, decoded.format)
                assertEquals(expectedId, decoded.lists.single().id)
                assertEquals(keys, decoded.lists.single().tracks.map { it.key })
            }
            songs.put(songs.getJSONObject(0))
            reject { MusicListBackups.decode(bytes(root)) }
            item.put("list", JSONObject.NULL)
            reject { MusicListBackups.decode(bytes(root)) }
            item.remove("list")
            reject { MusicListBackups.decode(bytes(root)) }
        }
    }

    @Test fun `v3 only omits absent optional arrays and an empty temporary list`() {
        val data = JSONObject(MusicListBackups.encode(listOf(one), listOf(list("L01"))).toString(Charsets.UTF_8))
            .getJSONArray("data")
        val valid = data.getJSONObject(0).getJSONArray("list")
        val users = JSONArray().put(data.getJSONObject(1))
        val lists = JSONObject().put("userList", users)
        fun ids() = MusicListBackups.decode(bytes(v3(lists))).lists.map { it.id }
        for ((key, id) in mapOf("defaultList" to "lx:default", "loveList" to "love", "tempList" to "lx:temporary")) {
            assertEquals(listOf("L01"), ids())
            val present = if (key == "tempList") listOf("L01", id) else listOf(id, "L01")
            lists.put(key, JSONArray())
            assertEquals(if (key == "tempList") listOf("L01") else present, ids())
            lists.put(key, valid)
            assertEquals(present, ids())
            for (invalid in listOf(JSONObject.NULL, false, 1, "private-field", JSONObject(), JSONArray().put(false))) {
                val raw = bytes(v3(lists.put(key, invalid)))
                for (payload in listOf(raw, gzip(raw))) {
                    val failure = assertThrows(IllegalArgumentException::class.java) { MusicListBackups.decode(payload) }
                    assertFalse(failure.message.orEmpty().contains("private-field"))
                }
            }
            lists.remove(key)
        }
        lists.put("loveList", valid)
        lists.remove("userList")
        reject { ids() }
        lists.put("userList", JSONObject.NULL)
        reject { ids() }
        lists.put("userList", JSONArray())
        assertEquals(listOf("love"), ids())
    }

    @Test fun `legacy allData keeps default precedence but not a malformed default`() {
        val item = JSONObject().put("id", "L01").put("name", "L01").put("list", JSONArray())
        val root = JSONObject().put("type", "allData").put("playList", JSONArray().put(item))
        val default = JSONObject().put("id", "default").put("name", "L02").put("list", JSONArray())
        root.put("defaultList", default)
        assertEquals("lx:default", MusicListBackups.decode(bytes(root)).lists.single().id)
        for (bad in listOf(JSONObject.NULL, false, JSONArray())) {
            reject { MusicListBackups.decode(bytes(root.put("defaultList", bad))) }
        }
        root.put("defaultList", default).remove("playList")
        assertEquals("lx:default", MusicListBackups.decode(bytes(root)).lists.single().id)
        reject { MusicListBackups.decode(bytes(root.put("playList", JSONObject()))) }
    }

    @Test fun `overlap keeps local metadata on merge and uses imported order on replacement`() {
        val local = list("L01").copy(tracks = listOf(two, one))
        val unrelated = list("L02")
        val incoming = listOf(one.copy(title = "T01"), track("kw", "T03"))
        val encoded = MusicListBackups.encode(incoming, listOf(MusicUserList("L01", "new", incoming)))
        val decoded = MusicListBackups.decode(encoded)
        for (replace in listOf(false, true)) {
            val result = MusicListBackups.merge(local.tracks, listOf(local, unrelated), decoded, replace)
            val expected = if (replace) incoming else local.tracks + incoming.last()
            assertEquals(listOf("L01", "L02"), result.playlists.map { it.id })
            assertEquals(unrelated, result.playlists.last())
            assertEquals(local.name, result.playlists.first().name)
            for (tracks in listOf(result.favorites, result.playlists.first().tracks)) {
                assertEquals(expected.map { it.key to it.title }, tracks.map { it.key to it.title })
            }
        }
    }

    @Test fun `a readable export with different track identities is rejected`() {
        reject { MusicListBackups.encode(listOf(one.copy(id = "different")), emptyList()) }
        val kg = track("kg", "H01").copy(info = JSONObject().put("songmid", "T01").put("hash", "H01").toString())
        val decoded = MusicListBackups.decode(MusicListBackups.encode(listOf(kg), listOf(list("lx:default"))))
        assertEquals(listOf("love", "lx:default"), decoded.lists.map { it.id })
        assertEquals(kg.key, decoded.lists.first().tracks.single().key)
    }
    @Test fun `five platforms preserve identity ordering and public metadata through round trip`() {
        val tracks = MUSIC_PLATFORMS.keys.mapIndexed { i, source -> track(source, "$i") }
        val result = MusicListBackups.decode(MusicListBackups.encode(listOf(one), listOf(list().copy(tracks = tracks))))
        assertEquals(listOf("love", "user"), result.lists.map { it.id })
        assertEquals(tracks.map { it.key }, result.lists[1].tracks.map { it.key })
        assertEquals(tracks.map { it.title }, result.lists[1].tracks.map { it.title })
        assertEquals(tracks.map { it.duration }, result.lists[1].tracks.map { it.duration })
        assertEquals("media-1", JSONObject(result.lists[1].tracks[1].info).getString("strMediaMid"))
    }
    @Test fun `gzip and known double serialization match plain JSON`() {
        val plain = MusicListBackups.encode(emptyList(), listOf(list()))
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { it.write(plain) }
        val expected = MusicListBackups.decode(plain)
        assertEquals(expected, MusicListBackups.decode(output.toByteArray()))
        assertEquals(expected, MusicListBackups.decode(JSONObject.quote(plain.toString(Charsets.UTF_8)).toByteArray()))
    }
    @Test fun `single list and full backup envelopes map favorites default and user lists`() {
        val list = JSONObject(MusicListBackups.encode(listOf(one), listOf(list())).toString(Charsets.UTF_8)).getJSONArray("data")
        val part = JSONObject().put("type", "playListPart_v2").put("data", list.getJSONObject(1))
        assertEquals(2, MusicListBackups.decode(bytes(part)).trackCount)
        val all = JSONObject().put("type", "allData_v3").put("data", JSONObject().put("lists", JSONObject()
            .put("loveList", list.getJSONObject(0).getJSONArray("list")).put("defaultList", JSONArray())
            .put("userList", JSONArray().put(list.getJSONObject(1))))
            .put("settings", JSONObject().put("cookie", "not-imported")).put("userApis", JSONObject().put("scripts", "not-executed")))
        val result = MusicListBackups.decode(bytes(all))
        assertEquals(listOf("lx:default", "love", "user"), result.lists.map { it.id })
        assertEquals(3, result.trackCount)
    }
    @Test fun `legacy list fields become source music identity`() {
        val old = JSONObject().put("source", "kg").put("songmid", "42").put("hash", "HASH")
            .put("name", "旧歌曲").put("singer", "歌手").put("interval", "03:02").put("albumName", "专辑")
        val root = JSONObject().put("type", "playList").put("data", JSONArray().put(JSONObject().put("id", "default")
            .put("name", "试听列表").put("list", JSONArray().put(old))))
        val result = MusicListBackups.decode(bytes(root))
        assertEquals("lx:default", result.lists.single().id)
        assertEquals("kg:HASH", result.lists.single().tracks.single().key)
        assertEquals(182.0, result.lists.single().tracks.single().duration, 0.0)
    }
    @Test fun `local entries counted and private fields and credential URLs excluded`() {
        val root = JSONObject(MusicListBackups.encode(listOf(one), emptyList()).toString(Charsets.UTF_8))
        val songs = root.getJSONArray("data").getJSONObject(0).getJSONArray("list")
        songs.getJSONObject(0).getJSONObject("meta").put("cookie", "secret").put("url", "https://example.test/play?token=secret")
            .put("picUrl", "https://example.test/cover?token=secret").put("lrcUrl", "https://user:secret@example.test/a.lrc")
        songs.put(JSONObject().put("source", "local").put("meta", JSONObject().put("filePath", "/private/audio.mp3")))
        val result = MusicListBackups.decode(bytes(root))
        assertEquals(1, result.omittedLocalTracks)
        assertEquals(1, result.trackCount)
        val song = result.lists.single().tracks.single()
        assertEquals("", song.cover)
        assertFalse(song.info.contains("secret"))
        assertEquals("", song.localUri)
    }
    @Test fun `merge and replace affect only matching IDs and capacity failure leaves inputs intact`() {
        val original = list().copy(tracks = listOf(one))
        val unrelated = list("other")
        val imported = MusicListBackup("playList_v2", listOf(list().copy(tracks = listOf(two))), 0)
        val merged = MusicListBackups.merge(emptyList(), listOf(original, unrelated), imported, false)
        assertEquals(listOf(one, two), merged.playlists[0].tracks)
        assertEquals(unrelated, merged.playlists[1])
        assertEquals(listOf(two), MusicListBackups.merge(emptyList(), listOf(original), imported, true).playlists[0].tracks)
        val full = List(100) { list("$it") }
        reject { MusicListBackups.merge(emptyList(), full, imported, false) }
        assertEquals(100, full.size)
        assertEquals(listOf(one), original.tracks)
    }
    @Test fun `unknown versions duplicates malformed durations and nested bombs fail`() {
        reject { MusicListBackups.decode(bytes(JSONObject().put("type", "allData_v9"))) }
        val root = JSONObject(MusicListBackups.encode(listOf(one), emptyList()).toString(Charsets.UTF_8))
        val songs = root.getJSONArray("data").getJSONObject(0).getJSONArray("list")
        songs.put(songs.getJSONObject(0))
        reject { MusicListBackups.decode(bytes(root)) }
        songs.remove(1)
        songs.getJSONObject(0).put("interval", "00:99")
        reject { MusicListBackups.decode(bytes(root)) }
        reject { MusicListBackups.decode(("[".repeat(50) + "0" + "]".repeat(50)).toByteArray()) }
    }
    @Test fun `exports reject local and direct sources without silently dropping songs`() {
        reject { MusicListBackups.encode(listOf(one.copy(source = "local", localUri = "file:///a.mp3")), emptyList()) }
        reject { MusicListBackups.encode(listOf(one.copy(localUri = "https://example.test/a.mp3")), emptyList()) }
    }

    @Test fun `compressed expansion and oversized song lists are bounded`() {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { it.write(ByteArray(1024 * 1024 + 1) { 32 }) }
        reject { MusicListBackups.decode(output.toByteArray()) }
        val root = JSONObject(MusicListBackups.encode(listOf(one), emptyList()).toString(Charsets.UTF_8))
        val songs = root.getJSONArray("data").getJSONObject(0).getJSONArray("list")
        repeat(2000) { songs.put(songs.getJSONObject(0)) }
        reject { MusicListBackups.decode(bytes(root)) }
    }
}
