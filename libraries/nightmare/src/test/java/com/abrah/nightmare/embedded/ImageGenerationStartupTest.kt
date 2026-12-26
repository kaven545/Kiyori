package com.abrah.nightmare.embedded

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.abrah.nightmare.R
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImageGenerationStartupTest {
    @get:Rule val rule = createComposeRule()

    private fun res(id: Int, vararg args: Any): String {
        val ctx = NightmareContext.wrap(ApplicationProvider.getApplicationContext<Context>())
        return if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)
    }

    @Test fun workbenchWaitsForInitializationWhileTheFirstFrameProvidesFeedback() {
        val prepared = CompletableDeferred<Unit>()
        var created = false
        rule.setContent {
            MaterialTheme {
                ImageGenerationStartup({ prepared.await() }) {
                    created = true
                    Text("Ready workbench")
                }
            }
        }
        val preparing = res(R.string.kiyori_gen_startup_preparing)
        rule.onNodeWithText(preparing).assertIsDisplayed()
        rule.onNodeWithText("Ready workbench").assertDoesNotExist()
        assertFalse(created)
        prepared.complete(Unit)
        rule.onNodeWithText("Ready workbench").assertIsDisplayed()
        assertTrue(created)
        rule.onNodeWithText(preparing).assertDoesNotExist()
    }

    @Test fun failureDoesNotCreateAPartiallyInitializedWorkbenchAndRetryCanRecover() {
        var attempts = 0
        rule.setContent {
            MaterialTheme {
                ImageGenerationStartup({ if (++attempts == 1) error("fixture initialization failed") }) {
                    Text("Ready workbench")
                }
            }
        }
        rule.onNodeWithText(res(R.string.kiyori_gen_startup_failed_title)).assertIsDisplayed()
        rule.onNodeWithText(res(R.string.kiyori_gen_startup_failed_detail, "PREPARE_FAILED")).assertIsDisplayed()
        rule.onNodeWithText("fixture initialization failed").assertDoesNotExist()
        rule.onNodeWithText("Ready workbench").assertDoesNotExist()
        rule.onNodeWithText(res(R.string.kiyori_gen_startup_retry)).performClick()
        rule.onNodeWithText("Ready workbench").assertIsDisplayed()
        assertEquals(2, attempts)
    }

    @Test fun disposingTheLoadingScreenCancelsInitializationBeforePublishingReady() {
        var show by androidx.compose.runtime.mutableStateOf(true)
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        rule.setContent {
            MaterialTheme {
                if (show) ImageGenerationStartup({
                    started.complete(Unit)
                    try { kotlinx.coroutines.awaitCancellation() } finally { cancelled.complete(Unit) }
                }) { Text("Unexpected workbench") }
            }
        }
        rule.onNodeWithText(res(R.string.kiyori_gen_startup_preparing)).assertIsDisplayed()
        assertTrue(started.isCompleted)
        rule.runOnIdle { show = false }
        rule.waitForIdle()
        assertTrue(cancelled.isCompleted)
        rule.onNodeWithText("Unexpected workbench").assertDoesNotExist()
    }
}
