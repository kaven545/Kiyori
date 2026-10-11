package com.kiyori.feature.player

import android.content.Context
import android.view.MotionEvent
import android.view.View

/** 独占进度热区。按下冻结轨道的屏幕原点/宽度，窗口重排不能把同一触点解释成新目标。 */
internal class PlayerFloatingSeekView(context: Context) : View(context) {
    var onPreview: (Float) -> Unit = {}
    var onFinish: (Float?) -> Unit = {}
    var trackInsetPx = 0f
    private var pressed = false
    private var origin = 0f
    private var trackWidth = 0f
    private var fraction = 0f

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun setEnabled(enabled: Boolean) {
        if (!enabled) cancelGesture()
        super.setEnabled(enabled)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        if (!event.rawX.isFinite() || !event.x.isFinite()) { cancelGesture(); return true }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelGesture()
                trackWidth = width - trackInsetPx * 2f
                if (!trackWidth.isFinite() || trackWidth <= 0f || event.pointerCount != 1) return false
                origin = event.rawX - event.x + trackInsetPx
                pressed = true
                parent?.requestDisallowInterceptTouchEvent(true)
                preview(event.rawX)
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount != 1) cancelGesture()
                else if (pressed) preview(event.rawX)
            }
            MotionEvent.ACTION_UP -> if (pressed) {
                preview(event.rawX)
                pressed = false
                parent?.requestDisallowInterceptTouchEvent(false)
                onFinish(fraction)
                performClick()
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> cancelGesture()
        }
        return true
    }

    private fun preview(rawX: Float) {
        fraction = ((rawX - origin) / trackWidth).coerceIn(0f, 1f)
        onPreview(fraction)
    }

    override fun performClick(): Boolean = super.performClick()

    fun cancelGesture() {
        if (!pressed) return
        pressed = false
        parent?.requestDisallowInterceptTouchEvent(false)
        onFinish(null)
    }

    override fun onDetachedFromWindow() {
        cancelGesture()
        super.onDetachedFromWindow()
    }
}
