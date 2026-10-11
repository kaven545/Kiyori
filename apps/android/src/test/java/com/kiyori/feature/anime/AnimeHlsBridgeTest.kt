package com.kiyori.feature.anime

import com.ai.assistance.operit.core.player.runtime.PlayerMediaStreamBridge
import com.kiyori.runtime.browser.browser.filterBrowserM3u8Ads
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import java.net.SocketAddress
import java.net.URL
import org.junit.Assert.*
import org.junit.Test

class AnimeHlsBridgeTest {
    @Test fun originalBridgeKeepsStandardQuotedKeyAndMapUris() {
        val server = MockWebServer(); server.start()
        val route = object : ProxySelector() {
            override fun select(uri: URI?) = listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI?,address: SocketAddress?,error: java.io.IOException?) = Unit
        }
        val bridge = PlayerMediaStreamBridge(server.url("/video.m3u8").toString(),emptyMap(),route,diagnostic = { _,_ -> })
        try {
            server.enqueue(MockResponse().setHeader("Content-Type","application/vnd.apple.mpegurl").setBody("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:100,\nmain.ts\n#EXT-X-ENDLIST\n"))
            val manifest = URL(bridge.start()).readText()
            assertFalse(manifest.contains("\\\""))
            val uris = Regex("URI=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList()
            assertEquals(2,uris.size)
            server.enqueue(MockResponse().setBody("key")); server.enqueue(MockResponse().setBody("init"))
            assertEquals("key",URL(uris[0]).readText()); assertEquals("init",URL(uris[1]).readText())
            assertEquals("/video.m3u8",server.takeRequest().path)
            assertEquals("/key.bin",server.takeRequest().path); assertEquals("/init.mp4",server.takeRequest().path)
        } finally { bridge.close(); server.shutdown() }
    }
    @Test fun originalBridgeFiltersManifestAndServesRetainedSegmentThroughSameRoute() {
        val server = MockWebServer(); server.start()
        val route = object : ProxySelector() {
            override fun select(uri: URI?) = listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI?,address: SocketAddress?,error: java.io.IOException?) = Unit
        }
        val bridge = PlayerMediaStreamBridge(server.url("/video.m3u8").toString(),emptyMap(),route,hlsManifestTransform = ::filterBrowserM3u8Ads,diagnostic = { _,_ -> })
        try {
            server.enqueue(MockResponse().setHeader("Content-Type","application/vnd.apple.mpegurl").setBody("#EXTM3U\n#EXT-X-TARGETDURATION:100\n#EXTINF:2,\nad.ts\n#EXT-X-DISCONTINUITY\n#EXTINF:100,\nmain.ts\n#EXT-X-ENDLIST\n"))
            val manifest = URL(bridge.start()).readText()
            assertFalse(manifest.contains("#EXTINF:2,")); assertTrue(manifest.contains("#EXTINF:100,"))
            assertFalse(manifest.contains("ad.ts")); assertFalse(manifest.contains(server.hostName+":"+server.port))
            server.enqueue(MockResponse().setBody("retained-video"))
            val resource = manifest.lineSequence().first { it.startsWith("http://") }
            assertEquals("retained-video",URL(resource).readText())
            assertEquals("/video.m3u8",server.takeRequest().path); assertEquals("/main.ts",server.takeRequest().path)
        } finally { bridge.close(); server.shutdown() }
    }
}
