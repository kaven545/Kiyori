package com.kiyori.app.ai.shell

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserCredentialVaultSnapshot
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserSavedCredential
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserSavedCredentialSummary
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriBrowserPasswordManagerInteractionTest {
    @get:Rule val compose = createComposeRule()
    private val summary = BrowserSavedCredentialSummary("test", "https://example.test", "https://example.test/login",
        "example.test", "test-account", 0L)
    private val credential = BrowserSavedCredential("test", summary.origin, summary.pageUrl, summary.username,
        "test-value", "#account", "#password", 0L)

    @Test fun failedDeleteStaysInTheConfirmationAndCanBeRetriedExplicitly() {
        var calls = 0
        compose.setContent {
            MaterialTheme {
                KiyoriBrowserPasswordManagerPage(WebSessionBrowserSettings(), BrowserCredentialVaultSnapshot(listOf(summary)),
                    onBack = {}, onSetPasswordSavingEnabled = {}, onLoadCredential = { credential },
                    onUpdateCredential = { _, _, _ -> }, onDeleteCredential = {
                        calls++
                        if (calls == 1) error("test failure")
                        true
                    })
            }
        }
        compose.onNodeWithText("example.test").performScrollTo().performClick()
        compose.onNodeWithText("删除").performClick()
        compose.onNodeWithText("删除网站密码？").assertExists()
        compose.onNodeWithText("删除").performClick()
        compose.onNodeWithText("网站密码删除失败，请重试").assertExists()
        compose.runOnIdle { assertEquals(1, calls) }
        compose.onNodeWithText("删除").performClick()
        compose.onNodeWithText("删除网站密码？").assertDoesNotExist()
        compose.runOnIdle { assertEquals(2, calls) }
    }
}
