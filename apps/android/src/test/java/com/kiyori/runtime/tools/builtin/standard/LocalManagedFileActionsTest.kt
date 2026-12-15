package com.kiyori.runtime.tools.builtin.standard

import java.nio.file.*
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Windows NIO 不提供 fileKey；只在故障注入中投影 Android 的稳定身份和 mtime 别名。
 * 真实目录遍历、读写、移动与删除继续执行，Linux 使用原 key，Windows 用稳定 birthtime 作为夹具身份。
 */
internal fun withAndroidManagedAttributes(block: () -> Unit) {
    fun androidAttributes(attributes: java.nio.file.attribute.BasicFileAttributes) =
        object : java.nio.file.attribute.BasicFileAttributes by attributes {
            override fun fileKey(): Any = attributes.fileKey() ?: attributes.creationTime()
            override fun creationTime() = attributes.lastModifiedTime()
        }
    var walking = false
    org.mockito.Mockito.mockStatic(Files::class.java) { invocation ->
        if (invocation.method.name == "getFileStore") throw SecurityException("getFileStore")
        if (invocation.method.name == "walkFileTree" && invocation.arguments.size == 4 && !walking) {
            val visitor = invocation.getArgument<FileVisitor<Path>>(3)
            // Windows 目录流可直接提供缓存属性，绕过 Files.readAttributes；两种读取路径须一致。
            val androidVisitor = object : FileVisitor<Path> by visitor {
                override fun preVisitDirectory(dir: Path, attrs: java.nio.file.attribute.BasicFileAttributes) =
                    visitor.preVisitDirectory(dir, androidAttributes(attrs))
                override fun visitFile(file: Path, attrs: java.nio.file.attribute.BasicFileAttributes) =
                    visitor.visitFile(file, androidAttributes(attrs))
            }
            walking = true
            try { Files.walkFileTree(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2), androidVisitor) }
            finally { walking = false }
        } else {
            val result = invocation.callRealMethod()
            if (invocation.method.name == "readAttributes" && result is java.nio.file.attribute.BasicFileAttributes)
                androidAttributes(result) else result
        }
    }.use { block() }
}

class LocalManagedFileActionsTest {

    @Test fun `Android directory creation time alias does not reject own child deletions`() {
        fun attributes(modified: Long, key: String, created: Long = modified): java.nio.file.attribute.BasicFileAttributes {
            val attributes = org.mockito.kotlin.mock<java.nio.file.attribute.BasicFileAttributes>()
            org.mockito.kotlin.whenever(attributes.isDirectory).thenReturn(true)
            org.mockito.kotlin.whenever(attributes.fileKey()).thenReturn(key)
            org.mockito.kotlin.whenever(attributes.lastModifiedTime()).thenReturn(java.nio.file.attribute.FileTime.fromMillis(modified))
            org.mockito.kotlin.whenever(attributes.creationTime()).thenReturn(java.nio.file.attribute.FileTime.fromMillis(created))
            return attributes
        }
        assertTrue(sameManagedDirectoryIdentity(attributes(10, "inode"), attributes(20, "inode")))
        assertFalse(sameManagedDirectoryIdentity(attributes(10, "inode"), attributes(20, "replacement")))
        assertFalse(sameManagedDirectoryIdentity(attributes(10, "inode", 1), attributes(20, "inode", 2)))
        assertTrue(sameManagedDirectoryIdentity(attributes(10, "inode", 1), attributes(20, "inode", 1)))
    }
    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root.toPath()

    @Test fun readFileDigestMustBeAnExplicitAndroidOnlyRequest() {
        val args = listOf("path" to "/storage/emulated/0/Download/report.pdf", "environment" to "android", "digest_only" to "sha256")
        fun tool(parameters: List<Pair<String, String>>) = com.ai.assistance.operit.data.model.AITool("read_file",
            parameters.map { com.ai.assistance.operit.data.model.ToolParameter(it.first, it.second) })
        assertEquals(ArtifactDigestRequest(args[0].second, null), requireDigestRequest(tool(args)))
        val hash = "a1".repeat(32)
        val request = requireDigestRequest(tool(args.dropLast(1) + ("digest_only" to hash.uppercase())))
        assertTrue(request.result(hash).success)
        val mismatch = request.result("0".repeat(64))
        assertFalse(mismatch.success)
        assertTrue(mismatch.error!!.contains("mismatch"))
        for (invalid in listOf(args.drop(1), args - args[1], args + args.first(), args + ("direct_image" to "true"),
            args + ("intent" to "send"), args.dropLast(1) + ("digest_only" to "md5"),
            args.dropLast(1) + ("digest_only" to "0".repeat(63)),
            args.dropLast(1) + ("digest_only" to "x".repeat(64)),
            args.drop(1) + ("path" to "/storage/../private")) +
            listOf("linux", "ssh", "root", "repo:test", "network:smb").map { args - args[1] + ("environment" to it) }
        ) assertThrows(IllegalArgumentException::class.java) { requireDigestRequest(tool(invalid)) }
        for (all in listOf(com.kiyori.runtime.config.SystemToolPrompts.getAIAllCategoriesCn(),
            com.kiyori.runtime.config.SystemToolPrompts.getAIAllCategoriesEn())) {
            val read = all.flatMap { it.tools }.single { it.name == "read_file" }
            assertFalse(checkNotNull(read.parametersStructured).single { it.name == "digest_only" }.required)
        }
    }

    @Test fun readFileDigestReportsNonAndroidEnvironmentSeparatelyFromInvalidArguments(): Unit =
        kotlinx.coroutines.runBlocking {
            val args = listOf("path" to "/storage/emulated/0/Download/report.pdf", "environment" to "android", "digest_only" to "sha256")
            fun tool(parameters: List<Pair<String, String>>) = com.ai.assistance.operit.data.model.AITool("read_file",
                parameters.map { com.ai.assistance.operit.data.model.ToolParameter(it.first, it.second) })
            val unusedRoot: () -> String = { error("Rejected digest requests must fail before resolving the Android root") }
            for (environment in listOf("linux", "ssh", "root", "repo:test", "network:smb", "")) {
                val request = tool(args - args[1] + ("environment" to environment))
                assertTrue(com.kiyori.runtime.tools.digestEnvironmentError(request)!!.contains("only supported"))
                val result = com.kiyori.runtime.tools.readArtifactDigest(request, unusedRoot)
                assertFalse(result.success)
                val error = result.error!!
                assertTrue(error.contains("only supported"))
                assertTrue(error.contains("Android"))
                assertFalse(error.startsWith("Supply only an absolute normalized path"))
            }
            // 缺少 environment、缺少 path、多余参数、非法摘要或非规范路径仍沿用原通用错误。
            val missingEnvironment = tool(args - args[1])
            assertNull(com.kiyori.runtime.tools.digestEnvironmentError(missingEnvironment))
            for (invalid in listOf(
                missingEnvironment,
                tool(args.drop(1)),
                tool(args.dropLast(1)),
                tool(args + ("intent" to "send")),
                tool(args.dropLast(1) + ("digest_only" to "md5")),
                tool(args.dropLast(1) + ("digest_only" to "0".repeat(63))),
                tool(args.drop(1) + ("path" to "/storage/../private")),
            )) {
                assertNull(com.kiyori.runtime.tools.digestEnvironmentError(invalid))
                val result = com.kiyori.runtime.tools.readArtifactDigest(invalid, unusedRoot)
                assertFalse(result.success)
                assertTrue(result.error!!.startsWith("Supply only an absolute normalized path, environment=android"))
            }
            assertNull(com.kiyori.runtime.tools.digestEnvironmentError(tool(args)))
        }

    @Test fun artifactDigestReadsBoundedBytesAndNeverPublishesChangedOrCancelledContent() {
        val folder = Files.createDirectory(root.resolve("output"))
        val file = Files.write(folder.resolve("report"), ByteArray(150000) { it.toByte() })
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, artifactDigest(folder, file) {})
        assertThrows(IllegalArgumentException::class.java) { artifactDigest(folder, root.resolve("other")) {} }
        assertThrows(IllegalArgumentException::class.java) { artifactDigest(folder, folder) {} }
        val huge = folder.resolve("large")
        java.io.RandomAccessFile(huge.toFile(), "rw").use { it.setLength(64L * 1024 * 1024 + 1) }
        assertThrows(IllegalArgumentException::class.java) { artifactDigest(folder, huge) {} }
        val link = Files.createSymbolicLink(folder.resolve("link"), file)
        assertThrows(IllegalArgumentException::class.java) { artifactDigest(folder, link) {} }
        var reads = 0
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            artifactDigest(folder, file) { if (++reads == 2) throw kotlinx.coroutines.CancellationException() }
        }
        var modified = false
        assertThrows(IllegalStateException::class.java) {
            artifactDigest(folder, file) {
                if (!modified) {
                    modified = true
                    Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(1000))
                }
            }
        }
    }
    private val commit: (Path, Path) -> Unit = { from, to -> Files.move(from, to) }
    private fun attributes(directory: Boolean = true, key: String? = "inode", modified: Long = 10,
        created: Long = modified, size: Long = 0): java.nio.file.attribute.BasicFileAttributes =
        org.mockito.kotlin.mock<java.nio.file.attribute.BasicFileAttributes>().also {
            org.mockito.kotlin.whenever(it.isDirectory).thenReturn(directory)
            org.mockito.kotlin.whenever(it.isRegularFile).thenReturn(!directory)
            org.mockito.kotlin.whenever(it.fileKey()).thenReturn(key)
            org.mockito.kotlin.whenever(it.lastModifiedTime()).thenReturn(java.nio.file.attribute.FileTime.fromMillis(modified))
            org.mockito.kotlin.whenever(it.creationTime()).thenReturn(java.nio.file.attribute.FileTime.fromMillis(created))
            org.mockito.kotlin.whenever(it.size()).thenReturn(size)
        }

    private fun snapshot(vararg entries: Pair<String, java.nio.file.attribute.BasicFileAttributes>) =
        ManagedSnapshot(entries.map { ManagedEntry(it.first, it.second) }.sortedBy { it.relative }, "unused")

    @Test fun `moved root accepts Android mtime alias and stable true birth time`() {
        assertNull(managedTreeChangeAfterMove(snapshot("" to attributes()), snapshot("" to attributes(modified = 20))))
        assertNull(managedTreeChangeAfterMove(snapshot("" to attributes(created = 1)), snapshot("" to attributes(modified = 20, created = 1))))
    }

    @Test fun `moved root rejects replacement missing identity size type and true birth time changes`() {
        val before = snapshot("" to attributes())
        listOf(attributes(key = "replacement", modified = 20), attributes(size = 1, modified = 20),
            attributes(directory = false), attributes(created = 2, modified = 20)).forEach { changed ->
            assertNotNull(managedTreeChangeAfterMove(before, snapshot("" to changed)))
        }
        assertNotNull(managedTreeChangeAfterMove(snapshot("" to attributes(key = null)), snapshot("" to attributes(key = null, modified = 20))))
        // 无 fileKey 的兼容读取仍可完整比较；只有时间变化时不能套用根目录豁免。
        assertNull(managedTreeChangeAfterMove(snapshot("" to attributes(key = null)), snapshot("" to attributes(key = null))))
        assertNotNull(managedTreeChangeAfterMove(snapshot("" to attributes(created = 1)), snapshot("" to attributes(created = 2))))
    }

    @Test fun `root regular files and descendant directories retain strict timestamps`() {
        assertNotNull(managedTreeChangeAfterMove(snapshot("" to attributes(directory = false)),
            snapshot("" to attributes(directory = false, modified = 20))))
        assertNotNull(managedTreeChangeAfterMove(snapshot("" to attributes(), "child" to attributes()),
            snapshot("" to attributes(modified = 20), "child" to attributes(modified = 20))))
    }

    @Test fun `moved tree compares every relative path and entry count`() {
        val before = snapshot("" to attributes(), "old" to attributes(directory = false))
        assertNotNull(managedTreeChangeAfterMove(before, snapshot("" to attributes())))
        assertNotNull(managedTreeChangeAfterMove(before, snapshot("" to attributes(), "renamed" to attributes(directory = false))))
        assertNotNull(managedTreeChangeAfterMove(before, snapshot("" to attributes(), "old" to attributes(directory = false), "new" to attributes())))
    }

    private fun tree(): Path = Files.createDirectories(root.resolve("资料/empty")).parent.also {
        Files.write(it.resolve("内容.txt"), "abc".toByteArray())
    }
    @Test fun `permanent directory delete tolerates F2FS root mtime update during isolation`() = withAndroidManagedAttributes {
        val source = tree()
        deleteManagedEntry(source, inspectManagedTree(source).fingerprint) { from, to ->
            commit(from, to)
            Files.setLastModifiedTime(to, java.nio.file.attribute.FileTime.fromMillis(1234567890000))
        }
        assertFalse(Files.exists(source))
        assertTrue(folder.root.list()!!.isEmpty())
    }

    @Test fun `real descendant changes during directory isolation are restored without deleting bytes`() = withAndroidManagedAttributes {
        val source = tree()
        var first = true
        val error = assertThrows(java.io.IOException::class.java) {
            deleteManagedEntry(source, inspectManagedTree(source).fingerprint) { from, to ->
                commit(from, to)
                if (first) {
                    first = false
                    Files.writeString(to.resolve("内容.txt"), "changed bytes")
                    Files.setLastModifiedTime(to, java.nio.file.attribute.FileTime.fromMillis(1234567890000))
                }
            }
        }
        assertTrue(error.message!!.contains("内容.txt"))
        assertEquals("changed bytes", Files.readString(source.resolve("内容.txt")))
        assertTrue(Files.isDirectory(source.resolve("empty")))
        assertEquals(listOf("资料"), folder.root.list()!!.toList())
    }

    @Test fun `replacement created at original path survives successful directory deletion`() = withAndroidManagedAttributes {
        val source = tree()
        deleteManagedEntry(source, inspectManagedTree(source).fingerprint) { from, to ->
            commit(from, to)
            Files.createDirectory(source)
            Files.writeString(source.resolve("new.txt"), "new owner")
            Files.setLastModifiedTime(to, java.nio.file.attribute.FileTime.fromMillis(1234567890000))
        }
        assertEquals("new owner", Files.readString(source.resolve("new.txt")))
        assertEquals(listOf("new.txt"), source.toFile().list()!!.toList())
        assertEquals(listOf("资料"), folder.root.list()!!.toList())
    }

    @Test fun `inspection counts full tree and metadata changes invalidate fingerprint`() {
        val source = tree()
        val before = inspectManagedTree(source)
        assertEquals(3L, before.bytes)
        assertEquals(3, before.entries.size)
        Files.write(source.resolve("new"), byteArrayOf(4))
        assertNotEquals(before.fingerprint, inspectManagedTree(source).fingerprint)
    }
    @Test fun `confirmed delete removes only chosen tree including empty directories`() {
        val source = tree(); val sibling = Files.write(root.resolve("keep"), byteArrayOf(9))
        deleteManagedEntry(source, inspectManagedTree(source).fingerprint, commit)
        assertFalse(Files.exists(source)); assertArrayEquals(byteArrayOf(9), Files.readAllBytes(sibling))
        assertEquals(listOf("keep"), folder.root.list()!!.toList())
    }
    @Test fun `changed tree is rejected before isolation or deletion`() {
        val source = tree(); val fingerprint = inspectManagedTree(source).fingerprint
        Files.write(source.resolve("late"), byteArrayOf(1))
        assertThrows(IllegalStateException::class.java) { deleteManagedEntry(source, fingerprint) { _, _ -> fail("must not commit") } }
        assertTrue(Files.exists(source.resolve("late")))
    }
    @Test fun `replacement during isolation restores source and does not delete it`() {
        val source = Files.write(root.resolve("note"), byteArrayOf(1))
        val fingerprint = inspectManagedTree(source).fingerprint
        var first = true
        assertThrows(java.io.IOException::class.java) {
            deleteManagedEntry(source, fingerprint) { from, to ->
                if (first) { Files.write(from, byteArrayOf(2, 3)); first = false }
                commit(from, to)
            }
        }
        assertArrayEquals(byteArrayOf(2, 3), Files.readAllBytes(source))
        assertEquals(1, folder.root.list()!!.size)
    }
    @Test fun `failed restore retains isolated data and never overwrites competing source`() {
        val source = Files.write(root.resolve("note"), byteArrayOf(1))
        val fingerprint = inspectManagedTree(source).fingerprint
        var first = true
        val error = assertThrows(LocalCopyException::class.java) {
            deleteManagedEntry(source, fingerprint) { from, to ->
                if (first) {
                    Files.write(from, byteArrayOf(2, 3)); commit(from, to)
                    Files.write(source, byteArrayOf(9)); first = false
                } else commit(from, to)
            }
        }
        assertNotNull(error.stagingPath)
        assertArrayEquals(byteArrayOf(9), Files.readAllBytes(source))
        assertArrayEquals(byteArrayOf(2, 3), Files.readAllBytes(Paths.get(error.stagingPath!!).resolve("payload")))
    }
    @Test fun `ZIP preserves root unicode empty folders and bytes`() {
        val source = tree(); val target = root.resolve("archive.zip")
        zipManagedEntry(source, target, commit)
        ZipFile(target.toFile()).use { zip ->
            assertNotNull(zip.getEntry("资料/empty/"))
            assertEquals("abc", zip.getInputStream(zip.getEntry("资料/内容.txt")).reader().readText())
        }
        assertTrue(Files.exists(source)); assertEquals(2, folder.root.list()!!.size)
    }
    @Test fun `ZIP target conflict preserves existing archive and cleans staging`() {
        val source = tree(); val target = Files.write(root.resolve("archive.zip"), byteArrayOf(7))
        assertThrows(FileAlreadyExistsException::class.java) { zipManagedEntry(source, target, commit) }
        assertArrayEquals(byteArrayOf(7), Files.readAllBytes(target)); assertEquals(2, folder.root.list()!!.size)
    }
    @Test fun `ZIP rejects destination inside source and linked inputs`() {
        val source = tree()
        assertThrows(IllegalArgumentException::class.java) { zipManagedEntry(source, source.resolve("archive.zip"), commit) }
        val external = Files.write(root.resolve("external"), byteArrayOf(9))
        Files.createSymbolicLink(source.resolve("link"), external)
        assertThrows(IllegalArgumentException::class.java) { inspectManagedTree(source) }
        assertArrayEquals(byteArrayOf(9), Files.readAllBytes(external))
    }
    @Test fun `ZIP tool default exclusions only match generated names and bytecode files`() {
        for (path in listOf("__pycache__", "a/__pycache__", "node_modules", "a/node_modules/pkg/x.js",
            ".git", "a/.git/logs/HEAD", ".pytest_cache", "a/.hg/hgrc", "a/.svn/entries")) {
            assertTrue(path, isZipToolDefaultExcluded(path, true))
            assertTrue(path, isZipToolDefaultExcluded(path, false))
        }
        assertTrue(isZipToolDefaultExcluded("src/cache.pyc", false))
        assertTrue(isZipToolDefaultExcluded("cache.pyc", false))
        assertFalse(isZipToolDefaultExcluded("", true))
        assertFalse(isZipToolDefaultExcluded("src/cache.pyc", true))
        for (path in listOf(".hidden/source.py", ".github/workflows/ci.yml", ".env.example",
            "src/my__pycache__/x.py", "src/node_modules_backup/x.js", "src/cache.pyc.bak", "src/build.py")) {
            assertFalse(path, isZipToolDefaultExcluded(path, false))
        }
    }

    @Test fun `ZIP tool default exclusions skip generated trees while explicit zip keeps them`() {
        val source = Files.createDirectory(root.resolve("project"))
        val contents = mapOf(
            "src/app.py" to "print('keep')",
            ".hidden/source.py" to "hidden source",
            ".github/workflows/ci.yml" to "name: ci",
            ".env.example" to "TOKEN=example",
            "README.txt" to "readme",
            ".gitignore" to "artifacts/",
            "__pycache__/app.cpython-311.pyc" to "cache",
            "src/cache.pyc" to "bytecode",
            "node_modules/pkg/index.js" to "dependency",
            ".git/logs/HEAD" to "git history",
            ".pytest_cache/v/cache/state" to "pytest",
            ".hg/hgrc" to "mercurial",
            ".svn/entries" to "subversion",
        )
        contents.forEach { (relative, text) ->
            val path = source.resolve(relative)
            Files.createDirectories(path.parent)
            Files.writeString(path, text)
        }
        // Windows 的目录时间戳可能在最后一次子项写入后延迟落盘；先固定目录时间再开始受管快照。
        val stableTimestamp = java.nio.file.attribute.FileTime.fromMillis(1_700_000_000_000L)
        source.toFile().walkTopDown().filter { it.isDirectory }.forEach { Files.setLastModifiedTime(it.toPath(), stableTimestamp) }
        fun archiveNames(name: String): Set<String> = ZipFile(root.resolve(name).toFile()).use { zip ->
            zip.entries().asSequence().map { it.name }.toSet()
        }

        val complete = root.resolve("complete.zip")
        zipManagedEntries(listOf(source), complete, commit)
        val all = archiveNames("complete.zip")
        for (expected in listOf("project/.git/logs/HEAD", "project/node_modules/pkg/index.js", "project/src/cache.pyc",
            "project/__pycache__/app.cpython-311.pyc", "project/.pytest_cache/v/cache/state", "project/.hg/hgrc",
            "project/.svn/entries")) {
            assertTrue("missing $expected from explicit caller archive", expected in all)
        }

        // 被排除目录中的链接不应让工具入口扫描失败；压缩期间被排除项的增减也不影响受管快照。
        val external = Files.writeString(root.resolve("external.txt"), "outside")
        Files.createSymbolicLink(source.resolve("node_modules/pkg/link.txt"), external)
        Files.createSymbolicLink(source.resolve("__pycache__/link.pyc"), external)
        val includedEntries = inspectManagedTreeFiltered(source, ::isZipToolDefaultExcluded).entries.size
        var activeChecks = 0
        var mutatedExcludedTree = false
        val filtered = root.resolve("filtered.zip")
        zipManagedEntries(
            listOf(source),
            filtered,
            commit,
            checkActive = {
                activeChecks++
                if (activeChecks == includedEntries + 1) {
                    Files.writeString(source.resolve("node_modules/new.js"), "created during zip")
                    Files.writeString(source.resolve("__pycache__/late.pyc"), "created during zip")
                    Files.delete(source.resolve("node_modules/pkg/index.js"))
                    mutatedExcludedTree = true
                }
            },
            exclude = ::isZipToolDefaultExcluded,
        )
        assertTrue("excluded tree was not mutated during compression", mutatedExcludedTree)
        val kept = archiveNames("filtered.zip")
        for (expected in listOf("project/src/app.py", "project/.hidden/source.py", "project/.github/workflows/ci.yml",
            "project/.env.example", "project/README.txt", "project/.gitignore")) {
            assertTrue("missing $expected in $kept", expected in kept)
        }
        for (excluded in listOf("__pycache__", ".pyc", "node_modules", ".git/", ".pytest_cache", ".hg/", ".svn/")) {
            assertTrue("unexpected $excluded in $kept", kept.none { it.contains(excluded) })
        }

        val explicitBytecode = Files.writeString(root.resolve("explicit.pyc"), "explicit source")
        val explicitArchive = root.resolve("explicit.zip")
        zipManagedEntries(listOf(explicitBytecode), explicitArchive, commit, exclude = ::isZipToolDefaultExcluded)
        assertEquals(setOf("explicit.pyc"), archiveNames("explicit.zip"))
    }

    @Test fun `ZIP tool descriptions document default exclusions`() {
        for (categories in listOf(com.kiyori.runtime.config.SystemToolPrompts.getAllCategoriesCn(),
            com.kiyori.runtime.config.SystemToolPrompts.getAllCategoriesEn())) {
            val description = categories.flatMap { it.tools }.single { it.name == "zip_files" }.description
            for (term in listOf("__pycache__", "*.pyc", ".git", "node_modules", ".pytest_cache", ".hg", ".svn")) {
                assertTrue("$term missing from: $description", description.contains(term))
            }
        }
    }
    @Test fun `SHA256 is content hash and cancelled inspection stops`() {
        val source = Files.write(root.resolve("abc"), "abc".toByteArray())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", managedSha256(source))
        assertThrows(kotlinx.coroutines.CancellationException::class.java) { inspectManagedTree(source) { throw kotlinx.coroutines.CancellationException() } }
    }
    @Test fun `atomic move supports another directory without deleting or merging targets`() {
        val source = tree(); val target = Files.createDirectory(root.resolve("other")).resolve("moved")
        moveLocalNoReplace(source, target, commit = commit)
        assertFalse(Files.exists(source)); assertEquals("abc", Files.readString(target.resolve("内容.txt")))
    }
    @Test fun `atomic move rejects descendant and leaves source on cross filesystem failure`() {
        val source = tree()
        assertThrows(IllegalArgumentException::class.java) { moveLocalNoReplace(source, source.resolve("nested"), commit = commit) }
        val target = Files.createDirectory(root.resolve("other")).resolve("moved")
        assertThrows(java.io.IOException::class.java) { moveLocalNoReplace(source, target) { _, _ -> throw java.io.IOException("EXDEV") } }
        assertTrue(Files.exists(source.resolve("内容.txt"))); assertFalse(Files.exists(target))
    }
}
