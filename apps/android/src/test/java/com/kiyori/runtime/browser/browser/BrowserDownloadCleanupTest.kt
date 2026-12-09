package com.kiyori.runtime.browser.browser

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import java.io.FileNotFoundException
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class BrowserDownloadCleanupTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun `automatic cleanup is idempotent when installer already removed local apk`() {
        val file = temporaryFolder.newFile("installed.apk")
        file.writeText("fixture")
        deleteBrowserDownloadLocalFile(file, allowMissing = true)
        assertFalse(file.exists())
        deleteBrowserDownloadLocalFile(file, allowMissing = true)
        assertThrows(FileNotFoundException::class.java) {
            deleteBrowserDownloadLocalFile(file, allowMissing = false)
        }
    }

    @Test fun `automatic cleanup preserves an undeletable nonempty target`() {
        val directory = temporaryFolder.newFolder("blocked.apk")
        directory.resolve("preserve").writeText("fixture")
        assertThrows(IOException::class.java) {
            deleteBrowserDownloadLocalFile(directory, allowMissing = true)
        }
        assertTrue(directory.resolve("preserve").exists())
    }

    @Test fun `zero content deletion succeeds only after absence is established`() {
        val resolver = mock<ContentResolver>()
        val context = mock<Context>()
        val uri = mock<Uri>()
        val cursor = mock<Cursor>()
        whenever(context.contentResolver).thenReturn(resolver)
        whenever(resolver.query(eq(uri), any<Array<String>>(), isNull(), isNull(), isNull())).thenReturn(cursor)
        whenever(cursor.moveToFirst()).thenReturn(false)
        deleteBrowserDownloadContentFile(context, uri, allowMissing = true)
        whenever(cursor.moveToFirst()).thenReturn(true)
        assertThrows(IllegalArgumentException::class.java) {
            deleteBrowserDownloadContentFile(context, uri, allowMissing = true)
        }
        whenever(resolver.query(eq(uri), any<Array<String>>(), isNull(), isNull(), isNull()))
            .thenThrow(SecurityException("permission revoked"))
        assertThrows(SecurityException::class.java) {
            deleteBrowserDownloadContentFile(context, uri, allowMissing = true)
        }
    }

    @Test fun `unknown provider result cannot erase task and strict deletion rejects missing content`() {
        val resolver = mock<ContentResolver>()
        val context = mock<Context>()
        val uri = mock<Uri>()
        whenever(context.contentResolver).thenReturn(resolver)
        assertThrows(IOException::class.java) { deleteBrowserDownloadContentFile(context, uri, true) }
        assertThrows(IllegalArgumentException::class.java) { deleteBrowserDownloadContentFile(context, uri, false) }
    }
}
