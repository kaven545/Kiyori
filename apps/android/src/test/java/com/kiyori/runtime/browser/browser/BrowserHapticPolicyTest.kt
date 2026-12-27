package com.kiyori.runtime.browser.browser

import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserWindowCreationReason
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = android.app.Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class BrowserHapticPolicyTest {
    private fun visibleView() = mock<View>().also { view ->
        whenever(view.isAttachedToWindow).thenReturn(true)
        whenever(view.isShown).thenReturn(true)
        whenever(view.windowVisibility).thenReturn(View.VISIBLE)
        whenever(view.isHapticFeedbackEnabled).thenReturn(true)
    }

    @Test
    fun onlyConfirmedEnabledActiveAndVisibleViewsMayEmit() {
        val view = visibleView()
        view.performBrowserLongPressHaptic(enabled = null, active = true)
        view.performBrowserLongPressHaptic(enabled = false, active = true)
        view.performBrowserLongPressHaptic(enabled = true, active = false)
        whenever(view.isHapticFeedbackEnabled).thenReturn(false)
        view.performBrowserLongPressHaptic(enabled = true, active = true)
        whenever(view.isHapticFeedbackEnabled).thenReturn(true)
        whenever(view.isShown).thenReturn(false)
        view.performBrowserLongPressHaptic(enabled = true, active = true)
        whenever(view.isShown).thenReturn(true)
        whenever(view.windowVisibility).thenReturn(View.INVISIBLE)
        view.performBrowserLongPressHaptic(enabled = true, active = true)
        whenever(view.windowVisibility).thenReturn(View.VISIBLE)
        whenever(view.isAttachedToWindow).thenReturn(false)
        view.performBrowserLongPressHaptic(enabled = true, active = true)
        verify(view, never()).performHapticFeedback(any<Int>())
        whenever(view.isAttachedToWindow).thenReturn(true)
        view.performBrowserLongPressHaptic(enabled = true, active = true)
        verify(view).performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        verify(view, never()).performHapticFeedback(any<Int>(), any<Int>())
    }

    @Test
    fun sharedIndicatorHandlerOpensTheCloseActionWhileMutedAndEmitsOnceAfterReenable() {
        val view = visibleView()
        val events = mutableListOf<BrowserMinimizedIndicatorCloseEvent>()
        var state = BrowserMinimizedIndicatorCloseState()
        fun press(enabled: Boolean?) {
            view.handleIndicatorLongPress(enabled, active = true) { event ->
                events += event
                state = BrowserMinimizedIndicatorClosePolicy.reduce(state, event).state
            }
            assertTrue(state.isCloseActionVisible && state.isLongPressGestureActive)
            state = BrowserMinimizedIndicatorClosePolicy.reduce(state, BrowserMinimizedIndicatorCloseEvent.RESET).state
        }
        press(null)
        press(false)
        verify(view, never()).performHapticFeedback(any<Int>())
        press(true)
        press(false)
        assertEquals(List(4) { BrowserMinimizedIndicatorCloseEvent.LONG_PRESS_RECOGNIZED }, events)
        verify(view).performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        verify(view, never()).performHapticFeedback(any<Int>(), any<Int>())
    }

    @Test
    fun selectionBridgeRechecksDocumentBeforeDispatchingOnMain() {
        val session = StandardBrowserSessionTools.WebSession(
            id = "selection", webView = mock(), cookieManager = mock(), sessionName = null,
            profile = WebSessionProfile.NORMAL,
            creationReason = BrowserWindowCreationReason.MANUAL_NEW_WINDOW,
        )
        val host = mock<WebSessionBrowserHost>()
        val tools = mock<StandardBrowserSessionTools>()
        whenever(tools.browserHost).thenReturn(host)
        val bridge = BrowserTextSelectionBridge(tools, session)
        bridge.performHapticFeedback(session.credentialDocumentToken)
        session.credentialDocumentToken = "replacement"
        shadowOf(Looper.getMainLooper()).idle()
        verifyNoInteractions(host)
        bridge.performHapticFeedback("replacement")
        shadowOf(Looper.getMainLooper()).idle()
        verify(host).performTextSelectionHaptic(session.webView)
    }
}
