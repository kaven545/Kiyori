package com.kiyori.feature.toolbox.music

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.browser.browser.BrowserDownloadStatus
import com.kiyori.runtime.browser.browser.BrowserDownloadTaskRecord
import com.kiyori.runtime.player.MusicTrack
import com.kiyori.runtime.player.readLocalMusicTags
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private const val MUSIC_DOWNLOAD_SESSION_ID = "kiyori.music"

/**
 * 音乐下载任务投影签名：
 * - 状态变化、任务增删、错误文本与处理阶段立即触发更新；
 * - 进行中的高频字节进度按 1%（未知总大小按 64 KB）分桶合批，避免 `taskSnapshots` 高频推送导致无关列表过度重组。
 */
internal data class MusicDownloadTaskSignature(
    val id: String,
    val status: BrowserDownloadStatus,
    val musicProcessing: Boolean,
    val fileName: String,
    val errorMessage: String?,
    val totalBytes: Long,
    val progressBucket: Long,
    val speedBucket: Long,
)

internal fun musicDownloadTaskSignature(task: BrowserDownloadTaskRecord): MusicDownloadTaskSignature {
    val progressBucket = when {
        task.status != BrowserDownloadStatus.DOWNLOADING -> task.downloadedBytes
        task.totalBytes > 0L -> ((task.downloadedBytes * 100L) / task.totalBytes).coerceIn(0L, 100L)
        else -> task.downloadedBytes / (64L * 1024L)
    }
    val speedBucket = if (task.status == BrowserDownloadStatus.DOWNLOADING && !task.musicProcessing) {
        task.speedBytesPerSecond / (16L * 1024L)
    } else {
        0L
    }
    return MusicDownloadTaskSignature(
        id = task.id,
        status = task.status,
        musicProcessing = task.musicProcessing,
        fileName = task.fileName,
        errorMessage = task.errorMessage,
        totalBytes = task.totalBytes,
        progressBucket = progressBucket,
        speedBucket = speedBucket,
    )
}

internal fun observeMusicDownloadTasks(
    snapshots: StateFlow<List<BrowserDownloadTaskRecord>>,
): Flow<List<BrowserDownloadTaskRecord>> =
    snapshots
        .map { list -> list.filter { it.sessionId == MUSIC_DOWNLOAD_SESSION_ID } }
        .distinctUntilChanged { old, new ->
            if (old.size != new.size) return@distinctUntilChanged false
            for (i in old.indices) {
                if (musicDownloadTaskSignature(old[i]) != musicDownloadTaskSignature(new[i])) {
                    return@distinctUntilChanged false
                }
            }
            true
        }

internal fun observeMusicDownloadCount(
    snapshots: StateFlow<List<BrowserDownloadTaskRecord>>,
): Flow<Int> =
    snapshots
        .map { list -> list.count { it.sessionId == MUSIC_DOWNLOAD_SESSION_ID } }
        .distinctUntilChanged()

/**
 * 下载事实仍归 [BrowserDownloadManager] 唯一持有；
 * 复用现有 `taskSnapshots: StateFlow` + 生命周期感知收集与分桶去重，消除 1000ms 轮询与无意义全表快照拷贝。
 */
@Composable
internal fun rememberMusicDownloads(active: Boolean): List<BrowserDownloadTaskRecord> {
    if (!active) return emptyList()
    val context = LocalContext.current
    val manager = remember(context) { BrowserDownloadManager.getInstance(context) }
    val flow = remember(manager) { observeMusicDownloadTasks(manager.taskSnapshots) }
    val initial = remember(manager) {
        manager.taskSnapshots.value.filter { it.sessionId == MUSIC_DOWNLOAD_SESSION_ID }
    }
    val tasks by flow.collectAsStateWithLifecycle(initialValue = initial)
    return tasks
}

/**
 * 增量分批读取本地音频标签：
 * 切前后台或打开/关闭设置页时不清空已解析的标签缓存（消除瞬间闪回原始文件名与重复磁盘扫描），
 * 仅补读缺失条目或随显式 `revision` 增量刷新。
 */
@Composable
internal fun rememberMusicLocalTags(inputs: List<MusicTrack>, active: Boolean, revision: Int): Map<String, MusicTrack> {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var tags by remember { mutableStateOf<Map<String, MusicTrack>>(emptyMap()) }
    var lastRevision by remember { mutableIntStateOf(revision) }

    LaunchedEffect(inputs, active, revision, lifecycle) {
        if (!active) return@LaunchedEffect
        val forceRescan = revision != lastRevision
        lastRevision = revision
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val validUris = inputs.mapTo(HashSet(inputs.size * 2)) { it.localUri }
            val result = linkedMapOf<String, MusicTrack>()
            if (!forceRescan) {
                for ((uri, track) in tags) {
                    if (uri in validUris) result[uri] = track
                }
            }
            if (result.size != tags.size) {
                tags = result.toMap()
            }
            val pending = if (forceRescan) inputs else inputs.filter { it.localUri !in result }
            pending.forEachIndexed { index, track ->
                ensureActive()
                val metadata = readLocalMusicTags(context, track, artwork = false)
                result[track.localUri] = metadata.track
                if (index % 16 == 15 || index == pending.lastIndex) {
                    tags = result.toMap()
                }
            }
            awaitCancellation()
        }
    }
    return tags
}
