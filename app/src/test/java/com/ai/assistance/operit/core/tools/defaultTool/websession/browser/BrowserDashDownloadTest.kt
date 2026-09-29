package com.ai.assistance.operit.core.tools.defaultTool.websession.browser

import org.junit.Assert.*
import org.junit.Test

class BrowserDashDownloadTest {
    @Test fun companionAndCompletedPrimarySurviveRestoreWithoutCredentials() {
        val task = BrowserDownloadTaskRecord("id", "bilibili:1", BROWSER_DOWNLOAD_TYPE_HTTP,
            "https://a.bilivideo.com/v", "/test/v.mp4", fileName = "v.mp4", headers = mapOf("Referer" to "https://www.bilibili.com/"),
            createdAt = 1, updatedAt = 2, mimeType = "video/mp4", status = BrowserDownloadStatus.FAILED,
            totalBytes = 100, downloadedBytes = 100, speedBytesPerSecond = 0, supportsResume = false, threadCount = 1,
            errorMessage = null, completedAt = null, companionAudioUrl = "https://a.bilivideo.com/a", mediaPayloadReady = true)
        val restored = BrowserDownloadTaskRecord.fromJson(task.toJson())
        assertEquals(task.companionAudioUrl, restored.companionAudioUrl)
        assertTrue(restored.mediaPayloadReady)
        assertFalse(restored.headers.keys.any { it.equals("Cookie", true) })
        val legacy = BrowserDownloadTaskRecord.fromJson(task.toJson().apply { remove("companion_audio_url"); remove("media_payload_ready") })
        assertNull(legacy.companionAudioUrl); assertFalse(legacy.mediaPayloadReady)
    }
    @Test fun ffmpegUsesTwoLocalInputsExplicitMapsAndStreamCopy() {
        val args = browserDashMuxArguments("/test/a b;v", "/test/a,a", "/test/out.mp4")
        assertEquals(2, args.count { it == "-i" })
        assertTrue(args.contains("/test/a b;v")); assertTrue(args.contains("/test/a,a"))
        assertTrue(args.contains("0:v:0")); assertTrue(args.contains("1:a:0"))
        assertEquals("copy", args[args.indexOf("-c") + 1]); assertEquals("/test/out.mp4", args.last())
    }
}
