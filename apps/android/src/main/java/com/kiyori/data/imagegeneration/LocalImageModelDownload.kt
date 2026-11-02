package com.kiyori.data.imagegeneration

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import java.util.zip.ZipFile

internal enum class LocalImageDownloadSource(val title: String, val base: String) {
    HUGGING_FACE("Hugging Face 官方源", "https://huggingface.co"),
    HF_MIRROR("HF-Mirror 镜像", "https://hf-mirror.com");
}

internal data class LocalImageDownloadSpec(val modelId: String, val name: String, val revision: String,
    val archive: String, val archiveBytes: Long, val sha256: String, val files: Map<String, Long>,
    val format: LocalImageFormat = LocalImageFormat.ANIMA_QNN, val repo: String = "xororz/anima-qnn",
    val description: String = "", val resources: List<LocalImageDownloadResource> = emptyList(),
    val defaults: LocalImageModelDefaults? = null) {
    init {
        require(LocalImageModel.idPattern.matches(modelId) && revision.matches(Regex("[a-f0-9]{40}")) &&
            sha256.matches(Regex("[a-f0-9]{64}")) && (archive.matches(Regex("[A-Za-z0-9_.-]+\\.zip")) || resources.isNotEmpty()) && archiveBytes > 0 &&
            repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) &&
            files.keys.containsAll(format.requiredFiles) && files.values.all { it >= 0 } &&
            files.keys.all { it.matches(Regex("[A-Za-z0-9_.-]+")) && it != "." && it != ".." }) { "ANIMA_LOCAL_CATALOG_INVALID" }
        require(resources.isEmpty() || (resources.map { it.name }.toSet().size == resources.size &&
            resources.all { files[it.name] == it.bytes } && resources.sumOf { it.bytes } == archiveBytes)) { "ANIMA_LOCAL_CATALOG_INVALID" }
    }
    val unpackedBytes get() = files.values.sum()
    fun url(source: LocalImageDownloadSource) = "${source.base}/$repo/resolve/$revision/$archive"
    fun unsupportedReason(soc: String = currentLocalImageSoc(), api: Int = android.os.Build.VERSION.SDK_INT): String? = when {
        api < 35 -> "需要 Android 15 及以上"
        format == LocalImageFormat.ANIMA_QNN && !LocalImageDownloadCatalog.supported(soc, api) -> "此包适用于骁龙 SM8850"
        format.unsupportedReason(soc, api) != null -> format.unsupportedReason(soc, api)
        format == LocalImageFormat.SD15_QNN && Regex("SM(?:8450|8475).*?").matches(soc.uppercase()) -> "此目录包适用于骁龙 8 Gen 2 及作者列出的兼容执行档"
        else -> null
    }
}

internal data class LocalImageDownloadResource(val name: String, val repo: String, val revision: String,
    val path: String, val bytes: Long, val sha256: String) {
    init {
        require(name.matches(Regex("[A-Za-z0-9_.-]+")) && name != "." && name != ".." &&
            repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) && revision.matches(Regex("[a-f0-9]{40}")) &&
            path.split('/').all { it.matches(Regex("[A-Za-z0-9_.-]+")) && it != "." && it != ".." } &&
            bytes > 0 && sha256.matches(Regex("[a-f0-9]{64}"))) { "ANIMA_LOCAL_CATALOG_INVALID" }
    }
    fun url(source: LocalImageDownloadSource) = "${source.base}/$repo/resolve/$revision/$path"
}

/** 来源锁来自作者仓库的 LFS 摘要和实际 ZIP 目录；不跟随 main 或远程可变目录。 */
internal object LocalImageDownloadCatalog {
    fun all(context: android.content.Context): List<LocalImageDownloadSpec> {
        val root = org.json.JSONArray(context.assets.open("local_image_catalog.json").bufferedReader().use { it.readText() })
        return listOf(anima) + (0 until root.length()).map { index ->
            val value = root.getJSONObject(index)
            val files = value.getJSONObject("files").let { f -> f.keys().asSequence().associateWith { f.getLong(it) } }
            val resources = value.optJSONArray("resources")?.let { array -> (0 until array.length()).map { i ->
                val r = array.getJSONObject(i)
                LocalImageDownloadResource(r.getString("name"), r.getString("repo"), r.getString("revision"), r.getString("path"), r.getLong("bytes"), r.getString("sha256"))
            } } ?: emptyList()
            LocalImageDownloadSpec(value.getString("modelId"), value.getString("name"), value.getString("revision"), value.getString("archive"),
                value.getLong("archiveBytes"), value.getString("sha256"), files, LocalImageFormat.valueOf(value.getString("format")),
                value.getString("repo"), value.getString("description"), resources,
                value.optJSONObject("defaults")?.let(LocalImageModelDefaults::parse))
        }.also { require(it.map { m -> m.modelId }.distinct().size == it.size) { "ANIMA_LOCAL_CATALOG_INVALID" } }
    }
    val anima = LocalImageDownloadSpec(
        "localdream-9fc7c592-ddf5-5587-bb6d-ac3d9a8586f7", "Anima Base v1 Turbo · 骁龙 8e5",
        "69016e97f681a6de9aa34e55222c2ba697b7ec8e", "anima_base_v1_turbo_qnn2.28_8gen3.zip", 4_290_828_128L,
        "c9e21f7bd437581502088af62cdd0eb3c15c51d317a81e60ee2207b6f664b942",
        mapOf("vae_encoder.bin" to 34_309_536L, "tokenizer.json" to 11_422_648L, "tokenizer_t5.json" to 2_424_256L,
            "token_emb.bin" to 311_164_928L, "ANIMA" to 0L, "vae_decoder.bin" to 48_455_768L,
            "clip.bin" to 1_167_993_200L, "config.json" to 328L, "unet_part1.bin" to 2_077_514_432L,
            "unet_part2.bin" to 2_080_605_344L),
    )
    fun supported(soc: String = currentLocalImageSoc(), api: Int = android.os.Build.VERSION.SDK_INT): Boolean =
        api >= 35 && Regex("SM8850(?:-[A-Z0-9]+|[A-Z][A-Z0-9]*)?").matches(soc.uppercase())
    const val initialPrompt = "masterpiece, best quality, 1girl, solo, garden, soft lighting"
}

/** 下载只占用模型 owner 内的私有缓存；摘要通过后才调用原导入事务，不覆盖任何已安装目录。 */
internal class LocalImageModelDownload(private val store: LocalImageModelStore, private val spec: LocalImageDownloadSpec,
    private val availableBytes: (File) -> Long = { it.usableSpace }) {
    data class Result(val model: LocalImageModel, val cleanupPending: Boolean = false)
    private fun cache(): File {
        val parent = File(store.root, ".downloads")
        val directory = File(parent, spec.modelId)
        // Android 的 /data/user/0 本身可指向 /data/data；只拒绝本 owner 新建层级的链接或越界，
        // 不能要求整个系统私有路径的 absolute == canonical，否则正常手机也无法下载。
        listOf(parent to store.root, directory to parent).forEach { (file, owner) ->
            require(!Files.isSymbolicLink(file.toPath()) && file.canonicalFile.parentFile == owner.canonicalFile) { "ANIMA_LOCAL_DOWNLOAD_PATH_INVALID" }
            check(file.mkdirs() || file.isDirectory) { "ANIMA_LOCAL_DOWNLOAD_PATH_INVALID" }
        }
        return directory
    }
    private fun file(suffix: String): File = File(cache(), spec.sha256 + suffix).also {
        require(!Files.isSymbolicLink(it.toPath()) && it.canonicalFile.parentFile == cache().canonicalFile &&
            (!it.exists() || it.isFile)) { "ANIMA_LOCAL_DOWNLOAD_PATH_INVALID" }
    }
    private fun cacheFiles(): List<File> = if (spec.resources.isEmpty()) listOf(file(".zip.part"), file(".zip")) else
        spec.files.keys.flatMap { listOf(file(".$it.part"), file(".$it.ready")) }
    fun pendingBytes(): Long = cacheFiles().sumOf { it.length() }.also {
        require(it in 0..spec.archiveBytes) { "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" }
    }
    fun clear() {
        cacheFiles().forEach { value ->
            check(!value.exists() || value.delete()) { "ANIMA_LOCAL_DOWNLOAD_CLEANUP_FAILED" }
        }
    }
    fun install(soc: String, source: LocalImageDownloadSource, cancelled: () -> Boolean,
        progress: (String, Long, Long) -> Unit,
        receive: (String, File, Long, Long, () -> Boolean, (Long) -> Unit) -> Unit): Result {
        if (store.list().any { it.id == spec.modelId }) {
            return store.acquire(spec.modelId, cancelled).use { Result(it.model, pendingBytes() > 0) }
        }
        if (spec.resources.isNotEmpty()) return installResources(soc, source, cancelled, progress, receive)
        val pending = file(".zip.part"); val archive = file(".zip")
        val downloaded = pendingBytes()
        require(availableBytes(cache()) >= spec.unpackedBytes + spec.archiveBytes - downloaded + 512L * 1024 * 1024) { "ANIMA_INSTALL_SPACE_REQUIRED" }
        if (cancelled()) throw CancellationException("ANIMA_OPERATION_CANCELLED")
        if (!archive.exists()) {
            progress("下载 ${spec.name}", pending.length(), spec.archiveBytes)
            if (pending.length() < spec.archiveBytes) receive(spec.url(source), pending, pending.length(), spec.archiveBytes, cancelled) {
                require(it in 0..spec.archiveBytes) { "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" }
                progress("下载 ${spec.name}", it, spec.archiveBytes)
            }
        }
        val input = if (archive.exists()) archive else pending
        require(input.length() == spec.archiveBytes) { "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" }
        val digest = MessageDigest.getInstance("SHA-256")
        input.inputStream().use { stream ->
            val buffer = ByteArray(256 * 1024); var count = 0L
            while (true) {
                if (cancelled()) throw CancellationException("ANIMA_OPERATION_CANCELLED")
                val read = stream.read(buffer); if (read < 0) break
                digest.update(buffer, 0, read); count += read
                progress("校验完整下载包", count, spec.archiveBytes)
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != spec.sha256) {
            check(input.delete()) { "ANIMA_LOCAL_DOWNLOAD_CLEANUP_FAILED" }
            error("ANIMA_LOCAL_DOWNLOAD_DIGEST_MISMATCH")
        }
        if (input == pending) Files.move(pending.toPath(), archive.toPath(), StandardCopyOption.ATOMIC_MOVE)
        // 先核对真实目录集合，再发布；不能在发布后才发现拿到了错误格式或不完整的归档。
        ZipFile(archive).use { zip ->
            val entries = zip.entries().asSequence().filterNot { it.isDirectory }.toList()
            require(entries.size == spec.files.size && entries.map { it.name.substringAfterLast('/') }.toSet() == spec.files.keys &&
                entries.all { spec.files[it.name.substringAfterLast('/')] == it.size }) { "ANIMA_LOCAL_MODEL_FILES_MISSING" }
        }
        val model = archive.inputStream().use { stream -> store.importZipWithId(stream, spec.name, spec.format, soc,
            spec.modelId, cancelled, { bytes, _ -> progress("安装 ${spec.name}", bytes, spec.unpackedBytes) }) }
        return Result(model, !archive.delete())
    }

    private fun installResources(soc: String, source: LocalImageDownloadSource, cancelled: () -> Boolean,
        progress: (String, Long, Long) -> Unit,
        receive: (String, File, Long, Long, () -> Boolean, (Long) -> Unit) -> Unit): Result {
        require(availableBytes(cache()) >= spec.unpackedBytes + spec.archiveBytes - pendingBytes() + 512L * 1024 * 1024) { "ANIMA_INSTALL_SPACE_REQUIRED" }
        val parts = linkedMapOf<String, File>(); val hashes = linkedMapOf<String, String>(); var finished = 0L
        for (resource in spec.resources) {
            if (cancelled()) throw CancellationException("ANIMA_OPERATION_CANCELLED")
            val pending = file(".${resource.name}.part"); val ready = file(".${resource.name}.ready")
            require(pending.length() <= resource.bytes && ready.length() <= resource.bytes) { "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" }
            if (!ready.exists() && pending.length() < resource.bytes) receive(resource.url(source), pending, pending.length(), resource.bytes, cancelled) {
                require(it in 0..resource.bytes) { "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" }
                progress("下载 ${resource.name}", finished + it, spec.archiveBytes)
            }
            val input = if (ready.exists()) ready else pending
            require(input.length() == resource.bytes) { "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" }
            val digest = MessageDigest.getInstance("SHA-256"); var count = 0L
            input.inputStream().use { stream -> val buffer = ByteArray(256 * 1024)
                while (true) {
                    if (cancelled()) throw CancellationException("ANIMA_OPERATION_CANCELLED")
                    val read = stream.read(buffer); if (read < 0) break
                    digest.update(buffer, 0, read); count += read
                    progress("校验 ${resource.name}", finished + count, spec.archiveBytes)
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != resource.sha256) {
                check(input.delete()) { "ANIMA_LOCAL_DOWNLOAD_CLEANUP_FAILED" }; error("ANIMA_LOCAL_DOWNLOAD_DIGEST_MISMATCH")
            }
            if (input == pending) Files.move(pending.toPath(), ready.toPath(), StandardCopyOption.ATOMIC_MOVE)
            parts[resource.name] = ready; hashes[resource.name] = resource.sha256; finished += resource.bytes
        }
        // 标记文件没有远端内容；同一导入事务负责校验与原子发布，绝不先发布半套模型。
        for ((name, size) in spec.files.filterKeys { it !in parts }) {
            require(size == 0L) { "ANIMA_LOCAL_CATALOG_INVALID" }
            val marker = file(".$name.ready"); marker.writeBytes(byteArrayOf())
            parts[name] = marker; hashes[name] = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        }
        val model = store.importFilesWithId(parts, hashes, spec.name, spec.format, soc, spec.modelId, cancelled, spec.defaults) { bytes, _ ->
            progress("安装 ${spec.name}", bytes, spec.unpackedBytes)
        }
        var cleanup = false
        parts.values.forEach { if (!it.delete()) cleanup = true }
        return Result(model, cleanup)
    }
}
