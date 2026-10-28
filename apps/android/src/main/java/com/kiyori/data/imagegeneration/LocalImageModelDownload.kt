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
    val archive: String, val archiveBytes: Long, val sha256: String, val files: Map<String, Long>) {
    init {
        require(LocalImageModel.idPattern.matches(modelId) && revision.matches(Regex("[a-f0-9]{40}")) &&
            sha256.matches(Regex("[a-f0-9]{64}")) && archive.matches(Regex("[A-Za-z0-9_.-]+\\.zip")) && archiveBytes > 0 &&
            files.keys.containsAll(LocalImageFormat.ANIMA_QNN.requiredFiles) && files.values.all { it >= 0 }) { "ANIMA_LOCAL_CATALOG_INVALID" }
    }
    val unpackedBytes get() = files.values.sum()
    fun url(source: LocalImageDownloadSource) = "${source.base}/xororz/anima-qnn/resolve/$revision/$archive"
}

/** 来源锁来自作者仓库的 LFS 摘要和实际 ZIP 目录；不跟随 main 或远程可变目录。 */
internal object LocalImageDownloadCatalog {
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
    fun pendingBytes(): Long = listOf(file(".zip.part"), file(".zip")).sumOf { it.length() }.also {
        require(it in 0..spec.archiveBytes) { "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" }
    }
    fun clear() {
        listOf(file(".zip.part"), file(".zip")).forEach { value ->
            check(!value.exists() || value.delete()) { "ANIMA_LOCAL_DOWNLOAD_CLEANUP_FAILED" }
        }
    }
    fun install(soc: String, source: LocalImageDownloadSource, cancelled: () -> Boolean,
        progress: (String, Long, Long) -> Unit,
        receive: (String, File, Long, Long, () -> Boolean, (Long) -> Unit) -> Unit): Result {
        if (store.list().any { it.id == spec.modelId }) {
            return store.acquire(spec.modelId, cancelled).use { Result(it.model, pendingBytes() > 0) }
        }
        val pending = file(".zip.part"); val archive = file(".zip")
        val downloaded = pendingBytes()
        require(availableBytes(cache()) >= spec.unpackedBytes + spec.archiveBytes - downloaded + 512L * 1024 * 1024) { "ANIMA_INSTALL_SPACE_REQUIRED" }
        if (cancelled()) throw CancellationException("ANIMA_OPERATION_CANCELLED")
        if (!archive.exists()) {
            progress("下载 Anima 模型", pending.length(), spec.archiveBytes)
            if (pending.length() < spec.archiveBytes) receive(spec.url(source), pending, pending.length(), spec.archiveBytes, cancelled) {
                require(it in 0..spec.archiveBytes) { "ANIMA_LOCAL_DOWNLOAD_SIZE_INVALID" }
                progress("下载 Anima 模型", it, spec.archiveBytes)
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
        val model = archive.inputStream().use { stream -> store.importZipWithId(stream, spec.name, LocalImageFormat.ANIMA_QNN, soc,
            spec.modelId, cancelled, { bytes, _ -> progress("安装 Anima 模型", bytes, spec.unpackedBytes) }) }
        return Result(model, !archive.delete())
    }
}
