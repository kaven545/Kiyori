package com.kiyori.platform.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Application
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.*
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class KiyoriAccessibilityServiceTest {
    private lateinit var service: KiyoriAccessibilityService
    private lateinit var root: AccessibilityNodeInfo

    @Before fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        service = spy(Robolectric.buildService(KiyoriAccessibilityService::class.java).create().get())
        root = mock {
            on { windowId } doReturn 7
            on { packageName } doReturn "test.target"
            on { className } doReturn "android.widget.Button"
            on { text } doReturn "Save"
            on { isEnabled } doReturn true
            on { isVisibleToUser } doReturn true
            on { refresh() } doReturn true
            on { performAction(eq(AccessibilityNodeInfo.ACTION_CLICK), isNull()) } doReturn true
        }
        doReturn(root).whenever(service).rootInActiveWindow
        Settings.Secure.putString(service.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "")
        KiyoriAccessibilityService::class.java.getDeclaredMethod("onServiceConnected").apply {
            isAccessible = true
        }.invoke(service)
    }

    @After fun cleanup() {
        service.onDestroy()
        Dispatchers.resetMain()
    }

    @Test fun `page change rejects a cached node without dispatching its action`() = runTest {
        val snapshot = service.observe()!!
        whenever(root.text).thenReturn("Different target")
        service.onAccessibilityEvent(AccessibilityEvent.obtain().apply {
            eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            packageName = "test.target"
        })
        assertFalse(service.nodeAction("${snapshot.token}/0", AccessibilityNodeInfo.ACTION_CLICK))
        verify(root, never()).performAction(any(), anyOrNull())
    }

    @Test fun `content refresh preserves only an unchanged live target and window`() = runTest {
        val snapshot = service.observe()!!
        service.onAccessibilityEvent(AccessibilityEvent.obtain().apply {
            eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            packageName = "test.target"
        })
        assertFalse(service.isObservationCurrent(snapshot.token))
        assertTrue(service.isObservationWindowCurrent(snapshot.token))
        assertTrue(service.nodeAction("${snapshot.token}/0",AccessibilityNodeInfo.ACTION_CLICK))
        verify(root).performAction(eq(AccessibilityNodeInfo.ACTION_CLICK),isNull())
    }

    @Test fun `a reused parent whose child content changed cannot receive a cached click`() = runTest {
        val child = mock<AccessibilityNodeInfo> { on { text } doReturn "Video A" }
        whenever(root.childCount).thenReturn(1)
        whenever(root.getChild(0)).thenReturn(child)
        val snapshot = service.observe()!!
        whenever(child.text).thenReturn("Advertisement B")
        service.onAccessibilityEvent(AccessibilityEvent.obtain().apply { eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED })
        assertFalse(service.nodeAction("${snapshot.token}/0",AccessibilityNodeInfo.ACTION_CLICK))
        verify(root,never()).performAction(any(),anyOrNull())
    }

    @Test fun `scrolling hard invalidates a stable target without replaying input`() = runTest {
        val snapshot = service.observe()!!
        service.onAccessibilityEvent(AccessibilityEvent.obtain().apply { eventType = AccessibilityEvent.TYPE_VIEW_SCROLLED })
        assertFalse(service.isObservationWindowCurrent(snapshot.token))
        assertFalse(service.nodeAction("${snapshot.token}/0",AccessibilityNodeInfo.ACTION_CLICK))
        verify(root,never()).performAction(any(),anyOrNull())
    }

    @Test fun `a focused chat overlay is excluded and the application window remains actionable`() = runTest {
        val hostPackage = service.packageName
        val overlay = mock<AccessibilityNodeInfo> {
            on { windowId } doReturn 9
            on { packageName } doReturn hostPackage
        }
        val overlayWindow = mock<AccessibilityWindowInfo> {
            on { id } doReturn 9
            on { type } doReturn AccessibilityWindowInfo.TYPE_SYSTEM
            on { isActive } doReturn true
        }
        val appWindow = mock<AccessibilityWindowInfo> {
            on { id } doReturn 7
            on { type } doReturn AccessibilityWindowInfo.TYPE_APPLICATION
            on { isFocused } doReturn true
            on { root } doReturn root
        }
        doReturn(overlay).whenever(service).rootInActiveWindow
        doReturn(listOf(overlayWindow, appWindow)).whenever(service).windows
        val snapshot = service.observe()!!
        assertEquals("test.target", snapshot.packageName)
        assertTrue(service.nodeAction("${snapshot.token}/0", AccessibilityNodeInfo.ACTION_CLICK))
        verify(root).performAction(eq(AccessibilityNodeInfo.ACTION_CLICK), isNull())
    }

    @Test fun `a stale active root cannot override the current focused application window`() = runTest {
        val previous = mock<AccessibilityNodeInfo> { on { windowId } doReturn 9 }
        val previousWindow = mock<AccessibilityWindowInfo> {
            on { id } doReturn 9
            on { type } doReturn AccessibilityWindowInfo.TYPE_APPLICATION
        }
        val targetWindow = mock<AccessibilityWindowInfo> {
            on { id } doReturn 7
            on { type } doReturn AccessibilityWindowInfo.TYPE_APPLICATION
            on { isActive } doReturn true
            on { root } doReturn root
        }
        doReturn(previous).whenever(service).rootInActiveWindow
        doReturn(listOf(previousWindow, targetWindow)).whenever(service).windows
        assertEquals("test.target", service.observe()!!.packageName)
    }

    @Test fun `a foreground system dialog is observed instead of bypassed to an underlying application`() = runTest {
        val systemRoot = mock<AccessibilityNodeInfo> {
            on { windowId } doReturn 9
            on { packageName } doReturn "com.android.systemui"
        }
        val systemWindow = mock<AccessibilityWindowInfo> {
            on { id } doReturn 9
            on { type } doReturn AccessibilityWindowInfo.TYPE_SYSTEM
            on { isActive } doReturn true
        }
        val appWindow = mock<AccessibilityWindowInfo> {
            on { id } doReturn 7
            on { type } doReturn AccessibilityWindowInfo.TYPE_APPLICATION
            on { root } doReturn root
        }
        doReturn(systemRoot).whenever(service).rootInActiveWindow
        doReturn(listOf(systemWindow, appWindow)).whenever(service).windows
        assertEquals("com.android.systemui", service.observe()!!.packageName)
    }

    @Test fun `a virtual display active root is never paired with a main screen image`() = runTest {
        val otherWindow = mock<AccessibilityWindowInfo> { on { displayId } doReturn 3 }
        whenever(root.window).thenReturn(otherWindow)
        doReturn(emptyList<AccessibilityWindowInfo>()).whenever(service).windows
        assertNull(service.observe())
    }

    @Test fun `an unanswered screenshot times out as a diagnostic rather than user cancellation`() = runTest {
        doAnswer { null }.whenever(service).takeScreenshot(any(), any(), any())
        try { service.screenshot(); fail("Expected a bounded capture failure") }
        catch (error: IllegalStateException) { assertTrue(error.message.orEmpty().contains("3000ms")) }
    }

    @Test fun `Compose and dialog classes are not reported as activity identities`() = runTest {
        service.onAccessibilityEvent(mock<AccessibilityEvent> {
            on { eventType } doReturn AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            on { packageName } doReturn "test.target"
            on { className } doReturn "androidx.compose.ui.platform.ComposeView"
            on { windowId } doReturn 7
        })
        assertNull(service.currentActivityName())
    }

    @Test fun `screenshot API rejection exposes its actual Android failure code`() = runTest {
        doAnswer {
            it.getArgument<AccessibilityService.TakeScreenshotCallback>(2).onFailure(3)
            null
        }.whenever(service).takeScreenshot(any(), any(), any())
        try { service.screenshot(); fail("Screenshot rejection was hidden") }
        catch (error: IllegalStateException) { assertTrue(error.message.orEmpty().contains("code=3")) }
    }

    @Test fun `event delivery copies metadata and uses epoch time consistently with other listeners`() = runTest {
        var received: AccessibilityUiEvent? = null
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            KiyoriAccessibilityService.uiEvents.take(1).collect { received = it }
        }
        val before = System.currentTimeMillis()
        val event = AccessibilityEvent.obtain().apply {
            eventType = AccessibilityEvent.TYPE_VIEW_CLICKED
            packageName = "test.target"
            eventTime = android.os.SystemClock.uptimeMillis()
        }
        service.onAccessibilityEvent(event)
        event.packageName = "changed.after.delivery"
        job.join()
        assertEquals("test.target", received!!.packageName)
        assertTrue(received!!.timestamp in before..System.currentTimeMillis())
    }

    @Test fun `node click is executed once and its reference cannot be replayed`() = runTest {
        val snapshot = service.observe()!!
        assertTrue(service.nodeAction("${snapshot.token}/0", AccessibilityNodeInfo.ACTION_CLICK))
        assertFalse(service.nodeAction("${snapshot.token}/0", AccessibilityNodeInfo.ACTION_CLICK))
        verify(root, times(1)).performAction(eq(AccessibilityNodeInfo.ACTION_CLICK), isNull())
    }

    @Test fun `password contents are omitted and password actions are rejected`() = runTest {
        whenever(root.isPassword).thenReturn(true)
        whenever(root.text).thenReturn("private-password")
        val snapshot = service.observe()!!
        assertFalse(snapshot.xml.contains("private-password"))
        assertFalse(service.nodeAction("${snapshot.token}/0", AccessibilityNodeInfo.ACTION_CLICK))
    }

    @Test fun `a refreshed window invalidates both node and explicit coordinate input`() = runTest {
        val snapshot = service.observe()!!
        whenever(root.windowId).thenReturn(8)
        assertFalse(service.nodeAction("${snapshot.token}/0", AccessibilityNodeInfo.ACTION_CLICK))
        assertFalse(service.gesture(10, 10, 10, 10, 50, snapshot.token))
        assertFalse(service.globalAction(AccessibilityService.GLOBAL_ACTION_BACK, snapshot.token))
        verify(service, never()).dispatchGesture(any(), anyOrNull(), anyOrNull())
        verify(service, never()).performGlobalAction(any())
    }

    @Test fun `focus lookup cannot recapture and redirect input from an old snapshot`() = runTest {
        val snapshot = service.observe()!!
        whenever(root.isFocused).thenReturn(true)
        whenever(root.isEditable).thenReturn(true)
        assertEquals("${snapshot.token}/0", service.focusedNodeId(snapshot.token))
        service.onAccessibilityEvent(AccessibilityEvent.obtain().apply {
            eventType = AccessibilityEvent.TYPE_TOUCH_INTERACTION_START
            packageName = "test.target"
        })
        assertNull(service.focusedNodeId(snapshot.token))
    }

    @Test fun `unsupported or rejected node actions never dispatch a gesture or replay`() = runTest {
        val snapshot = service.observe()!!
        assertFalse(service.nodeAction("${snapshot.token}/0", AccessibilityNodeInfo.ACTION_SET_TEXT, "value"))
        whenever(root.performAction(eq(AccessibilityNodeInfo.ACTION_CLICK), isNull())).thenReturn(false)
        assertFalse(service.nodeAction("${snapshot.token}/0", AccessibilityNodeInfo.ACTION_CLICK))
        assertFalse(service.nodeAction("${snapshot.token}/0", AccessibilityNodeInfo.ACTION_CLICK))
        verify(root, times(1)).performAction(eq(AccessibilityNodeInfo.ACTION_CLICK), isNull())
        verify(service, never()).dispatchGesture(any(), anyOrNull(), anyOrNull())
    }

    @Test fun `legacy service blocks new observations and input`() = runTest {
        Settings.Secure.putString(service.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            "${KiyoriAccessibilityService.LEGACY_PACKAGE}/.OldService")
        assertNull(service.observe())
        assertFalse(service.gesture(10, 10, 10, 10, 50))
        verify(service, never()).dispatchGesture(any(), anyOrNull(), anyOrNull())
    }

    @Test fun `gesture waits for completion and cancellation does not unlock in flight input`() = runTest {
        var callback: AccessibilityService.GestureResultCallback? = null
        var gesture: GestureDescription? = null
        doAnswer {
            gesture = it.getArgument(0)
            callback = it.getArgument(1)
            true
        }.whenever(service).dispatchGesture(any(), anyOrNull(), anyOrNull())
        var completed = false
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            completed = service.gesture(10, 10, 10, 10, 50)
        }
        assertFalse(completed)
        assertNull(service.observe())
        assertFalse(service.gesture(10, 10, 10, 10, 50))
        job.cancel()
        job.join()
        assertFalse(service.gesture(10, 10, 10, 10, 50))
        callback!!.onCompleted(gesture!!)
        assertFalse(completed)
        verify(service, times(1)).dispatchGesture(any(), anyOrNull(), anyOrNull())
    }

    @Test fun `gesture success is returned only after the system completion callback`() = runTest {
        var callback: AccessibilityService.GestureResultCallback? = null
        var gesture: GestureDescription? = null
        doAnswer {
            gesture = it.getArgument(0)
            callback = it.getArgument(1)
            true
        }.whenever(service).dispatchGesture(any(), anyOrNull(), anyOrNull())
        var result: Boolean? = null
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            result = service.gesture(10, 10, 10, 10, 50)
        }
        assertNull(result)
        callback!!.onCompleted(gesture!!)
        job.join()
        assertEquals(true, result)
    }

    @Test fun `disconnect removes the service and rejects old tokens`() = runTest {
        val snapshot = service.observe()!!
        service.onDestroy()
        assertNull(KiyoriAccessibilityService.connection.value)
        assertFalse(service.isObservationCurrent(snapshot.token))
    }

    @Test fun `gesture survives dynamic content refresh while rejecting scrolled window`() = runTest {
        val snapshot = service.observe()!!
        var callback: AccessibilityService.GestureResultCallback? = null
        var gesture: GestureDescription? = null
        doAnswer {
            gesture = it.getArgument(0)
            callback = it.getArgument(1)
            true
        }.whenever(service).dispatchGesture(any(), anyOrNull(), anyOrNull())

        service.onAccessibilityEvent(AccessibilityEvent.obtain().apply {
            eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            packageName = "test.target"
        })
        assertFalse(service.isObservationCurrent(snapshot.token))
        assertTrue(service.isObservationWindowCurrent(snapshot.token))

        var result: Boolean? = null
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            result = service.gesture(10, 10, 10, 10, 50, snapshot.token)
        }
        callback!!.onCompleted(gesture!!)
        job.join()
        assertEquals(true, result)

        val snapshot2 = service.observe()!!
        service.onAccessibilityEvent(AccessibilityEvent.obtain().apply {
            eventType = AccessibilityEvent.TYPE_VIEW_SCROLLED
            packageName = "test.target"
        })
        assertFalse(service.gesture(10, 10, 10, 10, 50, snapshot2.token))
    }

    @Test fun `non-clickable custom node falls back to single gesture tap while rejected clickable node does not`() = runTest {
        // 1. Non-clickable custom view (e.g. ReactNative/Flutter card): performAction returns false, isClickable=false -> gesture fallback
        whenever(root.isClickable).thenReturn(false)
        whenever(root.performAction(eq(AccessibilityNodeInfo.ACTION_CLICK), isNull())).thenReturn(false)
        doAnswer { inv ->
            val rect = inv.getArgument<android.graphics.Rect>(0)
            rect.set(20, 40, 120, 140)
            Unit
        }.whenever(root).getBoundsInScreen(any())
        var callback: AccessibilityService.GestureResultCallback? = null
        var gesture: GestureDescription? = null
        doAnswer {
            gesture = it.getArgument(0)
            callback = it.getArgument(1)
            true
        }.whenever(service).dispatchGesture(any(), anyOrNull(), anyOrNull())

        val snapshot1 = service.observe()!!
        var fallbackResult: Boolean? = null
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            fallbackResult = service.nodeAction("${snapshot1.token}/0", AccessibilityNodeInfo.ACTION_CLICK)
        }
        assertNotNull(callback)
        callback!!.onCompleted(gesture!!)
        job.join()
        assertEquals(true, fallbackResult)
        verify(service, times(1)).dispatchGesture(any(), anyOrNull(), anyOrNull())

        // 2. Explicitly clickable node that rejects ACTION_CLICK must NOT fallback to gesture (zero double-click risk)
        whenever(root.isClickable).thenReturn(true)
        val snapshot2 = service.observe()!!
        assertFalse(service.nodeAction("${snapshot2.token}/0", AccessibilityNodeInfo.ACTION_CLICK))
        verify(service, times(1)).dispatchGesture(any(), anyOrNull(), anyOrNull())
    }

    @Test fun `XML text preserves emoji and removes invalid code points without splitting surrogate pairs`() {
        assertEquals("a😀b", KiyoriAccessibilityService.safeText("a😀\u0001\uD800b\uFFFF", 20))
        assertEquals("a", KiyoriAccessibilityService.safeText("a😀b", 2))
        assertEquals("a😀", KiyoriAccessibilityService.safeText("a😀b", 3))
    }
}
