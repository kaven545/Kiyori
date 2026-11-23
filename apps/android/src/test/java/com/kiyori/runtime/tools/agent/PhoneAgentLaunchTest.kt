package com.kiyori.runtime.tools.agent

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.platform.accessibility.KiyoriAccessibilityService
import com.kiyori.runtime.tools.builtin.accessbility.AccessibilitySystemOperationTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class PhoneAgentLaunchTest {
    private lateinit var service: KiyoriAccessibilityService
    private lateinit var root: AccessibilityNodeInfo
    private lateinit var context: Context
    private var launchRequests = 0

    @Before fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val app = RuntimeEnvironment.getApplication()
        val resolve = ResolveInfo().apply { serviceInfo = ServiceInfo().apply {
            packageName = app.packageName
            name = KiyoriAccessibilityService::class.java.name
        } }
        val info = mock<AccessibilityServiceInfo> { on { resolveInfo } doReturn resolve }
        val manager = mock<AccessibilityManager> { on { getEnabledAccessibilityServiceList(-1) } doReturn listOf(info) }
        context = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.ACCESSIBILITY_SERVICE) manager else super.getSystemService(name)
            override fun startActivity(intent: Intent) { launchRequests++; super.startActivity(intent) }
        }
        service = spy(Robolectric.buildService(KiyoriAccessibilityService::class.java).create().get())
        root = mock { on { windowId } doReturn 7; on { packageName } doReturn "test.target" }
        doReturn(root).whenever(service).rootInActiveWindow
        Settings.Secure.putString(app.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "")
        KiyoriAccessibilityService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(service)
    }

    @After fun cleanup() { service.onDestroy(); Dispatchers.resetMain() }

    private fun launch() = AITool("start_app", listOf(
        ToolParameter("package_name", "test.target"), ToolParameter("activity", "test.target.MainActivity"),
    ))

    @Test fun `accepted Intent plus observed target window confirms launch`() = runTest {
        assertTrue(AccessibilitySystemOperationTools(context).startApp(launch()).success)
        assertEquals(1, launchRequests)
    }

    @Test fun `accepted Intent with the host still foreground is an observable launch failure`() = runTest {
        whenever(root.packageName).thenReturn(context.packageName)
        val result = AccessibilitySystemOperationTools(context).startApp(launch())
        assertFalse(result.success)
        assertTrue(result.error.orEmpty().contains("target window was not observed"))
        assertTrue(result.error.orEmpty().contains("observed=${context.packageName}"))
        verify(root, never()).performAction(any(), anyOrNull())
        assertEquals(1, launchRequests)
    }

    @Test fun `a disconnected observer refuses launch before an Intent is submitted`() = runTest {
        service.onDestroy()
        val result = AccessibilitySystemOperationTools(context).startApp(launch())
        assertFalse(result.success)
        assertTrue(result.error.orEmpty().contains("not ready"))
        assertEquals(0, launchRequests)
    }
}
