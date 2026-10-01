package com.ai.assistance.operit.ui.features.player

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * 系统窗口会异步移动，Compose 局部坐标与 getLocationOnScreen() 不属于同一次采样。
 * 直接消费原始 MotionEvent 的 rawX/rawY，位置/尺寸变化不能重新解释已经入队的触点。
 * 画面与缩放手柄共用此处理器；按下即冻结自动隐藏，长按微动不会触发点击或改变窗口。
 */
internal class PlayerFloatingTouchView(context: Context) : View(context) {
    var onDelta: (Float, Float) -> Unit = { _, _ -> }
    var onGestureActive: (Boolean) -> Unit = {}
    var onTap: () -> Unit = {}

    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var pressed = false
    private var cancelled = false
    private var moving = false
    private var downX = 0f
    private var downY = 0f
    private var previousX = 0f
    private var previousY = 0f

    init {
        isClickable = true
        // 无障碍动作由 Compose 容器提供，避免透明原生触摸层产生重复焦点。
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = true
                cancelled = false
                moving = false
                downX = event.rawX
                downY = event.rawY
                previousX = downX
                previousY = downY
                onGestureActive(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> cancelGesture()
            MotionEvent.ACTION_MOVE -> {
                if (!pressed || cancelled) return true
                if (event.pointerCount != 1) { cancelGesture(); return true }
                val x = event.rawX
                val y = event.rawY
                if (!moving) {
                    val dx = x - downX
                    val dy = y - downY
                    val distance = hypot(dx, dy)
                    if (distance <= slop) return true
                    moving = true
                    // 第一次只应用越过系统拖动阈值的部分，避免起拖瞬间跳过整个 slop。
                    val fraction = (distance - slop) / distance
                    onDelta(dx * fraction, dy * fraction)
                } else {
                    onDelta(x - previousX, y - previousY)
                }
                previousX = x
                previousY = y
            }
            MotionEvent.ACTION_UP -> {
                val click = pressed && !cancelled && !moving &&
                    event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout()
                pressed = false
                onGestureActive(false)
                if (click) performClick()
            }
            MotionEvent.ACTION_CANCEL -> cancelGesture()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onTap()
        return true
    }

    private fun cancelGesture() {
        cancelled = true
        if (pressed) onGestureActive(false)
        pressed = false
    }

    override fun onDetachedFromWindow() {
        cancelGesture()
        super.onDetachedFromWindow()
    }
}
