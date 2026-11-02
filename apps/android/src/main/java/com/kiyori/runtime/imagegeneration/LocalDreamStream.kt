package com.kiyori.runtime.imagegeneration

import java.io.BufferedReader
import java.io.Reader
import java.util.Base64
import org.json.JSONObject

/** 原生协议以 complete 事件结束，没有 [DONE]；EOF、HTTP 200 或进度 100% 都不代表成功。 */
internal object LocalDreamStream {
    const val MAX_LINE = 96 * 1024 * 1024
    data class Result(val png: ByteArray, val width: Int, val height: Int, val seed: Long,
        val generationTimeMs: Long? = null, val firstStepTimeMs: Long? = null)
    fun read(reader: Reader, width: Int, height: Int, seed: Long, cancelled: () -> Boolean,
        progress: (Int, Int, ByteArray?) -> Unit): Result =
        readWithDiagnostics(reader, width, height, seed, cancelled, {}, progress)

    fun readWithDiagnostics(reader: Reader, width: Int, height: Int, seed: Long, cancelled: () -> Boolean,
        diagnostic: (com.kiyori.data.imagegeneration.LocalImageEngineDiagnostic) -> Unit,
        progress: (Int, Int, ByteArray?) -> Unit): Result {
        var result: Result? = null
        val source = reader.buffered()
        var lastStep = 0
        while (true) {
            if (cancelled()) throw java.util.concurrent.CancellationException("ANIMA_OPERATION_CANCELLED")
            val line = boundedLine(source) ?: break
            if (!line.startsWith("data:")) continue
            val payload = line.substring(5).trim()
            if (payload == "[DONE]") break
            val value = JSONObject(payload)
            require(result == null) { "ANIMA_LOCAL_STREAM_INVALID" }
            when (value.getString("type")) {
                "error" -> {
                    require(payload.length <= 16 * 1024) { "ANIMA_LOCAL_STREAM_INVALID" }
                    throw com.kiyori.data.imagegeneration.LocalImageEngineFailure(value.optString("message"))
                }
                "diagnostic" -> {
                    require(payload.length <= 4096) { "ANIMA_LOCAL_DIAGNOSTIC_INVALID" }
                    diagnostic(com.kiyori.data.imagegeneration.LocalImageEngineDiagnostic.parse(value))
                }
                "progress" -> {
                    val step = value.getInt("step"); val total = value.getInt("total_steps")
                    // 上游把文本编码、图像编码和 VAE 也计入进度，50 采样步可报告 53 个阶段步。
                    // 图生图完成输入编码后按 strength 缩短采样计划，因此分母可变；成功仍只认 complete。
                    require(total in 1..53 && step in lastStep..total) { "ANIMA_LOCAL_STREAM_INVALID" }
                    lastStep = step
                    val preview = value.optString("image").takeIf { it.isNotEmpty() }?.let {
                        require(it.length <= 4 * 1024 * 1024 && value.optString("format") == "jpeg") { "ANIMA_LOCAL_PREVIEW_INVALID" }
                        Base64.getDecoder().decode(it)
                    }
                    progress(step, total, preview)
                }
                "complete" -> {
                    require(value.getString("format") == "png" && value.getInt("width") == width && value.getInt("height") == height &&
                        value.getLong("seed") == seed) { "ANIMA_IMAGE_BOUNDARY_INVALID" }
                    val encoded = value.getString("image")
                    require(encoded.length in 12..MAX_LINE) { "ANIMA_PNG_INVALID" }
                    val bytes = Base64.getDecoder().decode(encoded)
                    require(bytes.size in 24..64 * 1024 * 1024 && bytes.take(8).toByteArray().contentEquals(
                        byteArrayOf(0x89.toByte(), 80, 78, 71, 13, 10, 26, 10))) { "ANIMA_PNG_INVALID" }
                    val bounds = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.BIG_ENDIAN)
                    require(bounds.getInt(8) == 13 && bounds.getInt(12) == 0x49484452 &&
                        bounds.getInt(16) == width && bounds.getInt(20) == height) { "ANIMA_IMAGE_BOUNDARY_INVALID" }
                    fun time(name: String): Long? {
                        if (!value.has(name)) return null
                        val number = value.get(name)
                        require((number is Long || number is Int) && (number as Number).toLong() in 0..86_400_000L) { "ANIMA_LOCAL_STREAM_INVALID" }
                        return number.toLong()
                    }
                    result = Result(bytes, width, height, seed, time("generation_time_ms"), time("first_step_time_ms"))
                }
                else -> error("ANIMA_LOCAL_STREAM_INVALID")
            }
        }
        return requireNotNull(result) { "ANIMA_LOCAL_STREAM_INCOMPLETE" }
    }
    private fun boundedLine(reader: BufferedReader): String? {
        val result = StringBuilder()
        while (true) {
            val next = reader.read()
            if (next < 0) return result.takeIf { it.isNotEmpty() }?.toString()
            if (next == 10) return result.toString().removeSuffix("\r")
            require(result.length < MAX_LINE) { "ANIMA_LOCAL_STREAM_TOO_LARGE" }
            result.append(next.toChar())
        }
    }
}
