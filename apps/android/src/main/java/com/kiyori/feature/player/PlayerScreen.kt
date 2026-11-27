package com.kiyori.feature.player

import android.content.Context
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSettingsStore
import com.kiyori.runtime.player.PlayerSurfaceRole
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
internal fun PlayerScreen(
    session: PlayerSession,
    onBack: () -> Unit,
    onFinishRequested: (Long) -> Unit,
    onRotate: () -> Unit,
    onScreenshot: () -> Unit,
    onDownload: () -> Unit,
    onFloating: () -> Unit,
) {
    val state by session.state.collectAsState()
    val context = LocalContext.current
    val settingsStore = remember(context) { PlayerSettingsStore.getInstance(context) }
    val settings by settingsStore.state.collectAsState()
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsLocked by remember { mutableStateOf(false) }
    var unlockButtonsVisible by remember { mutableStateOf(false) }
    var seekInteractionActive by remember { mutableStateOf(false) }
    var gestureInteractionActive by remember { mutableStateOf(false) }
    var controlsInteractionRevision by remember { mutableLongStateOf(0L) }
    var showPlaybackLog by remember { mutableStateOf(false) }
    var activePanel by remember { mutableStateOf<PlayerPanel?>(null) }
    var gestureSeekPreview by remember(state.loadGeneration) { mutableStateOf<Double?>(null) }
    var hideAllChromeAfterSeek by remember(state.request?.requestId) { mutableStateOf(false) }
    val companions by session.companions.state.collectAsState()
    LaunchedEffect(state.companionError) {
        state.companionError?.takeIf { activePanel == null }?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    var preparationVisible by remember(state.request?.requestId) { mutableStateOf(false) }
    var batteryAndTime by remember { mutableStateOf(readBatteryAndTime(context)) }
    var networkSpeedBytesPerSecond by remember { mutableLongStateOf(0L) }

    fun registerControlsInteraction() {
        controlsInteractionRevision += 1L
    }

    BackHandler(onBack = onBack)
    LaunchedEffect(state.hasMedia) {
        if (!state.hasMedia) onBack()
    }
    val fullscreenFinishRequestId = state.surfaceLease.fullscreenFinishRequestId
    LaunchedEffect(fullscreenFinishRequestId) {
        fullscreenFinishRequestId?.let(onFinishRequested)
    }
    LaunchedEffect(state.request?.requestId, state.loading) {
        if (state.loading) {
            delay(PLAYER_PREPARATION_INDICATOR_DELAY_MILLIS)
            preparationVisible = true
        } else {
            preparationVisible = false
        }
    }
    LaunchedEffect(
        controlsVisible,
        controlsLocked,
        state.paused,
        state.loading,
        activePanel,
        showPlaybackLog,
        seekInteractionActive,
        gestureInteractionActive,
        controlsInteractionRevision,
        settings.controls.autoHideSeconds,
    ) {
        val inputs =
            PlayerControlsAutoHideInputs(
                controlsVisible = controlsVisible,
                controlsLocked = controlsLocked,
                paused = state.paused,
                loading = state.loading,
                popupVisible = activePanel != null,
                logVisible = showPlaybackLog,
                seekActive = seekInteractionActive,
                gestureActive = gestureInteractionActive,
            )
        if (shouldAutoHidePlayerControls(inputs)) {
            delay(settings.controls.autoHideSeconds * 1000L)
            controlsVisible = false
        }
    }
    LaunchedEffect(
        controlsLocked,
        unlockButtonsVisible,
        controlsInteractionRevision,
    ) {
        if (controlsLocked && unlockButtonsVisible) {
            delay(PLAYER_UNLOCK_BUTTONS_AUTO_HIDE_MILLIS)
            unlockButtonsVisible = false
        }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    // 仅在控制栏可见且页面处于 STARTED 生命周期时轮询网速与电量，且将 Binder IPC 移至 IO 线程，
    // 消除全屏静默播放或退到后台时的每秒主线程采样与整页重组。
    LaunchedEffect(context, lifecycleOwner, controlsVisible) {
        if (!controlsVisible) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            var previousBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { readTotalTrafficBytes() }
            var previousTimestamp = SystemClock.elapsedRealtime()
            batteryAndTime = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { readBatteryAndTime(context) }
            while (true) {
                delay(1_000)
                val (currentBytes, nextBattery) =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        readTotalTrafficBytes() to readBatteryAndTime(context)
                    }
                val currentTimestamp = SystemClock.elapsedRealtime()
                val elapsedMillis = (currentTimestamp - previousTimestamp).coerceAtLeast(1L)
                networkSpeedBytesPerSecond =
                    ((currentBytes - previousBytes).coerceAtLeast(0L) * 1_000L) / elapsedMillis
                batteryAndTime = nextBattery
                previousBytes = currentBytes
                previousTimestamp = currentTimestamp
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { viewContext ->
                createPlayerSurfaceView(
                    context = viewContext,
                    session = session,
                    role = PlayerSurfaceRole.FULLSCREEN,
                )
            },
            update = { view ->
                // 播放进行中保持屏幕常亮，暂停或报错后交还系统息屏策略。
                val shouldKeepScreenOn = !state.paused && state.hasMedia && state.error == null
                if (view.keepScreenOn != shouldKeepScreenOn) {
                    view.keepScreenOn = shouldKeepScreenOn
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        PlayerGestureLayer(
            session = session,
            state = state,
            doubleTapAction = settings.doubleTapAction,
            doubleTapSeekSeconds = settings.doubleTapSeekSeconds,
            longPressSpeedBoostEnabled = settings.longPressSpeedBoostEnabled,
            gesturesEnabled = !controlsLocked && activePanel == null,
            onSingleTap = {
                when (
                    resolvePlayerControlsTapAction(
                        controlsVisible = controlsVisible,
                        controlsLocked = controlsLocked,
                    )
                ) {
                    PlayerControlsTapAction.SHOW_CONTROLS -> {
                        hideAllChromeAfterSeek = false
                        controlsVisible = true
                        registerControlsInteraction()
                    }
                    PlayerControlsTapAction.HIDE_CONTROLS -> controlsVisible = false
                    PlayerControlsTapAction.SHOW_UNLOCK_BUTTONS -> {
                        unlockButtonsVisible = true
                        registerControlsInteraction()
                    }
                }
            },
            onInteraction = ::registerControlsInteraction,
            onGestureActiveChanged = { active ->
                gestureInteractionActive = active
                if (!active) registerControlsInteraction()
            },
            onSeekPreviewChanged = { gestureSeekPreview = it },
            onSeekCommitted = {
                hideAllChromeAfterSeek = true
                showPlaybackLog = false
                controlsVisible = false
                unlockButtonsVisible = false
                activePanel = null
            },
            modifier = Modifier.fillMaxSize(),
        )
        PlayerDanmakuLayer(state, companions, settings.danmaku)
        if (!state.loading && state.frameInterpolation.enabled && state.frameInterpolation.showFpsHud) {
            val isPortraitScreen =
                androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
                    android.content.res.Configuration.ORIENTATION_PORTRAIT
            PlayerInterpolationFpsHud(
                state = state,
                modifier =
                    Modifier
                        .align(Alignment.TopStart)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                            ),
                        )
                        .padding(
                            start = 12.dp,
                            // 竖屏顶部控制栏占两行（标题行 + 操作行），避让 104dp 防止浮标遮挡顶部按钮。
                            top = when {
                                !controlsVisible || controlsLocked -> 10.dp
                                isPortraitScreen -> 104.dp
                                else -> 56.dp
                            },
                        ),
            )
        }
        if (settings.controls.persistentProgress && !hideAllChromeAfterSeek && !controlsVisible && state.durationSeconds > 0) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { (state.positionSeconds / state.durationSeconds).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp),
            )
        }
        if (preparationVisible) {
            Column(
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xD91A1D25))
                        .border(
                            1.dp,
                            Color.White.copy(alpha = 0.14f),
                            RoundedCornerShape(22.dp),
                        )
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(34.dp),
                    color = Color(0xFF7792FF),
                    strokeWidth = 3.dp,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "正在准备视频",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (state.buffering && !state.loading && !preparationVisible && state.error == null) {
            Row(
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xCC141720))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = Color(0xFF7792FF),
                    strokeWidth = 2.dp,
                )
                val speedPair = formatPlayerNetworkSpeed(state.networkSpeedBytesPerSecond)
                val speedText =
                    if (state.networkSpeedBytesPerSecond > 0L) {
                        "缓冲中 · ${speedPair.first} ${speedPair.second}"
                    } else {
                        "正在缓冲"
                    }
                Text(
                    text = speedText,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        val abLoopA = state.abLoopA
        val abLoopB = state.abLoopB
        if (abLoopA != null && controlsVisible && !controlsLocked && activePanel == null) {
            val abLabel =
                if (abLoopB != null) {
                    "A-B ${formatPlayerTime(abLoopA)} → ${formatPlayerTime(abLoopB)} · 点击清除"
                } else {
                    "A 点 ${formatPlayerTime(abLoopA)} · 点击清除"
                }
            Row(
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(
                                WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                            ),
                        )
                        .padding(top = 56.dp, end = 12.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xC02A2213))
                        .border(1.dp, Color(0xFFFFD166).copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                        .clickable { session.clearAbLoop() }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = abLabel,
                    color = Color(0xFFFFE3A3),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        state.error?.let { message ->
            Column(
                modifier =
                    Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 360.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xEB1A1D25))
                        .border(
                            1.dp,
                            Color(0xFFFF8A8A).copy(alpha = 0.30f),
                            RoundedCornerShape(22.dp),
                        )
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "播放失败",
                    color = Color(0xFFFFB4B4),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    message,
                    color = Color.White.copy(alpha = 0.76f),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(14.dp))
                androidx.compose.foundation.layout.Row(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.request?.let { currentRequest ->
                        androidx.compose.material3.FilledTonalButton(
                            onClick = { session.open(currentRequest, state.presentation) },
                        ) {
                            Text("重试")
                        }
                    }
                    androidx.compose.material3.OutlinedButton(
                        onClick = { showPlaybackLog = true },
                    ) {
                        Text("诊断日志", color = Color.White)
                    }
                    androidx.compose.material3.TextButton(
                        onClick = onBack,
                    ) {
                        Text("返回", color = Color.White.copy(alpha = 0.85f))
                    }
                }
            }
        }
        AnimatedVisibility(
            visible =
                if (controlsLocked) {
                    unlockButtonsVisible
                } else {
                    controlsVisible
                },
            enter = fadeIn(),
            exit = if (hideAllChromeAfterSeek) androidx.compose.animation.ExitTransition.None else fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            PlayerControls(
                gestureSeekPreview = gestureSeekPreview,
                state = state,
                settings = settings,
                session = session,
                controlsLocked = controlsLocked,
                networkSpeedBytesPerSecond = networkSpeedBytesPerSecond,
                batteryText = batteryAndTime.first,
                clockText = batteryAndTime.second,
                onBack = onBack,
                onPanel = { activePanel = it; registerControlsInteraction() },
                onRotate = onRotate,
                onScreenshot = onScreenshot,
                onFloating = onFloating,
                onDownload = { activePanel = PlayerPanel.DOWNLOAD; registerControlsInteraction() },
                onLockChanged = { locked ->
                    controlsLocked = locked
                    controlsVisible = !locked
                    unlockButtonsVisible = locked
                    seekInteractionActive = false
                    gestureInteractionActive = false
                    registerControlsInteraction()
                },
                onInteraction = ::registerControlsInteraction,
                onSeekInteractionChanged = { active ->
                    seekInteractionActive = active
                    if (!active) registerControlsInteraction()
                },
            )
        }
        if (showPlaybackLog) {
            PlayerLogDialog(
                state = state,
                onBack = { showPlaybackLog = false; activePanel = PlayerPanel.MORE; registerControlsInteraction() },
                onDismiss = {
                    showPlaybackLog = false
                    registerControlsInteraction()
                },
            )
        }
        activePanel?.let { panel ->
            PlayerPanelHost(panel, session, state, settings, settingsStore,
                onDismiss = { activePanel = null; registerControlsInteraction() },
                onLog = { showPlaybackLog = true }, onDownload = onDownload)
        }
    }
}

private fun readBatteryAndTime(context: Context): Pair<String, String> {
    val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    val battery = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    return "$battery%" to time
}

private fun readTotalTrafficBytes(): Long =
    (TrafficStats.getTotalRxBytes() + TrafficStats.getTotalTxBytes()).coerceAtLeast(0L)

private const val PLAYER_PREPARATION_INDICATOR_DELAY_MILLIS = 160L
