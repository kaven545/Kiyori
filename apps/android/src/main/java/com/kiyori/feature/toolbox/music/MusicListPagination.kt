package com.kiyori.feature.toolbox.music

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged

internal data class MusicPageEdge(val loaded: Int, val atEnd: Boolean, val ready: Boolean, val scrolling: Boolean = false)

/** 一个已加载边界只自动请求一次；失败重试由明确的重试入口负责。 */
internal class MusicPageEdgeGate {
    private var requestedCount = -1
    fun take(edge: MusicPageEdge): Boolean {
        if (edge.loaded <= 0) { requestedCount = -1; return false }
        // 每页都要求实际滚动触底。不能记住一次历史滚动后，让去重短页或恢复重测量连续联网。
        // 不可滚动的短列表由始终可达的“加载更多”入口继续。
        if (!edge.scrolling || !edge.ready || !edge.atEnd || edge.loaded == requestedCount) return false
        requestedCount = edge.loaded
        return true
    }
}

@Composable
internal fun MusicAutoPagination(
    list: LazyListState, identity: Any, loaded: Int, renderedCount: Int, ready: Boolean, onLoad: () -> Unit,
) {
    val currentLoaded by rememberUpdatedState(loaded)
    val currentReady by rememberUpdatedState(ready)
    val currentRenderedCount by rememberUpdatedState(renderedCount)
    val load by rememberUpdatedState(onLoad)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(list, identity, lifecycle) {
        val gate = MusicPageEdgeGate()
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                val layout = list.layoutInfo
                MusicPageEdge(currentLoaded,
                    // 新页发布到重测量之间，旧布局仍可能报告触底；必须等待列表总数同步。
                    layout.totalItemsCount == currentRenderedCount && layout.totalItemsCount > 0 &&
                        layout.visibleItemsInfo.isNotEmpty() && !list.canScrollForward,
                    currentReady, list.isScrollInProgress)
            }.distinctUntilChanged().collect { if (gate.take(it)) load() }
        }
    }
}

@Composable
internal fun MusicPaginationFooter(loading: Boolean, enabled: Boolean = true, onLoad: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        TextButton(onClick = onLoad, enabled = enabled && !loading) { Text(if (loading) "正在加载…" else "加载更多") }
    }
}
