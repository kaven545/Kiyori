package com.ai.assistance.operit.ui.features.toolbox

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged

internal data class MusicPageEdge(val loaded: Int, val atEnd: Boolean, val ready: Boolean)

/** 一个已加载边界只自动请求一次；失败重试由明确的重试入口负责。 */
internal class MusicPageEdgeGate {
    private var requestedCount = -1
    fun take(edge: MusicPageEdge): Boolean {
        if (edge.loaded <= 0) { requestedCount = -1; return false }
        if (!edge.ready || !edge.atEnd || edge.loaded == requestedCount) return false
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
                    currentReady)
            }.distinctUntilChanged().collect { if (gate.take(it)) load() }
        }
    }
}
