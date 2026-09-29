package com.ai.assistance.operit.ui.features.toolbox

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.player.*
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun MusicPlayerSettingsDrawer(session: PlayerSession, workspace: MusicWorkspace, onDismiss: () -> Unit) {
    val music by session.music.collectAsState()
    val state by session.state.collectAsState()
    val owns = projectMusicSystem(state, music).ownsRuntime
    var desktop by remember { mutableStateOf(false) }
    if (desktop) {
        MusicDrawer("桌面歌词设置", { desktop = false }) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { MusicDesktopLyricSettings(workspace) }
        }
        return
    }
    MusicDrawer("播放器设置", onDismiss) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            MusicCompactToggle("允许通过拖拽歌词调整播放进度", workspace.flag("lyric.seek"), workspace.canEdit) { workspace.setting("lyric.seek", it) }
            MusicCompactSlider("音量大小", music.volume.toFloat() * 100, 0f..100f, { it.toInt().toString() }) { session.setMusicVolume(it / 100.0) }
            MusicCompactSlider("播放速率", state.speed.toFloat(), 0.6f..2f, { String.format(Locale.ROOT, "%.2fx", it) }, enabled = owns && !music.resolving) { session.setSpeed((it * 100).roundToInt() / 100.0) }
            TextButton(onClick = { session.setSpeed(1.0) }, enabled = owns && !music.resolving) { Text("重置为 1.00x", fontSize = 12.sp) }
            MusicCompactSlider("歌词字体大小", workspace.number("lyric.size", 18.0).toFloat() * 10, 100f..360f, { it.toInt().toString() }, workspace.canEdit) { workspace.setting("lyric.size", it / 10.0) }
            Text("歌词对齐方式", fontSize = 13.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val align = workspace.text("lyric.align", if (workspace.flag("lyric.center")) "center" else "left")
                listOf("left" to "居左", "center" to "居中", "right" to "居右").forEach { (key, title) ->
                    FilterChip(align == key, { workspace.setting("lyric.align", key) }, enabled = workspace.canEdit, label = { Text(title, fontSize = 12.sp) })
                }
            }
            MusicCompactToggle("封面旋转效果", workspace.flag("detail.spin"), workspace.canEdit) { workspace.setting("detail.spin", it) }
            MusicCompactToggle("显示歌词翻译", workspace.flag("lyric.translation"), workspace.canEdit) { workspace.setting("lyric.translation", it) }
            MusicCompactToggle("歌词页保持屏幕常亮", workspace.flag("lyric.keepAwake"), workspace.canEdit) { workspace.setting("lyric.keepAwake", it) }
            MusicCompactSlider("歌词时间偏移", workspace.number("lyric.offset", 0.0).toFloat(), -10f..10f, { String.format(Locale.ROOT, "%.1f 秒", it) }, workspace.canEdit) { workspace.setting("lyric.offset", it.toDouble()) }
            TextButton(onClick = { desktop = true }, modifier = Modifier.fillMaxWidth()) { Text("桌面歌词 · 位置、字体、颜色与锁定", fontSize = 13.sp) }
        }
    }
}

@Composable
private fun MusicCompactToggle(title: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp), fontSize = 13.sp)
        Switch(checked, change, enabled = enabled)
    }
}

@Composable
private fun MusicCompactSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: (Float) -> String,
    enabled: Boolean = true, change: (Float) -> Unit) {
    var draft by remember(value) { mutableStateOf<Float?>(null) }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 13.sp)
        Text(label(draft ?: value), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    MusicThinSlider(draft ?: value.coerceIn(range), { draft = it }, range, enabled) { draft?.let(change); draft = null }
}

/** 轨道和圆点都按 10dp 测量，再在同一中心线绘制；不混用 Material 轨道的内部最小高度。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicThinSlider(value: Float, change: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, enabled: Boolean,
    modifier: Modifier = Modifier, finish: () -> Unit) {
    val active = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val inactive = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.14f else 0.08f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Slider(value = value, onValueChange = change, valueRange = range, enabled = enabled, onValueChangeFinished = finish,
        modifier = modifier.fillMaxWidth(),
        thumb = { Canvas(Modifier.size(10.dp)) { drawCircle(active, radius = size.minDimension / 2, center = center) } },
        track = { slider ->
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                val fraction = ((slider.value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
                val start = Offset(if (rtl) size.width else 0f, center.y)
                val end = Offset(if (rtl) 0f else size.width, center.y)
                drawLine(inactive, start, end, 2.dp.toPx(), StrokeCap.Round)
                drawLine(active, start, Offset(if (rtl) size.width * (1 - fraction) else size.width * fraction, center.y), 2.dp.toPx(), StrokeCap.Round)
            }
        })
}
