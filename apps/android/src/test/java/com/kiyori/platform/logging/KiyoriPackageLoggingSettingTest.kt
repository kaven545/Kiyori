package com.kiyori.platform.logging

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.*

class KiyoriPackageLoggingSettingTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `default is off and failed persistence does not publish new state or create directory`() {
        val context = mock(Context::class.java)
        val preferences = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(context.applicationContext).thenReturn(context)
        `when`(context.filesDir).thenReturn(folder.root)
        `when`(context.getSharedPreferences("kiyori_diagnostics", Context.MODE_PRIVATE)).thenReturn(preferences)
        `when`(preferences.getBoolean("package_logging_enabled", false)).thenReturn(false)
        `when`(preferences.edit()).thenReturn(editor)
        `when`(editor.putBoolean("package_logging_enabled", true)).thenReturn(editor)
        `when`(editor.putBoolean("package_logging_enabled", false)).thenReturn(editor)
        val destination = File(folder.root, "public/logs/packages")
        KiyoriLogger.bindContext(context) { destination }
        assertFalse(KiyoriLogger.packageLoggingEnabled.value)
        `when`(editor.commit()).thenReturn(true)
        runBlocking { KiyoriLogger.setPackageLoggingEnabled(true) }
        assertTrue(KiyoriLogger.packageLoggingEnabled.value)
        for (restored in listOf(true, false)) {
            `when`(editor.commit()).thenReturn(false, restored)
            val error = assertThrows(IOException::class.java) {
                runBlocking { KiyoriLogger.setPackageLoggingEnabled(false) }
            }
            assertEquals(restored, error.message!!.contains("已恢复原设置"))
            assertEquals(!restored, error.message!!.contains("磁盘状态未确认"))
            assertTrue(KiyoriLogger.packageLoggingEnabled.value)
        }
        `when`(editor.commit()).thenReturn(true)
        runBlocking { KiyoriLogger.setPackageLoggingEnabled(false) }
        assertFalse(KiyoriLogger.packageLoggingEnabled.value)
        assertFalse(destination.exists())
    }
}
