package com.kiyori.feature.extensions

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.mcp.MCPLocalServer
import com.kiyori.feature.extensions.screens.RemoteServerEditDialog
import com.kiyori.ui.components.NativeDialogHarness
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class, qualifiers = "w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class McpRemoteEditInteractionTest {
    private fun label(id: Int, vararg args: Any): String =
        ApplicationProvider.getApplicationContext<Application>().getString(id, *args)
    private val server = MCPLocalServer.PluginMetadata("test", "测试插件", "原描述")

    @Test fun descriptionFailureStaysInDialogAndSuccessRequiresExplicitSave() {
        var calls = 0
        var saved: MCPLocalServer.PluginMetadata? = null
        NativeDialogHarness {
            RemoteServerEditDialog(server, {}, { saved = it }) { _, _ ->
                calls++
                if (calls == 1) Result.failure(IllegalStateException("test failure"))
                else Result.success("新描述")
            }
        }.use { rendered ->
            rendered.click(label(R.string.mcp_regenerate_description))
            assertTrue(rendered.hasText(label(R.string.mcp_regenerate_description_failed, "test failure")))
            assertTrue(rendered.hasText("原描述"))
            rendered.click(label(R.string.mcp_regenerate_description))
            assertTrue(rendered.hasText(label(R.string.mcp_regenerate_description_success)))
            assertTrue(rendered.hasText("新描述"))
            assertNull(saved)
            rendered.click(label(R.string.save))
            assertEquals("新描述", saved?.description)
            assertEquals(2, calls)
        }
    }

    @Test fun descriptionTaskBlocksDismissAndThrownFailureRemainsRetryable() {
        val task = CompletableDeferred<Result<String>>()
        var dismisses = 0
        NativeDialogHarness {
            RemoteServerEditDialog(server, { dismisses++ }, {}) { _, _ ->
                task.await().getOrThrow().let { Result.success(it) }
            }
        }.use { rendered ->
            rendered.click(label(R.string.mcp_regenerate_description))
            assertNotNull(rendered.button(label(R.string.cancel)).config.getOrNull(SemanticsProperties.Disabled))
            assertNotNull(rendered.button(label(R.string.save)).config.getOrNull(SemanticsProperties.Disabled))
            task.complete(Result.failure(IllegalStateException("thrown failure")))
            rendered.frames()
            assertTrue(rendered.hasText(label(R.string.mcp_regenerate_description_failed, "thrown failure")))
            assertNull(rendered.button(label(R.string.mcp_regenerate_description)).config.getOrNull(SemanticsProperties.Disabled))
            rendered.click(label(R.string.cancel))
            assertEquals(1, dismisses)
        }
    }
}
