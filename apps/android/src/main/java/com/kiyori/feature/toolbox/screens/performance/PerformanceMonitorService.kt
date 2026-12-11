package com.kiyori.feature.toolbox.screens.performance

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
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
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.browser.WebSessionFloatingTheme
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.performance.monitor.MonitorState
import com.kiyori.runtime.performance.monitor.OverlayConfig
import com.kiyori.runtime.performance.monitor.OverlayStyle
import com.kiyori.runtime.performance.monitor.PerformanceMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 前台服务仅持有用户启动的后台记录与悬浮监控窗租约；
 * 采样与文件状态全部归唯一所有者 PerformanceMonitor。
 */
class PerformanceMonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val monitor by lazy { PerformanceMonitor.get(this) }
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    private var overlayView: ComposeView? = null
    private var owner: MonitorOverlayOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private var observation: Job? = null
    private var lastLockedFlag: Boolean = false
    private var lastNotificationSignature: String = ""
    private var serviceSessionToken: Long = 0L

    override fun onCreate() {
        super.onCreate()
        serviceSessionToken = monitor.registerServiceSession()
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val action = intent.action ?: ACTION_START_RECORDING

        if (action == ACTION_STOP_ALL || action == STOP_LEGACY) {
            monitor.stopAllServiceLeases()
            stopSelf()
            return START_NOT_STICKY
        }

        if (action == ACTION_TOGGLE_LOCK) {
            monitor.toggleOverlayLock()
            return START_NOT_STICKY
        }

        try {
            ensureForeground(monitor.state.value)
            ensureObserver()

            when (action) {
                ACTION_START_RECORDING -> {
                    scope.launch {
                        try {
                            withContext(NonCancellable) { monitor.beginRecording() }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            KiyoriLogger.e("PerformanceMonitor", "启动后台记录失败", error)
                            monitor.reportError(error.message ?: "无法启动后台记录")
                            if (!monitor.state.value.overlay) stopSelf()
                        }
                    }
                }
                ACTION_STOP_RECORDING -> {
                    scope.launch {
                        withContext(NonCancellable) { monitor.finishRecording() }
                        if (!monitor.state.value.overlay) stopSelf()
                    }
                }
                ACTION_SHOW_OVERLAY -> {
                    if (Settings.canDrawOverlays(this)) {
                        monitor.setOverlay(true)
                    } else {
                        monitor.setOverlay(false)
                        monitor.reportError("未授予悬浮窗权限，请先在系统设置中允许 Kiyori 显示在其他应用上层")
                        if (!monitor.state.value.recording) stopSelf()
                    }
                }
                ACTION_HIDE_OVERLAY -> {
                    monitor.setOverlay(false)
                    if (!monitor.state.value.recording) stopSelf()
                }
            }
        } catch (error: Exception) {
            KiyoriLogger.e("PerformanceMonitor", "前台服务启动失败", error)
            monitor.reportError("监控服务启动失败：${error.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun ensureObserver() {
        if (observation != null) return
        observation = scope.launch {
            var seenActiveLease = false
            monitor.state.collect { state ->
                val hasLease = state.recording || state.overlay
                if (hasLease) seenActiveLease = true
                if (seenActiveLease && !hasLease) {
                    hideOverlay()
                    stopSelf()
                    return@collect
                }
                if (state.overlay) {
                    if (Settings.canDrawOverlays(this@PerformanceMonitorService)) {
                        showOverlay()
                        applyTouchLock(state.overlayConfig.locked)
                    } else {
                        hideOverlay()
                        monitor.setOverlay(false)
                        monitor.reportError("悬浮窗权限已撤销${if (state.recording) "，后台记录仍在继续" else ""}")
                    }
                } else {
                    hideOverlay()
                }
                updateNotificationIfNeeded(state)
            }
        }
    }

    private fun ensureForeground(state: MonitorState) {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "性能监控与悬浮窗", NotificationManager.IMPORTANCE_LOW),
        )
        val notification = buildNotification(state)
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        lastNotificationSignature = notificationSignature(state)
    }

    private fun updateNotificationIfNeeded(state: MonitorState) {
        val sig = notificationSignature(state)
        if (sig != lastNotificationSignature && (state.recording || state.overlay)) {
            lastNotificationSignature = sig
            runCatching { notifications.notify(NOTIFICATION_ID, buildNotification(state)) }
        }
    }

    private fun notificationSignature(state: MonitorState): String =
        "${state.recording}|${state.overlay}|${state.paused}|${state.overlayConfig.locked}|${state.activePackage ?: state.config.packageName}|${state.recordSamples / 10}"

    private fun buildNotification(state: MonitorState): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            910,
            PerformanceMonitorActivity.intent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopAllIntent = PendingIntent.getService(
            this,
            911,
            Intent(this, javaClass).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggleRecordAction = if (state.recording) ACTION_STOP_RECORDING else ACTION_START_RECORDING
        val toggleRecordIntent = PendingIntent.getService(
            this,
            912,
            Intent(this, javaClass).setAction(toggleRecordAction),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val targetName = state.activePackage ?: state.config.packageName ?: "设备综合概览"
        val title = when {
            state.recording && state.paused -> "Kiyori 性能监控 · 记录已暂停"
            state.recording -> "Kiyori 性能监控 · 记录中（${state.recordSamples} 点）"
            else -> "Kiyori 性能监控 · 悬浮窗运行中"
        }
        val text = buildString {
            append(targetName)
            if (state.overlay && state.overlayConfig.locked) append(" · 悬浮窗已锁定穿透")
            append(" · 点击进入工作台")
        }

        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_kiyori_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, if (state.recording) "停止并保存" else "开始记录", toggleRecordIntent)

        if (state.overlay) {
            val lockIntent = PendingIntent.getService(
                this,
                913,
                Intent(this, javaClass).setAction(ACTION_TOGGLE_LOCK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, if (state.overlayConfig.locked) "解锁悬浮窗" else "锁定穿透", lockIntent)
        }
        builder.addAction(0, "关闭", stopAllIntent)
        return builder.build()
    }

    private fun showOverlay() {
        if (overlayView != null) return
        val lifecycle = MonitorOverlayOwner()
        lifecycle.registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycle.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycle.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        owner = lifecycle

        val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        val locked = monitor.state.value.overlayConfig.locked
        lastLockedFlag = locked
        val position = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            if (locked) baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else baseFlags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (12 * resources.displayMetrics.density).toInt()
            y = (resources.displayMetrics.heightPixels * 0.16f).toInt()
        }
        params = position

        val view = ComposeView(this).apply {
            setViewTreeLifecycleOwner(lifecycle)
            setViewTreeViewModelStoreOwner(lifecycle)
            setViewTreeSavedStateRegistryOwner(lifecycle)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                WebSessionFloatingTheme {
                    val state by monitor.state.collectAsState()
                    Box(
                        modifier = Modifier.pointerInput(state.overlayConfig.snapToEdge) {
                            detectDragGestures(
                                onDragEnd = {
                                    if (monitor.state.value.overlayConfig.snapToEdge) {
                                        snapOverlayToEdge()
                                    }
                                },
                                onDrag = { change, delta ->
                                    change.consume()
                                    position.x += delta.x.toInt()
                                    position.y += delta.y.toInt()
                                    moveOverlay()
                                },
                            )
                        },
                    ) {
                        PerformanceHudOverlayContent(
                            state = state,
                            config = state.overlayConfig,
                            interactive = true,
                            onCycleStyle = {
                                val styles = OverlayStyle.entries
                                val next = styles[(state.overlayConfig.style.ordinal + 1) % styles.size]
                                monitor.updateOverlayConfig(state.overlayConfig.copy(style = next))
                            },
                            onToggleRecord = {
                                if (state.recording) {
                                    stopRecording(this@PerformanceMonitorService)
                                } else {
                                    startRecording(this@PerformanceMonitorService)
                                }
                            },
                            onTogglePause = { monitor.pauseOrResume() },
                            onToggleLock = { monitor.toggleOverlayLock() },
                            onOpenWorkbench = {
                                startActivity(
                                    PerformanceMonitorActivity.intent(this@PerformanceMonitorService)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            },
                            onCloseOverlay = { hideOverlay(this@PerformanceMonitorService) },
                        )
                    }
                }
            }
        }

        try {
            windows.addView(view, position)
            overlayView = view
        } catch (error: Exception) {
            lifecycle.close()
            owner = null
            params = null
            KiyoriLogger.e("PerformanceMonitor", "无法显示悬浮窗", error)
            monitor.setOverlay(false)
            monitor.reportError("悬浮窗无法显示${if (monitor.state.value.recording) "，后台记录仍在继续" else ""}")
        }
    }

    private fun applyTouchLock(locked: Boolean) {
        if (locked == lastLockedFlag) return
        val view = overlayView ?: return
        val position = params ?: return
        lastLockedFlag = locked
        position.flags = if (locked) {
            position.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            position.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        runCatching { windows.updateViewLayout(view, position) }
    }

    private fun snapOverlayToEdge() {
        val view = overlayView ?: return
        val position = params ?: return
        val screenW = resources.displayMetrics.widthPixels
        val margin = (8 * resources.displayMetrics.density).toInt()
        val maxX = (screenW - view.width - margin).coerceAtLeast(margin)
        val center = position.x + view.width / 2
        position.x = if (center < screenW / 2) margin else maxX
        moveOverlay()
    }

    private fun moveOverlay() {
        val view = overlayView ?: return
        val position = params ?: return
        position.x = position.x.coerceIn(0, (resources.displayMetrics.widthPixels - view.width).coerceAtLeast(0))
        position.y = position.y.coerceIn(0, (resources.displayMetrics.heightPixels - view.height).coerceAtLeast(0))
        try {
            windows.updateViewLayout(view, position)
        } catch (error: Exception) {
            KiyoriLogger.e("PerformanceMonitor", "悬浮窗移动失败", error)
            monitor.setOverlay(false)
            monitor.reportError("悬浮窗已失效${if (monitor.state.value.recording) "，后台记录仍在继续" else ""}")
        }
    }

    private fun hideOverlay() {
        overlayView?.let { view ->
            try {
                if (view.isAttachedToWindow) windows.removeView(view)
            } catch (error: Exception) {
                KiyoriLogger.e("PerformanceMonitor", "悬浮窗释放失败", error)
            }
            view.disposeComposition()
        }
        overlayView = null
        params = null
        owner?.close()
        owner = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        moveOverlay()
    }

    override fun onDestroy() {
        scope.cancel()
        hideOverlay()
        // 撤销当前服务代际持有的全部后台记录与悬浮窗租约，避免窗口移除后采样仍在后台空转；
        // 若工作台预览仍在前台，reconcile 会保留预览采样且旧服务销毁不会误伤新服务。
        if (serviceSessionToken != 0L) {
            monitor.releaseServiceSession(serviceSessionToken)
        } else {
            monitor.stopAllServiceLeases()
        }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "kiyori_performance_monitor"
        private const val NOTIFICATION_ID = 7301
        private const val STOP_LEGACY = "com.kiyori.performance.STOP"
        private const val ACTION_START_RECORDING = "com.kiyori.performance.START_RECORDING"
        private const val ACTION_STOP_RECORDING = "com.kiyori.performance.STOP_RECORDING"
        private const val ACTION_SHOW_OVERLAY = "com.kiyori.performance.SHOW_OVERLAY"
        private const val ACTION_HIDE_OVERLAY = "com.kiyori.performance.HIDE_OVERLAY"
        private const val ACTION_TOGGLE_LOCK = "com.kiyori.performance.TOGGLE_LOCK"
        private const val ACTION_STOP_ALL = "com.kiyori.performance.STOP_ALL"

        private fun dispatch(context: Context, action: String) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, PerformanceMonitorService::class.java).setAction(action),
                )
            } catch (error: Exception) {
                KiyoriLogger.e("PerformanceMonitor", "监控服务动作请求失败: $action", error)
                PerformanceMonitor.get(context).reportError("无法执行监控服务操作：${error.message}")
            }
        }

        fun start(context: Context) = startRecording(context)
        fun stop(context: Context) = context.stopService(Intent(context, PerformanceMonitorService::class.java))
        fun startRecording(context: Context) = dispatch(context, ACTION_START_RECORDING)
        fun stopRecording(context: Context) = dispatch(context, ACTION_STOP_RECORDING)
        fun showOverlay(context: Context) = dispatch(context, ACTION_SHOW_OVERLAY)
        fun hideOverlay(context: Context) = dispatch(context, ACTION_HIDE_OVERLAY)
    }
}

/** 工作台内悬浮窗样式实时预览（非交互），与真悬浮窗完全共享同一渲染实现。 */
@Composable
internal fun PerformanceHudCardPreview(
    state: MonitorState,
    config: OverlayConfig,
) {
    PerformanceHudOverlayContent(
        state = state,
        config = config,
        interactive = false,
        onCycleStyle = {},
        onToggleRecord = {},
        onTogglePause = {},
        onToggleLock = {},
        onOpenWorkbench = {},
        onCloseOverlay = {},
    )
}

@Composable
internal fun PerformanceHudOverlayContent(
    state: MonitorState,
    config: OverlayConfig,
    interactive: Boolean,
    onCycleStyle: () -> Unit,
    onToggleRecord: () -> Unit,
    onTogglePause: () -> Unit,
    onToggleLock: () -> Unit,
    onOpenWorkbench: () -> Unit,
    onCloseOverlay: () -> Unit,
) {
    val sample = state.sample
    val fpsVal = sample?.readings?.get("fps")?.value
    val lowVal = sample?.readings?.get("frame_low")?.value
    val cpuVal = sample?.readings?.get("cpu")?.value
    val gpuVal = sample?.readings?.get("gpu")?.value
    val gpuMhz = sample?.readings?.get("gpu_mhz")?.value
    val tempVal = sample?.readings?.get("temperature")?.value
    val powerVal = sample?.readings?.get("power")?.value
    val memPct = sample?.memory?.usedPercent

    val fpsColor = fpsToneForValue(fpsVal).icon
    val cpuColor = performanceToneColors(KiyoriSemanticTone.BLUE).icon
    val gpuColor = performanceToneColors(KiyoriSemanticTone.PURPLE).icon
    val tempColor = thermalToneForCelsius(tempVal).icon
    val recColor = performanceToneColors(KiyoriSemanticTone.RED).icon

    val bgColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = config.opacity)
    val borderColor = if (state.recording) recColor.copy(alpha = 0.55f)
    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)

    when (config.style) {
        OverlayStyle.MINI_BAR -> {
            Surface(
                shape = KiyoriUiShapes.pill,
                color = bgColor,
                border = BorderStroke(1.dp, borderColor),
                shadowElevation = 4.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.recording) {
                        Box(Modifier.size(7.dp).clip(KiyoriUiShapes.pill).background(recColor))
                    }
                    if (config.showFps && fpsVal != null) {
                        HudInlineDatum("${monitorNumber(fpsVal, 0)}", "FPS", fpsColor)
                    }
                    if (config.showCpu) {
                        HudInlineDatum("C ${monitorNumber(cpuVal, 0)}%", "", cpuColor)
                    }
                    if (config.showGpu && gpuVal != null) {
                        HudInlineDatum("G ${monitorNumber(gpuVal, 0)}%", "", gpuColor)
                    }
                    if (config.showTempPower) {
                        HudInlineDatum("${monitorNumber(tempVal, 1)}°", "", tempColor)
                    }
                    if (interactive) {
                        Icon(
                            Icons.Outlined.ViewAgenda,
                            contentDescription = "切换悬浮窗样式",
                            modifier = Modifier
                                .size(15.dp)
                                .clip(KiyoriUiShapes.small)
                                .clickable(onClick = onCycleStyle),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        OverlayStyle.COMPACT_CARD -> {
            Surface(
                shape = KiyoriUiShapes.card,
                color = bgColor,
                border = BorderStroke(1.dp, borderColor),
                shadowElevation = 6.dp,
            ) {
                Column(
                    modifier = Modifier.widthIn(min = 196.dp, max = 236.dp).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 标题行 + 微曲线
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(KiyoriUiShapes.pill)
                                    .background(if (state.recording) recColor else if (state.paused) MaterialTheme.colorScheme.outline else fpsColor),
                            )
                            Text(
                                text = when {
                                    state.recording && state.paused -> "已暂停 · ${state.recordSamples}"
                                    state.recording -> "REC · ${state.recordSamples}"
                                    state.paused -> "已暂停"
                                    else -> "Kiyori HUD"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        val sparkData = if (fpsVal != null) {
                            state.history.takeLast(20).map { it.readings["fps"]?.value }
                        } else {
                            state.history.takeLast(20).map { it.readings["cpu"]?.value }
                        }
                        MiniSparkline(
                            values = sparkData,
                            accentColor = if (fpsVal != null) fpsColor else cpuColor,
                            modifier = Modifier.size(width = 48.dp, height = 16.dp),
                        )
                    }

                    // 指标双栏
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (config.showFps) {
                            HudMetricCell("FPS", monitorNumber(fpsVal, 1), fpsColor, Modifier.weight(1f))
                        }
                        if (config.showCpu) {
                            HudMetricCell("CPU", "${monitorNumber(cpuVal, 0)}%", cpuColor, Modifier.weight(1f))
                        }
                        if (config.showGpu) {
                            HudMetricCell("GPU", "${monitorNumber(gpuVal, 0)}%", gpuColor, Modifier.weight(1f))
                        }
                    }

                    if (config.showTempPower || config.showMemory) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (config.showTempPower) {
                                HudMetricCell("温度", "${monitorNumber(tempVal, 1)}°C", tempColor, Modifier.weight(1f))
                                HudMetricCell("功率", formatPowerWatts(powerVal), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                            }
                            if (config.showMemory) {
                                HudMetricCell("内存", "${monitorNumber(memPct, 0)}%", performanceToneColors(KiyoriSemanticTone.CYAN).icon, Modifier.weight(1f))
                            }
                        }
                    }

                    if (interactive) {
                        HorizontalDivider(
                            thickness = KiyoriSurfaceTokens.outlineWidth,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HudIconAction(
                                icon = if (state.recording) Icons.Outlined.Stop else Icons.Outlined.FiberManualRecord,
                                tint = if (state.recording) recColor else MaterialTheme.colorScheme.primary,
                                contentDescription = if (state.recording) "结束记录" else "开始记录",
                                onClick = onToggleRecord,
                            )
                            HudIconAction(
                                icon = if (state.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                tint = MaterialTheme.colorScheme.onSurface,
                                contentDescription = if (state.paused) "继续" else "暂停",
                                onClick = onTogglePause,
                            )
                            HudIconAction(
                                icon = Icons.Outlined.ViewAgenda,
                                tint = MaterialTheme.colorScheme.onSurface,
                                contentDescription = "切换样式",
                                onClick = onCycleStyle,
                            )
                            HudIconAction(
                                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                                tint = MaterialTheme.colorScheme.onSurface,
                                contentDescription = "打开工作台",
                                onClick = onOpenWorkbench,
                            )
                            HudIconAction(
                                icon = Icons.Outlined.Close,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                contentDescription = "关闭悬浮窗",
                                onClick = onCloseOverlay,
                            )
                        }
                    }
                }
            }
        }

        OverlayStyle.FULL_HUD -> {
            Surface(
                shape = KiyoriUiShapes.card,
                color = bgColor,
                border = BorderStroke(1.dp, borderColor),
                shadowElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier.widthIn(min = 236.dp, max = 272.dp).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = state.activePackage?.substringAfterLast('.') ?: "设备专业遥测",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (state.recording) "记录中 · ${state.recordSamples} 点" else "实时悬浮预览",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.recording) recColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (config.showFps) {
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${monitorNumber(fpsVal, 1)} FPS",
                                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                                    fontWeight = FontWeight.Bold,
                                    color = fpsColor,
                                )
                                Text(
                                    text = "1%L ${monitorNumber(lowVal, 0)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    // 实时微折线
                    val spark = if (fpsVal != null) {
                        state.history.takeLast(32).map { it.readings["fps"]?.value }
                    } else {
                        state.history.takeLast(32).map { it.readings["cpu"]?.value }
                    }
                    MiniSparkline(
                        values = spark,
                        accentColor = if (fpsVal != null) fpsColor else cpuColor,
                        modifier = Modifier.fillMaxWidth().size(height = 24.dp, width = 220.dp),
                    )

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (config.showCpu) {
                            val peakFreq = sample?.cores?.mapNotNull { it.mhz.value }?.maxOrNull()
                            HudMetricCell(
                                "CPU ${formatFrequency(peakFreq)}",
                                "${monitorNumber(cpuVal, 0)}%",
                                cpuColor,
                                Modifier.weight(1f),
                            )
                        }
                        if (config.showGpu) {
                            HudMetricCell(
                                "GPU ${formatFrequency(gpuMhz)}",
                                "${monitorNumber(gpuVal, 0)}%",
                                gpuColor,
                                Modifier.weight(1f),
                            )
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (config.showMemory) {
                            HudMetricCell(
                                "RAM",
                                formatMemorySize(sample?.memory?.usedMiB),
                                performanceToneColors(KiyoriSemanticTone.CYAN).icon,
                                Modifier.weight(1f),
                            )
                        }
                        if (config.showTempPower) {
                            HudMetricCell("温度", "${monitorNumber(tempVal, 1)}°C", tempColor, Modifier.weight(1f))
                            HudMetricCell("功率", formatPowerWatts(powerVal), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        }
                    }

                    if (interactive) {
                        HorizontalDivider(
                            thickness = KiyoriSurfaceTokens.outlineWidth,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            HudIconAction(
                                icon = if (state.recording) Icons.Outlined.Stop else Icons.Outlined.FiberManualRecord,
                                tint = if (state.recording) recColor else MaterialTheme.colorScheme.primary,
                                contentDescription = if (state.recording) "结束记录" else "开始记录",
                                onClick = onToggleRecord,
                            )
                            HudIconAction(
                                icon = if (state.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                tint = MaterialTheme.colorScheme.onSurface,
                                contentDescription = if (state.paused) "继续" else "暂停",
                                onClick = onTogglePause,
                            )
                            HudIconAction(
                                icon = Icons.Outlined.Lock,
                                tint = MaterialTheme.colorScheme.onSurface,
                                contentDescription = "锁定触摸穿透",
                                onClick = onToggleLock,
                            )
                            HudIconAction(
                                icon = Icons.Outlined.ViewAgenda,
                                tint = MaterialTheme.colorScheme.onSurface,
                                contentDescription = "切换样式",
                                onClick = onCycleStyle,
                            )
                            HudIconAction(
                                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                                tint = MaterialTheme.colorScheme.onSurface,
                                contentDescription = "打开工作台",
                                onClick = onOpenWorkbench,
                            )
                            HudIconAction(
                                icon = Icons.Outlined.Close,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                contentDescription = "关闭悬浮窗",
                                onClick = onCloseOverlay,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudInlineDatum(value: String, unit: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
            fontWeight = FontWeight.Bold,
            color = color,
        )
        if (unit.isNotEmpty()) {
            Text(
                text = unit,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HudMetricCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HudIconAction(
    icon: ImageVector,
    tint: Color,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(KiyoriUiShapes.small)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(16.dp), tint = tint)
    }
}

private class MonitorOverlayOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this).also { it.performRestore(null) }
    override val lifecycle: Lifecycle get() = registry
    override val viewModelStore = ViewModelStore()
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    fun close() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}
