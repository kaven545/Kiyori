package com.kiyori.data.anima

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.CancellationException
import org.json.JSONObject

internal data class AnimaSavedImage(val id: String, val image: File, val metadata: File)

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

    fun latest(): AnimaSavedImage? = root.listFiles().orEmpty().filter {
        it.isDirectory && it.name.matches(Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}"))
    }.maxByOrNull { it.lastModified() }?.let { get(it.name) }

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
