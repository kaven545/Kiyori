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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
        onDispose { owner.release() }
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
 * 为 AI 消息内的交互式可视化卡片/滑块/画布提供完整手势隔离：
 * 1. 在 `Initial` 阶段从 DOWN 到全部抬起期间持有 [AiContentHorizontalGestureOwner]，
 *    同步阻断 AI 首页向右滑回软件首页的 Pager 会话，防止任何横向滑动/拖动滑出当前对话页。
 * 2. 在 `Main` 阶段（子控件点击/滑块/画布处理之后）仅吸收未被子控件消费的水平位移
 *    （`|dx| > touchSlop && |dx| > |dy|`），阻止祖先 `KiyoriAppShell` 的横向 `.scrollable`
 *    进入拖动状态而误取消子控件的点击、滑块与画布手势；同时对竖向滚动（`|dy| >= |dx|`）
 *    完全放行，确保在可视化卡片上仍可顺滑上下滚动聊天列表。
 * 3. 在 `Main` 阶段吸收未消费的 UP/长按泄漏（通过消费已锁定或停留过久的孤立抬起），
 *    避免外层 `ChatArea` 的消息长按菜单在操作可视化控件时误弹出。
 */
internal fun Modifier.ownAiContentInteractiveSurface(
    owner: AiContentHorizontalGestureOwner,
    enabled: Boolean = true,
): Modifier {
    if (!enabled) {
        return this
    }
    val base =
        if (owner.isAvailable) {
            this.ownAiContentHorizontalGestureOnTouch(owner = owner, enabled = true)
        } else {
            this
        }
    return base.pointerInput(enabled) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
            var totalDx = 0f
            var totalDy = 0f
            var lockedHorizontal = false
            var lockedVertical = false
            var lastPos = down.position

            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null) {
                    if (event.changes.none { it.pressed }) break
                    continue
                }
                if (!change.pressed) {
                    // 若已在交互区内发生了水平拖动，消费抬起避免触发外层消息点击/长按
                    if (lockedHorizontal && !change.isConsumed) {
                        change.consume()
                    }
                    break
                }
                val dx = change.position.x - lastPos.x
                val dy = change.position.y - lastPos.y
                lastPos = change.position
                totalDx += dx
                totalDy += dy

                if (!lockedHorizontal && !lockedVertical) {
                    val absX = abs(totalDx)
                    val absY = abs(totalDy)
                    if (absX > touchSlop && absX > absY * 1.1f) {
                        lockedHorizontal = true
                    } else if (absY > touchSlop && absY >= absX) {
                        lockedVertical = true
                    }
                }

                // 仅当子控件未消费且方向明确偏水平时吸收，防止外层 Home Pager 的 scrollable 抢占并取消子手势
                if (lockedHorizontal && !change.isConsumed) {
                    change.consume()
                }
            }
        }
    }
}
