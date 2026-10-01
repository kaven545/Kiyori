package com.ai.assistance.operit.ui.features.player

import android.app.Application
import android.view.MotionEvent
import android.view.ViewConfiguration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class PlayerFloatingTouchViewTest {
    private val context = RuntimeEnvironment.getApplication()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    /** offsetLocation 模拟窗口原点变化；raw 坐标仍属于创建事件时的同一屏幕采样。 */
    private fun send(view: PlayerFloatingTouchView, action: Int, x: Float, y: Float, time: Long,
        windowX: Float = 0f, windowY: Float = 0f) {
        val event = MotionEvent.obtain(0L, time, action, x, y, 0)
        event.offsetLocation(-windowX, -windowY)
        try { assertTrue(view.dispatchTouchEvent(event)) } finally { event.recycle() }
    }

    @Test fun longPressMicroMovementNeverMovesOrClicksEvenIfWindowOriginChanges() {
        val view = PlayerFloatingTouchView(context)
        val active = mutableListOf<Boolean>()
        var changes = 0
        var taps = 0
        view.onDelta = { _, _ -> changes++ }
        view.onTap = { taps++ }
        view.onGestureActive = { active += it }
        send(view, MotionEvent.ACTION_DOWN, 500f, 300f, 0)
        repeat(30) { index ->
            send(view, MotionEvent.ACTION_MOVE, 500f + (index % 3) * slop / 8f, 300f, 600L + index,
                windowX = 200f + index * 7, windowY = 100f - index * 2)
        }
        send(view, MotionEvent.ACTION_UP, 500f, 300f, 2000)
        assertEquals(0, changes)
        assertEquals(0, taps)
        assertEquals(listOf(true, false), active)
    }

    @Test fun dragUsesRawEventCoordinatesAndOnlyAppliesDistanceBeyondSlop() {
        val view = PlayerFloatingTouchView(context)
        val deltas = mutableListOf<Pair<Float, Float>>()
        var taps = 0
        view.onDelta = { x, y -> deltas += x to y }
        view.onTap = { taps++ }
        send(view, MotionEvent.ACTION_DOWN, 500f, 300f, 0, 400f, 200f)
        send(view, MotionEvent.ACTION_MOVE, 500f + slop + 1, 300f, 600, 400f, 200f)
        send(view, MotionEvent.ACTION_MOVE, 500f + slop + 1, 300f, 601, 460f, 240f)
        send(view, MotionEvent.ACTION_MOVE, 500f + slop + 2, 300.5f, 602, 380f, 160f)
        send(view, MotionEvent.ACTION_UP, 500f + slop + 2, 300.5f, 603)
        assertEquals(3, deltas.size)
        assertEquals(1f, deltas[0].first, 0.0001f)
        assertEquals(0f to 0f, deltas[1])
        assertEquals(1f to 0.5f, deltas[2])
        assertEquals(0, taps)
    }

    @Test fun stationaryFingerDuringResizeDoesNotFeedWindowMovementBackIntoGesture() {
        val view = PlayerFloatingTouchView(context)
        var widthDelta = 0f
        view.onDelta = { dx, dy -> widthDelta += (dx + dy / 2f) / 1.25f }
        send(view, MotionEvent.ACTION_DOWN, 700f, 600f, 0)
        send(view, MotionEvent.ACTION_MOVE, 700f + slop + 2f, 600f, 10)
        val first = widthDelta
        repeat(50) { index ->
            send(view, MotionEvent.ACTION_MOVE, 700f + slop + 2f, 600f, 20L + index,
                windowX = 200f + index, windowY = 300f - index)
        }
        assertEquals(first, widthDelta, 0f)
    }

    @Test fun cancelAndSecondFingerCannotJumpOrTurnIntoTap() {
        for (cancel in listOf(MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN)) {
            val view = PlayerFloatingTouchView(context)
            var changes = 0
            var taps = 0
            val active = mutableListOf<Boolean>()
            view.onDelta = { _, _ -> changes++ }
            view.onTap = { taps++ }
            view.onGestureActive = { active += it }
            send(view, MotionEvent.ACTION_DOWN, 500f, 300f, 0)
            send(view, cancel, 500f, 300f, 1)
            send(view, MotionEvent.ACTION_MOVE, 900f, 900f, 2)
            send(view, MotionEvent.ACTION_UP, 900f, 900f, 3)
            assertEquals(0, changes)
            assertEquals(0, taps)
            assertFalse(active.last())
            send(view, MotionEvent.ACTION_DOWN, 500f, 300f, 0)
            send(view, MotionEvent.ACTION_UP, 500f, 300f, 10)
            assertEquals(1, taps)
        }
    }

    @Test fun fractionalDraggingAndReverseAtBoundaryDoNotAccumulateRoundingOrSnap() {
        val view = PlayerFloatingTouchView(context)
        val bounds = PlayerFloatingBounds(0f, 0f, 400f, 800f)
        var rect = PlayerFloatingRect(199f, 100f, 200f, 112f)
        view.onDelta = { dx, dy -> rect = movePlayerFloatingRect(rect, bounds, dx, dy) }
        send(view, MotionEvent.ACTION_DOWN, 300f, 150f, 0)
        send(view, MotionEvent.ACTION_MOVE, 300f + slop + 5, 150f, 10)
        assertEquals(200f, rect.x, 0f)
        repeat(8) { index -> send(view, MotionEvent.ACTION_MOVE, 300f + slop + 5 - (index + 1) * 0.25f, 150f,
            20L + index, rect.x, rect.y) }
        assertEquals(198f, rect.x, 0f)
    }
}
