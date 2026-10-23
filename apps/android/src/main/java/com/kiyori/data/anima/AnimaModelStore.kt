package com.kiyori.data.anima

import java.io.Closeable
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

internal data class InstalledAnimaModel(val manifest: AnimaModelManifest, val directory: File)
internal class AnimaModelLease internal constructor(
    val model: InstalledAnimaModel,
    private val release: () -> Unit,
) : Closeable {
    private var closed = false
    @Synchronized override fun close() {
        if (!closed) {
            closed = true
            release()
        }
    }
}

/** 单一文件事务 owner；调用方在 IO dispatcher 执行。root 由 KiyoriPaths 注入。 */
internal class AnimaModelStore(rootDirectory: File) {
    private val root = rootDirectory.canonicalFile
    private data class LeaseState(val channel: FileChannel, val lock: FileLock, var references: Int)
    private val leases = mutableMapOf<String, LeaseState>()

    init {
        require(!Files.isSymbolicLink(rootDirectory.toPath())) { "ANIMA_MODEL_ROOT_LINK" }
        require(this.root.mkdirs() || this.root.isDirectory) { "ANIMA_MODEL_ROOT_UNAVAILABLE" }
    }

    @Synchronized fun installed(): List<InstalledAnimaModel> = AnimaModelCatalog.entries.mapNotNull { entry ->
        val directory = child(entry.id)
        if (!directory.exists()) null else readInstalled(entry, directory)
    }

    @Synchronized fun inspect(id: String): InstalledAnimaModel? {
        val catalog = AnimaModelCatalog.entries.singleOrNull { it.id == id } ?: error("ANIMA_UNKNOWN_MODEL")
        val directory = child(id)
        return if (directory.exists()) readInstalled(catalog, directory) else null
    }

    internal fun lockFile(id: String): File {
        require(AnimaModelCatalog.entries.any { it.id == id }) { "ANIMA_UNKNOWN_MODEL" }
        val file = File(root, ".lock-$id")
        require(file.canonicalFile.parentFile == root && !Files.isSymbolicLink(file.toPath())) { "ANIMA_MODEL_LOCK_INVALID" }
        return file
    }

    /** 只由主进程模型 owner 初始化时调用；worker 不创建安装/删除事务。 */
    @Synchronized fun recoverInterruptedTransactions() {
        root.listFiles().orEmpty().filter { it.name.matches(Regex("\\.(?:install|delete)-[a-f0-9-]+")) }
            .forEach(::removeOwned)
    }

    /** 下载/SAF 流先复制到调用方拥有的临时文件；不会删除输入 archive。 */
    @Synchronized fun install(
        archive: File,
        catalog: AnimaCatalogEntry,
        cancelled: () -> Boolean = { false },
        progress: (Long, Long) -> Unit = { _, _ -> },
    ): InstalledAnimaModel {
        require(catalog in AnimaModelCatalog.entries) { "ANIMA_UNKNOWN_MODEL" }
        val destination = child(catalog.id)
        require(!destination.exists()) { "ANIMA_MODEL_ALREADY_INSTALLED" }
        checkCancelled(cancelled)
        require(archive.isFile && archive.length() == catalog.archiveBytes) { "ANIMA_ARCHIVE_SIZE_MISMATCH" }
        require(hash(archive, cancelled) == catalog.archiveSha256) { "ANIMA_ARCHIVE_DIGEST_MISMATCH" }
        val staging = child(".install-${UUID.randomUUID()}")
        require(staging.mkdir()) { "ANIMA_INSTALL_STAGING_FAILED" }
        var published = false
        try {
            val manifest: AnimaModelManifest
            ZipInputStream(archive.inputStream().buffered()).use { stream ->
                val first = stream.nextEntry ?: error("ANIMA_ARCHIVE_EMPTY")
                require(first.name == "manifest.json" && first.method == ZipEntry.STORED &&
                    first.size in 1..AnimaModelManifest.MAX_MANIFEST_BYTES.toLong()) { "ANIMA_ARCHIVE_MANIFEST_FIRST" }
                val bytes = java.io.ByteArrayOutputStream().use { target ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        checkCancelled(cancelled)
                        val read = stream.read(buffer)
                        if (read < 0) break
                        require(target.size() + read <= AnimaModelManifest.MAX_MANIFEST_BYTES) { "ANIMA_MANIFEST_SIZE_MISMATCH" }
                        target.write(buffer, 0, read)
                    }
                    target.toByteArray()
                }
                require(bytes.size.toLong() == first.size) { "ANIMA_MANIFEST_SIZE_MISMATCH" }
                stream.closeEntry() // ZIP CRC 必须在发布前实际读取并核验。
                manifest = AnimaModelManifest.parse(bytes, catalog)
                require(root.usableSpace >= manifest.totalBytes + 512L * 1024 * 1024) { "ANIMA_INSTALL_SPACE_REQUIRED" }
                val records = manifest.files.associateBy { it.path }
                val seen = mutableSetOf<String>()
                var completed = 0L
                while (true) {
                    checkCancelled(cancelled)
                    val entry = stream.nextEntry ?: break
                    val record = records[entry.name]
                    require(record != null && seen.add(entry.name) && !entry.isDirectory &&
                        entry.method == ZipEntry.STORED && entry.size == record.bytes && entry.compressedSize == record.bytes) {
                        "ANIMA_ARCHIVE_FILE_CONTRACT"
                    }
                    val output = File(staging, record.path)
                    require(output.canonicalFile.toPath().startsWith(staging.toPath()) && !output.exists()) { "ANIMA_INSTALL_PATH_INVALID" }
                    require(output.parentFile!!.mkdirs() || output.parentFile!!.isDirectory)
                    val digest = MessageDigest.getInstance("SHA-256")
                    var count = 0L
                    output.outputStream().buffered().use { target ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkCancelled(cancelled)
                            val read = stream.read(buffer)
                            if (read < 0) break
                            count += read
                            require(count <= record.bytes) { "ANIMA_ARCHIVE_FILE_TOO_LARGE" }
                            target.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            progress(completed + count, manifest.totalBytes)
                        }
                    }
                    stream.closeEntry()
                    require(count == record.bytes && hex(digest.digest()) == record.sha256) { "ANIMA_MODEL_FILE_DIGEST_MISMATCH" }
                    completed += count
                }
                require(seen == records.keys && completed == manifest.totalBytes) { "ANIMA_ARCHIVE_FILE_COVERAGE" }
            }
            checkCancelled(cancelled)
            File(staging, "manifest.json").writeBytes(manifest.json)
            // 同文件系统一次发布；不以 copy/delete 降级，避免半包变为可选模型。
            Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            published = true
            return readInstalled(catalog, destination)
        } catch (failure: Throwable) {
            if (!published) try { removeOwned(staging) } catch (cleanup: Throwable) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    /** 首次生成前完整复核；同一 lease 内文件不可修改，worker 另持跨进程共享锁。 */
    @Synchronized fun acquire(
        id: String,
        cancelled: () -> Boolean = { false },
        progress: (Long, Long) -> Unit = { _, _ -> },
    ): AnimaModelLease {
        val catalog = AnimaModelCatalog.entries.singleOrNull { it.id == id } ?: error("ANIMA_UNKNOWN_MODEL")
        val model = readInstalled(catalog, child(id))
        val existing = leases[id]
        if (existing != null) {
            existing.references += 1
            return AnimaModelLease(model) { release(id) }
        }
        val channel = FileChannel.open(lockFile(id).toPath(), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)
        var lock: FileLock? = null
        try {
            lock = channel.tryLock(0, Long.MAX_VALUE, true) ?: error("ANIMA_MODEL_BUSY")
            var completed = 0L
            for (record in model.manifest.files) {
                checkCancelled(cancelled)
                val file = File(model.directory, record.path)
                require(file.isFile && file.canonicalFile == file.absoluteFile && !Files.isSymbolicLink(file.toPath()) && file.length() == record.bytes &&
                    hash(file, cancelled) == record.sha256) { "ANIMA_INSTALLED_FILE_CHANGED" }
                completed += record.bytes
                progress(completed, model.manifest.totalBytes)
            }
            leases[id] = LeaseState(channel, lock, 1)
            return AnimaModelLease(model) { release(id) }
        } catch (failure: Throwable) {
            try { lock?.close() } catch (cleanup: Throwable) { failure.addSuppressed(cleanup) }
            try { channel.close() } catch (cleanup: Throwable) { failure.addSuppressed(cleanup) }
            throw failure
        }
    }

    @Synchronized fun delete(id: String) {
        require(id !in leases) { "ANIMA_MODEL_IN_USE" }
        val catalog = AnimaModelCatalog.entries.singleOrNull { it.id == id } ?: error("ANIMA_UNKNOWN_MODEL")
        val directory = child(catalog.id)
        require(directory.isDirectory) { "ANIMA_MODEL_NOT_INSTALLED" }
        val tombstone = child(".delete-${UUID.randomUUID()}")
        // 锁文件位于模型目录外，Windows 也能在持锁期间原子重命名目录。
        // 永不 unlink 锁文件，避免仍持旧 inode 的 worker 与新进程锁到不同对象。
        FileChannel.open(lockFile(id).toPath(), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE).use { channel ->
            val lock = try { channel.tryLock() } catch (_: OverlappingFileLockException) { null }
            require(lock != null) { "ANIMA_MODEL_IN_USE" }
            lock.use {
                Files.move(directory.toPath(), tombstone.toPath(), StandardCopyOption.ATOMIC_MOVE)
            }
        }
        removeOwned(tombstone)
    }

    private fun readInstalled(catalog: AnimaCatalogEntry, directory: File): InstalledAnimaModel {
        require(directory.isDirectory && !Files.isSymbolicLink(directory.toPath())) { "ANIMA_MODEL_NOT_INSTALLED" }
        val file = File(directory, "manifest.json")
        require(file.isFile && file.length() in 1..AnimaModelManifest.MAX_MANIFEST_BYTES.toLong() &&
            !Files.isSymbolicLink(file.toPath())) { "ANIMA_INSTALLED_MANIFEST_INVALID" }
        return InstalledAnimaModel(AnimaModelManifest.parse(file.readBytes(), catalog), directory)
    }

    @Synchronized private fun release(id: String) {
        val lease = leases.getValue(id)
        lease.references -= 1
        if (lease.references == 0) {
            leases.remove(id)
            try { lease.lock.close() } finally { lease.channel.close() }
        }
    }

    private fun child(name: String): File {
        require(name.matches(Regex("[a-z0-9_-]+|\\.(?:install|delete)-[a-f0-9-]+"))) { "ANIMA_MODEL_PATH_INVALID" }
        val file = File(root, name)
        require(file.canonicalFile.parentFile == root && !Files.isSymbolicLink(file.toPath())) { "ANIMA_MODEL_PATH_INVALID" }
        return file
    }

    private fun removeOwned(directory: File) {
        require(directory.parentFile == root && directory.name.matches(Regex("\\.(?:install|delete)-[a-f0-9-]+")) &&
            !Files.isSymbolicLink(directory.toPath()) && directory.canonicalFile.parentFile == root) { "ANIMA_CLEANUP_PATH_INVALID" }
        // walkFileTree 不跟随链接；即使失败目录里出现链接，也只删除链接本身。
        if (directory.exists()) Files.walkFileTree(directory.toPath(), object : java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            override fun visitFile(file: java.nio.file.Path, attrs: java.nio.file.attribute.BasicFileAttributes): java.nio.file.FileVisitResult {
                Files.delete(file)
                return java.nio.file.FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: java.nio.file.Path, error: java.io.IOException?): java.nio.file.FileVisitResult {
                if (error != null) throw error
                Files.delete(dir)
                return java.nio.file.FileVisitResult.CONTINUE
            }
        })
    }

    companion object {
        fun hash(file: File, cancelled: () -> Boolean = { false }): String = file.inputStream().buffered().use { stream ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) {
                checkCancelled(cancelled)
                val read = stream.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
            hex(digest.digest())
        }
        private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        private fun checkCancelled(cancelled: () -> Boolean) {
            if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("ANIMA_OPERATION_CANCELLED")
        }
    }
}
