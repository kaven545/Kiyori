package com.kiyori.platform.anima

import androidx.annotation.Keep

/** 仅在 :anima worker 中加载；handle 生命周期覆盖同步推理与取消调用。 */
internal object AnimaGenerationBridge {
    init { System.loadLibrary("MNNWrapper") }

    @Keep interface Observer {
        @Keep fun onProgress(phase: Int, completed: Int, total: Int)
        @Keep fun onPerformance(metric: Int, microseconds: Long, calls: Long, bytes: Long)
    }

    @JvmStatic external fun createTask(): Long
    @JvmStatic external fun runtimeVersion(): String
    @JvmStatic external fun cancelTask(handle: Long)
    @JvmStatic external fun releaseTask(handle: Long)
    @JvmStatic external fun generate(
        handle: Long, modelDirectory: String, qwenIds: IntArray, t5Ids: IntArray,
        t5Weights: FloatArray, noise: FloatArray, steps: Int, threads: Int, cacheEnabled: Boolean, observer: Observer,
    ): ByteArray?

    @JvmStatic external fun generateHarem(
        handle: Long, modelDirectory: String, qwenIds: IntArray, t5Ids: IntArray,
        t5Weights: FloatArray, noise: FloatArray, width: Int, height: Int, steps: Int, threads: Int, observer: Observer,
    ): ByteArray?
}
