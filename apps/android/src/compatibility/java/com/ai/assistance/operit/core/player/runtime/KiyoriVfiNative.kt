package com.ai.assistance.operit.core.player.runtime

import android.graphics.SurfaceTexture
import android.view.Surface

internal object KiyoriVfiNative {
    @Volatile private var loaded: Boolean? = null

    fun ensureLoaded(): Boolean {
        loaded?.let { return it }
        return synchronized(this) {
            loaded?.let { return@synchronized it }
            runCatching {
                System.loadLibrary("kiyori_vfi")
                true
            }.getOrDefault(false).also { loaded = it }
        }
    }

    external fun nativeCreate(
        outputSurface: Surface,
        width: Int,
        height: Int,
        profile: Int,
        multiplier: Int,
        artifactMasking: Int,
        sceneChangeMode: Int,
        maxOutputFps: Int,
        subtitleGuard: Boolean,
        playbackSpeed: Float,
        superResActive: Boolean,
    ): Long

    external fun nativeGetOesTextureId(handle: Long): Int

    external fun nativeBindSurfaceTexture(handle: Long, surfaceTexture: SurfaceTexture)

    external fun nativeNotifyFrameAvailable(handle: Long)

    external fun nativeResize(handle: Long, width: Int, height: Int)

    external fun nativeUpdateConfig(
        handle: Long,
        profile: Int,
        multiplier: Int,
        artifactMasking: Int,
        sceneChangeMode: Int,
        maxOutputFps: Int,
        subtitleGuard: Boolean,
        playbackSpeed: Float,
        superResActive: Boolean,
    )

    external fun nativeSetPaused(handle: Long, paused: Boolean)

    external fun nativeResetTemporalState(handle: Long)

    external fun nativeReadTelemetry(handle: Long, outFloats: FloatArray, outLongs: LongArray)

    external fun nativeDestroy(handle: Long)
}
