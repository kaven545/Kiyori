package com.kiyori.provider

import android.content.ContextWrapper
import android.content.pm.ProviderInfo
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.provider.WorkspaceDocumentsProvider
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProviderColdEntryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val base = instrumentation.targetContext
    @get:Rule val temporary = TemporaryFolder(base.cacheDir)
    private val workspace get() = File(temporary.root, "workspace")
    private val filesDirReads = AtomicInteger()

    private fun installProvider(): WorkspaceDocumentsProvider {
        val isolated = object : ContextWrapper(base) {
            override fun getFilesDir(): File {
                filesDirReads.incrementAndGet()
                return temporary.root
            }
        }
        val info = ProviderInfo().apply {
            authority = "${base.packageName}.documents.workspace"
            exported = true
            grantUriPermissions = true
            readPermission = "android.permission.MANAGE_DOCUMENTS"
            writePermission = readPermission
        }
        val provider = WorkspaceDocumentsProvider()
        instrumentation.runOnMainSync { provider.attachInfo(isolated, info) }
        return provider
    }

    @Test fun installationDoesNotReadFilesDirAndFirstRootQueryKeepsBothIds() {
        val provider = installProvider()
        assertEquals(0, filesDirReads.get())
        assertFalse(workspace.exists())

        provider.queryRoots(null).use { roots ->
            assertTrue(roots.moveToFirst())
            val rootId = roots.getColumnIndexOrThrow(DocumentsContract.Root.COLUMN_ROOT_ID)
            val documentId = roots.getColumnIndexOrThrow(DocumentsContract.Root.COLUMN_DOCUMENT_ID)
            assertEquals("workspace_root", roots.getString(rootId))
            assertEquals("/", roots.getString(documentId))
        }
        assertEquals(1, filesDirReads.get())
        assertTrue(workspace.isDirectory)
    }

    @Test fun existingDocumentCanBeOpenedWithoutAQueryForRoots() {
        assertTrue(workspace.mkdir())
        File(workspace, "note.txt").writeText("existing")
        val provider = installProvider()
        val descriptor = provider.openDocument("/note.txt", "r", null)
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use {
            assertEquals("existing", it.readText())
        }
        assertEquals(1, filesDirReads.get())
    }

    @Test fun directCreateAndChildQueriesKeepRelativeIdsAndCheckTheRootOncePerRequest() {
        val provider = installProvider()
        assertEquals("/one.txt", provider.createDocument("/", "text/plain", "one.txt"))
        assertEquals("/two.txt", provider.createDocument("/", "text/plain", "two.txt"))
        provider.queryChildDocuments("/", null, null).use { children ->
            val column = children.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val ids = mutableSetOf<String>()
            while (children.moveToNext()) ids.add(children.getString(column))
            assertEquals(setOf("/one.txt", "/two.txt"), ids)
        }
        assertEquals(3, filesDirReads.get())
    }

    @Test fun directRenameChildCheckAndDeletionUseTheExistingRoot() {
        assertTrue(workspace.mkdir())
        File(workspace, "before.txt").writeText("before")
        val provider = installProvider()
        assertEquals("/after.txt", provider.renameDocument("/before.txt", "after.txt"))
        assertTrue(provider.isChildDocument("/", "/after.txt"))
        assertEquals("before", File(workspace, "after.txt").readText())
        provider.deleteDocument("/after.txt")
        assertFalse(File(workspace, "after.txt").exists())
        assertEquals(3, filesDirReads.get())
    }

    @Test fun concurrentFirstRequestsUseTheSameDirectory() {
        val provider = installProvider()
        val start = CyclicBarrier(2)
        val workers = Executors.newFixedThreadPool(2)
        try {
            val queries = List(2) {
                workers.submit<String> {
                    start.await(5, TimeUnit.SECONDS)
                    provider.queryDocument("/", null).use { document ->
                        assertTrue(document.moveToFirst())
                        document.getString(document.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID))
                    }
                }
            }
            assertEquals(listOf("/", "/"), queries.map { it.get(10, TimeUnit.SECONDS) })
            assertTrue(workspace.isDirectory)
        } finally {
            workers.shutdownNow()
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test fun documentAncestryUsesWholeComponentsAndProtectsRootIdentity() {
        val provider = installProvider()
        for (name in listOf("notes", "notes-old")) {
            provider.createDocument("/", DocumentsContract.Document.MIME_TYPE_DIR, name)
        }
        val child = requireNotNull(provider.createDocument("/notes", "text/plain", "entry"))
        assertTrue(provider.isChildDocument("/notes", child))
        assertFalse(provider.isChildDocument("/notes", "/notes-old"))
        assertFalse(provider.isChildDocument("/notes", "/notes"))
        assertThrows(IllegalArgumentException::class.java) { provider.renameDocument("/", "other") }
        assertThrows(IllegalArgumentException::class.java) { provider.deleteDocument("/") }
        assertTrue(workspace.isDirectory)
    }

    @Test fun editRequiresAnAvailableSingleNameAndPreservesBothDocuments() {
        val provider = installProvider()
        provider.createDocument("/", "text/plain", "current")
        File(workspace, "saved").writeText("retain")
        assertEquals("/current", provider.renameDocument("/current", "current"))
        assertThrows(IllegalStateException::class.java) { provider.renameDocument("/current", "saved") }
        assertThrows(IllegalArgumentException::class.java) { provider.renameDocument("/current", "a/b") }
        assertThrows(IllegalArgumentException::class.java) { provider.createDocument("/", "text/plain", "") }
        assertTrue(File(workspace, "current").isFile)
        assertEquals("retain", File(workspace, "saved").readText())
    }

    @Test fun conflictingFileIsPreservedAndAFollowingRequestCanRetry() {
        workspace.writeText("preserve")
        val provider = installProvider()
        assertThrows(FileNotFoundException::class.java) { provider.queryRoots(null).close() }
        assertEquals("preserve", workspace.readText())
        assertTrue(workspace.renameTo(File(temporary.root, "saved")))
        provider.queryDocument("/", null).close()
        assertTrue(workspace.isDirectory)
    }

    @Test fun subsequentRequestsRejectAReplacedRootWithoutFollowingTheLink() {
        val provider = installProvider()
        provider.queryRoots(null).close()
        val other = temporary.newFolder("other")
        assertTrue(workspace.delete())
        val link = Files.createSymbolicLink(workspace.toPath(), other.toPath())
        try {
            assertThrows(FileNotFoundException::class.java) { provider.createDocument("/", "text/plain", "note.txt") }
            assertTrue(Files.isSymbolicLink(link))
            assertFalse(File(other, "note.txt").exists())
        } finally {
            Files.deleteIfExists(link)
        }
    }
}
