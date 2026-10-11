package com.kiyori.feature.player

import android.app.Application
import android.view.MotionEvent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class PlayerFloatingSeekViewTest {
    private fun view() = PlayerFloatingSeekView(RuntimeEnvironment.getApplication()).apply {
        layout(0, 0, 200, 48)
        trackInsetPx = 8f
    }

    private fun send(view: PlayerFloatingSeekView, action: Int, rawX: Float, time: Long = 0L, windowX: Float = 400f) {
        val event = MotionEvent.obtain(0L, time, action, rawX, 100f, 0)
        event.offsetLocation(-windowX, -80f)
        try { view.dispatchTouchEvent(event) } finally { event.recycle() }
    }

    @Test fun tapPreviewsThenCommitsOnlyOnceOnRelease() {
        val view = view()
        val preview = mutableListOf<Float>()
        val finish = mutableListOf<Float?>()
        view.onPreview = { preview += it }; view.onFinish = { finish += it }
        send(view, MotionEvent.ACTION_DOWN, 500f)
        assertEquals(0.5f, preview.last(), 0f)
        assertTrue(finish.isEmpty())
        send(view, MotionEvent.ACTION_UP, 500f, 10)
        send(view, MotionEvent.ACTION_UP, 500f, 11)
        assertEquals(listOf(0.5f), finish)
    }

    @Test fun dragClampsEndpointsAndNeverCommitsDuringMovement() {
        val view = view()
        val preview = mutableListOf<Float>()
        val finish = mutableListOf<Float?>()
        view.onPreview = { preview += it }; view.onFinish = { finish += it }
        send(view, MotionEvent.ACTION_DOWN, 500f)
        send(view, MotionEvent.ACTION_MOVE, 200f, 10)
        assertEquals(0f, preview.last(), 0f)
        send(view, MotionEvent.ACTION_MOVE, 900f, 20)
        assertEquals(1f, preview.last(), 0f)
        assertTrue(finish.isEmpty())
        send(view, MotionEvent.ACTION_UP, 900f, 30)
        assertEquals(listOf(1f), finish)
    }

    @Test fun reflowAndResizeCannotMoveTargetUnderStationaryFinger() {
        val view = view()
        val preview = mutableListOf<Float>()
        view.onPreview = { preview += it }
        send(view, MotionEvent.ACTION_DOWN, 500f)
        view.layout(0, 0, 320, 48)
        repeat(10) { send(view, MotionEvent.ACTION_MOVE, 500f, 10L + it, 440f + it) }
        assertTrue(preview.all { it == 0.5f })
        send(view, MotionEvent.ACTION_UP, 500f, 30, 450f)
        send(view, MotionEvent.ACTION_DOWN, 600f, 40, 450f)
        assertEquals((150f - 8f) / 304f, preview.last(), 0.0001f)
    }

    @Test fun cancellationAndSecondPointerDiscardTargetUntilNewDown() {
        for (action in listOf(MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN)) {
            val view = view()
            val finish = mutableListOf<Float?>()
            view.onFinish = { finish += it }
            send(view, MotionEvent.ACTION_DOWN, 500f)
            send(view, action, 500f, 10)
            send(view, MotionEvent.ACTION_MOVE, 550f, 20)
            send(view, MotionEvent.ACTION_UP, 550f, 30)
            assertEquals(listOf<Float?>(null), finish)
            send(view, MotionEvent.ACTION_DOWN, 500f, 40)
            send(view, MotionEvent.ACTION_UP, 500f, 50)
            assertEquals(listOf(null, 0.5f), finish)
        }
    }

    @Test fun disableAndReleaseCancelWithoutSubmittingStaleTarget() {
        val view = view()
        val finish = mutableListOf<Float?>()
        view.onFinish = { finish += it }
        send(view, MotionEvent.ACTION_DOWN, 500f)
        view.isEnabled = false
        send(view, MotionEvent.ACTION_UP, 500f, 10)
        assertEquals(listOf<Float?>(null), finish)
        view.isEnabled = true
        send(view, MotionEvent.ACTION_DOWN, 500f, 20)
        view.cancelGesture(); view.cancelGesture()
        send(view, MotionEvent.ACTION_UP, 500f, 30)
        assertEquals(listOf<Float?>(null, null), finish)
    }

    @Test fun longPressRetainsDraftAndCommitsFinalFingerPosition() {
        val view = view()
        val finish = mutableListOf<Float?>()
        view.onFinish = { finish += it }
        send(view, MotionEvent.ACTION_DOWN, 500f)
        send(view, MotionEvent.ACTION_MOVE, 592f, 2000)
        assertTrue(finish.isEmpty())
        send(view, MotionEvent.ACTION_UP, 592f, 3000)
        assertEquals(listOf(1f), finish)
    }

    @Test fun emptyTrackAndDisabledViewNeverBeginGesture() {
        val view = view()
        var preview = 0
        var finish = 0
        view.onPreview = { preview++ }; view.onFinish = { finish++ }
        view.layout(0, 0, 16, 48)
        send(view, MotionEvent.ACTION_DOWN, 408f)
        send(view, MotionEvent.ACTION_UP, 408f, 10)
        view.layout(0, 0, 200, 48); view.isEnabled = false
        send(view, MotionEvent.ACTION_DOWN, 500f)
        assertEquals(0, preview); assertEquals(0, finish)
    }

    @Test fun fullWidthTrackIncludesBothPhysicalEdges() {
        val view = view().apply { trackInsetPx = 0f }
        val finish = mutableListOf<Float?>()
        view.onFinish = { finish += it }
        send(view, MotionEvent.ACTION_DOWN, 400f)
        send(view, MotionEvent.ACTION_UP, 400f, 10)
        send(view, MotionEvent.ACTION_DOWN, 600f, 20)
        send(view, MotionEvent.ACTION_UP, 600f, 30)
        assertEquals(listOf(0f, 1f), finish)
    }

    @Test fun invalidPointerCancelsDraftWithoutSubmittingNaN() {
        val view = view()
        val finish = mutableListOf<Float?>()
        view.onFinish = { finish += it }
        send(view, MotionEvent.ACTION_DOWN, 500f)
        send(view, MotionEvent.ACTION_MOVE, Float.NaN, 10)
        send(view, MotionEvent.ACTION_UP, 520f, 20)
        assertEquals(listOf<Float?>(null), finish)
    }
}
