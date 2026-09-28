package com.ai.assistance.operit.core.player

import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class MusicLibraryPolicyTest {
    @Test fun `playlist identity accepts canonical links and rejects unrelated numbers`() {
        assertEquals("3778678", musicPlaylistId(" 3778678 "))
        assertEquals("3778678", musicPlaylistId("分享歌单 https://music.163.com/#/playlist?id=3778678&userid=123"))
        assertEquals("3778678", musicPlaylistId("https://y.music.163.com/m/playlist?id=3778678"))
        assertNull(musicPlaylistId("2026 年的歌单"))
        assertNull(musicPlaylistId("https://example.com/playlist?id=3778678"))
        assertNull(musicPlaylistId("https://music.163.com/song?id=3778678"))
        assertNull(musicPlaylistId("https://music.163.com/playlist?userid=3778678"))
        assertNull(musicPlaylistId("https://music.163.com.evil.test/playlist?id=3778678"))
    }

    @Test fun `lrc preserves repeated timestamps empty lines and offset`() {
        val lines = parseMusicLrc("[offset:-500]\n[00:02.50][00:04:25]你好\n[00:00.10]\n[00:61.00]invalid")
        assertEquals(listOf(0.0, 2.0, 3.75), lines.map { it.seconds })
        assertEquals(listOf("", "你好", "你好"), lines.map { it.text })
    }

    @Test fun `filename cannot create directories or hidden empty names`() {
        assertEquals("a_b_c", musicFileName("a/b\\c"))
        assertEquals("音乐", musicFileName("..."))
        assertEquals(100, musicFileName("歌".repeat(120)).length)
    }

    @Test fun `bounded input rejects a dishonest unknown content length`() {
        assertArrayEquals(byteArrayOf(1, 2), byteArrayOf(1, 2).inputStream().readBytesBounded(2))
        assertThrows(IllegalArgumentException::class.java) { ByteArray(8193).inputStream().readBytesBounded(8192) }
    }

    @Test fun `script destinations reject local private multicast and shared address ranges`() {
        listOf("127.0.0.1", "0.0.0.0", "10.0.0.1", "192.168.0.1", "169.254.169.254", "224.0.0.1", "100.64.0.1", "::1", "fc00::1", "fd12::1", "fe80::1").forEach { address ->
            assertThrows(address, IllegalArgumentException::class.java) { requirePublicMusicAddresses(listOf(InetAddress.getByName(address))) }
        }
        requirePublicMusicAddresses(listOf(InetAddress.getByName("8.8.8.8")))
        assertThrows(IllegalArgumentException::class.java) { requirePublicMusicAddresses(listOf(InetAddress.getByName("8.8.8.8"), InetAddress.getByName("127.0.0.1"))) }
    }

    @Test fun `shuffle handles empty single and multiple tracks without immediate repeats`() {
        assertNull(nextMusicIndex(0, 0, MusicRepeatMode.SHUFFLE))
        assertEquals(0, nextMusicIndex(0, 1, MusicRepeatMode.SHUFFLE))
        repeat(100) { assertTrue(nextMusicIndex(2, 4, MusicRepeatMode.SHUFFLE) in listOf(0, 1, 3)) }
    }
}
