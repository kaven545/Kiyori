package com.ai.assistance.operit.ui.features.player

import android.content.pm.ActivityInfo

internal const val PLAYER_CONTROLS_AUTO_HIDE_MILLIS = 3_000L
internal const val PLAYER_UNLOCK_BUTTONS_AUTO_HIDE_MILLIS = 3_000L
internal const val PLAYER_HORIZONTAL_GESTURE_MAX_SPAN_SECONDS = 300.0

/** 用按下位置裁决整段手势，系统边缘滑入画面后也不能被播放器接管。 */
internal fun isPlayerGestureStartAllowed(y: Float, height: Int, topGuard: Float, bottomGuard: Float): Boolean =
    y.isFinite() && height > 0 && y >= topGuard && y < height - bottomGuard

/** 缓存是实际读取范围，不是从零开始的下载百分比；拖动草稿不能改变缓存起点。 */
internal fun playerBufferedFractionRange(state: com.ai.assistance.operit.core.player.PlayerSessionState): ClosedFloatingPointRange<Float>? {
    // file/content/本地路径已具备完整文件；解复用器的预读水位不代表下载缓存。
    val uri = state.request?.uri ?: return null
    if (uri.startsWith("file:", true) || uri.startsWith("content:", true) || uri.startsWith("/")) return null
    val duration = state.durationSeconds
    if (!duration.isFinite() || duration <= 0 || state.seeking || state.pendingSeekTargetSeconds != null) return null
    val start = if (state.fullVideoCacheComplete) state.fullVideoCacheStartSeconds else state.positionSeconds
    val end = if (state.fullVideoCacheComplete) state.fullVideoCacheEndSeconds else state.bufferedPositionSeconds
    if (start == null || end == null || !start.isFinite() || !end.isFinite() || end <= start) return null
    val left = (start / duration).coerceIn(0.0, 1.0).toFloat()
    val right = (end / duration).coerceIn(0.0, 1.0).toFloat()
    return if (right > left) left..right else null
}

internal enum class PlayerControlsTapAction {
    SHOW_CONTROLS,
    HIDE_CONTROLS,
    SHOW_UNLOCK_BUTTONS,
}

internal data class PlayerControlsAutoHideInputs(
    val controlsVisible: Boolean,
    val controlsLocked: Boolean,
    val paused: Boolean,
    val loading: Boolean,
    val popupVisible: Boolean,
    val logVisible: Boolean,
    val seekActive: Boolean,
    val gestureActive: Boolean,
)

internal fun resolvePlayerControlsTapAction(
    controlsVisible: Boolean,
    controlsLocked: Boolean,
): PlayerControlsTapAction =
    when {
        controlsLocked -> PlayerControlsTapAction.SHOW_UNLOCK_BUTTONS
        controlsVisible -> PlayerControlsTapAction.HIDE_CONTROLS
        else -> PlayerControlsTapAction.SHOW_CONTROLS
    }

internal fun shouldAutoHidePlayerControls(inputs: PlayerControlsAutoHideInputs): Boolean =
    inputs.controlsVisible &&
        !inputs.controlsLocked &&
        !inputs.paused &&
        !inputs.loading &&
        !inputs.popupVisible &&
        !inputs.logVisible &&
        !inputs.seekActive &&
        !inputs.gestureActive

internal fun resolvePlayerHorizontalGestureSeekTarget(
    basePositionSeconds: Double,
    durationSeconds: Double,
    horizontalDeltaPx: Float,
    gestureWidthPx: Int,
): Double {
    if (durationSeconds <= 0.0 || gestureWidthPx <= 0) {
        return basePositionSeconds.coerceAtLeast(0.0)
    }
    val spanSeconds = durationSeconds.coerceAtMost(PLAYER_HORIZONTAL_GESTURE_MAX_SPAN_SECONDS)
    val deltaSeconds = horizontalDeltaPx / gestureWidthPx.toDouble() * spanSeconds
    return (basePositionSeconds + deltaSeconds).coerceIn(0.0, durationSeconds)
}

internal fun resolvePlayerGravityOrientationRequest(
    previousEnabled: Boolean?,
    enabled: Boolean,
): Int? =
    when {
        previousEnabled == enabled -> null
        enabled -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
