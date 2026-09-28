package com.ai.assistance.operit.core.player

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MusicLocalMetadataTest {
    private val local = MusicTrack("local-id", "local", "Song", "Artist", duration = 200.0, localUri = "content://music/7")
    private val online = MusicTrack("100", "wy", "Song", "Artist", cover = "https://example.com/cover", duration = 201.0)
    @Test fun `exact identity plus duration matches`() { assertEquals(online, matchLocalMusic(local, listOf(online))) }
    @Test fun `same title by another singer never matches`() { assertNull(matchLocalMusic(local, listOf(online.copy(artist = "Other")))) }
    @Test fun `live and remix versions are not stripped`() { assertNull(matchLocalMusic(local, listOf(online.copy(title = "Song (Live)")))) }
    @Test fun `duration mismatch blocks wrong version`() { assertNull(matchLocalMusic(local, listOf(online.copy(duration = 220.0)))) }
    @Test fun `ambiguous editions require user selection`() { assertNull(matchLocalMusic(local, listOf(online, online.copy(id = "200")))) }
    @Test fun `title alone without metadata never auto matches`() { assertNull(matchLocalMusic(local.copy(artist = "", duration = 0.0), listOf(online))) }
    @Test fun `both common filename orders are supported`() {
        listOf("Song - Artist", "Artist - Song").forEach { title ->
            assertEquals(online, matchLocalMusic(local.copy(title = title, artist = "", duration = 0.0), listOf(online)))
        }
    }
    @Test fun `merging cannot replace file identity or existing metadata`() {
        val original = local.copy(cover = "file:///cover", album = "Local album")
        val merged = mergeLocalMusic(original, online)
        assertEquals(original.localUri, merged.localUri); assertEquals(original.key, merged.key)
        assertEquals(original.cover, merged.cover); assertEquals(original.album, merged.album)
    }
    private fun be(value: Int) = ByteBuffer.allocate(4).putInt(value).array()
    private fun le(value: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
    private fun atom(type: String, data: ByteArray) = be(data.size + 8) + type.toByteArray(Charsets.ISO_8859_1) + data
    private val lyric = "[00:01.00]歌词\n[00:02.00]Second line"
    private fun comments(): ByteArray {
        val value = "LYRICS=$lyric".toByteArray()
        return le(0) + le(1) + le(value.size) + value
    }
    @Test fun `ID3 v23 UTF8 unsynchronized lyrics`() {
        val data = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + lyric.toByteArray()
        val frame = "USLT".toByteArray() + be(data.size) + byteArrayOf(0, 0) + data
        val size = byteArrayOf(0, 0, (frame.size shr 7).toByte(), (frame.size and 127).toByte())
        val bytes = "ID3".toByteArray() + byteArrayOf(3, 0, 0) + size + frame
        assertEquals(lyric, readMusicEmbeddedLyrics(bytes.inputStream()))
    }
    @Test fun `FLAC comment lyrics`() {
        val body = comments()
        assertEquals(lyric, readMusicEmbeddedLyrics(("fLaC".toByteArray() + byteArrayOf(0x84.toByte(), 0, 0, body.size.toByte()) + body).inputStream()))
    }
    @Test fun `Opus comment lyrics`() {
        val body = "OpusTags".toByteArray() + comments()
        val header = ByteArray(27).apply { "OggS".toByteArray().copyInto(this); this[26] = 1 }
        assertEquals(lyric, readMusicEmbeddedLyrics((header + byteArrayOf(body.size.toByte()) + body).inputStream()))
    }
    @Test fun `MP4 skips media payload and reads only lyric atom`() {
        val data = atom("data", be(1) + be(0) + lyric.toByteArray())
        val tags = atom("moov", atom("udta", atom("meta", be(0) + atom("ilst", atom("©nam", atom("data", be(1) + be(0) + "Wrong title".toByteArray())) + atom("©lyr", data)))))
        assertEquals(lyric, readMusicEmbeddedLyrics((atom("ftyp", "M4A ".toByteArray()) + atom("mdat", ByteArray(8192)) + tags).inputStream()))
    }
    @Test fun `huge malformed tag is rejected before allocation`() {
        val bytes = "ID3".toByteArray() + byteArrayOf(3, 0, 0, 127, 127, 127, 127)
        assertThrows(IllegalArgumentException::class.java) { readMusicEmbeddedLyrics(bytes.inputStream()) }
    }
    @Test fun `unknown files do not invent lyrics`() { assertEquals("", readMusicEmbeddedLyrics("not music".byteInputStream())) }
}
