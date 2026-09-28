package com.ai.assistance.operit.ui.features.toolbox

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.ui.main.shell.*
import com.kiyori.design.theme.KiyoriSettingsTheme
import kotlinx.coroutines.*

@Composable
internal fun MusicSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val workspace = remember(context) { MusicWorkspace.getInstance(context) }
    MusicSettingsContent(workspace, onBack)
}

/** 两种入口都绘制完整的不透明表面，标题、安全区及弹层由同一个设置组件负责。 */
@Composable
internal fun MusicSettingsContent(workspace: MusicWorkspace, onBack: () -> Unit, modifier: Modifier = Modifier) {
    KiyoriSettingsTheme {
        Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            MusicSettingsBody(workspace, onBack)
        }
    }
}

@Composable
private fun MusicSettingsBody(workspace: MusicWorkspace, onBack: () -> Unit) {
    val context = LocalContext.current
    val session = remember(context) { PlayerSession.getInstance(context) }
    val music by session.music.collectAsState()
    val state by session.state.collectAsState()
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    val editable = workspace.canEdit && !working && !workspace.importing
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            working = true; error = null
            try {
                val content = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytesBounded(256 * 1024).toString(Charsets.UTF_8) }
                        ?: error("文件不可读")
                }
                workspace.importSource(content)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = musicSourceImportError(failure) }
            finally { working = false }
        }
    }
    fun choose(title: String, current: String, values: List<Pair<String, String>>, action: (String) -> Unit) {
        selection = KiyoriSettingsSelection(title, values.firstOrNull { it.first == current }?.second ?: current,
            values.map { (id, label) -> KiyoriSettingsSelectionOption(label, selected = current == id, onSelect = { action(id) }) })
    }
    val qualities = listOf("128k" to "标准 · 128k", "320k" to "高品质 · 320k", "flac" to "无损 · FLAC",
        "flac24bit" to "24 bit · FLAC", "hires" to "Hi-Res", "atmos" to "杜比全景声",
        "atmos_plus" to "臻品全景声", "master" to "母带 · Master")
    BackHandler(onBack = onBack)
    KiyoriCollapsingSettingsPage(title = "音乐播放器", onBack = onBack) {
        if (!workspace.loaded || working) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        (error ?: workspace.error ?: workspace.notice)?.let { message -> item {
            Text(message, Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                color = if (error != null || workspace.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        } }
        item { KiyoriSettingsGroupSection("音源", "在线歌曲通过你导入并启用的 LX 音源获取播放地址") {
            KiyoriSettingsRow("自定义音源", workspace.sourceName.ifBlank { "尚未导入音源" }, KiyoriSettingsRowKind.TOGGLE,
                checked = workspace.sourceEnabled, enabled = editable && workspace.sourceName.isNotBlank()) { workspace.enableSource(!workspace.sourceEnabled) }
            if (workspace.sourceName.isNotBlank()) {
                val supported = MUSIC_PLATFORMS.mapNotNull { (id, name) ->
                    workspace.sourceCapabilities.optJSONObject(id)?.let { source ->
                        val qualities = source.optJSONArray("qualitys")
                        name + "：" + (if (qualities == null) "未声明音质" else (0 until qualities.length()).joinToString(" / ") { qualities.optString(it) })
                    }
                }.joinToString("\n")
                Text(supported, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            KiyoriSettingsDivider()
            KiyoriSettingsRow("在线导入", "使用 HTTPS 脚本链接；导入后需手动启用", KiyoriSettingsRowKind.NAVIGATION, enabled = editable) { error = null; url = "" }
            KiyoriSettingsDivider()
            KiyoriSettingsRow("本地导入", "选择 LX 音源脚本，最大 256 KiB", KiyoriSettingsRowKind.NAVIGATION, enabled = editable) { picker.launch(arrayOf("*/*")) }
            KiyoriSettingsDivider()
            KiyoriSettingsRow("移除音源", "移除本机保存的脚本和启用状态", KiyoriSettingsRowKind.NAVIGATION, enabled = editable && workspace.sourceName.isNotBlank()) { confirmation = "移除音源" }
        } }
        item { KiyoriSettingsGroupSection("播放", "音质需要平台和音源共同支持；不自动切换音质") {
            KiyoriSettingsRow("播放音质", "用于下一次获取播放地址", KiyoriSettingsRowKind.NAVIGATION, value = workspace.text("player.quality", "320k"), enabled = editable) {
                choose("播放音质", workspace.text("player.quality", "320k"), qualities) { workspace.setting("player.quality", it) }
            }
            KiyoriSettingsDivider()
            KiyoriSettingsRow("播放模式", "控制队列结束和下一首的行为", KiyoriSettingsRowKind.NAVIGATION, value = music.repeat.label()) {
                choose("播放模式", music.repeat.name, MusicRepeatMode.entries.map { it.name to it.label() }) { session.setMusicRepeat(MusicRepeatMode.valueOf(it)) }
            }
            KiyoriSettingsDivider()
            MusicSettingsSlider("音量", music.volume.toFloat(), 0f..1f, label = { "${(it * 100).toInt()}%" }) { session.setMusicVolume(it.toDouble()) }
            KiyoriSettingsDivider()
            KiyoriSettingsRow("播放速度", "仅调整当前正在播放的音乐", KiyoriSettingsRowKind.NAVIGATION,
                value = if (state.presentation == PlayerPresentation.AUDIO_ONLY) "${state.speed}×" else "未在播放音乐",
                enabled = state.presentation == PlayerPresentation.AUDIO_ONLY && state.hasMedia && !music.resolving) {
                choose("播放速度", state.speed.toString(), listOf(0.5, 0.75, 1.0, 1.25, 1.5, 2.0).map { it.toString() to "${it}×" }) { session.setSpeed(it.toDouble()) }
            }
        } }
        item { KiyoriSettingsGroupSection("歌曲详情与歌词", "左右滑动切换封面和歌词；点击带时间的歌词可跳转播放") {
            MusicSettingsToggle("封面旋转", "播放时旋转专辑封面", workspace, "detail.spin")
            MusicSettingsToggle("显示歌词翻译", "歌曲提供翻译时显示在原文下方", workspace, "lyric.translation")
            MusicSettingsToggle("歌词居中", "关闭后按左侧对齐", workspace, "lyric.center")
            MusicSettingsToggle("保持屏幕常亮", "仅在前台查看歌词时生效", workspace, "lyric.keepAwake")
            MusicSettingsSlider("歌词字号", workspace.number("lyric.size", 20.0).toFloat(), 14f..36f,
                enabled = editable, label = { "${it.toInt()} sp" }) { workspace.setting("lyric.size", it.toInt()) }
            KiyoriSettingsDivider()
            MusicSettingsSlider("歌词时间偏移", workspace.number("lyric.offset", 0.0).toFloat(), -10f..10f,
                enabled = editable, label = { "%.1f 秒".format(it) }) { workspace.setting("lyric.offset", (it * 10).toInt() / 10.0) }
        } }
        item { KiyoriSettingsGroupSection("歌曲列表", "调整歌曲点击行为和列表中显示的信息") {
            MusicSettingsToggle("点击歌曲播放整个列表", "关闭后只播放选中的歌曲；队列最多 2000 首", workspace, "list.clickPlayList", false)
            MusicSettingsToggle("显示歌曲封面", "在列表左侧显示专辑图片", workspace, "list.cover")
            MusicSettingsToggle("显示歌曲来源", "显示歌曲所属平台", workspace, "list.source")
            MusicSettingsToggle("显示专辑名称", "在歌手旁显示专辑", workspace, "list.album")
            MusicSettingsToggle("显示歌曲时长", "歌曲提供时长时显示", workspace, "list.duration", divider = false)
        } }
        item { KiyoriSettingsGroupSection("搜索与历史", "记录仅保存在本机；清除记录不删除文件或收藏") {
            MusicSettingsToggle("显示搜索历史", "开启后保存最近的搜索词", workspace, "search.history")
            KiyoriSettingsRow("清空搜索历史", "移除 ${workspace.searches.size} 条搜索记录", KiyoriSettingsRowKind.NAVIGATION,
                enabled = editable && workspace.searches.isNotEmpty()) { confirmation = "清空搜索历史" }
            KiyoriSettingsDivider()
            KiyoriSettingsRow("清空播放历史", "移除 ${workspace.history.size} 条播放记录", KiyoriSettingsRowKind.NAVIGATION,
                enabled = editable && workspace.history.isNotEmpty()) { confirmation = "清空播放历史" }
        } }
        item { KiyoriSettingsGroupSection("下载", "保存目录与网络限制沿用应用下载设置；在音乐侧栏查看任务") {
            KiyoriSettingsRow("下载音质", "仅下载所选音质", KiyoriSettingsRowKind.NAVIGATION,
                value = workspace.text("download.quality", workspace.text("player.quality", "320k")), enabled = editable) {
                choose("下载音质", workspace.text("download.quality", workspace.text("player.quality", "320k")), qualities) { workspace.setting("download.quality", it) }
            }
            KiyoriSettingsDivider()
            MusicSettingsToggle("同时下载 LRC 歌词", "音乐和歌词分别显示下载结果", workspace, "download.lyric", false)
            KiyoriSettingsRow("文件命名", "影响之后新增的下载任务", KiyoriSettingsRowKind.NAVIGATION,
                value = if (workspace.text("download.name", "title-artist") == "artist-title") "歌手 - 歌名" else "歌名 - 歌手", enabled = editable) {
                choose("文件命名", workspace.text("download.name", "title-artist"), listOf("title-artist" to "歌名 - 歌手", "artist-title" to "歌手 - 歌名")) { workspace.setting("download.name", it) }
            }
        } }
        item { MusicBackupSettings(workspace) }
        item { Spacer(Modifier.navigationBarsPadding().height(12.dp)) }
    }
    selection?.let { value -> KiyoriSettingsSelectionSheet(value, onDismiss = { selection = null }, onSelect = { it.onSelect() }) }
    confirmation?.let { action -> AlertDialog(onDismissRequest = { confirmation = null }, title = { Text("$action？") },
        text = { Text(if (action == "移除音源") "之后播放在线歌曲需要重新导入音源。收藏和列表会保留。" else "清除后无法撤销，音乐文件和收藏会保留。") },
        confirmButton = { TextButton(enabled = editable, onClick = {
            when (action) { "移除音源" -> workspace.removeSource(); "清空搜索历史" -> workspace.clearSearches(); else -> workspace.clearHistory() }
            confirmation = null
        }) { Text("确认") } }, dismissButton = { TextButton(onClick = { confirmation = null }) { Text("取消") } }) }
    url?.let { input -> AlertDialog(onDismissRequest = { if (!working) url = null }, title = { Text("在线导入 LX 音源") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("输入 HTTPS 脚本链接。链接可能包含密钥，仅用于此次获取。")
            OutlinedTextField(input, { url = it }, Modifier.fillMaxWidth(), label = { Text("音源链接") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !working)
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(enabled = !working && input.isNotBlank(), onClick = { scope.launch {
        working = true; error = null
        try { workspace.importSourceUrl(input); url = null }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = musicSourceImportError(failure) }
        finally { working = false }
    } }) { Text(if (working) "正在导入" else "导入") } }, dismissButton = { TextButton(enabled = !working, onClick = { url = null }) { Text("取消") } }) }
}

@Composable
private fun MusicSettingsToggle(title: String, description: String, workspace: MusicWorkspace, key: String,
    default: Boolean = true, divider: Boolean = true) {
    KiyoriSettingsRow(title, description, KiyoriSettingsRowKind.TOGGLE, checked = workspace.flag(key, default), enabled = workspace.canEdit) {
        workspace.setting(key, !workspace.flag(key, default))
    }
    if (divider) KiyoriSettingsDivider()
}

@Composable
private fun MusicSettingsSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>,
    enabled: Boolean = true, label: (Float) -> String, onValue: (Float) -> Unit) {
    var draft by remember(value) { mutableStateOf<Float?>(null) }
    val shown = draft ?: value.coerceIn(range)
    Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
        Text("$title · ${label(shown)}", style = MaterialTheme.typography.titleSmall)
        Slider(shown, { draft = it }, valueRange = range, enabled = enabled,
            onValueChangeFinished = { draft?.let(onValue); draft = null })
    }
}
