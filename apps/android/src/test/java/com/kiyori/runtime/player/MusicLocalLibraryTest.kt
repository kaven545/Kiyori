package com.kiyori.runtime.player

import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*
import com.kiyori.runtime.browser.browser.*
import com.kiyori.runtime.browser.browser.BROWSER_DOWNLOAD_TYPE_HTTP
import com.kiyori.runtime.browser.browser.BrowserDownloadStatus
import com.kiyori.runtime.browser.browser.BrowserDownloadTaskRecord
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicLocalLibraryTest {
    private val online = MusicTrack("42", "wy", "歌曲 (Live)", "歌手", "专辑", "https://example.test/cover", 210.0)
    private fun task() = BrowserDownloadTaskRecord(
        id = "task", sessionId = "kiyori.music", type = BROWSER_DOWNLOAD_TYPE_HTTP,
        sourceUrl = "https://example.test/audio", destinationPath = "/Download/歌曲 (1).mp3", fileName = "歌曲 (1).mp3",
        headers = emptyMap(), createdAt = 1, updatedAt = 2, mimeType = "audio/mpeg",
        status = BrowserDownloadStatus.COMPLETED, totalBytes = 100, downloadedBytes = 100,
        speedBytesPerSecond = 0, supportsResume = false, threadCount = 1, errorMessage = null, completedAt = 2,
        musicOptions = MusicDownloadOptions.capture(online, JSONObject().put("download.tags", false)).json().toString(),
    )

    @Test fun `encoded file URI and raw path identify the same download`() {
        val task = task()
        val index = musicCompletedDownloads(listOf(task))
        assertEquals(online, index[musicLocationKey("file:///Download/歌曲%20(1).mp3")])
        assertEquals(musicLocationKey(task.destinationPath), musicLocationKey(musicDownloadLocation(task)!!))
        assertEquals(musicLocationKey("file:/Download/a.mp3"), musicLocationKey("file:///Download/a.mp3"))
    }
    @Test fun `same filename in another directory and different case never match`() {
        val index = musicCompletedDownloads(listOf(task()))
        assertNull(index[musicLocationKey("/Other/歌曲 (1).mp3")])
        assertNull(index[musicLocationKey("/download/歌曲 (1).mp3")])
    }
    @Test fun `only completed music tasks contribute associations`() {
        assertTrue(musicCompletedDownloads(listOf(task().copy(status = BrowserDownloadStatus.FAILED),
            task().copy(musicOptions = null), task().copy(musicOptions = "broken"))).isEmpty())
    }
    @Test fun `SAF final URI excludes stale staging path`() {
        val task = task().copy(destinationUri = "content://provider/document/audio%3A42")
        val index = musicCompletedDownloads(listOf(task))
        assertEquals(online, index[musicLocationKey(task.destinationUri!!)])
        assertNull(index[musicLocationKey(task.destinationPath)])
    }
    @Test fun `exact download metadata does not depend on tags or naming pattern`() {
        val task = task()
        val raw = musicLocalFile(musicDownloadLocation(task)!!, "arbitrary-name.mp3")
        val result = projectDownloadedMusic(raw, musicDownloadTrack(task)!!)
        assertEquals(online.title, result.title); assertEquals(online.artist, result.artist)
        assertEquals(online.album, result.album); assertEquals(online.cover, result.cover)
        assertEquals(raw.key, result.key); assertEquals(raw.localUri, result.localUri)
        assertEquals("local", result.source)
        assertEquals(raw, MusicTrack.fromJson(JSONObject(result.info).getJSONObject("localBase")))
    }
    @Test fun `embedded cover and measured duration take priority over remote metadata`() {
        val raw = musicLocalFile("file:///music.mp3", "music.mp3").copy(cover = "file:///art", duration = 209.2)
        val result = projectDownloadedMusic(raw, online)
        assertEquals(raw.cover, result.cover); assertEquals(raw.duration, result.duration, 0.001)
    }
    @Test fun `repeated projection keeps original local base without recursive nesting`() {
        val raw = musicLocalFile("file:///music.mp3", "music.mp3")
        val once = projectDownloadedMusic(raw, online)
        assertEquals(once, projectDownloadedMusic(once, online))
    }
    @Test fun `newest completed record wins at same exact location`() {
        val newer = task().copy(completedAt = 5, musicOptions = MusicDownloadOptions.capture(online.copy(id = "99"), JSONObject()).json().toString())
        assertEquals("99", musicCompletedDownloads(listOf(newer, task())).values.single().id)
    }
    @Test fun `search covers artist album title and decoded filename`() {
        val track = online.copy(localUri = "file:///Downloaded/original%20filename.mp3")
        listOf("歌手", "专辑", "live", "original filename", "  ").forEach { assertTrue(musicLocalSearch(track, it)) }
        assertFalse(musicLocalSearch(track, "unrelated"))
    }
}
