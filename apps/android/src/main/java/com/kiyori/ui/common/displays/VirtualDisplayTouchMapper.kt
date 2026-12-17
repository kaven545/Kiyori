package com.kiyori.ui.common.displays

import android.os.SystemClock
import android.view.MotionEvent
import com.kiyori.runtime.tools.agent.session.ControlState
import com.kiyori.runtime.tools.agent.session.PhoneActionPolicy
import kotlin.math.min

/**
 * 宿主预览视图内部的实际视频内容区域（剔除圆角容器留白与黑边 letterbox）。
 */
data class VirtualDisplayContentRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height

    companion object {
        fun computeAspectFit(
            viewWidth: Float,
            viewHeight: Float,
            displayWidth: Int,
            displayHeight: Int,
        ): VirtualDisplayContentRect {
            if (viewWidth <= 0f || viewHeight <= 0f || displayWidth <= 0 || displayHeight <= 0) {
                return VirtualDisplayContentRect(0f, 0f, viewWidth.coerceAtLeast(0f), viewHeight.coerceAtLeast(0f))
            }
            val scale = min(viewWidth / displayWidth.toFloat(), viewHeight / displayHeight.toFloat())
            val contentW = displayWidth * scale
            val contentH = displayHeight * scale
            val left = ((viewWidth - contentW) / 2f).coerceAtLeast(0f)
            val top = ((viewHeight - contentH) / 2f).coerceAtLeast(0f)
            return VirtualDisplayContentRect(left, top, contentW, contentH)
        }
    }
}

/**
 * 远端虚拟屏多点触控事件载荷（纯数据对象，便于单测验证与 V2/V1 分发）。
 */
data class MappedRemoteTouchEvent(
    val action: Int,
    val downTimeMs: Long,
    val eventTimeMs: Long,
    val pointerIds: IntArray,
    val xs: FloatArray,
    val ys: FloatArray,
)

/**
 * 虚拟屏预览触摸映射与控制权隔离器：
 * 1. ControlState != HUMAN 时整段吞掉触摸并触发“先接管再操作”提示，绝不向远端注入事件；
 * 2. 落在 contentRect 之外（顶部栏、边框、黑边）的触点直接拒绝返回 null，绝不夹逼边缘；
 * 3. 控制权切换或窗口几何变更时自动下发 ACTION_CANCEL，防止远端卡死在按下态；
 * 4. 支持 V2 全多点触控及 V1 单点降级（V1 遇到第二指时安全取消而非发畸形坐标）。
 */
class VirtualDisplayTouchMapper(
    private val supportsMultiTouch: Boolean,
) {
    private var activeSequence: Boolean = false
    private var blockedSequence: Boolean = false
    private var activeDownTimeMs: Long = 0L
    private var lastPointerIds: IntArray = intArrayOf()
    private var lastXs: FloatArray = floatArrayOf()
    private var lastYs: FloatArray = floatArrayOf()

    fun cancelActiveSequence(): MappedRemoteTouchEvent? {
        if (!activeSequence || lastPointerIds.isEmpty()) {
            reset()
            return null
        }
        val now = SystemClock.uptimeMillis()
        val cancel = MappedRemoteTouchEvent(
            action = MotionEvent.ACTION_CANCEL,
            downTimeMs = activeDownTimeMs,
            eventTimeMs = now,
            pointerIds = lastPointerIds.copyOf(),
            xs = lastXs.copyOf(),
            ys = lastYs.copyOf(),
        )
        reset()
        return cancel
    }

    fun onTouchEvent(
        event: MotionEvent,
        controlState: ControlState,
        contentRect: VirtualDisplayContentRect,
        displayWidth: Int,
        displayHeight: Int,
        onBlockedTouchHint: () -> Unit,
    ): MappedRemoteTouchEvent? {
        val masked = event.actionMasked

        // 非人工接管态：整段吞掉触摸并在 ACTION_DOWN 时提示
        if (controlState != ControlState.HUMAN) {
            if (masked == MotionEvent.ACTION_DOWN) {
                blockedSequence = true
                onBlockedTouchHint()
            } else if (masked == MotionEvent.ACTION_UP || masked == MotionEvent.ACTION_CANCEL) {
                blockedSequence = false
            }
            return cancelActiveSequence()
        }

        if (blockedSequence) {
            if (masked == MotionEvent.ACTION_UP || masked == MotionEvent.ACTION_CANCEL) {
                blockedSequence = false
            }
            return null
        }

        if (masked == MotionEvent.ACTION_DOWN) {
            val mapped0 = mapPoint(event.x, event.y, contentRect, displayWidth, displayHeight)
                ?: return null
            activeSequence = true
            activeDownTimeMs = SystemClock.uptimeMillis()
            lastPointerIds = intArrayOf(event.getPointerId(0))
            lastXs = floatArrayOf(mapped0.first)
            lastYs = floatArrayOf(mapped0.second)
            return MappedRemoteTouchEvent(
                action = MotionEvent.ACTION_DOWN,
                downTimeMs = activeDownTimeMs,
                eventTimeMs = activeDownTimeMs,
                pointerIds = lastPointerIds.copyOf(),
                xs = lastXs.copyOf(),
                ys = lastYs.copyOf(),
            )
        }

        if (!activeSequence) return null

        val count = event.pointerCount
        if (!supportsMultiTouch && count > 1) {
            // V1 单点通道遇到多指时发送 ACTION_CANCEL，避免把第二指坐标错塞给第一指
            return cancelActiveSequence()
        }

        val ids = IntArray(count)
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        for (i in 0 until count) {
            ids[i] = event.getPointerId(i)
            val mapped = mapPoint(event.getX(i), event.getY(i), contentRect, displayWidth, displayHeight)
            if (mapped == null) {
                // 移动中滑出 contentRect：若为 UP/CANCEL 则使用最后一次合法坐标结束，防止卡键
                if (masked == MotionEvent.ACTION_UP || masked == MotionEvent.ACTION_CANCEL || masked == MotionEvent.ACTION_POINTER_UP) {
                    val fallbackX = lastXs.getOrElse(i) { 0f }
                    val fallbackY = lastYs.getOrElse(i) { 0f }
                    xs[i] = fallbackX
                    ys[i] = fallbackY
                } else {
                    return null
                }
            } else {
                xs[i] = mapped.first
                ys[i] = mapped.second
            }
        }

        lastPointerIds = ids
        lastXs = xs
        lastYs = ys

        val now = SystemClock.uptimeMillis()
        val mappedEvent = MappedRemoteTouchEvent(
            action = event.action,
            downTimeMs = activeDownTimeMs,
            eventTimeMs = now,
            pointerIds = ids.copyOf(),
            xs = xs.copyOf(),
            ys = ys.copyOf(),
        )

        if (masked == MotionEvent.ACTION_UP || masked == MotionEvent.ACTION_CANCEL) {
            reset()
        }
        return mappedEvent
    }

    private fun mapPoint(
        x: Float,
        y: Float,
        rect: VirtualDisplayContentRect,
        displayWidth: Int,
        displayHeight: Int,
    ): Pair<Float, Float>? = PhoneActionPolicy.mapPreviewPointToDisplay(
        previewX = x,
        previewY = y,
        contentLeft = rect.left,
        contentTop = rect.top,
        contentWidth = rect.width,
        contentHeight = rect.height,
        displayWidth = displayWidth,
        displayHeight = displayHeight,
    )

    private fun reset() {
        activeSequence = false
        blockedSequence = false
        activeDownTimeMs = 0L
        lastPointerIds = intArrayOf()
        lastXs = floatArrayOf()
        lastYs = floatArrayOf()
    }
}
