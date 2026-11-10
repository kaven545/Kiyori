package io.legado.app.embedded

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import io.legado.app.R
import io.legado.app.support.ReaderRobolectricTestRunner
import io.legado.app.ui.main.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30, 35])
class ReaderManifestEntryTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun providerFileNamesResolveToTheCheckedImportEntry() {
        fun matches(file: String): Boolean {
            val view = Intent(Intent.ACTION_VIEW).setPackage(app.packageName)
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setDataAndType(Uri.parse("content://other.provider/download/$file"), "application/x-unknown")
            return app.packageManager.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY)
                .any { it.activityInfo.name == ReaderImportActivity::class.java.name }
        }
        assertTrue(matches("book.EPUB"))
        assertTrue(matches("comic.cbz"))
        // Robolectric 的旧 PackageParser 不加载 pathSuffix；多点文件名另在实际 APK 核对声明，
        // 并由 Android 31+ 系统选择器验收。这里覆盖两代共同支持的 pathPattern。
        assertFalse(matches("notes.jpg"))
    }

    @Test fun sPenMappingBelongsToThePrivateReaderActivity() {
        val action = "com.samsung.android.support.REMOTE_ACTION"
        val info = app.packageManager.getActivityInfo(
            ComponentName(app, MainActivity::class.java), PackageManager.GET_META_DATA,
        )
        assertEquals(R.xml.spen_remote_actions, info.metaData.getInt(action))
        assertFalse(info.exported)
    }
}
