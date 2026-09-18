package com.ai.assistance.operit.integrations.http

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebResourceMimeTypesTest {
    @Test fun modulesIgnorePlatformMimeTablesAndUrlSuffixes() {
        listOf("main.js", "/assets/main.MJS?v=3/path.css#fragment", "main.cjs#x?file.css").forEach {
            assertEquals("text/javascript", WebResourceMimeTypes.resolve(it))
        }
    }

    @Test fun webResourcesHaveExplicitTypes() {
        val types = mapOf("css" to "text/css", "map" to "application/json", "json" to "application/json",
            "wasm" to "application/wasm", "svg" to "image/svg+xml", "htm" to "text/html")
        types.forEach { (extension, mime) -> assertEquals(mime, WebResourceMimeTypes.resolve("a.$extension")) }
    }

    @Test fun unknownAndExtensionlessResourcesRemainUnresolved() {
        listOf("file", "/folder.js/file", "file.", "file.txt").forEach {
            assertNull(WebResourceMimeTypes.resolve(it))
        }
        assertEquals("txt", WebResourceMimeTypes.extension("file.TXT?x=.js"))
    }
}
