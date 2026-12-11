package com.kiyori.app.startup

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.feature.widgets.ToolPkgDesktopWidgetHost
import com.kiyori.platform.network.KiyoriMihomoRuntimePhase
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriSystemVpnPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class KiyoriSystemVpnTile : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val manager by lazy { KiyoriNetworkProxyManager.getInstance(this) }
    private var listening: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listening?.cancel()
        listening = scope.launch {
            combine(manager.systemVpnPhase, manager.runtimeState, manager.configState) { phase, runtime, _ ->
                when {
                    phase == KiyoriSystemVpnPhase.STARTING || phase == KiyoriSystemVpnPhase.STOPPING -> Tile.STATE_UNAVAILABLE
                    phase == KiyoriSystemVpnPhase.CONNECTED && runtime.phase == KiyoriMihomoRuntimePhase.RUNNING -> Tile.STATE_ACTIVE
                    else -> Tile.STATE_INACTIVE
                }
            }.collect { state ->
                qsTile?.apply {
                    this.state = state
                    updateTile()
                }
            }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated") // Intent 重载仅用于下方 API 26–33 分支。
    override fun onClick() {
        if (qsTile?.state == Tile.STATE_ACTIVE) {
            scope.launch { manager.stopSystemVpn() }
            return
        }
        if (qsTile?.state != Tile.STATE_INACTIVE) return
        // Only the foreground settings page can show disclosure and request Android VPN permission.
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(ToolPkgDesktopWidgetHost.EXTRA_OPEN_ROUTE_ID, ScreenRouteRegistry.routeIdOf(Screen.NetworkProxy))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            // Android 26–33 只有 Intent 重载；官方 API 文档明确仅在 34+ 禁止调用它。
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
