package com.kiyori.feature.documents

import android.app.Application
import android.content.pm.ProviderInfo
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class ReaderDocumentProviderTest {
    @Test fun sourceAndEditorHaveSeparateReadOnlyUris() {
        val app = RuntimeEnvironment.getApplication()
        val provider = ReaderDocumentProvider()
        provider.attachInfo(app, ProviderInfo().apply {
            packageName = app.packageName
            authority = app.packageName + ".reader.documents"
            exported = false
            grantUriPermissions = false
        })
        val originalBytes = byteArrayOf(0x41, 0x0d, 0x0a)
        val original = File(app.cacheDir, "test.snapshot").apply { writeBytes(originalBytes) }
        val document = WorkspaceDocument(
            "editor", "小说.txt", "/private/source.txt", "android", DocumentKind.TEXT,
            original, DocumentContent(emptyList(), ""), text = "编辑内容", savedText = "已导出的副本",
        )
        val source = prepareReaderDocument(app, document, ReaderDocumentVersion.SOURCE) {}
        val reopened = prepareReaderDocument(app, document.copy(id = "other"), ReaderDocumentVersion.SOURCE) {}
        val editor = prepareReaderDocument(app, document, ReaderDocumentVersion.EDITOR) {}
        assertEquals(source, reopened)
        assertNotEquals(source.uri, editor.uri)
        assertEquals("text/plain", provider.getType(source.uri))
        assertTrue(source.uri.pathSegments.last().matches(Regex("[a-f0-9]{64}\\.txt")))
        provider.query(source.uri, arrayOf(OpenableColumns.DISPLAY_NAME, Document.COLUMN_LAST_MODIFIED),
            null, null, null).use {
            assertTrue(it.moveToFirst())
            assertEquals("小说.txt", it.getString(0))
            assertTrue(it.getLong(1) > 0)
        }
        fun bytes(address: ReaderDocumentSource): ByteArray =
            ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(address.uri, "r")).use { it.readBytes() }
        assertArrayEquals(originalBytes, bytes(source))
        assertEquals("编辑内容", bytes(editor).toString(Charsets.UTF_8))
        assertThrows(FileNotFoundException::class.java) { provider.openFile(editor.uri, "rw") }
        assertThrows(FileNotFoundException::class.java) {
            provider.openFile(source.uri.buildUpon().appendQueryParameter("name", "other").build(), "r")
        }
    }
}
