package com.ai.assistance.operit.core.player

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.*
import android.widget.Toast
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.ai.assistance.operit.ui.features.player.*
import com.kiyori.feature.player.*
import com.kiyori.feature.player.PlayerFloatingBounds
import com.kiyori.feature.player.PlayerFloatingRect
import com.kiyori.feature.player.PlayerFloatingWindow
import com.kiyori.feature.player.movePlayerFloatingRect
import com.kiyori.feature.player.playerFloatingAspect
import com.kiyori.feature.player.resolvePlayerFloatingRect
import com.kiyori.platform.services.ServiceLifecycleOwner
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.player.PlayerPresentation
import com.kiyori.runtime.player.PlayerDebugLogBuffer
import com.kiyori.runtime.player.PlayerDebugLogLevel
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSurfaceRole
import com.kiyori.runtime.player.next
import kotlinx.coroutines.*

/** 仅持有系统窗口；播放、队列和 Surface 交接仍由 PlayerSession 唯一持有。 */
internal class PlayerFloatingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val owner = ServiceLifecycleOwner()
    private lateinit var player: PlayerSession
    private lateinit var windows: WindowManager
    private lateinit var windowContext: Context
    private val windowCallbacks = object : ComponentCallbacks {
        override fun onConfigurationChanged(newConfig: Configuration) {
            val previousDensity = density
            density = windowContext.resources.displayMetrics.density
            reflow(widthScale = density / previousDensity)
        }
        @Deprecated("Android no longer dispatches low-memory callbacks")
        override fun onLowMemory() = Unit
    }
    private var view: ComposeView? = null
    private var params: WindowManager.LayoutParams? = null
    private var bounds: PlayerFloatingBounds? = null
    private var rect: PlayerFloatingRect? = null
    private var aspect = 16f / 9f
    private var density = 1f
    private var collecting = false
    private var collectionJob: Job? = null
    private var stopping = false
    private var lastPaused: Boolean? = null
    private var pendingEntry = false
    private var entryRequestId: String? = null
    private var entryActivityGeneration: Long? = null
    private lateinit var appOps: AppOpsManager
    private val permissionListener = AppOpsManager.OnOpChangedListener { _, packageName ->
        if (packageName == this.packageName) android.os.Handler(mainLooper).post {
            if (!stopping && !Settings.canDrawOverlays(this)) fail(SecurityException("Overlay permission revoked"))
        }
    }
    private lateinit var audio: android.media.AudioManager
    private lateinit var audioFocus: android.media.AudioFocusRequest
    private var hasAudioFocus = false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF && ownsFloating()) player.setPaused(true)
            if (intent?.action == android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY && ownsFloating()) player.setPaused(true)
        }
    }

    override fun onCreate() {
        super.onCreate()
        player = PlayerSession.getInstance(this)
        // Service 不是可视上下文；大屏/分屏的窗口资源和显示区域必须来自同一个 overlay 容器。
        windowContext = if (Build.VERSION.SDK_INT >= 30) {
            val display = requireNotNull(getSystemService(android.hardware.display.DisplayManager::class.java)
                .getDisplay(Display.DEFAULT_DISPLAY))
            createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else this
        windows = windowContext.getSystemService(WindowManager::class.java)
        density = windowContext.resources.displayMetrics.density
        windowContext.registerComponentCallbacks(windowCallbacks)
        audio = getSystemService(android.media.AudioManager::class.java)
        audioFocus = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE).build())
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { change ->
                if (!stopping && change != android.media.AudioManager.AUDIOFOCUS_GAIN) {
                    hasAudioFocus = false
                    audio.abandonAudioFocusRequest(audioFocus)
                    if (ownsFloating()) player.setPaused(true)
                }
            }.build()
        appOps = getSystemService(AppOpsManager::class.java)
        appOps.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, permissionListener)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_START)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "视频小窗", NotificationManager.IMPORTANCE_LOW))
        ContextCompat.registerReceiver(this, screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == CLOSE) { if (ownsFloating()) player.close(); stopSelf(); return START_NOT_STICKY }
        if (intent?.action == TOGGLE) { if (ownsFloating()) player.togglePause(); return START_NOT_STICKY }
        // stopSelf 与下一次显式进入可能交错；同一个服务实例必须可被新 startId 重新启用。
        if (stopping) { stopping = false; lastPaused = null }
        try {
            startForeground(NOTIFICATION, notification(player.state.value.paused))
            check(Settings.canDrawOverlays(this)) { "Overlay permission unavailable" }
            val snapshot = player.state.value
            PlayerDebugLogBuffer.append("PlayerFloatingService",
                "进入小窗 enterFromFullscreen=${intent?.getBooleanExtra("enterFromFullscreen", false)} phase=${snapshot.surfaceLease.phase} native=${snapshot.surfaceLease.nativeState}")
            if (!snapshot.hasMedia || snapshot.presentation == PlayerPresentation.AUDIO_ONLY) { stopSelf(); return START_NOT_STICKY }
            if (intent?.getStringExtra("requestId") != snapshot.request?.requestId) {
                if (!collecting) stopSelf()
                return START_NOT_STICKY
            }
            val enter = intent?.getBooleanExtra("enterFromFullscreen", false) == true &&
                intent.getLongExtra("activityGeneration", -1) == snapshot.surfaceLease.activityRequestGeneration
            if (snapshot.presentation == PlayerPresentation.FULLSCREEN_PLAYER && !enter && !collecting) {
                stopSelf(); return START_NOT_STICKY
            }
            // 前台服务已启动后才关闭 Activity，避免 Android 15 的后台启动限制。
            if (snapshot.presentation == PlayerPresentation.FULLSCREEN_PLAYER && enter) {
                pendingEntry = true
                entryRequestId = snapshot.request?.requestId
                entryActivityGeneration = snapshot.surfaceLease.activityRequestGeneration
                player.requestFloating()
            }
            collectionJob?.cancel()
            run {
                collecting = true
                collectionJob = scope.launch {
                    player.state.collect { state ->
                        if (stopping) return@collect
                        if (pendingEntry && (state.request?.requestId != entryRequestId ||
                                state.surfaceLease.activityRequestGeneration != entryActivityGeneration &&
                                state.surfaceLease.transferTarget != PlayerSurfaceRole.FLOATING)) pendingEntry = false
                        if (!state.hasMedia || state.presentation == PlayerPresentation.BROWSER_ONLY || state.presentation == PlayerPresentation.AUDIO_ONLY ||
                            (state.presentation == PlayerPresentation.FULLSCREEN_PLAYER && !pendingEntry && state.surfaceLease.transferTarget != PlayerSurfaceRole.FLOATING)) {
                            stopping = true
                            removeWindow()
                            stopSelf()
                        } else if (state.presentation == PlayerPresentation.FLOATING_PLAYER) {
                            pendingEntry = false
                            try {
                                check(Settings.canDrawOverlays(this@PlayerFloatingService)) { "Overlay permission revoked" }
                                val nextAspect = playerFloatingAspect(state.videoAspectRatio)
                                if (view == null) { aspect = nextAspect; showWindow() }
                                else if (aspect != nextAspect) { aspect = nextAspect; reflow() }
                                // 通知、切集等入口也可能在锁屏后请求播放；统一在窗口宿主阻止隐藏画面发声。
                                if (!state.paused && (!getSystemService(android.os.PowerManager::class.java).isInteractive ||
                                        getSystemService(KeyguardManager::class.java).isKeyguardLocked)) {
                                    player.setPaused(true)
                                    return@collect
                                }
                                if (lastPaused != state.paused || !state.paused && !hasAudioFocus) {
                                    if (!state.paused && !hasAudioFocus) {
                                        hasAudioFocus = audio.requestAudioFocus(audioFocus) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                                        if (!hasAudioFocus) {
                                            lastPaused = null
                                            player.setPaused(true)
                                            Toast.makeText(this@PlayerFloatingService, "其他应用正在使用音频，请稍后继续播放", Toast.LENGTH_SHORT).show()
                                            return@collect
                                        }
                                    } else if (state.paused && hasAudioFocus) {
                                        audio.abandonAudioFocusRequest(audioFocus)
                                        hasAudioFocus = false
                                    }
                                    lastPaused = state.paused
                                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(state.paused))
                                    params?.let { layout ->
                                        layout.flags = if (state.paused) layout.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
                                            else layout.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                                    }
                                    updateWindow()
                                }
                            } catch (error: Exception) { fail(error) }
                        } else if (pendingEntry) player.requestFloating()
                    }
                }
            }
        } catch (error: Exception) { fail(error) }
        return START_NOT_STICKY
    }

    private fun ownsFloating(): Boolean = player.state.value.let {
        it.hasMedia && (it.presentation == PlayerPresentation.FLOATING_PLAYER || it.surfaceLease.transferTarget == PlayerSurfaceRole.FLOATING)
    }

    private fun safeBounds(): PlayerFloatingBounds {
        val margin = 8f * density
        if (Build.VERSION.SDK_INT >= 30) {
            val metrics = windows.maximumWindowMetrics
            val area = metrics.bounds
            val inset = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val bottom = maxOf(inset.bottom, view?.rootWindowInsets?.getInsets(WindowInsets.Type.ime())?.bottom ?: 0)
            return PlayerFloatingBounds(inset.left + margin, inset.top + margin,
                (area.width() - inset.left - inset.right - 2 * margin).coerceAtLeast(1f),
                (area.height() - inset.top - bottom - 2 * margin).coerceAtLeast(1f))
        }
        val metrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION") windows.defaultDisplay.getRealMetrics(metrics)
        val inset = view?.rootWindowInsets
        @Suppress("DEPRECATION")
        return PlayerFloatingBounds((inset?.systemWindowInsetLeft ?: 0) + margin, (inset?.systemWindowInsetTop ?: 0) + margin,
            (metrics.widthPixels - (inset?.systemWindowInsetLeft ?: 0) - (inset?.systemWindowInsetRight ?: 0) - margin * 2).coerceAtLeast(1f),
            (metrics.heightPixels - (inset?.systemWindowInsetTop ?: 0) - (inset?.systemWindowInsetBottom ?: 0) - margin * 2).coerceAtLeast(1f))
    }

    private fun showWindow() {
        bounds = safeBounds()
        rect = resolvePlayerFloatingRect(checkNotNull(bounds), density, aspect)
        val layout = WindowManager.LayoutParams(1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            title = "Kiyori 视频小窗"
        }
        params = layout
        val compose = ComposeView(windowContext).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            clipPlayerFloatingOutline()
            elevation = 8f * density
            setOnApplyWindowInsetsListener { _, insets -> post { if (!stopping) reflow() }; insets }
            setContent {
                val state by player.state.collectAsState()
                PlayerFloatingWindow(player, state, ::move, ::resize, ::scale,
                    onRestore = { if (player.state.value.presentation == PlayerPresentation.FLOATING_PLAYER) player.requestFullscreenFromFloating() },
                    onClose = { player.close() })
            }
        }
        applyRect(layout)
        windows.addView(compose, layout)
        view = compose
        PlayerDebugLogBuffer.append("PlayerFloatingService", "小窗已挂载 ${layout.width}x${layout.height} windowContext=${Build.VERSION.SDK_INT >= 30}")
    }

    private fun reflow(widthScale: Float = 1f) {
        val old = rect ?: return
        val previous = bounds ?: return
        val next = safeBounds()
        val x = if (previous.width > old.width) (old.x - previous.left) / (previous.width - old.width) else 0.5f
        val y = if (previous.height > old.height) (old.y - previous.top) / (previous.height - old.height) else 0.5f
        val nextRect = resolvePlayerFloatingRect(next, density, aspect, old.width * widthScale, x, y)
        bounds = next
        if (nextRect != rect) { rect = nextRect; updateWindow() }
    }

    private fun move(dx: Float, dy: Float) {
        val old = rect ?: return
        rect = movePlayerFloatingRect(old, checkNotNull(bounds), dx, dy)
        updateWindow()
    }

    private fun scale(factor: Float) { rect?.let { resize(it.width * (factor - 1)) } }
    private fun resize(delta: Float) {
        val old = rect ?: return
        val area = bounds ?: return
        val sized = resolvePlayerFloatingRect(area, density, aspect, old.width + delta)
        rect = movePlayerFloatingRect(sized.copy(x = old.x, y = old.y), area, 0f, 0f)
        updateWindow()
    }

    private fun applyRect(layout: WindowManager.LayoutParams) { rect?.let {
        layout.x = it.x.toInt(); layout.y = it.y.toInt()
        layout.width = it.width.toInt().coerceAtLeast(1); layout.height = it.height.toInt().coerceAtLeast(1)
    } }

    private fun updateWindow() {
        val current = view ?: return
        val layout = params ?: return
        applyRect(layout)
        try { windows.updateViewLayout(current, layout) } catch (error: Exception) { fail(error) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val previousDensity = density
        density = windowContext.resources.displayMetrics.density
        // 相对位置必须由旧像素矩形计算，先缩放旧矩形会破坏右/下边缘的定位比例。
        reflow(widthScale = density / previousDensity)
    }

    private fun notification(paused: Boolean): Notification {
        fun action(name: String, code: Int) = PendingIntent.getService(this, code,
            Intent(this, PlayerFloatingService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Kiyori 视频小窗").setContentText(if (paused) "已暂停 · 可在小窗中恢复完整播放器" else "正在播放 · 可拖动小窗调整位置")
            .setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, if (paused) "播放" else "暂停", action(TOGGLE, 1)).build())
            .addAction(Notification.Action.Builder(null, "关闭", action(CLOSE, 2)).build()).build()
    }

    private fun fail(error: Exception) {
        if (stopping) return
        AppLogger.e("PlayerFloatingService", "Floating window failed: ${error.javaClass.simpleName}")
        PlayerDebugLogBuffer.append(PlayerDebugLogLevel.ERROR, "PlayerFloatingService",
            "小窗失败 type=${error.javaClass.simpleName} phase=${player.state.value.surfaceLease.phase} overlayPermission=${Settings.canDrawOverlays(this)}")
        Toast.makeText(this, "小窗无法显示，请检查悬浮窗权限后重试", Toast.LENGTH_LONG).show()
        stopping = true
        if (ownsFloating()) player.close()
        removeWindow()
        stopSelf()
    }

    private fun removeWindow() {
        view?.let { current ->
            view = null
            try { windows.removeViewImmediate(current) } catch (error: IllegalArgumentException) {
                AppLogger.w("PlayerFloatingService", "Window already removed: ${error.javaClass.simpleName}")
            }
            current.disposeComposition()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        val shouldClose = !stopping && (ownsFloating() || pendingEntry && player.state.value.request?.requestId == entryRequestId)
        stopping = true
        if (shouldClose) player.close()
        removeWindow()
        unregisterReceiver(screenReceiver)
        appOps.stopWatchingMode(permissionListener)
        windowContext.unregisterComponentCallbacks(windowCallbacks)
        audio.abandonAudioFocusRequest(audioFocus)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        owner.viewModelStore.clear()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "kiyori_video_floating"
        private const val NOTIFICATION = 4207
        private const val CLOSE = "com.kiyori.player.floating.CLOSE"
        private const val TOGGLE = "com.kiyori.player.floating.TOGGLE"
        fun start(context: Context, enterFromFullscreen: Boolean = false): Boolean = try {
            check(Settings.canDrawOverlays(context))
            val snapshot = PlayerSession.getInstance(context).state.value
            ContextCompat.startForegroundService(context, Intent(context, PlayerFloatingService::class.java)
                .putExtra("requestId", snapshot.request?.requestId)
                .putExtra("activityGeneration", snapshot.surfaceLease.activityRequestGeneration)
                .putExtra("enterFromFullscreen", enterFromFullscreen))
            true
        } catch (error: Exception) {
            AppLogger.e("PlayerFloatingService", "Cannot start floating window: ${error.javaClass.simpleName}")
            Toast.makeText(context, "无法启动小窗，请检查悬浮窗权限", Toast.LENGTH_LONG).show()
            false
        }
    }
}
