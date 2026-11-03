package com.kiyori.data.anima

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.Shadows.shadowOf
import com.kiyori.integration.ai.anima.AnimaGenerationCoordinator
import com.kiyori.runtime.anima.AnimaWorkerProtocol
import com.kiyori.runtime.browser.browser.shouldReleaseBrowserDownloadDirectoryPermission

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class AnimaOutputSettingsTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var provider: OutputProvider
    private lateinit var store: AnimaOutputSettingsStore
    private val tree = Uri.parse("content://test.anima.output/tree/root")

    @Before fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("anima_output", Context.MODE_PRIVATE).edit().clear().commit()
        AnimaOutputSettingsStore::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        provider = OutputProvider(temporary.newFolder("documents"), context.contentResolver).apply {
            attachInfo(context, ProviderInfo().apply {
                authority = "test.anima.output"; exported = true; grantUriPermissions = true
                readPermission = Manifest.permission.MANAGE_DOCUMENTS; writePermission = Manifest.permission.MANAGE_DOCUMENTS
            })
        }
        ShadowContentResolver.registerProviderInternal("test.anima.output", provider)
        // 模拟系统选择器给予的即时子树授权；persistable记录与即时URI授权在JVM影子中分开维护。
        val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            android.content.Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        context.grantUriPermission(context.packageName, tree, flags)
        context.grantUriPermission(context.packageName, DocumentsContract.buildDocumentUriUsingTree(tree, "root"), flags)
        val directory = requireNotNull(androidx.documentfile.provider.DocumentFile.fromTreeUri(context, tree))
        context.contentResolver.query(directory.uri, arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null).use { cursor ->
            assertNotNull("provider query must produce a cursor", cursor)
            assertTrue(cursor!!.moveToFirst())
            assertEquals(DocumentsContract.Document.MIME_TYPE_DIR, cursor.getString(0))
        }
        assertTrue("provider must expose its directory metadata", directory.isDirectory)
        assertEquals("picker must grant effective write permission", android.content.pm.PackageManager.PERMISSION_GRANTED,
            context.checkCallingOrSelfUriPermission(directory.uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        store = AnimaOutputSettingsStore.get(context)
    }

    @After fun restoreSettingsOwner() {
        context.getSharedPreferences("anima_output", Context.MODE_PRIVATE).edit().clear().commit()
        AnimaOutputSettingsStore::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
    }

    private fun image(): AnimaSavedImage {
        val source = temporary.newFile("source-${UUID.randomUUID()}.png")
        source.writeBytes(ByteArray(180_003) { (it % 251).toByte() })
        return AnimaSavedImage(UUID.randomUUID().toString(), source, temporary.newFile())
    }

    @Test fun directorySelectionPersistsAndResetKeepsSharedPermissionAndExistingFiles() {
        assertNull(store.state.value.directoryUri)
        store.selectDirectory(tree)
        assertEquals(tree.toString(), AnimaOutputSettingsStore.configuredDirectory(context))
        assertEquals("Anima output", store.state.value.directoryName)
        assertFalse(shouldReleaseBrowserDownloadDirectoryPermission(tree.toString(),
            listOf(AnimaOutputSettingsStore.configuredDirectory(context).orEmpty()), emptyList()))
        val source = image()
        AnimaOutputCopies.write(context, tree.toString(), source)
        store.useLibraryOnly()
        assertNull(store.state.value.directoryUri)
        assertEquals(1, provider.files.size)
        assertTrue(source.image.isFile)
        // 停用仅更改设置，共享授权由既有全局owner判断，不能在数据层无条件撤销。
        assertTrue(context.contentResolver.persistedUriPermissions.any { it.uri == tree })
    }

    @Test fun invalidOrUnwritableDirectoryCannotReplaceSavedSelection() {
        store.selectDirectory(tree)
        for (address in listOf("file:///private/output", "https://example.com/tree/root", "content://test.anima.output/document/root"))
            assertThrows(IllegalArgumentException::class.java) { store.selectDirectory(Uri.parse(address)) }
        provider.writable = false
        assertThrows(IllegalArgumentException::class.java) { store.selectDirectory(tree) }
        assertEquals(tree.toString(), store.state.value.directoryUri)
    }

    @Test fun copyPreservesEveryByteAndNeverOverwritesAnExistingCopy() {
        store.selectDirectory(tree)
        val source = image()
        repeat(2) { AnimaOutputCopies.write(context, tree.toString(), source) }
        assertEquals(2, provider.files.size)
        provider.files.values.forEach { assertArrayEquals(source.image.readBytes(), it.readBytes()) }
        assertEquals(2, provider.names.values.toSet().size)
    }

    @Test fun failedWriteCleansOnlyItsNewDocumentAndKeepsTheOriginal() {
        store.selectDirectory(tree)
        val source = image()
        AnimaOutputCopies.write(context, tree.toString(), source)
        val first = provider.files.values.single()
        provider.failOpen = true
        assertThrows(FileNotFoundException::class.java) { AnimaOutputCopies.write(context, tree.toString(), source) }
        assertEquals(listOf(first), provider.files.values.toList())
        assertArrayEquals(source.image.readBytes(), first.readBytes())
    }

    @Test fun cancellationAfterFirstChunkRemovesTheIncompleteDocument() {
        store.selectDirectory(tree)
        val source = image()
        var checks = 0
        assertThrows(CancellationException::class.java) {
            AnimaOutputCopies.write(context, tree.toString(), source) { ++checks >= 3 }
        }
        assertTrue(provider.files.isEmpty())
        assertTrue(source.image.isFile)
    }

    @Test fun missingPermissionFailsBeforeCreatingAnyDocument() {
        val failure = assertThrows(IllegalArgumentException::class.java) { AnimaOutputCopies.write(context, tree.toString(), image()) }
        assertEquals("ANIMA_OUTPUT_PERMISSION_REQUIRED", AnimaOutputCopies.failureCode(failure))
        assertTrue(provider.files.isEmpty())
    }

    @Test fun cleanupFailureIsExplicitAndDoesNotRemoveOtherDocuments() {
        store.selectDirectory(tree)
        provider.failOpen = true; provider.failDelete = true
        val failure = assertThrows(IllegalStateException::class.java) { AnimaOutputCopies.write(context, tree.toString(), image()) }
        assertEquals("ANIMA_OUTPUT_CLEANUP_FAILED", AnimaOutputCopies.failureCode(failure))
        assertEquals(1, provider.files.size)
        assertFalse(AnimaFailure.safeReason("content://test.anima.output/tree/root"))
    }

    @Test fun taskFreezesDirectoryAndCopyFailureDoesNotEraseSuccessfulResult() {
        store.selectDirectory(tree)
        val id = UUID.randomUUID().toString()
        assertEquals(tree.toString(), store.reserveForTask(id))
        store.useLibraryOnly()
        assertTrue(AnimaOutputSettingsStore.protectedDirectories(context).contains(tree.toString()))
        assertFalse(shouldReleaseBrowserDownloadDirectoryPermission(tree.toString(),
            AnimaOutputSettingsStore.protectedDirectories(context), emptyList()))
        val coordinator = AnimaGenerationCoordinator.get(context)
        @Suppress("UNCHECKED_CAST")
        val state = AnimaGenerationCoordinator::class.java.getDeclaredField("mutableState").apply { isAccessible = true }
            .get(coordinator) as kotlinx.coroutines.flow.MutableStateFlow<com.kiyori.integration.ai.anima.AnimaGenerationState>
        val original = state.value
        state.value = com.kiyori.integration.ai.anima.AnimaGenerationState(requestId = id, running = true)
        val result = UUID.randomUUID().toString()
        val reply = android.os.Message.obtain(null, AnimaWorkerProtocol.STATUS).apply { data = android.os.Bundle().apply {
            putString(AnimaWorkerProtocol.ID, id)
            putBoolean(AnimaWorkerProtocol.TERMINAL, true); putString(AnimaWorkerProtocol.PHASE, "完成")
            putString(AnimaWorkerProtocol.RESULT, result)
            putString(AnimaWorkerProtocol.OUTPUT_ERROR, "ANIMA_OUTPUT_PERMISSION_REQUIRED")
        } }
        AnimaGenerationCoordinator::class.java.getDeclaredMethod("receive", android.os.Message::class.java).apply { isAccessible = true }.invoke(coordinator, reply)
        assertFalse(coordinator.state.value.running)
        assertNull(coordinator.state.value.errorCode)
        assertEquals(result, coordinator.state.value.resultId)
        assertEquals("ANIMA_OUTPUT_PERMISSION_REQUIRED", coordinator.state.value.outputError)
        assertFalse(coordinator.state.value.outputSaved)
        state.value = original
        assertEquals(tree.toString(), store.finishTask(id))
        assertFalse(AnimaOutputSettingsStore.protectedDirectories(context).contains(tree.toString()))
    }

    // Robolectric仍经5参数query分派；API35的DocumentsProvider明确拒绝该旧入口。
    // 使用ContentProvider适配同一文档调用合同，生产授权/查询/复制路径保持原样。
    private class OutputProvider(private val root: File, private val resolver: android.content.ContentResolver) : android.content.ContentProvider() {
        val files = linkedMapOf<String, File>()
        val names = linkedMapOf<String, String>()
        var writable = true
        var failOpen = false
        var failDelete = false
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            val documentId = DocumentsContract.getDocumentId(uri)
            val values = mapOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID to documentId,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME to if (documentId == "root") "Anima output" else names[documentId],
                DocumentsContract.Document.COLUMN_MIME_TYPE to if (documentId == "root") DocumentsContract.Document.MIME_TYPE_DIR else "image/png",
                DocumentsContract.Document.COLUMN_FLAGS to if (writable) DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE or DocumentsContract.Document.FLAG_SUPPORTS_WRITE else 0,
                DocumentsContract.Document.COLUMN_SIZE to (files[documentId]?.length() ?: 0L))
            val columns = projection ?: values.keys.toTypedArray()
            return MatrixCursor(columns).apply { addRow(columns.map { values[it] }) }
        }
        override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle {
            val uri = requireNotNull(extras?.getParcelable("uri", Uri::class.java))
            return when (method) {
                "android:createDocument" -> {
                    check(DocumentsContract.getDocumentId(uri) == "root" && writable)
                    val id = UUID.randomUUID().toString()
                    files[id] = File(root, id).apply { createNewFile() }
                    names[id] = requireNotNull(extras.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME))
                    val created = DocumentsContract.buildDocumentUriUsingTree(uri, id)
                    // API35的真实binder transport不由ShadowContentResolver初始化；使用其正式流供应器接入真实文件。
                    shadowOf(resolver).registerOutputStreamSupplier(created) {
                        if (failOpen) throw FileNotFoundException("private path must not be logged")
                        requireNotNull(files[id]).outputStream()
                    }
                    android.os.Bundle().apply { putParcelable("uri", created) }
                }
                "android:deleteDocument" -> {
                    if (failDelete) throw FileNotFoundException("delete failed")
                    val id = DocumentsContract.getDocumentId(uri)
                    check(requireNotNull(files.remove(id)).delete()); names.remove(id)
                    android.os.Bundle()
                }
                else -> error("unexpected document call")
            }
        }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (failOpen) throw FileNotFoundException("private path must not be logged")
            return ParcelFileDescriptor.open(requireNotNull(files[DocumentsContract.getDocumentId(uri)]), ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE)
        }
        override fun getType(uri: Uri) = if (DocumentsContract.getDocumentId(uri) == "root") DocumentsContract.Document.MIME_TYPE_DIR else "image/png"
        override fun insert(uri: Uri, values: android.content.ContentValues?): Uri = error("unsupported")
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = error("unsupported")
        override fun update(uri: Uri, values: android.content.ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = error("unsupported")
    }
}
