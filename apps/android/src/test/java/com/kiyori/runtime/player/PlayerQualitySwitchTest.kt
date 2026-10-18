package com.kiyori.runtime.player

import org.junit.Assert.*
import org.junit.Test

class PlayerQualitySwitchTest {
    private val original = PlayerMediaRequest("current", "https://video.example/high.mp4", "视频",
        source = PlayerMediaSource.BILIBILI, bilibiliCid = 1,
        qualityOptions = listOf(PlayerQualityOption(80, "1080P"), PlayerQualityOption(64, "720P")), selectedQuality = 80)

    @Test fun lowerQualityKeepsMediaIdentityAndCanSwitchBackToHighQuality() {
        val resolved = original.copy(requestId = "parsed", uri = "https://video.example/low.mp4", selectedQuality = 64,
            qualityOptions = listOf(PlayerQualityOption(64, "720P")))
        val replacement = playerQualityReplacement(original, resolved, 64)
        assertEquals("current", replacement.requestId)
        assertEquals(resolved.uri, replacement.uri)
        assertEquals(listOf(80, 64), replacement.qualityOptions.map { it.id })
    }

    @Test fun differentEpisodeOrUnrequestedDowngradeIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { playerQualityReplacement(original, original.copy(bilibiliCid = 2), 80) }
        assertThrows(IllegalArgumentException::class.java) { playerQualityReplacement(original, original.copy(selectedQuality = 64), 80) }
    }

    @Test fun commitUsesLatestPositionAndHonorsSeekInFlight() {
        val current = PlayerSessionState(positionSeconds = 125.75)
        assertEquals(125.75, playerQualityStartPosition(current), 0.0)
        assertEquals(200.5, playerQualityStartPosition(current.copy(pendingSeekTargetSeconds = 200.5)), 0.0)
    }
}
