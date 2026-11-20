package com.kiyori.feature.files

import com.kiyori.feature.files.components.archiveDirectoryRows
import com.kiyori.runtime.tools.builtin.standard.ManagedArchiveEntry
import org.junit.Assert.*
import org.junit.Test

class FileManagerArchiveProjectionTest {
    @Test fun `implicit directories are deduplicated and navigation remains scoped`() {
        val entries = listOf(ManagedArchiveEntry("目录/深层/a.txt", false, 4), ManagedArchiveEntry("目录/b.txt", false, 1),
            ManagedArchiveEntry("目录/", true, 0), ManagedArchiveEntry("root.txt", false, 2))
        assertEquals(listOf("目录", "root.txt"), archiveDirectoryRows(entries, "", "").map { it.name })
        assertEquals(listOf("目录/深层", "目录/b.txt"), archiveDirectoryRows(entries, "目录", "").map { it.name })
        assertEquals(listOf("目录/b.txt"), archiveDirectoryRows(entries, "目录", "B.TXT").map { it.name })
        assertTrue(archiveDirectoryRows(entries, "missing", "").isEmpty())
    }
}
