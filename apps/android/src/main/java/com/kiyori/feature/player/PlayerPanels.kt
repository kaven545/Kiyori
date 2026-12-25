package com.kiyori.feature.player

import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Comment
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.Anime4KMode
import com.kiyori.runtime.player.PlayerDecoderBackend
import com.kiyori.runtime.player.PlayerOnlineSubtitle
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSessionState
import com.kiyori.runtime.player.PlayerSettings
import com.kiyori.runtime.player.PlayerSettingsStore
import com.kiyori.runtime.player.PlayerVideoFitMode
import com.kiyori.runtime.player.playerDownloadUnavailableReason
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

internal enum class PlayerPanel(val title: String) {
    SUBTITLE("字幕"), DANMAKU("弹幕"), AUDIO("音轨与声音"), MORE("播放工具"), QUALITY("画质"),
    QUEUE("选集"), CHAPTERS("章节"), SUBTITLE_STYLE("字幕样式"), DANMAKU_STYLE("弹幕样式"), VIDEO_COLOR("画面调色"), CONTROLS("界面与播放"), DOWNLOAD("下载视频"),
    ANIME4K("超分画质"), FRAME_INTERPOLATION("GPU 光流插帧"), SPEED("播放速度"), CUSTOM_SPEED("自定义倍速"), SYNCPLAY("Syncplay 一起看"), ANIME_COMMENTS("分集资料与评论"), ANIME_CAST("远程投屏")
}

/** 一次只有一个面板；子页复用同一容器，Back 先回面板首页。 */
@Composable
internal fun PlayerPanelHost(initial: PlayerPanel, session: PlayerSession, state: PlayerSessionState,
    settings: PlayerSettings, store: PlayerSettingsStore, onDismiss: () -> Unit, onLog: () -> Unit, onDownload: () -> Unit = {}) {
    var page by remember(initial, state.request?.requestId) { mutableStateOf(initial) }
    var pickerRequest by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerKind by rememberSaveable { mutableStateOf("") }
    var importError by remember(state.request?.requestId) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = pickerRequest
        if (uri != null && id != null) {
            if (session.state.value.request?.requestId != id) importError = "视频已切换，请为当前视频重新选择文件"
            else try {
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: "外部文件"
                if (pickerKind == "danmaku") session.companions.importFile(id, uri, name)
                else session.addExternalTrack(id, uri.toString(), name, pickerKind == "subtitle")
            } catch (_: Exception) { importError = "文件读取失败，请重新选择可访问的文件" }
        }
        pickerRequest = null
    }
    fun choose(kind: String) {
        pickerRequest = state.request?.requestId
        pickerKind = kind
        importError = null
        picker.launch(if (kind == "audio") arrayOf("audio/*", "video/*", "application/octet-stream") else arrayOf("*/*"))
    }
    PlayerPanelFrame(page.title, onBack = if (page != initial) ({ page = initial }) else null, onDismiss = onDismiss) {
        if(page == PlayerPanel.ANIME_COMMENTS) com.kiyori.integration.ai.AnimeEpisodePanel()
        else if (page == PlayerPanel.QUEUE || page == PlayerPanel.CHAPTERS) {
            PlayerQueuePanel(session, state, page == PlayerPanel.CHAPTERS, onDismiss)
        } else Column(Modifier.fillMaxSize().verticalScroll(key(page) { rememberScrollState() }).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (importError ?: state.companionError)?.let { PlayerPanelNotice(it, true) }
            if (state.companionLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            when (page) {
                PlayerPanel.QUALITY -> {
                    val request = state.request
                    request?.qualityOptions?.forEach { quality ->
                        PlayerPanelAction(quality.label, if (state.companionLoading) "正在切换画质" else "保持当前播放位置", Icons.Outlined.HighQuality,
                            selected = request.selectedQuality == quality.id, enabled = !state.companionLoading && !state.loading && !state.seeking) {
                            session.switchQuality(quality.id); onDismiss()
                        }
                    }
                }
                PlayerPanel.SYNCPLAY -> com.kiyori.integration.ai.AnimeSyncplayPanel()
                PlayerPanel.ANIME_CAST -> com.kiyori.integration.ai.AnimeCastPanel()
                PlayerPanel.ANIME4K -> {
                    val activeSr = state.anime4KMode
                    val srInfo = formatAnime4KMode(activeSr)
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = if (activeSr == Anime4KMode.OFF) "原始画质直通" else "GPU 超分 · ${formatAnime4KControlMode(activeSr)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (state.frameInterpolation.enabled) {
                                    Text(
                                        text = "+插帧协同 ${state.frameInterpolation.multiplier.shortLabel}",
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            Text(
                                text =
                                    if (activeSr == Anime4KMode.OFF) {
                                        "未加载着色器 · 切换即热生效，可与 VFI v3 光流插帧协同运行"
                                    } else {
                                        "${srInfo.first} · 已加载 ${activeSr.shaderFiles.size} 阶段着色器"
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (state.decoderBackend == PlayerDecoderBackend.SOFTWARE && activeSr != Anime4KMode.OFF) {
                        PlayerSoftwareDecoderAdvisoryCard(
                            onSwitchToHardwareCopy = { store.setDecoderBackend(PlayerDecoderBackend.MEDIACODEC_COPY) },
                        )
                    }
                    PlayerPanelAction(
                        title = formatAnime4KMode(Anime4KMode.OFF).first,
                        description = formatAnime4KMode(Anime4KMode.OFF).second,
                        icon = Icons.Outlined.VisibilityOff,
                        selected = activeSr == Anime4KMode.OFF,
                    ) { session.setAnime4KMode(Anime4KMode.OFF) }
                    PlayerSectionLabel("旗舰推荐 · 动漫与真人", "针对骁龙 8 系高刷旗舰 GPU 深度调校，覆盖番剧与实拍电影")
                    Anime4KMode.flagshipPresets.forEach { mode ->
                        val description = formatAnime4KMode(mode)
                        val icon =
                            when (mode) {
                                Anime4KMode.ANIME_ULTRA -> Icons.Outlined.AutoAwesome
                                Anime4KMode.ANIME_DENOISE_ULTRA -> Icons.Outlined.AutoFixHigh
                                Anime4KMode.REAL_FSR -> Icons.Outlined.Hd
                                Anime4KMode.REAL_CINEMA -> Icons.Outlined.MovieFilter
                                else -> Icons.Outlined.Tune
                            }
                        PlayerPanelAction(description.first, description.second, icon, selected = mode == activeSr) {
                            session.setAnime4KMode(mode)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PlayerSectionLabel("Anime4K 经典档位", "原版 Anime4K v3/v4 六档着色器组合（仅推荐用于动漫）")
                    Anime4KMode.classicAnime4KPresets.forEach { mode ->
                        val description = formatAnime4KMode(mode)
                        PlayerPanelAction(description.first, description.second, Icons.Outlined.AutoAwesome, selected = mode == activeSr) {
                            session.setAnime4KMode(mode)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    PlayerPanelToggle(
                        title = "新视频自动保持超分模式",
                        description = "开启后切换剧集或打开新视频时沿用当前超分方案",
                        checked = settings.rememberAnime4KMode,
                    ) { remember ->
                        store.setRememberAnime4KMode(remember, syncMode = if (remember) activeSr else null)
                    }
                    PlayerPanelAction(
                        title = "GPU 光流插帧（可同时开启）",
                        description =
                            if (state.frameInterpolation.enabled) {
                                "已并行开启：${state.frameInterpolation.mode.displayName} · ${state.frameInterpolation.multiplier.shortLabel} · 点击调整"
                            } else {
                                "支持 2×–5× 与智能满帧（24→120fps），可与全部超分方案并行"
                            },
                        icon = Icons.Outlined.Speed,
                        selected = state.frameInterpolation.enabled,
                    ) { page = PlayerPanel.FRAME_INTERPOLATION }
                }
                PlayerPanel.FRAME_INTERPOLATION ->
                    PlayerFrameInterpolationPanelContent(
                        session = session,
                        state = state,
                        settings = settings,
                        store = store,
                        onOpenAnime4K = { page = PlayerPanel.ANIME4K },
                    )
                PlayerPanel.SPEED -> PlayerSpeedChoices(state.speed, { session.setSpeed(it); onDismiss() }, { page = PlayerPanel.CUSTOM_SPEED })
                PlayerPanel.CUSTOM_SPEED -> PlayerCustomSpeedContent(state.speed) { speed ->
                    if (speed == 0.0) session.setPaused(true) else session.setSpeed(speed)
                    onDismiss()
                }
                PlayerPanel.DOWNLOAD -> {
                    PlayerSectionLabel("当前视频", state.request?.title.orEmpty())
                    val unavailable = playerDownloadUnavailableReason(state.request)
                    if (unavailable != null) PlayerPanelNotice(unavailable)
                    else {
                        PlayerPanelNotice(if (settings.videoDownloadDirectoryName.isBlank()) "保存位置跟随文件下载器设置" else "保存到：${settings.videoDownloadDirectoryName}")
                        if (state.request?.externalAudioUri != null) PlayerPanelNotice("下载当前画质的视频和音轨，由内置下载器合并为 MP4。")
                        Button(onClick = { onDownload(); onDismiss() }, modifier = Modifier.fillMaxWidth(), enabled = !state.loading) {
                            Icon(Icons.Outlined.Download, null, Modifier.size(18.dp), tint = Color.White); Spacer(Modifier.width(6.dp)); Text("开始下载")
                        }
                    }
                }
                PlayerPanel.SUBTITLE, PlayerPanel.AUDIO -> {
                    val subtitle = page == PlayerPanel.SUBTITLE
                    val tracks = if (subtitle) state.subtitleTracks else state.audioTracks
                    val selected = if (subtitle) state.selectedSubtitleTrackId else state.selectedAudioTrackId
                    PlayerSectionLabel(if (subtitle) "当前字幕" else "当前音轨", "${tracks.size} 条可用轨道")
                    if (tracks.isEmpty()) PlayerPanelNotice(if (subtitle) "视频没有内嵌字幕，可导入 SRT、ASS、SSA、VTT 等字幕文件。" else "视频没有可用音轨，可导入外部音频。")
                    tracks.forEach { track ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PlayerPanelAction(track.title, listOfNotNull(track.language, track.codec, if (track.external) "外挂" else null).joinToString(" · "),
                                if (subtitle) Icons.Outlined.Subtitles else Icons.Outlined.Audiotrack,
                                selected = track.id == selected, modifier = Modifier.weight(1f)) {
                                if (subtitle) session.setSubtitleTrack(track.id) else session.setAudioTrack(track.id)
                            }
                            if (track.external) IconButton(onClick = { session.removeExternalTrack(track, subtitle) }) {
                                Icon(Icons.Outlined.DeleteOutline, "移除 ${track.title}")
                            }
                        }
                    }
                    OutlinedButton({ if (subtitle) session.setSubtitleTrack(null) else session.setAudioTrack(-1) }, Modifier.fillMaxWidth(), enabled = selected != null && selected != -1) {
                        Text(if (subtitle) "关闭字幕" else "关闭音轨")
                    }
                    OutlinedButton(onClick = { choose(if (subtitle) "subtitle" else "audio") }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.FileOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(if (subtitle) "导入外部字幕" else "导入外部音轨")
                    }
                    HorizontalDivider()
                    PlayerDelayControl(if (subtitle) state.subtitleDelaySeconds else state.audioDelaySeconds, if (subtitle) 600.0 else 30.0) { session.setTrackDelay(it, subtitle) }
                    if (subtitle) {
                        PlayerOnlineSubtitles(session, state)
                        var subtitleUrl by remember(state.request?.requestId) { mutableStateOf("") }
                        KiyoriOutlinedTextField(subtitleUrl, { subtitleUrl = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("HTTPS 字幕链接") })
                        OutlinedButton({
                            val url = subtitleUrl.trim()
                            state.request?.requestId?.let { id -> session.loadOnlineSubtitle(id,
                                PlayerOnlineSubtitle("网络字幕", "") { session.companions.subtitleText(url) }) }
                        }, Modifier.fillMaxWidth(), enabled = subtitleUrl.trim().startsWith("https://") && !state.companionLoading) { Text("加载网络字幕") }
                        PlayerPanelAction("字幕样式", "大小、位置、颜色与内嵌样式", Icons.Outlined.TextFields) { page = PlayerPanel.SUBTITLE_STYLE }
                        PlayerPanelToggle("优先中文字幕", "下一个视频优先选择中文轨道", settings.subtitleStyle.preferChinese) { store.setSubtitleStyle(settings.subtitleStyle.copy(preferChinese = it)) }
                    } else PlayerAudioSettings(settings, store)
                }
                PlayerPanel.DANMAKU -> {
                    val companion by session.companions.state.collectAsState()
                    PlayerPanelToggle("显示弹幕", "与视频进度同步，暂停和拖动即时跟随", settings.danmaku.enabled) { store.setDanmaku(settings.danmaku.copy(enabled = it)) }
                    PlayerPanelNotice(if (companion.source.isBlank()) "尚未加载弹幕" else "${companion.source}\n${companion.entries.size} 条弹幕")
                    if (companion.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    companion.error?.let { PlayerPanelNotice(it, true) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ choose("danmaku") }, Modifier.weight(1f)) { Text("导入文件") }
                        OutlinedButton({ session.companions.clear() }, Modifier.weight(1f), enabled = companion.entries.isNotEmpty()) { Text("清除弹幕") }
                    }
                    if (state.request?.bilibiliCid != null) PlayerPanelAction("加载原声弹幕", "当前哔哩哔哩分集", Icons.Outlined.CloudDownload) { session.companions.loadBilibili() }
                    if(state.request?.animeSubjectId != null) PlayerPanelAction("重新加载番剧弹幕","按 Bangumi 条目与当前集数匹配弹弹Play",Icons.Outlined.CloudDownload) { session.companions.loadAnime(refresh = true) }
                    PlayerPanelAction("弹幕样式与过滤", "字号、透明度、区域、类型与屏蔽词", Icons.Outlined.Tune) { page = PlayerPanel.DANMAKU_STYLE }
                    PlayerDelayControl(companion.delaySeconds) { session.companions.setDelay(it) }
                    if(state.request?.source == PlayerMediaSource.ANIME) {
                        var text by remember { mutableStateOf("") }
                        var message by remember { mutableStateOf<String?>(null) }
                        KiyoriOutlinedTextField(text,{ if(it.length <= 100) text = it },Modifier.fillMaxWidth(),label = { Text("本地弹幕（不会上传服务）") })
                        Button({ try { session.companions.addLocal(text,state.positionSeconds); text = ""; message = null } catch(e: Exception) { message = e.message } },Modifier.fillMaxWidth(),enabled = text.isNotBlank()) { Text("显示本地弹幕") }
                        message?.let { PlayerPanelNotice(it,true) }
                    }
                    HorizontalDivider()
                    PlayerDanmakuNetwork(session, settings, store)
                }
                PlayerPanel.SUBTITLE_STYLE -> PlayerSubtitleSettings(settings, store)
                PlayerPanel.DANMAKU_STYLE -> PlayerDanmakuSettingsContent(settings, store)
                PlayerPanel.VIDEO_COLOR -> PlayerVideoColorSettingsContent(settings, store)
                PlayerPanel.CONTROLS -> PlayerControlSettingsContent(settings, store)
                PlayerPanel.MORE -> {
                    if(state.request?.source == PlayerMediaSource.ANIME) PlayerPanelAction("Syncplay 一起看", "加入房间同步番剧与聊天", Icons.Outlined.Groups) { page = PlayerPanel.SYNCPLAY }
                    if(state.request?.source == PlayerMediaSource.ANIME) {
                        PlayerPanelAction("分集资料与评论", "Bangumi 剧集简介、评论与回复", Icons.AutoMirrored.Outlined.Comment) { page = PlayerPanel.ANIME_COMMENTS }
                        PlayerPanelAction("远程投屏", "搜索同一局域网的 DLNA 播放设备", Icons.Outlined.Cast) { page = PlayerPanel.ANIME_CAST }
                        PlayerPanelAction("外部播放", "使用系统选择器打开当前媒体", Icons.AutoMirrored.Outlined.OpenInNew) {
                            try { com.kiyori.integration.ai.launchAnimeExternalPlayer(context,session); importError = null }
                            catch(e: Exception) { importError = e.message ?: "外部播放器打开失败" }
                        }
                    }
                    PlayerSectionLabel("播放导航", state.request?.title.orEmpty())
                    PlayerPanelAction("选集", "${state.queueSize} 项 · 当前第 ${state.queueIndex + 1} 项", Icons.AutoMirrored.Outlined.PlaylistPlay) { page = PlayerPanel.QUEUE }
                    PlayerPanelAction("章节", if (state.chapters.isEmpty()) "当前视频没有章节" else "${state.chapters.size} 个章节", Icons.Outlined.Bookmarks) { page = PlayerPanel.CHAPTERS }
                    PlayerSectionLabel("画面", "当前解码：${state.activeHardwareDecoder ?: "软件"}")
                    PlayerChoiceRow(PlayerVideoFitMode.entries.map { when (it) { PlayerVideoFitMode.FIT -> "适应"; PlayerVideoFitMode.CROP -> "填充"; PlayerVideoFitMode.STRETCH -> "拉伸" } to it }, state.videoFitMode, session::setVideoFitMode)
                    PlayerSectionLabel("解码方式", "选择后应用于当前播放")
                    PlayerChoiceRow(PlayerDecoderBackend.entries.map { (when (it) { PlayerDecoderBackend.SOFTWARE -> "软解"; PlayerDecoderBackend.MEDIACODEC -> "硬解"; else -> "硬解复制" }) to it }, settings.decoderBackend, store::setDecoderBackend)
                    PlayerSectionLabel("画质增强", "超分画质与 GPU 光流插帧均可热切换并同时开启")
                    PlayerPanelAction(
                        title = "超分画质",
                        description = formatAnime4KMode(state.anime4KMode).first,
                        icon = Icons.Outlined.AutoAwesome,
                        selected = state.anime4KMode != Anime4KMode.OFF,
                    ) { page = PlayerPanel.ANIME4K }
                    PlayerPanelAction(
                        title = "GPU 光流插帧",
                        description = formatInterpolationDiagnosticSummary(state),
                        icon = Icons.Outlined.Speed,
                        selected = state.frameInterpolation.enabled,
                    ) { page = PlayerPanel.FRAME_INTERPOLATION }
                    PlayerPanelAction(
                        title = "画面调色",
                        description = "${formatVideoColorSummary(settings.videoColor)} · 亮度 / 对比度 / 饱和度 / 伽马",
                        icon = Icons.Outlined.Palette,
                        selected = !settings.videoColor.isDefault,
                    ) { page = PlayerPanel.VIDEO_COLOR }
                    PlayerSectionLabel(
                        title = "逐帧步进与 A-B 循环",
                        detail =
                            when {
                                state.abLoopA != null && state.abLoopB != null ->
                                    "循环区间：${formatPlayerTime(state.abLoopA)} → ${formatPlayerTime(state.abLoopB)}"
                                state.abLoopA != null ->
                                    "已设起点 A：${formatPlayerTime(state.abLoopA)} · 请设定终点 B"
                                else -> "精确定格检查画质细节，或设定片段循环精听精看"
                            },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = { session.stepFrame(forward = false) },
                            enabled = !state.loading && state.durationSeconds > 0.0,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text("−1 帧", maxLines = 1) }
                        OutlinedButton(
                            onClick = { session.stepFrame(forward = true) },
                            enabled = !state.loading && state.durationSeconds > 0.0,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text("+1 帧", maxLines = 1) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = session::setAbLoopPointA,
                            enabled = !state.loading && state.durationSeconds > 0.0,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text(if (state.abLoopA != null) "重设 A" else "设 A 点", maxLines = 1) }
                        OutlinedButton(
                            onClick = session::setAbLoopPointB,
                            enabled = !state.loading && state.durationSeconds > 0.0 && state.positionSeconds > (state.abLoopA ?: 0.0) + 0.5,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text(if (state.abLoopB != null) "重设 B" else "设 B 点", maxLines = 1) }
                        if (state.abLoopA != null || state.abLoopB != null) {
                            TextButton(
                                onClick = session::clearAbLoop,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) { Text("清除", maxLines = 1) }
                        }
                    }
                    PlayerPanelToggle("自动连播", "自然结束后播放下一集", settings.autoPlayNext, store::setAutoPlayNext)
                    PlayerPanelToggle("重力旋转", "根据设备方向切换横竖屏", settings.followGravityRotation, store::setFollowGravityRotation)
                    PlayerPanelAction("界面与播放", "控制栏、隐藏时间、片头片尾", Icons.Outlined.Tune) { page = PlayerPanel.CONTROLS }
                    val deadline by session.sleepDeadline.collectAsState()
                    val remaining by produceState(0L, deadline) {
                        val target = deadline ?: return@produceState
                        while (true) {
                            value = ((target - android.os.SystemClock.elapsedRealtime() + 59_999) / 60_000).coerceAtLeast(0)
                            kotlinx.coroutines.delay(1_000)
                        }
                    }
                    PlayerSectionLabel("定时暂停", if (deadline == null) "未设置" else "约 $remaining 分钟后暂停")
                    PlayerChoiceRow(listOf("关闭" to 0, "15 分" to 15, "30 分" to 30, "60 分" to 60), if (deadline == null) 0 else -1) {
                        session.setSleepTimer(it.takeIf { minutes -> minutes > 0 })
                    }
                    PlayerPanelAction("播放诊断", "解码、网络、缓存与运行日志", Icons.Outlined.Info) { onDismiss(); onLog() }
                }
                else -> Unit
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PlayerOnlineSubtitles(session: PlayerSession, state: PlayerSessionState) {
    val request = state.request ?: return
    val loader = request.onlineSubtitles ?: return
    var tracks by remember(request.requestId) { mutableStateOf<List<PlayerOnlineSubtitle>>(emptyList()) }
    var loading by remember(request.requestId) { mutableStateOf(false) }
    var error by remember(request.requestId) { mutableStateOf<String?>(null) }
    var revision by remember(request.requestId) { mutableIntStateOf(0) }
    LaunchedEffect(request.requestId, revision) {
        loading = true
        try { tracks = loader(); error = null }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "在线字幕列表读取失败" }
        finally { loading = false }
    }
    PlayerSectionLabel("在线字幕", "来自当前视频提供方")
    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { PlayerPanelNotice(it, true); TextButton({ revision++ }) { Text("重试") } }
    if (!loading && error == null && tracks.isEmpty()) PlayerPanelNotice("当前分集没有在线字幕")
    tracks.forEach { subtitle ->
        PlayerPanelAction(subtitle.title, subtitle.language, Icons.Outlined.CloudDownload) {
            session.loadOnlineSubtitle(request.requestId, subtitle)
        }
    }
}

@Composable
internal fun PlayerPanelFrame(title: String, onBack: (() -> Unit)? = null, onDismiss: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    BackHandler { if (onBack != null) onBack() else onDismiss() }
    // 同窗口覆盖避免 Dialog 焦点切换改变沉浸式安全区，底层控制栏无需重新定位。
    PlayerCompactTheme(overlay = true) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.24f)).clickable(onClick = onDismiss)
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(8.dp)) {
            Surface(modifier = Modifier.align(if (landscape) Alignment.CenterEnd else Alignment.Center)
                .then(if (landscape) Modifier.width(maxWidth.times(0.42f).coerceIn(minOf(280.dp, maxWidth), minOf(360.dp, maxWidth))).fillMaxHeight()
                    else Modifier.width((maxWidth * 0.94f).coerceAtMost(360.dp)).height((maxHeight * 0.60f).coerceAtMost(520.dp)))
                .then(modifier)
                .semantics { paneTitle = title }
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {},
                shape = KiyoriUiShapes.card,
                color = PlayerPopupBackground, tonalElevation = 0.dp) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回上一级", tint = Color.White) }
                        Text(title, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭面板", tint = Color.White) }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.weight(1f)) { content() }
                }
            }
        }
    }
}

@Composable
internal fun PlayerSectionLabel(title: String, detail: String = "") {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PlayerPanelNotice(text: String, error: Boolean = false) {
    Surface(shape = KiyoriUiShapes.control, color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
        Text(text, Modifier.fillMaxWidth().padding(10.dp), style = MaterialTheme.typography.bodyMedium,
            color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PlayerPanelAction(title: String, description: String, icon: ImageVector, selected: Boolean = false,
    modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        modifier = modifier
            .fillMaxWidth()
            .kiyoriPressScale(interactionSource, enabled = enabled),
        shape = KiyoriUiShapes.control,
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            KiyoriSurfaceTokens.outlineWidth,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else PlayerPopupBorder,
        ),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (selected) MaterialTheme.colorScheme.primary else Color.White)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (selected) Icon(Icons.Outlined.Check, "已选择", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
internal fun PlayerPanelToggle(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(value = checked, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description.isNotBlank()) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        com.kiyori.ui.components.KiyoriSwitch(checked, onCheckedChange = null, modifier = Modifier.scale(0.86f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> PlayerChoiceRow(options: List<Pair<String, T>>, value: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (label, option) ->
            com.kiyori.ui.components.KiyoriCapsuleChip(
                label = label,
                selected = value == option,
                onClick = { onSelect(option) },
                compact = true,
            )
        }
    }
}

@Composable
internal fun PlayerValueSlider(title: String, value: Int, range: IntRange, unit: String = "", onChange: (Int) -> Unit) {
    var draft by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
            Text("${draft.roundToInt()}$unit", color = MaterialTheme.colorScheme.primary, style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelLarge))
        }
        com.kiyori.ui.components.KiyoriSlider(
            value = draft,
            onValueChange = { draft = it },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            onValueChangeFinished = { onChange(draft.roundToInt().coerceIn(range)) },
        )
    }
}

@Composable
private fun PlayerDelayControl(value: Double, limit: Double = 600.0, onChange: (Double) -> Unit) {
    PlayerSectionLabel("同步调整", "正值延后，负值提前；仅作用于当前视频")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton({ onChange((value - 0.5).coerceAtLeast(-limit)) }, enabled = value > -limit, shape = KiyoriUiShapes.control, modifier = Modifier.heightIn(min = 48.dp)) { Text("−0.5 秒") }
        Text(String.format(Locale.ROOT, "%+.1f 秒", value), style = KiyoriTextStyles.tabular(MaterialTheme.typography.titleMedium))
        OutlinedButton({ onChange((value + 0.5).coerceAtMost(limit)) }, enabled = value < limit, shape = KiyoriUiShapes.control, modifier = Modifier.heightIn(min = 48.dp)) { Text("+0.5 秒") }
    }
    TextButton({ onChange(0.0) }, Modifier.fillMaxWidth(), enabled = value != 0.0) { Text("重置同步") }
}

@Composable
private fun PlayerQueuePanel(session: PlayerSession, state: PlayerSessionState, chapters: Boolean, onDismiss: () -> Unit) {
    val queue = session.queueItems()
    var filter by remember(state.request?.requestId, chapters) { mutableStateOf("") }
    val listState = rememberLazyListState()
    val items = if (chapters) state.chapters.mapIndexed { i, chapter -> i to chapter.title } else queue.mapIndexed { i, request -> i to request.title }
    val current = if (chapters) state.chapters.indexOf(state.currentChapter) else state.queueIndex
    val filtered = remember(items, filter) { items.filter { it.second.contains(filter, true) || (it.first + 1).toString() == filter } }
    LaunchedEffect(filter, current) { val index = filtered.indexOfFirst { it.first == current }; if (index >= 0) listState.scrollToItem(index) }
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        KiyoriOutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), singleLine = true, label = { Text(if (chapters) "搜索章节" else "搜索集数或标题") }, leadingIcon = { Icon(Icons.Outlined.Search, null) })
        if (filtered.isEmpty()) PlayerPanelNotice(if (items.isEmpty()) "当前视频没有${if (chapters) "章节" else "选集"}信息" else "没有匹配结果")
        LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            itemsIndexed(filtered, key = { _, item -> item.first }) { _, (index, title) ->
                PlayerPanelAction("${index + 1} · $title", if (chapters) formatPlayerTime(state.chapters[index].startSeconds) else if (index == current) "正在播放" else "点击播放", Icons.Outlined.PlayArrow, index == current) {
                    if (chapters) session.seekTo(state.chapters[index].startSeconds) else session.playQueueItem(index)
                    onDismiss()
                }
            }
        }
    }
}

@Composable
private fun PlayerDanmakuNetwork(session: PlayerSession, settings: PlayerSettings, store: PlayerSettingsStore) {
    val companion by session.companions.state.collectAsState()
    var server by remember(settings.danmaku.server) { mutableStateOf(settings.danmaku.server.ifBlank { "https://api.dandanplay.net" }) }
    var query by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var resultsPage by remember(companion.episodes) { mutableIntStateOf(0) }
    PlayerSectionLabel("网络来源", "支持 HTTPS XML / 弹弹Play JSON 链接；搜索使用你配置的兼容服务。")
    KiyoriOutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("弹幕文件链接") }, singleLine = true)
    OutlinedButton({ try { session.companions.loadUrl(url); error = null } catch (_: Exception) { error = "请输入有效 HTTPS 地址" } }, Modifier.fillMaxWidth(), enabled = url.isNotBlank() && !companion.loading) { Text("加载链接") }
    KiyoriOutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), label = { Text("弹弹Play 兼容服务器") }, singleLine = true)
    var appId by remember { mutableStateOf("") }
    var appSecret by remember { mutableStateOf("") }
    Text("官方服务需要为 Kiyori 申请的 AppId / AppSecret；凭据加密保存在本机，只用于 api.dandanplay.net。留空保存可清除凭据。",style = MaterialTheme.typography.bodySmall)
    KiyoriOutlinedTextField(appId,{ appId = it },Modifier.fillMaxWidth(),label = { Text("弹弹Play AppId") },singleLine = true)
    KiyoriOutlinedTextField(appSecret,{ appSecret = it },Modifier.fillMaxWidth(),label = { Text("弹弹Play AppSecret") },singleLine = true,visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
    OutlinedButton({ try { store.setDanmakuCredentials(appId,appSecret); appId = ""; appSecret = ""; error = null } catch(_: Exception) { error = "弹幕凭据保存失败，请检查输入和系统密钥库" } },Modifier.fillMaxWidth()) { Text("保存或清除弹幕凭据") }
    OutlinedButton({ try { store.setDanmaku(settings.danmaku.copy(server = server.trim())); error = null } catch(_: Exception) { error = "弹幕服务器保存失败" } },Modifier.fillMaxWidth()) { Text("保存弹幕服务器") }
    KiyoriOutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("番剧名称") }, singleLine = true)
    Button({ try { session.companions.search(server, query); store.setDanmaku(settings.danmaku.copy(server = server.trim())); error = null } catch (_: Exception) { error = "请输入有效 HTTPS 服务地址与番剧名称" } }, Modifier.fillMaxWidth(), enabled = server.isNotBlank() && query.isNotBlank() && !companion.loading) { Text("搜索剧集") }
    error?.let { PlayerPanelNotice(it, true) }
    val pageCount = (companion.episodes.size + 29) / 30
    if (pageCount > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        TextButton({ resultsPage-- }, enabled = resultsPage > 0) { Text("上一页") }
        Text("${resultsPage + 1} / $pageCount")
        TextButton({ resultsPage++ }, enabled = resultsPage + 1 < pageCount) { Text("下一页") }
    }
    companion.episodes.drop(resultsPage * 30).take(30).forEach { episode ->
        PlayerPanelAction(episode.title, "加载此集弹幕", Icons.Outlined.ChatBubbleOutline) {
            try { session.companions.loadEpisode(server, episode); error = null } catch (_: Exception) { error = "服务地址无效" }
        }
    }
}
