package com.kiyori.feature.camera

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.ScreenShare
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.ai.assistance.operit.R
import com.kiyori.feature.browser.WebSessionFloatingTheme
import com.kiyori.feature.browser.WebSessionMinimizedCloseAction
import com.kiyori.feature.browser.WebSessionMinimizedIndicator
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.BROWSER_MINIMIZED_INDICATOR_CLOSE_ACTION_OVERLAP_DP
import com.kiyori.runtime.browser.browser.BROWSER_MINIMIZED_INDICATOR_CLOSE_ACTION_SIZE_DP
import com.kiyori.runtime.browser.browser.BrowserMinimizedIndicatorCloseEvent
import com.kiyori.runtime.browser.browser.BrowserMinimizedIndicatorCloseOverlayPolicy
import com.kiyori.runtime.browser.browser.BrowserMinimizedIndicatorCloseOverlayUpdate
import com.kiyori.runtime.browser.browser.BrowserMinimizedIndicatorClosePolicy
import com.kiyori.runtime.browser.browser.BrowserMinimizedIndicatorCloseState
import com.kiyori.runtime.tools.system.MediaProjectionCaptureManager
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.*

/**
 * 只持有搜题球和本次屏幕授权，不执行 AI 请求、不建立第二份历史。
 * 球体与浏览器/文件管理器/音乐的最小化悬浮球一致：40dp，长按在右上角显示叉号，点叉号关闭。
 */
class PhotoQuestionFloatingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windows: WindowManager
    private var indicator: ComposeView? = null
    private var indicatorParams: WindowManager.LayoutParams? = null
    private var closeAction: ComposeView? = null
    private var closeActionParams: WindowManager.LayoutParams? = null
    private var overlayOwner: PhotoOverlayLifecycleOwner? = null
    private var closeState = BrowserMinimizedIndicatorCloseState()
    private var closeHide: Runnable? = null
    private var projection: MediaProjection? = null
    private var capture: MediaProjectionCaptureManager? = null
    private var captureJob: Job? = null
    private var selecting = false
    private var workbenchVisible = false
    private var granted by mutableStateOf(false)
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate() { super.onCreate(); windows = getSystemService(WindowManager::class.java) }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            when (intent?.action) {
                STOP -> { stopSelf(); return START_NOT_STICKY }
                HIDE -> { workbenchVisible = true; refreshVisibility(); return START_NOT_STICKY }
                SHOW -> { workbenchVisible = false; refreshVisibility(); return START_NOT_STICKY }
                RESULT -> {
                    selecting = false
                    val data = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(DATA, Intent::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra<Intent>(DATA)
                    if (data != null && intent.getIntExtra(CODE, Activity.RESULT_CANCELED) == Activity.RESULT_OK) {
                        // token 只在 FGS 已声明 mediaProjection 类型后消费一次。
                        foreground(true)
                        projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, data)
                        val grantedProjection = checkNotNull(projection)
                        capture = MediaProjectionCaptureManager(this, grantedProjection) {
                            Toast.makeText(this, "屏幕授权已结束，搜题球已关闭", Toast.LENGTH_SHORT).show(); stopSelf()
                        }.also { it.setupDisplay(); check(it.isReady) { "无法创建屏幕捕获" } }
                        granted = true
                        Toast.makeText(this, "已选择画面，再次点击搜题球取图", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this, "已取消选屏，点击搜题球可重新选择", Toast.LENGTH_SHORT).show()
                    }
                    refreshVisibility()
                }
                else -> {
                    if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
                    foreground(capture != null)
                    if (indicator == null) showIndicator()
                    active = true
                }
            }
        } catch (failure: Exception) {
            AppLogger.e("PhotoFloating", "悬浮搜题启动或授权失败", failure)
            Toast.makeText(this, "悬浮搜题未启动：请检查悬浮窗和录屏授权后重试", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun foreground(capturing: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "悬浮搜题", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 1, PhotoWorkbenchActivity.intent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_kiyori_notification)
            .setContentTitle("悬浮搜题已开启")
            .setContentText(if (capturing) "点击搜题球截取已授权画面，确认后才发送给 AI" else "首次点击搜题球选择应用或全屏；长按搜题球显示关闭按钮")
            .setContentIntent(open).setOngoing(true).addAction(0, "停止悬浮搜题", stop).build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or (if (capturing) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
            else if (Build.VERSION.SDK_INT >= 29 && capturing) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        ServiceCompat.startForeground(this, NOTIFICATION, notification, type)
    }

    private fun showIndicator() {
        val owner = PhotoOverlayLifecycleOwner().apply {
            handleLifecycleEvent(Lifecycle.Event.ON_CREATE); handleLifecycleEvent(Lifecycle.Event.ON_START); handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        val params = WindowManager.LayoutParams(dp(40), dp(40), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = dp(16); y = resources.displayMetrics.heightPixels / 3 }
        val view = ComposeView(this).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            installOwners(this, owner)
            setContent {
                WebSessionFloatingTheme {
                    WebSessionMinimizedIndicator(
                        contentDescription = if (granted) "搜题球，点击截图搜题，长按显示关闭按钮" else "搜题球，点击选择应用或全屏，长按显示关闭按钮",
                        activeDownloadCount = 0, hasFailedDownloads = false, downloadPrompt = null,
                        onOpenBrowser = ::onIndicatorClick,
                        onDragBy = { dx, dy -> moveIndicatorBy(dx, dy) },
                        onLongPress = {
                            applyCloseEvent(BrowserMinimizedIndicatorCloseEvent.LONG_PRESS_RECOGNIZED)
                            indicator?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        },
                        onLongPressGestureFinished = { applyCloseEvent(BrowserMinimizedIndicatorCloseEvent.GESTURE_FINISHED) },
                        onConfirmBrowserDownload = {}, onCancelBrowserDownload = {},
                        idleIcon = if (granted) Icons.Outlined.DocumentScanner else Icons.Outlined.ScreenShare,
                    )
                }
            }
        }
        overlayOwner = owner; indicatorParams = params; indicator = view
        windows.addView(view, params)
    }

    private fun onIndicatorClick() {
        applyCloseEvent(BrowserMinimizedIndicatorCloseEvent.RESET)
        if (capture == null) selectScreen() else captureScreen()
    }

    /** 与浏览器最小化球共用同一状态机：按住期间叉号不可触摸，松手 3 秒后自动隐藏。 */
    private fun applyCloseEvent(event: BrowserMinimizedIndicatorCloseEvent) {
        val previous = closeState
        val transition = BrowserMinimizedIndicatorClosePolicy.reduce(previous, event)
        if (transition.cancelPendingHide) { closeHide?.let(handler::removeCallbacks); closeHide = null }
        closeState = transition.state
        when (BrowserMinimizedIndicatorCloseOverlayPolicy.resolveUpdate(previous, closeState)) {
            BrowserMinimizedIndicatorCloseOverlayUpdate.SHOW -> showCloseAction()
            BrowserMinimizedIndicatorCloseOverlayUpdate.HIDE -> hideCloseAction()
            BrowserMinimizedIndicatorCloseOverlayUpdate.UPDATE_TOUCHABILITY -> updateCloseActionLayout()
            BrowserMinimizedIndicatorCloseOverlayUpdate.NONE -> Unit
        }
        transition.scheduleHideAfterMillis?.let { delayMillis ->
            val hide = Runnable { closeHide = null; applyCloseEvent(BrowserMinimizedIndicatorCloseEvent.HIDE_TIMEOUT) }
            closeHide = hide; handler.postDelayed(hide, delayMillis)
        }
    }

    private fun showCloseAction() {
        val owner = overlayOwner ?: return
        if (indicator == null || closeAction != null) return
        val position = closeActionPosition() ?: return
        val size = dp(BROWSER_MINIMIZED_INDICATOR_CLOSE_ACTION_SIZE_DP)
        // 独立窗口让叉号越出 40dp 球体边界，同时不扩大常驻透明触控区域。
        val params = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            BrowserMinimizedIndicatorCloseOverlayPolicy.windowFlags(closeState.isLongPressGestureActive), PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP or Gravity.START; x = position.x; y = position.y }
        val view = ComposeView(this).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            installOwners(this, owner)
            setContent { WebSessionFloatingTheme { WebSessionMinimizedCloseAction("关闭搜题球", onCloseBrowser = { stopSelf() }) } }
        }
        try { windows.addView(view, params); closeAction = view; closeActionParams = params }
        catch (failure: Exception) { AppLogger.w("PhotoFloating", "无法显示搜题球关闭按钮", failure) }
    }

    private fun hideCloseAction() {
        val view = closeAction ?: return
        try { windows.removeView(view) } catch (failure: Exception) { AppLogger.w("PhotoFloating", "无法移除搜题球关闭按钮", failure) }
        closeAction = null; closeActionParams = null
    }

    private fun updateCloseActionLayout() {
        val view = closeAction ?: return
        val params = closeActionParams ?: return
        val position = closeActionPosition() ?: return
        params.flags = BrowserMinimizedIndicatorCloseOverlayPolicy.windowFlags(closeState.isLongPressGestureActive)
        params.x = position.x; params.y = position.y
        if (view.windowToken != null) windows.updateViewLayout(view, params)
    }

    private fun closeActionPosition() = indicatorParams?.let { ball ->
        BrowserMinimizedIndicatorCloseOverlayPolicy.resolvePosition(ball.x, ball.y, ball.width,
            dp(BROWSER_MINIMIZED_INDICATOR_CLOSE_ACTION_SIZE_DP), dp(BROWSER_MINIMIZED_INDICATOR_CLOSE_ACTION_OVERLAP_DP),
            resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
    }

    private fun moveIndicatorBy(dx: Int, dy: Int) {
        val view = indicator ?: return
        val params = indicatorParams ?: return
        params.x = (params.x + dx).coerceIn(0, (resources.displayMetrics.widthPixels - params.width).coerceAtLeast(0))
        params.y = (params.y + dy).coerceIn(0, (resources.displayMetrics.heightPixels - params.height).coerceAtLeast(0))
        if (view.windowToken != null) windows.updateViewLayout(view, params)
        updateCloseActionLayout()
    }

    private fun installOwners(view: View, owner: PhotoOverlayLifecycleOwner) {
        view.setViewTreeLifecycleOwner(owner); view.setViewTreeViewModelStoreOwner(owner); view.setViewTreeSavedStateRegistryOwner(owner)
    }

    /** 截图、选屏或工作台可见时隐藏球与叉号；叉号直接复位，避免透明窗口残留拦截触摸。 */
    private fun setOverlayVisible(visible: Boolean) {
        if (!visible) applyCloseEvent(BrowserMinimizedIndicatorCloseEvent.RESET)
        indicator?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
    }

    private fun selectScreen() {
        if (selecting) return
        selecting = true; refreshVisibility()
        try { startActivity(Intent(this, PhotoScreenPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (failure: Exception) { selecting = false; refreshVisibility(); AppLogger.e("PhotoFloating", "无法打开选屏", failure); Toast.makeText(this, "无法打开系统选屏，请回到应用重新开启", Toast.LENGTH_LONG).show() }
    }

    private fun captureScreen() {
        if (captureJob?.isActive == true || workbenchVisible) return
        captureJob = scope.launch {
            setOverlayVisible(false)
            try {
                // 先隐藏本应用浮球，等待合成完成；进入本应用页面前取图，避免拍到结果抽屉。
                delay(250)
                val manager = checkNotNull(capture) { "屏幕授权已失效" }
                val bitmap = withTimeout(2_500) {
                    var frame: Bitmap? = withContext(Dispatchers.IO) { manager.captureToBitmap() }
                    while (frame == null) { delay(60); frame = withContext(Dispatchers.IO) { manager.captureToBitmap() } }
                    frame
                }
                val file = withContext(Dispatchers.IO) {
                    try {
                        val output = File.createTempFile("question_screen_", ".jpg", cacheDir)
                        try { output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }; output }
                        catch (failure: Exception) { output.delete(); throw failure }
                    } finally { bitmap.recycle() }
                }
                startActivity(PhotoWorkbenchActivity.screenshotIntent(this@PhotoQuestionFloatingService,
                    FileProvider.getUriForFile(this@PhotoQuestionFloatingService, "$packageName.fileprovider", file)))
            } catch (timeout: TimeoutCancellationException) {
                Toast.makeText(this@PhotoQuestionFloatingService, "暂未收到屏幕画面，请确认所选应用可见后重试", Toast.LENGTH_LONG).show()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                AppLogger.e("PhotoFloating", "截图失败", failure)
                Toast.makeText(this@PhotoQuestionFloatingService, "截图失败，请确认授权画面可见后重试；受保护页面不能截图", Toast.LENGTH_LONG).show()
            } finally { captureJob = null; refreshVisibility() }
        }
    }
    private fun refreshVisibility() {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        setOverlayVisible(!(selecting || workbenchVisible || captureJob?.isActive == true))
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        capture?.onDisplayConfigurationChanged()
        try { moveIndicatorBy(0, 0) }
        catch (failure: Exception) { AppLogger.e("PhotoFloating", "浮球窗口已不可用", failure); stopSelf() }
    }
    override fun onDestroy() {
        active = false; handler.removeCallbacksAndMessages(null); scope.cancel()
        capture?.release(); capture = null
        projection?.stop(); projection = null
        hideCloseAction()
        indicator?.let { view -> try { if (view.isAttachedToWindow) windows.removeView(view) } catch (failure: Exception) { AppLogger.w("PhotoFloating", "无法移除搜题球", failure) } }
        indicator = null; indicatorParams = null
        overlayOwner?.apply { handleLifecycleEvent(Lifecycle.Event.ON_PAUSE); handleLifecycleEvent(Lifecycle.Event.ON_STOP); handleLifecycleEvent(Lifecycle.Event.ON_DESTROY) }
        overlayOwner = null
        stopForeground(STOP_FOREGROUND_REMOVE); super.onDestroy()
    }
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
    companion object {
        private const val CHANNEL = "photo_question_floating"
        private const val NOTIFICATION = 2073
        private const val START = "photo.start"; private const val STOP = "photo.stop"
        private const val HIDE = "photo.hide"; private const val SHOW = "photo.show"
        private const val RESULT = "photo.result"; private const val DATA = "data"; private const val CODE = "code"
        @Volatile private var active = false
        fun start(context: Context) { ContextCompat.startForegroundService(context, Intent(context, PhotoQuestionFloatingService::class.java).setAction(START)) }
        fun stop(context: Context) { if (active) context.startService(Intent(context, PhotoQuestionFloatingService::class.java).setAction(STOP)) }
        fun setWorkbenchVisible(context: Context, visible: Boolean) { if (active) context.startService(Intent(context, PhotoQuestionFloatingService::class.java).setAction(if (visible) HIDE else SHOW)) }
        internal fun consent(context: Context, code: Int, data: Intent?) {
            if (active) context.startService(Intent(context, PhotoQuestionFloatingService::class.java).setAction(RESULT).putExtra(CODE, code).putExtra(DATA, data))
            else Toast.makeText(context, "搜题球已关闭，请回到拍题页重新开启", Toast.LENGTH_LONG).show()
        }
    }
}

/** 悬浮窗 ComposeView 的生命周期宿主（与浏览器最小化球写法一致）。 */
private class PhotoOverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)
    init { if (Looper.myLooper() == Looper.getMainLooper()) savedStateController.performRestore(null) }
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    fun handleLifecycleEvent(event: Lifecycle.Event) {
        if (Looper.myLooper() == Looper.getMainLooper()) lifecycleRegistry.handleLifecycleEvent(event)
        else Handler(Looper.getMainLooper()).post { lifecycleRegistry.handleLifecycleEvent(event) }
    }
}

/** 系统拥有来源选择与授权界面；取消不会创建 projection，不重用授权 Intent。 */
class PhotoScreenPermissionActivity : ComponentActivity() {
    private val permission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        PhotoQuestionFloatingService.consent(this, result.resultCode, result.data); finish()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) permission.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
    }
}
