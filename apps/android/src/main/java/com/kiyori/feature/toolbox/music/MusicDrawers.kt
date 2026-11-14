package com.kiyori.feature.toolbox.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MusicCatalogApi
import com.kiyori.runtime.player.MusicComments
import com.kiyori.runtime.player.MusicQuality
import com.kiyori.runtime.player.MusicTrack
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun MusicDrawer(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    KiyoriModalBottomDrawer(onDismissRequest = onDismiss) { close ->
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton(onClick = close) { Icon(Icons.Outlined.Close, "关闭抽屉", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        content(close)
    }
}

@Composable
internal fun MusicActionRow(title: String, icon: ImageVector, tone: KiyoriSemanticTone = KiyoriSemanticTone.BLUE,
    subtitle: String? = null, enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp), tint = if (enabled) tone.resolveColors().icon else MaterialTheme.colorScheme.outline)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
            subtitle?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (selected) Icon(Icons.Outlined.Check, "已选择", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun MusicDownloadDrawer(track: MusicTrack, workspace: MusicWorkspace, onDismiss: () -> Unit) {
    var qualities by remember(track.key) { mutableStateOf<List<MusicQuality>?>(null) }
    var selected by remember(track.key) { mutableStateOf(workspace.text("download.quality", workspace.text("player.quality", "320k"))) }
    var failure by remember(track.key) { mutableStateOf<String?>(null) }
    var revision by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(track.key, workspace.activeSource, revision) {
        qualities = null; failure = null
        try { qualities = workspace.downloadQualities(track) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (e: Exception) { failure = e.message?.takeUnless { it.contains("http") } ?: "音质资料加载失败" }
    }
    MusicDrawer("下载 · ${track.title}", onDismiss) { close ->
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text("选择本次下载音质", Modifier.padding(18.dp), style = MaterialTheme.typography.bodySmall)
            if (qualities == null && failure == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            qualities.orEmpty().forEach { quality ->
                MusicActionRow(quality.label, Icons.Outlined.GraphicEq, KiyoriSemanticTone.GREEN,
                    subtitle = quality.bytes?.let { "平台大小 · " + android.text.format.Formatter.formatFileSize(androidx.compose.ui.platform.LocalContext.current, it) } ?: "大小未知 · 平台未提供",
                    enabled = !working, selected = quality.id == selected) { selected = quality.id }
            }
            failure?.let { Text(it, Modifier.padding(18.dp), color = MaterialTheme.colorScheme.error); TextButton(onClick = { revision++ }, enabled = !working) { Text("重试") } }
        }
        Button(onClick = {
            working = true; failure = null
            scope.launch {
                try { workspace.download(track, requestedQuality = selected); close() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (e: Exception) { failure = e.message?.takeUnless { it.contains("http") } ?: "下载失败，请重试" }
                finally { working = false }
            }
        }, enabled = !working && qualities?.any { it.id == selected } == true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) { Text(if (working) "正在创建下载任务…" else "下载所选音质") }
    }
}

@Composable
internal fun MusicCommentsDrawer(track: MusicTrack, onDismiss: () -> Unit) {
    var hot by remember(track.key) { mutableStateOf(false) }
    var cursor by remember(track.key, hot) { mutableStateOf("") }
    var exhausted by remember(track.key, hot) { mutableStateOf(false) }
    var rows by remember(track.key) { mutableStateOf(emptyList<MusicCatalogApi.Comment>()) }
    var total by remember(track.key) { mutableIntStateOf(0) }
    var page by remember(track.key) { mutableIntStateOf(1) }
    var failure by remember(track.key) { mutableStateOf<String?>(null) }
    var loading by remember(track.key) { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(track.key, page, retry, hot) {
        loading = true; failure = null
        try {
            val result = MusicComments.load(track, page, hot, cursor)
            total = result.total
            val previousSize = if (page == 1) 0 else rows.size
            rows = (if (page == 1) result.comments else rows + result.comments).distinctBy { it.id }
            exhausted = result.comments.isEmpty() || rows.size == previousSize || rows.size >= total
            cursor = result.cursor
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (e: Exception) { failure = e.message?.takeUnless { it.contains("http") } ?: "评论加载失败" }
        finally { loading = false }
    }
    MusicDrawer("评论 · ${track.title}", onDismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false to "最新评论", true to "热门评论").forEach { (value, label) ->
                FilterChip(hot == value, { if (hot != value) { hot = value; page = 1; rows = emptyList() } }, label = { Text(label, style = MaterialTheme.typography.bodySmall) })
            }
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f)) {
            items(rows.size, key = { rows[it].id }) { index ->
                val row = rows[index]
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Text(row.user, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(row.text, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium) }
                    Text("${row.time} · ${row.likes} 赞", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (failure != null) { Text(failure.orEmpty(), Modifier.padding(18.dp), color = MaterialTheme.colorScheme.error); TextButton(onClick = { retry++ }) { Text("重试") } }
                else if (rows.isEmpty()) Text("暂无评论", Modifier.padding(18.dp))
                else if (!exhausted) TextButton(onClick = { page++ }) { Text("加载更多 · 共 $total 条") }
            }
        }
    }
}
