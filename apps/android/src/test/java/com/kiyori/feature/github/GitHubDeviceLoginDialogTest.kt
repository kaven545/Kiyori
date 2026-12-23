package com.kiyori.feature.github

import android.app.Application
import android.view.MotionEvent
import androidx.activity.ComponentDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.kiyori.integration.ai.github.GitHubDeviceChallenge
import com.kiyori.integration.ai.github.GitHubDeviceLoginState
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GitHubDeviceLoginDialogTest {
    @get:Rule val compose = createComposeRule()
    private var visible by mutableStateOf(true)
    private var cancelled = 0
    private var browserOpen by mutableStateOf(false)
    private var openedUrl: String? = null
    private val url = "https://github.com/login/device"

    private fun show(openBrowser: (String) -> Unit = { openedUrl = it; browserOpen = true }) {
        compose.setContent {
            MaterialTheme {
                if (visible) GitHubDeviceLoginDialogContent(
                    state = GitHubDeviceLoginState(running = true,
                        challenge = GitHubDeviceChallenge("ABCD-1234", url, 900)),
                    onDismissRequest = { visible = false },
                    onLoginSuccess = null,
                    onOpenBrowser = openBrowser,
                    onCancelLogin = { cancelled++ },
                    onRestartLogin = {},
                )
                if (browserOpen) androidx.compose.ui.window.Dialog(onDismissRequest = { browserOpen = false }) {
                    Button(onClick = { browserOpen = false }) { Text("收起浏览器") }
                }
            }
        }
    }

    @Test fun returningFromBrowserKeepsOriginalChallengeWithoutCancelling() {
        show()
        compose.onNodeWithText("打开授权页").performScrollTo().performClick()
        compose.onNodeWithText("收起浏览器").performClick()
        compose.onNodeWithText("GitHub 验证码授权").assertIsDisplayed()
        compose.onNodeWithText("ABCD-1234").assertExists()
        compose.runOnIdle {
            assertEquals(url, openedUrl)
            assertFalse(browserOpen)
            assertEquals(0, cancelled)
        }
    }

    @Test fun failedBrowserLaunchKeepsCodeVisibleAndShowsErrorWithoutCancelling() {
        show { throw IllegalStateException("No browser available") }
        compose.onNodeWithText("打开授权页").performScrollTo().performClick()
        compose.onNodeWithText("ABCD-1234").assertExists()
        compose.onNodeWithText("无法打开浏览器，请手动访问 https://github.com/login/device 并输入验证码").assertExists()
        compose.runOnIdle { assertTrue(visible); assertEquals(0, cancelled) }
    }

    @Test fun outsideTapOnlyHidesDialog() {
        show()
        compose.runOnIdle {
            val dialog = ShadowDialog.getLatestDialog()
            // 当前 Compose 校验阴影内完整的按下/抬起，单个 ACTION_OUTSIDE 不代表一次点击。
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEachIndexed { index, action ->
                val event = MotionEvent.obtain(0, index.toLong(), action, -32f, -32f, 0)
                try { assertTrue(dialog.onTouchEvent(event)) }
                finally { event.recycle() }
            }
        }
        compose.onNodeWithText("GitHub 验证码授权").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, cancelled) }
    }

    @Test fun systemBackOnlyHidesDialog() {
        show()
        compose.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        compose.onNodeWithText("GitHub 验证码授权").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, cancelled) }
    }

    @Test fun explicitCancelStopsLoginAndHidesDialog() {
        show()
        compose.onNodeWithText("取消登录").performClick()
        compose.onNodeWithText("GitHub 验证码授权").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, cancelled) }
    }
}
