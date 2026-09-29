package com.ai.assistance.operit.core.player

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** 音乐前台服务持有一个歌词窗口；音频、进度和队列始终来自原 PlayerSession。 */
internal class MusicDesktopLyrics(private val context: Context, private val player: PlayerSession, private val scope: CoroutineScope) {
    private val workspace = MusicWorkspace.getInstance(context)
    private val windows = context.getSystemService(WindowManager::class.java)
    private var view: TextView? = null
    private val lines = MutableStateFlow(emptyList<MusicLyricLine>())
    private val failure = MutableStateFlow<String?>(null)
    private var lyricKey: String? = null
    private var job: Job? = null
    private var load: Job? = null
    private val params = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = 160
    }

    fun start() {
        job = scope.launch {
            combine(player.state, player.music, snapshotFlow { Triple(workspace.flag("desktopLyric.enabled", false), workspace.flag("desktopLyric.locked", false), workspace.number("lyric.offset", 0.0)) }, lines, failure) { state, music, config, _, _ -> Triple(state, music, config) }
                .collect { (state, music, config) ->
                    val projection = projectMusicSystem(state, music)
                    if (!config.first || !projection.active || !Settings.canDrawOverlays(context)) {
                        load?.cancel(); load = null; lyricKey = null; lines.value = emptyList(); hide(); return@collect
                    }
                    val track = workspace.localTrack(MusicWorkspace.track(music.queue.getOrNull(music.index)))
                    if (track?.key != lyricKey) {
                        lyricKey = track?.key; lines.value = emptyList(); failure.value = null; load?.cancel()
                        if (track != null) load = scope.launch {
                            try { lines.value = parseMusicLrc(workspace.lyrics(track).first) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { failure.value = "歌词加载失败 · 关闭后重新开启 LRC 重试" }
                        }
                    }
                    try {
                        val label = view ?: TextView(context).apply {
                            textSize = 20f; setTextColor(Color.WHITE); setShadowLayer(3f, 0f, 1f, Color.BLACK)
                            setBackgroundColor(0x66202020); gravity = Gravity.CENTER; setPadding(16, 12, 16, 12)
                            var startY = 0f; var originY = 0
                            setOnTouchListener { _, event ->
                                when (event.actionMasked) {
                                    MotionEvent.ACTION_DOWN -> { startY = event.rawY; originY = params.y; true }
                                    MotionEvent.ACTION_MOVE -> { params.y = (originY + event.rawY - startY).toInt().coerceIn(0, (context.resources.displayMetrics.heightPixels - height).coerceAtLeast(0)); windows.updateViewLayout(this, params); true }
                                    MotionEvent.ACTION_UP -> { performClick(); true }
                                    else -> false
                                }
                            }
                            windows.addView(this, params); view = this
                        }
                        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            if (config.second) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0
                        if (params.flags != flags) { params.flags = flags; windows.updateViewLayout(label, params) }
                        label.text = failure.value ?: lines.value.lastOrNull { it.seconds <= projection.positionMillis / 1000.0 + config.third }?.text?.takeIf { it.isNotBlank() } ?: track?.title.orEmpty()
                    } catch (_: RuntimeException) {
                        // 权限可在设置中被随时撤销；关闭当前窗口和偏好，不能让音乐服务崩溃。
                        hide(); workspace.setting("desktopLyric.enabled", false)
                    }
                }
        }
    }
    private fun hide() { view?.let { runCatching { windows.removeView(it) } }; view = null }
    fun close() { job?.cancel(); load?.cancel(); hide() }
}
