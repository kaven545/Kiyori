package com.kiyori.runtime.extensions.toolpkg

import android.app.Application
import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class PhoneAutomationRetirementTest {
    @Test fun `retirement is idempotent and preserves disabled base and unrelated settings`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("com.ai.assistance.operit.core.tools.PackageManager",Context.MODE_PRIVATE)
        prefs.edit().clear()
            .putString("imported_packages","[\"automatic_ui_subagent\",\"music\"]")
            .putString("disabled_packages","[\"automatic_ui_subagent\",\"automatic_ui_base\"]")
            .putString("active_packages","[\"automatic_ui_subagent\",\"music\"]")
            .putString("unrelated_setting","kept").commit()
        val manager = mock<PackageManager>()
        PackageManager::class.java.getDeclaredField("context").also { it.isAccessible = true }.set(manager,context)
        val retire = PackageManager::class.java.getDeclaredMethod("retireUiPackagePreferences").also { it.isAccessible = true }
        repeat(2) { retire.invoke(manager) }
        assertEquals("[\"music\"]",prefs.getString("imported_packages",null))
        assertEquals("[\"music\"]",prefs.getString("active_packages",null))
        assertEquals("[\"automatic_ui_base\"]",prefs.getString("disabled_packages",null))
        assertEquals("kept",prefs.getString("unrelated_setting",null))
    }
}
