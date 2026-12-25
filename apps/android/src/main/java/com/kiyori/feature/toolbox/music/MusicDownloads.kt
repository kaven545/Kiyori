package com.kiyori.feature.toolbox.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.feature.files.components.FileManagerScrollIndicator
import com.kiyori.runtime.browser.browser.*
import com.kiyori.runtime.browser.browser.BrowserDownloadAction
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.browser.browser.BrowserDownloadStatus
import com.kiyori.runtime.browser.browser.BrowserDownloadTaskRecord
import com.kiyori.runtime.browser.browser.error
import com.kiyori.runtime.browser.browser.openDownloadedFile
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MusicTrack
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.runtime.player.musicDownloadLocation
import com.kiyori.runtime.player.musicDownloadTrack
import com.kiyori.runtime.player.musicLocalFile
import com.kiyori.runtime.player.musicLocalReadable
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactMetricBar
import com.kiyori.ui.components.KiyoriEmptyState
import com.kiyori.ui.components.KiyoriHeroStatData
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriSegmentedPill
import java.util.Locale
import kotlinx.coroutines.*
import org.json.JSONObject

private fun musicDownloadBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
}

private fun musicDownloadStatus(task: BrowserDownloadTaskRecord): String {
    val state = when (task.status) {
        BrowserDownloadStatus.QUEUED -> "排队中"
        BrowserDownloadStatus.CONNECTING -> "连接中"
        BrowserDownloadStatus.DOWNLOADING -> if (task.musicProcessing) "正在写入标签与封面" else "下载中"
        BrowserDownloadStatus.PAUSED -> "已暂停"
        BrowserDownloadStatus.COMPLETED -> "已下载"
        BrowserDownloadStatus.FAILED -> "下载失败"
        BrowserDownloadStatus.CANCELED -> "已取消"
    }
    val quality = task.musicOptions?.let { runCatching { JSONObject(it).optString("quality") }.getOrNull() }
    val qualityLabel = when (quality) {
        "128k" -> "标准"; "320k" -> "高品质"; "flac" -> "无损"; "flac24bit" -> "Hi-Res"; else -> null
    }
    return listOfNotNull(state, qualityLabel?.let { "所选$it" }, when {
        task.status == BrowserDownloadStatus.COMPLETED -> musicDownloadBytes(task.downloadedBytes)
        task.totalBytes > 0 -> "${musicDownloadBytes(task.downloadedBytes)} / ${musicDownloadBytes(task.totalBytes)}"
        task.downloadedBytes > 0 -> musicDownloadBytes(task.downloadedBytes)
        else -> null
    }, task.speedBytesPerSecond.takeIf { it > 0 && task.status == BrowserDownloadStatus.DOWNLOADING && !task.musicProcessing }
        ?.let { "${musicDownloadBytes(it)}/s" }).joinToString(" · ")
}

@Composable
internal fun MusicDownloads(workspace: MusicWorkspace, tasks: List<BrowserDownloadTaskRecord>, tags: Map<String, MusicTrack>,
    currentUri: String?, onPlay: (MusicTrack) -> Unit, onSongMenu: (MusicTrack) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val manager = remember(context) { BrowserDownloadManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var menuId by remember { mutableStateOf<String?>(null) }
    var deleteId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val (completedCount, activeCount, failedCount) = remember(tasks) {
        var completed = 0
        var active = 0
        var failed = 0
        for (task in tasks) {
            when (task.status) {
                BrowserDownloadStatus.COMPLETED -> completed++
                BrowserDownloadStatus.FAILED -> failed++
                else -> active++
            }
        }
        Triple(completed, active, failed)
    }
    val visible = remember(tasks, selectedTab) {
        tasks.filter { if (selectedTab == 0) it.status == BrowserDownloadStatus.COMPLETED else it.status != BrowserDownloadStatus.COMPLETED }
    }
    fun trackFor(task: BrowserDownloadTaskRecord): MusicTrack {
        val original = musicDownloadTrack(task)
        val uri = musicDownloadLocation(task)
        val local = uri?.let { tags[it] ?: musicLocalFile(it, task.fileName) }
        return when {
            task.status == BrowserDownloadStatus.COMPLETED && local != null && original != null -> workspace.localLibraryTrack(local, original)
            original != null -> original
            else -> MusicTrack(task.id, "local", task.fileName, artist = if (task.type == "music-lyric") "歌词文件" else "下载文件")
        }
    }
    fun act(task: BrowserDownloadTaskRecord, action: BrowserDownloadAction) {
        if (busy) return
        busy = true
        scope.launch {
            try { withContext(Dispatchers.IO) { manager.performAction(task.id, action) }; error = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "下载操作失败，请重试" }
            finally { busy = false }
        }
    }
    fun open(task: BrowserDownloadTaskRecord, songMenu: Boolean = false) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val track = trackFor(task)
                if (track.localUri.isNotBlank()) {
                    if (!musicLocalReadable(context, track.localUri)) error = "文件已移动、删除或授权失效，请刷新本地音乐或重新选择文件"
                    else { error = null; if (songMenu) onSongMenu(track) else onPlay(track) }
                } else if (!manager.openDownloadedFile(task.id)) error = "无法打开文件，请检查文件是否存在或授权是否有效"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "打开下载文件失败，请检查文件与播放队列" }
            finally { busy = false }
        }
    }
    LaunchedEffect(selectedTab) { listState.scrollToItem(0) }
    Column(modifier.fillMaxWidth()) {
        if (tasks.isNotEmpty()) {
            KiyoriCompactMetricBar(
                items = listOf(
                    KiyoriHeroStatData(completedCount.toString(), "已下载"),
                    KiyoriHeroStatData(activeCount.toString(), "进行中"),
                    KiyoriHeroStatData(failedCount.toString(), "失败"),
                ),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
            )
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            KiyoriSegmentedPill(
                segments = listOf(
                    0 to "已下载 $completedCount",
                    1 to "下载任务 ${activeCount + failedCount}",
                ),
                selected = selectedTab,
                enabled = true,
                onSelect = { selectedTab = it },
            )
        }
        error?.let {
            KiyoriInlineNotice(
                title = "下载操作提示",
                message = it,
                icon = Icons.Outlined.ErrorOutline,
                tone = KiyoriSemanticTone.RED,
                onDismiss = { error = null },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
                if (visible.isEmpty()) item {
                    KiyoriEmptyState(
                        title = if (selectedTab == 0) "暂无已下载歌曲或歌词" else "暂无进行中或失败的下载任务",
                        icon = if (selectedTab == 0) Icons.Outlined.LibraryMusic else Icons.Outlined.CloudDownload,
                        tone = KiyoriSemanticTone.BLUE,
                        message = if (selectedTab == 0) "在歌曲菜单中选择下载，完成后会归档到这里。" else "开始新的歌曲或歌词下载后，可在此暂停、重试或管理记录。",
                    )
                }
                items(visible, key = { it.id }) { task ->
                    val track = trackFor(task)
                    MusicTrackRow(track, workspace, selected = currentUri?.isNotBlank() == true && currentUri == track.localUri,
                        onClick = { if (task.status == BrowserDownloadStatus.COMPLETED) open(task) else menuId = task.id },
                        onMore = { menuId = task.id }, onLongClick = { menuId = task.id },
                        status = musicDownloadStatus(task), statusError = task.status == BrowserDownloadStatus.FAILED,
                        progress = if (task.status == BrowserDownloadStatus.DOWNLOADING && !task.musicProcessing && task.totalBytes > 0)
                            task.downloadedBytes.toFloat() / task.totalBytes else null)
                }
            }
            FileManagerScrollIndicator(listState, Modifier.fillMaxSize())
        }
    }
    tasks.firstOrNull { it.id == menuId }?.let { task ->
        MusicDrawerEx(trackFor(task).title, onDismiss = { menuId = null }) { close, closeThen ->
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(musicDownloadStatus(task), Modifier.padding(horizontal = 18.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                task.errorMessage?.let { Text(it, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                if (task.status == BrowserDownloadStatus.COMPLETED) {
                    MusicActionRow(if (musicDownloadTrack(task) != null) "播放歌曲" else "打开文件", Icons.Outlined.PlayArrow, enabled = !busy) { close(); open(task) }
                    if (musicDownloadTrack(task) != null) MusicActionRow("歌曲操作", Icons.Outlined.MusicNote, KiyoriSemanticTone.PURPLE,
                        subtitle = "收藏、下一首播放、加入列表、评论", enabled = !busy) { closeThen { open(task, songMenu = true) } }
                } else {
                    val action = when (task.status) {
                        BrowserDownloadStatus.FAILED -> BrowserDownloadAction.RETRY
                        BrowserDownloadStatus.PAUSED, BrowserDownloadStatus.CANCELED -> BrowserDownloadAction.RESUME
                        else -> BrowserDownloadAction.PAUSE
                    }
                    MusicActionRow(if (action == BrowserDownloadAction.PAUSE) "暂停下载" else if (task.status == BrowserDownloadStatus.PAUSED) "继续下载" else "重试下载",
                        if (action == BrowserDownloadAction.PAUSE) Icons.Outlined.Pause else Icons.Outlined.Refresh, enabled = !busy) { close(); act(task, action) }
                    if (task.status !in setOf(BrowserDownloadStatus.FAILED, BrowserDownloadStatus.CANCELED))
                        MusicActionRow("取消下载", Icons.Outlined.Close, KiyoriSemanticTone.ORANGE, enabled = !busy) { close(); act(task, BrowserDownloadAction.CANCEL) }
                }
                if (task.status in setOf(BrowserDownloadStatus.COMPLETED, BrowserDownloadStatus.FAILED, BrowserDownloadStatus.CANCELED))
                    MusicActionRow("删除记录", Icons.Outlined.DeleteOutline, KiyoriSemanticTone.RED,
                        subtitle = "保留已下载文件", enabled = !busy) { closeThen { deleteId = task.id } }
            }
        }
    }
    deleteId?.let { id -> KiyoriAlertDialog(onDismissRequest = { deleteId = null }, title = { Text("删除下载记录？") },
        text = { Text("已下载的文件会保留。关闭过标签写入的歌曲可能失去原曲资料关联；授权目录中的文件可通过选择文件重新打开。") },
        confirmButton = { TextButton(onClick = {
            tasks.firstOrNull { it.id == id }?.let { act(it, BrowserDownloadAction.DELETE_RECORD) }; deleteId = null
        }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("删除记录") } }, dismissButton = { TextButton(onClick = { deleteId = null }) { Text("取消") } }) }
}
