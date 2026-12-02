package com.kiyori.feature.documents

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.json.JSONObject

internal data class DocumentOfficeRuntimePaths(val data: File, val cache: File, val libraries: File)

/**
 * 准备受 APK 签名保护的办公运行时资源，不持有文档内容。
 * 清单校验只证明打包/解包一致，不能代替真实引擎和格式验收。
 */
internal class DocumentOfficeRuntimeResources(
    private val privateRoot: File,
    private val report: (DocumentOfficeStartupStage) -> Unit = {},
    private val openAsset: (String) -> InputStream,
) {
    private data class Entry(val path: String, val bytes: Long, val hash: String, val unpack: Boolean)

    fun prepare(apk: File, nativeLibraryDirectory: File): DocumentOfficeRuntimePaths {
        report(DocumentOfficeStartupStage.MANIFEST)
        val resourceBytes = openAsset("office/manifest.json").use { readBounded(it, 8 * 1024 * 1024) }
        val nativeBytes = openAsset("office/native-manifest.json").use { readBounded(it, 128 * 1024) }
        val resources = JSONObject(resourceBytes.toString(Charsets.UTF_8))
        val native = JSONObject(nativeBytes.toString(Charsets.UTF_8))
        // 这里的 application_id 是已校验原生制品的构建身份，不是当前 APK 的安装包名。
        // 缓存/用户配置与 JNI bootstrap 始终使用调用方传入的私有目录，允许宿主改名和多用户。
        require(resources.getInt("schema") == 1 && resources.getString("artifact") == "office_resources" &&
            resources.getString("application_id") == "com.kiyori") { "办公资源清单不兼容" }
        require(native.getInt("schema") == 1 && native.getString("artifact") == "office_native" &&
            native.getString("abi") == "arm64-v8a" && native.getInt("android_api") == 26) { "办公核心清单不兼容" }
        val source = resources.getString("source_commit")
        require(source.matches(Regex("[0-9a-f]{40}")) && source == native.getString("source_commit") &&
            sha256(resourceBytes) == native.getString("resource_manifest_sha256")) { "办公核心与资源不是同一构建" }
        val entries = readEntries(resources, "files", resource = true)
        val libraries = readEntries(native, "libraries", resource = false)
        require(libraries.map { it.path }.toSet() == libraryNames) { "办公核心依赖清单不完整" }
        require(entries.map { it.path }.toSet().containsAll(requiredAssets)) { "办公初始化资源不完整" }
        require(entries.any { it.path.startsWith("unpack/profile/user/fonts/Liberation") } &&
            entries.any { it.path == "unpack/profile/user/fonts/opens___.ttf" }) { "办公随包字体缺失" }

        report(DocumentOfficeStartupStage.LIBRARIES)
        val nativeRoot = nativeLibraryDirectory.toPath()
        require(nativeRoot.isAbsolute && Files.isDirectory(nativeRoot, NOFOLLOW_LINKS)) { "办公库目录无效" }
        runParallel(libraries.map { entry ->
            Callable {
                val path = nativeRoot.resolve(entry.path)
                regularFile(path)
                require(Files.size(path) == entry.bytes) { "办公资源长度或摘要不符" }
                Files.newInputStream(path, NOFOLLOW_LINKS).use { verifyStream(it, entry) }
            }
        })
        // LOK 从 base APK 直接 mmap 读取，而非通过 AssetManager 解压；STORE 是实际启动要求。
        report(DocumentOfficeStartupStage.APK_ASSETS)
        val directEntries = entries.filterNot { it.unpack }
        ZipFile(apk).use { zip ->
            val wanted = directEntries.map { "assets/${it.path}" }.toSet()
            val counts = zip.entries().asSequence().filter { it.name in wanted }.groupingBy { it.name }.eachCount()
            require(wanted.all { counts[it] == 1 }) { "办公 APK 资源缺失或重复" }
            directEntries.forEach { entry ->
                val member = requireNotNull(zip.getEntry("assets/${entry.path}")) { "办公 APK 资源缺失" }
                require(!member.isDirectory && member.method == ZipEntry.STORED && member.size == entry.bytes) {
                    "办公 APK 直接读取资源必须完整且未压缩"
                }
            }
        }
        // 多线程分段校验未压缩 APK 资源，显著缩短冷启动哈希耗时；每个工作线程独立持只读 ZipFile 句柄。
        val workerCount = verifyWorkerCount(directEntries.size)
        if (workerCount <= 1) {
            ZipFile(apk).use { zip ->
                directEntries.forEach { entry ->
                    val member = requireNotNull(zip.getEntry("assets/${entry.path}")) { "办公 APK 资源缺失" }
                    zip.getInputStream(member).use { verifyStream(it, entry) }
                }
            }
        } else {
            val buckets = List(workerCount) { mutableListOf<Entry>() }
            directEntries.sortedByDescending { it.bytes }.forEachIndexed { index, entry ->
                buckets[index % workerCount] += entry
            }
            runParallel(buckets.filter { it.isNotEmpty() }.map { bucket ->
                Callable {
                    ZipFile(apk).use { zip ->
                        bucket.forEach { entry ->
                            val member = requireNotNull(zip.getEntry("assets/${entry.path}")) { "办公 APK 资源缺失" }
                            zip.getInputStream(member).use { verifyStream(it, entry) }
                        }
                    }
                }
            })
        }

        report(DocumentOfficeStartupStage.EXTRACT)
        require(privateRoot.isAbsolute) { "办公资源目录必须为绝对路径" }
        val requestedRoot = privateRoot.toPath().normalize()
        Files.createDirectories(requestedRoot)
        require(Files.isDirectory(requestedRoot, NOFOLLOW_LINKS)) { "办公资源目录不能是链接" }
        val root = requestedRoot.toRealPath()
        val bundle = "bundle-${sha256(resourceBytes + nativeBytes)}"
        val destination = root.resolve(bundle)
        val fontCache = destination.resolve("cache/fontconfig")
        val extracted = entries.filter { it.unpack }
        // 同一 UID 的多个入口也不能同时发布目录；锁不承担 native 初始化或文档串行化职责。
        FileChannel.open(root.resolve(".prepare.lock"), CREATE, WRITE, NOFOLLOW_LINKS).use { channel ->
            val lock = checkNotNull(channel.tryLock()) { "办公资源正在准备" }
            lock.use {
                if (Files.exists(destination, NOFOLLOW_LINKS)) {
                    require(Files.isDirectory(destination, NOFOLLOW_LINKS)) { "办公资源版本目录无效" }
                    validateExtracted(destination, extracted, fontCache)
                } else {
                    val staging = Files.createDirectory(root.resolve(".preparing-${UUID.randomUUID()}"))
                    try {
                        extracted.forEach { entry ->
                            val output = staging.resolve(entry.path.removePrefix("unpack/"))
                            Files.createDirectories(output.parent)
                            openAsset(entry.path).use { incoming ->
                                if (entry.path == fontConfig) {
                                    val bytes = readBounded(incoming, 1024 * 1024)
                                    require(bytes.size.toLong() == entry.bytes && sha256(bytes) == entry.hash) { "办公字体配置摘要不符" }
                                    writeFile(output, fontConfiguration(bytes, fontCache))
                                } else {
                                    FileOutputStream(output.toFile()).use { out ->
                                        verifyStream(incoming, entry) { buffer, count -> out.write(buffer, 0, count) }
                                        out.fd.sync()
                                    }
                                }
                            }
                        }
                        Files.createDirectories(staging.resolve("profile"))
                        Files.createDirectories(staging.resolve("cache/fontconfig"))
                        writeFile(staging.resolve(".complete"), bundle.toByteArray(Charsets.US_ASCII))
                        validateExtracted(staging, extracted, fontCache, bundle)
                        check(!Files.exists(destination, NOFOLLOW_LINKS)) { "办公资源目录已由其他操作创建" }
                        Files.move(staging, destination, ATOMIC_MOVE)
                    } catch (failure: Exception) {
                        // 只删除本调用创建、尚未交付 native 的临时目录；不跟随内部链接。
                        try { if (Files.exists(staging, NOFOLLOW_LINKS)) removeStaging(staging) }
                        catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
                        throw failure
                    }
                }
            }
        }
        val probe = Files.createTempFile(destination.resolve("cache/fontconfig"), ".write-check-", ".tmp")
        Files.delete(probe)
        return DocumentOfficeRuntimePaths(destination.toFile(), destination.resolve("cache").toFile(), nativeRoot.toFile())
    }

    private fun validateExtracted(root: Path, entries: List<Entry>, fontCache: Path,
                                  bundle: String = root.fileName.toString()) {
        val marker = checkedChild(root, ".complete")
        regularFile(marker)
        require(Files.size(marker) == bundle.length.toLong() &&
            Files.readAllBytes(marker).contentEquals(bundle.toByteArray(Charsets.US_ASCII))) { "办公资源准备尚未完成" }
        val fontEntry = entries.firstOrNull { it.path == fontConfig }
        val fontBytes = fontEntry?.let { entry ->
            openAsset(entry.path).use { readBounded(it, 1024 * 1024) }.also { original ->
                require(original.size.toLong() == entry.bytes && sha256(original) == entry.hash) { "办公字体配置摘要不符" }
            }
        }
        runParallel(entries.map { entry ->
            Callable {
                val path = checkedChild(root, entry.path.removePrefix("unpack/"))
                regularFile(path)
                if (entry.path == fontConfig) {
                    val expected = fontConfiguration(requireNotNull(fontBytes), fontCache)
                    require(Files.size(path) == expected.size.toLong() && Files.readAllBytes(path).contentEquals(expected)) {
                        "办公字体缓存配置发生变化"
                    }
                } else {
                    require(Files.size(path) == entry.bytes) { "办公资源长度或摘要不符" }
                    Files.newInputStream(path, NOFOLLOW_LINKS).use { verifyStream(it, entry) }
                }
            }
        })
        for (relative in listOf("profile", "cache", "cache/fontconfig")) {
            require(Files.isDirectory(checkedChild(root, relative), NOFOLLOW_LINKS)) { "办公运行目录缺失" }
        }
    }

    private fun verifyWorkerCount(taskCount: Int): Int =
        minOf(4, Runtime.getRuntime().availableProcessors().coerceAtLeast(1), taskCount.coerceAtLeast(1))

    private fun runParallel(tasks: List<Callable<Unit>>) {
        if (tasks.isEmpty()) return
        val workers = verifyWorkerCount(tasks.size)
        if (workers <= 1) {
            tasks.forEach { it.call() }
            return
        }
        val pool = Executors.newFixedThreadPool(workers) { runnable ->
            Thread(runnable, "KiyoriOfficeVerify").apply { isDaemon = true }
        }
        try {
            val futures = tasks.map { pool.submit(it) }
            for (future in futures) {
                try { future.get() }
                catch (failure: ExecutionException) {
                    val cause = failure.cause ?: failure
                    if (cause is Error) throw cause
                    if (cause is RuntimeException) throw cause
                    throw IllegalStateException(cause.message ?: "办公资源校验失败", cause)
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun checkedChild(root: Path, relative: String): Path {
        var current = root
        relative.split('/').forEach { part ->
            current = current.resolve(part)
            require(!Files.isSymbolicLink(current)) { "办公运行资源不能是链接" }
        }
        return current
    }

    private fun readEntries(json: JSONObject, key: String, resource: Boolean): List<Entry> {
        val array = json.getJSONArray(key)
        require(array.length() in 1..20000) { "办公资源清单数量无效" }
        val entries = (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            val path = row.getString("path")
            require(path.length in 1..512 && path.split('/').all {
                it != "." && it != ".." && it.matches(Regex("[A-Za-z0-9_.@+-]+"))
            }) { "办公清单路径无效" }
            val size = row.getLong("size")
            val hash = row.getString("sha256")
            require(size in 0..(512L * 1024 * 1024) && hash.matches(Regex("[0-9a-f]{64}"))) { "办公清单指纹无效" }
            val unpack = resource && row.getBoolean("unpack")
            if (resource) require(unpack == path.startsWith("unpack/") &&
                listOf("program/", "share/", "unpack/", "office/licenses/").any(path::startsWith)) { "办公资源类型或路径不符" }
            else require('/' !in path && size > 0) { "办公库清单路径无效" }
            if (unpack) require(path.startsWith("unpack/program/") || path.startsWith("unpack/profile/user/fonts/") ||
                path == fontConfig) { "办公解包路径不在资源范围内" }
            Entry(path, size, hash, unpack)
        }
        require(entries.map { it.path }.toSet().size == entries.size && entries.sumOf { it.bytes } <= 1024L * 1024 * 1024) {
            "办公清单重复或超过资源预算"
        }
        return entries
    }

    private fun verifyStream(input: InputStream, entry: Entry, copy: ((ByteArray, Int) -> Unit)? = null) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        var count = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            count += read
            require(count <= entry.bytes) { "办公资源长度超过清单" }
            digest.update(buffer, 0, read)
            copy?.invoke(buffer, read)
        }
        require(count == entry.bytes && hex(digest.digest()) == entry.hash) { "办公资源长度或摘要不符" }
    }

    private fun fontConfiguration(original: ByteArray, cache: Path): ByteArray {
        val source = original.toString(Charsets.UTF_8)
        val placeholder = "<cachedir>/data/data/com.kiyori/fontconfig</cachedir>"
        require(source.indexOf(placeholder) >= 0 && source.indexOf(placeholder) == source.lastIndexOf(placeholder)) {
            "办公字体缓存模板无效"
        }
        // 使用真实应用目录，兼容多用户安装；不能假定所有用户都能写 /data/data/com.kiyori。
        val escaped = cache.toString().replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return source.replace(placeholder, "<cachedir>$escaped</cachedir>").toByteArray(Charsets.UTF_8)
    }

    private fun readBounded(input: InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return out.toByteArray()
            require(out.size().toLong() + count <= limit) { "办公清单或配置超过预算" }
            out.write(buffer, 0, count)
        }
    }

    private fun writeFile(path: Path, bytes: ByteArray) {
        FileChannel.open(path, java.nio.file.StandardOpenOption.CREATE_NEW, WRITE).use { channel ->
            val buffer = java.nio.ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
    }

    private fun regularFile(path: Path) { require(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "办公运行文件缺失或为链接" } }

    private fun removeStaging(path: Path) {
        Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file); return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, error: java.io.IOException?): FileVisitResult {
                if (error != null) throw error
                Files.delete(dir); return FileVisitResult.CONTINUE
            }
        })
    }

    companion object {
        private const val fontConfig = "unpack/etc/fonts/fonts.conf"
        internal val libraryNames = setOf("liblo-native-code.so", "libc++_shared.so", "libfreebl3.so", "libnspr4.so",
            "libnss3.so", "libnssckbi.so", "libnssdbm3.so", "libnssutil3.so", "libplc4.so", "libplds4.so",
            "libsmime3.so", "libsoftokn3.so", "libsqlite3.so", "libssl3.so")
        private val requiredAssets = setOf("program/fundamentalrc", "program/bootstraprc", "program/unorc", "program/versionrc",
            "program/services.rdb", "program/services/services.rdb", "share/registry/main.xcd", "share/registry/res/registry_en-US.xcd",
            "unpack/program/sofficerc", "unpack/program/udkapi.rdb", "unpack/program/offapi.rdb", "unpack/program/oovbaapi.rdb",
            fontConfig, "office/licenses/LICENSE", "office/licenses/NOTICE")
        internal fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
        private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
