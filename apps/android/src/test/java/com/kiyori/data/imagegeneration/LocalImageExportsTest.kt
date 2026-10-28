package com.kiyori.data.imagegeneration

import android.app.Application
import android.content.*
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class LocalImageExportsTest {
    @get:Rule val temp = TemporaryFolder()
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun source() = temp.newFile().apply { writeBytes(ByteArray(300_000) { (it % 251).toByte() }) }

    @Test fun documentCopyPreservesEveryByteAndCancellationIsObserved() {
        val source = source(); val original = source.readBytes()
        val uri = Uri.parse("content://test.image.export/document/new")
        val output = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStreamSupplier(uri) { output }
        LocalImageExports.write(context, source, uri)
        assertArrayEquals(original, output.toByteArray())
        assertArrayEquals(original, source.readBytes())
        assertThrows(CancellationException::class.java) { LocalImageExports.write(context, source, uri) { true } }
        assertArrayEquals(original, source.readBytes())
    }

    @Test fun galleryPublishesOnlyCompleteDataAndRemovesCancelledOrFailedRows() {
        val provider = GalleryProvider().apply { attachInfo(context, ProviderInfo().apply { authority = "media" }) }
        ShadowContentResolver.registerProviderInternal("media", provider)
        val source = source()
        LocalImageExports.saveToGallery(context, source, "first")
        assertArrayEquals(source.readBytes(), provider.output.toByteArray())
        assertEquals(1, provider.published); assertEquals(0, provider.deleted)
        assertEquals(1, provider.inserted?.getAsInteger(MediaStore.Images.Media.IS_PENDING) ?: -1)
        assertEquals("Pictures/Kiyori", provider.inserted?.getAsString(MediaStore.Images.Media.RELATIVE_PATH))
        assertThrows(CancellationException::class.java) { LocalImageExports.saveToGallery(context, source, "cancelled") { true } }
        assertEquals(1, provider.published); assertEquals(1, provider.deleted)
        provider.failPublish = true
        assertThrows(IllegalArgumentException::class.java) { LocalImageExports.saveToGallery(context, source, "failed") }
        assertEquals(1, provider.published); assertEquals(2, provider.deleted)
        assertTrue(source.isFile)
    }

    private inner class GalleryProvider : ContentProvider() {
        var inserted: ContentValues? = null
        var output = ByteArrayOutputStream()
        var published = 0
        var deleted = 0
        var failPublish = false
        override fun onCreate() = true
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            inserted = ContentValues(values); output = ByteArrayOutputStream()
            val target = Uri.parse("content://media/external/images/media/${System.nanoTime()}")
            shadowOf(this@LocalImageExportsTest.context.contentResolver).registerOutputStreamSupplier(target) { output }
            return target
        }
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            assertEquals(0, values?.getAsInteger(MediaStore.Images.Media.IS_PENDING) ?: -1)
            if (failPublish) return 0
            published++; return 1
        }
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int { deleted++; return 1 }
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun getType(uri: Uri) = "image/png"
    }
}
