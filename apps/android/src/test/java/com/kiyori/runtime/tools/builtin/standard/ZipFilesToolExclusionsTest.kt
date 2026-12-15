package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.platform.util.PathMapper
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = android.app.Application::class)
class ZipFilesToolExclusionsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `zip_files tool entry applies default exclusions while direct managed zip keeps all entries`() = runBlocking {
        val context = mock<Context>()
        whenever(context.filesDir).thenReturn(folder.root)
        val files = StandardFileSystemTools(context)
        fun mapped(path: String): File = File(PathMapper.mapLinuxPath(context, path))
        fun zipNames(path: Path): Set<String> = ZipFile(path.toFile()).use { zip ->
            zip.entries().asSequence().map { it.name }.toSet()
        }

        val project = mapped("/workspace/project")
        val contents = mapOf(
            "src/app.py" to "print('keep')",
            ".hidden/source.py" to "hidden source",
            ".github/workflows/ci.yml" to "name: ci",
            "__pycache__/app.cpython-311.pyc" to "cache",
            "src/cache.pyc" to "bytecode",
            "node_modules/pkg/index.js" to "dependency",
            ".git/logs/HEAD" to "git history",
            ".pytest_cache/v/cache/state" to "pytest",
            ".hg/hgrc" to "mercurial",
            ".svn/entries" to "subversion",
        )
        contents.forEach { (relative, text) ->
            val path = project.toPath().resolve(relative)
            Files.createDirectories(path.parent)
            Files.writeString(path, text)
        }

        // 文件管理器/删除/检查等直接调用者使用无过滤的托管压缩与扫描，不继承工具默认排除。
        val tree = inspectManagedTree(project.toPath())
        assertTrue(tree.entries.any { it.relative == ".git/logs/HEAD" })
        assertTrue(tree.entries.any { it.relative == "node_modules/pkg/index.js" })
        val explicitArchive = mapped("/workspace/explicit.zip").toPath()
        zipManagedEntries(listOf(project.toPath()), explicitArchive, { from, to -> Files.move(from, to) })
        val explicitNames = zipNames(explicitArchive)
        for (expected in listOf("project/.git/logs/HEAD", "project/node_modules/pkg/index.js", "project/src/cache.pyc",
            "project/__pycache__/app.cpython-311.pyc", "project/.pytest_cache/v/cache/state", "project/.hg/hgrc",
            "project/.svn/entries")) {
            assertTrue("missing $expected from explicit archive $explicitNames", expected in explicitNames)
        }

        val external = Files.writeString(mapped("/workspace/external.txt").toPath(), "outside")
        Files.createSymbolicLink(project.toPath().resolve("node_modules/pkg/link.txt"), external)
        Files.createSymbolicLink(project.toPath().resolve("__pycache__/link.pyc"), external)

        val result = files.zipFiles(AITool("zip_files", listOf(
            ToolParameter("environment", "linux"),
            ToolParameter("source", "/workspace/project"),
            ToolParameter("destination", "/workspace/project.zip"),
        )))
        assertTrue(checkNotNull(result.error), result.success)
        val names = zipNames(mapped("/workspace/project.zip").toPath())
        for (expected in listOf("project/src/app.py", "project/.hidden/source.py", "project/.github/workflows/ci.yml")) {
            assertTrue("missing $expected in $names", expected in names)
        }
        for (excluded in listOf("__pycache__", ".pyc", "node_modules", ".git/", ".pytest_cache", ".hg/", ".svn/")) {
            assertTrue("unexpected $excluded in $names", names.none { it.contains(excluded) })
        }
        assertFalse(names.any { it == "project/.git" || it.startsWith("project/.git/") })
    }
}
