package com.ai.assistance.operit.core.player

import android.content.Context
import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.math.roundToInt

/** 音乐前台服务持有一个歌词窗口；音频、进度和队列始终来自原 PlayerSession。 */
internal class MusicDesktopLyrics(private val context: Context, private val player: PlayerSession, private val scope: CoroutineScope) {
    private val workspace = MusicWorkspace.getInstance(context)
    private val windows = context.getSystemService(WindowManager::class.java)
    private var view: TextView? = null
    private val lines = MutableStateFlow(emptyList<MusicLyricLine>())
    private var translations = emptyMap<Double, MusicLyricLine>()
    private val failure = MutableStateFlow<String?>(null)
    private var lyricTrack: MusicTrack? = null
    private var job: Job? = null
    private var load: Job? = null
    private var dragging = false
    private var availableX = 0
    private var availableY = 0
    private var lastStyle: MusicDesktopLyricStyle? = null
    private var lastConfiguration = -1
    private var lastScreen = 0 to 0
    private val configurationRevision = MutableStateFlow(0)
    private val configuration = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) { configurationRevision.value++ }
        override fun onLowMemory() = Unit
    }
    private val params = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.TOP or Gravity.LEFT
    }

    fun start() {
        if (job != null) return
        context.registerComponentCallbacks(configuration)
        job = scope.launch {
            val style = combine(snapshotFlow { MusicDesktopLyricStyle.read(workspace.settings) }, configurationRevision) { value, _ -> value }
            combine(player.state, player.music, style, lines, failure) { state, music, config, _, _ -> Triple(state, music, config) }
                .collect { (state, music, config) ->
                    val projection = projectMusicSystem(state, music)
                    if (!config.enabled || !projection.active || !Settings.canDrawOverlays(context)) {
                        load?.cancel(); load = null; lyricTrack = null; lines.value = emptyList(); translations = emptyMap(); hide()
                        if (config.enabled && !Settings.canDrawOverlays(context)) {
                            workspace.setting("desktopLyric.enabled", false)
                            Toast.makeText(context, "悬浮窗权限已撤销，桌面歌词已关闭", Toast.LENGTH_SHORT).show()
                        }
                        return@collect
                    }
                    val track = workspace.localTrack(MusicWorkspace.track(music.queue.getOrNull(music.index)))
                    if (track != lyricTrack) {
                        lyricTrack = track; lines.value = emptyList(); translations = emptyMap(); failure.value = null; load?.cancel()
                        if (track != null) load = scope.launch {
                            try {
                                val lyrics = workspace.lyrics(track)
                                ensureActive()
                                translations = parseMusicLrc(lyrics.second).associateBy { it.seconds }
                                lines.value = parseMusicLrc(lyrics.first)
                            }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { failure.value = "歌词加载失败 · 关闭后重新开启 LRC 重试" }
                        }
                    }
                    val line = lines.value.lastOrNull { it.seconds <= projection.positionMillis / 1000.0 + config.offset }
                    val listening = state.request?.isVideoListening == true
                    val text = if (listening) state.subtitleText.ifBlank { "听视频 · 字幕间隙" } else failure.value ?: line?.text?.takeIf { it.isNotBlank() }?.let { original ->
                        if (config.translation) translations[line.seconds]?.text?.takeIf { it.isNotBlank() }?.let { "$original\n$it" } ?: original else original
                    } ?: track?.title.orEmpty()
                    try {
                        val label = view ?: createView().also { render(it, text, config); windows.addView(it, params); view = it }
                        if (render(label, text, config) && !dragging) windows.updateViewLayout(label, params)
                    } catch (_: RuntimeException) {
                        // 权限可在设置中被随时撤销；关闭当前窗口和偏好，不能让音乐服务崩溃。
                        failWindow()
                    }
                }
        }
    }
    private fun createView() = TextView(context).apply {
        ellipsize = android.text.TextUtils.TruncateAt.END
        var startX = 0f; var startY = 0f; var originX = 0; var originY = 0
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        setOnTouchListener { _, event ->
            if (lastStyle?.locked == true) return@setOnTouchListener false
            try {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { startX = event.rawX; startY = event.rawY; originX = params.x; originY = params.y; dragging = true; true }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = (originX + event.rawX - startX).roundToInt().coerceIn(0, availableX)
                        params.y = (originY + event.rawY - startY).roundToInt().coerceIn(0, availableY)
                        windows.updateViewLayout(this, params); true
                    }
                    MotionEvent.ACTION_UP -> {
                        dragging = false
                        if (kotlin.math.abs(event.rawX - startX) > slop || kotlin.math.abs(event.rawY - startY) > slop) {
                            workspace.setting(mapOf("desktopLyric.x" to desktopLyricFraction(params.x, availableX),
                                "desktopLyric.y" to desktopLyricFraction(params.y, availableY)))
                        } else { params.x = originX; params.y = originY; windows.updateViewLayout(this, params); performClick() }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> { dragging = false; params.x = originX; params.y = originY; windows.updateViewLayout(this, params); true }
                    else -> false
                }
            } catch (_: RuntimeException) { failWindow(); false }
        }
    }

    private fun render(label: TextView, text: String, style: MusicDesktopLyricStyle): Boolean {
        val density = context.resources.displayMetrics.density
        val (screenWidth, screenHeight) = if (Build.VERSION.SDK_INT >= 30) {
            val metrics = windows.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            (metrics.bounds.width() - insets.left - insets.right) to (metrics.bounds.height() - insets.top - insets.bottom)
        } else context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
        // 播放进度频繁发布，只有歌词/样式/屏幕变化才重测并提交窗口布局。
        if (view != null && lastStyle == style && label.text.toString() == text &&
            lastConfiguration == configurationRevision.value && lastScreen == (screenWidth to screenHeight)) return false
        val width = (screenWidth * style.width).roundToInt().coerceAtLeast(1)
        if (label.text.toString() != text) label.text = text
        if (lastStyle != style || view == null || lastConfiguration != configurationRevision.value) {
            label.textSize = style.size
            label.typeface = Typeface.create(style.font, if (style.bold) Typeface.BOLD else Typeface.NORMAL)
            label.setTextColor((style.color and 0xFFFFFF) or ((style.opacity * 255).roundToInt() shl 24))
            label.setShadowLayer(if (style.shadow) 2 * density else 0f, 0f, density, if (style.color == Color.BLACK) Color.WHITE else Color.BLACK)
            label.background = GradientDrawable().apply { cornerRadius = 10 * density; setColor(Color.argb((style.backgroundOpacity * 255).roundToInt(), 0, 0, 0)) }
            label.gravity = Gravity.CENTER_VERTICAL or when (style.align) { "left" -> Gravity.LEFT; "right" -> Gravity.RIGHT; else -> Gravity.CENTER_HORIZONTAL }
            label.maxLines = style.maxLines
            label.setPadding((12 * density).roundToInt(), (8 * density).roundToInt(), (12 * density).roundToInt(), (8 * density).roundToInt())
        }
        label.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(screenHeight.coerceAtLeast(1), View.MeasureSpec.AT_MOST))
        availableX = (screenWidth - width).coerceAtLeast(0)
        availableY = (screenHeight - label.measuredHeight).coerceAtLeast(0)
        params.width = width; params.height = label.measuredHeight.coerceAtLeast(1)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            if (style.locked) WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0
        // Android 12+ 对不可信悬浮窗限制触摸穿透；锁定时必须遵守系统最大遮挡透明度。
        params.alpha = if (style.locked && Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(InputManager::class.java).maximumObscuringOpacityForTouch.coerceIn(0f, 0.8f)
        } else 1f
        if (style.locked) dragging = false
        if (!dragging) {
            params.x = desktopLyricPosition(style.x, availableX)
            params.y = desktopLyricPosition(style.y, availableY)
        }
        lastStyle = style
        lastConfiguration = configurationRevision.value
        lastScreen = screenWidth to screenHeight
        return true
    }

    private fun failWindow() {
        hide(); workspace.setting("desktopLyric.enabled", false)
        Toast.makeText(context, "桌面歌词窗口无法显示，请检查悬浮窗权限后重新开启", Toast.LENGTH_LONG).show()
    }
    private fun hide() { view?.let { runCatching { windows.removeView(it) } }; view = null; lastStyle = null; dragging = false }
    fun close() { job?.cancel(); job = null; load?.cancel(); context.unregisterComponentCallbacks(configuration); hide() }
}
