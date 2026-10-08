package com.ai.assistance.operit.ui.features.player

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.ai.assistance.operit.core.player.PlayerFloatingService
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.feature.player.PlayerScreen
import com.kiyori.feature.player.resolvePlayerGravityOrientationRequest
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.browser.browser.BrowserDownloadDestination
import com.kiyori.runtime.player.PlayerDebugLogBuffer
import com.kiyori.runtime.player.PlayerDebugLogLevel
import com.kiyori.runtime.player.PlayerMediaRequest
import com.kiyori.runtime.player.PlayerMediaSource
import com.kiyori.runtime.player.PlayerPresentation
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSettingsStore
import com.kiyori.runtime.player.PlayerSurfaceTransferPhase
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlayerActivity : ComponentActivity() {
    private lateinit var playerSession: PlayerSession
    private lateinit var settingsStore: PlayerSettingsStore
    private var appliedGravityRotation: Boolean? = null
    private var hostsFullscreen = false
    private var showFloatingPermission by mutableStateOf(false)
    private var permissionRequestId: String? = null
    private val overlayPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val requested = permissionRequestId
        permissionRequestId = null
        // 设置页停留期间可能已换片或关闭，旧授权结果不能改变新播放会话。
        if (requested != null && playerSession.state.value.request?.requestId == requested &&
            playerSession.state.value.presentation == PlayerPresentation.FULLSCREEN_PLAYER) {
            if (Settings.canDrawOverlays(this)) PlayerFloatingService.start(this, enterFromFullscreen = true)
            else Toast.makeText(this, "未开启悬浮窗权限，继续使用完整播放器", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        playerSession = PlayerSession.getInstance(this)
        settingsStore = PlayerSettingsStore.getInstance(this)
        permissionRequestId = savedInstanceState?.getString("floatingPermissionRequest")
        showFloatingPermission = savedInstanceState?.getBoolean("showFloatingPermission") == true
        lifecycleScope.launch {
            settingsStore.state
                .map { settings -> settings.followGravityRotation }
                .distinctUntilChanged()
                .collect(::applyGravityRotationPolicy)
        }
        if (!handlePlayerIntent(intent)) {
            finish()
            return
        }
        setContent {
            KiyoriBrowserTheme {
                PlayerScreen(
                    session = playerSession,
                    onBack = ::exitPlayer,
                    onFinishRequested = ::finishPlayerActivity,
                    onRotate = ::rotatePlayer,
                    onScreenshot = ::captureScreenshot,
                    onDownload = ::downloadCurrentMedia,
                    onFloating = ::requestFloating,
                )
                if (showFloatingPermission) AlertDialog(
                    onDismissRequest = { showFloatingPermission = false },
                    title = { Text("开启小窗播放") },
                    text = { Text("允许 Kiyori 显示在其他应用上层后，视频可在桌面继续播放。你可以自由拖动、调整大小，点击关闭即可停止播放。") },
                    confirmButton = { TextButton(onClick = {
                        showFloatingPermission = false
                        if (permissionRequestId != playerSession.state.value.request?.requestId) return@TextButton
                        try { overlayPermission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
                        catch (error: Exception) {
                            permissionRequestId = null
                            AppLogger.e("PlayerActivity", "Cannot open overlay settings: ${error.javaClass.simpleName}")
                            Toast.makeText(this@PlayerActivity, "无法打开悬浮窗设置，请在系统应用权限中开启", Toast.LENGTH_LONG).show()
                        }
                    }) { Text("前往设置") } },
                    dismissButton = { TextButton(onClick = { showFloatingPermission = false }) { Text("暂不开启") } },
                )
            }
        }
        consumeFloatingIntent()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!handlePlayerIntent(intent)) finish() else consumeFloatingIntent()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("floatingPermissionRequest", permissionRequestId)
        outState.putBoolean("showFloatingPermission", showFloatingPermission)
        super.onSaveInstanceState(outState)
    }

    private fun consumeFloatingIntent() {
        if (intent.getBooleanExtra(EXTRA_REQUEST_FLOATING, false)) {
            intent.removeExtra(EXTRA_REQUEST_FLOATING)
            requestFloating()
        }
    }

    private fun requestFloating() {
        if (!playerSession.state.value.hasMedia) return
        if (Settings.canDrawOverlays(this)) PlayerFloatingService.start(this, enterFromFullscreen = true)
        else {
            permissionRequestId = playerSession.state.value.request?.requestId
            showFloatingPermission = true
        }
    }

    override fun onStop() {
        super.onStop()
        if (
            hostsFullscreen && !isChangingConfigurations &&
                playerSession.state.value.surfaceLease.phase ==
                    PlayerSurfaceTransferPhase.FULLSCREEN_ACTIVE
        ) {
            playerSession.onHostBackgrounded()
        }
    }

    override fun onDestroy() {
        if (hostsFullscreen) {
        playerSession.endLongPressSpeedBoost()
        playerSession.onFullscreenActivityDestroyed(
            changingConfigurations = isChangingConfigurations,
            finishing = isFinishing,
        )
        }
        super.onDestroy()
    }

    private fun handlePlayerIntent(intent: Intent): Boolean {
        if (intent.getBooleanExtra(EXTRA_REUSE_ACTIVE_SESSION, false)) {
            val state = playerSession.state.value
            hostsFullscreen = state.hasMedia && state.presentation == PlayerPresentation.FULLSCREEN_PLAYER
            return hostsFullscreen
        }
        if (intent.action != Intent.ACTION_VIEW) return false
        if (intent.data == null) return false
        // 旧系统默认组件或第三方显式调用仍可到达此处，统一交给文件路由识别音频/视频。
        startActivity(Intent(intent).setClass(this, com.ai.assistance.operit.ui.main.MainActivity::class.java)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return false
    }


    private fun exitPlayer() {
        if (!playerSession.requestExitFullscreen()) {
            finish()
        }
    }

    private fun finishPlayerActivity(requestId: Long) {
        playerSession.acknowledgeFullscreenFinishRequest(requestId)
        finish()
    }

    private fun rotatePlayer() {
        if (settingsStore.current.followGravityRotation) {
            return
        }
        requestedOrientation =
            if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
    }

    private fun applyGravityRotationPolicy(enabled: Boolean) {
        val previous = appliedGravityRotation
        if (previous == enabled) {
            return
        }
        appliedGravityRotation = enabled
        resolvePlayerGravityOrientationRequest(previous, enabled)?.let { orientation ->
            requestedOrientation = orientation
        }
    }

    private fun captureScreenshot() {
        playerSession.captureScreenshot { result ->
            Toast.makeText(
                    this,
                    result.fold(
                        onSuccess = { name -> "截图已保存：$name" },
                        onFailure = { error -> "截图失败：${error.message ?: error.javaClass.simpleName}" },
                    ),
                    Toast.LENGTH_SHORT,
                )
                .show()
        }
    }

    private fun downloadCurrentMedia() {
        val request = playerSession.state.value.request ?: return
        com.kiyori.runtime.player.playerDownloadUnavailableReason(request)?.let {
            Toast.makeText(this, it, Toast.LENGTH_SHORT).show()
            return
        }
        com.kiyori.runtime.player.downloadPlayerMedia(this, request, settingsStore.current)
    }

    companion object {
        private const val EXTRA_REQUEST_FLOATING = "com.kiyori.player.extra.REQUEST_FLOATING"
        private const val EXTRA_REUSE_ACTIVE_SESSION =
            "com.ai.assistance.operit.player.extra.REUSE_ACTIVE_SESSION"

        internal fun createReuseSessionIntent(context: Context, requestFloating: Boolean = false): Intent =
            Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_REUSE_ACTIVE_SESSION, true)
                putExtra(EXTRA_REQUEST_FLOATING, requestFloating)
            }
    }
}
