package com.ai.assistance.operit.core.tools.defaultTool.standard

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

class LocalVerifiedMoveTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root.toPath()
    private val commit: (Path, Path) -> Unit = { from, to -> Files.move(from, to) }

    @Test fun `production move works when Android forbids querying file stores`() {
        val from = Files.writeString(root.resolve("source"), "original")
        val to = root.resolve("target")
        org.mockito.Mockito.mockStatic(Files::class.java) { invocation ->
            if (invocation.method.name == "getFileStore") throw SecurityException("getFileStore")
            invocation.callRealMethod()
        }.use {
            verifiedMoveLocal(from, to, commit)
            assertFalse(Files.exists(from))
            assertEquals("original", Files.readString(to))
        }
    }

    // 与现有删除回归相同：Windows 枚举缓存属性与直接读取不同，使用 Android inode/mtime 投影。
    @Test fun `cross volume nested move removes source only after complete verified publication`() = withAndroidManagedAttributes {
        val from = Files.createDirectories(root.resolve("source/deep" )).parent
        Files.writeString(from.resolve("deep/中文.txt"), "完整内容")
        // 固定建树完成后的目录时间，避开 NTFS 枚举缓存中的延迟时间更新；生产仍逐项严格复核。
        Files.setLastModifiedTime(from.resolve("deep"), java.nio.file.attribute.FileTime.fromMillis(1_000_000))
        Files.setLastModifiedTime(from, java.nio.file.attribute.FileTime.fromMillis(1_000_000))
        val to = root.resolve("target")
        verifiedMoveLocal(from, to, { staged, target ->
            if (staged == from && target == to) throw CrossDeviceMoveException()
            if (target == to) assertTrue(Files.exists(from.resolve("deep/中文.txt")))
            commit(staged, target)
        })
        assertFalse(Files.exists(from))
        assertEquals("完整内容", Files.readString(to.resolve("deep/中文.txt")))
    }

    @Test fun `source mutation after publication retains source and verified target`() {
        val from = Files.writeString(root.resolve("source"), "original")
        val to = root.resolve("target")
        val failure = assertThrows(LocalCopyException::class.java) {
            verifiedMoveLocal(from, to, { staged, target ->
                if (staged == from && target == to) throw CrossDeviceMoveException()
                commit(staged, target)
                if (target == to) Files.writeString(from, "concurrently modified")
            })
        }
        assertEquals(FileCopyErrorCode.SOURCE_RETAINED, failure.code)
        assertEquals("original", Files.readString(to))
        assertEquals("concurrently modified", Files.readString(from))
    }

    @Test fun `conflict never deletes source or overwrites target`() {
        val from = Files.writeString(root.resolve("source"), "original")
        val to = Files.writeString(root.resolve("target"), "existing")
        val failure = assertThrows(LocalCopyException::class.java) {
            verifiedMoveLocal(from, to, commit)
        }
        assertEquals(FileCopyErrorCode.CONFLICT, failure.code)
        assertEquals("original", Files.readString(from))
        assertEquals("existing", Files.readString(to))
    }

    @Test fun `same volume uses one atomic move without copy staging`() {
        val from = Files.writeString(root.resolve("source"), "original")
        val to = root.resolve("target")
        var calls = 0
        verifiedMoveLocal(from, to, { source, destination ->
            calls++; assertEquals(from, source); commit(source, destination)
        })
        assertEquals(1, calls)
        assertFalse(Files.exists(from))
        assertEquals("original", Files.readString(to))
    }

    @Test fun `both mount directions move files and nested trees without file store access`() = withAndroidManagedAttributes {
        val android = Files.createDirectory(root.resolve("android"))
        val linux = Files.createDirectory(root.resolve("linux"))
        for ((sourceRoot, targetRoot) in listOf(android to linux, linux to android)) {
            for (directory in listOf(false, true)) {
                val from = sourceRoot.resolve(if (directory) "目录" else "文件.txt")
                val to = targetRoot.resolve(from.fileName)
                if (directory) {
                    Files.createDirectories(from.resolve("deep/empty"))
                    Files.writeString(from.resolve("deep/中文.txt"), "完整内容")
                    listOf(from.resolve("deep/empty"), from.resolve("deep"), from).forEach {
                        Files.setLastModifiedTime(it, java.nio.file.attribute.FileTime.fromMillis(1_000_000))
                    }
                } else Files.writeString(from, "完整内容")
                var crossMountAttempts = 0
                verifiedMoveLocal(from, to) { source, target ->
                    if (source == from && target == to) {
                        crossMountAttempts++
                        throw CrossDeviceMoveException()
                    }
                    if (source == from) assertEquals("完整内容", Files.readString(if (directory) to.resolve("deep/中文.txt") else to))
                    commit(source, target)
                }
                assertEquals(1, crossMountAttempts)
                assertFalse(Files.exists(from))
                assertEquals("完整内容", Files.readString(if (directory) to.resolve("deep/中文.txt") else to))
                if (directory) assertTrue(Files.isDirectory(to.resolve("deep/empty")))
            }
            // 下一方向使用新的名字，目标已存在的副本不得被覆盖。
            Files.move(targetRoot.resolve("文件.txt"), targetRoot.resolve("已移动文件.txt"))
            Files.move(targetRoot.resolve("目录"), targetRoot.resolve("已移动目录"))
        }
    }

    @Test fun `permission unsupported and unknown rename failures never trigger copying`() {
        for ((index, failure) in listOf(
            java.nio.file.AccessDeniedException("permission"),
            LocalCopyException(FileCopyErrorCode.UNSUPPORTED, "unsupported"),
            java.io.IOException("EXDEV text is not a typed errno"),
        ).withIndex()) {
            val from = Files.writeString(root.resolve("source$index"), "original")
            val to = root.resolve("target$index")
            var calls = 0
            assertSame(failure, assertThrows(java.io.IOException::class.java) {
                verifiedMoveLocal(from, to) { _, _ -> calls++; throw failure }
            })
            assertEquals(1, calls)
            assertEquals("original", Files.readString(from))
            assertFalse(Files.exists(to))
        }
    }

    @Test fun `destination racing with cross mount publication retains source and competing target`() {
        val from = Files.writeString(root.resolve("source"), "original")
        val to = root.resolve("target")
        val failure = assertThrows(LocalCopyException::class.java) {
            verifiedMoveLocal(from, to) { source, target ->
                if (source == from && target == to) throw CrossDeviceMoveException()
                if (target == to) Files.writeString(to, "competing writer")
                commit(source, target)
            }
        }
        assertEquals(FileCopyErrorCode.CONFLICT, failure.code)
        assertEquals("original", Files.readString(from))
        assertEquals("competing writer", Files.readString(to))
        Files.list(root).use { assertEquals(2L, it.count()) }
    }

    @Test fun `source isolation failure reports published copy and leaves both files`() {
        val from = Files.writeString(root.resolve("source"), "original")
        val to = root.resolve("target")
        val failure = assertThrows(LocalCopyException::class.java) {
            verifiedMoveLocal(from, to) { source, target ->
                if (source == from && target == to) throw CrossDeviceMoveException()
                if (source == from) throw java.nio.file.AccessDeniedException("source parent denied")
                commit(source, target)
            }
        }
        assertEquals(FileCopyErrorCode.SOURCE_RETAINED, failure.code)
        assertEquals("original", Files.readString(from))
        assertEquals("original", Files.readString(to))
        Files.list(root).use { assertEquals(2L, it.count()) }
    }

    @Test fun `same location and descendant targets fail before native submission`() {
        val from = Files.createDirectory(root.resolve("source"))
        Files.writeString(from.resolve("item"), "original")
        for (to in listOf(from, from.resolve("nested"))) {
            assertThrows(IllegalArgumentException::class.java) {
                verifiedMoveLocal(from, to) { _, _ -> fail("Must not submit") }
            }
        }
        assertEquals("original", Files.readString(from.resolve("item")))
    }
}
