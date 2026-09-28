package com.ai.assistance.operit.core.tools.defaultTool.websession.browser

import com.ai.assistance.operit.core.player.MusicDownloadOptions
import com.ai.assistance.operit.core.player.MusicTrack
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MusicDownloadTaskPersistenceTest {
    private fun task() = BrowserDownloadTaskRecord(
        id = "task", sessionId = "kiyori.music", type = BROWSER_DOWNLOAD_TYPE_HTTP,
        sourceUrl = "https://example.test/song.mp3", destinationPath = "/test/song.mp3", fileName = "song.mp3",
        headers = emptyMap(), createdAt = 1, updatedAt = 2, mimeType = "audio/mpeg",
        status = BrowserDownloadStatus.FAILED, totalBytes = 100, downloadedBytes = 100,
        speedBytesPerSecond = 0, supportsResume = false, threadCount = 1,
        errorMessage = "附加信息失败", completedAt = null,
    )

    @Test fun `music metadata and completed payload survive process restart for local retry`() {
        val options = MusicDownloadOptions.capture(MusicTrack("1", "wy", "song"), JSONObject())
        val source = task().copy(musicOptions = options.json().toString(), musicPayloadReady = true,
            musicLyricLocation = "content://example/lyrics", musicProcessing = true, targetDirectoryUri = "content://example/tree")
        val restored = BrowserDownloadTaskRecord.fromJson(source.toJson())
        assertEquals(options, MusicDownloadOptions.fromJson(JSONObject(restored.musicOptions!!)))
        assertTrue(restored.musicPayloadReady)
        assertEquals(source.musicLyricLocation, restored.musicLyricLocation)
        assertEquals(source.targetDirectoryUri, restored.targetDirectoryUri)
        assertFalse(restored.musicProcessing)
        assertEquals(BrowserDownloadStatus.FAILED, restored.status)
    }

    @Test fun `legacy nonmusic task has no music postprocessing`() {
        val json = task().toJson().apply {
            remove("music_options"); remove("music_lyric_location"); remove("music_payload_ready")
        }
        val restored = BrowserDownloadTaskRecord.fromJson(json)
        assertNull(restored.musicOptions)
        assertNull(restored.musicLyricLocation)
        assertFalse(restored.musicPayloadReady)
    }
}
