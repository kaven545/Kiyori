package com.ai.assistance.operit.core.player.runtime

import android.graphics.SurfaceTexture
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationSettings
import com.ai.assistance.operit.core.player.PlayerFrameInterpolationTelemetry
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * 零拷贝 GPU 光流多倍任意相位插帧管线（VFI v3 防撕裂版）：
 * mpv（含硬件解码 + 旗舰超分着色器）输出至内部 SurfaceTexture ->
 * libkiyori_vfi.so (OpenGL ES 3.2 抗锯齿金字塔 + 9 点结构光流 + 矢量中值/边缘屏障滤波 +
 * 逐相位精准投影 + 边界吸附全分辨率合成 + 超分协同降载) ->
 * 精准多倍/满帧节拍（2×/3×/4×/5×/分数满帧）呈现到真实展示 Surface。
 */
internal class PlayerFrameInterpolationPipeline private constructor(
    private val outputSurface: Surface,
    private val nativeHandle: Long,
    private val surfaceTexture: SurfaceTexture,
    val producerSurface: Surface,
    private val listenerThread: HandlerThread,
    private val closedFlag: AtomicBoolean,
    initialWidth: Int,
    initialHeight: Int,
) {
    private val telemetryFloats = FloatArray(5)
    private val telemetryLongs = LongArray(5)
    private var lastAppliedFrameRateHint = 0f
    private var lastWidth = initialWidth
    private var lastHeight = initialHeight
    private val closed: Boolean
        get() = closedFlag.get()

    fun updateSize(width: Int, height: Int) {
        if (closed || width < 2 || height < 2) return
        if (width == lastWidth && height == lastHeight) return
        lastWidth = width
        lastHeight = height
        surfaceTexture.setDefaultBufferSize(width, height)
        KiyoriVfiNative.nativeResize(nativeHandle, width, height)
    }

    fun updateConfig(
        settings: PlayerFrameInterpolationSettings,
        playbackSpeed: Double,
        superResActive: Boolean,
    ) {
        if (closed) return
        KiyoriVfiNative.nativeUpdateConfig(
            handle = nativeHandle,
            profile = settings.mode.nativeId,
            multiplier = settings.multiplier.nativeId,
            artifactMasking = settings.artifactMasking.nativeId,
            sceneChangeMode = settings.sceneChangeMode.nativeId,
            maxOutputFps = settings.maxOutputFps,
            subtitleGuard = settings.subtitleGuard,
            playbackSpeed = playbackSpeed.toFloat(),
            superResActive = superResActive,
        )
    }

    fun setPaused(paused: Boolean) {
        if (closed) return
        KiyoriVfiNative.nativeSetPaused(nativeHandle, paused)
    }

    fun resetTemporalState() {
        if (closed) return
        KiyoriVfiNative.nativeResetTemporalState(nativeHandle)
    }

    fun readTelemetry(): PlayerFrameInterpolationTelemetry {
        if (closed) return PlayerFrameInterpolationTelemetry()
        KiyoriVfiNative.nativeReadTelemetry(nativeHandle, telemetryFloats, telemetryLongs)
        val active = telemetryLongs[0] != 0L
        val sourceFps = telemetryFloats[0].takeIf(Float::isFinite) ?: 0f
        val outputFps = telemetryFloats[1].takeIf(Float::isFinite) ?: 0f
        val gpuTimeMs = telemetryFloats[2].takeIf(Float::isFinite) ?: 0f
        val targetFps = telemetryFloats[3].takeIf(Float::isFinite) ?: 0f
        val effectiveMultiplier = telemetryFloats[4].takeIf { it.isFinite() && it >= 1f } ?: 1f
        val bypassReasonId =
            when (telemetryLongs[4].toInt()) {
                1 -> "paused"
                2 -> "fps_cap"
                3 -> "high_speed"
                4 -> "warmup"
                5 -> "unsupported"
                else -> "none"
            }
        updateDisplayFrameRateHint(active = active, targetFps = if (active) targetFps else 0f)
        return PlayerFrameInterpolationTelemetry(
            active = active,
            sourceFps = sourceFps,
            outputFps = outputFps,
            gpuTimeMs = gpuTimeMs,
            targetFps = targetFps,
            effectiveMultiplier = effectiveMultiplier,
            interpolatedFrames = telemetryLongs[1].coerceAtLeast(0L),
            sceneCuts = telemetryLongs[2].coerceAtLeast(0L),
            duplicateSkips = telemetryLongs[3].coerceAtLeast(0L),
            bypassReasonId = bypassReasonId,
        )
    }

    private fun updateDisplayFrameRateHint(active: Boolean, targetFps: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !outputSurface.isValid) return
        val quantized =
            if (!active || targetFps < 20f || !targetFps.isFinite()) {
                0f
            } else {
                when {
                    targetFps <= 52f -> 48f
                    targetFps <= 64f -> 60f
                    targetFps <= 78f -> 72f
                    targetFps <= 93f -> 90f
                    targetFps <= 104f -> 96f
                    targetFps <= 126f -> 120f
                    else -> 144f
                }
            }
        if (abs(quantized - lastAppliedFrameRateHint) < 0.5f) return
        lastAppliedFrameRateHint = quantized
        runCatching {
            val compat =
                if (quantized > 0f) {
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE
                } else {
                    Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
                }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                outputSurface.setFrameRate(
                    quantized,
                    compat,
                    Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS,
                )
            } else {
                outputSurface.setFrameRate(quantized, compat)
            }
        }
    }

    fun close() {
        if (!closedFlag.compareAndSet(false, true)) return
        updateDisplayFrameRateHint(active = false, targetFps = 0f)
        runCatching { surfaceTexture.setOnFrameAvailableListener(null) }
        // 先终止并等待帧信号线程退出，再释放 C++ VfiEngine 指针，
        // 避免队列中残留的 onFrameAvailable 回调在 nativeDestroy 后访问已释放指针触发 SIGSEGV。
        runCatching {
            listenerThread.quit()
            if (Thread.currentThread() !== listenerThread) {
                listenerThread.join(1000L)
            }
        }
        // Must terminate and join the native EGL/GLES render thread BEFORE releasing SurfaceTexture.
        runCatching { KiyoriVfiNative.nativeDestroy(nativeHandle) }
        runCatching { producerSurface.release() }
        runCatching { surfaceTexture.release() }
    }

    companion object {
        fun start(
            outputSurface: Surface,
            width: Int,
            height: Int,
            settings: PlayerFrameInterpolationSettings,
            playbackSpeed: Double,
            superResActive: Boolean,
        ): PlayerFrameInterpolationPipeline {
            check(KiyoriVfiNative.ensureLoaded()) { "libkiyori_vfi 原生库加载失败" }
            check(outputSurface.isValid) { "插帧输出 Surface 无效" }
            val safeWidth = width.coerceAtLeast(2)
            val safeHeight = height.coerceAtLeast(2)
            val handle =
                KiyoriVfiNative.nativeCreate(
                    outputSurface = outputSurface,
                    width = safeWidth,
                    height = safeHeight,
                    profile = settings.mode.nativeId,
                    multiplier = settings.multiplier.nativeId,
                    artifactMasking = settings.artifactMasking.nativeId,
                    sceneChangeMode = settings.sceneChangeMode.nativeId,
                    maxOutputFps = settings.maxOutputFps,
                    subtitleGuard = settings.subtitleGuard,
                    playbackSpeed = playbackSpeed.toFloat(),
                    superResActive = superResActive,
                )
            check(handle != 0L) { "无法初始化 GPU 光流插帧引擎" }
            val oesTexId = KiyoriVfiNative.nativeGetOesTextureId(handle)
            check(oesTexId != 0) {
                KiyoriVfiNative.nativeDestroy(handle)
                "无法创建零拷贝外部 OES 纹理"
            }
            val listenerThread = HandlerThread("KiyoriVfiFrameSignal").apply { start() }
            val listenerHandler = Handler(listenerThread.looper)
            val surfaceTexture =
                try {
                    SurfaceTexture(oesTexId).apply {
                        setDefaultBufferSize(safeWidth, safeHeight)
                    }
                } catch (error: Exception) {
                    listenerThread.quitSafely()
                    KiyoriVfiNative.nativeDestroy(handle)
                    throw error
                }
            val producerSurface =
                try {
                    Surface(surfaceTexture)
                } catch (error: Exception) {
                    surfaceTexture.release()
                    listenerThread.quitSafely()
                    KiyoriVfiNative.nativeDestroy(handle)
                    throw error
                }
            val closedFlag = AtomicBoolean(false)
            KiyoriVfiNative.nativeBindSurfaceTexture(handle, surfaceTexture)
            surfaceTexture.setOnFrameAvailableListener(
                {
                    if (!closedFlag.get()) {
                        KiyoriVfiNative.nativeNotifyFrameAvailable(handle)
                    }
                },
                listenerHandler,
            )
            return PlayerFrameInterpolationPipeline(
                outputSurface = outputSurface,
                nativeHandle = handle,
                surfaceTexture = surfaceTexture,
                producerSurface = producerSurface,
                listenerThread = listenerThread,
                closedFlag = closedFlag,
                initialWidth = safeWidth,
                initialHeight = safeHeight,
            )
        }
    }
}
