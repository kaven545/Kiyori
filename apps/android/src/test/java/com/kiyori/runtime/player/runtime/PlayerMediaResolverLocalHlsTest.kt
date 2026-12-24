package com.ai.assistance.operit.core.player.runtime

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class PlayerMediaResolverLocalHlsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun contentHlsKeepsIdentityRepairsLegacyPathsAndReleasesOnlySnapshot() {
        val source = temporary.newFile("video.m3u8")
        source.writeText("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\nfile:/storage/video%20one.ts\n#EXT-X-ENDLIST")
        val context = RuntimeEnvironment.getApplication()
        val provider = PlaylistProvider(source).apply {
            attachInfo(context, android.content.pm.ProviderInfo().apply { authority = "test.hls" })
        }
        ShadowContentResolver.registerProviderInternal("test.hls", provider)
        val resolver = PlayerMediaResolver(context)
        val target = File(resolver.resolveLocal("content://test.hls/video"))
        assertTrue(resolver.isLocalHls)
        assertTrue(target.extension == "m3u8")
        // Android consumes the URI path, independent of the host JVM drive and separator.
        assertEquals("/storage/video one.ts", target.readLines().single { it.isNotBlank() && !it.startsWith('#') })
        assertFalse(target.readText().contains("%20"))
        resolver.close()
        assertFalse(resolver.isLocalHls)
        assertFalse(target.exists())
        assertTrue(source.exists())
        assertTrue(source.readText().contains("file:/storage/video%20one.ts"))
    }

    @Test fun fileHlsResolvesRelativeResourcesBeforeMovingToCacheAndNextMediaClearsIdentity() {
        val source = temporary.newFile("relative.m3u8")
        source.writeText("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\nsegment.ts\n#EXT-X-ENDLIST")
        val resolver = PlayerMediaResolver(RuntimeEnvironment.getApplication())
        val snapshot = File(resolver.resolveLocal(source.toURI().toString()))
        val reference = snapshot.readLines().first { it.isNotBlank() && !it.startsWith('#') }
        assertEquals(File(source.parentFile, "segment.ts"), File(reference))
        val normal = temporary.newFile("normal.mp4")
        assertEquals(normal.absolutePath, resolver.resolveLocal(normal.toURI().toString()))
        assertFalse(resolver.isLocalHls)
        assertFalse(snapshot.exists())
        resolver.close()
    }

    private class PlaylistProvider(private val file: File) : ContentProvider() {
        override fun onCreate() = true
        override fun getType(uri: Uri) = "application/vnd.apple.mpegurl"
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?) =
            MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf(file.name)) }
        override fun openFile(uri: Uri, mode: String) = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = throw UnsupportedOperationException()
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = throw UnsupportedOperationException()
    }
}
