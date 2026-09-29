package com.ai.assistance.operit.ui.features.toolbox

import android.provider.Settings
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.MusicWorkspace
import com.ai.assistance.operit.ui.features.websession.browser.chrome.WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP
import com.ai.assistance.operit.ui.features.websession.browser.chrome.WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP
import com.ai.assistance.operit.ui.common.icons.KiyoriActionIcons

@Composable
internal fun rememberMusicDesktopLyricToggle(workspace: MusicWorkspace): (Boolean) -> Unit {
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
    return { enabled ->
        if (workspace.canEdit) {
            if (!enabled) { awaitingPermission = false; workspace.setting("desktopLyric.enabled", false) }
            else if (Settings.canDrawOverlays(context)) workspace.setting("desktopLyric.enabled", true)
            else try {
                // 只打开 Android 系统授权入口，授权事实仍由 Settings 在恢复时读取；UI 不依赖首启实现层。
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                awaitingPermission = true
            } catch (_: RuntimeException) {
                awaitingPermission = false
                android.widget.Toast.makeText(context, "无法打开悬浮窗授权，请到系统应用设置中授权", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MusicDesktopLyricButton(workspace: MusicWorkspace) {
    val toggle = rememberMusicDesktopLyricToggle(workspace)
    val context = LocalContext.current
    val enabled = workspace.flag("desktopLyric.enabled", false)
    val locked = workspace.flag("desktopLyric.locked", false)
    Box(Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ACTION_SIZE_DP.dp).clip(CircleShape)
        .semantics { stateDescription = "${if (enabled) "已开启" else "已关闭"}，${if (locked) "位置已锁定" else "位置可拖动"}" }
        .combinedClickable(enabled = workspace.canEdit, role = Role.Button,
            onClickLabel = if (enabled) "关闭桌面歌词" else "开启桌面歌词", onLongClickLabel = "锁定或解锁桌面歌词位置",
            onClick = { toggle(!enabled) }, onLongClick = {
                workspace.setting("desktopLyric.locked", !locked)
                android.widget.Toast.makeText(context, if (locked) "桌面歌词已解锁，可拖动位置" else "桌面歌词位置已锁定", android.widget.Toast.LENGTH_SHORT).show()
            }), contentAlignment = Alignment.Center) {
        Icon(if (enabled) KiyoriActionIcons.desktopLyricOn else KiyoriActionIcons.desktopLyricOff,
            if (enabled) "关闭桌面歌词" else "开启桌面歌词", Modifier.size(WEB_SESSION_BROWSER_BOTTOM_ICON_SIZE_DP.dp),
            tint = (if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                .copy(alpha = if (workspace.canEdit) 1f else 0.38f))
    }
}
