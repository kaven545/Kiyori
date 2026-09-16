package com.kiyori.platform.storage

import org.junit.Assert.*
import org.junit.Test

class KiyoriExportPreferencesTest {
    private val downloads = "/storage/emulated/0/Download"
    @Test fun `default and unicode nested absolute directories are retained`() {
        assertEquals("$downloads/Kiyori/exports", KiyoriExportPreferences.normalize("", downloads))
        assertEquals("$downloads/我的导出/文件", KiyoriExportPreferences.normalize("$downloads/我的导出/文件/", downloads))
    }
    @Test fun `collection root traversal and reserved names are rejected`() {
        listOf(downloads, "$downloads/../elsewhere", "$downloads/./files", "relative", "/data/private",
            "$downloads/a\\b", "$downloads/a\nb", "${downloads}2/files").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { KiyoriExportPreferences.normalize(it, downloads) }
        }
    }
}
