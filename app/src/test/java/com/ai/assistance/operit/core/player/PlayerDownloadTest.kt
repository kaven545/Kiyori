package com.ai.assistance.operit.core.player

import org.junit.Assert.*
import org.junit.Test
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadEngine
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserDownloadDestination

class PlayerDownloadTest {
    private fun request(uri: String) = PlayerMediaRequest("test", uri, "测试视频", source = PlayerMediaSource.EXTERNAL_INTENT)

    @Test fun localMediaDoesNotPretendToDownload() {
        assertNotNull(playerDownloadUnavailableReason(null))
        assertNotNull(playerDownloadUnavailableReason(request("content://video/1")))
        assertNotNull(playerDownloadUnavailableReason(request("file:///video.mp4")))
    }

    @Test fun onlineSourcesAndHistoryHaveDownloadEntry() {
        assertNull(playerDownloadUnavailableReason(request("https://media.example/video.mp4")))
        assertNull(playerDownloadUnavailableReason(request("https://media.example/video.m3u8").copy(source = PlayerMediaSource.HISTORY_REPLAY)))
    }

    @Test fun previewRestrictionIsPreserved() {
        assertEquals("试看", playerDownloadUnavailableReason(request("https://media.example/preview.mp4").copy(downloadBlockedReason = "试看")))
    }

    @Test fun preservesRequestIdentityAndExtensionlessHlsMime() {
        val headers = linkedMapOf("Referer" to "https://page.example/", "Origin" to "https://page.example")
        val media = request("https://media.example/play?id=1").copy(headers = headers, downloadMimeType = "application/vnd.apple.mpegurl", title = "测试/第一集")
        val pending = createPlayerDownloadRequest(media, PlayerSettings(), BrowserDownloadEngine.SYSTEM)
        assertEquals(media.uri, pending.url)
        assertEquals("测试_第一集.m3u8", pending.fileName)
        assertEquals(media.downloadMimeType, pending.mimeType)
        assertEquals(headers, pending.headers)
        headers.clear()
        assertEquals(2, pending.headers.size)
        assertEquals(BrowserDownloadEngine.SYSTEM, pending.engine)
    }

    @Test fun separateAudioAndSafUseExistingInternalEngine() {
        val media = request("https://a.bilivideo.com/video").copy(externalAudioUri = "https://a.bilivideo.com/audio")
        val pending = createPlayerDownloadRequest(media, PlayerSettings(), BrowserDownloadEngine.SYSTEM)
        assertEquals(BrowserDownloadEngine.INTERNAL, pending.engine)
        assertTrue(pending.fileName.endsWith(".mp4"))
        val tree = createPlayerDownloadRequest(request("https://media.example/video.mp4"),
            PlayerSettings(videoDownloadDirectoryUri = "content://documents/tree/test", videoDownloadDirectoryName = "视频"), BrowserDownloadEngine.SYSTEM)
        assertEquals(BrowserDownloadDestination.DocumentTree("content://documents/tree/test", "视频"), tree.destination)
        assertEquals(BrowserDownloadEngine.INTERNAL, tree.engine)
    }

    @Test fun invalidAndCredentialUrlsAreRejectedBeforeDispatch() {
        listOf("https://", "https://user:password@media.example/video", "blob:https://media.example/id").forEach {
            assertNotNull(playerDownloadUnavailableReason(request(it)))
            assertThrows(IllegalArgumentException::class.java) { createPlayerDownloadRequest(request(it), PlayerSettings(), BrowserDownloadEngine.INTERNAL) }
        }
    }

    @Test fun longChineseNamesKeepExtensionInsideFilesystemByteLimit() {
        val pending = createPlayerDownloadRequest(request("https://media.example/video.mp4").copy(title = "很长的视频标题".repeat(40)), PlayerSettings(), BrowserDownloadEngine.INTERNAL)
        assertTrue(pending.fileName.toByteArray(Charsets.UTF_8).size <= 240)
        assertTrue(pending.fileName.endsWith(".mp4"))
    }

    @Test fun manifestOnlyDashIsNotPresentedAsCompleteVideo() {
        assertNotNull(playerDownloadUnavailableReason(request("https://media.example/video.mpd")))
        assertNotNull(playerDownloadUnavailableReason(request("https://media.example/play").copy(downloadMimeType = "application/dash+xml")))
    }
}
