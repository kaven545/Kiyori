package com.kiyori.feature.toolbox.music

import com.kiyori.runtime.browser.browser.BrowserDownloadStatus
import com.kiyori.runtime.browser.browser.BrowserDownloadTaskRecord
import com.kiyori.runtime.player.MusicLocalDetails
import com.kiyori.runtime.player.MusicLocalMetadataCache
import com.kiyori.runtime.player.MusicLyricLine
import com.kiyori.runtime.player.MusicTrack
import com.kiyori.runtime.player.PlayerPresentation
import com.kiyori.runtime.player.PlayerRuntimeState
import com.kiyori.runtime.player.PlayerSessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicRefactorTest {
    @Test
    fun lyricFadeUsesActualViewportWithLeadingPadding() {
        assertEquals(0f, lyricEdgeAlpha(-205f, -200, 200, 50f), 0f)
        assertEquals(0.5f, lyricEdgeAlpha(-175f, -200, 200, 50f), 0.001f)
        assertEquals(1f, lyricEdgeAlpha(0f, -200, 200, 50f), 0f)
        assertEquals(0.5f, lyricEdgeAlpha(175f, -200, 200, 50f), 0.001f)
        assertEquals(0f, lyricEdgeAlpha(200f, -200, 200, 50f), 0f)
        assertEquals(1f, lyricEdgeAlpha(0f, -14, 14, 50f), 0f)
    }


    @Test
    fun `projectLowFreqPlaybackState stays equal across positionSeconds updates and changes on state transitions`() {
        val base = PlayerSessionState(
            runtimeState = PlayerRuntimeState.ACTIVE,
            presentation = PlayerPresentation.AUDIO_ONLY,
            paused = false,
            buffering = false,
            positionSeconds = 10.0,
            durationSeconds = 240.0,
            speed = 1.0,
        )
        val at10 = projectLowFreqPlaybackState(base)
        val at45 = projectLowFreqPlaybackState(base.copy(positionSeconds = 45.75))
        assertEquals("Progress ticks must not change low-frequency playback state", at10, at45)
        assertEquals(at10.hashCode(), at45.hashCode())

        val paused = projectLowFreqPlaybackState(base.copy(paused = true))
        assertNotEquals(at10, paused)

        val fast = projectLowFreqPlaybackState(base.copy(speed = 1.5))
        assertNotEquals(at10, fast)
    }

    @Test
    fun `findMatchedLyricLine supports exact hits and 150ms drift tolerance`() {
        val map = mapOf(
            12.00 to MusicLyricLine(12.00, "第一句翻译"),
            25.50 to MusicLyricLine(25.50, "第二句翻译"),
        )

        assertEquals("第一句翻译", findMatchedLyricLine(map, 12.00)?.text)
        assertEquals("第一句翻译", findMatchedLyricLine(map, 12.12)?.text)
        assertEquals("第二句翻译", findMatchedLyricLine(map, 25.38)?.text)
        assertNull(findMatchedLyricLine(map, 12.25))
        assertNull(findMatchedLyricLine(emptyMap(), 12.00))
    }

    @Test
    fun `observeMusicDownloadTasks filters session coalesces sub-percent ticks and emits status immediately`() = runBlocking {
        fun task(
            id: String,
            sessionId: String,
            status: BrowserDownloadStatus,
            downloaded: Long,
            total: Long,
            speed: Long = 0L,
        ) = BrowserDownloadTaskRecord(
            id = id,
            sessionId = sessionId,
            type = "http",
            sourceUrl = "https://example.com/$id.mp3",
            destinationPath = "/tmp/$id.mp3",
            fileName = "$id.mp3",
            headers = emptyMap(),
            createdAt = 1_000L,
            updatedAt = 1_000L,
            mimeType = "audio/mpeg",
            status = status,
            downloadedBytes = downloaded,
            totalBytes = total,
            speedBytesPerSecond = speed,
            supportsResume = true,
            threadCount = 1,
            errorMessage = null,
            completedAt = null,
        )

        val source = MutableStateFlow(
            listOf(
                task("web1", "browser", BrowserDownloadStatus.DOWNLOADING, 100, 1000),
                task("m1", "kiyori.music", BrowserDownloadStatus.DOWNLOADING, 10_000, 1_000_000, speed = 100_000),
            ),
        )
        val emitted = mutableListOf<List<BrowserDownloadTaskRecord>>()
        val job = launch {
            observeMusicDownloadTasks(source).take(3).toList(emitted)
        }
        kotlinx.coroutines.yield()

        // 1) 同一个 1% 桶内微小字节变化 + 无关浏览器任务变化 -> 不应重复发射
        source.value = listOf(
            task("web1", "browser", BrowserDownloadStatus.DOWNLOADING, 500, 1000),
            task("m1", "kiyori.music", BrowserDownloadStatus.DOWNLOADING, 12_000, 1_000_000, speed = 102_000),
        )
        kotlinx.coroutines.yield()

        // 2) 跨越 1% 桶 -> 触发第 2 次发射
        source.value = listOf(
            task("m1", "kiyori.music", BrowserDownloadStatus.DOWNLOADING, 25_000, 1_000_000, speed = 102_000),
        )
        kotlinx.coroutines.yield()

        // 3) 状态切换为 COMPLETED -> 立即触发第 3 次发射
        source.value = listOf(
            task("m1", "kiyori.music", BrowserDownloadStatus.COMPLETED, 1_000_000, 1_000_000, speed = 0),
        )
        job.join()

        assertEquals(3, emitted.size)
        assertEquals(1, emitted[0].size)
        assertEquals("m1", emitted[0].single().id)
        assertEquals(25_000L, emitted[1].single().downloadedBytes)
        assertEquals(BrowserDownloadStatus.COMPLETED, emitted[2].single().status)
    }

    @Test
    fun `MusicLocalMetadataCache reuses matching stamp invalidates on file change and enforces LRU cap`() {
        val cache = MusicLocalMetadataCache(maxTagEntries = 2, maxArtworkEntries = 2)
        val t1 = MusicLocalDetails(MusicTrack("1", "local", "Song 1", localUri = "file:///a.mp3"))
        val t2 = MusicLocalDetails(MusicTrack("2", "local", "Song 2", localUri = "file:///b.mp3"))
        val t3 = MusicLocalDetails(MusicTrack("3", "local", "Song 3", localUri = "file:///c.mp3"))

        cache.putTags("k1", "100:1", t1)
        assertEquals(t1, cache.getTags("k1", "100:1"))
        // 文件变更 -> 立即失效
        assertNull(cache.getTags("k1", "100:2"))
        assertEquals(0, cache.tagCount())

        // LRU 淘汰
        cache.putTags("k1", "100:2", t1)
        cache.putTags("k2", "200:2", t2)
        assertEquals(t1, cache.getTags("k1", "100:2")) // 刷新 k1
        cache.putTags("k3", "300:2", t3)
        assertEquals(2, cache.tagCount())
        assertEquals(t1, cache.getTags("k1", "100:2"))
        assertNull(cache.getTags("k2", "200:2"))
        assertEquals(t3, cache.getTags("k3", "300:2"))

        // 封面缓存验证
        cache.putArtwork("u1", "s1", "file:///cache/a.image")
        assertEquals("file:///cache/a.image", cache.getArtwork("u1", "s1"))
        assertNull(cache.getArtwork("u1", "s2"))
    }
}
