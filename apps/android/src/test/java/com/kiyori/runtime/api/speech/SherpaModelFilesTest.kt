package com.kiyori.runtime.api.speech

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SherpaModelFilesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun onlyRemoveManifestFilesAndExplicitlyOwnedParts() {
        val dir = temp.newFolder()
        val names = listOf("encoder", "decoder")
        val known = File(dir, "encoder").apply { writeText("data") }
        val part = File(dir, "decoder.part").apply { writeText("data") }
        val unknown = File(dir, "notes").apply { writeText("keep") }
        deleteSherpaFiles(dir, names, includeParts = false)
        assertFalse(known.exists())
        assertTrue(part.exists())
        deleteSherpaFiles(dir, names, includeParts = true)
        assertFalse(part.exists())
        assertEquals("keep", unknown.readText())
    }

    @Test fun invalidEntryAbortsBeforeTouchingOtherFiles() {
        val dir = temp.newFolder()
        val known = File(dir, "encoder").apply { writeText("data") }
        Files.createDirectory(File(dir, "decoder").toPath())
        assertTrue(runCatching { deleteSherpaFiles(dir, listOf("encoder", "decoder"), false) }.isFailure)
        assertTrue(known.exists())
        assertTrue(runCatching { deleteSherpaFiles(dir, listOf("../encoder"), true) }.isFailure)
    }

    @Test fun repeatedCleanupIsSafe() {
        val dir = temp.newFolder()
        File(dir, "encoder").writeText("data")
        repeat(2) { deleteSherpaFiles(dir, listOf("encoder"), false) }
        assertFalse(dir.exists())
    }
}
