package com.kiyori.ui.media

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.net.Uri
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

internal data class OriginalImagePage(val uri: Uri, val name: String)

/** 三个原图视口并排移动；翻页与缩放只有一个手势所有者，不在松手时替换一张静态图。 */
internal class OriginalImagePager(context: Context) : FrameLayout(context) {
    var onTap: () -> Unit = {}
    var onPage: (Int) -> Unit = {}
    var onState: (Boolean, String?) -> Unit = { _, _ -> }
    private data class Slot(val page: OriginalImagePage, val view: OriginalImageView,
        var busy: Boolean = true, var error: String? = null)
    private var slots = emptyList<Slot?>()
    private var current: OriginalImagePage? = null
    private var enabled = true
    private var offset = 0f
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var multiTouch = false
    private var awaitingPage = false
    private var animator: ValueAnimator? = null
    private var tracker: VelocityTracker? = null
    private val configuration = ViewConfiguration.get(context)

    fun bind(previous: OriginalImagePage?, page: OriginalImagePage, next: OriginalImagePage?, gestures: Boolean) {
        enabled = gestures
        val pages = listOf(previous, page, next)
        if (slots.map { it?.page } != pages) {
            cancelAnimation()
            val old = slots.filterNotNull().toMutableList()
            slots = pages.map { target -> target?.let {
                old.firstOrNull { it.page == target }?.also { old.remove(it) }
                    ?: Slot(target, OriginalImageView(context)).also { slot ->
                        addView(slot.view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                        slot.view.onTap = { performClick() }
                        slot.view.onState = { busy, failure ->
                            slot.busy = busy; slot.error = failure
                            if (slot.page == current) onState(busy, failure)
                        }
                    }
            } }
            old.forEach { removeView(it.view); it.view.release() }
            val changed = current != page
            current = page; awaitingPage = false; offset = 0f
            // 进入页已经按视口预载；重置它会在落页时再次触发区域解码。
            // 只将离开的页恢复适屏，供反向翻页继续复用同一份已解码图像。
            if (changed) listOfNotNull(slots[0], slots[2]).forEach { if (!it.view.fitted) it.view.resetZoom() }
            placePages()
        }
        slots.forEach { it?.view?.bind(it.page.uri, it.page.name, gestures) }
        slots.getOrNull(1)?.let { onState(it.busy, it.error) }
        // 工具栏可能在松手动画结束前打开弹窗；取消整次翻页，不能留下等待父层切页的锁。
        if (!gestures) {
            cancelAnimation(); dragging = false; awaitingPage = false; offset = 0f; placePages()
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (animator != null || awaitingPage) return true
        if (!enabled || awaitingPage) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelAnimation(); downX = event.x; downY = event.y; dragging = false; multiTouch = false
                tracker?.recycle(); tracker = VelocityTracker.obtain().also { it.addMovement(event) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> multiTouch = true
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(event)
                val dx = event.x - downX; val dy = event.y - downY
                if (!multiTouch && event.pointerCount == 1 && slots.getOrNull(1)?.view?.fitted == true &&
                    abs(dx) > configuration.scaledTouchSlop && abs(dx) > abs(dy) * 1.5f) {
                    dragging = true; move(dx); return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { tracker?.recycle(); tracker = null }
        }
        return dragging
    }

    override fun performClick(): Boolean { super.performClick(); onTap(); return true }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!enabled || awaitingPage || animator != null) return true
        tracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (dragging) move(event.x - downX)
            MotionEvent.ACTION_POINTER_DOWN -> { multiTouch = true; dragging = false; settle(0) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker?.computeCurrentVelocity(1000)
                val velocity = tracker?.xVelocity ?: 0f
                val commit = event.actionMasked == MotionEvent.ACTION_UP && !multiTouch &&
                    (abs(offset) > width * .22f || abs(velocity) > configuration.scaledMinimumFlingVelocity * 4 && velocity * offset > 0)
                val delta = if (!commit) 0 else if (offset < 0 && slots.getOrNull(2) != null) 1
                    else if (offset > 0 && slots.getOrNull(0) != null) -1 else 0
                dragging = false; tracker?.recycle(); tracker = null; settle(delta)
            }
        }
        return true
    }

    private fun move(dx: Float) {
        val edge = dx > 0 && slots.getOrNull(0) == null || dx < 0 && slots.getOrNull(2) == null
        offset = (if (edge) dx * .22f else dx).coerceIn(-width.toFloat(), width.toFloat())
        placePages()
    }
    private fun placePages() { slots.forEachIndexed { index, slot -> slot?.view?.translationX = (index - 1) * width + offset } }
    private fun settle(delta: Int) {
        cancelAnimation()
        animator = ValueAnimator.ofFloat(offset, -delta * width.toFloat()).apply {
            duration = 220
            addUpdateListener { offset = it.animatedValue as Float; placePages() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    animator = null
                    if (delta != 0) { awaitingPage = true; onPage(delta) }
                }
            })
            start()
        }
    }
    private fun cancelAnimation() { animator?.removeAllListeners(); animator?.cancel(); animator = null }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh); cancelAnimation(); offset = 0f; dragging = false; placePages()
    }
    fun release() {
        cancelAnimation(); tracker?.recycle(); tracker = null
        slots.filterNotNull().forEach { it.view.release() }; slots = emptyList(); removeAllViews()
    }
}
