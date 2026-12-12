package com.kiyori.runtime.workspace

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kiyori.runtime.tools.builtin.standard.StandardFileSystemTools
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** 用 Android 绝对路径和真实二进制文件工具检查规则读入，不修改用户权限或已绑定的工作区。 */
@RunWith(AndroidJUnit4::class)
class WorkspaceRuleFileReaderAndroidTest {
    @Test fun standardProviderHonorsBoundsAndRejectsSymlink() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "rule-reader").toFile()
        val standard = StandardFileSystemTools(context)
        val primary = File(root, "AGENT.md")
        val secondary = File(root, "AGENTS.md")
        suspend fun inspect() = WorkspaceRuleFileReader.inspect(
            root.absolutePath, "android", { true }, standard::readFileBinary,
        )
        try {
            secondary.writeText("中文 <data>")
            val loaded = inspect()
            assertEquals("AGENTS.md", loaded.file?.name)
            assertEquals("中文 <data>", loaded.file?.content)
            primary.writeBytes(ByteArray(WorkspaceRuleFileReader.MAX_BYTES + 1) { 65 })
            val oversized = inspect()
            assertNull(oversized.file)
            assertEquals(WorkspaceRuleFileReader.Rejection.SIZE, oversized.rejection)
            Files.delete(primary.toPath())
            Files.createSymbolicLink(primary.toPath(), secondary.toPath())
            assertEquals(WorkspaceRuleFileReader.Rejection.PATH, inspect().rejection)
        } finally {
            Files.deleteIfExists(primary.toPath())
            Files.deleteIfExists(secondary.toPath())
            Files.deleteIfExists(root.toPath())
        }
    }
}
