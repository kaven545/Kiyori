package io.legado.app.utils

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import io.legado.app.support.ReaderRobolectricTestRunner

/** 通过真实 ContentResolver 验证发布/回收，不以 Boolean stub 替代相册写入协议。 */
@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ImageSaveUtilsTest {
    private lateinit var provider: GalleryProvider

    @Before fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        // AppConst 的真实签名判断要求已安装 APK；普通 Application 沙箱需显式提供签名夹具。
        @Suppress("DEPRECATION")
        val packageInfo = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_SIGNATURES).apply {
            signatures = arrayOf(Signature(byteArrayOf(1, 2, 3)))
        }
        shadowOf(app.packageManager).installPackage(packageInfo)
        provider = GalleryProvider().apply {
            output = File.createTempFile("gallery-save-", ".jpg", app.cacheDir)
            attachInfo(app, ProviderInfo().apply { authority = MediaStore.AUTHORITY; exported = false })
        }
        ShadowContentResolver.registerProviderInternal(MediaStore.AUTHORITY, provider)
    }

    @Test fun completeWritePublishesExactlyOnceAndPreservesBytes() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        assertTrue(ImageSaveUtils.saveImageToGallery(RuntimeEnvironment.getApplication(), bytes))
        assertArrayEquals(bytes, provider.output.readBytes())
        assertEquals(1, provider.published)
        assertEquals(0, provider.deleted)
        assertEquals(1, provider.inserted?.getAsInteger(MediaStore.Images.Media.IS_PENDING))
    }

    @Test fun missingOutputStreamFailsAndReclaimsThePendingRow() {
        provider.returnNullStream = true
        assertFalse(ImageSaveUtils.saveImageToGallery(RuntimeEnvironment.getApplication(), byteArrayOf(1)))
        assertEquals(0, provider.published)
        assertEquals(1, provider.deleted)
    }

    @Test fun failedPublishIsNotReportedAsSavedAndReclaimsTheRow() {
        provider.publishCount = 0
        assertFalse(ImageSaveUtils.saveImageToGallery(RuntimeEnvironment.getApplication(), byteArrayOf(1)))
        assertEquals(1, provider.published)
        assertEquals(1, provider.deleted)
    }

    private class GalleryProvider : ContentProvider() {
        lateinit var output: File
        var inserted: ContentValues? = null
        var returnNullStream = false
        var publishCount = 1
        var published = 0
        var deleted = 0
        override fun onCreate() = true
        override fun getType(uri: Uri) = "image/jpeg"
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            inserted = values?.let(::ContentValues)
            return Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "7")
        }
        override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? =
            if (returnNullStream) null else AssetFileDescriptor(
                ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE),
                0, AssetFileDescriptor.UNKNOWN_LENGTH)
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            assertEquals(0, values?.getAsInteger(MediaStore.Images.Media.IS_PENDING))
            published++
            return publishCount
        }
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deleted++
            return 1
        }
    }
}
