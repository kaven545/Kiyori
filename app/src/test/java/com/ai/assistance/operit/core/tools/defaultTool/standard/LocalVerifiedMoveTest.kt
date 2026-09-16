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

    // 与现有删除回归相同：Windows 枚举缓存属性与直接读取不同，使用 Android inode/mtime 投影。
    @Test fun `cross volume nested move removes source only after complete verified publication`() = withAndroidManagedAttributes {
        val from = Files.createDirectories(root.resolve("source/deep" )).parent
        Files.writeString(from.resolve("deep/中文.txt"), "完整内容")
        // 固定建树完成后的目录时间，避开 NTFS 枚举缓存中的延迟时间更新；生产仍逐项严格复核。
        Files.setLastModifiedTime(from.resolve("deep"), java.nio.file.attribute.FileTime.fromMillis(1_000_000))
        Files.setLastModifiedTime(from, java.nio.file.attribute.FileTime.fromMillis(1_000_000))
        val to = root.resolve("target")
        verifiedMoveLocal(from, to, { staged, target ->
            if (target == to) assertTrue(Files.exists(from.resolve("deep/中文.txt")))
            commit(staged, target)
        }, sameFileStore = { _, _ -> false })
        assertFalse(Files.exists(from))
        assertEquals("完整内容", Files.readString(to.resolve("deep/中文.txt")))
    }

    @Test fun `source mutation after publication retains source and verified target`() {
        val from = Files.writeString(root.resolve("source"), "original")
        val to = root.resolve("target")
        val failure = assertThrows(LocalCopyException::class.java) {
            verifiedMoveLocal(from, to, { staged, target ->
                commit(staged, target)
                if (target == to) Files.writeString(from, "concurrently modified")
            }, sameFileStore = { _, _ -> false })
        }
        assertEquals(FileCopyErrorCode.SOURCE_RETAINED, failure.code)
        assertEquals("original", Files.readString(to))
        assertEquals("concurrently modified", Files.readString(from))
    }

    @Test fun `conflict never deletes source or overwrites target`() {
        val from = Files.writeString(root.resolve("source"), "original")
        val to = Files.writeString(root.resolve("target"), "existing")
        val failure = assertThrows(LocalCopyException::class.java) {
            verifiedMoveLocal(from, to, commit, sameFileStore = { _, _ -> false })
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
        }, sameFileStore = { _, _ -> true })
        assertEquals(1, calls)
        assertFalse(Files.exists(from))
        assertEquals("original", Files.readString(to))
    }
}
