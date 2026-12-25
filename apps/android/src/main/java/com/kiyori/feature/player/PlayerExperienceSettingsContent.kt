package com.kiyori.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.player.*
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import kotlin.math.roundToInt

/** 播放面板与设置页共享偏好和动作；设置页使用统一 KiyoriSettingsGroupCard 与主题色，播放面板保持深色紧凑容器。 */
@Composable
internal fun PlayerSettingsSection(
    title: String,
    description: String = "",
    settingsPage: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (settingsPage) {
        KiyoriSettingsTheme {
            val colors = LocalKiyoriSettingsColors.current
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                    if (title.isNotBlank()) {
                        Text(
                            text = title,
                            color = colors.accent,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier =
                                Modifier
                                    .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)
                                    .semantics { heading() },
                        )
                        HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        content = content,
                    )
                }
                if (description.isNotBlank()) {
                    Text(
                        text = description,
                        color = colors.secondaryText,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    } else {
        PlayerSectionLabel(title, description)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun PlayerSettingToggleRow(
    title: String,
    description: String = "",
    checked: Boolean,
    settingsPage: Boolean,
    onChange: (Boolean) -> Unit,
) {
    if (!settingsPage) {
        PlayerPanelToggle(title, description, checked, onChange)
        return
    }
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
                .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.primaryText,
            )
            if (description.isNotBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }
        com.kiyori.ui.components.KiyoriSwitch(
            checked = checked,
            onCheckedChange = null,
            accentColor = colors.accent,
        )
    }
}

@Composable
internal fun PlayerSettingSliderRow(
    title: String,
    value: Int,
    range: IntRange,
    unit: String = "",
    settingsPage: Boolean,
    onChange: (Int) -> Unit,
) {
    if (!settingsPage) {
        PlayerValueSlider(title, value, range, unit, onChange)
        return
    }
    val colors = LocalKiyoriSettingsColors.current
    var draft by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.primaryText,
            )
            Text(
                text = "${draft.roundToInt()}$unit",
                color = colors.accent,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                modifier =
                    Modifier
                        .clip(KiyoriUiShapes.small)
                        .background(colors.accent.copy(alpha = 0.12f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        com.kiyori.ui.components.KiyoriSlider(
            value = draft,
            onValueChange = { draft = it },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            onValueChangeFinished = { onChange(draft.roundToInt().coerceIn(range)) },
            accentColor = colors.accent,
            inactiveTrackColor = colors.disabledTrack,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> PlayerSettingChoiceRow(
    options: List<Pair<String, T>>,
    value: T,
    settingsPage: Boolean,
    swatchColor: ((T) -> Color)? = null,
    onSelect: (T) -> Unit,
) {
    if (!settingsPage) {
        PlayerChoiceRow(options, value, onSelect)
        return
    }
    val colors = LocalKiyoriSettingsColors.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (label, option) ->
            val selected = value == option
            if (swatchColor != null) {
                Surface(
                    onClick = { onSelect(option) },
                    shape = KiyoriUiShapes.pill,
                    color = if (selected) colors.accent.copy(alpha = 0.14f) else com.kiyori.design.theme.kiyoriMistBackdropColors().pillFill,
                    border = androidx.compose.foundation.BorderStroke(
                        com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth,
                        if (selected) colors.accent.copy(alpha = 0.35f) else com.kiyori.design.theme.kiyoriMistBackdropColors().pillHairline,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor(option))
                                    .border(1.dp, Color.Black.copy(alpha = 0.28f), CircleShape),
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) colors.accent else colors.primaryText,
                        )
                    }
                }
            } else {
                com.kiyori.ui.components.KiyoriCapsuleChip(
                    label = label,
                    selected = selected,
                    onClick = { onSelect(option) },
                    compact = true,
                )
            }
        }
    }
}

@Composable
internal fun PlayerSubtitleSettings(
    settings: PlayerSettings,
    store: PlayerSettingsStore,
    settingsPage: Boolean = false,
) {
    val style = settings.subtitleStyle
    var confirmReset by remember { mutableStateOf(false) }

    if (settingsPage) {
        PlayerSettingsSection(
            title = "字幕预览",
            description = "实时模拟字体、字号、颜色、描边、粗体、背景框与垂直位置",
            settingsPage = true,
        ) {
            SubtitleStyleLivePreview(settings.subtitleScale, style)
        }
    }

    PlayerSettingsSection(
        title = "文字与排版",
        description = "ASS 默认保留原有排版；位图字幕不支持文字样式。",
        settingsPage = settingsPage,
    ) {
        SubtitleFieldLabel("字幕大小", settingsPage)
        PlayerSettingChoiceRow(
            options = PLAYER_SUBTITLE_SCALE_OPTIONS.map { "${(it * 100).toInt()}%" to it },
            value = settings.subtitleScale,
            settingsPage = settingsPage,
            onSelect = store::setSubtitleScale,
        )
        PlayerSettingSliderRow("垂直位置", style.position, 0..100, "%", settingsPage) {
            store.setSubtitleStyle(style.copy(position = it))
        }
        PlayerSettingSliderRow("描边粗细", style.borderSize, 0..5, "", settingsPage) {
            store.setSubtitleStyle(style.copy(borderSize = it))
        }
        SubtitleFieldLabel("字幕颜色", settingsPage)
        PlayerSettingChoiceRow(
            options = listOf("白色", "暖黄", "青色", "浅绿").zip(PLAYER_SUBTITLE_COLORS),
            value = style.textColor,
            settingsPage = settingsPage,
            swatchColor = { hex -> parseSubtitlePreviewColor(hex) },
        ) { store.setSubtitleStyle(style.copy(textColor = it)) }
        SubtitleFieldLabel("字幕字体", settingsPage)
        PlayerSettingChoiceRow(
            options = listOf("中文默认", "无衬线", "衬线", "等宽").zip(PLAYER_SUBTITLE_FONTS),
            value = style.font,
            settingsPage = settingsPage,
        ) { store.setSubtitleStyle(style.copy(font = it)) }
        if (settingsPage) HorizontalDivider(color = LocalKiyoriSettingsColors.current.divider, thickness = 0.6.dp)
        PlayerSettingToggleRow("粗体显示", "提高高亮画面上的文字辨识度", style.bold, settingsPage) {
            store.setSubtitleStyle(style.copy(bold = it))
        }
        PlayerSettingToggleRow("字幕背景框", "在复杂画面上使用半透明深色背景", style.background, settingsPage) {
            store.setSubtitleStyle(style.copy(background = it))
        }
    }

    PlayerSettingsSection(
        title = "轨道与加载",
        description = "样式覆盖可能改变 ASS 作者的定位与效果。",
        settingsPage = settingsPage,
    ) {
        PlayerSettingToggleRow("覆盖 ASS 样式", "强制以自定义样式渲染 ASS/SSA 字幕", style.overrideAss, settingsPage) {
            store.setSubtitleStyle(style.copy(overrideAss = it))
        }
        PlayerSettingToggleRow("优先中文字幕", "新视频按语言优先选择中文轨道", style.preferChinese, settingsPage) {
            store.setSubtitleStyle(style.copy(preferChinese = it))
        }
        PlayerSettingToggleRow(
            title = "同名字幕自动加载",
            description = "仅限可直接访问路径的本地视频；系统文档 URI 请手动导入",
            checked = style.autoLoad,
            settingsPage = settingsPage,
        ) { store.setSubtitleStyle(style.copy(autoLoad = it)) }
        if (settingsPage) HorizontalDivider(color = LocalKiyoriSettingsColors.current.divider, thickness = 0.6.dp)
        TextButton(
            onClick = { confirmReset = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text("恢复默认字幕样式")
        }
    }

    if (confirmReset) {
        KiyoriAlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("恢复默认字幕样式？") },
            text = { Text("将重置字幕大小、颜色、字体、描边、位置与轨道加载偏好。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        store.setSubtitleStyle(PlayerSubtitleStyle())
                        store.setSubtitleScale(1.0)
                        confirmReset = false
                    },
                ) { Text("恢复默认") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun SubtitleFieldLabel(text: String, settingsPage: Boolean) {
    Text(
        text = text,
        style = if (settingsPage) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyMedium,
        fontWeight = if (settingsPage) FontWeight.Medium else FontWeight.Normal,
        color = if (settingsPage) LocalKiyoriSettingsColors.current.primaryText else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun SubtitleStyleLivePreview(scale: Double, style: PlayerSubtitleStyle) {
    val color = parseSubtitlePreviewColor(style.textColor)
    val family =
        when (style.font) {
            "serif" -> FontFamily.Serif
            "monospace" -> FontFamily.Monospace
            else -> FontFamily.SansSerif
        }
    val verticalBias = ((style.position / 100f) * 2f - 1f).coerceIn(-0.82f, 0.86f)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(KiyoriUiShapes.card)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF1A2233), Color(0xFF28344B), Color(0xFF141925)),
                    ),
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = "实时字幕预览 · Subtitle Preview",
            color = color,
            textAlign = TextAlign.Center,
            style =
                TextStyle(
                    fontSize = (14.5f * scale.toFloat()).sp,
                    fontFamily = family,
                    fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Medium,
                    shadow =
                        if (style.borderSize > 0) {
                            Shadow(
                                color = Color.Black.copy(alpha = 0.92f),
                                blurRadius = (style.borderSize * 2.4f),
                            )
                        } else {
                            null
                        },
                ),
            modifier =
                Modifier
                    .align(androidx.compose.ui.BiasAlignment(0f, verticalBias))
                    .then(
                        if (style.background) {
                            Modifier
                                .clip(KiyoriUiShapes.small)
                                .background(Color.Black.copy(alpha = 0.62f))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        } else {
                            Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        },
                    ),
        )
    }
}

private fun parseSubtitlePreviewColor(hex: String): Color =
    when (hex.uppercase()) {
        "#FFFFE082" -> Color(0xFFFFE082)
        "#FF80DEEA" -> Color(0xFF80DEEA)
        "#FFA5D6A7" -> Color(0xFFA5D6A7)
        else -> Color.White
    }

@Composable
internal fun PlayerAudioSettings(
    settings: PlayerSettings,
    store: PlayerSettingsStore,
    settingsPage: Boolean = false,
) {
    PlayerSettingsSection(
        title = "输出与增益",
        description = "自动保持设备兼容的声道布局；音量增强过高可能产生失真。",
        settingsPage = settingsPage,
    ) {
        SubtitleFieldLabel("输出声道", settingsPage)
        PlayerSettingChoiceRow(
            options = listOf("自动" to "auto-safe", "立体声" to "stereo", "单声道" to "mono"),
            value = settings.audioOptions.channels,
            settingsPage = settingsPage,
        ) {
            store.setAudioOptions(settings.audioOptions.copy(channels = it))
        }
        if (settingsPage) HorizontalDivider(color = LocalKiyoriSettingsColors.current.divider, thickness = 0.6.dp)
        PlayerSettingToggleRow(
            title = "响度均衡",
            description = "减小对白与高音量片段之间的音量差",
            checked = settings.audioOptions.normalize,
            settingsPage = settingsPage,
        ) {
            store.setAudioOptions(settings.audioOptions.copy(normalize = it))
        }
        PlayerSettingToggleRow(
            title = "音量增强",
            description = "提高播放增益（最高 150%）；过高音量可能产生失真",
            checked = settings.volumeBoostEnabled,
            settingsPage = settingsPage,
            onChange = store::setVolumeBoostEnabled,
        )
    }
}

internal fun formatVideoColorSummary(color: PlayerVideoColorSettings): String {
    PlayerVideoColorPreset.entries.firstOrNull { it.settings == color }?.let { preset ->
        return preset.displayName
    }
    return "自定义"
}

@Composable
internal fun PlayerVideoColorSettingsContent(
    settings: PlayerSettings,
    store: PlayerSettingsStore,
    settingsPage: Boolean = false,
) {
    val color = settings.videoColor
    val matchedPreset = PlayerVideoColorPreset.entries.firstOrNull { it.settings == color }

    PlayerSettingsSection(
        title = "快速色彩预设",
        description = matchedPreset?.description ?: "已启用自定义画面色彩曲线，所有调整即时作用于 MPV 渲染管线",
        settingsPage = settingsPage,
    ) {
        PlayerSettingChoiceRow(
            options = PlayerVideoColorPreset.entries.map { it.displayName to it },
            value = matchedPreset,
            settingsPage = settingsPage,
        ) { preset ->
            if (preset != null) {
                store.setVideoColor(preset.settings)
            }
        }
    }

    PlayerSettingsSection(
        title = "精细画面均衡器",
        description = "范围 −50 至 +50，可在超分与光流插帧同时开启时实时调节",
        settingsPage = settingsPage,
    ) {
        PlayerSettingSliderRow("亮度", color.brightness, -50..50, "", settingsPage) {
            store.setVideoColor(color.copy(brightness = it))
        }
        PlayerSettingSliderRow("对比度", color.contrast, -50..50, "", settingsPage) {
            store.setVideoColor(color.copy(contrast = it))
        }
        PlayerSettingSliderRow("饱和度", color.saturation, -50..50, "", settingsPage) {
            store.setVideoColor(color.copy(saturation = it))
        }
        PlayerSettingSliderRow("伽马", color.gamma, -50..50, "", settingsPage) {
            store.setVideoColor(color.copy(gamma = it))
        }
        if (settingsPage) HorizontalDivider(color = LocalKiyoriSettingsColors.current.divider, thickness = 0.6.dp)
        TextButton(
            onClick = { store.setVideoColor(PlayerVideoColorSettings()) },
            enabled = !color.isDefault,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text("恢复标准原色")
        }
    }
}

@Composable
internal fun PlayerDanmakuSettingsContent(
    settings: PlayerSettings,
    store: PlayerSettingsStore,
    settingsPage: Boolean = false,
) {
    PlayerDanmakuSettingsUi(settings, store, settingsPage)
}

@Composable
internal fun PlayerControlSettingsContent(
    settings: PlayerSettings,
    store: PlayerSettingsStore,
    settingsPage: Boolean = false,
) {
    val controls = settings.controls
    PlayerSettingsSection("状态信息", "显示在播放器顶部标题下方", settingsPage = settingsPage) {
        PlayerSettingToggleRow("显示时钟", "实时显示当前系统时间", controls.showClock, settingsPage) {
            store.setControls(controls.copy(showClock = it))
        }
        PlayerSettingToggleRow("显示电量", "显示设备当前剩余电量", controls.showBattery, settingsPage) {
            store.setControls(controls.copy(showBattery = it))
        }
        PlayerSettingToggleRow("显示网速", "显示设备实时网络流量速率", controls.showNetworkSpeed, settingsPage) {
            store.setControls(controls.copy(showNetworkSpeed = it))
        }
    }
    PlayerSettingsSection("控制栏", "与播放界面实时同步", settingsPage) {
        PlayerSettingToggleRow("按钮背景", "为返回与旋转按钮增加柔和衬底", controls.buttonBackground, settingsPage) {
            store.setControls(controls.copy(buttonBackground = it))
        }
        PlayerSettingToggleRow("常驻进度线", "隐藏控制栏后在底部显示细进度线", controls.persistentProgress, settingsPage) {
            store.setControls(controls.copy(persistentProgress = it))
        }
        PlayerSettingSliderRow("自动隐藏控制栏", controls.autoHideSeconds, 2..10, " 秒", settingsPage) {
            store.setControls(controls.copy(autoHideSeconds = it))
        }
    }
    PlayerSettingsSection("片头与片尾", "设为 0 关闭；在新视频开始或到达结尾时触发。", settingsPage) {
        PlayerSettingSliderRow("跳过片头", controls.introSeconds, 0..300, " 秒", settingsPage) {
            store.setControls(controls.copy(introSeconds = it))
        }
        PlayerSettingSliderRow("跳过片尾", controls.outroSeconds, 0..300, " 秒", settingsPage) {
            store.setControls(controls.copy(outroSeconds = it))
        }
        // 设置根已有连播项，面板仍提供同一 owner 的快捷入口。
        if (!settingsPage) {
            PlayerPanelToggle("自动连播", "当前视频自然结束后播放下一项", settings.autoPlayNext, store::setAutoPlayNext)
            PlayerChoiceRow(
                listOf(
                    "停留" to PlayerQueueEndBehavior.STAY,
                    "关闭" to PlayerQueueEndBehavior.CLOSE,
                    "单集循环" to PlayerQueueEndBehavior.LOOP_CURRENT,
                ),
                settings.queueEndBehavior,
                store::setQueueEndBehavior,
            )
        }
    }
}
