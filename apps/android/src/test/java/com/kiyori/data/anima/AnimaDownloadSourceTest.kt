package com.kiyori.data.anima

import org.junit.Assert.*
import org.junit.Test

class AnimaDownloadSourceTest {
    @Test fun sourceIsADirectoryAndEachArchiveKeepsItsFrozenIdentity() {
        val root = "https://mirror.example/models///"
        assertEquals("https://mirror.example/models", AnimaDownloadSource.normalize(" $root "))
        assertEquals("https://mirror.example/models/anima-turbo11-mt6991-512-r2.anima.zip",
            AnimaDownloadSource.archiveUrl(root, AnimaModelCatalog.turbo512))
        assertEquals("https://mirror.example/models/anima-base10-turbolora02-mt6991-512-r2.anima.zip",
            AnimaDownloadSource.archiveUrl(root, AnimaModelCatalog.baseTurboLora512))
    }

    @Test fun credentialsQueriesTraversalAndInvalidNetworkAddressesAreNeverPersistable() {
        listOf("http://example.com/models", "https://user:pass@example.com/models", "https://example.com/models?token=secret",
            "https://example.com/models#token", "file:///models", "https:///models", "https://example.com:0/models",
            "https://example.com:99999/models", "https://example.com/a/../models", "https://example.com/%2e%2e/models",
            "https://example.com/a%2fb", "https://example.com/a%5cb").forEach { url ->
            try { AnimaDownloadSource.normalize(url); fail("Should reject source") }
            catch (expected: IllegalArgumentException) { assertEquals("ANIMA_SOURCE_INVALID", expected.message) }
        }
    }

    @Test fun referenceFormatIsIdentifiedWithoutBlockingOtherRepositoriesOnModelScope() {
        assertTrue(AnimaDownloadSource.isReferenceDirectory(AnimaDownloadSource.DEFAULT + "/"))
        assertTrue(AnimaDownloadSource.isReferenceDirectory(AnimaDownloadSource.DEFAULT.replace("www.modelscope.cn", "modelscope.cn")))
        assertFalse(AnimaDownloadSource.isReferenceDirectory("https://www.modelscope.cn/models/other/project/resolve/master/models"))
        assertFalse(AnimaDownloadSource.isReferenceDirectory("https://mirror.example/models"))
        assertFalse(AnimaDownloadSource.isReferenceDirectory(AnimaDownloadSource.DEFAULT + "-copy"))
    }
}
