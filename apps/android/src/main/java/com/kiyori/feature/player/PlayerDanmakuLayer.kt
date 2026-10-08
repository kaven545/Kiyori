package com.kiyori.feature.player

import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.PlayerCompanionState
import com.kiyori.runtime.player.PlayerSessionState
import com.kiyori.runtime.player.PositionedPlayerDanmaku
import com.kiyori.runtime.player.filterPlayerDanmaku
import com.kiyori.runtime.player.layoutPlayerDanmaku
import kotlin.math.floor

@Composable
internal fun PlayerDanmakuLayer(state: PlayerSessionState, companions: PlayerCompanionState, settings: PlayerDanmakuSettings) {
    if (!settings.enabled || companions.entries.isEmpty() || companions.requestId != state.request?.requestId) return
    val fontPixels = with(LocalDensity.current) { settings.textSize.sp.toPx() }
    val paint = remember(fontPixels) { Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = fontPixels; typeface = android.graphics.Typeface.DEFAULT_BOLD } }
    var width by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableFloatStateOf(0f) }
    val lineHeight = fontPixels * 1.4f
    val positioned by produceState<List<PositionedPlayerDanmaku>>(emptyList(), companions.entries, width, height, settings, fontPixels) {
        value = emptyList()
        if (width <= 0 || height <= 0) { value = emptyList(); return@produceState }
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val measure = Paint(paint)
            val lanes = floor(height * settings.areaPercent / 100f / lineHeight).toInt().coerceIn(1, 32)
            layoutPlayerDanmaku(filterPlayerDanmaku(companions.entries, settings), lanes,
                settings.durationSeconds.toDouble(), measure::measureText)
        }
    }
    var time by remember { mutableDoubleStateOf(state.positionSeconds) }
    LaunchedEffect(state.positionSeconds, state.paused, state.buffering, state.loading, state.seeking, state.speed) {
        val anchor = SystemClock.elapsedRealtimeNanos()
        time = state.positionSeconds
        if (!state.paused && !state.buffering && !state.loading && !state.seeking) {
            while (true) withFrameNanos {
                // 播放快照暂时停更时冻结，避免缓冲状态迟到导致弹幕脱离视频。
                time = state.positionSeconds + ((SystemClock.elapsedRealtimeNanos() - anchor) / 1e9).coerceAtMost(0.35) * state.speed
            }
        }
    }
    Canvas(Modifier.fillMaxSize().onSizeChanged {
        width = it.width.toFloat()
        height = it.height.toFloat()
    }) {
        val now = time - companions.delaySeconds
        // 排序数组二分到当前窗口，逐帧不扫描整部视频。
        var low = 0; var high = positioned.size
        while (low < high) { val mid = (low + high) ushr 1; if (positioned[mid].entry.seconds <= now) low = mid + 1 else high = mid }
        var count = 0
        for (i in low - 1 downTo 0) {
            val item = positioned[i]
            val age = now - item.entry.seconds
            if (age > settings.durationSeconds) break
            if (age < 0 || age >= item.lifetime) continue
            if (++count > 128) break
            val x = when (item.entry.mode) {
                4, 5 -> (size.width - item.width) / 2
                6 -> -item.width + (age / item.lifetime * (size.width + item.width)).toFloat()
                else -> size.width - (age / item.lifetime * (size.width + item.width)).toFloat()
            }
            val y = (item.lane + 1) * lineHeight
            paint.color = (0xFF000000.toInt() or item.entry.color)
            paint.alpha = settings.opacity * 255 / 100
            paint.setShadowLayer(3f, 1f, 1f, android.graphics.Color.BLACK)
            drawContext.canvas.nativeCanvas.drawText(item.entry.text, x, y, paint)
        }
    }
}
