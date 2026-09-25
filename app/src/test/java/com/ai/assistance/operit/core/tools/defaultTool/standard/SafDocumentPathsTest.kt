package com.ai.assistance.operit.core.tools.defaultTool.standard

import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class SafDocumentPathsTest {
    @Test fun treeDocumentKeepsNestedFileIdInsteadOfRoot() {
        val tree = DocumentsContract.buildTreeDocumentUri("example.documents", "primary:books")
        val document = DocumentsContract.buildDocumentUriUsingTree(tree, "primary:books/中文🙂.txt")
        assertNull(SafDocumentPaths.syntheticChild(tree.toString()))
        assertNull(SafDocumentPaths.syntheticChild(document.toString()))
        assertEquals(document, SafDocumentPaths.treeDocument(document))
        assertEquals("primary:books", DocumentsContract.getDocumentId(SafDocumentPaths.treeDocument(tree)!!))
        assertEquals(document.toString() to "next.txt", SafDocumentPaths.syntheticChild("$document/next.txt"))
    }

    @Test fun bareDocumentAndLocalPathsAreNotMisidentified() {
        val document = Uri.parse("content://example.documents/document/primary%3Aa.txt")
        assertNull(SafDocumentPaths.syntheticChild(document.toString()))
        assertNull(SafDocumentPaths.treeDocument(document))
        assertNull(SafDocumentPaths.syntheticChild("/storage/emulated/0/a.txt"))
        assertNull(SafDocumentPaths.syntheticChild("content://media/external/images/media/123"))
    }
}
