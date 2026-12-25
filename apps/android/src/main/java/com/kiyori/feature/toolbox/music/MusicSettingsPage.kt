package com.kiyori.feature.toolbox.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Swipe
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.kiyori.app.ai.shell.*
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind
import com.kiyori.app.ai.shell.KiyoriSettingsSelection
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionOption
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionSheet
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MUSIC_PLATFORMS
import com.kiyori.runtime.player.MusicRepeatMode
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.runtime.player.PlayerPresentation
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSlider
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
internal fun MusicSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val workspace = remember(context) { MusicWorkspace.getInstance(context) }
    MusicSettingsContent(workspace, onBack)
}

/** 两种入口都绘制完整的不透明晨雾表面，标题、安全区及弹层由同一个设置组件负责。 */
@Composable
internal fun MusicSettingsContent(workspace: MusicWorkspace, onBack: () -> Unit, modifier: Modifier = Modifier) {
    KiyoriSettingsTheme {
        val mist = kiyoriMistBackdropColors()
        Box(modifier.fillMaxSize().kiyoriMistBackdrop(mist)) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                MusicSettingsBody(workspace, onBack)
            }
        }
    }
}

private data class MusicSettingsSpeedState(
    val presentation: PlayerPresentation,
    val hasMedia: Boolean,
    val speed: Double,
)

@Composable
private fun MusicSettingsBody(workspace: MusicWorkspace, onBack: () -> Unit) {
    val context = LocalContext.current
    val session = remember(context) { PlayerSession.getInstance(context) }
    val music by session.music.collectAsState()
    // 仅投影低频播放速度与音频形态，避免播放进度刷新持续重组整个音乐设置页。
    val speedStateFlow = remember(session) {
        session.state
            .map { MusicSettingsSpeedState(it.presentation, it.hasMedia, it.speed) }
            .distinctUntilChanged()
    }
    val speedState by speedStateFlow.collectAsState(
        initial = MusicSettingsSpeedState(
            session.state.value.presentation,
            session.state.value.hasMedia,
            session.state.value.speed,
        ),
    )
    var selection by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    var desktopLyrics by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    val editable = workspace.canEdit && !workspace.importing
    fun choose(title: String, current: String, values: List<Pair<String, String>>, action: (String) -> Unit) {
        selection = KiyoriSettingsSelection(title, values.firstOrNull { it.first == current }?.second ?: current,
            values.map { (id, label) -> KiyoriSettingsSelectionOption(label, selected = current == id, onSelect = { action(id) }) })
    }
    val qualities = listOf("128k" to "标准 · 128k", "320k" to "高品质 · 320k", "flac" to "无损 · FLAC",
        "flac24bit" to "24 bit · FLAC", "hires" to "Hi-Res", "atmos" to "杜比全景声",
        "atmos_plus" to "臻品全景声", "master" to "母带 · Master")
    val goBack = { if (desktopLyrics) desktopLyrics = false else onBack() }
    val rootScroll = rememberLazyListState()
    val lyricScroll = rememberLazyListState()
    BackHandler(onBack = goBack)
    KiyoriCollapsingSettingsPage(title = if (desktopLyrics) "桌面歌词" else "音乐播放器", onBack = goBack,
        listState = if (desktopLyrics) lyricScroll else rootScroll) {
        if (!workspace.loaded) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        workspace.error?.let { message -> item {
            Text(message, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.error)
        } }
        if (!desktopLyrics) {
            item { MusicSourceSettings(workspace) }
            item { KiyoriSettingsGroupSection("本地音乐资料", "播放本地文件，在线资料只补全缺失的封面与歌词。") {
                KiyoriSettingsRow("自动匹配在线歌曲", "按歌名、歌手和时长核对；有歧义时手动选择", KiyoriSettingsRowKind.TOGGLE,
                    icon = Icons.Outlined.AutoAwesome, iconTone = KiyoriSemanticTone.PURPLE,
                    checked = workspace.flag("local.autoMatch"), enabled = editable) { workspace.setting("local.autoMatch", !workspace.flag("local.autoMatch")) }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("资料匹配平台", "不改变音频文件或播放音源", KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.CloudQueue, iconTone = KiyoriSemanticTone.BLUE,
                    value = MUSIC_PLATFORMS[workspace.text("local.platform", "wy")], enabled = editable) {
                    choose("资料匹配平台", workspace.text("local.platform", "wy"), MUSIC_PLATFORMS.toList()) { workspace.setting("local.platform", it) }
                }
            } }
            item { KiyoriSettingsGroupSection("播放", "音质需要平台和音源共同支持；不自动切换音质") {
                KiyoriSettingsRow("播放音质", "用于下一次获取播放地址", KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.HighQuality, iconTone = KiyoriSemanticTone.PINK,
                    value = qualities.firstOrNull { it.first == workspace.text("player.quality", "320k") }?.second ?: workspace.text("player.quality", "320k"), enabled = editable) {
                    choose("播放音质", workspace.text("player.quality", "320k"), qualities) { workspace.setting("player.quality", it) }
                }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("播放模式", "控制队列结束和下一首的行为", KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.Repeat, iconTone = KiyoriSemanticTone.GREEN,
                    value = music.repeat.label()) {
                    choose("播放模式", music.repeat.name, MusicRepeatMode.entries.map { it.name to it.label() }) { session.setMusicRepeat(MusicRepeatMode.valueOf(it)) }
                }
                KiyoriSettingsDivider()
                MusicSettingsSlider("音量", music.volume.toFloat(), 0f..1f, label = { "${(it * 100).toInt()}%" }) { session.setMusicVolume(it.toDouble()) }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("播放速度", "仅调整当前正在播放的音乐", KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.Speed, iconTone = KiyoriSemanticTone.CYAN,
                    value = if (speedState.presentation == PlayerPresentation.AUDIO_ONLY) "${speedState.speed}×" else "未在播放音乐",
                    enabled = speedState.presentation == PlayerPresentation.AUDIO_ONLY && speedState.hasMedia && !music.resolving) {
                    choose("播放速度", speedState.speed.toString(), listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0).map { it.toString() to "${it}×" }) { session.setSpeed(it.toDouble()) }
                }
            } }
            item { KiyoriSettingsGroupSection("歌曲详情与歌词", "左右滑动切换封面和歌词；点击带时间的歌词可跳转播放") {
                MusicSettingsToggle("沉浸氛围背景", "在歌曲详情页展示柔和的主题氛围光晕", workspace, "detail.ambient", true, icon = Icons.Outlined.AutoAwesome, iconTone = KiyoriSemanticTone.PURPLE)
                MusicSettingsToggle("封面旋转（唱片模式）", "开启显示圆形旋转唱片；关闭展示圆角艺术大封面", workspace, "detail.spin", icon = Icons.Outlined.Album, iconTone = KiyoriSemanticTone.PINK)
                MusicSettingsToggle("显示歌词翻译", "歌曲提供翻译时显示在原文下方", workspace, "lyric.translation", icon = Icons.Outlined.Translate, iconTone = KiyoriSemanticTone.BLUE)
                MusicSettingsToggle("显示歌词罗马音 / 音译", "网易云等平台提供音译歌词时显示在原文下方", workspace, "lyric.romanized", false, icon = Icons.Outlined.GraphicEq, iconTone = KiyoriSemanticTone.PURPLE)
                KiyoriSettingsRow("歌词对齐方式", "歌曲页与播放器设置使用同一偏好", KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.AutoMirrored.Outlined.FormatAlignLeft, iconTone = KiyoriSemanticTone.CYAN,
                    value = when (workspace.text("lyric.align", if (workspace.flag("lyric.center")) "center" else "left")) { "right" -> "居右"; "center" -> "居中"; else -> "居左" }, enabled = editable) {
                    choose("歌词对齐方式", workspace.text("lyric.align", if (workspace.flag("lyric.center")) "center" else "left"), listOf("left" to "居左", "center" to "居中", "right" to "居右")) { workspace.setting("lyric.align", it) }
                }
                KiyoriSettingsDivider()
                MusicSettingsToggle("拖拽歌词调整进度", "拖动后使用定位线按钮跳转", workspace, "lyric.seek", icon = Icons.Outlined.Swipe, iconTone = KiyoriSemanticTone.GREEN)
                MusicSettingsToggle("保持屏幕常亮", "仅在前台查看歌词时生效", workspace, "lyric.keepAwake", icon = Icons.Outlined.LightMode, iconTone = KiyoriSemanticTone.ORANGE)
                MusicSettingsSlider("歌词字号", workspace.number("lyric.size", 18.0).toFloat(), 10f..36f,
                    enabled = editable, label = { "${it.toInt()} sp" }) { workspace.setting("lyric.size", it.toInt()) }
                KiyoriSettingsDivider()
                MusicSettingsSlider("歌词时间偏移", workspace.number("lyric.offset", 0.0).toFloat(), -10f..10f,
                    enabled = editable, label = { "%.1f 秒".format(it) }) { workspace.setting("lyric.offset", (it * 10).toInt() / 10.0) }
            } }
            item {
                KiyoriSettingsGroupSection("桌面歌词", "悬浮窗歌词的文字大小、颜色、锁定与屏幕位置") {
                    KiyoriSettingsRow("桌面歌词样式与位置", "悬浮窗、文字样式与窗口布局", KiyoriSettingsRowKind.NAVIGATION,
                        icon = Icons.Outlined.PictureInPictureAlt, iconTone = KiyoriSemanticTone.PURPLE,
                        enabled = editable) { desktopLyrics = true }
                }
            }
            item { KiyoriSettingsGroupSection("歌曲列表", "调整歌曲点击行为和列表中显示的信息") {
                MusicSettingsToggle("点击歌曲播放整个列表", "关闭后只播放选中的歌曲；队列最多 2000 首", workspace, "list.clickPlayList", false, icon = Icons.AutoMirrored.Outlined.PlaylistPlay, iconTone = KiyoriSemanticTone.BLUE)
                MusicSettingsToggle("显示歌曲封面", "在列表左侧显示专辑图片", workspace, "list.cover", icon = Icons.Outlined.Image, iconTone = KiyoriSemanticTone.PINK)
                MusicSettingsToggle("显示歌曲来源", "显示歌曲所属平台", workspace, "list.source", icon = Icons.Outlined.GraphicEq, iconTone = KiyoriSemanticTone.CYAN)
                MusicSettingsToggle("显示专辑名称", "在歌手旁显示专辑", workspace, "list.album", icon = Icons.Outlined.Album, iconTone = KiyoriSemanticTone.PURPLE)
                MusicSettingsToggle("显示歌曲时长", "歌曲提供时长时显示", workspace, "list.duration", divider = false, icon = Icons.Outlined.Schedule, iconTone = KiyoriSemanticTone.GREEN)
            } }
            item { KiyoriSettingsGroupSection("搜索与历史", "设置默认搜索音源；记录仅保存在本机，清除不删除文件或收藏") {
                KiyoriSettingsRow("默认搜索音源", "打开在线搜索与 AI 音乐搜索时默认使用的音乐平台", KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.CloudQueue, iconTone = KiyoriSemanticTone.PURPLE,
                    value = MUSIC_SEARCH_SOURCES[workspace.defaultSearchPlatform()] ?: "聚合搜索",
                    enabled = editable) {
                    choose(
                        "默认搜索音源",
                        workspace.defaultSearchPlatform(),
                        MUSIC_SEARCH_SOURCES.toList(),
                    ) { workspace.setDefaultSearchPlatform(it) }
                }
                KiyoriSettingsDivider()
                MusicSettingsToggle("显示搜索历史", "开启后保存最近的搜索词", workspace, "search.history", icon = Icons.Outlined.Search, iconTone = KiyoriSemanticTone.BLUE)
                KiyoriSettingsRow("清空搜索历史", "移除 ${workspace.searches.size} 条搜索记录", KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.DeleteOutline, iconTone = KiyoriSemanticTone.RED,
                    value = "${workspace.searches.size} 条",
                    enabled = editable && workspace.searches.isNotEmpty()) { confirmation = "清空搜索历史" }
                KiyoriSettingsDivider()
                KiyoriSettingsRow("清空播放历史", "移除 ${workspace.history.size} 条播放记录", KiyoriSettingsRowKind.NAVIGATION,
                    icon = Icons.Outlined.History, iconTone = KiyoriSemanticTone.RED,
                    value = "${workspace.history.size} 条",
                    enabled = editable && workspace.history.isNotEmpty()) { confirmation = "清空播放历史" }
            } }
            item { MusicDownloadSettings(workspace) }
            item { MusicBackupSettings(workspace) }
        } else item { MusicDesktopLyricSettings(workspace) }
    }
    selection?.let { value -> KiyoriSettingsSelectionSheet(value, onDismiss = { selection = null }, onSelect = { it.onSelect() }) }
    confirmation?.let { action -> KiyoriAlertDialog(onDismissRequest = { confirmation = null }, title = { Text("$action？") },
        text = { Text("清除后无法撤销，音乐文件和收藏会保留。") },
        confirmButton = { TextButton(enabled = editable, onClick = {
            if (action == "清空搜索历史") workspace.clearSearches() else workspace.clearHistory()
            confirmation = null
        }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("清除") } }, dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } }) }

}

@Composable
private fun MusicSettingsToggle(
    title: String,
    description: String,
    workspace: MusicWorkspace,
    key: String,
    default: Boolean = true,
    divider: Boolean = true,
    icon: ImageVector? = null,
    iconTone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
) {
    KiyoriSettingsRow(
        title = title,
        description = description,
        kind = KiyoriSettingsRowKind.TOGGLE,
        icon = icon,
        iconTone = iconTone,
        checked = workspace.flag(key, default),
        enabled = workspace.canEdit && !workspace.importing,
    ) {
        workspace.setting(key, !workspace.flag(key, default))
    }
    if (divider) KiyoriSettingsDivider()
}

@Composable
internal fun MusicSettingsSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true,
    label: (Float) -> String,
    onValue: (Float) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    var draft by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(enabled) { if (!enabled) draft = null }
    val shown = draft ?: value.coerceIn(range)
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = colors.primaryText,
            )
            Surface(
                shape = KiyoriUiShapes.small,
                color = colors.accent.copy(alpha = 0.12f),
            ) {
                Text(
                    text = label(shown),
                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        KiyoriSlider(
            value = shown,
            onValueChange = { draft = it },
            valueRange = range,
            enabled = enabled,
            accentColor = colors.accent,
            onValueChangeFinished = { draft?.let(onValue); draft = null },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
