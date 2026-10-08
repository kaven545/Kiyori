package com.kiyori.feature.files

import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerCopyRequest
import com.kiyori.feature.files.models.FileManagerLocation
import com.kiyori.feature.files.models.fileManagerSourceSelection
import com.kiyori.feature.files.models.fileManagerTransferError
import org.junit.Assert.*
import org.junit.Test

class FileManagerSourceSelectionTest {
    @Test fun `same named history files preserve full identity and copy basenames`() {
        val batch = fileManagerSourceSelection(listOf(FileManagerLocation("/a/report.pdf", null),
            FileManagerLocation("/b/report.pdf", "android")))!!
        assertEquals(listOf("a/report.pdf", "b/report.pdf"), batch.files.map { it.name })
        assertEquals(listOf("report.pdf", "report.pdf"), batch.files.map { it.displayName })
        assertEquals(FileManagerLocation("/", null), batch.location)
    }

    @Test fun `invalid URI traversal duplicate and mixed environments reject entire batch`() {
        val valid = FileManagerLocation("/a/file.txt", null)
        listOf("content://provider/file", "relative.txt", "/a/../file.txt", "/a//file.txt", "/a/./file.txt", "/a/file\u0000.txt").forEach {
            assertNull(it, fileManagerSourceSelection(listOf(valid, FileManagerLocation(it, null))))
        }
        assertNull(fileManagerSourceSelection(listOf(valid, valid)))
        assertNull(fileManagerSourceSelection(listOf(valid, valid.copy(environment = "linux"))))
        assertNull(fileManagerSourceSelection(listOf(valid.copy(environment = "network:test"))))
        assertNull(fileManagerSourceSelection(emptyList()))
    }

    @Test fun `Linux source uses existing cross environment copy without allowing unsafe relative names`() {
        val batch = fileManagerSourceSelection(listOf(FileManagerLocation("/home/user/a.txt", "linux")))!!
        val request = FileManagerCopyRequest(batch.files, batch.location, FileManagerLocation("/storage/download", null), indexedFiles = true)
        assertNull(fileManagerTransferError(request))
        assertNotNull(fileManagerTransferError(request.copy(files = listOf(FileItem("../a.txt", false)))))
    }
}
