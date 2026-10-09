package com.kiyori.feature.player

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.core.player.PLAYER_SUBTITLE_COLORS
import com.ai.assistance.operit.core.player.PLAYER_SUBTITLE_FONTS
import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import com.ai.assistance.operit.core.player.PlayerSubtitleStyle
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.PLAYER_SUBTITLE_SCALE_OPTIONS
import com.kiyori.runtime.player.PlayerQueueEndBehavior
import com.kiyori.runtime.player.PlayerSettings
import com.kiyori.runtime.player.PlayerSettingsStore

/** 播放面板与设置页共享偏好和动作，只有容器不同。 */
@Composable
private fun PlayerSettingsSection(title: String, description: String = "", settingsPage: Boolean,
    content: @Composable ColumnScope.() -> Unit) {
    if (settingsPage) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, Modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge)
            if (description.isNotBlank()) Text(description, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
            }
        }
    } else {
        PlayerSectionLabel(title, description)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
internal fun PlayerSubtitleSettings(settings: PlayerSettings, store: PlayerSettingsStore, settingsPage: Boolean = false) {
    val style = settings.subtitleStyle
    PlayerSettingsSection("文字与排版", "ASS 默认保留原有排版；位图字幕不支持文字样式。", settingsPage) {
        Text("字幕大小", style = MaterialTheme.typography.bodyMedium)
        PlayerChoiceRow(PLAYER_SUBTITLE_SCALE_OPTIONS.map { "${(it * 100).toInt()}%" to it }, settings.subtitleScale, store::setSubtitleScale)
        PlayerValueSlider("垂直位置", style.position, 0..100, "%") { store.setSubtitleStyle(style.copy(position = it)) }
        PlayerValueSlider("描边", style.borderSize, 0..5) { store.setSubtitleStyle(style.copy(borderSize = it)) }
        PlayerChoiceRow(listOf("白色", "暖黄", "青色", "浅绿").zip(PLAYER_SUBTITLE_COLORS), style.textColor) { store.setSubtitleStyle(style.copy(textColor = it)) }
        Text("字幕字体", style = MaterialTheme.typography.bodyMedium)
        PlayerChoiceRow(listOf("中文默认", "无衬线", "衬线", "等宽").zip(PLAYER_SUBTITLE_FONTS), style.font) { store.setSubtitleStyle(style.copy(font = it)) }
        PlayerPanelToggle("粗体", "提高文字辨识度", style.bold) { store.setSubtitleStyle(style.copy(bold = it)) }
        PlayerPanelToggle("字幕背景", "在复杂画面上使用半透明深色背景", style.background) { store.setSubtitleStyle(style.copy(background = it)) }
    }
    PlayerSettingsSection("轨道与加载", "样式覆盖可能改变 ASS 作者的定位与效果。", settingsPage) {
        PlayerPanelToggle("覆盖 ASS 样式", "可能改变字幕作者设计的定位与效果", style.overrideAss) { store.setSubtitleStyle(style.copy(overrideAss = it)) }
        PlayerPanelToggle("优先中文字幕", "新视频按语言优先选择轨道", style.preferChinese) { store.setSubtitleStyle(style.copy(preferChinese = it)) }
        PlayerPanelToggle("同名字幕自动加载", "仅限可直接访问路径的本地视频；系统文档 URI 请手动导入", style.autoLoad) { store.setSubtitleStyle(style.copy(autoLoad = it)) }
        TextButton({ store.setSubtitleStyle(PlayerSubtitleStyle()); store.setSubtitleScale(1.0) }, Modifier.fillMaxWidth()) { Text("恢复默认字幕样式") }
    }
}

@Composable
internal fun PlayerAudioSettings(settings: PlayerSettings, store: PlayerSettingsStore, settingsPage: Boolean = false) {
    PlayerSettingsSection("输出与增益", "自动保持设备兼容的声道布局", settingsPage) {
        Text("输出声道", style = MaterialTheme.typography.bodyMedium)
        PlayerChoiceRow(listOf("自动" to "auto-safe", "立体声" to "stereo", "单声道" to "mono"), settings.audioOptions.channels) {
            store.setAudioOptions(settings.audioOptions.copy(channels = it))
        }
        PlayerPanelToggle("响度均衡", "减小对白与高音量片段之间的音量差", settings.audioOptions.normalize) {
            store.setAudioOptions(settings.audioOptions.copy(normalize = it))
        }
        PlayerPanelToggle("音量增强", "提高播放增益；过高音量可能产生失真", settings.volumeBoostEnabled, store::setVolumeBoostEnabled)
    }
}

@Composable
internal fun PlayerDanmakuSettingsContent(settings: PlayerSettings, store: PlayerSettingsStore, settingsPage: Boolean = false) {
    val value = settings.danmaku
    PlayerSettingsSection("显示与排版", settingsPage = settingsPage) {
        PlayerPanelToggle("显示弹幕", "为已加载的弹幕启用显示", value.enabled) { store.setDanmaku(value.copy(enabled = it)) }
        PlayerValueSlider("文字大小", value.textSize, 12..36, " sp") { store.setDanmaku(value.copy(textSize = it)) }
        PlayerValueSlider("不透明度", value.opacity, 10..100, "%") { store.setDanmaku(value.copy(opacity = it)) }
        PlayerValueSlider("显示区域", value.areaPercent, 25..100, "%") { store.setDanmaku(value.copy(areaPercent = it)) }
        PlayerValueSlider("滚动时长", value.durationSeconds, 4..16, " 秒") { store.setDanmaku(value.copy(durationSeconds = it)) }
    }
    PlayerSettingsSection("类型与过滤", "显示密集时优先保持行间不重叠", settingsPage) {
        PlayerPanelToggle("滚动弹幕", "从画面两侧滚动", value.showScroll) { store.setDanmaku(value.copy(showScroll = it)) }
        PlayerPanelToggle("顶部弹幕", "固定显示在区域上方", value.showTop) { store.setDanmaku(value.copy(showTop = it)) }
        PlayerPanelToggle("底部弹幕", "固定显示在区域下方", value.showBottom) { store.setDanmaku(value.copy(showBottom = it)) }
        PlayerPanelToggle("相同内容去重", "五秒内相同内容只显示一次", value.deduplicate) { store.setDanmaku(value.copy(deduplicate = it)) }
        var words by remember(value.blockedWords) { mutableStateOf(value.blockedWords) }
        OutlinedTextField(words, { if (it.length <= 4000) words = it }, Modifier.fillMaxWidth(), label = { Text("屏蔽词 · 每行一个") }, minLines = 3, maxLines = 6)
        OutlinedButton({ store.setDanmaku(value.copy(blockedWords = words)) }, Modifier.fillMaxWidth(), enabled = words != value.blockedWords) { Text("保存屏蔽词") }
        TextButton({ store.setDanmaku(PlayerDanmakuSettings(enabled = value.enabled, server = value.server, blockedWords = value.blockedWords)) }, Modifier.fillMaxWidth()) { Text("恢复默认弹幕样式") }
    }
}

@Composable
internal fun PlayerControlSettingsContent(settings: PlayerSettings, store: PlayerSettingsStore, settingsPage: Boolean = false) {
    val controls = settings.controls
    PlayerSettingsSection("状态信息", settingsPage = settingsPage) {
        PlayerPanelToggle("显示时钟", "顶部状态信息", controls.showClock) { store.setControls(controls.copy(showClock = it)) }
        PlayerPanelToggle("显示电量", "顶部状态信息", controls.showBattery) { store.setControls(controls.copy(showBattery = it)) }
        PlayerPanelToggle("显示网速", "设备实时流量速率", controls.showNetworkSpeed) { store.setControls(controls.copy(showNetworkSpeed = it)) }
    }
    PlayerSettingsSection("控制栏", "同步到播放界面", settingsPage) {
        PlayerPanelToggle("按钮背景", "为返回与旋转按钮增加柔和衬底", controls.buttonBackground) { store.setControls(controls.copy(buttonBackground = it)) }
        PlayerPanelToggle("常驻进度线", "隐藏控制栏后显示底部细线", controls.persistentProgress) { store.setControls(controls.copy(persistentProgress = it)) }
        PlayerValueSlider("自动隐藏控制栏", controls.autoHideSeconds, 2..10, " 秒") { store.setControls(controls.copy(autoHideSeconds = it)) }
    }
    PlayerSettingsSection("片头与片尾", "设为 0 关闭；在新视频开始或到达结尾时触发。", settingsPage) {
        PlayerValueSlider("跳过片头", controls.introSeconds, 0..300, " 秒") { store.setControls(controls.copy(introSeconds = it)) }
        PlayerValueSlider("跳过片尾", controls.outroSeconds, 0..300, " 秒") { store.setControls(controls.copy(outroSeconds = it)) }
        // 设置根已有连播项，面板仍提供同一 owner 的快捷入口。
        if (!settingsPage) {
            PlayerPanelToggle("自动连播", "当前视频自然结束后播放下一项", settings.autoPlayNext, store::setAutoPlayNext)
            PlayerChoiceRow(listOf("停留" to PlayerQueueEndBehavior.STAY, "关闭" to PlayerQueueEndBehavior.CLOSE, "单集循环" to PlayerQueueEndBehavior.LOOP_CURRENT), settings.queueEndBehavior, store::setQueueEndBehavior)
        }
    }
}
