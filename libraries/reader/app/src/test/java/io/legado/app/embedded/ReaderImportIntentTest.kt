package io.legado.app.embedded

import android.app.Application
import android.content.Intent
import android.net.Uri
import io.legado.app.receiver.SharedReceiverActivity
import io.legado.app.ui.association.FileAssociationActivity
import io.legado.app.ui.association.OnLineImportActivity
import io.legado.app.ui.main.MainActivity
import io.legado.app.ui.main.MainIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import io.legado.app.support.ReaderRobolectricTestRunner as RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [35])
class ReaderImportIntentTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Test fun externalTextCannotInjectRoutesServicesOrComponents() {
        val input = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "小说名")
            .putExtra("bookUrl", "/data/data/private")
            .putExtra("action", "stop")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val result = readerImportIntent(app, input)
        assertEquals(SharedReceiverActivity::class.java.name, result.component?.className)
        assertEquals(setOf(Intent.EXTRA_TEXT), result.extras?.keySet())
        assertEquals(0, result.flags)
        assertEquals("小说名", result.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test fun linksKeepUpstreamImportAndContentGetsOnlyReadGrants() {
        val link = Uri.parse("legado://import/bookSource?src=https%3A%2F%2Fexample.invalid%2Fsource.json")
        val result = readerImportIntent(app, Intent(Intent.ACTION_VIEW, link))
        assertEquals(OnLineImportActivity::class.java.name, result.component?.className)
        assertEquals(link, result.data)
        val uri = Uri.parse("content://other.provider/book.epub")
        val book = readerImportIntent(app, Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/epub+zip")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        assertEquals(FileAssociationActivity::class.java.name, book.component?.className)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, book.flags)
        assertEquals(uri, book.clipData?.getItemAt(0)?.uri)
    }

    @Test fun missingGrantAndHostPrivateFilesAreRejected() {
        listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("content://other.provider/book.txt")),
            Intent(Intent.ACTION_VIEW, Uri.parse("content://${app.packageName}.reader.documents/book/x.txt"))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            Intent(Intent.ACTION_VIEW, Uri.parse("file://${app.filesDir}/book.txt")),
            Intent(Intent.ACTION_VIEW, Uri.parse("legado://import/bookSource?src=file%3A%2F%2F%2Fdata%2Fprivate")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/source.json")),
        ).forEach { intent ->
            assertThrows(IllegalArgumentException::class.java) { readerImportIntent(app, intent) }
        }
    }

    @Test fun shelfAndDocumentTargetsAreReaderAndDocumentKeepsCallerTask() {
        assertEquals(MainActivity::class.java.name, MainIntent.createHomeIntent(app).component?.className)
        val uri = Uri.parse("content://provider/book.txt")
        val document = DocumentReadActivity.createIntent(app, uri, "text/plain")
        assertEquals(DocumentReadActivity::class.java.name, document.component?.className)
        assertEquals(uri, document.data)
        assertFalse(document.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertFalse(MainIntent.createReadBookIntent(app, "book").flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test fun shortcutsExposeOnlyFixedReaderActions() {
        assertEquals(MainActivity::class.java.name,
            readerShortcutTarget(app, ReaderShortcutActivity.SHELF)?.component?.className)
        val last = requireNotNull(readerShortcutTarget(app, ReaderShortcutActivity.LAST_READ))
        assertEquals(MainActivity::class.java.name, last.component?.className)
        val aloud = requireNotNull(readerShortcutTarget(app, ReaderShortcutActivity.READ_ALOUD))
        assertEquals(SharedReceiverActivity::class.java.name, aloud.component?.className)
        assertEquals(setOf("action"), aloud.extras?.keySet())
        assertEquals(null, readerShortcutTarget(app, "bookUrl"))
        assertEquals(null, readerShortcutTarget(app, null))
    }

    @Test fun processTextSettingDoesNotDisableOtherImports() = kotlinx.coroutines.runBlocking {
        val setting = io.legado.app.data.repository.OtherConfigSystemRepository(app)
        val processText = android.content.ComponentName(app, ReaderProcessTextActivity::class.java)
        val imports = android.content.ComponentName(app, ReaderImportActivity::class.java)
        setting.setProcessTextEnabled(false)
        assertFalse(setting.isProcessTextEnabled())
        assertEquals(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            app.packageManager.getComponentEnabledSetting(processText))
        assertEquals(android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            app.packageManager.getComponentEnabledSetting(imports))
        setting.setProcessTextEnabled(true)
        org.junit.Assert.assertTrue(setting.isProcessTextEnabled())
    }
}
