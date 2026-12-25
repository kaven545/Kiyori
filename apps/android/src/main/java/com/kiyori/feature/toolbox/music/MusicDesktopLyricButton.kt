package com.kiyori.feature.toolbox.music

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kiyori.design.theme.KiyoriBottomBarGeometry
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.ui.common.icons.KiyoriActionIcons

@Composable
internal fun rememberMusicDesktopLyricToggle(
    workspace: MusicWorkspace,
    onFeedback: ((String) -> Unit)? = null,
): (Boolean) -> Unit {
    val context = LocalContext.current
    var awaitingPermission by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, onFeedback) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingPermission) {
                awaitingPermission = false
                if (Settings.canDrawOverlays(context)) workspace.setting("desktopLyric.enabled", true)
                else onFeedback?.invoke("未授予悬浮窗权限，桌面歌词保持关闭")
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
                onFeedback?.invoke("无法打开悬浮窗授权，请到系统应用设置中授权")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun RowScope.MusicDesktopLyricButton(
    workspace: MusicWorkspace,
    onFeedback: ((String) -> Unit)? = null,
) {
    val toggle = rememberMusicDesktopLyricToggle(workspace, onFeedback)
    val enabled = workspace.flag("desktopLyric.enabled", false)
    val locked = workspace.flag("desktopLyric.locked", false)
    val pillBg = if (enabled) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    } else {
        androidx.compose.ui.graphics.Color.Transparent
    }
    val tint = (if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        .copy(alpha = if (workspace.canEdit) 1f else 0.38f)
    Box(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(pillBg)
            .semantics { stateDescription = "${if (enabled) "已开启" else "已关闭"}，${if (locked) "位置已锁定" else "位置可拖动"}" }
            .combinedClickable(
                enabled = workspace.canEdit,
                role = Role.Button,
                onClickLabel = if (enabled) "关闭桌面歌词" else "开启桌面歌词",
                onLongClickLabel = "锁定或解锁桌面歌词位置",
                onClick = { toggle(!enabled) },
                onLongClick = {
                    workspace.setting("desktopLyric.locked", !locked)
                    onFeedback?.invoke(if (locked) "桌面歌词已解锁，可拖动位置" else "桌面歌词位置已锁定")
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.layout.Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = if (enabled) KiyoriActionIcons.desktopLyricOn else KiyoriActionIcons.desktopLyricOff,
                contentDescription = if (enabled) "关闭桌面歌词" else "开启桌面歌词",
                modifier = Modifier.size(20.dp),
                tint = tint,
            )
            androidx.compose.material3.Text(
                text = "词",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = androidx.compose.ui.unit.TextUnit(10.5f, androidx.compose.ui.unit.TextUnitType.Sp),
                    lineHeight = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp),
                    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                ),
                fontWeight = if (enabled) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
                color = tint,
                maxLines = 1,
            )
        }
    }
}
