package com.kiyori.feature.documents

import com.ai.assistance.operit.data.preferences.FileManagerSortMode
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerCategoryIndex
import com.kiyori.feature.files.models.FileManagerFilter
import com.kiyori.feature.files.models.fileManagerCategoryProjection
import com.kiyori.feature.files.models.from
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class DocumentSearchCategoryTest {
    private fun file(path: String) = FileItem(path, false, displayName = path.substringAfterLast('/'))

    @Test fun `legacy office and uppercase extensions retain their document categories`() {
        val cases = mapOf("A.DOC" to DocumentSearchCategory.WORD, "a.odt" to DocumentSearchCategory.WORD,
            "A.PPTX" to DocumentSearchCategory.SLIDES, "a.odp" to DocumentSearchCategory.SLIDES,
            "A.XLS" to DocumentSearchCategory.SHEET, "a.ods" to DocumentSearchCategory.SHEET,
            "a.csv" to DocumentSearchCategory.SHEET, "a.tsv" to DocumentSearchCategory.SHEET,
            "a.pdf" to DocumentSearchCategory.PDF, "a.md" to DocumentSearchCategory.TEXT,
            "a.epub" to DocumentSearchCategory.BOOK, "a.py" to DocumentSearchCategory.CODE,
            "README" to DocumentSearchCategory.CODE, "a.conf" to DocumentSearchCategory.CODE)
        cases.forEach { (name, category) -> assertEquals(name, category, DocumentSearchCategory.from(file(name))) }
    }

    @Test fun `all document scope excludes media archives and directories while preserving path identities`() {
        val documents = listOf("A/same.docx", "B/same.docx", "book.epub", "code.kt").map(::file)
        val others = listOf("photo.jpg", "movie.mp4", "file.zip", "app.apk", "unknown.bin").map(::file) +
            FileItem("directory.docx", true)
        assertEquals(documents, documentSearchFiles(documents + others, null))
        assertEquals(documents.take(2), documentSearchFiles(documents + others, DocumentSearchCategory.WORD))
        assertTrue(documentSearchFiles(documents, DocumentSearchCategory.SHEET).isEmpty())
    }

    @Test fun `document scope composes with file search path query format filter and sort`() {
        val files = listOf("Reports/B.docx", "Other/A.docx", "Reports/C.doc", "Reports/photo.jpg").map(::file)
        val snapshot = FileManagerCategoryIndex("/storage", files)
        val source = snapshot.copy(files = documentSearchFiles(snapshot.files, DocumentSearchCategory.WORD))
        val result = fileManagerCategoryProjection(source, null, "reports", FileManagerSortMode.NAME, true,
            FileManagerFilter(formats = setOf("docx")))
        assertEquals(listOf(files.first()), result.files)
        assertEquals(files, snapshot.files)
    }

    @Test fun `cancelled projection never publishes a partial document result`() {
        var checkpoints = 0
        assertThrows(CancellationException::class.java) {
            documentSearchFiles(List(600) { file("$it.docx") }, null) {
                if (++checkpoints == 2) throw CancellationException()
            }
        }
        assertEquals(2, checkpoints)
    }
}
