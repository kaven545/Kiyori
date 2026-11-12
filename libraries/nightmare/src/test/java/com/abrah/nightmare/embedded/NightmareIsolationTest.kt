package com.abrah.nightmare.embedded

import android.content.Context
import android.content.ContextWrapper
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NightmareIsolationTest {
    @Test fun directoriesAndPreferencesStaySeparateAndWrappingIsIdempotent() {
        val host = hostContext()
        val own = NightmareContext.wrap(host)
        assertEquals(File(host.filesDir, "nightmare"), own.filesDir)
        assertEquals(File(host.cacheDir, "nightmare"), own.cacheDir)
        assertEquals(File(host.noBackupFilesDir, "nightmare"), own.noBackupFilesDir)
        assertEquals(File(host.codeCacheDir, "nightmare"), own.codeCacheDir)
        assertEquals(File(host.getExternalFilesDir(null), "nightmare"), own.getExternalFilesDir(null))
        val delegated = ContextWrapper(own)
        assertSame(delegated, NightmareContext.wrap(delegated))
        val hostPrefs = host.getSharedPreferences("nightmare.prefs", Context.MODE_PRIVATE)
        val ownPrefs = own.getSharedPreferences("nightmare.prefs", Context.MODE_PRIVATE)
        hostPrefs.edit().putString("probe", "host").commit()
        ownPrefs.edit().putString("probe", "original").commit()
        assertEquals("host", hostPrefs.getString("probe", null))
        assertEquals("original", ownPrefs.getString("probe", null))
    }

    @Test fun sharingProviderHasExactlyTheIsolatedCacheRoot() {
        val host = hostContext()
        val own = NightmareContext.wrap(host)
        val strategy = ReflectionHelpers.callStaticMethod<Any>(FileProvider::class.java, "getPathStrategy",
            ClassParameter.from(Context::class.java, own),
            ClassParameter.from(String::class.java, host.packageName + ".nightmare.share"),
            ClassParameter.from(Int::class.javaPrimitiveType!!, 0))
        val roots = ReflectionHelpers.getField<Map<String, File>>(strategy, "mRoots")
        assertEquals(mapOf("nightmare_share" to File(own.cacheDir, "share").canonicalFile), roots)
        assertFalse(File(host.cacheDir, "private.png").toPath().startsWith(roots.values.single().toPath()))
    }

    @Test fun sharingAllowsOwnCacheAndRejectsHostCache() {
        // AndroidX 在 URI 根校验中硬编码 '/'；Windows JVM 无法验证 Android/Linux 的路径操作。
        org.junit.Assume.assumeTrue("FileProvider URI operations require a Unix filesystem", File.separatorChar == '/')
        val host = hostContext()
        val own = NightmareContext.wrap(host)
        val authority = host.packageName + ".nightmare.share"
        val info = requireNotNull(host.packageManager.resolveContentProvider(authority, android.content.pm.PackageManager.GET_META_DATA))
        val provider = NightmareFileProvider()
        provider.attachInfo(host, info)
        val image = File(own.cacheDir, "share/image.png").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2, 3)) }
        val uri = FileProvider.getUriForFile(own, authority, image)
        assertEquals(authority, uri.authority)
        requireNotNull(provider.openFile(uri, "r")).use { assertEquals(3, it.statSize) }
        val outside = File(host.cacheDir, "private.png").apply { writeText("host") }
        assertThrows(IllegalArgumentException::class.java) { FileProvider.getUriForFile(own, authority, outside) }
    }

    private fun hostContext(): Context {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        return (app.baseContext as NightmareContext).baseContext
    }
}
