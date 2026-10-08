package com.kiyori.runtime.tools.system

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import com.ai.assistance.operit.core.tools.system.ScreenCaptureService

/**
 * Global holder for the MediaProjection token/instance.
 * This allows StandardUITools to access the projection without passing it around everywhere.
 */
object MediaProjectionHolder {
    var mediaProjection: MediaProjection? = null
    var permissionResultData: Intent? = null
    var permissionResultCode: Int = 0

    fun clear(context: Context) {
        try {
            mediaProjection?.stop()
        } catch (e: Exception) {
            // Ignore
        }
        mediaProjection = null
        permissionResultData = null
        permissionResultCode = 0
        ScreenCaptureService.stop(context)
    }
}
