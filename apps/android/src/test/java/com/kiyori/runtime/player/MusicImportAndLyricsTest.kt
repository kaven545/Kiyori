package com.kiyori.runtime.player

import org.junit.Assert.*
import org.junit.Test

class MusicImportAndLyricsTest {
    @Test fun supportedFormsPreservePlatformAndId() {
        val cases = mapOf(
            "分享 https://music.163.com/#/playlist?id=3778678&userid=1" to ("wy" to "3778678"),
            "https://y.music.163.com/m/playlist?id=3778678" to ("wy" to "3778678"),
            "https://y.qq.com/n/ryqq/playlist/8642019372" to ("tx" to "8642019372"),
            "https://i.y.qq.com/n2/m/share/details/8642019372.html" to ("tx" to "8642019372"),
            "https://www.kuwo.cn/playlist_detail/3124567890" to ("kw" to "3124567890"),
            "https://www.kugou.com/yy/special/single/543210.html" to ("kg" to "543210"),
        )
        cases.forEach { (input, expected) -> assertEquals(input, expected, parseMusicPlaylistInput(input, "tx")) }
        assertEquals("tx" to "123456", parseMusicPlaylistInput("123456", "tx"))
        assertNull(parseMusicPlaylistInput("2026 年的 123456"))
    }

    @Test fun domainSuffixesAreNotPlatformHostsAndAccountIdsAreNotPlaylists() {
        listOf(
            "https://noty.qq.com/playlist/123456",
            "https://notkuwo.cn/playlist_detail/123456",
            "https://notkugou.com/special/123456",
            "https://y.qq.com/playlist?userid=123456",
            "https://kuwo.cn/playlist?userid=123456",
            "https://kugou.com/?trackid=123456",
            "https://y.qq.com/song?id=123456",
            "https://www.kugou.com/song?id=123456",
            "https://y.qq.com/playlist/123456x",
            "https://kuwo.cn/playlist_detail/123456789012345678901",
            "https://music.163.com/playlist?id=12345&id=67890",
        ).forEach { assertNull(it, parseMusicPlaylistInput(it)) }
    }

    @Test fun playlistParametersAndFragmentRoutesAreReadOnlyAsCompleteTokens() {
        assertEquals("kw" to "88888", parseMusicPlaylistInput("https://www.kuwo.cn/#/playlist_detail/88888"))
        assertEquals("tx" to "56789", parseMusicPlaylistInput("https://y.qq.com/playlist?userid=123456&id=56789"))
        assertEquals("tx" to "123456", parseMusicPlaylistInput("https://i.y.qq.com/details/playlist.html?id=123456"))
        assertEquals("kg" to "67890", parseMusicPlaylistInput("https://kugou.com/share?specialid=67890"))
        assertEquals("wy" to "54321", parseMusicPlaylistInput("分享 https://music.163.com/playlist?id=54321。"))
        assertNull(parseMusicPlaylistInput("https://y.qq.com/a?next=/playlist/123456"))
    }

    @Test fun lyricsWithSharedTimestampsDoNotRepeatTranslationsOrGrowOnReimport() {
        val original = "[00:02.00]甲\n[00:02.00]乙\n[00:03.00]尾"
        val translation = "[00:02.00]A\n[00:02.00]B"
        val rendered = mergeMusicLyrics(MusicLyrics(original, translation, "[00:02.00]A"), true, true)
        assertEquals("[00:02.00]甲\n[00:02.00]乙\n[00:02.00]A\n[00:02.00]B\n[00:03.00]尾", rendered)
        assertEquals(rendered, mergeMusicLyrics(MusicLyrics(rendered, translation), true, false))
    }

    @Test fun timingHandlesOffsetMultipleStampsAndMalformedNumbers() {
        val input = "[offset:-500]\n[00:02.50][00:04:25]你好\n[00:00.10]\n[00:61.00]invalid"
        assertEquals(listOf(0.0, 2.0, 3.75), parseMusicLrc(input).map { it.seconds })
        val bad = "9".repeat(400)
        val lines = parseMusicLrc("[$bad:12.5]bad\n[00:01.00]ok")
        assertEquals(listOf(MusicLyricLine(1.0, "ok")), lines)
        assertEquals("无时间歌词", mergeMusicLyrics(MusicLyrics("无时间歌词"), true, true))
    }

    @Test fun namesKeepWholeCharactersAndReserveAudioAndLyricsTogether() {
        val title = musicFileName("x".repeat(99) + "😀" + "more")
        assertEquals(title, title.toByteArray().toString(Charsets.UTF_8))
        val names = setOf("歌曲.lrc", "歌曲 (1).flac", "歌曲 (2).lrc")
        assertEquals("歌曲 (3).flac", musicPairedFileName("歌曲.flac", names::contains))
        val visited = mutableListOf<String>()
        val result = musicPairedFileName("歌".repeat(100) + ".flac") {
            visited.add(it)
            visited.size == 2
        }
        assertTrue(visited.all { it.toByteArray().size <= 255 })
        assertTrue(result.endsWith(" (1).flac"))
        assertEquals(result.substringBeforeLast('.') + ".lrc", visited.last())
    }
}
