package com.kiyori.feature.toolbox.music

import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.player.*
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.runtime.player.PlayerSession
import com.kiyori.runtime.player.PlayerSessionState

/** 字幕消费同一 mpv 的当前 cue，暂停/定位/延迟均跟随原媒体时钟；不伪造完整歌词时间轴。 */
@Composable
internal fun VideoListeningLyrics(state: PlayerSessionState, session: PlayerSession, owns: Boolean, workspace: MusicWorkspace) {
    var tracks by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            TextButton(onClick = { tracks = true }, enabled = owns && state.subtitleTracks.isNotEmpty()) {
                Text("视频字幕 · ${state.subtitleTracks.firstOrNull { it.id == state.selectedSubtitleTrackId }?.title ?: "未开启"}", style = MaterialTheme.typography.bodySmall)
            }
            KiyoriPopupMenu(tracks, { tracks = false }) {
                state.subtitleTracks.forEach { track -> KiyoriMenuItem(text = { Text(track.title) }, onClick = {
                    session.setSubtitleTrack(track.id); tracks = false
                }) }
                KiyoriMenuItem(text = { Text("关闭字幕") }, onClick = { session.setSubtitleTrack(null); tracks = false })
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
            val text = when {
                !owns -> "听视频已结束，请从视频重新进入"
                state.companionLoading -> "正在加载视频字幕…"
                state.subtitleTracks.isEmpty() -> "此视频没有可读取的文字字幕\n可返回视频导入字幕后继续收听"
                state.selectedSubtitleTrackId == null -> "字幕已关闭，点击上方选择字幕"
                else -> state.subtitleText.ifBlank { "听视频中 · 等待下一句字幕" }
            }
            Text(text, textAlign = TextAlign.Center, fontSize = workspace.number("lyric.size", 18.0).toFloat().sp,
                color = if (state.subtitleText.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("字幕随视频同步 · 画面内嵌文字与图片字幕无法转为歌词", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 8.dp))
    }
}
