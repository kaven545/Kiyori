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
        require(!catalog.directorySource) { "ANIMA_DIRECTORY_MODEL_REQUIRED" }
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

    /** 目录源直接写入唯一store的可恢复事务；文件SHA成功才去掉.part，完整集合才一次发布。 */
    @Synchronized fun installDirectory(
        manifest: AnimaModelManifest,
        cancelled: () -> Boolean = { false },
        progress: (Long, Long) -> Unit = { _, _ -> },
        receive: (AnimaModelFile, File, Long, (Long) -> Unit) -> Unit,
    ): InstalledAnimaModel {
        val catalog = manifest.catalog
        val parsed = AnimaModelManifest.parse(manifest.json, catalog)
        require(catalog == AnimaModelCatalog.harem1mp && catalog.directorySource &&
            parsed.files == manifest.files && parsed.totalBytes == manifest.totalBytes &&
            parsed.supportedSteps == manifest.supportedSteps) { "ANIMA_DIRECTORY_MANIFEST_INVALID" }
        val destination = child(catalog.id)
        require(!destination.exists()) { "ANIMA_MODEL_ALREADY_INSTALLED" }
        val staging = child(".download-${catalog.id}")
        if (!staging.exists()) {
            // 先原子发布完整的事务身份，进程终止不能留下半份manifest阻止后续恢复。
            val initial = child(".install-${UUID.randomUUID()}")
            require(initial.mkdir()) { "ANIMA_INSTALL_STAGING_FAILED" }
            try {
                java.io.FileOutputStream(File(initial, "manifest.json")).use { stream ->
                    stream.write(manifest.json); stream.fd.sync()
                }
                Files.move(initial.toPath(), staging.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally { if (initial.exists()) removeOwned(initial) }
        }
        require(staging.isDirectory) { "ANIMA_INSTALL_STAGING_FAILED" }
        val manifestFile = File(staging, "manifest.json")
        require(!Files.isSymbolicLink(manifestFile.toPath())) { "ANIMA_INSTALL_PATH_INVALID" }
        require(manifestFile.isFile && manifestFile.length() == manifest.json.size.toLong() && manifestFile.readBytes().contentEquals(manifest.json)) {
            "ANIMA_DIRECTORY_MANIFEST_INVALID"
        }
        val allowed = mutableSetOf("manifest.json")
        manifest.files.forEach { record ->
            allowed.add(record.path); allowed.add(record.path + ".part")
            var parent = File(record.path).parentFile
            while (parent != null) { allowed.add(parent.invariantSeparatorsPath); parent = parent.parentFile }
        }
        var pathCount = 0
        Files.walk(staging.toPath()).use { paths -> paths.forEach { path ->
            val relative = staging.toPath().relativize(path).toString().replace(File.separatorChar, '/')
            require(++pathCount <= 128 && !Files.isSymbolicLink(path) && (relative.isEmpty() || relative in allowed)) { "ANIMA_INSTALL_PATH_INVALID" }
        } }
        var completed = 0L
        for (record in manifest.files) {
            checkCancelled(cancelled)
            val output = File(staging, record.path)
            val part = File(staging, record.path + ".part")
            require(output.canonicalFile == output.absoluteFile && part.canonicalFile == part.absoluteFile &&
                !Files.isSymbolicLink(output.toPath()) && !Files.isSymbolicLink(part.toPath())) { "ANIMA_INSTALL_PATH_INVALID" }
            require(output.parentFile!!.mkdirs() || output.parentFile!!.isDirectory) { "ANIMA_INSTALL_PATH_INVALID" }
            if (output.exists()) {
                require(output.isFile && output.length() == record.bytes && hash(output, cancelled) == record.sha256 && !part.exists()) {
                    "ANIMA_INSTALLED_FILE_CHANGED"
                }
            } else {
                val offset = if (part.exists()) {
                    require(part.isFile && part.length() in 0..record.bytes) { "ANIMA_DIRECTORY_PART_INVALID" }
                    part.length()
                } else 0L
                require(root.usableSpace >= record.bytes - offset + 512L * 1024 * 1024) { "ANIMA_INSTALL_SPACE_REQUIRED" }
                if (offset < record.bytes) receive(record, part, offset) { count ->
                    checkCancelled(cancelled)
                    require(count in offset..record.bytes) { "ANIMA_MODEL_FILE_TOO_LARGE" }
                    progress(completed + count, manifest.totalBytes)
                }
                checkCancelled(cancelled)
                require(part.isFile && !Files.isSymbolicLink(part.toPath()) && part.canonicalFile == part.absoluteFile && part.length() == record.bytes) {
                    "ANIMA_MODEL_FILE_SIZE_MISMATCH"
                }
                if (hash(part, cancelled) != record.sha256) {
                    // 只移除本事务的已知错误分片，明确失败；用户重试才会从此文件开头重新下载。
                    Files.delete(part.toPath())
                    error("ANIMA_MODEL_FILE_DIGEST_MISMATCH")
                }
                Files.move(part.toPath(), output.toPath(), StandardCopyOption.ATOMIC_MOVE)
            }
            completed += record.bytes
            progress(completed, manifest.totalBytes)
        }
        checkCancelled(cancelled)
        Files.move(staging.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
        return readInstalled(catalog, destination)
    }

    /** 追加已固定步数资产，最后一次原子替换清单；旧文件始终不改写，失败时旧模型继续可用。 */
    @Synchronized fun installExtraSteps(
        manifest: AnimaModelManifest,
        cancelled: () -> Boolean = { false },
        progress: (Long, Long) -> Unit = { _, _ -> },
        receive: (AnimaModelFile, File, Long, (Long) -> Unit) -> Unit,
    ): InstalledAnimaModel {
        val catalog = manifest.catalog
        val parsed = AnimaModelManifest.parse(manifest.json, catalog)
        require(catalog == AnimaModelCatalog.harem1mp && parsed.files == manifest.files &&
            parsed.totalBytes == manifest.totalBytes && parsed.supportedSteps == manifest.supportedSteps &&
            AnimaModelManifest.digest(manifest.json) == AnimaHaremManifest.EXTRA_SHA256) { "ANIMA_DIRECTORY_MANIFEST_INVALID" }
        require(catalog.id !in leases) { "ANIMA_MODEL_IN_USE" }
        FileChannel.open(lockFile(catalog.id).toPath(), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE).use { channel ->
            val lock = try { channel.tryLock() } catch (_: OverlappingFileLockException) { null }
            require(lock != null) { "ANIMA_MODEL_IN_USE" }
            lock.use {
                val old = readInstalled(catalog, child(catalog.id))
                checkCancelled(cancelled)
                if (old.manifest.json.contentEquals(manifest.json)) return old
                require(AnimaModelManifest.digest(old.manifest.json) == catalog.manifestSha256 &&
                    manifest.files.take(old.manifest.files.size) == old.manifest.files) { "ANIMA_DIRECTORY_MANIFEST_INVALID" }
                val additions = manifest.files.drop(old.manifest.files.size)
                require(additions.size == 2 && additions.sumOf { it.bytes } == AnimaHaremManifest.EXTRA_BYTES &&
                    additions.all { it.bundledAsset == null }) { "ANIMA_DIRECTORY_MANIFEST_INVALID" }
                val staging = child(".install-${UUID.randomUUID()}")
                require(staging.mkdir()) { "ANIMA_INSTALL_STAGING_FAILED" }
                try {
                    var completed = 0L
                    for (record in additions) {
                        checkCancelled(cancelled)
                        val target = File(old.directory, record.path)
                        if (!verifiedExtraStep(target, record, cancelled)) {
                            require(root.usableSpace >= record.bytes + 512L * 1024 * 1024) { "ANIMA_INSTALL_SPACE_REQUIRED" }
                            val part = File(staging, File(record.path).name)
                            receive(record, part, 0) { count ->
                                checkCancelled(cancelled)
                                require(count in 0..record.bytes) { "ANIMA_MODEL_FILE_TOO_LARGE" }
                                progress(completed + count, AnimaHaremManifest.EXTRA_BYTES)
                            }
                            checkCancelled(cancelled)
                            require(part.isFile && !Files.isSymbolicLink(part.toPath()) && part.canonicalFile == part.absoluteFile &&
                                part.length() == record.bytes) { "ANIMA_MODEL_FILE_SIZE_MISMATCH" }
                            require(hash(part, cancelled) == record.sha256) { "ANIMA_MODEL_FILE_DIGEST_MISMATCH" }
                            java.io.RandomAccessFile(part, "rw").use { it.fd.sync() }
                            Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
                        }
                        completed += record.bytes
                        progress(completed, AnimaHaremManifest.EXTRA_BYTES)
                    }
                    checkCancelled(cancelled)
                    val candidate = File(staging, "manifest.json")
                    java.io.FileOutputStream(candidate).use { it.write(manifest.json); it.fd.sync() }
                    // 全部新增文件持久化后提交身份；取消/异常绝不将半套配方变成可选步数。
                    Files.move(candidate.toPath(), File(old.directory, "manifest.json").toPath(),
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                    return readInstalled(catalog, old.directory)
                } finally { if (staging.exists()) removeOwned(staging) }
            }
        }
    }

    @Synchronized fun pendingBytes(id: String): Long {
        val catalog = AnimaModelCatalog.entries.singleOrNull { it.id == id && it.directorySource }
            ?: throw IllegalArgumentException("ANIMA_UNKNOWN_MODEL")
        val staging = child(".download-$id")
        if (!staging.exists()) return 0
        require(staging.isDirectory) { "ANIMA_INSTALL_PATH_INVALID" }
        // 状态查询只检查有界元数据，不哈希数GB权重；损坏的零字节下载也必须提供清理入口。
        val metadata = File(staging, "manifest.json")
        require(metadata.isFile && !Files.isSymbolicLink(metadata.toPath()) &&
            metadata.length() in 1..AnimaModelManifest.MAX_MANIFEST_BYTES.toLong()) { "ANIMA_DIRECTORY_MANIFEST_INVALID" }
        val manifest = AnimaModelManifest.parse(metadata.readBytes(), catalog)
        val records = manifest.files.associateBy { it.path }
        val directories = mutableSetOf("")
        for (record in manifest.files) {
            var parent = File(record.path).parentFile
            while (parent != null) { directories.add(parent.invariantSeparatorsPath); parent = parent.parentFile }
        }
        var bytes = 0L
        var count = 0
        Files.walk(staging.toPath()).use { paths -> paths.forEach { path ->
            require(++count <= 128 && !Files.isSymbolicLink(path)) { "ANIMA_INSTALL_PATH_INVALID" }
            val relative = staging.toPath().relativize(path).toString().replace(File.separatorChar, '/')
            if (Files.isDirectory(path)) require(relative in directories) { "ANIMA_INSTALL_PATH_INVALID" }
            else if (relative != "manifest.json") {
                val partial = relative.endsWith(".part")
                val record = records[if (partial) relative.removeSuffix(".part") else relative]
                    ?: throw IllegalArgumentException("ANIMA_INSTALL_PATH_INVALID")
                val size = Files.size(path)
                require(size in 0..record.bytes && (partial || size == record.bytes)) { "ANIMA_DIRECTORY_PART_INVALID" }
                bytes += size
            }
            require(bytes <= manifest.totalBytes) { "ANIMA_DIRECTORY_PART_INVALID" }
        } }
        return bytes
    }

    @Synchronized fun deletePending(id: String) {
        require(AnimaModelCatalog.entries.any { it.id == id && it.directorySource }) { "ANIMA_UNKNOWN_MODEL" }
        val staging = child(".download-$id")
        if (staging.exists()) removeOwned(staging)
    }

    /** 首次生成前完整复核；同一 lease 内文件不可修改，worker 另持跨进程共享锁。 */
    @Synchronized fun acquire(
        id: String,
        cancelled: () -> Boolean = { false },
        progress: (Long, Long) -> Unit = { _, _ -> },
    ): AnimaModelLease {
        val catalog = AnimaModelCatalog.entries.singleOrNull { it.id == id } ?: error("ANIMA_UNKNOWN_MODEL")
        val existing = leases[id]
        if (existing != null) {
            val model = readInstalled(catalog, child(id))
            existing.references += 1
            return AnimaModelLease(model) { release(id) }
        }
        val channel = FileChannel.open(lockFile(id).toPath(), StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE)
        var lock: FileLock? = null
        try {
            lock = channel.tryLock(0, Long.MAX_VALUE, true) ?: error("ANIMA_MODEL_BUSY")
            // 清单读取也在共享锁内，不能与追加步数的原子提交或模型删除交错。
            val model = readInstalled(catalog, child(id))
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
        require(name.matches(Regex("[a-z0-9_-]+|\\.(?:install|delete)-[a-f0-9-]+")) ||
            AnimaModelCatalog.entries.any { it.directorySource && name == ".download-${it.id}" }) { "ANIMA_MODEL_PATH_INVALID" }
        val file = File(root, name)
        require(file.canonicalFile.parentFile == root && !Files.isSymbolicLink(file.toPath())) { "ANIMA_MODEL_PATH_INVALID" }
        return file
    }

    private fun removeOwned(directory: File) {
        require(directory.parentFile == root && (directory.name.matches(Regex("\\.(?:install|delete)-[a-f0-9-]+")) ||
            AnimaModelCatalog.entries.any { it.directorySource && directory.name == ".download-${it.id}" }) &&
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
        /** 前一次取消可能只留下已转正的 6 步文件。预检仅在空间紧张时核验，安装时仍在独占锁内复核。 */
        fun requireExtraStepSpace(
            directory: File,
            additions: List<AnimaModelFile>,
            usableSpace: Long,
            cancelled: () -> Boolean,
        ) {
            val reserve = 512L * 1024 * 1024
            if (usableSpace >= additions.sumOf { it.bytes } + reserve) return
            val missing = additions.sumOf { record ->
                checkCancelled(cancelled)
                if (verifiedExtraStep(File(directory, record.path), record, cancelled)) 0L else record.bytes
            }
            require(usableSpace >= missing + reserve) { "ANIMA_INSTALL_SPACE_REQUIRED" }
        }

        private fun verifiedExtraStep(target: File, record: AnimaModelFile, cancelled: () -> Boolean): Boolean {
            require(target.parentFile?.isDirectory == true && target.canonicalFile == target.absoluteFile &&
                !Files.isSymbolicLink(target.toPath())) { "ANIMA_INSTALL_PATH_INVALID" }
            if (!target.exists()) return false
            require(target.isFile && target.length() == record.bytes && hash(target, cancelled) == record.sha256) {
                "ANIMA_INSTALLED_FILE_CHANGED"
            }
            return true
        }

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
