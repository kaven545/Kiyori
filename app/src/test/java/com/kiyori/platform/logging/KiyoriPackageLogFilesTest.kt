package com.kiyori.platform.logging

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KiyoriPackageLogFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `rotation bounds UTF8 bytes and count without touching unrelated or legacy files`() {
        val root = folder.root
        val legacy = File(root, "packageLogs/old.log").apply { requireNotNull(parentFile).mkdirs(); writeText("old") }
        val directory = File(root, "logs/packages")
        directory.mkdirs()
        val userFile = File(directory, "notes.log").apply { writeText("keep") }
        var current = File(directory, "20260928_190000_000.log")
        repeat(30) { current = KiyoriPackageLogFiles.append(current, "中文\n", maxBytes = 14, maxFiles = 5) }
        val logs = directory.listFiles()!!.filter { it != userFile }
        assertEquals(5, logs.size)
        assertTrue(logs.all { it.length() <= 14 })
        assertEquals("中文\n中文\n", current.readText())
        assertEquals("old", legacy.readText())
        assertEquals("keep", userFile.readText())
    }

    @Test fun `first write creates directory and exact byte limit does not rotate early`() {
        val target = File(folder.root, "logs/packages/20260928_190000_000.log")
        assertFalse(requireNotNull(target.parentFile).exists())
        assertEquals(target, KiyoriPackageLogFiles.append(target, "1234", 8, 5))
        assertEquals(target, KiyoriPackageLogFiles.append(target, "5678", 8, 5))
        val next = KiyoriPackageLogFiles.append(target, "9", 8, 5)
        assertNotEquals(target, next)
        assertEquals("12345678", target.readText())
        assertEquals("9", next.readText())
    }

    @Test fun `invalid oversized record does not create any output`() {
        val target = File(folder.root, "logs/packages/20260928_190000_000.log")
        assertThrows(IllegalArgumentException::class.java) { KiyoriPackageLogFiles.append(target, "中文", 5, 5) }
        assertFalse(requireNotNull(target.parentFile).exists())
    }
}
