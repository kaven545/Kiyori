package com.kiyori.feature.token

import com.kiyori.platform.network.isServiceWebsiteUrl
import com.kiyori.platform.network.serviceWebsiteTabMatches

import org.junit.Assert.*
import org.junit.Test

class ServiceWebsitePolicyTest {
    @Test fun `web configuration accepts absolute web URLs and rejects executable local and userinfo URLs`() {
        assertTrue(isServiceWebsiteUrl(" https://platform.example.test/keys "))
        assertTrue(isServiceWebsiteUrl("http://localhost:8080/"))
        listOf("javascript:alert(1)", "file:///data/private", "https://", "relative/path", "https://name:password@example.test/").forEach {
            assertFalse(it, isServiceWebsiteUrl(it))
        }
    }

    @Test fun `tab matching respects origin ports and complete path boundaries`() {
        val target = "https://example.test/api_keys"
        assertTrue(serviceWebsiteTabMatches("https://example.test:443/api_keys?view=all", target))
        assertTrue(serviceWebsiteTabMatches("https://example.test/api_keys/new", target))
        listOf("https://example.test.evil.test/api_keys", "https://evil.test/?https://example.test/api_keys",
            "https://example.test/api_keys_stolen", "http://example.test/api_keys", "https://example.test:8443/api_keys").forEach {
            assertFalse(it, serviceWebsiteTabMatches(it, target))
        }
    }
}
