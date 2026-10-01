package com.kiyori.platform.storage

import android.content.SharedPreferences
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

class KiyoriExportPreferencesTest {
    private val downloads = "/storage/emulated/0/Download"
    @Test fun `default and unicode nested absolute directories are retained`() {
        assertEquals("$downloads/Kiyori-Android/exports", KiyoriExportPreferences.normalize("", downloads))
        assertEquals("$downloads/我的导出/文件", KiyoriExportPreferences.normalize("$downloads/我的导出/文件/", downloads))
    }
    @Test fun `collection root traversal and reserved names are rejected`() {
        listOf(downloads, "$downloads/../elsewhere", "$downloads/./files", "relative", "/data/private",
            "$downloads/a\\b", "$downloads/a\nb", "${downloads}2/files").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { KiyoriExportPreferences.normalize(it, downloads) }
        }
    }

    @Test fun `save failure only reports restoration when the restoration commit succeeds`() {
        for (restored in listOf(true, false)) {
            val prefs = mock(SharedPreferences::class.java)
            val editor = mock(SharedPreferences.Editor::class.java)
            `when`(prefs.getString("root", null)).thenReturn("old")
            `when`(prefs.edit()).thenReturn(editor)
            `when`(editor.putString("root", "new")).thenReturn(editor)
            `when`(editor.putString("root", "old")).thenReturn(editor)
            `when`(editor.commit()).thenReturn(false, restored)
            val failure = assertThrows(IOException::class.java) { KiyoriExportPreferences.persistRoot(prefs, "new") }
            assertEquals(restored, failure.message!!.contains("已恢复原配置"))
            assertEquals(!restored, failure.message!!.contains("磁盘状态未确认"))
            val writes = inOrder(editor)
            writes.verify(editor).putString("root", "new")
            writes.verify(editor).commit()
            writes.verify(editor).putString("root", "old")
            writes.verify(editor).commit()
        }
    }

    @Test fun `successful save does not overwrite the new root with the previous value`() {
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(prefs.edit()).thenReturn(editor)
        `when`(editor.putString("root", "new")).thenReturn(editor)
        `when`(editor.commit()).thenReturn(true)
        KiyoriExportPreferences.persistRoot(prefs, "new")
        verify(editor).commit()
        verify(editor).putString("root", "new")
        verifyNoMoreInteractions(editor)
    }
}
