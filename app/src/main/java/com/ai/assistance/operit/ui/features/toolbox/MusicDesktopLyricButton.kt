package com.ai.assistance.operit.ui.features.toolbox

import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kiyori.integration.operit.onboarding.KiyoriPermissionId
import com.kiyori.integration.operit.onboarding.launchKiyoriPermissionSettings
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.player.MusicWorkspace

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MusicDesktopLyricButton(workspace: MusicWorkspace) {
    val context = LocalContext.current
    var awaitingPermission by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingPermission) {
                awaitingPermission = false
                if (Settings.canDrawOverlays(context)) workspace.setting("desktopLyric.enabled", true)
                else android.widget.Toast.makeText(context, "未授予悬浮窗权限，桌面歌词保持关闭", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val enabled = workspace.flag("desktopLyric.enabled", false)
    Box(Modifier.size(48.dp).combinedClickable(enabled = workspace.canEdit, role = Role.Button,
        onClickLabel = if (enabled) "关闭桌面歌词" else "开启桌面歌词", onLongClickLabel = "锁定或解锁桌面歌词位置",
        onClick = {
            if (enabled) workspace.setting("desktopLyric.enabled", false)
            else if (Settings.canDrawOverlays(context)) workspace.setting("desktopLyric.enabled", true)
            else try {
                launchKiyoriPermissionSettings(context, KiyoriPermissionId.OVERLAY)
                awaitingPermission = true
            } catch (_: RuntimeException) {
                awaitingPermission = false
                android.widget.Toast.makeText(context, "无法打开悬浮窗授权，请到系统应用设置中授权", android.widget.Toast.LENGTH_LONG).show()
            }
        }, onLongClick = { workspace.setting("desktopLyric.locked", !workspace.flag("desktopLyric.locked", false)) }), contentAlignment = Alignment.Center) {
        Text("LRC", fontSize = 11.sp, color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
