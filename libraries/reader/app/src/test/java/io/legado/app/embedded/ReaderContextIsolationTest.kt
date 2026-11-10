package io.legado.app.embedded

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import io.legado.app.support.ReaderRobolectricTestRunner as RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [35])
class ReaderContextIsolationTest {
    @Test fun preferencesFilesAndSqliteStayInReaderStorageAcrossConfigurationContexts() {
        val host = RuntimeEnvironment.getApplication()
        val reader = ReaderContext(host)
        host.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("owner", "host").commit()
        reader.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("owner", "reader").commit()
        assertEquals("host", host.getSharedPreferences("settings", 0).getString("owner", null))
        assertEquals("reader", reader.getSharedPreferences("settings", 0).getString("owner", null))
        reader.openFileOutput("book.txt", 0).use { it.write("正文".toByteArray()) }
        assertEquals("正文", reader.openFileInput("book.txt").use { it.readBytes().toString(Charsets.UTF_8) })
        assertFalse(File(host.filesDir, "book.txt").exists())
        listOf(reader.filesDir, reader.cacheDir, reader.noBackupFilesDir, reader.codeCacheDir).forEach {
            assertEquals("legado-md3", it.name)
        }
        val configured = reader.createConfigurationContext(Configuration(host.resources.configuration))
        assertEquals(reader.filesDir, configured.filesDir)
        assertEquals(reader.getDatabasePath("books.db"), configured.getDatabasePath("books.db"))
        val helper = object : SQLiteOpenHelper(reader, "books.db", null, 1) {
            override fun onCreate(db: android.database.sqlite.SQLiteDatabase) { db.execSQL("CREATE TABLE books (id INTEGER)") }
            override fun onUpgrade(db: android.database.sqlite.SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.use {
            it.writableDatabase.execSQL("INSERT INTO books VALUES (7)")
            assertEquals(reader.getDatabasePath("books.db").absolutePath, it.writableDatabase.path)
        }
        assertFalse(host.getDatabasePath("books.db").exists())
        assertTrue(reader.databaseList().contains("books.db"))
        assertNotEquals(host.getDatabasePath("books.db"), reader.getDatabasePath("books.db"))
        listOf("../host", "/data/private", "a\\b", "a:b").forEach {
            assertThrows(IllegalArgumentException::class.java) { reader.getFileStreamPath(it) }
            assertThrows(IllegalArgumentException::class.java) { reader.getDatabasePath(it) }
        }
    }
}
