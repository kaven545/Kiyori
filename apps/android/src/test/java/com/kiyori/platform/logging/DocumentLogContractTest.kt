package com.kiyori.platform.logging

import android.app.Application
import android.content.pm.ProviderInfo
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.provider.MemoryDocumentsProvider
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.repository.MemoryRepository
import com.kiyori.platform.util.AppLogger
import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class DocumentLogContractTest {
    @Test
    fun safKeepsDocumentDataAndErrorsOutOfBothLogSinks() {
        val app = RuntimeEnvironment.getApplication()
        val provider = MemoryDocumentsProvider()
        provider.attachInfo(app, ProviderInfo().apply {
            authority = "synthetic.documents.memory"
            exported = true
            grantUriPermissions = true
            readPermission = "android.permission.MANAGE_DOCUMENTS"
            writePermission = readPermission
        })
        val oldName = "synthetic-old-title"
        val newName = "synthetic-new-title"
        val prefs = UserPreferencesManager.getInstance(app)
        val profileId = runBlocking { prefs.createMemorySpace(oldName) }
        val documentId = "profile:$profileId"
        val memory = Memory(uuid = "synthetic-uuid", title = "synthetic-title", content = "synthetic-body")
        val invalidId = "synthetic-exception-marker"
        val baseline = runBlocking { AppLogger.readApplicationLogTail() }
        ShadowLog.clear()

        fun assertProfile(name: String) {
            provider.queryDocument(documentId, null).use { cursor ->
                assertEquals(1, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals(documentId, cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)))
                assertEquals(name, cursor.getString(cursor.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)))
            }
        }

        assertProfile(oldName)
        assertEquals(documentId, provider.renameDocument(documentId, newName))
        assertProfile(newName)
        assertTrue(provider.isChildDocument("root", documentId))
        Mockito.mockConstruction(MemoryRepository::class.java) { repo, _ ->
            runBlocking { Mockito.`when`(repo.findMemoryByUuid(memory.uuid)).thenReturn(memory) }
        }.use {
            val file = provider.openDocument("mem:$profileId:${memory.uuid}", "r", null)
            val json = ParcelFileDescriptor.AutoCloseInputStream(file).bufferedReader().use { reader ->
                JSONObject(reader.readText())
            }
            assertEquals(memory.uuid, json.getString("uuid"))
            assertEquals(memory.title, json.getString("title"))
            assertEquals(memory.content, json.getString("content"))
        }
        val failure = assertThrows(FileNotFoundException::class.java) {
            provider.moveDocument(invalidId, documentId, documentId)
        }
        assertEquals("Unknown documentId: $invalidId", failure.message)

        val tag = "MemoryDocumentsProvider"
        val expected = listOf(
            "operation=QUERY result=OK count=1",
            "operation=RENAME result=STARTED",
            "operation=QUERY result=OK count=1",
            "operation=IS_CHILD result=STARTED",
            "operation=OPEN result=STARTED",
            "operation=MOVE result=STARTED",
            "operation=MOVE result=FAILED",
        )
        val system = ShadowLog.getLogsForTag(tag)
        assertEquals(expected, system.map { it.msg })
        system.forEach { assertNull(it.throwable) }
        // Reading through the logger drains the same writer queue. No sleeps or device logs.
        val fileLog = runBlocking { AppLogger.readApplicationLogTail() }.removePrefix(baseline)
        val entries = fileLog.lineSequence().filter { it.contains("/$tag: ") }
        assertEquals(expected, entries.map { it.substringAfter("/$tag: ") }.toList())
        for (marker in listOf(profileId, oldName, newName, memory.uuid, memory.title, memory.content, invalidId)) {
            assertFalse(fileLog.contains(marker))
            assertFalse(system.any { it.msg.orEmpty().contains(marker) })
        }
    }
}
