package com.kiyori.data.anima

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.CancellationException
import org.json.JSONObject

internal data class AnimaSavedImage(val id: String, val image: File, val metadata: File)
internal data class AnimaResultParameters(val request: AnimaGenerationRequest, val elapsedMs: Long, val runtimeVersion: String)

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
                put("schema_version", 1); put("prompt", request.prompt); put("seed", request.seed)
                put("noise_algorithm", "splitmix64_box_muller_52_v1")
                put("steps", request.steps); put("cpu_threads", request.cpuThreads); put("model_id", request.modelId)
                put("width", 512); put("height", 512); put("elapsed_ms", elapsedMs)
                put("experimental", true); put("quality_accepted", false)
                put("diffusion_backend", "neuron8_host_qk"); put("text_vae_backend", "mnn_cpu_fp32")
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

    fun parameters(id: String): AnimaResultParameters {
        val metadata = get(id).metadata
        // 合法的16KiB提示词在JSON中可膨胀为六倍；上限须覆盖发布端的完整合法集合。
        require(metadata.length() in 1..128 * 1024) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        val json = JSONObject(metadata.readText(Charsets.UTF_8))
        require(json.getInt("schema_version") == 1 && json.getInt("width") == 512 && json.getInt("height") == 512) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        require(json.opt("seed") is Long || json.opt("seed") is Int) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        require(json.opt("steps") is Int && json.opt("cpu_threads") is Int && json.opt("prompt") is String && json.opt("model_id") is String) { "ANIMA_RESULT_PARAMETERS_INVALID" }
        val request = AnimaGenerationRequest(json.getString("prompt"), json.getLong("seed"), json.getInt("steps"),
            json.getInt("cpu_threads"), json.getString("model_id")).also { it.validate() }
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
