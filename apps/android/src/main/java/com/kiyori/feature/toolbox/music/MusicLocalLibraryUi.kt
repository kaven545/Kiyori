package com.kiyori.feature.toolbox.music

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ai.assistance.operit.core.player.*
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.browser.browser.BrowserDownloadTaskRecord
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MusicTrack
import com.kiyori.runtime.player.readLocalMusicTags
import kotlinx.coroutines.*

/** 下载事实仍属于原 manager；只在相关页面可见时取快照。 */
@Composable
internal fun rememberMusicDownloads(active: Boolean): List<BrowserDownloadTaskRecord> {
    val context = LocalContext.current
    val manager = remember(context) { BrowserDownloadManager.getInstance(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var tasks by remember { mutableStateOf(emptyList<BrowserDownloadTaskRecord>()) }
    LaunchedEffect(manager, lifecycle, active) {
        if (active) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                tasks = withContext(Dispatchers.IO) { manager.snapshotTasks().filter { it.sessionId == "kiyori.music" } }
                delay(1000)
            }
        }
    }
    return tasks
}

/** 分批发布标签，查询变化只过滤结果；不会反复打开所有文件或在主线程读音频。 */
@Composable
internal fun rememberMusicLocalTags(inputs: List<MusicTrack>, active: Boolean, revision: Int): Map<String, MusicTrack> {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val tags by produceState(emptyMap<String, MusicTrack>(), inputs, active, revision, lifecycle) {
        if (!active) return@produceState
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val result = linkedMapOf<String, MusicTrack>()
            value = emptyMap()
            inputs.forEachIndexed { index, track ->
                ensureActive()
                val metadata = readLocalMusicTags(context, track, artwork = false)
                result[track.localUri] = metadata.track
                if (index % 16 == 15 || index == inputs.lastIndex) value = result.toMap()
            }
            awaitCancellation()
        }
    }
    return tags
}
