package com.kiyori.app.startup

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.SparseArray
import androidx.activity.ComponentActivity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class KiyoriExternalIntentActivityTest {
    @Test
    fun defaultComponentActivityReproducesCustomTabsSaveFailure() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java, customTabsIntent()).setup()
        try {
            assertTrue(controller.get().handle().contains(COLOR_SCHEME_PARAMS))
            val failure = assertThrows(IllegalArgumentException::class.java) {
                controller.pause().stop().saveInstanceState(Bundle())
            }
            assertTrue(failure.message.orEmpty().contains(COLOR_SCHEME_PARAMS))
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun routesOriginalLinkAndRestoresOnlyAppOwnedState() {
        val intent = customTabsIntent()
        val controller = Robolectric.buildActivity(TestExternalEntry::class.java, intent).setup()
        val activity = controller.get()
        assertEquals(
            KiyoriMainIntentCommand.OpenBrowser("https://example.test/article"),
            decodeKiyoriMainIntent(activity.intent).command,
        )
        assertTrue(activity.intent.hasExtra(COLOR_SCHEME_PARAMS))
        val handle = activity.handle()
        assertFalse(handle.contains(COLOR_SCHEME_PARAMS))
        assertFalse(handle.contains(PANEL_MODE))
        handle[PANEL_MODE] = "app-owned"

        val savedState = Bundle()
        controller.pause().stop().saveInstanceState(savedState).destroy()
        val recreated = Robolectric.buildActivity(TestExternalEntry::class.java, customTabsIntent())
            .create(savedState).start().restoreInstanceState(savedState).resume()
        try {
            val restoredHandle = recreated.get().handle()
            assertEquals("app-owned", restoredHandle.get<String>(PANEL_MODE))
            assertFalse(restoredHandle.contains(COLOR_SCHEME_PARAMS))
        } finally {
            recreated.pause().stop().destroy()
        }
    }

    private fun customTabsIntent() = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.test/article"))
        .putExtras(Bundle().apply {
            putSparseParcelableArray(COLOR_SCHEME_PARAMS, SparseArray<Bundle>().apply { put(1, Bundle()) })
            putString(PANEL_MODE, "external-default")
        })

    private fun ComponentActivity.handle(): SavedStateHandle =
        ViewModelProvider(this, viewModelFactory { initializer { HandleModel(createSavedStateHandle()) } })
            .get(HandleModel::class.java).handle

    class TestExternalEntry : KiyoriExternalIntentActivity()
    class HandleModel(val handle: SavedStateHandle) : ViewModel()

    private companion object {
        const val COLOR_SCHEME_PARAMS = "androidx.browser.customtabs.extra.COLOR_SCHEME_PARAMS"
        const val PANEL_MODE = "test.panel_mode"
    }
}
