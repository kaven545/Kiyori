package com.kiyori.feature.toolbox.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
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
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.projectMusicSystem
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MusicPlayerSettingsDrawer(session: PlayerSession, workspace: MusicWorkspace, onDismiss: () -> Unit) {
    val music by session.music.collectAsState()
    val state by session.state.collectAsState()
    val editable = workspace.canEdit && !workspace.importing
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
            MusicCompactToggle("拖拽歌词调整进度", workspace.flag("lyric.seek"), editable) { workspace.setting("lyric.seek", it) }
            MusicCompactSlider("音量大小", music.volume.toFloat() * 100, 0f..100f, { it.toInt().toString() }) { session.setMusicVolume(it / 100.0) }
            MusicCompactSlider("播放速率", state.speed.toFloat(), 0.6f..2f, { String.format(Locale.ROOT, "%.2fx", it) }, enabled = owns && !music.resolving) { session.setSpeed((it * 100).roundToInt() / 100.0) }
            TextButton(onClick = { session.setSpeed(1.0) }, enabled = owns && !music.resolving) { Text("重置为 1.00x", style = MaterialTheme.typography.bodySmall) }
            MusicCompactSlider("歌词字体大小", workspace.number("lyric.size", 18.0).toFloat(), 10f..36f, { "${it.roundToInt()} sp" }, editable) { workspace.setting("lyric.size", it.roundToInt()) }
            Text("歌词对齐方式", style = MaterialTheme.typography.bodyMedium)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val align = workspace.text("lyric.align", if (workspace.flag("lyric.center")) "center" else "left")
                listOf("left" to "居左", "center" to "居中", "right" to "居右").forEach { (key, title) ->
                    FilterChip(align == key, { workspace.setting("lyric.align", key) }, enabled = editable, label = { Text(title, style = MaterialTheme.typography.bodySmall) })
                }
            }
            MusicCompactToggle("沉浸氛围背景", workspace.flag("detail.ambient", true), editable) { workspace.setting("detail.ambient", it) }
            MusicCompactToggle("封面旋转（唱片模式）", workspace.flag("detail.spin"), editable) { workspace.setting("detail.spin", it) }
            MusicCompactToggle("显示歌词翻译", workspace.flag("lyric.translation"), editable) { workspace.setting("lyric.translation", it) }
            MusicCompactToggle("显示歌词罗马音 / 音译", workspace.flag("lyric.romanized", false), editable) { workspace.setting("lyric.romanized", it) }
            MusicCompactToggle("歌词页保持屏幕常亮", workspace.flag("lyric.keepAwake"), editable) { workspace.setting("lyric.keepAwake", it) }
            MusicCompactSlider("歌词时间偏移", workspace.number("lyric.offset", 0.0).toFloat(), -10f..10f, { String.format(Locale.ROOT, "%.1f 秒", it) }, editable) { workspace.setting("lyric.offset", it.toDouble()) }
            TextButton(onClick = { desktop = true }, modifier = Modifier.fillMaxWidth()) { Text("桌面歌词 · 位置、字体、颜色与锁定", style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun MusicCompactToggle(title: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = change), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun MusicCompactSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, label: (Float) -> String,
    enabled: Boolean = true, change: (Float) -> Unit) {
    var draft by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(enabled) { if (!enabled) draft = null }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(label(draft ?: value), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    MusicThinSlider(draft ?: value.coerceIn(range), { draft = it }, range, enabled) { draft?.let(change); draft = null }
}

/** 标准 Slider 持有手势与语义，轨道和圆点只在一个 Canvas 中绘制，避免两个槽位的布局偏移。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicThinSlider(value: Float, change: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, enabled: Boolean,
    modifier: Modifier = Modifier, keepThemeColor: Boolean = false, finish: () -> Unit) {
    val active = if (enabled || keepThemeColor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val inactive = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled || keepThemeColor) 0.14f else 0.08f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // SliderState 只持有控件交互；每次组合同步外部播放/设置值，不能冻结成第二份进度。
    val sliderState = remember(range) { SliderState(value = value, trackRange = range) }
    sliderState.value = value
    Slider(state = sliderState, onValueChange = change, enabled = enabled, onValueChangeFinished = finish,
        modifier = modifier.fillMaxWidth(),
        // 保留圆点宽度用于端点留白及标准触摸坐标换算；不在独立 thumb 槽位绘制。
        thumb = { Spacer(Modifier.size(10.dp)) },
        track = { slider ->
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                val fraction = ((slider.value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
                val start = Offset(if (rtl) size.width else 0f, center.y)
                val end = Offset(if (rtl) 0f else size.width, center.y)
                val thumbCenter = Offset(if (rtl) size.width * (1 - fraction) else size.width * fraction, center.y)
                drawLine(inactive, start, end, 2.dp.toPx(), StrokeCap.Round)
                if (fraction > 0f) drawLine(active, start, thumbCenter, 2.dp.toPx(), StrokeCap.Round)
                drawCircle(active, radius = 5.dp.toPx(), center = thumbCenter)
            }
        })
}
