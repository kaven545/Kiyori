package com.kiyori.platform.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Application
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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
        service.onAccessibilityEvent(AccessibilityEvent.obtain().apply {
            eventType = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            packageName = "test.target"
        })
        assertFalse(service.nodeAction("${snapshot.token}/0", AccessibilityNodeInfo.ACTION_CLICK))
        verify(root, never()).performAction(any(), anyOrNull())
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

    @Test fun `XML text preserves emoji and removes invalid code points without splitting surrogate pairs`() {
        assertEquals("a😀b", KiyoriAccessibilityService.safeText("a😀\u0001\uD800b\uFFFF", 20))
        assertEquals("a", KiyoriAccessibilityService.safeText("a😀b", 2))
        assertEquals("a😀", KiyoriAccessibilityService.safeText("a😀b", 3))
    }
}
