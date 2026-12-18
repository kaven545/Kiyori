package com.kiyori.ui.common.gestures

import android.view.MotionEvent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import kotlin.math.abs

/**
 * 汇总 AI 内容内部正在进行的横向交互。
 *
 * 表格、代码、公式和内嵌预览可能同时存在；使用 owner token 而不是单个 Boolean，避免一个组件
 * 结束手势时过早释放另一个仍在活动的组件。该状态只属于当前 AI 组合，不持久化。
 */
@Stable
internal class AiContentHorizontalGestureOwnership(
    private val onOwnershipChanged: (Boolean) -> Unit = {},
) {
    private val activeOwners = mutableStateMapOf<Any, Unit>()

    // Store coordinates, never a snapshot of the window rectangle. Scrolling, app shell offsets
    // and a preceding widget resizing can all move a card without remeasuring the card itself.
    private val surfaces = mutableMapOf<Any, LayoutCoordinates>()

    internal fun place(token: Any, coordinates: LayoutCoordinates) {
        surfaces[token] = coordinates
    }

    internal fun remove(token: Any) {
        surfaces.remove(token)
        release(token)
    }

    internal fun contains(host: LayoutCoordinates, down: Offset): Boolean {
        if (!host.isAttached || surfaces.isEmpty()) return false
        val root = host.findRootCoordinates()
        return surfaces.values.any { surface ->
            surface.isAttached && surface.findRootCoordinates() === root &&
                host.localBoundingBoxOf(surface, clipBounds = true).contains(down)
        }
    }

    val isOwned: Boolean
        get() = activeOwners.isNotEmpty()

    internal fun claim(owner: Any) {
        val wasOwned = isOwned
        activeOwners[owner] = Unit
        if (!wasOwned && isOwned) {
            onOwnershipChanged(true)
        }
    }

    internal fun release(owner: Any) {
        val wasOwned = isOwned
        activeOwners.remove(owner)
        if (wasOwned && !isOwned) {
            onOwnershipChanged(false)
        }
    }
}

internal val LocalAiContentHorizontalGestureOwnership =
    staticCompositionLocalOf<AiContentHorizontalGestureOwnership?> { null }

@Stable
internal class AiContentHorizontalGestureOwner internal constructor(
    private val ownership: AiContentHorizontalGestureOwnership?,
    private val token: Any,
) {
    val isAvailable: Boolean
        get() = ownership != null

    fun place(coordinates: LayoutCoordinates) {
        ownership?.place(token, coordinates)
    }

    fun dispose() {
        ownership?.remove(token)
    }

    fun claim() {
        ownership?.claim(token)
    }

    fun release() {
        ownership?.release(token)
    }

    fun updateFromMotionEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> claim()
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL,
            -> release()
        }
    }
}

@Composable
internal fun rememberAiContentHorizontalGestureOwner(): AiContentHorizontalGestureOwner {
    val ownership = LocalAiContentHorizontalGestureOwnership.current
    val token = remember { Any() }
    val owner = remember(ownership, token) { AiContentHorizontalGestureOwner(ownership, token) }
    DisposableEffect(owner) {
        onDispose { owner.dispose() }
    }
    return owner
}

/**
 * 从 DOWN 到 UP/CANCEL 暂停 AI 首页 Pager，但不消费事件，真实内容组件继续处理点击、拖动和缩放。
 */
internal fun Modifier.ownAiContentHorizontalGestureOnTouch(
    owner: AiContentHorizontalGestureOwner,
    enabled: Boolean,
): Modifier {
    if (!enabled || !owner.isAvailable) {
        return this
    }
    return pointerInput(owner, enabled) {
        awaitEachGesture {
            awaitFirstDown(
                requireUnconsumed = false,
                pass = PointerEventPass.Initial,
            )
            owner.claim()
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    if (event.changes.none { change -> change.pressed }) {
                        break
                    }
                }
            } finally {
                owner.release()
            }
        }
    }
}

/**
 * Initial 只撤销首页候选手势。Main 从叶子返回时，子按钮已有机会接收 DOWN，
 * 在这里消费剩余 DOWN 才能让外层 combinedClickable 不启动长按计时器。
 * 滚动容器仍可观察按下，纵向移动不消费。横向一旦越过阈值，到达内容边缘也不交给首页。
 */
internal fun Modifier.ownAiContentInteractiveSurface(
    owner: AiContentHorizontalGestureOwner,
    enabled: Boolean = true,
    onInteraction: () -> Unit = {},
): Modifier {
    if (!enabled) return this
    return onPlaced(owner::place).ownAiContentHorizontalGestureOnTouch(owner, true).pointerInput(owner, onInteraction) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            onInteraction()
            awaitPointerEvent(PointerEventPass.Main)
            if (!down.isConsumed) down.consume()
            var horizontal = false
            while (true) {
                val changes = awaitPointerEvent().changes
                val change = changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed || changes.count { it.pressed } > 1) break
                val delta = change.position - down.position
                if (!horizontal) {
                    if (maxOf(abs(delta.x), abs(delta.y)) <= viewConfiguration.touchSlop) continue
                    if (abs(delta.y) >= abs(delta.x)) break
                    horizontal = true
                }
                if (!change.isConsumed) change.consume()
            }
        }
    }
}
