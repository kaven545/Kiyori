package com.kiyori.data.anima

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.CancellationException
import org.json.JSONObject
import com.kiyori.data.imagegeneration.LocalImageRequest

internal data class AnimaSavedImage(val id: String, val image: File, val metadata: File)
internal data class AnimaResultParameters(val request: AnimaGenerationRequest, val elapsedMs: Long, val runtimeVersion: String)
internal class AnimaResultDeletionException(val removedId: String, cause: Exception) :
    IllegalStateException("ANIMA_RESULT_DELETE_FAILED", cause)

/** 一次发布 PNG 与复现参数；只有完整目录成为结果，不把 .save 事务当作作品。 */
internal class AnimaResultStore(private val root: File) {
    init { require(root.mkdirs() || root.isDirectory) }

    fun publish(png: ByteArray, request: AnimaGenerationRequest, elapsedMs: Long, runtimeVersion: String, cancelled: () -> Boolean = { false }): AnimaSavedImage {
        require(png.size in 8..8 * 1024 * 1024 && png.take(8).toByteArray().contentEquals(
            byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a))) { "ANIMA_PNG_INVALID" }
        request.validate()
        require(runtimeVersion.matches(Regex("8\\.[0-9]{1,3}\\.[0-9]{1,3}"))) { "ANIMA_RUNTIME_VERSION_INVALID" }
        val id = UUID.randomUUID().toString()
        val staging = File(root, ".save-$id")
        require(staging.mkdir()) { "ANIMA_RESULT_STAGING_FAILED" }
        try {
            File(staging, "image.png").writeBytes(png)
            File(staging, "parameters.json").writeText(JSONObject().apply {
                val harem = request.modelId == AnimaModelCatalog.harem1mp.id
                put("schema_version", if (harem) 2 else 1); put("prompt", request.prompt); put("seed", request.seed)
                put("noise_algorithm", "splitmix64_box_muller_52_v1")
                put("steps", request.steps); put("cpu_threads", request.cpuThreads); put("model_id", request.modelId)
                put("cache_enabled", request.cacheEnabled)
                put("width", request.width); put("height", request.height); put("elapsed_ms", elapsedMs)
                put("experimental", true); put("quality_accepted", false)
                put("diffusion_backend", if (harem) "neuron8_harem_fourgraph" else "neuron8_host_qk")
                if (harem) { put("text_backend", "mnn_cpu_fp32"); put("vae_backend", "neuron8") }
                else put("text_vae_backend", "mnn_cpu_fp32")
                put("neuron_version", runtimeVersion)
            }.toString(), Charsets.UTF_8)
            if (cancelled()) throw CancellationException("ANIMA_OPERATION_CANCELLED")
            Files.move(staging.toPath(), File(root, id).toPath(), StandardCopyOption.ATOMIC_MOVE)
            return get(id)
        } finally {
            if (staging.exists()) {
                File(staging, "image.png").delete()
                File(staging, "parameters.json").delete()
                check(staging.delete()) { "ANIMA_RESULT_CLEANUP_FAILED" }
            }
        }
    }

    fun list(limit: Int = 50): List<AnimaSavedImage> {
        require(limit in 1..100) { "ANIMA_HISTORY_LIMIT_INVALID" }
        return (root.listFiles() ?: error("ANIMA_HISTORY_READ_FAILED")).filter {
        it.isDirectory && it.name.matches(Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"))
        }.sortedWith(compareByDescending<File> { it.lastModified() }.thenBy { it.name }).take(limit).map { get(it.name) }
    }

    fun latest(): AnimaSavedImage? = list(1).firstOrNull()

    /** 新格式与旧作品共用原子目录和删除 owner；旧 schema 1/2 不改写。 */
    fun publishLocal(png: ByteArray, request: LocalImageRequest, elapsedMs: Long, width: Int = request.outputWidth,
        height: Int = request.outputHeight, parentId: String? = null, cancelled: () -> Boolean = { false }): AnimaSavedImage {
        request.validate()
        // 统一画布允许8px窄边；发布边界须与已验证请求一致，不能在推理成功后套回旧128px下限。
        val minimum = if (request.animaFlexible) 8 else 128
        require(elapsedMs >= 0 && width in minimum..8192 && height in minimum..8192 && width.toLong() * height <= 16_777_216 &&
            png.size in 24..80 * 1024 * 1024 && png.take(8).toByteArray().contentEquals(
                byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10))) { "ANIMA_PNG_INVALID" }
        val bounds = java.nio.ByteBuffer.wrap(png).order(java.nio.ByteOrder.BIG_ENDIAN)
        require(bounds.getInt(8) == 13 && bounds.getInt(12) == 0x49484452 &&
            bounds.getInt(16) == width && bounds.getInt(20) == height) { "ANIMA_IMAGE_BOUNDARY_INVALID" }
        // 原图尺寸必须等于执行请求；只有带父作品身份的派生图才允许使用另外的尺寸。
        require(if (parentId == null) width == request.outputWidth && height == request.outputHeight
            else parentId.matches(Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"))) { "ANIMA_IMAGE_BOUNDARY_INVALID" }
        val id = UUID.randomUUID().toString()
        val staging = File(root, ".save-$id")
        require(staging.mkdir()) { "ANIMA_RESULT_STAGING_FAILED" }
        try {
            File(staging, "image.png").writeBytes(png)
            File(staging, "parameters.json").writeText(JSONObject().put("schema_version", 3).put("request", request.json())
                .put("width", width).put("height", height).put("elapsed_ms", elapsedMs)
                .put("runtime", if (request.animaFlexible) "kiyori-anima-flexible-v1" else if (request.animaNativeGlobal) "kiyori-anima-native-global-v1" else if (request.animaNativeTiled) "kiyori-anima-native-tiled-v1" else "localdream-3.0.0-alpha.6")
                .put("engine_commit", "db162df4d9bb6efc6595250423d8df26241f4c27").put("parent_id", parentId)
                .put("experimental", true).put("quality_accepted", false).toString(), Charsets.UTF_8)
            if (cancelled()) throw CancellationException("ANIMA_OPERATION_CANCELLED")
            Files.move(staging.toPath(), File(root, id).toPath(), StandardCopyOption.ATOMIC_MOVE)
            return get(id)
        } finally {
            if (staging.exists()) { File(staging, "image.png").delete(); File(staging, "parameters.json").delete()
                check(staging.delete()) { "ANIMA_RESULT_CLEANUP_FAILED" } }
        }
    }

    fun localParameters(id: String): LocalImageRequest? {
        val metadata = get(id).metadata
        require(metadata.length() in 1..256 * 1024) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        val json = JSONObject(metadata.readText(Charsets.UTF_8))
        if (json.getInt("schema_version") != 3) return null
        return LocalImageRequest.parse(json.getJSONObject("request").toString())
    }

    /** 删除前冻结完整 ID 集合，不能让新生成的作品落入“清空”的旧确认范围。 */
    fun snapshotIds(): List<String> = (root.listFiles() ?: error("ANIMA_HISTORY_READ_FAILED"))
        .mapNotNull { file ->
            if (file.name.matches(Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"))) file.name
            else pendingPattern.matchEntire(file.name)?.groupValues?.get(1)
        }.distinct().sorted()

    fun delete(id: String) {
        // 可删除损坏作品，但拒绝链接、未知文件和越界路径。先完整检查再移出可见作品集。
        require(id.matches(Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"))) { "ANIMA_RESULT_ID_INVALID" }
        val pending = (root.listFiles() ?: error("ANIMA_RESULT_DELETE_FAILED")).filter {
            pendingPattern.matchEntire(it.name)?.groupValues?.get(1) == id
        }
        val directory = File(root, id)
        if (!Files.exists(directory.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS) && pending.isNotEmpty()) {
            pending.forEach(::purgeDeleted); return
        }
        require(directory.canonicalFile.parentFile == root.canonicalFile && directory.isDirectory &&
            !Files.isSymbolicLink(directory.toPath())) { "ANIMA_RESULT_PATH_INVALID" }
        val children = directory.listFiles() ?: error("ANIMA_RESULT_DELETE_FAILED")
        require(children.all { it.name in setOf("image.png", "parameters.json") && it.isFile &&
            !Files.isSymbolicLink(it.toPath()) }) { "ANIMA_RESULT_PATH_INVALID" }
        val trash = File(root, ".delete-$id-${UUID.randomUUID()}")
        Files.move(directory.toPath(), trash.toPath(), StandardCopyOption.ATOMIC_MOVE)
        try {
            purgeDeleted(trash)
            pending.forEach(::purgeDeleted)
        } catch (failure: Exception) {
            // 已移出但清理未完成必须显式报错，不声称磁盘已释放。
            throw AnimaResultDeletionException(id, failure)
        }
    }

    fun deleteSnapshot(ids: List<String>) {
        require(ids.distinct().size == ids.size && ids.all {
            it.matches(Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"))
        }) { "ANIMA_RESULT_ID_INVALID" }
        ids.forEach(::delete)
    }

    private fun purgeDeleted(directory: File) {
        require(pendingPattern.matches(directory.name) && directory.canonicalFile.parentFile == root.canonicalFile &&
            directory.isDirectory && !Files.isSymbolicLink(directory.toPath())) { "ANIMA_RESULT_PATH_INVALID" }
        val files = directory.listFiles() ?: error("ANIMA_RESULT_DELETE_FAILED")
        require(files.all { it.name in setOf("image.png", "parameters.json") && it.isFile &&
            !Files.isSymbolicLink(it.toPath()) }) { "ANIMA_RESULT_PATH_INVALID" }
        files.forEach { Files.delete(it.toPath()) }
        Files.delete(directory.toPath())
    }

    private val pendingPattern = Regex("\\.delete-([a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})-[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")

    fun parameters(id: String): AnimaResultParameters {
        val metadata = get(id).metadata
        // 合法的16KiB提示词在JSON中可膨胀为六倍；上限须覆盖发布端的完整合法集合。
        require(metadata.length() in 1..128 * 1024) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        val json = JSONObject(metadata.readText(Charsets.UTF_8))
        val schema = json.getInt("schema_version")
        require(schema in 1..2 && json.opt("width") is Int && json.opt("height") is Int &&
            (schema != 1 || json.getInt("width") == 512 && json.getInt("height") == 512)) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        require(json.opt("seed") is Long || json.opt("seed") is Int) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        require(json.opt("steps") is Int && json.opt("cpu_threads") is Int && json.opt("prompt") is String && json.opt("model_id") is String) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        require(!json.has("cache_enabled") || json.opt("cache_enabled") is Boolean) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        val request = AnimaGenerationRequest(json.getString("prompt"), json.getLong("seed"), json.getInt("steps"),
            json.getInt("cpu_threads"), json.getString("model_id"), json.optBoolean("cache_enabled", false),
            json.getInt("width"), json.getInt("height")).also { it.validate() }
        require((schema == 2) == (request.modelId == AnimaModelCatalog.harem1mp.id)) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        val elapsed = json.getLong("elapsed_ms")
        val runtime = json.getString("neuron_version")
        require(elapsed >= 0 && runtime.matches(Regex("8\\.[0-9]{1,3}\\.[0-9]{1,3}"))) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        return AnimaResultParameters(request, elapsed, runtime)
    }

    fun get(id: String): AnimaSavedImage {
        require(id.matches(Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"))) { "ANIMA_RESULT_ID_INVALID" }
        val directory = File(root, id)
        require(directory.canonicalFile.parentFile == root.canonicalFile && !Files.isSymbolicLink(directory.toPath())) { "ANIMA_RESULT_PATH_INVALID" }
        val image = File(directory, "image.png")
        val metadata = File(directory, "parameters.json")
        require(image.isFile && metadata.isFile && !Files.isSymbolicLink(image.toPath()) && !Files.isSymbolicLink(metadata.toPath())) {
            "ANIMA_RESULT_INCOMPLETE"
        }
        return AnimaSavedImage(id, image, metadata)
    }
}
