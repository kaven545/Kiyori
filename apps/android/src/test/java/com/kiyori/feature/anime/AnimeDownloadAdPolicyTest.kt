package com.kiyori.feature.anime

import com.kiyori.runtime.browser.browser.filterBrowserM3u8Ads
import org.junit.Assert.*
import org.junit.Test

class AnimeDownloadAdPolicyTest {
    @Test fun filteringCannotSilentlyUseRemoteOnlyDownloadMode() = kotlinx.coroutines.runBlocking {
        val root = java.nio.file.Files.createTempDirectory("anime-hls-mode").toFile()
        val transport = org.mockito.Mockito.mock(com.kiyori.runtime.browser.browser.BrowserDownloadTransport::class.java)
        try {
            val failure = runCatching { com.kiyori.runtime.browser.browser.downloadBrowserM3u8("https://fixture.test/video.m3u8",emptyMap(),transport,false,4,java.io.File(root,"video.m3u8"),java.io.File(root,"files"),filterAds=true) }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException); assertTrue(failure!!.message!!.contains("完整离线包装"))
            org.mockito.Mockito.verifyNoInteractions(transport)
        } finally { root.deleteRecursively() }
    }
    @Test fun removesShortGroupsAndKeepsOriginalEncryptionSequenceAndExplicitByteRanges() {
        val source = """#EXTM3U
#EXT-X-TARGETDURATION:100
#EXT-X-MEDIA-SEQUENCE:100
#EXT-X-KEY:METHOD=AES-128,URI="key.bin"
#EXTINF:5,
#EXT-X-BYTERANGE:10@0
media.ts
#EXT-X-DISCONTINUITY
#EXTINF:100,
#EXT-X-BYTERANGE:100
media.ts
#EXTINF:100,
#EXT-X-BYTERANGE:100
media.ts
#EXT-X-DISCONTINUITY
#EXTINF:5,
ad.ts
#EXT-X-ENDLIST
"""
        val result = filterBrowserM3u8Ads(source)
        assertFalse(result.contains("ad.ts")); assertFalse(result.contains("#EXTINF:5,"))
        assertTrue(result.contains("#EXT-X-BYTERANGE:100@10")); assertTrue(result.contains("#EXT-X-BYTERANGE:100@110"))
        assertTrue(result.contains("IV=0x00000000000000000000000000000065")); assertTrue(result.contains("IV=0x00000000000000000000000000000066"))
        assertTrue(result.contains("#EXT-X-TARGETDURATION:100"))
    }
    @Test fun neverChangesSingleGroupAndRejectsLiveOrTruncatedPlaylists() {
        val simple = "#EXTM3U\n#EXTINF:10,\nmain.ts\n#EXT-X-ENDLIST\n"
        assertEquals(simple,filterBrowserM3u8Ads(simple))
        assertThrows(IllegalArgumentException::class.java) { filterBrowserM3u8Ads(simple.replace("#EXT-X-ENDLIST","")) }
        assertThrows(IllegalArgumentException::class.java) { filterBrowserM3u8Ads("#EXTM3U\n#EXTINF:1,\n#EXT-X-ENDLIST\n") }
    }
    @Test fun keepsEqualLongestGroupsAndNewDiscontinuityBetweenRetainedGroups() {
        val source = "#EXTM3U\n#EXTINF:100,\na.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:2,\nad.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:100,\nb.ts\n#EXT-X-ENDLIST\n"
        val result = filterBrowserM3u8Ads(source)
        assertTrue(result.contains("a.ts")); assertTrue(result.contains("b.ts")); assertFalse(result.contains("ad.ts"))
        assertEquals(1,result.lineSequence().count { it == "#EXT-X-DISCONTINUITY" })
    }
}
