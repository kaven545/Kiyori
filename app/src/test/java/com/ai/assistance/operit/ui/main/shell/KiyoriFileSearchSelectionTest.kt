package com.ai.assistance.operit.ui.main.shell

import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.FileItem
import org.junit.Assert.*
import org.junit.Test

class KiyoriFileSearchSelectionTest {
    private val files = listOf(FileItem("a.jpg", false), FileItem("b.txt", false))

    @Test fun `pending result and stale mixed selection cannot become partial actions`() {
        assertNull(fileHomeSearchSelection(null, setOf("a.jpg")))
        assertNull(fileHomeSearchSelection(files, setOf("a.jpg", "deleted.txt")))
        assertNull(fileHomeSearchSelection(files.take(1), setOf("a.jpg", "b.txt")))
    }

    @Test fun `sorting keeps selection while refreshed result objects replace old metadata`() {
        val refreshed = files.reversed().map { it.copy(size = 123) }
        assertEquals(refreshed, fileHomeSearchSelection(refreshed, setOf("a.jpg", "b.txt")))
        assertEquals(emptyList<FileItem>(), fileHomeSearchSelection(files, emptySet()))
    }
}
