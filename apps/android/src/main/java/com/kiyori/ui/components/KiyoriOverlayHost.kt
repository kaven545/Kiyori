package com.kiyori.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

@Immutable
internal data class KiyoriOverlayEntry(
    val id: Any,
    val onDismiss: () -> Unit,
    val content: @Composable (hostBoundsInWindow: IntRect) -> Unit,
)

/**
 * 同窗口轻量浮层宿主状态：
 * 让锚点菜单（A 类）与轻量悬浮面板（B 类）渲染在页面 `KiyoriLiquidGlassBackdropBox` 同窗口顶层，
 * 直接消费真实 `LocalLiquidGlassBackdrop` 折射模糊，避免独立 `Popup` 跨窗降级为半透透字板。
 */
internal class KiyoriOverlayHostState {
    internal val entries = mutableStateListOf<KiyoriOverlayEntry>()
    internal var hostBoundsInWindow by mutableStateOf<IntRect?>(null)

    internal fun upsert(entry: KiyoriOverlayEntry) {
        val index = entries.indexOfFirst { it.id == entry.id }
        if (index >= 0) {
            entries[index] = entry
        } else {
            entries.add(entry)
        }
    }

    internal fun remove(id: Any) {
        entries.removeAll { it.id == id }
    }
}

internal val LocalKiyoriOverlayHost = compositionLocalOf<KiyoriOverlayHostState?> { null }

/**
 * 同窗口浮层渲染层：必须作为页面采样源（`layerBackdrop`）的兄弟节点挂载于顶层，
 * 严禁放进 `layerBackdrop` 内部，防止自采样循环。
 */
@Composable
internal fun KiyoriOverlayHostLayer(
    state: KiyoriOverlayHostState,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = state.entries.isNotEmpty()) {
        state.entries.lastOrNull()?.onDismiss?.invoke()
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .zIndex(60f)
            .onGloballyPositioned { coords ->
                val bounds = coords.boundsInWindow()
                val rect = IntRect(
                    left = bounds.left.roundToInt(),
                    top = bounds.top.roundToInt(),
                    right = bounds.right.roundToInt(),
                    bottom = bounds.bottom.roundToInt(),
                )
                if (state.hostBoundsInWindow != rect) {
                    state.hostBoundsInWindow = rect
                }
            },
    ) {
        val hostBounds = state.hostBoundsInWindow ?: return@Box
        state.entries.forEach { entry ->
            androidx.compose.runtime.key(entry.id) {
                entry.content(hostBounds)
            }
        }
    }
}
