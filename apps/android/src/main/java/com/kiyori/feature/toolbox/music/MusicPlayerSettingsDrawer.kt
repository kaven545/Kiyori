package com.kiyori.feature.toolbox.music

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriCapsuleChip
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriSlider
import com.kiyori.ui.components.KiyoriSwitch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 歌曲详情页快捷播放器设置抽屉：
 * 内部通过单抽屉 AnimatedContent 在「播放器设置」与「桌面歌词设置」间无缝切换，
 * 避免销毁/重建外层抽屉引发的闪烁，并支持系统返回键先退回主设置页再关闭抽屉。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MusicPlayerSettingsDrawer(session: PlayerSession, workspace: MusicWorkspace, onDismiss: () -> Unit) {
    val music by session.music.collectAsState()
    // 仅订阅低频倍速/播放权状态，避免播放进度刷新持续重组整个设置抽屉。
    val lowFreqFlow = remember(session) {
        combine(session.state, session.music) { s, m ->
            projectMusicSystem(s, m).ownsRuntime to s.speed
        }.distinctUntilChanged()
    }
    val lowFreq by lowFreqFlow.collectAsState(
        initial = projectMusicSystem(session.state.value, session.music.value).ownsRuntime to session.state.value.speed,
    )
    val (owns, playbackSpeed) = lowFreq
    val reducedMotion = rememberKiyoriReducedMotion()
    val editable = workspace.canEdit && !workspace.importing
    var desktop by remember { mutableStateOf(false) }

    MusicDrawer(
        title = if (desktop) "桌面歌词设置" else "播放器设置",
        subtitle = if (desktop) "悬浮窗文字样式、位置与锁定" else "倍速、歌词、封面与实时显示偏好",
        onDismiss = onDismiss,
        onBackIntercept = {
            if (desktop) {
                desktop = false
                true
            } else {
                false
            }
        },
        leadingAction = if (desktop) {
            {
                IconButton(onClick = { desktop = false }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回播放器设置", Modifier.size(20.dp))
                }
            }
        } else null,
    ) {
        AnimatedContent(
            targetState = desktop,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                KiyoriMotion.sharedHorizontalTransition(forward = targetState, reducedMotion = reducedMotion)
            },
            label = "musicPlayerSettingsSubPage",
        ) { inDesktop ->
            if (inDesktop) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    MusicDesktopLyricSettings(workspace)
                }
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 6.dp),
                ) {
                    MusicCompactSlider("音量大小", music.volume.toFloat() * 100, 0f..100f, { "${it.toInt()}%" }) {
                        session.setMusicVolume(it / 100.0)
                    }
                    MusicCompactSlider(
                        "播放速率",
                        playbackSpeed.toFloat(),
                        0.5f..2.0f,
                        { String.format(Locale.ROOT, "%.2fx", it) },
                        enabled = owns && !music.resolving,
                    ) { session.setSpeed((it * 100).roundToInt() / 100.0) }
                    FlowRow(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(0.75, 1.0, 1.25, 1.5, 2.0).forEach { preset ->
                            KiyoriCapsuleChip(
                                label = "${preset}x",
                                selected = owns && abs(playbackSpeed - preset) < 0.02,
                                onClick = { session.setSpeed(preset) },
                                enabled = owns && !music.resolving,
                                compact = true,
                            )
                        }
                    }

                    val mist = kiyoriMistBackdropColors()
                    HorizontalDivider(Modifier.padding(vertical = 6.dp), thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)

                    MusicCompactToggle("沉浸动态流光背景", workspace.flag("detail.ambient", true), editable) { workspace.setting("detail.ambient", it) }
                    MusicCompactToggle("黑胶唱片模式（旋转与唱臂）", workspace.flag("detail.spin"), editable) { workspace.setting("detail.spin", it) }
                    MusicCompactToggle("显示歌词翻译", workspace.flag("lyric.translation"), editable) { workspace.setting("lyric.translation", it) }
                    MusicCompactToggle("显示歌词罗马音 / 音译", workspace.flag("lyric.romanized", false), editable) { workspace.setting("lyric.romanized", it) }
                    MusicCompactToggle("拖拽歌词调整进度", workspace.flag("lyric.seek"), editable) { workspace.setting("lyric.seek", it) }
                    MusicCompactToggle("歌词页保持屏幕常亮", workspace.flag("lyric.keepAwake"), editable) { workspace.setting("lyric.keepAwake", it) }

                    MusicCompactSlider("歌词字体大小", workspace.number("lyric.size", 18.0).toFloat(), 10f..36f, { "${it.roundToInt()} sp" }, editable) {
                        workspace.setting("lyric.size", it.roundToInt())
                    }
                    Text("歌词对齐方式", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
                    val align = workspace.text("lyric.align", if (workspace.flag("lyric.center")) "center" else "left")
                    KiyoriSegmentedPill(
                        segments = listOf("left" to "居左", "center" to "居中", "right" to "居右"),
                        selected = align,
                        enabled = editable,
                        onSelect = { workspace.setting("lyric.align", it) },
                    )
                    val currentOffset = workspace.number("lyric.offset", 0.0)
                    MusicCompactSlider("歌词时间偏移", currentOffset.toFloat(), -10f..10f, { String.format(Locale.ROOT, "%+.1f 秒", it) }, editable) {
                        workspace.setting("lyric.offset", (it * 10).roundToInt() / 10.0)
                    }
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { workspace.setting("lyric.offset", (currentOffset - 0.5).coerceIn(-10.0, 10.0)) },
                            enabled = editable,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) { Text("-0.5s", style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium)) }
                        OutlinedButton(
                            onClick = { workspace.setting("lyric.offset", 0.0) },
                            enabled = editable && abs(currentOffset) > 0.01,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) { Text("归零", style = MaterialTheme.typography.labelMedium) }
                        OutlinedButton(
                            onClick = { workspace.setting("lyric.offset", (currentOffset + 0.5).coerceIn(-10.0, 10.0)) },
                            enabled = editable,
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 4.dp),
                        ) { Text("+0.5s", style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium)) }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp), thickness = KiyoriSurfaceTokens.outlineWidth, color = mist.rowDivider)
                    MusicActionRow(
                        title = "桌面歌词样式与位置",
                        icon = Icons.Outlined.PictureInPictureAlt,
                        tone = KiyoriSemanticTone.PURPLE,
                        subtitle = "调整悬浮窗字体、颜色、透明度与锁定",
                        enabled = editable,
                    ) { desktop = true }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun MusicCompactToggle(title: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium)
        KiyoriSwitch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun MusicCompactSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    label: (Float) -> String,
    enabled: Boolean = true,
    change: (Float) -> Unit,
) {
    var draft by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(enabled) { if (!enabled) draft = null }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Surface(
            shape = KiyoriUiShapes.small,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        ) {
            Text(
                label(draft ?: value),
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
    KiyoriSlider(
        value = draft ?: value.coerceIn(range),
        onValueChange = { draft = it },
        valueRange = range,
        enabled = enabled,
        compact = true,
        onValueChangeFinished = { draft?.let(change); draft = null },
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 标准 Slider 持有手势与语义，轨道和圆点只在一个 Canvas 中绘制，避免两个槽位的布局偏移。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicThinSlider(
    value: Float,
    change: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    keepThemeColor: Boolean = false,
    finish: () -> Unit,
) {
    val active = if (enabled || keepThemeColor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val inactive = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled || keepThemeColor) 0.14f else 0.08f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // SliderState 只持有控件交互；每次组合同步外部播放/设置值，不能冻结成第二份进度。
    val sliderState = remember(range) { SliderState(value = value, trackRange = range) }
    sliderState.value = value
    Slider(
        state = sliderState,
        onValueChange = change,
        enabled = enabled,
        onValueChangeFinished = finish,
        modifier = modifier.fillMaxWidth(),
        // 保留圆点宽度用于端点留白及标准触摸坐标换算；不在独立 thumb 槽位绘制。
        thumb = { Spacer(Modifier.size(10.dp)) },
        track = { slider ->
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                val fraction = ((slider.value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
                val start = Offset(if (rtl) size.width else 0f, center.y)
                val end = Offset(if (rtl) 0f else size.width, center.y)
                val thumbCenter = Offset(if (rtl) size.width * (1 - fraction) else size.width * fraction, center.y)
                drawLine(inactive, start, end, 2.5.dp.toPx(), StrokeCap.Round)
                if (fraction > 0f) drawLine(active, start, thumbCenter, 2.5.dp.toPx(), StrokeCap.Round)
                drawCircle(active, radius = 5.5.dp.toPx(), center = thumbCenter)
            }
        },
    )
}
