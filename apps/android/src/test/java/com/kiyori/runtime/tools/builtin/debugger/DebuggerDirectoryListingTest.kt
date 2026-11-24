package com.kiyori.runtime.tools.builtin.debugger

import com.kiyori.feature.files.components.DirectoryErrorCategory
import com.kiyori.feature.files.components.classifyDirectoryError
import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import org.junit.Assert.*
import org.junit.Test

class DebuggerDirectoryListingTest {

    @Test
    fun `normal external storage prefers direct local listing while Android data and obb stay privileged`() {
        assertTrue(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/storage/emulated/0"))
        assertTrue(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/storage/emulated/0/我的文件"))
        assertTrue(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/storage/emulated/0/Download/"))
        assertTrue(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/sdcard/DCIM"))
        assertTrue(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/storage/1234-5678/Movies"))

        assertTrue(DebuggerFileSystemTools.isScopedStorageRestrictedPath("/storage/emulated/0/Android/data"))
        assertTrue(DebuggerFileSystemTools.isScopedStorageRestrictedPath("/storage/emulated/0/Android/data/com.example/files"))
        assertTrue(DebuggerFileSystemTools.isScopedStorageRestrictedPath("/storage/emulated/0/android/OBB/com.game"))
        assertTrue(DebuggerFileSystemTools.isScopedStorageRestrictedPath("/sdcard/Android/data"))
        assertFalse(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/storage/emulated/0/Android/data"))
        assertFalse(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/storage/emulated/0/Android/obb/com.game"))

        assertFalse(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/"))
        assertFalse(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/data"))
        assertFalse(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/system"))
        assertFalse(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/storage"))
        assertFalse(DebuggerFileSystemTools.shouldPreferDirectLocalListing("/storage/emulated"))
    }

    @Test
    fun `ls parser preserves spaces, handles CJK, device nodes, SELinux markers, symlinks, and POSIX dates`() {
        val sample = listOf(
            "total 64",
            "drwxrwx--x 2 1000 1000 4096 2026-11-20 08:15 .",
            "drwxrwx--x 2 1000 1000 4096 2026-11-20 08:15 ..",
            "drwxrwx---. 4 1023 1023 4096 2026-11-24 18:30 我的文件",
            "drwxrwx--- 2 1023 1023 4096 2026-11-24 18:30 尾随空格 ",
            "-rw-rw---- 1 1023 1023 128 2026-11-24 18:30  前置与多  空格.txt",
            "lrwxrwxrwx 1 0 0 21 2026-01-01 00:00 sdcard -> /storage/self/primary",
            "crw-rw-rw- 1 0 0 1, 3 2026-01-01 00:00 null",
            "?--------- ? ? ? ? ? metadata",
            "-rw-r--r-- 1 0 0 512 Mar 14  2025 legacy.conf",
        ).joinToString("\n")

        val entries = DebuggerFileSystemTools.parseListingLines(sample)
        assertEquals(6, entries.size)

        val chinese = entries[0]
        assertEquals("我的文件", chinese.name)
        assertTrue(chinese.isDirectory)
        assertNotNull(chinese.lastModifiedEpochMillis)

        val trailingSpace = entries[1]
        assertEquals("尾随空格 ", trailingSpace.name)
        assertTrue(trailingSpace.isDirectory)

        val multiSpace = entries[2]
        assertEquals(" 前置与多  空格.txt", multiSpace.name)
        assertFalse(multiSpace.isDirectory)
        assertEquals(128L, multiSpace.size)

        val symlink = entries[3]
        assertEquals("sdcard", symlink.name)
        assertFalse(symlink.isDirectory)
        assertTrue(symlink.permissions.startsWith("l"))

        val charDev = entries[4]
        assertEquals("null", charDev.name)
        assertFalse("Character devices must not be treated as directories", charDev.isDirectory)
        assertEquals(0L, charDev.size)

        val posix = entries[5]
        assertEquals("legacy.conf", posix.name)
        assertEquals(512L, posix.size)
        assertNotNull(posix.lastModifiedEpochMillis)
    }

    @Test
    fun `partial lstat failures keep readable directory output while opendir failures still fail`() {
        val partialStdout = """
            total 16
            drwxr-xr-x 2 0 0 4096 2026-11-24 00:00 system
            ?--------- ? ? ? ? ? metadata
        """.trimIndent()
        val parsed = DebuggerFileSystemTools.parseListingLines(partialStdout)
        assertTrue(DebuggerFileSystemTools.hasDirectoryListingOutput(partialStdout, parsed))

        val emptyDirStdout = "total 0\ndrwxr-xr-x 2 0 0 4096 2026-11-24 00:00 .\ndrwxr-xr-x 2 0 0 4096 2026-11-24 00:00 ..\n"
        assertTrue(DebuggerFileSystemTools.hasDirectoryListingOutput(emptyDirStdout, emptyList()))

        assertFalse(DebuggerFileSystemTools.hasDirectoryListingOutput("", emptyList()))
    }

    @Test
    fun `identity labels and directory error classification distinguish ADB UID 2000 from missing path`() {
        assertEquals(
            "Shizuku ADB (UID 2000)",
            DebuggerFileSystemTools.formatListingIdentityLabel(true, AndroidPermissionLevel.DEBUGGER, 2000),
        )
        assertEquals(
            "Shizuku Root (UID 0)",
            DebuggerFileSystemTools.formatListingIdentityLabel(true, AndroidPermissionLevel.DEBUGGER, 0),
        )
        assertEquals(
            "Root (UID 0)",
            DebuggerFileSystemTools.formatListingIdentityLabel(true, AndroidPermissionLevel.ROOT, 2000),
        )

        val rootRequired = classifyDirectoryError(
            "/data",
            "无法读取目录（Shizuku ADB (UID 2000)，退出码 1）：configuredLevel=STANDARD, shizukuUid=2000\nls: /data/: Permission denied",
        )
        assertEquals(DirectoryErrorCategory.REQUIRES_ROOT, rootRequired.category)

        val notFound = classifyDirectoryError(
            "/storage/emulated/0/我的文件",
            "无法读取目录（Shizuku ADB (UID 2000)，退出码 1）：ls: /storage/emulated/0/我的文件/: No such file or directory",
        )
        assertEquals(DirectoryErrorCategory.NOT_FOUND, notFound.category)
    }
}
