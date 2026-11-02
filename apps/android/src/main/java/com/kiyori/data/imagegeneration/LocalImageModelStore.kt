package com.kiyori.data.imagegeneration

import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.zip.ZipInputStream
import org.json.JSONObject

/** 导入只发布完整目录；文件锁在主进程管理与 worker 使用之间保持唯一占用事实。 */
internal class LocalImageModelStore(val root: File) {
    init { check(root.mkdirs() || root.isDirectory) }
    data class Lease(val model: LocalImageModel, val directory: File, private val resource: Closeable) : Closeable {
        override fun close() = resource.close()
    }
    private fun directory(id: String): File {
        require(LocalImageModel.idPattern.matches(id)) { "ANIMA_LOCAL_MODEL_INVALID" }
        val directory = File(root, id)
        require(directory.canonicalFile.parentFile == root.canonicalFile && !Files.isSymbolicLink(directory.toPath())) { "ANIMA_LOCAL_PATH_INVALID" }
        return directory
    }
    fun list(): List<LocalImageModel> = (root.listFiles() ?: error("ANIMA_LOCAL_LIBRARY_READ_FAILED"))
        .filter { LocalImageModel.idPattern.matches(it.name) }.map { read(it.name) }.sortedBy { it.name.lowercase() }

    fun read(id: String): LocalImageModel {
        val file = File(directory(id), ".kiyori-model.json")
        require(file.isFile && file.length() in 1..256 * 1024 && !Files.isSymbolicLink(file.toPath())) { "ANIMA_LOCAL_MODEL_INVALID" }
        // 旧清单没有defaults时保持原格式默认值；不在升级后的普通读取中重新解释旧辅助文件。
        return LocalImageModel.fromJson(JSONObject(file.readText())).also { require(it.id == id) }
    }

    fun acquire(id: String, cancelled: () -> Boolean = { false }): Lease {
        val directory = directory(id)
        val file = RandomAccessFile(File(root, ".$id.lock"), "rw")
        val lock = try { (try { file.channel.tryLock() } catch (_: java.nio.channels.OverlappingFileLockException) { null }) ?: error("ANIMA_MODEL_IN_USE") }
        catch (failure: Exception) { file.close(); throw failure }
        try {
            val model = read(id)
            val manifest = JSONObject(File(directory, ".kiyori-model.json").readText()).getJSONObject("hashes")
            model.files.forEach { name ->
                checkCancelled(cancelled)
                require(safeFile(name)) { "ANIMA_LOCAL_PATH_INVALID" }
                val part = File(directory, name)
                val record = manifest.getJSONObject(name)
                require(part.canonicalFile.parentFile == directory.canonicalFile && !Files.isSymbolicLink(part.toPath()) &&
                    part.isFile && part.length() == record.getLong("bytes")) { "ANIMA_INSTALLED_FILE_CHANGED" }
                require(hash(part.inputStream(), cancelled) == record.getString("sha256")) { "ANIMA_INSTALLED_FILE_CHANGED" }
            }
            return Lease(model, directory, Closeable { lock.release(); file.close() })
        } catch (failure: Throwable) { lock.release(); file.close(); throw failure }
    }

    fun importZip(input: InputStream, name: String, format: LocalImageFormat, targetSoc: String,
        cancelled: () -> Boolean = { false }, progress: (Long, String) -> Unit = { _, _ -> }): LocalImageModel =
        importZipWithId(input, name, format, targetSoc, "localdream-${UUID.randomUUID()}", cancelled, progress)

    fun importZipWithId(input: InputStream, name: String, format: LocalImageFormat, targetSoc: String, id: String,
        cancelled: () -> Boolean = { false }, progress: (Long, String) -> Unit = { _, _ -> }): LocalImageModel =
        importWithId(name, format, targetSoc, id, cancelled) { staging, names, hashes ->
            var bytes = 0L
            ZipInputStream(input.buffered()).use { zip ->
                var entries = 0
                while (true) {
                    checkCancelled(cancelled)
                    val entry = zip.nextEntry ?: break
                    require(++entries <= 512 && entry.name.length <= 240 && !entry.name.startsWith('/') &&
                        '\\' !in entry.name && ':' !in entry.name && entry.name.split('/').none { it == ".." || it == "." }) { "ANIMA_LOCAL_ARCHIVE_INVALID" }
                    if (entry.isDirectory) continue
                    val partName = entry.name.substringAfterLast('/')
                    require(safeFile(partName) && names.add(partName)) { "ANIMA_LOCAL_ARCHIVE_INVALID" }
                    val part = File(staging, partName)
                    val digest = MessageDigest.getInstance("SHA-256")
                    var partBytes = 0L
                    part.outputStream().use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            checkCancelled(cancelled)
                            val count = zip.read(buffer)
                            if (count < 0) break
                            partBytes += count; bytes += count
                            require(partBytes <= 32L * 1024 * 1024 * 1024 && bytes <= 64L * 1024 * 1024 * 1024 &&
                                staging.usableSpace > 128L * 1024 * 1024) { "ANIMA_INSTALL_SPACE_REQUIRED" }
                            output.write(buffer, 0, count); digest.update(buffer, 0, count)
                            progress(bytes, partName)
                        }
                    }
                    // 上游格式哨兵（例如 ANIMA）确实为空；权重或配置仍必须有内容。
                    require(partBytes > 0 || partName in markerFiles) { "ANIMA_LOCAL_ARCHIVE_INVALID" }
                    hashes.put(partName, JSONObject().put("bytes", partBytes).put("sha256", digest.digest().hex()))
                }
            }
            bytes
        }

    /** 已校验的多文件包仍进入同一导入事务；复制时再次核验，避免下载缓存变化后发布错误权重。 */
    fun importFilesWithId(parts: Map<String, File>, expected: Map<String, String>, name: String,
        format: LocalImageFormat, targetSoc: String, id: String, cancelled: () -> Boolean,
        defaults: LocalImageModelDefaults? = null,
        progress: (Long, String) -> Unit): LocalImageModel = importWithId(name, format, targetSoc, id, cancelled, defaults) { staging, names, hashes ->
        require(parts.isNotEmpty() && parts.size <= 512 && parts.keys == expected.keys) { "ANIMA_LOCAL_ARCHIVE_INVALID" }
        var bytes = 0L
        for ((partName, source) in parts) {
            checkCancelled(cancelled)
            require(safeFile(partName) && names.add(partName) && source.isFile && !Files.isSymbolicLink(source.toPath())) { "ANIMA_LOCAL_ARCHIVE_INVALID" }
            val digest = MessageDigest.getInstance("SHA-256")
            var count = 0L
            source.inputStream().use { input -> File(staging, partName).outputStream().use { output ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    checkCancelled(cancelled)
                    val read = input.read(buffer); if (read < 0) break
                    count += read; bytes += read
                    require(count <= 32L * 1024 * 1024 * 1024 && bytes <= 64L * 1024 * 1024 * 1024 &&
                        staging.usableSpace > 128L * 1024 * 1024) { "ANIMA_INSTALL_SPACE_REQUIRED" }
                    output.write(buffer, 0, read); digest.update(buffer, 0, read); progress(bytes, partName)
                }
            } }
            val sha = digest.digest().hex()
            require((count > 0 || partName in markerFiles) && sha == expected.getValue(partName)) { "ANIMA_LOCAL_DOWNLOAD_DIGEST_MISMATCH" }
            hashes.put(partName, JSONObject().put("bytes", count).put("sha256", sha))
        }
        bytes
    }

    private fun importWithId(name: String, format: LocalImageFormat, targetSoc: String, id: String,
        cancelled: () -> Boolean, defaults: LocalImageModelDefaults? = null,
        load: (File, MutableSet<String>, JSONObject) -> Long): LocalImageModel {
        require(name.isNotBlank() && name.length <= 80 && '\u0000' !in name) { "ANIMA_LOCAL_NAME_INVALID" }
        require(!format.qnn || targetSoc.matches(Regex("SM[0-9]{4}[A-Z0-9-]*"))) { "ANIMA_LOCAL_SOC_REQUIRED" }
        val destination = directory(id)
        val resource = RandomAccessFile(File(root, ".$id.lock"), "rw")
        val lock = try { (try { resource.channel.tryLock() } catch (_: java.nio.channels.OverlappingFileLockException) { null }) ?: error("ANIMA_MODEL_IN_USE") }
        catch (failure: Exception) { resource.close(); throw failure }
        try {
            require(!destination.exists()) { "ANIMA_MODEL_ALREADY_INSTALLED" }
            return importStaged(name, format, targetSoc, id, cancelled, defaults, load)
        } finally { lock.release(); resource.close() }
    }

    private fun importStaged(name: String, format: LocalImageFormat, targetSoc: String, id: String,
        cancelled: () -> Boolean, defaults: LocalImageModelDefaults?, load: (File, MutableSet<String>, JSONObject) -> Long): LocalImageModel {
        val staging = File(root, ".import-$id")
        // 固定目录模型可在进程死亡后重试；仅在持有同一模型锁时回收本 owner 的平铺导入副本。
        if (staging.exists()) {
            require(staging.canonicalFile.parentFile == root.canonicalFile && !Files.isSymbolicLink(staging.toPath()) &&
                staging.isDirectory && staging.listFiles()?.all { part -> part.isFile && !Files.isSymbolicLink(part.toPath()) &&
                    (safeFile(part.name) || part.name == ".kiyori-model.json") } == true) { "ANIMA_LOCAL_PATH_INVALID" }
            check(staging.deleteRecursively()) { "ANIMA_LOCAL_IMPORT_CLEANUP_FAILED" }
        }
        check(staging.mkdir()) { "ANIMA_LOCAL_IMPORT_FAILED" }
        val hashes = JSONObject()
        val names = linkedSetOf<String>()
        var bytes = 0L
        try {
            bytes = load(staging, names, hashes)
            val flexible = "anima-flexible.json" in names
            if (flexible) LocalImageFlexibleManifest.validate(staging, format, targetSoc, names, hashes)
            else require(names.containsAll(format.requiredFiles)) { "ANIMA_LOCAL_MODEL_FILES_MISSING" }
            val global = if ("anima-global.json" in names) {
                val metadata = File(staging, "anima-global.json")
                require(format == LocalImageFormat.ANIMA_QNN && metadata.length() in 1..256 * 1024) { "ANIMA_LOCAL_MODEL_INVALID" }
                val config = JSONObject(metadata.readText(Charsets.UTF_8))
                val width = config.getInt("width"); val height = config.getInt("height")
                require(config.getInt("schema") == 1 && config.getString("profile") == "kiyori.anima.global.v1" &&
                    config.getString("soc") == targetSoc && targetSoc == "SM8850" && config.getString("htp_arch") == "v81" &&
                    config.getString("sdk_version") == "2.51.0.260929" &&
                    LocalImageCanvas.error(format, width, height, nativeGlobal = true) == null) { "ANIMA_LOCAL_MODEL_INVALID" }
                val components = config.getJSONObject("components")
                require(components.keys().asSequence().toSet() == format.requiredFiles) { "ANIMA_LOCAL_MODEL_INVALID" }
                format.requiredFiles.forEach { part ->
                    require(components.getString(part) == hashes.getJSONObject(part).getString("sha256")) { "ANIMA_LOCAL_MODEL_INVALID" }
                }
                width to height
            } else 0 to 0
            val identity = names.sorted().joinToString("\n") { "$it ${hashes.getJSONObject(it).getLong("bytes")} ${hashes.getJSONObject(it).getString("sha256")}" }
            val model = LocalImageModel(id, name.trim(), format, targetSoc, bytes, names,
                MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).hex(), global.first, global.second,
                if (flexible) LocalImageFlexibleManifest.profile else "", defaults ?: LocalImageModelDefaults.read(staging))
            File(staging, ".kiyori-model.json").writeText(model.json().put("hashes", hashes).toString(), Charsets.UTF_8)
            checkCancelled(cancelled)
            Files.move(staging.toPath(), directory(id).toPath(), StandardCopyOption.ATOMIC_MOVE)
            return model
        } finally {
            // 仅回收本次尚未发布的导入事务，已安装模型不在此路径中。
            if (staging.exists()) check(staging.deleteRecursively()) { "ANIMA_LOCAL_IMPORT_CLEANUP_FAILED" }
        }
    }

    fun delete(id: String) {
        val directory = directory(id)
        val file = RandomAccessFile(File(root, ".$id.lock"), "rw")
        file.use { val lock = try { it.channel.tryLock() } catch (_: java.nio.channels.OverlappingFileLockException) { null }
            require(lock != null) { "ANIMA_MODEL_IN_USE" }
            lock.use {
                val model = read(id)
                val children = directory.listFiles() ?: error("ANIMA_LOCAL_PATH_INVALID")
                require(children.all { part -> part.name in model.files || part.name == ".kiyori-model.json" || part.name == "cache" } &&
                    children.none { part -> Files.isSymbolicLink(part.toPath()) }) { "ANIMA_LOCAL_PATH_INVALID" }
                // native 编译缓存可能有子目录；先用不跟随链接的遍历验证整棵树。
                Files.walk(directory.toPath()).use { paths -> paths.forEach { path ->
                    require(!Files.isSymbolicLink(path) && path.toFile().canonicalPath.startsWith(directory.canonicalPath + File.separator) ||
                        path == directory.toPath()) { "ANIMA_LOCAL_PATH_INVALID" }
                } }
                check(directory.deleteRecursively()) { "ANIMA_LOCAL_DELETE_FAILED" }
            }
        }
    }

    companion object {
        private val markerFiles = setOf("V_PRED", "ANIMA", "ZIMAGE", "KLEIN", "QWEN21", "KREA2TURBO", "SDXL")
        private fun safeFile(name: String): Boolean = name.length in 1..120 && name.matches(Regex("[A-Za-z0-9_.-]+")) &&
            !name.startsWith('.') && (name.substringAfterLast('.', "").lowercase() in setOf("json", "bin", "mnn", "weight", "gguf", "safetensors", "patch", "txt", "md", "pdf") || name in markerFiles || name == "LICENSE")
        private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
        private fun checkCancelled(cancelled: () -> Boolean) { if (cancelled()) throw CancellationException("ANIMA_OPERATION_CANCELLED") }
        private fun hash(input: InputStream, cancelled: () -> Boolean): String = input.use { stream ->
            val digest = MessageDigest.getInstance("SHA-256"); val buffer = ByteArray(256 * 1024)
            while (true) { checkCancelled(cancelled); val count = stream.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            digest.digest().hex()
        }
    }
}
