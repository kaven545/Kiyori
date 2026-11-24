package com.kiyori.ui.common.displays

import android.app.Application
import android.hardware.input.InputManager
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import com.kiyori.platform.services.floating.applyIndicatorTouchPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.*
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class PhoneAutomationOverlayTest {
    @Test fun `decorative window opacity respects the system threshold and a second indicator`() {
        val input: InputManager = mock { on { maximumObscuringOpacityForTouch } doReturn 0.8f }
        val context: android.content.Context = mock { on { getSystemService(InputManager::class.java) } doReturn input }
        val params = WindowManager.LayoutParams()
        applyIndicatorTouchPolicy(context, params)
        assertTrue(params.alpha < 0.8f)
        assertTrue(1f - (1f - params.alpha) * (1f - params.alpha) <= 0.8f)
    }

    @Test fun `capture and input hide the border window even when its card is absent`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val context = RuntimeEnvironment.getApplication()
            val ctor = UIAutomationProgressOverlay::class.java.getDeclaredConstructor(android.content.Context::class.java)
            ctor.isAccessible = true
            val overlay = ctor.newInstance(context)
            val border = ComposeView(context)
            val params = WindowManager.LayoutParams()
            val manager: WindowManager = mock()
            fun field(name: String, value: Any) {
                UIAutomationProgressOverlay::class.java.getDeclaredField(name).also { it.isAccessible = true }.set(overlay,value)
            }
            field("borderView",border); field("borderLayoutParams",params); field("windowManager",manager)
            overlay.setOverlayVisible(false)
            assertEquals(View.GONE,border.visibility)
            assertEquals(0f,params.alpha)
            verify(manager).updateViewLayout(border,params)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `a removed border window does not prevent the input card from hiding`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val context = RuntimeEnvironment.getApplication()
            val ctor = UIAutomationProgressOverlay::class.java.getDeclaredConstructor(android.content.Context::class.java)
            ctor.isAccessible = true
            val overlay = ctor.newInstance(context)
            val border = ComposeView(context)
            val borderParams = WindowManager.LayoutParams()
            val card = ComposeView(context)
            val cardParams = WindowManager.LayoutParams()
            card.layoutParams = cardParams
            val manager: WindowManager = mock()
            doThrow(IllegalArgumentException("Window already removed")).whenever(manager).updateViewLayout(border, borderParams)
            fun field(name: String, value: Any) {
                UIAutomationProgressOverlay::class.java.getDeclaredField(name).also { it.isAccessible = true }.set(overlay,value)
            }
            field("borderView",border); field("borderLayoutParams",borderParams)
            field("overlayView",card); field("windowManager",manager)
            overlay.setOverlayVisible(false)
            assertEquals(View.GONE,card.visibility)
            assertEquals(0f,cardParams.alpha)
            verify(manager).updateViewLayout(card,cardParams)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun `screen point maps to overlay local coordinates without hardcoded status bar offset`() {
        val fullScreen = mapScreenPointToOverlayLocal(screenX = 720, screenY = 1550, overlayOriginX = 0, overlayOriginY = 0)
        assertEquals(720f, fullScreen.x, 0.01f)
        assertEquals(1550f, fullScreen.y, 0.01f)

        val insetWindow = mapScreenPointToOverlayLocal(screenX = 720, screenY = 1550, overlayOriginX = 0, overlayOriginY = 148)
        assertEquals(720f, insetWindow.x, 0.01f)
        assertEquals(1402f, insetWindow.y, 0.01f)

        val landscapeCutout = mapScreenPointToOverlayLocal(screenX = 800, screenY = 400, overlayOriginX = 120, overlayOriginY = 0)
        assertEquals(680f, landscapeCutout.x, 0.01f)
        assertEquals(400f, landscapeCutout.y, 0.01f)
    }
}
