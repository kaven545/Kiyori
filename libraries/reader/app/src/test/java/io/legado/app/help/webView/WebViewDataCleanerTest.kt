package io.legado.app.help.webView

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.io.IOException
import io.legado.app.embedded.clearReaderWebViewDirectory

class WebViewDataCleanerTest {

    private lateinit var testDirectory: File

    @Before
    fun setUp() {
        testDirectory = Files.createTempDirectory("webview-data-cleaner").toFile()
    }

    @After
    fun tearDown() {
        testDirectory.deleteRecursively()
    }

    @Test
    fun clearDataDirectories_clearsOnlyReaderDataAndPreservesProcessLocks() {
        val hostCookie = File(testDirectory, "app_webview/Default/Cookies").apply { createFileWithParents() }
        val webViewDirectory = File(testDirectory, "app_webview_kiyori_reader").apply {
            File(this, "Default/Local Storage/data").createFileWithParents()
            File(this, "webview_data.lock").createFileWithParents()
        }
        val huaweiWebViewDirectory = File(testDirectory, "app_hws_webview_kiyori_reader").apply {
            File(this, "Default/Cookies").createFileWithParents()
        }

        clearReaderWebViewDirectory(webViewDirectory.toPath())
        clearReaderWebViewDirectory(huaweiWebViewDirectory.toPath())
        assertTrue(webViewDirectory.isDirectory)
        assertEquals(listOf("webview_data.lock"), webViewDirectory.listFiles()!!.map { it.name })
        assertTrue(huaweiWebViewDirectory.listFiles().isNullOrEmpty())
        assertTrue(hostCookie.exists())
    }

    @Test
    fun clearDataDirectories_acceptsAlreadyEmptyDirectories() {
        val webViewDirectory = File(testDirectory, "app_webview_kiyori_reader").apply { mkdirs() }
        val huaweiWebViewDirectory = File(testDirectory, "app_hws_webview_kiyori_reader")

        clearReaderWebViewDirectory(webViewDirectory.toPath())
        clearReaderWebViewDirectory(huaweiWebViewDirectory.toPath())
        assertTrue(webViewDirectory.isDirectory)
        assertFalse(huaweiWebViewDirectory.exists())
    }

    @Test
    fun clearDataDirectories_reportsInvalidDataRootInsteadOfDeletingAFile() {
        val invalidRoot = File(testDirectory, "app_hws_webview_kiyori_reader").apply { writeText("not a directory") }
        assertThrows(IOException::class.java) { clearReaderWebViewDirectory(invalidRoot.toPath()) }
        assertEquals("not a directory", invalidRoot.readText())
    }

    private fun File.createFileWithParents() {
        parentFile?.mkdirs()
        createNewFile()
    }
}
