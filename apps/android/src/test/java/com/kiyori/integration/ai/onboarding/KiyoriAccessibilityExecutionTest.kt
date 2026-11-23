package com.kiyori.integration.ai.onboarding

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.kiyori.runtime.tools.system.AndroidPermissionLevel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class KiyoriAccessibilityExecutionTest {
    @Test fun `ungranted service cannot be selected and arbitrary privileged modes are rejected`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Application>()
        try {
            selectKiyoriUiExecution(context, AndroidPermissionLevel.ACCESSIBILITY)
            fail("Disabled service must not change execution preferences")
        } catch (_: IllegalStateException) { }
        for (level in listOf(AndroidPermissionLevel.DEBUGGER, AndroidPermissionLevel.ADMIN, AndroidPermissionLevel.ROOT)) {
            try {
                selectKiyoriUiExecution(context, level)
                fail("Accessibility entry must not activate $level")
            } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun `execution presentation distinguishes the preference from system authorization`() {
        assertEquals("标准", kiyoriExecutionModeLabel(null))
        assertEquals("内置无障碍", kiyoriExecutionModeLabel(AndroidPermissionLevel.ACCESSIBILITY))
        assertEquals("Root", kiyoriExecutionModeLabel(AndroidPermissionLevel.ROOT))
    }
}
