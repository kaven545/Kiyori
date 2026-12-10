package com.kiyori.feature.toolbox.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.app.ai.shell.*
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind
import com.kiyori.app.ai.shell.KiyoriSettingsSelection
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionOption
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionSheet
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.runtime.player.MusicDesktopLyricStyle
import com.kiyori.runtime.player.MusicWorkspace
import kotlin.math.roundToInt

@Composable
internal fun MusicDesktopLyricSettings(workspace: MusicWorkspace) = KiyoriSettingsTheme {
    // 此内容既可挂载在设置页，也可直接挂载在播放器抽屉；主题依赖由共享入口提供。
    val style = MusicDesktopLyricStyle.read(workspace.settings)
    val editable = workspace.canEdit && !workspace.importing
    var feedbackNotice by remember { mutableStateOf<String?>(null) }
    val toggle = rememberMusicDesktopLyricToggle(workspace) { feedbackNotice = it }
    var selection by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    fun choose(title: String, key: String, current: String, options: List<Pair<String, String>>) {
        selection = KiyoriSettingsSelection(title, options.firstOrNull { it.first == current }?.second ?: current,
            options.map { (id, label) -> KiyoriSettingsSelectionOption(label, selected = current == id, onSelect = { workspace.setting("desktopLyric.$key", id) }) })
    }
    val fonts = listOf("sans-serif" to "无衬线", "serif" to "衬线", "monospace" to "等宽")
    val colors = listOf("FFFFFF" to "白色", "08E664" to "绿色", "FFFA12" to "黄色", "019CE4" to "蓝色",
        "FF1222" to "红色", "EF6976" to "粉色", "C851D4" to "紫色", "FFA600" to "橙色", "000000" to "黑色")
    val aligns = listOf("left" to "居左", "center" to "居中", "right" to "居右")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        feedbackNotice?.let { notice ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = com.kiyori.design.theme.KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        notice,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    TextButton(onClick = { feedbackNotice = null }) { Text("知道了") }
                }
            }
        }
        KiyoriSettingsGroupSection("显示与锁定", "修改即时应用，位置与样式保存在本机") {
            KiyoriSettingsRow("开启桌面歌词", "需要系统悬浮窗权限；播放音乐时显示", KiyoriSettingsRowKind.TOGGLE,
                checked = style.enabled, enabled = editable) { toggle(!style.enabled) }
            KiyoriSettingsDivider()
            KiyoriSettingsRow("锁定位置", "锁定后触摸穿透；可在这里或长按歌曲页 LRC 解锁", KiyoriSettingsRowKind.TOGGLE,
                checked = style.locked, enabled = editable) { workspace.setting("desktopLyric.locked", !style.locked) }
        }
        KiyoriSettingsGroupSection("文字样式", "预览文字与背景效果") {
            Box(Modifier.fillMaxWidth().padding(18.dp).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium).padding(12.dp)) {
                Text("让音乐陪伴每一刻\n桌面歌词样式预览", Modifier.fillMaxWidth().background(Color.Black.copy(alpha = style.backgroundOpacity)).padding(12.dp),
                    color = Color(style.color).copy(alpha = style.opacity), fontSize = style.size.sp,
                    fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
                    fontFamily = when (style.font) { "serif" -> FontFamily.Serif; "monospace" -> FontFamily.Monospace; else -> FontFamily.SansSerif },
                    textAlign = when (style.align) { "left" -> TextAlign.Start; "right" -> TextAlign.End; else -> TextAlign.Center }, maxLines = style.maxLines)
            }
            MusicSettingsSlider("字体大小", style.size, 10f..48f, editable, { "${it.roundToInt()} sp" }) { workspace.setting("desktopLyric.size", it.roundToInt()) }
            KiyoriSettingsRow("字体", "使用系统字体，无需导入文件", KiyoriSettingsRowKind.NAVIGATION, value = fonts.first { it.first == style.font }.second, enabled = editable) {
                choose("桌面歌词字体", "font", style.font, fonts)
            }
            KiyoriSettingsRow("加粗文字", "提高小字号文字的辨识度", KiyoriSettingsRowKind.TOGGLE,
                checked = style.bold, enabled = editable) { workspace.setting("desktopLyric.bold", !style.bold) }
            val color = "%06X".format(style.color and 0xFFFFFF)
            KiyoriSettingsRow("文字颜色", "独立于应用主题", KiyoriSettingsRowKind.NAVIGATION, value = colors.firstOrNull { it.first == color }?.second ?: "#$color", enabled = editable) {
                choose("桌面歌词颜色", "color", color, colors)
            }
            KiyoriSettingsRow("文字阴影", "浅色字用深色阴影，黑字用浅色阴影", KiyoriSettingsRowKind.TOGGLE,
                checked = style.shadow, enabled = editable) { workspace.setting("desktopLyric.shadow", !style.shadow) }
            MusicSettingsSlider("文字不透明度", style.opacity * 100, 20f..100f, editable, { "${it.roundToInt()}%" }) { workspace.setting("desktopLyric.opacity", it / 100.0) }
            MusicSettingsSlider("背景不透明度", style.backgroundOpacity * 100, 0f..100f, editable, { "${it.roundToInt()}%" }) { workspace.setting("desktopLyric.backgroundOpacity", it / 100.0) }
            KiyoriSettingsRow("文字对齐", "设置悬浮窗口内的文字位置", KiyoriSettingsRowKind.NAVIGATION, value = aligns.first { it.first == style.align }.second, enabled = editable) {
                choose("桌面歌词对齐", "align", style.align, aligns)
            }
            KiyoriSettingsRow("最多显示行数", "长歌词按窗口宽度换行", KiyoriSettingsRowKind.NAVIGATION, value = "${style.maxLines} 行", enabled = editable) {
                selection = KiyoriSettingsSelection("桌面歌词行数", "${style.maxLines} 行", (1..6).map { count ->
                    KiyoriSettingsSelectionOption("$count 行", selected = style.maxLines == count, onSelect = { workspace.setting("desktopLyric.maxLines", count) })
                })
            }
            KiyoriSettingsRow("显示翻译", "原歌词存在匹配翻译时追加显示，受行数限制", KiyoriSettingsRowKind.TOGGLE,
                checked = style.translation, enabled = editable) { workspace.setting("desktopLyric.translation", !style.translation) }
        }
        KiyoriSettingsGroupSection("窗口位置", "位置相对于屏幕可用范围") {
            MusicSettingsSlider("窗口宽度", style.width * 100, 30f..100f, editable, { "${it.roundToInt()}%" }) { workspace.setting("desktopLyric.width", it / 100.0) }
            MusicSettingsSlider("水平位置", style.x * 100, 0f..100f, editable, { "${it.roundToInt()}% · 左 → 右" }) { workspace.setting("desktopLyric.x", it / 100.0) }
            MusicSettingsSlider("垂直位置", style.y * 100, 0f..100f, editable, { "${it.roundToInt()}% · 上 → 下" }) { workspace.setting("desktopLyric.y", it / 100.0) }
            KiyoriSettingsRow("重置位置与宽度", "回到顶部居中，宽度为屏幕的 90%；不改变锁定状态", KiyoriSettingsRowKind.NAVIGATION, enabled = editable) {
                workspace.setting(mapOf("desktopLyric.x" to 0.5, "desktopLyric.y" to 0.15, "desktopLyric.width" to 0.9))
            }
        }
    }
    selection?.let { KiyoriSettingsSelectionSheet(it, onDismiss = { selection = null }, onSelect = { option -> option.onSelect() }) }
}
